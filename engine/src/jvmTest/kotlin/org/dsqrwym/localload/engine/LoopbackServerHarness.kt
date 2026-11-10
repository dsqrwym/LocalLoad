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
import io.netty.handler.codec.http.HttpObjectAggregator
import io.netty.handler.codec.http.HttpResponseStatus
import io.netty.handler.codec.http.HttpServerCodec
import io.netty.handler.codec.http.HttpUtil
import io.netty.handler.codec.http.HttpVersion
import java.net.InetSocketAddress
import java.util.concurrent.TimeUnit

/**
 * 本地 Netty 4 HTTP/1.1 Loopback Mock Server，专供单测与 M2 吞吐/延迟基准对照使用。
 */
internal class LoopbackServerHarness(
    private val responsePayload: ByteArray = "ok".encodeToByteArray(),
    private val status: HttpResponseStatus = HttpResponseStatus.OK,
    private val responseDelayMs: Long = 0L,
    private val workerThreads: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
) : AutoCloseable {
    private val bossGroup = NioEventLoopGroup(1)
    private val workerGroup = NioEventLoopGroup(workerThreads)
    private val sharedPayload: ByteBuf = Unpooled.unreleasableBuffer(
        Unpooled.directBuffer(responsePayload.size).writeBytes(responsePayload)
    )
    private val serverChannel: Channel

    val port: Int
    val baseUrl: String

    init {
        val bootstrap = ServerBootstrap()
            .group(bossGroup, workerGroup)
            .channel(NioServerSocketChannel::class.java)
            .childOption(ChannelOption.TCP_NODELAY, true)
            .childHandler(object : ChannelInitializer<SocketChannel>() {
                override fun initChannel(ch: SocketChannel) {
                    ch.pipeline().addLast(
                        HttpServerCodec(),
                        HttpObjectAggregator(65_536),
                        object : SimpleChannelInboundHandler<FullHttpRequest>() {
                            override fun channelRead0(ctx: ChannelHandlerContext, msg: FullHttpRequest) {
                                val keepAlive = HttpUtil.isKeepAlive(msg)
                                val sendResponse = {
                                    val response = DefaultFullHttpResponse(
                                        HttpVersion.HTTP_1_1,
                                        status,
                                        sharedPayload.duplicate(),
                                    )
                                    response.headers().set(HttpHeaderNames.CONTENT_TYPE, "text/plain; charset=utf-8")
                                    response.headers().setInt(HttpHeaderNames.CONTENT_LENGTH, responsePayload.size)
                                    if (keepAlive) {
                                        response.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.KEEP_ALIVE)
                                        ctx.writeAndFlush(response)
                                    } else {
                                        response.headers().set(HttpHeaderNames.CONNECTION, HttpHeaderValues.CLOSE)
                                        ctx.writeAndFlush(response).addListener(ChannelFutureListener.CLOSE)
                                    }
                                }
                                if (responseDelayMs > 0L) {
                                    ctx.executor().schedule(sendResponse, responseDelayMs, TimeUnit.MILLISECONDS)
                                } else {
                                    sendResponse()
                                }
                            }

                            override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
                                ctx.close()
                            }
                        },
                    )
                }
            })

        serverChannel = bootstrap.bind("127.0.0.1", 0).sync().channel()
        port = (serverChannel.localAddress() as InetSocketAddress).port
        baseUrl = "http://127.0.0.1:$port"
    }

    override fun close() {
        serverChannel.close().syncUninterruptibly()
        bossGroup.shutdownGracefully(0, 1, TimeUnit.SECONDS).syncUninterruptibly()
        workerGroup.shutdownGracefully(0, 1, TimeUnit.SECONDS).syncUninterruptibly()
    }
}
