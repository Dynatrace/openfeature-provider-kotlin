package com.dynatrace.openfeature

import dev.openfeature.kotlin.contrib.providers.ofrep.bean.OfrepSseEvent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AblySseEventParserTest {
    @Test
    fun `unwraps the Ably envelope`() {
        val frame = """{"id":"1","channel":"c","name":"refetchEvaluation","data":"{\"type\":\"refetchEvaluation\",\"etag\":\"e1\",\"lastModified\":1741780800}"}"""
        assertEquals(OfrepSseEvent("refetchEvaluation", "e1", "1741780800"), parseAblySseEvent(frame))
    }

    @Test
    fun `accepts a flat OFREP event`() {
        assertEquals(OfrepSseEvent("refetchEvaluation", null, null), parseAblySseEvent("""{"type":"refetchEvaluation"}"""))
    }

    @Test
    fun `skips anything else`() {
        assertNull(parseAblySseEvent("not json"))
        assertNull(parseAblySseEvent("""{"data":"{}"}"""))
    }
}
