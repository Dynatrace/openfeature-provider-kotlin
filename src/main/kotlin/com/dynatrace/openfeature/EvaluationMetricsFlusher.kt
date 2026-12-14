package com.dynatrace.openfeature

import android.util.Log
import com.dynatrace.openfeature.DynatraceMetricsAggregator.DrainedBatch
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

internal const val SDK_TYPE = "mobile"
internal const val SDK_VERSION = "0.0.0" // x-release-please-version
private const val TAG = "DynatraceProvider"

/** Fire-and-forget: 5xx and network errors retry with backoff, 4xx drops the batch. */
internal class EvaluationMetricsFlusher(
    private val aggregator: DynatraceMetricsAggregator,
    private val http: HttpClient,
    private val url: String,
    private val sdkKey: SdkKey,
    private val scope: CoroutineScope,
    flushInterval: Duration,
    private val retryBaseDelay: Duration = 1.seconds,
) {
    private val periodic: Job? =
        if (flushInterval.isPositive()) {
            scope.launch {
                while (isActive) {
                    delay(flushInterval)
                    flush()
                }
            }
        } else {
            null
        }

    fun flush(): Job? = aggregator.drain()?.let(::send)

    fun onConfigVersion(version: String): Job? = aggregator.setConfigVersion(version)?.let(::send)

    /** Caller must wait for sends on [scope] before closing [http]. */
    fun stop() {
        periodic?.cancel()
        flush()
    }

    private fun send(batch: DrainedBatch): Job =
        scope.launch {
            val body = batch.toPayload().toString()
            repeat(MAX_ATTEMPTS) { attempt ->
                if (attempt > 0) delay(retryBaseDelay * (1 shl (attempt - 1)))
                val retryable =
                    try {
                        val status =
                            http
                                .post(url) {
                                    header(HttpHeaders.Authorization, "Bearer ${sdkKey.value}")
                                    setBody(TextContent(body, ContentType.Application.Json))
                                }.status
                        if (status.isSuccess()) return@launch
                        status.value >= 500
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        true
                    }
                if (!retryable) {
                    Log.w(TAG, "evaluation metrics rejected; dropping ${batch.counts.size} records")
                    return@launch
                }
            }
            Log.w(TAG, "evaluation metrics not delivered after $MAX_ATTEMPTS attempts; dropping ${batch.counts.size} records")
        }

    private companion object {
        const val MAX_ATTEMPTS = 4 // 1 try + 3 retries (1 s, 2 s, 4 s)
    }
}

internal fun DrainedBatch.toPayload(): JsonObject =
    JsonObject(
        mapOf(
            "version" to JsonPrimitive(configVersion),
            "sdkType" to JsonPrimitive(SDK_TYPE),
            "sdkVersion" to JsonPrimitive(SDK_VERSION),
            "providerName" to JsonPrimitive(PROVIDER_NAME),
            "evaluations" to
                JsonArray(
                    counts.map { (key, count) ->
                        JsonObject(
                            buildMap {
                                put("flagKey", JsonPrimitive(key.flagKey))
                                put("variant", JsonPrimitive(key.variant))
                                put("evaluationReason", JsonPrimitive(key.reason))
                                put("timestampSec", JsonPrimitive(key.timestampSec))
                                put("count", JsonPrimitive(count))
                                if (key.errorCode.isNotEmpty()) put("errorCode", JsonPrimitive(key.errorCode))
                                key.flagVersion?.let { put("version", JsonPrimitive(it)) }
                            },
                        )
                    },
                ),
        ),
    )
