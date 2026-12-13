package com.fayrooz.motarjem.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "fayrooz_settings")

class UserPreferencesRepository(private val context: Context) {

    companion object {
        val API_KEY = stringPreferencesKey("api_key")
        val TARGET_DIALECT = stringPreferencesKey("target_dialect")
        val VOLUME_RATIO = floatPreferencesKey("volume_ratio") // Dubbing volume
        val IS_DUBBING_MUTED = booleanPreferencesKey("is_dubbing_muted")
        val ORIGINAL_VOLUME = floatPreferencesKey("original_volume")
        val IS_ORIGINAL_MUTED = booleanPreferencesKey("is_original_muted")
        val DUBBING_MODE = stringPreferencesKey("dubbing_mode")
        val SHOW_DUAL_SUBTITLES = booleanPreferencesKey("show_dual_subtitles")
        val BACKGROUND_TRANSPARENCY = floatPreferencesKey("background_transparency")
        val SUBTITLE_LINES = intPreferencesKey("subtitle_lines")
        val SUBTITLE_FONT_SIZE = floatPreferencesKey("subtitle_font_size")
        val SUBTITLE_TEXT_ALPHA = floatPreferencesKey("subtitle_text_alpha")
        val SUBTITLE_TEXT_COLOR = stringPreferencesKey("subtitle_text_color")
        val SUBTITLE_FONT_FAMILY = stringPreferencesKey("subtitle_font_family")
        val FEMALE_VOICE_ID = stringPreferencesKey("female_voice_id")
        val MALE_VOICE_ID = stringPreferencesKey("male_voice_id")
        val VOICE_SELECTION = stringPreferencesKey("voice_selection")
        val SUBTITLE_DISPLAY_MODE = stringPreferencesKey("subtitle_display_mode")

        const val MODE_HYBRID = "HYBRID"               // Voice dubbing + Live subtitles
        const val MODE_AUDIO_ONLY = "AUDIO_ONLY"       // Voice dubbing only
        const val MODE_SUBTITLE_ONLY = "SUBTITLE_ONLY" // Live subtitles only (silent mode)

    }

    val apiKeyFlow: Flow<String> = context.dataStore.data.map { ApiKeyVault.decrypt(it[API_KEY] ?: "") }.distinctUntilChanged()
    val targetDialectFlow: Flow<String> = context.dataStore.data.map { it[TARGET_DIALECT] ?: "" }.distinctUntilChanged()
    val volumeRatioFlow: Flow<Float> = context.dataStore.data.map { it[VOLUME_RATIO] ?: 1.0f }.distinctUntilChanged()
    val isDubbingMutedFlow: Flow<Boolean> = context.dataStore.data.map { it[IS_DUBBING_MUTED] ?: false }.distinctUntilChanged()
    val originalVolumeFlow: Flow<Float> = context.dataStore.data.map { it[ORIGINAL_VOLUME] ?: 0.30f }.distinctUntilChanged()
    val isOriginalMutedFlow: Flow<Boolean> = context.dataStore.data.map { it[IS_ORIGINAL_MUTED] ?: false }.distinctUntilChanged()
    val dubbingModeFlow: Flow<String> = context.dataStore.data.map { it[DUBBING_MODE] ?: MODE_HYBRID }.distinctUntilChanged()
    val showDualSubtitlesFlow: Flow<Boolean> = context.dataStore.data.map { it[SHOW_DUAL_SUBTITLES] ?: false }.distinctUntilChanged()
    val backgroundTransparencyFlow: Flow<Float> = context.dataStore.data.map { it[BACKGROUND_TRANSPARENCY] ?: 0f }.distinctUntilChanged()
    val subtitleLinesFlow: Flow<Int> = context.dataStore.data.map { it[SUBTITLE_LINES] ?: 3 }.distinctUntilChanged()
    val subtitleFontSizeFlow: Flow<Float> = context.dataStore.data.map { it[SUBTITLE_FONT_SIZE] ?: 16f }.distinctUntilChanged()
    val subtitleTextAlphaFlow: Flow<Float> = context.dataStore.data.map { it[SUBTITLE_TEXT_ALPHA] ?: 1f }.distinctUntilChanged()
    val subtitleTextColorFlow: Flow<String> = context.dataStore.data.map { it[SUBTITLE_TEXT_COLOR] ?: "WHITE" }.distinctUntilChanged()
    val subtitleFontFamilyFlow: Flow<String> = context.dataStore.data.map { it[SUBTITLE_FONT_FAMILY] ?: "SANS" }.distinctUntilChanged()
    val femaleVoiceIdFlow: Flow<String> = context.dataStore.data.map { it[FEMALE_VOICE_ID] ?: "" }.distinctUntilChanged()
    val maleVoiceIdFlow: Flow<String> = context.dataStore.data.map { it[MALE_VOICE_ID] ?: "" }.distinctUntilChanged()
    val voiceSelectionFlow: Flow<String> = context.dataStore.data.map { it[VOICE_SELECTION] ?: "DEFAULT" }.distinctUntilChanged()
    val subtitleDisplayModeFlow: Flow<String> = context.dataStore.data.map { it[SUBTITLE_DISPLAY_MODE] ?: "TRANSLATION" }.distinctUntilChanged()

    suspend fun updateApiKey(key: String) { context.dataStore.edit { it[API_KEY] = ApiKeyVault.encrypt(key) } }
    suspend fun updateTargetDialect(dialect: String) { context.dataStore.edit { it[TARGET_DIALECT] = dialect } }
    suspend fun updateVolumeRatio(ratio: Float) { context.dataStore.edit { it[VOLUME_RATIO] = ratio } }
    suspend fun updateDubbingMuted(muted: Boolean) { context.dataStore.edit { it[IS_DUBBING_MUTED] = muted } }
    suspend fun updateOriginalVolume(volume: Float) { context.dataStore.edit { it[ORIGINAL_VOLUME] = volume } }
    suspend fun updateOriginalMuted(muted: Boolean) { context.dataStore.edit { it[IS_ORIGINAL_MUTED] = muted } }
    suspend fun updateDubbingMode(mode: String) { context.dataStore.edit { it[DUBBING_MODE] = mode } }
    suspend fun updateShowDualSubtitles(show: Boolean) { context.dataStore.edit { it[SHOW_DUAL_SUBTITLES] = show } }
    suspend fun updateBackgroundTransparency(value: Float) { context.dataStore.edit { it[BACKGROUND_TRANSPARENCY] = value.coerceIn(0f, 100f) } }
    suspend fun updateSubtitleLines(value: Int) { context.dataStore.edit { it[SUBTITLE_LINES] = value.coerceIn(1, 8) } }
    suspend fun updateSubtitleFontSize(value: Float) { context.dataStore.edit { it[SUBTITLE_FONT_SIZE] = value.coerceIn(10f, 32f) } }
    suspend fun updateSubtitleTextAlpha(value: Float) { context.dataStore.edit { it[SUBTITLE_TEXT_ALPHA] = value.coerceIn(0f, 1f) } }
    suspend fun updateSubtitleTextColor(value: String) { context.dataStore.edit { it[SUBTITLE_TEXT_COLOR] = value } }
    suspend fun updateSubtitleFontFamily(value: String) { context.dataStore.edit { it[SUBTITLE_FONT_FAMILY] = value } }
    suspend fun updateFemaleVoiceId(value: String) { context.dataStore.edit { it[FEMALE_VOICE_ID] = value } }
    suspend fun updateMaleVoiceId(value: String) { context.dataStore.edit { it[MALE_VOICE_ID] = value } }
    suspend fun updateVoiceSelection(value: String) { context.dataStore.edit { it[VOICE_SELECTION] = value } }
    suspend fun updateSubtitleDisplayMode(value: String) { context.dataStore.edit { it[SUBTITLE_DISPLAY_MODE] = value } }
}
