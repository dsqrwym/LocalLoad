package org.dsqrwym.localload

import androidx.compose.ui.window.ComposeViewport
import org.dsqrwym.localload.di.AppContainer

fun main() {
    val container = AppContainer()
    ComposeViewport {
        App(container)
    }
}
