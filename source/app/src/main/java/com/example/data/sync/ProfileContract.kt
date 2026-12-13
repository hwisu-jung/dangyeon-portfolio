package com.example.data.sync

import com.example.data.local.entity.UserProfile
import com.google.firebase.firestore.FieldValue

/** Wire contract v1. Never serialize arbitrary Room entities or local image paths. */
object ProfileContract {
    fun validate(profile: UserProfile, ownerUid: String) {
        require(ownerUid.isNotBlank() && profile.uid == ownerUid) { "로그인 계정을 다시 확인해주세요." }
        require(profile.google_name.length <= 200 && profile.google_email.length <= 320) { "계정 정보가 너무 깁니다." }
        require(profile.age.matches(Regex("([1-9]|[1-9][0-9]|1[01][0-9]|120)"))) { "나이를 1~120 사이의 정수로 입력해주세요." }
        require(profile.gender in listOf("남성", "여성")) { "성별을 선택해주세요." }
        require(profile.diabetesType in listOf("제1형 당뇨", "제2형 당뇨", "임신성 당뇨", "당뇨 전단계", "해당 없음")) { "당뇨 유형을 선택해주세요." }
        require(profile.targetHbA1c.matches(Regex("([3-9](\\.[0-9])?|1[0-9](\\.[0-9])?|20(\\.0)?)"))) {
            "목표 당화혈색소는 3~20 사이, 소수점 한 자리까지 입력해주세요."
        }
        require(remoteImage(profile.google_photo_url)) { "Google 프로필 사진 주소가 올바르지 않습니다." }
    }

    fun toDocument(profile: UserProfile, ownerUid: String): Map<String, Any?> {
        validate(profile, ownerUid)
        return mapOf(
            "uid" to ownerUid, "google_name" to profile.google_name, "google_email" to profile.google_email,
            "google_photo_url" to profile.google_photo_url, "age" to profile.age, "gender" to profile.gender,
            "diabetesType" to profile.diabetesType, "targetHbA1c" to profile.targetHbA1c,
            // Custom photos belong to this device. Clear legacy cloud URLs on the next save.
            "profileImageUri" to null, "schemaVersion" to 1,
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    private fun remoteImage(value: String?) = value == null || value.isEmpty() ||
        (value.length <= 2048 && value.matches(Regex("https://.+")))
}
