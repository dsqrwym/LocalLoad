package org.dsqrwym.localload.platform

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.*

@OptIn(ExperimentalForeignApi::class)
private class IosPlatformBridge : PlatformBridge {
    private val storageDirPath: String by lazy {
        val docs = NSSearchPathForDirectoriesInDomains(
            directory = NSDocumentDirectory,
            domainMask = NSUserDomainMask,
            expandTilde = true,
        ).firstOrNull() as? String ?: ""
        "$docs/localload"
    }

    override val supportsNativeFileDialogs: Boolean = false

    override suspend fun readStorageFile(fileName: String): Result<String?> = runCatching {
        val path = "$storageDirPath/${fileName.sanitizeStorageFileName()}"
        if (!NSFileManager.defaultManager.fileExistsAtPath(path)) return@runCatching null
        NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null)
    }

    @OptIn(BetaInteropApi::class)
    override suspend fun writeStorageFile(fileName: String, content: String): Result<Unit> = runCatching {
        val fm = NSFileManager.defaultManager
        if (!fm.fileExistsAtPath(storageDirPath)) {
            fm.createDirectoryAtPath(
                path = storageDirPath,
                withIntermediateDirectories = true,
                attributes = null,
                error = null,
            )
        }
        val path = "$storageDirPath/${fileName.sanitizeStorageFileName()}"
        val nsString = NSString.create(string = content)
        val ok = nsString.writeToFile(path, atomically = true, encoding = NSUTF8StringEncoding, error = null)
        check(ok) { "Failed to write file: $path" }
    }

    override suspend fun saveExportFile(suggestedFileName: String, content: String): Result<String?> =
        Result.success(null)

    override suspend fun pickImportFile(): Result<String?> =
        Result.success(null)
}

actual fun createDefaultPlatformBridge(): PlatformBridge = IosPlatformBridge()

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun createPlainTextClipEntry(text: String): ClipEntry =
    ClipEntry.withPlainText(text)
