package org.dsqrwym.localload.platform

import androidx.compose.runtime.Composable

@Composable
expect fun ProvideAppLocale(
    languageTag: String?,
    content: @Composable () -> Unit,
)
