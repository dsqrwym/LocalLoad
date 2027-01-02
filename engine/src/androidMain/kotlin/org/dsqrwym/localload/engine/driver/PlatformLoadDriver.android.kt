package org.dsqrwym.localload.engine.driver

import io.netty.channel.EventLoopGroup
import io.netty.channel.nio.NioEventLoopGroup
import io.netty.channel.socket.SocketChannel
import io.netty.channel.socket.nio.NioSocketChannel
import io.netty.handler.ssl.SslContext
import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.config.PreparedRequestSpec
import org.dsqrwym.localload.engine.driver.netty.NettyLoadDriver
import org.dsqrwym.localload.engine.driver.netty.NettyTransportConfig
import org.dsqrwym.localload.engine.driver.netty.buildJdkClientSslContext

private object AndroidNettyTransportConfig : NettyTransportConfig {
    override val engineName: String = "Netty 4 (Android / NIO)"
    override val channelClass: Class<out SocketChannel> = NioSocketChannel::class.java

    override fun createEventLoopGroup(threadCount: Int): EventLoopGroup =
        NioEventLoopGroup(threadCount)

    override fun createSslContext(allowInsecureTls: Boolean, httpVersion: HttpVersion): SslContext =
        buildJdkClientSslContext(allowInsecureTls, httpVersion)
}

private class AndroidPlatformLoadDriver : LoadDriver {
    private val delegate = NettyLoadDriver(AndroidNettyTransportConfig)

    override val capabilities: EngineCapabilities = EngineCapabilities(
        engineName = AndroidNettyTransportConfig.engineName,
        supportsKeepAlive = true,
        supportsCompressionControl = true,
        supportsHttpVersionSelection = true,
        supportsHttp2 = true,
        supportsPipelining = true,
        supportsConnectTimeout = true,
        supportsInsecureTls = true,
        supportsExactConcurrency = true,
        supportsWireByteCounts = true,
        limitations = emptyList(),
    )

    override suspend fun execute(
        spec: PreparedRequestSpec,
        sink: MetricsSink,
        onWarmupFinished: () -> Unit,
        stopSignal: StopSignal,
    ) {
        delegate.execute(spec, sink, onWarmupFinished, stopSignal)
    }
}

internal actual fun createPlatformLoadDriver(): LoadDriver = AndroidPlatformLoadDriver()
