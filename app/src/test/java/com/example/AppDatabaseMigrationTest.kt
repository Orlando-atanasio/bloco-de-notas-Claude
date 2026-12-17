package com.example

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.local.NoteEntity
import com.example.ui.viewmodel.NotesViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AppDatabaseMigrationTest {

    private lateinit var context: Context
    private val createdDbNames = mutableListOf<String>()

    companion object {
        // Exact DDL reconstructed from V1 AppDatabase (app/schemas/com.example.data.local.AppDatabase/1.json)
        private const val V1_IDENTITY_HASH = "aeefbe2f812073dd3d106f158ae1c984"
        private const val V2_IDENTITY_HASH = "4d5728a79705d0be205957c6544a705d"

        private const val CREATE_FOLDERS_V1 =
            "CREATE TABLE IF NOT EXISTS `folders` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `icon` TEXT, `isSmart` INTEGER NOT NULL, `isSystemRoot` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, PRIMARY KEY(`id`))"

        private const val CREATE_NOTES_V1 =
            "CREATE TABLE IF NOT EXISTS `notes` (`id` TEXT NOT NULL, `folderId` TEXT NOT NULL, `title` TEXT NOT NULL, `body` TEXT NOT NULL, `updatedAt` TEXT NOT NULL, `timeFormatted` TEXT NOT NULL, `dateCategory` TEXT NOT NULL, `isPinned` INTEGER NOT NULL, `isLocked` INTEGER NOT NULL, `lockSalt` TEXT, `lockHash` TEXT, `passwordHint` TEXT, `checklistJson` TEXT, `tableJson` TEXT, `subtitle` TEXT, `hasScan` INTEGER NOT NULL, `scanDataUrl` TEXT, `drawingDataUrl` TEXT, `deletedAt` TEXT, `formatJson` TEXT, `bodySpansJson` TEXT, `pageBackground` TEXT, `pageColor` TEXT, PRIMARY KEY(`id`))"
    }

    private class LegacyV1SqliteHelper(
        context: Context,
        dbName: String
    ) : SQLiteOpenHelper(context, dbName, null, 1) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(CREATE_FOLDERS_V1)
            db.execSQL(CREATE_NOTES_V1)
            db.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
            db.execSQL("INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '$V1_IDENTITY_HASH')")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        createdDbNames.forEach { context.deleteDatabase(it) }
    }

    private fun waitUntilIdle(timeoutMs: Long = 5000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition() && System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
    }

    private fun seedV1Database(dbName: String) {
        createdDbNames.add(dbName)
        context.deleteDatabase(dbName)
        LegacyV1SqliteHelper(context, dbName).use { helper ->
            val sqlDb = helper.writableDatabase
            sqlDb.execSQL(
                "INSERT INTO folders (id, name, icon, isSmart, isSystemRoot, sortOrder) VALUES (?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>("all", "Todas no Meu Phone", null, 0, 1, 0)
            )
            sqlDb.execSQL(
                "INSERT INTO folders (id, name, icon, isSmart, isSystemRoot, sortOrder) VALUES (?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>("notas", "Notas", null, 0, 0, 1)
            )
            sqlDb.execSQL(
                "INSERT INTO folders (id, name, icon, isSmart, isSystemRoot, sortOrder) VALUES (?, ?, ?, ?, ?, ?)",
                arrayOf<Any?>("folder-trabalho", "Trabalho", "work", 0, 0, 2)
            )

            // 1. Unlocked normal note
            sqlDb.execSQL(
                """
                INSERT INTO notes (
                    id, folderId, title, body, updatedAt, timeFormatted, dateCategory,
                    isPinned, isLocked, lockSalt, lockHash, passwordHint,
                    checklistJson, tableJson, subtitle, hasScan, scanDataUrl, drawingDataUrl,
                    deletedAt, formatJson, bodySpansJson, pageBackground, pageColor
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    "note-normal", "notas", "Reunião Segunda", "Revisar orçamento trimestral.",
                    "2026-12-05T10:15:00Z", "10:15", "Hoje",
                    1, 0, null, null, null,
                    null, null, "Alinhamento", 0, null, null,
                    null, """{"hierarchy":"title","bold":true}""",
                    """[{"text":"Revisar ","bold":true}]""", "lines", "#FDF6E3"
                )
            )

            // 2. Legacy locked note
            sqlDb.execSQL(
                """
                INSERT INTO notes (
                    id, folderId, title, body, updatedAt, timeFormatted, dateCategory,
                    isPinned, isLocked, lockSalt, lockHash, passwordHint,
                    checklistJson, tableJson, subtitle, hasScan, scanDataUrl, drawingDataUrl,
                    deletedAt, formatJson, bodySpansJson, pageBackground, pageColor
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    "note-locked-legacy", "folder-trabalho", "Cofre Senhas", "PIN-4921",
                    "2026-12-05T09:00:00Z", "09:00", "Hoje",
                    0, 1, "salt_abc_123", "hash_deadbeef_456", "meu pin",
                    null, null, null, 0, null, null,
                    null, null, null, null, null
                )
            )

            // 3. Note with checklist and table
            sqlDb.execSQL(
                """
                INSERT INTO notes (
                    id, folderId, title, body, updatedAt, timeFormatted, dateCategory,
                    isPinned, isLocked, lockSalt, lockHash, passwordHint,
                    checklistJson, tableJson, subtitle, hasScan, scanDataUrl, drawingDataUrl,
                    deletedAt, formatJson, bodySpansJson, pageBackground, pageColor
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    "note-structured", "folder-trabalho", "Compras & Planilha", "Lista da obra",
                    "2026-12-04T18:30:00Z", "18:30", "Ontem",
                    0, 0, null, null, null,
                    """[{"id":"c1","text":"Cimento","checked":true}]""",
                    """{"headers":["Item","Qtd"],"rows":[["Tinta","2"]]}""",
                    null, 0, null, null,
                    null, null, null, null, null
                )
            )

            // 4. Trashed note
            sqlDb.execSQL(
                """
                INSERT INTO notes (
                    id, folderId, title, body, updatedAt, timeFormatted, dateCategory,
                    isPinned, isLocked, lockSalt, lockHash, passwordHint,
                    checklistJson, tableJson, subtitle, hasScan, scanDataUrl, drawingDataUrl,
                    deletedAt, formatJson, bodySpansJson, pageBackground, pageColor
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    "note-trash", "notas", "Rascunho Antigo", "Texto descartado",
                    "2026-12-01T14:00:00Z", "14:00", "Anterior",
                    0, 0, null, null, null,
                    null, null, null, 0, null, null,
                    "2026-12-02T08:00:00Z", null, null, null, null
                )
            )

            // 5. Note with attachment reference
            sqlDb.execSQL(
                """
                INSERT INTO notes (
                    id, folderId, title, body, updatedAt, timeFormatted, dateCategory,
                    isPinned, isLocked, lockSalt, lockHash, passwordHint,
                    checklistJson, tableJson, subtitle, hasScan, scanDataUrl, drawingDataUrl,
                    deletedAt, formatJson, bodySpansJson, pageBackground, pageColor
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """.trimIndent(),
                arrayOf<Any?>(
                    "note-attachment", "notas", "Comprovante", "Recibo digitalizado",
                    "2026-12-03T11:20:00Z", "11:20", "Anterior",
                    0, 0, null, null, null,
                    null, null, null, 1, "/data/user/0/app/files/media/scan/scan_999.jpg", "data:image/png;base64,iVBOR",
                    null, null, null, null, null
                )
            )
        }
    }

    @Test
    fun `real migration v1 to v2 preserves all records legacy locks attachments and column defaults`() = runBlocking {
        val dbName = "migration_v1_to_v2_test.db"
        seedV1Database(dbName)

        // Confirm DB on disk is actually version 1 before Room opens it
        val preUpgradeVersion = SQLiteDatabase.openDatabase(
            context.getDatabasePath(dbName).absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        ).use { it.version }
        assertEquals(1, preUpgradeVersion)

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()

        try {
            // Trigger RoomOpenHelper migration + schema validation + DAO queries
            val folders = migratedDb.folderDao().getAllOnce()
            val notes = migratedDb.noteDao().getAllOnce()

            assertEquals(3, folders.size)
            val customFolder = folders.first { it.id == "folder-trabalho" }
            assertEquals("Trabalho", customFolder.name)
            assertEquals("work", customFolder.icon)
            assertFalse(customFolder.isSmart)
            assertFalse(customFolder.isSystemRoot)
            assertEquals(2, customFolder.sortOrder)

            assertEquals(5, notes.size)

            // 1. Unlocked normal note preserved completely
            val normal = notes.first { it.id == "note-normal" }
            assertEquals("Reunião Segunda", normal.title)
            assertEquals("Revisar orçamento trimestral.", normal.body)
            assertEquals("Alinhamento", normal.subtitle)
            assertTrue(normal.isPinned)
            assertFalse(normal.isLocked)
            assertEquals("""{"hierarchy":"title","bold":true}""", normal.formatJson)
            assertEquals("""[{"text":"Revisar ","bold":true}]""", normal.bodySpansJson)
            assertEquals("lines", normal.pageBackground)
            assertEquals("#FDF6E3", normal.pageColor)
            assertEquals(0, normal.cryptoVersion)
            assertNull(normal.encryptedEnvelopeJson)
            assertNull(normal.encryptedScanPath)

            // 2. Legacy locked note preserved completely (NOT encrypted, NOT modified)
            val legacyLocked = notes.first { it.id == "note-locked-legacy" }
            assertEquals("Cofre Senhas", legacyLocked.title)
            assertEquals("PIN-4921", legacyLocked.body)
            assertTrue(legacyLocked.isLocked)
            assertEquals("salt_abc_123", legacyLocked.lockSalt)
            assertEquals("hash_deadbeef_456", legacyLocked.lockHash)
            assertEquals("meu pin", legacyLocked.passwordHint)
            assertEquals(0, legacyLocked.cryptoVersion)
            assertNull(legacyLocked.encryptedEnvelopeJson)
            assertNull(legacyLocked.encryptedScanPath)

            // 3. Checklist + Table note preserved completely
            val structured = notes.first { it.id == "note-structured" }
            assertEquals("""[{"id":"c1","text":"Cimento","checked":true}]""", structured.checklistJson)
            assertEquals("""{"headers":["Item","Qtd"],"rows":[["Tinta","2"]]}""", structured.tableJson)
            assertEquals(0, structured.cryptoVersion)
            assertNull(structured.encryptedEnvelopeJson)
            assertNull(structured.encryptedScanPath)

            // 4. Trashed note preserved completely
            val trashed = notes.first { it.id == "note-trash" }
            assertEquals("2026-12-02T08:00:00Z", trashed.deletedAt)
            assertEquals("Texto descartado", trashed.body)
            assertEquals(0, trashed.cryptoVersion)
            assertNull(trashed.encryptedEnvelopeJson)
            assertNull(trashed.encryptedScanPath)

            // 5. Attachment note preserved completely
            val attachment = notes.first { it.id == "note-attachment" }
            assertTrue(attachment.hasScan)
            assertEquals("/data/user/0/app/files/media/scan/scan_999.jpg", attachment.scanDataUrl)
            assertEquals("data:image/png;base64,iVBOR", attachment.drawingDataUrl)
            assertEquals(0, attachment.cryptoVersion)
            assertNull(attachment.encryptedEnvelopeJson)
            assertNull(attachment.encryptedScanPath)

            // Inspect SQLite metadata directly: user_version = 2, identity_hash = V2, exact PRAGMA table_info
            val sqliteDb = migratedDb.openHelper.writableDatabase
            sqliteDb.query("PRAGMA user_version").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(2, cursor.getInt(0))
            }
            sqliteDb.query("SELECT identity_hash FROM room_master_table WHERE id = 42").use { cursor ->
                assertTrue(cursor.moveToFirst())
                assertEquals(V2_IDENTITY_HASH, cursor.getString(0))
            }

            val columnInfo = mutableMapOf<String, Triple<String, Int, String?>>()
            sqliteDb.query("PRAGMA table_info(notes)").use { cursor ->
                val nameIdx = cursor.getColumnIndexOrThrow("name")
                val typeIdx = cursor.getColumnIndexOrThrow("type")
                val notNullIdx = cursor.getColumnIndexOrThrow("notnull")
                val dfltIdx = cursor.getColumnIndexOrThrow("dflt_value")
                while (cursor.moveToNext()) {
                    columnInfo[cursor.getString(nameIdx)] = Triple(
                        cursor.getString(typeIdx),
                        cursor.getInt(notNullIdx),
                        if (cursor.isNull(dfltIdx)) null else cursor.getString(dfltIdx)
                    )
                }
            }
            assertEquals(Triple("INTEGER", 1, "0"), columnInfo["cryptoVersion"])
            assertEquals(Triple("TEXT", 0, "NULL"), columnInfo["encryptedEnvelopeJson"])
            assertEquals(Triple("TEXT", 0, "NULL"), columnInfo["encryptedScanPath"])

            // Verify new writes succeed against the migrated V2 database and default columns work
            migratedDb.noteDao().upsert(
                NoteEntity(
                    id = "note-new-v2",
                    folderId = "notas",
                    title = "Nova V2",
                    body = "Escrita pós-migração",
                    updatedAt = "2026-12-06T12:00:00Z",
                    timeFormatted = "12:00",
                    dateCategory = "Hoje"
                )
            )
            val inserted = migratedDb.noteDao().getAllOnce().first { it.id == "note-new-v2" }
            assertEquals(0, inserted.cryptoVersion)
            assertNull(inserted.encryptedEnvelopeJson)
            assertNull(inserted.encryptedScanPath)
        } finally {
            migratedDb.close()
        }
    }

    @Test
    fun `fresh install opens cleanly at Room schema v2`() = runBlocking {
        val dbName = "fresh_v2_test.db"
        createdDbNames.add(dbName)
        context.deleteDatabase(dbName)

        val freshDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(AppDatabase.MIGRATION_1_2)
            .allowMainThreadQueries()
            .build()
        try {
            freshDb.noteDao().upsert(
                NoteEntity(
                    id = "fresh-1",
                    folderId = "notas",
                    title = "Instalação Nova",
                    body = "Conteúdo normal",
                    updatedAt = "2026-12-06T12:00:00Z",
                    timeFormatted = "12:00",
                    dateCategory = "Hoje"
                )
            )
            val all = freshDb.noteDao().getAllOnce()
            assertEquals(1, all.size)
            assertEquals(0, all.first().cryptoVersion)
            assertNull(all.first().encryptedEnvelopeJson)
            assertNull(all.first().encryptedScanPath)
        } finally {
            freshDb.close()
        }
    }

    @Test
    fun `viewModel database builder migrates pre-existing v1 anote_voce db without data loss`() {
        val dbName = "anote_voce.db"
        seedV1Database(dbName)

        val app = context.applicationContext as Application
        val viewModel = NotesViewModel(app)
        waitUntilIdle {
            viewModel.notes.value.any { it.id == "note-locked-legacy" }
        }
        val loadedNotes = viewModel.notes.value
        assertNotNull(loadedNotes.firstOrNull { it.id == "note-normal" })
        val locked = loadedNotes.first { it.id == "note-locked-legacy" }
        assertTrue(locked.isLocked)
        assertEquals("salt_abc_123", locked.lockSalt)
        assertEquals("hash_deadbeef_456", locked.lockHash)
        assertEquals("meu pin", locked.passwordHint)
    }

    @Test
    fun `exported Room v1 and v2 schema files are present and match versions`() {
        val schemaDir = File("schemas/com.example.data.local.AppDatabase")
        val resolvedDir = if (schemaDir.exists()) schemaDir else File("app/schemas/com.example.data.local.AppDatabase")
        val v1File = File(resolvedDir, "1.json")
        val v2File = File(resolvedDir, "2.json")

        assertTrue("1.json deve existir em ${resolvedDir.path}", v1File.exists())
        assertTrue("2.json deve existir em ${resolvedDir.path}", v2File.exists())

        val v1Json = v1File.readText()
        val v2Json = v2File.readText()
        assertTrue(v1Json.contains("\"version\": 1"))
        assertTrue(v1Json.contains(V1_IDENTITY_HASH))
        assertTrue(v2Json.contains("\"version\": 2"))
        assertTrue(v2Json.contains(V2_IDENTITY_HASH))
        assertTrue(v2Json.contains("\"columnName\": \"cryptoVersion\""))
        assertTrue(v2Json.contains("\"columnName\": \"encryptedEnvelopeJson\""))
        assertTrue(v2Json.contains("\"columnName\": \"encryptedScanPath\""))
    }
}
