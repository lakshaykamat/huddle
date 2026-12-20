package com.example.huddle

import com.example.huddle.data.Message
import com.example.huddle.ui.formatTime
import org.junit.Assert.assertEquals
import org.junit.Test

class MessageTest {
    @Test
    fun mergesMessagesWithoutDuplicatesInNewestFirstOrder() {
        val older = Message("1", "chat", "alice", "Hi", "2026-01-01T10:00:00.000Z")
        val newer = Message("2", "chat", "bob", "Hello", "2026-01-01T10:00:00.000Z")
        assertEquals(listOf(newer, older), mergeMessages(listOf(older), listOf(newer, older)))
    }

    @Test
    fun formatsValidTimestampsAndPreservesInvalidValues() {
        assertEquals("invalid", formatTime("invalid"))
        assert(formatTime("2026-01-01T10:00:00.000Z").contains(":"))
    }
}

