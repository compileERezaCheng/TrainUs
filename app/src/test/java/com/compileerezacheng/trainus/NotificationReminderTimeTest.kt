package com.compileerezacheng.trainus

import java.time.Instant
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationReminderTimeTest {
    private val utc = TimeZone.getTimeZone("UTC")

    @Test
    fun schedulesLaterTodayAtTheSelectedLocalTime() {
        val now = Instant.parse("2026-12-04T17:59:00Z").toEpochMilli()
        val expected = Instant.parse("2026-12-04T18:00:00Z").toEpochMilli()
        assertEquals(expected, nextReminderMillis(18, 0, now, utc))
    }

    @Test
    fun schedulesTomorrowWhenSelectedTimeHasPassed() {
        val now = Instant.parse("2026-12-04T18:01:00Z").toEpochMilli()
        val expected = Instant.parse("2026-12-05T18:00:00Z").toEpochMilli()
        assertEquals(expected, nextReminderMillis(18, 0, now, utc))
    }

    @Test
    fun exactCurrentMinuteSchedulesForTomorrow() {
        val now = Instant.parse("2026-12-04T18:00:00Z").toEpochMilli()
        val expected = Instant.parse("2026-12-05T18:00:00Z").toEpochMilli()
        assertEquals(expected, nextReminderMillis(18, 0, now, utc))
    }
}
