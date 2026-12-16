# 당뇨 자기관리 앱: 정휘수의 리포트 구현 코드

팀 약속의 Android 앱에서 정휘수(`hwisu-jung`) 계정으로 기록된 변경에서 발췌했습니다. 팀 전체 코드나 배포본이 아니라, 각 변경을 이해하는 데 필요한 부분만 실었습니다. 발췌의 앞뒤 코드와 앱 의존성은 생략했습니다.

## 1. 기록과 근거 출처 확인

리포트에 붙은 기록 번호와 지침 항목이 실제로 모델에 보낸 목록에 있는지 검사했습니다. 숫자가 허용 목록에 있더라도 다른 기록이나 출처를 꾸며낼 수 있기 때문입니다. 숫자 검사나 출처 연결 검사 중 하나라도 실패하면 일반 안내로 대체하도록 연결했습니다.

원본 변경: `1b6826bf33f86c3c7d790e3d331472858b78948d` · `ReportGroundingValidator.kt`, `GeminiReportGenerationManager.kt`, `ReportGroundingValidatorTest.kt`

### 생성 코드에서 검증 결과를 적용하는 부분

```kotlin
val numberCheck = validator.validate(validationDraft(coordinator, expertResults), allowedNumbers)
val generatedClaims = expertResults.flatMap { result ->
    result.draft.claims.map { it.toReportClaim(result.domain) }
}
val claimCheck = claimValidator.validate(
    claims = generatedClaims,
    synthesis = coordinator.toAgentSynthesis(),
    allowedRecordIds = allowedRecordIds,
    allowedEvidenceIds = allowedEvidenceIds
)
val fullyVerified = numberCheck.passed && claimCheck.passed
val (finalCoordinator, finalExperts) = if (fullyVerified) {
    coordinator to expertResults
} else {
    // 진단 로그 부분 생략
    safeCoordinator(metrics) to safeExperts()
}
```

### 기록·근거 번호 확인 코드

```kotlin
class DeterministicClaimValidator {
    fun validate(
        claims: List<ReportClaim>,
        synthesis: AgentSynthesis,
        allowedRecordIds: Set<String>,
        allowedEvidenceIds: Set<String>
    ): ClaimValidationResult {
        val duplicateClaimIds = claims.groupingBy { it.claimId }.eachCount()
            .filterValues { it > 1 }.keys
        val knownClaimIds = claims.map { it.claimId }.toSet()
        val blockedRecordIds = claims.flatMap { it.recordIds }
            .filterNot { it in allowedRecordIds }.distinct()
        val blockedEvidenceIds = claims.flatMap { it.evidenceIds }
            .filterNot { it in allowedEvidenceIds }.distinct()
        val malformedClaims = claims.filter { claim ->
            claim.claimId.isBlank() ||
                claim.statement.isBlank() ||
                claim.claimId in duplicateClaimIds ||
                (claim.recordIds.isEmpty() && claim.missingData.isEmpty()) ||
                claim.recordIds.any { it !in allowedRecordIds } ||
                claim.evidenceIds.any { it !in allowedEvidenceIds }
        }.map { it.claimId.ifBlank { "<blank>" } }
        val unknownSynthesisClaims = buildList {
            synthesis.consensusClaimIds.filterNotTo(this) { it in knownClaimIds }
            synthesis.conflicts.flatMap { it.claimIds }.filterNotTo(this) { it in knownClaimIds }
        }
        val blockedClaimIds = (malformedClaims + unknownSynthesisClaims).distinct()
        return ClaimValidationResult(
            passed = blockedClaimIds.isEmpty() && blockedRecordIds.isEmpty() && blockedEvidenceIds.isEmpty(),
            blockedClaimIds = blockedClaimIds,
            blockedRecordIds = blockedRecordIds,
            blockedEvidenceIds = blockedEvidenceIds
        )
    }
}
```

### 원본 테스트에서 실패를 확인하는 부분

아래 식별자는 실제 사용자 데이터가 아닌 테스트용 예시입니다. 테스트는 입력에 없던 기록, 지침, 최종 요약의 주장 번호를 각각 걸러내는지 확인하도록 작성했습니다.

```kotlin
@Test
fun blocksInventedRecordEvidenceAndCoordinatorClaimIds() {
    val claim = ReportClaim(
        claimId = "nutrition-1",
        domain = ReportDomain.NUTRITION,
        statement = "입력하지 않은 식사 기록을 분석했습니다.",
        recordIds = listOf("lifestyle:invented"),
        evidenceIds = listOf("invented-guideline"),
        certainty = ClaimCertainty.CONFIRMED
    )

    val result = validator.validate(
        claims = listOf(claim),
        synthesis = AgentSynthesis(consensusClaimIds = listOf("coordinator-invented")),
        allowedRecordIds = setOf("lifestyle:1"),
        allowedEvidenceIds = setOf("adult_fasting_target")
    )

    assertFalse(result.passed)
    assertTrue("lifestyle:invented" in result.blockedRecordIds)
    assertTrue("invented-guideline" in result.blockedEvidenceIds)
    assertTrue("coordinator-invented" in result.blockedClaimIds)
}
```

이 검사는 번호가 제공된 목록에 있는지 확인합니다. 연결된 자료가 문장의 의미를 실제로 뒷받침하거나 의학적으로 타당한지까지 판단하지는 않습니다.

## 2. 판단 근거를 화면에 표시

근거 화면은 건강 점수, 기록과 참고 기준을 비교한 카드, 복약·수면·식사 요약, 참고자료 카드 순서로 구성했습니다. 사용자는 결과 숫자만 보는 대신 어떤 문서의 어느 쪽을 참고했는지 함께 확인할 수 있습니다.

확인 위치: `source/app/src/main/java/com/example/ui/screens/report/FullInsightCard.kt`의 `EvidenceAndScoreDialog`

```kotlin
payload.scoreBreakdown?.let { breakdown ->
    CompactScoreOverview(breakdown, reportTheme.accentColor)
}
keyEvidence.forEachIndexed { index, evidence ->
    CompactEvidenceCard(evidence, reportTheme.accentColor)
}
managementComponents.forEachIndexed { index, component ->
    CompactManagementSummaryCard(...)
}
if (sourceEvidence.isNotEmpty()) {
    CompactSourceCard(sourceEvidence, reportTheme.accentColor)
}
```

비교 카드는 항목 이름 옆에 지침 기준값과 단위를, 아래에 내 평균값이나 기록 건수를 둡니다. 참고자료 카드는 인쇄 쪽 번호를 먼저 쓰고 없을 때만 PDF 쪽 번호로 대신해 `문서명 · 132쪽` 형태로 보여줍니다. 카드 앞뒤 여백과 비교할 근거가 없을 때의 안내 문구는 생략했습니다. 지침 원문 표기(`sourcePublishedValue`)와 발행기관·연도, 적용 대상·측정 조건·판단 기준 카드는 데이터와 소스에는 남아 있지만 현재 화면에는 표시하지 않습니다. 화면 코드 전체는 [판단 근거 상세 화면 코드](evidence-detail-screen.md)에 있습니다.

## 3. 생성한 리포트를 보관함에 저장

책형 리포트 구현에서 생성 결과를 JSON으로 변환해 보관함 기록에 함께 저장하도록 연결했습니다. 이 부분은 리포트 제목과 요약뿐 아니라 화면을 구성하는 데 쓰는 데이터도 저장합니다.

원본 변경: `a81949d7537075e1371096b3b3653221e5f68ca0` · `ReportScreen.kt`, `ReportArchiveScreen.kt`

```kotlin
val reportJson = kotlinx.serialization.json.Json.encodeToString(
    GroundedReportUiModel.serializer(),
    report
)
reportRepo.insertInsight(
    ReportInsight(
        date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
            .format(java.util.Date()),
        periodDays = report.periodDays,
        type = "GROUNDED_REPORT_V1",
        title = report.headline,
        summary = report.summary,
        description = "출처 추적과 수치 무결성 검증을 포함한 근거 기반 리포트",
        advice = report.actions.joinToString("\n") { "${it.timeframe}: ${it.title}" },
        actionPlan = reportJson,
        timestamp = System.currentTimeMillis()
    )
)
```

원본 변경 번호는 출처를 남기기 위해 적었습니다. 팀 저장소에 접근하지 않아도 위 코드를 읽을 수 있습니다. 이 발췌는 전체 앱과 함께 실행되는 코드의 일부이므로 이 문서만으로 앱이나 원본 테스트를 실행할 수는 없습니다.
