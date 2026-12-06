package org.dsqrwym.localload.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import platform.Foundation.NSUserDefaults

@Composable
actual fun ProvideAppLocale(
    languageTag: String?,
    content: @Composable () -> Unit,
) {
    val defaults = NSUserDefaults.standardUserDefaults
    if (languageTag.isNullOrBlank()) {
        defaults.removeObjectForKey("AppleLanguages")
    } else {
        defaults.setObject(listOf(languageTag), forKey = "AppleLanguages")
    }
    key(languageTag) {
        content()
    }
}
