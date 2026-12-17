package com.example

import com.example.utils.CryptoConfig
import com.example.utils.CryptoException
import com.example.utils.CryptoManager
import com.example.utils.NoteSessionClosedException
import com.example.utils.NoteSessionVault
import com.example.utils.NoteSessionVaultClosedException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport

class NoteSessionVaultTest {

    private fun sampleDek(seed: Int = 1): ByteArray =
        ByteArray(CryptoConfig.AES_KEY_SIZE_BYTES) { idx -> ((seed * 31 + idx) and 0xFF).toByte() }

    private fun ByteArray.isAllZero(): Boolean = all { it == 0.toByte() }

    private fun awaitQueuedOnVaultLock(
        vault: NoteSessionVault,
        thread: Thread,
        errorRef: AtomicReference<Throwable?>
    ) {
        val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!vault.isThreadQueuedOnLockForTest(thread)) {
            errorRef.get()?.let { throw AssertionError("Thread falhou antes de aguardar o lock do cofre", it) }
            if (!thread.isAlive) {
                fail("Thread terminou antes de entrar na fila do lock do cofre")
            }
            if (System.nanoTime() >= deadlineNanos) {
                fail("Timeout aguardando thread estacionar na fila do lock do cofre")
            }
            LockSupport.parkNanos(50_000L)
        }
    }

    @Test
    fun `valid registration activates session, tracks count and ids, and works with CryptoManager`() {
        val vault = NoteSessionVault()
        val dek = CryptoManager.generateDek()
        val expectedSnapshot = dek.copyOf()
        try {
            vault.registerSession("note-1", dek)
            CryptoManager.wipe(dek)

            assertTrue(vault.hasActiveSession("note-1"))
            assertEquals(1, vault.activeSessionCount())
            assertEquals(setOf("note-1"), vault.activeNoteIds())
            assertFalse(vault.isOwnedKeyBufferZeroedForTest("note-1"))

            val ciphertext = vault.withDek("note-1") { sessionDek ->
                assertArrayEquals(expectedSnapshot, sessionDek)
                CryptoManager.encryptTextWithDek("note-1", sessionDek, "Segredo protegido na sessão")
            }
            val decrypted = vault.withDek("note-1") { sessionDek ->
                CryptoManager.decryptTextWithDek("note-1", sessionDek, ciphertext)
            }
            assertEquals("Segredo protegido na sessão", decrypted)
        } finally {
            vault.close()
            CryptoManager.wipe(dek, expectedSnapshot)
        }
    }

    @Test
    fun `querying and accessing nonexistent session behave safely without exposing keys`() {
        val vault = NoteSessionVault()
        assertFalse(vault.hasActiveSession("missing-note"))
        assertEquals(0, vault.activeSessionCount())
        assertTrue(vault.activeNoteIds().isEmpty())

        var lambdaCalled = false
        val optionalResult = vault.withDekIfActive("missing-note") {
            lambdaCalled = true
            "unexpected"
        }
        assertNull(optionalResult)
        assertFalse(lambdaCalled)

        try {
            vault.withDek("missing-note") {
                fail("Lambda não deve executar para sessão inexistente")
            }
            fail("Esperava NoteSessionClosedException")
        } catch (e: NoteSessionClosedException) {
            assertFalse(e.message.orEmpty().contains("missing-note"))
        } finally {
            vault.close()
        }
    }

    @Test
    fun `defensive copy on input isolates vault from caller array mutation or wipe`() {
        val vault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val callerDek = sampleDek(7)
        val expected = callerDek.copyOf()

        vault.registerSession("note-copy-in", callerDek)
        assertFalse(vault.isOwnedKeyBufferZeroedForTest("note-copy-in"))

        // Mutar e zerar o array externo do chamador não pode afetar nem zerar o buffer interno do cofre
        callerDek.fill(0x7F)
        CryptoManager.wipe(callerDek)

        assertFalse(vault.isOwnedKeyBufferZeroedForTest("note-copy-in"))
        vault.withDek("note-copy-in") { sessionDek ->
            assertArrayEquals(expected, sessionDek)
        }

        vault.invalidateAll()
        assertTrue(vault.isOwnedKeyBufferZeroedForTest("note-copy-in"))
        CryptoManager.wipe(expected)
    }

    @Test
    fun `defensive copy on output prevents caller from mutating vault internal array and wipes working copy`() {
        val vault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val originalDek = sampleDek(11)
        val expected = originalDek.copyOf()

        vault.registerSession("note-copy-out", originalDek)
        CryptoManager.wipe(originalDek)

        var escapedWorkingCopy: ByteArray? = null
        vault.withDek("note-copy-out") { sessionDek ->
            escapedWorkingCopy = sessionDek
            assertArrayEquals(expected, sessionDek)
            // Mesmo corrompendo o buffer recebido dentro da lambda, o cofre permanece íntegro
            sessionDek.fill(0x55)
        }

        // Após saída do withDek, a cópia temporária entregue ao chamador deve estar zerada
        assertNotNull(escapedWorkingCopy)
        assertTrue(escapedWorkingCopy!!.isAllZero())

        // E o buffer interno pertencente ao cofre continua não zerado e íntegro
        assertFalse(vault.isOwnedKeyBufferZeroedForTest("note-copy-out"))
        vault.withDek("note-copy-out") { sessionDek ->
            assertArrayEquals(expected, sessionDek)
        }

        vault.close()
        assertTrue(vault.isOwnedKeyBufferZeroedForTest("note-copy-out"))
        CryptoManager.wipe(expected)
    }

    @Test
    fun `working copy is still wiped when callback inside withDek throws an exception`() {
        val vault = NoteSessionVault()
        val dek = sampleDek(19)
        vault.registerSession("note-ex", dek)
        CryptoManager.wipe(dek)

        var leakedRef: ByteArray? = null
        try {
            vault.withDek("note-ex") { sessionDek ->
                leakedRef = sessionDek
                throw IllegalArgumentException("Falha simulada durante cifragem")
            }
            fail("Deveria propagar exceção da lambda")
        } catch (_: IllegalArgumentException) {
            // Esperado
        }

        assertNotNull(leakedRef)
        assertTrue(leakedRef!!.isAllZero())
        assertTrue(vault.hasActiveSession("note-ex"))
        vault.close()
    }

    @Test
    fun `individual invalidation zeros internal key array and blocks further access`() {
        val vault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val dek1 = sampleDek(1)
        val dek2 = sampleDek(2)
        val dek2Expected = dek2.copyOf()

        vault.registerSession("note-1", dek1)
        vault.registerSession("note-2", dek2)
        CryptoManager.wipe(dek1, dek2)

        assertFalse(vault.isOwnedKeyBufferZeroedForTest("note-1"))
        assertFalse(vault.isOwnedKeyBufferZeroedForTest("note-2"))

        assertTrue(vault.invalidateSession("note-1"))
        assertFalse(vault.invalidateSession("note-1")) // idempotente

        assertTrue(vault.isOwnedKeyBufferZeroedForTest("note-1"))
        assertTrue(vault.areRetiredKeyBuffersZeroedForTest("note-1"))
        assertEquals(1, vault.retiredKeyBufferCountForTest("note-1"))
        assertFalse(vault.hasActiveSession("note-1"))
        assertEquals(1, vault.activeSessionCount())
        assertEquals(setOf("note-2"), vault.activeNoteIds())

        // note-2 continua íntegra e ativa
        assertFalse(vault.isOwnedKeyBufferZeroedForTest("note-2"))
        vault.withDek("note-2") { assertArrayEquals(dek2Expected, it) }

        try {
            vault.withDek("note-1") { fail("Não deveria acessar sessão invalidada") }
            fail("Esperava NoteSessionClosedException")
        } catch (_: NoteSessionClosedException) {
            // Esperado
        }
        assertNull(vault.withDekIfActive("note-1") { "nope" })

        vault.close()
        assertTrue(vault.isOwnedKeyBufferZeroedForTest("note-2"))
        CryptoManager.wipe(dek2Expected)
    }

    @Test
    fun `global invalidation zeros all internal buffers clears all sessions is idempotent and allows reuse`() {
        val vault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val dekA = sampleDek(3)
        val dekB = sampleDek(4)
        val dekC = sampleDek(5)

        vault.registerSession("a", dekA)
        vault.registerSession("b", dekB)
        vault.registerSession("c", dekC)
        CryptoManager.wipe(dekA, dekB, dekC)

        assertFalse(vault.isOwnedKeyBufferZeroedForTest("a"))
        assertFalse(vault.isOwnedKeyBufferZeroedForTest("b"))
        assertFalse(vault.isOwnedKeyBufferZeroedForTest("c"))

        val firstCleared = vault.invalidateAll()
        assertEquals(3, firstCleared)
        assertEquals(0, vault.activeSessionCount())
        assertTrue(vault.activeNoteIds().isEmpty())
        assertFalse(vault.hasActiveSession("a"))
        assertFalse(vault.hasActiveSession("b"))
        assertFalse(vault.hasActiveSession("c"))

        assertTrue(vault.isOwnedKeyBufferZeroedForTest("a"))
        assertTrue(vault.isOwnedKeyBufferZeroedForTest("b"))
        assertTrue(vault.isOwnedKeyBufferZeroedForTest("c"))

        // Idempotência da invalidação global repetida mantendo o cofre reutilizável
        val secondCleared = vault.invalidateAll()
        assertEquals(0, secondCleared)
        assertEquals(0, vault.activeSessionCount())

        // Reuso limpo em sessão futura após invalidação global (antes de close())
        val freshDek = sampleDek(99)
        val freshSnapshot = freshDek.copyOf()
        vault.registerSession("a", freshDek)
        CryptoManager.wipe(freshDek)
        assertTrue(vault.hasActiveSession("a"))
        assertEquals(1, vault.activeSessionCount())
        assertTrue(vault.areRetiredKeyBuffersZeroedForTest("a"))
        assertFalse(vault.isOwnedKeyBufferZeroedForTest("a"))
        vault.withDek("a") { assertArrayEquals(freshSnapshot, it) }

        vault.close()
        assertTrue(vault.isOwnedKeyBufferZeroedForTest("a"))
        assertEquals(2, vault.retiredKeyBufferCountForTest("a"))
        CryptoManager.wipe(freshSnapshot)
    }

    @Test
    fun `replacing key for same noteId zeros previous internal buffer and activates new key`() {
        val vault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val firstDek = sampleDek(10)
        val secondDek = sampleDek(20)
        val secondExpected = secondDek.copyOf()

        vault.registerSession("note-replace", firstDek)
        CryptoManager.wipe(firstDek)
        assertEquals(0, vault.retiredKeyBufferCountForTest("note-replace"))
        assertFalse(vault.isOwnedKeyBufferZeroedForTest("note-replace"))

        vault.registerSession("note-replace", secondDek)
        CryptoManager.wipe(secondDek)

        assertEquals(1, vault.retiredKeyBufferCountForTest("note-replace"))
        assertTrue(vault.areRetiredKeyBuffersZeroedForTest("note-replace"))
        assertFalse(vault.isOwnedKeyBufferZeroedForTest("note-replace"))
        assertEquals(1, vault.activeSessionCount())

        vault.withDek("note-replace") { assertArrayEquals(secondExpected, it) }

        vault.close()
        assertEquals(2, vault.retiredKeyBufferCountForTest("note-replace"))
        assertTrue(vault.areRetiredKeyBuffersZeroedForTest("note-replace"))
        assertTrue(vault.isOwnedKeyBufferZeroedForTest("note-replace"))
        CryptoManager.wipe(secondExpected)
    }

    @Test
    fun `close is terminal zeros all internal buffers and permanently rejects new sessions or reopening`() {
        val vault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val dek1 = sampleDek(14)
        val dek2 = sampleDek(15)
        vault.registerSession("note-close-1", dek1)
        vault.registerSession("note-close-2", dek2)
        CryptoManager.wipe(dek1, dek2)

        assertFalse(vault.isOwnedKeyBufferZeroedForTest("note-close-1"))
        assertFalse(vault.isOwnedKeyBufferZeroedForTest("note-close-2"))

        vault.close()

        assertTrue(vault.isOwnedKeyBufferZeroedForTest("note-close-1"))
        assertTrue(vault.isOwnedKeyBufferZeroedForTest("note-close-2"))
        assertFalse(vault.hasActiveSession("note-close-1"))
        assertFalse(vault.hasActiveSession("note-close-2"))
        assertEquals(0, vault.activeSessionCount())
        assertTrue(vault.activeNoteIds().isEmpty())

        // Chamadas repetidas a close() e invalidateAll() não falham, não ressuscitam nem reabrem o cofre
        vault.close()
        vault.close()
        assertEquals(0, vault.invalidateAll())
        assertFalse(vault.invalidateSession("note-close-1"))
        assertEquals(0, vault.activeSessionCount())

        // withDekIfActive retorna null após encerramento
        var optionalCalled = false
        assertNull(vault.withDekIfActive("note-close-1") {
            optionalCalled = true
            "unexpected"
        })
        assertFalse(optionalCalled)

        // withDek rejeita acesso sem expor noteId
        try {
            vault.withDek("note-close-1") { fail("Não deveria acessar após close()") }
            fail("Esperava NoteSessionVaultClosedException em withDek")
        } catch (e: NoteSessionVaultClosedException) {
            assertFalse(e.message.orEmpty().contains("note-close-1"))
        }

        // registerSession rejeita novos registros sem alterar array de entrada do chamador e sem ressuscitar
        val postCloseDek = sampleDek(88)
        val postCloseSnapshot = postCloseDek.copyOf()
        try {
            vault.registerSession("note-after-close", postCloseDek)
            fail("Esperava NoteSessionVaultClosedException em registerSession")
        } catch (e: NoteSessionVaultClosedException) {
            assertFalse(e.message.orEmpty().contains("note-after-close"))
        } finally {
            assertArrayEquals(postCloseSnapshot, postCloseDek)
            CryptoManager.wipe(postCloseDek, postCloseSnapshot)
        }

        assertEquals(0, vault.activeSessionCount())
        assertTrue(vault.activeNoteIds().isEmpty())
        assertFalse(vault.hasActiveSession("note-after-close"))
    }

    @Test
    fun `invalid noteId invalid key size and unsupported crypto version are rejected`() {
        val vault = NoteSessionVault()
        val validDek = sampleDek(1)

        val invalidIds = listOf("", " ", "\t\n")
        for (badId in invalidIds) {
            try {
                vault.registerSession(badId, validDek)
                fail("Esperava InvalidCryptoInputException em registerSession para '$badId'")
            } catch (_: CryptoException.InvalidCryptoInputException) {
            }
            try {
                vault.hasActiveSession(badId)
                fail("Esperava InvalidCryptoInputException em hasActiveSession para '$badId'")
            } catch (_: CryptoException.InvalidCryptoInputException) {
            }
            try {
                vault.withDek(badId) { }
                fail("Esperava InvalidCryptoInputException em withDek para '$badId'")
            } catch (_: CryptoException.InvalidCryptoInputException) {
            }
            try {
                vault.withDekIfActive(badId) { }
                fail("Esperava InvalidCryptoInputException em withDekIfActive para '$badId'")
            } catch (_: CryptoException.InvalidCryptoInputException) {
            }
            try {
                vault.invalidateSession(badId)
                fail("Esperava InvalidCryptoInputException em invalidateSession para '$badId'")
            } catch (_: CryptoException.InvalidCryptoInputException) {
            }
        }

        val invalidKeySizes = listOf(0, 1, 16, 31, 33, 64)
        for (size in invalidKeySizes) {
            try {
                vault.registerSession("note-size-$size", ByteArray(size))
                fail("Esperava rejeição para DEK com $size bytes")
            } catch (_: CryptoException.InvalidCryptoInputException) {
            }
        }

        try {
            vault.registerSession("note-ver", validDek, cryptoVersion = 2)
            fail("Esperava UnsupportedCryptoVersionException")
        } catch (_: CryptoException.UnsupportedCryptoVersionException) {
        }

        assertEquals(0, vault.activeSessionCount())
        CryptoManager.wipe(validDek)
        vault.close()
    }

    @Test
    fun `reentrant mutation inside withDek on same thread fails fast without deadlock`() {
        val vault = NoteSessionVault()
        val dek = sampleDek(8)
        vault.registerSession("note-reentrant", dek)
        CryptoManager.wipe(dek)

        vault.withDek("note-reentrant") {
            try {
                vault.invalidateAll()
                fail("Esperava IllegalStateException para invalidação reentrante no mesmo thread")
            } catch (_: IllegalStateException) {
            }
            try {
                vault.invalidateSession("note-reentrant")
                fail("Esperava IllegalStateException para invalidateSession reentrante no mesmo thread")
            } catch (_: IllegalStateException) {
            }
            try {
                vault.registerSession("note-other", sampleDek(9))
                fail("Esperava IllegalStateException para registerSession reentrante no mesmo thread")
            } catch (_: IllegalStateException) {
            }
            try {
                vault.close()
                fail("Esperava IllegalStateException para close reentrante no mesmo thread")
            } catch (_: IllegalStateException) {
            }
        }

        assertTrue(vault.hasActiveSession("note-reentrant"))
        vault.close()
    }

    @Test
    fun `concurrent registrations across multiple threads keep all sessions intact and isolated`() {
        val vault = NoteSessionVault()
        val threadCount = 12
        val startGate = CountDownLatch(1)
        val doneGate = CountDownLatch(threadCount)
        val pool = Executors.newFixedThreadPool(threadCount)
        val failures = Collections.synchronizedList(mutableListOf<Throwable>())
        val expectedKeys = (0 until threadCount).associate { i -> "note-$i" to sampleDek(i + 1) }

        try {
            for (i in 0 until threadCount) {
                val noteId = "note-$i"
                val keyCopy = expectedKeys.getValue(noteId).copyOf()
                pool.execute {
                    try {
                        startGate.await()
                        vault.registerSession(noteId, keyCopy)
                    } catch (t: Throwable) {
                        failures.add(t)
                    } finally {
                        CryptoManager.wipe(keyCopy)
                        doneGate.countDown()
                    }
                }
            }
            startGate.countDown()
            assertTrue("Timeout nas inscrições concorrentes", doneGate.await(5, TimeUnit.SECONDS))
            assertTrue("Falhas inesperadas: $failures", failures.isEmpty())
            assertEquals(threadCount, vault.activeSessionCount())

            for ((noteId, expected) in expectedKeys) {
                assertTrue(vault.hasActiveSession(noteId))
                vault.withDek(noteId) { sessionDek ->
                    assertArrayEquals(expected, sessionDek)
                }
            }
        } finally {
            pool.shutdownNow()
            vault.close()
            expectedKeys.values.forEach { CryptoManager.wipe(it) }
        }
    }

    @Test
    fun `concurrent readers execute simultaneously inside withDek without blocking each other`() {
        val vault = NoteSessionVault()
        val dek = sampleDek(42)
        val expected = dek.copyOf()
        vault.registerSession("shared-read-note", dek)
        CryptoManager.wipe(dek)

        val readerCount = 8
        // CyclicBarrier dentro do withDek só completa se todos os leitores entrarem simultaneamente
        val insideReadBarrier = CyclicBarrier(readerCount)
        val doneGate = CountDownLatch(readerCount)
        val pool = Executors.newFixedThreadPool(readerCount)
        val failures = Collections.synchronizedList(mutableListOf<Throwable>())

        try {
            repeat(readerCount) {
                pool.execute {
                    try {
                        vault.withDek("shared-read-note") { sessionDek ->
                            assertArrayEquals(expected, sessionDek)
                            insideReadBarrier.await(5, TimeUnit.SECONDS)
                        }
                    } catch (t: Throwable) {
                        failures.add(t)
                    } finally {
                        doneGate.countDown()
                    }
                }
            }
            assertTrue("Timeout nas leituras simultâneas", doneGate.await(5, TimeUnit.SECONDS))
            assertTrue("Falhas inesperadas: $failures", failures.isEmpty())
        } finally {
            pool.shutdownNow()
            vault.close()
            CryptoManager.wipe(expected)
        }
    }

    @Test
    fun `global invalidation waits for in-flight withDek, wipes keys, blocks queued readers, and allows reuse`() {
        val vault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val dek = sampleDek(55)
        val expected = dek.copyOf()
        vault.registerSession("note-flight", dek)
        CryptoManager.wipe(dek)

        val events = Collections.synchronizedList(mutableListOf<String>())
        val readerEntered = CountDownLatch(1)
        val releaseReader = CountDownLatch(1)
        val readerFinished = CountDownLatch(1)
        val readerObservedValidKey = AtomicBoolean(false)
        val readerWorkingCopyRef = AtomicReference<ByteArray?>(null)
        val readerError = AtomicReference<Throwable?>(null)

        val readerThread = Thread {
            try {
                vault.withDek("note-flight") { sessionDek ->
                    readerWorkingCopyRef.set(sessionDek)
                    readerObservedValidKey.set(sessionDek.contentEquals(expected))
                    events.add("reader_entered")
                    readerEntered.countDown()
                    assertTrue(releaseReader.await(5, TimeUnit.SECONDS))
                    events.add("reader_releasing")
                }
            } catch (t: Throwable) {
                readerError.set(t)
            } finally {
                readerFinished.countDown()
            }
        }
        readerThread.start()
        assertTrue(readerEntered.await(5, TimeUnit.SECONDS))

        val invalidatorStarted = CountDownLatch(1)
        val invalidatorFinished = CountDownLatch(1)
        val invalidationCompleted = AtomicBoolean(false)
        val invalidatorError = AtomicReference<Throwable?>(null)

        val invalidatorThread = Thread {
            try {
                invalidatorStarted.countDown()
                val cleared = vault.invalidateAll()
                assertEquals(1, cleared)
                events.add("invalidate_all_completed")
                invalidationCompleted.set(true)
            } catch (t: Throwable) {
                invalidatorError.set(t)
            } finally {
                invalidatorFinished.countDown()
            }
        }
        invalidatorThread.start()
        assertTrue(invalidatorStarted.await(5, TimeUnit.SECONDS))
        awaitQueuedOnVaultLock(vault, invalidatorThread, invalidatorError)

        assertFalse(
            "invalidateAll não pode concluir enquanto withDek ainda está em execução",
            invalidatorFinished.await(50, TimeUnit.MILLISECONDS)
        )
        assertFalse(invalidationCompleted.get())

        // Qualquer leitor posterior enfileirado após invalidateAll iniciar deve ser rejeitado após desbloqueio
        val lateReaderStarted = CountDownLatch(1)
        val lateReaderFinished = CountDownLatch(1)
        val lateReaderRejected = AtomicBoolean(false)
        val lateReaderEnteredLambda = AtomicBoolean(false)
        val lateReaderError = AtomicReference<Throwable?>(null)

        val lateReaderThread = Thread {
            try {
                lateReaderStarted.countDown()
                vault.withDek("note-flight") {
                    lateReaderEnteredLambda.set(true)
                }
            } catch (_: NoteSessionClosedException) {
                events.add("late_reader_rejected")
                lateReaderRejected.set(true)
            } catch (t: Throwable) {
                lateReaderError.set(t)
            } finally {
                lateReaderFinished.countDown()
            }
        }
        lateReaderThread.start()
        assertTrue(lateReaderStarted.await(5, TimeUnit.SECONDS))
        awaitQueuedOnVaultLock(vault, lateReaderThread, lateReaderError)

        // Libera a operação em andamento -> workingCopy é zerado -> invalidateAll conclui -> lateReader falha
        releaseReader.countDown()

        assertTrue(readerFinished.await(5, TimeUnit.SECONDS))
        assertTrue(invalidatorFinished.await(5, TimeUnit.SECONDS))
        assertTrue(lateReaderFinished.await(5, TimeUnit.SECONDS))

        assertNull(readerError.get())
        assertNull(invalidatorError.get())
        assertNull(lateReaderError.get())
        assertTrue(readerObservedValidKey.get())
        assertTrue(invalidationCompleted.get())
        assertTrue(readerWorkingCopyRef.get()!!.isAllZero())
        assertTrue(vault.isOwnedKeyBufferZeroedForTest("note-flight"))
        assertFalse(lateReaderEnteredLambda.get())
        assertTrue(lateReaderRejected.get())
        assertEquals(0, vault.activeSessionCount())
        assertEquals(
            listOf("reader_entered", "reader_releasing", "invalidate_all_completed", "late_reader_rejected"),
            events.toList()
        )

        // Antes de close(), o cofre continua reutilizável
        val nextDek = sampleDek(56)
        val nextExpected = nextDek.copyOf()
        vault.registerSession("note-flight", nextDek)
        CryptoManager.wipe(nextDek)
        vault.withDek("note-flight") { assertArrayEquals(nextExpected, it) }

        vault.close()
        assertTrue(vault.isOwnedKeyBufferZeroedForTest("note-flight"))
        CryptoManager.wipe(expected, nextExpected)
    }

    @Test
    fun `individual invalidation waits for active withDek on same noteId and rejects queued reader`() {
        val vault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val dek = sampleDek(77)
        vault.registerSession("note-targeted", dek)
        CryptoManager.wipe(dek)

        val events = Collections.synchronizedList(mutableListOf<String>())
        val inWithDek = CountDownLatch(1)
        val releaseWithDek = CountDownLatch(1)
        val readerDone = CountDownLatch(1)
        val readerError = AtomicReference<Throwable?>(null)
        val invStarted = CountDownLatch(1)
        val invDone = CountDownLatch(1)
        val invResult = AtomicBoolean(false)
        val invError = AtomicReference<Throwable?>(null)

        val reader = Thread {
            try {
                vault.withDek("note-targeted") {
                    events.add("reader_entered")
                    inWithDek.countDown()
                    assertTrue(releaseWithDek.await(5, TimeUnit.SECONDS))
                    events.add("reader_releasing")
                }
            } catch (t: Throwable) {
                readerError.set(t)
            } finally {
                readerDone.countDown()
            }
        }
        reader.start()
        assertTrue(inWithDek.await(5, TimeUnit.SECONDS))

        val invalidator = Thread {
            try {
                invStarted.countDown()
                val invalidated = vault.invalidateSession("note-targeted")
                invResult.set(invalidated)
                events.add("invalidate_session_completed")
            } catch (t: Throwable) {
                invError.set(t)
            } finally {
                invDone.countDown()
            }
        }
        invalidator.start()
        assertTrue(invStarted.await(5, TimeUnit.SECONDS))
        awaitQueuedOnVaultLock(vault, invalidator, invError)

        assertFalse(
            "invalidateSession não pode concluir enquanto withDek ainda está ativo",
            invDone.await(50, TimeUnit.MILLISECONDS)
        )
        assertFalse(invResult.get())

        val queuedReaderStarted = CountDownLatch(1)
        val queuedReaderDone = CountDownLatch(1)
        val queuedReaderRejected = AtomicBoolean(false)
        val queuedReaderError = AtomicReference<Throwable?>(null)
        val queuedReader = Thread {
            try {
                queuedReaderStarted.countDown()
                vault.withDek("note-targeted") {
                    fail("Leitor enfileirado após invalidateSession não pode acessar a chave")
                }
            } catch (_: NoteSessionClosedException) {
                events.add("queued_reader_rejected")
                queuedReaderRejected.set(true)
            } catch (t: Throwable) {
                queuedReaderError.set(t)
            } finally {
                queuedReaderDone.countDown()
            }
        }
        queuedReader.start()
        assertTrue(queuedReaderStarted.await(5, TimeUnit.SECONDS))
        awaitQueuedOnVaultLock(vault, queuedReader, queuedReaderError)

        releaseWithDek.countDown()
        assertTrue(readerDone.await(5, TimeUnit.SECONDS))
        assertTrue(invDone.await(5, TimeUnit.SECONDS))
        assertTrue(queuedReaderDone.await(5, TimeUnit.SECONDS))

        assertNull(readerError.get())
        assertNull(invError.get())
        assertNull(queuedReaderError.get())
        assertTrue(invResult.get())
        assertTrue(vault.isOwnedKeyBufferZeroedForTest("note-targeted"))
        assertTrue(queuedReaderRejected.get())
        assertNull(vault.withDekIfActive("note-targeted") { "nope" })
        assertFalse(vault.hasActiveSession("note-targeted"))
        assertEquals(0, vault.activeSessionCount())
        assertEquals(
            listOf("reader_entered", "reader_releasing", "invalidate_session_completed", "queued_reader_rejected"),
            events.toList()
        )
        vault.close()
    }

    @Test
    fun `close waits for in-flight withDek, wipes keys, and rejects queued readers and new registrations`() {
        val vault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val dek = sampleDek(101)
        val expected = dek.copyOf()
        vault.registerSession("note-closing", dek)
        CryptoManager.wipe(dek)

        val events = Collections.synchronizedList(mutableListOf<String>())
        val readerEntered = CountDownLatch(1)
        val releaseReader = CountDownLatch(1)
        val readerDone = CountDownLatch(1)
        val readerWorkingCopy = AtomicReference<ByteArray?>(null)
        val readerError = AtomicReference<Throwable?>(null)

        val reader = Thread {
            try {
                vault.withDek("note-closing") { sessionDek ->
                    readerWorkingCopy.set(sessionDek)
                    assertArrayEquals(expected, sessionDek)
                    events.add("reader_entered")
                    readerEntered.countDown()
                    assertTrue(releaseReader.await(5, TimeUnit.SECONDS))
                    events.add("reader_releasing")
                }
            } catch (t: Throwable) {
                readerError.set(t)
            } finally {
                readerDone.countDown()
            }
        }
        reader.start()
        assertTrue(readerEntered.await(5, TimeUnit.SECONDS))

        val closerStarted = CountDownLatch(1)
        val closerDone = CountDownLatch(1)
        val closeCompleted = AtomicBoolean(false)
        val closerError = AtomicReference<Throwable?>(null)

        val closer = Thread {
            try {
                closerStarted.countDown()
                vault.close()
                closeCompleted.set(true)
                events.add("close_completed")
            } catch (t: Throwable) {
                closerError.set(t)
            } finally {
                closerDone.countDown()
            }
        }
        closer.start()
        assertTrue(closerStarted.await(5, TimeUnit.SECONDS))
        awaitQueuedOnVaultLock(vault, closer, closerError)

        assertFalse(
            "close() não pode concluir enquanto withDek ainda está em execução",
            closerDone.await(50, TimeUnit.MILLISECONDS)
        )
        assertFalse(closeCompleted.get())

        val queuedReaderStarted = CountDownLatch(1)
        val queuedReaderDone = CountDownLatch(1)
        val queuedReaderRejected = AtomicBoolean(false)
        val queuedReaderError = AtomicReference<Throwable?>(null)
        val queuedReader = Thread {
            try {
                queuedReaderStarted.countDown()
                vault.withDek("note-closing") {
                    fail("Leitor enfileirado após close() não pode acessar a chave")
                }
            } catch (_: NoteSessionVaultClosedException) {
                events.add("queued_reader_rejected")
                queuedReaderRejected.set(true)
            } catch (t: Throwable) {
                queuedReaderError.set(t)
            } finally {
                queuedReaderDone.countDown()
            }
        }
        queuedReader.start()
        assertTrue(queuedReaderStarted.await(5, TimeUnit.SECONDS))
        awaitQueuedOnVaultLock(vault, queuedReader, queuedReaderError)

        val queuedRegStarted = CountDownLatch(1)
        val queuedRegDone = CountDownLatch(1)
        val queuedRegRejected = AtomicBoolean(false)
        val queuedRegError = AtomicReference<Throwable?>(null)
        val lateDek = sampleDek(102)
        val queuedRegistrar = Thread {
            try {
                queuedRegStarted.countDown()
                vault.registerSession("note-new-during-close", lateDek)
            } catch (_: NoteSessionVaultClosedException) {
                events.add("queued_register_rejected")
                queuedRegRejected.set(true)
            } catch (t: Throwable) {
                queuedRegError.set(t)
            } finally {
                CryptoManager.wipe(lateDek)
                queuedRegDone.countDown()
            }
        }
        queuedRegistrar.start()
        assertTrue(queuedRegStarted.await(5, TimeUnit.SECONDS))
        awaitQueuedOnVaultLock(vault, queuedRegistrar, queuedRegError)

        releaseReader.countDown()

        assertTrue(readerDone.await(5, TimeUnit.SECONDS))
        assertTrue(closerDone.await(5, TimeUnit.SECONDS))
        assertTrue(queuedReaderDone.await(5, TimeUnit.SECONDS))
        assertTrue(queuedRegDone.await(5, TimeUnit.SECONDS))

        assertNull(readerError.get())
        assertNull(closerError.get())
        assertNull(queuedReaderError.get())
        assertNull(queuedRegError.get())
        assertTrue(closeCompleted.get())
        assertTrue(readerWorkingCopy.get()!!.isAllZero())
        assertTrue(vault.isOwnedKeyBufferZeroedForTest("note-closing"))
        assertTrue(queuedReaderRejected.get())
        assertTrue(queuedRegRejected.get())
        assertEquals(0, vault.activeSessionCount())
        assertTrue(vault.activeNoteIds().isEmpty())
        assertFalse(vault.hasActiveSession("note-closing"))
        assertFalse(vault.hasActiveSession("note-new-during-close"))
        assertEquals("reader_entered", events[0])
        assertEquals("reader_releasing", events[1])
        assertEquals("close_completed", events[2])
        assertTrue(events.subList(3, events.size).containsAll(listOf("queued_reader_rejected", "queued_register_rejected")))

        CryptoManager.wipe(expected)
    }

    @Test
    fun `concurrent post-close operations never resurrect sessions or reopen the vault`() {
        val vault = NoteSessionVault(trackRetiredBuffersForTest = true)
        val initialDek = sampleDek(120)
        vault.registerSession("note-initial", initialDek)
        CryptoManager.wipe(initialDek)
        vault.close()

        val workerCount = 12
        val startBarrier = CyclicBarrier(workerCount)
        val doneGate = CountDownLatch(workerCount)
        val pool = Executors.newFixedThreadPool(workerCount)
        val failures = Collections.synchronizedList(mutableListOf<Throwable>())

        try {
            repeat(workerCount) { idx ->
                pool.execute {
                    val tempDek = sampleDek(200 + idx)
                    try {
                        startBarrier.await(5, TimeUnit.SECONDS)
                        when (idx % 4) {
                            0 -> {
                                try {
                                    vault.registerSession("resurrect-$idx", tempDek)
                                    failures.add(AssertionError("registerSession aceito após close()"))
                                } catch (_: NoteSessionVaultClosedException) {
                                }
                            }
                            1 -> {
                                assertEquals(0, vault.invalidateAll())
                                vault.close()
                            }
                            2 -> {
                                try {
                                    vault.withDek("note-initial") {
                                        failures.add(AssertionError("withDek executou após close()"))
                                    }
                                    failures.add(AssertionError("withDek deveria lançar NoteSessionVaultClosedException"))
                                } catch (_: NoteSessionVaultClosedException) {
                                }
                            }
                            else -> {
                                assertNull(vault.withDekIfActive("note-initial") { "unexpected" })
                                assertFalse(vault.hasActiveSession("note-initial"))
                                assertFalse(vault.invalidateSession("note-initial"))
                            }
                        }
                    } catch (t: Throwable) {
                        failures.add(t)
                    } finally {
                        CryptoManager.wipe(tempDek)
                        doneGate.countDown()
                    }
                }
            }
            assertTrue("Timeout no stress test pós-close", doneGate.await(5, TimeUnit.SECONDS))
            assertTrue("Falhas inesperadas: $failures", failures.isEmpty())
            assertEquals(0, vault.activeSessionCount())
            assertTrue(vault.activeNoteIds().isEmpty())
            assertTrue(vault.isOwnedKeyBufferZeroedForTest("note-initial"))
        } finally {
            pool.shutdownNow()
        }
    }
}
