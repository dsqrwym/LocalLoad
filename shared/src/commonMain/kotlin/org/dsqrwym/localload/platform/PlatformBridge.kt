package org.dsqrwym.localload.platform

import androidx.compose.ui.platform.ClipEntry

interface PlatformBridge {
    val supportsNativeFileDialogs: Boolean
    suspend fun readStorageFile(fileName: String): Result<String?>
    suspend fun writeStorageFile(fileName: String, content: String): Result<Unit>
    suspend fun saveExportFile(suggestedFileName: String, content: String): Result<String?>
    suspend fun pickImportFile(): Result<String?>
}

internal fun String.sanitizeStorageFileName(): String =
    replace('/', '_').replace('\\', '_').replace("..", "_")

expect fun createDefaultPlatformBridge(): PlatformBridge

internal expect fun createPlainTextClipEntry(text: String): ClipEntry
