package com.omnigpt.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SseEventParserTest {
    @Test
    fun extractsDataPayload() {
        assertEquals("{\"token\":\"hello\"}", SseEventParser.dataFromLine("data: {\"token\":\"hello\"}"))
    }

    @Test
    fun ignoresNonDataAndDoneLines() {
        assertNull(SseEventParser.dataFromLine(": keep-alive"))
        assertNull(SseEventParser.dataFromLine("data: [DONE]"))
        assertNull(SseEventParser.dataFromLine("data: "))
    }
}
