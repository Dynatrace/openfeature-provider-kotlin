package com.dynatrace.openfeature

import android.content.Context
import dev.openfeature.kotlin.contrib.providers.ofrep.OfrepProvider
import dev.openfeature.kotlin.contrib.providers.ofrep.bean.ChangeDetection
import dev.openfeature.kotlin.contrib.providers.ofrep.bean.OfrepOptions
import dev.openfeature.kotlin.sdk.EvaluationContext
import dev.openfeature.kotlin.sdk.FeatureProvider
import dev.openfeature.kotlin.sdk.Hook
import dev.openfeature.kotlin.sdk.ImmutableContext
import dev.openfeature.kotlin.sdk.ProviderEvaluation
import dev.openfeature.kotlin.sdk.ProviderMetadata
import dev.openfeature.kotlin.sdk.Value
import dev.openfeature.kotlin.sdk.events.OpenFeatureProviderEvents
import dev.openfeature.kotlin.sdk.exceptions.ErrorCode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

internal const val PROVIDER_NAME = "dynatrace"

/** Wraps the upstream OFREP provider. Throws [IllegalArgumentException] for an invalid key, before any network call. */
public class DynatraceProvider internal constructor(
    sdkKey: String,
    options: DynatraceProviderOptions,
    anonymousIdSource: () -> String,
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
    )

    private val key = SdkKey.parse(sdkKey)
    private val ofrep =
        OfrepProvider(
            OfrepOptions(
                endpoint = options.apiOrigin ?: key.ofrepOrigin,
                timeout = options.requestTimeout,
                headers = mapOf("Authorization" to "Bearer ${key.value}"),
                httpClientEngine = options.httpClientEngine,
                changeDetection = if (options.disableSSE) ChangeDetection.NONE else ChangeDetection.SSE,
                sseEventParser = ::parseAblySseEvent,
            ),
        )
    private val anonymousId by lazy(anonymousIdSource)

    override val hooks: List<Hook<*>> = emptyList()

    override val metadata: ProviderMetadata =
        object : ProviderMetadata {
            override val name: String = PROVIDER_NAME
        }

    override suspend fun initialize(initialContext: EvaluationContext?) {
        ofrep.initialize(withIdentity(initialContext))
    }

    override suspend fun onContextSet(
        oldContext: EvaluationContext?,
        newContext: EvaluationContext,
    ) {
        ofrep.onContextSet(oldContext?.let { withIdentity(it) }, withIdentity(newContext))
    }

    override fun shutdown() {
        ofrep.shutdown()
    }

    // providers.md 4: clients never go FATAL; auth errors stay ERROR
    override fun observe(): Flow<OpenFeatureProviderEvents> =
        ofrep.observe().map { event ->
            if (event is OpenFeatureProviderEvents.ProviderError && event.eventDetails?.errorCode == ErrorCode.PROVIDER_FATAL) {
                OpenFeatureProviderEvents.ProviderError(event.eventDetails!!.copy(errorCode = ErrorCode.GENERAL))
            } else {
                event
            }
        }

    /** anonymousId is the targetingKey fallback (providers.md 1.2). */
    internal suspend fun withIdentity(context: EvaluationContext?): EvaluationContext {
        val id = withContext(Dispatchers.IO) { anonymousId }
        val attributes = context?.asMap().orEmpty() + ("anonymousId" to Value.String(id))
        val targetingKey = context?.getTargetingKey().orEmpty()
        return if (targetingKey.isEmpty()) {
            ImmutableContext(id, attributes + ("isAnonymous" to Value.Boolean(true)))
        } else {
            ImmutableContext(targetingKey, attributes + ("isAnonymous" to Value.Boolean(false)))
        }
    }

    override fun getBooleanEvaluation(
        key: String,
        defaultValue: Boolean,
        context: EvaluationContext?,
    ): ProviderEvaluation<Boolean> = ofrep.getBooleanEvaluation(key, defaultValue, context)

    override fun getStringEvaluation(
        key: String,
        defaultValue: String,
        context: EvaluationContext?,
    ): ProviderEvaluation<String> = ofrep.getStringEvaluation(key, defaultValue, context)

    override fun getIntegerEvaluation(
        key: String,
        defaultValue: Int,
        context: EvaluationContext?,
    ): ProviderEvaluation<Int> = ofrep.getIntegerEvaluation(key, defaultValue, context)

    override fun getDoubleEvaluation(
        key: String,
        defaultValue: Double,
        context: EvaluationContext?,
    ): ProviderEvaluation<Double> = ofrep.getDoubleEvaluation(key, defaultValue, context)

    override fun getObjectEvaluation(
        key: String,
        defaultValue: Value,
        context: EvaluationContext?,
    ): ProviderEvaluation<Value> = ofrep.getObjectEvaluation(key, defaultValue, context)
}
