package com.dynatrace.openfeature

import dev.openfeature.kotlin.contrib.providers.ofrep.bean.OfrepSseEvent
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Ably sends its protocol message as SSE `data`; the OFREP event is that message's `data` string.
 * A flat OFREP event is accepted too. Returns null (message skipped) for anything else.
 */
internal fun parseAblySseEvent(data: String): OfrepSseEvent? {
    val frame = runCatching { Json.parseToJsonElement(data) as? JsonObject }.getOrNull() ?: return null
    val inner = (frame["data"] as? JsonPrimitive)?.takeIf { it.isString }?.content
    val event = inner?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: frame
    val type = event.string("type") ?: return null
    return OfrepSseEvent(type, event.string("etag"), event.string("lastModified"))
}

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeUnless { it is JsonNull }?.content
