package org.dsqrwym.localload.storage

import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.metrics.LoadTestReport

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
    val ioThreads: Int = 0,
    val connectTimeoutMs: Long,
    val requestTimeoutMs: Long,
)
