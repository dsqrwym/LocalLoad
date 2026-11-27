package org.dsqrwym.localload.engine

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
import io.netty.handler.codec.http2.Http2ConnectionHandlerBuilder
import io.netty.handler.codec.http2.Http2EventAdapter
import io.netty.handler.codec.http2.Http2Headers
import io.netty.handler.ssl.SslContext
import io.netty.handler.ssl.SslContextBuilder
import io.netty.handler.ssl.SslProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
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
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AndroidNettyLoadDriverTest {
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
    fun exposesAndroidNettyCapabilities() {
        val caps = currentEngineCapabilities()
        assertEquals("Netty 4 (Android / NIO)", caps.engineName)
        assertTrue(caps.supportsWireByteCounts)
        assertTrue(caps.supportsHttp2)
        assertTrue(caps.supportsPipelining)
        assertTrue(caps.supportsKeepAlive)
        assertTrue(caps.limitations.isEmpty())
    }

    @Test
    fun runsHttp11KeepAlivePipeliningAndHeadAgainstLoopbackPort() {
        val payload = "android-host-payload-0123456789".encodeToByteArray()
        HostLoopbackServer(payload = payload).use { server ->
            val keepAlive = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/ping",
                        mode = LoadMode.ClosedLoop(concurrency = 8),
                        stopCondition = StopCondition.TotalRequests(200L),
                        http = HttpOptions(keepAlive = true, pipeliningFactor = 1),
                    )
                )
            )
            assertEquals(200L, keepAlive.report.successCount)
            assertEquals(200L * payload.size.toLong(), keepAlive.report.totalBodyBytesRead)
            assertTrue((keepAlive.report.totalWireBytesRead ?: 0L) > keepAlive.report.totalBodyBytesRead)

            val piped = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/pipe",
                        mode = LoadMode.ClosedLoop(concurrency = 4),
                        stopCondition = StopCondition.TotalRequests(200L),
                        http = HttpOptions(keepAlive = true, pipeliningFactor = 4),
                    )
                )
            )
            assertEquals(200L, piped.report.successCount)
            assertEquals(200L * payload.size.toLong(), piped.report.totalBodyBytesRead)

            val head = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/head",
                        method = HttpMethod.HEAD,
                        mode = LoadMode.ClosedLoop(concurrency = 4),
                        stopCondition = StopCondition.TotalRequests(40L),
                    )
                )
            )
            assertEquals(40L, head.report.successCount)
            assertEquals(0L, head.report.totalBodyBytesRead)
            assertTrue((head.report.totalWireBytesRead ?: 0L) > 0L)
        }
    }

    @Test
    fun runsHttp2AndTlsAgainstLoopbackPort() {
        val h2Payload = "android-h2c-payload".encodeToByteArray()
        HostLoopbackServer(payload = h2Payload, enableHttp2 = true).use { server ->
            val completed = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${server.baseUrl}/h2",
                        mode = LoadMode.ClosedLoop(concurrency = 4),
                        stopCondition = StopCondition.TotalRequests(120L),
                        http = HttpOptions(version = HttpVersion.HTTP_2, pipeliningFactor = 4),
                    )
                )
            )
            assertEquals(120L, completed.report.successCount)
            assertEquals(120L * h2Payload.size.toLong(), completed.report.totalBodyBytesRead)
            assertTrue((completed.report.totalWireBytesRead ?: 0L) > completed.report.totalBodyBytesRead)
        }

        HostLoopbackServer(payload = "android-tls".encodeToByteArray(), useTls = true).use { tlsServer ->
            val rejected = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${tlsServer.baseUrl}/tls",
                        mode = LoadMode.ClosedLoop(concurrency = 2),
                        stopCondition = StopCondition.TotalRequests(4L),
                        http = HttpOptions(allowInsecureTls = false, connectTimeoutMs = 2_000L),
                    )
                )
            )
            assertTrue((rejected.report.errorCounts[RequestErrorKind.TLS_ERROR] ?: 0L) >= 1L)

            val allowed = assertIs<SessionState.Completed>(
                runSession(
                    LoadTestSpec(
                        url = "${tlsServer.baseUrl}/tls",
                        mode = LoadMode.ClosedLoop(concurrency = 2),
                        stopCondition = StopCondition.TotalRequests(20L),
                        http = HttpOptions(allowInsecureTls = true, connectTimeoutMs = 2_000L),
                    )
                )
            )
            assertEquals(20L, allowed.report.successCount)
        }
    }
}

private class HostLoopbackServer(
    private val payload: ByteArray,
    useTls: Boolean = false,
    private val enableHttp2: Boolean = false,
) : AutoCloseable {
    private val boss = NioEventLoopGroup(1)
    private val workers = NioEventLoopGroup(2)
    private val tempKeystorePath: Path?
    private val sslContext: SslContext?
    private val serverChannel: Channel
    val baseUrl: String

    init {
        if (useTls) {
            val (path, ctx) = createSelfSignedSslContext()
            tempKeystorePath = path
            sslContext = ctx
        } else {
            tempKeystorePath = null
            sslContext = null
        }

        val bootstrap = ServerBootstrap()
            .group(boss, workers)
            .channel(NioServerSocketChannel::class.java)
            .childOption(ChannelOption.TCP_NODELAY, true)
            .childHandler(object : ChannelInitializer<SocketChannel>() {
                override fun initChannel(ch: SocketChannel) {
                    val p = ch.pipeline()
                    if (sslContext != null) {
                        p.addLast(sslContext.newHandler(ch.alloc()))
                    }
                    if (enableHttp2) {
                        p.addLast(createH2ServerHandler())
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
        baseUrl = "${if (useTls) "https" else "http"}://127.0.0.1:$port"
    }

    private fun createH2ServerHandler() = Http2ConnectionHandlerBuilder()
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
                val connHandler = ctx.handler() as io.netty.handler.codec.http2.Http2ConnectionHandler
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

    private fun createSelfSignedSslContext(): Pair<Path, SslContext> {
        val ksPath = Files.createTempFile("localload-android-host-ks-", ".p12")
        Files.deleteIfExists(ksPath)
        val pass = "changeit"
        val keytool = Path.of(System.getProperty("java.home"), "bin", "keytool").toString()
        val proc = ProcessBuilder(
            keytool,
            "-genkeypair",
            "-alias", "localload",
            "-keyalg", "RSA",
            "-keysize", "2048",
            "-validity", "1",
            "-storetype", "PKCS12",
            "-keystore", ksPath.toString(),
            "-storepass", pass,
            "-keypass", pass,
            "-dname", "CN=127.0.0.1",
            "-ext", "SAN=IP:127.0.0.1,DNS:localhost",
        ).redirectErrorStream(true).start()
        val exitCode = proc.waitFor()
        check(exitCode == 0) { "keytool failed with exit code $exitCode" }

        val ks = KeyStore.getInstance("PKCS12")
        Files.newInputStream(ksPath).use { ks.load(it, pass.toCharArray()) }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(ks, pass.toCharArray())
        val ctx = SslContextBuilder.forServer(kmf)
            .sslProvider(SslProvider.JDK)
            .build()
        return ksPath to ctx
    }

    override fun close() {
        serverChannel.close().syncUninterruptibly()
        boss.shutdownGracefully(0, 2, TimeUnit.SECONDS).syncUninterruptibly()
        workers.shutdownGracefully(0, 2, TimeUnit.SECONDS).syncUninterruptibly()
        tempKeystorePath?.let { runCatching { Files.deleteIfExists(it) } }
    }
}
