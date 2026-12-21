package org.dsqrwym.localload.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import platform.Foundation.NSLocale
import platform.Foundation.NSUserDefaults
import platform.Foundation.preferredLanguages

private val initialIosLanguages: List<*> = NSLocale.preferredLanguages

@Composable
actual fun ProvideAppLocale(
    languageTag: String?,
    content: @Composable () -> Unit,
) {
    val defaults = NSUserDefaults.standardUserDefaults
    if (languageTag.isNullOrBlank()) {
        defaults.setObject(initialIosLanguages, forKey = "AppleLanguages")
    } else {
        defaults.setObject(listOf(languageTag), forKey = "AppleLanguages")
    }
    key(languageTag) {
        content()
    }
}
