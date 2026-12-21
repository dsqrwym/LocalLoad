package org.dsqrwym.localload.storage

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.EngineConstants
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.metrics.DistributionStats
import org.dsqrwym.localload.engine.metrics.LatencyStats
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.engine.metrics.ReportExporter

object HistoryJsonCodec {
    private const val SCHEMA_VERSION = 1
    private const val DEFAULT_PRESET_CONCURRENCY = 32
    private const val DEFAULT_PRESET_MAX_CONCURRENCY = EngineConstants.DEFAULT_CONCURRENCY
    private const val DEFAULT_PRESET_TARGET_RPS = 100.0
    private const val DEFAULT_PRESET_RAMP_START_RPS = 10.0
    private const val DEFAULT_PRESET_RAMP_UP_SEC = 10L
    private const val DEFAULT_PRESET_DURATION_SEC = 10L
    private const val DEFAULT_PRESET_TOTAL_REQUESTS = 1_000L

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        coerceInputValues = true
    }

    @Serializable
    private data class SettingsFileDto(
        val schemaVersion: Int = SCHEMA_VERSION,
        val themeMode: String = AppThemeMode.SYSTEM.name,
        val language: String = AppLanguage.SYSTEM.name,
    )

    @Serializable
    private data class HistoryFileDto(
        val schemaVersion: Int = SCHEMA_VERSION,
        val entries: List<HistoryEntryDto>,
    )

    @Serializable
    private data class HistoryEntryDto(
        val savedAtEpochMs: Long? = null,
        val configSummary: String? = null,
        val report: LoadTestReportDto,
    )

    @Serializable
    private data class LoadTestReportDto(
        val id: String,
        val label: String? = null,
        val startedAtEpochMs: Long,
        val elapsedMs: Long,
        val url: String,
        val method: String,
        val httpVersionUsed: String,
        val engineName: String,
        val coCorrected: Boolean = false,
        val totalRequests: Long,
        val successCount: Long,
        val errorCount: Long,
        val successRate: Double,
        val errorRate: Double,
        val totalWireBytesRead: Long? = null,
        val totalBodyBytesRead: Long,
        val latency: LatencyDto,
        val rps: DistributionDto,
        val wireBytesPerSec: DistributionDto? = null,
        val bodyBytesPerSec: DistributionDto,
        val statusCounts: Map<String, Long> = emptyMap(),
        val errorCounts: Map<String, Long> = emptyMap(),
        val histogramV2Base64: String,
    )

    @Serializable
    private data class LatencyDto(
        val minNs: Long,
        val maxNs: Long,
        val avgNs: Double,
        val stdevNs: Double,
        val p50Ns: Long,
        val p75Ns: Long,
        val p90Ns: Long,
        val p95Ns: Long,
        val p99Ns: Long,
        val p999Ns: Long,
    )

    @Serializable
    private data class DistributionDto(
        val min: Long,
        val max: Long,
        val avg: Double,
        val stdev: Double,
        val p01: Long,
        val p02p5: Long,
        val p50: Long,
        val p97p5: Long,
    )

    @Serializable
    private data class PresetsFileDto(
        val schemaVersion: Int = SCHEMA_VERSION,
        val presets: List<PresetDto> = emptyList(),
    )

    @Serializable
    private data class PresetHeaderDto(
        val name: String,
        val value: String = "",
    )

    @Serializable
    private data class PresetDto(
        val id: String,
        val name: String,
        val url: String,
        val method: String = HttpMethod.GET.name,
        val headers: List<PresetHeaderDto> = emptyList(),
        val bodyText: String = "",
        val modeOption: String = "CLOSED_LOOP",
        val concurrency: Int = DEFAULT_PRESET_CONCURRENCY,
        val targetRps: Double = DEFAULT_PRESET_TARGET_RPS,
        val rampStartRps: Double = DEFAULT_PRESET_RAMP_START_RPS,
        val rampTargetRps: Double = DEFAULT_PRESET_TARGET_RPS,
        val rampUpSec: Long = DEFAULT_PRESET_RAMP_UP_SEC,
        val maxConcurrency: Int = DEFAULT_PRESET_MAX_CONCURRENCY,
        val stopOption: String = "DURATION",
        val durationSec: Long = DEFAULT_PRESET_DURATION_SEC,
        val totalRequests: Long = DEFAULT_PRESET_TOTAL_REQUESTS,
        val warmupSec: Long = 0L,
        val httpVersion: String = HttpVersion.HTTP_1_1.name,
        val keepAlive: Boolean = true,
        val compression: Boolean = false,
        val followRedirects: Boolean = false,
        val allowInsecureTls: Boolean = false,
        val pipeliningFactor: Int = 1,
        val ioThreads: Int = 0,
        val connectTimeoutMs: Long = EngineConstants.DEFAULT_CONNECT_TIMEOUT_MS,
        val requestTimeoutMs: Long = EngineConstants.DEFAULT_REQUEST_TIMEOUT_MS,
    )

    fun encodeSettings(settings: AppSettings): String =
        json.encodeToString(
            SettingsFileDto(
                themeMode = settings.themeMode.name,
                language = settings.language.name,
            )
        )

    fun decodeSettings(raw: String): Result<AppSettings> = runCatching {
        (val themeMode, val language1 = language) = json.decodeFromString<SettingsFileDto>(raw)
        val theme = AppThemeMode.entries.firstOrNull { it.name == themeMode } ?: AppThemeMode.SYSTEM
        val language = AppLanguage.entries.firstOrNull { it.name == language1 } ?: AppLanguage.SYSTEM
        AppSettings(themeMode = theme, language = language)
    }

    fun encodeHistory(entries: List<HistoryEntry>): String =
        json.encodeToString(HistoryFileDto(entries = entries.map(::toEntryDto)))

    fun encodeSingleReport(
        report: LoadTestReport,
        savedAtEpochMs: Long,
        configSummary: String? = null,
    ): String =
        encodeHistory(
            listOf(
                HistoryEntry(
                    report = report,
                    savedAtEpochMs = savedAtEpochMs,
                    configSummary = configSummary,
                )
            )
        )

    fun decodeHistory(raw: String): Result<List<HistoryEntry>> = runCatching {
        when (val root = json.parseToJsonElement(raw)) {
            is JsonObject -> {
                val arr = root["entries"] as? JsonArray
                arr?.map { element ->
                    decodeEntryObject(element as? JsonObject ?: throw IllegalArgumentException("History entry must be an object"))
                }
                    ?: listOf(decodeEntryObject(root))
            }
            is JsonArray -> root.map { element ->
                decodeEntryObject(element as? JsonObject ?: throw IllegalArgumentException("History entry must be an object"))
            }
            else -> throw IllegalArgumentException("Invalid history JSON root")
        }
    }

    fun encodePresets(presets: List<RequestPreset>): String =
        json.encodeToString(PresetsFileDto(presets = presets.map(::toPresetDto)))

    fun decodePresets(raw: String): Result<List<RequestPreset>> = runCatching {
        val dto = json.decodeFromString<PresetsFileDto>(raw)
        dto.presets.map(::fromPresetDto)
    }

    private fun decodeEntryObject(obj: JsonObject): HistoryEntry {
        val entryDto = obj["report"] as? JsonObject
        val reportDto: LoadTestReportDto
        val savedAt: Long
        val configSummary: String?
        if (entryDto != null) {
            (val savedAtEpochMs, val configSummary1 = configSummary, val report) = json.decodeFromJsonElement<HistoryEntryDto>(obj)
            reportDto = report
            savedAt = savedAtEpochMs ?: reportDto.startedAtEpochMs
            configSummary = configSummary1
        } else {
            reportDto = json.decodeFromJsonElement<LoadTestReportDto>(obj)
            savedAt = reportDto.startedAtEpochMs
            configSummary = null
        }

        val statusMap = LinkedHashMap<Int, Long>()
        for ([k, v] in reportDto.statusCounts) {
            val code = k.toIntOrNull() ?: continue
            statusMap[code] = v
        }

        val errorMap = LinkedHashMap<RequestErrorKind, Long>()
        for ([k, v] in reportDto.errorCounts) {
            val kind = RequestErrorKind.entries.firstOrNull { it.name == k } ?: continue
            errorMap[kind] = v
        }

        val report = LoadTestReport(
            id = reportDto.id,
            label = reportDto.label,
            startedAtEpochMs = reportDto.startedAtEpochMs,
            elapsedMs = reportDto.elapsedMs,
            url = reportDto.url,
            method = HttpMethod.valueOf(reportDto.method),
            httpVersionUsed = HttpVersion.valueOf(reportDto.httpVersionUsed),
            engineName = reportDto.engineName,
            coCorrected = reportDto.coCorrected,
            totalRequests = reportDto.totalRequests,
            successCount = reportDto.successCount,
            errorCount = reportDto.errorCount,
            successRate = reportDto.successRate,
            errorRate = reportDto.errorRate,
            totalWireBytesRead = reportDto.totalWireBytesRead,
            totalBodyBytesRead = reportDto.totalBodyBytesRead,
            latency = LatencyStats(
                minNs = reportDto.latency.minNs,
                maxNs = reportDto.latency.maxNs,
                avgNs = reportDto.latency.avgNs,
                stdevNs = reportDto.latency.stdevNs,
                p50Ns = reportDto.latency.p50Ns,
                p75Ns = reportDto.latency.p75Ns,
                p90Ns = reportDto.latency.p90Ns,
                p95Ns = reportDto.latency.p95Ns,
                p99Ns = reportDto.latency.p99Ns,
                p999Ns = reportDto.latency.p999Ns,
            ),
            rps = fromDistributionDto(reportDto.rps),
            wireBytesPerSec = reportDto.wireBytesPerSec?.let(::fromDistributionDto),
            bodyBytesPerSec = fromDistributionDto(reportDto.bodyBytesPerSec),
            statusCounts = statusMap,
            errorCounts = errorMap,
            histogramV2Base64 = reportDto.histogramV2Base64,
        )

        // Validate HdrHistogram V2 payload strictly on import so corrupted files fail explicitly.
        ReportExporter.extractPercentileSeries(report)

        return HistoryEntry(
            report = report,
            savedAtEpochMs = savedAt,
            configSummary = configSummary,
        )
    }

    private fun toEntryDto(entry: HistoryEntry): HistoryEntryDto {
        (val id, val label, val startedAtEpochMs, val elapsedMs, val url, val method, val httpVersionUsed, val engineName, val coCorrected, val totalRequests, val successCount, val errorCount, val successRate, val errorRate, val totalWireBytesRead, val totalBodyBytesRead, val latency, val rps, val wireBytesPerSec, val bodyBytesPerSec, val statusCounts, val errorCounts, val histogramV2Base64) = entry.report
        return HistoryEntryDto(
            savedAtEpochMs = entry.savedAtEpochMs,
            configSummary = entry.configSummary,
            report = LoadTestReportDto(
                id = id,
                label = label,
                startedAtEpochMs = startedAtEpochMs,
                elapsedMs = elapsedMs,
                url = url,
                method = method.name,
                httpVersionUsed = httpVersionUsed.name,
                engineName = engineName,
                coCorrected = coCorrected,
                totalRequests = totalRequests,
                successCount = successCount,
                errorCount = errorCount,
                successRate = successRate,
                errorRate = errorRate,
                totalWireBytesRead = totalWireBytesRead,
                totalBodyBytesRead = totalBodyBytesRead,
                latency = LatencyDto(
                    minNs = latency.minNs,
                    maxNs = latency.maxNs,
                    avgNs = latency.avgNs,
                    stdevNs = latency.stdevNs,
                    p50Ns = latency.p50Ns,
                    p75Ns = latency.p75Ns,
                    p90Ns = latency.p90Ns,
                    p95Ns = latency.p95Ns,
                    p99Ns = latency.p99Ns,
                    p999Ns = latency.p999Ns,
                ),
                rps = toDistributionDto(rps),
                wireBytesPerSec = wireBytesPerSec?.let(::toDistributionDto),
                bodyBytesPerSec = toDistributionDto(bodyBytesPerSec),
                statusCounts = statusCounts.entries.associate { [k, v] -> k.toString() to v },
                errorCounts = errorCounts.entries.associate { [k, v] -> k.name to v },
                histogramV2Base64 = histogramV2Base64,
            ),
        )
    }

    private fun toDistributionDto(d: DistributionStats): DistributionDto = DistributionDto(
        min = d.min,
        max = d.max,
        avg = d.avg,
        stdev = d.stdev,
        p01 = d.p01,
        p02p5 = d.p02p5,
        p50 = d.p50,
        p97p5 = d.p97p5,
    )

    private fun fromDistributionDto(d: DistributionDto): DistributionStats = DistributionStats(
        min = d.min,
        max = d.max,
        avg = d.avg,
        stdev = d.stdev,
        p01 = d.p01,
        p02p5 = d.p02p5,
        p50 = d.p50,
        p97p5 = d.p97p5,
    )

    private fun toPresetDto(p: RequestPreset): PresetDto = PresetDto(
        id = p.id,
        name = p.name,
        url = p.url,
        method = p.method.name,
        headers = p.headers.map { [k, v] -> PresetHeaderDto(name = k, value = v) },
        bodyText = p.bodyText,
        modeOption = p.modeOption,
        concurrency = p.concurrency,
        targetRps = p.targetRps,
        rampStartRps = p.rampStartRps,
        rampTargetRps = p.rampTargetRps,
        rampUpSec = p.rampUpSec,
        maxConcurrency = p.maxConcurrency,
        stopOption = p.stopOption,
        durationSec = p.durationSec,
        totalRequests = p.totalRequests,
        warmupSec = p.warmupSec,
        httpVersion = p.httpVersion.name,
        keepAlive = p.keepAlive,
        compression = p.compression,
        followRedirects = p.followRedirects,
        allowInsecureTls = p.allowInsecureTls,
        pipeliningFactor = p.pipeliningFactor,
        ioThreads = p.ioThreads,
        connectTimeoutMs = p.connectTimeoutMs,
        requestTimeoutMs = p.requestTimeoutMs,
    )

    private fun fromPresetDto(dto: PresetDto): RequestPreset = RequestPreset(
        id = dto.id,
        name = dto.name,
        url = dto.url,
        method = HttpMethod.entries.firstOrNull { it.name == dto.method } ?: HttpMethod.GET,
        headers = dto.headers.map { (val name, val value) -> name to value },
        bodyText = dto.bodyText,
        modeOption = dto.modeOption,
        concurrency = dto.concurrency,
        targetRps = dto.targetRps,
        rampStartRps = dto.rampStartRps,
        rampTargetRps = dto.rampTargetRps,
        rampUpSec = dto.rampUpSec,
        maxConcurrency = dto.maxConcurrency,
        stopOption = dto.stopOption,
        durationSec = dto.durationSec,
        totalRequests = dto.totalRequests,
        warmupSec = dto.warmupSec,
        httpVersion = HttpVersion.entries.firstOrNull { it.name == dto.httpVersion } ?: HttpVersion.HTTP_1_1,
        keepAlive = dto.keepAlive,
        compression = dto.compression,
        followRedirects = dto.followRedirects,
        allowInsecureTls = dto.allowInsecureTls,
        pipeliningFactor = dto.pipeliningFactor,
        ioThreads = dto.ioThreads,
        connectTimeoutMs = dto.connectTimeoutMs,
        requestTimeoutMs = dto.requestTimeoutMs,
    )
}
