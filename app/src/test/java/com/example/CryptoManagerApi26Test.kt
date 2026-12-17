package com.example

import android.os.Build
import com.example.utils.CryptoConfig
import com.example.utils.CryptoManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26])
class CryptoManagerApi26Test {

    @Test
    fun `crypto core operates correctly on minimum supported Android API 26`() {
        assertEquals(Build.VERSION_CODES.O, Build.VERSION.SDK_INT)
        CryptoManager.verifyPlatformCompatibility()

        val secret = "Nota compatível com Android 8.0 Oreo (API 26)"
        val password = "SenhaApi26#2026"
        val envelope = CryptoManager.encryptNoteWithPassword(
            noteId = "note-api26",
            plaintext = secret,
            password = password,
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        val decrypted = CryptoManager.decryptNoteWithPassword(
            noteId = "note-api26",
            envelope = envelope,
            password = password
        )
        assertEquals(secret, decrypted)
    }
}
