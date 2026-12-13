package com.example.data.local.entity

data class UserProfile(
    val uid: String = "",
    val google_name: String = "",
    val google_email: String = "",
    val google_photo_url: String? = null,
    val age: String = "",
    val gender: String = "",
    val diabetesType: String = "",
    val targetHbA1c: String = "",
    val profileImageUri: String? = null
)
