package org.dsqrwym.localload.platform

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.writeToFile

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
        val path = "$storageDirPath/${sanitizeFileName(fileName)}"
        if (!NSFileManager.defaultManager.fileExistsAtPath(path)) return@runCatching null
        NSString.stringWithContentsOfFile(path, NSUTF8StringEncoding, null)
    }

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
        val path = "$storageDirPath/${sanitizeFileName(fileName)}"
        val nsString = NSString.create(string = content)
        val ok = nsString.writeToFile(path, atomically = true, encoding = NSUTF8StringEncoding, error = null)
        check(ok) { "Failed to write file: $path" }
    }

    override suspend fun saveExportFile(suggestedFileName: String, content: String): Result<String?> =
        Result.success(null)

    override suspend fun pickImportFile(): Result<String?> =
        Result.success(null)

    private fun sanitizeFileName(name: String): String =
        name.replace('/', '_').replace('\\', '_').replace("..", "_")
}

actual fun createDefaultPlatformBridge(): PlatformBridge = IosPlatformBridge()
