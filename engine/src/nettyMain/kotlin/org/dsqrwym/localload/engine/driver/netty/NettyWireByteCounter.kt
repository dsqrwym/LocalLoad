package org.dsqrwym.localload.engine.driver.netty

import io.netty.buffer.ByteBuf
import io.netty.channel.ChannelHandler
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInboundHandlerAdapter
import org.dsqrwym.localload.engine.driver.MetricsSink

/**
 * 零分配入站字节计数器：放在 SslHandler/ALPN 之后、HTTP/1.1 或 HTTP/2 解码器之前，
 * 采集解密后的原始 HTTP 线缆字节（状态行/帧头 + 响应头 + 压缩前/分块响应体）。
 */
@ChannelHandler.Sharable
internal class WireByteCountingHandler(
    private val sink: MetricsSink,
) : ChannelInboundHandlerAdapter() {
    override fun channelRead(ctx: ChannelHandlerContext, msg: Any) {
        if (msg is ByteBuf) {
            val readable = msg.readableBytes()
            if (readable > 0) {
                sink.onWireBytesRead(readable.toLong())
            }
        }
        ctx.fireChannelRead(msg)
    }
}
