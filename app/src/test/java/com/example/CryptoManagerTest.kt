package com.example

import com.example.utils.AadContext
import com.example.utils.AesGcmCiphertext
import com.example.utils.CryptoConfig
import com.example.utils.CryptoException
import com.example.utils.CryptoManager
import com.example.utils.CryptoPurpose
import com.example.utils.EncryptedNoteEnvelope
import com.example.utils.KdfParams
import com.example.utils.ProtectedDekEnvelope
import com.google.gson.Gson
import com.google.gson.JsonParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class CryptoManagerTest {

    // =========================================================================
    // 1. TESTES DE KDF (PBKDF2-HMAC-SHA256-UTF8)
    // =========================================================================

    @Test
    fun `kdf generates different keys for same password with two different salts`() {
        val params1 = CryptoManager.createKdfParams(iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS)
        val params2 = CryptoManager.createKdfParams(iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS)

        assertNotEquals(params1.saltBase64, params2.saltBase64)

        val kek1 = CryptoManager.deriveKek("MinhaSenhaForte#2026", params1)
        val kek2 = CryptoManager.deriveKek("MinhaSenhaForte#2026", params2)
        try {
            assertEquals(CryptoConfig.AES_KEY_SIZE_BYTES, kek1.size)
            assertEquals(CryptoConfig.AES_KEY_SIZE_BYTES, kek2.size)
            assertFalse(kek1.contentEquals(kek2))
        } finally {
            CryptoManager.wipe(kek1, kek2)
        }
    }

    @Test
    fun `kdf generates identical key for same password and same parameters`() {
        val params = CryptoManager.createKdfParams(iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS)
        val kek1 = CryptoManager.deriveKek("SenhaDeterministica!99", params)
        val kek2 = CryptoManager.deriveKek("SenhaDeterministica!99".toCharArray(), params)
        try {
            assertArrayEquals(kek1, kek2)
        } finally {
            CryptoManager.wipe(kek1, kek2)
        }
    }

    @Test
    fun `kdf rejects invalid parameters, weak iterations, short salt, and empty password`() {
        val validSalt = CryptoManager.generateSaltBase64()

        // Algoritmo inválido
        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            CryptoManager.validateKdfParams(
                KdfParams(
                    kdfAlgorithm = "PBKDF2WithHmacSHA1",
                    iterations = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
                    keyLengthBits = 256,
                    saltBase64 = validSalt
                )
            )
        }

        // Iterações abaixo do mínimo
        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            CryptoManager.createKdfParams(iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS - 1)
        }

        // Iterações acima do máximo
        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            CryptoManager.createKdfParams(iterations = CryptoConfig.MAX_PBKDF2_ITERATIONS + 1)
        }

        // Tamanho de chave != 256 bits
        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            CryptoManager.validateKdfParams(
                KdfParams(
                    kdfAlgorithm = CryptoConfig.KDF_ID_PBKDF2_HMAC_SHA256_UTF8,
                    iterations = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
                    keyLengthBits = 128,
                    saltBase64 = validSalt
                )
            )
        }

        // Salt menor que 16 bytes
        val shortSaltB64 = Base64.getEncoder().encodeToString(ByteArray(15) { 0x11 })
        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            CryptoManager.validateKdfParams(
                KdfParams(
                    iterations = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
                    saltBase64 = shortSaltB64
                )
            )
        }

        // Senha vazia
        val params = CryptoManager.createKdfParams(iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS)
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            CryptoManager.deriveKek("", params)
        }
    }

    @Test
    fun `kdf performance benchmark measures derivation times safely`() {
        val paramsMin = CryptoManager.createKdfParams(iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS)
        val paramsDefault = CryptoManager.createKdfParams(iterations = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS)

        val t0 = System.nanoTime()
        val kekMin = CryptoManager.deriveKek("SenhaTesteBenchmark!2026", paramsMin)
        val elapsedMinMs = (System.nanoTime() - t0) / 1_000_000.0

        val t1 = System.nanoTime()
        val kekDefault = CryptoManager.deriveKek("SenhaTesteBenchmark!2026", paramsDefault)
        val elapsedDefaultMs = (System.nanoTime() - t1) / 1_000_000.0

        try {
            assertEquals(32, kekMin.size)
            assertEquals(32, kekDefault.size)
            assertTrue(elapsedMinMs >= 0.0)
            assertTrue(elapsedDefaultMs >= 0.0)
            println(
                "PBKDF2WithHmacSHA256 benchmark: " +
                    "${CryptoConfig.MIN_PBKDF2_ITERATIONS} it=${"%.2f".format(elapsedMinMs)} ms | " +
                    "${CryptoConfig.DEFAULT_PBKDF2_ITERATIONS} it=${"%.2f".format(elapsedDefaultMs)} ms"
            )
        } finally {
            CryptoManager.wipe(kekMin, kekDefault)
        }
    }

    // =========================================================================
    // 2. TESTES AES-256-GCM
    // =========================================================================

    @Test
    fun `aes gcm encrypts and decrypts plain text and json payload`() {
        val dek = CryptoManager.generateDek()
        try {
            val text = "Anotação confidencial com acentuação: ação, coração, café 🔐"
            val encText = CryptoManager.encryptTextWithDek("note-1", dek, text)
            val decText = CryptoManager.decryptTextWithDek("note-1", dek, encText)
            assertEquals(text, decText)

            val jsonPayload = """{"title":"Banco","body":"Agência 0001","checklist":[{"id":"c1","text":"Token","checked":true}]}"""
            val encJson = CryptoManager.encryptTextWithDek("note-json", dek, jsonPayload)
            val decJson = CryptoManager.decryptTextWithDek("note-json", dek, encJson)
            assertEquals(jsonPayload, decJson)
        } finally {
            CryptoManager.wipe(dek)
        }
    }

    @Test
    fun `aes gcm handles empty, small, and large payloads cleanly`() {
        val dek = CryptoManager.generateDek()
        try {
            val emptyEnc = CryptoManager.encryptTextWithDek("note-empty", dek, "")
            assertEquals("", emptyEnc.ciphertextBase64)
            assertEquals("", CryptoManager.decryptTextWithDek("note-empty", dek, emptyEnc))
            assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                CryptoManager.decryptTextWithDek(
                    "note-empty",
                    dek,
                    emptyEnc.copy(authTagBase64 = flipFirstBitBase64(emptyEnc.authTagBase64))
                )
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.decryptTextWithDek(
                    "note-empty",
                    dek,
                    emptyEnc.copy(ciphertextBase64 = "   ")
                )
            }

            val smallEnc = CryptoManager.encryptTextWithDek("note-small", dek, "Oi")
            assertEquals("Oi", CryptoManager.decryptTextWithDek("note-small", dek, smallEnc))

            val largeText = "Linha confidencial de nota longa 0123456789.\n".repeat(12_000) // ~528 KB
            val largeEnc = CryptoManager.encryptTextWithDek("note-large", dek, largeText)
            val largeDec = CryptoManager.decryptTextWithDek("note-large", dek, largeEnc)
            assertEquals(largeText, largeDec)
        } finally {
            CryptoManager.wipe(dek)
        }
    }

    @Test
    fun `aes gcm generates unique nonces across consecutive encryptions`() {
        val dek = CryptoManager.generateDek()
        try {
            val nonces = (1..25).map {
                CryptoManager.encryptTextWithDek("note-nonce", dek, "Mesmo conteúdo").nonceBase64
            }.toSet()
            assertEquals(25, nonces.size)
        } finally {
            CryptoManager.wipe(dek)
        }
    }

    @Test
    fun `aes gcm rejects tampered ciphertext, nonce, tag, and aad without returning partial data`() {
        val dek = CryptoManager.generateDek()
        try {
            val secret = "Segredo completo que não pode vazar parcialmente"
            val enc = CryptoManager.encryptTextWithDek("note-auth", dek, secret)

            // 1. Alterar 1 byte do texto cifrado
            val tamperedCiphertext = enc.copy(ciphertextBase64 = flipFirstBitBase64(enc.ciphertextBase64))
            var returnedOnCipherTamper: String? = null
            assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                returnedOnCipherTamper = CryptoManager.decryptTextWithDek("note-auth", dek, tamperedCiphertext)
            }
            assertEquals(null, returnedOnCipherTamper)

            // 2. Alterar 1 byte do nonce
            val tamperedNonce = enc.copy(nonceBase64 = flipFirstBitBase64(enc.nonceBase64))
            assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                CryptoManager.decryptTextWithDek("note-auth", dek, tamperedNonce)
            }

            // 3. Alterar 1 byte da tag de autenticação
            val tamperedTag = enc.copy(authTagBase64 = flipFirstBitBase64(enc.authTagBase64))
            assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                CryptoManager.decryptTextWithDek("note-auth", dek, tamperedTag)
            }

            // 4. Alterar AAD (noteId diferente)
            assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                CryptoManager.decryptTextWithDek("note-outro-id", dek, enc)
            }
        } finally {
            CryptoManager.wipe(dek)
        }
    }

    // =========================================================================
    // 3. TESTES DE DEK E ENVELOPE DE CHAVES
    // =========================================================================

    @Test
    fun `dek wrap and unwrap recovers exact key and rejects wrong password or tampered envelope`() {
        val dek = CryptoManager.generateDek()
        val originalCopy = dek.copyOf()
        try {
            assertEquals(CryptoConfig.AES_KEY_SIZE_BYTES, dek.size)
            assertFalse(dek.all { it == 0.toByte() })

            val envelope = CryptoManager.wrapDekWithPassword(
                noteId = "note-dek-1",
                dek = dek,
                password = "SenhaSuperSegura#123",
                iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
            )

            // Recupera DEK idêntica com senha correta
            val recovered = CryptoManager.unwrapDekWithPassword("note-dek-1", envelope, "SenhaSuperSegura#123")
            try {
                assertArrayEquals(originalCopy, recovered)
            } finally {
                CryptoManager.wipe(recovered)
            }

            // Falha com senha incorreta sem diferenciar mensagem de adulteração
            val wrongPassErr = assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                CryptoManager.unwrapDekWithPassword("note-dek-1", envelope, "SenhaErrada#123")
            }

            // Falha após adulteração do envelope (wrappedDek, dekNonce, dekTag, salt, iterations)
            val tamperedWrappedErr = assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                CryptoManager.unwrapDekWithPassword(
                    "note-dek-1",
                    envelope.copy(wrappedDekBase64 = flipFirstBitBase64(envelope.wrappedDekBase64)),
                    "SenhaSuperSegura#123"
                )
            }
            assertEquals(wrongPassErr.message, tamperedWrappedErr.message)

            assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                CryptoManager.unwrapDekWithPassword(
                    "note-dek-1",
                    envelope.copy(dekNonceBase64 = flipFirstBitBase64(envelope.dekNonceBase64)),
                    "SenhaSuperSegura#123"
                )
            }
            assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                CryptoManager.unwrapDekWithPassword(
                    "note-dek-1",
                    envelope.copy(dekAuthTagBase64 = flipFirstBitBase64(envelope.dekAuthTagBase64)),
                    "SenhaSuperSegura#123"
                )
            }
            assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                CryptoManager.unwrapDekWithPassword(
                    "note-dek-1",
                    envelope.copy(kdfParams = envelope.kdfParams.copy(iterations = envelope.kdfParams.iterations + 1)),
                    "SenhaSuperSegura#123"
                )
            }
        } finally {
            CryptoManager.wipe(dek, originalCopy)
        }
    }

    @Test
    fun `password rotation rewraps dek without re-encrypting note ciphertext`() {
        val envelope = CryptoManager.encryptNoteWithPassword(
            noteId = "note-rotate",
            plaintext = "Conteúdo longo protegido",
            password = "SenhaAntiga#1",
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )

        val rewrapped = CryptoManager.rewrapEnvelopePassword(
            noteId = "note-rotate",
            envelope = envelope,
            currentPassword = "SenhaAntiga#1",
            newPassword = "SenhaNova#2",
            newIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )

        // O conteúdo cifrado permanece intacto (sem re-cifragem do payload)
        assertEquals(envelope.ciphertextBase64, rewrapped.ciphertextBase64)
        assertEquals(envelope.nonceBase64, rewrapped.nonceBase64)
        assertEquals(envelope.authTagBase64, rewrapped.authTagBase64)

        // Nova senha abre, senha antiga falha
        assertEquals(
            "Conteúdo longo protegido",
            CryptoManager.decryptNoteWithPassword("note-rotate", rewrapped, "SenhaNova#2")
        )
        assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
            CryptoManager.decryptNoteWithPassword("note-rotate", rewrapped, "SenhaAntiga#1")
        }
    }

    // =========================================================================
    // 4. TESTES DE ISOLAMENTO, AAD DETERMINÍSTICO, VERSIONAMENTO E SERIALIZAÇÃO
    // =========================================================================

    @Test
    fun `aad framing is deterministic, unambiguous, and isolates noteId and purpose`() {
        val aadContent = CryptoManager.buildAad(AadContext(noteId = "note-a", purpose = CryptoPurpose.NOTE_CONTENT))
        val aadContentRepeat = CryptoManager.buildAad(AadContext(noteId = "note-a", purpose = CryptoPurpose.NOTE_CONTENT))
        val aadOtherNote = CryptoManager.buildAad(AadContext(noteId = "note-b", purpose = CryptoPurpose.NOTE_CONTENT))
        val aadWrap = CryptoManager.buildAad(AadContext(noteId = "note-a", purpose = CryptoPurpose.DEK_WRAP))
        val aadDelimiterInjection = CryptoManager.buildAad(
            AadContext(noteId = "note-a|note_content", purpose = CryptoPurpose.NOTE_CONTENT)
        )

        assertArrayEquals(aadContent, aadContentRepeat)
        assertFalse(aadContent.contentEquals(aadOtherNote))
        assertFalse(aadContent.contentEquals(aadWrap))
        assertFalse(aadContent.contentEquals(aadDelimiterInjection))

        // Transferir envelope para outro noteId deve falhar
        val env = CryptoManager.encryptNoteWithPassword(
            noteId = "note-origem",
            plaintext = "Dados da nota original",
            password = "SenhaNota#1",
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
            CryptoManager.decryptNoteWithPassword("note-destino", env, "SenhaNota#1")
        }

        // Uso de AAD de finalidade errada na decifragem AES-GCM deve falhar
        val dek = CryptoManager.generateDek()
        try {
            val cipher = CryptoManager.encryptAesGcm(dek, "texto".toByteArray(), aadContent)
            assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                CryptoManager.decryptAesGcm(dek, cipher, aadWrap)
            }
        } finally {
            CryptoManager.wipe(dek)
        }
    }

    @Test
    fun `unsupported format version and invalid key or nonce sizes are rejected safely`() {
        val env = CryptoManager.encryptNoteWithPassword(
            noteId = "note-ver",
            plaintext = "Versão 1",
            password = "SenhaVersao#1",
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )

        assertThrowsCrypto<CryptoException.UnsupportedCryptoVersionException> {
            CryptoManager.decryptNoteWithPassword("note-ver", env.copy(cryptoVersion = 99), "SenhaVersao#1")
        }
        assertThrowsCrypto<CryptoException.UnsupportedCryptoVersionException> {
            CryptoManager.decryptNoteWithPassword("note-ver", env.copy(payloadSchemaVersion = 2), "SenhaVersao#1")
        }

        // Chave AES de tamanho inválido
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            CryptoManager.encryptAesGcm(ByteArray(16), "oi".toByteArray(), "aad".toByteArray())
        }

        // Nonce de tamanho inválido
        val validDek = CryptoManager.generateDek()
        try {
            val badNoncePayload = AesGcmCiphertext(
                nonceBase64 = Base64.getEncoder().encodeToString(ByteArray(8)),
                ciphertextBase64 = Base64.getEncoder().encodeToString(ByteArray(4)),
                authTagBase64 = Base64.getEncoder().encodeToString(ByteArray(16))
            )
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.decryptAesGcm(validDek, badNoncePayload, byteArrayOf())
            }
        } finally {
            CryptoManager.wipe(validDek)
        }
    }

    @Test
    fun `encrypted envelope serializes and deserializes cleanly with gson and errors hide secrets`() {
        val secretText = "ConteudoSuperSecretoXYZ"
        val secretPass = "SenhaUltraSecreta987"
        val envelope = CryptoManager.encryptNoteWithPassword(
            noteId = "note-gson",
            plaintext = secretText,
            password = secretPass,
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )

        val gson = Gson()
        val json = gson.toJson(envelope)
        assertFalse(json.contains(secretText))
        assertFalse(json.contains(secretPass))

        val restored = gson.fromJson(json, EncryptedNoteEnvelope::class.java)
        assertEquals(envelope, restored)
        assertEquals(secretText, CryptoManager.decryptNoteWithPassword("note-gson", restored, secretPass))

        // Mensagem de erro não pode vazar senha nem conteúdo
        val ex = assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
            CryptoManager.decryptNoteWithPassword("note-gson", restored, "TentativaErrada999")
        }
        assertFalse(ex.message.orEmpty().contains("TentativaErrada999"))
        assertFalse(ex.message.orEmpty().contains(secretPass))
        assertFalse(ex.message.orEmpty().contains(secretText))
    }

    @Test
    fun `wipe zeroes sensitive byte and char arrays`() {
        val dek = CryptoManager.generateDek()
        val chars = "SegredoEmChars".toCharArray()
        CryptoManager.wipe(dek)
        CryptoManager.wipeChars(chars)
        assertTrue(dek.all { it == 0.toByte() })
        assertTrue(chars.all { it == '\u0000' })
    }

    // =========================================================================
    // 5. TESTES DA ETAPA 2A.1 — VALIDAÇÃO ESTRITA, UNICODE, ISOLAMENTO E VAZIO
    // =========================================================================

    @Test
    fun `strict json parsing and gson deserialization reject missing, null, empty, malformed, and invalid fields`() {
        val envelope = CryptoManager.encryptNoteWithPassword(
            noteId = "note-json-strict",
            plaintext = "Conteúdo JSON estrito",
            password = "SenhaJson#2026",
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        val json = CryptoManager.toJson(envelope)
        val parsed = CryptoManager.parseEncryptedNoteEnvelopeJson(json)
        assertEquals(envelope, parsed)
        assertEquals(
            "Conteúdo JSON estrito",
            CryptoManager.decryptNoteWithPassword("note-json-strict", parsed, "SenhaJson#2026")
        )

        // Round-trip também dos modelos auxiliares
        val dekEnv = envelope.toProtectedDekEnvelope()
        assertEquals(dekEnv, CryptoManager.parseProtectedDekEnvelopeJson(CryptoManager.toJson(dekEnv)))
        val contentCipher = envelope.toContentCiphertext()
        assertEquals(contentCipher, CryptoManager.parseAesGcmCiphertextJson(CryptoManager.toJson(contentCipher)))
        assertEquals(dekEnv.kdfParams, CryptoManager.parseKdfParamsJson(CryptoManager.toJson(dekEnv.kdfParams)))

        // 1. JSON estruturalmente inválido
        for (badJson in listOf("", "   ", "{invalido", "[]", "null", "\"texto\"", "$json extra")) {
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.parseEncryptedNoteEnvelopeJson(badJson)
            }
        }

        // 2. Campo obrigatório ausente e campo explicitamente null (em todos os campos)
        val requiredFields = listOf(
            "cryptoVersion", "payloadSchemaVersion", "algorithm", "kdfId", "iterations",
            "saltBase64", "nonceBase64", "ciphertextBase64", "authTagBase64",
            "wrappedDekBase64", "dekNonceBase64", "dekAuthTagBase64"
        )
        for (field in requiredFields) {
            val missingObj = JsonParser.parseString(json).asJsonObject.apply { remove(field) }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.parseEncryptedNoteEnvelopeJson(missingObj.toString())
            }

            val nullObj = JsonParser.parseString(json).asJsonObject.apply { add(field, null) }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.parseEncryptedNoteEnvelopeJson(nullObj.toString())
            }
        }

        // 3. Mesmo via Gson().fromJson direto (que injeta null em propriedades Kotlin),
        // validateEncryptedNoteEnvelope / decryptNoteWithPassword não lançam NullPointerException.
        val gsonCorruptedEmpty = Gson().fromJson("{}", EncryptedNoteEnvelope::class.java)
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            CryptoManager.validateEncryptedNoteEnvelope(gsonCorruptedEmpty)
        }
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            CryptoManager.decryptNoteWithPassword("note-json-strict", gsonCorruptedEmpty, "SenhaJson#2026")
        }
        val gsonCorruptedKdf = Gson().fromJson(
            """{"kdfAlgorithm":"${CryptoConfig.KDF_ID_PBKDF2_HMAC_SHA256_UTF8}","iterations":210000,"keyLengthBits":256}""",
            KdfParams::class.java
        )
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            CryptoManager.validateKdfParams(gsonCorruptedKdf)
        }
        val gsonCorruptedDek = Gson().fromJson("""{"cryptoVersion":1,"payloadSchemaVersion":1,"cipherAlgorithm":"AES/GCM/NoPadding"}""", ProtectedDekEnvelope::class.java)
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            CryptoManager.validateProtectedDekEnvelope(gsonCorruptedDek)
        }

        // 4. Campo Base64 vazio quando não permitido e Base64 malformado
        for (nonEmptyB64Field in listOf("saltBase64", "nonceBase64", "authTagBase64", "wrappedDekBase64", "dekNonceBase64", "dekAuthTagBase64")) {
            val emptyB64Obj = JsonParser.parseString(json).asJsonObject.apply { addProperty(nonEmptyB64Field, "") }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.parseEncryptedNoteEnvelopeJson(emptyB64Obj.toString())
            }
            val badB64Obj = JsonParser.parseString(json).asJsonObject.apply { addProperty(nonEmptyB64Field, "@@@invalido@@@") }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.parseEncryptedNoteEnvelopeJson(badB64Obj.toString())
            }
        }

        // 5. Parâmetros KDF inválidos e versões não suportadas
        val weakIterObj = JsonParser.parseString(json).asJsonObject.apply { addProperty("iterations", 1_000) }
        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            CryptoManager.parseEncryptedNoteEnvelopeJson(weakIterObj.toString())
        }
        val floatIterObj = JsonParser.parseString(json).asJsonObject.apply { addProperty("iterations", 210000.5) }
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            CryptoManager.parseEncryptedNoteEnvelopeJson(floatIterObj.toString())
        }
        val badVerObj = JsonParser.parseString(json).asJsonObject.apply { addProperty("cryptoVersion", 2) }
        assertThrowsCrypto<CryptoException.UnsupportedCryptoVersionException> {
            CryptoManager.parseEncryptedNoteEnvelopeJson(badVerObj.toString())
        }
        assertThrowsCrypto<CryptoException.UnsupportedCryptoVersionException> {
            envelope.copy(cryptoVersion = 2).toProtectedDekEnvelope()
        }
        assertThrowsCrypto<CryptoException.UnsupportedCryptoVersionException> {
            envelope.copy(payloadSchemaVersion = 9).toProtectedDekEnvelope()
        }
    }

    @Test
    fun `wrap and unwrap reject invalid aad inputs and empty or malformed dek envelopes before kdf`() {
        val dek = CryptoManager.generateDek()
        try {
            // noteId vazio/em branco falha na validação/AAD em wrapDekWithPassword
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.wrapDekWithPassword("", dek, "SenhaValida#1", iterations = CryptoConfig.MAX_PBKDF2_ITERATIONS)
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.wrapDekWithPassword("   ", dek, "SenhaValida#1", iterations = CryptoConfig.MAX_PBKDF2_ITERATIONS)
            }

            val validEnvelope = CryptoManager.wrapDekWithPassword(
                noteId = "note-early-val",
                dek = dek,
                password = "SenhaValida#1",
                iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
            )

            // noteId inválido em unwrapDekWithPassword
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.unwrapDekWithPassword("", validEnvelope, "SenhaValida#1")
            }

            // wrappedDekBase64 vazio deve ser rejeitado deterministicamente antes de derivar KEK
            val emptyWrappedEnvelope = validEnvelope.copy(
                wrappedDekBase64 = "",
                kdfParams = validEnvelope.kdfParams.copy(iterations = CryptoConfig.MAX_PBKDF2_ITERATIONS)
            )
            var pbkdf2Executions = 0
            val passChars = "SenhaValida#1".toCharArray()
            try {
                assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                    CryptoManager.unwrapDekWithPasswordInternal(
                        noteId = "note-early-val",
                        envelope = emptyWrappedEnvelope,
                        password = passChars,
                        onKdfStart = { pbkdf2Executions++ }
                    )
                }
                assertEquals(0, pbkdf2Executions)
                assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                    CryptoManager.unwrapDekWithPassword("note-early-val", emptyWrappedEnvelope, "SenhaValida#1")
                }
            } finally {
                CryptoManager.wipeChars(passChars)
            }

            // salt vazio ou malformado e campos Base64 malformados no envelope da DEK
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.unwrapDekWithPassword(
                    "note-early-val",
                    validEnvelope.copy(kdfParams = validEnvelope.kdfParams.copy(saltBase64 = "")),
                    "SenhaValida#1"
                )
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.unwrapDekWithPassword(
                    "note-early-val",
                    validEnvelope.copy(kdfParams = validEnvelope.kdfParams.copy(saltBase64 = "!!invalido!!")),
                    "SenhaValida#1"
                )
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.unwrapDekWithPassword(
                    "note-early-val",
                    validEnvelope.copy(dekNonceBase64 = "!!invalido!!"),
                    "SenhaValida#1"
                )
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.unwrapDekWithPassword(
                    "note-early-val",
                    validEnvelope.copy(dekAuthTagBase64 = "!!invalido!!"),
                    "SenhaValida#1"
                )
            }
        } finally {
            CryptoManager.wipe(dek)
        }
    }

    @Test
    fun `unicode passwords across accents, scripts, emojis, and normalization forms behave consistently`() {
        val unicodePasswords = listOf(
            "CaféComPão#2026",
            "Пароль密码كلمة#1",
            "Chave🔐🗝️Notas",
            "Combinação\u0065\u0301#99"
        )

        for ((index, pass) in unicodePasswords.withIndex()) {
            val params = CryptoManager.createKdfParams(iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS)
            val kekFromString = CryptoManager.deriveKek(pass, params)
            val kekFromChars = CryptoManager.deriveKek(pass.toCharArray(), params)
            try {
                assertArrayEquals("Divergência String vs CharArray para senha Unicode #$index", kekFromString, kekFromChars)
            } finally {
                CryptoManager.wipe(kekFromString, kekFromChars)
            }

            val env = CryptoManager.encryptNoteWithPassword(
                noteId = "note-unicode-$index",
                plaintext = "Conteúdo protegido com senha Unicode #$index",
                password = pass,
                iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
            )
            assertEquals(
                "Conteúdo protegido com senha Unicode #$index",
                CryptoManager.decryptNoteWithPassword("note-unicode-$index", env, pass.toCharArray())
            )
        }

        // Política documentada: sem normalização Unicode silenciosa entre NFC e NFD.
        val nfcPassword = "caf\u00e9#2026"
        val nfdPassword = "cafe\u0301#2026"
        val sharedParams = CryptoManager.createKdfParams(iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS)
        val kekNfc = CryptoManager.deriveKek(nfcPassword, sharedParams)
        val kekNfd = CryptoManager.deriveKek(nfdPassword, sharedParams)
        try {
            assertFalse(kekNfc.contentEquals(kekNfd))
        } finally {
            CryptoManager.wipe(kekNfc, kekNfd)
        }

        val envNfc = CryptoManager.encryptNoteWithPassword(
            noteId = "note-nfc",
            plaintext = "Segredo NFC",
            password = nfcPassword,
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertEquals("Segredo NFC", CryptoManager.decryptNoteWithPassword("note-nfc", envNfc, nfcPassword))
        assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
            CryptoManager.decryptNoteWithPassword("note-nfc", envNfc, nfdPassword)
        }
    }

    @Test
    fun `unwrapDekWithPassword isolates noteId directly and empty payload rejects tampered nonce and aad`() {
        val dek = CryptoManager.generateDek()
        try {
            // 1. Chamada direta a unwrapDekWithPassword com noteId diferente deve falhar
            val dekEnvelope = CryptoManager.wrapDekWithPassword(
                noteId = "nota-A",
                dek = dek,
                password = "SenhaIsolamento#1",
                iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
            )
            assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                CryptoManager.unwrapDekWithPassword("nota-B", dekEnvelope, "SenhaIsolamento#1")
            }

            // 2. Payload vazio exige autenticação GCM válida (nonce, tag e AAD)
            val emptyCipher = CryptoManager.encryptTextWithDek("nota-vazia", dek, "")
            assertEquals("", emptyCipher.ciphertextBase64)
            assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                CryptoManager.decryptTextWithDek(
                    "nota-vazia",
                    dek,
                    emptyCipher.copy(nonceBase64 = flipFirstBitBase64(emptyCipher.nonceBase64))
                )
            }
            assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                CryptoManager.decryptTextWithDek("nota-vazia-outro-id", dek, emptyCipher)
            }
        } finally {
            CryptoManager.wipe(dek)
        }

        // 3. Troca de senha preserva exatamente os bytes decodificados do payload cifrado
        val original = CryptoManager.encryptNoteWithPassword(
            noteId = "nota-bytes",
            plaintext = "Texto cujo ciphertext deve permanecer byte-a-byte idêntico",
            password = "Senha1#2026",
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        val rotated = CryptoManager.rewrapEnvelopePassword(
            noteId = "nota-bytes",
            envelope = original,
            currentPassword = "Senha1#2026",
            newPassword = "Senha2#2026",
            newIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertArrayEquals(
            Base64.getDecoder().decode(original.ciphertextBase64),
            Base64.getDecoder().decode(rotated.ciphertextBase64)
        )
        assertArrayEquals(
            Base64.getDecoder().decode(original.nonceBase64),
            Base64.getDecoder().decode(rotated.nonceBase64)
        )
        assertArrayEquals(
            Base64.getDecoder().decode(original.authTagBase64),
            Base64.getDecoder().decode(rotated.authTagBase64)
        )
    }

    // =========================================================================
    // 6. TESTES DA ETAPA 2A.2 — VETORES PBKDF2-HMAC-SHA256-UTF8, SURROGATES E PARSERS
    // =========================================================================

    @Test
    fun `pbkdf2 hmac sha256 matches independent reference vectors and 210k unicode vectors`() {
        // Especificação normativa do PBKDF2: RFC 8018 §5.2 (RFC 7914 especifica scrypt e não é fonte de vetores PBKDF2).
        // Fontes independentes dos vetores abaixo:
        // - draft-josefsson-pbkdf2-test-vectors (vetores com "password"/"salt" e "passwordPASSWORDpassword")
        // - hashlib.pbkdf2_hmac("sha256", ...) para verificação independente adicional de "passwd"/"salt" e dos vetores Unicode 210k.
        //
        // 1) P="passwd" (706173737764), S="salt" (73616c74), c=1, dkLen=32
        assertArrayEquals(
            hexToBytes("55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc"),
            CryptoManager.derivePbkdf2HmacSha256Raw("passwd".toByteArray(Charsets.UTF_8), "salt".toByteArray(Charsets.UTF_8), 1, 32)
        )
        // 2) P="password" (70617373776f7264), S="salt" (73616c74), c=1, dkLen=32
        assertArrayEquals(
            hexToBytes("120fb6cffcf8b32c43e7225256c4f837a86548c92ccc35480805987cb70be17b"),
            CryptoManager.derivePbkdf2HmacSha256Raw("password".toByteArray(Charsets.UTF_8), "salt".toByteArray(Charsets.UTF_8), 1, 32)
        )
        // 3) P="password" (70617373776f7264), S="salt" (73616c74), c=2, dkLen=32
        assertArrayEquals(
            hexToBytes("ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43"),
            CryptoManager.derivePbkdf2HmacSha256Raw("password".toByteArray(Charsets.UTF_8), "salt".toByteArray(Charsets.UTF_8), 2, 32)
        )
        // 4) P="password" (70617373776f7264), S="salt" (73616c74), c=4096, dkLen=32
        assertArrayEquals(
            hexToBytes("c5e478d59288c841aa530db6845c4c8d962893a001ce4e11a4963873aa98134a"),
            CryptoManager.derivePbkdf2HmacSha256Raw("password".toByteArray(Charsets.UTF_8), "salt".toByteArray(Charsets.UTF_8), 4096, 32)
        )
        // 5) P="passwordPASSWORDpassword" (70617373776f726450415353574f524470617373776f7264),
        //    S="saltSALTsaltSALTsaltSALTsaltSALTsalt" (73616c7453414c5473616c7453414c5473616c7453414c5473616c7453414c5473616c74),
        //    c=4096, dkLen=40 (múltiplos blocos com truncamento)
        assertArrayEquals(
            hexToBytes("348c89dbcbd32b2f32d814b8116e84cf2b17347ebc1800181c4e2a1fb8dd53e1c635518c7dac47e9"),
            CryptoManager.derivePbkdf2HmacSha256Raw(
                "passwordPASSWORDpassword".toByteArray(Charsets.UTF_8),
                "saltSALTsaltSALTsaltSALTsaltSALTsalt".toByteArray(Charsets.UTF_8),
                4096,
                40
            )
        )

        // Vetores Unicode UTF-8 completos com c=210.000 e dkLen=32 via API pública deriveKek
        // S="sal-utf8-16bytes" (73616c2d757466382d31366279746573), verificados com hashlib.pbkdf2_hmac("sha256", ...)
        val utf8SaltParams = CryptoManager.createKdfParams(
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS,
            saltBytes = "sal-utf8-16bytes".toByteArray(Charsets.UTF_8)
        )
        val unicodeVectors = listOf(
            // P="CaféComPão#2026" (436166c3a9436f6d50c3a36f2332303236)
            "CaféComPão#2026" to "f38c62da06e671907282cad28dff14af2e5f442604a88b190d3fbca7b39919b5",
            // P="Пароль密码كلمة#1" (d09fd0b0d180d0bed0bbd18ce5af86e7a081d983d984d985d8a92331)
            "Пароль密码كلمة#1" to "e58085e948bbc3d9a7955b24fe16c3371ae4e9691627dec96dc8ddfa3d8594f1",
            // P="Chave🔐🗝️Notas" (4368617665f09f9490f09f979defb88f4e6f746173)
            "Chave🔐🗝️Notas" to "6f41204c7b919a70fc7c2d1615b933eebeb0afafaae7fce3ce70551b08a31954"
        )
        for ((password, expectedHex) in unicodeVectors) {
            val expectedBytes = hexToBytes(expectedHex)
            val fromString = CryptoManager.deriveKek(password, utf8SaltParams)
            val chars = password.toCharArray()
            val fromChars = CryptoManager.deriveKek(chars, utf8SaltParams)
            CryptoManager.wipeChars(chars)
            try {
                assertArrayEquals("Vetor PBKDF2-UTF8 falhou para senha $password", expectedBytes, fromString)
                assertArrayEquals("CharArray divergiu de String para $password", expectedBytes, fromChars)
            } finally {
                CryptoManager.wipe(fromString, fromChars)
            }
        }

        // Sensibilidade a alteração de senha, salt e número de iterações
        val baseKek = CryptoManager.deriveKek("CaféComPão#2026", utf8SaltParams)
        val otherPassKek = CryptoManager.deriveKek("CaféComPão#2027", utf8SaltParams)
        val otherSaltKek = CryptoManager.deriveKek(
            "CaféComPão#2026",
            CryptoManager.createKdfParams(
                iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS,
                saltBytes = "sal-utf8-16byte2".toByteArray(Charsets.UTF_8)
            )
        )
        val otherIterKek = CryptoManager.deriveKek(
            "CaféComPão#2026",
            CryptoManager.createKdfParams(
                iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS + 1,
                saltBytes = "sal-utf8-16bytes".toByteArray(Charsets.UTF_8)
            )
        )
        try {
            assertFalse(baseKek.contentEquals(otherPassKek))
            assertFalse(baseKek.contentEquals(otherSaltKek))
            assertFalse(baseKek.contentEquals(otherIterKek))
        } finally {
            CryptoManager.wipe(baseKek, otherPassKek, otherSaltKek, otherIterKek)
        }
    }

    @Test
    fun `explicit utf8 encoder matches standard utf8 and rejects unpaired utf16 surrogates across apis`() {
        val validSamples = listOf(
            "ascii123",
            "CaféComPão#2026",
            "Пароль密码كلمة#1",
            "Chave🔐🗝️Notas",
            "e\u0301-\u00e9"
        )
        for (sample in validSamples) {
            val encoded = CryptoManager.encodeCharsToUtf8Strict(sample.toCharArray())
            assertArrayEquals(sample.toByteArray(Charsets.UTF_8), encoded)
            CryptoManager.wipe(encoded)
        }

        val params = CryptoManager.createKdfParams(iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS)
        val validEnvelope = CryptoManager.encryptNoteWithPassword(
            noteId = "note-surrogate",
            plaintext = "ok",
            password = "SenhaValida#1",
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        val invalidCharArrays = listOf(
            charArrayOf('\uD83D'), // surrogate alto isolado
            charArrayOf('\uDD10'), // surrogate baixo isolado
            charArrayOf('a', '\uD800', 'z'), // alto seguido de char comum
            charArrayOf('\uDD10', '\uD83D') // ordem invertida (baixo antes de alto)
        )

        val dek = CryptoManager.generateDek()
        try {
            for (badChars in invalidCharArrays) {
                assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                    CryptoManager.encodeCharsToUtf8Strict(badChars)
                }
                assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                    CryptoManager.deriveKek(badChars, params)
                }
                assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                    CryptoManager.wrapDekWithPassword("note-surrogate", dek, badChars, CryptoConfig.MIN_PBKDF2_ITERATIONS)
                }
                assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                    CryptoManager.encryptNoteWithPassword("note-surrogate", "segredo", badChars, CryptoConfig.MIN_PBKDF2_ITERATIONS)
                }
                assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                    CryptoManager.decryptNoteWithPassword("note-surrogate", validEnvelope, badChars)
                }
            }
        } finally {
            CryptoManager.wipe(dek)
        }
    }

    @Test
    fun `legacy jca kdf identifier PBKDF2WithHmacSHA256 is explicitly rejected without silent fallback`() {
        val validEnvelope = CryptoManager.encryptNoteWithPassword(
            noteId = "note-legacy-kdf",
            plaintext = "Conteúdo V1",
            password = "SenhaV1#2026",
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        val dekEnv = validEnvelope.toProtectedDekEnvelope()
        val legacyKdfParams = dekEnv.kdfParams.copy(kdfAlgorithm = "PBKDF2WithHmacSHA256")

        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            CryptoManager.validateKdfParams(legacyKdfParams)
        }
        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            CryptoManager.deriveKek("SenhaV1#2026", legacyKdfParams)
        }
        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            CryptoManager.unwrapDekWithPassword(
                "note-legacy-kdf",
                dekEnv.copy(kdfParams = legacyKdfParams),
                "SenhaV1#2026"
            )
        }
        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            CryptoManager.decryptNoteWithPassword(
                "note-legacy-kdf",
                validEnvelope.copy(kdfId = "PBKDF2WithHmacSHA256"),
                "SenhaV1#2026"
            )
        }
        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            CryptoManager.rewrapEnvelopePassword(
                "note-legacy-kdf",
                validEnvelope.copy(kdfId = "PBKDF2WithHmacSHA256"),
                "SenhaV1#2026",
                "SenhaV2#2026",
                CryptoConfig.MIN_PBKDF2_ITERATIONS
            )
        }

        val legacyKdfJson = JsonParser.parseString(CryptoManager.toJson(dekEnv.kdfParams)).asJsonObject.apply {
            addProperty("kdfAlgorithm", "PBKDF2WithHmacSHA256")
        }
        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            CryptoManager.parseKdfParamsJson(legacyKdfJson.toString())
        }

        val legacyNoteJson = JsonParser.parseString(CryptoManager.toJson(validEnvelope)).asJsonObject.apply {
            addProperty("kdfId", "PBKDF2WithHmacSHA256")
        }
        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            CryptoManager.parseEncryptedNoteEnvelopeJson(legacyNoteJson.toString())
        }
    }

    @Test
    fun `auxiliary json parsers reject invalid syntax, missing, null, wrong-type, invalid values, and unknown keys`() {
        val envelope = CryptoManager.encryptNoteWithPassword(
            noteId = "note-aux-parsers",
            plaintext = "Dados auxiliares",
            password = "SenhaAux#2026",
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        val kdfJson = CryptoManager.toJson(envelope.toProtectedDekEnvelope().kdfParams)
        val cipherJson = CryptoManager.toJson(envelope.toContentCiphertext())
        val dekEnvJson = CryptoManager.toJson(envelope.toProtectedDekEnvelope())
        val noteJson = CryptoManager.toJson(envelope)

        // 1. parseKdfParamsJson — sintaxe, campos ausentes/nulos/tipos errados, limites, base64, chave desconhecida
        for (bad in listOf("", "   ", "{", "[]", "null", "$kdfJson extra")) {
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.parseKdfParamsJson(bad)
            }
        }
        for (field in listOf("kdfAlgorithm", "iterations", "keyLengthBits", "saltBase64")) {
            val missing = JsonParser.parseString(kdfJson).asJsonObject.apply { remove(field) }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.parseKdfParamsJson(missing.toString())
            }
            val nulled = JsonParser.parseString(kdfJson).asJsonObject.apply { add(field, null) }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.parseKdfParamsJson(nulled.toString())
            }
        }
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            val wrongType = JsonParser.parseString(kdfJson).asJsonObject.apply { addProperty("iterations", "210000") }
            CryptoManager.parseKdfParamsJson(wrongType.toString())
        }
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            val badB64 = JsonParser.parseString(kdfJson).asJsonObject.apply { addProperty("saltBase64", "***") }
            CryptoManager.parseKdfParamsJson(badB64.toString())
        }
        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            val badBits = JsonParser.parseString(kdfJson).asJsonObject.apply { addProperty("keyLengthBits", 128) }
            CryptoManager.parseKdfParamsJson(badBits.toString())
        }
        assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
            val tooHighIter = JsonParser.parseString(kdfJson).asJsonObject.apply {
                addProperty("iterations", CryptoConfig.MAX_PBKDF2_ITERATIONS + 1)
            }
            CryptoManager.parseKdfParamsJson(tooHighIter.toString())
        }
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            val unknownKey = JsonParser.parseString(kdfJson).asJsonObject.apply { addProperty("extraField", "123") }
            CryptoManager.parseKdfParamsJson(unknownKey.toString())
        }

        // 2. parseAesGcmCiphertextJson — sintaxe, campos ausentes/nulos/tipos, tamanhos, allowEmptyCiphertext, chave desconhecida
        for (bad in listOf("", "   ", "{broken", "[]", "null", "$cipherJson extra")) {
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.parseAesGcmCiphertextJson(bad)
            }
        }
        for (field in listOf("algorithm", "nonceBase64", "ciphertextBase64", "authTagBase64")) {
            val missing = JsonParser.parseString(cipherJson).asJsonObject.apply { remove(field) }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.parseAesGcmCiphertextJson(missing.toString())
            }
            val nulled = JsonParser.parseString(cipherJson).asJsonObject.apply { add(field, null) }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.parseAesGcmCiphertextJson(nulled.toString())
            }
        }
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            val badAlg = JsonParser.parseString(cipherJson).asJsonObject.apply { addProperty("algorithm", "AES/CBC/PKCS5Padding") }
            CryptoManager.parseAesGcmCiphertextJson(badAlg.toString())
        }
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            val wrongType = JsonParser.parseString(cipherJson).asJsonObject.apply { addProperty("nonceBase64", 12345) }
            CryptoManager.parseAesGcmCiphertextJson(wrongType.toString())
        }
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            val badTagLen = JsonParser.parseString(cipherJson).asJsonObject.apply {
                addProperty("authTagBase64", Base64.getEncoder().encodeToString(ByteArray(8)))
            }
            CryptoManager.parseAesGcmCiphertextJson(badTagLen.toString())
        }
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            val unknownKey = JsonParser.parseString(cipherJson).asJsonObject.apply { addProperty("aad", "nao-permitido") }
            CryptoManager.parseAesGcmCiphertextJson(unknownKey.toString())
        }
        val emptyCipherObj = JsonParser.parseString(cipherJson).asJsonObject.apply { addProperty("ciphertextBase64", "") }
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            CryptoManager.parseAesGcmCiphertextJson(emptyCipherObj.toString(), allowEmptyCiphertext = false)
        }

        // 3. parseProtectedDekEnvelopeJson — sintaxe, campos ausentes/nulos/tipos, versão, DEK inválida, chave desconhecida (raiz e kdfParams)
        for (bad in listOf("", "   ", "{broken", "[]", "null", "$dekEnvJson extra")) {
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.parseProtectedDekEnvelopeJson(bad)
            }
        }
        for (field in listOf(
            "cryptoVersion", "payloadSchemaVersion", "cipherAlgorithm",
            "kdfParams", "dekNonceBase64", "wrappedDekBase64", "dekAuthTagBase64"
        )) {
            val missing = JsonParser.parseString(dekEnvJson).asJsonObject.apply { remove(field) }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.parseProtectedDekEnvelopeJson(missing.toString())
            }
            val nulled = JsonParser.parseString(dekEnvJson).asJsonObject.apply { add(field, null) }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.parseProtectedDekEnvelopeJson(nulled.toString())
            }
        }
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            val kdfNotObject = JsonParser.parseString(dekEnvJson).asJsonObject.apply { addProperty("kdfParams", "invalido") }
            CryptoManager.parseProtectedDekEnvelopeJson(kdfNotObject.toString())
        }
        assertThrowsCrypto<CryptoException.UnsupportedCryptoVersionException> {
            val badVersion = JsonParser.parseString(dekEnvJson).asJsonObject.apply { addProperty("cryptoVersion", 2) }
            CryptoManager.parseProtectedDekEnvelopeJson(badVersion.toString())
        }
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            val wrongDekSize = JsonParser.parseString(dekEnvJson).asJsonObject.apply {
                addProperty("wrappedDekBase64", Base64.getEncoder().encodeToString(ByteArray(16)))
            }
            CryptoManager.parseProtectedDekEnvelopeJson(wrongDekSize.toString())
        }
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            val unknownRoot = JsonParser.parseString(dekEnvJson).asJsonObject.apply { addProperty("extra", true) }
            CryptoManager.parseProtectedDekEnvelopeJson(unknownRoot.toString())
        }
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            val rootWithNestedUnknown = JsonParser.parseString(dekEnvJson).asJsonObject.apply {
                getAsJsonObject("kdfParams").addProperty("unknownNested", 42)
            }
            CryptoManager.parseProtectedDekEnvelopeJson(rootWithNestedUnknown.toString())
        }

        // 4. parseEncryptedNoteEnvelopeJson também rejeita chave desconhecida (política uniforme V1)
        assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
            val unknownNoteKey = JsonParser.parseString(noteJson).asJsonObject.apply { addProperty("extraMeta", "x") }
            CryptoManager.parseEncryptedNoteEnvelopeJson(unknownNoteKey.toString())
        }
    }

    @Test
    fun `pre-kdf validation rejects invalid inputs deterministically with zero pbkdf2 executions`() {
        val validDek = CryptoManager.generateDek()
        val validPassChars = "SenhaValida#2026".toCharArray()
        val newPassChars = "NovaSenha#2026".toCharArray()
        val validNoteEnv = CryptoManager.encryptNoteWithPassword(
            noteId = "note-det-pre-kdf",
            plaintext = "Conteúdo protegido",
            password = validPassChars,
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        val highCostNoteEnv = validNoteEnv.copy(iterations = CryptoConfig.MAX_PBKDF2_ITERATIONS)
        val highCostDekEnv = highCostNoteEnv.toProtectedDekEnvelope()

        var kdfExecutions = 0
        val observer: () -> Unit = { kdfExecutions++ }
        try {
            // wrapDekWithPasswordInternal
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.wrapDekWithPasswordInternal("   ", validDek, validPassChars, CryptoConfig.MAX_PBKDF2_ITERATIONS, onKdfStart = observer)
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.wrapDekWithPasswordInternal("note-1", validDek, charArrayOf(), CryptoConfig.MAX_PBKDF2_ITERATIONS, onKdfStart = observer)
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.wrapDekWithPasswordInternal("note-1", validDek, charArrayOf('\uD800'), CryptoConfig.MAX_PBKDF2_ITERATIONS, onKdfStart = observer)
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.wrapDekWithPasswordInternal("note-1", ByteArray(16), validPassChars, CryptoConfig.MAX_PBKDF2_ITERATIONS, onKdfStart = observer)
            }
            assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
                CryptoManager.wrapDekWithPasswordInternal("note-1", validDek, validPassChars, CryptoConfig.MIN_PBKDF2_ITERATIONS - 1, onKdfStart = observer)
            }

            // unwrapDekWithPasswordInternal
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.unwrapDekWithPasswordInternal("", highCostDekEnv, validPassChars, onKdfStart = observer)
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.unwrapDekWithPasswordInternal("note-det-pre-kdf", highCostDekEnv, charArrayOf(), onKdfStart = observer)
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.unwrapDekWithPasswordInternal("note-det-pre-kdf", highCostDekEnv, charArrayOf('\uDD00'), onKdfStart = observer)
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.unwrapDekWithPasswordInternal(
                    "note-det-pre-kdf",
                    highCostDekEnv.copy(wrappedDekBase64 = ""),
                    validPassChars,
                    onKdfStart = observer
                )
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.unwrapDekWithPasswordInternal(
                    "note-det-pre-kdf",
                    highCostDekEnv.copy(kdfParams = highCostDekEnv.kdfParams.copy(saltBase64 = "!!bad!!")),
                    validPassChars,
                    onKdfStart = observer
                )
            }
            assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
                CryptoManager.unwrapDekWithPasswordInternal(
                    "note-det-pre-kdf",
                    highCostDekEnv.copy(kdfParams = highCostDekEnv.kdfParams.copy(kdfAlgorithm = "PBKDF2WithHmacSHA256")),
                    validPassChars,
                    onKdfStart = observer
                )
            }

            // decryptNoteWithPasswordInternal
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.decryptNoteWithPasswordInternal(" ", highCostNoteEnv, validPassChars, onKdfStart = observer)
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.decryptNoteWithPasswordInternal(
                    "note-det-pre-kdf",
                    highCostNoteEnv.copy(authTagBase64 = "!!bad!!"),
                    validPassChars,
                    onKdfStart = observer
                )
            }
            assertThrowsCrypto<CryptoException.UnsupportedCryptoVersionException> {
                CryptoManager.decryptNoteWithPasswordInternal(
                    "note-det-pre-kdf",
                    highCostNoteEnv.copy(cryptoVersion = 9),
                    validPassChars,
                    onKdfStart = observer
                )
            }

            // rewrapEnvelopePasswordInternal (inclui surrogate inválido na nova senha antes do unwrap)
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.rewrapEnvelopePasswordInternal("note-det-pre-kdf", highCostNoteEnv, validPassChars, charArrayOf(), onKdfStart = observer)
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.rewrapEnvelopePasswordInternal(
                    "note-det-pre-kdf",
                    highCostNoteEnv,
                    validPassChars,
                    charArrayOf('\uD83D'),
                    CryptoConfig.MIN_PBKDF2_ITERATIONS,
                    onKdfStart = observer
                )
            }
            assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
                CryptoManager.rewrapEnvelopePasswordInternal(
                    "note-det-pre-kdf",
                    highCostNoteEnv,
                    validPassChars,
                    newPassChars,
                    CryptoConfig.MAX_PBKDF2_ITERATIONS + 1,
                    onKdfStart = observer
                )
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.rewrapEnvelopePasswordInternal(
                    "note-det-pre-kdf",
                    highCostNoteEnv.copy(nonceBase64 = ""),
                    validPassChars,
                    newPassChars,
                    CryptoConfig.MIN_PBKDF2_ITERATIONS,
                    onKdfStart = observer
                )
            }

            assertEquals(
                "PBKDF2 não deveria ter sido executado em nenhuma falha pré-KDF",
                0,
                kdfExecutions
            )

            // Execução válida comprova disparo exato do observador por chamada sem alterar saída
            val decryptedObserved = CryptoManager.decryptNoteWithPasswordInternal(
                "note-det-pre-kdf",
                validNoteEnv,
                validPassChars,
                onKdfStart = observer
            )
            val decryptedPublic = CryptoManager.decryptNoteWithPassword("note-det-pre-kdf", validNoteEnv, validPassChars)
            assertEquals("Conteúdo protegido", decryptedObserved)
            assertEquals(decryptedPublic, decryptedObserved)
            assertEquals(1, kdfExecutions)

            val rotated = CryptoManager.rewrapEnvelopePasswordInternal(
                noteId = "note-det-pre-kdf",
                envelope = validNoteEnv,
                currentPassword = validPassChars,
                newPassword = newPassChars,
                newIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS,
                onKdfStart = observer
            )
            assertEquals(3, kdfExecutions) // +1 unwrap +1 wrap
            assertEquals("Conteúdo protegido", CryptoManager.decryptNoteWithPassword("note-det-pre-kdf", rotated, newPassChars))
        } finally {
            CryptoManager.wipeChars(validPassChars, newPassChars)
            CryptoManager.wipe(validDek)
        }
    }

    @Test
    fun `encryptAesGcm preserves caller-owned key, plaintext, and aad buffers`() {
        val key = CryptoManager.generateDek()
        val plaintext = "Texto de posse do chamador".toByteArray(Charsets.UTF_8)
        val aad = "aad-chamador".toByteArray(Charsets.UTF_8)
        val keySnapshot = key.copyOf()
        val plaintextSnapshot = plaintext.copyOf()
        val aadSnapshot = aad.copyOf()
        try {
            val cipher = CryptoManager.encryptAesGcm(key, plaintext, aad)
            assertArrayEquals(keySnapshot, key)
            assertArrayEquals(plaintextSnapshot, plaintext)
            assertArrayEquals(aadSnapshot, aad)

            val decrypted = CryptoManager.decryptAesGcm(key, cipher, aad)
            try {
                assertArrayEquals(plaintextSnapshot, decrypted)
                assertArrayEquals(keySnapshot, key)
                assertArrayEquals(aadSnapshot, aad)
            } finally {
                CryptoManager.wipe(decrypted)
            }
        } finally {
            CryptoManager.wipe(key, plaintext, aad, keySnapshot, plaintextSnapshot, aadSnapshot)
        }
    }

    // =========================================================================
    // 7. TESTES DA ETAPA 2A.3 — PROTEÇÃO CONTRA OVERFLOW E ISOLAMENTO CONCORRENTE
    // =========================================================================

    @Test
    fun `derivePbkdf2HmacSha256Raw and block count helper enforce bounds and prevent integer overflow`() {
        // 1. Cálculo de blocos em Long evita overflow de Int e aplica limite RFC 8018 §5.2
        assertEquals(1, CryptoManager.calculatePbkdf2BlockCount(1L, 32))
        assertEquals(1, CryptoManager.calculatePbkdf2BlockCount(32L, 32))
        assertEquals(2, CryptoManager.calculatePbkdf2BlockCount(33L, 32))
        assertEquals(2, CryptoManager.calculatePbkdf2BlockCount(40L, 32))
        assertEquals(67_108_863, CryptoManager.calculatePbkdf2BlockCount(Int.MAX_VALUE.toLong() - 31L, 32))
        assertEquals(67_108_864, CryptoManager.calculatePbkdf2BlockCount(Int.MAX_VALUE.toLong(), 32))
        assertEquals(Int.MAX_VALUE, CryptoManager.calculatePbkdf2BlockCount(Int.MAX_VALUE.toLong() * 32L, 32))

        for (invalidDkLen in listOf(0L, -1L, Long.MIN_VALUE, Int.MAX_VALUE.toLong() * 32L + 1L, 0xFFFF_FFFFL * 32L + 1L, Long.MAX_VALUE)) {
            assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
                CryptoManager.calculatePbkdf2BlockCount(invalidDkLen, 32)
            }
        }
        assertThrowsCrypto<CryptoException.CryptoProviderException> {
            CryptoManager.calculatePbkdf2BlockCount(32L, 0)
        }
        assertThrowsCrypto<CryptoException.CryptoProviderException> {
            CryptoManager.calculatePbkdf2BlockCount(32L, -1)
        }

        // 2. derivePbkdf2HmacSha256Raw rejeita comprimentos inválidos/extremos antes de iniciar a KDF
        val pw = "password".toByteArray(Charsets.UTF_8)
        val salt = "salt".toByteArray(Charsets.UTF_8)
        var kdfStarts = 0
        val observer: () -> Unit = { kdfStarts++ }

        for (badIterations in listOf(0, -1, Int.MIN_VALUE)) {
            assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
                CryptoManager.derivePbkdf2HmacSha256Raw(pw, salt, badIterations, 32, onKdfStart = observer)
            }
        }
        for (badDkLen in listOf(0, -1, Int.MIN_VALUE, CryptoConfig.MAX_PBKDF2_DERIVED_KEY_BYTES + 1, Int.MAX_VALUE - 31, Int.MAX_VALUE)) {
            assertThrowsCrypto<CryptoException.InvalidKdfParametersException> {
                CryptoManager.derivePbkdf2HmacSha256Raw(pw, salt, 1, badDkLen, onKdfStart = observer)
            }
        }
        assertEquals(0, kdfStarts)

        // 3. Limites válidos (1 byte, 32 bytes, MAX_PBKDF2_DERIVED_KEY_BYTES) funcionam normalmente
        val dk1 = CryptoManager.derivePbkdf2HmacSha256Raw(pw, salt, 1, 1, onKdfStart = observer)
        val dk32 = CryptoManager.derivePbkdf2HmacSha256Raw(pw, salt, 1, 32, onKdfStart = observer)
        val dkMax = CryptoManager.derivePbkdf2HmacSha256Raw(pw, salt, 1, CryptoConfig.MAX_PBKDF2_DERIVED_KEY_BYTES, onKdfStart = observer)
        assertEquals(3, kdfStarts)
        assertEquals(1, dk1.size)
        assertEquals(dk32[0], dk1[0])
        assertEquals(32, dk32.size)
        assertEquals(CryptoConfig.MAX_PBKDF2_DERIVED_KEY_BYTES, dkMax.size)
    }

    @Test
    fun `concurrent per-call kdf observers remain isolated without cross-thread interference`() {
        val validPassword = "SenhaConcorrente#2026"
        val validEnvelope = CryptoManager.encryptNoteWithPassword(
            noteId = "note-concurrent",
            plaintext = "Conteúdo concorrente íntegro",
            password = validPassword,
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        val invalidWrappedEnvelope = validEnvelope.copy(wrappedDekBase64 = "")
        val invalidVersionEnvelope = validEnvelope.copy(cryptoVersion = 99)

        val threadCount = 6
        val pool = Executors.newFixedThreadPool(threadCount)
        val readyLatch = CountDownLatch(threadCount)
        val goLatch = CountDownLatch(1)

        try {
            val futures = (0 until threadCount).map { workerIdx ->
                pool.submit {
                    val localCount = AtomicInteger(0)
                    val localObserver: () -> Unit = { localCount.incrementAndGet() }
                    val chars = validPassword.toCharArray()
                    readyLatch.countDown()
                    assertTrue(goLatch.await(10, TimeUnit.SECONDS))
                    try {
                        when (workerIdx) {
                            0, 1 -> {
                                val text = CryptoManager.decryptNoteWithPasswordInternal(
                                    noteId = "note-concurrent",
                                    envelope = validEnvelope,
                                    password = chars,
                                    onKdfStart = localObserver
                                )
                                assertEquals("Conteúdo concorrente íntegro", text)
                                assertEquals(1, localCount.get())
                            }
                            2 -> {
                                val newChars = "NovaConcorrente#2026".toCharArray()
                                try {
                                    val rotated = CryptoManager.rewrapEnvelopePasswordInternal(
                                        noteId = "note-concurrent",
                                        envelope = validEnvelope,
                                        currentPassword = chars,
                                        newPassword = newChars,
                                        newIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS,
                                        onKdfStart = localObserver
                                    )
                                    assertEquals(2, localCount.get())
                                    assertEquals(
                                        "Conteúdo concorrente íntegro",
                                        CryptoManager.decryptNoteWithPassword("note-concurrent", rotated, newChars)
                                    )
                                } finally {
                                    CryptoManager.wipeChars(newChars)
                                }
                            }
                            3 -> {
                                assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                                    CryptoManager.decryptNoteWithPasswordInternal(
                                        noteId = "note-concurrent",
                                        envelope = invalidWrappedEnvelope,
                                        password = chars,
                                        onKdfStart = localObserver
                                    )
                                }
                                assertEquals(0, localCount.get())
                            }
                            4 -> {
                                assertThrowsCrypto<CryptoException.UnsupportedCryptoVersionException> {
                                    CryptoManager.decryptNoteWithPasswordInternal(
                                        noteId = "note-concurrent",
                                        envelope = invalidVersionEnvelope,
                                        password = chars,
                                        onKdfStart = localObserver
                                    )
                                }
                                assertEquals(0, localCount.get())
                            }
                            else -> {
                                assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                                    CryptoManager.decryptNoteWithPasswordInternal(
                                        noteId = "note-concurrent",
                                        envelope = validEnvelope,
                                        password = charArrayOf('\uD800'),
                                        onKdfStart = localObserver
                                    )
                                }
                                assertEquals(0, localCount.get())
                            }
                        }
                    } finally {
                        CryptoManager.wipeChars(chars)
                    }
                }
            }

            assertTrue(readyLatch.await(10, TimeUnit.SECONDS))
            goLatch.countDown()
            for (future in futures) {
                future.get(30, TimeUnit.SECONDS)
            }
        } finally {
            pool.shutdownNow()
        }
    }

    // =========================================================================
    // 8. TESTES DA ETAPA 2B.4 — ROTAÇÃO DE SENHA DO ENVELOPE V1 (GRUPO A)
    // =========================================================================

    @Test
    fun `etapa2b4_A1_A2_rewrapEnvelopePassword rotates DEK protection with default 600k iterations and keeps content ciphertext untouched`() {
        val noteId = "note-2b4-a1-a2"
        val oldPass = "SenhaAtual#2026"
        val newPass = "NovaSenhaSegura!2026"
        val plaintext = "Conteúdo confidencial preservado na rotação de senha — UTF-8 🚀"

        val original = CryptoManager.encryptNoteWithPassword(
            noteId = noteId,
            plaintext = plaintext,
            password = oldPass
        )
        assertEquals(CryptoConfig.DEFAULT_PBKDF2_ITERATIONS, original.iterations)

        val rotated = CryptoManager.rewrapEnvelopePassword(
            noteId = noteId,
            envelope = original,
            currentPassword = oldPass,
            newPassword = newPass
        )

        // A1: senha antiga falha e senha nova decifra com conteúdo integral
        assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
            CryptoManager.decryptNoteWithPassword(noteId, rotated, oldPass)
        }
        assertEquals(plaintext, CryptoManager.decryptNoteWithPassword(noteId, rotated, newPass))

        // A2: ciphertext do conteúdo e versões permanecem bit-a-bit idênticos; material da DEK é renovado
        assertEquals(original.cryptoVersion, rotated.cryptoVersion)
        assertEquals(original.payloadSchemaVersion, rotated.payloadSchemaVersion)
        assertEquals(original.algorithm, rotated.algorithm)
        assertEquals(original.kdfId, rotated.kdfId)
        assertEquals(CryptoConfig.DEFAULT_PBKDF2_ITERATIONS, rotated.iterations)
        assertEquals(
            original.toProtectedDekEnvelope().kdfParams.keyLengthBits,
            rotated.toProtectedDekEnvelope().kdfParams.keyLengthBits
        )
        assertEquals(original.nonceBase64, rotated.nonceBase64)
        assertEquals(original.ciphertextBase64, rotated.ciphertextBase64)
        assertEquals(original.authTagBase64, rotated.authTagBase64)

        assertNotEquals(original.saltBase64, rotated.saltBase64)
        assertNotEquals(original.dekNonceBase64, rotated.dekNonceBase64)
        assertNotEquals(original.dekAuthTagBase64, rotated.dekAuthTagBase64)
        assertNotEquals(original.wrappedDekBase64, rotated.wrappedDekBase64)

        // Mesma DEK recuperada por senha antiga no original e senha nova no rotacionado
        val oldDek = CryptoManager.unwrapDekWithPassword(noteId, original.toProtectedDekEnvelope(), oldPass)
        val newDek = CryptoManager.unwrapDekWithPassword(noteId, rotated.toProtectedDekEnvelope(), newPass)
        try {
            assertArrayEquals(oldDek, newDek)
        } finally {
            CryptoManager.wipe(oldDek, newDek)
        }
    }

    @Test
    fun `etapa2b4_A3_rewrapEnvelopePassword rejects wrong current password and preserves original envelope`() {
        val noteId = "note-2b4-a3"
        val realPass = "SenhaOriginal!A3"
        val envelope = CryptoManager.encryptNoteWithPassword(
            noteId = noteId,
            plaintext = "Texto intacto A3",
            password = realPass,
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        val snapshotJson = CryptoManager.toJson(envelope)

        assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
            CryptoManager.rewrapEnvelopePassword(
                noteId = noteId,
                envelope = envelope,
                currentPassword = "SenhaErrada!A3",
                newPassword = "NovaTentativa!A3",
                newIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
            )
        }

        assertEquals(snapshotJson, CryptoManager.toJson(envelope))
        assertEquals("Texto intacto A3", CryptoManager.decryptNoteWithPassword(noteId, envelope, realPass))
    }

    @Test
    fun `etapa2b4_A4_rewrapEnvelopePassword rejects empty or malformed UTF-16 new password with zero KDF runs`() {
        val noteId = "note-2b4-a4"
        val passChars = "SenhaAtual!A4".toCharArray()
        val envelope = CryptoManager.encryptNoteWithPassword(
            noteId = noteId,
            plaintext = "Conteúdo A4",
            password = passChars,
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )

        var kdfStarts = 0
        val observer: () -> Unit = { kdfStarts++ }
        try {
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.rewrapEnvelopePasswordInternal(
                    noteId = noteId,
                    envelope = envelope,
                    currentPassword = passChars,
                    newPassword = charArrayOf(),
                    newIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS,
                    onKdfStart = observer
                )
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.rewrapEnvelopePasswordInternal(
                    noteId = noteId,
                    envelope = envelope,
                    currentPassword = passChars,
                    newPassword = charArrayOf('a', '\uD800', 'b'),
                    newIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS,
                    onKdfStart = observer
                )
            }
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                CryptoManager.rewrapEnvelopePasswordInternal(
                    noteId = noteId,
                    envelope = envelope,
                    currentPassword = passChars,
                    newPassword = charArrayOf('\uDC00'),
                    newIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS,
                    onKdfStart = observer
                )
            }
            assertEquals(0, kdfStarts)
        } finally {
            CryptoManager.wipeChars(passChars)
        }
    }

    @Test
    fun `etapa2b4_A5_rewrapEnvelopePassword rejects tampered ciphertext nonce or tag without producing envelope`() {
        val noteId = "note-2b4-a5"
        val currentPass = "SenhaAtual!A5"
        val newPass = "NovaSenha!A5"
        val envelope = CryptoManager.encryptNoteWithPassword(
            noteId = noteId,
            plaintext = "Segredo A5",
            password = currentPass,
            iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )

        // Adulteração criptográfica da proteção da DEK (ciphertext, nonce e tag) -> falha de autenticação GCM
        val tamperedWrappedDek = envelope.copy(wrappedDekBase64 = flipFirstBitBase64(envelope.wrappedDekBase64))
        val tamperedDekNonce = envelope.copy(dekNonceBase64 = flipFirstBitBase64(envelope.dekNonceBase64))
        val tamperedDekTag = envelope.copy(dekAuthTagBase64 = flipFirstBitBase64(envelope.dekAuthTagBase64))

        for (badDekEnv in listOf(tamperedWrappedDek, tamperedDekNonce, tamperedDekTag)) {
            var produced: EncryptedNoteEnvelope? = null
            assertThrowsCrypto<CryptoException.InvalidPasswordOrCorruptedDataException> {
                produced = CryptoManager.rewrapEnvelopePassword(
                    noteId = noteId,
                    envelope = badDekEnv,
                    currentPassword = currentPass,
                    newPassword = newPass,
                    newIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
                )
            }
            assertNull(produced)
        }

        // Adulteração estrutural nos campos do conteúdo (ciphertext, nonce ou tag) -> rejeitado antes de gerar envelope novo
        val invalidContentCipher = envelope.copy(ciphertextBase64 = "!!!invalido!!!")
        val invalidContentNonce = envelope.copy(nonceBase64 = Base64.getEncoder().encodeToString(ByteArray(8)))
        val invalidContentTag = envelope.copy(authTagBase64 = Base64.getEncoder().encodeToString(ByteArray(4)))

        for (badContentEnv in listOf(invalidContentCipher, invalidContentNonce, invalidContentTag)) {
            var produced: EncryptedNoteEnvelope? = null
            assertThrowsCrypto<CryptoException.InvalidCryptoInputException> {
                produced = CryptoManager.rewrapEnvelopePassword(
                    noteId = noteId,
                    envelope = badContentEnv,
                    currentPassword = currentPass,
                    newPassword = newPass,
                    newIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
                )
            }
            assertNull(produced)
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        require(hex.length % 2 == 0)
        return ByteArray(hex.length / 2) { index ->
            hex.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    private fun flipFirstBitBase64(b64: String): String {
        val bytes = Base64.getDecoder().decode(b64)
        bytes[0] = (bytes[0].toInt() xor 0x01).toByte()
        return Base64.getEncoder().encodeToString(bytes)
    }

    private inline fun <reified T : Throwable> assertThrowsCrypto(block: () -> Unit): T {
        try {
            block()
        } catch (t: Throwable) {
            if (t is T) return t
            fail("Esperava ${T::class.java.simpleName}, mas lançou ${t::class.java.simpleName}: ${t.message}")
        }
        fail("Esperava ${T::class.java.simpleName}, mas nenhuma exceção foi lançada.")
        throw AssertionError()
    }
}
