package com.example.data.auth

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.InputStream
import java.util.UUID

/** Device-only photos. Never resolve paths supplied by Firestore or another account. */
class LocalProfilePhoto(private val context: Context, private val uid: String?) {
    private val directory = File(context.noBackupFilesDir, "profile_photos/${AccountStorage.key(uid)}")
    private val prefs = AccountStorage.profile(context, uid)

    fun current(): Uri? {
        val name = prefs.getString("localProfilePhoto", null)
        if (name != null && name.matches(Regex("[a-f0-9-]+\\.img"))) {
            val file = File(directory, name)
            if (file.isFile) return Uri.fromFile(file)
        }
        // Preserve the old account-specific local file, never adopt a remote/cloud path.
        val legacy = File(context.filesDir, "profile_${AccountStorage.key(uid)}.jpg")
        return if (legacy.isFile && prefs.getString("profileImageUri", null) == Uri.fromFile(legacy).toString())
            Uri.fromFile(legacy) else null
    }

    /** Caller owns/closes input. Publish only after a complete, valid copy and session check. */
    fun save(input: InputStream, ensureOwner: () -> Unit): Uri {
        ensureOwner()
        check(uid != null) { "로그인이 필요합니다." }
        check(directory.isDirectory || directory.mkdirs()) { "사진을 저장할 수 없습니다." }
        val file = File(directory, "${UUID.randomUUID()}.img")
        val previous = current()
        try {
            file.outputStream().use { output ->
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= 5 * 1024 * 1024) { "5MB 이하의 사진을 선택해주세요." }
                    output.write(buffer, 0, count)
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            require(bounds.outWidth > 0 && bounds.outHeight > 0) { "읽을 수 있는 사진을 선택해주세요." }
            ensureOwner()
            check(prefs.edit().putString("localProfilePhoto", file.name).remove("profileImageUri").commit()) {
                "사진을 저장하지 못했습니다. 다시 시도해주세요."
            }
        } catch (e: Exception) {
            file.delete()
            throw e
        }
        previous?.path?.let { old ->
            val previousFile = File(old)
            if (previousFile.parentFile == directory) previousFile.delete()
        }
        return Uri.fromFile(file)
    }
}
