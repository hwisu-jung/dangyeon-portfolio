package portfolio.dangyeon

fun main() {
    val validator = DeterministicNumberValidator()
    val draft = GeminiReportDraft("샘플 기록", "측정값은 123.50입니다.", "", emptyList())
    val allowed = setOf("123.5")
    check(validator.validate(draft, allowed).passed)
    val blocked = validator.validate(
        draft.copy(actionItems = listOf("기록에 없는 숫자 987입니다.")), allowed
    )
    check(!blocked.passed)
    check(blocked.blockedNumbers == listOf("987"))
    println("PASS: allowed decimal and unknown number")
}
