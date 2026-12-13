package com.example.util

object ValidationUtils {
    fun isValidGlucoseValue(value: String): Boolean {
        val intValue = value.toIntOrNull()
        return intValue != null && intValue > 0 && intValue < 1000
    }
}
