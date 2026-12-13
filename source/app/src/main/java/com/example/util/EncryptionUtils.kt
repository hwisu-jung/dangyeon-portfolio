package com.example.util

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.security.SecureRandom

object EncryptionUtils {
    private const val PREFS_NAME = "secure_prefs"
    private const val KEY_DB_PASSPHRASE = "db_passphrase"

    fun getDatabasePassphrase(context: Context): ByteArray {
        val sharedPreferences = try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            e.printStackTrace()
            // Recover from corrupted prefs file or unsupported AES
            context.deleteDatabase("yaksok_dm_database") // delete corrupted database since key is lost
            context.getSharedPreferences(PREFS_NAME + "_fallback", Context.MODE_PRIVATE)
        }

        val existingKeyBase64 = sharedPreferences.getString(KEY_DB_PASSPHRASE, null)
        if (existingKeyBase64 != null) {
            return Base64.decode(existingKeyBase64, Base64.DEFAULT)
        }

        val newKey = ByteArray(32)
        SecureRandom().nextBytes(newKey)
        val newKeyBase64 = Base64.encodeToString(newKey, Base64.DEFAULT)

        sharedPreferences.edit()
            .putString(KEY_DB_PASSPHRASE, newKeyBase64)
            .apply()

        return newKey
    }
}
