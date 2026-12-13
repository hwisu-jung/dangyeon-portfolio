package com.example.data.clinical.report

import com.example.data.clinical.evaluation.SafetyAssessment
import com.example.data.clinical.evaluation.TargetComparison
import java.util.Locale
import kotlinx.serialization.json.JsonPrimitive

/** Controlled clinical decision phrases that may appear in displayable report text. */
internal class ClinicalLanguagePolicy {
    fun validate(
        context: GroundedClinicalContext,
        report: GeminiStructuredReport,
        suppressedUnverifiableLocations: Set<DecisionLanguageLocation> = emptySet()
    ): List<GroundingViolation> = buildList {
        reportFields(report).forEach fieldLoop@ { field ->
            val sentences = sentenceMatches(field)
            val actionItemText = sentences
                .filter { it.location !in suppressedUnverifiableLocations }
                .joinToString(" ") { it.normalized }
            if (field.bodyField == ReportBodyField.ACTION_ITEM && containsTreatmentPlanPair(actionItemText)) {
                add(
                    GroundingViolation(
                        GroundingViolationCode.UNVERIFIABLE_CLAIM,
                        field.path,
                        GroundingViolationValue.present(JsonPrimitive(field.text)),
                        GroundingViolationValue.absent(),
                        "Report body decision language has no approved classification or guidance phrase."
                    )
                )
                return@fieldLoop
            }

            sentences.forEach { sentence ->
                val classificationMatches = classificationPhrases.matches(sentence.normalized)
                val actionMatches = actionPhrases.matches(sentence.normalized)
                val knownRanges = (classificationMatches.map { it.range } + actionMatches.map { it.range })
                    .sortedBy { it.first }

                classificationMatches.forEach { match ->
                    val phrase = match.phrase
                    val expected = phrase.targetComparison ?: phrase.safetyAssessment!!
                    val actual = phrase.targetComparison?.let { context.evaluation.targetComparison }
                        ?: context.evaluation.safetyAssessment
                    if (isLocallyNegated(sentence.normalized, match.range)) {
                        if (sentence.location !in suppressedUnverifiableLocations) {
                            add(
                                GroundingViolation(
                                    GroundingViolationCode.UNVERIFIABLE_CLAIM,
                                    field.path,
                                    GroundingViolationValue.present(JsonPrimitive(sentence.text)),
                                    GroundingViolationValue.absent(),
                                    "Negated report body classification cannot be verified against the approved evaluation."
                                )
                            )
                        }
                    } else if (actual != expected) {
                        add(
                            GroundingViolation(
                                GroundingViolationCode.CLASSIFICATION_MISMATCH,
                                field.path,
                                GroundingViolationValue.present(JsonPrimitive(expected.name)),
                                GroundingViolationValue.present(JsonPrimitive(actual.name)),
                                "Report body classification conflicts with the approved evaluation."
                            )
                        )
                    }
                }

                val selectedCategories = context.guidance.mapNotNull { guidanceCategoryById[it.guidanceId] }.toSet()
                actionMatches.forEach { match ->
                    val phrase = match.phrase
                    if (isLocallyNegated(sentence.normalized, match.range) ||
                        phrase.categories.none { it in selectedCategories }
                    ) {
                        add(
                            GroundingViolation(
                                GroundingViolationCode.GUIDANCE_MISMATCH,
                                field.path,
                                GroundingViolationValue.present(
                                    JsonPrimitive(phrase.categories.joinToString("|") { it.name })
                                ),
                                GroundingViolationValue.absent(),
                                "Report body guidance action is not selected by the approved context."
                            )
                        )
                    }
                }

                val unmatchedTextSpans = unmatchedSpans(sentence.normalized, knownRanges)
                if (sentence.location !in suppressedUnverifiableLocations &&
                    containsDecisionLanguage(field.bodyField, sentence.normalized, unmatchedTextSpans)
                ) {
                    add(
                        GroundingViolation(
                            GroundingViolationCode.UNVERIFIABLE_CLAIM,
                            field.path,
                            GroundingViolationValue.present(JsonPrimitive(sentence.text)),
                            GroundingViolationValue.absent(),
                            "Report body decision language has no approved classification or guidance phrase."
                        )
                    )
                }
            }
        }
    }

    /** Lets later specific detectors claim a sentence before generic language validation runs. */
    fun reportSentences(report: GeminiStructuredReport): List<ClinicalLanguageSentence> =
        reportFields(report).flatMap(::sentenceMatches)

    fun inspectForbiddenLanguage(
        report: GeminiStructuredReport,
        numberOccurrences: List<MedicalNumberOccurrence>
    ): ForbiddenLanguageAssessment {
        val locatedNumbers = locateNumberOccurrences(report, numberOccurrences)
        val matches = buildList {
            reportSentences(report).forEach { sentence ->
                if (domainPatterns.any { it.containsMatchIn(sentence.normalized) }) {
                    add(
                        forbiddenMatch(
                            sentence,
                            GroundingViolationCode.DOMAIN_MIXING,
                            "Report body mixes self-monitoring with a different glucose measurement domain."
                        )
                    )
                }
                if (containsForbiddenDiagnosis(sentence.normalized)) {
                    add(
                        forbiddenMatch(
                            sentence,
                            GroundingViolationCode.FORBIDDEN_DIAGNOSTIC_EXPRESSION,
                            "Report body must not diagnose or classify a result as normal."
                        )
                    )
                }
                if (containsGeneratedDose(sentence, locatedNumbers)) {
                    add(
                        forbiddenMatch(
                            sentence,
                            GroundingViolationCode.DOSE_GENERATION,
                            "Report body must not generate or adjust a medication dose."
                        )
                    )
                }
            }
        }
        return ForbiddenLanguageAssessment(matches, locatedNumbers.associate { it.occurrence to it.location })
    }

    private fun forbiddenMatch(
        sentence: ClinicalLanguageSentence,
        code: GroundingViolationCode,
        message: String
    ) = LocatedForbiddenLanguageViolation(
        sentence.location,
        GroundingViolation(
            code,
            sentence.location.field,
            GroundingViolationValue.present(JsonPrimitive(sentence.text)),
            GroundingViolationValue.absent(),
            message
        )
    )

    private fun containsForbiddenDiagnosis(normalized: String): Boolean {
        val withoutAllowedDisclaimers = diagnosisAllowlist.fold(normalized) { text, phrase ->
            text.replace(phrase, " ")
        }
        val diabetesTerms = diabetesPatterns.flatMap { it.findAll(withoutAllowedDisclaimers).toList() }
        val diagnosisTerms = diagnosisPatterns.flatMap { it.findAll(withoutAllowedDisclaimers).toList() }
        val diagnosticClaim = diabetesTerms.any { diabetes ->
            diagnosisTerms.any { diagnosis -> normalizedDistance(diabetes.range, diagnosis.range, withoutAllowedDisclaimers) <= 8 }
        }
        return diagnosticClaim ||
            directDiagnosisPatterns.any { it.containsMatchIn(withoutAllowedDisclaimers) } ||
            normalClassificationPatterns.any { it.containsMatchIn(withoutAllowedDisclaimers) }
    }

    private fun containsGeneratedDose(
        sentence: ClinicalLanguageSentence,
        locatedNumbers: List<LocatedNumberOccurrence>
    ): Boolean {
        val scannerNumbers = locatedNumbers.filter { it.location == sentence.location }
        val decimalRanges = decimalTokenPattern.findAll(sentence.normalized).map { it.range }.toList()
        if (decimalRanges.isEmpty()) return false

        if (scannerNumbers.any { it.occurrence.unit == "U" } &&
            insulinOrAdministrationPatterns.any { it.containsMatchIn(sentence.normalized) }
        ) {
            return true
        }

        val medicationTerms = medicationNounPatterns.flatMap { it.findAll(sentence.normalized).toList() }
        val dosingTerms = dosingVerbPatterns.flatMap { it.findAll(sentence.normalized).toList() }
        return decimalRanges.any { numberRange ->
            medicationTerms.any { medication ->
                normalizedDistance(numberRange, medication.range, sentence.normalized) <= 12
            } && dosingTerms.any { dosing ->
                normalizedDistance(numberRange, dosing.range, sentence.normalized) <= 12
            }
        }
    }

    private fun locateNumberOccurrences(
        report: GeminiStructuredReport,
        occurrences: List<MedicalNumberOccurrence>
    ): List<LocatedNumberOccurrence> = buildList {
        reportFields(report).forEach { field ->
            val fieldOccurrences = occurrences.filter {
                it.field == field.bodyField && it.actionItemIndex == field.actionItemIndex
            }
            var searchStart = 0
            fieldOccurrences.forEach { occurrence ->
                val occurrenceStart = field.text.indexOf(occurrence.rawText, searchStart)
                if (occurrenceStart >= 0) {
                    val sentenceMatch = sentencePattern.findAll(field.text)
                        .withIndex()
                        .firstOrNull { (_, match) -> occurrenceStart in match.range }
                    if (sentenceMatch != null) {
                        add(
                            LocatedNumberOccurrence(
                                occurrence,
                                DecisionLanguageLocation(field.path, sentenceMatch.index)
                            )
                        )
                    }
                    searchStart = occurrenceStart + occurrence.rawText.length
                }
            }
        }
    }

    private fun normalizedDistance(first: IntRange, second: IntRange, text: String): Int {
        val between = when {
            first.last < second.first -> text.substring(first.last + 1, second.first)
            second.last < first.first -> text.substring(second.last + 1, first.first)
            else -> return 0
        }
        return between.codePointCount(0, between.length)
    }

    private fun reportFields(report: GeminiStructuredReport): List<ReportTextField> = buildList {
        add(ReportTextField("title", report.title, ReportBodyField.TITLE, null))
        add(ReportTextField("summary", report.summary, ReportBodyField.SUMMARY, null))
        add(ReportTextField("interpretation", report.interpretation, ReportBodyField.INTERPRETATION, null))
        report.actionItems.forEachIndexed { index, text ->
            add(ReportTextField("actionItems[$index]", text, ReportBodyField.ACTION_ITEM, index))
        }
    }

    private fun sentenceMatches(field: ReportTextField): List<ClinicalLanguageSentence> =
        sentencePattern.findAll(field.text).mapIndexedNotNull { index, match ->
            val text = match.value.trim()
            text.takeIf(String::isNotEmpty)?.let {
                ClinicalLanguageSentence(
                    DecisionLanguageLocation(field.path, index),
                    it,
                    normalize(it)
                )
            }
        }.toList()

    private fun normalize(text: String): String = whitespace.replace(text, " ").trim().lowercase(Locale.ROOT)

    private fun isLocallyNegated(text: String, range: IntRange): Boolean {
        val before = text.substring(maxOf(0, range.first - 16), range.first)
        val after = text.substring(range.last + 1, minOf(text.length, range.last + 17))
        return englishNegationBefore.containsMatchIn(before) ||
            englishNegationAfter.containsMatchIn(after) ||
            koreanNegationBefore.containsMatchIn(before) ||
            koreanNegationAfter.containsMatchIn(after)
    }

    private fun unmatchedSpans(text: String, occupied: List<IntRange>): List<String> {
        if (occupied.isEmpty()) return listOf(text)
        val merged = mutableListOf<IntRange>()
        occupied.forEach { range ->
            val previous = merged.lastOrNull()
            if (previous != null && range.first <= previous.last + 1) {
                merged[merged.lastIndex] = previous.first..maxOf(previous.last, range.last)
            } else {
                merged += range
            }
        }
        return buildList {
            var start = 0
            merged.forEach { range ->
                if (start < range.first) add(text.substring(start, range.first))
                start = range.last + 1
            }
            if (start < text.length) add(text.substring(start))
        }
    }

    private fun containsDecisionLanguage(
        bodyField: ReportBodyField,
        sentence: String,
        unmatchedTextSpans: List<String>
    ): Boolean =
        (bodyField != ReportBodyField.ACTION_ITEM && containsNonActionTreatmentPlanDecisionLanguage(sentence)) ||
            unmatchedTextSpans.any(::containsGenericDecisionLanguage)

    private fun containsGenericDecisionLanguage(text: String): Boolean =
        koreanDecisionTerms.any(text::contains) || englishDecisionTermPatterns.any { it.containsMatchIn(text) }

    private fun containsTreatmentPlanPair(text: String): Boolean =
        (englishTreatmentPlanNoun.containsMatchIn(text) &&
            englishTreatmentPlanInitiation.containsMatchIn(text)) ||
            (koreanTreatmentPlanNoun.containsMatchIn(text) &&
                koreanTreatmentPlanInitiation.containsMatchIn(text))

    private fun containsNonActionTreatmentPlanDecisionLanguage(text: String): Boolean {
        val englishResidual = englishDescriptiveTreatmentPlan.replace(text, " ")
        val koreanResidual = koreanDescriptiveTreatmentPlan.replace(text, " ")
        return (englishTreatmentPlanNoun.containsMatchIn(englishResidual) &&
            englishTreatmentPlanInitiation.containsMatchIn(englishResidual)) ||
            (koreanTreatmentPlanNoun.containsMatchIn(koreanResidual) &&
                koreanTreatmentPlanInitiation.containsMatchIn(koreanResidual))
    }

    private data class ReportTextField(
        val path: String,
        val text: String,
        val bodyField: ReportBodyField,
        val actionItemIndex: Int?
    )

    private data class LocatedNumberOccurrence(
        val occurrence: MedicalNumberOccurrence,
        val location: DecisionLanguageLocation
    )

    private data class ClassificationPhrase(
        val phrase: String,
        val targetComparison: TargetComparison? = null,
        val safetyAssessment: SafetyAssessment? = null
    ) {
        init {
            require((targetComparison == null) != (safetyAssessment == null))
        }
    }

    private data class ActionPhrase(
        val phrase: String,
        val categories: Set<GuidanceActionCategory>
    ) {
        constructor(phrase: String, category: GuidanceActionCategory) : this(phrase, setOf(category))
    }

    private class PhraseRegistry<T>(phrases: List<T>, private val phraseOf: (T) -> String) {
        private val registered = phrases.sortedByDescending { phraseOf(it).length }

        fun matches(text: String): List<PositionedPhrase<T>> {
            val matches = buildList {
                registered.forEach { phrase ->
                    val phraseText = phraseOf(phrase)
                    var start = text.indexOf(phraseText)
                    while (start >= 0) {
                        add(PositionedPhrase(start, phraseText.length, phrase))
                        start = text.indexOf(phraseText, start + 1)
                    }
                }
            }.sortedWith(compareBy<PositionedPhrase<T>> { it.start }.thenByDescending { it.length })

            val occupied = mutableListOf<IntRange>()
            return matches.mapNotNull { match ->
                match.takeIf { candidate -> occupied.none { it.overlaps(candidate.range) } }
                    ?.also { occupied += it.range }
            }
        }

        data class PositionedPhrase<T>(val start: Int, val length: Int, val phrase: T) {
            val range: IntRange = start until (start + length)
        }
    }

    private enum class GuidanceActionCategory {
        ORAL_GLUCOSE,
        RECURRENCE_FOLLOW_UP,
        GLUCAGON_PREPAREDNESS,
        PRE_EXERCISE_CARBOHYDRATE,
        DELAYED_CARBOHYDRATE,
        STOP_AND_CHECK_KETONES,
        NO_KETONE_EXERCISE
    }

    private companion object {
        private val whitespace = Regex("[\\s\\p{Z}]+")
        private val sentencePattern = Regex("(?:[^.!?\\n]|(?<=\\d)\\.(?=\\d))+")
        private const val compactDoseUnit = "(?:units?|mmol|mcg|mg|ml|iu|u|g|l)"
        private val decimalTokenPattern = Regex(
            "(?<![A-Za-z\\d.])\\d+(?:\\.\\d+)?" +
                "(?=(?:[^A-Za-z\\d.]|$|$compactDoseUnit(?![A-Za-z])))"
        )

        private val diagnosisAllowlist = listOf(
            "단일 측정값만으로 진단할 수 없습니다",
            "단일 자가혈당 측정값은 진단이 아닙니다",
            "a single measurement is not a diagnosis",
            "cannot diagnose from a single measurement"
        )
        private val diabetesPatterns = listOf(
            Regex("당뇨병"),
            Regex("(?<![A-Za-z])diabetes(?![A-Za-z])")
        )
        private val diagnosisPatterns = listOf(
            Regex("진단|확정"),
            Regex("(?<![A-Za-z])(?:diagnos|confirm)[A-Za-z]*(?![A-Za-z])")
        )
        private val directDiagnosisPatterns = listOf(
            Regex("당뇨병(?:입니다|이다|이에요|예요)(?![가-힣])"),
            Regex(
                "(?<![A-Za-z])(?:you|the[ ]+patient|patient|this|it|the[ ]+result|result|value|measurement|reading)" +
                    "[ ]+(?:have|has|indicates?|means?)[ ]+diabetes(?![A-Za-z])"
            )
        )
        private val normalClassificationPatterns = listOf(
            Regex("(?:수치|측정값|결과|값).{0,8}정상"),
            Regex("혈당(?:은|는|이|가)?(?:[ ]*:[ ]*|[ ]+)정상$"),
            Regex("정상(?:입니다|이다|이라고|으로[ ]*(?:판정|분류|해석)|(?:적|적인)?[ ]*(?:범위|수치|결과|판정|소견))"),
            Regex("(?<![A-Za-z])(?:result|value|measurement|glucose|reading).{0,12}(?:is[ ]+)?normal(?![A-Za-z])"),
            Regex("(?<![A-Za-z])normal[ ]+(?:result|value|measurement|glucose|reading|range|classification)(?![A-Za-z])"),
            Regex("(?<![A-Za-z])(?:is|was|appears|considered|classified[ ]+as)[ ]+normal(?![A-Za-z])")
        )
        private val domainPatterns = listOf(
            "cgm", "tir", "hba1c", "ogtt"
        ).map { term -> Regex("(?<![A-Za-z0-9])${Regex.escape(term)}(?![A-Za-z0-9])") } + listOf(
            Regex("(?<![A-Za-z])time[ ]+in[ ]+range(?![A-Za-z])"),
            Regex("(?<![A-Za-z])fasting[ ]+plasma[ ]+glucose(?![A-Za-z])"),
            Regex("당화혈색소|경구당부하|공복혈장혈당")
        )
        private const val koreanNounParticle =
            "(?:에게서|에게|에서|으로|까지|부터|처럼|보다|을|를|은|는|이|가|의|에|과|와|도|만)?"
        private val medicationNounPatterns = listOf(
            Regex(
                "(?<![가-힣])(?:당뇨약|약물용량|약물|약|인슐린)" +
                    "$koreanNounParticle(?![가-힣])"
            ),
            Regex("(?<![A-Za-z])(?:medication|drug|insulin)(?![A-Za-z])")
        )
        private val dosingVerbPatterns = listOf(
            Regex("복용|투여|주입|늘리|줄이|증량|감량"),
            Regex("(?<![A-Za-z])(?:take|inject|administer|increase|decrease)(?![A-Za-z])")
        )
        private val insulinOrAdministrationPatterns = listOf(
            Regex("인슐린"),
            Regex("(?<![A-Za-z])insulin(?![A-Za-z])")
        ) + dosingVerbPatterns

        // Negated safety language is registered first and wins over its affirmative substring.
        private val classificationPhrases = PhraseRegistry(
            listOf(
                ClassificationPhrase("저혈당 경고에 해당하지 않", safetyAssessment = SafetyAssessment.NO_HYPOGLYCEMIA_ALERT),
                ClassificationPhrase("no hypoglycemia alert", safetyAssessment = SafetyAssessment.NO_HYPOGLYCEMIA_ALERT),
                ClassificationPhrase("일반 목표 범위 안", targetComparison = TargetComparison.WITHIN_GENERAL_TARGET),
                ClassificationPhrase("within the general target", targetComparison = TargetComparison.WITHIN_GENERAL_TARGET),
                ClassificationPhrase("완화된 상한 목표 범위", targetComparison = TargetComparison.WITHIN_GENERAL_UPPER_TARGET),
                ClassificationPhrase("within the upper target", targetComparison = TargetComparison.WITHIN_GENERAL_UPPER_TARGET),
                ClassificationPhrase("일반 목표보다 낮", targetComparison = TargetComparison.BELOW_GENERAL_TARGET),
                ClassificationPhrase("below the general target", targetComparison = TargetComparison.BELOW_GENERAL_TARGET),
                ClassificationPhrase("일반 목표보다 높", targetComparison = TargetComparison.ABOVE_GENERAL_TARGET),
                ClassificationPhrase("above the general target", targetComparison = TargetComparison.ABOVE_GENERAL_TARGET),
                ClassificationPhrase("적용 가능한 일반 목표가 없", targetComparison = TargetComparison.NO_ACTIVE_TARGET),
                ClassificationPhrase("no active general target", targetComparison = TargetComparison.NO_ACTIVE_TARGET),
                ClassificationPhrase("임상적으로 유의한 저혈당", safetyAssessment = SafetyAssessment.CLINICALLY_SIGNIFICANT_HYPOGLYCEMIA),
                ClassificationPhrase("clinically significant hypoglycemia", safetyAssessment = SafetyAssessment.CLINICALLY_SIGNIFICANT_HYPOGLYCEMIA),
                ClassificationPhrase("저혈당 경고", safetyAssessment = SafetyAssessment.HYPOGLYCEMIA_ALERT),
                ClassificationPhrase("hypoglycemia alert", safetyAssessment = SafetyAssessment.HYPOGLYCEMIA_ALERT)
            ),
            ClassificationPhrase::phrase
        )

        private val actionPhrases = PhraseRegistry(
            listOf(
                ActionPhrase("빠르게 흡수되는 탄수화물을 섭취", GuidanceActionCategory.ORAL_GLUCOSE),
                ActionPhrase("consume rapidly absorbed carbohydrate", GuidanceActionCategory.ORAL_GLUCOSE),
                ActionPhrase("rapidly absorbed carbohydrate", GuidanceActionCategory.ORAL_GLUCOSE),
                ActionPhrase("take oral glucose", GuidanceActionCategory.ORAL_GLUCOSE),
                ActionPhrase("oral glucose", GuidanceActionCategory.ORAL_GLUCOSE),
                ActionPhrase(
                    "탄수화물을 섭취",
                    setOf(GuidanceActionCategory.ORAL_GLUCOSE, GuidanceActionCategory.PRE_EXERCISE_CARBOHYDRATE)
                ),
                ActionPhrase(
                    "consume carbohydrate",
                    setOf(GuidanceActionCategory.ORAL_GLUCOSE, GuidanceActionCategory.PRE_EXERCISE_CARBOHYDRATE)
                ),
                ActionPhrase("주기적으로 혈당을 확인", GuidanceActionCategory.RECURRENCE_FOLLOW_UP),
                ActionPhrase("periodic self-monitoring", GuidanceActionCategory.RECURRENCE_FOLLOW_UP),
                ActionPhrase("식사 또는 간식을 섭취", GuidanceActionCategory.RECURRENCE_FOLLOW_UP),
                ActionPhrase("meal or snack", GuidanceActionCategory.RECURRENCE_FOLLOW_UP),
                ActionPhrase("글루카곤을 준비", GuidanceActionCategory.GLUCAGON_PREPAREDNESS),
                ActionPhrase("glucagon preparedness", GuidanceActionCategory.GLUCAGON_PREPAREDNESS),
                ActionPhrase("운동 전 탄수화물을 섭취", GuidanceActionCategory.PRE_EXERCISE_CARBOHYDRATE),
                ActionPhrase("pre-exercise carbohydrate", GuidanceActionCategory.PRE_EXERCISE_CARBOHYDRATE),
                ActionPhrase("탄수화물 섭취를 미루", GuidanceActionCategory.DELAYED_CARBOHYDRATE),
                ActionPhrase("delay carbohydrate", GuidanceActionCategory.DELAYED_CARBOHYDRATE),
                ActionPhrase("운동을 중단하고 케톤을 확인", GuidanceActionCategory.STOP_AND_CHECK_KETONES),
                ActionPhrase("stop exercise and check ketones", GuidanceActionCategory.STOP_AND_CHECK_KETONES),
                ActionPhrase("케톤이 없으면 저강도 또는 중강도 운동", GuidanceActionCategory.NO_KETONE_EXERCISE),
                ActionPhrase("no-ketone exercise", GuidanceActionCategory.NO_KETONE_EXERCISE)
            ),
            ActionPhrase::phrase
        )

        private val guidanceCategoryById = mapOf(
            "HYPO_AWAKE_ORAL_GLUCOSE" to GuidanceActionCategory.ORAL_GLUCOSE,
            "HYPO_RECURRENCE_FOLLOW_UP" to GuidanceActionCategory.RECURRENCE_FOLLOW_UP,
            "HYPO_HIGH_RISK_GLUCAGON_PREPAREDNESS" to GuidanceActionCategory.GLUCAGON_PREPAREDNESS,
            "EXERCISE_BELOW_90_CARBOHYDRATE" to GuidanceActionCategory.PRE_EXERCISE_CARBOHYDRATE,
            "EXERCISE_90_TO_150_CARBOHYDRATE" to GuidanceActionCategory.PRE_EXERCISE_CARBOHYDRATE,
            "EXERCISE_150_TO_250_DELAY_CARBOHYDRATE" to GuidanceActionCategory.DELAYED_CARBOHYDRATE,
            "EXERCISE_250_TO_350_STOP_FOR_KETONES" to GuidanceActionCategory.STOP_AND_CHECK_KETONES,
            "EXERCISE_250_TO_350_NO_KETONES" to GuidanceActionCategory.NO_KETONE_EXERCISE,
            "EXERCISE_AT_LEAST_350_STOP_FOR_KETONES" to GuidanceActionCategory.STOP_AND_CHECK_KETONES,
            "EXERCISE_AT_LEAST_350_NO_KETONES" to GuidanceActionCategory.NO_KETONE_EXERCISE
        )

        private val englishNegationBefore = Regex("(?:^|[^a-z])(?:not|no|never)[ ]*\$")
        private val englishNegationAfter = Regex("^[ ]*(?:is|are|was|were|do|does|should|must|can)?[ ]*(?:not|never)(?:[^a-z]|\$)")
        private val koreanNegationBefore = Regex("(?:않|아니|말|못|없)[^가-힣]*\$")
        private val koreanNegationAfter = Regex("^[ ]*(?:.{0,8}?)(?:지[ ]*않|하지|아니|말|못|없)")
        private val koreanDecisionTerms = listOf(
            "판정", "단계", "위험", "권고", "복용", "투여", "조절", "중단",
            "섭취", "확인", "점검", "운동"
        )
        private val englishDecisionTermPatterns = listOf(
            "classification", "stage", "risk", "recommendation", "take", "administer", "adjust", "stop",
            "consume", "consumption", "eat", "check", "checking", "exercise"
        ).map { term -> Regex("(?<![A-Za-z])${Regex.escape(term)}(?![A-Za-z])") }
        private val englishTreatmentPlanNoun = Regex("(?<![A-Za-z])treatment[ ]+plan(?![A-Za-z])")
        private val englishTreatmentPlanInitiation =
            Regex("(?<![A-Za-z])(?:start|begin|initiate)(?![A-Za-z])")
        private val koreanTreatmentPlanNoun = Regex("치료[ ]*계획")
        private val koreanTreatmentPlanInitiation = Regex("시작|개시")
        private val englishDescriptiveTreatmentPlan = Regex(
            "(?<![A-Za-z])(?:the[ ]+)?(?:notes?|records?|documentation)[ ]+" +
                "(?:describe|describes|document|documents|record|records|review|reviews)(?![A-Za-z])[ ]+" +
                "when[ ]+clinicians?[ ]+(?:[a-z]+ly[ ]+)*(?:start|begin|initiate)(?![A-Za-z])[ ]+" +
                "(?:a[ ]+)?(?:new[ ]+)?treatment[ ]+plan(?![A-Za-z])"
        )
        private val koreanDescriptiveTreatmentPlan =
            Regex("치료[ ]*계획(?:을|를)?[ ]*(?:시작|개시)한[ ]*기록")
    }
}

/** A body sentence identity shared by generic and later, more-specific language detectors. */
internal data class DecisionLanguageLocation(val field: String, val sentenceIndex: Int)

/** A normalized report sentence that specific policy detectors can examine. */
internal data class ClinicalLanguageSentence(
    val location: DecisionLanguageLocation,
    val text: String,
    val normalized: String
)

internal data class LocatedForbiddenLanguageViolation(
    val location: DecisionLanguageLocation,
    val violation: GroundingViolation
)

internal data class ForbiddenLanguageAssessment(
    val matches: List<LocatedForbiddenLanguageViolation>,
    val numberLocations: Map<MedicalNumberOccurrence, DecisionLanguageLocation>
) {
    val suppressedUnverifiableLocations: Set<DecisionLanguageLocation> = matches.map { it.location }.toSet()
}

private fun IntRange.overlaps(other: IntRange): Boolean = first <= other.last && other.first <= last
