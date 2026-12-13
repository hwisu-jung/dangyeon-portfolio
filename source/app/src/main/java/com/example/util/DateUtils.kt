package com.example.util

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object DateUtils {
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
    private val timeFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateTimeFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())

    fun getCurrentDateString(): String = dateFormat.format(Date())
    fun getCurrentTimeString(): String = timeFormat.format(Date())

    fun getDateStringFromMillis(millis: Long): String = dateFormat.format(Date(millis))
    fun getTimeStringFromMillis(millis: Long): String = timeFormat.format(Date(millis))

    fun getStartDateForDaysAgo(days: Int): String {
        val calendar = Calendar.getInstance()
        calendar.add(Calendar.DAY_OF_YEAR, -days)
        return dateFormat.format(calendar.time)
    }

    fun getDaysBetween(startDate: String, endDate: String): Int {
        return try {
            val start = dateFormat.parse(startDate)
            val end = dateFormat.parse(endDate)
            if (start != null && end != null) {
                ((end.time - start.time) / (1000 * 60 * 60 * 24)).toInt()
            } else 0
        } catch (e: Exception) {
            0
        }
    }
}
