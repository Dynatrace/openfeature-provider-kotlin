package com.dynatrace.openfeature

import com.dynatrace.openfeature.DynatraceMetricsAggregator.DrainedBatch
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration

class EvaluationMetricsFlusherTest {
    @Test
    fun `payload matches the metrics contract`() {
        val batch =
            DrainedBatch(
                "1700000000",
                mapOf(
                    EvaluationMetricKey("f", "on", "STATIC", "", 1741780800, null) to 2,
                    EvaluationMetricKey("g", "__default__", "error", "parse_error", 1741780800, "7") to 1,
                ),
            )
        val expected =
            """{"version":"1700000000","sdkType":"mobile","sdkVersion":"$SDK_VERSION","providerName":"dynatrace","evaluations":[""" +
                """{"flagKey":"f","variant":"on","evaluationReason":"STATIC","timestampSec":1741780800,"count":2},""" +
                """{"flagKey":"g","variant":"__default__","evaluationReason":"error","timestampSec":1741780800,"count":1,"errorCode":"parse_error","version":"7"}]}"""
        assertEquals(Json.parseToJsonElement(expected), batch.toPayload())
    }

    @Test
    fun `retries 5xx and stops on 4xx`() =
        runTest {
            val statuses = ArrayDeque(listOf(HttpStatusCode.ServiceUnavailable, HttpStatusCode.OK, HttpStatusCode.BadRequest))
            val bodies = mutableListOf<JsonObject>()
            val auth = mutableListOf<String?>()
            val engine =
                MockEngine { request ->
                    bodies += Json.parseToJsonElement(String(request.body.toByteArray())) as JsonObject
                    auth += request.headers["Authorization"]
                    respond("", statuses.removeFirst())
                }
            val agg = DynatraceMetricsAggregator(maxCapacity = 100)
            val flusher =
                EvaluationMetricsFlusher(
                    aggregator = agg,
                    http = HttpClient(engine),
                    url = "https://metrics.test/v1/metrics",
                    sdkKey = SdkKey.parse(MOBILE_KEY),
                    scope = backgroundScope,
                    flushInterval = Duration.ZERO,
                )
            val key = EvaluationMetricKey("f", "on", "STATIC", "", 1741780800, null)
            flusher.onConfigVersion("1")
            agg.record(key)
            flusher.flush()!!.join()
            assertEquals(2, bodies.size) // 503, then 200
            assertEquals("Bearer $MOBILE_KEY", auth.first())

            agg.record(key)
            flusher.flush()!!.join()
            assertEquals(3, bodies.size) // 400 is not retried
            assertTrue(statuses.isEmpty())
        }
}
