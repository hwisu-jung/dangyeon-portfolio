package com.example.data.sync

import com.example.data.local.entity.GlucoseRecord
import com.google.firebase.Timestamp
import com.google.firebase.firestore.*
import kotlinx.coroutines.tasks.await
import java.util.Date

class FirestoreGlucoseSyncRemote(
    private val ownerUid: String,
    private val ensureOwner: () -> Unit,
    private val firestore: FirebaseFirestore = FirebaseFirestore.getInstance()
) : GlucoseSyncRemote {
    private val records = firestore.collection("yaksok_users").document(ownerUid).collection("records_v1")

    override suspend fun available(): Boolean {
        ensureOwner()
        val config = firestore.collection("app_config").document("version").get(Source.SERVER).await()
        ensureOwner()
        if (config.getLong("glucose_backup_contract_version") != 1L) return false
        val rollout = firestore.collection("glucose_backup_rollout").document(ownerUid).get(Source.SERVER).await()
        ensureOwner()
        return rollout.getBoolean("enabled") == true
    }

    override suspend fun setEnabled(enabled: Boolean) {
        ensureOwner()
        // Transactions fail offline, so an old queued opt-in cannot silently execute later.
        firestore.runTransaction { tx ->
            ensureOwner()
            tx.set(firestore.collection("yaksok_users").document(ownerUid).collection("preferences").document("cloud_backup"),
                mapOf("schemaVersion" to 1, "enabled" to enabled, "updatedAt" to FieldValue.serverTimestamp()))
        }.await()
        ensureOwner()
    }

    override suspend fun isEnabled(): Boolean {
        ensureOwner()
        val snapshot = firestore.collection("yaksok_users").document(ownerUid).collection("preferences")
            .document("cloud_backup").get(Source.SERVER).await()
        ensureOwner()
        return snapshot.getBoolean("enabled") == true
    }

    override suspend fun list(sinceMillis: Long?): RemoteGlucoseBatch {
        ensureOwner()
        val result = mutableListOf<RemoteGlucose>()
        var checkpoint = sinceMillis
        var cursor: DocumentSnapshot? = null
        do {
            ensureOwner()
            var query: Query = records.whereEqualTo("kind", "glucose")
            if (sinceMillis != null) query = query.whereGreaterThanOrEqualTo("updatedAt", Timestamp(Date(sinceMillis)))
            query = query.orderBy("updatedAt").orderBy(FieldPath.documentId()).limit(200)
            cursor?.let { query = query.startAfter(it) }
            val page = query.get(Source.SERVER).await()
            ensureOwner()
            for (doc in page.documents) {
                checkpoint = maxOf(checkpoint ?: Long.MIN_VALUE, requireNotNull(doc.getTimestamp("updatedAt")).toDate().time)
                result += decode(doc)
            }
            cursor = if (page.size() == 200) page.documents.last() else null
        } while (cursor != null)
        return RemoteGlucoseBatch(result, checkpoint)
    }

    override suspend fun get(id: String): RemoteGlucose? {
        ensureOwner()
        val snapshot = records.document(id).get(Source.SERVER).await()
        ensureOwner()
        return if (snapshot.exists()) decode(snapshot) else null
    }

    override suspend fun write(id: String, expectedRevision: Long, json: String?): RemoteGlucose {
        ensureOwner()
        json?.let(GlucoseWire::validate)
        val target = records.document(id)
        val saved = firestore.runTransaction { tx ->
            ensureOwner()
            val doc = tx.get(target)
            if (!doc.exists()) {
                check(expectedRevision == 0L && json != null) { "서버 기록이 변경됐습니다. 다시 동기화해주세요." }
                tx.set(target, CloudRecordContract.create(ownerUid, id, CloudRecordContract.glucose(GlucoseWire.decode(json))))
                RemoteGlucose(id, 1, json)
            } else {
                val current = decode(doc)
                if (current.json == json) current
                else {
                    check(current.revision == expectedRevision && current.json != null) { "서버 기록이 변경됐습니다. 다시 동기화해주세요." }
                    val patch = if (json == null) CloudRecordContract.tombstone(expectedRevision)
                        else CloudRecordContract.update(CloudRecordContract.glucose(GlucoseWire.decode(json)), expectedRevision)
                    tx.update(target, patch)
                    RemoteGlucose(id, expectedRevision + 1, json)
                }
            }
        }.await()
        ensureOwner()
        return saved
    }

    private fun decode(doc: DocumentSnapshot): RemoteGlucose {
        check(doc.getString("ownerUid") == ownerUid && doc.getString("recordId") == doc.id &&
            doc.getLong("schemaVersion") == 1L && doc.getString("kind") == "glucose" && doc.getString("source") == "manual") {
            "지원하지 않는 서버 기록 형식입니다."
        }
        val revision = requireNotNull(doc.getLong("revision"))
        require(revision > 0)
        if (doc.getBoolean("deleted") == true) return RemoteGlucose(doc.id, revision, null)
        check(doc.getBoolean("deleted") == false)
        val record = GlucoseRecord(date = requireNotNull(doc.getString("payload.date")), time = requireNotNull(doc.getString("payload.time")),
            glucoseValue = Math.toIntExact(requireNotNull(doc.getLong("payload.glucoseValue"))),
            measurementType = requireNotNull(doc.getString("payload.measurementType")), mealType = requireNotNull(doc.getString("payload.mealType")),
            mealMemo = requireNotNull(doc.getString("payload.mealMemo")), medicationTakenRelated = requireNotNull(doc.getBoolean("payload.medicationTakenRelated")),
            memo = requireNotNull(doc.getString("payload.memo")))
        val encoded = GlucoseWire.encode(record)
        GlucoseWire.validate(encoded)
        return RemoteGlucose(doc.id, revision, encoded)
    }
}
