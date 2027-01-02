package org.dsqrwym.localload.platform

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.awt.datatransfer.StringSelection
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.SwingUtilities

private class JvmPlatformBridge : PlatformBridge {
    private val storageDir: File = File(System.getProperty("user.home"), ".localload")
    private val writeMutex = Mutex()
    private val dialogOpen = AtomicBoolean(false)

    override val supportsNativeFileDialogs: Boolean = true

    override suspend fun readStorageFile(fileName: String): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(storageDir, fileName.sanitizeStorageFileName())
            if (!file.exists()) null else file.readText(Charsets.UTF_8)
        }
    }

    override suspend fun writeStorageFile(fileName: String, content: String): Result<Unit> = writeMutex.withLock {
        withContext(Dispatchers.IO) {
            runCatching {
                if (!storageDir.exists()) storageDir.mkdirs()
                val safeName = fileName.sanitizeStorageFileName()
                val target = File(storageDir, safeName)
                val tmp = File(storageDir, "$safeName.tmp")
                tmp.writeText(content, Charsets.UTF_8)
                try {
                    Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: Exception) {
                    Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                Unit
            }
        }
    }

    override suspend fun saveExportFile(suggestedFileName: String, content: String): Result<String?> {
        if (!dialogOpen.compareAndSet(false, true)) return Result.success(null)
        return try {
            withContext(Dispatchers.IO) {
                runCatching {
                    var selectedPath: String? = null
                    SwingUtilities.invokeAndWait {
                        val dialog = FileDialog(null as Frame?, "Export", FileDialog.SAVE)
                        dialog.file = suggestedFileName
                        dialog.isVisible = true
                        val dir = dialog.directory
                        val file = dialog.file
                        if (dir != null && file != null) {
                            selectedPath = File(dir, file).absolutePath
                        }
                        dialog.dispose()
                    }
                    val path = selectedPath ?: return@runCatching null
                    File(path).writeText(content, Charsets.UTF_8)
                    path
                }
            }
        } finally {
            dialogOpen.set(false)
        }
    }

    override suspend fun pickImportFile(): Result<String?> {
        if (!dialogOpen.compareAndSet(false, true)) return Result.success(null)
        return try {
            withContext(Dispatchers.IO) {
                runCatching {
                    var selectedPath: String? = null
                    SwingUtilities.invokeAndWait {
                        val dialog = FileDialog(null as Frame?, "Import", FileDialog.LOAD)
                        dialog.isVisible = true
                        val dir = dialog.directory
                        val file = dialog.file
                        if (dir != null && file != null) {
                            selectedPath = File(dir, file).absolutePath
                        }
                        dialog.dispose()
                    }
                    val path = selectedPath ?: return@runCatching null
                    File(path).readText(Charsets.UTF_8)
                }
            }
        } finally {
            dialogOpen.set(false)
        }
    }
}

actual fun createDefaultPlatformBridge(): PlatformBridge = JvmPlatformBridge()

@OptIn(ExperimentalComposeUiApi::class)
internal actual fun createPlainTextClipEntry(text: String): ClipEntry =
    ClipEntry(StringSelection(text))
