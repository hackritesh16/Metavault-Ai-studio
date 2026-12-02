package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.AppFontStyle
import com.example.domain.model.ThemeMode
import com.example.domain.model.UserSettings
import com.example.domain.model.WallpaperPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.metaVaultDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "metavault_settings"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val FONT_STYLE = stringPreferencesKey("font_style")
        val AURORA_INTENSITY = floatPreferencesKey("aurora_intensity")
        val WALLPAPER_PRESET = stringPreferencesKey("wallpaper_preset")
        val CUSTOM_WALLPAPER_URI = stringPreferencesKey("custom_wallpaper_uri")
        val WALLPAPER_DIMMING = floatPreferencesKey("wallpaper_dimming")
        val WALLPAPER_BLUR_DP = floatPreferencesKey("wallpaper_blur_dp")
        val ANIMATIONS_ENABLED = booleanPreferencesKey("animations_enabled")
        val DEFAULT_OUTPUT_FOLDER = stringPreferencesKey("default_output_folder")
        val DEFAULT_IMAGE_QUALITY = intPreferencesKey("default_image_quality")
        val SAVE_AS_COPY = booleanPreferencesKey("save_as_copy")
        val STRIP_TIMESTAMPS = booleanPreferencesKey("strip_timestamps")
        val CONNECTED_FOLDER_URIS = stringSetPreferencesKey("connected_folder_uris")
    }

    val settingsFlow: Flow<UserSettings> = context.metaVaultDataStore.data.map { prefs ->
        UserSettings(
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.DARK,
            fontStyle = prefs[Keys.FONT_STYLE]?.let { runCatching { AppFontStyle.valueOf(it) }.getOrNull() }
                ?: AppFontStyle.PLUS_JAKARTA_SANS,
            auroraIntensity = (prefs[Keys.AURORA_INTENSITY] ?: 0.72f).coerceIn(0f, 1f),
            wallpaperPreset = prefs[Keys.WALLPAPER_PRESET]?.let { runCatching { WallpaperPreset.valueOf(it) }.getOrNull() }
                ?: WallpaperPreset.AURORA_NIGHT,
            customWallpaperUri = prefs[Keys.CUSTOM_WALLPAPER_URI],
            wallpaperDimming = (prefs[Keys.WALLPAPER_DIMMING] ?: 0.18f).coerceIn(0f, 0.85f),
            wallpaperBlurDp = (prefs[Keys.WALLPAPER_BLUR_DP] ?: 6f).coerceIn(0f, 24f),
            animationsEnabled = prefs[Keys.ANIMATIONS_ENABLED] ?: true,
            defaultOutputFolderName = prefs[Keys.DEFAULT_OUTPUT_FOLDER] ?: "Downloads/MetaVault",
            defaultImageQuality = (prefs[Keys.DEFAULT_IMAGE_QUALITY] ?: 82).coerceIn(10, 100),
            saveAsCopyByDefault = prefs[Keys.SAVE_AS_COPY] ?: true,
            stripTimestampsByDefault = prefs[Keys.STRIP_TIMESTAMPS] ?: true,
            connectedFolderUris = prefs[Keys.CONNECTED_FOLDER_URIS] ?: emptySet()
        )
    }

    suspend fun updateThemeMode(mode: ThemeMode) {
        context.metaVaultDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun updateFontStyle(style: AppFontStyle) {
        context.metaVaultDataStore.edit { it[Keys.FONT_STYLE] = style.name }
    }

    suspend fun updateAuroraIntensity(value: Float) {
        context.metaVaultDataStore.edit { it[Keys.AURORA_INTENSITY] = value.coerceIn(0f, 1f) }
    }

    suspend fun updateWallpaperPreset(preset: WallpaperPreset) {
        context.metaVaultDataStore.edit { it[Keys.WALLPAPER_PRESET] = preset.name }
    }

    suspend fun setCustomWallpaper(uriString: String) {
        context.metaVaultDataStore.edit {
            it[Keys.CUSTOM_WALLPAPER_URI] = uriString
            it[Keys.WALLPAPER_PRESET] = WallpaperPreset.CUSTOM.name
        }
    }

    suspend fun updateWallpaperDimming(value: Float) {
        context.metaVaultDataStore.edit { it[Keys.WALLPAPER_DIMMING] = value.coerceIn(0f, 0.85f) }
    }

    suspend fun updateWallpaperBlur(valueDp: Float) {
        context.metaVaultDataStore.edit { it[Keys.WALLPAPER_BLUR_DP] = valueDp.coerceIn(0f, 24f) }
    }

    suspend fun updateAnimationsEnabled(enabled: Boolean) {
        context.metaVaultDataStore.edit { it[Keys.ANIMATIONS_ENABLED] = enabled }
    }

    suspend fun updateDefaultOutputFolder(folderName: String) {
        context.metaVaultDataStore.edit {
            it[Keys.DEFAULT_OUTPUT_FOLDER] = folderName.ifBlank { "Downloads/MetaVault" }
        }
    }

    suspend fun updateDefaultImageQuality(quality: Int) {
        context.metaVaultDataStore.edit { it[Keys.DEFAULT_IMAGE_QUALITY] = quality.coerceIn(10, 100) }
    }

    suspend fun updateSaveAsCopy(enabled: Boolean) {
        context.metaVaultDataStore.edit { it[Keys.SAVE_AS_COPY] = enabled }
    }

    suspend fun updateStripTimestamps(enabled: Boolean) {
        context.metaVaultDataStore.edit { it[Keys.STRIP_TIMESTAMPS] = enabled }
    }

    suspend fun addConnectedFolderUri(uriString: String) {
        context.metaVaultDataStore.edit { prefs ->
            val current = prefs[Keys.CONNECTED_FOLDER_URIS] ?: emptySet()
            prefs[Keys.CONNECTED_FOLDER_URIS] = current + uriString
        }
    }

    suspend fun removeConnectedFolderUri(uriString: String) {
        context.metaVaultDataStore.edit { prefs ->
            val current = prefs[Keys.CONNECTED_FOLDER_URIS] ?: emptySet()
            prefs[Keys.CONNECTED_FOLDER_URIS] = current - uriString
        }
    }
}
