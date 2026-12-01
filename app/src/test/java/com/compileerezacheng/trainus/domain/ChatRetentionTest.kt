package com.compileerezacheng.trainus.domain

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatRetentionTest {
    @Test
    fun sevenDayCutoffMovesAtMidnight() {
        val beforeMidnight = Instant.parse("2026-12-07T23:59:59Z")
        val midnight = Instant.parse("2026-12-08T00:00:00Z")

        assertEquals(Instant.parse("2026-12-01T00:00:00Z").toEpochMilli(), chatRetentionCutoff(7, beforeMidnight))
        assertEquals(Instant.parse("2026-12-02T00:00:00Z").toEpochMilli(), chatRetentionCutoff(7, midnight))
    }

    @Test
    fun reducingRetentionKeepsOnlyTheConfiguredCalendarDays() {
        val now = Instant.parse("2026-12-08T14:00:00Z")

        assertEquals(Instant.parse("2026-12-07T00:00:00Z").toEpochMilli(), chatRetentionCutoff(2, now))
        assertEquals(Instant.parse("2026-12-08T00:00:00Z").toEpochMilli(), chatRetentionCutoff(1, now))
    }
}
