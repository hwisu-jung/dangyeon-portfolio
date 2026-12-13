package com.example.data.clinical.diagnostic

internal const val VALID_SOURCE_JSON = """
{
  "sourceId": "SOURCE-1",
  "publisher": "대한당뇨병학회",
  "documentTitle": "2025 당뇨병 진료지침",
  "edition": "제9판",
  "chapter": "01 당뇨병 분류 및 진단검사",
  "section": "1-1. 당뇨병 진단 및 분류",
  "table": "표 1-1.1",
  "printedPage": 14,
  "pdfPageNumber": 8,
  "pdfPageIndex": 7,
  "spreadSide": "left",
  "sourceUrl": "https://example.test/guideline.pdf",
  "evidenceSummary": "진단 기준"
}
"""

internal const val VALID_RULES_JSON = """
{
  "ruleId": "FPG-NORMAL",
  "range": {"min": null, "minInclusive": false, "max": 100.0, "maxInclusive": false},
  "resultCode": "NORMAL_GLUCOSE_CRITERION",
  "clinicalLabel": "정상혈당 기준",
  "displayLabel": "정상혈당 범위에 해당",
  "evidenceType": "direct",
  "sourceIds": ["SOURCE-1"]
},
{
  "ruleId": "FPG-PREDIABETES",
  "range": {"min": 100.0, "minInclusive": true, "max": 126.0, "maxInclusive": false},
  "resultCode": "PREDIABETES_IFG_CRITERION",
  "clinicalLabel": "공복혈당장애",
  "displayLabel": "당뇨병전단계 범위에 해당",
  "evidenceType": "direct",
  "sourceIds": ["SOURCE-1"]
},
{
  "ruleId": "FPG-DIABETES",
  "range": {"min": 126.0, "minInclusive": true, "max": null, "maxInclusive": false},
  "resultCode": "DIABETES_DIAGNOSTIC_CRITERION",
  "clinicalLabel": "당뇨병 진단기준",
  "displayLabel": "당뇨병 진단기준에 해당하는 수치",
  "evidenceType": "direct",
  "sourceIds": ["SOURCE-1"]
}
"""

internal fun diagnosticTestJson(
    testKey: String = "fasting_plasma_glucose",
    unit: String = "mg/dL",
    measurementContextJson: String = """{"fastingHoursMin": 8}""",
    rulesJson: String = VALID_RULES_JSON
): String = """
{
  "testKey": "$testKey",
  "displayName": "공복혈장포도당",
  "aliases": ["공복혈당", "FPG"],
  "specimen": "plasma",
  "unit": "$unit",
  "measurementContext": $measurementContextJson,
  "rules": [$rulesJson]
}
""".trimIndent()

internal fun validDiagnosticDatasetJson(
    sourcesJson: String = VALID_SOURCE_JSON,
    testsJson: String = diagnosticTestJson()
): String = """
{
  "schemaVersion": "1.0.0",
  "datasetId": "test-diagnostic-ranges",
  "datasetType": "diagnosticRangeInterpretation",
  "language": "ko-KR",
  "verificationStatus": "verified",
  "verificationMethod": "authorReviewAndAutomatedBoundaryChecks",
  "independentSecondReview": false,
  "preparedBy": "wp230",
  "preparedAt": "2026-08-22",
  "verifiedBy": ["wp230"],
  "verifiedAt": "2026-08-22",
  "scope": {
    "population": "adultNonpregnant",
    "intendedUse": "screeningAndResultExplanation",
    "excludedUses": ["definitiveDiagnosisFromSingleResult"]
  },
  "sources": [$sourcesJson],
  "tests": [$testsJson],
  "confirmationPolicy": {
    "singleResultCanConfirmDiagnosis": false,
    "singleResultDisplayTerm": "당뇨병 진단기준에 해당하는 수치",
    "forbiddenSingleResultTerm": "당뇨병 확진",
    "repeatTestOnDifferentDay": true,
    "sameDayAtLeastTwoCriteriaSatisfiedCanConfirm": true,
    "medicalReviewRequired": true
  }
}
""".trimIndent()
