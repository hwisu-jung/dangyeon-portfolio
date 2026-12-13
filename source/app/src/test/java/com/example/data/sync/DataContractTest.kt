package com.example.data.sync

import com.example.data.local.entity.*
import org.junit.Assert.*
import org.junit.Test

class DataContractTest {
    private fun profile() = UserProfile(uid = "A", age = "25", gender = "남성", diabetesType = "해당 없음", targetHbA1c = "6.5")

    @Test fun profileOmitsPhotosAndRejectsForeignOwner() {
        for (uri in listOf("file:///private.jpg", "content://private", "https://legacy.example/photo", "data:private")) {
            assertNull(ProfileContract.toDocument(profile().copy(profileImageUri = uri), "A")["profileImageUri"])
        }
        assertThrows(IllegalArgumentException::class.java) { ProfileContract.toDocument(profile(), "B") }
        assertEquals(1, ProfileContract.toDocument(profile(), "A")["schemaVersion"])
    }

    @Test fun invalidProfileIsRejectedBeforeNetworkWrite() {
        for (p in listOf(profile().copy(age = "121"), profile().copy(age = "abc"), profile().copy(gender = ""),
            profile().copy(targetHbA1c = "NaN"), profile().copy(google_photo_url = "content://private"))) {
            assertThrows(IllegalArgumentException::class.java) { ProfileContract.toDocument(p, "A") }
        }
    }

    @Test fun wirePayloadExcludesLocalIdsAndPhotos() {
        val payload = CloudRecordContract.glucose(GlucoseRecord(id = 42, mealPhotoBase64 = "private-base64"))
        assertFalse(payload.fields.containsKey("id"))
        assertFalse(payload.fields.containsKey("mealPhotoBase64"))
        assertFalse(CloudRecordContract.lifestyle(LifestyleRecord(mealPhotoUri = "file:///private")).fields.containsKey("mealPhotoUri"))
        val id = CloudRecordContract.newRecordId()
        val first = CloudRecordContract.create("A", id, payload)
        assertEquals(id, first["recordId"])
        assertEquals(id, CloudRecordContract.create("A", id, payload)["recordId"])
        assertThrows(IllegalArgumentException::class.java) { CloudRecordContract.create("A", "42", payload) }
    }

    @Test fun logRequiresStableMedicationReference() {
        assertThrows(IllegalArgumentException::class.java) { CloudRecordContract.medicationLog(MedicationLog(medicationId = 42), "42") }
        val id = CloudRecordContract.newRecordId()
        assertEquals(id, CloudRecordContract.medicationLog(MedicationLog(), id).fields["medicationRecordId"])
    }

    @Test fun editsCarryExpectedRevisionAndDeletesErasePayload() {
        val patch = CloudRecordContract.update(CloudRecordContract.glucose(GlucoseRecord()), 2)
        assertEquals(3L, patch["revision"])
        assertFalse(patch.containsKey("createdAt"))
        val tombstone = CloudRecordContract.tombstone(3)
        assertEquals(true, tombstone["deleted"])
        assertEquals(emptyMap<String, Any?>(), tombstone["payload"])
        assertThrows(IllegalArgumentException::class.java) { CloudRecordContract.tombstone(Long.MAX_VALUE) }
    }
}
