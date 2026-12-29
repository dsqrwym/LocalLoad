package org.dsqrwym.localload

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.window.ComposeViewport
import kotlinx.browser.document
import org.dsqrwym.localload.di.AppContainer
import org.dsqrwym.localload.storage.AppThemeMode

private const val DARK_BG_HEX = "#202020"
private const val LIGHT_BG_HEX = "#F3F3F3"

fun main() {
    val container = AppContainer()
    ComposeViewport {
        val uiState by container.viewModel.uiState.collectAsState()
        val systemDark = isSystemInDarkTheme()
        val isDark = when (uiState.themeMode) {
            AppThemeMode.SYSTEM -> systemDark
            AppThemeMode.DARK -> true
            AppThemeMode.LIGHT -> false
        }
        LaunchedEffect(uiState.themeMode, isDark) {
            val colorScheme = when (uiState.themeMode) {
                AppThemeMode.SYSTEM -> "light dark"
                AppThemeMode.LIGHT -> "light"
                AppThemeMode.DARK -> "dark"
            }
            val bgHex = if (isDark) DARK_BG_HEX else LIGHT_BG_HEX
            document.documentElement?.setAttribute("style", "color-scheme: $colorScheme; background-color: $bgHex;")
            document.body?.setAttribute("style", "text-align: center; align-content: center; background-color: $bgHex;")
            document.getElementById("localload-theme-color")?.setAttribute("content", bgHex)
        }
        App(container)
    }
}
