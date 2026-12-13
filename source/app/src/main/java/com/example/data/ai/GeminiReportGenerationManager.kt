package com.example.data.ai

import android.content.Context
import android.util.Log
import com.example.data.clinical.GlucoseRangeAssessment
import com.example.data.clinical.assessType2GlucoseRange
import com.example.data.clinical.DefaultClinicalGroundingFacade
import com.example.data.clinical.reference.common.ReferenceCatalogLoader
import com.example.data.local.entity.GlucoseRecord
import com.example.data.local.entity.LifestyleRecord
import com.example.data.local.entity.MedicationLog
import com.example.data.local.entity.ReportInsight
import com.example.data.repository.ReportRepository
import java.math.BigDecimal
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Verified multi-agent report pipeline with deterministic key-based RAG for glucose evidence:
 * input -> keyed reference lookup -> evidence injection -> three parallel specialists
 * -> coordinator -> numeric verification -> cited output.
 */
open class GeminiReportSession {
    private val TAG = "GeminiReportManager"
    private val TOTAL_STEPS = 6
    private val COORDINATOR_ADVICE_SUMMARY_MIN_LENGTH = 38
    private val COORDINATOR_ADVICE_SUMMARY_MAX_LENGTH = 47
    val EXPECTED_AGENT_CALLS = 4
    private val DISCLAIMER =
        "이 리포트는 입력한 건강 기록을 바탕으로 제공되는 자가관리 참고 정보이며, 의료진의 진단이나 처방을 대신하지 않습니다. 개인별 혈당 목표와 치료 계획은 담당 의료진과 상의해 결정하세요."

    private val mutex = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val validator: ReportValidator = DeterministicNumberValidator()
    private val claimValidator = DeterministicClaimValidator()

    private val _generationProgress = MutableStateFlow(ReportProgress.IDLE)
    val generationProgress: StateFlow<ReportProgress> = _generationProgress.asStateFlow()
    private val _generationStep = MutableStateFlow(0)
    val generationStep: StateFlow<Int> = _generationStep.asStateFlow()
    private val _currentReport = MutableStateFlow<HealthReport?>(null)
    val currentReport: StateFlow<HealthReport?> = _currentReport.asStateFlow()
    private val _lastError = MutableStateFlow("")
    val lastError: StateFlow<String> = _lastError.asStateFlow()
    private val _agentCalls = MutableStateFlow(initialAgentCalls())
    val agentCalls: StateFlow<List<ReportAgentCallState>> = _agentCalls.asStateFlow()
    val debugAgentLogs = MutableStateFlow("")

    suspend fun generateReport(
        context: Context,
        medicationLogs: List<MedicationLog>,
        glucoseRecords: List<GlucoseRecord>,
        lifestyleRecords: List<LifestyleRecord>,
        reportRepo: ReportRepository,
        days: Int = 7,
        persistInsight: Boolean = true
    ): HealthReport? = withContext(Dispatchers.IO) {
        mutex.withLock {
            try {
                _generationProgress.value = ReportProgress.CLASSIFICATION
                _generationStep.value = 0
                _lastError.value = ""
                _agentCalls.value = initialAgentCalls()
                debugAgentLogs.value = "--- Gemini 다중 에이전트 리포트 시작 ---\n"

                step(1, "입력값 정규화와 건강 점수 계산")
                require(glucoseRecords.isNotEmpty()) { "리포트를 만들려면 혈당 기록이 1건 이상 필요합니다." }
                val referenceCatalog = ReferenceCatalogLoader(context).load()
                val type2Grounding = Type2ClinicalReportGrounding.prepare(
                    records = glucoseRecords,
                    facade = DefaultClinicalGroundingFacade(referenceCatalog),
                    catalog = referenceCatalog
                )
                val metrics = GlucoseMetrics.from(glucoseRecords, type2Grounding)
                val scoreBreakdown = calculateHealthScore(
                    glucoseRecords,
                    medicationLogs,
                    lifestyleRecords,
                    type2Grounding
                )
                val dataQuality = ReportDataQualityEvaluator.evaluate(
                    glucoseRecords, medicationLogs, lifestyleRecords
                )
                debugAgentLogs.value += "  혈당 ${glucoseRecords.size}건, 복약 ${medicationLogs.size}건, 생활 ${lifestyleRecords.size}건, 점수 ${scoreBreakdown.total}\n"
                debugAgentLogs.value += "  데이터 품질 ${dataQuality.score}점, 충분=${dataQuality.sufficient}\n"

                step(2, "제2형 당뇨병 자가혈당 근거 조회")
                check(type2Grounding.supportedRecordCount > 0) {
                    "공복·식전·식후 2시간 중 하나로 저장된 혈당 기록이 필요합니다."
                }
                debugAgentLogs.value +=
                    "  제2형 평가 ${type2Grounding.supportedRecordCount}건, 목표 안 ${type2Grounding.withinTargetCount}건, " +
                    "높음 ${type2Grounding.aboveTargetCount}건, 낮음 ${type2Grounding.belowTargetCount}건\n"

                step(3, "전문가별 근거와 입력값 주입")
                val allowedNumbers = buildAllowedNumbers(
                    days, glucoseRecords, medicationLogs, lifestyleRecords, metrics,
                    type2Grounding, scoreBreakdown.total
                )
                val allowedRecordIds = buildAllowedRecordIds(
                    glucoseRecords, medicationLogs, lifestyleRecords
                )
                val allowedEvidenceIds = type2Grounding.allowedEvidenceIds
                // 같은 기록을 다시 분석하더라도 의미상 동등한 실천 항목만 매번 같은
                // 기본 후보로 고정되지 않도록, 이번 생성의 후보 탐색 시작점을 바꾼다.
                // 이 값은 아이콘을 강제하지 않으며 프롬프트에서 '동등하게 적합할 때'만 사용한다.
                val tipVarietySeed = ((System.currentTimeMillis() / 1_000L) % Int.MAX_VALUE).toInt()
                val expertSummaryFallbacks = buildDataBackedExpertSummaries(
                    days = days,
                    metrics = metrics,
                    lifestyleRecords = lifestyleRecords
                )

                step(4, "전문가 3명 병렬 분석과 코디네이터 종합")
                check(GeminiApiClient.isConfigured()) { GeminiApiClient.configurationMessage() }
                val expertResults = coroutineScope {
                    listOf(
                        async {
                            generateExpert(
                                ReportDomain.ENDOCRINE,
                                ReportAgentRole.ENDOCRINE,
                                1,
                                expertSummaryFallbacks.getValue(ReportDomain.ENDOCRINE),
                                buildEndocrinePrompt(
                                    days, glucoseRecords, medicationLogs, metrics,
                                    type2Grounding, allowedNumbers, dataQuality, tipVarietySeed
                                )
                            )
                        },
                        async {
                            generateExpert(
                                ReportDomain.NUTRITION,
                                ReportAgentRole.NUTRITION,
                                2,
                                expertSummaryFallbacks.getValue(ReportDomain.NUTRITION),
                                buildNutritionPrompt(
                                    days, glucoseRecords, lifestyleRecords, metrics, allowedNumbers, dataQuality,
                                    tipVarietySeed
                                )
                            )
                        },
                        async {
                            generateExpert(
                                ReportDomain.SLEEP_PSYCH,
                                ReportAgentRole.SLEEP_PSYCH,
                                3,
                                expertSummaryFallbacks.getValue(ReportDomain.SLEEP_PSYCH),
                                buildSleepStressPrompt(
                                    days, lifestyleRecords, allowedNumbers, dataQuality, tipVarietySeed
                                )
                            )
                        }
                    ).awaitAll()
                }
                val coordinator = generateCoordinator(
                    days, scoreBreakdown.total, expertResults, allowedNumbers, dataQuality, 4
                )

                step(5, "숫자·사용자 기록 ID·진료지침 근거 ID 대조 검증")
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
                val finalContent = selectReportAgentContent(
                    fullyVerified = fullyVerified,
                    generated = ReportAgentContent(coordinator, expertResults),
                    replacement = ReportAgentContent(
                        safeCoordinator(metrics, expertSummaryFallbacks),
                        safeExperts(expertSummaryFallbacks)
                    )
                )
                if (!fullyVerified) {
                    debugAgentLogs.value += "  차단 숫자: ${numberCheck.blockedNumbers.joinToString()}\n"
                    debugAgentLogs.value += "  차단 주장/기록/근거: ${claimCheck.blockedClaimIds + claimCheck.blockedRecordIds + claimCheck.blockedEvidenceIds}\n"
                }
                val finalCoordinator = finalContent.coordinator
                val finalExperts = finalContent.experts
                val displayedNumberCheck = if (fullyVerified) {
                    numberCheck
                } else {
                    validator.validate(validationDraft(finalCoordinator, finalExperts), allowedNumbers)
                }

                step(6, "코디네이터 결과와 출처 저장")
                val evidence = type2Grounding.evidence
                val validation = ReportValidation(
                    status = finalContent.validationStatus,
                    checkedNumericClaims = displayedNumberCheck.checkedNumbers.size,
                    verifiedNumbers = buildNumericVerificationTrace(
                        checkedNumbers = displayedNumberCheck.checkedNumbers,
                        days = days,
                        records = glucoseRecords,
                        medicationLogs = medicationLogs,
                        lifestyleRecords = lifestyleRecords,
                        metrics = metrics,
                        grounding = type2Grounding,
                        healthScore = scoreBreakdown.total
                    ),
                    blockedNumbers = numberCheck.blockedNumbers,
                    blockedClaimIds = claimCheck.blockedClaimIds,
                    blockedRecordIds = claimCheck.blockedRecordIds,
                    blockedEvidenceIds = claimCheck.blockedEvidenceIds,
                    message = if (fullyVerified) {
                        "리포트의 수치와 근거가 입력 기록 및 공식 참고자료와 일치하는지 확인했습니다."
                    } else {
                        "근거 없는 숫자 또는 출처 연결을 감지해 검증된 안전 문구로 교체했습니다."
                    }
                )
                val fallbackDisclosure = buildFallbackDisclosure(
                    validationReplacement = finalContent.validationReplacement
                )
                val report = assembleFinalReport(
                    finalized = finalContent,
                    context = FinalReportAssemblyContext(
                        score = scoreBreakdown,
                        metric1 = metrics.averageFasting?.let {
                            MetricTrend(glucoseRecords.premealMetricLabel(), it.toString(), "mg/dL", null, false)
                        },
                        metric2 = metrics.averagePostprandial?.let {
                            MetricTrend("평균 식후 2시간", it.toString(), "mg/dL", null, false)
                        },
                        dataQuality = dataQuality,
                        evidence = evidence,
                        validation = validation,
                        fallback = fallbackDisclosure,
                        provider = "Gemini ${GeminiApiClient.model} · 4-agent orchestration",
                        disclaimer = DISCLAIMER
                    )
                )
                val payload = report.payload
                if (persistInsight) {
                    val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault())
                        .format(java.util.Date())
                    reportRepo.insertInsight(
                        ReportInsight(
                            date = today,
                            periodDays = days,
                            type = "Gemini 다중 AI 에이전트 리포트",
                            title = finalCoordinator.title,
                            summary = finalCoordinator.summary,
                            description = finalCoordinator.summary,
                            advice = finalCoordinator.advice,
                            actionPlan = json.encodeToString(ReportPayload.serializer(), payload),
                            score = scoreBreakdown.total,
                            toneString = finalCoordinator.tone.name
                        )
                    )
                }
                _currentReport.value = report
                debugAgentLogs.value += "--- 생성 완료: 6/6 ---\n"
                _generationStep.value = TOTAL_STEPS + 1
                delay(550)
                report
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Multi-agent report generation failed", e)
                _lastError.value = e.message ?: "리포트 생성 중 알 수 없는 오류가 발생했습니다."
                debugAgentLogs.value += "[오류] ${_lastError.value}\n"
                _generationProgress.value = ReportProgress.ERROR
                null
            } finally {
                if (_generationProgress.value != ReportProgress.ERROR) {
                    _generationProgress.value = ReportProgress.IDLE
                }
            }
        }
    }

    private suspend fun generateExpert(
        domain: ReportDomain,
        role: ReportAgentRole,
        callNumber: Int,
        summaryFallback: String,
        prompt: String
    ): ExpertAgentResult =
        runCatching {
            updateAgentCall(role, ReportAgentCallStatus.CALLING)
            debugAgentLogs.update { it + "  [$callNumber/$EXPECTED_AGENT_CALLS] ${domainLabel(domain)} 호출 시작\n" }
            val draft = json.decodeFromString<ExpertAgentDraft>(
                GeminiApiClient.generateStructured(
                    prompt = prompt,
                    schema = expertSchema(domain),
                    systemInstruction = specialistSystemInstruction(role)
                )
            ).let { normalizeExpertDraft(domain, it, summaryFallback) }
            require(draft.summary.isNotBlank() && draft.tips.isNotEmpty())
            updateAgentCall(role, ReportAgentCallStatus.SUCCEEDED)
            debugAgentLogs.update { it + "  [$callNumber/$EXPECTED_AGENT_CALLS] ${domainLabel(domain)} 분석 완료\n" }
            ExpertAgentResult(domain, draft, failed = false)
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "${domain.name} specialist failed; using safe fallback", error)
            updateAgentCall(role, ReportAgentCallStatus.SAFE_FALLBACK)
            debugAgentLogs.update { it + "  [$callNumber/$EXPECTED_AGENT_CALLS] ${domainLabel(domain)} 응답 실패, 안전 문구 사용\n" }
            ExpertAgentResult(
                domain,
                safeExpert(domain).copy(summary = summaryFallback),
                failed = true
            )
        }

    private fun normalizeExpertDraft(
        domain: ReportDomain,
        draft: ExpertAgentDraft,
        summaryFallback: String
    ): ExpertAgentDraft {
        val normalizedSummary = normalizeExpertSummaryWording(domain, draft.summary)
            .replace(Regex("\\s+"), " ")
            .trim()
        val cardSummary = normalizedSummary.takeIf {
            it.length in COORDINATOR_ADVICE_SUMMARY_MIN_LENGTH..COORDINATOR_ADVICE_SUMMARY_MAX_LENGTH
        } ?: summaryFallback

        if (domain != ReportDomain.SLEEP_PSYCH) {
            return draft.copy(summary = cardSummary)
        }

        return draft.copy(
            summary = cardSummary,
            tips = draft.tips.map { tip ->
                val sleepTimeMention = Regex("""\d+(?:\.\d+)?\s*시간|수면\s*시간|평균\s*수면""")
                val naturalAction = tip.action
                    .replace("수면 환경 개선하기", "자기 전 편하게 쉬기")
                    .replace("취침 전 호흡 명상 수행", "자기 전 편하게 쉬기")
                    .replace("호흡 명상 수행", "편하게 쉬어가기")
                    .replace("호흡 명상", "편하게 쉬기")
                val naturalReason = tip.reason
                    .replace("호흡 명상 수행", "편안하게 쉬기")
                    .replace("호흡 명상", "편안하게 쉬기")

                tip.copy(
                    action = if (sleepTimeMention.containsMatchIn(naturalAction)) {
                        "자기 전 편하게 쉬기"
                    } else {
                        naturalAction
                    },
                    reason = if (sleepTimeMention.containsMatchIn(naturalReason)) {
                        "자기 전에는 하던 일을 잠시 멈추고 편안하게 쉬어보세요."
                    } else {
                        naturalReason
                    }
                )
            }
        )
    }

    private fun normalizeExpertSummaryWording(
        domain: ReportDomain,
        summary: String
    ): String {
        var normalized = summary.replace(Regex("전체\\s*평균"), "평균")
        if (domain == ReportDomain.SLEEP_PSYCH) {
            normalized = normalized
                .replace(
                    Regex("스트레스\\s*지수\\s*\\d+(?:\\.\\d+)?(?:과|와)\\s*\\d+(?:\\.\\d+)?로"),
                    "스트레스 지수가"
                )
                .replace(
                    Regex("스트레스 지수가 안정적이며\\s*기분도 좋습니다\\.?"),
                    "스트레스 지수가 안정적입니다."
                )
                .replace("기분도 좋습니다", "기분 기록을 함께 확인했습니다")
        }
        return normalized
    }

    private suspend fun generateCoordinator(
        days: Int,
        healthScore: Int,
        expertResults: List<ExpertAgentResult>,
        allowedNumbers: Set<String>,
        dataQuality: ReportDataQuality,
        callNumber: Int
    ): CoordinatorDraft {
        val prompt = buildString {
            appendLine("당신은 당뇨 자가관리 리포트의 코디네이터 AI입니다.")
            appendLine("세 전문가의 공통점은 consensusClaimIds에, 서로 다른 해석은 conflicts에 숨기지 말고 기록하세요.")
            appendLine("진단, 처방, 약물 변경을 지시하지 마세요. 입력에 없는 사실이나 숫자를 만들지 마세요.")
            appendLine("전문가가 제시한 claimId만 참조하고 새로운 claimId를 만들지 마세요.")
            appendLine("건강 점수는 앱이 계산한 ${healthScore}점이며 변경하거나 다른 점수를 만들지 마세요.")
            appendLine("데이터 품질은 ${dataQuality.score}점이며 충분=${dataQuality.sufficient}입니다. 부족한 기록을 확정적으로 해석하지 마세요.")
            appendLine("제목은 한 문장으로 작성하세요. summary는 상단 카드에 모두 표시되도록 공백 포함 48자 이내의 한 문장으로 작성하세요.")
            appendLine("advice에는 아래 세 전문가의 summary를 내분비, 영양, 수면·심리 순서로 각각 한 줄씩 그대로 넣으세요.")
            appendLine("advice는 정확히 세 문장이어야 하며 tips의 action이나 reason은 넣지 마세요.")
            appendLine("[기간] 최근 ${days}일")
            expertResults.forEach { result ->
                appendLine("[${domainLabel(result.domain)} 요약] ${result.draft.summary}")
                result.draft.tips.forEach { tip ->
                    appendLine("[${domainLabel(result.domain)} 제안] ${tip.action} — ${tip.reason}")
                }
                result.draft.claims.forEach { claim ->
                    appendLine(
                        "[주장 ${claim.claimId}] ${claim.statement} | 확실성=${claim.certainty} | " +
                            "기록=${claim.recordIds.joinToString()} | 근거=${claim.evidenceIds.joinToString()}"
                    )
                }
            }
            appendLine("[허용 숫자] ${allowedNumbers.sorted().joinToString(", ")}")
        }
        return runCatching {
            updateAgentCall(ReportAgentRole.COORDINATOR, ReportAgentCallStatus.CALLING)
            debugAgentLogs.update { it + "  [$callNumber/$EXPECTED_AGENT_CALLS] 통합 코디네이터 AI 호출 시작\n" }
            json.decodeFromString<CoordinatorDraft>(
                GeminiApiClient.generateStructured(
                    prompt = prompt,
                    schema = coordinatorSchema(),
                    systemInstruction = coordinatorSystemInstruction()
                )
            ).also {
                updateAgentCall(ReportAgentRole.COORDINATOR, ReportAgentCallStatus.SUCCEEDED)
                debugAgentLogs.update { logs -> logs + "  [$callNumber/$EXPECTED_AGENT_CALLS] 통합 코디네이터 종합 완료\n" }
            }
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            Log.w(TAG, "Coordinator failed; using safe fallback", error)
            updateAgentCall(ReportAgentRole.COORDINATOR, ReportAgentCallStatus.SAFE_FALLBACK)
            debugAgentLogs.update { it + "  [$callNumber/$EXPECTED_AGENT_CALLS] 통합 코디네이터 응답 실패, 안전 문구 사용\n" }
            CoordinatorDraft(
                title = "기록을 바탕으로 관리 우선순위를 확인했어요",
                summary = expertResults.joinToString(" ") { it.draft.summary },
                advice = expertResults.joinToString("\n") { it.draft.summary },
                tone = ReportTone.ENCOURAGE,
                consensusClaimIds = emptyList(),
                conflicts = emptyList()
            )
        }.let { coordinator ->
            coordinator.copy(
                advice = normalizeCoordinatorAdvice(expertResults)
            )
        }
    }

    private fun normalizeCoordinatorAdvice(
        expertResults: List<ExpertAgentResult>
    ): String {
        return ReportDomain.entries
            .map { domain ->
                expertResults
                    .firstOrNull { result -> result.domain == domain }
                    ?.draft
                    ?.summary
                    ?.takeIf(String::isNotBlank)
                    ?: safeExpert(domain).summary
            }
            .map { sentence ->
                val normalized = sentence
                    .replace(Regex("\\s+"), " ")
                    .trim()
                    .trimStart('-', '✓', '✔', '•')
                if (normalized.last() in ".!?") normalized else "$normalized."
            }
            .take(3)
            .joinToString("\n")
    }

    private fun validationDraft(
        coordinator: CoordinatorDraft,
        experts: List<ExpertAgentResult>
    ) = GeminiReportDraft(
        title = coordinator.title,
        summary = coordinator.summary,
        interpretation = buildString {
            appendLine(coordinator.advice)
            experts.forEach { result ->
                appendLine(result.draft.summary)
                result.draft.tips.forEach {
                    appendLine(it.action)
                    appendLine(it.reason)
                }
                result.draft.claims.forEach { claim ->
                    appendLine(claim.statement)
                    claim.missingData.forEach(::appendLine)
                }
            }
            coordinator.conflicts.forEach { appendLine(it.resolution) }
        },
        actionItems = experts.flatMap { result -> result.draft.tips.map { it.action } },
        tone = coordinator.tone
    )

    private fun buildEndocrinePrompt(
        days: Int,
        records: List<GlucoseRecord>,
        medicationLogs: List<MedicationLog>,
        metrics: GlucoseMetrics,
        grounding: Type2GroundingBundle,
        allowedNumbers: Set<String>,
        dataQuality: ReportDataQuality,
        tipVarietySeed: Int
    ) = buildString {
        appendLine("[고정 페르소나] 당신은 당뇨 자가관리 기록을 해석하는 내분비내과 관점의 전문 분석 AI입니다.")
        appendLine("혈당 패턴과 복약 이행의 연관 가능성만 관찰하고 인과관계를 단정하지 마세요.")
        appendLine("약 이름·용량 변경, 진단, 처방을 만들지 마세요. 입력과 근거에 없는 숫자를 쓰지 마세요.")
        appendLine("한 문장 요약은 공백 포함 ${COORDINATOR_ADVICE_SUMMARY_MIN_LENGTH}~${COORDINATOR_ADVICE_SUMMARY_MAX_LENGTH}자의 완결된 문장으로 작성하고, [계산값]이나 [복약 기록]에 있는 실제 핵심 수치를 최소 1개 포함하세요. 수치와 평가 뒤에 사용자가 확인할 행동을 짧게 덧붙이세요. '전체평균 혈당'이 아니라 '평균 혈당'이라고 쓰고, 혈당 수치를 언급할 때는 [평균 평가]의 상태도 같은 문장에 포함하세요. 안전한 실천 팁은 정확히 한 개, 검증 가능한 주장은 한두 개 작성하세요.")
        appendLine(tipIconPrompt(ReportDomain.ENDOCRINE, tipVarietySeed))
        appendLine("각 주장은 제공된 기록 ID와 근거 ID만 연결하세요. 자료가 부족한 주장은 recordIds를 비우고 missingData에 필요한 자료를 쓰세요.")
        appendLine("claimId는 endocrine-1, endocrine-2 중 필요한 것만 사용하세요.")
        appendLine("[기간] 최근 ${days}일")
        appendLine("[데이터 품질] ${dataQuality.score}점, 부족=${dataQuality.missingItems.joinToString()}")
        appendLine("[혈당] ${records.mapIndexed { index, record -> "${glucoseRecordId(record, index)}: ${record.measurementType}=${record.glucoseValue} mg/dL, 복약표시=${record.medicationTakenRelated}" }.joinToString(" / ")}")
        appendLine("[계산값] 전체평균=${metrics.averageAll}, 공복평균=${metrics.averageFasting ?: "없음"}, 식후평균=${metrics.averagePostprandial ?: "없음"}, 목표밖=${metrics.outOfTargetCount}")
        appendLine("[평균 평가] 공복=${glucoseAverageAssessment(metrics.averageFasting, "공복")}, 식후=${glucoseAverageAssessment(metrics.averagePostprandial, "식후 2시간")}")
        appendLine("[복약 기록] ${medicationLogs.mapIndexed { index, log -> "${medicationRecordId(log, index)}: 예정=${log.scheduledDate} ${log.scheduledTime}, 복용=${log.taken}" }.joinToString(" / ")}")
        appendLine("[검증된 제2형 자가혈당 근거]")
        appendLine(grounding.promptContext)
        appendLine("[허용 숫자] ${allowedNumbers.sorted().joinToString(", ")}")
    }

    private fun buildNutritionPrompt(
        days: Int,
        glucoseRecords: List<GlucoseRecord>,
        lifestyleRecords: List<LifestyleRecord>,
        metrics: GlucoseMetrics,
        allowedNumbers: Set<String>,
        dataQuality: ReportDataQuality,
        tipVarietySeed: Int
    ) = buildString {
        appendLine("[고정 페르소나] 당신은 당뇨 자가관리 기록을 식사 관점에서 해석하는 임상영양 전문 분석 AI입니다.")
        appendLine("기록된 식사와 식후 혈당의 함께 나타난 패턴만 요약하고 인과관계를 단정하지 마세요.")
        appendLine("식단을 처방하거나 입력에 없는 음식·영양소·숫자를 만들지 마세요.")
        appendLine("기록이 부족하면 부족하다고 밝히고, 한 문장 요약은 공백 포함 ${COORDINATOR_ADVICE_SUMMARY_MIN_LENGTH}~${COORDINATOR_ADVICE_SUMMARY_MAX_LENGTH}자로 작성하세요. 기록이 있으면 [계산값]의 실제 핵심 수치를 최소 1개 포함하고, 혈당 수치와 [평균 평가] 뒤에 식사 기록을 확인할 행동을 짧게 덧붙이세요. '전체평균 혈당' 표현은 사용하지 마세요. 안전한 실천 팁은 정확히 한 개, 검증 가능한 주장은 한두 개 작성하세요.")
        appendLine(tipIconPrompt(ReportDomain.NUTRITION, tipVarietySeed))
        appendLine("각 주장은 제공된 기록 ID만 연결하세요. 자료가 부족한 주장은 recordIds를 비우고 missingData에 필요한 자료를 쓰세요.")
        appendLine("claimId는 nutrition-1, nutrition-2 중 필요한 것만 사용하고 evidenceIds는 빈 배열로 두세요.")
        appendLine("[기간] 최근 ${days}일")
        appendLine("[데이터 품질] ${dataQuality.score}점, 부족=${dataQuality.missingItems.joinToString()}")
        appendLine("[혈당과 식사 메모] ${glucoseRecords.mapIndexed { index, record -> "${glucoseRecordId(record, index)}: ${record.measurementType}=${record.glucoseValue} mg/dL, ${record.mealType}, ${record.mealMemo.take(120)}" }.joinToString(" / ")}")
        appendLine("[생활 식사 기록] ${lifestyleRecords.mapIndexed { index, record -> "${lifestyleRecordId(record, index)}: ${record.date}, ${record.mealContent.take(120)} ${record.nutritionInfo.take(120)}" }.joinToString(" / ")}")
        appendLine("[계산값] 전체평균=${metrics.averageAll}, 식후평균=${metrics.averagePostprandial ?: "없음"}")
        appendLine("[평균 평가] 식후=${glucoseAverageAssessment(metrics.averagePostprandial, "식후 2시간")}")
        appendLine("[허용 숫자] ${allowedNumbers.sorted().joinToString(", ")}")
    }

    private fun buildSleepStressPrompt(
        days: Int,
        lifestyleRecords: List<LifestyleRecord>,
        allowedNumbers: Set<String>,
        dataQuality: ReportDataQuality,
        tipVarietySeed: Int
    ) = buildString {
        appendLine("[고정 페르소나] 당신은 당뇨 자가관리 기록을 심리·수면 관점에서 해석하는 생활 리듬 전문 분석 AI입니다.")
        appendLine("수면, 스트레스, 기분, 피로 기록과 혈당 관리에 참고할 생활 패턴만 관찰하세요.")
        appendLine("정신건강 진단이나 치료를 지시하지 말고 입력에 없는 숫자를 만들지 마세요.")
        appendLine("기록이 부족하면 부족하다고 밝히고, 한 문장 요약은 공백 포함 ${COORDINATOR_ADVICE_SUMMARY_MIN_LENGTH}~${COORDINATOR_ADVICE_SUMMARY_MAX_LENGTH}자로 작성하세요. 스트레스 점수를 나열하지 말고 상태와 함께 확인할 생활 기록을 자연스럽게 덧붙이세요. '기분도 좋습니다'라는 표현은 사용하지 마세요. 안전한 실천 팁은 정확히 한 개, 검증 가능한 주장은 한두 개 작성하세요.")
        appendLine(tipIconPrompt(ReportDomain.SLEEP_PSYCH, tipVarietySeed))
        appendLine("tip.action과 tip.reason에는 평균 수면시간, 개별 수면시간, '몇 시간' 같은 수면 길이를 언급하지 마세요.")
        appendLine("조명 조절이나 호흡 명상을 정답처럼 반복해서 제안하지 말고, 실제 사람이 일상에서 건네는 짧고 자연스러운 대처법으로 작성하세요.")
        appendLine("'개선하기', '수행', '병행', '지속해 보세요' 같은 보고서식 표현은 피하세요. 예를 들면 제목은 '자기 전 편하게 쉬기', 설명은 '자기 전에는 하던 일을 잠시 멈추고 편안하게 쉬어보세요'처럼 작성하세요.")
        appendLine("각 주장은 제공된 기록 ID만 연결하세요. 자료가 부족한 주장은 recordIds를 비우고 missingData에 필요한 자료를 쓰세요.")
        appendLine("claimId는 sleep-psych-1, sleep-psych-2 중 필요한 것만 사용하고 evidenceIds는 빈 배열로 두세요.")
        appendLine("[기간] 최근 ${days}일")
        appendLine("[데이터 품질] ${dataQuality.score}점, 부족=${dataQuality.missingItems.joinToString()}")
        appendLine("[수면·스트레스 기록] ${lifestyleRecords.mapIndexed { index, record -> "${lifestyleRecordId(record, index)}: ${record.date}, 수면=${record.sleepHours ?: "없음"}, 스트레스=${record.stressLevel ?: "없음"}, 기분=${record.moodLevel ?: "없음"}, 피로=${record.fatigueLevel ?: "없음"}, ${record.bodyConditionMemo.take(100)}" }.joinToString(" / ")}")
        appendLine("[허용 숫자] ${allowedNumbers.sorted().joinToString(", ")}")
    }

    private fun expertSchema(domain: ReportDomain) = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            put("summary", buildJsonObject { put("type", "string") })
            put("tips", buildJsonObject {
                put("type", "array")
                put("minItems", 1)
                put("maxItems", 1)
                put("items", buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        put("action", buildJsonObject { put("type", "string") })
                        put("reason", buildJsonObject { put("type", "string") })
                        put("iconKey", buildJsonObject {
                            put("type", "string")
                            put("enum", buildJsonArray {
                                allowedTipIconKeys(domain).forEach { add(JsonPrimitive(it.name)) }
                            })
                        })
                    })
                    put("required", buildJsonArray {
                        listOf("action", "reason", "iconKey").forEach { add(JsonPrimitive(it)) }
                    })
                    put("additionalProperties", false)
                })
            })
            put("claims", buildJsonObject {
                put("type", "array")
                put("minItems", 1)
                put("maxItems", 2)
                put("items", buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        put("claimId", buildJsonObject {
                            put("type", "string")
                            put("enum", buildJsonArray {
                                val prefix = when (domain) {
                                    ReportDomain.ENDOCRINE -> "endocrine"
                                    ReportDomain.NUTRITION -> "nutrition"
                                    ReportDomain.SLEEP_PSYCH -> "sleep-psych"
                                }
                                add(JsonPrimitive("$prefix-1"))
                                add(JsonPrimitive("$prefix-2"))
                            })
                        })
                        put("statement", buildJsonObject { put("type", "string") })
                        put("recordIds", stringArraySchema())
                        put("evidenceIds", stringArraySchema())
                        put("certainty", buildJsonObject {
                            put("type", "string")
                            put("enum", buildJsonArray {
                                ClaimCertainty.entries.forEach { add(JsonPrimitive(it.name)) }
                            })
                        })
                        put("missingData", stringArraySchema())
                    })
                    put("required", buildJsonArray {
                        listOf(
                            "claimId", "statement", "recordIds", "evidenceIds", "certainty", "missingData"
                        ).forEach { add(JsonPrimitive(it)) }
                    })
                    put("additionalProperties", false)
                })
            })
        })
        put("required", buildJsonArray {
            listOf("summary", "tips", "claims").forEach { add(JsonPrimitive(it)) }
        })
        put("additionalProperties", false)
    }

    private fun coordinatorSchema() = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            put("title", buildJsonObject { put("type", "string") })
            put("summary", buildJsonObject { put("type", "string") })
            put("advice", buildJsonObject { put("type", "string") })
            put("tone", buildJsonObject {
                put("type", "string")
                put("enum", buildJsonArray { ReportTone.entries.forEach { add(JsonPrimitive(it.name)) } })
            })
            put("consensusClaimIds", stringArraySchema())
            put("conflicts", buildJsonObject {
                put("type", "array")
                put("items", buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        put("topic", buildJsonObject { put("type", "string") })
                        put("claimIds", stringArraySchema())
                        put("resolution", buildJsonObject { put("type", "string") })
                    })
                    put("required", buildJsonArray {
                        listOf("topic", "claimIds", "resolution").forEach { add(JsonPrimitive(it)) }
                    })
                    put("additionalProperties", false)
                })
            })
        })
        put("required", buildJsonArray {
            listOf("title", "summary", "advice", "tone", "consensusClaimIds", "conflicts")
                .forEach { add(JsonPrimitive(it)) }
        })
        put("additionalProperties", false)
    }

    private fun stringArraySchema() = buildJsonObject {
        put("type", "array")
        put("items", buildJsonObject { put("type", "string") })
    }

    /** 구조화 응답에서는 12개 번들 아이콘을 모두 허용한다. */
    private fun allowedTipIconKeys(@Suppress("UNUSED_PARAMETER") domain: ReportDomain): List<TipIconKey> =
        TipIconKey.entries

    /** 전문가 영역에서 특히 자연스러운 후보. 순서는 매 생성마다 회전하지만 적합도보다 우선하지 않는다. */
    private fun preferredTipIconKeys(domain: ReportDomain): List<TipIconKey> = when (domain) {
        ReportDomain.ENDOCRINE -> listOf(
            TipIconKey.RECORD_KEEPING,
            TipIconKey.GLUCOSE_CHECK,
            TipIconKey.STRETCHING,
            TipIconKey.REGULAR_MEDICATION,
            TipIconKey.LIGHT_WALK,
            TipIconKey.FOOT_CARE
        )
        ReportDomain.NUTRITION -> listOf(
            TipIconKey.RECORD_KEEPING,
            TipIconKey.GLUCOSE_CHECK,
            TipIconKey.BALANCED_MEAL,
            TipIconKey.HYDRATION,
            TipIconKey.LIGHT_WALK
        )
        ReportDomain.SLEEP_PSYCH -> listOf(
            TipIconKey.RECORD_KEEPING,
            TipIconKey.JOURNALING,
            TipIconKey.MEDITATION,
            TipIconKey.STRETCHING,
            TipIconKey.SLEEP_ENVIRONMENT,
            TipIconKey.REDUCE_SMARTPHONE,
            TipIconKey.LIGHT_WALK
        )
    }

    private fun tipIconPrompt(domain: ReportDomain, varietySeed: Int): String {
        val descriptions = mapOf(
            TipIconKey.RECORD_KEEPING to "꾸준한 건강 기록",
            TipIconKey.JOURNALING to "감정·생활 일기",
            TipIconKey.MEDITATION to "명상·호흡",
            TipIconKey.GLUCOSE_CHECK to "혈당 측정",
            TipIconKey.STRETCHING to "스트레칭·이완",
            TipIconKey.SLEEP_ENVIRONMENT to "수면 환경 개선",
            TipIconKey.REDUCE_SMARTPHONE to "스마트폰 사용 줄이기",
            TipIconKey.BALANCED_MEAL to "균형 잡힌 식사",
            TipIconKey.HYDRATION to "충분한 수분 섭취",
            TipIconKey.REGULAR_MEDICATION to "규칙적인 복약",
            TipIconKey.LIGHT_WALK to "가벼운 산책",
            TipIconKey.FOOT_CARE to "발 관리"
        )
        val choices = allowedTipIconKeys(domain).joinToString(", ") { key ->
            "${key.name}=${descriptions.getValue(key)}"
        }
        val preferred = preferredTipIconKeys(domain)
        val startIndex = Math.floorMod(varietySeed + domain.ordinal, preferred.size)
        val rotatedPreferred = preferred.drop(startIndex) + preferred.take(startIndex)
        val preferredChoices = rotatedPreferred.joinToString(", ") { key ->
            "${key.name}=${descriptions.getValue(key)}"
        }
        return buildString {
            append("실천 팁은 사용자의 실제 기록에서 확인되는 개선점에 맞춰 새로 작성하세요. ")
            append("'꾸준히 기록하기', '골고루 먹기', '충분히 자기', '약 잘 먹기'처럼 누구에게나 해당하는 말만 단독으로 제안하지 마세요. ")
            append("tip.reason 한 문장에는 기록에서 확인된 맥락, 사용자가 바로 실행할 구체적인 방법, 이후 함께 확인할 기록을 자연스럽게 연결하세요. ")
            append("음식명 뒤에 '작성 후'처럼 입력폼 번역투로 쓰지 말고 '식사 후 혈당 반응을 확인하세요'나 '식사 내용을 기록한 뒤 함께 비교하세요'처럼 자연스럽게 쓰세요. ")
            append("개인의 기록으로 뒷받침되지 않는 원인·효과는 단정하지 말고, 기록이 부족하면 어떤 항목을 함께 남겨야 다음 변화를 비교할 수 있는지 구체적으로 안내하세요. ")
            append("iconKey는 행동과 가장 잘 맞는 것을 12개 허용 목록에서 정확히 하나 선택하세요: $choices. ")
            append("이 영역에서 자연스러운 후보 순서는 $preferredChoices 입니다. 의미상 동등하게 적합한 행동이 여러 개일 때만 앞쪽 후보를 우선하고, 다양성을 위해 관련 없는 행동이나 아이콘을 고르지 마세요. ")
            append("tip.action은 공백 포함 7~15자의 구체적인 명사형 제목으로 쓰고 마침표를 붙이지 마세요. ")
            append("tip.reason은 공백 포함 28~42자의 실용적인 한 문장으로 쓰세요. 화면에 들어가야 하므로 42자를 넘기지 마세요. ")
            append("입력 기록과 제공된 근거에 없는 숫자·시간·횟수는 새로 만들지 마세요.")
        }
    }

    private fun calculateHealthScore(
        glucoseRecords: List<GlucoseRecord>,
        medicationLogs: List<MedicationLog>,
        lifestyleRecords: List<LifestyleRecord>,
        grounding: Type2GroundingBundle
    ): HealthScoreComputation {
        val nutritionRecords = lifestyleRecords.count { it.mealContent.isNotBlank() || it.nutritionInfo.isNotBlank() } +
            glucoseRecords.count { it.mealMemo.isNotBlank() || it.mealType.isNotBlank() }
        return ReportScoreCalculator.calculate(
            ReportScoreInputs(
                glucoseRecordCount = grounding.supportedRecordCount,
                withinTargetCount = grounding.withinTargetCount,
                hypoglycemiaCount = grounding.hypoglycemiaCount,
                medicationRecordCount = medicationLogs.size,
                medicationTakenCount = medicationLogs.count { it.taken },
                sleepHours = lifestyleRecords.mapNotNull { it.sleepHours },
                stressLevels = lifestyleRecords.mapNotNull { it.stressLevel },
                nutritionRecordCount = nutritionRecords
            )
        )
    }

    private fun buildFallbackDisclosure(validationReplacement: Boolean): ReportFallbackDisclosure {
        val fallbackRoles = _agentCalls.value
            .filter { it.status == ReportAgentCallStatus.SAFE_FALLBACK }
            .map { it.role }
            .distinct()
        val reasons = buildList {
            if (fallbackRoles.isNotEmpty()) add(ReportFallbackReason.AGENT_RESPONSE_UNAVAILABLE)
            if (validationReplacement) add(ReportFallbackReason.VALIDATION_BLOCKED)
        }
        val message = when {
            fallbackRoles.isNotEmpty() && validationReplacement ->
                "일부 AI 응답을 받지 못했고 최종 검증에서도 차단되어 검증된 안전 문구를 사용했습니다."
            validationReplacement ->
                "최종 검증에서 근거 없는 숫자 또는 출처 연결을 감지해 검증된 안전 문구를 사용했습니다."
            fallbackRoles.isNotEmpty() ->
                "일부 AI 응답을 받지 못해 해당 영역에 검증된 안전 문구를 사용했습니다."
            else -> "AI 분석과 최종 검증이 정상적으로 완료되었습니다."
        }
        return ReportFallbackDisclosure(
            used = reasons.isNotEmpty(),
            reasons = reasons,
            agentRoles = fallbackRoles,
            validationReplacement = validationReplacement,
            message = message
        )
    }

    private fun buildAllowedNumbers(
        days: Int,
        records: List<GlucoseRecord>,
        medicationLogs: List<MedicationLog>,
        lifestyleRecords: List<LifestyleRecord>,
        metrics: GlucoseMetrics,
        grounding: Type2GroundingBundle,
        healthScore: Int
    ): Set<String> = buildSet {
        listOf(days, records.size, medicationLogs.size, medicationLogs.count { it.taken }, lifestyleRecords.size, healthScore, 2)
            .forEach { add(it.toString()) }
        records.forEach { add(it.glucoseValue.toString()) }
        lifestyleRecords.forEach { record ->
            listOfNotNull(record.exerciseMinutes, record.sleepHours, record.waterCups, record.stressLevel, record.moodLevel, record.fatigueLevel)
                .forEach { add(it.toString()) }
        }
        listOfNotNull(metrics.averageAll, metrics.averageFasting, metrics.averagePostprandial, metrics.minimum, metrics.maximum, metrics.below70Count, metrics.outOfTargetCount)
            .forEach { add(it.toString()) }
        addAll(grounding.allowedNumbers)
    }

    private fun buildNumericVerificationTrace(
        checkedNumbers: List<String>,
        days: Int,
        records: List<GlucoseRecord>,
        medicationLogs: List<MedicationLog>,
        lifestyleRecords: List<LifestyleRecord>,
        metrics: GlucoseMetrics,
        grounding: Type2GroundingBundle,
        healthScore: Int
    ): List<ReportNumericVerification> {
        val sourceIndex = linkedMapOf<String, MutableList<ReportNumberMatch>>()

        fun add(rawValue: Any?, match: ReportNumberMatch) {
            rawValue ?: return
            sourceIndex.getOrPut(normalizeNumber(rawValue.toString())) { mutableListOf() }
                .add(match)
        }

        records.forEach { record ->
            add(
                record.glucoseValue,
                ReportNumberMatch(
                    sourceType = ReportNumberSourceType.USER_RECORD,
                    label = "${record.measurementType.ifBlank { "혈당" }} 기록",
                    detail = "${record.date} ${record.time}에 입력한 ${record.glucoseValue} mg/dL"
                )
            )
        }
        lifestyleRecords.forEach { record ->
            add(record.exerciseMinutes, lifestyleMatch(record.date, "운동 시간", "분"))
            add(record.sleepHours, lifestyleMatch(record.date, "수면 시간", "시간"))
            add(record.waterCups, lifestyleMatch(record.date, "물 섭취"))
            add(record.stressLevel, lifestyleMatch(record.date, "스트레스"))
            add(record.moodLevel, lifestyleMatch(record.date, "기분"))
            add(record.fatigueLevel, lifestyleMatch(record.date, "피로", "/5"))
        }

        fun calculation(value: Any?, label: String, detail: String) = add(
            value,
            ReportNumberMatch(ReportNumberSourceType.APP_CALCULATION, label, detail)
        )
        calculation(days, "분석 기간", "선택한 최근 ${days}일")
        calculation(records.size, "혈당 기록 수", "분석에 사용한 혈당 기록 ${records.size}건")
        calculation(medicationLogs.size, "복약 기록 수", "분석에 사용한 복약 기록 ${medicationLogs.size}건")
        calculation(medicationLogs.count { it.taken }, "복약 완료 수", "복약 완료 기록 ${medicationLogs.count { it.taken }}건")
        calculation(healthScore, "건강 점수", "앱의 점수 산식으로 계산한 ${healthScore}점")
        calculation(2, "측정 조건", "식사 시작 후 2시간 혈당")
        calculation(metrics.averageAll, "전체 혈당 평균", "입력 혈당으로 계산한 ${metrics.averageAll} mg/dL")
        calculation(metrics.averageFasting, "공복·식전 혈당 평균", "입력 혈당으로 계산한 ${metrics.averageFasting ?: "-"} mg/dL")
        calculation(metrics.averagePostprandial, "식후 2시간 혈당 평균", "입력 혈당으로 계산한 ${metrics.averagePostprandial ?: "-"} mg/dL")
        calculation(metrics.minimum, "최저 혈당", "입력 혈당 중 최저 ${metrics.minimum} mg/dL")
        calculation(metrics.maximum, "최고 혈당", "입력 혈당 중 최고 ${metrics.maximum} mg/dL")
        calculation(metrics.below70Count, "저혈당 기록 수", "저혈당 기준에 해당한 ${metrics.below70Count}건")
        calculation(metrics.outOfTargetCount, "목표 밖 기록 수", "JSON 목표 기준 적용 결과 ${metrics.outOfTargetCount}건")

        grounding.evidence.forEach { evidence ->
            Regex("\\d+(?:\\.\\d+)?").findAll(evidence.referenceValue).forEach { found ->
                add(
                    found.value,
                    ReportNumberMatch(
                        sourceType = ReportNumberSourceType.REFERENCE_JSON,
                        label = evidence.label,
                        detail = "앱에 저장된 진료지침 참고치 ${evidence.referenceValue} ${evidence.unit}",
                        sourcePage = evidence.sourcePage
                    )
                )
            }
        }
        grounding.allowedNumbers.forEach { value ->
            if (sourceIndex[normalizeNumber(value)].isNullOrEmpty()) {
                calculation(value, "진료지침 적용 결과", "JSON 기준을 기록에 적용해 계산한 값")
            }
        }

        return checkedNumbers
            .groupingBy(::normalizeNumber)
            .eachCount()
            .map { (value, occurrenceCount) ->
                ReportNumericVerification(
                    value = value,
                    occurrenceCount = occurrenceCount,
                    matches = sourceIndex[value].orEmpty().distinct()
                )
            }
            .filter { it.matches.isNotEmpty() }
            .sortedBy { it.verificationDisplayOrder() }
    }

    private fun lifestyleMatch(date: String, label: String, unit: String? = null) =
        ReportNumberMatch(
            sourceType = ReportNumberSourceType.USER_RECORD,
            label = label,
            detail = if (unit == null) "$date 생활 기록" else "$date 생활 기록 · 입력 단위 $unit"
        )

    private fun ReportNumericVerification.verificationDisplayOrder(): Int = when {
        matches.any {
            it.sourceType != ReportNumberSourceType.REFERENCE_JSON &&
                (it.label.contains("공복") || it.label.contains("식전"))
        } -> 0
        matches.any {
            it.sourceType != ReportNumberSourceType.REFERENCE_JSON && it.label.contains("식후")
        } -> 1
        matches.any {
            it.sourceType == ReportNumberSourceType.REFERENCE_JSON || it.label.contains("진료지침")
        } -> 2
        matches.any { it.label == "물 섭취" } -> 3
        matches.any { it.label == "스트레스" } -> 4
        matches.any { it.label == "기분" } -> 5
        else -> 6
    }

    private fun normalizeNumber(value: String): String = runCatching {
        BigDecimal(value).stripTrailingZeros().toPlainString()
    }.getOrDefault(value)

    private fun buildAllowedRecordIds(
        glucoseRecords: List<GlucoseRecord>,
        medicationLogs: List<MedicationLog>,
        lifestyleRecords: List<LifestyleRecord>
    ): Set<String> = buildSet {
        glucoseRecords.forEachIndexed { index, record -> add(glucoseRecordId(record, index)) }
        medicationLogs.forEachIndexed { index, record -> add(medicationRecordId(record, index)) }
        lifestyleRecords.forEachIndexed { index, record -> add(lifestyleRecordId(record, index)) }
    }

    private fun glucoseRecordId(record: GlucoseRecord, index: Int): String =
        "glucose:${record.id.takeIf { it > 0 } ?: "local-${record.date}-${record.time}-$index"}"

    private fun medicationRecordId(record: MedicationLog, index: Int): String =
        "medication:${record.id.takeIf { it > 0 } ?: "local-${record.scheduledDate}-${record.scheduledTime}-$index"}"

    private fun lifestyleRecordId(record: LifestyleRecord, index: Int): String =
        "lifestyle:${record.id.takeIf { it > 0 } ?: "local-${record.date}-$index"}"

    private fun buildDataBackedExpertSummaries(
        days: Int,
        metrics: GlucoseMetrics,
        lifestyleRecords: List<LifestyleRecord>
    ): Map<ReportDomain, String> {
        val endocrineSummary = when {
            metrics.averageFasting != null ->
                "최근 ${days}일 공복 평균 ${metrics.averageFasting}mg/dL로 ${glucoseAssessmentCardPhrase(metrics.averageFasting, "공복")} 복약 여부도 살펴보세요."
            metrics.averagePostprandial != null ->
                "최근 ${days}일 식후 평균 ${metrics.averagePostprandial}mg/dL로 ${glucoseAssessmentCardPhrase(metrics.averagePostprandial, "식후 2시간")} 복약 여부도 살펴보세요."
            else -> "최근 ${days}일 평균 혈당은 ${metrics.averageAll}mg/dL입니다. 측정 시점을 함께 남겨 주세요."
        }
        val nutritionSummary = metrics.averagePostprandial?.let { average ->
            "최근 ${days}일 식후 평균 ${average}mg/dL로 ${glucoseAssessmentCardPhrase(average, "식후 2시간")} 식사 내용도 살펴보세요."
        } ?: "식후 혈당 기록이 부족합니다. 식사 내용과 측정값을 함께 남겨 주세요."

        val stressLevels = lifestyleRecords.mapNotNull { it.stressLevel }
        val sleepPsychSummary = when {
            stressLevels.isEmpty() -> "스트레스 기록이 부족합니다. 생활 상태와 컨디션을 함께 남겨 주세요."
            stressLevels.average() <= 2.0 -> "스트레스 지수가 안정적입니다. 현재 생활 리듬과 컨디션을 살펴보세요."
            stressLevels.average() < 4.0 -> "스트레스 지수를 살펴볼 필요가 있습니다. 휴식 상태와 컨디션을 기록해 주세요."
            else -> "스트레스 지수가 높게 기록됐습니다. 충분히 쉬며 컨디션을 살펴보세요."
        }

        return mapOf(
            ReportDomain.ENDOCRINE to endocrineSummary,
            ReportDomain.NUTRITION to nutritionSummary,
            ReportDomain.SLEEP_PSYCH to sleepPsychSummary
        )
    }

    private fun glucoseAverageAssessment(value: Int?, measurementType: String): String {
        if (value == null) return "기록 없음"
        return when (assessType2GlucoseRange(value, measurementType)) {
            GlucoseRangeAssessment.RECOMMENDED -> "목표 범위입니다."
            GlucoseRangeAssessment.ACCEPTABLE -> "허용 범위입니다."
            GlucoseRangeAssessment.OUT_OF_RANGE -> if (value < 70) {
                "낮아 주의가 필요합니다."
            } else {
                "높아 주의가 필요합니다."
            }
            GlucoseRangeAssessment.UNSPECIFIED -> "측정 조건 확인이 필요합니다."
        }
    }

    private fun glucoseAssessmentCardPhrase(value: Int, measurementType: String): String =
        when (assessType2GlucoseRange(value, measurementType)) {
            GlucoseRangeAssessment.RECOMMENDED -> "목표 범위입니다."
            GlucoseRangeAssessment.ACCEPTABLE -> "허용 범위입니다."
            GlucoseRangeAssessment.OUT_OF_RANGE -> if (value < 70) {
                "낮게 기록됐습니다."
            } else {
                "높게 기록됐습니다."
            }
            GlucoseRangeAssessment.UNSPECIFIED -> "확인이 필요합니다."
        }

    private fun safeExperts(summaryFallbacks: Map<ReportDomain, String>) = ReportDomain.entries.map { domain ->
        ExpertAgentResult(
            domain,
            safeExpert(domain).copy(summary = summaryFallbacks.getValue(domain)),
            failed = false
        )
    }

    private fun safeExpert(domain: ReportDomain) = when (domain) {
        ReportDomain.ENDOCRINE -> ExpertAgentDraft(
            "최근 혈당 기록과 측정 시점을 함께 살펴 현재의 관리 흐름을 확인했습니다.",
            listOf(ExpertTipDraft("측정 조건 함께 남기기", "혈당을 잴 때 식사 전후와 복약 여부도 함께 남겨 변화 흐름을 비교하세요", TipIconKey.GLUCOSE_CHECK)),
            emptyList()
        )
        ReportDomain.NUTRITION -> ExpertAgentDraft(
            "복약 여부와 식사 기록을 함께 살펴 혈당 변화의 흐름을 확인했습니다.",
            listOf(ExpertTipDraft("식사와 혈당 연결해서 보기", "식사 내용과 식사 전후 혈당을 함께 남겨 반복되는 변화를 비교하세요", TipIconKey.BALANCED_MEAL)),
            emptyList()
        )
        ReportDomain.SLEEP_PSYCH -> ExpertAgentDraft(
            "수면과 스트레스 기록을 함께 살펴 현재 생활 리듬의 변화를 확인했습니다.",
            listOf(ExpertTipDraft("수면과 컨디션 함께 보기", "잠든 시각과 기상 후 컨디션을 함께 남겨 생활 리듬 변화를 비교하세요", TipIconKey.SLEEP_ENVIRONMENT)),
            emptyList()
        )
    }

    private fun safeCoordinator(
        metrics: GlucoseMetrics,
        summaryFallbacks: Map<ReportDomain, String>
    ) = CoordinatorDraft(
        title = when (metrics.level) {
            HealthLevel.GOOD -> "현재 기록에서 안정적인 흐름이 관찰됐어요"
            HealthLevel.RISK -> "낮은 혈당 기록을 우선 확인해 주세요"
            HealthLevel.WATCH -> "관리 우선순위를 하나씩 점검해 보세요"
            HealthLevel.INSUFFICIENT_DATA -> "기록을 더 모아 변화 흐름을 확인해 보세요"
        },
        summary = "입력된 혈당, 복약, 식사, 수면·스트레스 기록을 함께 검토했습니다.",
        advice = ReportDomain.entries
            .map { domain -> summaryFallbacks.getValue(domain) }
            .joinToString("\n"),
        tone = when (metrics.level) {
            HealthLevel.GOOD -> ReportTone.PRAISE
            HealthLevel.RISK -> ReportTone.WARN
            else -> ReportTone.ENCOURAGE
        },
        consensusClaimIds = emptyList(),
        conflicts = emptyList()
    )

    private fun domainLabel(domain: ReportDomain) = when (domain) {
        ReportDomain.ENDOCRINE -> "내분비내과 AI"
        ReportDomain.NUTRITION -> "영양사 AI"
        ReportDomain.SLEEP_PSYCH -> "심리·수면 AI"
    }

    private fun specialistSystemInstruction(role: ReportAgentRole): String = when (role) {
        ReportAgentRole.ENDOCRINE ->
            "당신은 당뇨 자가관리 기록을 진료지침 근거와 함께 검토하는 내분비내과 관점의 전문 분석 에이전트입니다. 혈당·복약 영역만 담당하고 진단·처방·약 변경은 하지 않습니다."
        ReportAgentRole.NUTRITION ->
            "당신은 당뇨 자가관리 기록의 식사 패턴을 검토하는 임상영양 전문 분석 에이전트입니다. 기록된 식사·영양·식후 혈당 영역만 담당하고 식단 처방이나 인과관계 단정은 하지 않습니다."
        ReportAgentRole.SLEEP_PSYCH ->
            "당신은 당뇨 자가관리 기록의 수면·스트레스·기분 흐름을 검토하는 심리·수면 전문 분석 에이전트입니다. 정신건강 진단이나 치료 지시는 하지 않습니다."
        ReportAgentRole.COORDINATOR -> coordinatorSystemInstruction()
    }

    private fun coordinatorSystemInstruction() =
        "당신은 내분비·영양·심리/수면 전문 에이전트 3명의 결과를 종합하는 당뇨 자가관리 리포트 코디네이터입니다. 공통점과 충돌을 claimId로 추적해 분리하고, 새로운 사실·숫자·claimId·진단·처방을 만들지 않습니다."

    private fun initialAgentCalls() = listOf(
        ReportAgentCallState(ReportAgentRole.ENDOCRINE, 1),
        ReportAgentCallState(ReportAgentRole.NUTRITION, 2),
        ReportAgentCallState(ReportAgentRole.SLEEP_PSYCH, 3),
        ReportAgentCallState(ReportAgentRole.COORDINATOR, 4)
    )

    private fun updateAgentCall(role: ReportAgentRole, status: ReportAgentCallStatus) {
        _agentCalls.update { calls ->
            calls.map { call -> if (call.role == role) call.copy(status = status) else call }
        }
    }

    private fun step(number: Int, label: String) {
        _generationStep.value = number
        debugAgentLogs.value += "[$number/$TOTAL_STEPS] $label\n"
    }

    fun resetProgress() {
        _generationProgress.value = ReportProgress.IDLE
        _generationStep.value = 0
        _lastError.value = ""
        _agentCalls.value = initialAgentCalls()
    }

    suspend fun selfTest(): String {
        val sample = GeminiReportDraft("검증 테스트", "평균 120 mg/dL", "참고치 130 mg/dL과 대조", listOf("기록을 유지하세요"), ReportTone.ENCOURAGE)
        val pass = validator.validate(sample, setOf("120", "130")).passed
        val block = validator.validate(sample.copy(summary = "평균 999 mg/dL"), setOf("120", "130"))
        return "에이전트 호출 구조=${EXPECTED_AGENT_CALLS}회(전문가 3+코디네이터 1), 숫자 검증 정상=${pass}, 환각 차단=${!block.passed} (${block.blockedNumbers.joinToString()})"
    }

    fun clearAgentLogs() { debugAgentLogs.value = "" }
}

/** Compatibility entry point for offline evaluation tools. App screens own a session instance. */
object ReportGenerationManager : GeminiReportSession()

@Serializable
internal data class ExpertTipDraft(
    val action: String,
    val reason: String,
    val iconKey: TipIconKey = TipIconKey.RECORD_KEEPING
)

@Serializable
internal data class ExpertClaimDraft(
    val claimId: String,
    val statement: String,
    val recordIds: List<String>,
    val evidenceIds: List<String>,
    val certainty: ClaimCertainty,
    val missingData: List<String>
)

@Serializable
internal data class ExpertAgentDraft(
    val summary: String,
    val tips: List<ExpertTipDraft>,
    val claims: List<ExpertClaimDraft>
)

internal data class ExpertAgentResult(val domain: ReportDomain, val draft: ExpertAgentDraft, val failed: Boolean)

@Serializable
internal data class CoordinatorConflictDraft(
    val topic: String,
    val claimIds: List<String>,
    val resolution: String
)

@Serializable
internal data class CoordinatorDraft(
    val title: String,
    val summary: String,
    val advice: String,
    val tone: ReportTone,
    val consensusClaimIds: List<String>,
    val conflicts: List<CoordinatorConflictDraft>
)

private data class GlucoseMetrics(
    val averageAll: Int,
    val averageFasting: Int?,
    val averagePostprandial: Int?,
    val minimum: Int,
    val maximum: Int,
    val below70Count: Int,
    val outOfTargetCount: Int,
    val level: HealthLevel
) {
    companion object {
        fun from(records: List<GlucoseRecord>, grounding: Type2GroundingBundle): GlucoseMetrics {
            val fasting = records.filter { it.measurementType == "공복" || it.measurementType == "식전" }
            val post = records.filter { it.measurementType.contains("식후 2시간") }
            val below70 = grounding.hypoglycemiaCount
            val outsideCount = grounding.aboveTargetCount + grounding.belowTargetCount
            val level = when {
                below70 > 0 -> HealthLevel.RISK
                outsideCount > 0 -> HealthLevel.WATCH
                grounding.supportedRecordCount > 0 -> HealthLevel.GOOD
                else -> HealthLevel.INSUFFICIENT_DATA
            }
            return GlucoseMetrics(
                records.map { it.glucoseValue }.average().roundToInt(),
                fasting.takeIf { it.isNotEmpty() }?.map { it.glucoseValue }?.average()?.roundToInt(),
                post.takeIf { it.isNotEmpty() }?.map { it.glucoseValue }?.average()?.roundToInt(),
                records.minOf { it.glucoseValue },
                records.maxOf { it.glucoseValue },
                below70,
                outsideCount,
                level
            )
        }
    }
}

private fun List<GlucoseRecord>.premealMetricLabel(): String = when {
    any { it.measurementType == "공복" } && any { it.measurementType == "식전" } -> "평균 공복·식전혈당"
    any { it.measurementType == "식전" } -> "평균 식전혈당"
    else -> "평균 공복혈당"
}
