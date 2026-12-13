package com.example.data.clinical

internal enum class GlucoseRangeAssessment {
    RECOMMENDED,
    ACCEPTABLE,
    OUT_OF_RANGE,
    UNSPECIFIED
}

/**
 * 제2형 당뇨병 성인·비임신 사용자의 자가혈당 기록을 측정 조건별로 구분한다.
 * 조건이 명확하지 않은 기록에는 목표 범위를 추정하여 적용하지 않는다.
 */
internal fun assessType2GlucoseRange(
    glucoseValue: Int,
    measurementType: String
): GlucoseRangeAssessment {
    val normalizedType = measurementType.trim()
    return when {
        normalizedType == "공복" || normalizedType == "식전" -> when (glucoseValue) {
            in 70..144 -> GlucoseRangeAssessment.RECOMMENDED
            else -> GlucoseRangeAssessment.OUT_OF_RANGE
        }

        normalizedType.contains("식후 2시간") -> when (glucoseValue) {
            in 70..144 -> GlucoseRangeAssessment.RECOMMENDED
            in 145..160 -> GlucoseRangeAssessment.ACCEPTABLE
            else -> GlucoseRangeAssessment.OUT_OF_RANGE
        }

        else -> GlucoseRangeAssessment.UNSPECIFIED
    }
}
