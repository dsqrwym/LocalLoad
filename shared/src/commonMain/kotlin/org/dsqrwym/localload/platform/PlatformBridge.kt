package org.dsqrwym.localload.platform

interface PlatformBridge {
    val supportsNativeFileDialogs: Boolean
    suspend fun readStorageFile(fileName: String): Result<String?>
    suspend fun writeStorageFile(fileName: String, content: String): Result<Unit>
    suspend fun saveExportFile(suggestedFileName: String, content: String): Result<String?>
    suspend fun pickImportFile(): Result<String?>
}

expect fun createDefaultPlatformBridge(): PlatformBridge
