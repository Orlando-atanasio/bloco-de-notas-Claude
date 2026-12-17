package com.example.data.local

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.PhotoTransform
import com.example.data.model.UserProfile
import com.google.gson.Gson
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.anoteDataStore: DataStore<Preferences> by preferencesDataStore(name = "anote_voce_prefs")

class NotesPreferences(private val context: Context) {
    private val gson = Gson()

    companion object {
        private val KEY_SEEDED = booleanPreferencesKey("seeded_v1")
        private val KEY_STARTER_FOLDERS_V2 = booleanPreferencesKey("starter_folders_v2")
        private val KEY_STARTER_FOLDERS_V3 = booleanPreferencesKey("starter_folders_v3")
        private val KEY_PROFILE_JSON = stringPreferencesKey("user_profile_v1")
        private val KEY_NOTES_GALLERY_VIEW = booleanPreferencesKey("notes_gallery_view")
        private val KEY_DARK_MODE = booleanPreferencesKey("dark_mode")
    }

    val notesGalleryViewFlow: Flow<Boolean> = context.anoteDataStore.data.map { prefs ->
        prefs[KEY_NOTES_GALLERY_VIEW] == true
    }

    val isDarkModeFlow: Flow<Boolean> = context.anoteDataStore.data.map { prefs ->
        prefs[KEY_DARK_MODE] == true
    }

    val userProfileFlow: Flow<UserProfile> = context.anoteDataStore.data.map { prefs ->
        val raw = prefs[KEY_PROFILE_JSON]
        if (raw.isNullOrBlank()) {
            UserProfile()
        } else {
            try {
                val p = gson.fromJson(raw, UserProfile::class.java)
                UserProfile(
                    name = p?.name ?: "",
                    phone = p?.phone ?: "",
                    email = p?.email ?: "",
                    photo = p?.photo,
                    photoTransform = p?.photoTransform?.let {
                        PhotoTransform(
                            x = it.x,
                            y = it.y,
                            scale = if (it.scale <= 0f) 1f else it.scale,
                            rotate = it.rotate
                        )
                    }
                )
            } catch (_: Exception) {
                UserProfile()
            }
        }
    }

    suspend fun isSeeded(): Boolean =
        context.anoteDataStore.data.first()[KEY_SEEDED] == true

    suspend fun markSeeded() {
        context.anoteDataStore.edit { it[KEY_SEEDED] = true }
    }

    suspend fun markStarterFoldersV2() {
        context.anoteDataStore.edit { it[KEY_STARTER_FOLDERS_V2] = true }
    }

    suspend fun hasStarterFoldersV3(): Boolean =
        context.anoteDataStore.data.first()[KEY_STARTER_FOLDERS_V3] == true

    suspend fun markStarterFoldersV3() {
        context.anoteDataStore.edit { it[KEY_STARTER_FOLDERS_V3] = true }
    }

    suspend fun saveUserProfile(profile: UserProfile) {
        context.anoteDataStore.edit {
            it[KEY_PROFILE_JSON] = gson.toJson(profile)
        }
    }

    suspend fun setNotesGalleryView(enabled: Boolean) {
        context.anoteDataStore.edit {
            it[KEY_NOTES_GALLERY_VIEW] = enabled
        }
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.anoteDataStore.edit {
            it[KEY_DARK_MODE] = enabled
        }
    }

    @VisibleForTesting
    internal suspend fun clearForTest() {
        context.anoteDataStore.edit { it.clear() }
    }
}
