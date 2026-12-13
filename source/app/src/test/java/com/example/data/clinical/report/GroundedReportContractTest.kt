package com.example.data.clinical.report

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.clinical.evaluation.AppliedClinicalCriterion
import com.example.data.clinical.evaluation.ConsciousnessStatus
import com.example.data.clinical.evaluation.ContextualGuidanceInput
import com.example.data.clinical.evaluation.ContextualGuidanceSelector
import com.example.data.clinical.evaluation.GuidanceContext
import com.example.data.clinical.evaluation.GuidanceDiagnosis
import com.example.data.clinical.evaluation.GuidanceMeasurementDomain
import com.example.data.clinical.evaluation.GuidancePopulation
import com.example.data.clinical.evaluation.GuidancePregnancyStatus
import com.example.data.clinical.evaluation.GuidanceSelectionResult
import com.example.data.clinical.evaluation.SelfMonitoringDiagnosis
import com.example.data.clinical.evaluation.SelfMonitoringEvaluation
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementDomain
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementInput
import com.example.data.clinical.evaluation.SafetyAssessment
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementContext
import com.example.data.clinical.evaluation.SelfMonitoringPopulation
import com.example.data.clinical.evaluation.SelfMonitoringPregnancyStatus
import com.example.data.clinical.evaluation.MatchedSelfMonitoringRuleIds
import com.example.data.clinical.evaluation.TargetComparison
import com.example.data.clinical.reference.common.AgeGroup
import com.example.data.clinical.reference.common.ReferenceCatalog
import com.example.data.clinical.reference.common.ReferenceCatalogLoader
import com.example.data.clinical.reference.common.RequiredInput
import com.example.data.clinical.reference.common.SourceLocation
import com.example.data.clinical.reference.guidance.ContextualGuidanceRepository
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class GroundedReportContractTest {
    private val json = Json {
        classDiscriminator = "state"
        encodeDefaults = true
    }
    private val defaultJson = Json { encodeDefaults = true }

    @Test
    fun v2DtosAndAllGroundingStatesRoundTripWithoutDataLoss() {
        val context = minimalGroundedContext()
        val numericClaim = context.numericClaims.single()
        val request = GroundedReportRequest(
            context = context,
            responseSchemaId = "GEMINI_GROUNDED_REPORT_V2",
            locale = "ko-KR"
        )
        val reportedClaim = ReportedNumericClaim(
            occurrenceId = "summary.0",
            approvedClaimId = numericClaim.claimId,
            bodyField = ReportBodyField.SUMMARY,
            actionItemIndex = null,
            occurrenceIndex = 0,
            value = numericClaim.value,
            unit = numericClaim.unit,
            semanticType = numericClaim.semanticType,
            ownerType = numericClaim.ownerType,
            ownerId = numericClaim.ownerId,
            sourceIds = numericClaim.sourceIds
        )
        val structured = GeminiStructuredReport(
            title = "혈당 리포트",
            summary = "측정 혈당은 80 mg/dL입니다.",
            interpretation = "승인된 일반 목표 안에 있습니다.",
            actionItems = listOf("개인별 목표를 따르세요."),
            numericClaims = listOf(reportedClaim),
            clinicalAssertions = GeminiClinicalAssertions(
                contractVersion = context.contractVersion,
                measurement = context.measurement,
                evaluation = context.evaluation,
                guidance = context.guidance,
                sourceCitations = context.sourceCitations
            )
        )
        val validated = ValidatedClinicalReport(
            safeToDisplay = true,
            report = structured,
            sourceIds = emptyList(),
            violations = emptyList()
        )
        val states = listOf<ClinicalGroundingResult>(
            ClinicalGroundingResult.Ready(context, request),
            ClinicalGroundingResult.InputRequired(
                missingInputs = listOf(RequiredInput.KETONE_STATUS),
                reasonCode = GroundingReasonCode.MISSING_REQUIRED_INPUT
            ),
            ClinicalGroundingResult.Unsupported(GroundingReasonCode.UNSUPPORTED_CONTEXT),
            ClinicalGroundingResult.Blocked(
                violations = listOf(
                    GroundingViolation(
                        code = GroundingViolationCode.UNREGISTERED_BODY_NUMBER,
                        field = "numericClaims",
                        aiValue = GroundingViolationValue.present(JsonPrimitive("999")),
                        approvedValue = GroundingViolationValue.absent(),
                        message = "승인되지 않은 숫자"
                    )
                )
            )
        )

        assertEquals(request, json.decodeFromString(GroundedReportRequest.serializer(), json.encodeToString(request)))
        assertEquals(structured, json.decodeFromString(GeminiStructuredReport.serializer(), json.encodeToString(structured)))
        assertEquals(validated, json.decodeFromString(ValidatedClinicalReport.serializer(), json.encodeToString(validated)))
        states.forEach { state ->
            assertEquals(
                state,
                json.decodeFromString(
                    ClinicalGroundingResult.serializer(),
                    json.encodeToString(ClinicalGroundingResult.serializer(), state)
                )
            )
        }
        val blockedJson = json.encodeToString(ClinicalGroundingResult.serializer(), states.last())
        assertFalse(blockedJson.contains("혈당 리포트"))
        assertFalse(blockedJson.contains("80 mg/dL"))
        assertEquals(
            listOf("ready", "input_required", "unsupported", "blocked"),
            states.map { state ->
                Json.parseToJsonElement(
                    json.encodeToString(ClinicalGroundingResult.serializer(), state)
                ).jsonObject.getValue("state").jsonPrimitive.content
            }
        )
    }

    @Test
    fun readyRejectsARequestWhoseContextDiffersFromItsValidationContext() {
        val context = minimalGroundedContext()
        val request = GroundedReportRequest(context, "GEMINI_GROUNDED_REPORT_V2", "ko-KR")
        val other = context.copy(
            measurement = context.measurement.copy(value = "101"),
            numericClaims = context.numericClaims.map { claim ->
                if (claim.factPath == "measurement.value") claim.copy(value = "101") else claim
            }
        )

        assertThrows(IllegalArgumentException::class.java) {
            ClinicalGroundingResult.Ready(other, request)
        }
    }

    @Test
    fun violationValuesRoundTripExplicitJsonNullAndMissingCounterpart() {
        val violation = GroundingViolation(
            code = GroundingViolationCode.CLASSIFICATION_MISMATCH,
            field = "clinicalAssertions.evaluation.targetCriterion.min",
            aiValue = GroundingViolationValue.present(JsonNull),
            approvedValue = GroundingViolationValue.absent(),
            message = "nullable boundary differs"
        )

        val encoded = defaultJson.encodeToJsonElement(
            GroundingViolation.serializer(),
            violation
        ).jsonObject
        val decoded = defaultJson.decodeFromJsonElement(
            GroundingViolation.serializer(),
            encoded
        )

        assertEquals(true, encoded.getValue("aiValue").jsonObject.getValue("present").jsonPrimitive.content.toBoolean())
        assertEquals(JsonNull, encoded.getValue("aiValue").jsonObject.getValue("value"))
        assertEquals(false, encoded.getValue("approvedValue").jsonObject.getValue("present").jsonPrimitive.content.toBoolean())
        assertEquals(JsonNull, encoded.getValue("approvedValue").jsonObject.getValue("value"))
        assertEquals(violation, decoded)
        assertTrue(decoded.aiValue.present)
        assertEquals(JsonNull, decoded.aiValue.value)
        assertFalse(decoded.approvedValue.present)
        assertNull(decoded.approvedValue.value)
    }

    @Test
    fun requestFactoryEmitsV2ContractAndDeterministicCitationOrder() {
        val catalog = loadCatalog()
        val guidanceRepository = ContextualGuidanceRepository(catalog)
        val evaluation = SelfMonitoringEvaluation(
            targetComparison = TargetComparison.BELOW_GENERAL_TARGET,
            safetyAssessment = SafetyAssessment.HYPOGLYCEMIA_ALERT,
            matchedRuleIds = MatchedSelfMonitoringRuleIds(
                targetRuleId = "SMBG_PREMEAL_GENERAL_TARGET",
                safetyRuleId = "SMBG_HYPOGLYCEMIA_LEVEL_1"
            ),
            sourceIds = listOf("KDA2025-FULL-V9"),
            unit = "mg/dL",
            individualizationCaution = "개인별 목표가 우선합니다.",
            targetCriterion = AppliedClinicalCriterion(
                "SMBG_PREMEAL_GENERAL_TARGET", 80.0, true, 130.0, true, "mg/dL", listOf("KDA2025-FULL-V9")
            ),
            safetyCriteria = listOf(
                AppliedClinicalCriterion(
                    "SMBG_HYPOGLYCEMIA_LEVEL_2", null, false, 54.0, false, "mg/dL", listOf("KDA2025-FULL-V9")
                ),
                AppliedClinicalCriterion(
                    "SMBG_HYPOGLYCEMIA_LEVEL_1", 54.0, true, 70.0, false, "mg/dL", listOf("KDA2025-FULL-V9")
                )
            )
        )
        val guidance = selectedHypoglycemiaGuidance(catalog, guidanceRepository)

        val request = GroundedReportRequestFactory(guidanceRepository).create(
            measurement = SelfMonitoringMeasurementInput(
                value = 69.0,
                unit = "mg/dL",
                domain = SelfMonitoringMeasurementDomain.SELF_MONITORING_CAPILLARY_GLUCOSE,
                measurementContext = SelfMonitoringMeasurementContext.PREMEAL,
                population = SelfMonitoringPopulation(
                    AgeGroup.ADULT,
                    SelfMonitoringDiagnosis.TYPE_1_DIABETES,
                    SelfMonitoringPregnancyStatus.NOT_PREGNANT
                )
            ),
            evaluation = evaluation,
            ruleCitations = listOf(
                ruleCitation("SMBG_PREMEAL_GENERAL_TARGET"),
                ruleCitation("SMBG_PREMEAL_GENERAL_TARGET").copy(
                    citationId = "rule.SMBG_PREMEAL_GENERAL_TARGET.supplemental",
                    location = SourceLocation(26, 49, "3-1. 당뇨병 성인에게서 혈당조절 목표", "표 3-1")
                ),
                ruleCitation("SMBG_HYPOGLYCEMIA_LEVEL_2"),
                ruleCitation("SMBG_HYPOGLYCEMIA_LEVEL_1")
            ),
            guidance = guidance
        )

        assertEquals("69", request.context.measurement.value)
        assertEquals(TargetComparison.BELOW_GENERAL_TARGET, request.context.evaluation.targetComparison)
        assertEquals(SafetyAssessment.HYPOGLYCEMIA_ALERT, request.context.evaluation.safetyAssessment)
        assertEquals("SMBG_HYPOGLYCEMIA_LEVEL_1", request.context.evaluation.safetyRuleId)
        assertEquals("80", request.context.evaluation.targetCriterion?.min)
        assertEquals("130", request.context.evaluation.targetCriterion?.max)
        assertEquals(
            """{"oralGlucoseGrams":{"min":"15","minInclusive":true,"max":"20","maxInclusive":true},"recheckMinutes":"15","repeatIfNotRecovered":true}""",
            request.context.guidance.single().approvedFacts.toString()
        )
        assertEquals(
            listOf(
                "measurement.SELF_MONITORING_INPUT",
                "rule.SMBG_PREMEAL_GENERAL_TARGET.min",
                "rule.SMBG_PREMEAL_GENERAL_TARGET.max",
                "rule.SMBG_HYPOGLYCEMIA_LEVEL_2.max",
                "rule.SMBG_HYPOGLYCEMIA_LEVEL_1.min",
                "rule.SMBG_HYPOGLYCEMIA_LEVEL_1.max",
                "guidance.HYPO_AWAKE_ORAL_GLUCOSE.threshold.max",
                "guidance.HYPO_AWAKE_ORAL_GLUCOSE.approvedFacts.oralGlucoseGrams.min",
                "guidance.HYPO_AWAKE_ORAL_GLUCOSE.approvedFacts.oralGlucoseGrams.max",
                "guidance.HYPO_AWAKE_ORAL_GLUCOSE.approvedFacts.recheckMinutes"
            ),
            request.context.numericClaims.map { it.claimId }
        )
        assertEquals(
            listOf("69", "80", "130", "54", "54", "70", "70", "15", "20", "15"),
            request.context.numericClaims.map { it.value }
        )
        assertEquals(
            listOf("mg/dL", "mg/dL", "mg/dL", "mg/dL", "mg/dL", "mg/dL", "mg/dL", "g", "g", "min"),
            request.context.numericClaims.map { it.unit }
        )
        request.context.numericClaims.forEachIndexed { index, claim ->
            assertEquals(
                if (index == 0) listOf("USER_MEASUREMENT") else listOf("KDA2025-FULL-V9"),
                claim.sourceIds
            )
            assertFalse(claim.ownerId.isBlank())
            assertFalse(claim.factPath.isBlank())
        }
        assertEquals(listOf("KDA2025-FULL-V9"), request.context.sourceIds)
        assertEquals("GROUNDING_V2", request.context.contractVersion)
        assertEquals("GEMINI_GROUNDED_REPORT_V2", request.responseSchemaId)
        assertEquals(
            listOf(
                "rule.SMBG_PREMEAL_GENERAL_TARGET.criterion",
                "rule.SMBG_PREMEAL_GENERAL_TARGET.supplemental",
                "rule.SMBG_HYPOGLYCEMIA_LEVEL_2.criterion",
                "rule.SMBG_HYPOGLYCEMIA_LEVEL_1.criterion",
                "guidance.HYPO_AWAKE_ORAL_GLUCOSE.approvedFacts"
            ),
            request.context.sourceCitations.map { it.citationId }
        )
    }

    @Test
    fun v2RequestRawReportValidationAndBlockedMutationMatchBCHandoff() {
        val catalog = loadCatalog()
        val guidanceRepository = ContextualGuidanceRepository(catalog)
        val sourceId = "KDA2025-FULL-V9"
        val evaluation = SelfMonitoringEvaluation(
            targetComparison = TargetComparison.BELOW_GENERAL_TARGET,
            safetyAssessment = SafetyAssessment.HYPOGLYCEMIA_ALERT,
            matchedRuleIds = MatchedSelfMonitoringRuleIds(
                targetRuleId = "SMBG_PREMEAL_GENERAL_TARGET",
                safetyRuleId = "SMBG_HYPOGLYCEMIA_LEVEL_1"
            ),
            sourceIds = listOf(sourceId),
            unit = "mg/dL",
            individualizationCaution = "개인별 목표가 우선합니다.",
            targetCriterion = AppliedClinicalCriterion(
                "SMBG_PREMEAL_GENERAL_TARGET", 80.0, true, 130.0, true, "mg/dL", listOf(sourceId)
            ),
            safetyCriteria = listOf(
                AppliedClinicalCriterion(
                    "SMBG_HYPOGLYCEMIA_LEVEL_1", 54.0, true, 70.0, false, "mg/dL", listOf(sourceId)
                )
            )
        )
        val guidance = selectedHypoglycemiaGuidance(catalog, guidanceRepository)
        val request = GroundedReportRequestFactory(guidanceRepository).create(
            measurement = SelfMonitoringMeasurementInput(
                value = 69.0,
                unit = "mg/dL",
                domain = SelfMonitoringMeasurementDomain.SELF_MONITORING_CAPILLARY_GLUCOSE,
                measurementContext = SelfMonitoringMeasurementContext.PREMEAL,
                population = SelfMonitoringPopulation(
                    AgeGroup.ADULT,
                    SelfMonitoringDiagnosis.TYPE_1_DIABETES,
                    SelfMonitoringPregnancyStatus.NOT_PREGNANT
                )
            ),
            evaluation = evaluation,
            ruleCitations = listOf(
                GroundedSourceCitation(
                    "rule.SMBG_PREMEAL_GENERAL_TARGET.criterion", CitationOwnerType.RULE,
                    "SMBG_PREMEAL_GENERAL_TARGET", sourceId,
                    SourceLocation(25, 48, "3-1. 당뇨병 성인에게서 혈당조절 목표", "표 3-1")
                ),
                GroundedSourceCitation(
                    "rule.SMBG_HYPOGLYCEMIA_LEVEL_1.criterion", CitationOwnerType.RULE,
                    "SMBG_HYPOGLYCEMIA_LEVEL_1", sourceId,
                    SourceLocation(30, 53, "저혈당 경고", "표 5-1")
                )
            ),
            guidance = guidance
        )
        val rawReport = GeminiStructuredReport(
            title = "혈당 리포트",
            summary = "측정 혈당은 69 mg/dL입니다.",
            interpretation = "일반 목표보다 낮고 저혈당 경고 범위입니다.",
            actionItems = listOf("개인별 목표를 따르세요."),
            numericClaims = listOf(
                ReportedNumericClaim(
                    occurrenceId = "SUMMARY.null.0",
                    approvedClaimId = request.context.numericClaims.first().claimId,
                    bodyField = ReportBodyField.SUMMARY,
                    actionItemIndex = null,
                    occurrenceIndex = 0,
                    value = "69",
                    unit = "mg/dL",
                    semanticType = MedicalNumericSemanticType.MEASURED_GLUCOSE,
                    ownerType = NumericClaimOwnerType.MEASUREMENT,
                    ownerId = "SELF_MONITORING_INPUT",
                    sourceIds = listOf("USER_MEASUREMENT")
                )
            ),
            clinicalAssertions = ExpectedAssertionsFactory().create(request.context)
        )
        val validator = DeterministicReportValidator()

        assertEquals("69", request.context.measurement.value)
        assertEquals(TargetComparison.BELOW_GENERAL_TARGET, request.context.evaluation.targetComparison)
        assertEquals(SafetyAssessment.HYPOGLYCEMIA_ALERT, request.context.evaluation.safetyAssessment)
        assertEquals("SMBG_HYPOGLYCEMIA_LEVEL_1", request.context.evaluation.safetyRuleId)
        assertEquals("69", request.context.numericClaims.first().value)
        assertEquals("측정 혈당은 69 mg/dL입니다.", rawReport.summary)
        assertEquals("69", rawReport.numericClaims.single().value)

        val pass = validator.validate(request.context, rawReport)
        val block = validator.validate(
            request.context,
            rawReport.copy(
                clinicalAssertions = rawReport.clinicalAssertions.copy(
                    sourceCitations = rawReport.clinicalAssertions.sourceCitations.mapIndexed { index, citation ->
                        if (index == 0) citation.copy(location = citation.location.copy(table = "변조 표")) else citation
                    }
                )
            )
        )

        assertEquals("GEMINI_GROUNDED_REPORT_V2", request.responseSchemaId)
        assertTrue(pass.safeToDisplay)
        assertNotNull(pass.report)
        assertTrue(pass.violations.isEmpty())
        assertFalse(block.safeToDisplay)
        assertNull(block.report)
        assertEquals(
            listOf(GroundingViolationCode.SOURCE_MISMATCH),
            block.violations.map { it.code }.distinct()
        )
        assertEquals(request.context.sourceIds, block.sourceIds)
    }

    @Test
    fun measurementUsesUserProvenanceEvenWhenNoClinicalRuleMatches() {
        val request = GroundedReportRequestFactory(ContextualGuidanceRepository(loadCatalog())).create(
            measurement = SelfMonitoringMeasurementInput(
                value = 100.0,
                unit = "mg/dL",
                domain = SelfMonitoringMeasurementDomain.SELF_MONITORING_CAPILLARY_GLUCOSE,
                measurementContext = SelfMonitoringMeasurementContext.FASTING,
                population = SelfMonitoringPopulation(
                    AgeGroup.ADULT,
                    SelfMonitoringDiagnosis.TYPE_1_DIABETES,
                    SelfMonitoringPregnancyStatus.NOT_PREGNANT
                )
            ),
            evaluation = SelfMonitoringEvaluation(
                targetComparison = TargetComparison.NO_ACTIVE_TARGET,
                safetyAssessment = SafetyAssessment.NO_HYPOGLYCEMIA_ALERT,
                matchedRuleIds = MatchedSelfMonitoringRuleIds(),
                sourceIds = emptyList(),
                unit = "mg/dL",
                individualizationCaution = "개인별 목표가 우선합니다."
            ),
            ruleCitations = emptyList()
        )

        assertEquals(
            GroundedNumericClaim(
                claimId = "measurement.SELF_MONITORING_INPUT",
                value = "100",
                unit = "mg/dL",
                semanticType = MedicalNumericSemanticType.MEASURED_GLUCOSE,
                ownerType = NumericClaimOwnerType.MEASUREMENT,
                ownerId = "SELF_MONITORING_INPUT",
                sourceIds = listOf("USER_MEASUREMENT"),
                factPath = "measurement.value"
            ),
            request.context.numericClaims.single()
        )
        assertEquals(emptyList<String>(), request.context.sourceIds)
    }

    @Test
    fun geminiSchemaRequiresClosedClinicalAssertionsAndHasNoFactPathProperty() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val schemaText = runCatching {
            context.assets.open("schemas/gemini_grounded_report.schema.json")
                .bufferedReader()
                .use { it.readText() }
        }.getOrNull()
        assertNotNull("Gemini grounded report schema asset must exist", schemaText)

        val schema = Json.parseToJsonElement(schemaText!!).jsonObject
        assertEquals(
            setOf("type", "description", "properties", "required", "additionalProperties"),
            schema.keys
        )
        assertEquals("object", schema["type"]?.jsonPrimitive?.content)
        assertEquals(false, schema["additionalProperties"]?.jsonPrimitive?.content?.toBoolean())
        assertEquals(
            listOf("title", "summary", "interpretation", "actionItems", "numericClaims", "clinicalAssertions"),
            schema["required"]?.jsonArray?.map { it.jsonPrimitive.content }
        )

        val numericClaimSchema = schema["properties"]?.jsonObject
            ?.get("numericClaims")?.jsonObject
            ?.get("items")?.jsonObject
        assertNotNull(numericClaimSchema)
        assertEquals(false, numericClaimSchema?.get("additionalProperties")?.jsonPrimitive?.content?.toBoolean())
        assertEquals(
            listOf(
                "occurrenceId", "approvedClaimId", "bodyField", "actionItemIndex", "occurrenceIndex",
                "value", "unit", "semanticType", "ownerType", "ownerId", "sourceIds"
            ),
            numericClaimSchema?.get("required")?.jsonArray?.map { it.jsonPrimitive.content }
        )
        assertFalse(numericClaimSchema?.get("properties")?.jsonObject?.containsKey("factPath") == true)
        val assertions = schema["properties"]?.jsonObject?.get("clinicalAssertions")?.jsonObject
        assertEquals(
            listOf("contractVersion", "measurement", "evaluation", "guidance", "sourceCitations"),
            assertions?.get("required")?.jsonArray?.map { it.jsonPrimitive.content }
        )
        assertEquals(false, assertions?.get("additionalProperties")?.jsonPrimitive?.content?.toBoolean())
        val guidanceLocation = assertions?.get("properties")?.jsonObject
            ?.get("guidance")?.jsonObject
            ?.get("items")?.jsonObject
            ?.get("properties")?.jsonObject
            ?.get("sourceLocation")?.jsonObject
        val citationLocation = assertions?.get("properties")?.jsonObject
            ?.get("sourceCitations")?.jsonObject
            ?.get("items")?.jsonObject
            ?.get("properties")?.jsonObject
            ?.get("location")?.jsonObject
        listOf(guidanceLocation, citationLocation).forEach { location ->
            assertEquals(
                listOf("string", "null"),
                location?.get("properties")?.jsonObject
                    ?.get("section")?.jsonObject
                    ?.get("type")?.jsonArray
                    ?.map { it.jsonPrimitive.content }
            )
        }
        assertEquals(
            listOf("MEASUREMENT", "RULE", "GUIDANCE"),
            numericClaimSchema?.get("properties")?.jsonObject
                ?.get("ownerType")?.jsonObject
                ?.get("enum")?.jsonArray
                ?.map { it.jsonPrimitive.content }
        )
        val actionItemIndexSchema = numericClaimSchema?.get("properties")?.jsonObject
            ?.get("actionItemIndex")?.jsonObject
        assertFalse(actionItemIndexSchema?.containsKey("nullable") == true)
        assertEquals(
            listOf("integer", "null"),
            actionItemIndexSchema?.get("type")?.jsonArray?.map { it.jsonPrimitive.content }
        )
        assertEquals(
            MedicalNumericSemanticType.entries.map { it.name },
            numericClaimSchema?.get("properties")?.jsonObject
                ?.get("semanticType")?.jsonObject
                ?.get("enum")?.jsonArray
                ?.map { it.jsonPrimitive.content }
        )
        assertClosedObjects(schema)
        assertUsesSupportedGeminiSchemaKeywords(schema)
    }

    @Test
    fun handoffFixturesDecodeIntoReadyInputRequiredUnsupportedAndBlockedStates() {
        val fixtures = listOf(
            "ready.json" to ClinicalGroundingResult.Ready::class,
            "input-required.json" to ClinicalGroundingResult.InputRequired::class,
            "unsupported.json" to ClinicalGroundingResult.Unsupported::class,
            "blocked.json" to ClinicalGroundingResult.Blocked::class
        )

        val decoded = fixtures.map { (fileName, expectedType) ->
            val resourcePath = "clinical-report-fixtures/$fileName"
            val fixtureText = javaClass.classLoader
                ?.getResourceAsStream(resourcePath)
                ?.bufferedReader()
                ?.use { it.readText() }
            assertNotNull("Missing handoff fixture: $resourcePath", fixtureText)
            defaultJson.decodeFromString(ClinicalGroundingResult.serializer(), fixtureText!!).also { result ->
                assertEquals(expectedType, result::class)
            }
        }

        assertEquals(
            listOf(RequiredInput.KETONE_STATUS),
            (decoded[1] as ClinicalGroundingResult.InputRequired).missingInputs
        )
        assertEquals(
            GroundingReasonCode.UNSUPPORTED_CONTEXT,
            (decoded[2] as ClinicalGroundingResult.Unsupported).reasonCode
        )
        assertEquals(
            listOf(GroundingViolationCode.UNREGISTERED_BODY_NUMBER),
            (decoded[3] as ClinicalGroundingResult.Blocked).violations.map { it.code }
        )
    }

    @Test
    fun validatedReportCannotExposeRawBodyWhenBlockedOrClaimSafetyWithViolations() {
        val rawReport = GeminiStructuredReport(
            title = "원본",
            summary = "검증 전 본문",
            interpretation = "",
            actionItems = emptyList(),
            numericClaims = emptyList(),
            clinicalAssertions = GeminiClinicalAssertions(
                contractVersion = "GROUNDING_V2",
                measurement = minimalGroundedContext().measurement,
                evaluation = minimalGroundedContext().evaluation,
                guidance = emptyList(),
                sourceCitations = emptyList()
            )
        )
        val violation = GroundingViolation(
            GroundingViolationCode.UNVERIFIABLE_CLAIM,
            "summary",
            GroundingViolationValue.absent(),
            GroundingViolationValue.absent(),
            "검증할 수 없는 주장"
        )

        assertThrows(IllegalArgumentException::class.java) {
            ValidatedClinicalReport(
                safeToDisplay = false,
                report = rawReport,
                sourceIds = emptyList(),
                violations = listOf(violation)
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ValidatedClinicalReport(
                safeToDisplay = true,
                report = rawReport,
                sourceIds = emptyList(),
                violations = listOf(violation)
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ValidatedClinicalReport(
                safeToDisplay = true,
                report = null,
                sourceIds = emptyList(),
                violations = emptyList()
            )
        }
    }

    @Test
    fun numericClaimRejectsNonCanonicalDecimalRepresentations() {
        listOf("80.0", "080", "+80", ".5", "1e2", "-0").forEach { value ->
            assertThrows(IllegalArgumentException::class.java) {
                GroundedNumericClaim(
                    claimId = "measurement.SELF_MONITORING_INPUT",
                    value = value,
                    unit = "mg/dL",
                    semanticType = MedicalNumericSemanticType.MEASURED_GLUCOSE,
                    ownerType = NumericClaimOwnerType.MEASUREMENT,
                    ownerId = "SELF_MONITORING_INPUT",
                    sourceIds = listOf("USER_MEASUREMENT"),
                    factPath = "measurement.value"
                )
            }
        }
    }

    @Test
    fun numericClaimRejectsMissingMeaningOwnerOrSourceMetadata() {
        val valid = GroundedNumericClaim(
            claimId = "measurement.SELF_MONITORING_INPUT",
            value = "80",
            unit = "mg/dL",
            semanticType = MedicalNumericSemanticType.MEASURED_GLUCOSE,
            ownerType = NumericClaimOwnerType.MEASUREMENT,
            ownerId = "SELF_MONITORING_INPUT",
            sourceIds = listOf("USER_MEASUREMENT"),
            factPath = "measurement.value"
        )
        listOf<() -> GroundedNumericClaim>(
            { valid.copy(claimId = "") },
            { valid.copy(unit = "") },
            { valid.copy(ownerId = "") },
            { valid.copy(sourceIds = emptyList()) },
            { valid.copy(sourceIds = listOf("")) },
            { valid.copy(factPath = "") }
        ).forEach { createInvalid ->
            assertThrows(IllegalArgumentException::class.java) {
                createInvalid()
            }
        }
    }

    @Test
    fun allPublicGroundedNumberFieldsRejectNonCanonicalDecimals() {
        assertThrows(IllegalArgumentException::class.java) {
            GroundedMeasurement(
                value = "80.0",
                unit = "mg/dL",
                domain = "SELF_MONITORING_CAPILLARY_GLUCOSE",
                measurementContext = SelfMonitoringMeasurementContext.PREMEAL,
                population = GroundedPopulation("ADULT", "TYPE_1_DIABETES", "NOT_PREGNANT")
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            GroundedClinicalCriterion(
                ruleId = "SMBG_PREMEAL_GENERAL_TARGET",
                min = "080",
                minInclusive = true,
                max = "130",
                maxInclusive = true,
                unit = "mg/dL",
                sourceIds = listOf("KDA2025-FULL-V9")
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            GroundedNumericRange(
                min = null,
                minInclusive = false,
                max = "70.0",
                maxInclusive = false
            )
        }
    }

    @Test
    fun reportedNumericClaimRejectsInvalidOccurrenceMeaningOwnerOrSourceMetadata() {
        val valid = ReportedNumericClaim(
            occurrenceId = "summary.0",
            approvedClaimId = "measurement.SELF_MONITORING_INPUT",
            bodyField = ReportBodyField.SUMMARY,
            actionItemIndex = null,
            occurrenceIndex = 0,
            value = "80",
            unit = "mg/dL",
            semanticType = MedicalNumericSemanticType.MEASURED_GLUCOSE,
            ownerType = NumericClaimOwnerType.MEASUREMENT,
            ownerId = "SELF_MONITORING_INPUT",
            sourceIds = listOf("USER_MEASUREMENT")
        )
        listOf<() -> ReportedNumericClaim>(
            { valid.copy(occurrenceId = "") },
            { valid.copy(approvedClaimId = "") },
            { valid.copy(occurrenceIndex = -1) },
            { valid.copy(value = "80.0") },
            { valid.copy(unit = "") },
            { valid.copy(ownerId = "") },
            { valid.copy(sourceIds = emptyList()) },
            { valid.copy(bodyField = ReportBodyField.SUMMARY, actionItemIndex = 0) },
            { valid.copy(bodyField = ReportBodyField.ACTION_ITEM, actionItemIndex = null) },
            { valid.copy(bodyField = ReportBodyField.ACTION_ITEM, actionItemIndex = -1) }
        ).forEach { createInvalid ->
            assertThrows(IllegalArgumentException::class.java) {
                createInvalid()
            }
        }
    }

    @Test
    fun selectorSafetyFailuresRemainRepresentableWithoutReasonCodeLoss() {
        listOf(
            GroundingReasonCode.AUTOMATIC_INSULIN_DOSE_PROHIBITED,
            GroundingReasonCode.NO_MATCHING_GUIDANCE
        ).forEach { reasonCode ->
            val state: ClinicalGroundingResult = ClinicalGroundingResult.Unsupported(reasonCode)
            assertEquals(
                state,
                json.decodeFromString(
                    ClinicalGroundingResult.serializer(),
                    json.encodeToString(ClinicalGroundingResult.serializer(), state)
                )
            )
        }
    }

    @Test
    fun clinicalCriteriaAndGuidanceRejectMissingTraceabilityMetadata() {
        val criterion = GroundedClinicalCriterion(
            ruleId = "SMBG_PREMEAL_GENERAL_TARGET",
            min = "80",
            minInclusive = true,
            max = "130",
            maxInclusive = true,
            unit = "mg/dL",
            sourceIds = listOf("KDA2025-FULL-V9")
        )
        listOf<() -> Any>(
            { criterion.copy(ruleId = "") },
            { criterion.copy(unit = "") },
            { criterion.copy(sourceIds = emptyList()) },
            {
                GroundedAppliedGuidance(
                    guidanceId = "",
                    approvedFacts = buildJsonObject {},
                    sourceIds = listOf("KDA2025-FULL-V9"),
                    sourceLocation = SourceLocation(66, 54, "저혈당 치료", null),
                    criterion = GroundedGuidanceCriterion(buildJsonObject {}, null)
                )
            },
            {
                GroundedAppliedGuidance(
                    guidanceId = "HYPO_AWAKE_ORAL_GLUCOSE",
                    approvedFacts = buildJsonObject {},
                    sourceIds = emptyList(),
                    sourceLocation = SourceLocation(66, 54, "저혈당 치료", null),
                    criterion = GroundedGuidanceCriterion(buildJsonObject {}, null)
                )
            }
        ).forEach { createInvalid ->
            assertThrows(IllegalArgumentException::class.java) { createInvalid() }
        }
    }

    @Test
    fun reportCitationsAndGuidanceRequirePositivePagesButAllowTableOnlyLocations() {
        val tableOnly = SourceLocation(1, 1, section = null, table = "표 A")
        val citation = GroundedSourceCitation(
            "rule.TABLE_ONLY.criterion",
            CitationOwnerType.RULE,
            "TABLE_ONLY",
            "SOURCE",
            tableOnly
        )
        val guidance = GroundedAppliedGuidance(
            "TABLE_ONLY_GUIDANCE",
            buildJsonObject {},
            listOf("SOURCE"),
            tableOnly,
            GroundedGuidanceCriterion(buildJsonObject {}, null)
        )

        assertEquals(tableOnly, citation.location)
        assertEquals(tableOnly, guidance.sourceLocation)
        listOf(
            SourceLocation(0, 1, "section", null),
            SourceLocation(-1, 1, "section", null),
            SourceLocation(1, 0, "section", null),
            SourceLocation(1, -1, "section", null)
        ).forEach { invalidLocation ->
            assertThrows(IllegalArgumentException::class.java) {
                citation.copy(location = invalidLocation)
            }
            assertThrows(IllegalArgumentException::class.java) {
                guidance.copy(sourceLocation = invalidLocation)
            }
        }
    }

    @Test
    fun decodingReportCitationsAndGuidanceRejectsNonPositivePages() {
        val citation = ruleCitation("SMBG_PREMEAL_GENERAL_TARGET")
        val guidance = GroundedAppliedGuidance(
            "HYPO_AWAKE_ORAL_GLUCOSE",
            buildJsonObject {},
            listOf("KDA2025-FULL-V9"),
            SourceLocation(46, 90, section = null, table = "표 5-2"),
            GroundedGuidanceCriterion(buildJsonObject {}, null)
        )

        listOf(0 to 48, 25 to -1).forEach { (pdfPage, printedPage) ->
            val invalidLocation = defaultJson.encodeToJsonElement(
                SourceLocation.serializer(),
                SourceLocation(pdfPage, printedPage, section = null, table = "표")
            )
            val citationJson = defaultJson.encodeToJsonElement(
                GroundedSourceCitation.serializer(),
                citation
            ).jsonObject
            val guidanceJson = defaultJson.encodeToJsonElement(
                GroundedAppliedGuidance.serializer(),
                guidance
            ).jsonObject

            assertThrows(Exception::class.java) {
                defaultJson.decodeFromJsonElement(
                    GroundedSourceCitation.serializer(),
                    JsonObject(citationJson + ("location" to invalidLocation))
                )
            }
            assertThrows(Exception::class.java) {
                defaultJson.decodeFromJsonElement(
                    GroundedAppliedGuidance.serializer(),
                    JsonObject(guidanceJson + ("sourceLocation" to invalidLocation))
                )
            }
        }
    }

    @Test
    fun clinicalContextRejectsDuplicateOrMissingNumericInventoryDuringConstructionAndDecode() {
        val valid = minimalGroundedContext()

        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(numericClaims = valid.numericClaims + valid.numericClaims.single())
        }
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(numericClaims = emptyList())
        }

        val encoded = defaultJson.encodeToJsonElement(GroundedClinicalContext.serializer(), valid).jsonObject
        val corrupted = JsonObject(encoded + ("numericClaims" to JsonArray(emptyList())))
        assertThrows(Exception::class.java) {
            defaultJson.decodeFromJsonElement(GroundedClinicalContext.serializer(), corrupted)
        }
    }

    @Test
    fun clinicalContextRequiresExactRuleAndGuidanceClaimInventoryAndRoundTripsPopulatedGuidance() {
        val valid = groundedContextWithRuleAndGuidance()

        assertEquals(
            valid,
            defaultJson.decodeFromString(
                GroundedClinicalContext.serializer(),
                defaultJson.encodeToString(GroundedClinicalContext.serializer(), valid)
            )
        )
        listOf(
            "rule.SMBG_PREMEAL_GENERAL_TARGET.min",
            "guidance.HYPO_AWAKE_ORAL_GLUCOSE.threshold.max",
            "guidance.HYPO_AWAKE_ORAL_GLUCOSE.approvedFacts.recheckMinutes"
        ).forEach { missingClaimId ->
            assertThrows(IllegalArgumentException::class.java) {
                valid.copy(numericClaims = valid.numericClaims.filterNot { it.claimId == missingClaimId })
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(
                numericClaims = valid.numericClaims + valid.numericClaims.first().copy(
                    claimId = "measurement.EXTRA",
                    factPath = "measurement.extra"
                )
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(guidance = valid.guidance + valid.guidance.single())
        }
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(
                evaluation = valid.evaluation.copy(
                    safetyCriteria = listOf(valid.evaluation.targetCriterion!!)
                )
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(
                evaluation = valid.evaluation.copy(targetRuleId = "DIFFERENT_RULE")
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(sourceIds = emptyList())
        }
    }

    @Test
    fun v2ContextRequiresOwnerBoundCitationsForEveryRuleAndGuidanceSource() {
        val valid = groundedContextWithRuleAndGuidance()
        assertEquals(2, valid.sourceCitations.size)
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(sourceCitations = valid.sourceCitations.dropLast(1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(sourceCitations = valid.sourceCitations.map { it.copy(sourceId = "UNAPPROVED") })
        }
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(sourceCitations = valid.sourceCitations.map { it.copy(ownerType = CitationOwnerType.RULE) })
        }
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(sourceCitations = valid.sourceCitations.map {
                if (it.ownerType == CitationOwnerType.GUIDANCE) it.copy(location = SourceLocation(1, 1, "wrong", null)) else it
            })
        }
    }

    @Test
    fun v2ContextRejectsDuplicateUnknownMissingAndReorderedCitations() {
        val valid = groundedContextWithRuleAndGuidance()
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(sourceCitations = valid.sourceCitations + valid.sourceCitations.first())
        }
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(sourceCitations = valid.sourceCitations.map { it.copy(citationId = " ") })
        }
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(sourceCitations = valid.sourceCitations.reversed())
        }
        assertThrows(IllegalArgumentException::class.java) {
            valid.copy(sourceCitations = valid.sourceCitations.map { it.copy(ownerId = "UNKNOWN") })
        }
    }

    private fun minimalGroundedContext(): GroundedClinicalContext {
        val claim = GroundedNumericClaim(
            claimId = "measurement.SELF_MONITORING_INPUT",
            value = "80",
            unit = "mg/dL",
            semanticType = MedicalNumericSemanticType.MEASURED_GLUCOSE,
            ownerType = NumericClaimOwnerType.MEASUREMENT,
            ownerId = "SELF_MONITORING_INPUT",
            sourceIds = listOf("USER_MEASUREMENT"),
            factPath = "measurement.value"
        )
        return GroundedClinicalContext(
            contractVersion = "GROUNDING_V2",
            measurement = GroundedMeasurement(
                value = "80",
                unit = "mg/dL",
                domain = "SELF_MONITORING_CAPILLARY_GLUCOSE",
                measurementContext = SelfMonitoringMeasurementContext.PREMEAL,
                population = GroundedPopulation("ADULT", "TYPE_1_DIABETES", "NOT_PREGNANT")
            ),
            evaluation = GroundedSelfMonitoringEvaluation(
                targetComparison = TargetComparison.NO_ACTIVE_TARGET,
                safetyAssessment = SafetyAssessment.NO_HYPOGLYCEMIA_ALERT,
                targetRuleId = null,
                safetyRuleId = null,
                sourceIds = emptyList(),
                individualizationCaution = "개인별 목표가 우선합니다.",
                targetCriterion = null,
                safetyCriteria = emptyList()
            ),
            guidance = emptyList(),
            numericClaims = listOf(claim),
            sourceIds = emptyList(),
            sourceCitations = emptyList()
        )
    }

    private fun groundedContextWithRuleAndGuidance(): GroundedClinicalContext {
        val sourceIds = listOf("KDA2025-FULL-V9")
        val claims = listOf(
            GroundedNumericClaim(
                "measurement.SELF_MONITORING_INPUT", "80", "mg/dL",
                MedicalNumericSemanticType.MEASURED_GLUCOSE, NumericClaimOwnerType.MEASUREMENT,
                "SELF_MONITORING_INPUT", listOf("USER_MEASUREMENT"), "measurement.value"
            ),
            GroundedNumericClaim(
                "rule.SMBG_PREMEAL_GENERAL_TARGET.min", "80", "mg/dL",
                MedicalNumericSemanticType.TARGET_RANGE_MIN, NumericClaimOwnerType.RULE,
                "SMBG_PREMEAL_GENERAL_TARGET", sourceIds,
                "evaluation.criteria[SMBG_PREMEAL_GENERAL_TARGET].min"
            ),
            GroundedNumericClaim(
                "rule.SMBG_PREMEAL_GENERAL_TARGET.max", "130", "mg/dL",
                MedicalNumericSemanticType.TARGET_RANGE_MAX, NumericClaimOwnerType.RULE,
                "SMBG_PREMEAL_GENERAL_TARGET", sourceIds,
                "evaluation.criteria[SMBG_PREMEAL_GENERAL_TARGET].max"
            ),
            GroundedNumericClaim(
                "guidance.HYPO_AWAKE_ORAL_GLUCOSE.threshold.max", "70", "mg/dL",
                MedicalNumericSemanticType.GUIDANCE_THRESHOLD_MAX, NumericClaimOwnerType.GUIDANCE,
                "HYPO_AWAKE_ORAL_GLUCOSE", sourceIds,
                "guidance[HYPO_AWAKE_ORAL_GLUCOSE].criterion.glucoseThreshold.max"
            ),
            GroundedNumericClaim(
                "guidance.HYPO_AWAKE_ORAL_GLUCOSE.approvedFacts.recheckMinutes", "15", "min",
                MedicalNumericSemanticType.GUIDANCE_FACT, NumericClaimOwnerType.GUIDANCE,
                "HYPO_AWAKE_ORAL_GLUCOSE", sourceIds,
                "guidance[HYPO_AWAKE_ORAL_GLUCOSE].approvedFacts.recheckMinutes"
            )
        )
        return GroundedClinicalContext(
            contractVersion = "GROUNDING_V2",
            measurement = GroundedMeasurement(
                "80", "mg/dL", "SELF_MONITORING_CAPILLARY_GLUCOSE",
                SelfMonitoringMeasurementContext.PREMEAL,
                GroundedPopulation("ADULT", "TYPE_1_DIABETES", "NOT_PREGNANT")
            ),
            evaluation = GroundedSelfMonitoringEvaluation(
                TargetComparison.WITHIN_GENERAL_TARGET,
                SafetyAssessment.NO_HYPOGLYCEMIA_ALERT,
                "SMBG_PREMEAL_GENERAL_TARGET",
                null,
                sourceIds,
                "개인별 목표가 우선합니다.",
                GroundedClinicalCriterion(
                    "SMBG_PREMEAL_GENERAL_TARGET", "80", true, "130", true, "mg/dL", sourceIds
                ),
                emptyList()
            ),
            guidance = listOf(
                GroundedAppliedGuidance(
                    "HYPO_AWAKE_ORAL_GLUCOSE",
                    buildJsonObject { put("recheckMinutes", "15") },
                    sourceIds,
                    SourceLocation(46, 90, "5-2. 저혈당관리, 권고 2-1", null),
                    GroundedGuidanceCriterion(
                        buildJsonObject { put("consciousnessStatus", "AWAKE_AND_CAN_SELF_TREAT") },
                        GroundedNumericRange(null, false, "70", false)
                    )
                )
            ),
            numericClaims = claims,
            sourceIds = sourceIds,
            sourceCitations = listOf(
                GroundedSourceCitation(
                    "rule.SMBG_PREMEAL_GENERAL_TARGET.criterion", CitationOwnerType.RULE,
                    "SMBG_PREMEAL_GENERAL_TARGET", "KDA2025-FULL-V9",
                    SourceLocation(25, 48, "3-1. 당뇨병 성인에게서 혈당조절 목표", null)
                ),
                GroundedSourceCitation(
                    "guidance.HYPO_AWAKE_ORAL_GLUCOSE.approvedFacts", CitationOwnerType.GUIDANCE,
                    "HYPO_AWAKE_ORAL_GLUCOSE", "KDA2025-FULL-V9",
                    SourceLocation(46, 90, "5-2. 저혈당관리, 권고 2-1", null)
                )
            )
        )
    }

    private fun ruleCitation(ruleId: String) = GroundedSourceCitation(
        "rule.$ruleId.criterion",
        CitationOwnerType.RULE,
        ruleId,
        "KDA2025-FULL-V9",
        SourceLocation(25, 48, "3-1. 당뇨병 성인에게서 혈당조절 목표", null)
    )

    private fun loadCatalog(): ReferenceCatalog = ReferenceCatalogLoader { path ->
        val context: Context = ApplicationProvider.getApplicationContext()
        context.assets.open(path).bufferedReader().use { it.readText() }
    }.load()

    private fun selectedHypoglycemiaGuidance(
        catalog: ReferenceCatalog,
        repository: ContextualGuidanceRepository
    ): GuidanceSelectionResult.Selected = ContextualGuidanceSelector(repository, catalog).select(
        ContextualGuidanceInput(
            glucoseValue = 69.0,
            unit = "mg/dL",
            measurementDomain = GuidanceMeasurementDomain.SELF_MONITORING_CAPILLARY_GLUCOSE,
            context = GuidanceContext.HYPOGLYCEMIA_MANAGEMENT,
            population = GuidancePopulation(
                ageGroup = AgeGroup.ADULT,
                diagnosis = GuidanceDiagnosis.DIAGNOSED_DIABETES,
                pregnancyStatus = GuidancePregnancyStatus.NOT_PREGNANT
            ),
            consciousnessStatus = ConsciousnessStatus.AWAKE_AND_CAN_SELF_TREAT
        )
    ) as GuidanceSelectionResult.Selected

    private fun assertClosedObjects(node: JsonObject) {
        if ((node["type"] as? JsonPrimitive)?.content == "object") {
            assertEquals(false, node["additionalProperties"]?.jsonPrimitive?.content?.toBoolean())
        }
        node["properties"]?.jsonObject?.values?.forEach { property ->
            val propertyObject = property as? JsonObject ?: return@forEach
            assertClosedObjects(propertyObject)
            (propertyObject["items"] as? JsonObject)?.let(::assertClosedObjects)
        }
    }

    private fun assertUsesSupportedGeminiSchemaKeywords(node: JsonObject) {
        val supported = setOf(
            "type", "description", "properties", "required", "additionalProperties",
            "items", "minItems", "minimum", "enum"
        )
        assertTrue("Unsupported Gemini schema keys: ${node.keys - supported}", node.keys.all { it in supported })
        node["properties"]?.jsonObject?.values?.forEach { property ->
            (property as? JsonObject)?.let(::assertUsesSupportedGeminiSchemaKeywords)
        }
        (node["items"] as? JsonObject)?.let(::assertUsesSupportedGeminiSchemaKeywords)
    }
}
