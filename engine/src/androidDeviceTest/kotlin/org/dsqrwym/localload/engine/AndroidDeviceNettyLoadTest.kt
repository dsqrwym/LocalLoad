package org.dsqrwym.localload.engine

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import io.netty.bootstrap.ServerBootstrap
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.channel.Channel
import io.netty.channel.ChannelFutureListener
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInitializer
import io.netty.channel.ChannelOption
import io.netty.channel.SimpleChannelInboundHandler
import io.netty.channel.nio.NioEventLoopGroup
import io.netty.channel.socket.SocketChannel
import io.netty.channel.socket.nio.NioServerSocketChannel
import io.netty.handler.codec.http.DefaultFullHttpResponse
import io.netty.handler.codec.http.FullHttpRequest
import io.netty.handler.codec.http.HttpHeaderNames
import io.netty.handler.codec.http.HttpHeaderValues
import io.netty.handler.codec.http.HttpMethod as NettyHttpMethod
import io.netty.handler.codec.http.HttpObjectAggregator
import io.netty.handler.codec.http.HttpResponseStatus
import io.netty.handler.codec.http.HttpServerCodec
import io.netty.handler.codec.http.HttpUtil
import io.netty.handler.codec.http.HttpVersion as NettyHttpVersion
import io.netty.handler.codec.http2.DefaultHttp2Headers
import io.netty.handler.codec.http2.Http2ConnectionHandler
import io.netty.handler.codec.http2.Http2ConnectionHandlerBuilder
import io.netty.handler.codec.http2.Http2EventAdapter
import io.netty.handler.codec.http2.Http2Headers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.dsqrwym.localload.engine.capabilities.currentEngineCapabilities
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpOptions
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.config.LoadMode
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.config.StopCondition
import org.dsqrwym.localload.engine.config.ValidationResult
import org.dsqrwym.localload.engine.session.LoadTestSession
import org.dsqrwym.localload.engine.session.SessionState
import java.net.InetSocketAddress
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AndroidDeviceNettyLoadTest {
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

    private fun logBench(line: String) {
        Log.i(TAG, line)
        println(line)
    }

    private fun formatSummary(label: String, completed: SessionState.Completed): String {
        val r = completed.report
        val sec = r.elapsedMs.coerceAtLeast(1L) / 1_000.0
        val rps = r.totalRequests.toDouble() / sec
        val wireMb = ((r.totalWireBytesRead ?: 0L).toDouble() / 1_048_576.0) / sec
        val bodyMb = (r.totalBodyBytesRead.toDouble() / 1_048_576.0) / sec
        val wirePerReq = if (r.totalRequests > 0L) (r.totalWireBytesRead ?: 0L).toDouble() / r.totalRequests else 0.0
        val bodyPerReq = if (r.totalRequests > 0L) r.totalBodyBytesRead.toDouble() / r.totalRequests else 0.0
        return String.format(
            Locale.ROOT,
            "ANDROID_BENCH[%s]: engine=%s elapsed=%dms req=%d err=%d rps=%.0f wire=%.1fB/req(%.2fMB/s) body=%.1fB/req(%.2fMB/s) p50=%.2fms p95=%.2fms p99=%.2fms max=%.2fms",
            label,
            r.engineName,
            r.elapsedMs,
            r.totalRequests,
            r.errorCount,
            rps,
            wirePerReq,
            wireMb,
            bodyPerReq,
            bodyMb,
            r.latency.p50Ns / 1e6,
            r.latency.p95Ns / 1e6,
            r.latency.p99Ns / 1e6,
            r.latency.maxNs / 1e6,
        )
    }

    @Test
    fun runsHttp11AndHttp2LoopbackOnAndroidArt() {
        val caps = currentEngineCapabilities()
        assertEquals("Netty 4 (Android / NIO)", caps.engineName)
        assertTrue(caps.supportsWireByteCounts)

        val payload = "android-art-loopback!!".encodeToByteArray() // 22 bytes
        DeviceLoopbackServer(payload = payload).use { server ->
            val h1 = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/ping",
                        mode = LoadMode.ClosedLoop(concurrency = 16),
                        stopCondition = StopCondition.TotalRequests(200L),
                    )
                )
            )
            assertEquals(0L, h1.report.errorCount)
            assertEquals(200L * payload.size.toLong(), h1.report.totalBodyBytesRead)
            assertTrue((h1.report.totalWireBytesRead ?: 0L) > h1.report.totalBodyBytesRead)
            assertTrue(h1.report.latency.p50Ns > 0L)

            val head = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/head",
                        method = HttpMethod.HEAD,
                        mode = LoadMode.ClosedLoop(concurrency = 4),
                        stopCondition = StopCondition.TotalRequests(20L),
                    )
                )
            )
            assertEquals(0L, head.report.errorCount)
            assertEquals(0L, head.report.totalBodyBytesRead)
            assertTrue((head.report.totalWireBytesRead ?: 0L) > 0L)

            val benchCases = listOf(
                Triple("loopback-c32-p1", 32, 1),
                Triple("loopback-c32-p4", 32, 4),
            )
            for ([label, conc, pipe] in benchCases) {
                val res = assertIs<SessionState.Completed>(
                    runSession(
                        LoadTestSpec(
                            url = "${server.baseUrl}/bench",
                            mode = LoadMode.ClosedLoop(concurrency = conc),
                            warmupMs = 500L,
                            stopCondition = StopCondition.Duration(3_000L),
                            http = HttpOptions(keepAlive = true, pipeliningFactor = pipe),
                        )
                    )
                )
                assertEquals(0L, res.report.errorCount)
                logBench(formatSummary(label, res))
            }
        }

        DeviceLoopbackServer(payload = payload, enableHttp2 = true).use { h2Server ->
            val h2 = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${h2Server.baseUrl}/h2",
                        mode = LoadMode.ClosedLoop(concurrency = 4),
                        stopCondition = StopCondition.TotalRequests(100L),
                        http = HttpOptions(version = HttpVersion.HTTP_2, pipeliningFactor = 4),
                    )
                )
            )
            assertEquals(0L, h2.report.errorCount)
            assertEquals(100L * payload.size.toLong(), h2.report.totalBodyBytesRead)
            assertTrue((h2.report.totalWireBytesRead ?: 0L) > h2.report.totalBodyBytesRead)
            logBench(formatSummary("loopback-h2c-c4-s4", h2))
        }
    }

    @Test
    fun runsOptionalTargetUrlBenchmarkWhenConfigured() {
        val targetUrl = InstrumentationRegistry.getArguments().getString("localload.targetUrl")
        if (targetUrl.isNullOrBlank()) return

        val cases = listOf(
            Triple("target-c32-p1", 32, 1),
            Triple("target-c100-p1", 100, 1),
            Triple("target-c100-p10", 100, 10),
        )
        for ([label, conc, pipe] in cases) {
            val res = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = targetUrl,
                        mode = LoadMode.ClosedLoop(concurrency = conc),
                        warmupMs = 500L,
                        stopCondition = StopCondition.Duration(5_000L),
                        http = HttpOptions(keepAlive = true, pipeliningFactor = pipe),
                    )
                )
            )
            logBench(formatSummary(label, res))
        }
    }

    private companion object {
        const val TAG = "LocalLoadBench"
    }
}

private class DeviceLoopbackServer(
    private val payload: ByteArray,
    private val enableHttp2: Boolean = false,
) : AutoCloseable {
    private val boss = NioEventLoopGroup(1)
    private val workers = NioEventLoopGroup(2)
    private val serverChannel: Channel
    val baseUrl: String

    init {
        val bootstrap = ServerBootstrap()
            .group(boss, workers)
            .channel(NioServerSocketChannel::class.java)
            .childOption(ChannelOption.TCP_NODELAY, true)
            .childHandler(object : ChannelInitializer<SocketChannel>() {
                override fun initChannel(ch: SocketChannel) {
                    val p = ch.pipeline()
                    if (enableHttp2) {
                        p.addLast(createH2Handler())
                    } else {
                        p.addLast(HttpServerCodec())
                        p.addLast(HttpObjectAggregator(65_536))
                        p.addLast(object : SimpleChannelInboundHandler<FullHttpRequest>() {
                            override fun channelRead0(ctx: ChannelHandlerContext, req: FullHttpRequest) {
                                val keepAlive = HttpUtil.isKeepAlive(req)
                                val body = if (req.method() == NettyHttpMethod.HEAD) {
                                    Unpooled.EMPTY_BUFFER
                                } else {
                                    Unpooled.wrappedBuffer(payload)
                                }
                                val resp = DefaultFullHttpResponse(NettyHttpVersion.HTTP_1_1, HttpResponseStatus.OK, body)
                                resp.headers().setInt(HttpHeaderNames.CONTENT_LENGTH, payload.size)
                                resp.headers().set(HttpHeaderNames.CONTENT_TYPE, HttpHeaderValues.TEXT_PLAIN)
                                if (keepAlive) {
                                    resp.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.KEEP_ALIVE)
                                }
                                val fut = ctx.writeAndFlush(resp)
                                if (!keepAlive) fut.addListener(ChannelFutureListener.CLOSE)
                            }
                        })
                    }
                }
            })

        serverChannel = bootstrap.bind("127.0.0.1", 0).syncUninterruptibly().channel()
        val port = (serverChannel.localAddress() as InetSocketAddress).port
        baseUrl = "http://127.0.0.1:$port"
    }

    private fun createH2Handler(): Http2ConnectionHandler = Http2ConnectionHandlerBuilder()
        .frameListener(object : Http2EventAdapter() {
            override fun onHeadersRead(
                ctx: ChannelHandlerContext,
                streamId: Int,
                headers: Http2Headers,
                streamDependency: Int,
                weight: Short,
                exclusive: Boolean,
                padding: Int,
                endStream: Boolean,
            ) {
                onHeadersRead(ctx, streamId, headers, padding, endStream)
            }

            override fun onHeadersRead(
                ctx: ChannelHandlerContext,
                streamId: Int,
                headers: Http2Headers,
                padding: Int,
                endStream: Boolean,
            ) {
                if (endStream) writeH2Response(ctx, streamId)
            }

            override fun onDataRead(
                ctx: ChannelHandlerContext,
                streamId: Int,
                data: ByteBuf,
                padding: Int,
                endOfStream: Boolean,
            ): Int {
                val consumed = data.readableBytes() + padding
                if (endOfStream) writeH2Response(ctx, streamId)
                return consumed
            }

            private fun writeH2Response(ctx: ChannelHandlerContext, streamId: Int) {
                val respHeaders = DefaultHttp2Headers()
                    .status(HttpResponseStatus.OK.codeAsText())
                    .set("content-type", "text/plain")
                    .setInt("content-length", payload.size)
                val connHandler = ctx.handler() as Http2ConnectionHandler
                connHandler.encoder().writeHeaders(ctx, streamId, respHeaders, 0, false, ctx.voidPromise())
                connHandler.encoder().writeData(
                    ctx,
                    streamId,
                    Unpooled.wrappedBuffer(payload),
                    0,
                    true,
                    ctx.voidPromise(),
                )
                ctx.flush()
            }
        })
        .build()

    override fun close() {
        serverChannel.close().syncUninterruptibly()
        boss.shutdownGracefully(0, 2, TimeUnit.SECONDS).syncUninterruptibly()
        workers.shutdownGracefully(0, 2, TimeUnit.SECONDS).syncUninterruptibly()
    }
}
