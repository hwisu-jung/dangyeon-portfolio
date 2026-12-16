# 당연 | 제2형 당뇨병 자기관리 앱

제2형 당뇨병을 처음 진단받은 성인이 혈당·복약·생활 기록을 한곳에서 관리하고, AI 리포트에서 판단 근거를 함께 확인하는 Android 앱입니다. 삼육대학교 동계 SW융합아이디어톤 1위 기획을 바탕으로 SW산학협력 과제로 개발을 시작했고, 학술대회 발표에서 “AI가 만든 결과를 어떻게 신뢰할 수 있는가”라는 질문을 받은 뒤, 대한당뇨병학회 2025 진료지침을 근거로 참고 기준을 조회하는 RAG와 수치·출처 검증 로직을 넣었습니다.

**팀 약속 · 정휘수(팀장, 공동저자) · 2026**  
[논문 · 한국컴퓨터정보학회 제74차 하계학술대회 논문집 34(2), 2026.07](https://www.dbpia.co.kr/journal/articleDetail?nodeId=NODE12931707) · [프로필로 돌아가기](https://github.com/hwisu-jung)

## 시연 및 전시 포스터

<img src="docs/images/festival-poster.jpg" alt="2026 AI·SW 인재페스티벌 전시 포스터" width="480">

2026 AI·SW 인재페스티벌 전시 포스터 — 논문에서 다룬 다중 에이전트 분석과 대한당뇨병학회 2025 진료지침 조회(RAG) 흐름, 앱의 AI 리포트 결과·처방전 인식 화면을 한 장에 정리했습니다.

<img src="docs/images/ai-report-demo.jpg" alt="AI 리포트 결과 화면" width="280">

AI 리포트 결과 화면 — 당코치 캐릭터와 100점 만점 건강 점수(예시 94점), 평균 공복혈당·평균 식후혈당·복약 이행률, 조언 세 줄이 한 카드에 담깁니다. 아래 '판단 근거 보기'를 누르면 [판단 근거 화면](docs/evidence-detail-screen.md)이 열리고, '맞춤 팁 보기'는 그 리포트의 팁 목록을 엽니다.

## 시스템 아키텍처

공개 소스의 **서버 리포트 생성과 앱에서 다시 보는 흐름**입니다. 논문에서 다룬 다중 에이전트 구조와는 구분했습니다. 리포트를 요청하기 전에 앱이 기록 조건에 맞는 진료지침 참고 항목을 조회해 함께 보내는 단계(진료지침 조회 RAG)가 들어 있고, 받은 문장의 수치와 출처는 표시하기 전에 검증합니다.

![시스템 아키텍처 구조도](docs/images/architecture.png)

**코드 확인:** [기록 집계와 요청](source/app/src/main/java/com/example/data/ai/BackendReportSession.kt) · [Worker 요청 처리](source/backend/src/worker/index.ts) · [서버 응답 검증](source/backend/src/services/report.ts) · [근거 화면과 저장](#제-역할과-구현-코드)

## 제 역할과 구현 코드

팀장으로 프로젝트를 진행하며 AI 리포트의 수치 검증, 근거 확인, 보관함 기능을 맡았습니다.

| 담당 | 작업 | 확인 링크 |
| --- | --- | --- |
| 진료지침 조회(RAG) | 기록 조건에 맞는 진료지침 참고 항목을 골라 리포트 요청에 담고, 문장이 그 항목을 근거로만 말하도록 연결 | [요청 조립 코드](source/app/src/main/java/com/example/data/clinical/report/GroundedReportRequestFactory.kt) |
| 리포트 응답 검증 | 수치와 출처를 따로 확인하고, AI가 입력에 없는 기록이나 지침을 인용하면 일반 안내로 대체 | [검증 코드와 원본 테스트](docs/report-contributions.md#1-기록과-근거-출처-확인) |
| 판단 근거 상세 화면 | 건강 점수 다음에 기록과 참고 기준을 비교한 카드(기준값·단위, 내 평균이나 기록 건수), 복약·수면·식사 요약, 참고문서 이름과 쪽 번호를 차례로 표시 | [근거 상세 화면 코드](docs/evidence-detail-screen.md) |
| 리포트 보관함 연결 | 생성한 리포트의 요약과 화면 데이터를 함께 저장 | [저장 코드](docs/report-archive-storage.md) |

## Android 구현에서 신경 쓴 부분

- **리포트 요청은 검증을 통과한 경우에만 서버로 보냅니다.** 측정값과 평가의 단위가 다르거나, 지침 인용이 대상 기준·안전 기준 순서를 벗어나거나, 선택한 진료지침이 앱에 적재된 원본과 다르면 `GroundedReportRequestFactory`가 필드명과 이유 코드(`UNIT_MISMATCH`, `REFERENCE_INTEGRITY_FAILURE`)를 붙인 예외를 던지고 요청을 만들지 않습니다. 수치는 `BigDecimal`로 정규화해 `144.0`과 `144`가 다른 값처럼 검증되지 않게 했습니다. ([요청 조립 코드](source/app/src/main/java/com/example/data/clinical/report/GroundedReportRequestFactory.kt) · [검증 테스트](source/app/src/test/java/com/example/data/clinical/report/GroundedReportRequestFactoryTrustTest.kt))
- **근거 화면은 점수에서 근거로 내려가는 순서로 층을 나눕니다.** '판단 근거 보기'를 누르면 건강 점수 카드 다음에 기록과 참고 기준을 비교한 카드가 최대 3개 나오고(항목마다 기준값·단위와 '내 평균' 또는 '내 기록 N건'), 복약 이행률·수면·스트레스·식사 기록 요약 카드를 거쳐 마지막 참고자료 카드에서 문서명과 쪽 번호를 밝힙니다. 지침 PDF의 쪽 번호와 문서에 인쇄된 쪽 번호가 다르면 인쇄 쪽 번호를 먼저 쓰고 없을 때만 PDF 쪽 번호로 대신하며, 문서명과 쪽 번호가 길면 말줄임으로 자릅니다. ([FullInsightCard.kt](source/app/src/main/java/com/example/ui/screens/report/FullInsightCard.kt) · [근거 상세 화면 코드](docs/evidence-detail-screen.md))
- **보관함은 화면을 다시 그릴 수 있는 데이터까지 저장합니다.** 생성 결과를 `GroundedReportUiModel` JSON으로 직렬화해 `actionPlan`에 넣고 `type`에는 `GROUNDED_REPORT_V1`을 남깁니다. 보관함 카드는 `type` 접두사로 형식을 가려 읽고 `ignoreUnknownKeys`와 `getOrNull()`을 써서, 필드가 늘어난 뒤에도 저장된 리포트가 열립니다. 읽히는 리포트는 근거 화면으로, 예전 형식으로 저장된 리포트는 요약 카드로 엽니다. 주·월 목록은 저장된 날짜 문자열 대신 생성 시각을 기준으로 묶고 끝 시각을 포함하지 않아, 다음 주 월요일 0시에 만든 리포트가 이번 주 목록에 들어가지 않습니다. ([저장 코드](docs/report-archive-storage.md) · [ReportArchiveScreen.kt](source/app/src/main/java/com/example/ui/screens/report/ReportArchiveScreen.kt) · [경계 테스트](source/app/src/test/java/com/example/ui/screens/report/ReportArchivePresentationTest.kt))

### 트러블슈팅: AI 리포트 호출이 실패해도 기록은 남깁니다

서버가 인증을 거부하거나(401), AI 예산·일일 한도에 걸리거나(402·429), 응답이 늦거나(504·503, 네트워크 시간 초과) 하면 리포트 생성은 오류 상태로 끝납니다. 이때 기록을 지우거나 다시 쓰지 않도록 `BackendReportSession`은 오류 문구와 진행 상태만 남기고 `null`을 돌려줍니다. 실패한 뒤에도 혈당·복약·생활 기록은 그대로 남고 새 기록도 계속 입력할 수 있으며, 이미 저장한 리포트도 유지됩니다. ([BackendReportSession.kt](source/app/src/main/java/com/example/data/ai/BackendReportSession.kt) · [실패 후 데이터 보존 테스트](source/app/src/test/java/com/example/data/ai/BackendReportFailureRetentionTest.kt))

## 성과와 소스

- 삼육대학교 동계 SW융합아이디어톤 **1위**(초기 기획), 한국컴퓨터정보학회 하계학술대회 **우수논문상**(공동저자), 2026 AI·SW 인재페스티벌 **삼육대 대표 현장 시연**(교내 SW산학협력 10개 팀 중 1위로 선발).
- Kotlin · Jetpack Compose · Room · kotlinx.serialization · Retrofit · WorkManager로 만들었고(minSdk 29, targetSdk 36), 화면 확인은 Robolectric·Roborazzi 테스트로 했습니다. ([빌드 설정](source/app/build.gradle.kts))
- [앱·서버 소스](source/README.md) · [숫자 검증 예제](examples/report-number-validation/ValidatorExample.kt). 공개 소스는 운영 설정을 제외한 열람용이며, 수치 대조는 의학적 판단을 대신하지 않습니다.
