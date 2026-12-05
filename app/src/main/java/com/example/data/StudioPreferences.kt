package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ai.BrollMode
import com.example.ai.ExportResolution
import com.example.ai.LanguageMode
import com.example.ai.MusicMood
import com.example.ai.SubtitleStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.studioDataStore by preferencesDataStore(name = "cutflow_studio_prefs")

data class StudioSettings(
    val defaultLanguage: LanguageMode = LanguageMode.AUTO,
    val defaultBrollMode: BrollMode = BrollMode.HYBRID,
    val defaultSubtitleStyle: SubtitleStyle = SubtitleStyle.KINETIC_POP,
    val defaultMusicMood: MusicMood = MusicMood.LOFI_CHILL,
    val defaultResolution: ExportResolution = ExportResolution.RES_1080P,
    val autoRemoveSilences: Boolean = true,
    val defaultMusicVolume: Float = 0.18f
)

class StudioPreferences(private val context: Context) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("default_language")
        val BROLL_MODE = stringPreferencesKey("default_broll_mode")
        val SUBTITLE_STYLE = stringPreferencesKey("default_subtitle_style")
        val MUSIC_MOOD = stringPreferencesKey("default_music_mood")
        val RESOLUTION = stringPreferencesKey("default_resolution")
        val REMOVE_SILENCE = booleanPreferencesKey("auto_remove_silence")
        val MUSIC_VOLUME = floatPreferencesKey("default_music_volume")
    }

    val settingsFlow: Flow<StudioSettings> = context.studioDataStore.data.map { prefs ->
        StudioSettings(
            defaultLanguage = LanguageMode.entries.firstOrNull { it.name == prefs[Keys.LANGUAGE] } ?: LanguageMode.AUTO,
            defaultBrollMode = BrollMode.entries.firstOrNull { it.name == prefs[Keys.BROLL_MODE] } ?: BrollMode.HYBRID,
            defaultSubtitleStyle = SubtitleStyle.entries.firstOrNull { it.name == prefs[Keys.SUBTITLE_STYLE] } ?: SubtitleStyle.KINETIC_POP,
            defaultMusicMood = MusicMood.entries.firstOrNull { it.name == prefs[Keys.MUSIC_MOOD] } ?: MusicMood.LOFI_CHILL,
            defaultResolution = ExportResolution.entries.firstOrNull { it.name == prefs[Keys.RESOLUTION] } ?: ExportResolution.RES_1080P,
            autoRemoveSilences = prefs[Keys.REMOVE_SILENCE] ?: true,
            defaultMusicVolume = prefs[Keys.MUSIC_VOLUME] ?: 0.18f
        )
    }

    suspend fun updateLanguage(mode: LanguageMode) {
        context.studioDataStore.edit { it[Keys.LANGUAGE] = mode.name }
    }

    suspend fun updateBrollMode(mode: BrollMode) {
        context.studioDataStore.edit { it[Keys.BROLL_MODE] = mode.name }
    }

    suspend fun updateSubtitleStyle(style: SubtitleStyle) {
        context.studioDataStore.edit { it[Keys.SUBTITLE_STYLE] = style.name }
    }

    suspend fun updateMusicMood(mood: MusicMood) {
        context.studioDataStore.edit { it[Keys.MUSIC_MOOD] = mood.name }
    }

    suspend fun updateResolution(res: ExportResolution) {
        context.studioDataStore.edit { it[Keys.RESOLUTION] = res.name }
    }

    suspend fun updateAutoRemoveSilences(enabled: Boolean) {
        context.studioDataStore.edit { it[Keys.REMOVE_SILENCE] = enabled }
    }
}
