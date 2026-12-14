package org.dsqrwym.localload.storage

import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.metrics.DistributionStats
import org.dsqrwym.localload.engine.metrics.LatencyStats
import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.engine.metrics.ReportExporter

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK,
}

enum class AppLanguage(val tag: String?) {
    SYSTEM(null),
    EN("en"),
    ZH("zh"),
    ES("es"),
}

data class AppSettings(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.SYSTEM,
)

data class HistoryEntry(
    val report: LoadTestReport,
    val savedAtEpochMs: Long,
    val configSummary: String? = null,
)

data class RequestPreset(
    val id: String,
    val name: String,
    val url: String,
    val method: HttpMethod,
    val headers: List<Pair<String, String>>,
    val bodyText: String,
    val modeOption: String,
    val concurrency: Int,
    val targetRps: Double,
    val rampStartRps: Double,
    val rampTargetRps: Double,
    val rampUpSec: Long,
    val maxConcurrency: Int,
    val stopOption: String,
    val durationSec: Long,
    val totalRequests: Long,
    val warmupSec: Long,
    val httpVersion: HttpVersion,
    val keepAlive: Boolean,
    val compression: Boolean,
    val followRedirects: Boolean,
    val allowInsecureTls: Boolean,
    val pipeliningFactor: Int,
    val connectTimeoutMs: Long,
    val requestTimeoutMs: Long,
)

object HistoryJsonCodec {
    private const val SCHEMA_VERSION = 1

    fun encodeSettings(settings: AppSettings): String = JsonCodec.encode(
        JsonElement.JsonObject(
            linkedMapOf(
                "schemaVersion" to JsonElement.JsonNumber(SCHEMA_VERSION.toString()),
                "themeMode" to JsonElement.JsonString(settings.themeMode.name),
                "language" to JsonElement.JsonString(settings.language.name),
            )
        ),
        pretty = true,
    )

    fun decodeSettings(raw: String): Result<AppSettings> = runCatching {
        val obj = JsonCodec.parse(raw).getOrThrow() as? JsonElement.JsonObject
            ?: throw IllegalArgumentException("Settings JSON must be an object")
        val theme = obj.stringOrNull("themeMode")
            ?.let { name -> AppThemeMode.entries.firstOrNull { it.name == name } }
            ?: AppThemeMode.SYSTEM
        val language = obj.stringOrNull("language")
            ?.let { name -> AppLanguage.entries.firstOrNull { it.name == name } }
            ?: AppLanguage.SYSTEM
        AppSettings(themeMode = theme, language = language)
    }

    fun encodeHistory(entries: List<HistoryEntry>): String = JsonCodec.encode(
        JsonElement.JsonObject(
            linkedMapOf(
                "schemaVersion" to JsonElement.JsonNumber(SCHEMA_VERSION.toString()),
                "entries" to JsonElement.JsonArray(entries.map(::encodeHistoryEntry)),
            )
        ),
        pretty = true,
    )

    fun encodeSingleReport(report: LoadTestReport, savedAtEpochMs: Long): String =
        encodeHistory(listOf(HistoryEntry(report = report, savedAtEpochMs = savedAtEpochMs)))

    fun decodeHistory(raw: String): Result<List<HistoryEntry>> = runCatching {
        val root = JsonCodec.parse(raw).getOrThrow()
        when (root) {
            is JsonElement.JsonObject -> {
                val arr = root.entries["entries"] as? JsonElement.JsonArray
                if (arr != null) {
                    arr.items.map { decodeHistoryEntry(it as JsonElement.JsonObject) }
                } else {
                    listOf(decodeHistoryEntry(root))
                }
            }
            is JsonElement.JsonArray -> root.items.map { decodeHistoryEntry(it as JsonElement.JsonObject) }
            else -> throw IllegalArgumentException("Invalid history JSON root")
        }
    }

    fun encodePresets(presets: List<RequestPreset>): String = JsonCodec.encode(
        JsonElement.JsonObject(
            linkedMapOf(
                "schemaVersion" to JsonElement.JsonNumber(SCHEMA_VERSION.toString()),
                "presets" to JsonElement.JsonArray(presets.map(::encodePreset)),
            )
        ),
        pretty = true,
    )

    fun decodePresets(raw: String): Result<List<RequestPreset>> = runCatching {
        val obj = JsonCodec.parse(raw).getOrThrow() as? JsonElement.JsonObject
            ?: throw IllegalArgumentException("Presets JSON must be an object")
        val arr = obj.entries["presets"] as? JsonElement.JsonArray
            ?: return@runCatching emptyList()
        arr.items.map { decodePreset(it as JsonElement.JsonObject) }
    }

    private fun encodeHistoryEntry(entry: HistoryEntry): JsonElement.JsonObject {
        val r = entry.report
        val statusObj = linkedMapOf<String, JsonElement>()
        for ((k, v) in r.statusCounts) statusObj[k.toString()] = JsonElement.JsonNumber(v.toString())

        val errorObj = linkedMapOf<String, JsonElement>()
        for ((k, v) in r.errorCounts) errorObj[k.name] = JsonElement.JsonNumber(v.toString())

        return JsonElement.JsonObject(
            linkedMapOf(
                "savedAtEpochMs" to JsonElement.JsonNumber(entry.savedAtEpochMs.toString()),
                "configSummary" to (entry.configSummary?.let(JsonElement::JsonString) ?: JsonElement.JsonNull),
                "report" to JsonElement.JsonObject(
                    linkedMapOf(
                        "id" to JsonElement.JsonString(r.id),
                        "label" to (r.label?.let(JsonElement::JsonString) ?: JsonElement.JsonNull),
                        "startedAtEpochMs" to JsonElement.JsonNumber(r.startedAtEpochMs.toString()),
                        "elapsedMs" to JsonElement.JsonNumber(r.elapsedMs.toString()),
                        "url" to JsonElement.JsonString(r.url),
                        "method" to JsonElement.JsonString(r.method.name),
                        "httpVersionUsed" to JsonElement.JsonString(r.httpVersionUsed.name),
                        "engineName" to JsonElement.JsonString(r.engineName),
                        "coCorrected" to JsonElement.JsonBoolean(r.coCorrected),
                        "totalRequests" to JsonElement.JsonNumber(r.totalRequests.toString()),
                        "successCount" to JsonElement.JsonNumber(r.successCount.toString()),
                        "errorCount" to JsonElement.JsonNumber(r.errorCount.toString()),
                        "successRate" to JsonElement.JsonNumber(r.successRate.toString()),
                        "errorRate" to JsonElement.JsonNumber(r.errorRate.toString()),
                        "totalWireBytesRead" to (r.totalWireBytesRead?.let { JsonElement.JsonNumber(it.toString()) } ?: JsonElement.JsonNull),
                        "totalBodyBytesRead" to JsonElement.JsonNumber(r.totalBodyBytesRead.toString()),
                        "latency" to encodeLatency(r.latency),
                        "rps" to encodeDistribution(r.rps),
                        "wireBytesPerSec" to (r.wireBytesPerSec?.let(::encodeDistribution) ?: JsonElement.JsonNull),
                        "bodyBytesPerSec" to encodeDistribution(r.bodyBytesPerSec),
                        "statusCounts" to JsonElement.JsonObject(statusObj),
                        "errorCounts" to JsonElement.JsonObject(errorObj),
                        "histogramV2Base64" to JsonElement.JsonString(r.histogramV2Base64),
                    )
                ),
            )
        )
    }

    private fun decodeHistoryEntry(obj: JsonElement.JsonObject): HistoryEntry {
        val reportObj = (obj.entries["report"] as? JsonElement.JsonObject) ?: obj
        val savedAt = obj.longOrNull("savedAtEpochMs") ?: reportObj.requireLong("startedAtEpochMs")

        val statusMap = LinkedHashMap<Int, Long>()
        (reportObj.entries["statusCounts"] as? JsonElement.JsonObject)?.entries?.forEach { (k, v) ->
            val code = k.toIntOrNull() ?: return@forEach
            val count = (v as? JsonElement.JsonNumber)?.toLongOrNull() ?: return@forEach
            statusMap[code] = count
        }

        val errorMap = LinkedHashMap<RequestErrorKind, Long>()
        (reportObj.entries["errorCounts"] as? JsonElement.JsonObject)?.entries?.forEach { (k, v) ->
            val kind = RequestErrorKind.entries.firstOrNull { it.name == k } ?: return@forEach
            val count = (v as? JsonElement.JsonNumber)?.toLongOrNull() ?: return@forEach
            errorMap[kind] = count
        }

        val report = LoadTestReport(
            id = reportObj.requireString("id"),
            label = reportObj.stringOrNull("label"),
            startedAtEpochMs = reportObj.requireLong("startedAtEpochMs"),
            elapsedMs = reportObj.requireLong("elapsedMs"),
            url = reportObj.requireString("url"),
            method = HttpMethod.valueOf(reportObj.requireString("method")),
            httpVersionUsed = HttpVersion.valueOf(reportObj.requireString("httpVersionUsed")),
            engineName = reportObj.requireString("engineName"),
            coCorrected = reportObj.booleanOrNull("coCorrected") ?: false,
            totalRequests = reportObj.requireLong("totalRequests"),
            successCount = reportObj.requireLong("successCount"),
            errorCount = reportObj.requireLong("errorCount"),
            successRate = reportObj.requireDouble("successRate"),
            errorRate = reportObj.requireDouble("errorRate"),
            totalWireBytesRead = reportObj.longOrNull("totalWireBytesRead"),
            totalBodyBytesRead = reportObj.requireLong("totalBodyBytesRead"),
            latency = decodeLatency(reportObj.requireObject("latency")),
            rps = decodeDistribution(reportObj.requireObject("rps")),
            wireBytesPerSec = (reportObj.entries["wireBytesPerSec"] as? JsonElement.JsonObject)?.let(::decodeDistribution),
            bodyBytesPerSec = decodeDistribution(reportObj.requireObject("bodyBytesPerSec")),
            statusCounts = statusMap,
            errorCounts = errorMap,
            histogramV2Base64 = reportObj.requireString("histogramV2Base64"),
        )

        // Validate HdrHistogram V2 payload strictly on import so corrupted files fail explicitly.
        ReportExporter.extractPercentileSeries(report)

        return HistoryEntry(
            report = report,
            savedAtEpochMs = savedAt,
            configSummary = obj.stringOrNull("configSummary"),
        )
    }

    private fun encodeLatency(l: LatencyStats): JsonElement.JsonObject = JsonElement.JsonObject(
        linkedMapOf(
            "minNs" to JsonElement.JsonNumber(l.minNs.toString()),
            "maxNs" to JsonElement.JsonNumber(l.maxNs.toString()),
            "avgNs" to JsonElement.JsonNumber(l.avgNs.toString()),
            "stdevNs" to JsonElement.JsonNumber(l.stdevNs.toString()),
            "p50Ns" to JsonElement.JsonNumber(l.p50Ns.toString()),
            "p75Ns" to JsonElement.JsonNumber(l.p75Ns.toString()),
            "p90Ns" to JsonElement.JsonNumber(l.p90Ns.toString()),
            "p95Ns" to JsonElement.JsonNumber(l.p95Ns.toString()),
            "p99Ns" to JsonElement.JsonNumber(l.p99Ns.toString()),
            "p999Ns" to JsonElement.JsonNumber(l.p999Ns.toString()),
        )
    )

    private fun decodeLatency(obj: JsonElement.JsonObject): LatencyStats = LatencyStats(
        minNs = obj.requireLong("minNs"),
        maxNs = obj.requireLong("maxNs"),
        avgNs = obj.requireDouble("avgNs"),
        stdevNs = obj.requireDouble("stdevNs"),
        p50Ns = obj.requireLong("p50Ns"),
        p75Ns = obj.requireLong("p75Ns"),
        p90Ns = obj.requireLong("p90Ns"),
        p95Ns = obj.requireLong("p95Ns"),
        p99Ns = obj.requireLong("p99Ns"),
        p999Ns = obj.requireLong("p999Ns"),
    )

    private fun encodeDistribution(d: DistributionStats): JsonElement.JsonObject = JsonElement.JsonObject(
        linkedMapOf(
            "min" to JsonElement.JsonNumber(d.min.toString()),
            "max" to JsonElement.JsonNumber(d.max.toString()),
            "avg" to JsonElement.JsonNumber(d.avg.toString()),
            "stdev" to JsonElement.JsonNumber(d.stdev.toString()),
            "p01" to JsonElement.JsonNumber(d.p01.toString()),
            "p02p5" to JsonElement.JsonNumber(d.p02p5.toString()),
            "p50" to JsonElement.JsonNumber(d.p50.toString()),
            "p97p5" to JsonElement.JsonNumber(d.p97p5.toString()),
        )
    )

    private fun decodeDistribution(obj: JsonElement.JsonObject): DistributionStats = DistributionStats(
        min = obj.requireLong("min"),
        max = obj.requireLong("max"),
        avg = obj.requireDouble("avg"),
        stdev = obj.requireDouble("stdev"),
        p01 = obj.requireLong("p01"),
        p02p5 = obj.requireLong("p02p5"),
        p50 = obj.requireLong("p50"),
        p97p5 = obj.requireLong("p97p5"),
    )

    private fun encodePreset(p: RequestPreset): JsonElement.JsonObject = JsonElement.JsonObject(
        linkedMapOf(
            "id" to JsonElement.JsonString(p.id),
            "name" to JsonElement.JsonString(p.name),
            "url" to JsonElement.JsonString(p.url),
            "method" to JsonElement.JsonString(p.method.name),
            "headers" to JsonElement.JsonArray(
                p.headers.map { (k, v) ->
                    JsonElement.JsonObject(
                        linkedMapOf(
                            "name" to JsonElement.JsonString(k),
                            "value" to JsonElement.JsonString(v),
                        )
                    )
                }
            ),
            "bodyText" to JsonElement.JsonString(p.bodyText),
            "modeOption" to JsonElement.JsonString(p.modeOption),
            "concurrency" to JsonElement.JsonNumber(p.concurrency.toString()),
            "targetRps" to JsonElement.JsonNumber(p.targetRps.toString()),
            "rampStartRps" to JsonElement.JsonNumber(p.rampStartRps.toString()),
            "rampTargetRps" to JsonElement.JsonNumber(p.rampTargetRps.toString()),
            "rampUpSec" to JsonElement.JsonNumber(p.rampUpSec.toString()),
            "maxConcurrency" to JsonElement.JsonNumber(p.maxConcurrency.toString()),
            "stopOption" to JsonElement.JsonString(p.stopOption),
            "durationSec" to JsonElement.JsonNumber(p.durationSec.toString()),
            "totalRequests" to JsonElement.JsonNumber(p.totalRequests.toString()),
            "warmupSec" to JsonElement.JsonNumber(p.warmupSec.toString()),
            "httpVersion" to JsonElement.JsonString(p.httpVersion.name),
            "keepAlive" to JsonElement.JsonBoolean(p.keepAlive),
            "compression" to JsonElement.JsonBoolean(p.compression),
            "followRedirects" to JsonElement.JsonBoolean(p.followRedirects),
            "allowInsecureTls" to JsonElement.JsonBoolean(p.allowInsecureTls),
            "pipeliningFactor" to JsonElement.JsonNumber(p.pipeliningFactor.toString()),
            "connectTimeoutMs" to JsonElement.JsonNumber(p.connectTimeoutMs.toString()),
            "requestTimeoutMs" to JsonElement.JsonNumber(p.requestTimeoutMs.toString()),
        )
    )

    private fun decodePreset(obj: JsonElement.JsonObject): RequestPreset {
        val headers = (obj.entries["headers"] as? JsonElement.JsonArray)?.items?.mapNotNull { item ->
            val h = item as? JsonElement.JsonObject ?: return@mapNotNull null
            val name = h.stringOrNull("name") ?: return@mapNotNull null
            val value = h.stringOrNull("value") ?: ""
            name to value
        } ?: emptyList()
        return RequestPreset(
            id = obj.requireString("id"),
            name = obj.requireString("name"),
            url = obj.requireString("url"),
            method = HttpMethod.entries.firstOrNull { it.name == obj.stringOrNull("method") } ?: HttpMethod.GET,
            headers = headers,
            bodyText = obj.stringOrNull("bodyText") ?: "",
            modeOption = obj.stringOrNull("modeOption") ?: "CLOSED_LOOP",
            concurrency = obj.intOrNull("concurrency") ?: 32,
            targetRps = obj.doubleOrNull("targetRps") ?: 100.0,
            rampStartRps = obj.doubleOrNull("rampStartRps") ?: 10.0,
            rampTargetRps = obj.doubleOrNull("rampTargetRps") ?: 100.0,
            rampUpSec = obj.longOrNull("rampUpSec") ?: 10L,
            maxConcurrency = obj.intOrNull("maxConcurrency") ?: 64,
            stopOption = obj.stringOrNull("stopOption") ?: "DURATION",
            durationSec = obj.longOrNull("durationSec") ?: 10L,
            totalRequests = obj.longOrNull("totalRequests") ?: 1_000L,
            warmupSec = obj.longOrNull("warmupSec") ?: 0L,
            httpVersion = HttpVersion.entries.firstOrNull { it.name == obj.stringOrNull("httpVersion") } ?: HttpVersion.HTTP_1_1,
            keepAlive = obj.booleanOrNull("keepAlive") ?: true,
            compression = obj.booleanOrNull("compression") ?: false,
            followRedirects = obj.booleanOrNull("followRedirects") ?: false,
            allowInsecureTls = obj.booleanOrNull("allowInsecureTls") ?: false,
            pipeliningFactor = obj.intOrNull("pipeliningFactor") ?: 1,
            connectTimeoutMs = obj.longOrNull("connectTimeoutMs") ?: 3_000L,
            requestTimeoutMs = obj.longOrNull("requestTimeoutMs") ?: 10_000L,
        )
    }

    private fun JsonElement.JsonObject.requireString(key: String): String =
        (entries[key] as? JsonElement.JsonString)?.value
            ?: throw IllegalArgumentException("Missing string field '$key'")

    private fun JsonElement.JsonObject.stringOrNull(key: String): String? =
        (entries[key] as? JsonElement.JsonString)?.value

    private fun JsonElement.JsonObject.requireLong(key: String): Long =
        (entries[key] as? JsonElement.JsonNumber)?.toLongOrNull()
            ?: throw IllegalArgumentException("Missing integer field '$key'")

    private fun JsonElement.JsonObject.longOrNull(key: String): Long? =
        (entries[key] as? JsonElement.JsonNumber)?.toLongOrNull()

    private fun JsonElement.JsonObject.intOrNull(key: String): Int? =
        (entries[key] as? JsonElement.JsonNumber)?.toIntOrNull()

    private fun JsonElement.JsonObject.requireDouble(key: String): Double =
        (entries[key] as? JsonElement.JsonNumber)?.toDoubleOrNull()
            ?: throw IllegalArgumentException("Missing numeric field '$key'")

    private fun JsonElement.JsonObject.doubleOrNull(key: String): Double? =
        (entries[key] as? JsonElement.JsonNumber)?.toDoubleOrNull()

    private fun JsonElement.JsonObject.booleanOrNull(key: String): Boolean? =
        (entries[key] as? JsonElement.JsonBoolean)?.value

    private fun JsonElement.JsonObject.requireObject(key: String): JsonElement.JsonObject =
        entries[key] as? JsonElement.JsonObject
            ?: throw IllegalArgumentException("Missing object field '$key'")
}
