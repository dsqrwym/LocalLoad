package org.dsqrwym.localload.engine.config

public object EngineConstants {
    public const val DEFAULT_CONNECT_TIMEOUT_MS: Long = 3_000L
    public const val DEFAULT_REQUEST_TIMEOUT_MS: Long = 10_000L
    public const val DEFAULT_KEEP_ALIVE_DURATION_MS: Long = 15_000L
    public const val DEFAULT_DURATION_MS: Long = 30_000L
    public const val DEFAULT_CONCURRENCY: Int = 64
    public const val DEFAULT_SAMPLE_INTERVAL_MS: Long = 500L
    public const val MIN_SAMPLE_INTERVAL_MS: Long = 100L
    public const val MAX_CONCURRENCY: Int = 100_000
    public const val MAX_PIPELINING_FACTOR: Int = 64
}

internal const val HISTOGRAM_LOWEST_NS: Long = 1_000L
internal const val HISTOGRAM_HIGHEST_NS: Long = 60_000_000_000L
internal const val HISTOGRAM_SIGNIFICANT_DIGITS: Int = 3

internal const val HTTP_STATUS_MIN: Int = 100
internal const val HTTP_STATUS_MAX: Int = 599
internal const val HTTP_STATUS_SLOTS: Int = HTTP_STATUS_MAX - HTTP_STATUS_MIN + 1
internal const val HTTP_SUCCESS_MIN: Int = 200
internal const val HTTP_SUCCESS_MAX: Int = 299

internal const val HTTP_DEFAULT_PORT: Int = 80
internal const val HTTPS_DEFAULT_PORT: Int = 443
internal const val MIN_TCP_PORT: Int = 1
internal const val MAX_TCP_PORT: Int = 65_535

internal const val NS_PER_SECOND: Long = 1_000_000_000L
internal const val NS_PER_MILLISECOND: Long = 1_000_000L
internal const val NS_PER_MICROSECOND: Long = 1_000L
internal const val MS_PER_SECOND: Long = 1_000L
internal const val INITIAL_SECOND_BUCKETS_CAPACITY: Int = 64
