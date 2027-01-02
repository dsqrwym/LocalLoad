package org.dsqrwym.localload

import kotlinx.coroutines.test.runTest
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.metrics.DistributionStats
import org.dsqrwym.localload.engine.metrics.LatencyStats
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.engine.metrics.PercentilePoint
import org.dsqrwym.localload.format.HumanFormatter
import org.dsqrwym.localload.format.JsonBodyFormatter.expectsJsonBody
import org.dsqrwym.localload.format.JsonBodyFormatter.prettyPrintJsonOrNull
import org.dsqrwym.localload.format.JsonBodyFormatter.validateJsonBody
import org.dsqrwym.localload.format.JsonBodyValidation
import org.dsqrwym.localload.platform.PlatformBridge
import org.dsqrwym.localload.storage.AppLanguage
import org.dsqrwym.localload.storage.AppSettings
import org.dsqrwym.localload.storage.AppThemeMode
import org.dsqrwym.localload.storage.HistoryJsonCodec
import org.dsqrwym.localload.storage.HistoryStore
import org.dsqrwym.localload.storage.PresetStep
import org.dsqrwym.localload.storage.RequestPreset
import org.dsqrwym.localload.storage.SettingsStore
import org.dsqrwym.localload.ui.components.PercentileTailAxis
import org.dsqrwym.localload.viewmodel.HeaderRow
import org.dsqrwym.localload.viewmodel.LoadTestViewModel
import org.dsqrwym.localload.viewmodel.supportsRequestBody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private class InMemoryPlatformBridge : PlatformBridge {
    private val store = mutableMapOf<String, String>()
    override val supportsNativeFileDialogs: Boolean = false
    override suspend fun readStorageFile(fileName: String): Result<String?> = Result.success(store[fileName])
    override suspend fun writeStorageFile(fileName: String, content: String): Result<Unit> {
        store[fileName] = content
        return Result.success(Unit)
    }
    override suspend fun saveExportFile(suggestedFileName: String, content: String): Result<String?> = Result.success(null)
    override suspend fun pickImportFile(): Result<String?> = Result.success(null)
}

class JsonCodecAndHistoryStoreTest {
    @Test
    fun historyJsonCodecRoundTripsSettingsAndRejectsMalformedJson() {
        val encoded = HistoryJsonCodec.encodeSettings(AppSettings(AppThemeMode.DARK, AppLanguage.ZH))
        assertEquals(AppSettings(AppThemeMode.DARK, AppLanguage.ZH), HistoryJsonCodec.decodeSettings(encoded).getOrThrow())

        // Strict v1 schema: unknown enums, nulls, and partial presets fail explicitly without legacy coercion.
        assertTrue(HistoryJsonCodec.decodeSettings("""{"themeMode":"UNKNOWN","language":"FR"}""").isFailure)
        assertTrue(HistoryJsonCodec.decodeSettings("""{"themeMode":null,"language":null}""").isFailure)
        assertTrue(
            HistoryJsonCodec.decodePresets(
                """{"presets":[{"id":"p-partial","name":"Partial","url":"http://127.0.0.1/"}]}"""
            ).isFailure
        )

        assertTrue(HistoryJsonCodec.decodeSettings("{broken json").isFailure)
        assertTrue(HistoryJsonCodec.decodeSettings("""{"themeMode":"DARK"} trailing""").isFailure)
    }

    @Test
    fun jsonBodyFormatterValidatesOffsetsAndPrettyPrints() {
        assertEquals(JsonBodyValidation.Empty, "   ".validateJsonBody())
        assertEquals(JsonBodyValidation.Valid, """{"a":1,"b":[true,false]}""".validateJsonBody())

        val invalid = assertIs<JsonBodyValidation.Invalid>("""{"a": }""".validateJsonBody())
        assertTrue(invalid.detail.isNotBlank())
        assertTrue("offset" in invalid.detail.lowercase(), "Expected offset in error detail: ${invalid.detail}")

        val formatted = """{"a":1,"b":[true,false]}""".prettyPrintJsonOrNull()
        assertEquals(
            "{\n    \"a\": 1,\n    \"b\": [\n        true,\n        false\n    ]\n}",
            formatted,
        )
        assertNull("""{"a": }""".prettyPrintJsonOrNull())
        assertNull("".prettyPrintJsonOrNull())

        assertTrue(emptyList<HeaderRow>().expectsJsonBody())
        assertTrue(listOf(HeaderRow(1L, "Content-Type", "application/json; charset=utf-8")).expectsJsonBody())
        assertFalse(listOf(HeaderRow(1L, "Content-Type", "text/plain")).expectsJsonBody())
    }

    @Test
    fun historyJsonCodecRoundTripsPresetsWithEscapedCharacters() {
        val preset = RequestPreset(
            id = "p-1",
            name = "Quoted \"line1\"\n\t\u00e9",
            label = "baseline-v2",
            url = "http://127.0.0.1:8080/api",
            method = HttpMethod.POST,
            headers = listOf("X-Note" to "hello\n\"world\"\\tab\t\u00e9"),
            bodyText = "{\n  \"msg\": \"caf\u00e9\"\n}",
            modeOption = "OPEN_STEP",
            concurrency = 16,
            targetRps = 200.0,
            rampStartRps = 20.0,
            rampTargetRps = 300.0,
            rampUpSec = 15L,
            steps = listOf(PresetStep(atSec = 0L, rps = 50.0), PresetStep(atSec = 10L, rps = 180.5)),
            maxConcurrency = 64,
            stopOption = "DURATION",
            durationSec = 10L,
            totalRequests = 1_000L,
            warmupSec = 1L,
            httpVersion = HttpVersion.HTTP_2,
            keepAlive = true,
            compression = true,
            followRedirects = false,
            allowInsecureTls = false,
            pipeliningFactor = 1,
            ioThreads = 6,
            connectTimeoutMs = 3_000L,
            requestTimeoutMs = 10_000L,
            autoStopOnError = true,
            maxErrorRatePct = 2.5,
        )
        val encoded = HistoryJsonCodec.encodePresets(listOf(preset))
        val decoded = HistoryJsonCodec.decodePresets(encoded).getOrThrow()
        assertEquals(listOf(preset), decoded)
    }

    @Test
    fun settingsStorePersistsThemeAndLanguage() = runTest {
        val bridge = InMemoryPlatformBridge()
        val settingsStore = SettingsStore(bridge)
        assertEquals(AppSettings(AppThemeMode.SYSTEM, AppLanguage.SYSTEM), settingsStore.loadSettings().getOrThrow())

        val updated = AppSettings(themeMode = AppThemeMode.DARK, language = AppLanguage.ES)
        settingsStore.saveSettings(updated).getOrThrow()
        assertEquals(updated, settingsStore.loadSettings().getOrThrow())
    }

    @Test
    fun historyImportRejectsCorruptHistogramPayload() = runTest {
        val bridge = InMemoryPlatformBridge()
        val historyStore = HistoryStore(bridge) { 1_000L }
        val corruptReport = LoadTestReport(
            id = "bad-1",
            label = "corrupt",
            startedAtEpochMs = 1_000L,
            elapsedMs = 1_000L,
            url = "http://127.0.0.1:8080/",
            method = HttpMethod.GET,
            httpVersionUsed = HttpVersion.HTTP_1_1,
            engineName = "Test",
            coCorrected = false,
            totalRequests = 10L,
            successCount = 10L,
            errorCount = 0L,
            successRate = 1.0,
            errorRate = 0.0,
            totalWireBytesRead = null,
            totalBodyBytesRead = 100L,
            latency = LatencyStats(1L, 10L, 5.0, 1.0, 5L, 6L, 7L, 8L, 9L, 10L),
            rps = DistributionStats(10L, 10L, 10.0, 0.0, 10L, 10L, 10L, 10L),
            wireBytesPerSec = null,
            bodyBytesPerSec = DistributionStats(100L, 100L, 100.0, 0.0, 100L, 100L, 100L, 100L),
            statusCounts = mapOf(200 to 10L),
            errorCounts = mapOf(RequestErrorKind.OTHER to 0L),
            histogramV2Base64 = "NOT_A_VALID_HDR_HISTOGRAM!!!",
        )
        val raw = HistoryJsonCodec.encodeSingleReport(corruptReport, savedAtEpochMs = 1_000L)
        assertTrue(historyStore.importJson(emptyList(), raw).isFailure)
    }

    @Test
    fun humanFormatterHandlesUnitsNullWireAndDeltas() {
        assertEquals("500.00 µs", HumanFormatter.formatLatencyNs(500_000.0))
        assertEquals("12.35 ms", HumanFormatter.formatLatencyNs(12_345_678.0))
        assertEquals("2.50 s", HumanFormatter.formatLatencyNs(2_500_000_000.0))
        assertEquals("—", HumanFormatter.formatBytesPerSec(null))
        assertEquals("1.50 KB/s", HumanFormatter.formatBytesPerSec(1_536.0))
        assertEquals("12,345", HumanFormatter.formatRps(12_345.2))
        assertEquals("42.5", HumanFormatter.formatRps(42.5))
        assertEquals("+12.3%", HumanFormatter.formatDeltaPercent(12.34))
        assertEquals("-4.5%", HumanFormatter.formatDeltaPercent(-4.5))
        assertEquals("N/A", HumanFormatter.formatDeltaPercent(null))
        assertNull(HumanFormatter.formatBytes(null).takeUnless { it == "—" })
        assertTrue(Regex("""\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}""").matches(HumanFormatter.formatTimestamp(1_700_000_000_000L)))
    }

    @Test
    fun numericSanitizersClampAndFilterInvalidInput() {
        assertEquals("1", LoadTestViewModel.sanitizeIntInput("0", 1, 100_000))
        assertEquals("100000", LoadTestViewModel.sanitizeIntInput("999999", 1, 100_000))
        assertEquals("42", LoadTestViewModel.sanitizeIntInput("a4b2c", 1, 100_000))
        assertEquals("", LoadTestViewModel.sanitizeIntInput("abc", 1, 100_000))
        assertEquals("64", LoadTestViewModel.sanitizeIntInput("999", 1, 64))
        assertEquals("86400", LoadTestViewModel.sanitizeLongInput("99999999999999999999999", 1L, 86_400L))
        assertEquals("100", LoadTestViewModel.sanitizeDecimalInput("150", 0.0, 100.0))
        assertEquals("12.34", LoadTestViewModel.sanitizeDecimalInput("12.3.4", 0.0, 100.0))
        assertEquals("0.", LoadTestViewModel.sanitizeDecimalInput("0.", 0.1, 10_000_000.0))
    }

    @Test
    fun httpMethodBodySupportMatchesSpec() {
        assertFalse(HttpMethod.GET.supportsRequestBody())
        assertFalse(HttpMethod.HEAD.supportsRequestBody())
        assertFalse(HttpMethod.OPTIONS.supportsRequestBody())
        assertTrue(HttpMethod.POST.supportsRequestBody())
        assertTrue(HttpMethod.PUT.supportsRequestBody())
        assertTrue(HttpMethod.PATCH.supportsRequestBody())
        assertTrue(HttpMethod.DELETE.supportsRequestBody())
    }

    @Test
    fun percentileTailAxisMapsAndAlignsLogarithmicPercentiles() {
        assertEquals(0.0, PercentileTailAxis.percentileToTailX(0.0), 1e-9)
        assertEquals(0.3010299956639812, PercentileTailAxis.percentileToTailX(50.0), 1e-6)
        assertEquals(1.0, PercentileTailAxis.percentileToTailX(90.0), 1e-6)
        assertEquals(2.0, PercentileTailAxis.percentileToTailX(99.0), 1e-6)
        assertEquals(3.0, PercentileTailAxis.percentileToTailX(99.9), 1e-6)

        assertEquals("0%", PercentileTailAxis.formatTailX(0.0))
        assertEquals("50%", PercentileTailAxis.formatTailX(PercentileTailAxis.percentileToTailX(50.0)))
        assertEquals("90%", PercentileTailAxis.formatTailX(1.0))
        assertEquals("99%", PercentileTailAxis.formatTailX(2.0))
        assertEquals("99.9%", PercentileTailAxis.formatTailX(3.0))

        val shortSeries = listOf(
            PercentilePoint(0.0, 1_000_000L, 1L),
            PercentilePoint(50.0, 2_000_000L, 5L),
            PercentilePoint(99.0, 5_000_000L, 10L),
            PercentilePoint(100.0, 5_000_000L, 10L),
        )
        val longSeries = listOf(
            PercentilePoint(0.0, 1_000_000L, 1L),
            PercentilePoint(25.0, 1_500_000L, 25L),
            PercentilePoint(50.0, 2_500_000L, 50L),
            PercentilePoint(75.0, 3_000_000L, 75L),
            PercentilePoint(90.0, 4_000_000L, 90L),
            PercentilePoint(99.0, 8_000_000L, 99L),
            PercentilePoint(100.0, 8_000_000L, 100L),
        )
        val mappedShort = PercentileTailAxis.mapSeriesPoints(shortSeries)
        val mappedLong = PercentileTailAxis.mapSeriesPoints(longSeries)
        // Duplicate 100% synthetic point is stripped so curves stop at the true resolved tail.
        assertEquals(3, mappedShort.size)
        assertEquals(6, mappedLong.size)
        // Both P50 and P99 share identical X coordinates despite different series lengths.
        assertEquals(mappedShort[1].first, mappedLong[2].first, 1e-9)
        assertEquals(mappedShort[2].first, mappedLong[5].first, 1e-9)
    }
}
