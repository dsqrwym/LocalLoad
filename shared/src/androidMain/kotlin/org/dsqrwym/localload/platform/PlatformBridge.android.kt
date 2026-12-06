package org.dsqrwym.localload.platform

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private class AndroidPlatformBridge(
    private val storageDir: File,
) : PlatformBridge {
    override val supportsNativeFileDialogs: Boolean = false

    override suspend fun readStorageFile(fileName: String): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(storageDir, sanitizeFileName(fileName))
            if (!file.exists()) null else file.readText(Charsets.UTF_8)
        }
    }

    override suspend fun writeStorageFile(fileName: String, content: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!storageDir.exists()) storageDir.mkdirs()
            val file = File(storageDir, sanitizeFileName(fileName))
            file.writeText(content, Charsets.UTF_8)
        }
    }

    override suspend fun saveExportFile(suggestedFileName: String, content: String): Result<String?> =
        Result.success(null)

    override suspend fun pickImportFile(): Result<String?> =
        Result.success(null)

    private fun sanitizeFileName(name: String): String =
        name.replace('/', '_').replace('\\', '_').replace("..", "_")
}

private class InMemoryPreviewBridge : PlatformBridge {
    private val files = mutableMapOf<String, String>()
    override val supportsNativeFileDialogs: Boolean = false
    override suspend fun readStorageFile(fileName: String): Result<String?> = Result.success(files[fileName])
    override suspend fun writeStorageFile(fileName: String, content: String): Result<Unit> {
        files[fileName] = content
        return Result.success(Unit)
    }
    override suspend fun saveExportFile(suggestedFileName: String, content: String): Result<String?> = Result.success(null)
    override suspend fun pickImportFile(): Result<String?> = Result.success(null)
}

fun createAndroidPlatformBridge(context: Context): PlatformBridge =
    AndroidPlatformBridge(File(context.filesDir, "localload"))

actual fun createDefaultPlatformBridge(): PlatformBridge = InMemoryPreviewBridge()
