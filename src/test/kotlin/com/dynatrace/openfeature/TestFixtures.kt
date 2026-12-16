package com.dynatrace.openfeature

internal const val SECRET = "0123456789abcdef0123456789abcdef"
internal const val MOBILE_KEY = "dt01.mobile_us_abcDEF1234.${SECRET}_abcdef0123"

internal object TestFixtures {
    val BULK_RESPONSE = load("bulk-response.json")

    private fun load(name: String): String =
        requireNotNull(TestFixtures::class.java.classLoader!!.getResource(name)) { "test resource not found: $name" }.readText()
}
