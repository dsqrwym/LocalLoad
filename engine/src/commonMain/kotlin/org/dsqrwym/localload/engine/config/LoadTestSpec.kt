package org.dsqrwym.localload.engine.config

public sealed interface LoadMode {
    /** 固定并发连接闭环压测（autocannon / wrk 语义） */
    public data class ClosedLoop(public val concurrency: Int) : LoadMode

    /** 按计划发射节奏调度的开放环压测，支持协调遗漏修正 */
    public data class OpenLoop(
        public val rate: RateSpec,
        public val maxConcurrency: Int,
    ) : LoadMode
}

public sealed interface RateSpec {
    public data class Constant(public val rps: Double) : RateSpec

    public data class Ramp(
        public val startRps: Double,
        public val targetRps: Double,
        public val rampUpMs: Long,
    ) : RateSpec

    public data class Step(public val steps: List<StepPoint>) : RateSpec

    public data class Composite(public val segments: List<Segment>) : RateSpec

    public data class StepPoint(
        public val atMs: Long,
        public val rps: Double,
    )

    public data class Segment(
        public val fromMs: Long,
        public val toMs: Long,
        public val rps: Double,
    )
}

public sealed interface StopCondition {
    public data class Duration(public val durationMs: Long) : StopCondition

    public data class TotalRequests(public val count: Long) : StopCondition
}

public data class StopThresholds(
    public val autoStopOnError: Boolean = false,
    public val maxErrorRate: Double = 1.0,
)

public data class LoadTestSpec(
    public val url: String,
    public val method: HttpMethod = HttpMethod.GET,
    public val headers: Map<String, String> = emptyMap(),
    public val body: ByteArray? = null,
    public val mode: LoadMode = LoadMode.ClosedLoop(concurrency = EngineConstants.DEFAULT_CONCURRENCY),
    public val stopCondition: StopCondition = StopCondition.Duration(durationMs = EngineConstants.DEFAULT_DURATION_MS),
    public val warmupMs: Long = 0L,
    public val sampleIntervalMs: Long = EngineConstants.DEFAULT_SAMPLE_INTERVAL_MS,
    public val http: HttpOptions = HttpOptions(),
    public val thresholds: StopThresholds = StopThresholds(),
    public val label: String? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is LoadTestSpec) return false
        if (url != other.url) return false
        if (method != other.method) return false
        if (headers != other.headers) return false
        if (body != null) {
            if (other.body == null || !body.contentEquals(other.body)) return false
        } else if (other.body != null) {
            return false
        }
        if (mode != other.mode) return false
        if (stopCondition != other.stopCondition) return false
        if (warmupMs != other.warmupMs) return false
        if (sampleIntervalMs != other.sampleIntervalMs) return false
        if (http != other.http) return false
        if (thresholds != other.thresholds) return false
        if (label != other.label) return false
        return true
    }

    override fun hashCode(): Int {
        var result = url.hashCode()
        result = 31 * result + method.hashCode()
        result = 31 * result + headers.hashCode()
        result = 31 * result + (body?.contentHashCode() ?: 0)
        result = 31 * result + mode.hashCode()
        result = 31 * result + stopCondition.hashCode()
        result = 31 * result + warmupMs.hashCode()
        result = 31 * result + sampleIntervalMs.hashCode()
        result = 31 * result + http.hashCode()
        result = 31 * result + thresholds.hashCode()
        result = 31 * result + (label?.hashCode() ?: 0)
        return result
    }
}
