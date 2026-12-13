package com.example.ui.screens.profile

import com.example.data.local.entity.UserProfile
import com.example.data.sync.ProfileContract
import org.junit.Assert.*
import org.junit.Test

class ProfileGenderTest {
    @Test fun everyDisplayedChoiceCanBeSavedUsingTheFirestoreContract() {
        for (choice in ProfileGender.entries) {
            val profile = UserProfile(uid = "fixture", age = "26", gender = choice.storedValue,
                diabetesType = "해당 없음", targetHbA1c = "6.5")
            val document = ProfileContract.toDocument(profile, "fixture")
            assertTrue(document["gender"] in listOf("남성", "여성"))
            assertEquals(choice, ProfileGender.fromStoredOrLegacy(document["gender"] as String))
            // UI-only labels must never be sent directly to the strict contract.
            assertThrows(IllegalArgumentException::class.java) {
                ProfileContract.toDocument(profile.copy(gender = choice.label), "fixture")
            }
        }
    }

    @Test fun legacyAndCurrentProfilesKeepTheirSelectionWithoutGuessingUnknownValues() {
        assertEquals(ProfileGender.MALE, ProfileGender.fromStoredOrLegacy("남자"))
        assertEquals(ProfileGender.MALE, ProfileGender.fromStoredOrLegacy("남성"))
        assertEquals(ProfileGender.FEMALE, ProfileGender.fromStoredOrLegacy("여자"))
        assertEquals(ProfileGender.FEMALE, ProfileGender.fromStoredOrLegacy(" 여성 "))
        for (unknown in listOf(null, "", "unknown")) assertNull(ProfileGender.fromStoredOrLegacy(unknown))
    }
}
