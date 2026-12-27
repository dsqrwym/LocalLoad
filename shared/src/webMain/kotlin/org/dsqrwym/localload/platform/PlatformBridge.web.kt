package org.dsqrwym.localload.platform

import kotlinx.browser.localStorage

private const val STORAGE_KEY_PREFIX = "localload:"

private class WebPlatformBridge : PlatformBridge {
    override val supportsNativeFileDialogs: Boolean = false

    override suspend fun readStorageFile(fileName: String): Result<String?> = runCatching {
        localStorage.getItem("$STORAGE_KEY_PREFIX$fileName")
    }

    override suspend fun writeStorageFile(fileName: String, content: String): Result<Unit> = runCatching {
        localStorage.setItem("$STORAGE_KEY_PREFIX$fileName", content)
    }

    override suspend fun saveExportFile(suggestedFileName: String, content: String): Result<String?> =
        Result.success(null)

    override suspend fun pickImportFile(): Result<String?> =
        Result.success(null)
}

actual fun createDefaultPlatformBridge(): PlatformBridge = WebPlatformBridge()
