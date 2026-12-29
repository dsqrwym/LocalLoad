package org.dsqrwym.localload

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import org.dsqrwym.localload.di.AppContainer
import org.dsqrwym.localload.engine.session.SessionState
import org.dsqrwym.localload.platform.PlatformBridge
import org.dsqrwym.localload.ui.theme.rememberAppIconPainter
import org.dsqrwym.localload.viewmodel.AppTab
import org.dsqrwym.localload.viewmodel.StopConditionOption
import java.awt.Dimension
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.time.Duration.Companion.milliseconds

private const val AOT_TRAINING_PROP = "compose.aot.training-run"
private const val AOT_TOTAL_TIMEOUT_MS = 12_000L
private const val AOT_RUN_TIMEOUT_MS = 5_000L
private const val AOT_CONCURRENCY = "4"
private const val AOT_TOTAL_REQUESTS = "200"
private val AOT_HTTP_OK_RESPONSE =
    ("HTTP/1.1 200 OK\r\n" +
        "Content-Type: text/plain\r\n" +
        "Content-Length: 2\r\n" +
        "Connection: keep-alive\r\n\r\nok").encodeToByteArray()

fun main() {
    val isAotTrainingRun = System.getProperty(AOT_TRAINING_PROP) == "true"
    val container = if (isAotTrainingRun) {
        AppContainer(platformBridge = AotTrainingNoOpBridge())
    } else {
        AppContainer()
    }
    application {
        val windowState = rememberWindowState(size = DpSize(1280.dp, 840.dp))
        Window(
            onCloseRequest = {
                container.close()
                exitApplication()
            },
            state = windowState,
            title = "LocalLoad",
            icon = rememberAppIconPainter(),
        ) {
            window.minimumSize = Dimension(920, 640)
            val uiState by container.viewModel.uiState.collectAsState()
            SyncDesktopWindowTheme(window = window, themeMode = uiState.themeMode)
            App(container)

            if (isAotTrainingRun) {
                LaunchedEffect(Unit) {
                    try {
                        withTimeoutOrNull(AOT_TOTAL_TIMEOUT_MS.milliseconds) {
                            // Link initial Compose Fluent UI, Skiko, and resources before exercising the engine.
                            withFrameNanos { }
                            withFrameNanos { }

                            AotLoopbackServer().use { server ->
                                val vm = container.viewModel
                                vm.updateUrl("http://127.0.0.1:${server.port}/")
                                vm.updateConcurrency(AOT_CONCURRENCY)
                                vm.updateStopOption(StopConditionOption.TOTAL_REQUESTS)
                                vm.updateTotalRequests(AOT_TOTAL_REQUESTS)
                                vm.startTest()

                                withTimeoutOrNull(AOT_RUN_TIMEOUT_MS.milliseconds) {
                                    vm.uiState.first {
                                        it.sessionState is SessionState.Completed ||
                                            it.sessionState is SessionState.Failed ||
                                            it.sessionState is SessionState.Cancelled
                                    }
                                }

                                vm.selectTab(AppTab.REPORT)
                                withFrameNanos { }
                                withFrameNanos { }
                            }
                        }
                    } finally {
                        container.close()
                        exitApplication()
                    }
                }
            }
        }
    }
}

private class AotTrainingNoOpBridge : PlatformBridge {
    override val supportsNativeFileDialogs: Boolean = false
    override suspend fun readStorageFile(fileName: String): Result<String?> = Result.success(null)
    override suspend fun writeStorageFile(fileName: String, content: String): Result<Unit> = Result.success(Unit)
    override suspend fun saveExportFile(suggestedFileName: String, content: String): Result<String?> = Result.success(null)
    override suspend fun pickImportFile(): Result<String?> = Result.success(null)
}

/**
 * Pure java.base loopback HTTP/1.1 keep-alive server used only during JDK 25 AOT training runs.
 */
private class AotLoopbackServer : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val activeSockets: MutableSet<Socket> = Collections.synchronizedSet(mutableSetOf())
    val port: Int = serverSocket.localPort

    private val acceptThread = Thread(
        {
            while (!closed.get()) {
                val socket = try {
                    serverSocket.accept()
                } catch (_: Throwable) {
                    break
                }
                if (closed.get()) {
                    socket.closeQuietly()
                    break
                }
                activeSockets.add(socket)
                Thread(
                    { handleSocket(socket) },
                    "localload-aot-conn",
                ).apply {
                    isDaemon = true
                    start()
                }
            }
        },
        "localload-aot-accept",
    ).apply {
        isDaemon = true
        start()
    }

    private fun handleSocket(socket: Socket) {
        try {
            socket.tcpNoDelay = true
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()
            while (!closed.get()) {
                if (!readUntilHeadersEnd(input)) break
                output.write(AOT_HTTP_OK_RESPONSE)
                output.flush()
            }
        } catch (_: Throwable) {
            // Connection closed by client or training shutdown.
        } finally {
            activeSockets.remove(socket)
            socket.closeQuietly()
        }
    }

    private fun readUntilHeadersEnd(input: BufferedInputStream): Boolean {
        var matched = 0
        while (true) {
            val b = input.read()
            if (b == -1) return false
            matched = when (matched) {
                0 -> if (b == '\r'.code) 1 else 0
                1 -> if (b == '\n'.code) 2 else if (b == '\r'.code) 1 else 0
                2 -> if (b == '\r'.code) 3 else 0
                3 -> if (b == '\n'.code) return true else if (b == '\r'.code) 1 else 0
                else -> 0
            }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        serverSocket.closeQuietly()
        val snapshot = synchronized(activeSockets) { activeSockets.toList() }
        for (socket in snapshot) {
            socket.closeQuietly()
        }
        acceptThread.join(500L)
    }
}

private fun AutoCloseable.closeQuietly() {
    try {
        close()
    } catch (_: Throwable) {
        // Ignore teardown close errors during AOT training shutdown.
    }
}
