package com.example.data.sync

import com.google.firebase.firestore.FirebaseFirestoreException

object BackupQuotaPolicy {
    const val RETRY_AFTER = "quota_retry_after"
    const val COOLDOWN_MS = 24 * 60 * 60 * 1000L
    const val MESSAGE = "서버 사용 한도에 도달해 백업·복원을 잠시 쉬고 있습니다. 기기 기록은 보존되며 24시간 후 다시 시도합니다."

    fun isQuotaError(error: Throwable): Boolean = generateSequence(error) { it.cause }
        .take(10).any { it is FirebaseFirestoreException && it.code == FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED }
}
