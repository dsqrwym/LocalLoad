package org.dsqrwym.localload.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import java.util.Locale

private val initialJvmLocale: Locale = Locale.getDefault()

@Composable
actual fun ProvideAppLocale(
    languageTag: String?,
    content: @Composable () -> Unit,
) {
    val target = if (languageTag.isNullOrBlank()) initialJvmLocale else Locale.forLanguageTag(languageTag)
    if (Locale.getDefault() != target) {
        Locale.setDefault(target)
    }
    key(languageTag) {
        content()
    }
}
