package com.example.utils

import java.security.MessageDigest
import java.security.SecureRandom

object LockUtils {
    private const val ITERATIONS = 20_000
    private val secureRandom = SecureRandom()

    fun generateSalt(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return try {
            bytes.joinToString("") { "%02x".format(it) }
        } finally {
            CryptoManager.wipe(bytes)
        }
    }

    fun hashPassword(password: String, saltHex: String): String {
        val saltBytes = decodeHexStrictOrNull(saltHex) ?: hexToBytesLegacy(saltHex)
        val passBytes = password.toByteArray(Charsets.UTF_8)
        return try {
            val hashBytes = hashPasswordToBytes(passBytes, saltBytes)
            try {
                hashBytes.joinToString("") { "%02x".format(it) }
            } finally {
                CryptoManager.wipe(hashBytes)
            }
        } finally {
            CryptoManager.wipe(saltBytes, passBytes)
        }
    }

    fun verifyPassword(password: String, saltHex: String?, expectedHash: String?): Boolean {
        if (saltHex.isNullOrBlank() || expectedHash.isNullOrBlank()) return false
        val saltBytes = decodeHexStrictOrNull(saltHex) ?: return false
        val expectedBytes = decodeHexStrictOrNull(expectedHash) ?: run {
            CryptoManager.wipe(saltBytes)
            return false
        }
        val passBytes = password.toByteArray(Charsets.UTF_8)
        var actualBytes: ByteArray? = null
        return try {
            actualBytes = hashPasswordToBytes(passBytes, saltBytes)
            MessageDigest.isEqual(actualBytes, expectedBytes)
        } finally {
            CryptoManager.wipe(saltBytes, expectedBytes, passBytes, actualBytes)
        }
    }

    fun verifyPassword(password: CharArray, saltHex: String?, expectedHash: String?): Boolean {
        if (saltHex.isNullOrBlank() || expectedHash.isNullOrBlank()) return false
        val saltBytes = decodeHexStrictOrNull(saltHex) ?: return false
        val expectedBytes = decodeHexStrictOrNull(expectedHash) ?: run {
            CryptoManager.wipe(saltBytes)
            return false
        }
        val passBytes = runCatching { CryptoManager.encodeCharsToUtf8Strict(password) }.getOrNull() ?: run {
            CryptoManager.wipe(saltBytes, expectedBytes)
            return false
        }
        var actualBytes: ByteArray? = null
        return try {
            actualBytes = hashPasswordToBytes(passBytes, saltBytes)
            MessageDigest.isEqual(actualBytes, expectedBytes)
        } finally {
            CryptoManager.wipe(saltBytes, expectedBytes, passBytes, actualBytes)
        }
    }

    private fun hashPasswordToBytes(passBytes: ByteArray, saltBytes: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val hLen = digest.digestLength
        val data = ByteArray(hLen)
        digest.update(saltBytes)
        digest.update(passBytes)
        digest.digest(data, 0, hLen)

        repeat(ITERATIONS - 1) {
            digest.reset()
            digest.update(data, 0, hLen)
            digest.digest(data, 0, hLen)
        }
        return data
    }

    private fun decodeHexStrictOrNull(hex: String): ByteArray? {
        if (hex.isEmpty() || hex.length % 2 != 0) return null
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = hexDigit(hex[i * 2])
            val lo = hexDigit(hex[i * 2 + 1])
            if (hi < 0 || lo < 0) {
                CryptoManager.wipe(out)
                return null
            }
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun hexDigit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }

    private fun hexToBytesLegacy(hex: String): ByteArray {
        val clean = if (hex.length % 2 == 0) hex else "0$hex"
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
