# 판단 근거 상세 화면 코드

리포트 카드의 '판단 근거 보기' 버튼이 여는 화면입니다. 건강 점수에서 시작해 기록과 참고 기준을 비교한 카드, 복약·수면·식사 요약, 참고자료 카드 순서로 내려가며, 사용자는 결과 숫자만 보는 대신 어떤 문서의 어느 쪽을 참고했는지 확인할 수 있습니다.

확인 위치: `source/app/src/main/java/com/example/ui/screens/report/FullInsightCard.kt`의 `EvidenceAndScoreDialog`, `CompactEvidenceCard`, `compactSourceLine`

## 화면에 올리는 데이터

```kotlin
val keyEvidence = payload.evidence.take(3)
val managementComponents = listOf(
    ReportScoreComponent.MEDICATION,
    ReportScoreComponent.SLEEP_STRESS,
    ReportScoreComponent.NUTRITION
)
val sourceEvidence = payload.evidence
    .filter { it.sourceDisplayTitle.isNotBlank() || it.sourceTitle.isNotBlank() }
    .distinctBy { "${it.sourceDisplayTitle.ifBlank { it.sourceTitle }}|${it.sourceUrl}" }
    .take(1)
```

비교 카드는 리포트에 실린 근거 가운데 최대 3개만 올리고, 참고자료 카드는 같은 문서가 여러 근거에 걸쳐 있어도 한 번만 표시합니다.

## 카드 순서

```kotlin
payload.scoreBreakdown?.let { breakdown ->
    CompactScoreOverview(breakdown, reportTheme.accentColor)
}
keyEvidence.forEachIndexed { index, evidence ->
    CompactEvidenceCard(evidence, reportTheme.accentColor)
}
managementComponents.forEachIndexed { index, component ->
    CompactManagementSummaryCard(
        component = component,
        contribution = payload.scoreBreakdown?.components
            ?.firstOrNull { it.component == component },
        accentColor = reportTheme.accentColor
    )
}
if (sourceEvidence.isNotEmpty()) {
    CompactSourceCard(sourceEvidence, reportTheme.accentColor)
}
```

카드 사이의 여백과 비교할 근거가 없을 때의 안내 문구는 생략했습니다.

## 비교 카드: 기준값과 내 기록을 나란히

```kotlin
Row(verticalAlignment = Alignment.CenterVertically) {
    Text(
        evidence.userFacingLabel(),
        modifier = Modifier.weight(1f),
        style = MaterialTheme.typography.titleSmall,
        color = Slate900,
        fontWeight = FontWeight.ExtraBold
    )
    Text(
        "기준 ${evidence.referenceValue} ${evidence.unit}",
        style = MaterialTheme.typography.labelLarge,
        color = accentColor,
        fontWeight = FontWeight.ExtraBold
    )
}
Spacer(modifier = Modifier.height(4.dp))
Text(
    evidence.averageValue.takeIf(String::isNotBlank)
        ?.let { "내 평균 $it ${evidence.unit}" }
        ?: evidence.recordCount.takeIf { it > 0 }
            ?.let { "내 기록 ${it}건" }
        ?: "비교할 기록이 부족합니다.",
    style = MaterialTheme.typography.bodySmall,
    color = Slate700,
    fontWeight = FontWeight.SemiBold,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis
)
```

지침에 적힌 기준값과 앱이 계산한 내 기록을 한 카드 안에서 위아래로 나눠 보여주고, 평균값이 없으면 기록 건수로 대신합니다.

## 참고자료 카드: 문서명과 쪽 번호

```kotlin
private fun ReportEvidence.compactSourceLine(): String {
    val title = sourceDisplayTitle
        .ifBlank { sourceTitle }
        .replace(Regex("\\s*\\(IDF\\)", RegexOption.IGNORE_CASE), "")
        .trim()
    if (title.isBlank()) return ""
    val displayPage = printedPage ?: sourcePage.takeIf { it > 0 }
    return displayPage?.let { "$title · ${it}쪽" } ?: title
}
```

지침 PDF의 쪽 번호와 문서에 인쇄된 쪽 번호가 달라 인쇄 쪽 번호를 먼저 쓰고, 없을 때만 PDF 쪽 번호로 대신합니다. 문서명과 쪽 번호는 `문서명 · 132쪽`처럼 한 항목으로 붙여 표시하며, 카드의 '원문 확인하기'는 `pageSpecificSourceUrl()`로 그 쪽을 엽니다.

## 화면에 나오지 않는 값

- `ReportEvidence`에는 지침 원문 표기(`sourcePublishedValue`, 예: `4–8 mmol/L`), 발행기관과 발행연도, 절·표 위치, 적용 대상과 측정 조건도 함께 담기고 `Type2ClinicalReportGrounding`이 이 값을 채웁니다. 다만 현재 근거 화면이 쓰는 값은 문서명과 쪽 번호이고, 원문 표기와 앱 적용값을 따로 나눠 보여주지는 않습니다.
- 적용 대상·측정 조건·판단 기준 카드와 수치 검증 내역을 그리는 `EvidenceDetailDialog`, `NumberVerificationDialog`는 같은 파일에 남아 있지만 이전 레이아웃인 `LegacyFullInsightCard`에서만 호출되어, 지금 리포트 카드에서는 열리지 않습니다.

팀 앱의 실제 코드에서 가져온 일부입니다. 이 코드만으로 앱을 실행할 수는 없습니다.

[포트폴리오로 돌아가기](../README.md)
