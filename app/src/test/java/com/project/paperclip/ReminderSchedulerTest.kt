package com.project.paperclip

import com.project.paperclip.reminder.ReminderScheduler
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

class ReminderSchedulerTest {

    private val zone = ZoneId.of("Europe/Rome")

    // Wednesday 14 October 2026, 10:00
    private val now = at(2026, 10, 14, 10, 0)

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun days(vararg days: DayOfWeek) = days.fold(0) { acc, d -> acc or ReminderScheduler.dayBit(d) }

    @Test
    fun oneOffLaterTodayFiresToday() {
        assertEquals(at(2026, 10, 14, 18, 30), ReminderScheduler.nextTrigger(18 * 60 + 30, 0, now, zone))
    }

    @Test
    fun oneOffEarlierTodayFiresTomorrow() {
        assertEquals(at(2026, 10, 15, 8, 0), ReminderScheduler.nextTrigger(8 * 60, 0, now, zone))
    }

    @Test
    fun oneOffAtCurrentMinuteFiresTomorrow() {
        assertEquals(at(2026, 10, 15, 10, 0), ReminderScheduler.nextTrigger(10 * 60, 0, now, zone))
    }

    @Test
    fun repeatingPicksNextSelectedWeekday() {
        val monFri = days(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)
        assertEquals(at(2026, 10, 16, 9, 0), ReminderScheduler.nextTrigger(9 * 60, monFri, now, zone))
    }

    @Test
    fun repeatingOnlyTodayAlreadyPassedWaitsAWeek() {
        val wednesday = days(DayOfWeek.WEDNESDAY)
        assertEquals(at(2026, 10, 21, 9, 0), ReminderScheduler.nextTrigger(9 * 60, wednesday, now, zone))
    }

    @Test
    fun repeatingTodayLaterFiresToday() {
        val wednesday = days(DayOfWeek.WEDNESDAY)
        assertEquals(at(2026, 10, 14, 21, 0), ReminderScheduler.nextTrigger(21 * 60, wednesday, now, zone))
    }

    @Test
    fun describeReadsLikeAnAlarmClock() {
        assertEquals("Oggi alle 18:30", ReminderScheduler.describe(18 * 60 + 30, 0, now, zone))
        assertEquals("Domani alle 08:05", ReminderScheduler.describe(8 * 60 + 5, 0, now, zone))
        assertEquals("Ogni giorno alle 07:00", ReminderScheduler.describe(7 * 60, ReminderScheduler.ALL_DAYS, now, zone))
        assertEquals(
            "Lun, Mer, Dom alle 07:00",
            ReminderScheduler.describe(7 * 60, days(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.SUNDAY), now, zone)
        )
    }
}
