package com.zgqinc.kerfusouo.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.zgqinc.kerfusouo.ui.UserSettings
import com.zgqinc.kerfusouo.ui.theme.KerfusThemeConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.kerfusDataStore: DataStore<Preferences> by preferencesDataStore(name = "kerfus_ouo_settings")

/**
 * Persists user preferences asynchronously via Jetpack DataStore Preferences.
 */
class SettingsRepository(private val appContext: Context) {

    val settingsFlow: Flow<UserSettings> = appContext.kerfusDataStore.data.map { prefs ->
        val rawTheme = prefs[Keys.THEME_ID] ?: KerfusThemeConfig.CLASSIC_ID
        val resolvedTheme = if (rawTheme == KerfusThemeConfig.DYNAMIC_ID && !KerfusThemeConfig.isDynamicSupported) {
            KerfusThemeConfig.CLASSIC_ID
        } else {
            rawTheme
        }
        val rawDynamicIcon = prefs[Keys.USE_DYNAMIC_ICON] ?: false
        UserSettings(
            lockEmotions = prefs[Keys.LOCK_EMOTIONS] ?: false,
            staticMood = prefs[Keys.STATIC_MOOD] ?: false,
            disableMouthStretch = prefs[Keys.DISABLE_MOUTH_STRETCH] ?: false,
            disableTiltWink = prefs[Keys.DISABLE_TILT_WINK] ?: false,
            disableShake = prefs[Keys.DISABLE_SHAKE] ?: false,
            allowSleep = prefs[Keys.ALLOW_SLEEP] ?: true,
            hideCornerBtn = prefs[Keys.HIDE_CORNER_BTN] ?: false,
            showToast = prefs[Keys.SHOW_TOAST] ?: false,
            mood = (prefs[Keys.MOOD] ?: 0).coerceIn(0, 20),
            themeId = resolvedTheme,
            lastFixedThemeId = prefs[Keys.LAST_FIXED_THEME_ID] ?: KerfusThemeConfig.CLASSIC_ID,
            useDynamicIcon = rawDynamicIcon && KerfusThemeConfig.isDynamicSupported,
            oledDynamicBg = prefs[Keys.OLED_DYNAMIC_BG] ?: false,
        )
    }

    suspend fun save(settings: UserSettings) {
        appContext.kerfusDataStore.edit { prefs ->
            prefs[Keys.LOCK_EMOTIONS] = settings.lockEmotions
            prefs[Keys.STATIC_MOOD] = settings.staticMood
            prefs[Keys.DISABLE_MOUTH_STRETCH] = settings.disableMouthStretch
            prefs[Keys.DISABLE_TILT_WINK] = settings.disableTiltWink
            prefs[Keys.DISABLE_SHAKE] = settings.disableShake
            prefs[Keys.ALLOW_SLEEP] = settings.allowSleep
            prefs[Keys.HIDE_CORNER_BTN] = settings.hideCornerBtn
            prefs[Keys.SHOW_TOAST] = settings.showToast
            prefs[Keys.MOOD] = settings.mood.coerceIn(0, 20)
            prefs[Keys.THEME_ID] = settings.themeId
            prefs[Keys.LAST_FIXED_THEME_ID] = settings.lastFixedThemeId
            prefs[Keys.USE_DYNAMIC_ICON] = settings.useDynamicIcon
            prefs[Keys.OLED_DYNAMIC_BG] = settings.oledDynamicBg
        }
    }

    private object Keys {
        val LOCK_EMOTIONS = booleanPreferencesKey("lock_emotions")
        val STATIC_MOOD = booleanPreferencesKey("static_mood")
        val DISABLE_MOUTH_STRETCH = booleanPreferencesKey("disable_mouth_stretch")
        val DISABLE_TILT_WINK = booleanPreferencesKey("disable_tilt_wink")
        val DISABLE_SHAKE = booleanPreferencesKey("disable_shake")
        val ALLOW_SLEEP = booleanPreferencesKey("allow_sleep")
        val HIDE_CORNER_BTN = booleanPreferencesKey("hide_corner_btn")
        val SHOW_TOAST = booleanPreferencesKey("show_toast")
        val MOOD = intPreferencesKey("mood")
        val THEME_ID = stringPreferencesKey("theme_id")
        val LAST_FIXED_THEME_ID = stringPreferencesKey("last_fixed_theme_id")
        val USE_DYNAMIC_ICON = booleanPreferencesKey("use_dynamic_icon")
        val OLED_DYNAMIC_BG = booleanPreferencesKey("oled_dynamic_bg")
    }
}
