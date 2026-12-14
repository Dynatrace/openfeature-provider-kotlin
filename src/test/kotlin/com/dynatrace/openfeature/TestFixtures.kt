package com.dynatrace.openfeature

import dev.openfeature.kotlin.sdk.FlagValueType
import dev.openfeature.kotlin.sdk.HookContext
import dev.openfeature.kotlin.sdk.ProviderMetadata

internal const val SECRET = "0123456789abcdef0123456789abcdef"
internal const val MOBILE_KEY = "dt01.mobile_us_abcDEF1234.${SECRET}_abcdef0123"
internal const val T0 = 1_741_780_803_000L // buckets to 1741780800

internal object TestFixtures {
    val BULK_RESPONSE = load("bulk-response.json")

    private fun load(name: String): String =
        requireNotNull(TestFixtures::class.java.classLoader!!.getResource(name)) { "test resource not found: $name" }.readText()
}

internal fun hookContext(flagKey: String) =
    HookContext<Any>(flagKey, FlagValueType.BOOLEAN, false, null, null, object : ProviderMetadata { override val name = PROVIDER_NAME })
