package com.dynatrace.openfeature

import dev.openfeature.kotlin.sdk.EvaluationMetadata
import dev.openfeature.kotlin.sdk.FlagEvaluationDetails
import dev.openfeature.kotlin.sdk.Hook
import dev.openfeature.kotlin.sdk.HookContext

private const val DEFAULT_VARIANT = "__default__"

internal class DynatraceMetricsHook(
    private val aggregator: DynatraceMetricsAggregator,
    private val onFull: () -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) : Hook<Any> {
    override fun finallyAfter(
        ctx: HookContext<Any>,
        details: FlagEvaluationDetails<Any>,
        hints: Map<String, Any>,
    ) {
        if (details.flagKey.isNotEmpty() && aggregator.record(metricKey(details, now()))) onFull()
    }

    internal companion object {
        fun metricKey(
            details: FlagEvaluationDetails<*>,
            nowMillis: Long,
        ): EvaluationMetricKey {
            val isError = details.errorCode != null
            return EvaluationMetricKey(
                flagKey = details.flagKey,
                variant = if (isError || details.reason == "DEFAULT") DEFAULT_VARIANT else details.variant ?: DEFAULT_VARIANT,
                reason = if (isError) "error" else details.reason ?: "UNKNOWN",
                errorCode = details.errorCode?.name?.lowercase().orEmpty(),
                timestampSec = nowMillis / 10_000 * 10,
                flagVersion = flagVersion(details.metadata),
            )
        }

        /** Evaluation metadata `version` is the flag's version; the flag set's version is the config version. */
        private fun flagVersion(metadata: EvaluationMetadata): String? =
            (
                metadata.getString("version")
                    ?: metadata.getInt("version")?.toString()
                    ?: metadata.getDouble("version")?.toLong()?.toString()
            )?.takeIf { it.isNotBlank() }
    }
}
