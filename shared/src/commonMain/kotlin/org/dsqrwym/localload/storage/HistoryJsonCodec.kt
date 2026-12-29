package org.dsqrwym.localload.storage

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.metrics.DistributionStats
import org.dsqrwym.localload.engine.metrics.LatencyStats
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.engine.metrics.ReportExporter

object HistoryJsonCodec {
    private const val SCHEMA_VERSION = 1

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Serializable
    private data class SettingsFileDto(
        val schemaVersion: Int = SCHEMA_VERSION,
        val themeMode: String,
        val language: String,
    )

    @Serializable
    private data class HistoryFileDto(
        val schemaVersion: Int = SCHEMA_VERSION,
        val entries: List<HistoryEntryDto>,
    )

    @Serializable
    private data class HistoryEntryDto(
        val savedAtEpochMs: Long,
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
        val coCorrected: Boolean,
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
        val statusCounts: Map<String, Long>,
        val errorCounts: Map<String, Long>,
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
        val presets: List<PresetDto>,
    )

    @Serializable
    private data class PresetHeaderDto(
        val name: String,
        val value: String,
    )

    @Serializable
    private data class PresetStepDto(
        val atSec: Long,
        val rps: Double,
    )

    @Serializable
    private data class PresetDto(
        val id: String,
        val name: String,
        val label: String,
        val url: String,
        val method: String,
        val headers: List<PresetHeaderDto>,
        val bodyText: String,
        val modeOption: String,
        val concurrency: Int,
        val targetRps: Double,
        val rampStartRps: Double,
        val rampTargetRps: Double,
        val rampUpSec: Long,
        val steps: List<PresetStepDto>,
        val maxConcurrency: Int,
        val stopOption: String,
        val durationSec: Long,
        val totalRequests: Long,
        val warmupSec: Long,
        val httpVersion: String,
        val keepAlive: Boolean,
        val compression: Boolean,
        val followRedirects: Boolean,
        val allowInsecureTls: Boolean,
        val pipeliningFactor: Int,
        val ioThreads: Int,
        val connectTimeoutMs: Long,
        val requestTimeoutMs: Long,
        val autoStopOnError: Boolean,
        val maxErrorRatePct: Double,
    )

    fun encodeSettings(settings: AppSettings): String =
        json.encodeToString(
            SettingsFileDto(
                themeMode = settings.themeMode.name,
                language = settings.language.name,
            )
        )

    fun decodeSettings(raw: String): Result<AppSettings> = runCatching {
        val dto = json.decodeFromString<SettingsFileDto>(raw)
        AppSettings(
            themeMode = AppThemeMode.valueOf(dto.themeMode),
            language = AppLanguage.valueOf(dto.language),
        )
    }

    fun encodeHistory(entries: List<HistoryEntry>): String =
        json.encodeToString(HistoryFileDto(entries = entries.map { it.toDto() }))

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
        val dto = json.decodeFromString<HistoryFileDto>(raw)
        dto.entries.map { it.toDomain() }
    }

    fun encodePresets(presets: List<RequestPreset>): String =
        json.encodeToString(PresetsFileDto(presets = presets.map { it.toDto() }))

    fun decodePresets(raw: String): Result<List<RequestPreset>> = runCatching {
        val dto = json.decodeFromString<PresetsFileDto>(raw)
        dto.presets.map { it.toDomain() }
    }

    private fun HistoryEntryDto.toDomain(): HistoryEntry {
        val reportDto = report
        val statusMap = LinkedHashMap<Int, Long>(reportDto.statusCounts.size)
        for ([k, v] in reportDto.statusCounts) {
            statusMap[k.toInt()] = v
        }

        val errorMap = LinkedHashMap<RequestErrorKind, Long>(reportDto.errorCounts.size)
        for ([k, v] in reportDto.errorCounts) {
            errorMap[RequestErrorKind.valueOf(k)] = v
        }

        val domainReport = LoadTestReport(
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
            rps = reportDto.rps.toDomain(),
            wireBytesPerSec = reportDto.wireBytesPerSec?.toDomain(),
            bodyBytesPerSec = reportDto.bodyBytesPerSec.toDomain(),
            statusCounts = statusMap,
            errorCounts = errorMap,
            histogramV2Base64 = reportDto.histogramV2Base64,
        )

        // Validate HdrHistogram V2 payload strictly on import so corrupted files fail explicitly.
        ReportExporter.extractPercentileSeries(domainReport)

        return HistoryEntry(
            report = domainReport,
            savedAtEpochMs = savedAtEpochMs,
            configSummary = configSummary,
        )
    }

    private fun HistoryEntry.toDto(): HistoryEntryDto {
        val r = report
        return HistoryEntryDto(
            savedAtEpochMs = savedAtEpochMs,
            configSummary = configSummary,
            report = LoadTestReportDto(
                id = r.id,
                label = r.label,
                startedAtEpochMs = r.startedAtEpochMs,
                elapsedMs = r.elapsedMs,
                url = r.url,
                method = r.method.name,
                httpVersionUsed = r.httpVersionUsed.name,
                engineName = r.engineName,
                coCorrected = r.coCorrected,
                totalRequests = r.totalRequests,
                successCount = r.successCount,
                errorCount = r.errorCount,
                successRate = r.successRate,
                errorRate = r.errorRate,
                totalWireBytesRead = r.totalWireBytesRead,
                totalBodyBytesRead = r.totalBodyBytesRead,
                latency = LatencyDto(
                    minNs = r.latency.minNs,
                    maxNs = r.latency.maxNs,
                    avgNs = r.latency.avgNs,
                    stdevNs = r.latency.stdevNs,
                    p50Ns = r.latency.p50Ns,
                    p75Ns = r.latency.p75Ns,
                    p90Ns = r.latency.p90Ns,
                    p95Ns = r.latency.p95Ns,
                    p99Ns = r.latency.p99Ns,
                    p999Ns = r.latency.p999Ns,
                ),
                rps = r.rps.toDto(),
                wireBytesPerSec = r.wireBytesPerSec?.toDto(),
                bodyBytesPerSec = r.bodyBytesPerSec.toDto(),
                statusCounts = r.statusCounts.entries.associate { [k, v] -> k.toString() to v },
                errorCounts = r.errorCounts.entries.associate { [k, v] -> k.name to v },
                histogramV2Base64 = r.histogramV2Base64,
            ),
        )
    }

    private fun DistributionStats.toDto(): DistributionDto = DistributionDto(
        min = min,
        max = max,
        avg = avg,
        stdev = stdev,
        p01 = p01,
        p02p5 = p02p5,
        p50 = p50,
        p97p5 = p97p5,
    )

    private fun DistributionDto.toDomain(): DistributionStats = DistributionStats(
        min = min,
        max = max,
        avg = avg,
        stdev = stdev,
        p01 = p01,
        p02p5 = p02p5,
        p50 = p50,
        p97p5 = p97p5,
    )

    private fun RequestPreset.toDto(): PresetDto = PresetDto(
        id = id,
        name = name,
        label = label,
        url = url,
        method = method.name,
        headers = headers.map { [k, v] -> PresetHeaderDto(name = k, value = v) },
        bodyText = bodyText,
        modeOption = modeOption,
        concurrency = concurrency,
        targetRps = targetRps,
        rampStartRps = rampStartRps,
        rampTargetRps = rampTargetRps,
        rampUpSec = rampUpSec,
        steps = steps.map { PresetStepDto(atSec = it.atSec, rps = it.rps) },
        maxConcurrency = maxConcurrency,
        stopOption = stopOption,
        durationSec = durationSec,
        totalRequests = totalRequests,
        warmupSec = warmupSec,
        httpVersion = httpVersion.name,
        keepAlive = keepAlive,
        compression = compression,
        followRedirects = followRedirects,
        allowInsecureTls = allowInsecureTls,
        pipeliningFactor = pipeliningFactor,
        ioThreads = ioThreads,
        connectTimeoutMs = connectTimeoutMs,
        requestTimeoutMs = requestTimeoutMs,
        autoStopOnError = autoStopOnError,
        maxErrorRatePct = maxErrorRatePct,
    )

    private fun PresetDto.toDomain(): RequestPreset = RequestPreset(
        id = id,
        name = name,
        label = label,
        url = url,
        method = HttpMethod.valueOf(method),
        headers = headers.map { it.name to it.value },
        bodyText = bodyText,
        modeOption = modeOption,
        concurrency = concurrency,
        targetRps = targetRps,
        rampStartRps = rampStartRps,
        rampTargetRps = rampTargetRps,
        rampUpSec = rampUpSec,
        steps = steps.map { PresetStep(atSec = it.atSec, rps = it.rps) },
        maxConcurrency = maxConcurrency,
        stopOption = stopOption,
        durationSec = durationSec,
        totalRequests = totalRequests,
        warmupSec = warmupSec,
        httpVersion = HttpVersion.valueOf(httpVersion),
        keepAlive = keepAlive,
        compression = compression,
        followRedirects = followRedirects,
        allowInsecureTls = allowInsecureTls,
        pipeliningFactor = pipeliningFactor,
        ioThreads = ioThreads,
        connectTimeoutMs = connectTimeoutMs,
        requestTimeoutMs = requestTimeoutMs,
        autoStopOnError = autoStopOnError,
        maxErrorRatePct = maxErrorRatePct,
    )
}
