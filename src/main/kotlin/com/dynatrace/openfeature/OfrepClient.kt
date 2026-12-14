package com.dynatrace.openfeature

import dev.openfeature.kotlin.sdk.EvaluationContext
import dev.openfeature.kotlin.sdk.EvaluationMetadata
import dev.openfeature.kotlin.sdk.Value
import dev.openfeature.kotlin.sdk.exceptions.OpenFeatureError
import io.ktor.client.HttpClient
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.content.TextContent
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.time.ExperimentalTime

internal class FlagResult(
    val value: JsonElement?,
    val variant: String?,
    val reason: String?,
    val errorCode: String?,
    val errorDetails: String?,
    val metadata: EvaluationMetadata,
)

internal class BulkEvaluation(
    val flags: Map<String, FlagResult>,
    /** Top-level `metadata.version`: the config version for metrics. */
    val flagSetVersion: String?,
)

/** ponytail: stand-in until the upstream OfrepProvider owns fetching. */
internal class OfrepClient(
    private val http: HttpClient,
    origin: String,
    private val sdkKey: SdkKey,
) {
    private val url = origin.trimEnd('/') + "/ofrep/v1/evaluate/flags"

    suspend fun fetch(context: EvaluationContext): BulkEvaluation {
        val response =
            http.post(url) {
                header(HttpHeaders.Authorization, "Bearer ${sdkKey.value}")
                setBody(TextContent(requestBody(context).toString(), ContentType.Application.Json))
            }
        if (!response.status.isSuccess()) {
            // never include the key
            throw OpenFeatureError.GeneralError("[DynatraceProvider] OFREP bulk evaluation failed: HTTP ${response.status.value}")
        }
        return try {
            parseBulkResponse(response.bodyAsText())
        } catch (e: IllegalArgumentException) {
            throw OpenFeatureError.ParseError("[DynatraceProvider] invalid OFREP response: ${e.message}")
        }
    }

    internal companion object {
        fun requestBody(context: EvaluationContext): JsonObject {
            val attributes = context.asMap().mapValues { (_, v) -> v.toJson() }
            return JsonObject(mapOf("context" to JsonObject(attributes + ("targetingKey" to JsonPrimitive(context.getTargetingKey())))))
        }

        fun parseBulkResponse(body: String): BulkEvaluation {
            val root = Json.parseToJsonElement(body) as? JsonObject ?: throw IllegalArgumentException("body is not an object")
            val flags = root["flags"] as? JsonArray ?: throw IllegalArgumentException("missing flags array")
            val parsed =
                flags.mapNotNull { element ->
                    val flag = element as? JsonObject ?: return@mapNotNull null
                    val key = flag.string("key") ?: return@mapNotNull null
                    key to
                        FlagResult(
                            value = flag["value"],
                            variant = flag.string("variant"),
                            reason = flag.string("reason"),
                            errorCode = flag.string("errorCode"),
                            errorDetails = flag.string("errorDetails"),
                            metadata = (flag["metadata"] as? JsonObject).toEvaluationMetadata(),
                        )
                }.toMap()
            val flagSetVersion = (root["metadata"] as? JsonObject)?.string("version")
            return BulkEvaluation(parsed, flagSetVersion)
        }

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull

        private fun JsonObject?.toEvaluationMetadata(): EvaluationMetadata {
            if (this == null) return EvaluationMetadata.EMPTY
            val builder = EvaluationMetadata.builder()
            for ((key, element) in this) {
                val p = element as? JsonPrimitive ?: continue
                when {
                    p is JsonNull -> Unit
                    p.isString -> builder.putString(key, p.content)
                    p.booleanOrNull != null -> builder.putBoolean(key, p.booleanOrNull!!)
                    p.intOrNull != null -> builder.putInt(key, p.intOrNull!!)
                    p.doubleOrNull != null -> builder.putDouble(key, p.doubleOrNull!!)
                }
            }
            return builder.build()
        }
    }
}

internal fun JsonElement.toValue(): Value =
    when (this) {
        is JsonNull -> Value.Null
        is JsonPrimitive ->
            when {
                isString -> Value.String(content)
                booleanOrNull != null -> Value.Boolean(booleanOrNull!!)
                intOrNull != null -> Value.Integer(intOrNull!!)
                else -> doubleOrNull?.let { Value.Double(it) } ?: Value.String(content)
            }
        is JsonArray -> Value.List(map { it.toValue() })
        is JsonObject -> Value.Structure(mapValues { (_, v) -> v.toValue() })
    }

@OptIn(ExperimentalTime::class)
internal fun Value.toJson(): JsonElement =
    when (this) {
        is Value.String -> JsonPrimitive(string)
        is Value.Boolean -> JsonPrimitive(boolean)
        is Value.Integer -> JsonPrimitive(integer)
        is Value.Double -> JsonPrimitive(double)
        is Value.Instant -> JsonPrimitive(instant.toString())
        is Value.List -> JsonArray(list.map { it.toJson() })
        is Value.Structure -> JsonObject(structure.mapValues { (_, v) -> v.toJson() })
        Value.Null -> JsonNull
    }
