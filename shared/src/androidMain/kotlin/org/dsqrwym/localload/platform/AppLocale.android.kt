package org.dsqrwym.localload.platform

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import java.util.Locale

private val initialAndroidLocale: Locale = Locale.getDefault()

@Composable
actual fun ProvideAppLocale(
    languageTag: String?,
    content: @Composable () -> Unit,
) {
    val baseContext = LocalContext.current
    val targetLocale = remember(languageTag) {
        if (languageTag.isNullOrBlank()) initialAndroidLocale else Locale.forLanguageTag(languageTag)
    }
    if (Locale.getDefault() != targetLocale) {
        Locale.setDefault(targetLocale)
    }
    val localizedContext = remember(baseContext, targetLocale) {
        val config = Configuration(baseContext.resources.configuration)
        config.setLocale(targetLocale)
        config.setLayoutDirection(targetLocale)
        baseContext.createConfigurationContext(config)
    }
    CompositionLocalProvider(LocalContext provides localizedContext) {
        key(languageTag) {
            content()
        }
    }
}
