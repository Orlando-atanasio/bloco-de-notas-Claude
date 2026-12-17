package com.example.utils

/**
 * Parâmetros e constantes centralizadas do núcleo criptográfico do AnoteVocê.
 * Compatível nativamente com Android API 26+ (minSdk = 26).
 */
object CryptoConfig {
    const val CRYPTO_VERSION_V1: Int = 1
    const val PAYLOAD_SCHEMA_VERSION_V1: Int = 1

    const val CIPHER_ALGORITHM_AES_GCM: String = "AES/GCM/NoPadding"
    const val AES_ALGORITHM: String = "AES"
    const val PRF_ALGORITHM_HMAC_SHA256: String = "HmacSHA256"
    const val KDF_ID_PBKDF2_HMAC_SHA256_UTF8: String = "PBKDF2-HMAC-SHA256-UTF8"

    const val AES_KEY_SIZE_BITS: Int = 256
    const val AES_KEY_SIZE_BYTES: Int = 32

    const val GCM_NONCE_SIZE_BYTES: Int = 12 // 96 bits (padrão recomendado para AES-GCM)
    const val GCM_TAG_SIZE_BITS: Int = 128 // 128 bits
    const val GCM_TAG_SIZE_BYTES: Int = 16

    const val MIN_SALT_SIZE_BYTES: Int = 16 // 128 bits
    const val DEFAULT_SALT_SIZE_BYTES: Int = 16

    // OWASP Password Storage Cheat Sheet: 600.000 iterações para PBKDF2-HMAC-SHA256 (mínimo aceito: 210.000)
    const val MIN_PBKDF2_ITERATIONS: Int = 210_000
    const val DEFAULT_PBKDF2_ITERATIONS: Int = 600_000
    const val MAX_PBKDF2_ITERATIONS: Int = 5_000_000

    // Limite defensivo prático para comprimento de chave derivada na rotina interna PBKDF2-HMAC-SHA256
    const val MAX_PBKDF2_DERIVED_KEY_BYTES: Int = 1024
}

/**
 * Separação explícita de domínio/finalidade para dados autenticados adicionais (AAD).
 */
enum class CryptoPurpose(val wireId: String) {
    NOTE_CONTENT("note_content"),
    DEK_WRAP("dek_wrap")
}

/**
 * Contexto estruturado e determinístico para cálculo de AAD.
 */
data class AadContext(
    val noteId: String,
    val purpose: CryptoPurpose,
    val cryptoVersion: Int = CryptoConfig.CRYPTO_VERSION_V1,
    val payloadSchemaVersion: Int = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1,
    val algorithm: String = CryptoConfig.CIPHER_ALGORITHM_AES_GCM,
    val kdfId: String? = null,
    val iterations: Int? = null
)

/**
 * Parâmetros explicitamente versionados para derivação da KEK via PBKDF2-HMAC-SHA256 com UTF-8 explícito.
 */
data class KdfParams(
    val kdfAlgorithm: String = CryptoConfig.KDF_ID_PBKDF2_HMAC_SHA256_UTF8,
    val iterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
    val keyLengthBits: Int = CryptoConfig.AES_KEY_SIZE_BITS,
    val saltBase64: String
)

/**
 * Resultado autenticado de cifragem AES-256-GCM (serializável para armazenamento/backup futuro).
 */
data class AesGcmCiphertext(
    val algorithm: String = CryptoConfig.CIPHER_ALGORITHM_AES_GCM,
    val nonceBase64: String,
    val ciphertextBase64: String,
    val authTagBase64: String
)

/**
 * Envelope versionado da DEK protegida pela KEK derivada da senha.
 * Na versão V1, exige exclusivamente chave AES de 256 bits (`CryptoConfig.AES_KEY_SIZE_BITS`).
 */
data class ProtectedDekEnvelope(
    val cryptoVersion: Int = CryptoConfig.CRYPTO_VERSION_V1,
    val payloadSchemaVersion: Int = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1,
    val cipherAlgorithm: String = CryptoConfig.CIPHER_ALGORITHM_AES_GCM,
    val kdfParams: KdfParams,
    val dekNonceBase64: String,
    val wrappedDekBase64: String,
    val dekAuthTagBase64: String
)

/**
 * Estrutura versionada completa contendo material criptográfico de conteúdo + envelope da DEK.
 * Projetada para serialização futura sem dependência de constantes globais implícitas.
 *
 * Política V1: o formato V1 (`cryptoVersion = 1`, `payloadSchemaVersion = 1`) fixa o uso exclusivo
 * de chaves AES de 256 bits (`CryptoConfig.AES_KEY_SIZE_BITS`) tanto para KEK quanto para DEK,
 * com derivação `PBKDF2-HMAC-SHA256-UTF8`; por compatibilidade do formato V1, não há campo
 * `keyLengthBits` separado nesta estrutura e qualquer versão ou KDF diferente é rejeitado antes
 * de reconstruir `ProtectedDekEnvelope`.
 */
data class EncryptedNoteEnvelope(
    val cryptoVersion: Int = CryptoConfig.CRYPTO_VERSION_V1,
    val payloadSchemaVersion: Int = CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1,
    val algorithm: String = CryptoConfig.CIPHER_ALGORITHM_AES_GCM,
    val kdfId: String = CryptoConfig.KDF_ID_PBKDF2_HMAC_SHA256_UTF8,
    val iterations: Int = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS,
    val saltBase64: String,
    val nonceBase64: String,
    val ciphertextBase64: String,
    val authTagBase64: String,
    val wrappedDekBase64: String,
    val dekNonceBase64: String,
    val dekAuthTagBase64: String
) {
    /**
     * Reconstrói o envelope da DEK garantindo versão V1 compatível (AES-256 obrigatório)
     * e proteção contra campos nulos eventualmente injetados por desserialização reflexiva.
     */
    fun toProtectedDekEnvelope(): ProtectedDekEnvelope {
        if (cryptoVersion != CryptoConfig.CRYPTO_VERSION_V1) {
            throw CryptoException.UnsupportedCryptoVersionException()
        }
        if (payloadSchemaVersion != CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1) {
            throw CryptoException.UnsupportedCryptoVersionException("Versão de esquema do payload não suportada.")
        }
        val safeAlgorithm = requireNonNullStringField(algorithm, "algorithm")
        val safeKdfId = requireNonNullStringField(kdfId, "kdfId")
        val safeSalt = requireNonNullStringField(saltBase64, "saltBase64")
        val safeDekNonce = requireNonNullStringField(dekNonceBase64, "dekNonceBase64")
        val safeWrappedDek = requireNonNullStringField(wrappedDekBase64, "wrappedDekBase64")
        val safeDekAuthTag = requireNonNullStringField(dekAuthTagBase64, "dekAuthTagBase64")
        return ProtectedDekEnvelope(
            cryptoVersion = cryptoVersion,
            payloadSchemaVersion = payloadSchemaVersion,
            cipherAlgorithm = safeAlgorithm,
            kdfParams = KdfParams(
                kdfAlgorithm = safeKdfId,
                iterations = iterations,
                keyLengthBits = CryptoConfig.AES_KEY_SIZE_BITS,
                saltBase64 = safeSalt
            ),
            dekNonceBase64 = safeDekNonce,
            wrappedDekBase64 = safeWrappedDek,
            dekAuthTagBase64 = safeDekAuthTag
        )
    }

    fun toContentCiphertext(): AesGcmCiphertext = AesGcmCiphertext(
        algorithm = requireNonNullStringField(algorithm, "algorithm"),
        nonceBase64 = requireNonNullStringField(nonceBase64, "nonceBase64"),
        ciphertextBase64 = requireNonNullStringField(ciphertextBase64, "ciphertextBase64"),
        authTagBase64 = requireNonNullStringField(authTagBase64, "authTagBase64")
    )

    companion object {
        fun fromParts(
            dekEnvelope: ProtectedDekEnvelope,
            contentCiphertext: AesGcmCiphertext
        ): EncryptedNoteEnvelope {
            if (dekEnvelope.cryptoVersion != CryptoConfig.CRYPTO_VERSION_V1) {
                throw CryptoException.UnsupportedCryptoVersionException()
            }
            if (dekEnvelope.payloadSchemaVersion != CryptoConfig.PAYLOAD_SCHEMA_VERSION_V1) {
                throw CryptoException.UnsupportedCryptoVersionException("Versão de esquema do payload não suportada.")
            }
            val safeKdfParams = requireNonNullObjectField<KdfParams>(dekEnvelope.kdfParams, "kdfParams")
            if (safeKdfParams.keyLengthBits != CryptoConfig.AES_KEY_SIZE_BITS) {
                throw CryptoException.InvalidKdfParametersException("Versão V1 exige chave de exatamente 256 bits.")
            }
            val safeContentAlg = requireNonNullStringField(contentCiphertext.algorithm, "algorithm")
            val safeDekAlg = requireNonNullStringField(dekEnvelope.cipherAlgorithm, "cipherAlgorithm")
            if (safeContentAlg != safeDekAlg) {
                throw CryptoException.InvalidCryptoInputException("Algoritmos incompatíveis entre conteúdo e envelope da DEK.")
            }
            return EncryptedNoteEnvelope(
                cryptoVersion = dekEnvelope.cryptoVersion,
                payloadSchemaVersion = dekEnvelope.payloadSchemaVersion,
                algorithm = safeContentAlg,
                kdfId = requireNonNullStringField(safeKdfParams.kdfAlgorithm, "kdfAlgorithm"),
                iterations = safeKdfParams.iterations,
                saltBase64 = requireNonNullStringField(safeKdfParams.saltBase64, "saltBase64"),
                nonceBase64 = requireNonNullStringField(contentCiphertext.nonceBase64, "nonceBase64"),
                ciphertextBase64 = requireNonNullStringField(contentCiphertext.ciphertextBase64, "ciphertextBase64"),
                authTagBase64 = requireNonNullStringField(contentCiphertext.authTagBase64, "authTagBase64"),
                wrappedDekBase64 = requireNonNullStringField(dekEnvelope.wrappedDekBase64, "wrappedDekBase64"),
                dekNonceBase64 = requireNonNullStringField(dekEnvelope.dekNonceBase64, "dekNonceBase64"),
                dekAuthTagBase64 = requireNonNullStringField(dekEnvelope.dekAuthTagBase64, "dekAuthTagBase64")
            )
        }
    }
}

internal fun requireNonNullStringField(value: Any?, fieldName: String): String {
    if (value == null || value !is String) {
        throw CryptoException.InvalidCryptoInputException("Campo obrigatório ausente ou nulo: $fieldName.")
    }
    return value
}

internal inline fun <reified T : Any> requireNonNullObjectField(value: Any?, fieldName: String): T {
    if (value == null || value !is T) {
        throw CryptoException.InvalidCryptoInputException("Campo obrigatório ausente ou nulo: $fieldName.")
    }
    return value
}

/**
 * Exceções controladas do núcleo criptográfico sem vazamento de dados sensíveis nas mensagens.
 */
sealed class CryptoException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    class InvalidPasswordOrCorruptedDataException(
        message: String = "Falha de autenticação ao desproteger os dados."
    ) : CryptoException(message, null)

    class UnsupportedCryptoVersionException(
        message: String = "Versão criptográfica não suportada."
    ) : CryptoException(message, null)

    class InvalidKdfParametersException(
        message: String = "Parâmetros de derivação de chave inválidos."
    ) : CryptoException(message, null)

    class InvalidCryptoInputException(
        message: String = "Parâmetros criptográficos inválidos."
    ) : CryptoException(message, null)

    class CryptoProviderException(
        message: String = "Provedor criptográfico indisponível."
    ) : CryptoException(message, null)
}
