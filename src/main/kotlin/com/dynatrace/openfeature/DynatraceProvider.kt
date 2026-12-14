package com.dynatrace.openfeature

import android.content.Context
import dev.openfeature.kotlin.sdk.EvaluationContext
import dev.openfeature.kotlin.sdk.FeatureProvider
import dev.openfeature.kotlin.sdk.Hook
import dev.openfeature.kotlin.sdk.ImmutableContext
import dev.openfeature.kotlin.sdk.ProviderEvaluation
import dev.openfeature.kotlin.sdk.ProviderMetadata
import dev.openfeature.kotlin.sdk.Reason
import dev.openfeature.kotlin.sdk.Value
import dev.openfeature.kotlin.sdk.exceptions.OpenFeatureError
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.concurrent.Volatile
import kotlin.time.Duration.Companion.seconds

internal const val PROVIDER_NAME = "dynatrace"
private val SHUTDOWN_TIMEOUT = 10.seconds // a send plus its retries

/**
 * Throws [IllegalArgumentException] for an invalid key, before any network call.
 * ponytail: fetches only on init and context change; SSE, polling and cache come with the upstream OFREP provider.
 */
public class DynatraceProvider internal constructor(
    sdkKey: String,
    options: DynatraceProviderOptions,
    anonymousIdSource: () -> String,
    private val appBackground: AppBackground,
    now: () -> Long,
) : FeatureProvider {
    /** @param context only its application context is kept, for the persisted anonymous ID. */
    public constructor(
        context: Context,
        sdkKey: String,
        options: DynatraceProviderOptions = DynatraceProviderOptions(),
    ) : this(
        sdkKey,
        options,
        sharedPreferencesAnonymousId(context.applicationContext),
        ProcessLifecycleBackground,
        System::currentTimeMillis,
    )

    private val key = SdkKey.parse(sdkKey)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http =
        HttpClient(options.httpClientEngine ?: OkHttp.create()) {
            install(HttpTimeout) { requestTimeoutMillis = options.requestTimeout.inWholeMilliseconds }
        }
    private val ofrep = OfrepClient(http, options.apiOrigin ?: key.ofrepOrigin, key)
    private val aggregator = DynatraceMetricsAggregator(options.maxCapacity)
    private val flusher =
        EvaluationMetricsFlusher(
            aggregator = aggregator,
            http = http,
            url = options.metricsUrl ?: key.metricsUrl,
            sdkKey = key,
            scope = scope,
            flushInterval = options.metricsFlushInterval,
        )
    private val anonymousId by lazy(anonymousIdSource)

    @Volatile
    private var flags: Map<String, FlagResult> = emptyMap()

    @Volatile
    private var unregisterBackground: (() -> Unit)? = null

    override val hooks: List<Hook<*>> = listOf(DynatraceMetricsHook(aggregator, onFull = { flusher.flush() }, now = now))

    override val metadata: ProviderMetadata =
        object : ProviderMetadata {
            override val name: String = PROVIDER_NAME
        }

    override suspend fun initialize(initialContext: EvaluationContext?) {
        unregisterBackground = appBackground.register { flusher.flush() }
        refresh(initialContext)
    }

    override suspend fun onContextSet(
        oldContext: EvaluationContext?,
        newContext: EvaluationContext,
    ) {
        flusher.flush() // recorded under the old context
        refresh(newContext)
    }

    override fun shutdown() {
        unregisterBackground?.invoke()
        unregisterBackground = null
        flusher.stop()
        scope.launch {
            // includes earlier sends still retrying
            val self = coroutineContext[Job]
            withTimeoutOrNull(SHUTDOWN_TIMEOUT) { scope.coroutineContext[Job]!!.children.filter { it !== self }.toList().joinAll() }
            http.close()
            scope.cancel()
        }
    }

    private suspend fun refresh(context: EvaluationContext?) {
        val result = ofrep.fetch(withContext(Dispatchers.IO) { withIdentity(context) })
        flags = result.flags
        result.flagSetVersion?.let(flusher::onConfigVersion)
    }

    /** anonymousId is the targetingKey fallback (providers.md 1.2). */
    internal fun withIdentity(context: EvaluationContext?): EvaluationContext {
        val attributes = context?.asMap().orEmpty() + ("anonymousId" to Value.String(anonymousId))
        val targetingKey = context?.getTargetingKey().orEmpty()
        return if (targetingKey.isEmpty()) {
            ImmutableContext(anonymousId, attributes + ("isAnonymous" to Value.Boolean(true)))
        } else {
            ImmutableContext(targetingKey, attributes + ("isAnonymous" to Value.Boolean(false)))
        }
    }

    override fun getBooleanEvaluation(
        key: String,
        defaultValue: Boolean,
        context: EvaluationContext?,
    ): ProviderEvaluation<Boolean> = evaluate(key, defaultValue) { it.primitive()?.booleanOrNull }

    override fun getStringEvaluation(
        key: String,
        defaultValue: String,
        context: EvaluationContext?,
    ): ProviderEvaluation<String> = evaluate(key, defaultValue) { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content }

    override fun getIntegerEvaluation(
        key: String,
        defaultValue: Int,
        context: EvaluationContext?,
    ): ProviderEvaluation<Int> = evaluate(key, defaultValue) { it.primitive()?.intOrNull }

    override fun getDoubleEvaluation(
        key: String,
        defaultValue: Double,
        context: EvaluationContext?,
    ): ProviderEvaluation<Double> = evaluate(key, defaultValue) { it.primitive()?.doubleOrNull }

    override fun getObjectEvaluation(
        key: String,
        defaultValue: Value,
        context: EvaluationContext?,
    ): ProviderEvaluation<Value> = evaluate(key, defaultValue) { if (it is JsonObject || it is JsonArray) it.toValue() else null }

    private fun <T> evaluate(
        key: String,
        defaultValue: T,
        convert: (JsonElement) -> T?,
    ): ProviderEvaluation<T> {
        val flag = flags[key] ?: throw OpenFeatureError.FlagNotFoundError(key)
        flag.errorCode?.let { throw toOpenFeatureError(it, flag.errorDetails ?: "flag '$key' evaluated with $it") }
        val raw = flag.value
        // OFREP: missing value means code default
        if (raw == null || raw is JsonNull) {
            return ProviderEvaluation(defaultValue, flag.variant, flag.reason ?: Reason.DEFAULT.name, metadata = flag.metadata)
        }
        val value = convert(raw) ?: throw OpenFeatureError.TypeMismatchError("flag '$key' does not have the requested type")
        return ProviderEvaluation(value, flag.variant, flag.reason, metadata = flag.metadata)
    }

    private fun JsonElement.primitive(): JsonPrimitive? = (this as? JsonPrimitive)?.takeIf { !it.isString }

    private fun toOpenFeatureError(
        code: String,
        message: String,
    ): OpenFeatureError =
        when (code) {
            "FLAG_NOT_FOUND" -> OpenFeatureError.FlagNotFoundError(null, message)
            "PARSE_ERROR" -> OpenFeatureError.ParseError(message)
            "TYPE_MISMATCH" -> OpenFeatureError.TypeMismatchError(message)
            "TARGETING_KEY_MISSING" -> OpenFeatureError.TargetingKeyMissingError(message)
            "INVALID_CONTEXT" -> OpenFeatureError.InvalidContextError(message)
            else -> OpenFeatureError.GeneralError(message)
        }
}
