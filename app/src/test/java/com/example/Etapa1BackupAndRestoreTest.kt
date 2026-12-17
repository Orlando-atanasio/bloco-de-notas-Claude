package com.example

import android.content.Context
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.os.Environment
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.FolderEntity
import com.example.data.local.NoteEntity
import com.example.data.local.NotesPreferences
import com.example.data.model.Folder
import com.example.data.model.Note
import com.example.data.model.TableData
import com.example.data.model.UserProfile
import com.example.data.repository.NotesRepository
import com.example.utils.BackupBuildResult
import com.example.utils.BackupManager
import com.example.utils.BackupParseResult
import com.example.utils.BackupShareResult
import com.example.utils.CryptoConfig
import com.example.utils.CryptoException
import com.example.utils.CryptoManager
import com.example.utils.KdfParams
import com.example.utils.LockUtils
import com.example.utils.NoteProtectionCoordinator
import com.example.utils.NoteSessionVault
import com.example.utils.NoteUnlockOutcome
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest
import java.util.Base64
import android.graphics.Bitmap

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class Etapa1BackupAndRestoreTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var prefs: NotesPreferences
    private lateinit var vault: NoteSessionVault
    private lateinit var repository: NotesRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        prefs = NotesPreferences(context)
        vault = NoteSessionVault()
        repository = NotesRepository(
            context = context,
            db = db,
            prefs = prefs,
            sessionVault = vault,
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `C4 restore web backup with table missing id and incomplete checklist succeeds without crash`() = runBlocking {
        val legacyWebJson = """
            {
              "app": "AnoteVocê",
              "version": 1,
              "folders": [
                {"id": "notas", "name": "Notas"}
              ],
              "notes": [
                {
                  "id": "web-table-note",
                  "folderId": "notas",
                  "title": "Tabela antiga",
                  "body": "Corpo",
                  "updatedAt": "2026-12-01T10:00:00Z",
                  "timeFormatted": "10:00",
                  "table": {
                    "headers": ["Col A", "Col B"],
                    "rows": [["1", "2"]]
                  },
                  "checklist": [
                    {"text": "Item sem id", "checked": true}
                  ]
                }
              ]
            }
        """.trimIndent()

        val tmp = File(context.cacheDir, "c4_legacy_table.json").apply { writeText(legacyWebJson) }
        try {
            val parseRes = BackupManager.parseBackupFromUri(context, Uri.fromFile(tmp))
            assertTrue(parseRes is BackupParseResult.Success)
            val parsed = (parseRes as BackupParseResult.Success).data
            assertEquals(1, parsed.notes.size)

            val note = parsed.notes.first()
            val tables = note.resolvedTables()
            assertEquals(1, tables.size)
            assertEquals("table_0", tables.first().id)
            assertEquals(listOf("Col A", "Col B"), tables.first().headers)
            assertEquals(1, note.checklist?.size)
            assertEquals("chk_0", note.checklist?.first()?.id)
            assertFalse(note.isEmpty())

            val (_, addedNotes, _) = repository.importBackup(parsed.folders, parsed.notes, parsed.profile)
            assertEquals(1, addedNotes)
        } finally {
            tmp.delete()
        }
    }

    @Test
    fun `C4 resolvedTables handles Gson-deserialized TableData with null id safely`() {
        val gson = Gson()
        val tbl = gson.fromJson("""{"headers":["A"],"rows":[["B"]]}""", TableData::class.java)
        val note = Note(
            id = "n1",
            folderId = "notas",
            title = "T",
            body = "B",
            updatedAt = "2026-12-01T10:00:00Z",
            timeFormatted = "10:00",
            table = tbl
        )
        val resolved = note.resolvedTables()
        assertEquals(1, resolved.size)
        assertEquals("table_0", resolved.first().id)
    }

    @Test
    fun `B1 importBackup preserves deletedAt for trashed notes and does not overwrite non-empty profile`() = runBlocking {
        val existingProfile = UserProfile(name = "Orlando", email = "orlando@example.com")
        prefs.saveUserProfile(existingProfile)

        val trashedNote = Note(
            id = "trashed-1",
            folderId = "notas",
            title = "Na Lixeira",
            body = "Deve continuar apagada",
            updatedAt = "2026-12-01T10:00:00Z",
            timeFormatted = "10:00",
            deletedAt = "2026-12-02T10:00:00Z"
        )
        val backupProfile = UserProfile(name = "Outro Nome", email = "outro@example.com")

        val (_, addedNotes, _) = repository.importBackup(
            inFolders = listOf(Folder("notas", "Notas")),
            inNotes = listOf(trashedNote),
            inProfile = backupProfile
        )
        assertEquals(1, addedNotes)

        val stored = db.noteDao().getById("trashed-1")
        assertNotNull(stored)
        assertEquals("2026-12-02T10:00:00Z", stored!!.deletedAt)

        val currentProfile = prefs.userProfileFlow.first()
        assertEquals("Orlando", currentProfile.name)
        assertEquals("orlando@example.com", currentProfile.email)
    }

    @Test
    fun `C3 encrypted backup V2 round-trip preserves unlocked, trashed, V1 locked, V0 locked notes and images`() = runBlocking {
        // 1. Seed folders
        val folders = listOf(
            Folder("all", "Todas no Meu Phone", isSystemRoot = true),
            Folder("notas", "Notas")
        )
        db.folderDao().insertAll(
            folders.mapIndexed { idx, f ->
                FolderEntity(f.id, f.name, f.icon, f.isSmart, f.isSystemRoot, idx)
            }
        )

        // 2. Create scan file
        val scanDir = File(context.filesDir, "media/scan").apply { mkdirs() }
        val scanFile = File(scanDir, "test_scan.jpg").apply {
            writeBytes(realJpegBytes())
        }

        // 3. Seed unlocked note with scan
        val unlockedEntity = NoteEntity(
            id = "n-unlocked",
            folderId = "notas",
            title = "Comum",
            body = "Texto aberto",
            updatedAt = "2026-12-10T10:00:00Z",
            timeFormatted = "10:00",
            dateCategory = "Hoje",
            hasScan = true,
            scanDataUrl = scanFile.absolutePath
        )

        // 4. Seed trashed note
        val trashedEntity = NoteEntity(
            id = "n-trashed",
            folderId = "notas",
            title = "Apagada",
            body = "Lixeira",
            updatedAt = "2026-12-10T10:01:00Z",
            timeFormatted = "10:01",
            dateCategory = "Hoje",
            deletedAt = "2026-12-11T10:00:00Z"
        )

        // 5. Seed V1 locked note
        val v1PlainEntity = NoteEntity(
            id = "n-v1",
            folderId = "notas",
            title = "Segredo V1",
            body = "Conteúdo V1 ultra secreto",
            updatedAt = "2026-12-10T10:02:00Z",
            timeFormatted = "10:02",
            dateCategory = "Hoje",
            isLocked = true,
            passwordHint = "dica v1"
        )
        val prepared = NoteProtectionCoordinator.prepareMigrationFromLegacy(
            entity = v1PlainEntity,
            passwordChars = "NotaSenhaV1".toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        CryptoManager.wipe(prepared.dek)
        val v1Entity = NoteProtectionCoordinator.buildMigratedEntity(v1PlainEntity, prepared.envelopeJson)

        // 6. Seed V0 legacy locked note
        val v0Salt = LockUtils.generateSalt()
        val v0Hash = LockUtils.hashPassword("Legado123", v0Salt)
        val v0Entity = NoteEntity(
            id = "n-v0",
            folderId = "notas",
            title = "Segredo V0",
            body = "Conteúdo V0",
            updatedAt = "2026-12-10T10:03:00Z",
            timeFormatted = "10:03",
            dateCategory = "Hoje",
            isLocked = true,
            lockSalt = v0Salt,
            lockHash = v0Hash,
            cryptoVersion = 0
        )

        db.noteDao().insertAll(listOf(unlockedEntity, trashedEntity, v1Entity, v0Entity))
        val profile = UserProfile(name = "Ana Backup", email = "ana@example.com")

        // Export encrypted backup V2
        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = folders,
            noteEntities = db.noteDao().getAllOnce(),
            profile = profile,
            password = "BackupMasterPass!".toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        val encryptedJson = (built as BackupBuildResult.Success).json
        assertFalse(encryptedJson.contains("Texto aberto"))
        assertFalse(encryptedJson.contains("Conteúdo V0"))
        assertFalse(encryptedJson.contains("Ana Backup"))

        val backupFile = File(context.cacheDir, "backup-v2.json").apply {
            writeText(encryptedJson, Charsets.UTF_8)
        }
        assertTrue(backupFile.exists())
        val backupUri = Uri.fromFile(backupFile)

        // parseBackupFromUri must require password
        val probe = BackupManager.parseBackupFromUri(context, backupUri)
        assertTrue(probe is BackupParseResult.PasswordRequired)

        // Wrong password must fail
        val wrong = BackupManager.parseEncryptedBackupFromUri(context, backupUri, "SenhaErrada".toCharArray())
        assertTrue(wrong is BackupParseResult.Error)

        // Correct password must succeed
        val ok = BackupManager.parseEncryptedBackupFromUri(context, backupUri, "BackupMasterPass!".toCharArray())
        assertTrue(ok is BackupParseResult.Success)
        val parsed = (ok as BackupParseResult.Success).data
        assertTrue(parsed.isEncryptedBackup)
        assertEquals(4, parsed.notes.size)

        // Restore into a fresh DB
        val freshDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val freshRepo = NotesRepository(
                context = context,
                db = freshDb,
                prefs = prefs,
                sessionVault = NoteSessionVault(),
                kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
            )
            val (_, addedNotes, _) = freshRepo.importBackup(
                parsed.folders,
                parsed.notes,
                parsed.profile,
                parsed.encryptedEnvelopesByNoteId
            )
            assertEquals(4, addedNotes)

            // Verify unlocked + scan restored
            val restoredUnlocked = freshDb.noteDao().getById("n-unlocked")!!
            assertTrue(restoredUnlocked.hasScan)
            assertNotNull(restoredUnlocked.scanDataUrl)
            assertTrue(File(restoredUnlocked.scanDataUrl!!).exists())

            // Verify trashed note stayed in trash
            val restoredTrashed = freshDb.noteDao().getById("n-trashed")!!
            assertEquals("2026-12-11T10:00:00Z", restoredTrashed.deletedAt)

            // Verify V1 locked note unlocks with its original note password
            val v1Unlock = freshRepo.unlockAndMigrateNote("n-v1", "NotaSenhaV1")
            assertTrue(v1Unlock is NoteUnlockOutcome.Success)
            val v1Note = (v1Unlock as NoteUnlockOutcome.Success).unlockedNote
            assertEquals("Segredo V1", v1Note.title)
            assertEquals("Conteúdo V1 ultra secreto", v1Note.body)

            // Verify V0 legacy locked note unlocks & migrates
            val v0Unlock = freshRepo.unlockAndMigrateNote("n-v0", "Legado123")
            assertTrue(v0Unlock is NoteUnlockOutcome.Success)
            val v0Note = (v0Unlock as NoteUnlockOutcome.Success).unlockedNote
            assertEquals("Segredo V0", v0Note.title)
            assertEquals("Conteúdo V0", v0Note.body)
        } finally {
            freshDb.close()
        }
    }

    private suspend fun databaseChecksum(): Pair<Map<String, Int>, String> {
        val folders = db.folderDao().getAllOnce().sortedBy { it.id }
        val notes = db.noteDao().getAllOnce().sortedBy { it.id }
        val counts = linkedMapOf("folders" to folders.size, "notes" to notes.size)
        val digest = MessageDigest.getInstance("SHA-256")
        folders.forEach { digest.update(it.toString().toByteArray(Charsets.UTF_8)) }
        notes.forEach { digest.update(it.toString().toByteArray(Charsets.UTF_8)) }
        val hex = digest.digest().joinToString("") { "%02x".format(it) }
        return counts to hex
    }

    @Test
    fun `B2 importBackup rolls back all folders and notes atomically when 3rd insert fails`() = runBlocking {
        db.folderDao().insertAll(listOf(FolderEntity("notas", "Notas", sortOrder = 0)))
        db.noteDao().insertAll(
            listOf(
                NoteEntity(
                    id = "n-existing",
                    folderId = "notas",
                    title = "Existente",
                    body = "Original",
                    updatedAt = "2026-12-01T10:00:00Z",
                    timeFormatted = "10:00",
                    dateCategory = "Hoje"
                )
            )
        )

        val (countsBefore, checksumBefore) = databaseChecksum()
        val profileBefore = prefs.userProfileFlow.first()
        println("B2_BEFORE: counts=$countsBefore checksum=$checksumBefore profile=$profileBefore")

        // Injeta falha SQLite na 3a inserção de nota (após inserir pasta e 2 primeiras notas)
        db.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER fail_on_3rd_note
            BEFORE INSERT ON notes
            WHEN NEW.id = 'n-imp-3'
            BEGIN
                SELECT RAISE(ABORT, 'injected failure on 3rd note insert');
            END;
            """.trimIndent()
        )

        val incomingFolders = listOf(Folder("f-imp-1", "Pasta Importada"))
        val incomingNotes = (1..3).map { idx ->
            Note(
                id = "n-imp-$idx",
                folderId = "f-imp-1",
                title = "Importada $idx",
                body = "Corpo $idx",
                updatedAt = "2026-12-12T10:00:00Z",
                timeFormatted = "10:00"
            )
        }

        val caught = assertThrows(SQLiteException::class.java) {
            runBlocking {
                repository.importBackup(
                    inFolders = incomingFolders,
                    inNotes = incomingNotes,
                    inProfile = UserProfile(name = "Perfil Nao Aplicado")
                )
            }
        }
        println("B2_EXCEPTION: ${caught.javaClass.simpleName}: ${caught.message}")

        val (countsAfter, checksumAfter) = databaseChecksum()
        val profileAfter = prefs.userProfileFlow.first()
        println("B2_AFTER: counts=$countsAfter checksum=$checksumAfter profile=$profileAfter")
        assertEquals(countsBefore, countsAfter)
        assertEquals(checksumBefore, checksumAfter)
        assertEquals(profileBefore, profileAfter)
    }

    @Test
    @Config(sdk = [28])
    fun `C3 real production saveEncryptedBackupToDevice proves no plaintext, wrong password rejection, 1-byte tamper detection, and unique salt and nonce`() = runBlocking {
        val folders = listOf(
            Folder("all", "Todas no Meu Phone", isSystemRoot = true),
            Folder("notas", "Notas")
        )
        db.folderDao().insertAll(
            folders.mapIndexed { idx, f ->
                FolderEntity(f.id, f.name, f.icon, f.isSmart, f.isSystemRoot, idx)
            }
        )

        val scanDir = File(context.filesDir, "media/scan").apply { mkdirs() }
        val scanFile = File(scanDir, "real_c3_scan.jpg").apply {
            writeBytes(realJpegBytes())
        }
        val originalScanBytes = scanFile.readBytes()
        val originalScanSha256 = MessageDigest.getInstance("SHA-256").digest(originalScanBytes).joinToString("") { "%02x".format(it) }
        val originalScanPath = scanFile.absolutePath

        val unlockedEntity = NoteEntity(
            id = "n-real-1",
            folderId = "notas",
            title = "Nota Secreta Aberta",
            body = "SEGREDO-EM-TEXTO-PURO-XYZ",
            updatedAt = "2026-12-12T10:00:00Z",
            timeFormatted = "10:00",
            dateCategory = "Hoje",
            hasScan = true,
            scanDataUrl = scanFile.absolutePath
        )
        val v1Base = NoteEntity(
            id = "n-real-v1",
            folderId = "notas",
            title = "Titulo V1 Privado",
            body = "CORPO-V1-CONFIDENCIAL",
            updatedAt = "2026-12-12T10:01:00Z",
            timeFormatted = "10:01",
            dateCategory = "Hoje",
            isLocked = true
        )
        val prep = NoteProtectionCoordinator.prepareMigrationFromLegacy(
            entity = v1Base,
            passwordChars = "NotaV1!".toCharArray()
        )
        CryptoManager.wipe(prep.dek)
        val v1Entity = NoteProtectionCoordinator.buildMigratedEntity(v1Base, prep.envelopeJson)

        db.noteDao().insertAll(listOf(unlockedEntity, v1Entity))
        val entities = db.noteDao().getAllOnce()
        val profile = UserProfile(name = "Usuario Real", email = "real@example.com")

        // Usa caminho REAL de produção (saveEncryptedBackupToDevice com DEFAULT_PBKDF2_ITERATIONS = 600_000)
        val resA = BackupManager.saveEncryptedBackupToDevice(
            context = context,
            folders = folders,
            noteEntities = entities,
            profile = profile,
            name = "real-c3-a",
            folderName = "AnoteVocê",
            password = "BackupSenhaReal!1".toCharArray()
        )
        val resB = BackupManager.saveEncryptedBackupToDevice(
            context = context,
            folders = folders,
            noteEntities = entities,
            profile = profile,
            name = "real-c3-b",
            folderName = "AnoteVocê",
            password = "BackupSenhaReal!1".toCharArray()
        )
        assertTrue(resA.ok)
        assertTrue(resB.ok)
        println("C3_SAVE_A: $resA")
        println("C3_SAVE_B: $resB")

        @Suppress("DEPRECATION")
        val docsDir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "AnoteVocê")
        val internalDir = File(context.filesDir, "backups")
        val fileA = listOf(File(docsDir, "real-c3-a.json"), File(internalDir, "real-c3-a.json")).first { it.exists() }
        val fileB = listOf(File(docsDir, "real-c3-b.json"), File(internalDir, "real-c3-b.json")).first { it.exists() }
        assertTrue(fileA.exists())
        assertTrue(fileB.exists())

        val textA = fileA.readText(Charsets.UTF_8)
        val textB = fileB.readText(Charsets.UTF_8)
        val rawBytesA = fileA.readBytes()
        val hexPrefix = rawBytesA.take(64).joinToString(" ") { "%02x".format(it) }
        println("C3_FILE_A_SNIPPET: ${textA.take(240)}")
        println("C3_FILE_A_HEX_64B: $hexPrefix")

        // (a) Nenhum texto legível das notas nem scanDataUrl/data:image
        assertFalse(textA.contains("SEGREDO-EM-TEXTO-PURO-XYZ"))
        assertFalse(textA.contains("Nota Secreta Aberta"))
        assertFalse(textA.contains("CORPO-V1-CONFIDENCIAL"))
        assertFalse(textA.contains("scanDataUrl"))
        assertFalse(textA.contains("data:image"))
        assertFalse(textA.contains("Usuario Real"))

        // (b) Senha errada falha sem dados parciais
        val (countsBeforeWrong, _) = databaseChecksum()
        val wrongRes = BackupManager.parseEncryptedBackupFromUri(
            context,
            Uri.fromFile(fileA),
            "SenhaErrada999".toCharArray()
        )
        println("C3_WRONG_PASSWORD: $wrongRes")
        assertTrue(wrongRes is BackupParseResult.Error)
        val (countsAfterWrong, _) = databaseChecksum()
        assertEquals(countsBeforeWrong, countsAfterWrong)

        // (c) Alterar 1 bit em ciphertextBase64, nonceBase64, saltBase64 e iterations separadamente
        fun flipOneBitInBase64(b64: String): String {
            val bytes = Base64.getDecoder().decode(b64)
            bytes[0] = (bytes[0].toInt() xor 0x01).toByte()
            return Base64.getEncoder().encodeToString(bytes)
        }

        // Controle: reserializar o JSON sem alterar nada abre com sucesso
        val reserializedFile = File(context.cacheDir, "real-c3-reserialized.json").apply {
            writeText(JsonParser.parseString(textA).asJsonObject.toString(), Charsets.UTF_8)
        }
        val reserializedRes = BackupManager.parseEncryptedBackupFromUri(
            context,
            Uri.fromFile(reserializedFile),
            "BackupSenhaReal!1".toCharArray()
        )
        println("C3_CONTROL_RESERIALIZED: $reserializedRes")
        assertTrue(reserializedRes is BackupParseResult.Success)

        // c.1) ciphertextBase64 (primeiro byte e último byte)
        fun flipLastBitInBase64(b64: String): String {
            val bytes = Base64.getDecoder().decode(b64)
            bytes[bytes.lastIndex] = (bytes[bytes.lastIndex].toInt() xor 0x01).toByte()
            return Base64.getEncoder().encodeToString(bytes)
        }

        val objTamperCipher = JsonParser.parseString(textA).asJsonObject
        objTamperCipher.addProperty("ciphertextBase64", flipOneBitInBase64(objTamperCipher.get("ciphertextBase64").asString))
        val fTamperCipher = File(context.cacheDir, "tamper-cipher.json").apply { writeText(objTamperCipher.toString()) }
        val resTamperCipher = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(fTamperCipher), "BackupSenhaReal!1".toCharArray())
        println("C3_TAMPER_CIPHER_1BIT: $resTamperCipher")
        assertTrue(resTamperCipher is BackupParseResult.Error)

        val objTamperCipherLast = JsonParser.parseString(textA).asJsonObject
        objTamperCipherLast.addProperty("ciphertextBase64", flipLastBitInBase64(objTamperCipherLast.get("ciphertextBase64").asString))
        val fTamperCipherLast = File(context.cacheDir, "tamper-cipher-last.json").apply { writeText(objTamperCipherLast.toString()) }
        val resTamperCipherLast = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(fTamperCipherLast), "BackupSenhaReal!1".toCharArray())
        println("C3_TAMPER_CIPHER_LAST_BYTE: $resTamperCipherLast")
        assertTrue(resTamperCipherLast is BackupParseResult.Error)

        val objTamperTagLast = JsonParser.parseString(textA).asJsonObject
        objTamperTagLast.addProperty("authTagBase64", flipLastBitInBase64(objTamperTagLast.get("authTagBase64").asString))
        val fTamperTagLast = File(context.cacheDir, "tamper-tag-last.json").apply { writeText(objTamperTagLast.toString()) }
        val resTamperTagLast = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(fTamperTagLast), "BackupSenhaReal!1".toCharArray())
        println("C3_TAMPER_AUTHTAG_LAST_BYTE: $resTamperTagLast")
        assertTrue(resTamperTagLast is BackupParseResult.Error)

        // c.2) nonceBase64
        val objTamperNonce = JsonParser.parseString(textA).asJsonObject
        objTamperNonce.addProperty("nonceBase64", flipOneBitInBase64(objTamperNonce.get("nonceBase64").asString))
        val fTamperNonce = File(context.cacheDir, "tamper-nonce.json").apply { writeText(objTamperNonce.toString()) }
        val resTamperNonce = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(fTamperNonce), "BackupSenhaReal!1".toCharArray())
        println("C3_TAMPER_NONCE_1BIT: $resTamperNonce")
        assertTrue(resTamperNonce is BackupParseResult.Error)

        // c.3) saltBase64
        val objTamperSalt = JsonParser.parseString(textA).asJsonObject
        val kdfTamperSalt = objTamperSalt.getAsJsonObject("kdfParams")
        kdfTamperSalt.addProperty("saltBase64", flipOneBitInBase64(kdfTamperSalt.get("saltBase64").asString))
        val fTamperSalt = File(context.cacheDir, "tamper-salt.json").apply { writeText(objTamperSalt.toString()) }
        val resTamperSalt = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(fTamperSalt), "BackupSenhaReal!1".toCharArray())
        println("C3_TAMPER_SALT_1BIT: $resTamperSalt")
        assertTrue(resTamperSalt is BackupParseResult.Error)

        // c.4) iterations alterado (dentro da faixa válida, ex: 600001)
        val objTamperIter = JsonParser.parseString(textA).asJsonObject
        objTamperIter.getAsJsonObject("kdfParams").addProperty("iterations", 600_001)
        val fTamperIter = File(context.cacheDir, "tamper-iter.json").apply { writeText(objTamperIter.toString()) }
        val resTamperIter = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(fTamperIter), "BackupSenhaReal!1".toCharArray())
        println("C3_TAMPER_ITERATIONS_600001: $resTamperIter")
        assertTrue(resTamperIter is BackupParseResult.Error)

        // (d.extra) Rejeita iterations abaixo do mínimo (209_999) e acima do máximo (5_000_001)
        val objIterLow = JsonParser.parseString(textA).asJsonObject
        objIterLow.getAsJsonObject("kdfParams").addProperty("iterations", CryptoConfig.MIN_PBKDF2_ITERATIONS - 1)
        val fIterLow = File(context.cacheDir, "tamper-iter-low.json").apply { writeText(objIterLow.toString()) }
        val resIterLow = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(fIterLow), "BackupSenhaReal!1".toCharArray())
        println("C3_ITER_BELOW_MIN: $resIterLow")
        assertTrue(resIterLow is BackupParseResult.Error)

        val objIterHigh = JsonParser.parseString(textA).asJsonObject
        objIterHigh.getAsJsonObject("kdfParams").addProperty("iterations", CryptoConfig.MAX_PBKDF2_ITERATIONS + 1)
        val fIterHigh = File(context.cacheDir, "tamper-iter-high.json").apply { writeText(objIterHigh.toString()) }
        val resIterHigh = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(fIterHigh), "BackupSenhaReal!1".toCharArray())
        println("C3_ITER_ABOVE_MAX: $resIterHigh")
        assertTrue(resIterHigh is BackupParseResult.Error)

        val objA = JsonParser.parseString(textA).asJsonObject

        // (d) Dois backups do mesmo dado têm salt e nonce diferentes
        val objB = JsonParser.parseString(textB).asJsonObject
        val saltA = objA.getAsJsonObject("kdfParams").get("saltBase64").asString
        val saltB = objB.getAsJsonObject("kdfParams").get("saltBase64").asString
        val nonceA = objA.get("nonceBase64").asString
        val nonceB = objB.get("nonceBase64").asString
        val iterA = objA.getAsJsonObject("kdfParams").get("iterations").asInt
        println("C3_ITERATIONS=$iterA")
        println("C3_SALT_A=$saltA")
        println("C3_SALT_B=$saltB")
        println("C3_NONCE_A=$nonceA")
        println("C3_NONCE_B=$nonceB")
        assertEquals(600_000, iterA)
        assertNotEquals(saltA, saltB)
        assertNotEquals(nonceA, nonceB)

        // Valida abertura com a senha correta
        val okRes = BackupManager.parseEncryptedBackupFromUri(
            context,
            Uri.fromFile(fileA),
            "BackupSenhaReal!1".toCharArray()
        )
        assertTrue(okRes is BackupParseResult.Success)
        val parsed = (okRes as BackupParseResult.Success).data
        assertEquals(2, parsed.notes.size)
        println("C3_OK_PARSED_NOTES=${parsed.notes.size}")

        // (f) Apaga o arquivo de scan original ANTES de restaurar, restaura no banco e compara caminhos, SHA-256 e perfil
        assertTrue(scanFile.delete())
        assertFalse(scanFile.exists())
        prefs.saveUserProfile(UserProfile())

        val freshDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val freshRepo = NotesRepository(
                context = context,
                db = freshDb,
                prefs = prefs,
                sessionVault = NoteSessionVault(),
                kdfIterations = CryptoConfig.DEFAULT_PBKDF2_ITERATIONS
            )
            val (addedF, addedN, _) = freshRepo.importBackup(
                parsed.folders,
                parsed.notes,
                parsed.profile,
                parsed.encryptedEnvelopesByNoteId
            )
            assertEquals(2, addedN)
            val restoredUnlocked = freshDb.noteDao().getById("n-real-1")!!
            assertEquals("Nota Secreta Aberta", restoredUnlocked.title)
            assertEquals("SEGREDO-EM-TEXTO-PURO-XYZ", restoredUnlocked.body)
            assertTrue(restoredUnlocked.hasScan)
            assertNotNull(restoredUnlocked.scanDataUrl)
            val restoredScanFile = File(restoredUnlocked.scanDataUrl!!)
            assertTrue(restoredScanFile.exists())
            val restoredScanBytes = restoredScanFile.readBytes()
            val restoredScanSha256 = MessageDigest.getInstance("SHA-256").digest(restoredScanBytes).joinToString("") { "%02x".format(it) }
            assertEquals(originalScanSha256, restoredScanSha256)
            assertTrue(restoredScanBytes.contentEquals(originalScanBytes))
            println("C3_SCAN_ORIGINAL: path=$originalScanPath sha256=$originalScanSha256 deletedBeforeRestore=true")
            println("C3_SCAN_RESTORED: path=${restoredScanFile.absolutePath} sha256=$restoredScanSha256 exists=${restoredScanFile.exists()}")

            val restoredProfile = prefs.userProfileFlow.first()
            assertEquals("Usuario Real", restoredProfile.name)
            assertEquals("real@example.com", restoredProfile.email)
            println("C3_RESTORED_PROFILE: name=${restoredProfile.name} email=${restoredProfile.email}")

            val v1Unlock = freshRepo.unlockAndMigrateNote("n-real-v1", "NotaV1!")
            assertTrue(v1Unlock is NoteUnlockOutcome.Success)
            val v1UnlockedNote = (v1Unlock as NoteUnlockOutcome.Success).unlockedNote
            assertEquals("Titulo V1 Privado", v1UnlockedNote.title)
            assertEquals("CORPO-V1-CONFIDENCIAL", v1UnlockedNote.body)
            println("C3_RESTORE_CONTENT_VERIFIED: addedFolders=$addedF addedNotes=$addedN scanBytes=${restoredScanBytes.size}")
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun `B2 control same import WITHOUT trigger inserts folder and all 3 notes`() = runBlocking {
        db.folderDao().insertAll(listOf(FolderEntity("notas", "Notas", sortOrder = 0)))
        val incomingFolders = listOf(Folder("f-imp-1", "Pasta Importada"))
        val incomingNotes = (1..3).map { idx ->
            Note(
                id = "n-imp-$idx",
                folderId = "f-imp-1",
                title = "Importada $idx",
                body = "Corpo $idx",
                updatedAt = "2026-12-12T10:00:00Z",
                timeFormatted = "10:00"
            )
        }
        val (addedF, addedN, skipped) = repository.importBackup(
            inFolders = incomingFolders,
            inNotes = incomingNotes,
            inProfile = null
        )
        println("B2_CONTROL_NO_TRIGGER: addedFolders=$addedF addedNotes=$addedN skipped=$skipped totalNotes=${db.noteDao().getAllOnce().size}")
        assertEquals(1, addedF)
        assertEquals(3, addedN)
        assertEquals(0, skipped)
        assertEquals(3, db.noteDao().getAllOnce().size)
    }

    @Test
    fun `B2 importBackup with EMPTY initial profile does not write profile when 3rd insert fails`() = runBlocking {
        prefs.saveUserProfile(UserProfile())
        val profileBefore = prefs.userProfileFlow.first()
        assertEquals("", profileBefore.name)

        db.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER fail_on_3rd_note_empty_prof
            BEFORE INSERT ON notes
            WHEN NEW.id = 'n-imp-3'
            BEGIN
                SELECT RAISE(ABORT, 'injected failure on 3rd note insert');
            END;
            """.trimIndent()
        )
        val incomingFolders = listOf(Folder("f-imp-1", "Pasta Importada"))
        val incomingNotes = (1..3).map { idx ->
            Note(
                id = "n-imp-$idx",
                folderId = "f-imp-1",
                title = "Importada $idx",
                body = "Corpo $idx",
                updatedAt = "2026-12-12T10:00:00Z",
                timeFormatted = "10:00"
            )
        }
        var caught: Throwable? = null
        try {
            repository.importBackup(
                inFolders = incomingFolders,
                inNotes = incomingNotes,
                inProfile = UserProfile(name = "Nao Deve Gravar", email = "nao@example.com")
            )
        } catch (t: Throwable) {
            caught = t
        }
        assertNotNull(caught)
        val profileAfter = prefs.userProfileFlow.first()
        println("B2_EMPTY_PROFILE_ROLLBACK: profileBefore=$profileBefore profileAfter=$profileAfter notesCount=${db.noteDao().getAllOnce().size}")
        assertEquals("", profileAfter.name)
        assertEquals(0, db.noteDao().getAllOnce().size)
    }

    @Test
    fun `C3 unicode password round-trip succeeds`() = runBlocking {
        val folders = listOf(Folder("notas", "Notas"))
        val note = NoteEntity(
            id = "n-uni",
            folderId = "notas",
            title = "Unicode",
            body = "Conteúdo 🔑",
            updatedAt = "2026-12-12T10:00:00Z",
            timeFormatted = "10:00",
            dateCategory = "Hoje"
        )
        val unicodePwd = "Senhã-🔑-日本語-V2!"
        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = folders,
            noteEntities = listOf(note),
            profile = UserProfile(),
            password = unicodePwd.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        val tmp = File(context.cacheDir, "unicode-v2.json").apply {
            writeText((built as BackupBuildResult.Success).json, Charsets.UTF_8)
        }
        val wrong = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(tmp), "Senha-errada".toCharArray())
        assertTrue(wrong is BackupParseResult.Error)
        val ok = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(tmp), unicodePwd.toCharArray())
        assertTrue(ok is BackupParseResult.Success)
        val parsed = (ok as BackupParseResult.Success).data
        assertEquals("Conteúdo 🔑", parsed.notes.first().body)
        println("C3_UNICODE_OK: body=${parsed.notes.first().body}")
    }

    @Test
    fun `C3 parseEncryptedBackupFromUri rejects out-of-range iterations before PBKDF2`() {
        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = listOf(
                NoteEntity(
                    id = "n-iter-open",
                    folderId = "notas",
                    title = "T",
                    body = "B",
                    updatedAt = "2026-12-12T10:00:00Z",
                    timeFormatted = "10:00",
                    dateCategory = "Hoje"
                )
            ),
            profile = UserProfile(),
            password = "SenhaValida1".toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        val obj = JsonParser.parseString((built as BackupBuildResult.Success).json).asJsonObject
        obj.getAsJsonObject("kdfParams").addProperty("iterations", CryptoConfig.MAX_PBKDF2_ITERATIONS + 1)
        val file = File(context.cacheDir, "open-iter-too-high.json").apply {
            writeText(obj.toString(), Charsets.UTF_8)
        }

        val startNs = System.nanoTime()
        val res = BackupManager.parseEncryptedBackupFromUri(
            context,
            Uri.fromFile(file),
            "SenhaValida1".toCharArray()
        )
        val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
        println("C3_OPEN_ITER_HIGH: res=$res elapsedMs=$elapsedMs")
        assertTrue(res is BackupParseResult.Error)
        assertTrue("Esperava rejeição pré-PBKDF2 (< 500ms), mas levou ${elapsedMs}ms", elapsedMs < 500L)
    }

    @Test
    fun `C3 validateKdfParams rejects iterations below MIN and above MAX before PBKDF2`() {
        val saltB64 = Base64.getEncoder().encodeToString(ByteArray(16) { 7 })
        val lowEx = assertThrows(CryptoException.InvalidKdfParametersException::class.java) {
            CryptoManager.validateKdfParams(
                KdfParams(
                    kdfAlgorithm = CryptoConfig.KDF_ID_PBKDF2_HMAC_SHA256_UTF8,
                    iterations = CryptoConfig.MIN_PBKDF2_ITERATIONS - 1,
                    keyLengthBits = CryptoConfig.AES_KEY_SIZE_BITS,
                    saltBase64 = saltB64
                )
            )
        }
        val highEx = assertThrows(CryptoException.InvalidKdfParametersException::class.java) {
            CryptoManager.validateKdfParams(
                KdfParams(
                    kdfAlgorithm = CryptoConfig.KDF_ID_PBKDF2_HMAC_SHA256_UTF8,
                    iterations = CryptoConfig.MAX_PBKDF2_ITERATIONS + 1,
                    keyLengthBits = CryptoConfig.AES_KEY_SIZE_BITS,
                    saltBase64 = saltB64
                )
            )
        }
        println("C3_VALIDATE_KDF_LOW=${lowEx.message} HIGH=${highEx.message}")
    }

    @Test
    fun `C3 wrong password on fresh database leaves db empty and creates zero scan files`() = runBlocking {
        val scanDir = File(context.filesDir, "media/scan").apply { mkdirs() }
        val scanBefore = scanDir.listFiles()?.map { it.name }?.toSet() ?: emptySet()

        val sourceScan = File(scanDir, "wrong_pwd_src.jpg").apply {
            writeBytes(realJpegBytes())
        }
        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = listOf(
                NoteEntity(
                    id = "n-wp-1",
                    folderId = "notas",
                    title = "Com Scan",
                    body = "Segredo",
                    updatedAt = "2026-12-12T10:00:00Z",
                    timeFormatted = "10:00",
                    dateCategory = "Hoje",
                    hasScan = true,
                    scanDataUrl = sourceScan.absolutePath
                )
            ),
            profile = UserProfile(),
            password = "SenhaCorreta1".toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        sourceScan.delete()
        val scanCountBeforeRestore = scanDir.listFiles()?.size ?: 0

        val backupFile = File(context.cacheDir, "wrong-pwd-fresh.json").apply {
            writeText((built as BackupBuildResult.Success).json, Charsets.UTF_8)
        }

        val freshDb = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val parseRes = BackupManager.parseEncryptedBackupFromUri(
                context,
                Uri.fromFile(backupFile),
                "SenhaIncorreta".toCharArray()
            )
            assertTrue(parseRes is BackupParseResult.Error)
            assertEquals(0, freshDb.folderDao().getAllOnce().size)
            assertEquals(0, freshDb.noteDao().getAllOnce().size)
            val scanCountAfter = scanDir.listFiles()?.size ?: 0
            assertEquals(scanCountBeforeRestore, scanCountAfter)
            println("C3_WRONG_PWD_FRESH_DB: folders=0 notes=0 scanBefore=$scanCountBeforeRestore scanAfter=$scanCountAfter existingScanFiles=${scanBefore.size}")
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun `C3 unicode password NFC vs NFD with acao-key do not open each other without normalization`() = runBlocking {
        val nfcPwd = "a\u00e7\u00e3o-\uD83D\uDD11" // "ação-🔑" em NFC
        val nfdPwd = "ac\u0327a\u0303o-\uD83D\uDD11" // "ação-🔑" em NFD (visualmente idêntica)
        assertNotEquals(nfcPwd, nfdPwd)

        val built = BackupManager.tryBuildEncryptedBackupJson(
            context = context,
            folders = listOf(Folder("notas", "Notas")),
            noteEntities = listOf(
                NoteEntity(
                    id = "n-nfc",
                    folderId = "notas",
                    title = "NFC",
                    body = "Teste NFC/NFD",
                    updatedAt = "2026-12-12T10:00:00Z",
                    timeFormatted = "10:00",
                    dateCategory = "Hoje"
                )
            ),
            profile = UserProfile(),
            password = nfcPwd.toCharArray(),
            kdfIterations = CryptoConfig.MIN_PBKDF2_ITERATIONS
        )
        assertTrue(built is BackupBuildResult.Success)
        val file = File(context.cacheDir, "nfc-nfd-test.json").apply {
            writeText((built as BackupBuildResult.Success).json, Charsets.UTF_8)
        }

        val okNfc = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(file), nfcPwd.toCharArray())
        val failNfd = BackupManager.parseEncryptedBackupFromUri(context, Uri.fromFile(file), nfdPwd.toCharArray())
        println("C3_NFC_RESULT=$okNfc")
        println("C3_NFD_RESULT=$failNfd")
        assertTrue(okNfc is BackupParseResult.Success)
        assertTrue(failNfd is BackupParseResult.Error)
    }

    private fun realJpegBytes(): ByteArray {
        val bmp = android.graphics.Bitmap.createBitmap(16, 16, android.graphics.Bitmap.Config.ARGB_8888)
        val baos = java.io.ByteArrayOutputStream()
        bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, baos)
        return baos.toByteArray()
    }

    @Test
    fun `C3 backup password validation enforces minimum length and confirmation`() {
        assertNotNull(BackupManager.validateBackupPassword("", ""))
        assertNotNull(BackupManager.validateBackupPassword("12345", "12345"))
        assertNotNull(BackupManager.validateBackupPassword("123456", "654321"))
        assertTrue(BackupManager.validateBackupPassword("123456", "123456") == null)
    }
}
