package org.dsqrwym.localload.platform

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

// Captured once at startup so selecting System after a manual override restores the OS locale.
private val initialAndroidLocale: Locale = Locale.getDefault()

private fun syncDefaultLocale(targetLocale: Locale) {
    if (Locale.getDefault() != targetLocale) {
        Locale.setDefault(targetLocale)
    }
}

@Composable
actual fun ProvideAppLocale(
    languageTag: String?,
    content: @Composable () -> Unit,
) {
    val baseContext = LocalContext.current
    val baseConfiguration = LocalConfiguration.current
    val targetLocale = remember(languageTag) {
        val resolved = if (languageTag.isNullOrBlank()) initialAndroidLocale else Locale.forLanguageTag(languageTag)
        // Update synchronously so Compose Resources reads the new locale on the first composed frame.
        syncDefaultLocale(resolved)
        resolved
    }
    val localizedConfiguration = remember(baseConfiguration, targetLocale) {
        Configuration(baseConfiguration).apply {
            setLocale(targetLocale)
            setLayoutDirection(targetLocale)
        }
    }
    val localizedContext = remember(baseContext, localizedConfiguration) {
        baseContext.createConfigurationContext(localizedConfiguration)
    }
    CompositionLocalProvider(
        LocalContext provides localizedContext,
        LocalConfiguration provides localizedConfiguration,
    ) {
        key(languageTag) {
            content()
        }
    }
}
