package org.dsqrwym.localload.storage

import org.dsqrwym.localload.engine.metrics.LoadTestReport
import org.dsqrwym.localload.platform.PlatformBridge
import kotlin.time.Clock

class HistoryStore(
    private val bridge: PlatformBridge,
    private val clockEpochMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    suspend fun loadHistory(): Result<List<HistoryEntry>> =
        bridge.readStorageFile(HISTORY_FILE_NAME).mapCatching { content ->
            if (content.isNullOrBlank()) {
                emptyList()
            } else {
                HistoryJsonCodec.decodeHistory(content).getOrThrow()
            }
        }

    suspend fun saveHistory(entries: List<HistoryEntry>): Result<Unit> =
        bridge.writeStorageFile(HISTORY_FILE_NAME, HistoryJsonCodec.encodeHistory(entries))

    suspend fun appendReport(
        current: List<HistoryEntry>,
        report: LoadTestReport,
        configSummary: String? = null,
    ): Result<List<HistoryEntry>> {
        val updated = buildList {
            add(HistoryEntry(report = report, savedAtEpochMs = clockEpochMs(), configSummary = configSummary))
            current.filterTo(this) { it.report.id != report.id }
        }.take(MAX_HISTORY_ENTRIES)
        return saveHistory(updated).map { updated }
    }

    suspend fun deleteReport(
        current: List<HistoryEntry>,
        reportId: String,
    ): Result<List<HistoryEntry>> {
        val updated = current.filter { it.report.id != reportId }
        return saveHistory(updated).map { updated }
    }

    suspend fun importJson(
        current: List<HistoryEntry>,
        rawJson: String,
    ): Result<Pair<List<HistoryEntry>, Int>> {
        val imported = HistoryJsonCodec.decodeHistory(rawJson).getOrElse { return Result.failure(it) }
        val existingIds = current.mapTo(mutableSetOf()) { it.report.id }
        val newEntries = imported.filter { it.report.id !in existingIds }
        val merged = (imported + current.filter { imp -> imported.none { it.report.id == imp.report.id } })
            .sortedByDescending { it.savedAtEpochMs }
            .take(MAX_HISTORY_ENTRIES)
        return saveHistory(merged).map { merged to newEntries.size.coerceAtLeast(if (imported.isNotEmpty()) imported.size else 0) }
    }

    fun exportAllJson(entries: List<HistoryEntry>): String =
        HistoryJsonCodec.encodeHistory(entries)

    fun exportReportJson(report: LoadTestReport): String =
        HistoryJsonCodec.encodeSingleReport(report, savedAtEpochMs = clockEpochMs())

    suspend fun loadPresets(): Result<List<RequestPreset>> =
        bridge.readStorageFile(PRESETS_FILE_NAME).mapCatching { content ->
            if (content.isNullOrBlank()) {
                emptyList()
            } else {
                HistoryJsonCodec.decodePresets(content).getOrThrow()
            }
        }

    suspend fun savePresets(presets: List<RequestPreset>): Result<Unit> =
        bridge.writeStorageFile(PRESETS_FILE_NAME, HistoryJsonCodec.encodePresets(presets))

    private companion object {
        const val HISTORY_FILE_NAME = "history.json"
        const val PRESETS_FILE_NAME = "presets.json"
        const val MAX_HISTORY_ENTRIES = 200
    }
}

class SettingsStore(
    private val bridge: PlatformBridge,
) {
    suspend fun loadSettings(): Result<AppSettings> =
        bridge.readStorageFile(SETTINGS_FILE_NAME).mapCatching { content ->
            if (content.isNullOrBlank()) {
                AppSettings()
            } else {
                HistoryJsonCodec.decodeSettings(content).getOrThrow()
            }
        }

    suspend fun saveSettings(settings: AppSettings): Result<Unit> =
        bridge.writeStorageFile(SETTINGS_FILE_NAME, HistoryJsonCodec.encodeSettings(settings))

    private companion object {
        const val SETTINGS_FILE_NAME = "settings.json"
    }
}
