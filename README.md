# 당연 | 제2형 당뇨병 자기관리 앱

제2형 당뇨병을 처음 진단받은 성인이 혈당·복약·생활 기록을 한곳에서 관리하고, AI 리포트에서 판단 근거를 함께 확인하는 Android 앱입니다. 삼육대학교 동계 SW융합아이디어톤 1위 기획을 바탕으로 SW산학협력 과제로 개발을 시작했고, 학술대회 발표에서 “AI가 만든 결과를 어떻게 신뢰할 수 있는가”라는 질문을 받은 뒤, 대한당뇨병학회 2025 진료지침을 근거로 참고 기준을 조회하는 RAG와 수치·출처 검증 로직을 넣었습니다.

**팀 약속 · 정휘수(팀장, 공동저자) · 2026**  
[논문 · 한국컴퓨터정보학회 제74차 하계학술대회 논문집 34(2), 2026.07](https://www.dbpia.co.kr/journal/articleDetail?nodeId=NODE12931707) · [프로필로 돌아가기](https://github.com/hwisu-jung)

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
| 판단 근거 상세 화면 | 참고 문서의 페이지, 원문 표기, 앱에 적용한 값을 나누어 표시 | [근거 상세 화면 코드](docs/evidence-detail-screen.md) |
| 리포트 보관함 연결 | 생성한 리포트의 요약과 화면 데이터를 함께 저장 | [저장 코드](docs/report-archive-storage.md) |

## 시연 화면

<img src="docs/images/ai-report-demo.jpg" alt="AI 리포트 결과와 판단 근거 보기 버튼" width="280">

AI 리포트 결과 화면 — 입력한 기록을 함께 검토한 건강 점수, 평균 혈당·복약 이행률 요약, 항목별 조언과 "판단 근거 보기" 버튼.

<img src="docs/images/festival-poster.jpg" alt="2026 AI·SW 인재페스티벌 전시 포스터" width="480">

2026 AI·SW 인재페스티벌 전시 포스터 — 논문에서 다룬 다중 에이전트 분석과 대한당뇨병학회 2025 진료지침 조회(RAG) 흐름, 앱의 리포트·처방전 인식 화면을 한 장에 정리했습니다.

## 성과와 소스

- 삼육대학교 동계 SW융합아이디어톤 **1위**(초기 기획), 한국컴퓨터정보학회 하계학술대회 **우수논문상**(공동저자), 2026 AI·SW 인재페스티벌 **삼육대 대표 현장 시연**(교내 SW산학협력 10개 팀 중 1위로 선발).
- [앱·서버 소스](source/README.md) · [숫자 검증 예제](examples/report-number-validation/ValidatorExample.kt). 공개 소스는 운영 설정을 제외한 열람용이며, 수치 대조는 의학적 판단을 대신하지 않습니다.
