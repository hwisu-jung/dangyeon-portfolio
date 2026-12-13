package com.example.data.ai

import kotlinx.serialization.Serializable

enum class ReportDomain { ENDOCRINE, SLEEP_PSYCH, NUTRITION }
enum class FailureReason { NONE, TIMEOUT, PARSE_ERROR, EMPTY_RESULT, CONTENT_FILTERED, REJECTED, INSUFFICIENT_DATA }
enum class HealthLevel { GOOD, WATCH, RISK, INSUFFICIENT_DATA }
enum class ReportTone { PRAISE, ENCOURAGE, WARN }
enum class TrendDirection { UP, DOWN }

@Serializable
enum class ClaimCertainty { CONFIRMED, LIMITED, INSUFFICIENT }

@Serializable
enum class ReportAgentRole { ENDOCRINE, NUTRITION, SLEEP_PSYCH, COORDINATOR }
enum class ReportAgentCallStatus { WAITING, CALLING, SUCCEEDED, SAFE_FALLBACK }

data class ReportAgentCallState(
    val role: ReportAgentRole,
    val callNumber: Int,
    val status: ReportAgentCallStatus = ReportAgentCallStatus.WAITING
)

@Serializable
data class MetricTrend(
    val label: String,
    val value: String,
    val unit: String,
    val direction: TrendDirection?,
    val isGoodWhenUp: Boolean
)

enum class TipTarget { ALARM, GLUCOSE_RECORD, MEAL_RECORD, LIFESTYLE_RECORD }

/**
 * 맞춤 실천 팁에서 Gemini가 선택할 수 있는 앱 내 아이콘 목록이다.
 *
 * 모델이 임의의 파일명이나 외부 이미지를 만들지 못하도록 구조화 응답에서는
 * 아래 키만 허용하고, 화면에서 각 키를 번들 리소스에 연결한다.
 */
@Serializable
enum class TipIconKey {
    RECORD_KEEPING,
    JOURNALING,
    MEDITATION,
    GLUCOSE_CHECK,
    STRETCHING,
    SLEEP_ENVIRONMENT,
    REDUCE_SMARTPHONE,
    BALANCED_MEAL,
    HYDRATION,
    REGULAR_MEDICATION,
    LIGHT_WALK,
    FOOT_CARE
}

@Serializable
data class ImprovementTip(
    val action: String,
    val reason: String,
    val deepLink: TipTarget?,
    val domain: ReportDomain,
    /** 이전에 저장된 리포트에는 값이 없을 수 있으므로 nullable로 유지한다. */
    val iconKey: TipIconKey? = null
)

fun String.toNaturalTipWording(): String = trim()
    .replace(Regex("""\S+\s+작성\s+후\s+혈당\s+반응"""), "식사 후 혈당 반응")
    .replace(Regex("""\S+\s+작성\s+후"""), "식사 내용을 기록한 뒤")
    .replace("작성 후", "기록한 뒤")

/**
 * 새 리포트는 Gemini가 고른 iconKey를 그대로 사용한다.
 * 과거 저장 데이터처럼 iconKey가 없을 때만 문구와 전문가 영역으로 안전하게 보완한다.
 */
fun ImprovementTip.resolvedIconKey(): TipIconKey {
    iconKey?.let { return it }
    // 과거 리포트에는 iconKey가 없으므로 행동 제목을 먼저 본다. 설명에는
    // "수면에 도움", "식사와 함께" 같은 넓은 표현이 자주 들어가 제목의
    // 구체적인 행동(명상, 일기, 스트레칭 등)을 덮어쓰면 안 된다.
    return inferLegacyIconKey(action, domain)
        ?: inferLegacyIconKey(reason, domain)
        ?: defaultTipIconKey(domain)
}

private fun inferLegacyIconKey(text: String, domain: ReportDomain): TipIconKey? = when (domain) {
    ReportDomain.ENDOCRINE -> when {
        text.containsAny("복약", "약 복용", "약 알림", "복용 알림") -> TipIconKey.REGULAR_MEDICATION
        text.containsAny("발 관리", "발 상태", "발바닥", "발 상처", "발을 확인", "발 씻") -> TipIconKey.FOOT_CARE
        text.containsAny("혈당 측정", "혈당 재", "혈당 확인", "측정하기") -> TipIconKey.GLUCOSE_CHECK
        text.containsAny("산책", "걷기", "걸어", "걷") -> TipIconKey.LIGHT_WALK
        text.containsAny("스트레칭", "이완") -> TipIconKey.STRETCHING
        text.contains("기록") -> TipIconKey.RECORD_KEEPING
        else -> null
    }
    ReportDomain.NUTRITION -> when {
        text.containsAny("수분", "물 마시", "물 한", "물 섭취") -> TipIconKey.HYDRATION
        text.containsAny("산책", "걷기", "걸어", "걷") -> TipIconKey.LIGHT_WALK
        text.containsAny("혈당 측정", "혈당 재", "혈당 확인") -> TipIconKey.GLUCOSE_CHECK
        text.containsAny("식사", "식단", "채소", "영양", "섭취") -> TipIconKey.BALANCED_MEAL
        text.contains("기록") -> TipIconKey.RECORD_KEEPING
        else -> null
    }
    ReportDomain.SLEEP_PSYCH -> when {
        text.containsAny("스마트폰", "휴대폰", "화면 사용") -> TipIconKey.REDUCE_SMARTPHONE
        text.containsAny("명상", "호흡") -> TipIconKey.MEDITATION
        text.containsAny("일기", "감정 기록", "마음 기록") -> TipIconKey.JOURNALING
        text.containsAny("스트레칭", "이완") -> TipIconKey.STRETCHING
        text.containsAny("산책", "걷기", "걸어", "걷") -> TipIconKey.LIGHT_WALK
        text.containsAny("수면", "취침", "잠", "침실") -> TipIconKey.SLEEP_ENVIRONMENT
        text.contains("기록") -> TipIconKey.RECORD_KEEPING
        else -> null
    }
}

private fun defaultTipIconKey(domain: ReportDomain): TipIconKey = when (domain) {
    ReportDomain.ENDOCRINE -> TipIconKey.GLUCOSE_CHECK
    ReportDomain.NUTRITION -> TipIconKey.BALANCED_MEAL
    ReportDomain.SLEEP_PSYCH -> TipIconKey.RECORD_KEEPING
}

private fun String.containsAny(vararg keywords: String): Boolean = keywords.any(::contains)

/** 세 전문가가 같은 아이콘을 고른 경우에도 화면에서는 영역에 맞는 서로 다른 아이콘을 사용한다. */
fun List<ImprovementTip>.withDistinctResolvedIcons(): List<ImprovementTip> {
    val used = mutableSetOf<TipIconKey>()
    return map { tip ->
        val candidates = listOf(tip.resolvedIconKey()) + when (tip.domain) {
            ReportDomain.ENDOCRINE -> listOf(
                TipIconKey.REGULAR_MEDICATION,
                TipIconKey.GLUCOSE_CHECK,
                TipIconKey.RECORD_KEEPING,
                TipIconKey.FOOT_CARE,
                TipIconKey.LIGHT_WALK,
                TipIconKey.STRETCHING
            )
            ReportDomain.NUTRITION -> listOf(
                TipIconKey.BALANCED_MEAL,
                TipIconKey.HYDRATION,
                TipIconKey.RECORD_KEEPING,
                TipIconKey.LIGHT_WALK,
                TipIconKey.GLUCOSE_CHECK
            )
            ReportDomain.SLEEP_PSYCH -> listOf(
                TipIconKey.SLEEP_ENVIRONMENT,
                TipIconKey.REDUCE_SMARTPHONE,
                TipIconKey.MEDITATION,
                TipIconKey.JOURNALING,
                TipIconKey.STRETCHING,
                TipIconKey.RECORD_KEEPING
            )
        }
        val selected = candidates.firstOrNull { it !in used } ?: tip.resolvedIconKey()
        used += selected
        tip.copy(iconKey = selected)
    }
}

/**
 * 리포트의 사용자용 실천 팁은 세 전문가별 대표 제안 한 개만 노출한다.
 *
 * 과거에 저장된 리포트에 한 전문가의 팁이 여러 개 포함되어 있어도
 * 현재 화면에서는 내분비, 영양, 심리·수면 순으로 한 개씩만 사용한다.
 */
fun List<ImprovementTip>.onePerSpecialist(): List<ImprovementTip> =
    listOf(
        ReportDomain.ENDOCRINE,
        ReportDomain.NUTRITION,
        ReportDomain.SLEEP_PSYCH
    ).mapNotNull { domain -> firstOrNull { it.domain == domain } }

@Serializable
data class AgentFinding(
    val domain: ReportDomain,
    val level: HealthLevel? = null,
    val priorityItem: String? = null,
    val evidenceLine: String? = null,
    val failed: Boolean = false,
    val failureReason: FailureReason = FailureReason.NONE
)

@Serializable
data class ReportClaim(
    val claimId: String,
    val domain: ReportDomain,
    val statement: String,
    val recordIds: List<String> = emptyList(),
    val evidenceIds: List<String> = emptyList(),
    val certainty: ClaimCertainty = ClaimCertainty.LIMITED,
    val missingData: List<String> = emptyList()
)

@Serializable
data class AgentConflict(
    val topic: String,
    val claimIds: List<String>,
    val resolution: String
)

@Serializable
data class AgentSynthesis(
    val consensusClaimIds: List<String> = emptyList(),
    val conflicts: List<AgentConflict> = emptyList()
)

@Serializable
data class ReportDataQuality(
    val score: Int,
    val sufficient: Boolean,
    val glucoseRecordCount: Int,
    val medicationRecordCount: Int,
    val sleepRecordCount: Int,
    val stressRecordCount: Int,
    val missingItems: List<String> = emptyList(),
    val followUpQuestions: List<String> = emptyList()
)

@Serializable
enum class ReportScoreComponent {
    GLUCOSE,
    MEDICATION,
    SLEEP_STRESS,
    NUTRITION
}

@Serializable
data class ReportScoreContribution(
    val component: ReportScoreComponent,
    val score: Int,
    val weight: Int,
    val recordCount: Int,
    val basis: String
)

/**
 * 건강 점수 산식을 사용자가 확인할 수 있도록 보존한 결정적 계산 결과다.
 * total은 sum(component.score * component.weight) / availableWeightTotal로 계산한다.
 */
@Serializable
data class ReportScoreBreakdown(
    val total: Int,
    val availableWeightTotal: Int,
    val components: List<ReportScoreContribution> = emptyList(),
    val missingComponents: List<ReportScoreComponent> = emptyList(),
    val methodologyVersion: String = "health-score-v1",
    val disclaimer: String = "건강 점수는 입력된 자가관리 기록의 완성도와 목표 범위 충족도를 요약한 참고 지표이며, 의료적 위험도나 진단 점수가 아닙니다."
)

@Serializable
enum class ReportFallbackReason {
    AGENT_RESPONSE_UNAVAILABLE,
    VALIDATION_BLOCKED
}

@Serializable
data class ReportFallbackDisclosure(
    val used: Boolean,
    val reasons: List<ReportFallbackReason> = emptyList(),
    val agentRoles: List<ReportAgentRole> = emptyList(),
    val validationReplacement: Boolean = false,
    val message: String = ""
)

@Serializable
data class ReportPayload(
    val tone: ReportTone,
    val urgentDomain: ReportDomain?,
    val findings: List<AgentFinding>,
    val metric1: MetricTrend?,
    val metric2: MetricTrend?,
    val tips: List<ImprovementTip>,
    val claims: List<ReportClaim> = emptyList(),
    val synthesis: AgentSynthesis = AgentSynthesis(),
    val dataQuality: ReportDataQuality? = null,
    val evidence: List<ReportEvidence> = emptyList(),
    val validation: ReportValidation? = null,
    val scoreBreakdown: ReportScoreBreakdown? = null,
    val fallback: ReportFallbackDisclosure? = null,
    val provider: String = "",
    val interpretation: String = "",
    val coordinatorAdvice: String = "",
    val disclaimer: String = ""
)

@Serializable
enum class ReportEvidenceType {
    TARGET_COMPARISON,
    SAFETY_CHECK
}

@Serializable
data class ReportEvidence(
    val key: String,
    val label: String,
    val referenceValue: String,
    val unit: String,
    val sourceTitle: String,
    val sourcePage: Int,
    val printedPage: Int? = null,
    val sourceUrl: String,
    val sourceId: String? = null,
    val ruleId: String? = null,
    val sourceSection: String? = null,
    val sourceTable: String? = null,
    /** 아래 필드는 팀이 assets JSON에 구조화한 조사 결과를 앱 안에서 설명하기 위한 스냅샷이다. */
    val evidenceType: ReportEvidenceType = ReportEvidenceType.TARGET_COMPARISON,
    val sourceDisplayTitle: String = "",
    val sourcePublisher: String = "",
    val publishedYear: Int? = null,
    val targetPopulation: String = "",
    val measurementContext: String = "",
    val applicationRule: String = "",
    val recordCount: Int = 0,
    val averageValue: String = "",
    val withinTargetCount: Int = 0,
    val aboveTargetCount: Int = 0,
    val belowTargetCount: Int = 0,
    val comparisonSummary: String = "",
    val measurementGuidance: String = "",
    val individualizationNotice: String = "",
    val conditionSourcePage: Int? = null,
    val conditionPrintedPage: Int? = null,
    val conditionSourceSection: String? = null,
    val sourcePublishedValue: String = "",
    val provenanceNote: String = "",
    val evidenceIds: List<String> = emptyList(),
    val assetPath: String = ""
)

/** PDF 뷰어가 해당 근거 페이지를 바로 열 수 있도록 페이지 fragment를 붙인다. */
fun ReportEvidence.pageSpecificSourceUrl(): String {
    if (sourceUrl.isBlank() || sourcePage <= 0) return sourceUrl
    return "${sourceUrl.substringBefore('#')}#page=$sourcePage"
}

@Serializable
enum class ReportValidationStatus {
    PASSED,
    BLOCKED_AND_REPLACED
}

@Serializable
enum class ReportNumberSourceType {
    USER_RECORD,
    APP_CALCULATION,
    REFERENCE_JSON
}

@Serializable
data class ReportNumberMatch(
    val sourceType: ReportNumberSourceType,
    val label: String,
    val detail: String,
    val sourcePage: Int? = null
)

@Serializable
data class ReportNumericVerification(
    val value: String,
    val occurrenceCount: Int,
    val matches: List<ReportNumberMatch>
)

@Serializable
data class ReportValidation(
    val status: ReportValidationStatus,
    val checkedNumericClaims: Int,
    val verifiedNumbers: List<ReportNumericVerification> = emptyList(),
    val blockedNumbers: List<String> = emptyList(),
    val blockedClaimIds: List<String> = emptyList(),
    val blockedRecordIds: List<String> = emptyList(),
    val blockedEvidenceIds: List<String> = emptyList(),
    val message: String
)

data class HealthReport(
    val title: String?,
    val summary: String?,
    val score: Int?,
    val payload: ReportPayload,
    val findings: List<AgentFinding>,
    val generatedAt: Long = System.currentTimeMillis()
)
