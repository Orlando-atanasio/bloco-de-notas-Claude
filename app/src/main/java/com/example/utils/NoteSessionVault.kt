package com.example.utils

import androidx.annotation.VisibleForTesting
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.withLock

/**
 * Exceção lançada quando se tenta usar uma sessão criptográfica inexistente ou já invalidada
 * (por [NoteSessionVault.invalidateSession] ou [NoteSessionVault.invalidateAll]) enquanto a
 * instância do cofre permanece aberta e reutilizável.
 * Não expõe `noteId` nem material de chave na mensagem.
 */
class NoteSessionClosedException(
    message: String = "Sessão criptográfica inexistente ou encerrada."
) : CryptoException(message, null)

/**
 * Exceção lançada quando se tenta registrar uma sessão ou acessar uma DEK em uma instância de
 * [NoteSessionVault] já encerrada definitivamente via [NoteSessionVault.close].
 *
 * Diferencia o encerramento terminal da instância do cofre (que impede qualquer novo registro ou
 * reabertura) do encerramento de sessão individual/global (que invalida chaves mantendo o cofre
 * utilizável para sessões futuras). Não expõe `noteId` nem material de chave na mensagem.
 */
class NoteSessionVaultClosedException(
    message: String = "Cofre de sessão encerrado definitivamente."
) : CryptoException(message, null)

/**
 * Cofre de sessão em memória (Etapa 2B.2a) responsável por manter e administrar as DEKs
 * (Data Encryption Keys) das notas temporariamente desbloqueadas durante uma sessão do processo.
 *
 * ### Propriedade de chaves e cópias defensivas
 * - **Entrada (`registerSession`):** valida `noteId`, `cryptoVersion` e tamanho de 256 bits
 *   ([CryptoConfig.AES_KEY_SIZE_BYTES]) da DEK recebida; cria imediatamente uma cópia defensiva
 *   própria (`dek.copyOf()`), assumindo posse exclusiva do buffer interno. Alterações ou limpeza
 *   posteriores no array original do chamador não afetam o cofre.
 * - **Uso (`withDek` / `withDekIfActive`):** nunca retorna o array interno ao chamador; fornece
 *   uma cópia defensiva temporária (`workingCopy = entry.dek.copyOf()`) apenas pelo tempo de
 *   execução da lambda e zera `workingCopy` deterministicamente em `finally` antes de devolver
 *   o controle e antes de liberar o bloqueio de leitura.
 * - **Substituição e invalidação (`invalidateSession` / `invalidateAll`):** antes de remover ou
 *   substituir uma entrada, marca a sessão como inativa e zera o `ByteArray` interno pertencente
 *   ao cofre via [CryptoManager.wipe]. O cofre permanece aberto para novos registros posteriores.
 * - **Encerramento definitivo (`close`):** adquire o `writeLock`, aguarda operações em andamento,
 *   marca a instância como definitivamente encerrada, invalida e zera todos os arrays internos e
 *   limpa as referências. Após `close()`, novas tentativas de registro ou acesso são rejeitadas
 *   com [NoteSessionVaultClosedException], consultas retornam estado vazio e `invalidateAll()` não
 *   reabre o cofre.
 *
 * ### Concorrência e sincronização
 * - Utiliza [ReentrantReadWriteLock] em modo justo (`fair = true`):
 *   - Operações de leitura/consulta (`hasActiveSession`, `activeSessionCount`, `activeNoteIds`,
 *     `withDek`, `withDekIfActive`) adquirem o `readLock`, permitindo execuções concorrentes.
 *   - Operações mutáveis (`registerSession`, `invalidateSession`, `invalidateAll`, `close`)
 *     adquirem o `writeLock`.
 *   - Por conta da fila justa e da retenção do `readLock` durante toda a execução de `withDek`,
 *     uma chamada a `invalidateSession`, `invalidateAll` ou `close` aguarda a conclusão (e limpeza
 *     do buffer temporário) das operações já em curso e impede que qualquer nova operação iniciada
 *     após a solicitação de bloqueio leia a chave que está sendo invalidada.
 *   - A transição para estado terminal (`isClosed = true`) e a limpeza das sessões ocorrem
 *     atomicamente sob o mesmo `writeLock`, impedindo registros concorrentes entre a limpeza e a
 *     marcação terminal.
 * - Tentativas de chamar `registerSession`, `invalidateSession`, `invalidateAll` ou `close` dentro
 *   de `withDek` no mesmo thread são rejeitadas imediatamente (fail-fast) para evitar deadlock
 *   de promoção de `readLock` para `writeLock`.
 *
 * ### Limitações de memória da JVM/Android
 * - Apenas arrays `ByteArray` mutáveis sob controle direto do cofre são zerados
 *   deterministicamente via [CryptoManager.wipe].
 * - A persistência transitória de `SecretKeySpec`, estado interno de `CipherSpi`, cópias criadas
 *   pelo runtime ART/JVM, compactação de heap/GC e eventuais artefatos de bibliotecas JCA não
 *   possuem apagamento físico garantido pela plataforma; a limpeza de buffers do cofre reduz a
 *   janela de exposição em memória, sem constituir garantia absoluta contra inspeção de processo.
 * - Nunca persiste DEKs nem armazena senhas de usuário, KEKs, `String` ou Base64 de chaves.
 */
class NoteSessionVault @VisibleForTesting internal constructor(
    private val trackRetiredBuffersForTest: Boolean
) : AutoCloseable {

    constructor() : this(trackRetiredBuffersForTest = false)

    private class SessionEntry(
        val dek: ByteArray,
        val cryptoVersion: Int,
        @Volatile var isActive: Boolean = true
    )

    private val lock = ReentrantReadWriteLock(true)
    private val readLock = lock.readLock()
    private val writeLock = lock.writeLock()
    private val sessions = HashMap<String, SessionEntry>()

    @Volatile
    private var isClosed: Boolean = false

    // Apenas utilizado quando explicitamente habilitado pelo construtor interno de testes.
    // Em produção permanece null, sem reter referências a buffers já invalidados.
    private val retiredKeyBuffersForTest: MutableMap<String, MutableList<ByteArray>>? =
        if (trackRetiredBuffersForTest) HashMap() else null

    // Contador por thread para detectar tentativa reentrante de escrita/invalidação dentro de withDek.
    private val threadReadDepth = ThreadLocal.withInitial { 0 }

    /**
     * Registra uma DEK de 256 bits para [noteId] usando cópia defensiva própria.
     * Caso já exista sessão ativa para o mesmo [noteId], invalida e zera o array interno
     * anterior antes de registrar a nova chave.
     *
     * Apenas lê [dek]; o chamador mantém posse do array passado e é responsável por limpá-lo
     * caso não precise mais dele após o registro.
     *
     * @throws NoteSessionVaultClosedException se esta instância já foi encerrada via [close].
     */
    fun registerSession(
        noteId: String,
        dek: ByteArray,
        cryptoVersion: Int = CryptoConfig.CRYPTO_VERSION_V1
    ) {
        validateNoteId(noteId)
        validateCryptoVersion(cryptoVersion)
        validateDek(dek)
        requireNotInReadScope("registrar sessão")
        if (isClosed) {
            throw NoteSessionVaultClosedException()
        }

        val ownedCopy = dek.copyOf()
        var registered = false
        try {
            writeLock.withLock {
                if (isClosed) {
                    throw NoteSessionVaultClosedException()
                }
                val previous = sessions[noteId]
                if (previous != null) {
                    retireEntryLocked(noteId, previous)
                }
                sessions[noteId] = SessionEntry(
                    dek = ownedCopy,
                    cryptoVersion = cryptoVersion,
                    isActive = true
                )
                registered = true
            }
        } finally {
            if (!registered) {
                CryptoManager.wipe(ownedCopy)
            }
        }
    }

    /**
     * Informa de forma segura se existe sessão ativa registrada para [noteId].
     * Retorna `false` caso o cofre já tenha sido encerrado definitivamente via [close].
     */
    fun hasActiveSession(noteId: String): Boolean {
        validateNoteId(noteId)
        return readLock.withLock {
            !isClosed && sessions[noteId]?.isActive == true
        }
    }

    /**
     * Retorna a quantidade atual de sessões ativas, sem expor chaves ou identificadores.
     * Retorna `0` caso o cofre já tenha sido encerrado definitivamente via [close].
     */
    fun activeSessionCount(): Int = readLock.withLock {
        if (isClosed) 0 else sessions.values.count { it.isActive }
    }

    /**
     * Retorna um snapshot imutável dos identificadores com sessão ativa.
     * Retorna conjunto vazio caso o cofre já tenha sido encerrado definitivamente via [close].
     */
    fun activeNoteIds(): Set<String> = readLock.withLock {
        if (isClosed) {
            emptySet()
        } else {
            sessions.entries
                .asSequence()
                .filter { it.value.isActive }
                .map { it.key }
                .toSet()
        }
    }

    /**
     * Concede acesso controlado à DEK da nota [noteId] através de uma cópia defensiva temporária
     * válida somente durante a execução de [block]. O buffer temporário é zerado em `finally`
     * antes do retorno e antes da liberação do bloqueio de leitura.
     *
     * @throws NoteSessionVaultClosedException se o cofre já tiver sido encerrado via [close].
     * @throws NoteSessionClosedException se não houver sessão ativa para [noteId].
     */
    fun <T> withDek(noteId: String, block: (dek: ByteArray) -> T): T {
        validateNoteId(noteId)
        readLock.lock()
        val prevDepth = threadReadDepth.get() ?: 0
        threadReadDepth.set(prevDepth + 1)
        var workingCopy: ByteArray? = null
        try {
            if (isClosed) {
                throw NoteSessionVaultClosedException()
            }
            val entry = sessions[noteId]
            if (entry == null || !entry.isActive) {
                throw NoteSessionClosedException()
            }
            workingCopy = entry.dek.copyOf()
            return block(workingCopy)
        } finally {
            CryptoManager.wipe(workingCopy)
            if (prevDepth == 0) {
                threadReadDepth.remove()
            } else {
                threadReadDepth.set(prevDepth)
            }
            readLock.unlock()
        }
    }

    /**
     * Variante não lançadora de [withDek]: executa [block] com cópia defensiva zerada ao final
     * apenas se o cofre estiver aberto e houver sessão ativa para [noteId]; caso contrário
     * retorna `null`.
     */
    fun <T> withDekIfActive(noteId: String, block: (dek: ByteArray) -> T): T? {
        validateNoteId(noteId)
        readLock.lock()
        val prevDepth = threadReadDepth.get() ?: 0
        threadReadDepth.set(prevDepth + 1)
        var workingCopy: ByteArray? = null
        try {
            if (isClosed) {
                return null
            }
            val entry = sessions[noteId]
            if (entry == null || !entry.isActive) {
                return null
            }
            workingCopy = entry.dek.copyOf()
            return block(workingCopy)
        } finally {
            CryptoManager.wipe(workingCopy)
            if (prevDepth == 0) {
                threadReadDepth.remove()
            } else {
                threadReadDepth.set(prevDepth)
            }
            readLock.unlock()
        }
    }

    /**
     * Invalida a sessão específica de [noteId], zera o array de chave pertencente ao cofre
     * e remove a referência interna. Operação idempotente.
     *
     * @return `true` se havia sessão ativa removida; `false` caso já estivesse ausente/inativa ou
     * o cofre já esteja encerrado.
     */
    fun invalidateSession(noteId: String): Boolean {
        validateNoteId(noteId)
        requireNotInReadScope("invalidar sessão")
        return writeLock.withLock {
            if (isClosed) {
                return@withLock false
            }
            val entry = sessions.remove(noteId) ?: return@withLock false
            val wasActive = entry.isActive
            retireEntryLocked(noteId, entry)
            wasActive
        }
    }

    /**
     * Invalidação global reutilizável e idempotente (não encerra definitivamente o cofre):
     * 1. Bloqueia novos acessos às sessões enquanto aguarda operações `withDek` em curso.
     * 2. Marca todas as sessões atuais como inativas.
     * 3. Zera deterministicamente os arrays internos sob controle do cofre via [CryptoManager.wipe].
     * 4. Limpa o mapa de sessões mantendo o cofre disponível para novas sessões futuras, caso ainda
     *    não tenha sido encerrado via [close].
     *
     * Se o cofre já estiver definitivamente encerrado via [close], retorna `0` e não reabre a instância.
     *
     * @return quantidade de sessões ativas que foram invalidadas nesta chamada.
     */
    fun invalidateAll(): Int {
        requireNotInReadScope("invalidar todas as sessões")
        return writeLock.withLock {
            if (isClosed) {
                return@withLock 0
            }
            wipeAllSessionsLocked()
        }
    }

    /**
     * Encerra definitivamente esta instância do cofre (operação terminal e idempotente):
     * 1. Adquire o `writeLock` (impedindo novos registros e novas leituras incompatíveis).
     * 2. Aguarda operações `withDek` / `withDekIfActive` em curso terminarem e limparem seus buffers.
     * 3. Marca o cofre como definitivamente encerrado sob o mesmo bloqueio exclusivo.
     * 4. Invalida todas as sessões, zera todos os arrays internos via [CryptoManager.wipe] e limpa
     *    as referências.
     *
     * Após `close()`, a instância não pode ser reaberta por `invalidateAll()` nem aceitar novas
     * sessões em `registerSession()`. Chamadas repetidas a `close()` são seguras e sem efeito.
     */
    override fun close() {
        requireNotInReadScope("encerrar o cofre")
        writeLock.withLock {
            if (isClosed) {
                return
            }
            isClosed = true
            wipeAllSessionsLocked()
        }
    }

    /**
     * Verificação interna restrita a testes: informa somente se todos os buffers de chave
     * pertencentes ao cofre associados a [noteId] (ativo e/ou aposentados durante auditoria de teste)
     * estão completamente zerados. Não retorna o `ByteArray` interno nem cópia da chave.
     */
    @VisibleForTesting
    internal fun isOwnedKeyBufferZeroedForTest(noteId: String): Boolean {
        validateNoteId(noteId)
        return readLock.withLock {
            val activeEntry = sessions[noteId]
            val retiredBuffers = retiredKeyBuffersForTest?.get(noteId).orEmpty()
            if (activeEntry == null && retiredBuffers.isEmpty()) {
                check(trackRetiredBuffersForTest) {
                    "Auditoria de buffers aposentados não habilitada para teste."
                }
                return@withLock false
            }
            val activeZeroed = activeEntry?.dek?.all { it == 0.toByte() } ?: true
            val retiredZeroed = retiredBuffers.all { buf -> buf.all { it == 0.toByte() } }
            activeZeroed && retiredZeroed
        }
    }

    /**
     * Verificação interna restrita a testes: confirma se ao menos um buffer anterior associado a
     * [noteId] foi aposentado (por substituição, invalidação ou encerramento) e se todos os buffers
     * aposentados estão completamente zerados, sem expor o conteúdo das chaves.
     */
    @VisibleForTesting
    internal fun areRetiredKeyBuffersZeroedForTest(noteId: String): Boolean {
        validateNoteId(noteId)
        check(trackRetiredBuffersForTest) {
            "Auditoria de buffers aposentados não habilitada para teste."
        }
        return readLock.withLock {
            val retiredBuffers = retiredKeyBuffersForTest?.get(noteId) ?: return@withLock false
            retiredBuffers.isNotEmpty() && retiredBuffers.all { buf -> buf.all { it == 0.toByte() } }
        }
    }

    @VisibleForTesting
    internal fun retiredKeyBufferCountForTest(noteId: String): Int {
        validateNoteId(noteId)
        check(trackRetiredBuffersForTest) {
            "Auditoria de buffers aposentados não habilitada para teste."
        }
        return readLock.withLock {
            retiredKeyBuffersForTest?.get(noteId)?.size ?: 0
        }
    }

    @VisibleForTesting
    internal fun isThreadQueuedOnLockForTest(thread: Thread): Boolean =
        lock.hasQueuedThread(thread)

    private fun wipeAllSessionsLocked(): Int {
        var clearedCount = 0
        try {
            for ((noteId, entry) in sessions) {
                if (entry.isActive) {
                    clearedCount++
                }
                retireEntryLocked(noteId, entry)
            }
        } finally {
            sessions.clear()
        }
        return clearedCount
    }

    private fun retireEntryLocked(noteId: String, entry: SessionEntry) {
        entry.isActive = false
        CryptoManager.wipe(entry.dek)
        if (trackRetiredBuffersForTest) {
            retiredKeyBuffersForTest?.getOrPut(noteId) { mutableListOf() }?.add(entry.dek)
        }
    }

    private fun validateNoteId(noteId: String) {
        if (noteId.isBlank()) {
            throw CryptoException.InvalidCryptoInputException(
                "Identificador da nota inválido para sessão criptográfica."
            )
        }
    }

    private fun validateCryptoVersion(cryptoVersion: Int) {
        if (cryptoVersion != CryptoConfig.CRYPTO_VERSION_V1) {
            throw CryptoException.UnsupportedCryptoVersionException()
        }
    }

    private fun validateDek(dek: ByteArray) {
        if (dek.size != CryptoConfig.AES_KEY_SIZE_BYTES) {
            throw CryptoException.InvalidCryptoInputException(
                "DEK deve possuir exatamente 256 bits (32 bytes)."
            )
        }
    }

    private fun requireNotInReadScope(action: String) {
        if ((threadReadDepth.get() ?: 0) > 0) {
            throw IllegalStateException(
                "Não é permitido $action dentro de withDek no mesmo thread."
            )
        }
    }
}
