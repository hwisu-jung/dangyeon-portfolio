package com.example.data.sync

import android.util.Log
import com.example.data.local.entity.GlucoseRecord
import com.example.data.local.entity.LifestyleRecord
import com.example.data.local.entity.Medication
import com.example.data.local.entity.MedicationLog
import com.example.data.local.entity.ReportInsight
import com.example.data.auth.AuthManager
import com.google.firebase.firestore.FirebaseFirestore
import com.example.data.local.entity.UserProfile
import kotlinx.coroutines.tasks.await

class FirestoreManager(private val authManager: AuthManager, private val ownerUid: String? = authManager.currentUser.value?.uid) {
    private val firestore = FirebaseFirestore.getInstance()
    
    suspend fun getMinAppVersion(): Int {
        return try {
            val snapshot = firestore.collection("app_config")
                .document("version")
                .get()
                .await()
            if (snapshot.exists()) {
                snapshot.getLong("min_version_code")?.toInt() ?: 1
            } else {
                1
            }
        } catch (e: Exception) {
            e.printStackTrace()
            1
        }
    }
    
    private val userId: String
        get() {
            return if (com.example.data.auth.AccountStorage.ownsSession(ownerUid, authManager.currentUser.value?.uid))
                ownerUid!! else "anonymous_user"
        }

    private var profileListenerRegistration: com.google.firebase.firestore.ListenerRegistration? = null

    fun listenToUserProfile(onProfileDeleted: () -> Unit) {
        val currentUserId = userId
        if (currentUserId.startsWith("guest_") || currentUserId == "anonymous_user") return
        
        profileListenerRegistration?.remove()
        var hasExisted = false
        profileListenerRegistration = firestore.collection("yaksok_users").document(currentUserId)
            .addSnapshotListener { snapshot, e ->
                if (e != null) {
                    e.printStackTrace()
                    return@addSnapshotListener
                }
                if (snapshot != null) {
                    if (snapshot.exists()) {
                        hasExisted = true
                    } else if (hasExisted) {
                        onProfileDeleted()
                    }
                }
            }
    }

    fun removeProfileListener() {
        profileListenerRegistration?.remove()
        profileListenerRegistration = null
    }

    /** Explicit settings action only; login/profile lookup must never call this. */
    suspend fun wipeAllUserSubcollections() {
        val currentUserId = userId
        check(currentUserId != "anonymous_user") { "로그인이 필요합니다." }
        val userRef = firestore.collection("yaksok_users").document(currentUserId)
        for (name in listOf("glucose_records", "lifestyle_records", "medications", "medication_logs", "report_insights")) {
            val docs = userRef.collection(name).get().await()
            for (chunk in docs.documents.chunked(400)) {
                check(userId == currentUserId) { "로그인 계정이 변경되었습니다." }
                firestore.runBatch { batch -> chunk.forEach { batch.delete(it.reference) } }.await()
            }
        }
    }

    suspend fun getUserProfile(): UserProfile? {
        if (userId == "anonymous_user") return null
        val doc = firestore.collection("yaksok_users").document(userId).get().await()
        return if (doc.exists()) {
            doc.toObject(UserProfile::class.java)
        } else {
            null
        }
    }

    fun saveUserProfile(profile: UserProfile, onSuccess: () -> Unit = {}, onFailure: (Exception) -> Unit = {}) {
        val uid = ownerUid
        if (uid == null || userId != uid || profile.uid != uid) {
            onFailure(IllegalStateException("로그인 계정이 변경되었습니다. 다시 시도해주세요."))
            return
        }
        try { ProfileContract.validate(profile, uid) } catch (e: IllegalArgumentException) {
            onFailure(e)
            return
        }
        val docRef = firestore.collection("yaksok_users").document(uid)
        fun save(uploadedProfile: UserProfile) {
            if (userId != uid) {
                onFailure(IllegalStateException("로그인 계정이 변경되었습니다. 다시 시도해주세요."))
                return
            }
            val document = try { ProfileContract.toDocument(uploadedProfile, uid) }
                catch (e: IllegalArgumentException) { onFailure(e); return }
            docRef.set(document, com.google.firebase.firestore.SetOptions.merge())
                .addOnSuccessListener { onSuccess() }
                .addOnFailureListener { onFailure(it) }
        }
        save(profile)
    }

    fun saveReportInsight(record: ReportInsight) {
        if (userId.startsWith("guest_") || userId == "anonymous_user") return
        if (record.id == 0L) {
            Log.e("FirestoreManager", "saveReportInsight: record.id is 0, skipping")
            return
        }
        firestore.collection("yaksok_users").document(userId)
            .collection("report_insights")
            .document(String.format("%010d", record.id))
            .set(record)
            .addOnSuccessListener { Log.d("FirestoreManager", "ReportInsight 저장 성공: ${record.id}") }
            .addOnFailureListener { e -> Log.e("FirestoreManager", "ReportInsight 저장 실패: ${e.message}", e) }
    }

    suspend fun hasReportForTodayAndPeriod(date: String, periodDays: Int): Boolean {
        val currentUserId = userId
        if (currentUserId.startsWith("guest_") || currentUserId == "anonymous_user") return false
        return try {
            val snapshot = firestore.collection("yaksok_users").document(currentUserId)
                .collection("report_insights")
                .whereEqualTo("date", date)
                .whereEqualTo("periodDays", periodDays)
                .get().await()
            !snapshot.isEmpty
        } catch (e: Exception) {
            Log.e("FirestoreManager", "Error checking report: ${e.message}")
            false
        }
    }

    fun deleteReportInsight(id: Long) {
        if (userId.startsWith("guest_") || userId == "anonymous_user") return
        firestore.collection("yaksok_users").document(userId)
            .collection("report_insights")
            .document(String.format("%010d", id))
            .delete()
    }

    fun saveGlucoseRecord(record: GlucoseRecord) {
        if (userId.startsWith("guest_") || userId == "anonymous_user") return
        if (record.id == 0L) return
        val docRef = firestore.collection("yaksok_users").document(userId)
            .collection("glucose_records")
            .document(String.format("%010d", record.id))
            
        docRef.set(record)
            .addOnSuccessListener { Log.d("FirestoreManager", "혈당 저장 성공") }
            .addOnFailureListener { e -> Log.e("FirestoreManager", "혈당 저장 실패: ${e.message}", e) }
    }

    fun deleteGlucoseRecord(id: Long) {
        if (userId.startsWith("guest_") || userId == "anonymous_user") return
        firestore.collection("yaksok_users").document(userId)
            .collection("glucose_records")
            .document(String.format("%010d", id))
            .delete()
    }

    fun saveLifestyleRecord(record: LifestyleRecord) {
        if (userId.startsWith("guest_") || userId == "anonymous_user") return
        if (record.id == 0L) return
        val docRef = firestore.collection("yaksok_users").document(userId)
            .collection("lifestyle_records")
            .document(String.format("%010d", record.id))
            
        // Legacy caller is disabled; never upload a photo or serialize a device URI if reused.
        docRef.set(record.copy(mealPhotoUri = ""))
            .addOnFailureListener { e -> Log.e("FirestoreManager", "생활패턴 저장 실패", e) }
    }

    fun deleteLifestyleRecord(id: Long) {
        if (userId.startsWith("guest_") || userId == "anonymous_user") return
        firestore.collection("yaksok_users").document(userId)
            .collection("lifestyle_records")
            .document(String.format("%010d", id))
            .delete()
    }

    fun saveMedication(record: Medication) {
        if (userId.startsWith("guest_") || userId == "anonymous_user") return
        if (record.id == 0L) return
        firestore.collection("yaksok_users").document(userId)
            .collection("medications")
            .document(String.format("%010d", record.id))
            .set(record)
            .addOnSuccessListener { Log.d("FirestoreManager", "복약 저장 성공") }
            .addOnFailureListener { e -> Log.e("FirestoreManager", "복약 저장 실패: ${e.message}", e) }
    }

    fun deleteMedication(id: Long) {
        if (userId.startsWith("guest_") || userId == "anonymous_user") return
        firestore.collection("yaksok_users").document(userId)
            .collection("medications")
            .document(String.format("%010d", id))
            .delete()
    }
    
    fun saveMedicationLog(record: MedicationLog) {
        if (userId.startsWith("guest_") || userId == "anonymous_user") return
        if (record.id == 0L) return
        firestore.collection("yaksok_users").document(userId)
            .collection("medication_logs")
            .document(String.format("%010d", record.id))
            .set(record)
            .addOnSuccessListener { Log.d("FirestoreManager", "복약 기록 저장 성공") }
            .addOnFailureListener { e -> Log.e("FirestoreManager", "복약 기록 저장 실패: ${e.message}", e) }
    }

    fun deleteMedicationLog(id: Long) {
        if (userId.startsWith("guest_") || userId == "anonymous_user") return
        firestore.collection("yaksok_users").document(userId)
            .collection("medication_logs")
            .document(String.format("%010d", id))
            .delete()
    }
}

