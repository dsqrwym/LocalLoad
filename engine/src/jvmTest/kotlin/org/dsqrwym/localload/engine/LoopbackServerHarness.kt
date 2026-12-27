package org.dsqrwym.localload.engine

import io.netty.bootstrap.ServerBootstrap
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.channel.*
import io.netty.channel.nio.NioEventLoopGroup
import io.netty.channel.socket.SocketChannel
import io.netty.channel.socket.nio.NioServerSocketChannel
import io.netty.handler.codec.http.*
import io.netty.handler.codec.http2.*
import io.netty.handler.ssl.*
import io.netty.util.collection.IntObjectHashMap
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import javax.net.ssl.KeyManagerFactory

/**
 * 本地 Netty 4 HTTP/1.1 & HTTP/2 (+ 可选 TLS / ALPN) Loopback Mock Server。
 */
internal class LoopbackServerHarness(
    private val responsePayload: ByteArray = "ok".encodeToByteArray(),
    private val status: HttpResponseStatus = HttpResponseStatus.OK,
    private val responseDelayMs: Long = 0L,
    useTls: Boolean = false,
    private val enableHttp2: Boolean = false,
    workerThreads: Int = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(2, 4),
) : AutoCloseable {
    private val bossGroup = NioEventLoopGroup(1)
    private val workerGroup = NioEventLoopGroup(workerThreads)
    private val rawSharedPayload: ByteBuf = Unpooled.directBuffer(responsePayload.size).writeBytes(responsePayload)
    private val sharedPayload: ByteBuf = Unpooled.unreleasableBuffer(rawSharedPayload)
    private val gzippedPayload: ByteArray = gzipBytes(responsePayload)
    private val redirectedBody: ByteArray = "redirected-ok".encodeToByteArray()
    private val fastH1KeepAliveHeaders: HttpHeaders = DefaultHttpHeadersFactory.headersFactory()
        .withValidation(false)
        .newHeaders()
        .set(HttpHeaderNames.CONTENT_TYPE, "text/plain; charset=utf-8")
        .setInt(HttpHeaderNames.CONTENT_LENGTH, responsePayload.size)
        .set(HttpHeaderNames.CONNECTION, HttpHeaderValues.KEEP_ALIVE)
    private val fastH1CloseHeaders: HttpHeaders = DefaultHttpHeadersFactory.headersFactory()
        .withValidation(false)
        .newHeaders()
        .set(HttpHeaderNames.CONTENT_TYPE, "text/plain; charset=utf-8")
        .setInt(HttpHeaderNames.CONTENT_LENGTH, responsePayload.size)
        .set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE)
    private val fastH2OkHeaders: Http2Headers = ReadOnlyHttp2Headers.serverHeaders(
        false,
        status.codeAsText(),
        io.netty.util.AsciiString.cached("content-type"),
        io.netty.util.AsciiString.cached("text/plain; charset=utf-8"),
        io.netty.util.AsciiString.cached("content-length"),
        io.netty.util.AsciiString.of(responsePayload.size.toString()),
    )
    private val tempKeystorePath: Path?
    private val serverSslContext: SslContext?
    private val serverChannel: Channel

    val port: Int
    val baseUrl: String

    init {
        if (useTls) {
            val [ksPath, sslCtx] = createEphemeralServerSslContext(enableHttp2)
            tempKeystorePath = ksPath
            serverSslContext = sslCtx
        } else {
            tempKeystorePath = null
            serverSslContext = null
        }

        val bootstrap = ServerBootstrap()
            .group(bossGroup, workerGroup)
            .channel(NioServerSocketChannel::class.java)
            .childOption(ChannelOption.TCP_NODELAY, true)
            .childHandler(object : ChannelInitializer<SocketChannel>() {
                override fun initChannel(ch: SocketChannel) {
                    val pipeline = ch.pipeline()
                    if (serverSslContext != null) {
                        pipeline.addLast(serverSslContext.newHandler(ch.alloc()))
                        if (enableHttp2) {
                            pipeline.addLast(object : ApplicationProtocolNegotiationHandler(ApplicationProtocolNames.HTTP_1_1) {
                                override fun configurePipeline(ctx: ChannelHandlerContext, protocol: String) {
                                    if (ApplicationProtocolNames.HTTP_2 == protocol) {
                                        addHttp2Handlers(ctx.pipeline())
                                    } else {
                                        addHttp1Handlers(ctx.pipeline())
                                    }
                                }
                            })
                        } else {
                            addHttp1Handlers(pipeline)
                        }
                    } else if (enableHttp2) {
                        // Cleartext h2c Prior Knowledge.
                        addHttp2Handlers(pipeline)
                        pipeline.addLast(object : ChannelInboundHandlerAdapter() {
                            override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
                                ctx.close()
                            }
                        })
                    } else {
                        addHttp1Handlers(pipeline)
                    }
                }
            })

        serverChannel = bootstrap.bind("127.0.0.1", 0).sync().channel()
        port = (serverChannel.localAddress() as InetSocketAddress).port
        val scheme = if (useTls) "https" else "http"
        baseUrl = "$scheme://127.0.0.1:$port"
    }

    private fun addHttp1Handlers(pipeline: ChannelPipeline) {
        pipeline.addLast(
            HttpRequestDecoder(HttpDecoderConfig().setValidateHeaders(false)),
            HttpResponseEncoder(),
            HttpObjectAggregator(65_536),
            object : SimpleChannelInboundHandler<FullHttpRequest>() {
                private var pendingFlush = false

                override fun channelRead0(ctx: ChannelHandlerContext, msg: FullHttpRequest) {
                    val keepAlive = HttpUtil.isKeepAlive(msg)
                    val uri = msg.uri()
                    val qIdx = uri.indexOf('?')
                    val path = if (qIdx >= 0) uri.substring(0, qIdx) else uri
                    val isFastPath = responseDelayMs == 0L &&
                        path != "/echo" &&
                        path != "/head" &&
                        path != "/gzip" &&
                        path != "/redirect" &&
                        path != "/final" &&
                        path != "/slow"

                    if (isFastPath) {
                        val response = DefaultFullHttpResponse(
                            HttpVersion.HTTP_1_1,
                            status,
                            sharedPayload.duplicate(),
                            if (keepAlive) fastH1KeepAliveHeaders else fastH1CloseHeaders,
                            EmptyHttpHeaders.INSTANCE,
                        )
                        if (keepAlive) {
                            ctx.write(response, ctx.voidPromise())
                            pendingFlush = true
                        } else {
                            ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE)
                        }
                        return
                    }

                    val method = msg.method().name()
                    val reqHeader = msg.headers().get("X-Test") ?: ""
                    val reqBody = if (path == "/echo") {
                        val bytes = ByteArray(msg.content().readableBytes())
                        msg.content().getBytes(msg.content().readerIndex(), bytes)
                        bytes.decodeToString()
                    } else {
                        ""
                    }

                    val sendResponse: () -> Unit = {
                        val response = buildHttp1Response(path, method, reqHeader, reqBody)
                        if (keepAlive) {
                            response.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.KEEP_ALIVE)
                            ctx.writeAndFlush(response)
                        } else {
                            response.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE)
                            ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE)
                        }
                    }

                    if (responseDelayMs > 0L || path == "/slow") {
                        val delay = if (path == "/slow" && responseDelayMs == 0L) 400L else responseDelayMs
                        ctx.executor().schedule(sendResponse, delay, TimeUnit.MILLISECONDS)
                    } else {
                        sendResponse()
                    }
                }

                override fun channelReadComplete(ctx: ChannelHandlerContext) {
                    if (pendingFlush) {
                        pendingFlush = false
                        ctx.flush()
                    }
                    ctx.fireChannelReadComplete()
                }

                override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
                    ctx.close()
                }
            },
        )
    }

    private fun addHttp2Handlers(pipeline: ChannelPipeline) {
        var pendingFlush = false
        pipeline.addLast(createHttp2ServerHandler { pendingFlush = true })
        pipeline.addLast(object : ChannelInboundHandlerAdapter() {
            override fun channelReadComplete(ctx: ChannelHandlerContext) {
                if (pendingFlush) {
                    pendingFlush = false
                    ctx.flush()
                }
                ctx.fireChannelReadComplete()
            }
        })
    }

    private fun createHttp2ServerHandler(markFlushNeeded: () -> Unit): Http2ConnectionHandler {
        val requests = IntObjectHashMap<H2RequestBuffer>()
        lateinit var handler: Http2ConnectionHandler

        val listener = object : Http2EventAdapter() {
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
                val rawPath = headers.path()
                val pathStr = rawPath?.toString() ?: "/"
                val qIdx = pathStr.indexOf('?')
                val path = if (qIdx >= 0) pathStr.substring(0, qIdx) else pathStr
                val method = headers.method()?.toString() ?: "GET"
                val xTest = headers.get("x-test")?.toString() ?: ""
                if (endStream) {
                    sendHttp2Response(ctx, handler, streamId, path, method, xTest, "", markFlushNeeded)
                } else {
                    requests.put(streamId, H2RequestBuffer(path, method, xTest))
                }
            }

            override fun onDataRead(
                ctx: ChannelHandlerContext,
                streamId: Int,
                data: ByteBuf,
                padding: Int,
                endOfStream: Boolean,
            ): Int {
                val consumed = data.readableBytes() + padding
                val req = requests.get(streamId)
                if (req != null) {
                    val bytes = ByteArray(data.readableBytes())
                    data.getBytes(data.readerIndex(), bytes)
                    req.body.write(bytes)
                    if (endOfStream) {
                        requests.remove(streamId)
                        sendHttp2Response(
                            ctx,
                            handler,
                            streamId,
                            req.path,
                            req.method,
                            req.xTest,
                            req.body.toByteArray().decodeToString(),
                            markFlushNeeded,
                        )
                    }
                }
                return consumed
            }
        }

        handler = Http2ConnectionHandlerBuilder()
            .initialSettings(Http2Settings().initialWindowSize(1_048_576))
            .frameListener(listener)
            .build()
        return handler
    }

    private fun sendHttp2Response(
        ctx: ChannelHandlerContext,
        handler: Http2ConnectionHandler,
        streamId: Int,
        path: String,
        method: String,
        xTest: String,
        reqBody: String,
        markFlushNeeded: () -> Unit,
    ) {
        val isDelayed = responseDelayMs > 0L || path == "/slow"
        val isFastPath = !isDelayed && path != "/echo" && path != "/gzip"
        if (isFastPath) {
            val encoder = handler.encoder()
            encoder.writeHeaders(ctx, streamId, fastH2OkHeaders, 0, false, ctx.voidPromise())
            encoder.writeData(ctx, streamId, sharedPayload.retainedDuplicate(), 0, true, ctx.voidPromise())
            markFlushNeeded()
            return
        }

        val writeNow: () -> Unit = {
            val headers = DefaultHttp2Headers(false)
                .status(status.codeAsText())
                .add("content-type", "text/plain; charset=utf-8")
            val bodyBuf: ByteBuf
            when (path) {
                "/echo" -> {
                    val bytes = "$method|$xTest|$reqBody".encodeToByteArray()
                    headers.add("content-length", bytes.size.toString())
                    bodyBuf = Unpooled.wrappedBuffer(bytes)
                }
                "/gzip" -> {
                    headers.add("content-encoding", "gzip")
                    headers.add("content-length", gzippedPayload.size.toString())
                    bodyBuf = Unpooled.wrappedBuffer(gzippedPayload)
                }
                else -> {
                    headers.add("content-length", responsePayload.size.toString())
                    bodyBuf = sharedPayload.retainedDuplicate()
                }
            }
            val encoder = handler.encoder()
            encoder.writeHeaders(ctx, streamId, headers, 0, false, ctx.voidPromise())
            encoder.writeData(ctx, streamId, bodyBuf, 0, true, ctx.voidPromise())
            if (isDelayed) {
                ctx.flush()
            } else {
                markFlushNeeded()
            }
        }

        if (isDelayed) {
            val delay = if (path == "/slow" && responseDelayMs == 0L) 400L else responseDelayMs
            ctx.executor().schedule(writeNow, delay, TimeUnit.MILLISECONDS)
        } else {
            writeNow()
        }
    }

    private fun buildHttp1Response(
        path: String,
        method: String,
        xTestHeader: String,
        reqBody: String,
    ): DefaultFullHttpResponse {
        return when (path) {
            "/echo" -> {
                val payload = "$method|$xTestHeader|$reqBody".encodeToByteArray()
                DefaultFullHttpResponse(
                    HttpVersion.HTTP_1_1,
                    HttpResponseStatus.OK,
                    Unpooled.wrappedBuffer(payload),
                ).apply {
                    headers().set(HttpHeaderNames.CONTENT_TYPE, "text/plain; charset=utf-8")
                    headers().setInt(HttpHeaderNames.CONTENT_LENGTH, payload.size)
                }
            }

            "/head" -> DefaultFullHttpResponse(
                HttpVersion.HTTP_1_1,
                HttpResponseStatus.OK,
                Unpooled.EMPTY_BUFFER,
            ).apply {
                headers().set(HttpHeaderNames.CONTENT_TYPE, "text/plain; charset=utf-8")
                headers().setInt(HttpHeaderNames.CONTENT_LENGTH, 1_024)
            }

            "/gzip" -> DefaultFullHttpResponse(
                HttpVersion.HTTP_1_1,
                HttpResponseStatus.OK,
                Unpooled.wrappedBuffer(gzippedPayload),
            ).apply {
                headers().set(HttpHeaderNames.CONTENT_TYPE, "text/plain; charset=utf-8")
                headers().set(HttpHeaderNames.CONTENT_ENCODING, HttpHeaderValues.GZIP)
                headers().setInt(HttpHeaderNames.CONTENT_LENGTH, gzippedPayload.size)
            }

            "/redirect" -> DefaultFullHttpResponse(
                HttpVersion.HTTP_1_1,
                HttpResponseStatus.FOUND,
                Unpooled.EMPTY_BUFFER,
            ).apply {
                headers().set(HttpHeaderNames.LOCATION, "/final")
                headers().setInt(HttpHeaderNames.CONTENT_LENGTH, 0)
            }

            "/final" -> DefaultFullHttpResponse(
                HttpVersion.HTTP_1_1,
                HttpResponseStatus.OK,
                Unpooled.wrappedBuffer(redirectedBody),
            ).apply {
                headers().set(HttpHeaderNames.CONTENT_TYPE, "text/plain; charset=utf-8")
                headers().setInt(HttpHeaderNames.CONTENT_LENGTH, redirectedBody.size)
            }

            else -> DefaultFullHttpResponse(
                HttpVersion.HTTP_1_1,
                status,
                sharedPayload.duplicate(),
            ).apply {
                headers().set(HttpHeaderNames.CONTENT_TYPE, "text/plain; charset=utf-8")
                headers().setInt(HttpHeaderNames.CONTENT_LENGTH, responsePayload.size)
            }
        }
    }

    override fun close() {
        serverChannel.close().syncUninterruptibly()
        bossGroup.shutdownGracefully(0, 1, TimeUnit.SECONDS).syncUninterruptibly()
        workerGroup.shutdownGracefully(0, 1, TimeUnit.SECONDS).syncUninterruptibly()
        rawSharedPayload.release()
        tempKeystorePath?.let { Files.deleteIfExists(it) }
    }

    private fun gzipBytes(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        GZIPOutputStream(out).use { it.write(input) }
        return out.toByteArray()
    }

    private fun createEphemeralServerSslContext(withAlpnH2: Boolean): Pair<Path, SslContext> {
        val ksPath = Files.createTempFile("localload-test-", ".p12")
        Files.deleteIfExists(ksPath)
        val password = "changeit"
        val keytoolExe = Path.of(
            System.getProperty("java.home"),
            "bin",
            if (System.getProperty("os.name").lowercase().contains("win")) "keytool.exe" else "keytool",
        ).toString()

        val process = ProcessBuilder(
            keytoolExe,
            "-genkeypair",
            "-alias", "localhost",
            "-keyalg", "RSA",
            "-keysize", "2048",
            "-validity", "1",
            "-storetype", "PKCS12",
            "-keystore", ksPath.toString(),
            "-storepass", password,
            "-dname", "CN=localhost",
            "-ext", "SAN=IP:127.0.0.1,DNS:localhost",
        ).redirectErrorStream(true).start()

        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        check(exitCode == 0) { "keytool failed ($exitCode): $output" }

        val keyStore = KeyStore.getInstance("PKCS12")
        Files.newInputStream(ksPath).use { keyStore.load(it, password.toCharArray()) }
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        kmf.init(keyStore, password.toCharArray())
        val builder = SslContextBuilder.forServer(kmf).sslProvider(SslProvider.JDK)
        if (withAlpnH2) {
            builder.applicationProtocolConfig(
                ApplicationProtocolConfig(
                    ApplicationProtocolConfig.Protocol.ALPN,
                    ApplicationProtocolConfig.SelectorFailureBehavior.NO_ADVERTISE,
                    ApplicationProtocolConfig.SelectedListenerFailureBehavior.ACCEPT,
                    ApplicationProtocolNames.HTTP_2,
                    ApplicationProtocolNames.HTTP_1_1,
                )
            )
        }
        return ksPath to builder.build()
    }

    private class H2RequestBuffer(
        val path: String,
        val method: String,
        val xTest: String,
    ) {
        val body = ByteArrayOutputStream()
    }
}
