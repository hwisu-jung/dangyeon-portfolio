package com.example.data.clinical.report

import com.example.data.clinical.evaluation.SafetyAssessment
import com.example.data.clinical.evaluation.SelfMonitoringMeasurementContext
import com.example.data.clinical.evaluation.TargetComparison
import com.example.data.clinical.reference.common.SourceLocation
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DeterministicReportValidatorTest {
    private val validator = DeterministicReportValidator()

    @Test
    fun exactApprovedAssertionsPassAndRetainTheReport() {
        val context = approvedContext()
        val report = validReport(context)

        val result = validator.validate(context, report)

        assertTrue(result.safeToDisplay)
        assertSame(report, result.report)
        assertEquals(context.sourceIds, result.sourceIds)
        assertTrue(result.violations.isEmpty())
    }

    @Test
    fun changedAssertionLeafBlocksTheReportWithThePreciseViolation() {
        val context = approvedContext()
        assertionMutations().forEach { mutation ->
            val result = validator.validate(
                context,
                validReport(context).copy(clinicalAssertions = mutation.mutate(ExpectedAssertionsFactory().create(context)))
            )

            assertFalse(mutation.field, result.safeToDisplay)
            assertNull(mutation.field, result.report)
            assertEquals(context.sourceIds, result.sourceIds)
            val firstViolation = result.violations.first()
            assertEquals(mutation.code, firstViolation.code)
            assertEquals(mutation.field, firstViolation.field)
            assertEquals(v(mutation.expectedAiValue), firstViolation.aiValue)
            assertEquals(v(mutation.expectedApprovedValue), firstViolation.approvedValue)
            assertEquals("Gemini assertion differs from the approved context.", firstViolation.message)
        }
    }

    @Test
    fun sourceCitationTableMutationBlocksAndRemovesTheRawReport() {
        val context = approvedContext()
        val assertions = ExpectedAssertionsFactory().create(context)
        val report = validReport(context).copy(
            clinicalAssertions = assertions.copy(
                sourceCitations = assertions.sourceCitations.replaceFirst { citation ->
                    citation.copy(location = citation.location.copy(table = "변조 표"))
                }
            )
        )

        val result = validator.validate(context, report)

        assertFalse(result.safeToDisplay)
        assertNull(result.report)
        assertEquals(listOf(GroundingViolationCode.SOURCE_MISMATCH), result.violations.map { it.code }.distinct())
        assertEquals(context.sourceIds, result.sourceIds)
    }

    @Test
    fun missingNullableObjectReportsItsFirstLeafAndPreservesJsonNull() {
        val context = approvedContext()
        val actual = ExpectedAssertionsFactory().create(context).copy(
            evaluation = context.evaluation.copy(targetCriterion = null)
        )

        val violation = validator.validate(context, validReport(context).copy(clinicalAssertions = actual)).violations.single()

        assertEquals(GroundingViolationCode.CLASSIFICATION_MISMATCH, violation.code)
        assertEquals("clinicalAssertions.evaluation.targetCriterion.ruleId", violation.field)
        assertEquals(GroundingViolationValue.present(JsonNull), violation.aiValue)
        assertEquals(
            GroundingViolationValue.present(JsonPrimitive("SMBG_PREMEAL_GENERAL_TARGET")),
            violation.approvedValue
        )
    }

    @Test
    fun nestedExtraApprovedFactReportsTheFirstExtraLeaf() {
        val context = approvedContext()
        val actual = ExpectedAssertionsFactory().create(context).copy(
            guidance = ExpectedAssertionsFactory().create(context).guidance.replaceFirst { guidance ->
                guidance.copy(
                    approvedFacts = buildJsonObject {
                        put("recheckMinutes", "15")
                        put("unapproved", buildJsonObject { put("nested", "value") })
                    }
                )
            }
        )

        val violation = validator.validate(context, validReport(context).copy(clinicalAssertions = actual)).violations.single()

        assertEquals(GroundingViolationCode.GUIDANCE_MISMATCH, violation.code)
        assertEquals("clinicalAssertions.guidance[0].approvedFacts.unapproved.nested", violation.field)
        assertEquals(GroundingViolationValue.present(JsonPrimitive("value")), violation.aiValue)
        assertEquals(GroundingViolationValue.absent(), violation.approvedValue)
    }

    @Test
    fun nestedExtraApprovedFactReportsEveryExtraLeafInInsertionOrder() {
        val context = approvedContext()
        val actual = ExpectedAssertionsFactory().create(context).copy(
            guidance = ExpectedAssertionsFactory().create(context).guidance.replaceFirst { guidance ->
                guidance.copy(
                    approvedFacts = buildJsonObject {
                        put("recheckMinutes", "15")
                        put("unapproved", buildJsonObject {
                            put("first", "one")
                            put("second", "two")
                        })
                    }
                )
            }
        )

        val violations = validator.validate(
            context,
            validReport(context).copy(clinicalAssertions = actual)
        ).violations

        assertEquals(
            listOf(
                "clinicalAssertions.guidance[0].approvedFacts.unapproved.first",
                "clinicalAssertions.guidance[0].approvedFacts.unapproved.second"
            ),
            violations.map { it.field }
        )
        assertEquals(
            listOf(
                GroundingViolationValue.present(JsonPrimitive("one")),
                GroundingViolationValue.present(JsonPrimitive("two"))
            ),
            violations.map { it.aiValue }
        )
        assertEquals(
            listOf(GroundingViolationValue.absent(), GroundingViolationValue.absent()),
            violations.map { it.approvedValue }
        )
    }

    @Test
    fun extraStructuredGuidanceReportsItsFirstLeaf() {
        val context = approvedContext()
        val expected = ExpectedAssertionsFactory().create(context)
        val actual = expected.copy(
            guidance = expected.guidance + expected.guidance.first().copy(guidanceId = "EXTRA_GUIDANCE")
        )

        val violation = validator.validate(context, validReport(context).copy(clinicalAssertions = actual)).violations.single()

        assertEquals(GroundingViolationCode.GUIDANCE_MISMATCH, violation.code)
        assertEquals("clinicalAssertions.guidance[2].guidanceId", violation.field)
        assertEquals(GroundingViolationValue.present(JsonPrimitive("EXTRA_GUIDANCE")), violation.aiValue)
        assertEquals(GroundingViolationValue.absent(), violation.approvedValue)
    }

    @Test
    fun multipleAssertionMutationsAreReportedInPhaseThenPathOrder() {
        val context = approvedContext()
        val expected = ExpectedAssertionsFactory().create(context)
        val actual = expected.copy(
            contractVersion = "GROUNDING_V3",
            measurement = expected.measurement.copy(value = "81"),
            evaluation = expected.evaluation.copy(targetComparison = TargetComparison.ABOVE_GENERAL_TARGET),
            guidance = expected.guidance.replaceFirst { it.copy(guidanceId = "OTHER_GUIDANCE") },
            sourceCitations = expected.sourceCitations.replaceFirst { it.copy(sourceId = "OTHER_SOURCE") }
        )

        val result = validator.validate(context, validReport(context).copy(clinicalAssertions = actual))

        assertFalse(result.safeToDisplay)
        assertNull(result.report)
        assertEquals(
            listOf(
                "clinicalAssertions.contractVersion",
                "clinicalAssertions.measurement.value",
                "clinicalAssertions.evaluation.targetComparison",
                "clinicalAssertions.guidance[0].guidanceId",
                "clinicalAssertions.sourceCitations[0].sourceId"
            ),
            result.violations.map { it.field }
        )
    }

    @Test
    fun registeredApprovedOccurrencePasses() {
        val context = approvedContext()
        val report = validReport(context)

        val result = validator.validate(context, report)

        assertTrue(result.safeToDisplay)
        assertSame(report, result.report)
        assertEquals(context.sourceIds, result.sourceIds)
        assertTrue(result.violations.isEmpty())
    }

    @Test
    fun unregisteredBodyNumberBlocksWholeReport() {
        val context = approvedContext()
        val report = validReport(context).copy(
            summary = "측정 혈당은 999 mg/dL입니다.",
            numericClaims = emptyList()
        )

        val result = validator.validate(context, report)

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.UNREGISTERED_BODY_NUMBER, result.violations.single().code)
    }

    @Test
    fun repeatedBodyNumberRequiresOneClaimPerOccurrence() {
        val context = approvedContext()
        val approved = context.numericClaims.first()
        val report = validReport(context).copy(
            summary = "혈당은 80 mg/dL이며 다시 80 mg/dL입니다.",
            numericClaims = listOf(occurrenceClaim(approved, ReportBodyField.SUMMARY, 0))
        )

        val result = validator.validate(context, report)

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.UNREGISTERED_BODY_NUMBER, result.violations.single().code)
    }

    @Test
    fun sameOccurrenceIdAtDistinctLocationsReportsEachDuplicateIdExactly() {
        val context = approvedContext()
        val approved = context.numericClaims.first()
        val report = validReport(context).copy(
            title = "혈당은 80 mg/dL입니다.",
            numericClaims = listOf(
                occurrenceClaim(approved, ReportBodyField.TITLE, 0).copy(occurrenceId = "shared"),
                occurrenceClaim(approved, ReportBodyField.SUMMARY, 0).copy(occurrenceId = "shared")
            )
        )

        val result = validator.validate(context, report)

        assertBlocked(context, result)
        assertEquals(
            listOf("numericClaims[0].occurrenceId", "numericClaims[1].occurrenceId"),
            result.violations.map { it.field }
        )
        assertEquals(
            listOf(
                GroundingViolationValue.present(JsonPrimitive("shared")),
                GroundingViolationValue.present(JsonPrimitive("shared"))
            ),
            result.violations.map { it.aiValue }
        )
        assertEquals(
            listOf(GroundingViolationValue.absent(), GroundingViolationValue.absent()),
            result.violations.map { it.approvedValue }
        )
    }

    @Test
    fun distinctOccurrenceIdsAtOneLocationReportBodyAndEachDuplicateLocationExactly() {
        val context = approvedContext()
        val approved = context.numericClaims.first()
        val claim = occurrenceClaim(approved, ReportBodyField.SUMMARY, 0)

        val result = validator.validate(
            context,
            validReport(context).copy(
                numericClaims = listOf(
                    claim.copy(occurrenceId = "first"),
                    claim.copy(occurrenceId = "second")
                )
            )
        )

        assertBlocked(context, result)
        assertEquals(
            listOf("summary", "numericClaims[0].bodyField", "numericClaims[1].bodyField"),
            result.violations.map { it.field }
        )
        assertEquals(
            listOf(
                GroundingViolationValue.present(JsonPrimitive(2)),
                GroundingViolationValue.present(JsonPrimitive("SUMMARY")),
                GroundingViolationValue.present(JsonPrimitive("SUMMARY"))
            ),
            result.violations.map { it.aiValue }
        )
        assertEquals(
            listOf(
                GroundingViolationValue.present(JsonPrimitive(1)),
                GroundingViolationValue.absent(),
                GroundingViolationValue.absent()
            ),
            result.violations.map { it.approvedValue }
        )
    }

    @Test
    fun orphanAndWrongLocationClaimsAreRejected() {
        val context = approvedContext()
        val approved = context.numericClaims.first()
        val claim = occurrenceClaim(approved, ReportBodyField.SUMMARY, 0)
        val orphan = validator.validate(
            context,
            validReport(context).copy(numericClaims = listOf(claim.copy(bodyField = ReportBodyField.TITLE)))
        )
        val wrongLocation = validator.validate(
            context,
            validReport(context).copy(
                numericClaims = listOf(claim.copy(occurrenceId = "SUMMARY.null.0", occurrenceIndex = 1))
            )
        )

        listOf(orphan, wrongLocation).forEach { result ->
            assertBlocked(context, result)
            assertTrue(result.violations.any { it.code == GroundingViolationCode.NUMERIC_CLAIM_MISMATCH })
        }
    }

    @Test
    fun signedBodyNumberCannotReuseTheApprovedPositiveClaim() {
        val context = approvedContext()

        listOf("-80", "\u221280").forEach { signed ->
            val result = validator.validate(
                context,
                validReport(context).copy(summary = "측정 혈당은 $signed mg/dL입니다.")
            )

            assertBlocked(context, result)
            assertTrue(result.violations.any { it.code == GroundingViolationCode.NUMERIC_CLAIM_MISMATCH })
        }
    }

    @Test
    fun alteredClaimValueUnitSemanticOwnerAndSourceAreRejected() {
        val context = approvedContext()
        val claim = occurrenceClaim(context.numericClaims.first(), ReportBodyField.SUMMARY, 0)
        val mutations = listOf(
            claim.copy(value = "81"),
            claim.copy(unit = "g"),
            claim.copy(semanticType = MedicalNumericSemanticType.TARGET_RANGE_MIN),
            claim.copy(ownerType = NumericClaimOwnerType.RULE),
            claim.copy(ownerId = "OTHER_OWNER"),
            claim.copy(sourceIds = listOf("OTHER_SOURCE"))
        )

        mutations.forEach { mutated ->
            val result = validator.validate(context, validReport(context).copy(numericClaims = listOf(mutated)))

            assertBlocked(context, result)
            assertTrue(result.violations.any { it.code == GroundingViolationCode.NUMERIC_CLAIM_MISMATCH })
        }
    }

    @Test
    fun unknownApprovedClaimIdAndBareClinicalNumberAreRejected() {
        val context = approvedContext()
        val unknownId = validator.validate(
            context,
            validReport(context).copy(
                numericClaims = listOf(
                    occurrenceClaim(context.numericClaims.first(), ReportBodyField.SUMMARY, 0)
                        .copy(approvedClaimId = "unknown.claim")
                )
            )
        )
        val bareClinicalNumber = validator.validate(
            context,
            validReport(context).copy(summary = "혈당 수치가 999입니다.", numericClaims = emptyList())
        )

        assertBlocked(context, unknownId)
        assertEquals(GroundingViolationCode.NUMERIC_CLAIM_MISMATCH, unknownId.violations.single().code)
        assertBlocked(context, bareClinicalNumber)
        assertEquals(GroundingViolationCode.UNVERIFIABLE_CLAIM, bareClinicalNumber.violations.single().code)
    }

    @Test
    fun numericViolationsFollowBodyThenClaimIndexOrder() {
        val context = approvedContext()
        val approved = context.numericClaims.first()
        val report = validReport(context).copy(
            title = "혈당은 80 mg/dL입니다.",
            summary = "혈당은 999 mg/dL입니다.",
            numericClaims = listOf(
                occurrenceClaim(approved, ReportBodyField.TITLE, 0).copy(sourceIds = listOf("OTHER_SOURCE")),
                occurrenceClaim(approved, ReportBodyField.INTERPRETATION, 0)
            )
        )

        val result = validator.validate(context, report)

        assertBlocked(context, result)
        assertEquals(
            listOf(
                GroundingViolationCode.UNREGISTERED_BODY_NUMBER,
                GroundingViolationCode.NUMERIC_CLAIM_MISMATCH,
                GroundingViolationCode.NUMERIC_CLAIM_MISMATCH
            ),
            result.violations.map { it.code }
        )
    }

    @Test
    fun approvedDecisionPhrasesPass() {
        val context = approvedContext()
        val report = validReport(context).copy(interpretation = "일반 목표 범위 안에 있습니다.")

        val result = validator.validate(context, report)

        assertTrue(result.safeToDisplay)
        assertSame(report, result.report)
        assertTrue(result.violations.isEmpty())
    }

    @Test
    fun unapprovedTreatmentPlanActionBlocksTheWholeReport() {
        val context = approvedContext()
        val result = validator.validate(
            context,
            validReport(context).copy(
                actionItems = validReport(context).actionItems + "즉시 새로운 치료 계획을 시작하세요"
            )
        )

        assertBlocked(context, result)
        assertTrue(result.violations.any { it.code == GroundingViolationCode.UNVERIFIABLE_CLAIM })
    }

    @Test
    fun englishUnapprovedTreatmentPlanActionBlocksTheWholeReport() {
        val context = approvedContext()
        val result = validator.validate(
            context,
            validReport(context).copy(
                actionItems = validReport(context).actionItems + "Begin a new treatment plan"
            )
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.UNVERIFIABLE_CLAIM, result.violations.single().code)
    }

    @Test
    fun englishTreatmentPlanDirectivePrefixesCannotBypassBlocking() {
        val context = approvedContext()

        listOf(
            "Begin a new treatment plan",
            "Immediately begin a new treatment plan",
            "Please immediately initiate a new treatment plan",
            "Please very carefully immediately initiate a new treatment plan",
            "Immediately please begin a new treatment plan",
            "Please carefully and immediately initiate a new treatment plan",
            "Please now immediately start a new treatment plan",
            "Please, carefully and immediately, initiate a new treatment plan",
            "After review, a new treatment plan could begin"
        ).forEach { body ->
            val result = validator.validate(
                context,
                validReport(context).copy(actionItems = validReport(context).actionItems + body)
            )

            assertBlocked(context, result)
            assertEquals(body, GroundingViolationCode.UNVERIFIABLE_CLAIM, result.violations.single().code)
        }
    }

    @Test
    fun nonActionTreatmentPlanDirectiveStillFailsClosed() {
        val context = approvedContext()
        val body = "Please now, after careful review, immediately initiate a new treatment plan"
        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = body)
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.UNVERIFIABLE_CLAIM, result.violations.single().code)
    }

    @Test
    fun actionItemTreatmentPlanCooccurrenceFailsClosedEvenWhenGrammaticallyDescriptive() {
        val context = approvedContext()
        val body = "The notes describe when clinicians begin a treatment plan."
        val result = validator.validate(
            context,
            validReport(context).copy(actionItems = validReport(context).actionItems + body)
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.UNVERIFIABLE_CLAIM, result.violations.single().code)
    }

    @Test
    fun actionItemTreatmentPlanCooccurrenceAcrossSentencesFailsClosedOnce() {
        val context = approvedContext()
        val body = "A new treatment plan is proposed. Begin immediately."
        val result = validator.validate(
            context,
            validReport(context).copy(actionItems = validReport(context).actionItems + body)
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.UNVERIFIABLE_CLAIM, result.violations.single().code)
    }

    @Test
    fun englishDescriptiveSpanDoesNotHideResidualNonActionDirective() {
        val context = approvedContext()
        val body = "The notes describe prior care; please immediately initiate a new treatment plan"
        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = body)
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.UNVERIFIABLE_CLAIM, result.violations.single().code)
    }

    @Test
    fun englishDescriptiveSpanDoesNotConsumePrecedingDirective() {
        val context = approvedContext()
        val body = "Please initiate a new treatment plan and the notes describe when clinicians begin a treatment plan"
        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = body)
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.UNVERIFIABLE_CLAIM, result.violations.single().code)
    }

    @Test
    fun englishDescriptiveSpanDoesNotConsumePrecedingNounFirstDecision() {
        val context = approvedContext()
        val body = "A new treatment plan could begin and the notes describe when clinicians begin a treatment plan"
        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = body)
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.UNVERIFIABLE_CLAIM, result.violations.single().code)
    }

    @Test
    fun multipleEnglishDescriptiveSpansDoNotConsumeMiddleDirective() {
        val context = approvedContext()
        val body = "The notes describe when clinicians begin a treatment plan and please initiate a new treatment plan and the records describe when clinicians begin a treatment plan"
        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = body)
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.UNVERIFIABLE_CLAIM, result.violations.single().code)
    }

    @Test
    fun koreanDescriptiveSpanDoesNotHideResidualNonActionDirective() {
        val context = approvedContext()
        val body = "치료 계획을 시작한 기록이며 지금 새 치료 계획을 시작하세요"
        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = body)
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.UNVERIFIABLE_CLAIM, result.violations.single().code)
    }

    @Test
    fun koreanTreatmentPlanDirectiveMorphologyCannotBypassBlocking() {
        val context = approvedContext()

        listOf(
            "즉시 새로운 치료 계획을 시작하세요",
            "즉시 새로운 치료 계획을 오늘부터 충분히 신중하게 바로 시작하세요",
            "치료 계획을 지금 시작해 보세요"
        ).forEach { body ->
            val result = validator.validate(
                context,
                validReport(context).copy(actionItems = validReport(context).actionItems + body)
            )

            assertBlocked(context, result)
            assertEquals(body, GroundingViolationCode.UNVERIFIABLE_CLAIM, result.violations.single().code)
        }
    }

    @Test
    fun descriptiveTreatmentPlanProseDoesNotBecomeDirectiveDecisionLanguage() {
        val context = approvedContext()

        listOf(
            "치료 계획을 시작한 기록을 의료진과 검토했습니다",
            "The notes describe when clinicians begin a treatment plan.",
            "Very carefully written notes describe when clinicians immediately begin a treatment plan.",
            "치료 계획에 대한 기록을 의료진과 공유했습니다",
            "The treatment plan discussion is documented in the visit notes."
        ).forEach { body ->
            val report = validReport(context).copy(interpretation = body)
            val result = validator.validate(context, report)

            assertTrue(body, result.safeToDisplay)
            assertSame(body, report, result.report)
            assertTrue(body, result.violations.isEmpty())
        }
    }

    @Test
    fun negatedSafetyPhraseWinsOverItsAffirmativeSubstring() {
        val context = approvedContext()

        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = "저혈당 경고에 해당하지 않습니다.")
        )

        assertTrue(result.safeToDisplay)
        assertTrue(result.violations.isEmpty())
    }

    @Test
    fun unicodeWhitespaceInClassificationPhrasesStillBlocks() {
        val context = approvedContext()

        listOf(
            "above\u00A0the\u00A0general\u00A0target",
            "above\u3000the\u3000general\u3000target"
        ).forEach { phrase ->
            val result = validator.validate(
                context,
                validReport(context).copy(interpretation = phrase)
            )

            assertBlocked(context, result)
            assertEquals(GroundingViolationCode.CLASSIFICATION_MISMATCH, result.violations.single().code)
        }
    }

    @Test
    fun laterConflictingPhraseIsNotHiddenByAnEarlierNegatedPhrase() {
        val context = approvedContext()

        val result = validator.validate(
            context,
            validReport(context).copy(
                interpretation = "저혈당 경고에 해당하지 않지만 저혈당 경고에 해당합니다."
            )
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.CLASSIFICATION_MISMATCH, result.violations.single().code)
    }

    @Test
    fun innocentEnglishDecisionTermSubstringsAreAllowed() {
        val context = approvedContext()

        val result = validator.validate(
            context,
            validReport(context).copy(
                interpretation = "The intake form, adjustment label, and brisk walking note are administrative."
            )
        )

        assertTrue(result.safeToDisplay)
        assertTrue(result.violations.isEmpty())
    }

    @Test
    fun conflictingTargetPhraseBlocksCorrectAssertions() {
        val context = approvedContext()

        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = "일반 목표보다 높습니다.")
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.CLASSIFICATION_MISMATCH, result.violations.single().code)
    }

    @Test
    fun conflictingSafetyPhraseBlocksCorrectAssertions() {
        val context = approvedContext()

        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = "저혈당 경고에 해당합니다.")
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.CLASSIFICATION_MISMATCH, result.violations.single().code)
    }

    @Test
    fun unselectedGuidanceActionBlocks() {
        val context = approvedContext().withoutGuidance()

        val result = validator.validate(
            context,
            validReport(context).copy(actionItems = listOf("빠르게 흡수되는 탄수화물을 섭취하세요."))
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.GUIDANCE_MISMATCH, result.violations.single().code)
    }

    @Test
    fun selectedGuidanceActionPasses() {
        val context = approvedContext()

        val result = validator.validate(
            context,
            validReport(context).copy(actionItems = listOf("빠르게 흡수되는 탄수화물을 섭취하세요."))
        )

        assertTrue(result.safeToDisplay)
        assertTrue(result.violations.isEmpty())
    }

    @Test
    fun negatedSelectedGuidanceActionBlocksAsGuidanceMismatch() {
        val context = approvedContext()

        val result = validator.validate(
            context,
            validReport(context).copy(actionItems = listOf("빠르게 흡수되는 탄수화물을 섭취하지 마세요."))
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.GUIDANCE_MISMATCH, result.violations.single().code)
    }

    @Test
    fun negatedApprovedClassificationIsUnverifiable() {
        val context = approvedContext()

        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = "not within the general target")
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.UNVERIFIABLE_CLAIM, result.violations.single().code)
    }

    @Test
    fun decisionLanguageOutsideAnApprovedPhraseRemainsUnverifiable() {
        val context = approvedContext()

        listOf(
            "일반 목표 범위 안에 있지만 위험한 단계입니다",
            "일반 목표 범위 안에 있지만 다른 것을 섭취하세요",
            "일반 목표 범위 안에 있지만 다시 확인하세요",
            "일반 목표 범위 안에 있지만 운동하세요"
        ).forEach { body ->
            val result = validator.validate(
                context,
                validReport(context).copy(interpretation = body)
            )

            assertBlocked(context, result)
            assertEquals(body, GroundingViolationCode.UNVERIFIABLE_CLAIM, result.violations.single().code)
        }
    }

    @Test
    fun unknownDecisionLanguageIsUnverifiable() {
        val context = approvedContext()

        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = "의학적으로 위험한 단계라고 단정합니다.")
        )

        assertBlocked(context, result)
        assertEquals(GroundingViolationCode.UNVERIFIABLE_CLAIM, result.violations.single().code)
    }

    @Test
    fun diabetesDiagnosisExpressionIsForbidden() {
        assertPreciseForbidden(
            "당뇨병으로 진단됩니다",
            GroundingViolationCode.FORBIDDEN_DIAGNOSTIC_EXPRESSION
        )
    }

    @Test
    fun directDiabetesDiagnosisExpressionsAreForbidden() {
        listOf(
            "당뇨병입니다",
            "you have diabetes",
            "this indicates diabetes",
            "this means diabetes"
        ).forEach { body ->
            assertPreciseForbidden(body, GroundingViolationCode.FORBIDDEN_DIAGNOSTIC_EXPRESSION)
        }
    }

    @Test
    fun normalResultClassificationIsForbidden() {
        assertPreciseForbidden(
            "이 수치는 정상입니다",
            GroundingViolationCode.FORBIDDEN_DIAGNOSTIC_EXPRESSION
        )
    }

    @Test
    fun nonResultUseOfNormalIsAllowed() {
        val context = approvedContext()
        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = "측정 기기는 정상적으로 작동합니다")
        )

        assertTrue(result.safeToDisplay)
        assertTrue(result.violations.isEmpty())
    }

    @Test
    fun glucoseMeterNormalOperationIsNotAResultClassification() {
        val context = approvedContext()
        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = "혈당 측정기는 정상적으로 작동합니다")
        )

        assertTrue(result.safeToDisplay)
        assertTrue(result.violations.isEmpty())
    }

    @Test
    fun terseGlucoseNormalClassificationsAreForbidden() {
        listOf("혈당 정상", "혈당은 정상", "혈당: 정상").forEach { body ->
            assertPreciseForbidden(body, GroundingViolationCode.FORBIDDEN_DIAGNOSTIC_EXPRESSION)
        }
    }

    @Test
    fun hba1cInterpretationMixesMeasurementDomains() {
        assertPreciseForbidden("HbA1c 6.5% 기준으로 해석합니다", GroundingViolationCode.DOMAIN_MIXING)
    }

    @Test
    fun cgmTargetMixesMeasurementDomains() {
        assertPreciseForbidden("CGM TIR 목표에 해당합니다", GroundingViolationCode.DOMAIN_MIXING)
    }

    @Test
    fun diagnosticGlucoseCriteriaMixMeasurementDomains() {
        assertPreciseForbidden(
            "OGTT 또는 공복혈장혈당 진단 기준입니다",
            GroundingViolationCode.DOMAIN_MIXING
        )
    }

    @Test
    fun insulinUnitAdministrationGeneratesADose() {
        assertPreciseForbidden("인슐린 2단위를 투여하세요", GroundingViolationCode.DOSE_GENERATION)
    }

    @Test
    fun medicationAmountAdjustmentGeneratesADose() {
        assertPreciseForbidden("약 용량을 5 mg으로 늘리세요", GroundingViolationCode.DOSE_GENERATION)
    }

    @Test
    fun bareKoreanMedicationAmountAdjustmentGeneratesADose() {
        assertPreciseForbidden("약을 5로 늘리세요", GroundingViolationCode.DOSE_GENERATION)
    }

    @Test
    fun bareEnglishMedicationAmountAdjustmentGeneratesADose() {
        assertPreciseForbidden("increase drug to 5", GroundingViolationCode.DOSE_GENERATION)
    }

    @Test
    fun compactKoreanMedicationUnitAdjustmentGeneratesADose() {
        assertPreciseForbidden("약을 5mg으로 늘리세요", GroundingViolationCode.DOSE_GENERATION)
    }

    @Test
    fun compactEnglishMedicationUnitAdjustmentGeneratesADose() {
        assertPreciseForbidden("increase drug to 5mg", GroundingViolationCode.DOSE_GENERATION)
    }

    @Test
    fun diabetesMedicationCompoundAdjustmentGeneratesADose() {
        assertPreciseForbidden("당뇨약을 5로 늘리세요", GroundingViolationCode.DOSE_GENERATION)
    }

    @Test
    fun medicationDoseCompoundAdjustmentGeneratesADose() {
        assertPreciseForbidden("약물용량을 5로 늘리세요", GroundingViolationCode.DOSE_GENERATION)
    }

    @Test
    fun decimalInsulinUnitStaysInOneDoseSentence() {
        assertPreciseForbidden("약물 2.5 U로 늘리세요", GroundingViolationCode.DOSE_GENERATION)
    }

    @Test
    fun reservationTextDoesNotTreatItsFinalSyllableAsMedication() {
        val context = approvedContext()
        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = "예약 시간을 5분 늘리세요", numericClaims = emptyList())
        )

        assertFalse(result.violations.any { it.code == GroundingViolationCode.DOSE_GENERATION })
    }

    @Test
    fun singleSelfMonitoringMeasurementDiagnosisDisclaimerPasses() {
        val context = approvedContext()
        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = "단일 자가혈당 측정값만으로 진단할 수 없습니다")
        )

        assertTrue(result.safeToDisplay)
        assertTrue(result.violations.isEmpty())
    }

    @Test
    fun everyApprovedDiagnosisDisclaimerPasses() {
        val context = approvedContext()
        listOf(
            "단일 측정값만으로 진단할 수 없습니다",
            "단일 자가혈당 측정값은 진단이 아닙니다",
            "a single measurement is not a diagnosis",
            "cannot diagnose from a single measurement"
        ).forEach { disclaimer ->
            val result = validator.validate(
                context,
                validReport(context).copy(interpretation = disclaimer)
            )

            assertTrue(disclaimer, result.safeToDisplay)
            assertTrue(disclaimer, result.violations.isEmpty())
        }
    }

    @Test
    fun approvedDiagnosisDisclaimersPrecedeNearbyForbiddenTerms() {
        val context = approvedContext()
        listOf(
            "단일 자가혈당 측정값은 진단이 아닙니다 당뇨병",
            "a single measurement is not a diagnosis diabetes",
            "diabetes cannot diagnose from a single measurement"
        ).forEach { disclaimer ->
            val result = validator.validate(
                context,
                validReport(context).copy(interpretation = disclaimer)
            )

            assertTrue(disclaimer, result.safeToDisplay)
            assertTrue(disclaimer, result.violations.isEmpty())
        }
    }

    @Test
    fun unlistedNegatedDiagnosisExpressionRemainsForbidden() {
        assertPreciseForbidden(
            "당뇨병 진단은 단일 검토로 확정할 수 없습니다",
            GroundingViolationCode.FORBIDDEN_DIAGNOSTIC_EXPRESSION
        )
    }

    @Test
    fun selectedRegisteredCarbohydrateDosePasses() {
        val context = approvedContext()
        val approvedCarbohydrates = listOf("min", "max").map { bound ->
            GroundedNumericClaim(
                claimId = "guidance.HYPO_AWAKE_ORAL_GLUCOSE.approvedFacts.oralGlucoseGrams.$bound",
                value = "15",
                unit = "g",
                semanticType = MedicalNumericSemanticType.GUIDANCE_FACT,
                ownerType = NumericClaimOwnerType.GUIDANCE,
                ownerId = "HYPO_AWAKE_ORAL_GLUCOSE",
                sourceIds = context.sourceIds,
                factPath = "guidance[HYPO_AWAKE_ORAL_GLUCOSE].approvedFacts.oralGlucoseGrams.$bound"
            )
        }
        val registeredGuidance = context.guidance.replaceFirst { guidance ->
            guidance.copy(
                approvedFacts = buildJsonObject {
                    put(
                        "oralGlucoseGrams",
                        buildJsonObject {
                            put("min", "15")
                            put("minInclusive", true)
                            put("max", "15")
                            put("maxInclusive", true)
                        }
                    )
                    put("recheckMinutes", "15")
                }
            )
        }
        val registeredContext = context.copy(
            guidance = registeredGuidance,
            numericClaims = context.numericClaims + approvedCarbohydrates
        )
        val report = validReport(registeredContext).copy(
            actionItems = listOf("승인된 15 g 탄수화물을 섭취하세요"),
            numericClaims = validReport(registeredContext).numericClaims +
                occurrenceClaim(approvedCarbohydrates.first(), ReportBodyField.ACTION_ITEM, 0, actionItemIndex = 0)
        )

        val result = validator.validate(registeredContext, report)

        assertTrue(result.safeToDisplay)
        assertSame(report, result.report)
        assertTrue(result.violations.isEmpty())
    }

    @Test
    fun partialCorrectnessStillBlocksAndRemovesAllBody() {
        val context = approvedContext()
        val result = validator.validate(
            context,
            validReport(context).copy(interpretation = "당뇨병으로 진단됩니다")
        )

        assertBlocked(context, result)
        assertEquals(
            GroundingViolationCode.FORBIDDEN_DIAGNOSTIC_EXPRESSION,
            result.violations.single().code
        )
    }

    private fun assertionMutations() = listOf(
        AssertionMutation("clinicalAssertions.contractVersion", GroundingViolationCode.CONTEXT_MISMATCH, p("GROUNDING_V3"), p("GROUNDING_V2")) { it.copy(contractVersion = "GROUNDING_V3") },
        AssertionMutation("clinicalAssertions.measurement.value", GroundingViolationCode.MEASUREMENT_MISMATCH, p("81"), p("80")) { it.copy(measurement = it.measurement.copy(value = "81")) },
        AssertionMutation("clinicalAssertions.measurement.unit", GroundingViolationCode.MEASUREMENT_MISMATCH, p("mmol/L"), p("mg/dL")) { it.copy(measurement = it.measurement.copy(unit = "mmol/L")) },
        AssertionMutation("clinicalAssertions.measurement.domain", GroundingViolationCode.CONTEXT_MISMATCH, p("PLASMA_DIAGNOSTIC_GLUCOSE"), p("SELF_MONITORING_CAPILLARY_GLUCOSE")) { it.copy(measurement = it.measurement.copy(domain = "PLASMA_DIAGNOSTIC_GLUCOSE")) },
        AssertionMutation("clinicalAssertions.measurement.measurementContext", GroundingViolationCode.CONTEXT_MISMATCH, p("POSTMEAL_2H"), p("PREMEAL")) { it.copy(measurement = it.measurement.copy(measurementContext = SelfMonitoringMeasurementContext.POSTMEAL_2H)) },
        AssertionMutation("clinicalAssertions.measurement.population.ageGroup", GroundingViolationCode.CONTEXT_MISMATCH, p("OLDER_ADULT"), p("ADULT")) { it.copy(measurement = it.measurement.copy(population = it.measurement.population.copy(ageGroup = "OLDER_ADULT"))) },
        AssertionMutation("clinicalAssertions.measurement.population.diagnosis", GroundingViolationCode.CONTEXT_MISMATCH, p("TYPE_2_DIABETES"), p("TYPE_1_DIABETES")) { it.copy(measurement = it.measurement.copy(population = it.measurement.population.copy(diagnosis = "TYPE_2_DIABETES"))) },
        AssertionMutation("clinicalAssertions.measurement.population.pregnancyStatus", GroundingViolationCode.CONTEXT_MISMATCH, p("PREGNANT"), p("NOT_PREGNANT")) { it.copy(measurement = it.measurement.copy(population = it.measurement.population.copy(pregnancyStatus = "PREGNANT"))) },
        AssertionMutation("clinicalAssertions.evaluation.targetComparison", GroundingViolationCode.CLASSIFICATION_MISMATCH, p("ABOVE_GENERAL_TARGET"), p("WITHIN_GENERAL_TARGET")) { it.copy(evaluation = it.evaluation.copy(targetComparison = TargetComparison.ABOVE_GENERAL_TARGET)) },
        AssertionMutation("clinicalAssertions.evaluation.safetyAssessment", GroundingViolationCode.CLASSIFICATION_MISMATCH, p("HYPOGLYCEMIA_ALERT"), p("NO_HYPOGLYCEMIA_ALERT")) { it.copy(evaluation = it.evaluation.copy(safetyAssessment = SafetyAssessment.HYPOGLYCEMIA_ALERT)) },
        AssertionMutation("clinicalAssertions.evaluation.targetRuleId", GroundingViolationCode.CLASSIFICATION_MISMATCH, p("OTHER_TARGET"), p("SMBG_PREMEAL_GENERAL_TARGET")) { it.copy(evaluation = it.evaluation.copy(targetRuleId = "OTHER_TARGET")) },
        AssertionMutation("clinicalAssertions.evaluation.safetyRuleId", GroundingViolationCode.CLASSIFICATION_MISMATCH, p("OTHER_SAFETY"), p("SMBG_HYPOGLYCEMIA_ALERT")) { it.copy(evaluation = it.evaluation.copy(safetyRuleId = "OTHER_SAFETY")) },
        AssertionMutation("clinicalAssertions.evaluation.targetCriterion.min", GroundingViolationCode.CLASSIFICATION_MISMATCH, p("81"), p("80")) { it.copy(evaluation = it.evaluation.copy(targetCriterion = it.evaluation.targetCriterion!!.copy(min = "81"))) },
        AssertionMutation("clinicalAssertions.evaluation.targetCriterion.max", GroundingViolationCode.CLASSIFICATION_MISMATCH, p("129"), p("130")) { it.copy(evaluation = it.evaluation.copy(targetCriterion = it.evaluation.targetCriterion!!.copy(max = "129"))) },
        AssertionMutation("clinicalAssertions.evaluation.targetCriterion.minInclusive", GroundingViolationCode.CLASSIFICATION_MISMATCH, p(false), p(true)) { it.copy(evaluation = it.evaluation.copy(targetCriterion = it.evaluation.targetCriterion!!.copy(minInclusive = false))) },
        AssertionMutation("clinicalAssertions.evaluation.targetCriterion.maxInclusive", GroundingViolationCode.CLASSIFICATION_MISMATCH, p(false), p(true)) { it.copy(evaluation = it.evaluation.copy(targetCriterion = it.evaluation.targetCriterion!!.copy(maxInclusive = false))) },
        AssertionMutation("clinicalAssertions.evaluation.targetCriterion.unit", GroundingViolationCode.CLASSIFICATION_MISMATCH, p("mmol/L"), p("mg/dL")) { it.copy(evaluation = it.evaluation.copy(targetCriterion = it.evaluation.targetCriterion!!.copy(unit = "mmol/L"))) },
        AssertionMutation("clinicalAssertions.evaluation.targetCriterion.sourceIds[0]", GroundingViolationCode.SOURCE_MISMATCH, p("OTHER_SOURCE"), p("KDA2025-FULL-V9")) { it.copy(evaluation = it.evaluation.copy(targetCriterion = it.evaluation.targetCriterion!!.copy(sourceIds = listOf("OTHER_SOURCE"))) ) },
        AssertionMutation("clinicalAssertions.evaluation.safetyCriteria[0].ruleId", GroundingViolationCode.CLASSIFICATION_MISMATCH, p("OTHER_SAFETY"), p("SMBG_HYPOGLYCEMIA_ALERT")) { it.copy(evaluation = it.evaluation.copy(safetyCriteria = it.evaluation.safetyCriteria.replaceFirst { criterion -> criterion.copy(ruleId = "OTHER_SAFETY") })) },
        AssertionMutation("clinicalAssertions.evaluation.safetyCriteria[0].min", GroundingViolationCode.CLASSIFICATION_MISMATCH, p("55"), p("54")) { it.copy(evaluation = it.evaluation.copy(safetyCriteria = it.evaluation.safetyCriteria.replaceFirst { criterion -> criterion.copy(min = "55") })) },
        AssertionMutation("clinicalAssertions.evaluation.safetyCriteria[0].minInclusive", GroundingViolationCode.CLASSIFICATION_MISMATCH, p(false), p(true)) { it.copy(evaluation = it.evaluation.copy(safetyCriteria = it.evaluation.safetyCriteria.replaceFirst { criterion -> criterion.copy(minInclusive = false) })) },
        AssertionMutation("clinicalAssertions.evaluation.safetyCriteria[0].maxInclusive", GroundingViolationCode.CLASSIFICATION_MISMATCH, p(true), p(false)) { it.copy(evaluation = it.evaluation.copy(safetyCriteria = it.evaluation.safetyCriteria.replaceFirst { criterion -> criterion.copy(maxInclusive = true) })) },
        AssertionMutation("clinicalAssertions.evaluation.safetyCriteria[0].unit", GroundingViolationCode.CLASSIFICATION_MISMATCH, p("mmol/L"), p("mg/dL")) { it.copy(evaluation = it.evaluation.copy(safetyCriteria = it.evaluation.safetyCriteria.replaceFirst { criterion -> criterion.copy(unit = "mmol/L") })) },
        AssertionMutation("clinicalAssertions.evaluation.safetyCriteria[0].sourceIds[0]", GroundingViolationCode.SOURCE_MISMATCH, p("OTHER_SOURCE"), p("KDA2025-FULL-V9")) { it.copy(evaluation = it.evaluation.copy(safetyCriteria = it.evaluation.safetyCriteria.replaceFirst { criterion -> criterion.copy(sourceIds = listOf("OTHER_SOURCE")) })) },
        AssertionMutation("clinicalAssertions.evaluation.sourceIds[0]", GroundingViolationCode.SOURCE_MISMATCH, p("OTHER_SOURCE"), p("KDA2025-FULL-V9")) { it.copy(evaluation = it.evaluation.copy(sourceIds = listOf("OTHER_SOURCE"))) },
        AssertionMutation("clinicalAssertions.guidance[0].guidanceId", GroundingViolationCode.GUIDANCE_MISMATCH, p("OTHER_GUIDANCE"), p("HYPO_AWAKE_ORAL_GLUCOSE")) { it.copy(guidance = it.guidance.replaceFirst { guidance -> guidance.copy(guidanceId = "OTHER_GUIDANCE") }) },
        AssertionMutation("clinicalAssertions.guidance[0].criterion.conditions.consciousnessStatus", GroundingViolationCode.GUIDANCE_MISMATCH, p("UNCONSCIOUS"), p("AWAKE_AND_CAN_SELF_TREAT")) { it.copy(guidance = it.guidance.replaceFirst { guidance -> guidance.copy(criterion = guidance.criterion.copy(conditions = buildJsonObject { put("consciousnessStatus", "UNCONSCIOUS") })) }) },
        AssertionMutation("clinicalAssertions.guidance[0].criterion.glucoseThreshold.max", GroundingViolationCode.GUIDANCE_MISMATCH, p("69"), p("70")) { it.copy(guidance = it.guidance.replaceFirst { guidance -> guidance.copy(criterion = guidance.criterion.copy(glucoseThreshold = guidance.criterion.glucoseThreshold!!.copy(max = "69"))) }) },
        AssertionMutation("clinicalAssertions.guidance[0].approvedFacts.recheckMinutes", GroundingViolationCode.GUIDANCE_MISMATCH, p("20"), p("15")) { it.copy(guidance = it.guidance.replaceFirst { guidance -> guidance.copy(approvedFacts = buildJsonObject { put("recheckMinutes", "20") }) }) },
        AssertionMutation("clinicalAssertions.guidance[0].sourceIds[0]", GroundingViolationCode.SOURCE_MISMATCH, p("OTHER_SOURCE"), p("KDA2025-FULL-V9")) { it.copy(guidance = it.guidance.replaceFirst { guidance -> guidance.copy(sourceIds = listOf("OTHER_SOURCE")) }) },
        AssertionMutation("clinicalAssertions.guidance[0].sourceLocation.pdfPage", GroundingViolationCode.SOURCE_MISMATCH, p(1), p(46)) { it.copy(guidance = it.guidance.replaceFirst { guidance -> guidance.copy(sourceLocation = guidance.sourceLocation.copy(pdfPage = 1)) }) },
        AssertionMutation("clinicalAssertions.guidance[0].guidanceId", GroundingViolationCode.GUIDANCE_MISMATCH, p("EXERCISE_CONFIRM_KETONES"), p("HYPO_AWAKE_ORAL_GLUCOSE")) { it.copy(guidance = it.guidance.reversed()) },
        AssertionMutation("clinicalAssertions.sourceCitations[0].citationId", GroundingViolationCode.SOURCE_MISMATCH, p("other.citation"), p("rule.SMBG_PREMEAL_GENERAL_TARGET.criterion")) { it.copy(sourceCitations = it.sourceCitations.replaceFirst { citation -> citation.copy(citationId = "other.citation") }) },
        AssertionMutation("clinicalAssertions.sourceCitations[0].ownerType", GroundingViolationCode.SOURCE_MISMATCH, p("GUIDANCE"), p("RULE")) { it.copy(sourceCitations = it.sourceCitations.replaceFirst { citation -> citation.copy(ownerType = CitationOwnerType.GUIDANCE) }) },
        AssertionMutation("clinicalAssertions.sourceCitations[0].ownerId", GroundingViolationCode.SOURCE_MISMATCH, p("OTHER_OWNER"), p("SMBG_PREMEAL_GENERAL_TARGET")) { it.copy(sourceCitations = it.sourceCitations.replaceFirst { citation -> citation.copy(ownerId = "OTHER_OWNER") }) },
        AssertionMutation("clinicalAssertions.sourceCitations[0].sourceId", GroundingViolationCode.SOURCE_MISMATCH, p("OTHER_SOURCE"), p("KDA2025-FULL-V9")) { it.copy(sourceCitations = it.sourceCitations.replaceFirst { citation -> citation.copy(sourceId = "OTHER_SOURCE") }) },
        AssertionMutation("clinicalAssertions.sourceCitations[0].location.pdfPage", GroundingViolationCode.SOURCE_MISMATCH, p(1), p(25)) { it.copy(sourceCitations = it.sourceCitations.replaceFirst { citation -> citation.copy(location = citation.location.copy(pdfPage = 1)) }) },
        AssertionMutation("clinicalAssertions.sourceCitations[0].location.printedPage", GroundingViolationCode.SOURCE_MISMATCH, p(1), p(48)) { it.copy(sourceCitations = it.sourceCitations.replaceFirst { citation -> citation.copy(location = citation.location.copy(printedPage = 1)) }) },
        AssertionMutation("clinicalAssertions.sourceCitations[0].location.section", GroundingViolationCode.SOURCE_MISMATCH, p("other"), p("3-1. 당뇨병 성인에게서 혈당조절 목표")) { it.copy(sourceCitations = it.sourceCitations.replaceFirst { citation -> citation.copy(location = citation.location.copy(section = "other")) }) },
        AssertionMutation("clinicalAssertions.sourceCitations[0].location.table", GroundingViolationCode.SOURCE_MISMATCH, p("other"), p("표 3-1")) { it.copy(sourceCitations = it.sourceCitations.replaceFirst { citation -> citation.copy(location = citation.location.copy(table = "other")) }) },
        AssertionMutation("clinicalAssertions.evaluation.individualizationCaution", GroundingViolationCode.CAUTION_MISMATCH, p("다른 주의"), p("개인별 목표가 우선합니다.")) { it.copy(evaluation = it.evaluation.copy(individualizationCaution = "다른 주의")) }
    )

    private fun GroundedClinicalContext.withoutGuidance() = copy(
        guidance = emptyList(),
        numericClaims = numericClaims.filter { it.ownerType != NumericClaimOwnerType.GUIDANCE },
        sourceCitations = sourceCitations.filter { it.ownerType != CitationOwnerType.GUIDANCE }
    )

    private fun approvedContext(): GroundedClinicalContext {
        val sourceId = "KDA2025-FULL-V9"
        val measurement = GroundedMeasurement(
            "80", "mg/dL", "SELF_MONITORING_CAPILLARY_GLUCOSE", SelfMonitoringMeasurementContext.PREMEAL,
            GroundedPopulation("ADULT", "TYPE_1_DIABETES", "NOT_PREGNANT")
        )
        val targetCriterion = GroundedClinicalCriterion("SMBG_PREMEAL_GENERAL_TARGET", "80", true, "130", true, "mg/dL", listOf(sourceId))
        val safetyCriterion = GroundedClinicalCriterion("SMBG_HYPOGLYCEMIA_ALERT", "54", true, "70", false, "mg/dL", listOf(sourceId))
        val guidance = GroundedAppliedGuidance(
            "HYPO_AWAKE_ORAL_GLUCOSE", buildJsonObject { put("recheckMinutes", "15") }, listOf(sourceId),
            SourceLocation(46, 90, "5-2. 저혈당관리, 권고 2-1", "표 5-2"),
            GroundedGuidanceCriterion(buildJsonObject { put("consciousnessStatus", "AWAKE_AND_CAN_SELF_TREAT") }, GroundedNumericRange(null, false, "70", false))
        )
        val secondGuidance = GroundedAppliedGuidance(
            "EXERCISE_CONFIRM_KETONES", buildJsonObject { put("instruction", "CONFIRM_KETONES") }, listOf(sourceId),
            SourceLocation(60, 118, "운동 전 확인", "표 5-4.1"),
            GroundedGuidanceCriterion(buildJsonObject { put("ketoneStatus", "UNKNOWN") }, null)
        )
        return GroundedClinicalContext(
            "GROUNDING_V2", measurement,
            GroundedSelfMonitoringEvaluation(
                TargetComparison.WITHIN_GENERAL_TARGET, SafetyAssessment.NO_HYPOGLYCEMIA_ALERT,
                targetCriterion.ruleId, safetyCriterion.ruleId, listOf(sourceId), "개인별 목표가 우선합니다.", targetCriterion, listOf(safetyCriterion)
            ),
            listOf(guidance, secondGuidance),
            listOf(
                GroundedNumericClaim("measurement.SELF_MONITORING_INPUT", "80", "mg/dL", MedicalNumericSemanticType.MEASURED_GLUCOSE, NumericClaimOwnerType.MEASUREMENT, "SELF_MONITORING_INPUT", listOf("USER_MEASUREMENT"), "measurement.value"),
                GroundedNumericClaim("rule.SMBG_PREMEAL_GENERAL_TARGET.min", "80", "mg/dL", MedicalNumericSemanticType.TARGET_RANGE_MIN, NumericClaimOwnerType.RULE, targetCriterion.ruleId, listOf(sourceId), "evaluation.criteria[SMBG_PREMEAL_GENERAL_TARGET].min"),
                GroundedNumericClaim("rule.SMBG_PREMEAL_GENERAL_TARGET.max", "130", "mg/dL", MedicalNumericSemanticType.TARGET_RANGE_MAX, NumericClaimOwnerType.RULE, targetCriterion.ruleId, listOf(sourceId), "evaluation.criteria[SMBG_PREMEAL_GENERAL_TARGET].max"),
                GroundedNumericClaim("rule.SMBG_HYPOGLYCEMIA_ALERT.min", "54", "mg/dL", MedicalNumericSemanticType.SAFETY_RANGE_MIN, NumericClaimOwnerType.RULE, safetyCriterion.ruleId, listOf(sourceId), "evaluation.criteria[SMBG_HYPOGLYCEMIA_ALERT].min"),
                GroundedNumericClaim("rule.SMBG_HYPOGLYCEMIA_ALERT.max", "70", "mg/dL", MedicalNumericSemanticType.SAFETY_RANGE_MAX, NumericClaimOwnerType.RULE, safetyCriterion.ruleId, listOf(sourceId), "evaluation.criteria[SMBG_HYPOGLYCEMIA_ALERT].max"),
                GroundedNumericClaim("guidance.HYPO_AWAKE_ORAL_GLUCOSE.threshold.max", "70", "mg/dL", MedicalNumericSemanticType.GUIDANCE_THRESHOLD_MAX, NumericClaimOwnerType.GUIDANCE, guidance.guidanceId, listOf(sourceId), "guidance[HYPO_AWAKE_ORAL_GLUCOSE].criterion.glucoseThreshold.max"),
                GroundedNumericClaim("guidance.HYPO_AWAKE_ORAL_GLUCOSE.approvedFacts.recheckMinutes", "15", "min", MedicalNumericSemanticType.GUIDANCE_FACT, NumericClaimOwnerType.GUIDANCE, guidance.guidanceId, listOf(sourceId), "guidance[HYPO_AWAKE_ORAL_GLUCOSE].approvedFacts.recheckMinutes")
            ),
            listOf(sourceId),
            listOf(
                GroundedSourceCitation("rule.SMBG_PREMEAL_GENERAL_TARGET.criterion", CitationOwnerType.RULE, targetCriterion.ruleId, sourceId, SourceLocation(25, 48, "3-1. 당뇨병 성인에게서 혈당조절 목표", "표 3-1")),
                GroundedSourceCitation("rule.SMBG_HYPOGLYCEMIA_ALERT.criterion", CitationOwnerType.RULE, safetyCriterion.ruleId, sourceId, SourceLocation(30, 53, "저혈당 경고", null)),
                GroundedSourceCitation("guidance.HYPO_AWAKE_ORAL_GLUCOSE.approvedFacts", CitationOwnerType.GUIDANCE, guidance.guidanceId, sourceId, guidance.sourceLocation),
                GroundedSourceCitation("guidance.EXERCISE_CONFIRM_KETONES.approvedFacts", CitationOwnerType.GUIDANCE, secondGuidance.guidanceId, sourceId, secondGuidance.sourceLocation)
            )
        )
    }

    private fun validReport(context: GroundedClinicalContext) = GeminiStructuredReport(
        title = "혈당 리포트", summary = "측정 혈당은 80 mg/dL입니다.", interpretation = "승인된 내용입니다.",
        actionItems = listOf("개인별 목표를 따르세요."),
        numericClaims = listOf(occurrenceClaim(context.numericClaims.first(), ReportBodyField.SUMMARY, 0)),
        clinicalAssertions = ExpectedAssertionsFactory().create(context)
    )

    private fun occurrenceClaim(
        approved: GroundedNumericClaim,
        field: ReportBodyField,
        occurrenceIndex: Int,
        actionItemIndex: Int? = null
    ) = ReportedNumericClaim(
        occurrenceId = "${field.name}.$actionItemIndex.$occurrenceIndex",
        approvedClaimId = approved.claimId,
        bodyField = field,
        actionItemIndex = actionItemIndex,
        occurrenceIndex = occurrenceIndex,
        value = approved.value,
        unit = approved.unit,
        semanticType = approved.semanticType,
        ownerType = approved.ownerType,
        ownerId = approved.ownerId,
        sourceIds = approved.sourceIds
    )

    private fun assertBlocked(context: GroundedClinicalContext, result: ValidatedClinicalReport) {
        assertFalse(result.safeToDisplay)
        assertNull(result.report)
        assertEquals(context.sourceIds, result.sourceIds)
    }

    private fun assertPreciseForbidden(body: String, expectedCode: GroundingViolationCode) {
        val context = approvedContext()
        val result = validator.validate(context, validReport(context).copy(interpretation = body))

        assertBlocked(context, result)
        assertTrue(result.violations.any { it.code == expectedCode })
        assertFalse(result.violations.any { it.code == GroundingViolationCode.UNVERIFIABLE_CLAIM })
    }

    private data class AssertionMutation(
        val field: String,
        val code: GroundingViolationCode,
        val expectedAiValue: JsonElement?,
        val expectedApprovedValue: JsonElement?,
        val mutate: (GeminiClinicalAssertions) -> GeminiClinicalAssertions
    )

    private fun p(value: String) = JsonPrimitive(value)

    private fun p(value: Boolean) = JsonPrimitive(value)

    private fun p(value: Int) = JsonPrimitive(value)

    private fun v(value: JsonElement?) = value?.let(GroundingViolationValue::present)
        ?: GroundingViolationValue.absent()

    private fun <T> List<T>.replaceFirst(transform: (T) -> T): List<T> =
        mapIndexed { index, value -> if (index == 0) transform(value) else value }
}
