package org.dsqrwym.localload

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import org.dsqrwym.localload.di.AppContainer
import java.awt.Dimension

fun main() {
    val container = AppContainer()
    application {
        val windowState = rememberWindowState(size = DpSize(1280.dp, 840.dp))
        Window(
            onCloseRequest = {
                container.close()
                exitApplication()
            },
            state = windowState,
            title = "LocalLoad",
        ) {
            window.minimumSize = Dimension(920, 640)
            App(container)
        }
    }
}
