package portfolio.dangyeon

// Portfolio demonstration; not copied from the production report pipeline.
private data class ReportView(val text: String, val usedFallback: Boolean)

private fun renderReport(draft: GeminiReportDraft, recordedNumbers: Set<String>): ReportView {
    val review = DeterministicNumberValidator().validate(draft, recordedNumbers)
    return if (review.passed) {
        ReportView(listOf(draft.title, draft.summary, draft.interpretation)
            .plus(draft.actionItems).filter { it.isNotBlank() }.joinToString(" "), false)
    } else {
        ReportView("기록에서 확인할 수 없는 숫자가 있어 요약을 표시하지 않았습니다.", true)
    }
}

fun main() {
    val base = GeminiReportDraft("샘플 기록", "측정값은 123.50입니다.", "", emptyList())
    val source = setOf("123.5")

    val matching = renderReport(base, source)
    check(!matching.usedFallback && "123.50" in matching.text)
    println("PASS: matching value shown")

    val unknown = renderReport(base.copy(actionItems = listOf("확인되지 않은 값은 987입니다.")), source)
    check(unknown.usedFallback && "987" !in unknown.text && "123.50" !in unknown.text)
    println("PASS: unverified value replaced")

    val missing = renderReport(base, emptySet())
    check(missing.usedFallback && "123.50" !in missing.text)
    println("PASS: missing recorded value replaced")
}
