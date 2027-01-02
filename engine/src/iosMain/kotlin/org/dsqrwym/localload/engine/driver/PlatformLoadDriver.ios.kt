package org.dsqrwym.localload.engine.driver

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.capabilities.EngineLimitation
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.LoadMode
import org.dsqrwym.localload.engine.config.MS_PER_SECOND
import org.dsqrwym.localload.engine.config.PreparedRequestSpec
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSHTTPURLResponse
import platform.Foundation.NSMutableURLRequest
import platform.Foundation.NSURL
import platform.Foundation.NSURLAuthenticationChallenge
import platform.Foundation.NSURLAuthenticationMethodServerTrust
import platform.Foundation.NSURLCredential
import platform.Foundation.NSURLErrorBadServerResponse
import platform.Foundation.NSURLErrorCannotConnectToHost
import platform.Foundation.NSURLErrorCannotFindHost
import platform.Foundation.NSURLErrorClientCertificateRejected
import platform.Foundation.NSURLErrorClientCertificateRequired
import platform.Foundation.NSURLErrorDNSLookupFailed
import platform.Foundation.NSURLErrorNetworkConnectionLost
import platform.Foundation.NSURLErrorNotConnectedToInternet
import platform.Foundation.NSURLErrorSecureConnectionFailed
import platform.Foundation.NSURLErrorServerCertificateHasBadDate
import platform.Foundation.NSURLErrorServerCertificateHasUnknownRoot
import platform.Foundation.NSURLErrorServerCertificateNotYetValid
import platform.Foundation.NSURLErrorServerCertificateUntrusted
import platform.Foundation.NSURLErrorTimedOut
import platform.Foundation.NSURLRequest
import platform.Foundation.NSURLRequestReloadIgnoringLocalCacheData
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionAuthChallengeCancelAuthenticationChallenge
import platform.Foundation.NSURLSessionAuthChallengeDisposition
import platform.Foundation.NSURLSessionAuthChallengePerformDefaultHandling
import platform.Foundation.NSURLSessionAuthChallengeUseCredential
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionTask
import platform.Foundation.NSURLSessionTaskDelegateProtocol
import platform.Foundation.NSURLSessionTaskMetrics
import platform.Foundation.NSURLSessionTaskTransactionMetrics
import platform.Foundation.credentialForTrust
import platform.Foundation.dataTaskWithRequest
import platform.Foundation.dataWithBytes
import platform.Foundation.serverTrust
import platform.Foundation.setHTTPBody
import platform.Foundation.setHTTPMethod
import platform.Foundation.setValue
import platform.darwin.NSObject
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private const val WARMUP_TASK_TAG = "warmup"

@OptIn(ExperimentalForeignApi::class, ExperimentalAtomicApi::class)
private class IosPlatformLoadDriver : LoadDriver {
    override val capabilities: EngineCapabilities = EngineCapabilities(
        engineName = "Darwin NSURLSession",
        supportsKeepAlive = true,
        supportsCompressionControl = true,
        supportsHttpVersionSelection = false,
        supportsHttp2 = true,
        supportsPipelining = false,
        supportsConnectTimeout = false,
        supportsInsecureTls = true,
        supportsExactConcurrency = true,
        supportsWireByteCounts = true,
        limitations = listOf(EngineLimitation.SYSTEM_MANAGED_HTTP_VERSION),
    )

    override suspend fun execute(
        spec: PreparedRequestSpec,
        sink: MetricsSink,
        onWarmupFinished: () -> Unit,
        stopSignal: StopSignal,
    ) {
        val maxConnections = when (val mode = spec.spec.mode) {
            is LoadMode.ClosedLoop -> mode.concurrency
            is LoadMode.OpenLoop -> mode.maxConcurrency
        }
        val nsUrl = NSURL.URLWithString(spec.spec.url)
            ?: throw IllegalArgumentException("Invalid URL for NSURLSession: ${spec.spec.url}")

        val requestTimeoutSec = spec.spec.http.requestTimeoutMs.toDouble() / MS_PER_SECOND.toDouble()
        val mutableRequest = NSMutableURLRequest.requestWithURL(
            URL = nsUrl,
            cachePolicy = NSURLRequestReloadIgnoringLocalCacheData,
            timeoutInterval = requestTimeoutSec,
        )
        mutableRequest.setHTTPMethod(spec.spec.method.name)
        for ([name, value] in spec.normalizedHeaders) {
            if (!name.equals("content-length", ignoreCase = true)) {
                mutableRequest.setValue(value = value, forHTTPHeaderField = name)
            }
        }
        if (spec.bodyBytes.isNotEmpty()) {
            val data = spec.bodyBytes.usePinned { pinned ->
                NSData.dataWithBytes(bytes = pinned.addressOf(0), length = spec.bodyBytes.size.toULong())
            }
            mutableRequest.setHTTPBody(data)
        }
        val requestTemplate: NSURLRequest = mutableRequest

        val config = NSURLSessionConfiguration.ephemeralSessionConfiguration
        config.HTTPMaximumConnectionsPerHost = maxConnections.toLong()
        config.requestCachePolicy = NSURLRequestReloadIgnoringLocalCacheData
        config.URLCache = null
        config.HTTPCookieStorage = null
        config.HTTPShouldSetCookies = false
        config.timeoutIntervalForRequest = requestTimeoutSec
        config.timeoutIntervalForResource = requestTimeoutSec

        val delegate = DarwinSessionDelegate(
            followRedirects = spec.spec.http.followRedirects,
            allowInsecureTls = spec.spec.http.allowInsecureTls,
            sink = sink,
        )
        val session = NSURLSession.sessionWithConfiguration(
            configuration = config,
            delegate = delegate,
            delegateQueue = null,
        )

        val warmupActive = AtomicBoolean(spec.spec.warmupMs > 0L)
        try {
            CoroutineLoadRunner.execute(
                spec = spec,
                sink = sink,
                onWarmupFinished = {
                    warmupActive.store(false)
                    onWarmupFinished()
                },
                stopSignal = stopSignal,
            ) {
                executeDarwinRequest(
                    session = session,
                    requestTemplate = requestTemplate,
                    stopSignal = stopSignal,
                    startedDuringWarmup = warmupActive.load(),
                )
            }
        } finally {
            // Breaks the NSURLSession -> delegate retain cycle and aborts any lingering tasks.
            session.invalidateAndCancel()
        }
    }

    private suspend fun executeDarwinRequest(
        session: NSURLSession,
        requestTemplate: NSURLRequest,
        stopSignal: StopSignal,
        startedDuringWarmup: Boolean,
    ): SingleRequestOutcome = suspendCancellableCoroutine { cont ->
        val task = session.dataTaskWithRequest(requestTemplate) { data, response, error ->
            if (!cont.isActive) return@dataTaskWithRequest
            if (error != null) {
                if (stopSignal.isStopped) {
                    cont.resumeWithException(CancellationException("Load test stopped"))
                } else {
                    cont.resume(
                        SingleRequestOutcome(
                            statusCode = 0,
                            bodyBytesRead = data?.length?.toLong() ?: 0L,
                            errorKind = error.toRequestErrorKind(),
                        )
                    )
                }
                return@dataTaskWithRequest
            }
            val httpResponse = response as? NSHTTPURLResponse
            val statusCode = httpResponse?.statusCode?.toInt() ?: 0
            val bytesRead = data?.length?.toLong() ?: 0L
            cont.resume(SingleRequestOutcome(statusCode = statusCode, bodyBytesRead = bytesRead))
        }
        if (startedDuringWarmup) {
            task.taskDescription = WARMUP_TASK_TAG
        }
        cont.invokeOnCancellation {
            task.cancel()
        }
        task.resume()
    }

    private fun NSError.toRequestErrorKind(): RequestErrorKind = when (code) {
        NSURLErrorTimedOut -> RequestErrorKind.REQUEST_TIMEOUT
        NSURLErrorCannotConnectToHost -> RequestErrorKind.CONNECTION_REFUSED
        NSURLErrorNetworkConnectionLost, NSURLErrorNotConnectedToInternet -> RequestErrorKind.CONNECTION_RESET
        NSURLErrorCannotFindHost, NSURLErrorDNSLookupFailed -> RequestErrorKind.DNS_ERROR
        NSURLErrorBadServerResponse -> RequestErrorKind.PROTOCOL_ERROR
        NSURLErrorSecureConnectionFailed,
        NSURLErrorServerCertificateHasBadDate,
        NSURLErrorServerCertificateUntrusted,
        NSURLErrorServerCertificateHasUnknownRoot,
        NSURLErrorServerCertificateNotYetValid,
        NSURLErrorClientCertificateRejected,
        NSURLErrorClientCertificateRequired,
        -> RequestErrorKind.TLS_ERROR
        else -> RequestErrorKind.OTHER
    }
}

internal actual fun createPlatformLoadDriver(): LoadDriver = IosPlatformLoadDriver()

@OptIn(ExperimentalForeignApi::class)
private class DarwinSessionDelegate(
    private val followRedirects: Boolean,
    private val allowInsecureTls: Boolean,
    private val sink: MetricsSink,
) : NSObject(), NSURLSessionTaskDelegateProtocol {
    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        didFinishCollectingMetrics: NSURLSessionTaskMetrics,
    ) {
        if (task.taskDescription == WARMUP_TASK_TAG) return
        var totalWireBytes = 0L
        for (item in didFinishCollectingMetrics.transactionMetrics) {
            val tx = item as? NSURLSessionTaskTransactionMetrics ?: continue
            val headerBytes = tx.countOfResponseHeaderBytesReceived
            val bodyBytes = tx.countOfResponseBodyBytesReceived
            if (headerBytes > 0L) totalWireBytes += headerBytes
            if (bodyBytes > 0L) totalWireBytes += bodyBytes
        }
        if (totalWireBytes > 0L) {
            sink.onWireBytesRead(totalWireBytes)
        }
    }

    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        willPerformHTTPRedirection: NSHTTPURLResponse,
        newRequest: NSURLRequest,
        completionHandler: (NSURLRequest?) -> Unit,
    ) {
        completionHandler(if (followRedirects) newRequest else null)
    }

    override fun URLSession(
        session: NSURLSession,
        task: NSURLSessionTask,
        didReceiveChallenge: NSURLAuthenticationChallenge,
        completionHandler: (NSURLSessionAuthChallengeDisposition, NSURLCredential?) -> Unit,
    ) {
        val protectionSpace = didReceiveChallenge.protectionSpace
        if (allowInsecureTls && protectionSpace.authenticationMethod == NSURLAuthenticationMethodServerTrust) {
            val serverTrust = protectionSpace.serverTrust
            if (serverTrust != null) {
                completionHandler(
                    NSURLSessionAuthChallengeUseCredential,
                    NSURLCredential.credentialForTrust(serverTrust),
                )
            } else {
                completionHandler(NSURLSessionAuthChallengeCancelAuthenticationChallenge, null)
            }
        } else {
            completionHandler(NSURLSessionAuthChallengePerformDefaultHandling, null)
        }
    }
}
