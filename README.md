# 당연 | 제2형 당뇨병 자기관리 앱

제2형 당뇨병 환자의 혈당·복약·생활 기록을 관리하고 AI 리포트의 판단 근거까지 보여주는 Android 앱입니다.

삼육대학교 동계 SW융합아이디어톤 1위 기획에서 시작한 SW산학협력 과제입니다.

학술대회 발표 뒤 대한당뇨병학회 2025 진료지침 조회 RAG와 수치·출처 검증을 넣었습니다.

**팀 약속 · 정휘수(팀장, 공동저자) · 2026** · [논문 · 한국컴퓨터정보학회 제74차 하계학술대회 논문집 34(2), 2026.07](https://www.dbpia.co.kr/journal/articleDetail?nodeId=NODE12931707) · [프로필로 돌아가기](https://github.com/hwisu-jung)

<table><tr><td><img src="docs/images/festival-poster.jpg" width="430"><br>2026 AI·SW 인재페스티벌 전시 포스터 — 다중 에이전트 분석, 지침 조회 RAG, 리포트·처방전 화면</td><td><img src="docs/images/ai-report-demo.jpg" width="260"><br>AI 리포트 결과 화면 — 건강 점수(94점 예시), 혈당·복약 지표, 조언 세 줄</td></tr></table>

## 시스템 아키텍처

![시스템 아키텍처 구조도](docs/images/architecture.png)

공개 소스의 **서버 리포트 생성과 앱에서 다시 보는 흐름**이며 논문의 다중 에이전트 구조와는 구분했습니다.

앱이 먼저 진료지침 참고 항목을 조회해 함께 보내고, 받은 수치·출처는 표시 전에 검증합니다.

**코드 확인:** [기록 집계와 요청](source/app/src/main/java/com/example/data/ai/BackendReportSession.kt) · [Worker 요청 처리](source/backend/src/worker/index.ts) · [서버 응답 검증](source/backend/src/services/report.ts)

## 제 역할과 구현 코드

| 담당 | 작업 | 확인 |
| --- | --- | --- |
| 진료지침 조회(RAG) | 기록 조건에 맞는 참고 항목을 요청에 담고, 문장의 근거를 그 항목으로 제한 | [요청 조립 코드](source/app/src/main/java/com/example/data/clinical/report/GroundedReportRequestFactory.kt) |
| 리포트 응답 검증 | 수치와 출처를 따로 확인하고, 입력에 없는 인용은 일반 안내로 대체 | [검증 코드와 원본 테스트](docs/report-contributions.md) |
| 판단 근거 상세 화면 | '판단 근거 보기'를 누르면 점수 다음에 기준값·내 평균 비교 카드, 생활 요약, 문서명·쪽 번호를 차례로 표시 | [근거 상세 화면 코드](docs/evidence-detail-screen.md) |
| 리포트 보관함 연결 | 요약과 화면 데이터를 함께 저장 | [저장 코드](docs/report-archive-storage.md) |

## Android 구현에서 신경 쓴 부분

- **요청은 검증을 통과해야 서버로 갑니다.** 단위·인용 순서가 어긋나면 `UNIT_MISMATCH`·`REFERENCE_INTEGRITY_FAILURE` 이유 코드로 요청을 만들지 않고, 수치는 `BigDecimal`로 정규화합니다. ([검증 테스트](source/app/src/test/java/com/example/data/clinical/report/GroundedReportRequestFactoryTrustTest.kt))
- **근거 화면은 점수에서 근거로 내려갑니다.** 비교 카드 → 생활 요약 → 참고자료(인쇄 쪽 번호 우선) 순으로 놓고 긴 문서명은 말줄임합니다. ([FullInsightCard.kt](source/app/src/main/java/com/example/ui/screens/report/FullInsightCard.kt))
- **보관함은 화면을 다시 그릴 데이터까지 저장합니다.** `GROUNDED_REPORT_V1`으로 직렬화하고 `ignoreUnknownKeys`로 읽어 필드가 늘어도 열립니다. ([ReportArchiveScreen.kt](source/app/src/main/java/com/example/ui/screens/report/ReportArchiveScreen.kt) · [경계 테스트](source/app/src/test/java/com/example/ui/screens/report/ReportArchivePresentationTest.kt))

### 트러블슈팅: AI 리포트 호출이 실패해도 기록은 남깁니다

- **문제** — 인증 거부(401)·한도(402·429)·지연(504·503)이나 시간 초과면 리포트 생성이 오류로 끝납니다.
- **해결** — `BackendReportSession`은 오류 상태만 남기고 `null`을 돌려줘 기록을 지우지 않습니다.
- **결과** — 기록과 저장한 리포트는 남습니다. ([보존 테스트](source/app/src/test/java/com/example/data/ai/BackendReportFailureRetentionTest.kt))

## 성과와 소스

- 삼육대학교 동계 SW융합아이디어톤 **1위**(초기 기획), 한국컴퓨터정보학회 하계학술대회 **우수논문상**(공동저자), 2026 AI·SW 인재페스티벌 **삼육대 대표 현장 시연**(교내 10개 팀 중 1위).
- Kotlin · Jetpack Compose · Room · kotlinx.serialization · Retrofit · WorkManager(minSdk 29, targetSdk 36), 화면은 Robolectric·Roborazzi로 확인. ([빌드 설정](source/app/build.gradle.kts))
- [앱·서버 소스](source/README.md) · [숫자 검증 예제](examples/report-number-validation/ValidatorExample.kt). 공개 소스는 운영 설정을 뺀 열람용이며, 수치 대조는 의학적 판단을 대신하지 않습니다.
