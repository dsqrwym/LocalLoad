package org.dsqrwym.localload.engine

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.dsqrwym.localload.engine.capabilities.EngineLimitation
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.capabilities.currentEngineCapabilities
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpOptions
import org.dsqrwym.localload.engine.config.LoadMode
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.config.StopCondition
import org.dsqrwym.localload.engine.config.ValidationResult
import org.dsqrwym.localload.engine.session.LoadTestSession
import org.dsqrwym.localload.engine.session.SessionState
import platform.darwin.inet_addr
import platform.posix.AF_INET
import platform.posix.SHUT_RDWR
import platform.posix.SOCK_STREAM
import platform.posix.SOL_SOCKET
import platform.posix.SO_REUSEADDR
import platform.posix.accept
import platform.posix.bind
import platform.posix.close
import platform.posix.getsockname
import platform.posix.listen
import platform.posix.recv
import platform.posix.send
import platform.posix.setsockopt
import platform.posix.shutdown
import platform.posix.sockaddr
import platform.posix.sockaddr_in
import platform.posix.socket
import platform.posix.socklen_tVar
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class IosDarwinLoadDriverTest {
    private fun runSession(spec: LoadTestSpec): SessionState = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val session = assertIs<ValidationResult.Valid<LoadTestSession>>(
                LoadTestSession.create(spec, scope)
            ).value
            session.start()
            session.awaitCompletion()
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun exposesDarwinCapabilities() {
        val caps = currentEngineCapabilities()
        assertEquals("Darwin NSURLSession", caps.engineName)
        assertTrue(caps.supportsKeepAlive)
        assertTrue(caps.supportsCompressionControl)
        assertTrue(caps.supportsHttp2)
        assertTrue(caps.supportsInsecureTls)
        assertTrue(caps.supportsExactConcurrency)
        assertTrue(caps.supportsWireByteCounts)
        assertEquals(listOf(EngineLimitation.SYSTEM_MANAGED_HTTP_VERSION), caps.limitations)
    }

    @Test
    fun executesGetAndHeadRequestsWithWireAndBodyBytes() {
        val payload = "ios-darwin-loopback-ok".encodeToByteArray() // 22 bytes
        PosixLoopbackHttpServer(payload).use { server ->
            val getResult = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/ping",
                        mode = LoadMode.ClosedLoop(concurrency = 4),
                        stopCondition = StopCondition.TotalRequests(30L),
                    )
                )
            )
            assertEquals(30L, getResult.report.successCount)
            assertEquals(0L, getResult.report.errorCount)
            assertEquals(30L * payload.size.toLong(), getResult.report.totalBodyBytesRead)
            assertTrue(
                (getResult.report.totalWireBytesRead ?: 0L) > getResult.report.totalBodyBytesRead,
                "Expected Darwin wire bytes > body bytes: wire=${getResult.report.totalWireBytesRead}, body=${getResult.report.totalBodyBytesRead}",
            )

            val headResult = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/head",
                        method = HttpMethod.HEAD,
                        mode = LoadMode.ClosedLoop(concurrency = 2),
                        stopCondition = StopCondition.TotalRequests(10L),
                    )
                )
            )
            assertEquals(10L, headResult.report.successCount)
            assertEquals(0L, headResult.report.totalBodyBytesRead)
            assertTrue(
                (headResult.report.totalWireBytesRead ?: 0L) > 0L,
                "Expected Darwin HEAD wire bytes > 0, got ${headResult.report.totalWireBytesRead}",
            )
        }
    }

    @Test
    fun mapsConnectionRefusedErrorCleanly() {
        val closedPort = allocateAndCloseEphemeralPort()
        val refused = assertIs<SessionState.Completed>(
            runSession(
                LoadTestSpec(
                    url = "http://127.0.0.1:$closedPort/",
                    mode = LoadMode.ClosedLoop(concurrency = 1),
                    stopCondition = StopCondition.TotalRequests(3L),
                    http = HttpOptions(connectTimeoutMs = 1_000L, requestTimeoutMs = 2_000L),
                )
            )
        )
        assertTrue(
            (refused.report.errorCounts[RequestErrorKind.CONNECTION_REFUSED] ?: 0L) >= 1L,
            "Expected CONNECTION_REFUSED, got ${refused.report.errorCounts}",
        )
    }
}

private fun swapUInt16Bytes(value: Int): Int =
    ((value and 0xFF) shl 8) or ((value ushr 8) and 0xFF)

@OptIn(ExperimentalForeignApi::class)
private fun allocateAndCloseEphemeralPort(): Int = memScoped {
    val fd = socket(AF_INET, SOCK_STREAM, 0)
    check(fd >= 0) { "socket() failed" }
    try {
        val addr = alloc<sockaddr_in>()
        addr.sin_len = sizeOf<sockaddr_in>().toUByte()
        addr.sin_family = AF_INET.convert()
        addr.sin_port = 0u
        addr.sin_addr.s_addr = inet_addr("127.0.0.1")
        check(bind(fd, addr.ptr.reinterpret<sockaddr>(), sizeOf<sockaddr_in>().convert()) == 0) {
            "bind() failed"
        }
        val boundLen = alloc<socklen_tVar>()
        boundLen.value = sizeOf<sockaddr_in>().convert()
        check(getsockname(fd, addr.ptr.reinterpret<sockaddr>(), boundLen.ptr) == 0) {
            "getsockname() failed"
        }
        swapUInt16Bytes(addr.sin_port.toInt())
    } finally {
        close(fd)
    }
}

@OptIn(ExperimentalForeignApi::class, ExperimentalAtomicApi::class)
private class PosixLoopbackHttpServer(
    private val payload: ByteArray,
) : AutoCloseable {
    private val running = AtomicBoolean(true)
    private val serverScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val serverFd: Int
    val baseUrl: String

    private val getResponseBytes: ByteArray = (
        "HTTP/1.1 200 OK\r\n" +
            "Content-Type: text/plain\r\n" +
            "Content-Length: ${payload.size}\r\n" +
            "Connection: close\r\n\r\n"
        ).encodeToByteArray() + payload

    private val headResponseBytes: ByteArray = (
        "HTTP/1.1 200 OK\r\n" +
            "Content-Type: text/plain\r\n" +
            "Content-Length: ${payload.size}\r\n" +
            "Connection: close\r\n\r\n"
        ).encodeToByteArray()

    init {
        serverFd = socket(AF_INET, SOCK_STREAM, 0)
        check(serverFd >= 0) { "socket() failed" }

        val port = memScoped {
            val reuse = alloc<IntVar>()
            reuse.value = 1
            setsockopt(serverFd, SOL_SOCKET, SO_REUSEADDR, reuse.ptr, sizeOf<IntVar>().convert())

            val addr = alloc<sockaddr_in>()
            addr.sin_len = sizeOf<sockaddr_in>().toUByte()
            addr.sin_family = AF_INET.convert()
            addr.sin_port = 0u
            addr.sin_addr.s_addr = inet_addr("127.0.0.1")

            check(bind(serverFd, addr.ptr.reinterpret<sockaddr>(), sizeOf<sockaddr_in>().convert()) == 0) {
                "bind() failed"
            }
            check(listen(serverFd, 64) == 0) {
                "listen() failed"
            }
            val boundLen = alloc<socklen_tVar>()
            boundLen.value = sizeOf<sockaddr_in>().convert()
            check(getsockname(serverFd, addr.ptr.reinterpret<sockaddr>(), boundLen.ptr) == 0) {
                "getsockname() failed"
            }
            swapUInt16Bytes(addr.sin_port.toInt())
        }

        baseUrl = "http://127.0.0.1:$port"

        serverScope.launch {
            while (running.load()) {
                val clientFd = accept(serverFd, null, null)
                if (clientFd < 0) {
                    if (!running.load()) break
                    continue
                }
                launch {
                    handleClient(clientFd)
                }
            }
        }
    }

    private fun handleClient(clientFd: Int) {
        try {
            val reqBuf = ByteArray(2_048)
            val nRead = reqBuf.usePinned { pinned ->
                recv(clientFd, pinned.addressOf(0), reqBuf.size.convert(), 0).toInt()
            }
            if (nRead <= 0) return
            val isHead = reqBuf.copyOf(minOf(nRead, 5)).decodeToString().startsWith("HEAD ")
            val resp = if (isHead) headResponseBytes else getResponseBytes
            var offset = 0
            resp.usePinned { pinned ->
                while (offset < resp.size) {
                    val sent = send(
                        clientFd,
                        pinned.addressOf(offset),
                        (resp.size - offset).convert(),
                        0,
                    ).toInt()
                    if (sent <= 0) break
                    offset += sent
                }
            }
        } finally {
            close(clientFd)
        }
    }

    override fun close() {
        running.store(false)
        shutdown(serverFd, SHUT_RDWR)
        close(serverFd)
        serverScope.cancel()
    }
}
