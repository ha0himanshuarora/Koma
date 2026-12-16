package app.koma.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneOffset
import java.time.ZonedDateTime

class ClockMathTest {
    // Monday 14 December 2026.
    private fun at(day: Int, h: Int, m: Int = 0): ZonedDateTime = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, ZoneOffset.UTC)
    private val names = listOf("M", "T", "W", "T", "F", "S", "S")

    @Test fun dayNamesForTheCommonPatterns() {
        assertEquals("ONCE", ClockMath.daysText(0, names))
        assertEquals("EVERY DAY", ClockMath.daysText(127, names))
        assertEquals("WEEKDAYS", ClockMath.daysText(31, names))
        assertEquals("WEEKENDS", ClockMath.daysText(96, names))
    }

    @Test fun otherDaySetsListTheDays() {
        assertEquals("M W", ClockMath.daysText(1 or 4, names))
        assertEquals("EVERYDAY", ClockMath.daysText(127, names, daily = "EVERYDAY"))
    }

    @Test fun aOneTimeAlarmRingsLaterToday() {
        val next = ClockMath.next(Alarm("a", 7, 0), at(14, 6))
        assertEquals(at(14, 7), next)
    }

    @Test fun aOneTimeAlarmThatHasPassedRingsTomorrow() {
        assertEquals(at(15, 7), ClockMath.next(Alarm("a", 7, 0), at(14, 8)))
    }

    @Test fun anAlarmAtThisVeryMinuteWaitsForTheNextDay() {
        assertEquals(at(15, 7), ClockMath.next(Alarm("a", 7, 0, days = 127), at(14, 7)))
    }

    @Test fun aWeekdayAlarmSkipsTheWeekend() {
        val friday = at(18, 8)
        assertEquals(DayOfWeek.FRIDAY, friday.dayOfWeek)
        val next = ClockMath.next(Alarm("a", 7, 0, days = 31), friday)
        assertEquals(at(21, 7), next)
        assertEquals(DayOfWeek.MONDAY, next?.dayOfWeek)
    }

    @Test fun aWeekendAlarmWaitsForSaturday() {
        val next = ClockMath.next(Alarm("a", 7, 0, days = 96), at(14, 8))
        assertEquals(at(19, 7), next)
    }

    @Test fun aSingleDayAlarmFindsThatDayNextWeek() {
        val mondayOnly = Alarm("a", 7, 0, days = 1)
        assertEquals(at(21, 7), ClockMath.next(mondayOnly, at(14, 8)))
    }

    @Test fun aSkippedRingIsPassedOver() {
        val skip = at(14, 7).toInstant().toEpochMilli()
        val next = ClockMath.next(Alarm("a", 7, 0, days = 127, skip = skip), at(14, 6))
        assertEquals(at(15, 7), next)
    }

    @Test fun aSkipThatIsAlreadyOverChangesNothing() {
        val skip = at(13, 7).toInstant().toEpochMilli()
        assertEquals(at(14, 7), ClockMath.next(Alarm("a", 7, 0, days = 127, skip = skip), at(14, 6)))
    }

    @Test fun aSkipOnlyCoversOneRing() {
        val skip = at(14, 7).toInstant().toEpochMilli()
        val a = Alarm("a", 7, 0, days = 127, skip = skip)
        val first = ClockMath.next(a, at(14, 6))
        assertNotNull(first)
        assertEquals(at(16, 7), ClockMath.next(a, first!!))
    }
}
