package org.dsqrwym.localload

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.dsqrwym.localload.di.AppContainer
import org.dsqrwym.localload.engine.session.SessionState
import org.dsqrwym.localload.platform.PlatformBridge
import org.dsqrwym.localload.storage.AppLanguage
import org.dsqrwym.localload.storage.AppThemeMode
import org.dsqrwym.localload.viewmodel.ExportFormat
import org.dsqrwym.localload.viewmodel.StopConditionOption
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private class TestMemoryBridge : PlatformBridge {
    val files = mutableMapOf<String, String>()
    override val supportsNativeFileDialogs: Boolean = false
    override suspend fun readStorageFile(fileName: String): Result<String?> = Result.success(files[fileName])
    override suspend fun writeStorageFile(fileName: String, content: String): Result<Unit> {
        files[fileName] = content
        return Result.success(Unit)
    }
    override suspend fun saveExportFile(suggestedFileName: String, content: String): Result<String?> = Result.success(null)
    override suspend fun pickImportFile(): Result<String?> = Result.success(null)
}

class LoadTestViewModelIntegrationTest {
    @Test
    fun endToEndRunnerHistoryDiffExportImportAndSettings() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val body = "fluent-mvp-response-ok".encodeToByteArray()
        server.createContext("/api") { ex ->
            ex.responseHeaders.add("Content-Type", "text/plain")
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        val url = "http://127.0.0.1:${server.address.port}/api"

        val bridge = TestMemoryBridge()
        val container = AppContainer(platformBridge = bridge)
        try {
            val vm = container.viewModel

            // 1. Invalid URL rejected cleanly
            vm.updateUrl("ftp://invalid-url")
            vm.startTest()
            assertTrue(vm.uiState.value.form.fieldErrors.containsKey("url"))

            // 2. First valid run (baseline)
            vm.updateUrl(url)
            vm.updateLabel("run-1")
            vm.updateConcurrency("4")
            vm.updateStopOption(StopConditionOption.TOTAL_REQUESTS)
            vm.updateTotalRequests("40")
            vm.startTest()
            awaitCompleted(container)

            val firstReport = assertNotNull(vm.uiState.value.activeReport)
            assertEquals(40L, firstReport.successCount)
            assertEquals(40L * body.size.toLong(), firstReport.totalBodyBytesRead)
            assertTrue((firstReport.totalWireBytesRead ?: 0L) > firstReport.totalBodyBytesRead)
            delay(100L)
            assertEquals(1, vm.uiState.value.history.size)

            // 3. Set baseline and run second test
            vm.setBaseline(firstReport.id)
            vm.updateLabel("run-2")
            vm.updateTotalRequests("60")
            vm.startTest()
            awaitCompleted(container)
            delay(150L)

            val secondReport = assertNotNull(vm.uiState.value.activeReport)
            assertEquals(60L, secondReport.successCount)
            assertEquals(2, vm.uiState.value.history.size)
            val diff = assertNotNull(vm.uiState.value.activeDiff)
            assertEquals(firstReport.id, diff.baselineId)
            assertEquals(secondReport.id, diff.currentId)
            assertNotNull(diff.avgWireBytesPerSec)

            // 4. Exports and JSON round-trip import
            val hgrm = vm.buildExportContent(secondReport, ExportFormat.HGRM)
            assertTrue(hgrm.contains("Percentile"))
            val csv = vm.buildExportContent(secondReport, ExportFormat.CSV)
            assertTrue(csv.startsWith("\"Value\",\"Percentile\""))
            val json = vm.buildExportContent(secondReport, ExportFormat.JSON)
            vm.deleteHistoryEntry(secondReport.id)
            delay(100L)
            assertEquals(1, vm.uiState.value.history.size)
            vm.importHistoryJson(json)
            delay(100L)
            assertEquals(2, vm.uiState.value.history.size)

            // 5. Theme & Language persistence
            vm.setThemeMode(AppThemeMode.DARK)
            vm.setLanguage(AppLanguage.ZH)
            delay(100L)
            assertEquals(AppThemeMode.DARK, vm.uiState.value.themeMode)
            assertEquals(AppLanguage.ZH, vm.uiState.value.language)
            assertTrue(bridge.files["settings.json"]?.contains("DARK") == true)
            assertTrue(bridge.files["settings.json"]?.contains("ZH") == true)
        } finally {
            container.close()
            server.stop(0)
        }
    }

    private suspend fun awaitCompleted(container: AppContainer) {
        val deadline = System.currentTimeMillis() + 15_000L
        while (System.currentTimeMillis() < deadline) {
            when (val s = container.viewModel.uiState.value.sessionState) {
                is SessionState.Completed -> return
                is SessionState.Failed -> error("Session failed unexpectedly: ${s.message}")
                is SessionState.Cancelled -> error("Session cancelled unexpectedly")
                else -> delay(25L)
            }
        }
        error("Timed out waiting for session completion")
    }
}
