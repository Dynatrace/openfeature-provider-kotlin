package com.dynatrace.openfeature

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SdkKeyTest {
    @Test
    fun `parses a mobile key and derives origins from its geo`() {
        val key = SdkKey.parse("  $MOBILE_KEY\n")
        assertEquals(MOBILE_KEY, key.value)
        assertEquals("dt01.mobile_us_abcDEF1234", key.publicPrefix)
        assertEquals("https://ofrep.us.fm.dynatrace.com", key.ofrepOrigin)
        assertEquals("https://metrics.us.fm.dynatrace.com/v1/metrics", key.metricsUrl)
        assertFalse(key.toString().contains(SECRET))
    }

    @Test
    fun `rejects blank keys`() {
        for (blank in listOf(null, "", "   ")) {
            assertFailsWith<IllegalArgumentException> { SdkKey.parse(blank) }
        }
    }

    @Test
    fun `rejects keys for other platforms without leaking the secret`() {
        val e = assertFailsWith<IllegalArgumentException> { SdkKey.parse(MOBILE_KEY.replace("mobile", "web")) }
        assertTrue(e.message!!.contains("dt01.web_us_abcDEF1234"))
        assertFalse(e.message!!.contains(SECRET))
    }

    @Test
    fun `rejects malformed keys`() {
        for (bad in listOf("dt01.mobile_us_short.${SECRET}_abcdef0123", "dt01.mobile_us_abcDEF1234.tooshort_abcdef0123", "dt01.mobile_us_abcDEF1234.$SECRET")) {
            val e = assertFailsWith<IllegalArgumentException> { SdkKey.parse(bad) }
            assertFalse(e.message!!.contains(SECRET))
        }
    }

    @Test
    fun `validates option origins`() {
        DynatraceProviderOptions(apiOrigin = "https://ofrep.example.com", metricsUrl = "https://m.example.com/v1/metrics")
        DynatraceProviderOptions(apiOrigin = "http://localhost:8080/")
        for (bad in listOf("https://ofrep.example.com/path", "ftp://ofrep.example.com", "not a url", "https://x.com?q=1")) {
            assertFailsWith<IllegalArgumentException>(bad) { DynatraceProviderOptions(apiOrigin = bad) }
        }
        assertFailsWith<IllegalArgumentException> { DynatraceProviderOptions(metricsUrl = "/v1/metrics") }
    }
}
