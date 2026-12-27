package org.dsqrwym.localload.engine.driver.netty

import io.netty.channel.EventLoopGroup
import io.netty.channel.socket.SocketChannel
import io.netty.handler.ssl.ApplicationProtocolConfig
import io.netty.handler.ssl.ApplicationProtocolNames
import io.netty.handler.ssl.SslContext
import io.netty.handler.ssl.SslContextBuilder
import io.netty.handler.ssl.SslProvider
import io.netty.handler.ssl.util.InsecureTrustManagerFactory
import org.dsqrwym.localload.engine.config.HttpVersion

internal interface ManagedSlot {
    fun start()
    fun dispatchOpenLoop(expectedIntervalNs: Long, startedDuringWarmup: Boolean)
    fun finishWhenIdle()
    fun shutdown()
}

internal interface NettyTransportConfig {
    val engineName: String
    val channelClass: Class<out SocketChannel>

    fun createEventLoopGroup(threadCount: Int): EventLoopGroup

    fun createSslContext(allowInsecureTls: Boolean, httpVersion: HttpVersion): SslContext
}

internal fun buildJdkClientSslContext(
    allowInsecureTls: Boolean,
    httpVersion: HttpVersion,
): SslContext {
    val builder = SslContextBuilder.forClient()
        .sslProvider(SslProvider.JDK)
    when (httpVersion) {
        HttpVersion.HTTP_1_1 -> Unit
        HttpVersion.HTTP_2 -> builder.applicationProtocolConfig(
            ApplicationProtocolConfig(
                ApplicationProtocolConfig.Protocol.ALPN,
                ApplicationProtocolConfig.SelectorFailureBehavior.NO_ADVERTISE,
                ApplicationProtocolConfig.SelectedListenerFailureBehavior.ACCEPT,
                ApplicationProtocolNames.HTTP_2,
            )
        )
        HttpVersion.AUTO -> builder.applicationProtocolConfig(
            ApplicationProtocolConfig(
                ApplicationProtocolConfig.Protocol.ALPN,
                ApplicationProtocolConfig.SelectorFailureBehavior.NO_ADVERTISE,
                ApplicationProtocolConfig.SelectedListenerFailureBehavior.ACCEPT,
                ApplicationProtocolNames.HTTP_2,
                ApplicationProtocolNames.HTTP_1_1,
            )
        )
    }
    if (allowInsecureTls) {
        builder.trustManager(InsecureTrustManagerFactory.INSTANCE)
    }
    return builder.build()
}
