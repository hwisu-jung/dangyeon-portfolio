// 팀 약속 ‘당연’ 프로젝트의 숫자 검증 로직 발췌.
// 포트폴리오에서 독립 실행할 수 있도록 입력 모델의 직렬화·톤 의존성만 제거했습니다.
package portfolio.dangyeon

import java.math.BigDecimal

data class GeminiReportDraft(
    val title: String,
    val summary: String,
    val interpretation: String,
    val actionItems: List<String>
)

data class NumberValidationResult(
    val passed: Boolean,
    val checkedNumbers: List<String>,
    val blockedNumbers: List<String>
)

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
