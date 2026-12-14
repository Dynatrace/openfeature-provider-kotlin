package com.dynatrace.openfeature

import dev.openfeature.kotlin.sdk.FlagEvaluationDetails
import dev.openfeature.kotlin.sdk.from
import dev.openfeature.kotlin.sdk.Hook
import dev.openfeature.kotlin.sdk.ImmutableContext
import dev.openfeature.kotlin.sdk.Value
import dev.openfeature.kotlin.sdk.exceptions.OpenFeatureError
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration

class DynatraceProviderTest {
    private val ofrepBodies = mutableListOf<JsonObject>()
    private val metricsBodies = mutableListOf<JsonObject>()
    private val metricsSent = CompletableDeferred<Unit>()
    private var ofrepStatus = HttpStatusCode.OK
    private val metricsStatuses = ArrayDeque<HttpStatusCode>()
    private val metricsDelivered = CompletableDeferred<Unit>()

    private val engine =
        MockEngine { request ->
            val body = Json.parseToJsonElement(String(request.body.toByteArray())).jsonObject
            assertEquals("Bearer $MOBILE_KEY", request.headers[HttpHeaders.Authorization])
            when (request.url.toString()) {
                "https://ofrep.us.fm.dynatrace.com/ofrep/v1/evaluate/flags" -> {
                    ofrepBodies += body
                    respond(TestFixtures.BULK_RESPONSE, ofrepStatus, headersOf(HttpHeaders.ContentType, "application/json"))
                }
                "https://metrics.us.fm.dynatrace.com/v1/metrics" -> {
                    metricsBodies += body
                    metricsSent.complete(Unit)
                    val status = metricsStatuses.removeFirstOrNull() ?: HttpStatusCode.Accepted
                    if (status.value < 300) metricsDelivered.complete(Unit)
                    respond("", status)
                }
                else -> error("unexpected ${request.url}")
            }
        }

    private var backgroundListener: (() -> Unit)? = null

    private fun provider(sdkKey: String = MOBILE_KEY) =
        DynatraceProvider(
            sdkKey,
            DynatraceProviderOptions(httpClientEngine = engine, metricsFlushInterval = Duration.ZERO),
            anonymousIdSource = { "anon-1" },
            appBackground = { listener -> backgroundListener = listener; { backgroundListener = null } },
            now = { T0 },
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
    fun `auth failure surfaces the status but never the key`() =
        runBlocking {
            ofrepStatus = HttpStatusCode.Unauthorized
            val e = assertFailsWith<OpenFeatureError.GeneralError> { provider().initialize(null) }
            assertTrue(e.message.contains("401"))
            assertFalse(e.message.contains(SECRET))
        }

    @Test
    fun `context change flushes metrics recorded under the config version, then refetches`() =
        runBlocking {
            val p = provider()
            p.initialize(null)
            @Suppress("UNCHECKED_CAST")
            val hook = p.hooks.single() as Hook<Any>
            val details = FlagEvaluationDetails.from(p.getBooleanEvaluation("bool", false, null), "bool")
            @Suppress("UNCHECKED_CAST")
            hook.finallyAfter(hookContext("bool"), details as FlagEvaluationDetails<Any>, emptyMap())

            p.onContextSet(null, ImmutableContext("user-7"))
            withTimeout(5_000) { metricsSent.await() }

            val payload = metricsBodies.single()
            assertEquals(JsonPrimitive("1700000000"), payload["version"]) // flag set version
            assertEquals(JsonPrimitive("42"), payload["evaluations"]!!.jsonArray.single().jsonObject["version"]) // flag version
            assertEquals(JsonPrimitive("mobile"), payload["sdkType"])
            assertEquals(2, ofrepBodies.size)
        }

    @Test
    fun `app background flushes metrics and shutdown unregisters`() =
        runBlocking {
            val p = provider()
            p.initialize(null)
            @Suppress("UNCHECKED_CAST")
            (p.hooks.single() as Hook<Any>).finallyAfter(hookContext("bool"), FlagEvaluationDetails("bool", true, "on", "STATIC"), emptyMap())
            backgroundListener!!.invoke()
            withTimeout(5_000) { metricsSent.await() }
            p.shutdown()
            assertEquals(null, backgroundListener)
        }

    @Test
    fun `shutdown waits for a send that is already retrying`() =
        runBlocking {
            metricsStatuses += HttpStatusCode.ServiceUnavailable
            val p = provider()
            p.initialize(null)
            @Suppress("UNCHECKED_CAST")
            (p.hooks.single() as Hook<Any>).finallyAfter(hookContext("bool"), FlagEvaluationDetails("bool", true, "on", "STATIC"), emptyMap())
            backgroundListener!!.invoke()
            withTimeout(5_000) { metricsSent.await() } // 503; retry in 1 s
            p.shutdown()
            withTimeout(5_000) { metricsDelivered.await() }
            assertEquals(2, metricsBodies.size)
        }
}
