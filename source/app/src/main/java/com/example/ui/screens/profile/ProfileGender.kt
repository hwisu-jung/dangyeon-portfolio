package com.example.ui.screens.profile

/** Keep the displayed labels separate from the values accepted by ProfileContract. */
internal enum class ProfileGender(val label: String, val storedValue: String) {
    MALE("남자", "남성"),
    FEMALE("여자", "여성");

    companion object {
        fun fromStoredOrLegacy(value: String?): ProfileGender? =
            entries.firstOrNull { value?.trim() == it.storedValue || value?.trim() == it.label }
    }
}
