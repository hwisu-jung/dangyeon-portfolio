package com.example.data.auth

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LocalProfilePhotoTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private fun png() = ByteArrayOutputStream().also {
        Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it)
    }.toByteArray()

    @Test fun photoSurvivesRecreationButNeverCrossesAccountsOrUsesCloudUrl() {
        val uri = LocalProfilePhoto(context, "A").save(png().inputStream()) {}
        assertTrue(File(java.net.URI(uri.toString())).toPath().startsWith(context.noBackupFilesDir.toPath()))
        assertEquals(uri, LocalProfilePhoto(context, "A").current())
        AccountStorage.profile(context, "B").edit().putString("profileImageUri", uri.toString()).commit()
        assertNull(LocalProfilePhoto(context, "B").current())
        AccountStorage.profile(context, "B").edit().putString("profileImageUri", "https://old.example/photo").commit()
        assertNull(LocalProfilePhoto(context, "B").current())
    }

    @Test fun failedCopyAndInvalidImagePreservePreviousPhoto() {
        val store = LocalProfilePhoto(context, "A")
        val old = store.save(png().inputStream()) {}
        assertThrows(IOException::class.java) { store.save(object : InputStream() {
            override fun read(): Int = throw IOException("provider disconnected")
        }) {} }
        assertThrows(IllegalArgumentException::class.java) { store.save("not an image".byteInputStream()) {} }
        assertThrows(IllegalArgumentException::class.java) { store.save(ByteArray(5 * 1024 * 1024 + 1).inputStream()) {} }
        assertEquals(old, store.current())
        assertTrue(File(java.net.URI(old.toString())).isFile)
    }

    @Test fun sessionChangeDuringCopyDoesNotPublishPhoto() {
        val store = LocalProfilePhoto(context, "A")
        val old = store.save(png().inputStream()) {}
        var checks = 0
        assertThrows(IllegalStateException::class.java) {
            store.save(png().inputStream()) { check(++checks == 1) }
        }
        assertEquals(old, store.current())
    }

    @Test fun existingAccountLocalPhotoIsPreservedWithoutAdoptingArbitraryFiles() {
        val file = File(context.filesDir, "profile_${AccountStorage.key("A")}.jpg")
        file.writeBytes(png())
        val uri = Uri.fromFile(file)
        AccountStorage.profile(context, "A").edit().putString("profileImageUri", uri.toString()).commit()
        assertEquals(uri, LocalProfilePhoto(context, "A").current())
        AccountStorage.profile(context, "B").edit().putString("profileImageUri", uri.toString()).commit()
        assertNull(LocalProfilePhoto(context, "B").current())
    }
}
