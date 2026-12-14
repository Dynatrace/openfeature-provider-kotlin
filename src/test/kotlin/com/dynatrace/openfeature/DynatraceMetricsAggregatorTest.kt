package com.dynatrace.openfeature

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DynatraceMetricsAggregatorTest {
    private fun key(flagKey: String = "f") = EvaluationMetricKey(flagKey, "on", "STATIC", "", 1741780800, null)

    @Test
    fun `records nothing until a config version is known`() {
        val agg = DynatraceMetricsAggregator(maxCapacity = 100)
        agg.record(key())
        assertNull(agg.setConfigVersion("1"))
        assertNull(agg.drain())
    }

    @Test
    fun `counts identical keys and drains once`() {
        val agg = DynatraceMetricsAggregator(maxCapacity = 100)
        agg.setConfigVersion("1700000000")
        repeat(3) { agg.record(key()) }
        agg.record(key("g"))
        val batch = agg.drain()!!
        assertEquals("1700000000", batch.configVersion)
        assertEquals(mapOf(key() to 3, key("g") to 1), batch.counts)
        assertNull(agg.drain())
    }

    @Test
    fun `a new config version hands back the batch recorded under the old one`() {
        val agg = DynatraceMetricsAggregator(maxCapacity = 100)
        agg.setConfigVersion("1")
        agg.record(key())
        assertEquals("1", agg.setConfigVersion("2")!!.configVersion)
        assertNull(agg.setConfigVersion("2"))
    }

    @Test
    fun `reports capacity`() {
        val agg = DynatraceMetricsAggregator(maxCapacity = 2)
        agg.setConfigVersion("1")
        assertEquals(false, agg.record(key("a")))
        assertEquals(true, agg.record(key("b")))
    }
}
