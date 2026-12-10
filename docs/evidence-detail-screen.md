# 판단 근거 상세 화면 코드

근거 상세 화면에 참고 문서 제목과 페이지, 원문 표기와 앱 적용값을 따로 표시하도록 구현했습니다. 사용자는 결과 숫자만 보는 대신 어떤 문서의 어느 부분을 참고했는지 확인할 수 있습니다.

원본 변경: `69220856f5058e78da4bac7b7961bfbefb521315` · `FullInsightCard.kt`

```kotlin
EvidenceSectionTitle("근거 자료")
Surface(
    modifier = Modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.large,
    color = Color(0xFFF7F9FC),
    border = BorderStroke(1.dp, Color(0xFFE0E6EF))
) {
    Column(modifier = Modifier.padding(16.dp)) {
        Text(evidence.sourceDisplayTitle.ifBlank { evidence.sourceTitle }, style = MaterialTheme.typography.titleSmall, color = Slate900, fontWeight = FontWeight.ExtraBold)
        if (evidence.sourcePublisher.isNotBlank()) {
            Spacer(modifier = Modifier.height(5.dp))
            Text(listOfNotNull(evidence.sourcePublisher, evidence.publishedYear?.toString()).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, color = Slate600)
        }
        Spacer(modifier = Modifier.height(14.dp))
        EvidenceSourceLocation("목표 범위가 제시된 위치", evidence.sourcePage, evidence.printedPage, listOfNotNull(evidence.sourceSection, evidence.sourceTable).joinToString(" · "))
        evidence.conditionSourcePage?.let { page ->
            Spacer(modifier = Modifier.height(12.dp))
            EvidenceSourceLocation("자가혈당측정 권고가 제시된 위치", page, evidence.conditionPrintedPage, evidence.conditionSourceSection.orEmpty())
        }
        if (evidence.sourcePublishedValue.isNotBlank()) {
            Spacer(modifier = Modifier.height(12.dp))
            Text("원문 표기 ${evidence.sourcePublishedValue} · 앱 적용 ${evidence.referenceValue} ${evidence.unit}", style = MaterialTheme.typography.bodyMedium, color = Slate700, fontWeight = FontWeight.SemiBold)
        }
    }
}
```

팀 앱의 원본 변경에서 가져온 일부입니다. 이 코드만으로 앱을 실행할 수는 없습니다.

[포트폴리오로 돌아가기](../README.md)
