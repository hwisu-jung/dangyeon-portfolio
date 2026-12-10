# 리포트 보관함 저장 코드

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

팀 앱의 원본 변경에서 가져온 일부입니다. 이 코드만으로 앱을 실행할 수는 없습니다.

[포트폴리오로 돌아가기](../README.md)
