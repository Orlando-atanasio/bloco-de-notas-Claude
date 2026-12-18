package com.example.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "folders")
data class FolderEntity(
    @PrimaryKey val id: String,
    val name: String,
    val icon: String? = null,
    val isSmart: Boolean = false,
    val isSystemRoot: Boolean = false,
    val sortOrder: Int = 0
)

@Entity(tableName = "notes")
data class NoteEntity(
    @PrimaryKey val id: String,
    val folderId: String,
    val title: String,
    val body: String,
    val updatedAt: String,
    val timeFormatted: String,
    val dateCategory: String,
    val isPinned: Boolean = false,
    val isLocked: Boolean = false,
    val lockSalt: String? = null,
    val lockHash: String? = null,
    val passwordHint: String? = null,
    val checklistJson: String? = null,
    val tableJson: String? = null,
    val subtitle: String? = null,
    val hasScan: Boolean = false,
    val scanDataUrl: String? = null,
    val drawingDataUrl: String? = null,
    val deletedAt: String? = null,
    val formatJson: String? = null,
    val bodySpansJson: String? = null,
    val pageBackground: String? = null,
    val pageColor: String? = null,
    @ColumnInfo(defaultValue = "0")
    val cryptoVersion: Int = 0,
    @ColumnInfo(defaultValue = "NULL")
    val encryptedEnvelopeJson: String? = null,
    @ColumnInfo(defaultValue = "NULL")
    val encryptedScanPath: String? = null
)

@Dao
interface FolderDao {
    @Query("SELECT * FROM folders ORDER BY sortOrder ASC")
    fun observeAll(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders ORDER BY sortOrder ASC")
    suspend fun getAllOnce(): List<FolderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(folders: List<FolderEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(folder: FolderEntity)

    @Query("DELETE FROM folders WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface NoteDao {
    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<NoteEntity>>

    @Query("SELECT * FROM notes ORDER BY updatedAt DESC")
    suspend fun getAllOnce(): List<NoteEntity>

    @Query("SELECT * FROM notes WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): NoteEntity?

    @Query("SELECT * FROM notes WHERE deletedAt IS NOT NULL")
    suspend fun getTrashedOnce(): List<NoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(notes: List<NoteEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(note: NoteEntity)

    @Query("DELETE FROM notes WHERE id = :id")
    suspend fun deleteById(id: String): Int

    @Query("SELECT id FROM notes WHERE deletedAt IS NOT NULL")
    suspend fun getTrashedIdsOnce(): List<String>

    @Query("DELETE FROM notes WHERE id IN (:ids) AND deletedAt IS NOT NULL")
    suspend fun deleteTrashedByIds(ids: List<String>): Int

    @Query("UPDATE notes SET folderId = :targetFolderId WHERE id = :id")
    suspend fun updateFolderId(id: String, targetFolderId: String): Int

    @Query("UPDATE notes SET deletedAt = :deletedAt WHERE id = :id AND deletedAt IS NULL")
    suspend fun markSoftDeletedIfActive(id: String, deletedAt: String): Int

    @Query("UPDATE notes SET deletedAt = NULL WHERE id = :id")
    suspend fun clearDeletedAt(id: String): Int

    @Query("DELETE FROM notes WHERE id = :id AND deletedAt IS NOT NULL")
    suspend fun deleteIfTrashed(id: String): Int

    @Query("UPDATE notes SET isPinned = CASE WHEN isPinned = 1 THEN 0 ELSE 1 END WHERE id = :id")
    suspend fun togglePinned(id: String): Int

    @Query(
        """
        UPDATE notes SET
            encryptedEnvelopeJson = :newEnvelopeJson,
            encryptedScanPath = :encryptedScanPath,
            updatedAt = :updatedAt,
            timeFormatted = :timeFormatted,
            dateCategory = :dateCategory,
            hasScan = :hasScan
        WHERE id = :id
          AND isLocked = 1
          AND cryptoVersion = 1
          AND lockSalt IS NULL
          AND lockHash IS NULL
          AND encryptedEnvelopeJson = :expectedEnvelopeJson
        """
    )
    suspend fun updateProtectedEnvelopeV1(
        id: String,
        expectedEnvelopeJson: String,
        newEnvelopeJson: String,
        updatedAt: String,
        timeFormatted: String,
        dateCategory: String,
        hasScan: Boolean,
        encryptedScanPath: String?
    ): Int

    @Query(
        """
        UPDATE notes SET
            encryptedEnvelopeJson = :newEnvelopeJson
        WHERE id = :id
          AND isLocked = 1
          AND cryptoVersion = 1
          AND lockSalt IS NULL
          AND lockHash IS NULL
          AND encryptedEnvelopeJson = :expectedEnvelopeJson
        """
    )
    suspend fun updateProtectedEnvelopePasswordV1(
        id: String,
        expectedEnvelopeJson: String,
        newEnvelopeJson: String
    ): Int
}

@Database(
    entities = [FolderEntity::class, NoteEntity::class],
    version = 2,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun folderDao(): FolderDao
    abstract fun noteDao(): NoteDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE notes ADD COLUMN cryptoVersion INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE notes ADD COLUMN encryptedEnvelopeJson TEXT DEFAULT NULL")
                db.execSQL("ALTER TABLE notes ADD COLUMN encryptedScanPath TEXT DEFAULT NULL")
            }
        }
    }
}
