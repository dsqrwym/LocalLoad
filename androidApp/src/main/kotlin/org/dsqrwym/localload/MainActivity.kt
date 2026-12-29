package org.dsqrwym.localload

import android.content.Context
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.tooling.preview.Preview
import io.github.composefluent.background.Mica
import org.dsqrwym.localload.di.AppContainer
import org.dsqrwym.localload.platform.createAndroidPlatformBridge
import org.dsqrwym.localload.storage.AppLanguage
import org.dsqrwym.localload.storage.AppThemeMode
import org.dsqrwym.localload.ui.components.TopCommandBar
import org.dsqrwym.localload.ui.theme.LocalLoadTheme
import org.dsqrwym.localload.viewmodel.AppTab

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = retainOrCreateContainer(applicationContext)

        setContent {
            val uiState by container.viewModel.uiState.collectAsState()
            val systemDark = isSystemInDarkTheme()
            val isDark = when (uiState.themeMode) {
                AppThemeMode.SYSTEM -> systemDark
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
            }
            LaunchedEffect(isDark) {
                val barStyle = if (isDark) {
                    SystemBarStyle.dark(Color.TRANSPARENT)
                } else {
                    SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                }
                enableEdgeToEdge(
                    statusBarStyle = barStyle,
                    navigationBarStyle = barStyle,
                )
            }
            App(container)
        }
    }

    override fun onDestroy() {
        if (isFinishing && !isChangingConfigurations) {
            releaseContainer()
        }
        super.onDestroy()
    }

    private companion object {
        private var retainedContainer: AppContainer? = null

        @Synchronized
        fun retainOrCreateContainer(appContext: Context): AppContainer {
            return retainedContainer ?: AppContainer(
                platformBridge = createAndroidPlatformBridge(appContext),
            ).also { retainedContainer = it }
        }

        @Synchronized
        fun releaseContainer() {
            retainedContainer?.close()
            retainedContainer = null
        }
    }
}

@Preview
@Composable
private fun AppAndroidPreview() {
    LocalLoadTheme(themeMode = AppThemeMode.DARK) {
        Mica(modifier = androidx.compose.ui.Modifier) {
            TopCommandBar(
                selectedTab = AppTab.RUNNER,
                engineName = "Netty 4",
                themeMode = AppThemeMode.DARK,
                language = AppLanguage.EN,
                compact = true,
                onSelectTab = {},
                onThemeChange = {},
                onLanguageChange = {},
            )
        }
    }
}
