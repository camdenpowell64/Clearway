package com.clearway.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class PhotoScheduleTest {
    private val zone = ZoneId.of("America/Los_Angeles")
    private val deepStart = LocalTime.of(20, 0)

    private fun ms(date: LocalDate, hour: Int, min: Int): Long =
        date.atTime(hour, min).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun winterScheduleTransitionsDayEveningNight() {
        val d = LocalDate.of(2026, 12, 3)
        val sun = Sun(
            sunrise = listOf(ms(d.minusDays(1), 6, 43), ms(d, 6, 44), ms(d.plusDays(1), 6, 45)),
            sunset = listOf(ms(d.minusDays(1), 16, 43), ms(d, 16, 43), ms(d.plusDays(1), 16, 43)),
        )
        // Pre-sunrise -> Night
        assertEquals(PhotoTimeOfDay.NIGHT, PhotoSchedule.slot(sun, ms(d, 5, 30), deepStart, zone).bucket)
        assertEquals(PhotoTimeOfDay.NIGHT, PhotoSchedule.slot(sun, ms(d, 6, 43), deepStart, zone).bucket)
        // Daytime (sunrise 6:44 -> golden hour 15:58)
        assertEquals(PhotoTimeOfDay.DAY, PhotoSchedule.slot(sun, ms(d, 6, 44), deepStart, zone).bucket)
        assertEquals(PhotoTimeOfDay.DAY, PhotoSchedule.slot(sun, ms(d, 13, 0), deepStart, zone).bucket)
        assertEquals(PhotoTimeOfDay.DAY, PhotoSchedule.slot(sun, ms(d, 15, 57), deepStart, zone).bucket)
        // Evening (golden hour 15:58 -> 20:00)
        val evStart = PhotoSchedule.slot(sun, ms(d, 15, 58), deepStart, zone)
        assertEquals(PhotoTimeOfDay.EVENING, evStart.bucket)
        assertEquals(ms(d, 20, 0), evStart.nextChangeMs)
        assertEquals(PhotoTimeOfDay.EVENING, PhotoSchedule.slot(sun, ms(d, 17, 11), deepStart, zone).bucket)
        assertEquals(PhotoTimeOfDay.EVENING, PhotoSchedule.slot(sun, ms(d, 19, 59), deepStart, zone).bucket)
        // Night (20:00 -> next sunrise 6:45)
        val ni = PhotoSchedule.slot(sun, ms(d, 20, 0), deepStart, zone)
        assertEquals(PhotoTimeOfDay.NIGHT, ni.bucket)
        assertEquals(ms(d.plusDays(1), 6, 45), ni.nextChangeMs)
    }

    @Test
    fun summerSchedulePreservesEveningWindowPastDeepStart() {
        val d = LocalDate.of(2026, 6, 21)
        val sun = Sun(
            sunrise = listOf(ms(d.minusDays(1), 5, 42), ms(d, 5, 42), ms(d.plusDays(1), 5, 42)),
            sunset = listOf(ms(d.minusDays(1), 20, 8), ms(d, 20, 8), ms(d.plusDays(1), 20, 8)),
        )
        assertEquals(PhotoTimeOfDay.DAY, PhotoSchedule.slot(sun, ms(d, 19, 0), deepStart, zone).bucket)
        // Golden hour starts 45m before 20:08 -> 19:23
        assertEquals(PhotoTimeOfDay.EVENING, PhotoSchedule.slot(sun, ms(d, 19, 25), deepStart, zone).bucket)
        // Stays evening through twilight until sunset + 60m (21:08)
        assertEquals(PhotoTimeOfDay.EVENING, PhotoSchedule.slot(sun, ms(d, 20, 30), deepStart, zone).bucket)
        // Switches to Night at 21:08
        assertEquals(PhotoTimeOfDay.NIGHT, PhotoSchedule.slot(sun, ms(d, 21, 8), deepStart, zone).bucket)
    }

    @Test
    fun fallbackScheduleWithoutSunWorks() {
        val d = LocalDate.of(2026, 12, 3)
        val midDay = PhotoSchedule.slot(null, ms(d, 12, 0), deepStart, zone)
        assertEquals(PhotoTimeOfDay.DAY, midDay.bucket)
        assertTrue(midDay.nextChangeMs > ms(d, 12, 0))
        assertEquals(PhotoTimeOfDay.EVENING, PhotoSchedule.slot(null, ms(d, 17, 15), deepStart, zone).bucket)
        assertEquals(PhotoTimeOfDay.NIGHT, PhotoSchedule.slot(null, ms(d, 21, 0), deepStart, zone).bucket)
    }
}
