package com.example.worker

import com.example.data.local.entity.Medication
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReminderManagerTest {
    private val everyDay = Medication(id = 1, name = "A", hour = 8, minute = 0, daysOfWeek = "1,2,3,4,5,6,7")

    private fun seoul(day: Int, hour: Int, minute: Int, second: Int = 0) =
        Calendar.getInstance(TimeZone.getTimeZone("Asia/Seoul")).apply {
            clear()
            set(2026, Calendar.NOVEMBER, day, hour, minute, second)
        }

    private fun next(medication: Medication, now: Calendar) = ReminderManager.nextReminderAt(medication, now)?.time

    @Test
    fun remindsLaterTodayWhenTimeIsAhead() {
        assertEquals(seoul(9, 8, 0).time, next(everyDay, seoul(9, 7, 0)))
    }

    @Test
    fun remindsTomorrowRightAfterTodaysReminderFires() {
        assertEquals(seoul(10, 8, 0).time, next(everyDay, seoul(9, 8, 0, 5)))
        assertEquals(seoul(10, 8, 0).time, next(everyDay, seoul(9, 8, 0)))
    }

    @Test
    fun skipsDaysThatAreNotSelected() {
        val wednesdayOnly = everyDay.copy(daysOfWeek = "4")
        assertEquals(seoul(11, 8, 0).time, next(wednesdayOnly, seoul(9, 9, 0)))
    }

    @Test
    fun waitsAWeekWhenTodayIsTheOnlyDayAndTimePassed() {
        val mondayOnly = everyDay.copy(daysOfWeek = "2")
        assertEquals(seoul(16, 8, 0).time, next(mondayOnly, seoul(9, 9, 0)))
    }

    @Test
    fun noReminderWhenAlarmIsOffOrMedicationInactive() {
        assertNull(next(everyDay.copy(alarmType = "NONE"), seoul(9, 7, 0)))
        assertNull(next(everyDay.copy(active = false), seoul(9, 7, 0)))
    }
}
