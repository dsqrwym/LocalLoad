package org.dsqrwym.localload.engine.config

public enum class ValidationErrorCode {
    INVALID_URL,
    UNSUPPORTED_SCHEME,
    INVALID_PORT,
    INVALID_HEADER_NAME,
    INVALID_HEADER_VALUE,
    INVALID_CONCURRENCY,
    INVALID_DURATION,
    INVALID_REQUEST_COUNT,
    INVALID_WARMUP,
    INVALID_TIMEOUT,
    INVALID_PIPELINING_FACTOR,
    INVALID_IO_THREADS,
    INVALID_ERROR_RATE,
    INVALID_RATE_SPEC,
    INVALID_SAMPLE_INTERVAL,
}

public data class ValidationError(
    public val field: String,
    public val code: ValidationErrorCode,
    public val message: String,
)

public sealed interface ValidationResult<out T> {
    public data class Valid<T>(public val value: T) : ValidationResult<T>
    public data class Invalid(public val errors: List<ValidationError>) : ValidationResult<Nothing>
}

internal data class ParsedUrl(
    val scheme: String,
    val isTls: Boolean,
    val host: String,
    val port: Int,
    val hostHeader: String,
    val pathAndQuery: String,
)

/**
 * 已在入口完成校验与归一化的内部请求规格；进入驱动热路径后视为绝对可信数据。
 */
internal class PreparedRequestSpec(
    val spec: LoadTestSpec,
    val url: ParsedUrl,
    val normalizedHeaders: List<Pair<String, String>>,
    val bodyBytes: ByteArray,
)

public class ValidatedLoadTestSpec internal constructor(
    public val spec: LoadTestSpec,
    internal val prepared: PreparedRequestSpec,
)

public object SpecValidator {
    private val emptyBytes = ByteArray(0)

    internal fun parseUrlOrNull(rawUrl: String): ParsedUrl? =
        parseAndValidateUrl(rawUrl, mutableListOf())

    public fun validate(spec: LoadTestSpec): ValidationResult<ValidatedLoadTestSpec> {
        val errors = mutableListOf<ValidationError>()
        val parsedUrl = parseAndValidateUrl(spec.url, errors)

        when (val mode = spec.mode) {
            is LoadMode.ClosedLoop -> {
                if (mode.concurrency !in 1..EngineConstants.MAX_CONCURRENCY) {
                    errors.add(
                        ValidationError(
                            field = "mode.concurrency",
                            code = ValidationErrorCode.INVALID_CONCURRENCY,
                            message = "Concurrency must be between 1 and ${EngineConstants.MAX_CONCURRENCY}.",
                        )
                    )
                }
            }

            is LoadMode.OpenLoop -> {
                if (mode.maxConcurrency !in 1..EngineConstants.MAX_CONCURRENCY) {
                    errors.add(
                        ValidationError(
                            field = "mode.maxConcurrency",
                            code = ValidationErrorCode.INVALID_CONCURRENCY,
                            message = "Max concurrency must be between 1 and ${EngineConstants.MAX_CONCURRENCY}.",
                        )
                    )
                }
                validateRateSpec(mode.rate, spec.stopCondition, errors)
            }
        }

        when (val stop = spec.stopCondition) {
            is StopCondition.Duration -> {
                if (stop.durationMs <= 0L) {
                    errors.add(
                        ValidationError(
                            field = "stopCondition.durationMs",
                            code = ValidationErrorCode.INVALID_DURATION,
                            message = "Duration must be greater than 0 ms.",
                        )
                    )
                }
            }

            is StopCondition.TotalRequests -> {
                if (stop.count <= 0L) {
                    errors.add(
                        ValidationError(
                            field = "stopCondition.count",
                            code = ValidationErrorCode.INVALID_REQUEST_COUNT,
                            message = "Total request count must be greater than 0.",
                        )
                    )
                }
            }
        }

        if (spec.warmupMs < 0L) {
            errors.add(
                ValidationError(
                    field = "warmupMs",
                    code = ValidationErrorCode.INVALID_WARMUP,
                    message = "Warmup duration must be >= 0 ms.",
                )
            )
        }

        if (spec.sampleIntervalMs < EngineConstants.MIN_SAMPLE_INTERVAL_MS) {
            errors.add(
                ValidationError(
                    field = "sampleIntervalMs",
                    code = ValidationErrorCode.INVALID_SAMPLE_INTERVAL,
                    message = "Sample interval must be >= ${EngineConstants.MIN_SAMPLE_INTERVAL_MS} ms.",
                )
            )
        }

        if (spec.http.connectTimeoutMs <= 0L) {
            errors.add(
                ValidationError(
                    field = "http.connectTimeoutMs",
                    code = ValidationErrorCode.INVALID_TIMEOUT,
                    message = "Connect timeout must be greater than 0 ms.",
                )
            )
        }
        if (spec.http.requestTimeoutMs <= 0L) {
            errors.add(
                ValidationError(
                    field = "http.requestTimeoutMs",
                    code = ValidationErrorCode.INVALID_TIMEOUT,
                    message = "Request timeout must be greater than 0 ms.",
                )
            )
        }
        if (spec.http.pipeliningFactor !in 1..EngineConstants.MAX_PIPELINING_FACTOR) {
            errors.add(
                ValidationError(
                    field = "http.pipeliningFactor",
                    code = ValidationErrorCode.INVALID_PIPELINING_FACTOR,
                    message = "Pipelining factor must be between 1 and ${EngineConstants.MAX_PIPELINING_FACTOR}.",
                )
            )
        }
        if (spec.http.ioThreads !in 0..EngineConstants.MAX_IO_THREADS) {
            errors.add(
                ValidationError(
                    field = "http.ioThreads",
                    code = ValidationErrorCode.INVALID_IO_THREADS,
                    message = "IO threads must be between 0 (auto) and ${EngineConstants.MAX_IO_THREADS}.",
                )
            )
        }

        if (!spec.thresholds.maxErrorRate.isFinite() || spec.thresholds.maxErrorRate !in 0.0..1.0) {
            errors.add(
                ValidationError(
                    field = "thresholds.maxErrorRate",
                    code = ValidationErrorCode.INVALID_ERROR_RATE,
                    message = "Max error rate must be within [0.0, 1.0].",
                )
            )
        }

        val normalizedCustomHeaders = mutableListOf<Pair<String, String>>()
        val presentLowerNames = mutableSetOf<String>()
        for ([rawName, rawValue] in spec.headers) {
            val name = rawName.trim()
            if (name.isEmpty() || !name.isValidHeaderName()) {
                errors.add(
                    ValidationError(
                        field = "headers.$rawName",
                        code = ValidationErrorCode.INVALID_HEADER_NAME,
                        message = "Header name contains illegal characters or is blank.",
                    )
                )
                continue
            }
            if (rawValue.indexOf('\r') >= 0 || rawValue.indexOf('\n') >= 0) {
                errors.add(
                    ValidationError(
                        field = "headers.$name",
                        code = ValidationErrorCode.INVALID_HEADER_VALUE,
                        message = "Header value must not contain CR or LF characters.",
                    )
                )
                continue
            }
            val trimmedValue = rawValue.trim()
            normalizedCustomHeaders.add(name to trimmedValue)
            presentLowerNames.add(name.lowercase())
        }

        if (errors.isNotEmpty() || parsedUrl == null) {
            return ValidationResult.Invalid(errors)
        }

        val bodyBytes = spec.body?.copyOf() ?: emptyBytes
        val headers = mutableListOf<Pair<String, String>>()
        if ("host" !in presentLowerNames) {
            headers.add("Host" to parsedUrl.hostHeader)
        }
        headers.addAll(normalizedCustomHeaders)
        if ("connection" !in presentLowerNames) {
            headers.add("Connection" to if (spec.http.keepAlive) "keep-alive" else "close")
        }
        if ("accept-encoding" !in presentLowerNames) {
            headers.add("Accept-Encoding" to if (spec.http.compression) "gzip, deflate" else "identity")
        }
        val expectsBodyLength = bodyBytes.isNotEmpty() ||
            spec.method == HttpMethod.POST ||
            spec.method == HttpMethod.PUT ||
            spec.method == HttpMethod.PATCH
        if (expectsBodyLength && "content-length" !in presentLowerNames && "transfer-encoding" !in presentLowerNames) {
            headers.add("Content-Length" to bodyBytes.size.toString())
        }

        val normalizedSpec = spec.copy(
            url = spec.url.trim(),
            body = if (spec.body == null) null else bodyBytes,
            headers = headers.toMap(LinkedHashMap()),
        )
        val prepared = PreparedRequestSpec(
            spec = normalizedSpec,
            url = parsedUrl,
            normalizedHeaders = headers,
            bodyBytes = bodyBytes,
        )
        return ValidationResult.Valid(ValidatedLoadTestSpec(normalizedSpec, prepared))
    }

    private fun parseAndValidateUrl(
        rawUrl: String,
        errors: MutableList<ValidationError>,
    ): ParsedUrl? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.any { it == '\r' || it == '\n' || it == ' ' || it == '\t' }) {
            errors.add(
                ValidationError("url", ValidationErrorCode.INVALID_URL, "URL must not be blank or contain whitespace.")
            )
            return null
        }

        val schemeSep = trimmed.indexOf("://")
        if (schemeSep <= 0) {
            errors.add(
                ValidationError("url", ValidationErrorCode.INVALID_URL, "URL must include http:// or https:// scheme.")
            )
            return null
        }

        val scheme = trimmed.substring(0, schemeSep).lowercase()
        val isTls = when (scheme) {
            "http" -> false
            "https" -> true
            else -> {
                errors.add(
                    ValidationError(
                        "url",
                        ValidationErrorCode.UNSUPPORTED_SCHEME,
                        "Unsupported URL scheme '$scheme'. Only http and https are supported.",
                    )
                )
                return null
            }
        }

        val afterScheme = trimmed.substring(schemeSep + 3)
        val withoutFragment = afterScheme.substringBefore('#')
        val pathStart = withoutFragment.indexOfAny(charArrayOf('/', '?'))
        val authority = if (pathStart >= 0) withoutFragment.substring(0, pathStart) else withoutFragment
        val rawPathAndQuery = if (pathStart >= 0) withoutFragment.substring(pathStart) else "/"
        val pathAndQuery = if (rawPathAndQuery.startsWith('?')) "/$rawPathAndQuery" else rawPathAndQuery

        if (authority.isEmpty() || authority.contains('@')) {
            errors.add(
                ValidationError("url", ValidationErrorCode.INVALID_URL, "URL authority is missing or contains userinfo.")
            )
            return null
        }

        val defaultPort = if (isTls) HTTPS_DEFAULT_PORT else HTTP_DEFAULT_PORT
        val host: String
        val port: Int
        val hostHeader: String

        if (authority.startsWith('[')) {
            val closingBracket = authority.indexOf(']')
            if (closingBracket <= 1) {
                errors.add(
                    ValidationError("url", ValidationErrorCode.INVALID_URL, "Malformed IPv6 host in URL.")
                )
                return null
            }
            val bracketedHost = authority.substring(0, closingBracket + 1)
            host = authority.substring(1, closingBracket)
            val rest = authority.substring(closingBracket + 1)
            if (rest.isEmpty()) {
                port = defaultPort
                hostHeader = bracketedHost
            } else if (rest.startsWith(':')) {
                val parsedPort = rest.substring(1).toIntOrNull()
                if (parsedPort == null || parsedPort !in MIN_TCP_PORT..MAX_TCP_PORT) {
                    errors.add(
                        ValidationError("url", ValidationErrorCode.INVALID_PORT, "Port must be between 1 and 65535.")
                    )
                    return null
                }
                port = parsedPort
                hostHeader = if (port == defaultPort) bracketedHost else "$bracketedHost:$port"
            } else {
                errors.add(
                    ValidationError("url", ValidationErrorCode.INVALID_URL, "Malformed authority after IPv6 host.")
                )
                return null
            }
        } else {
            val colonIdx = authority.lastIndexOf(':')
            if (colonIdx >= 0) {
                if (authority.indexOf(':') != colonIdx) {
                    errors.add(
                        ValidationError("url", ValidationErrorCode.INVALID_URL, "IPv6 addresses must be enclosed in brackets.")
                    )
                    return null
                }
                host = authority.substring(0, colonIdx)
                val parsedPort = authority.substring(colonIdx + 1).toIntOrNull()
                if (host.isEmpty()) {
                    errors.add(
                        ValidationError("url", ValidationErrorCode.INVALID_URL, "URL host is empty.")
                    )
                    return null
                }
                if (parsedPort == null || parsedPort !in MIN_TCP_PORT..MAX_TCP_PORT) {
                    errors.add(
                        ValidationError("url", ValidationErrorCode.INVALID_PORT, "Port must be between 1 and 65535.")
                    )
                    return null
                }
                port = parsedPort
                hostHeader = if (port == defaultPort) host else "$host:$port"
            } else {
                host = authority
                port = defaultPort
                hostHeader = host
            }
        }

        if (host.isEmpty()) {
            errors.add(ValidationError("url", ValidationErrorCode.INVALID_URL, "URL host is empty."))
            return null
        }

        return ParsedUrl(
            scheme = scheme,
            isTls = isTls,
            host = host,
            port = port,
            hostHeader = hostHeader,
            pathAndQuery = pathAndQuery.ifEmpty { "/" },
        )
    }

    private fun validateRateSpec(
        rate: RateSpec,
        stopCondition: StopCondition,
        errors: MutableList<ValidationError>,
    ) {
        when (rate) {
            is RateSpec.Constant -> {
                if (!rate.rps.isFinite() || rate.rps <= 0.0 || rate.rps > EngineConstants.MAX_RPS) {
                    errors.add(
                        ValidationError(
                            "mode.rate.rps",
                            ValidationErrorCode.INVALID_RATE_SPEC,
                            "Constant RPS must be finite and within (0, ${EngineConstants.MAX_RPS}].",
                        )
                    )
                }
            }

            is RateSpec.Ramp -> {
                if (!rate.startRps.isFinite() || rate.startRps < 0.0 || rate.startRps > EngineConstants.MAX_RPS) {
                    errors.add(
                        ValidationError(
                            "mode.rate.startRps",
                            ValidationErrorCode.INVALID_RATE_SPEC,
                            "Start RPS must be finite and within [0, ${EngineConstants.MAX_RPS}].",
                        )
                    )
                }
                if (!rate.targetRps.isFinite() || rate.targetRps <= 0.0 || rate.targetRps > EngineConstants.MAX_RPS) {
                    errors.add(
                        ValidationError(
                            "mode.rate.targetRps",
                            ValidationErrorCode.INVALID_RATE_SPEC,
                            "Target RPS must be finite and within (0, ${EngineConstants.MAX_RPS}].",
                        )
                    )
                }
                if (rate.rampUpMs <= 0L) {
                    errors.add(
                        ValidationError("mode.rate.rampUpMs", ValidationErrorCode.INVALID_RATE_SPEC, "Ramp-up duration must be > 0 ms.")
                    )
                }
            }

            is RateSpec.Step -> {
                if (rate.steps.isEmpty()) {
                    errors.add(
                        ValidationError("mode.rate.steps", ValidationErrorCode.INVALID_RATE_SPEC, "Step rate must define at least one step.")
                    )
                } else if (rate.steps.any { it.atMs < 0L || !it.rps.isFinite() || it.rps < 0.0 || it.rps > EngineConstants.MAX_RPS }) {
                    errors.add(
                        ValidationError(
                            "mode.rate.steps",
                            ValidationErrorCode.INVALID_RATE_SPEC,
                            "Step points require atMs >= 0 and finite rps within [0, ${EngineConstants.MAX_RPS}].",
                        )
                    )
                } else if (rate.steps.none { it.rps > 0.0 }) {
                    errors.add(
                        ValidationError(
                            "mode.rate.steps",
                            ValidationErrorCode.INVALID_RATE_SPEC,
                            "Step rate must include at least one step with RPS > 0.",
                        )
                    )
                } else if (stopCondition is StopCondition.TotalRequests) {
                    val sorted = rate.steps.sortedBy { it.atMs }
                    if (sorted.last().rps <= 0.0) {
                        errors.add(
                            ValidationError(
                                "mode.rate.steps",
                                ValidationErrorCode.INVALID_RATE_SPEC,
                                "Final step RPS must be > 0 when stopping by total requests.",
                            )
                        )
                    }
                }
            }

            is RateSpec.Composite -> {
                if (rate.segments.isEmpty()) {
                    errors.add(
                        ValidationError("mode.rate.segments", ValidationErrorCode.INVALID_RATE_SPEC, "Composite rate must define at least one segment.")
                    )
                } else if (
                    rate.segments.any {
                        it.fromMs < 0L || it.toMs <= it.fromMs || !it.rps.isFinite() || it.rps < 0.0 || it.rps > EngineConstants.MAX_RPS
                    }
                ) {
                    errors.add(
                        ValidationError(
                            "mode.rate.segments",
                            ValidationErrorCode.INVALID_RATE_SPEC,
                            "Segments require 0 <= fromMs < toMs and finite rps within [0, ${EngineConstants.MAX_RPS}].",
                        )
                    )
                } else if (rate.segments.none { it.rps > 0.0 }) {
                    errors.add(
                        ValidationError(
                            "mode.rate.segments",
                            ValidationErrorCode.INVALID_RATE_SPEC,
                            "Composite rate must include at least one segment with RPS > 0.",
                        )
                    )
                } else if (stopCondition is StopCondition.TotalRequests && stopCondition.count > 0L) {
                    val maxExpected = rate.segments.sumOf {
                        ((it.toMs - it.fromMs).toDouble() / MS_PER_SECOND.toDouble()) * it.rps
                    }
                    if (maxExpected < stopCondition.count.toDouble()) {
                        errors.add(
                            ValidationError(
                                "mode.rate.segments",
                                ValidationErrorCode.INVALID_RATE_SPEC,
                                "Composite schedule capacity ($maxExpected requests) is below total request count (${stopCondition.count}).",
                            )
                        )
                    }
                }
            }
        }
    }

    // RFC 9110 tchar token check for HTTP field names.
    private fun String.isValidHeaderName(): Boolean {
        for (ch in this) {
            val isTokenChar =
                ch in 'a'..'z' ||
                    ch in 'A'..'Z' ||
                    ch in '0'..'9' ||
                    ch in "!#$%&'*+-.^_`|~"
            if (!isTokenChar) return false
        }
        return true
    }
}
