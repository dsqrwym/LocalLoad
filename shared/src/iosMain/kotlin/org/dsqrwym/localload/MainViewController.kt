package org.dsqrwym.localload

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.window.ComposeUIViewController
import org.dsqrwym.localload.di.AppContainer
import org.dsqrwym.localload.storage.AppThemeMode
import platform.UIKit.UIColor
import platform.UIKit.UIUserInterfaceStyle
import platform.UIKit.UIViewController

fun MainViewController(): UIViewController {
    val container = AppContainer()
    var controllerRef: UIViewController? = null
    val controller = ComposeUIViewController {
        val uiState by container.viewModel.uiState.collectAsState()
        val systemDark = isSystemInDarkTheme()
        val isDark = when (uiState.themeMode) {
            AppThemeMode.SYSTEM -> systemDark
            AppThemeMode.DARK -> true
            AppThemeMode.LIGHT -> false
        }
        LaunchedEffect(uiState.themeMode, isDark) {
            val vc = controllerRef ?: return@LaunchedEffect
            vc.overrideUserInterfaceStyle = when (uiState.themeMode) {
                AppThemeMode.SYSTEM -> UIUserInterfaceStyle.UIUserInterfaceStyleUnspecified
                AppThemeMode.LIGHT -> UIUserInterfaceStyle.UIUserInterfaceStyleLight
                AppThemeMode.DARK -> UIUserInterfaceStyle.UIUserInterfaceStyleDark
            }
            vc.view.backgroundColor = if (isDark) {
                UIColor(red = 0.125, green = 0.125, blue = 0.125, alpha = 1.0)
            } else {
                UIColor(red = 0.953, green = 0.953, blue = 0.953, alpha = 1.0)
            }
            vc.setNeedsStatusBarAppearanceUpdate()
        }
        App(container = container)
    }
    controllerRef = controller
    return controller
}
