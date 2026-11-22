package org.dsqrwym.localload.engine

import org.dsqrwym.localload.engine.capabilities.RequestErrorKind
import org.dsqrwym.localload.engine.config.LoadTestSpec
import org.dsqrwym.localload.engine.metrics.MetricsEngine
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MetricsEngineConcurrencyTest {
    @Test
    fun records400kSamplesConcurrentlyWithPeriodicSampling() {
        val producers = 8
        val perProducer = 50_000
        val expectedTotal = producers.toLong() * perProducer.toLong()

        val engine = MetricsEngine(
            spec = LoadTestSpec(url = "http://127.0.0.1:8080/concurrent"),
            engineName = "ConcurrencyTest",
            startedAtEpochMs = 1_000L,
            runId = "conc-400k",
        )

        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(producers)
        val finished = AtomicBoolean(false)

        val reader = thread(name = "metrics-reader") {
            var elapsed = 50L
            while (!finished.get()) {
                engine.sample(elapsed)
                elapsed += 50L
                Thread.sleep(5L)
            }
        }

        val writers = (0 until producers).map { producerId ->
            thread(name = "metrics-writer-$producerId") {
                startLatch.await()
                for (i in 0 until perProducer) {
                    if (i % 10 == 0) {
                        engine.onError(
                            latencyNs = 500_000L + (i % 500) * 1_000L,
                            errorKind = RequestErrorKind.REQUEST_TIMEOUT,
                        )
                    } else {
                        engine.onWireBytesRead(180L)
                        engine.onSuccess(
                            latencyNs = 100_000L + (i % 1_000) * 1_000L,
                            statusCode = 200,
                            bodyBytesRead = 64L,
                        )
                    }
                }
                doneLatch.countDown()
            }
        }

        startLatch.countDown()
        doneLatch.await()
        finished.set(true)
        reader.join()
        writers.forEach { it.join() }

        val report = engine.buildReport(finalElapsedMs = 1_000L)
        assertEquals(expectedTotal, report.totalRequests)
        assertEquals(expectedTotal / 10L, report.errorCount)
        assertEquals(expectedTotal - expectedTotal / 10L, report.successCount)
        assertEquals(expectedTotal - expectedTotal / 10L, report.statusCounts[200])
        assertEquals(expectedTotal / 10L, report.errorCounts[RequestErrorKind.REQUEST_TIMEOUT])
        assertTrue(report.latency.p99Ns >= report.latency.p50Ns)
    }
}
