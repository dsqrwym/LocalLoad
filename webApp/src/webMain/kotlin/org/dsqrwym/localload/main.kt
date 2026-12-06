package org.dsqrwym.localload

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import org.dsqrwym.localload.di.AppContainer

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val container = AppContainer()
    ComposeViewport {
        App(container)
    }
}
