package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.NoteEntity
import com.example.data.model.Folder
import com.example.data.model.UserProfile
import com.example.utils.BackupBuildResult
import com.example.utils.BackupManager
import com.example.utils.BackupParseResult
import com.example.utils.CryptoConfig
import com.example.utils.CryptoManager
import com.example.utils.ImageUtils
import com.example.utils.NoteProtectionCoordinator
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Etapa1Item1ImageValidationTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun scanDir(): File = File(context.filesDir, "media/scan").apply { mkdirs() }

    private fun createBitmapBytes(format: Bitmap.CompressFormat, seed: Int = 10): ByteArray {
        val bmp = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        bmp.setPixel(0, 0, Color.rgb(seed, 90, 180))
        val out = ByteArrayOutputStream()
        assertTrue(bmp.compress(format, 85, out))
        bmp.recycle()
        return out.toByteArray()
    }

    @Suppress("DEPRECATION")
    private fun webpFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY
        else Bitmap.CompressFormat.WEBP

    private fun buildV1Entity(id: String, scanPath: String?, hasScan: Boolean = scanPath != null): NoteEntity {
        val plain = NoteEntity(
            id = id,
            folderId = "notas",
            title = "Nota $id",
            body = "Corpo $id",
            updatedAt = "2026-12-16T10:00:00Z",
            timeFormatted = "10:00",
            dateCategory = "Hoje",
            isLocked = true,
            lockSalt = "salt",
            lockHash = "hash",
            hasScan = hasScan,
            scanDataUrl = scanPath
        )
        val prep = NoteProtectionCoordinator.prepareMigrationFromLegacy(
            entity = plain,
            passwordChars = "SenhaNota!1".toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        CryptoManager.wipe(prep.dek)
        return NoteProtectionCoordinator.buildMigratedEntity(plain, prep.envelopeJson)
    }

    private fun decryptBackupNotes(encryptedJson: String, password: String): List<com.example.data.model.Note> {
        val file = File(context.cacheDir, "item1_${System.nanoTime()}.json").apply {
            writeText(encryptedJson, Charsets.UTF_8)
        }
        val res = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(file), password.toCharArray())
        assertTrue("Expected Success but was $res", res is BackupParseResult.Success)
        return (res as BackupParseResult.Success).data.notes
    }

    @Test
    fun `1_valid JPEG file is accepted and converted to jpeg dataUrl`() {
        val bytes = createBitmapBytes(Bitmap.CompressFormat.JPEG, 1)
        val file = File(scanDir(), "valid_1.jpg").apply { writeBytes(bytes) }
        val url = ImageUtils.pathOrDataUrlToDataUrl(context, file.absolutePath)
        assertNotNull(url)
        assertTrue(url!!.startsWith("data:image/jpeg;base64,"))
    }

    @Test
    fun `2_valid PNG file is accepted and converted to png dataUrl`() {
        val bytes = createBitmapBytes(Bitmap.CompressFormat.PNG, 2)
        val file = File(scanDir(), "valid_2.png").apply { writeBytes(bytes) }
        val url = ImageUtils.pathOrDataUrlToDataUrl(context, file.absolutePath)
        assertNotNull(url)
        assertTrue(url!!.startsWith("data:image/png;base64,"))
    }

    @Test
    fun `3_valid WebP file is accepted and converted to webp dataUrl`() {
        val raw = createBitmapBytes(webpFormat(), 3)
        println("ITEM1_WEBP_MAGIC=" + raw.take(16).joinToString(" ") { "%02x".format(it) })
        // Minimal valid 1x1 lossless WebP (RIFF + WEBP + VP8L) in case Robolectric ShadowBitmap compresses WebP as PNG
        val webpBytes = if (raw.size >= 12 &&
            raw[0] == 'R'.code.toByte() && raw[1] == 'I'.code.toByte() &&
            raw[8] == 'W'.code.toByte() && raw[9] == 'E'.code.toByte()
        ) {
            raw
        } else {
            Base64.getDecoder().decode("UklGRh4AAABXRUJQVlA4TBEAAAAvAAAAAAfQ//73v/+BiOh/AAA=")
        }
        val file = File(scanDir(), "valid_3.webp").apply { writeBytes(webpBytes) }
        val url = ImageUtils.pathOrDataUrlToDataUrl(context, file.absolutePath)
        println("ITEM1_WEBP_URL_PREFIX=${url?.take(30)}")
        assertNotNull(url)
        assertTrue(url!!.startsWith("data:image/webp;base64,"))
    }

    @Test
    fun `4_file with jpg extension but invalid content is rejected`() {
        val file = File(scanDir(), "fake.jpg").apply {
            writeText("NOT_A_REAL_JPEG_CONTENT_12345", Charsets.UTF_8)
        }
        assertNull(ImageUtils.pathOrDataUrlToDataUrl(context, file.absolutePath))
    }

    @Test
    fun `5_truncated JPEG file is rejected`() {
        val valid = createBitmapBytes(Bitmap.CompressFormat.JPEG, 5)
        val truncated = valid.copyOf(valid.size / 2)
        val file = File(scanDir(), "truncated.jpg").apply { writeBytes(truncated) }
        assertNull(ImageUtils.pathOrDataUrlToDataUrl(context, file.absolutePath))
    }

    @Test
    fun `6_empty file is rejected`() {
        val file = File(scanDir(), "empty.jpg").apply { writeBytes(ByteArray(0)) }
        assertNull(ImageUtils.pathOrDataUrlToDataUrl(context, file.absolutePath))
    }

    @Test
    fun `7_file above MAX_IMAGE_BYTES limit is rejected`() {
        val oversized = ByteArray(ImageUtils.MAX_IMAGE_BYTES + 64)
        // Coloca cabeçalho e rodapé JPEG sintéticos para provar que o limite de tamanho bloqueia antes
        oversized[0] = 0xFF.toByte()
        oversized[1] = 0xD8.toByte()
        oversized[2] = 0xFF.toByte()
        oversized[oversized.lastIndex - 1] = 0xFF.toByte()
        oversized[oversized.lastIndex] = 0xD9.toByte()
        val file = File(scanDir(), "oversized.jpg").apply { writeBytes(oversized) }
        assertNull(ImageUtils.pathOrDataUrlToDataUrl(context, file.absolutePath))
    }

    @Test
    fun `8_missing file is rejected`() {
        val missing = File(scanDir(), "does_not_exist_${System.nanoTime()}.jpg")
        assertFalse(missing.exists())
        assertNull(ImageUtils.pathOrDataUrlToDataUrl(context, missing.absolutePath))
    }

    @Test
    fun `9_valid JPEG outside filesDir media is rejected by confinement`() {
        val bytes = createBitmapBytes(Bitmap.CompressFormat.JPEG, 9)
        val outsideFile = File(context.cacheDir, "outside_media.jpg").apply { writeBytes(bytes) }
        assertTrue(outsideFile.exists())
        assertNull(ImageUtils.pathOrDataUrlToDataUrl(context, outsideFile.absolutePath))

        val traversalFile = File(scanDir(), "../../outside_traversal.jpg").apply { writeBytes(bytes) }
        assertNull(ImageUtils.pathOrDataUrlToDataUrl(context, traversalFile.absolutePath))
    }

    @Test
    fun `10_V1 note with invalid scan does not export invalid bytes and sets hasScan false`() {
        val invalidFile = File(scanDir(), "invalid_v1_scan.jpg").apply {
            writeBytes(byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05))
        }
        val entity = buildV1Entity("v1-invalid-scan", invalidFile.absolutePath, hasScan = true)
        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = listOf(entity),
            profile = UserProfile(),
            password = "BackupItem1!1".toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        val notes = decryptBackupNotes((built as BackupBuildResult.Success).json, "BackupItem1!1")
        assertEquals(1, notes.size)
        val exported = notes.first()
        assertFalse(exported.hasScan)
        assertNull(exported.scanDataUrl)
    }

    @Test
    fun `11_mixed backup preserves valid V1 and open scans while neutralizing invalid scan`() {
        val validV1File = File(scanDir(), "mixed_valid_v1.jpg").apply {
            writeBytes(createBitmapBytes(Bitmap.CompressFormat.JPEG, 11))
        }
        val validOpenFile = File(scanDir(), "mixed_valid_open.png").apply {
            writeBytes(createBitmapBytes(Bitmap.CompressFormat.PNG, 12))
        }
        val invalidFile = File(scanDir(), "mixed_invalid.jpg").apply {
            writeText("CORRUPT_DATA", Charsets.UTF_8)
        }

        val v1Valid = buildV1Entity("n-v1-ok", validV1File.absolutePath, hasScan = true)
        val v1Invalid = buildV1Entity("n-v1-bad", invalidFile.absolutePath, hasScan = true)
        val openValid = NoteEntity(
            id = "n-open-ok",
            folderId = "notas",
            title = "Aberta",
            body = "Corpo",
            updatedAt = "2026-12-16T10:00:00Z",
            timeFormatted = "10:00",
            dateCategory = "Hoje",
            hasScan = true,
            scanDataUrl = validOpenFile.absolutePath
        )

        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = listOf(v1Valid, v1Invalid, openValid),
            profile = UserProfile(),
            password = "BackupMixed!1".toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)

        assertTrue(validV1File.delete())
        assertTrue(validOpenFile.delete())
        assertTrue(invalidFile.delete())

        val notes = decryptBackupNotes((built as BackupBuildResult.Success).json, "BackupMixed!1")
        assertEquals(3, notes.size)
        val byId = notes.associateBy { it.id }

        assertTrue(byId.getValue("n-v1-ok").hasScan)
        assertNotNull(byId.getValue("n-v1-ok").scanDataUrl)
        assertNotNull(ImageUtils.decodeSampledBitmap(byId.getValue("n-v1-ok").scanDataUrl, 800))

        assertFalse(byId.getValue("n-v1-bad").hasScan)
        assertNull(byId.getValue("n-v1-bad").scanDataUrl)

        assertTrue(byId.getValue("n-open-ok").hasScan)
        assertNotNull(byId.getValue("n-open-ok").scanDataUrl)
        assertNotNull(ImageUtils.decodeSampledBitmap(byId.getValue("n-open-ok").scanDataUrl, 800))
    }
}
