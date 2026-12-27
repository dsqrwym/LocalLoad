package org.dsqrwym.localload

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.dsqrwym.localload.di.AppContainer
import org.dsqrwym.localload.engine.capabilities.currentEngineCapabilities
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.session.SessionState
import org.dsqrwym.localload.format.HumanFormatter
import org.dsqrwym.localload.platform.PlatformBridge
import org.dsqrwym.localload.storage.*
import org.dsqrwym.localload.viewmodel.*
import java.net.InetSocketAddress
import kotlin.test.*
import kotlin.time.Duration.Companion.milliseconds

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

            (val id, val elapsedMs, val totalRequests, val successCount, val totalWireBytesRead, val totalBodyBytesRead) = assertNotNull(vm.uiState.value.activeReport)
            assertEquals(40L, successCount)
            assertEquals(totalRequests, vm.uiState.value.liveMetrics.totalRequests)
            assertEquals(elapsedMs, vm.uiState.value.liveMetrics.elapsedMs)
            assertEquals(40L * body.size.toLong(), totalBodyBytesRead)
            assertTrue((totalWireBytesRead ?: 0L) > totalBodyBytesRead)
            delay(100L.milliseconds)
            assertEquals(1, vm.uiState.value.history.size)
            val firstSummary = assertNotNull(vm.uiState.value.activeConfigSummary)

            // 3. Set baseline and run second test
            vm.setBaseline(id)
            vm.updateLabel("run-2")
            vm.updateTotalRequests("60")
            vm.startTest()
            awaitCompleted(container)
            delay(150L.milliseconds)

            val secondReport = assertNotNull(vm.uiState.value.activeReport)
            assertEquals(60L, secondReport.successCount)
            assertEquals(2, vm.uiState.value.history.size)
            (val baselineId, val currentId, val avgWireBytesPerSec) = assertNotNull(vm.uiState.value.activeDiff)
            assertEquals(id, baselineId)
            assertEquals(secondReport.id, currentId)
            assertNotNull(avgWireBytesPerSec)

            // 4. Exports and JSON round-trip import
            val hgrm = vm.buildExportContent(secondReport, ExportFormat.HGRM)
            assertTrue(hgrm.contains("Percentile"))
            val csv = vm.buildExportContent(secondReport, ExportFormat.CSV)
            assertTrue(csv.startsWith("\"Value\",\"Percentile\""))
            val json = vm.buildExportContent(secondReport, ExportFormat.JSON)
            val expectedSecondSummary = assertNotNull(vm.uiState.value.activeConfigSummary)
            assertTrue(json.contains(expectedSecondSummary))

            // Verify wrapper, raw array, and bare report JSON import formats + autocannon text table
            val rootObj = Json.parseToJsonElement(json).jsonObject
            val entryObj = rootObj.getValue("entries").jsonArray.first().jsonObject
            assertEquals(secondReport.id, HistoryJsonCodec.decodeHistory("[$entryObj]").getOrThrow().single().report.id)
            val bareReportObj = entryObj.getValue("report").jsonObject
            (val savedAtEpochMs, val configSummary) = HistoryJsonCodec.decodeHistory(bareReportObj.toString()).getOrThrow().single()
            assertEquals(secondReport.startedAtEpochMs, savedAtEpochMs)
            assertNull(configSummary)

            // Duplicate IDs inside a single imported JSON array must be deduplicated so LazyColumn keys never collide.
            val historyStore = HistoryStore(bridge) { 2_000L }
            val [deduped, importedCount] = historyStore.importJson(emptyList(), "[$entryObj,$entryObj]").getOrThrow()
            assertEquals(1, importedCount)
            assertEquals(1, deduped.size)
            assertEquals(secondReport.id, deduped.single().report.id)

            val fullText = HumanFormatter.toAutocannonText(secondReport)
            assertTrue(fullText.contains("┌"))
            assertTrue(fullText.contains("└"))
            assertTrue(fullText.contains("Latency (ms):"))
            assertTrue(fullText.contains("Throughput:"))
            assertTrue(fullText.contains("Wire/Sec"))
            assertTrue(fullText.contains("Body/Sec"))
            assertTrue(fullText.contains("Wire Read      :"))
            assertTrue(fullText.contains("Body Read      :"))
            assertTrue(fullText.contains("200 : 60"))

            val webText = HumanFormatter.toAutocannonText(
                secondReport.copy(totalWireBytesRead = null, wireBytesPerSec = null)
            )
            assertTrue(webText.contains("Body/Sec"))
            assertFalse(webText.contains("Wire/Sec"))
            assertTrue(webText.contains("Wire Read      : N/A"))

            vm.deleteHistoryEntry(secondReport.id)
            delay(100L.milliseconds)
            assertEquals(1, vm.uiState.value.history.size)
            assertEquals(id, vm.uiState.value.activeReport?.id)
            assertEquals(firstSummary, vm.uiState.value.activeConfigSummary)
            vm.importHistoryJson(json)
            delay(100L.milliseconds)
            assertEquals(2, vm.uiState.value.history.size)
            assertEquals(
                expectedSecondSummary,
                vm.uiState.value.history.firstOrNull { it.report.id == secondReport.id }?.configSummary,
            )

            // 5. Theme & Language persistence
            vm.setThemeMode(AppThemeMode.DARK)
            vm.setLanguage(AppLanguage.ZH)
            delay(100L.milliseconds)
            assertEquals(AppThemeMode.DARK, vm.uiState.value.themeMode)
            assertEquals(AppLanguage.ZH, vm.uiState.value.language)
            assertEquals(true, bridge.files["settings.json"]?.contains("DARK"))
            assertEquals(true, bridge.files["settings.json"]?.contains("ZH"))
        } finally {
            container.close()
            server.stop(0)
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun toastAutoDismissesPausesOnHoverAndResetsTimer() = runTest {
        val bridge = TestMemoryBridge()
        val vm = LoadTestViewModel(
            capabilities = currentEngineCapabilities(),
            historyStore = HistoryStore(bridge) { 1_000L },
            settingsStore = SettingsStore(bridge),
            platformBridge = bridge,
            scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler)),
            bannerAutoDismissMs = { 120L },
        )
        try {
            advanceUntilIdle()

            // 1. Auto-dismisses after configured duration
            vm.notifyCopied()
            runCurrent()
            val first = assertNotNull(vm.uiState.value.banner)
            advanceTimeBy(119L.milliseconds)
            runCurrent()
            assertEquals(first.id, vm.uiState.value.banner?.id)
            advanceTimeBy(2L.milliseconds)
            runCurrent()
            assertNull(vm.uiState.value.banner)

            // 2. Hover pause prevents auto-dismiss until resumed
            vm.notifyCopied()
            runCurrent()
            val paused = assertNotNull(vm.uiState.value.banner)
            assertNotEquals(first.id, paused.id)
            vm.setBannerAutoDismissPaused(true)
            advanceTimeBy(500L.milliseconds)
            runCurrent()
            assertEquals(paused.id, vm.uiState.value.banner?.id)
            vm.setBannerAutoDismissPaused(false)
            runCurrent()
            advanceTimeBy(119L.milliseconds)
            runCurrent()
            assertEquals(paused.id, vm.uiState.value.banner?.id)
            advanceTimeBy(2L.milliseconds)
            runCurrent()
            assertNull(vm.uiState.value.banner)

            // 3. New banner increments id and resets timer
            vm.notifyCopied()
            runCurrent()
            val second = assertNotNull(vm.uiState.value.banner)
            advanceTimeBy(70L.milliseconds)
            runCurrent()
            vm.notifyCopied()
            runCurrent()
            val third = assertNotNull(vm.uiState.value.banner)
            assertTrue(third.id > second.id)
            advanceTimeBy(80L.milliseconds)
            runCurrent()
            assertEquals(third.id, vm.uiState.value.banner?.id)
            advanceTimeBy(45L.milliseconds)
            runCurrent()
            assertNull(vm.uiState.value.banner)
        } finally {
            vm.close()
        }
    }

    @Test
    fun contextAwareHttpOptionGuardsClampInapplicableFields() {
        val bridge = TestMemoryBridge()
        val vm = LoadTestViewModel(
            capabilities = currentEngineCapabilities(),
            historyStore = HistoryStore(bridge) { 1_000L },
            settingsStore = SettingsStore(bridge),
            platformBridge = bridge,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
        )
        try {
            // HTTP/1.1 with Keep-Alive OFF forces pipeliningFactor = 1
            vm.updateUrl("http://127.0.0.1:8080/")
            vm.updateHttpVersion(HttpVersion.HTTP_1_1)
            vm.updateKeepAlive(false)
            vm.updatePipelining("8")
            val h1NoKeepAlive = assertNotNull(vm.buildSpecFromForm(vm.uiState.value.form))
            assertFalse(h1NoKeepAlive.http.keepAlive)
            assertEquals(1, h1NoKeepAlive.http.pipeliningFactor)

            // HTTP/1.1 Open-Loop forces pipeliningFactor = 1 even with Keep-Alive ON
            vm.updateKeepAlive(true)
            vm.updateModeOption(LoadModeOption.OPEN_CONSTANT)
            vm.updatePipelining("8")
            val h1OpenLoop = assertNotNull(vm.buildSpecFromForm(vm.uiState.value.form))
            assertEquals(1, h1OpenLoop.http.pipeliningFactor)

            // HTTP/1.1 Closed-Loop + Keep-Alive keeps pipeliningFactor
            vm.updateModeOption(LoadModeOption.CLOSED_LOOP)
            val h1ClosedKeepAlive = assertNotNull(vm.buildSpecFromForm(vm.uiState.value.form))
            assertEquals(8, h1ClosedKeepAlive.http.pipeliningFactor)

            // HTTP/2 keeps max streams in Open-Loop, forces keepAlive=true and followRedirects=false
            vm.updateHttpVersion(HttpVersion.HTTP_2)
            vm.updateKeepAlive(false)
            vm.updateFollowRedirects(true)
            vm.updateModeOption(LoadModeOption.OPEN_CONSTANT)
            vm.updatePipelining("12")
            val h2Spec = assertNotNull(vm.buildSpecFromForm(vm.uiState.value.form))
            assertTrue(h2Spec.http.keepAlive)
            assertFalse(h2Spec.http.followRedirects)
            assertEquals(12, h2Spec.http.pipeliningFactor)

            // AUTO + HTTPS uses the HTTP/2 ALPN slot and must clamp followRedirects to false
            vm.updateHttpVersion(HttpVersion.AUTO)
            vm.updateUrl("https://127.0.0.1:8443/")
            vm.updateFollowRedirects(true)
            val autoHttpsSpec = assertNotNull(vm.buildSpecFromForm(vm.uiState.value.form))
            assertFalse(autoHttpsSpec.http.followRedirects)

            // AUTO + plain HTTP uses HTTP/1.1 and keeps followRedirects enabled
            vm.updateUrl("http://127.0.0.1:8080/")
            vm.updateFollowRedirects(true)
            val autoHttpSpec = assertNotNull(vm.buildSpecFromForm(vm.uiState.value.form))
            assertTrue(autoHttpSpec.http.followRedirects)

            // ioThreads clamps to MAX_IO_THREADS (1024) and appears in config summary when > 0
            vm.updateIoThreads("99999")
            assertEquals("1024", vm.uiState.value.form.ioThreadsText)
            vm.updateIoThreads("6")
            val ioSpec = assertNotNull(vm.buildSpecFromForm(vm.uiState.value.form))
            assertEquals(6, ioSpec.http.ioThreads)
            assertTrue(LoadTestFormMapper.formatConfigSummary(ioSpec).contains("• io=6"))
        } finally {
            vm.close()
        }
    }

    private suspend fun awaitCompleted(container: AppContainer) {
        val deadline = System.currentTimeMillis() + 15_000L
        while (System.currentTimeMillis() < deadline) {
            when (val s = container.viewModel.uiState.value.sessionState) {
                is SessionState.Completed -> return
                is SessionState.Failed -> error("Session failed unexpectedly: ${s.message}")
                is SessionState.Cancelled -> error("Session cancelled unexpectedly")
                else -> delay(25L.milliseconds)
            }
        }
        error("Timed out waiting for session completion")
    }
}
