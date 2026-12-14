package com.dynatrace.openfeature

import dev.openfeature.kotlin.sdk.EvaluationMetadata
import dev.openfeature.kotlin.sdk.FlagEvaluationDetails
import dev.openfeature.kotlin.sdk.exceptions.ErrorCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DynatraceMetricsHookTest {
    private val versioned = EvaluationMetadata.builder().putString("version", "42").build()

    @Test
    fun `normalizes dimensions and buckets to 10 seconds`() {
        assertEquals(
            EvaluationMetricKey("f", "on", "TARGETING_MATCH", "", 1741780800, "42"),
            DynatraceMetricsHook.metricKey(FlagEvaluationDetails("f", true, "on", "TARGETING_MATCH", metadata = versioned), T0),
        )
        assertEquals(
            1741780810,
            DynatraceMetricsHook.metricKey(FlagEvaluationDetails("f", true, "on", "STATIC"), T0 + 10_000).timestampSec,
        )
        assertEquals(
            EvaluationMetricKey("f", "__default__", "DEFAULT", "", 1741780800, null),
            DynatraceMetricsHook.metricKey(FlagEvaluationDetails("f", false, "off", "DEFAULT"), T0),
        )
        assertEquals(
            EvaluationMetricKey("g", "__default__", "error", "flag_not_found", 1741780800, null),
            DynatraceMetricsHook.metricKey(FlagEvaluationDetails("g", 1, reason = "ERROR", errorCode = ErrorCode.FLAG_NOT_FOUND), T0),
        )
        val blank = EvaluationMetadata.builder().putString("version", " ").build()
        assertNull(DynatraceMetricsHook.metricKey(FlagEvaluationDetails("f", true, metadata = blank), T0).flagVersion)
    }

    @Test
    fun `records into the aggregator and signals when full`() {
        val agg = DynatraceMetricsAggregator(maxCapacity = 1).apply { setConfigVersion("1") }
        var full = 0
        val hook = DynatraceMetricsHook(agg, onFull = { full++ }, now = { T0 })
        hook.finallyAfter(hookContext(""), FlagEvaluationDetails("", true), emptyMap())
        assertEquals(0, full)
        hook.finallyAfter(hookContext("f"), FlagEvaluationDetails("f", true, "on", "STATIC"), emptyMap())
        assertEquals(1, full)
        assertEquals(1, agg.drain()!!.counts.size)
        assertNull(agg.drain())
    }
}
