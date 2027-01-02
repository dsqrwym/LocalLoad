package org.dsqrwym.localload.engine

import org.dsqrwym.localload.engine.config.EngineConstants
import org.dsqrwym.localload.engine.config.HttpMethod
import org.dsqrwym.localload.engine.config.HttpOptions
import org.dsqrwym.localload.engine.config.LoadMode
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.config.RateSpec
import org.dsqrwym.localload.engine.config.SpecValidator
import org.dsqrwym.localload.engine.config.StopCondition
import org.dsqrwym.localload.engine.config.StopThresholds
import org.dsqrwym.localload.engine.config.ValidationErrorCode
import org.dsqrwym.localload.engine.config.ValidationResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class SpecValidatorTest {
    @Test
    fun acceptsValidHttpAndHttpsUrlsAndNormalizesHeaders() {
        val result = SpecValidator.validate(
            LoadTestSpec(
                url = "HTTP://Example.COM/api/items?a=1#section",
                method = HttpMethod.POST,
                headers = mapOf("X-Test" to "  hello  "),
                body = "{\"ok\":true}".encodeToByteArray(),
                http = HttpOptions(keepAlive = true, compression = false),
            )
        )

        val valid = assertIs<ValidationResult.Valid<*>>(result).value as org.dsqrwym.localload.engine.config.ValidatedLoadTestSpec
        assertEquals("http", valid.prepared.url.scheme)
        assertEquals(false, valid.prepared.url.isTls)
        assertEquals("Example.COM", valid.prepared.url.host)
        assertEquals(80, valid.prepared.url.port)
        assertEquals("Example.COM", valid.prepared.url.hostHeader)
        assertEquals("/api/items?a=1", valid.prepared.url.pathAndQuery)

        val headers = valid.prepared.normalizedHeaders.toMap()
        assertEquals("Example.COM", headers["Host"])
        assertEquals("hello", headers["X-Test"])
        assertEquals("keep-alive", headers["Connection"])
        assertEquals("identity", headers["Accept-Encoding"])
        assertEquals("11", headers["Content-Length"])
    }

    @Test
    fun acceptsIpv6WithExplicitPortAndQueryOnly() {
        val result = SpecValidator.validate(
            LoadTestSpec(url = "https://[::1]:8443?ping=1")
        )
        val valid = assertIs<ValidationResult.Valid<*>>(result).value as org.dsqrwym.localload.engine.config.ValidatedLoadTestSpec
        assertTrue(valid.prepared.url.isTls)
        assertEquals("::1", valid.prepared.url.host)
        assertEquals(8443, valid.prepared.url.port)
        assertEquals("[::1]:8443", valid.prepared.url.hostHeader)
        assertEquals("/?ping=1", valid.prepared.url.pathAndQuery)
    }

    @Test
    fun respectsExplicitAcceptEncodingAndConnectionClose() {
        val result = SpecValidator.validate(
            LoadTestSpec(
                url = "https://example.com:443",
                headers = mapOf("accept-encoding" to "br"),
                http = HttpOptions(keepAlive = false, compression = true),
            )
        )
        val valid = assertIs<ValidationResult.Valid<*>>(result).value as org.dsqrwym.localload.engine.config.ValidatedLoadTestSpec
        val headers = valid.prepared.normalizedHeaders.toMap()
        assertEquals("example.com", headers["Host"])
        assertEquals("close", headers["Connection"])
        assertEquals("br", headers["accept-encoding"])
    }

    @Test
    fun rejectsInvalidUrlSchemesPortsAndWhitespace() {
        val badScheme = SpecValidator.validate(LoadTestSpec(url = "ftp://example.com/file"))
        assertTrue(assertIs<ValidationResult.Invalid>(badScheme).errors.any { it.code == ValidationErrorCode.UNSUPPORTED_SCHEME })

        val badPort = SpecValidator.validate(LoadTestSpec(url = "http://localhost:99999/"))
        assertTrue(assertIs<ValidationResult.Invalid>(badPort).errors.any { it.code == ValidationErrorCode.INVALID_PORT })

        val blankUrl = SpecValidator.validate(LoadTestSpec(url = "   "))
        assertTrue(assertIs<ValidationResult.Invalid>(blankUrl).errors.any { it.code == ValidationErrorCode.INVALID_URL })

        val spaceInUrl = SpecValidator.validate(LoadTestSpec(url = "http://localhost/has space"))
        assertTrue(assertIs<ValidationResult.Invalid>(spaceInUrl).errors.any { it.code == ValidationErrorCode.INVALID_URL })
    }

    @Test
    fun rejectsHeaderInjectionAndInvalidNames() {
        val result = SpecValidator.validate(
            LoadTestSpec(
                url = "http://127.0.0.1:8080/health",
                headers = mapOf(
                    "Bad Header" to "value",
                    "X-Injected" to "ok\r\nEvil: true",
                ),
            )
        )
        val codes = assertIs<ValidationResult.Invalid>(result).errors.map { it.code }.toSet()
        assertTrue(ValidationErrorCode.INVALID_HEADER_NAME in codes)
        assertTrue(ValidationErrorCode.INVALID_HEADER_VALUE in codes)
    }

    @Test
    fun collectsMultipleBoundaryErrorsInSinglePass() {
        val result = SpecValidator.validate(
            LoadTestSpec(
                url = "http://127.0.0.1:8080/",
                mode = LoadMode.OpenLoop(
                    rate = RateSpec.Composite(
                        segments = listOf(RateSpec.Segment(fromMs = 1_000L, toMs = 500L, rps = -1.0))
                    ),
                    maxConcurrency = 0,
                ),
                stopCondition = StopCondition.TotalRequests(0L),
                warmupMs = -10L,
                sampleIntervalMs = 50L,
                http = HttpOptions(
                    connectTimeoutMs = 0L,
                    requestTimeoutMs = -5L,
                    pipeliningFactor = 0,
                    ioThreads = -1,
                ),
                thresholds = StopThresholds(autoStopOnError = true, maxErrorRate = 1.5),
            )
        )
        val codes = assertIs<ValidationResult.Invalid>(result).errors.map { it.code }.toSet()
        assertTrue(ValidationErrorCode.INVALID_CONCURRENCY in codes)
        assertTrue(ValidationErrorCode.INVALID_RATE_SPEC in codes)
        assertTrue(ValidationErrorCode.INVALID_REQUEST_COUNT in codes)
        assertTrue(ValidationErrorCode.INVALID_WARMUP in codes)
        assertTrue(ValidationErrorCode.INVALID_SAMPLE_INTERVAL in codes)
        assertTrue(ValidationErrorCode.INVALID_TIMEOUT in codes)
        assertTrue(ValidationErrorCode.INVALID_PIPELINING_FACTOR in codes)
        assertTrue(ValidationErrorCode.INVALID_IO_THREADS in codes)
        assertTrue(ValidationErrorCode.INVALID_ERROR_RATE in codes)
    }

    @Test
    fun rejectsRatesAboveMaxRpsAndStallingSchedules() {
        val aboveMax = EngineConstants.MAX_RPS + 1.0

        val constOver = SpecValidator.validate(
            LoadTestSpec(
                url = "http://127.0.0.1:8080/",
                mode = LoadMode.OpenLoop(RateSpec.Constant(aboveMax), maxConcurrency = 4),
            )
        )
        assertTrue(assertIs<ValidationResult.Invalid>(constOver).errors.any { it.code == ValidationErrorCode.INVALID_RATE_SPEC })

        val rampOver = SpecValidator.validate(
            LoadTestSpec(
                url = "http://127.0.0.1:8080/",
                mode = LoadMode.OpenLoop(RateSpec.Ramp(aboveMax, 100.0, 1_000L), maxConcurrency = 4),
            )
        )
        assertTrue(assertIs<ValidationResult.Invalid>(rampOver).errors.any { it.code == ValidationErrorCode.INVALID_RATE_SPEC })

        val stepAllZero = SpecValidator.validate(
            LoadTestSpec(
                url = "http://127.0.0.1:8080/",
                mode = LoadMode.OpenLoop(
                    RateSpec.Step(listOf(RateSpec.StepPoint(0L, 0.0), RateSpec.StepPoint(1_000L, 0.0))),
                    maxConcurrency = 4,
                ),
            )
        )
        assertTrue(assertIs<ValidationResult.Invalid>(stepAllZero).errors.any { it.code == ValidationErrorCode.INVALID_RATE_SPEC })

        val stepTrailingZeroDuration = SpecValidator.validate(
            LoadTestSpec(
                url = "http://127.0.0.1:8080/",
                mode = LoadMode.OpenLoop(
                    RateSpec.Step(listOf(RateSpec.StepPoint(0L, 50.0), RateSpec.StepPoint(1_000L, 0.0))),
                    maxConcurrency = 4,
                ),
                stopCondition = StopCondition.Duration(2_000L),
            )
        )
        assertIs<ValidationResult.Valid<*>>(stepTrailingZeroDuration)

        val stepTrailingZeroTotal = SpecValidator.validate(
            LoadTestSpec(
                url = "http://127.0.0.1:8080/",
                mode = LoadMode.OpenLoop(
                    RateSpec.Step(listOf(RateSpec.StepPoint(0L, 50.0), RateSpec.StepPoint(1_000L, 0.0))),
                    maxConcurrency = 4,
                ),
                stopCondition = StopCondition.TotalRequests(10L),
            )
        )
        assertTrue(assertIs<ValidationResult.Invalid>(stepTrailingZeroTotal).errors.any { it.code == ValidationErrorCode.INVALID_RATE_SPEC })

        val compositeUnderCapacity = SpecValidator.validate(
            LoadTestSpec(
                url = "http://127.0.0.1:8080/",
                mode = LoadMode.OpenLoop(
                    RateSpec.Composite(listOf(RateSpec.Segment(0L, 1_000L, 10.0))),
                    maxConcurrency = 4,
                ),
                stopCondition = StopCondition.TotalRequests(50L),
            )
        )
        assertTrue(assertIs<ValidationResult.Invalid>(compositeUnderCapacity).errors.any { it.code == ValidationErrorCode.INVALID_RATE_SPEC })

        val compositeEnoughCapacity = SpecValidator.validate(
            LoadTestSpec(
                url = "http://127.0.0.1:8080/",
                mode = LoadMode.OpenLoop(
                    RateSpec.Composite(listOf(RateSpec.Segment(0L, 1_000L, 100.0))),
                    maxConcurrency = 4,
                ),
                stopCondition = StopCondition.TotalRequests(50L),
            )
        )
        assertIs<ValidationResult.Valid<*>>(compositeEnoughCapacity)
    }
}
