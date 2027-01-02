package org.dsqrwym.localload.engine.driver

import io.netty.channel.EventLoopGroup
import io.netty.channel.epoll.Epoll
import io.netty.channel.epoll.EpollEventLoopGroup
import io.netty.channel.epoll.EpollSocketChannel
import io.netty.channel.kqueue.KQueue
import io.netty.channel.kqueue.KQueueEventLoopGroup
import io.netty.channel.kqueue.KQueueSocketChannel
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

private object DesktopNettyTransportConfig : NettyTransportConfig {
    private val useEpoll: Boolean = runCatching { Epoll.isAvailable() }.getOrDefault(false)
    private val useKQueue: Boolean = !useEpoll && runCatching { KQueue.isAvailable() }.getOrDefault(false)

    override val engineName: String = when {
        useEpoll -> "Netty 4 (Desktop / Epoll)"
        useKQueue -> "Netty 4 (Desktop / KQueue)"
        else -> "Netty 4 (Desktop / NIO)"
    }

    override val channelClass: Class<out SocketChannel> = when {
        useEpoll -> EpollSocketChannel::class.java
        useKQueue -> KQueueSocketChannel::class.java
        else -> NioSocketChannel::class.java
    }

    override fun createEventLoopGroup(threadCount: Int): EventLoopGroup = when {
        useEpoll -> EpollEventLoopGroup(threadCount)
        useKQueue -> KQueueEventLoopGroup(threadCount)
        else -> NioEventLoopGroup(threadCount)
    }

    override fun createSslContext(allowInsecureTls: Boolean, httpVersion: HttpVersion): SslContext =
        buildJdkClientSslContext(allowInsecureTls, httpVersion)
}

private class JvmPlatformLoadDriver : LoadDriver {
    private val delegate = NettyLoadDriver(DesktopNettyTransportConfig)

    override val capabilities: EngineCapabilities = EngineCapabilities(
        engineName = DesktopNettyTransportConfig.engineName,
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

internal actual fun createPlatformLoadDriver(): LoadDriver = JvmPlatformLoadDriver()
