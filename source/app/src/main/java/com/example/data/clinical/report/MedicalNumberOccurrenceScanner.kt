package com.example.data.clinical.report

import java.math.BigDecimal
import java.util.Locale

internal data class MedicalNumberOccurrence(
    val field: ReportBodyField,
    val actionItemIndex: Int?,
    val occurrenceIndex: Int,
    val value: String,
    val unit: String,
    val rawText: String,
    val fieldPath: String,
    val bareClinicalCandidate: Boolean = false,
    val malformedNumericCandidate: Boolean = false
)

/** Extracts the measurements present in the displayable body of a report. */
internal object MedicalNumberOccurrenceScanner {
    private val unitAliases = linkedMapOf(
        "mg/dl" to "mg/dL",
        "단위" to "U",
        "min" to "min",
        "iu" to "U",
        "분" to "min",
        "u" to "U",
        "g" to "g",
        "%" to "%"
    )
    private val unitAlternatives = unitAliases.keys.sortedByDescending { it.length }
        .joinToString("|") { Regex.escape(it) }
    private val unitPattern = Regex(
        "(?<![\\p{L}\\p{N}.,+\\-\\u2212])" +
            "(?<number>[+\\-\\u2212.,0-9]*[0-9][+\\-\\u2212.,0-9]*)" +
            "[ \\t]*(?<unit>$unitAlternatives)(?![A-Za-z])",
        RegexOption.IGNORE_CASE
    )
    private val bareNumberPattern = Regex(
        "(?<![A-Za-z0-9.,+\\-\\u2212])" +
            "(?<number>[+\\-\\u2212.,0-9]*[0-9][+\\-\\u2212.,0-9]*)" +
            "(?![A-Za-z0-9.,+\\-\\u2212])"
    )
    private val supportedNumberPattern = Regex(
        "[+\\-\\u2212]?(?:(?:[0-9]+|[0-9]{1,3}(?:,[0-9]{3})+)(?:\\.[0-9]+)?|\\.[0-9]+)"
    )
    private val isoDatePattern = Regex("\\b\\d{4}-\\d{2}-\\d{2}\\b")
    private val listPrefixPattern = Regex("(?<![\\p{L}\\d])\\d+\\s*[.)번](?![\\p{L}\\d])")
    private val clinicalKeywords = listOf("혈당", "glucose", "hba1c", "인슐린", "insulin", "용량", "dose")

    fun scan(report: GeminiStructuredReport): List<MedicalNumberOccurrence> {
        val fields = buildList {
            add(SelectedField(ReportBodyField.TITLE, null, report.title, "title"))
            add(SelectedField(ReportBodyField.SUMMARY, null, report.summary, "summary"))
            add(SelectedField(ReportBodyField.INTERPRETATION, null, report.interpretation, "interpretation"))
            report.actionItems.forEachIndexed { index, text ->
                add(SelectedField(ReportBodyField.ACTION_ITEM, index, text, "actionItems[$index]"))
            }
        }

        return fields.flatMap { field -> scanField(field) }
    }

    private fun scanField(field: SelectedField): List<MedicalNumberOccurrence> {
        val isoDateRanges = isoDatePattern.findAll(field.text).map { it.range }.toList()
        val unitMatches = unitPattern.findAll(field.text).filter { match ->
            val numberRange = match.groups["number"]!!.range
            isoDateRanges.none { dateRange ->
                dateRange.contains(numberRange.first) || dateRange.contains(numberRange.last)
            }
        }.toList()
        val occupied = unitMatches.map { it.range }
        val matches = buildList {
            unitMatches.forEach { match ->
                val number = match.groups["number"]!!.value
                val alias = match.groups["unit"]!!.value.lowercase(Locale.ROOT)
                val parsed = parseNumber(number)
                add(
                    Candidate(
                        range = match.range,
                        value = parsed.value,
                        unit = unitAliases.getValue(alias),
                        rawText = match.value,
                        bareClinicalCandidate = false,
                        malformedNumericCandidate = parsed.malformed
                    )
                )
            }
            bareNumberPattern.findAll(field.text).forEach { match ->
                if (occupied.none { it.contains(match.range.first) || it.contains(match.range.last) }) {
                    val numberStart = match.range.first
                    if (isBareClinicalCandidate(field.text, match) &&
                        isoDateRanges.none { it.contains(numberStart) } &&
                        !listPrefixPattern.findAll(field.text).any { it.range.contains(numberStart) }
                    ) {
                        add(
                            parseNumber(match.value).let { parsed ->
                                Candidate(
                                    range = match.range,
                                    value = parsed.value,
                                    unit = "",
                                    rawText = match.value,
                                    bareClinicalCandidate = true,
                                    malformedNumericCandidate = parsed.malformed
                                )
                            }
                        )
                    }
                }
            }
        }.sortedBy { it.range.first }

        return matches.mapIndexed { index, candidate ->
            MedicalNumberOccurrence(
                field = field.field,
                actionItemIndex = field.actionItemIndex,
                occurrenceIndex = index,
                value = candidate.value,
                unit = candidate.unit,
                rawText = candidate.rawText,
                fieldPath = field.path,
                bareClinicalCandidate = candidate.bareClinicalCandidate,
                malformedNumericCandidate = candidate.malformedNumericCandidate
            )
        }
    }

    private fun isBareClinicalCandidate(text: String, number: MatchResult): Boolean {
        val lowerText = text.lowercase(Locale.ROOT)
        return clinicalKeywords.any { keyword ->
            var keywordStart = lowerText.indexOf(keyword)
            while (keywordStart >= 0) {
                val keywordEnd = keywordStart + keyword.length
                val distance = when {
                    keywordEnd <= number.range.first -> text.substring(keywordEnd, number.range.first)
                    number.range.last + 1 <= keywordStart -> text.substring(number.range.last + 1, keywordStart)
                    else -> null
                }
                if (distance != null && normalizedDistance(distance) <= 8) return@any true
                keywordStart = lowerText.indexOf(keyword, keywordStart + 1)
            }
            false
        }
    }

    private fun normalizedDistance(text: String): Int {
        val normalized = text.filterNot(Char::isWhitespace)
        return normalized.codePointCount(0, normalized.length)
    }

    private fun parseNumber(number: String): ParsedNumber {
        if (!supportedNumberPattern.matches(number)) return ParsedNumber(number, malformed = true)
        val normalized = number.replace('\u2212', '-').replace(",", "")
        return ParsedNumber(BigDecimal(normalized).stripTrailingZeros().toPlainString(), malformed = false)
    }

    private data class SelectedField(
        val field: ReportBodyField,
        val actionItemIndex: Int?,
        val text: String,
        val path: String
    )

    private data class Candidate(
        val range: IntRange,
        val value: String,
        val unit: String,
        val rawText: String,
        val bareClinicalCandidate: Boolean,
        val malformedNumericCandidate: Boolean
    )

    private data class ParsedNumber(val value: String, val malformed: Boolean)
}
