package com.infinityai.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SseParserTest {
    @Test fun delta() {
        val e = SseParser.parseLine("""data: {"type":"delta","text":"Bonjour \"moha\"\n"}""")
        assertEquals("delta", e?.type)
        assertEquals("Bonjour \"moha\"\n", e?.fields?.get("text"))
    }
    @Test fun meta() {
        val e = SseParser.parseLine("""data: {"type":"meta","conversationId":"abc-1","level":3,"model":"x/y:free"}""")
        assertEquals("abc-1", e?.fields?.get("conversationId"))
        assertEquals("3", e?.fields?.get("level"))
    }
    @Test fun ignore() {
        assertNull(SseParser.parseLine("data: [DONE]"))
        assertNull(SseParser.parseLine(": ping"))
        assertNull(SseParser.parseLine(""))
    }
}
