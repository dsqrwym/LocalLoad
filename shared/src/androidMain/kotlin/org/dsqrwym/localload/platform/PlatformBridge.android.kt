package org.dsqrwym.localload.platform

import android.content.ClipData
import android.content.Context
import android.util.AtomicFile
import androidx.compose.ui.platform.ClipEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private class AndroidPlatformBridge(
    private val storageDir: File,
) : PlatformBridge {
    private val fileMutex = Mutex()
    override val supportsNativeFileDialogs: Boolean = false

    override suspend fun readStorageFile(fileName: String): Result<String?> = fileMutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                val safeName = fileName.sanitizeStorageFileName()
                val baseFile = File(storageDir, safeName)
                val backupFile = File(storageDir, "$safeName.bak")
                if (!baseFile.exists() && !backupFile.exists()) return@runCatching null
                AtomicFile(baseFile).readFully().decodeToString()
            }
        }
    }

    override suspend fun writeStorageFile(fileName: String, content: String): Result<Unit> = fileMutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                if (!storageDir.exists()) storageDir.mkdirs()
                val atomicFile = AtomicFile(File(storageDir, fileName.sanitizeStorageFileName()))
                val out = atomicFile.startWrite()
                try {
                    out.write(content.encodeToByteArray())
                    atomicFile.finishWrite(out)
                } catch (e: Throwable) {
                    atomicFile.failWrite(out)
                    throw e
                }
            }
        }
    }

    override suspend fun saveExportFile(suggestedFileName: String, content: String): Result<String?> =
        Result.success(null)

    override suspend fun pickImportFile(): Result<String?> =
        Result.success(null)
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

internal actual fun createPlainTextClipEntry(text: String): ClipEntry =
    ClipEntry(ClipData.newPlainText("LocalLoad", text))
