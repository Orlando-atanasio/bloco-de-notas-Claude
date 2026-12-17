package com.example.utils

import android.os.Build
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.google.gson.stream.MalformedJsonException
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.StringReader
import java.security.GeneralSecurityException
import java.security.InvalidKeyException
import java.security.NoSuchAlgorithmException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.security.auth.DestroyFailedException
import javax.security.auth.Destroyable

/**
 * Núcleo criptográfico isolado do AnoteVocê (Etapa 2A / 2A.1 / 2A.2).
 *
 * Responsabilidades:
 * - Derivação de KEK conforme RFC 8018 (PBKDF2-HMAC-SHA256) sobre `Mac("HmacSHA256")`
 *   com codificação explícita UTF-8 de `CharArray`, identificada no envelope como
 *   `PBKDF2-HMAC-SHA256-UTF8`.
 * - Geração segura de DEK aleatória de 256 bits e salts/nonces via `SecureRandom`.
 * - Cifragem/decifragem autenticada `AES/GCM/NoPadding` (nonce 12 bytes, tag 128 bits) com AAD determinístico.
 * - Proteção (key wrap), validação estrutural e desproteção da DEK pela KEK derivada da senha.
 * - Desserialização JSON estrita (`Strictness.STRICT`) com rejeição uniforme de campos ausentes,
 *   nulos, tipos incorretos, conteúdo residual e chaves desconhecidas no esquema V1.
 *
 * Política Unicode de senhas:
 * - `CharArray` é convertido diretamente para bytes UTF-8 de forma explícita e determinística,
 *   sem depender da codificação interna do provedor JCA em `PBEKeySpec` e sem criar cópias
 *   intermediárias da senha em `String`.
 * - Nenhuma normalização Unicode automática (NFC, NFD, NFKC, NFKD) é aplicada: sequências
 *   visualmente equivalentes com representações distintas (ex.: NFC vs NFD) derivam KEKs distintas.
 * - Sequências UTF-16 inválidas (surrogate alto/baixo isolado) são rejeitadas com
 *   [CryptoException.InvalidCryptoInputException] em vez de substituição silenciosa.
 *
 * Contrato de propriedade e limpeza de arrays:
 * - **Apenas leitura (chamador mantém propriedade e deve limpar):** `createKdfParams(saltBytes)`,
 *   `deriveKek(password: CharArray)`, `encryptAesGcm(key, plaintext, aad)`, `decryptAesGcm(key, payload, aad)`,
 *   `encryptTextWithDek(dek)`, `decryptTextWithDek(dek)`, `wrapDekWithPassword(dek, password: CharArray)`,
 *   `unwrapDekWithPassword(password: CharArray)` e `rewrapEnvelopePassword(currentPassword: CharArray, newPassword: CharArray)`.
 * - **Limpeza interna de buffers temporários:** `deriveKek` limpa os bytes UTF-8 da senha e o `salt` decodificado;
 *   `encryptAesGcm`/`decryptAesGcm` limpam `nonce`, `output`, `ciphertext`, `tag` e `combined`;
 *   `encryptTextWithDek`/`decryptTextWithDek` limpam `plainBytes` e `aad`; `wrapDekWithPassword`/`unwrapDekWithPassword`
 *   limpam `kek` e `aad` em `finally`; `encryptNoteWithPassword`/`decryptNoteWithPassword`/`rewrapEnvelopePassword`
 *   geram ou recuperam a `dek` internamente e a limpam sempre em `finally`.
 * - **Transferência de posse ao chamador (chamador deve limpar com [wipe]):** arrays retornados por
 *   `generateSalt`, `generateNonce`, `generateDek`, `deriveKek`, `decryptAesGcm` e `unwrapDekWithPassword`.
 * - **Sobrecargas `String`:** convertem para `CharArray` interno e o limpam em `finally`.
 *
 * Limitação de memória na JVM/ART:
 * - Apenas arrays mutáveis sob controle direto do aplicativo (`ByteArray` e `CharArray`) são zerados
 *   deterministicamente em blocos `finally` via [wipe] e [wipeChars].
 * - A limpeza de [javax.crypto.spec.SecretKeySpec] (cópia interna da chave), estado interno de
 *   `MacSpi`/`CipherSpi`, buffers internos do provedor criptográfico, objetos `String` imutáveis
 *   e eventuais cópias geradas pela JVM/ART é **best-effort** e depende da implementação do provedor
 *   e da coleta pelo GC — a plataforma não oferece garantia de apagamento determinístico dessas estruturas.
 *
 * Política JSON V1 para chaves desconhecidas:
 * - Os parsers `parse*Json` aplicam validação estrita de esquema V1 e **rejeitam chaves desconhecidas**
 *   em qualquer objeto do envelope (incluindo `kdfParams`), evitando aceitação silenciosa de metadados
 *   não autenticados ou versões divergentes.
 *
 * Não possui acesso a banco de dados, sistema de arquivos, logs ou UI.
 */
object CryptoManager {
    private val secureRandom = SecureRandom()
    private val aadDomainHeader = "ANOTEVOCE-AAD-V1".toByteArray(Charsets.UTF_8)
    private val strictGson = GsonBuilder().disableHtmlEscaping().create()

    private val kdfParamsAllowedKeys = setOf("kdfAlgorithm", "iterations", "keyLengthBits", "saltBase64")
    private val aesGcmCiphertextAllowedKeys = setOf("algorithm", "nonceBase64", "ciphertextBase64", "authTagBase64")
    private val protectedDekEnvelopeAllowedKeys = setOf(
        "cryptoVersion", "payloadSchemaVersion", "cipherAlgorithm",
        "kdfParams", "dekNonceBase64", "wrappedDekBase64", "dekAuthTagBase64"
    )
    private val encryptedNoteEnvelopeAllowedKeys = setOf(
        "cryptoVersion", "payloadSchemaVersion", "algorithm", "kdfId", "iterations",
        "saltBase64", "nonceBase64", "ciphertextBase64", "authTagBase64",
        "wrappedDekBase64", "dekNonceBase64", "dekAuthTagBase64"
    )

    /**
     * Verifica compatibilidade mínima de plataforma (API 26+) e disponibilidade
     * das primitivas JCA exigidas no provedor atual (`HmacSHA256` e `AES/GCM/NoPadding`).
     */
    fun verifyPlatformCompatibility() {
        val sdkInt = runCatching { Build.VERSION.SDK_INT }.getOrDefault(0)
        // Em JVM pura de testes unitários, Build.VERSION.SDK_INT retorna 0;
        // em runtime Android real ou Robolectric deve ser >= 26 (Oreo).
        if (sdkInt in 1 until Build.VERSION_CODES.O) {
            throw CryptoException.CryptoProviderException("Versão Android abaixo do mínimo suportado (API 26).")
        }
        try {
            Mac.getInstance(CryptoConfig.PRF_ALGORITHM_HMAC_SHA256)
            Cipher.getInstance(CryptoConfig.CIPHER_ALGORITHM_AES_GCM)
        } catch (e: NoSuchAlgorithmException) {
            throw CryptoException.CryptoProviderException()
        } catch (e: GeneralSecurityException) {
            throw CryptoException.CryptoProviderException()
        }
    }

    fun generateSalt(sizeBytes: Int = CryptoConfig.DEFAULT_SALT_SIZE_BYTES): ByteArray {
        if (sizeBytes < CryptoConfig.MIN_SALT_SIZE_BYTES) {
            throw CryptoException.InvalidKdfParametersException("Tamanho de salt abaixo do mínimo seguro.")
        }
        val salt = ByteArray(sizeBytes)
        secureRandom.nextBytes(salt)
        return salt
    }

    fun generateSaltBase64(sizeBytes: Int = CryptoConfig.DEFAULT_SALT_SIZE_BYTES): String {
        val salt = generateSalt(sizeBytes)
        return try {
            encodeBase64(salt)
        } finally {
            wipe(salt)
        }
    }

    fun generateNonce(): ByteArray {
        val nonce = ByteArray(CryptoConfig.GCM_NONCE_SIZE_BYTES)
        secureRandom.nextBytes(nonce)
        return nonce
    }

    /**
     * Gera uma DEK aleatória de 256 bits (32 bytes) via SecureRandom.
     * O chamador deve limpar o array retornado com [wipe] quando não for mais necessário.
     */
    fun generateDek(): ByteArray {
        val dek = ByteArray(CryptoConfig.AES_KEY_SIZE_BYTES)
        secureRandom.nextBytes(dek)
        return dek
    }

    fun createKdfParams(
        iterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
        saltBytes: ByteArray = generateSalt(CryptoConfig.DEFAULT_SALT_SIZE_BYTES)
    ): KdfParams {
        val saltCopy = saltBytes.copyOf()
        return try {
            val params = KdfParams(
                kdfAlgorithm = CryptoConfig.KDF_ID_PBKDF2_HMAC_SHA256_UTF8,
                iterations = iterations,
                keyLengthBits = CryptoConfig.AES_KEY_SIZE_BITS,
                saltBase64 = encodeBase64(saltCopy)
            )
            validateKdfParams(params)
            params
        } finally {
            wipe(saltCopy)
        }
    }

    fun validateKdfParams(params: KdfParams) {
        val safeParams = requireNonNullObjectField<KdfParams>(params, "kdfParams")
        val kdfAlgorithm = requireNonNullStringField(safeParams.kdfAlgorithm, "kdfAlgorithm")
        val saltBase64 = requireNonNullStringField(safeParams.saltBase64, "saltBase64")

        if (kdfAlgorithm != CryptoConfig.KDF_ID_PBKDF2_HMAC_SHA256_UTF8) {
            throw CryptoException.InvalidKdfParametersException("Algoritmo KDF não suportado.")
        }
        validateIterations(safeParams.iterations)
        if (safeParams.keyLengthBits != CryptoConfig.AES_KEY_SIZE_BITS) {
            throw CryptoException.InvalidKdfParametersException("Tamanho de chave derivada inválido.")
        }
        val saltBytes = decodeBase64Strict(saltBase64)
        try {
            if (saltBytes.size < CryptoConfig.MIN_SALT_SIZE_BYTES) {
                throw CryptoException.InvalidKdfParametersException("Salt abaixo do tamanho mínimo exigido.")
            }
        } finally {
            wipe(saltBytes)
        }
    }

    fun validateAesGcmCiphertext(
        payload: AesGcmCiphertext,
        allowEmptyCiphertext: Boolean = true
    ) {
        val safePayload = requireNonNullObjectField<AesGcmCiphertext>(payload, "payload")
        val algorithm = requireNonNullStringField(safePayload.algorithm, "algorithm")
        val nonceBase64 = requireNonNullStringField(safePayload.nonceBase64, "nonceBase64")
        val ciphertextBase64 = requireNonNullStringField(safePayload.ciphertextBase64, "ciphertextBase64")
        val authTagBase64 = requireNonNullStringField(safePayload.authTagBase64, "authTagBase64")

        if (algorithm != CryptoConfig.CIPHER_ALGORITHM_AES_GCM) {
            throw CryptoException.InvalidCryptoInputException("Algoritmo de cifragem não suportado.")
        }
        val nonce = decodeBase64Strict(nonceBase64)
        val ciphertext = decodeBase64Strict(ciphertextBase64, allowEmpty = allowEmptyCiphertext)
        val tag = decodeBase64Strict(authTagBase64)
        try {
            if (nonce.size != CryptoConfig.GCM_NONCE_SIZE_BYTES) {
                throw CryptoException.InvalidCryptoInputException("Nonce com tamanho inválido.")
            }
            if (!allowEmptyCiphertext && ciphertext.isEmpty()) {
                throw CryptoException.InvalidCryptoInputException("Ciphertext obrigatório não pode ser vazio.")
            }
            if (tag.size != CryptoConfig.GCM_TAG_SIZE_BYTES) {
                throw CryptoException.InvalidCryptoInputException("Tag de autenticação com tamanho inválido.")
            }
        } finally {
            wipe(nonce, ciphertext, tag)
        }
    }

    fun validateProtectedDekEnvelope(envelope: ProtectedDekEnvelope) {
        val safeEnvelope = requireNonNullObjectField<ProtectedDekEnvelope>(envelope, "protectedDekEnvelope")
        val cipherAlgorithm = requireNonNullStringField(safeEnvelope.cipherAlgorithm, "cipherAlgorithm")
        val kdfParams = requireNonNullObjectField<KdfParams>(safeEnvelope.kdfParams, "kdfParams")
        val dekNonceBase64 = requireNonNullStringField(safeEnvelope.dekNonceBase64, "dekNonceBase64")
        val wrappedDekBase64 = requireNonNullStringField(safeEnvelope.wrappedDekBase64, "wrappedDekBase64")
        val dekAuthTagBase64 = requireNonNullStringField(safeEnvelope.dekAuthTagBase64, "dekAuthTagBase64")

        validateCryptoVersions(safeEnvelope.cryptoVersion, safeEnvelope.payloadSchemaVersion)
        if (cipherAlgorithm != CryptoConfig.CIPHER_ALGORITHM_AES_GCM) {
            throw CryptoException.InvalidCryptoInputException("Algoritmo de proteção da DEK não suportado.")
        }
        validateKdfParams(kdfParams)

        val dekNonce = decodeBase64Strict(dekNonceBase64)
        val wrappedDek = decodeBase64Strict(wrappedDekBase64, allowEmpty = false)
        val dekTag = decodeBase64Strict(dekAuthTagBase64)
        try {
            if (dekNonce.size != CryptoConfig.GCM_NONCE_SIZE_BYTES) {
                throw CryptoException.InvalidCryptoInputException("Nonce da DEK com tamanho inválido.")
            }
            if (wrappedDek.size != CryptoConfig.AES_KEY_SIZE_BYTES) {
                throw CryptoException.InvalidCryptoInputException("DEK envelopada com tamanho inválido.")
            }
            if (dekTag.size != CryptoConfig.GCM_TAG_SIZE_BYTES) {
                throw CryptoException.InvalidCryptoInputException("Tag de autenticação da DEK com tamanho inválido.")
            }
        } finally {
            wipe(dekNonce, wrappedDek, dekTag)
        }
    }

    fun validateEncryptedNoteEnvelope(envelope: EncryptedNoteEnvelope) {
        val safeEnvelope = requireNonNullObjectField<EncryptedNoteEnvelope>(envelope, "encryptedNoteEnvelope")
        // Garante presença de todos os campos String antes de reconstruir partes ou validar versões.
        requireNonNullStringField(safeEnvelope.algorithm, "algorithm")
        requireNonNullStringField(safeEnvelope.kdfId, "kdfId")
        requireNonNullStringField(safeEnvelope.saltBase64, "saltBase64")
        requireNonNullStringField(safeEnvelope.nonceBase64, "nonceBase64")
        requireNonNullStringField(safeEnvelope.ciphertextBase64, "ciphertextBase64")
        requireNonNullStringField(safeEnvelope.authTagBase64, "authTagBase64")
        requireNonNullStringField(safeEnvelope.wrappedDekBase64, "wrappedDekBase64")
        requireNonNullStringField(safeEnvelope.dekNonceBase64, "dekNonceBase64")
        requireNonNullStringField(safeEnvelope.dekAuthTagBase64, "dekAuthTagBase64")

        validateCryptoVersions(safeEnvelope.cryptoVersion, safeEnvelope.payloadSchemaVersion)
        validateProtectedDekEnvelope(safeEnvelope.toProtectedDekEnvelope())
        validateAesGcmCiphertext(safeEnvelope.toContentCiphertext(), allowEmptyCiphertext = true)
    }

    /**
     * Deriva uma KEK de 256 bits a partir da senha em `String` utilizando `PBKDF2-HMAC-SHA256-UTF8`.
     * Converte para `CharArray` interno e o limpa ao finalizar; o chamador assume posse do array retornado
     * e deve limpá-lo com [wipe].
     */
    fun deriveKek(password: String, params: KdfParams): ByteArray {
        val chars = password.toCharArray()
        return try {
            deriveKek(chars, params)
        } finally {
            wipeChars(chars)
        }
    }

    /**
     * Deriva uma KEK de 256 bits conforme RFC 8018 (`PBKDF2-HMAC-SHA256-UTF8`) com conversão explícita
     * e estrita de `CharArray` para UTF-8. Apenas lê [password] (o chamador mantém a responsabilidade
     * de limpá-lo com [wipeChars]); transfere ao chamador a posse do array retornado.
     */
    fun deriveKek(password: CharArray, params: KdfParams): ByteArray =
        deriveKekInternal(password = password, params = params, onKdfStart = null)

    internal fun deriveKekInternal(
        password: CharArray,
        params: KdfParams,
        onKdfStart: (() -> Unit)? = null
    ): ByteArray {
        verifyPlatformCompatibility()
        if (password.isEmpty()) {
            throw CryptoException.InvalidCryptoInputException("Senha vazia não é permitida.")
        }
        validateKdfParams(params)
        val utf8Password = encodeCharsToUtf8Strict(password)
        val salt = decodeBase64Strict(params.saltBase64)
        return try {
            derivePbkdf2HmacSha256Raw(
                passwordBytes = utf8Password,
                salt = salt,
                iterations = params.iterations,
                dkLenBytes = params.keyLengthBits / 8,
                onKdfStart = onKdfStart
            )
        } finally {
            wipe(utf8Password, salt)
        }
    }

    /**
     * Calcula o número de blocos PBKDF2 (`ceil(dkLenBytes / hLenBytes)`) em aritmética `Long`,
     * respeitando o limite normativo da RFC 8018 §5.2 (`dkLen <= (2^32 - 1) * hLen`) e impedindo
     * overflow silencioso de `Int`.
     */
    internal fun calculatePbkdf2BlockCount(dkLenBytes: Long, hLenBytes: Int): Int {
        if (hLenBytes <= 0) {
            throw CryptoException.CryptoProviderException()
        }
        if (dkLenBytes <= 0L) {
            throw CryptoException.InvalidKdfParametersException("Comprimento da chave derivada inválido.")
        }
        val rfcMaxDkLenBytes = 0xFFFF_FFFFL * hLenBytes.toLong()
        if (dkLenBytes > rfcMaxDkLenBytes) {
            throw CryptoException.InvalidKdfParametersException(
                "Comprimento da chave derivada excede o limite normativo da RFC 8018."
            )
        }
        val blockCountLong = ((dkLenBytes - 1L) / hLenBytes.toLong()) + 1L
        if (blockCountLong <= 0L || blockCountLong > Int.MAX_VALUE.toLong()) {
            throw CryptoException.InvalidKdfParametersException(
                "Número de blocos PBKDF2 excede o limite suportado."
            )
        }
        return blockCountLong.toInt()
    }

    /**
     * Implementação explícita de PBKDF2-HMAC-SHA256 conforme RFC 8018 §5.2 sobre `Mac("HmacSHA256")`.
     * Apenas lê [passwordBytes] e [salt]; limpa buffers internos (`u`, `t`, `intBlock`) e realiza
     * limpeza best-effort da chave HMAC ao finalizar. Em caso de exceção, limpa também o buffer de saída.
     */
    internal fun derivePbkdf2HmacSha256Raw(
        passwordBytes: ByteArray,
        salt: ByteArray,
        iterations: Int,
        dkLenBytes: Int,
        onKdfStart: (() -> Unit)? = null
    ): ByteArray {
        if (iterations <= 0 ||
            dkLenBytes <= 0 ||
            dkLenBytes > CryptoConfig.MAX_PBKDF2_DERIVED_KEY_BYTES
        ) {
            throw CryptoException.InvalidKdfParametersException("Parâmetros PBKDF2 inválidos.")
        }
        val mac = try {
            Mac.getInstance(CryptoConfig.PRF_ALGORITHM_HMAC_SHA256)
        } catch (_: NoSuchAlgorithmException) {
            throw CryptoException.CryptoProviderException()
        }
        val hLen = mac.macLength
        val blockCount = calculatePbkdf2BlockCount(dkLenBytes.toLong(), hLen)
        val macKey = SecretKeySpec(passwordBytes, CryptoConfig.PRF_ALGORITHM_HMAC_SHA256)
        try {
            mac.init(macKey)
        } catch (_: InvalidKeyException) {
            destroyKeyBestEffort(macKey)
            throw CryptoException.InvalidKdfParametersException()
        } catch (_: GeneralSecurityException) {
            destroyKeyBestEffort(macKey)
            throw CryptoException.CryptoProviderException()
        }

        val dk = ByteArray(dkLenBytes)
        val intBlock = ByteArray(4)
        val u = ByteArray(hLen)
        val t = ByteArray(hLen)
        var succeeded = false
        return try {
            onKdfStart?.invoke()
            var offset = 0
            for (blockIndex in 1..blockCount) {
                intBlock[0] = (blockIndex ushr 24).toByte()
                intBlock[1] = (blockIndex ushr 16).toByte()
                intBlock[2] = (blockIndex ushr 8).toByte()
                intBlock[3] = blockIndex.toByte()

                mac.update(salt)
                mac.update(intBlock)
                mac.doFinal(u, 0)
                System.arraycopy(u, 0, t, 0, hLen)

                for (iter in 2..iterations) {
                    mac.update(u, 0, hLen)
                    mac.doFinal(u, 0)
                    for (k in 0 until hLen) {
                        t[k] = (t[k].toInt() xor u[k].toInt()).toByte()
                    }
                }

                val toCopy = minOf(hLen, dkLenBytes - offset)
                System.arraycopy(t, 0, dk, offset, toCopy)
                offset += toCopy
            }
            succeeded = true
            dk
        } catch (_: GeneralSecurityException) {
            throw CryptoException.CryptoProviderException()
        } finally {
            if (!succeeded) {
                wipe(dk)
            }
            wipe(intBlock, u, t)
            destroyKeyBestEffort(macKey)
        }
    }

    /**
     * Codifica um `CharArray` UTF-16 diretamente em UTF-8 sem criar objetos `String` intermediários,
     * sem aplicar normalização Unicode e rejeitando surrogates UTF-16 isolados.
     */
    internal fun encodeCharsToUtf8Strict(chars: CharArray): ByteArray {
        if (chars.isEmpty()) return ByteArray(0)
        val buffer = ByteArray(chars.size * 3)
        var pos = 0
        var i = 0
        try {
            while (i < chars.size) {
                val c = chars[i]
                when {
                    c.code < 0x80 -> {
                        buffer[pos++] = c.code.toByte()
                        i++
                    }
                    c.code < 0x800 -> {
                        buffer[pos++] = (0xC0 or (c.code ushr 6)).toByte()
                        buffer[pos++] = (0x80 or (c.code and 0x3F)).toByte()
                        i++
                    }
                    Character.isHighSurrogate(c) -> {
                        if (i + 1 >= chars.size || !Character.isLowSurrogate(chars[i + 1])) {
                            throw CryptoException.InvalidCryptoInputException(
                                "Sequência UTF-16 inválida na senha (surrogate alto isolado)."
                            )
                        }
                        val codePoint = Character.toCodePoint(c, chars[i + 1])
                        buffer[pos++] = (0xF0 or (codePoint ushr 18)).toByte()
                        buffer[pos++] = (0x80 or ((codePoint ushr 12) and 0x3F)).toByte()
                        buffer[pos++] = (0x80 or ((codePoint ushr 6) and 0x3F)).toByte()
                        buffer[pos++] = (0x80 or (codePoint and 0x3F)).toByte()
                        i += 2
                    }
                    Character.isLowSurrogate(c) -> {
                        throw CryptoException.InvalidCryptoInputException(
                            "Sequência UTF-16 inválida na senha (surrogate baixo isolado)."
                        )
                    }
                    else -> {
                        buffer[pos++] = (0xE0 or (c.code ushr 12)).toByte()
                        buffer[pos++] = (0x80 or ((c.code ushr 6) and 0x3F)).toByte()
                        buffer[pos++] = (0x80 or (c.code and 0x3F)).toByte()
                        i++
                    }
                }
            }
            return buffer.copyOf(pos)
        } finally {
            wipe(buffer)
        }
    }

    /**
     * Serializa o contexto AAD com framing binário por comprimento (4 bytes big-endian + UTF-8),
     * garantindo determinismo absoluto e impossibilidade de colisão por delimitadores no noteId.
     */
    fun buildAad(context: AadContext): ByteArray {
        validateCryptoVersions(context.cryptoVersion, context.payloadSchemaVersion)
        if (context.noteId.isBlank()) {
            throw CryptoException.InvalidCryptoInputException("Identificador da nota inválido para AAD.")
        }
        if (context.algorithm != CryptoConfig.CIPHER_ALGORITHM_AES_GCM) {
            throw CryptoException.InvalidCryptoInputException("Algoritmo inválido para AAD.")
        }
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)
        dos.write(aadDomainHeader)
        dos.writeInt(context.cryptoVersion)
        dos.writeInt(context.payloadSchemaVersion)
        writeLengthPrefixedUtf8(dos, context.purpose.wireId)
        writeLengthPrefixedUtf8(dos, context.noteId)
        writeLengthPrefixedUtf8(dos, context.algorithm)
        if (context.kdfId != null) {
            dos.writeBoolean(true)
            writeLengthPrefixedUtf8(dos, context.kdfId)
        } else {
            dos.writeBoolean(false)
        }
        if (context.iterations != null) {
            dos.writeBoolean(true)
            dos.writeInt(context.iterations)
        } else {
            dos.writeBoolean(false)
        }
        dos.flush()
        return baos.toByteArray()
    }

    /**
     * Cifra [plaintext] com AES-256-GCM e AAD. Apenas lê [key], [plaintext] e [aad] (não modifica
     * nem limpa os arrays pertencentes ao chamador); limpa internamente `nonce`, `output`, `ciphertext`
     * e `tag` temporários em `finally`.
     */
    fun encryptAesGcm(
        key: ByteArray,
        plaintext: ByteArray,
        aad: ByteArray
    ): AesGcmCiphertext {
        verifyPlatformCompatibility()
        validateAesKey(key)
        val nonce = generateNonce()
        var keySpec: SecretKeySpec? = null
        return try {
            val cipher = Cipher.getInstance(CryptoConfig.CIPHER_ALGORITHM_AES_GCM)
            keySpec = SecretKeySpec(key, CryptoConfig.AES_ALGORITHM)
            val gcmSpec = GCMParameterSpec(CryptoConfig.GCM_TAG_SIZE_BITS, nonce)
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, gcmSpec)
            if (aad.isNotEmpty()) {
                cipher.updateAAD(aad)
            }
            val output = cipher.doFinal(plaintext)
            var ciphertext: ByteArray? = null
            var tag: ByteArray? = null
            try {
                if (output.size < CryptoConfig.GCM_TAG_SIZE_BYTES) {
                    throw CryptoException.CryptoProviderException()
                }
                val splitIndex = output.size - CryptoConfig.GCM_TAG_SIZE_BYTES
                ciphertext = output.copyOfRange(0, splitIndex)
                tag = output.copyOfRange(splitIndex, output.size)
                AesGcmCiphertext(
                    algorithm = CryptoConfig.CIPHER_ALGORITHM_AES_GCM,
                    nonceBase64 = encodeBase64(nonce),
                    ciphertextBase64 = encodeBase64(ciphertext),
                    authTagBase64 = encodeBase64(tag)
                )
            } finally {
                wipe(output, ciphertext, tag)
            }
        } catch (e: CryptoException) {
            throw e
        } catch (e: GeneralSecurityException) {
            throw CryptoException.CryptoProviderException()
        } finally {
            destroyKeyBestEffort(keySpec)
            wipe(nonce)
        }
    }

    /**
     * Decifra [payload] com AES-256-GCM verificando tag de 128 bits e [aad]. Apenas lê [key] e [aad];
     * limpa internamente `nonce`, `ciphertext`, `tag` e `combined` temporários em `finally`.
     * Transfere ao chamador a posse do plaintext retornado.
     */
    fun decryptAesGcm(
        key: ByteArray,
        payload: AesGcmCiphertext,
        aad: ByteArray
    ): ByteArray {
        verifyPlatformCompatibility()
        validateAesKey(key)
        validateAesGcmCiphertext(payload, allowEmptyCiphertext = true)
        val nonce = decodeBase64Strict(payload.nonceBase64)
        val ciphertext = decodeBase64Strict(payload.ciphertextBase64, allowEmpty = true)
        val tag = decodeBase64Strict(payload.authTagBase64)
        var combined: ByteArray? = null
        var keySpec: SecretKeySpec? = null
        return try {
            combined = ByteArray(ciphertext.size + tag.size)
            System.arraycopy(ciphertext, 0, combined, 0, ciphertext.size)
            System.arraycopy(tag, 0, combined, ciphertext.size, tag.size)

            val cipher = Cipher.getInstance(CryptoConfig.CIPHER_ALGORITHM_AES_GCM)
            keySpec = SecretKeySpec(key, CryptoConfig.AES_ALGORITHM)
            val gcmSpec = GCMParameterSpec(CryptoConfig.GCM_TAG_SIZE_BITS, nonce)
            cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec)
            if (aad.isNotEmpty()) {
                cipher.updateAAD(aad)
            }
            cipher.doFinal(combined)
        } catch (e: CryptoException) {
            throw e
        } catch (e: AEADBadTagException) {
            throw CryptoException.InvalidPasswordOrCorruptedDataException()
        } catch (e: GeneralSecurityException) {
            throw CryptoException.InvalidPasswordOrCorruptedDataException()
        } finally {
            destroyKeyBestEffort(keySpec)
            wipe(nonce, ciphertext, tag, combined)
        }
    }

    fun encryptTextWithDek(
        noteId: String,
        dek: ByteArray,
        plaintext: String,
        cryptoVersion: Int = CryptoConfig.CRYPTO_VERSION_V1,
        payloadSchemaVersion: Int = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1
    ): AesGcmCiphertext {
        val plainBytes = plaintext.toByteArray(Charsets.UTF_8)
        val aad = buildAad(
            AadContext(
                noteId = noteId,
                purpose = CryptoPurpose.NOTE_CONTENT,
                cryptoVersion = cryptoVersion,
                payloadSchemaVersion = payloadSchemaVersion
            )
        )
        return try {
            encryptAesGcm(dek, plainBytes, aad)
        } finally {
            wipe(plainBytes, aad)
        }
    }

    fun decryptTextWithDek(
        noteId: String,
        dek: ByteArray,
        ciphertext: AesGcmCiphertext,
        cryptoVersion: Int = CryptoConfig.CRYPTO_VERSION_V1,
        payloadSchemaVersion: Int = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1
    ): String {
        val aad = buildAad(
            AadContext(
                noteId = noteId,
                purpose = CryptoPurpose.NOTE_CONTENT,
                cryptoVersion = cryptoVersion,
                payloadSchemaVersion = payloadSchemaVersion
            )
        )
        val plainBytes = try {
            decryptAesGcm(dek, ciphertext, aad)
        } finally {
            wipe(aad)
        }
        return try {
            String(plainBytes, Charsets.UTF_8)
        } finally {
            wipe(plainBytes)
        }
    }

    fun wrapDekWithPassword(
        noteId: String,
        dek: ByteArray,
        password: String,
        iterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
        cryptoVersion: Int = CryptoConfig.CRYPTO_VERSION_V1,
        payloadSchemaVersion: Int = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1
    ): ProtectedDekEnvelope {
        val chars = password.toCharArray()
        return try {
            wrapDekWithPassword(noteId, dek, chars, iterations, cryptoVersion, payloadSchemaVersion)
        } finally {
            wipeChars(chars)
        }
    }

    /**
     * Protege a DEK usando KEK derivada da senha. Apenas lê [dek] e [password] (o chamador mantém
     * responsabilidade de limpá-los); valida entradas e constrói AAD antes da PBKDF2 e limpa `kek`
     * e `aad` em `finally`.
     */
    fun wrapDekWithPassword(
        noteId: String,
        dek: ByteArray,
        password: CharArray,
        iterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
        cryptoVersion: Int = CryptoConfig.CRYPTO_VERSION_V1,
        payloadSchemaVersion: Int = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1
    ): ProtectedDekEnvelope = wrapDekWithPasswordInternal(
        noteId = noteId,
        dek = dek,
        password = password,
        iterations = iterations,
        cryptoVersion = cryptoVersion,
        payloadSchemaVersion = payloadSchemaVersion,
        onKdfStart = null
    )

    internal fun wrapDekWithPasswordInternal(
        noteId: String,
        dek: ByteArray,
        password: CharArray,
        iterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
        cryptoVersion: Int = CryptoConfig.CRYPTO_VERSION_V1,
        payloadSchemaVersion: Int = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1,
        onKdfStart: (() -> Unit)? = null
    ): ProtectedDekEnvelope {
        verifyPlatformCompatibility()
        validateCryptoVersions(cryptoVersion, payloadSchemaVersion)
        if (password.isEmpty()) {
            throw CryptoException.InvalidCryptoInputException("Senha vazia não é permitida.")
        }
        validateAesKey(dek)
        validateIterations(iterations)
        // Rejeita rapidamente senha com UTF-16 malformado antes de gerar salt ou montar AAD.
        wipe(encodeCharsToUtf8Strict(password))

        val aad = buildAad(
            AadContext(
                noteId = noteId,
                purpose = CryptoPurpose.DEK_WRAP,
                cryptoVersion = cryptoVersion,
                payloadSchemaVersion = payloadSchemaVersion,
                algorithm = CryptoConfig.CIPHER_ALGORITHM_AES_GCM,
                kdfId = CryptoConfig.KDF_ID_PBKDF2_HMAC_SHA256_UTF8,
                iterations = iterations
            )
        )
        var params: KdfParams? = null
        var kek: ByteArray? = null
        return try {
            params = createKdfParams(iterations = iterations)
            kek = deriveKekInternal(password, params, onKdfStart = onKdfStart)
            val wrapped = encryptAesGcm(kek, dek, aad)
            ProtectedDekEnvelope(
                cryptoVersion = cryptoVersion,
                payloadSchemaVersion = payloadSchemaVersion,
                cipherAlgorithm = wrapped.algorithm,
                kdfParams = params,
                dekNonceBase64 = wrapped.nonceBase64,
                wrappedDekBase64 = wrapped.ciphertextBase64,
                dekAuthTagBase64 = wrapped.authTagBase64
            )
        } finally {
            wipe(kek, aad)
        }
    }

    fun unwrapDekWithPassword(
        noteId: String,
        envelope: ProtectedDekEnvelope,
        password: String
    ): ByteArray {
        val chars = password.toCharArray()
        return try {
            unwrapDekWithPassword(noteId, envelope, chars)
        } finally {
            wipeChars(chars)
        }
    }

    fun unwrapDekWithPassword(
        noteId: String,
        envelope: ProtectedDekEnvelope,
        password: CharArray
    ): ByteArray = unwrapDekWithPasswordInternal(
        noteId = noteId,
        envelope = envelope,
        password = password,
        onKdfStart = null
    )

    internal fun unwrapDekWithPasswordInternal(
        noteId: String,
        envelope: ProtectedDekEnvelope,
        password: CharArray,
        onKdfStart: (() -> Unit)? = null
    ): ByteArray {
        verifyPlatformCompatibility()
        if (password.isEmpty()) {
            throw CryptoException.InvalidCryptoInputException("Senha vazia não é permitida.")
        }
        validateProtectedDekEnvelope(envelope)

        val aad = buildAad(
            AadContext(
                noteId = noteId,
                purpose = CryptoPurpose.DEK_WRAP,
                cryptoVersion = envelope.cryptoVersion,
                payloadSchemaVersion = envelope.payloadSchemaVersion,
                algorithm = envelope.cipherAlgorithm,
                kdfId = envelope.kdfParams.kdfAlgorithm,
                iterations = envelope.kdfParams.iterations
            )
        )
        var kek: ByteArray? = null
        return try {
            kek = deriveKekInternal(password, envelope.kdfParams, onKdfStart = onKdfStart)
            val dekBytes = decryptAesGcm(
                key = kek,
                payload = AesGcmCiphertext(
                    algorithm = envelope.cipherAlgorithm,
                    nonceBase64 = envelope.dekNonceBase64,
                    ciphertextBase64 = envelope.wrappedDekBase64,
                    authTagBase64 = envelope.dekAuthTagBase64
                ),
                aad = aad
            )
            if (dekBytes.size != CryptoConfig.AES_KEY_SIZE_BYTES) {
                wipe(dekBytes)
                throw CryptoException.InvalidPasswordOrCorruptedDataException()
            }
            dekBytes
        } finally {
            wipe(kek, aad)
        }
    }

    /**
     * Cifra uma nota completa gerando uma DEK exclusiva, cifrando o conteúdo com a DEK
     * e protegendo a DEK com a KEK derivada da senha.
     */
    fun encryptNoteWithPassword(
        noteId: String,
        plaintext: String,
        password: String,
        iterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS
    ): EncryptedNoteEnvelope {
        val chars = password.toCharArray()
        return try {
            encryptNoteWithPassword(noteId, plaintext, chars, iterations)
        } finally {
            wipeChars(chars)
        }
    }

    fun encryptNoteWithPassword(
        noteId: String,
        plaintext: String,
        password: CharArray,
        iterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS
    ): EncryptedNoteEnvelope = encryptNoteWithPasswordInternal(
        noteId = noteId,
        plaintext = plaintext,
        password = password,
        iterations = iterations,
        onKdfStart = null
    )

    internal fun encryptNoteWithPasswordInternal(
        noteId: String,
        plaintext: String,
        password: CharArray,
        iterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
        onKdfStart: (() -> Unit)? = null
    ): EncryptedNoteEnvelope {
        val dek = generateDek()
        return try {
            val dekEnvelope = wrapDekWithPasswordInternal(
                noteId = noteId,
                dek = dek,
                password = password,
                iterations = iterations,
                cryptoVersion = CryptoConfig.CRYPTO_VERSION_V1,
                payloadSchemaVersion = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1,
                onKdfStart = onKdfStart
            )
            val contentCiphertext = encryptTextWithDek(
                noteId = noteId,
                dek = dek,
                plaintext = plaintext,
                cryptoVersion = CryptoConfig.CRYPTO_VERSION_V1,
                payloadSchemaVersion = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1
            )
            EncryptedNoteEnvelope.fromParts(dekEnvelope, contentCiphertext)
        } finally {
            wipe(dek)
        }
    }

    fun decryptNoteWithPassword(
        noteId: String,
        envelope: EncryptedNoteEnvelope,
        password: String
    ): String {
        val chars = password.toCharArray()
        return try {
            decryptNoteWithPassword(noteId, envelope, chars)
        } finally {
            wipeChars(chars)
        }
    }

    fun decryptNoteWithPassword(
        noteId: String,
        envelope: EncryptedNoteEnvelope,
        password: CharArray
    ): String = decryptNoteWithPasswordInternal(
        noteId = noteId,
        envelope = envelope,
        password = password,
        onKdfStart = null
    )

    internal fun decryptNoteWithPasswordInternal(
        noteId: String,
        envelope: EncryptedNoteEnvelope,
        password: CharArray,
        onKdfStart: (() -> Unit)? = null
    ): String {
        validateEncryptedNoteEnvelope(envelope)
        val dek = unwrapDekWithPasswordInternal(
            noteId = noteId,
            envelope = envelope.toProtectedDekEnvelope(),
            password = password,
            onKdfStart = onKdfStart
        )
        return try {
            decryptTextWithDek(
                noteId = noteId,
                dek = dek,
                ciphertext = envelope.toContentCiphertext(),
                cryptoVersion = envelope.cryptoVersion,
                payloadSchemaVersion = envelope.payloadSchemaVersion
            )
        } finally {
            wipe(dek)
        }
    }

    /**
     * Troca a senha do envelope sem re-criptografar o conteúdo cifrado da nota.
     */
    fun rewrapEnvelopePassword(
        noteId: String,
        envelope: EncryptedNoteEnvelope,
        currentPassword: String,
        newPassword: String,
        newIterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS
    ): EncryptedNoteEnvelope {
        val curChars = currentPassword.toCharArray()
        val newChars = newPassword.toCharArray()
        return try {
            rewrapEnvelopePassword(noteId, envelope, curChars, newChars, newIterations)
        } finally {
            wipeChars(curChars, newChars)
        }
    }

    fun rewrapEnvelopePassword(
        noteId: String,
        envelope: EncryptedNoteEnvelope,
        currentPassword: CharArray,
        newPassword: CharArray,
        newIterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS
    ): EncryptedNoteEnvelope = rewrapEnvelopePasswordInternal(
        noteId = noteId,
        envelope = envelope,
        currentPassword = currentPassword,
        newPassword = newPassword,
        newIterations = newIterations,
        onKdfStart = null
    )

    internal fun rewrapEnvelopePasswordInternal(
        noteId: String,
        envelope: EncryptedNoteEnvelope,
        currentPassword: CharArray,
        newPassword: CharArray,
        newIterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
        onKdfStart: (() -> Unit)? = null
    ): EncryptedNoteEnvelope {
        if (newPassword.isEmpty()) {
            throw CryptoException.InvalidCryptoInputException("Nova senha vazia não é permitida.")
        }
        validateIterations(newIterations)
        wipe(encodeCharsToUtf8Strict(newPassword))
        validateEncryptedNoteEnvelope(envelope)
        val dek = unwrapDekWithPasswordInternal(
            noteId = noteId,
            envelope = envelope.toProtectedDekEnvelope(),
            password = currentPassword,
            onKdfStart = onKdfStart
        )
        return try {
            val nextDekEnvelope = wrapDekWithPasswordInternal(
                noteId = noteId,
                dek = dek,
                password = newPassword,
                iterations = newIterations,
                cryptoVersion = envelope.cryptoVersion,
                payloadSchemaVersion = envelope.payloadSchemaVersion,
                onKdfStart = onKdfStart
            )
            EncryptedNoteEnvelope.fromParts(nextDekEnvelope, envelope.toContentCiphertext())
        } finally {
            wipe(dek)
        }
    }

    fun toJson(params: KdfParams): String {
        validateKdfParams(params)
        return strictGson.toJson(params)
    }

    fun toJson(ciphertext: AesGcmCiphertext, allowEmptyCiphertext: Boolean = true): String {
        validateAesGcmCiphertext(ciphertext, allowEmptyCiphertext = allowEmptyCiphertext)
        return strictGson.toJson(ciphertext)
    }

    fun toJson(envelope: ProtectedDekEnvelope): String {
        validateProtectedDekEnvelope(envelope)
        return strictGson.toJson(envelope)
    }

    fun toJson(envelope: EncryptedNoteEnvelope): String {
        validateEncryptedNoteEnvelope(envelope)
        return strictGson.toJson(envelope)
    }

    fun parseKdfParamsJson(json: String): KdfParams {
        val obj = parseJsonObjectStrict(json)
        return parseKdfParamsObject(obj).also(::validateKdfParams)
    }

    fun parseAesGcmCiphertextJson(
        json: String,
        allowEmptyCiphertext: Boolean = true
    ): AesGcmCiphertext {
        val obj = parseJsonObjectStrict(json)
        rejectUnknownKeys(obj, aesGcmCiphertextAllowedKeys, "AesGcmCiphertext")
        val payload = AesGcmCiphertext(
            algorithm = requireJsonString(obj, "algorithm"),
            nonceBase64 = requireJsonString(obj, "nonceBase64"),
            ciphertextBase64 = requireJsonString(obj, "ciphertextBase64"),
            authTagBase64 = requireJsonString(obj, "authTagBase64")
        )
        validateAesGcmCiphertext(payload, allowEmptyCiphertext = allowEmptyCiphertext)
        return payload
    }

    fun parseProtectedDekEnvelopeJson(json: String): ProtectedDekEnvelope {
        val obj = parseJsonObjectStrict(json)
        rejectUnknownKeys(obj, protectedDekEnvelopeAllowedKeys, "ProtectedDekEnvelope")
        val envelope = ProtectedDekEnvelope(
            cryptoVersion = requireJsonInt(obj, "cryptoVersion"),
            payloadSchemaVersion = requireJsonInt(obj, "payloadSchemaVersion"),
            cipherAlgorithm = requireJsonString(obj, "cipherAlgorithm"),
            kdfParams = parseKdfParamsObject(requireJsonObjectField(obj, "kdfParams")),
            dekNonceBase64 = requireJsonString(obj, "dekNonceBase64"),
            wrappedDekBase64 = requireJsonString(obj, "wrappedDekBase64"),
            dekAuthTagBase64 = requireJsonString(obj, "dekAuthTagBase64")
        )
        validateProtectedDekEnvelope(envelope)
        return envelope
    }

    fun parseEncryptedNoteEnvelopeJson(json: String): EncryptedNoteEnvelope {
        val obj = parseJsonObjectStrict(json)
        rejectUnknownKeys(obj, encryptedNoteEnvelopeAllowedKeys, "EncryptedNoteEnvelope")
        val envelope = EncryptedNoteEnvelope(
            cryptoVersion = requireJsonInt(obj, "cryptoVersion"),
            payloadSchemaVersion = requireJsonInt(obj, "payloadSchemaVersion"),
            algorithm = requireJsonString(obj, "algorithm"),
            kdfId = requireJsonString(obj, "kdfId"),
            iterations = requireJsonInt(obj, "iterations"),
            saltBase64 = requireJsonString(obj, "saltBase64"),
            nonceBase64 = requireJsonString(obj, "nonceBase64"),
            ciphertextBase64 = requireJsonString(obj, "ciphertextBase64"),
            authTagBase64 = requireJsonString(obj, "authTagBase64"),
            wrappedDekBase64 = requireJsonString(obj, "wrappedDekBase64"),
            dekNonceBase64 = requireJsonString(obj, "dekNonceBase64"),
            dekAuthTagBase64 = requireJsonString(obj, "dekAuthTagBase64")
        )
        validateEncryptedNoteEnvelope(envelope)
        return envelope
    }

    fun wipe(vararg arrays: ByteArray?) {
        for (arr in arrays) {
            arr?.fill(0)
        }
    }

    fun wipeChars(vararg arrays: CharArray?) {
        for (arr in arrays) {
            arr?.fill('\u0000')
        }
    }

    private fun destroyKeyBestEffort(key: Any?) {
        if (key is Destroyable) {
            try {
                if (!key.isDestroyed) {
                    key.destroy()
                }
            } catch (_: DestroyFailedException) {
                // Alguns provedores JCA (como SecretKeySpec em certas versões) não suportam destroy().
            } catch (_: UnsupportedOperationException) {
                // Limpeza best-effort: nunca falhar o fluxo por limitação do provedor.
            }
        }
    }

    private fun validateIterations(iterations: Int) {
        if (iterations < CryptoConfig.MIN_PBKDF2_ITERATIONS ||
            iterations > CryptoConfig.MAX_PBKDF2_ITERATIONS
        ) {
            throw CryptoException.InvalidKdfParametersException("Número de iterações fora do intervalo permitido.")
        }
    }

    private fun validateCryptoVersions(cryptoVersion: Int, payloadSchemaVersion: Int) {
        if (cryptoVersion != CryptoConfig.CRYPTO_VERSION_V1) {
            throw CryptoException.UnsupportedCryptoVersionException()
        }
        if (payloadSchemaVersion != CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1) {
            throw CryptoException.UnsupportedCryptoVersionException("Versão de esquema do payload não suportada.")
        }
    }

    private fun validateAesKey(key: ByteArray) {
        if (key.size != CryptoConfig.AES_KEY_SIZE_BYTES) {
            throw CryptoException.InvalidCryptoInputException("Chave AES deve possuir exatamente 256 bits (32 bytes).")
        }
    }

    private fun parseKdfParamsObject(obj: JsonObject): KdfParams {
        rejectUnknownKeys(obj, kdfParamsAllowedKeys, "KdfParams")
        return KdfParams(
            kdfAlgorithm = requireJsonString(obj, "kdfAlgorithm"),
            iterations = requireJsonInt(obj, "iterations"),
            keyLengthBits = requireJsonInt(obj, "keyLengthBits"),
            saltBase64 = requireJsonString(obj, "saltBase64")
        )
    }

    private fun rejectUnknownKeys(obj: JsonObject, allowedKeys: Set<String>, contextName: String) {
        for (key in obj.keySet()) {
            if (key !in allowedKeys) {
                throw CryptoException.InvalidCryptoInputException(
                    "Campo não reconhecido no JSON ($contextName): $key."
                )
            }
        }
    }

    private fun parseJsonObjectStrict(json: String): JsonObject {
        val safeJson = requireNonNullStringField(json, "json")
        if (safeJson.isBlank()) {
            throw CryptoException.InvalidCryptoInputException("JSON criptográfico vazio.")
        }
        val reader = JsonReader(StringReader(safeJson)).apply {
            strictness = Strictness.STRICT
        }
        val element = try {
            JsonParser.parseReader(reader)
        } catch (_: JsonParseException) {
            throw CryptoException.InvalidCryptoInputException("JSON criptográfico malformado.")
        } catch (_: MalformedJsonException) {
            throw CryptoException.InvalidCryptoInputException("JSON criptográfico malformado.")
        } catch (_: IOException) {
            throw CryptoException.InvalidCryptoInputException("Falha ao ler JSON criptográfico.")
        }
        if (!element.isJsonObject) {
            throw CryptoException.InvalidCryptoInputException("Estrutura JSON criptográfica deve ser um objeto.")
        }
        try {
            if (reader.peek() != JsonToken.END_DOCUMENT) {
                throw CryptoException.InvalidCryptoInputException("JSON criptográfico contém dados extras após o objeto.")
            }
        } catch (_: MalformedJsonException) {
            throw CryptoException.InvalidCryptoInputException("JSON criptográfico malformado.")
        } catch (_: IOException) {
            throw CryptoException.InvalidCryptoInputException("Falha ao ler JSON criptográfico.")
        }
        return element.asJsonObject
    }

    private fun requireJsonString(obj: JsonObject, key: String): String {
        if (!obj.has(key)) {
            throw CryptoException.InvalidCryptoInputException("Campo obrigatório ausente no JSON: $key.")
        }
        val el = obj.get(key)
        if (el == null || el.isJsonNull || !el.isJsonPrimitive || !el.asJsonPrimitive.isString) {
            throw CryptoException.InvalidCryptoInputException("Campo textual inválido ou nulo no JSON: $key.")
        }
        return el.asString
    }

    private fun requireJsonInt(obj: JsonObject, key: String): Int {
        if (!obj.has(key)) {
            throw CryptoException.InvalidCryptoInputException("Campo obrigatório ausente no JSON: $key.")
        }
        val el = obj.get(key)
        if (el == null || el.isJsonNull || !el.isJsonPrimitive) {
            throw CryptoException.InvalidCryptoInputException("Campo numérico inválido ou nulo no JSON: $key.")
        }
        val prim = el.asJsonPrimitive
        if (!prim.isNumber) {
            throw CryptoException.InvalidCryptoInputException("Campo numérico inválido no JSON: $key.")
        }
        return prim.asString.toIntOrNull()
            ?: throw CryptoException.InvalidCryptoInputException("Campo inteiro inválido no JSON: $key.")
    }

    private fun requireJsonObjectField(obj: JsonObject, key: String): JsonObject {
        if (!obj.has(key)) {
            throw CryptoException.InvalidCryptoInputException("Objeto obrigatório ausente no JSON: $key.")
        }
        val el = obj.get(key)
        if (el == null || el.isJsonNull || !el.isJsonObject) {
            throw CryptoException.InvalidCryptoInputException("Objeto inválido ou nulo no JSON: $key.")
        }
        return el.asJsonObject
    }

    private fun writeLengthPrefixedUtf8(dos: DataOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        dos.writeInt(bytes.size)
        dos.write(bytes)
    }

    private fun encodeBase64(bytes: ByteArray): String =
        Base64.getEncoder().encodeToString(bytes)

    private fun decodeBase64Strict(encoded: String, allowEmpty: Boolean = false): ByteArray {
        val safeEncoded = requireNonNullStringField(encoded, "base64")
        if (safeEncoded.isEmpty()) {
            if (allowEmpty) return ByteArray(0)
            throw CryptoException.InvalidCryptoInputException("Entrada Base64 vazia.")
        }
        if (safeEncoded.isBlank()) {
            throw CryptoException.InvalidCryptoInputException("Entrada Base64 vazia.")
        }
        return try {
            Base64.getDecoder().decode(safeEncoded)
        } catch (_: IllegalArgumentException) {
            throw CryptoException.InvalidCryptoInputException("Entrada Base64 malformada.")
        }
    }
}
