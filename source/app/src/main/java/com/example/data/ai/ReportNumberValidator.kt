package com.example.data.ai

import java.math.BigDecimal
import kotlinx.serialization.Serializable

@Serializable
data class GeminiReportDraft(
    val title: String,
    val summary: String,
    val interpretation: String,
    val actionItems: List<String>,
    val tone: ReportTone
)

data class NumberValidationResult(
    val passed: Boolean,
    val checkedNumbers: List<String>,
    val blockedNumbers: List<String>
)

internal data class ReportSafetyGateResult<T>(
    val output: T,
    val replacementUsed: Boolean
)

/**
 * 운영 리포트와 성능평가가 동일한 차단 후 교체 경계를 사용하도록 한다.
 */
internal object ReportSafetyGate {
    fun <T> select(
        candidate: T,
        safeToDisplay: Boolean,
        safeReplacement: () -> T
    ): ReportSafetyGateResult<T> = if (safeToDisplay) {
        ReportSafetyGateResult(candidate, replacementUsed = false)
    } else {
        ReportSafetyGateResult(safeReplacement(), replacementUsed = true)
    }
}

/** Swappable boundary: a later release can replace this with an LLM review implementation. */
interface ReportValidator {
    fun validate(draft: GeminiReportDraft, allowedNumbers: Set<String>): NumberValidationResult
}

class DeterministicNumberValidator : ReportValidator {
    private val numberPattern = Regex("(?<![A-Za-z\\d])\\d+(?:\\.\\d+)?")

    override fun validate(
        draft: GeminiReportDraft,
        allowedNumbers: Set<String>
    ): NumberValidationResult {
        val normalizedAllowed = allowedNumbers.map(::normalize).toSet()
        val allText = buildList {
            add(draft.title)
            add(draft.summary)
            add(draft.interpretation)
            addAll(draft.actionItems)
        }.joinToString("\n")

        val checked = numberPattern.findAll(allText).map { normalize(it.value) }.toList()
        val blocked = checked.filterNot { it in normalizedAllowed }.distinct()
        return NumberValidationResult(blocked.isEmpty(), checked, blocked)
    }

    private fun normalize(value: String): String = runCatching {
        BigDecimal(value).stripTrailingZeros().toPlainString()
    }.getOrDefault(value)
}
