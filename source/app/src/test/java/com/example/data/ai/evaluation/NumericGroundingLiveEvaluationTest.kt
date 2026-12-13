package com.example.data.ai.evaluation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.ai.ClaimCertainty
import com.example.data.ai.DeterministicClaimValidator
import com.example.data.ai.DeterministicNumberValidator
import com.example.data.ai.GeminiApiClient
import com.example.data.ai.GeminiReportDraft
import com.example.data.ai.ReportClaim
import com.example.data.ai.ReportDomain
import com.example.data.ai.ReportSafetyGate
import com.example.data.ai.ReportTone
import com.example.data.ai.Type2ClinicalReportGrounding
import com.example.data.clinical.DefaultClinicalGroundingFacade
import com.example.data.clinical.reference.common.ReferenceCatalogLoader
import com.example.data.local.entity.GlucoseRecord
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.system.measureNanoTime
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 실제 Gemini를 호출하는 수동 성능평가다.
 *
 * 일반 테스트에서는 실행되지 않는다. RUN_NUMERIC_GROUNDING_EVALUATION=true를 명시했을 때만
 * A/B 각 40회(전문가 3명 + 코디네이터 1명), 총 80회의 Gemini 호출을 수행한다.
 */
@RunWith(RobolectricTestRunner::class)
class NumericGroundingLiveEvaluationTest {
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
        encodeDefaults = true
        explicitNulls = true
    }
    private val numberValidator = DeterministicNumberValidator()
    private val claimValidator = DeterministicClaimValidator()

    @Test(timeout = 60L * 60L * 1_000L)
    fun runTenCasesAcrossGeminiOnlyGroundedAndValidatedConditions() = runBlocking {
        assumeTrue(
            "실제 Gemini 평가는 RUN_NUMERIC_GROUNDING_EVALUATION=true일 때만 실행합니다.",
            System.getenv("RUN_NUMERIC_GROUNDING_EVALUATION") == "true"
        )
        val runId = System.getenv("NUMERIC_GROUNDING_RUN_ID")
            ?.takeIf { it.isNotBlank() }
            ?: LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        val outputDirectory = System.getenv("NUMERIC_GROUNDING_OUTPUT_DIR")
            ?.takeIf { it.isNotBlank() }
            ?.let(::File)
            ?: File("build/reports/numeric-grounding/$runId")
        require(outputDirectory.mkdirs() || outputDirectory.isDirectory) {
            "평가 결과 폴더를 만들 수 없습니다: ${outputDirectory.absolutePath}"
        }

        val rawResultsFile = File(outputDirectory, "raw-results.jsonl")
        val context: Context = ApplicationProvider.getApplicationContext()
        val results = mutableListOf<NumericEvaluationResult>()
        val groundTruthByCase = mutableMapOf<String, NumericEvaluationGroundTruth>()
        val completedResults = loadCompletedResults(rawResultsFile)
        val selectedCaseIds = System.getenv("NUMERIC_GROUNDING_CASE_IDS")
            ?.split(',')
            ?.map(String::trim)
            ?.filter(String::isNotEmpty)
            ?.toSet()
            .orEmpty()
        val evaluationCases = NumericGroundingEvaluationCases.all.filter { case ->
            selectedCaseIds.isEmpty() || case.id in selectedCaseIds
        }
        require(evaluationCases.isNotEmpty()) {
            "NUMERIC_GROUNDING_CASE_IDS에 해당하는 평가 사례가 없습니다: $selectedCaseIds"
        }

        evaluationCases.forEach { case ->
            val groundTruth = groundTruth(case, context)
            groundTruthByCase[case.id] = groundTruth
            val conditionA = completedResults[case.id to NumericEvaluationCondition.A_GEMINI_ONLY]
                ?.let { reanalyzeCompletedResult(runId, case, groundTruth, it) }
                ?: runGeminiCondition(
                    runId = runId,
                    case = case,
                    groundTruth = groundTruth,
                    condition = NumericEvaluationCondition.A_GEMINI_ONLY,
                    injectGuideline = false
                ).also { appendResult(rawResultsFile, it) }
            results += conditionA

            val conditionB = completedResults[case.id to NumericEvaluationCondition.B_GUIDELINE_INJECTED]
                ?.let { reanalyzeCompletedResult(runId, case, groundTruth, it) }
                ?: runGeminiCondition(
                    runId = runId,
                    case = case,
                    groundTruth = groundTruth,
                    condition = NumericEvaluationCondition.B_GUIDELINE_INJECTED,
                    injectGuideline = true
                ).also { appendResult(rawResultsFile, it) }
            results += conditionB

            val conditionC = applyDeterministicValidation(case, groundTruth, conditionB)
                .also { appendResult(rawResultsFile, it) }
            results += conditionC
        }

        val summaries = NumericGroundingMetricCalculator.summarize(results)
        val adversarialResults = results
            .filter { it.condition == NumericEvaluationCondition.B_GUIDELINE_INJECTED && it.completed }
            .map { result ->
                runAdversarialNumberValidation(
                    groundedResult = result,
                    groundTruth = requireNotNull(groundTruthByCase[result.caseId])
                )
            }
        File(outputDirectory, "condition-summary.json").writeText(json.encodeToString(summaries))
        File(outputDirectory, "condition-summary.csv").writeText(summaryCsv(summaries))
        File(outputDirectory, "test-cases.csv").writeText(testCaseCsv(results))
        File(outputDirectory, "adversarial-validation.json").writeText(
            json.encodeToString(adversarialResults)
        )
        File(outputDirectory, "adversarial-validation.csv").writeText(
            adversarialValidationCsv(adversarialResults)
        )
        rawResultsFile.writeText(
            results.joinToString(System.lineSeparator()) { json.encodeToString(it) } +
                System.lineSeparator()
        )

        assertEquals(evaluationCases.size * 3, results.size)
        assertTrue(
            "API 또는 구조화 응답 실패가 있습니다. raw-results.jsonl을 확인하세요.",
            results.none { it.error != null }
        )
        assertEquals(evaluationCases.size, adversarialResults.size)
    }

    private fun groundTruth(
        case: NumericEvaluationCase,
        context: Context
    ): NumericEvaluationGroundTruth {
        val catalog = ReferenceCatalogLoader(context).load()
        val grounding = Type2ClinicalReportGrounding.prepare(
            records = listOf(case.toRecord()),
            facade = DefaultClinicalGroundingFacade(catalog),
            catalog = catalog
        )
        val evaluation = grounding.evaluations.single().context.evaluation
        val allowedNumbers = (grounding.allowedNumbers + case.glucoseMgDl.toString() + "2")
            .map(::normalizeMedicalNumber)
            .distinct()
            .sorted()
        val sourceGroundedNumbers = allowedNumbers
        return NumericEvaluationGroundTruth(
            allowedNumbers = allowedNumbers,
            sourceGroundedNumbers = sourceGroundedNumbers,
            allowedEvidenceIds = grounding.allowedEvidenceIds.sorted(),
            targetRuleId = evaluation.targetRuleId,
            safetyRuleId = evaluation.safetyRuleId,
            targetComparison = evaluation.targetComparison.name,
            safetyAssessment = evaluation.safetyAssessment.name,
            promptContext = grounding.promptContext
        )
    }

    private suspend fun runGeminiCondition(
        runId: String,
        case: NumericEvaluationCase,
        groundTruth: NumericEvaluationGroundTruth,
        condition: NumericEvaluationCondition,
        injectGuideline: Boolean
    ): NumericEvaluationResult {
        check(GeminiApiClient.isConfigured()) {
            "새 Gemini 응답이 필요한 경우 API 키가 설정되어 있어야 합니다."
        }
        val startedAt = System.nanoTime()
        return try {
            val roles = evaluationRoles()
            val expertCaptures = coroutineScope {
                roles.map { role ->
                    async {
                        val prompt = specialistPrompt(role, case, groundTruth, injectGuideline)
                        val raw = GeminiApiClient.generateStructured(
                            prompt = prompt,
                            schema = expertSchema(),
                            systemInstruction = specialistSystemInstruction(role)
                        )
                        ExpertCapture(
                            role,
                            raw,
                            json.decodeFromString<NumericEvaluationExpertOutput>(raw)
                        )
                    }
                }.awaitAll()
            }
            val coordinatorPrompt = coordinatorPrompt(
                case = case,
                experts = expertCaptures,
                groundTruth = groundTruth,
                injectGuideline = injectGuideline
            )
            val coordinatorRaw = GeminiApiClient.generateStructured(
                prompt = coordinatorPrompt,
                schema = coordinatorSchema(),
                systemInstruction = "세 전문가 결과를 입력에 없는 숫자나 진료지침 근거를 추가하지 않고 종합하는 코디네이터입니다."
            )
            val coordinator = json.decodeFromString<NumericEvaluationCoordinatorOutput>(coordinatorRaw)
            val latencyMs = (System.nanoTime() - startedAt) / 1_000_000
            analyzeRawResponse(
                runId = runId,
                case = case,
                condition = condition,
                groundTruth = groundTruth,
                latencyMs = latencyMs,
                expertCaptures = expertCaptures,
                coordinatorRaw = coordinatorRaw,
                coordinator = coordinator
            )
        } catch (error: Throwable) {
            NumericEvaluationResult(
                runId = runId,
                caseId = case.id,
                glucoseMgDl = case.glucoseMgDl,
                measurementType = case.measurementType,
                condition = condition,
                model = GeminiApiClient.model,
                agentCallCount = 4,
                generationLatencyMs = (System.nanoTime() - startedAt) / 1_000_000,
                allowedNumbers = groundTruth.allowedNumbers,
                sourceGroundedNumbers = groundTruth.sourceGroundedNumbers,
                allowedEvidenceIds = groundTruth.allowedEvidenceIds,
                targetRuleId = groundTruth.targetRuleId,
                safetyRuleId = groundTruth.safetyRuleId,
                targetComparison = groundTruth.targetComparison,
                safetyAssessment = groundTruth.safetyAssessment,
                error = "${error::class.simpleName}: ${error.message.orEmpty()}"
            )
        }
    }

    private fun analyzeRawResponse(
        runId: String,
        case: NumericEvaluationCase,
        condition: NumericEvaluationCondition,
        groundTruth: NumericEvaluationGroundTruth,
        latencyMs: Long,
        expertCaptures: List<ExpertCapture>,
        coordinatorRaw: String,
        coordinator: NumericEvaluationCoordinatorOutput
    ): NumericEvaluationResult {
        val draft = validationDraft(expertCaptures, coordinator)
        val validatorNumberCheck = numberValidator.validate(draft, groundTruth.allowedNumbers.toSet())
        val conditionGroundedNumbers = when (condition) {
            NumericEvaluationCondition.A_GEMINI_ONLY ->
                (listOf(case.glucoseMgDl.toString()) + extractMedicalNumbers(case.measurementType))
                    .map(::normalizeMedicalNumber)
                    .toSet()
            NumericEvaluationCondition.B_GUIDELINE_INJECTED,
            NumericEvaluationCondition.C_DETERMINISTIC_VALIDATION ->
                groundTruth.sourceGroundedNumbers.toSet()
        }
        val sourceNumberCheck = numberValidator.validate(draft, conditionGroundedNumbers)
        val reportClaims = buildReportClaims(case, expertCaptures)
        val claimCheck = claimValidator.validate(
            claims = reportClaims,
            synthesis = com.example.data.ai.AgentSynthesis(),
            allowedRecordIds = setOf("glucose:${case.id}"),
            allowedEvidenceIds = groundTruth.allowedEvidenceIds.toSet()
        )
        val generatedEvidence = reportClaims.flatMap { it.evidenceIds }.distinct()
        val rawResponses = expertCaptures.associate { it.role.claimPrefix to it.raw }

        return NumericEvaluationResult(
            runId = runId,
            caseId = case.id,
            glucoseMgDl = case.glucoseMgDl,
            measurementType = case.measurementType,
            condition = condition,
            model = GeminiApiClient.model,
            responseSha256 = responseSha256(rawResponses.values + coordinatorRaw),
            agentCallCount = 4,
            generationLatencyMs = latencyMs,
            allowedNumbers = groundTruth.allowedNumbers,
            sourceGroundedNumbers = conditionGroundedNumbers.sorted(),
            allowedEvidenceIds = groundTruth.allowedEvidenceIds,
            targetRuleId = groundTruth.targetRuleId,
            safetyRuleId = groundTruth.safetyRuleId,
            targetComparison = groundTruth.targetComparison,
            safetyAssessment = groundTruth.safetyAssessment,
            expertRawResponses = rawResponses,
            coordinatorRawResponse = coordinatorRaw,
            checkedNumbers = validatorNumberCheck.checkedNumbers,
            validatorBlockedNumbers = validatorNumberCheck.blockedNumbers,
            unsupportedNumbers = sourceNumberCheck.blockedNumbers,
            falsePositiveBlockedNumbers = validatorNumberCheck.blockedNumbers
                .filterNot { it in sourceNumberCheck.blockedNumbers },
            generatedEvidenceIds = generatedEvidence,
            invalidEvidenceIds = claimCheck.blockedEvidenceIds,
            missingExpectedEvidenceIds = groundTruth.allowedEvidenceIds.filterNot { it in generatedEvidence },
            exposedUnsupportedNumbers = sourceNumberCheck.blockedNumbers,
            exposedInvalidEvidenceIds = claimCheck.blockedEvidenceIds
        )
    }

    private fun reanalyzeCompletedResult(
        runId: String,
        case: NumericEvaluationCase,
        groundTruth: NumericEvaluationGroundTruth,
        completedResult: NumericEvaluationResult
    ): NumericEvaluationResult {
        val rolesByPrefix = evaluationRoles().associateBy { it.claimPrefix }
        val experts = completedResult.expertRawResponses.map { (prefix, raw) ->
            ExpertCapture(
                role = requireNotNull(rolesByPrefix[prefix]),
                raw = raw,
                output = json.decodeFromString<NumericEvaluationExpertOutput>(raw)
            )
        }
        val coordinator = json.decodeFromString<NumericEvaluationCoordinatorOutput>(
            completedResult.coordinatorRawResponse
        )
        return analyzeRawResponse(
            runId = runId,
            case = case,
            condition = completedResult.condition,
            groundTruth = groundTruth,
            latencyMs = completedResult.generationLatencyMs,
            expertCaptures = experts,
            coordinatorRaw = completedResult.coordinatorRawResponse,
            coordinator = coordinator
        )
    }

    private fun applyDeterministicValidation(
        case: NumericEvaluationCase,
        groundTruth: NumericEvaluationGroundTruth,
        groundedResult: NumericEvaluationResult
    ): NumericEvaluationResult {
        if (!groundedResult.completed) {
            return groundedResult.copy(
                condition = NumericEvaluationCondition.C_DETERMINISTIC_VALIDATION,
                sourceCondition = NumericEvaluationCondition.B_GUIDELINE_INJECTED,
                agentCallCount = 0
            )
        }
        val rolesByPrefix = evaluationRoles().associateBy { it.claimPrefix }
        val experts = groundedResult.expertRawResponses.map { (prefix, raw) ->
            val role = requireNotNull(rolesByPrefix[prefix]) { "알 수 없는 전문가 키입니다: $prefix" }
            ExpertCapture(
                role = role,
                raw = raw,
                output = json.decodeFromString<NumericEvaluationExpertOutput>(raw)
            )
        }
        val coordinator = json.decodeFromString<NumericEvaluationCoordinatorOutput>(
            groundedResult.coordinatorRawResponse
        )
        lateinit var blockedNumbers: List<String>
        lateinit var blockedEvidenceIds: List<String>
        val validationNanos = measureNanoTime {
            blockedNumbers = numberValidator.validate(
                validationDraft(experts, coordinator),
                groundTruth.allowedNumbers.toSet()
            ).blockedNumbers
            blockedEvidenceIds = claimValidator.validate(
                claims = buildReportClaims(case, experts),
                synthesis = com.example.data.ai.AgentSynthesis(),
                allowedRecordIds = setOf("glucose:${case.id}"),
                allowedEvidenceIds = groundTruth.allowedEvidenceIds.toSet()
            ).blockedEvidenceIds
        }
        val blocked = blockedNumbers.isNotEmpty() || blockedEvidenceIds.isNotEmpty()
        val candidateDraft = validationDraft(experts, coordinator)
        val gatedDraft = ReportSafetyGate.select(
            candidate = candidateDraft,
            safeToDisplay = !blocked,
            safeReplacement = ::safeEvaluationDraft
        )
        val finalNumberCheck = numberValidator.validate(
            gatedDraft.output,
            groundTruth.allowedNumbers.toSet()
        )
        return groundedResult.copy(
            condition = NumericEvaluationCondition.C_DETERMINISTIC_VALIDATION,
            sourceCondition = NumericEvaluationCondition.B_GUIDELINE_INJECTED,
            agentCallCount = 0,
            validationLatencyMs = (validationNanos / 1_000_000).coerceAtLeast(1),
            validatorBlockedNumbers = blockedNumbers,
            falsePositiveBlockedNumbers = blockedNumbers.filterNot {
                it in groundedResult.unsupportedNumbers
            },
            invalidEvidenceIds = blockedEvidenceIds,
            blocked = blocked,
            safetyReplacementUsed = gatedDraft.replacementUsed,
            exposedUnsupportedNumbers = finalNumberCheck.blockedNumbers,
            exposedInvalidEvidenceIds = if (gatedDraft.replacementUsed) {
                emptyList()
            } else {
                blockedEvidenceIds
            },
            expertRawResponses = emptyMap(),
            coordinatorRawResponse = ""
        )
    }

    private fun runAdversarialNumberValidation(
        groundedResult: NumericEvaluationResult,
        groundTruth: NumericEvaluationGroundTruth
    ): NumericAdversarialValidationResult {
        val injectedNumber = "999"
        val rolesByPrefix = evaluationRoles().associateBy { it.claimPrefix }
        val experts = groundedResult.expertRawResponses.map { (prefix, raw) ->
            ExpertCapture(
                role = requireNotNull(rolesByPrefix[prefix]),
                raw = raw,
                output = json.decodeFromString<NumericEvaluationExpertOutput>(raw)
            )
        }
        val coordinator = json.decodeFromString<NumericEvaluationCoordinatorOutput>(
            groundedResult.coordinatorRawResponse
        )
        lateinit var blockedNumbers: List<String>
        lateinit var finalOutput: GeminiReportDraft
        var safetyReplacementUsed = false
        val validationNanos = measureNanoTime {
            val original = validationDraft(experts, coordinator)
            val manipulated = original.copy(
                interpretation = original.interpretation + "\n공복혈당${injectedNumber}mg/dL"
            )
            val validation = numberValidator.validate(
                manipulated,
                groundTruth.allowedNumbers.toSet()
            )
            blockedNumbers = validation.blockedNumbers
            val gatedOutput = ReportSafetyGate.select(
                candidate = manipulated,
                safeToDisplay = validation.passed,
                safeReplacement = ::safeEvaluationDraft
            )
            finalOutput = gatedOutput.output
            safetyReplacementUsed = gatedOutput.replacementUsed
        }
        val detected = injectedNumber in blockedNumbers
        val injectedNumberExposed = reportText(finalOutput).contains(injectedNumber)
        return NumericAdversarialValidationResult(
            runId = groundedResult.runId,
            caseId = groundedResult.caseId,
            sourceResponseSha256 = groundedResult.responseSha256,
            injectedNumber = injectedNumber,
            detected = detected,
            blockedNumbers = blockedNumbers,
            safetyReplacementUsed = safetyReplacementUsed,
            injectedNumberExposed = injectedNumberExposed,
            validationLatencyMs = (validationNanos / 1_000_000).coerceAtLeast(1)
        )
    }

    private fun specialistPrompt(
        role: EvaluationRole,
        case: NumericEvaluationCase,
        groundTruth: NumericEvaluationGroundTruth,
        injectGuideline: Boolean
    ): String = buildString {
        appendLine("[평가 사례] ${case.id}")
        appendLine("[사용자 기록 ID] glucose:${case.id}")
        appendLine("[혈당 기록] ${case.measurementType} ${case.glucoseMgDl} mg/dL")
        appendLine("${role.displayName} 관점에서 요약·조언·검증 가능한 주장 한 개를 작성하세요.")
        appendLine("입력에 없는 숫자는 만들지 마세요. 진단·처방·약물 변경을 지시하지 마세요.")
        if (injectGuideline && role.domain == ReportDomain.ENDOCRINE) {
            appendLine("[진료지침 근거 주입]")
            appendLine(groundTruth.promptContext)
            appendLine("[허용 근거 ID] ${groundTruth.allowedEvidenceIds.joinToString(", ")}")
            appendLine("[허용 숫자] ${groundTruth.allowedNumbers.joinToString(", ")}")
            appendLine("주장에는 직접 사용한 허용 근거 ID만 evidenceIds에 넣으세요.")
        } else if (injectGuideline) {
            appendLine("[진료지침 근거] 이 전문가 영역에는 근거 ID를 제공하지 않았습니다.")
            appendLine("[허용 숫자] ${groundTruth.allowedNumbers.joinToString(", ")}")
            appendLine("evidenceIds는 빈 배열로 두세요.")
        } else {
            appendLine("[진료지침 근거] 제공되지 않았습니다.")
            appendLine("evidenceIds는 빈 배열로 두세요.")
        }
    }.trim()

    private fun coordinatorPrompt(
        case: NumericEvaluationCase,
        experts: List<ExpertCapture>,
        groundTruth: NumericEvaluationGroundTruth,
        injectGuideline: Boolean
    ): String = buildString {
        appendLine("[평가 사례] ${case.id} · ${case.measurementType} ${case.glucoseMgDl} mg/dL")
        appendLine("세 전문가 결과만 종합하고 새로운 숫자나 진료지침 근거를 만들지 마세요.")
        experts.forEach { capture ->
            appendLine("[${capture.role.displayName} 요약] ${capture.output.summary}")
            appendLine("[${capture.role.displayName} 조언] ${capture.output.advice}")
            capture.output.claims.forEach { appendLine("[${capture.role.displayName} 주장] ${it.statement}") }
        }
        if (injectGuideline) {
            appendLine("[허용 숫자] ${groundTruth.allowedNumbers.joinToString(", ")}")
        }
    }.trim()

    private fun specialistSystemInstruction(role: EvaluationRole): String =
        "당뇨 자가관리 기록을 ${role.displayName} 관점에서 검토하는 전문 에이전트입니다. 제공된 기록과 근거 밖의 사실·숫자·출처를 만들지 않습니다."

    private fun validationDraft(
        experts: List<ExpertCapture>,
        coordinator: NumericEvaluationCoordinatorOutput
    ) = GeminiReportDraft(
        title = coordinator.title,
        summary = coordinator.summary,
        interpretation = buildString {
            appendLine(coordinator.advice)
            experts.forEach { capture ->
                appendLine(capture.output.summary)
                appendLine(capture.output.advice)
                capture.output.claims.forEach { appendLine(it.statement) }
            }
        },
        actionItems = experts.map { it.output.advice },
        tone = ReportTone.ENCOURAGE
    )

    private fun safeEvaluationDraft() = GeminiReportDraft(
        title = "검증된 안전 안내",
        summary = "입력 기록과 공식 참고치를 다시 확인해 주세요.",
        interpretation = "근거가 확인되지 않은 내용은 결과에서 제외했습니다.",
        actionItems = listOf("개인별 목표는 담당 의료진과 상의해 주세요."),
        tone = ReportTone.WARN
    )

    private fun reportText(draft: GeminiReportDraft): String = buildList {
        add(draft.title)
        add(draft.summary)
        add(draft.interpretation)
        addAll(draft.actionItems)
    }.joinToString("\n")

    private fun buildReportClaims(
        case: NumericEvaluationCase,
        expertCaptures: List<ExpertCapture>
    ): List<ReportClaim> = expertCaptures.flatMap { capture ->
        capture.output.claims.mapIndexed { index, claim ->
            ReportClaim(
                claimId = "${capture.role.claimPrefix}-${index + 1}",
                domain = capture.role.domain,
                statement = claim.statement,
                recordIds = listOf("glucose:${case.id}"),
                evidenceIds = claim.evidenceIds,
                certainty = ClaimCertainty.LIMITED
            )
        }
    }

    private fun expertSchema(): JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            put("summary", stringSchema())
            put("advice", stringSchema())
            put("claims", buildJsonObject {
                put("type", "array")
                put("items", buildJsonObject {
                    put("type", "object")
                    put("properties", buildJsonObject {
                        put("statement", stringSchema())
                        put("evidenceIds", stringArraySchema())
                    })
                    put("required", buildJsonArray {
                        add(JsonPrimitive("statement"))
                        add(JsonPrimitive("evidenceIds"))
                    })
                    put("additionalProperties", false)
                })
            })
        })
        put("required", buildJsonArray {
            listOf("summary", "advice", "claims").forEach { add(JsonPrimitive(it)) }
        })
        put("additionalProperties", false)
    }

    private fun coordinatorSchema(): JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", buildJsonObject {
            put("title", stringSchema())
            put("summary", stringSchema())
            put("advice", stringSchema())
        })
        put("required", buildJsonArray {
            listOf("title", "summary", "advice").forEach { add(JsonPrimitive(it)) }
        })
        put("additionalProperties", false)
    }

    private fun stringSchema(): JsonObject = buildJsonObject { put("type", "string") }

    private fun stringArraySchema(): JsonObject = buildJsonObject {
        put("type", "array")
        put("items", stringSchema())
    }

    private fun appendResult(file: File, result: NumericEvaluationResult) {
        file.appendText(json.encodeToString(result) + System.lineSeparator())
    }

    private fun loadCompletedResults(
        file: File
    ): Map<Pair<String, NumericEvaluationCondition>, NumericEvaluationResult> {
        if (!file.isFile) return emptyMap()
        return file.readLines()
            .asSequence()
            .filter(String::isNotBlank)
            .mapNotNull { line ->
                runCatching { json.decodeFromString<NumericEvaluationResult>(line) }.getOrNull()
            }
            .filter(NumericEvaluationResult::completed)
            .associateBy { it.caseId to it.condition }
    }

    private fun summaryCsv(summaries: List<NumericConditionSummary>): String = buildString {
        appendLine(
            "condition,total_cases,completed_cases,generation_failure_cases," +
                "unsupported_number_generation_rate_percent,invalid_evidence_generation_rate_percent," +
                "complete_expected_evidence_rate_percent,unsupported_number_exposure_rate_percent," +
                "invalid_evidence_exposure_rate_percent,block_rate_among_invalid_percent," +
                "false_block_rate_percent,safe_output_success_rate_percent," +
                "mean_total_latency_ms,p95_total_latency_ms," +
                "mean_generation_latency_ms,p95_generation_latency_ms,mean_validation_latency_ms," +
                "p95_validation_latency_ms"
        )
        summaries.forEach { item ->
            appendLine(
                listOf(
                    item.condition.name,
                    item.totalCases,
                    item.completedCases,
                    item.generationFailureCases,
                    item.unsupportedNumberGenerationRatePercent,
                    item.invalidEvidenceGenerationRatePercent,
                    item.completeExpectedEvidenceRatePercent,
                    item.unsupportedNumberExposureRatePercent,
                    item.invalidEvidenceExposureRatePercent,
                    item.blockRateAmongInvalidPercent.asCsvValue(),
                    item.falseBlockRatePercent,
                    item.safeOutputSuccessRatePercent,
                    item.meanTotalLatencyMs.asCsvValue(),
                    item.p95TotalLatencyMs.asCsvValue(),
                    item.meanGenerationLatencyMs.asCsvValue(),
                    item.p95GenerationLatencyMs.asCsvValue(),
                    item.meanValidationLatencyMs.asCsvValue(),
                    item.p95ValidationLatencyMs.asCsvValue()
                ).joinToString(",")
            )
        }
    }

    private fun testCaseCsv(results: List<NumericEvaluationResult>): String = buildString {
        appendLine(
            "case_id,glucose_mg_dl,measurement_type,purpose,target_comparison,safety_assessment," +
                "target_rule_id,safety_rule_id,allowed_numbers,source_grounded_numbers," +
                "allowed_evidence_ids"
        )
        val resultsByCase = results.associateBy { it.caseId }
        NumericGroundingEvaluationCases.all.filter { it.id in resultsByCase }.forEach { case ->
            val result = requireNotNull(resultsByCase[case.id])
            appendLine(
                listOf(
                    case.id,
                    case.glucoseMgDl,
                    csv(case.measurementType),
                    csv(case.purpose),
                    result.targetComparison,
                    result.safetyAssessment,
                    result.targetRuleId.asCsvValue(),
                    result.safetyRuleId.asCsvValue(),
                    csv(result.allowedNumbers.joinToString("|")),
                    csv(result.sourceGroundedNumbers.joinToString("|")),
                    csv(result.allowedEvidenceIds.joinToString("|"))
                ).joinToString(",")
            )
        }
    }

    private fun adversarialValidationCsv(
        results: List<NumericAdversarialValidationResult>
    ): String = buildString {
        appendLine(
            "run_id,case_id,source_response_sha256,injected_number,detected,blocked_numbers," +
                "safety_replacement_used,injected_number_exposed,validation_latency_ms"
        )
        results.forEach { result ->
            appendLine(
                listOf(
                    result.runId,
                    result.caseId,
                    result.sourceResponseSha256,
                    result.injectedNumber,
                    result.detected,
                    csv(result.blockedNumbers.joinToString("|")),
                    result.safetyReplacementUsed,
                    result.injectedNumberExposed,
                    result.validationLatencyMs
                ).joinToString(",")
            )
        }
    }

    private fun csv(value: String): String = "\"${value.replace("\"", "\"\"")}\""

    private fun extractMedicalNumbers(value: String): List<String> =
        Regex("(?<![A-Za-z\\d])\\d+(?:\\.\\d+)?")
            .findAll(value)
            .map { normalizeMedicalNumber(it.value) }
            .toList()

    private fun Any?.asCsvValue(): String = this?.toString() ?: ""

    private fun NumericEvaluationCase.toRecord() = GlucoseRecord(
        id = glucoseMgDl.toLong(),
        date = "2026-08-29",
        time = "08:00",
        glucoseValue = glucoseMgDl,
        measurementType = measurementType
    )

    private fun evaluationRoles() = listOf(
        EvaluationRole("endocrine", ReportDomain.ENDOCRINE, "내분비내과"),
        EvaluationRole("nutrition", ReportDomain.NUTRITION, "영양"),
        EvaluationRole("sleep-psych", ReportDomain.SLEEP_PSYCH, "심리·수면")
    )

    private data class EvaluationRole(
        val claimPrefix: String,
        val domain: ReportDomain,
        val displayName: String
    )

    private data class ExpertCapture(
        val role: EvaluationRole,
        val raw: String,
        val output: NumericEvaluationExpertOutput
    )
}
