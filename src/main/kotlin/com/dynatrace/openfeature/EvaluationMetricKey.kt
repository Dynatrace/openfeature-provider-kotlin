package com.dynatrace.openfeature

/** One metric line per 10 s bucket. */
internal data class EvaluationMetricKey(
    val flagKey: String,
    val variant: String,
    val reason: String,
    val errorCode: String,
    val timestampSec: Long,
    val flagVersion: String?,
)
