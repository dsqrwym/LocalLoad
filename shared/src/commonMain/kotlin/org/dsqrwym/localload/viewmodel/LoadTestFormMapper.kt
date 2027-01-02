package org.dsqrwym.localload.viewmodel

import org.dsqrwym.localload.engine.capabilities.EngineCapabilities
import org.dsqrwym.localload.engine.config.EngineConstants
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpOptions
import org.dsqrwym.localload.engine.config.HttpVersion
import org.dsqrwym.localload.engine.config.LoadMode
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.config.RateSpec
import org.dsqrwym.localload.engine.config.SpecValidator
import org.dsqrwym.localload.engine.config.StopCondition
import org.dsqrwym.localload.engine.config.StopThresholds
import org.dsqrwym.localload.engine.config.ValidationResult

internal sealed interface SpecBuildResult {
    data class Success(val spec: LoadTestSpec) : SpecBuildResult
    data class Failure(val fieldErrors: Map<String, FormFieldError>) : SpecBuildResult
}

/**
 * Pure form-to-spec mapping, numeric input clamping, and config summary formatting.
 */
internal object LoadTestFormMapper {
    const val MIN_CONCURRENCY = 1
    const val MAX_CONCURRENCY = EngineConstants.MAX_CONCURRENCY
    const val DEFAULT_CONCURRENCY = 32
    const val DEFAULT_MAX_CONCURRENCY = 64
    const val MIN_PIPELINING = 1
    const val MAX_PIPELINING = EngineConstants.MAX_PIPELINING_FACTOR
    const val MIN_IO_THREADS = 0
    const val MAX_IO_THREADS = EngineConstants.MAX_IO_THREADS
    const val DEFAULT_IO_THREADS = 0
    const val MIN_DURATION_SEC = 1L
    const val MAX_DURATION_SEC = 86_400L
    const val DEFAULT_DURATION_SEC = 10L
    const val DEFAULT_RAMP_UP_SEC = 10L
    const val MIN_STEP_AT_SEC = 0L
    const val MAX_STEP_AT_SEC = 86_400L
    const val MIN_TOTAL_REQUESTS = 1L
    const val MAX_TOTAL_REQUESTS = 100_000_000L
    const val DEFAULT_TOTAL_REQUESTS = 1_000L
    const val MIN_WARMUP_SEC = 0L
    const val MAX_WARMUP_SEC = 3_600L
    const val MIN_TIMEOUT_MS = 1L
    const val MAX_TIMEOUT_MS = 300_000L
    const val DEFAULT_CONNECT_TIMEOUT_MS = EngineConstants.DEFAULT_CONNECT_TIMEOUT_MS
    const val DEFAULT_REQUEST_TIMEOUT_MS = EngineConstants.DEFAULT_REQUEST_TIMEOUT_MS
    const val MIN_POSITIVE_RPS = 0.1
    const val MIN_NON_NEGATIVE_RPS = 0.0
    const val MAX_RPS = EngineConstants.MAX_RPS
    const val DEFAULT_TARGET_RPS = 100.0
    const val DEFAULT_RAMP_START_RPS = 10.0
    const val MIN_ERROR_RATE_PCT = 0.0
    const val MAX_ERROR_RATE_PCT = 100.0
    const val DEFAULT_MAX_ERROR_RATE_PCT = 5.0

    fun buildSpec(form: LoadTestFormState, capabilities: EngineCapabilities): SpecBuildResult {
        val errors = LinkedHashMap<String, FormFieldError>()

        fun parseLong(field: String, raw: String): Long? {
            val v = raw.trim().toLongOrNull()
            if (v == null) errors[field] = FormFieldError(FormErrorKind.INVALID_NUMBER)
            return v
        }

        fun parseInt(field: String, raw: String): Int? {
            val v = raw.trim().toIntOrNull()
            if (v == null) errors[field] = FormFieldError(FormErrorKind.INVALID_NUMBER)
            return v
        }

        fun parseDouble(field: String, raw: String): Double? {
            val v = raw.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
            if (v == null) errors[field] = FormFieldError(FormErrorKind.INVALID_NUMBER)
            return v
        }

        val mode: LoadMode? = when (form.modeOption) {
            LoadModeOption.CLOSED_LOOP -> {
                val c = parseInt("mode.concurrency", form.concurrencyText)
                c?.let { LoadMode.ClosedLoop(concurrency = it) }
            }
            LoadModeOption.OPEN_CONSTANT -> {
                val maxC = parseInt("mode.maxConcurrency", form.maxConcurrencyText)
                val rps = parseDouble("mode.rate.rps", form.targetRpsText)
                if (maxC != null && rps != null) LoadMode.OpenLoop(RateSpec.Constant(rps), maxC) else null
            }
            LoadModeOption.OPEN_RAMP -> {
                val maxC = parseInt("mode.maxConcurrency", form.maxConcurrencyText)
                val startRps = parseDouble("mode.rate.startRps", form.rampStartRpsText)
                val targetRps = parseDouble("mode.rate.targetRps", form.rampTargetRpsText)
                val rampSec = parseLong("mode.rate.rampUpMs", form.rampUpSecText)
                if (maxC != null && startRps != null && targetRps != null && rampSec != null) {
                    LoadMode.OpenLoop(RateSpec.Ramp(startRps, targetRps, rampSec.secondsToMillisSaturated()), maxC)
                } else null
            }
            LoadModeOption.OPEN_STEP -> {
                val maxC = parseInt("mode.maxConcurrency", form.maxConcurrencyText)
                val stepPoints = mutableListOf<RateSpec.StepPoint>()
                var stepsOk = true
                for (step in form.steps) {
                    val atSec = step.atSec.trim().toLongOrNull()
                    val rps = step.rps.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
                    if (atSec == null || rps == null) {
                        stepsOk = false
                        errors["mode.rate.steps"] = FormFieldError(FormErrorKind.INVALID_NUMBER)
                    } else {
                        stepPoints.add(RateSpec.StepPoint(atMs = atSec.secondsToMillisSaturated(), rps = rps))
                    }
                }
                if (maxC != null && stepsOk) LoadMode.OpenLoop(RateSpec.Step(stepPoints), maxC) else null
            }
        }

        val stopCondition: StopCondition? = when (form.stopOption) {
            StopConditionOption.DURATION -> {
                val sec = parseLong("stopCondition.durationMs", form.durationSecText)
                sec?.let { StopCondition.Duration(durationMs = it.secondsToMillisSaturated()) }
            }
            StopConditionOption.TOTAL_REQUESTS -> {
                val count = parseLong("stopCondition.count", form.totalRequestsText)
                count?.let { StopCondition.TotalRequests(count = it) }
            }
        }

        val effectiveHttpVersion = if (capabilities.supportsHttpVersionSelection) form.httpVersion else HttpVersion.HTTP_1_1
        val isHttpsUrl = form.url.trim().startsWith("https://", ignoreCase = true)
        val usesHttp2OrAlpnPath = capabilities.supportsHttpVersionSelection && (
            effectiveHttpVersion == HttpVersion.HTTP_2 ||
                (effectiveHttpVersion == HttpVersion.AUTO && isHttpsUrl)
        )
        val effectiveKeepAlive =
            effectiveHttpVersion == HttpVersion.HTTP_2 || !capabilities.supportsKeepAlive || form.keepAlive
        val effectiveFollowRedirects = !usesHttp2OrAlpnPath && form.followRedirects
        val supportsPipeliningInContext = capabilities.supportsPipelining && when (effectiveHttpVersion) {
            HttpVersion.HTTP_2 -> true
            HttpVersion.AUTO -> isHttpsUrl || (form.modeOption == LoadModeOption.CLOSED_LOOP && effectiveKeepAlive)
            HttpVersion.HTTP_1_1 -> form.modeOption == LoadModeOption.CLOSED_LOOP && effectiveKeepAlive
        }
        val supportsIoThreads = capabilities.supportsExactConcurrency && capabilities.supportsPipelining

        val warmupSec = parseLong("warmupMs", form.warmupSecText)
        val connectTimeoutMs = if (capabilities.supportsConnectTimeout) {
            parseLong("http.connectTimeoutMs", form.connectTimeoutMsText)
        } else {
            DEFAULT_CONNECT_TIMEOUT_MS
        }
        val requestTimeoutMs = parseLong("http.requestTimeoutMs", form.requestTimeoutMsText)
        val pipelining = if (supportsPipeliningInContext) {
            parseInt("http.pipeliningFactor", form.pipeliningText)
        } else {
            1
        }
        val ioThreads = if (supportsIoThreads) {
            parseInt("http.ioThreads", form.ioThreadsText)
        } else {
            DEFAULT_IO_THREADS
        }
        val maxErrorPct = if (form.autoStopOnError) {
            parseDouble("thresholds.maxErrorRate", form.maxErrorRatePctText)
        } else {
            100.0
        }

        if (errors.isNotEmpty() || mode == null || stopCondition == null || warmupSec == null ||
            connectTimeoutMs == null || requestTimeoutMs == null || pipelining == null ||
            ioThreads == null || maxErrorPct == null
        ) {
            return SpecBuildResult.Failure(errors)
        }

        val headersMap = LinkedHashMap<String, String>()
        for (row in form.headers) {
            if (row.name.isNotBlank()) {
                headersMap[row.name.trim()] = row.value
            }
        }

        val bodyBytes = if (form.bodyText.isNotEmpty() && form.method.supportsRequestBody()) {
            form.bodyText.encodeToByteArray()
        } else {
            null
        }

        val candidate = LoadTestSpec(
            url = form.url,
            method = form.method,
            headers = headersMap,
            body = bodyBytes,
            mode = mode,
            stopCondition = stopCondition,
            warmupMs = warmupSec.secondsToMillisSaturated(),
            http = HttpOptions(
                version = effectiveHttpVersion,
                connectTimeoutMs = connectTimeoutMs,
                requestTimeoutMs = requestTimeoutMs,
                keepAlive = effectiveKeepAlive,
                compression = capabilities.supportsCompressionControl && form.compression,
                followRedirects = effectiveFollowRedirects,
                allowInsecureTls = capabilities.supportsInsecureTls && form.allowInsecureTls,
                pipeliningFactor = pipelining,
                ioThreads = ioThreads,
            ),
            thresholds = StopThresholds(
                autoStopOnError = form.autoStopOnError,
                maxErrorRate = maxErrorPct / 100.0,
            ),
            label = form.label.trim().ifEmpty { null },
        )

        val validation = SpecValidator.validate(candidate)
        if (validation is ValidationResult.Invalid) {
            for (err in validation.errors) {
                errors[err.field] = FormFieldError(FormErrorKind.VALIDATION_ERROR, err.code)
            }
            return SpecBuildResult.Failure(errors)
        }

        return SpecBuildResult.Success(candidate)
    }

    fun LoadTestFormState.normalizeBounds(): LoadTestFormState = copy(
        concurrencyText = normalizeInt(concurrencyText, MIN_CONCURRENCY, MAX_CONCURRENCY, DEFAULT_CONCURRENCY),
        maxConcurrencyText = normalizeInt(maxConcurrencyText, MIN_CONCURRENCY, MAX_CONCURRENCY, DEFAULT_MAX_CONCURRENCY),
        targetRpsText = normalizeDecimal(targetRpsText, MIN_POSITIVE_RPS, MAX_RPS, DEFAULT_TARGET_RPS),
        rampStartRpsText = normalizeDecimal(rampStartRpsText, MIN_NON_NEGATIVE_RPS, MAX_RPS, DEFAULT_RAMP_START_RPS),
        rampTargetRpsText = normalizeDecimal(rampTargetRpsText, MIN_POSITIVE_RPS, MAX_RPS, DEFAULT_TARGET_RPS),
        rampUpSecText = normalizeLong(rampUpSecText, MIN_DURATION_SEC, MAX_DURATION_SEC, DEFAULT_RAMP_UP_SEC),
        steps = steps.map { step ->
            step.copy(
                atSec = normalizeLong(step.atSec, MIN_STEP_AT_SEC, MAX_STEP_AT_SEC, 0L),
                rps = normalizeDecimal(step.rps, MIN_NON_NEGATIVE_RPS, MAX_RPS, DEFAULT_TARGET_RPS),
            )
        },
        durationSecText = normalizeLong(durationSecText, MIN_DURATION_SEC, MAX_DURATION_SEC, DEFAULT_DURATION_SEC),
        totalRequestsText = normalizeLong(totalRequestsText, MIN_TOTAL_REQUESTS, MAX_TOTAL_REQUESTS, DEFAULT_TOTAL_REQUESTS),
        warmupSecText = normalizeLong(warmupSecText, MIN_WARMUP_SEC, MAX_WARMUP_SEC, 0L),
        pipeliningText = normalizeInt(pipeliningText, MIN_PIPELINING, MAX_PIPELINING, 1),
        ioThreadsText = normalizeInt(ioThreadsText, MIN_IO_THREADS, MAX_IO_THREADS, DEFAULT_IO_THREADS),
        connectTimeoutMsText = normalizeLong(connectTimeoutMsText, MIN_TIMEOUT_MS, MAX_TIMEOUT_MS, DEFAULT_CONNECT_TIMEOUT_MS),
        requestTimeoutMsText = normalizeLong(requestTimeoutMsText, MIN_TIMEOUT_MS, MAX_TIMEOUT_MS, DEFAULT_REQUEST_TIMEOUT_MS),
        maxErrorRatePctText = normalizeDecimal(maxErrorRatePctText, MIN_ERROR_RATE_PCT, MAX_ERROR_RATE_PCT, DEFAULT_MAX_ERROR_RATE_PCT),
    )

    fun sanitizeIntInput(raw: String, min: Int, max: Int): String {
        val digits = raw.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        val parsed = digits.toLongOrNull() ?: return max.toString()
        return parsed.coerceIn(min.toLong(), max.toLong()).toString()
    }

    fun sanitizeLongInput(raw: String, min: Long, max: Long): String {
        val digits = raw.filter { it.isDigit() }
        if (digits.isEmpty()) return ""
        val parsed = digits.toLongOrNull() ?: return max.toString()
        return parsed.coerceIn(min, max).toString()
    }

    fun sanitizeDecimalInput(raw: String, min: Double, max: Double): String {
        val cleaned = buildString(raw.length) {
            var seenDot = false
            for (ch in raw) {
                when {
                    ch.isDigit() -> append(ch)
                    ch == '.' && !seenDot -> {
                        seenDot = true
                        append(ch)
                    }
                }
            }
        }
        if (cleaned.isEmpty() || cleaned == ".") return cleaned
        val parsed = cleaned.toDoubleOrNull() ?: return max.formatCleanBound()
        if (!parsed.isFinite() || parsed > max) return max.formatCleanBound()
        if (!cleaned.contains('.') && min >= 1.0 && parsed < min) return min.formatCleanBound()
        return cleaned
    }

    fun LoadTestSpec.formatConfigSummary(): String = buildString {
        when (val currentMode = mode) {
            is LoadMode.ClosedLoop -> append("Closed c=${currentMode.concurrency}")
            is LoadMode.OpenLoop -> when (val rate = currentMode.rate) {
                is RateSpec.Constant -> append("Open ${rate.rps.formatCleanBound()} RPS (max c=${currentMode.maxConcurrency})")
                is RateSpec.Ramp -> append("Ramp ${rate.startRps.formatCleanBound()}→${rate.targetRps.formatCleanBound()} RPS (max c=${currentMode.maxConcurrency})")
                is RateSpec.Step -> append("Step ${rate.steps.size}x (max c=${currentMode.maxConcurrency})")
                is RateSpec.Composite -> append("Composite (max c=${currentMode.maxConcurrency})")
            }
        }
        if (http.version == HttpVersion.HTTP_2) {
            append(" • HTTP/2")
        }
        if (http.pipeliningFactor > 1) {
            val factorPrefix = if (http.version == HttpVersion.HTTP_2) "s" else "p"
            append(" • $factorPrefix=${http.pipeliningFactor}")
        }
        if (http.ioThreads > 0) {
            append(" • io=${http.ioThreads}")
        }
        when (val stop = stopCondition) {
            is StopCondition.Duration -> append(" • ${stop.durationMs / 1_000L}s")
            is StopCondition.TotalRequests -> append(" • ${stop.count} req")
        }
        if (warmupMs > 0L) {
            append(" • w=${warmupMs / 1_000L}s")
        }
    }

    private fun normalizeInt(raw: String, min: Int, max: Int, defaultValue: Int): String {
        val parsed = raw.trim().toLongOrNull() ?: return defaultValue.toString()
        return parsed.coerceIn(min.toLong(), max.toLong()).toString()
    }

    private fun normalizeLong(raw: String, min: Long, max: Long, defaultValue: Long): String {
        val parsed = raw.trim().toLongOrNull() ?: return defaultValue.toString()
        return parsed.coerceIn(min, max).toString()
    }

    private fun normalizeDecimal(raw: String, min: Double, max: Double, defaultValue: Double): String {
        val parsed = raw.trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: return defaultValue.formatCleanBound()
        return parsed.coerceIn(min, max).formatCleanBound()
    }

    private fun Long.secondsToMillisSaturated(): Long = when {
        this > Long.MAX_VALUE / 1_000L -> Long.MAX_VALUE
        this < Long.MIN_VALUE / 1_000L -> Long.MIN_VALUE
        else -> this * 1_000L
    }

    internal fun Double.formatCleanBound(): String {
        val asLong = toLong()
        return if (this == asLong.toDouble()) asLong.toString() else toString()
    }
}

fun HttpMethod.supportsRequestBody(): Boolean =
    this == HttpMethod.POST ||
        this == HttpMethod.PUT ||
        this == HttpMethod.PATCH ||
        this == HttpMethod.DELETE
