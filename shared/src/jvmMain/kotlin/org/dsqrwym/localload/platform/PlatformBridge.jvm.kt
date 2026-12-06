package org.dsqrwym.localload.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.swing.SwingUtilities

private class JvmPlatformBridge : PlatformBridge {
    private val storageDir: File = File(System.getProperty("user.home"), ".localload")

    override val supportsNativeFileDialogs: Boolean = true

    override suspend fun readStorageFile(fileName: String): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(storageDir, sanitizeFileName(fileName))
            if (!file.exists()) null else file.readText(Charsets.UTF_8)
        }
    }

    override suspend fun writeStorageFile(fileName: String, content: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            if (!storageDir.exists()) storageDir.mkdirs()
            val target = File(storageDir, sanitizeFileName(fileName))
            val tmp = File(storageDir, "${sanitizeFileName(fileName)}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            try {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: Exception) {
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            Unit
        }
    }

    override suspend fun saveExportFile(suggestedFileName: String, content: String): Result<String?> =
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

    override suspend fun pickImportFile(): Result<String?> = withContext(Dispatchers.IO) {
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

    private fun sanitizeFileName(name: String): String =
        name.replace('/', '_').replace('\\', '_').replace("..", "_")
}

actual fun createDefaultPlatformBridge(): PlatformBridge = JvmPlatformBridge()
