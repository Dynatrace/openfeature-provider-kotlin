package com.dynatrace.openfeature

import dev.openfeature.kotlin.sdk.ImmutableContext
import dev.openfeature.kotlin.sdk.Value
import dev.openfeature.kotlin.sdk.events.OpenFeatureProviderEvents
import dev.openfeature.kotlin.sdk.exceptions.ErrorCode
import dev.openfeature.kotlin.sdk.exceptions.OpenFeatureError
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DynatraceProviderTest {
    private val ofrepBodies = mutableListOf<JsonObject>()
    private var ofrepStatus = HttpStatusCode.OK

    private val engine =
        MockEngine { request ->
            val body = Json.parseToJsonElement(String(request.body.toByteArray())).jsonObject
            assertEquals("Bearer $MOBILE_KEY", request.headers[HttpHeaders.Authorization])
            when (request.url.toString()) {
                "https://ofrep.us.fm.dynatrace.com/ofrep/v1/evaluate/flags" -> {
                    ofrepBodies += body
                    respond(TestFixtures.BULK_RESPONSE, ofrepStatus, headersOf(HttpHeaders.ContentType, "application/json"))
                }
                else -> error("unexpected ${request.url}")
            }
        }

    private fun provider(sdkKey: String = MOBILE_KEY) =
        DynatraceProvider(
            sdkKey,
            DynatraceProviderOptions(httpClientEngine = engine, disableSSE = true),
            anonymousIdSource = { "anon-1" },
        )

    private fun JsonObject.context() = this["context"]!!.jsonObject

    @Test
    fun `invalid key fails at construction with no network call`() {
        assertFailsWith<IllegalArgumentException> { provider("dt01.web_us_abcDEF1234.${SECRET}_abcdef0123") }
        assertTrue(ofrepBodies.isEmpty())
    }

    @Test
    fun `metadata name is dynatrace`() {
        assertEquals("dynatrace", provider().metadata.name)
    }

    @Test
    fun `initialize without targeting key sends the anonymous identity`() =
        runBlocking {
            provider().initialize(null)
            val ctx = ofrepBodies.single().context()
            assertEquals(JsonPrimitive("anon-1"), ctx["targetingKey"])
            assertEquals(JsonPrimitive("anon-1"), ctx["anonymousId"])
            assertEquals(JsonPrimitive(true), ctx["isAnonymous"])
        }

    @Test
    fun `app targeting key is kept and anonymousId still sent`() =
        runBlocking {
            provider().initialize(ImmutableContext("user-7", mapOf("plan" to Value.String("pro"))))
            val ctx = ofrepBodies.single().context()
            assertEquals(JsonPrimitive("user-7"), ctx["targetingKey"])
            assertEquals(JsonPrimitive("anon-1"), ctx["anonymousId"])
            assertEquals(JsonPrimitive(false), ctx["isAnonymous"])
            assertEquals(JsonPrimitive("pro"), ctx["plan"])
        }

    @Test
    fun `evaluates fetched flags by type`() =
        runBlocking {
            val p = provider()
            p.initialize(null)
            with(p.getBooleanEvaluation("bool", false, null)) {
                assertEquals(true, value)
                assertEquals("on", variant)
                assertEquals("TARGETING_MATCH", reason)
                assertEquals("42", metadata.getString("version"))
            }
            assertEquals("hi", p.getStringEvaluation("str", "", null).value)
            assertEquals(3, p.getIntegerEvaluation("int", 0, null).value)
            assertEquals(3.0, p.getDoubleEvaluation("int", 0.0, null).value)
            assertEquals(1.5, p.getDoubleEvaluation("dbl", 0.0, null).value)
            assertEquals(
                Value.Structure(mapOf("a" to Value.List(listOf(Value.Integer(1), Value.String("b"))))),
                p.getObjectEvaluation("obj", Value.Null, null).value,
            )
            with(p.getStringEvaluation("nodefault", "fallback", null)) {
                assertEquals("fallback", value)
                assertEquals("DISABLED", reason)
            }
            assertFailsWith<OpenFeatureError.FlagNotFoundError> { p.getBooleanEvaluation("missing", false, null) }
            assertFailsWith<OpenFeatureError.TypeMismatchError> { p.getIntegerEvaluation("str", 0, null) }
            assertFailsWith<OpenFeatureError.TypeMismatchError> { p.getStringEvaluation("bool", "", null) }
            val e = assertFailsWith<OpenFeatureError.ParseError> { p.getBooleanEvaluation("broken", false, null) }
            assertEquals("bad rule", e.message)
        }

    @Test
    fun `auth failure is an error, not fatal, and never shows the key`() =
        runBlocking {
            ofrepStatus = HttpStatusCode.Unauthorized
            val p = provider()
            p.initialize(null)
            val event = p.observe().first() as OpenFeatureProviderEvents.ProviderError
            assertEquals(ErrorCode.GENERAL, event.eventDetails?.errorCode)
            assertFalse(event.eventDetails?.message.orEmpty().contains(SECRET))
        }
}
