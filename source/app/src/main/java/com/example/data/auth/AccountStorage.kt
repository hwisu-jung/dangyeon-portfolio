package com.example.data.auth

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import java.security.MessageDigest

/** Stable, filesystem-safe names. Legacy shared files are deliberately never adopted or deleted. */
object AccountStorage {
    fun key(uid: String?): String = uid?.let {
        "user_" + MessageDigest.getInstance("SHA-256").digest(it.toByteArray(Charsets.UTF_8))
            .joinToString("") { byte -> "%02x".format(byte) }
    } ?: "signed_out"

    fun databaseName(uid: String?) = "yaksok_account_${key(uid)}"
    fun profile(context: Context, uid: String?) =
        context.getSharedPreferences("profile_${key(uid)}", Context.MODE_PRIVATE)

    private val stores = mutableMapOf<String, androidx.datastore.core.DataStore<androidx.datastore.preferences.core.Preferences>>()
    @Synchronized
    fun settings(context: Context, uid: String?) = stores.getOrPut(
        context.filesDir.absolutePath + "/" + key(uid)
    ) {
        PreferenceDataStoreFactory.create {
            context.applicationContext.preferencesDataStoreFile("settings_${key(uid)}")
        }
    }

    fun hasLegacyRecords(context: Context): Boolean =
        context.getDatabasePath("yaksok_dm_database_v2").exists() ||
            context.getDatabasePath("yaksok_dm_database").exists()

    fun ownsSession(ownerUid: String?, currentUid: String?): Boolean =
        ownerUid != null && ownerUid == currentUid
}
