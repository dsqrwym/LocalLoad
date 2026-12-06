package org.dsqrwym.localload

import androidx.compose.ui.window.ComposeUIViewController
import org.dsqrwym.localload.di.AppContainer

fun MainViewController() = run {
    val container = AppContainer()
    ComposeUIViewController {
        App(container = container)
    }
}
