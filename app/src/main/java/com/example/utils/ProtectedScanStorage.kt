package com.example.utils

import android.content.Context
import android.util.AtomicFile
import android.util.Base64
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.UUID

/**
 * Armazenamento cifrado em repouso para anexos de scanner de notas protegidas V1.
 *
 * Formato binário `AVS1`:
 * - 4 bytes: magic ASCII `"AVS1"`
 * - 1 byte: versão do container (`0x01`)
 * - 12 bytes: nonce AES-GCM
 * - 16 bytes: tag de autenticação AES-GCM
 * - 4 bytes (big-endian): tamanho do ciphertext
 * - N bytes: ciphertext AES-256-GCM com AAD vinculado ao `noteId`
 *
 * Compatibilidade retroativa: arquivos legados sem o cabeçalho `AVS1` são tratados
 * como imagens legadas (JPEG/PNG/WEBP) apenas na leitura/migração.
 * Arquivos com cabeçalho `AVS1` nunca fazem fallback para leitura em texto claro.
 */
object ProtectedScanStorage {
    private val MAGIC = byteArrayOf('A'.code.toByte(), 'V'.code.toByte(), 'S'.code.toByte(), '1'.code.toByte())
    private const val CONTAINER_VERSION: Byte = 0x01
    private const val HEADER_SIZE = 4 + 1 + CryptoConfig.GCM_NONCE_SIZE_BYTES + CryptoConfig.GCM_TAG_SIZE_BYTES + 4
    private const val MAX_CONTAINER_BYTES = ImageUtils.MAX_IMAGE_BYTES + HEADER_SIZE
    internal const val ENCRYPTED_SCAN_DATA_URL_PREFIX = "data:application/octet-stream;base64,"

    private fun scanAad(noteId: String): ByteArray =
        "ANOTEVOCE-SCAN-V1:$noteId".toByteArray(Charsets.UTF_8)

    internal fun isEncryptedScanBytes(bytes: ByteArray): Boolean {
        if (bytes.size < 5) return false
        return bytes[0] == MAGIC[0] &&
            bytes[1] == MAGIC[1] &&
            bytes[2] == MAGIC[2] &&
            bytes[3] == MAGIC[3] &&
            bytes[4] == CONTAINER_VERSION
    }

    internal fun isValidEncryptedScanContainer(bytes: ByteArray): Boolean {
        if (bytes.size <= HEADER_SIZE || bytes.size > MAX_CONTAINER_BYTES) return false
        if (!isEncryptedScanBytes(bytes)) return false
        val lenOffset = 4 + 1 + CryptoConfig.GCM_NONCE_SIZE_BYTES + CryptoConfig.GCM_TAG_SIZE_BYTES
        val cipherLen = ByteBuffer.wrap(bytes, lenOffset, 4).int
        return cipherLen > 0 && HEADER_SIZE + cipherLen == bytes.size
    }

    fun isEncryptedScanFile(context: Context, path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return try {
            val file = File(path)
            if (!ImageUtils.isInsideMediaDir(context, file) || !file.isFile) return false
            if (file.length() < 5L) return false
            val head = ByteArray(5)
            file.inputStream().use { input ->
                val read = input.read(head)
                read == 5 && isEncryptedScanBytes(head)
            }
        } catch (_: Exception) {
            false
        }
    }

    internal fun isValidInternalEncryptedScanFile(context: Context, path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return try {
            val file = File(path)
            if (!ImageUtils.isInsideMediaDir(context, file) || !file.isFile) return false
            val len = file.length()
            if (len <= HEADER_SIZE.toLong() || len > MAX_CONTAINER_BYTES.toLong()) return false
            isValidEncryptedScanContainer(file.readBytes())
        } catch (_: Exception) {
            false
        }
    }

    internal fun isValidInternalScanFile(context: Context, path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return if (isEncryptedScanFile(context, path)) {
            isValidInternalEncryptedScanFile(context, path)
        } else {
            ImageUtils.isValidInternalMediaImageFile(context, path)
        }
    }

    internal fun encryptScanBytes(
        noteId: String,
        dek: ByteArray,
        plainImageBytes: ByteArray
    ): ByteArray {
        require(noteId.isNotBlank()) { "noteId must not be blank" }
        require(plainImageBytes.isNotEmpty() && plainImageBytes.size <= ImageUtils.MAX_IMAGE_BYTES) {
            "Invalid scan size"
        }
        val encrypted = CryptoManager.encryptAesGcm(dek, plainImageBytes, scanAad(noteId))
        val nonce = Base64.decode(encrypted.nonceBase64, Base64.NO_WRAP)
        val tag = Base64.decode(encrypted.authTagBase64, Base64.NO_WRAP)
        val ciphertext = Base64.decode(encrypted.ciphertextBase64, Base64.NO_WRAP)
        return try {
            val buffer = ByteBuffer.allocate(HEADER_SIZE + ciphertext.size)
            buffer.put(MAGIC)
            buffer.put(CONTAINER_VERSION)
            buffer.put(nonce)
            buffer.put(tag)
            buffer.putInt(ciphertext.size)
            buffer.put(ciphertext)
            buffer.array()
        } finally {
            CryptoManager.wipe(nonce, tag, ciphertext)
        }
    }

    internal fun decryptScanBytes(
        noteId: String,
        dek: ByteArray,
        containerBytes: ByteArray
    ): ByteArray {
        if (!isValidEncryptedScanContainer(containerBytes)) {
            throw CryptoException.InvalidCryptoInputException("Container de scanner inválido.")
        }
        val nonceStart = 5
        val tagStart = nonceStart + CryptoConfig.GCM_NONCE_SIZE_BYTES
        val lenStart = tagStart + CryptoConfig.GCM_TAG_SIZE_BYTES
        val cipherStart = lenStart + 4
        val cipherLen = ByteBuffer.wrap(containerBytes, lenStart, 4).int

        val nonce = containerBytes.copyOfRange(nonceStart, nonceStart + CryptoConfig.GCM_NONCE_SIZE_BYTES)
        val tag = containerBytes.copyOfRange(tagStart, tagStart + CryptoConfig.GCM_TAG_SIZE_BYTES)
        val ciphertext = containerBytes.copyOfRange(cipherStart, cipherStart + cipherLen)
        return try {
            val payload = AesGcmCiphertext(
                algorithm = CryptoConfig.CIPHER_ALGORITHM_AES_GCM,
                nonceBase64 = Base64.encodeToString(nonce, Base64.NO_WRAP),
                ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP),
                authTagBase64 = Base64.encodeToString(tag, Base64.NO_WRAP)
            )
            CryptoManager.decryptAesGcm(dek, payload, scanAad(noteId))
        } finally {
            CryptoManager.wipe(nonce, tag, ciphertext)
        }
    }

    internal fun readPlainImageBytesFromSource(context: Context, pathOrDataUrl: String?): ByteArray? {
        if (pathOrDataUrl.isNullOrBlank()) return null
        return try {
            if (pathOrDataUrl.startsWith("data:image/", ignoreCase = true)) {
                val comma = pathOrDataUrl.indexOf(',')
                if (comma < 0) return null
                val bytes = Base64.decode(pathOrDataUrl.substring(comma + 1), Base64.DEFAULT)
                bytes.takeIf { ImageUtils.validateImageBytes(it) != null }
            } else {
                val file = File(pathOrDataUrl)
                if (!ImageUtils.isInsideMediaDir(context, file) || !file.isFile) return null
                val len = file.length()
                if (len <= 0L || len > ImageUtils.MAX_IMAGE_BYTES.toLong()) return null
                val bytes = file.readBytes()
                if (isEncryptedScanBytes(bytes)) return null
                bytes.takeIf { ImageUtils.validateImageBytes(it) != null }
            }
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    internal fun encryptAndWriteScanFile(
        context: Context,
        noteId: String,
        dek: ByteArray,
        plainImageBytes: ByteArray
    ): File? {
        return try {
            if (ImageUtils.validateImageBytes(plainImageBytes) == null) return null
            val container = encryptScanBytes(noteId, dek, plainImageBytes)
            writeContainerAtomically(File(context.filesDir, "media/scan"), container)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    internal fun writeStagedEncryptedScanFromDataUrl(
        context: Context,
        dataUrl: String?,
        operationId: String
    ): String? {
        if (dataUrl.isNullOrBlank() || operationId.isBlank()) return null
        if (!dataUrl.startsWith(ENCRYPTED_SCAN_DATA_URL_PREFIX, ignoreCase = true)) return null
        val encoded = dataUrl.substring(ENCRYPTED_SCAN_DATA_URL_PREFIX.length)
        if (encoded.length > MAX_CONTAINER_BYTES / 3 * 4 + 16) return null
        return try {
            val bytes = Base64.decode(encoded, Base64.DEFAULT)
            if (!isValidEncryptedScanContainer(bytes)) return null
            val dir = File(File(ImageUtils.restoreStagingRoot(context), operationId), "scan").apply { mkdirs() }
            writeContainerAtomically(dir, bytes)?.absolutePath
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    internal fun readEncryptedScanAsDataUrl(context: Context, path: String?): String? {
        if (!isEncryptedScanFile(context, path)) return null
        return try {
            val file = File(path!!)
            val len = file.length()
            if (len <= HEADER_SIZE.toLong() || len > MAX_CONTAINER_BYTES.toLong()) return null
            val bytes = file.readBytes()
            if (!isValidEncryptedScanContainer(bytes)) return null
            ENCRYPTED_SCAN_DATA_URL_PREFIX + Base64.encodeToString(bytes, Base64.NO_WRAP)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    internal fun promoteStagedEncryptedScanFile(
        context: Context,
        stagedPath: String?
    ): String? {
        if (stagedPath.isNullOrBlank()) return null
        return try {
            val src = File(stagedPath)
            if (!ImageUtils.isInsideRestoreStaging(context, src) || !src.isFile) return null
            val len = src.length()
            if (len <= HEADER_SIZE.toLong() || len > MAX_CONTAINER_BYTES.toLong()) return null
            val bytes = src.readBytes()
            if (!isValidEncryptedScanContainer(bytes)) return null
            writeContainerAtomically(File(context.filesDir, "media/scan"), bytes)?.absolutePath
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Decifra um scanner `.enc` em memória para data URL (`data:image/...;base64,...`)
     * sem gravar bytes de imagem em texto claro no disco.
     */
    internal fun decryptScanFileToDataUrl(
        context: Context,
        noteId: String,
        dek: ByteArray,
        path: String?
    ): String? {
        if (path.isNullOrBlank()) return null
        return try {
            val file = File(path)
            if (!ImageUtils.isInsideMediaDir(context, file) || !file.isFile) return null
            val len = file.length()
            if (len <= HEADER_SIZE.toLong() || len > MAX_CONTAINER_BYTES.toLong()) return null
            val container = file.readBytes()
            if (!isEncryptedScanBytes(container)) {
                return ImageUtils.pathOrDataUrlToDataUrl(context, path)
            }
            val plain = decryptScanBytes(noteId, dek, container)
            try {
                val format = ImageUtils.validateImageBytes(plain) ?: return null
                "data:${format.mimeType};base64,${Base64.encodeToString(plain, Base64.NO_WRAP)}"
            } finally {
                CryptoManager.wipe(plain)
            }
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Materializa um arquivo de imagem comum a partir de um `.enc`, usado somente
     * quando o usuário remove permanentemente a senha da nota.
     */
    internal fun materializePlainScanFile(
        context: Context,
        noteId: String,
        dek: ByteArray,
        encryptedPath: String
    ): File? {
        return try {
            val file = File(encryptedPath)
            if (!ImageUtils.isInsideMediaDir(context, file) || !file.isFile) return null
            val container = file.readBytes()
            if (!isEncryptedScanBytes(container)) return null
            val plain = decryptScanBytes(noteId, dek, container)
            try {
                val format = ImageUtils.validateImageBytes(plain) ?: return null
                val dir = File(context.filesDir, "media/scan").apply { mkdirs() }
                val uniqueSuffix = UUID.randomUUID().toString().replace("-", "").take(12)
                val outFile = File(dir, "scan_${System.currentTimeMillis()}_${uniqueSuffix}.${format.extension}")
                writeBytesAtomically(outFile, plain)?.let { outFile }
            } finally {
                CryptoManager.wipe(plain)
            }
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun writeContainerAtomically(dir: File, bytes: ByteArray): File? {
        dir.mkdirs()
        val uniqueSuffix = UUID.randomUUID().toString().replace("-", "").take(12)
        val outFile = File(dir, "scan_enc_${System.currentTimeMillis()}_${uniqueSuffix}.enc")
        return writeBytesAtomically(outFile, bytes)
    }

    private fun writeBytesAtomically(target: File, bytes: ByteArray): File? {
        val atomicFile = AtomicFile(target)
        var fos: FileOutputStream? = null
        return try {
            fos = atomicFile.startWrite()
            fos.write(bytes)
            fos.flush()
            runCatching { fos.fd.sync() }
            atomicFile.finishWrite(fos)
            fos = null
            if (target.isFile && target.length() == bytes.size.toLong()) target else null
        } catch (_: Exception) {
            if (fos != null) {
                runCatching { atomicFile.failWrite(fos) }
            }
            null
        }
    }
}
