package app.koma.launcher.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneOffset
import java.time.ZonedDateTime

class SleepTest {
    private fun at(day: Int, h: Int, m: Int = 0): ZonedDateTime = ZonedDateTime.of(2026, 12, day, h, m, 0, 0, ZoneOffset.UTC)

    @Before fun setUp() = reset()

    @After fun tearDown() = reset()

    private fun reset() {
        Sleep.bed = 23 * 60
        Sleep.wake = 7 * 60
        Sleep.days = 127
        Sleep.on = false
        Sleep.wakeAlarm = true
        Sleep.skipBed = 0L
        Sleep.label = "Wake up"
    }

    @Test fun sleepLengthAcrossMidnight() {
        assertEquals(8 * 60, Sleep.sleepMinutes())
    }

    @Test fun sleepLengthWithinOneDay() {
        Sleep.bed = 1 * 60
        Sleep.wake = 9 * 60
        assertEquals(8 * 60, Sleep.sleepMinutes())
    }

    @Test fun sameBedtimeAndWakeTimeIsAFullDay() {
        Sleep.bed = 7 * 60
        Sleep.wake = 7 * 60
        assertEquals(1440, Sleep.sleepMinutes())
    }

    @Test fun theNextWakeIsTodayWhenItIsStillAhead() {
        assertEquals(at(14, 7), Sleep.nextWake(at(14, 6)))
    }

    @Test fun theNextWakeIsTomorrowOnceItHasPassed() {
        assertEquals(at(15, 7), Sleep.nextWake(at(14, 8)))
    }

    @Test fun theNextWakeOnlyUsesTheChosenDays() {
        Sleep.days = 1 shl 1 // Tuesday
        assertEquals(at(15, 7), Sleep.nextWake(at(14, 8)))
    }

    @Test fun noDaysChosenMeansNoWake() {
        Sleep.days = 0
        assertNull(Sleep.nextWake(at(14, 8)))
        assertNull(Sleep.nextBed(at(14, 8)))
    }

    @Test fun theNextBedtimeIsTonightBeforeBed() {
        assertEquals(at(14, 23), Sleep.nextBed(at(14, 20)))
    }

    @Test fun theNextBedtimeIsTomorrowAfterBedtimePassed() {
        assertEquals(at(15, 23), Sleep.nextBed(at(14, 23, 30)))
    }

    @Test fun anAfterMidnightBedtimeIsFoundFromTheEvening() {
        Sleep.bed = 30 // 00:30
        assertEquals(at(15, 0, 30), Sleep.nextBed(at(14, 20)))
    }

    @Test fun aSkippedNightIsLeftOut() {
        Sleep.skipBed = at(14, 23).toInstant().toEpochMilli()
        assertEquals(at(15, 23), Sleep.nextBed(at(14, 20)))
    }

    @Test fun aSkippedNightCanStillBeAskedFor() {
        Sleep.skipBed = at(14, 23).toInstant().toEpochMilli()
        assertEquals(at(14, 23), Sleep.nextBed(at(14, 20), ignoreSkip = true))
    }

    @Test fun theWakeAlarmFollowsTheSettings() {
        Sleep.on = true
        Sleep.label = "  Rise  "
        val a = Sleep.alarm()
        assertNotNull(a)
        assertEquals(Sleep.ALARM_ID, a!!.id)
        assertEquals(7, a.hour)
        assertEquals(0, a.minute)
        assertEquals(127, a.days)
        assertEquals("Rise", a.label)
        assertEquals(0L, a.skip)
    }

    @Test fun aBlankLabelFallsBackToWakeUp() {
        Sleep.on = true
        Sleep.label = "   "
        assertEquals("Wake up", Sleep.alarm()?.label)
    }

    @Test fun noWakeAlarmWhenSleepIsOffOrTheAlarmIsOffOrNoDays() {
        Sleep.on = false
        assertNull(Sleep.alarm())
        Sleep.on = true
        Sleep.wakeAlarm = false
        assertNull(Sleep.alarm())
        Sleep.wakeAlarm = true
        Sleep.days = 0
        assertNull(Sleep.alarm())
    }

    @Test fun skippingTonightAlsoSkipsTheWakeAlarmThatFollowsIt() {
        Sleep.on = true
        val bed = Sleep.nextBed(ZonedDateTime.now(), ignoreSkip = true)!!.toInstant().toEpochMilli()
        Sleep.skipBed = bed
        assertTrue(Sleep.skipped)
        assertEquals(bed + Sleep.sleepMinutes() * 60_000L, Sleep.alarm()?.skip)
    }

    @Test fun noSkipMeansTheNightIsNotSkipped() {
        assertFalse(Sleep.skipped)
    }
}
