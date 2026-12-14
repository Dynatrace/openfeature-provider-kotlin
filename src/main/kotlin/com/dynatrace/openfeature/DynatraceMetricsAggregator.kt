package com.dynatrace.openfeature

/** Records nothing until a config version is set (client version gate). */
internal class DynatraceMetricsAggregator(
    private val maxCapacity: Int,
) {
    private val lock = Any()
    private var counts = LinkedHashMap<EvaluationMetricKey, Int>()
    private var configVersion: String? = null

    /** Returns true when full. */
    fun record(key: EvaluationMetricKey): Boolean =
        synchronized(lock) {
            if (configVersion == null) return false
            counts[key] = (counts[key] ?: 0) + 1
            counts.size >= maxCapacity
        }

    fun drain(): DrainedBatch? =
        synchronized(lock) {
            val version = configVersion
            if (counts.isEmpty() || version == null) return null
            DrainedBatch(version, counts).also { counts = LinkedHashMap() }
        }

    /** Returns the batch recorded under the previous version, to send first. */
    fun setConfigVersion(version: String): DrainedBatch? =
        synchronized(lock) {
            if (version == configVersion) return null
            drain().also { configVersion = version }
        }

    class DrainedBatch(
        val configVersion: String,
        val counts: Map<EvaluationMetricKey, Int>,
    )
}
