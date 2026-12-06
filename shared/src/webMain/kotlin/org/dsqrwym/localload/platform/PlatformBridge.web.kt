package org.dsqrwym.localload.platform

internal expect fun webLocalStorageGet(key: String): String?
internal expect fun webLocalStorageSet(key: String, value: String)

private class WebPlatformBridge : PlatformBridge {
    override val supportsNativeFileDialogs: Boolean = false

    override suspend fun readStorageFile(fileName: String): Result<String?> = runCatching {
        webLocalStorageGet("localload:$fileName")
    }

    override suspend fun writeStorageFile(fileName: String, content: String): Result<Unit> = runCatching {
        webLocalStorageSet("localload:$fileName", content)
    }

    override suspend fun saveExportFile(suggestedFileName: String, content: String): Result<String?> =
        Result.success(null)

    override suspend fun pickImportFile(): Result<String?> =
        Result.success(null)
}

actual fun createDefaultPlatformBridge(): PlatformBridge = WebPlatformBridge()
