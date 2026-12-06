package org.dsqrwym.localload.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key

@Composable
actual fun ProvideAppLocale(
    languageTag: String?,
    content: @Composable () -> Unit,
) {
    key(languageTag) {
        content()
    }
}
