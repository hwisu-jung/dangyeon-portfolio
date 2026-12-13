package com.example.data.sync

import com.example.data.local.entity.*
import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import java.util.UUID

/** Pure wire mapping for the next sync Epic. Does not upload data or replace Room IDs. */
object CloudRecordContract {
    private val idPattern = Regex("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
    fun newRecordId(): String = UUID.randomUUID().toString()

    data class Payload internal constructor(val kind: String, val source: String, val fields: Map<String, Any?>)

    fun create(ownerUid: String, recordId: String, payload: Payload): Map<String, Any?> {
        require(ownerUid.isNotBlank() && !ownerUid.contains('/'))
        require(recordId.matches(idPattern)) { "A persistent UUID v4 is required; never use a Room row ID." }
        return mapOf("recordId" to recordId, "ownerUid" to ownerUid, "schemaVersion" to 1,
            "kind" to payload.kind, "source" to payload.source, "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp(), "revision" to 1, "deleted" to false, "payload" to payload.fields)
    }

    /** Apply to the latest server revision in a transaction. Tombstones cannot be revived. */
    fun update(payload: Payload, expectedRevision: Long): Map<String, Any?> {
        require(expectedRevision in 1 until Long.MAX_VALUE)
        return mapOf("payload" to payload.fields, "kind" to payload.kind, "source" to payload.source,
            "revision" to expectedRevision + 1, "updatedAt" to FieldValue.serverTimestamp())
    }

    fun tombstone(expectedRevision: Long): Map<String, Any?> {
        require(expectedRevision in 1 until Long.MAX_VALUE)
        return mapOf("deleted" to true, "payload" to emptyMap<String, Any?>(),
            "revision" to expectedRevision + 1, "updatedAt" to FieldValue.serverTimestamp())
    }

    fun glucose(r: GlucoseRecord) = Payload("glucose", "manual", mapOf(
        "date" to r.date, "time" to r.time, "glucoseValue" to r.glucoseValue, "measurementType" to r.measurementType,
        "mealType" to r.mealType, "mealMemo" to r.mealMemo, "medicationTakenRelated" to r.medicationTakenRelated, "memo" to r.memo))

    fun lifestyle(r: LifestyleRecord) = Payload("lifestyle", "manual", mapOf(
        "date" to r.date, "exerciseMinutes" to r.exerciseMinutes, "sleepHours" to r.sleepHours?.toDouble(),
        "waterCups" to r.waterCups, "stressLevel" to r.stressLevel, "moodLevel" to r.moodLevel,
        "fatigueLevel" to r.fatigueLevel, "bodyConditionMemo" to r.bodyConditionMemo,
        "mealContent" to r.mealContent, "nutritionInfo" to r.nutritionInfo, "freeMemo" to r.freeMemo))

    fun medication(r: Medication): Payload {
        val days = r.daysOfWeek.split(',').map { it.trim().toInt() }
        require(days.isNotEmpty() && days.all { it in 1..7 } && days.distinct().size == days.size)
        return Payload("medication", "manual", mapOf("name" to r.name, "dosageText" to r.dosageText,
            "timing" to r.timing, "hour" to r.hour, "minute" to r.minute, "memo" to r.memo,
            "daysOfWeek" to days, "alarmType" to r.alarmType, "active" to r.active))
    }

    fun medicationLog(r: MedicationLog, medicationRecordId: String): Payload {
        require(medicationRecordId.matches(idPattern)) { "Resolve the medication's persistent cloud ID first." }
        return Payload("medication_log", "manual", mapOf("medicationRecordId" to medicationRecordId,
            "medicationName" to r.medicationName, "scheduledDate" to r.scheduledDate, "scheduledTime" to r.scheduledTime,
            "taken" to r.taken, "takenAt" to r.takenAt?.let(::timestamp), "memo" to r.memo))
    }

    fun healthSummary(r: HealthDailySummary) = Payload("health_summary", "samsung_health", mapOf(
        "date" to r.date, "exerciseMinutes" to r.exerciseMinutes, "exerciseSessionCount" to r.exerciseSessionCount,
        "sleepMinutes" to r.sleepMinutes, "steps" to r.steps, "caloriesKcal" to r.caloriesKcal,
        "distanceMeters" to r.distanceMeters, "averageHeartRate" to r.averageHeartRate,
        "minHeartRate" to r.minHeartRate, "maxHeartRate" to r.maxHeartRate,
        "sourcePackage" to r.sourcePackage, "importedAt" to timestamp(r.importedAt)))

    fun report(r: ReportInsight) = Payload("report", "ai", mapOf("date" to r.date, "periodDays" to r.periodDays,
        "type" to r.type, "title" to r.title, "summary" to r.summary, "description" to r.description,
        "advice" to r.advice, "actionPlan" to r.actionPlan, "score" to r.score,
        "toneString" to r.toneString, "generatedAt" to timestamp(r.timestamp)))

    private fun timestamp(millis: Long) = Timestamp(java.util.Date(millis))
}
