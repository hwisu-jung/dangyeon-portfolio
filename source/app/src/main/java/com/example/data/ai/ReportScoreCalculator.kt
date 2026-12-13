package com.example.data.ai

import kotlin.math.roundToInt

internal data class ReportScoreInputs(
    val glucoseRecordCount: Int,
    val withinTargetCount: Int,
    val hypoglycemiaCount: Int,
    val medicationRecordCount: Int,
    val medicationTakenCount: Int,
    val sleepHours: List<Float>,
    val stressLevels: List<Int>,
    val nutritionRecordCount: Int
)

internal data class HealthScoreComputation(
    val breakdown: ReportScoreBreakdown,
    val endocrine: Int,
    val nutrition: Int?,
    val sleepStress: Int?,
    val urgentDomain: ReportDomain
) {
    val total: Int get() = breakdown.total

    fun levelFor(domain: ReportDomain): HealthLevel {
        val score = when (domain) {
            ReportDomain.ENDOCRINE -> endocrine
            ReportDomain.NUTRITION -> nutrition
            ReportDomain.SLEEP_PSYCH -> sleepStress
        } ?: return HealthLevel.INSUFFICIENT_DATA
        return when {
            score >= 80 -> HealthLevel.GOOD
            score >= 60 -> HealthLevel.WATCH
            else -> HealthLevel.RISK
        }
    }
}

internal object ReportScoreCalculator {
    private const val GLUCOSE_WEIGHT = 60
    private const val MEDICATION_WEIGHT = 15
    private const val SLEEP_STRESS_WEIGHT = 15
    private const val NUTRITION_WEIGHT = 10

    fun calculate(input: ReportScoreInputs): HealthScoreComputation {
        require(input.glucoseRecordCount > 0) { "혈당 점수 계산에는 지원되는 혈당 기록이 필요합니다." }

        val targetRatio = input.withinTargetCount.toDouble() / input.glucoseRecordCount
        val lowRatio = input.hypoglycemiaCount.toDouble() / input.glucoseRecordCount
        val glucoseScore = (targetRatio * 100.0 - lowRatio * 35.0).roundToInt().coerceIn(0, 100)
        val medicationScore = input.medicationRecordCount.takeIf { it > 0 }?.let {
            (input.medicationTakenCount * 100.0 / it).roundToInt().coerceIn(0, 100)
        }
        val sleepScore = input.sleepHours.takeIf { it.isNotEmpty() }?.let { values ->
            when (values.average()) {
                in 7.0..9.0 -> 100
                in 6.0..10.0 -> 80
                in 5.0..11.0 -> 60
                else -> 40
            }
        }
        val stressScore = input.stressLevels.takeIf { it.isNotEmpty() }?.let { values ->
            (100 - ((values.average() - 1.0) * 20.0)).roundToInt().coerceIn(0, 100)
        }
        val sleepStressScore = listOfNotNull(sleepScore, stressScore)
            .takeIf { it.isNotEmpty() }?.average()?.roundToInt()
        val nutritionScore = input.nutritionRecordCount.takeIf { it > 0 }?.let {
            (60 + it.coerceAtMost(4) * 10).coerceAtMost(100)
        }

        val contributions = buildList {
            add(
                ReportScoreContribution(
                    component = ReportScoreComponent.GLUCOSE,
                    score = glucoseScore,
                    weight = GLUCOSE_WEIGHT,
                    recordCount = input.glucoseRecordCount,
                    basis = "목표 범위 안 기록 비율과 저혈당 기록을 반영"
                )
            )
            medicationScore?.let {
                add(
                    ReportScoreContribution(
                        component = ReportScoreComponent.MEDICATION,
                        score = it,
                        weight = MEDICATION_WEIGHT,
                        recordCount = input.medicationRecordCount,
                        basis = "예정된 복약 기록 중 복용 완료 비율을 반영"
                    )
                )
            }
            sleepStressScore?.let {
                add(
                    ReportScoreContribution(
                        component = ReportScoreComponent.SLEEP_STRESS,
                        score = it,
                        weight = SLEEP_STRESS_WEIGHT,
                        recordCount = (input.sleepHours.size + input.stressLevels.size),
                        basis = "기록된 수면시간과 스트레스 점수의 평균을 반영"
                    )
                )
            }
            nutritionScore?.let {
                add(
                    ReportScoreContribution(
                        component = ReportScoreComponent.NUTRITION,
                        score = it,
                        weight = NUTRITION_WEIGHT,
                        recordCount = input.nutritionRecordCount,
                        basis = "식사 내용이 포함된 기록 수를 반영"
                    )
                )
            }
        }
        val availableWeightTotal = contributions.sumOf { it.weight }
        val total = contributions.sumOf { it.score * it.weight }
            .div(availableWeightTotal.toDouble()).roundToInt().coerceIn(0, 100)
        val presentComponents = contributions.map { it.component }.toSet()
        val missingComponents = ReportScoreComponent.entries.filterNot(presentComponents::contains)
        val endocrineScore = medicationScore
            ?.let { ((glucoseScore * 4 + it) / 5.0).roundToInt() }
            ?: glucoseScore
        val domainScores = buildList {
            add(ReportDomain.ENDOCRINE to endocrineScore)
            nutritionScore?.let { add(ReportDomain.NUTRITION to it) }
            sleepStressScore?.let { add(ReportDomain.SLEEP_PSYCH to it) }
        }

        return HealthScoreComputation(
            breakdown = ReportScoreBreakdown(
                total = total,
                availableWeightTotal = availableWeightTotal,
                components = contributions,
                missingComponents = missingComponents
            ),
            endocrine = endocrineScore,
            nutrition = nutritionScore,
            sleepStress = sleepStressScore,
            urgentDomain = domainScores.minByOrNull { it.second }?.first ?: ReportDomain.ENDOCRINE
        )
    }
}
