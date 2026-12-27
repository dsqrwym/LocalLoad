package org.dsqrwym.localload.platform

import androidx.compose.ui.platform.ClipEntry

internal actual fun createPlainTextClipEntry(text: String): ClipEntry =
    ClipEntry.withPlainText(text)
