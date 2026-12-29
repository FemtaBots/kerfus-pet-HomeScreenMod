package com.zgqinc.kerfusouo

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build

/**
 * Color palette resolution supporting fixed presets and opt-in Material You (API 31+).
 * Fixed presets never touch system Monet tokens.
 */
object KerfusTheme {
    const val DYNAMIC_ID = "dynamic"
    const val CLASSIC_ID = "classic"

    data class ThemePreset(
        val id: String,
        val label: String,
        val bg: Int,
        val fg: Int,
        val blushRgb: Int,
        val isLight: Boolean = false,
        val isDynamic: Boolean = false,
    )

    data class DialogPalette(
        val surface: Int,
        val border: Int,
        val text: Int,
        val muted: Int,
        val accent: Int,
        val onAccent: Int,
        val chipBg: Int,
        val chipBorder: Int,
        val link: Int,
        val isLight: Boolean,
    )

    val FIXED_THEMES: List<ThemePreset> = listOf(
        ThemePreset("classic", "经典白黑", 0xFF000000.toInt(), 0xFFFDFDFD.toInt(), 0xFF82AA),
        ThemePreset("charcoal", "深灰屏", 0xFF19191B.toInt(), 0xFFF4F4F6.toInt(), 0xFF88B2),
        ThemePreset("bellabot", "BellaBot 青", 0xFF040A10.toInt(), 0xFF6BE7FF.toInt(), 0xFF70B8),
        ThemePreset("sakura", "樱花粉", 0xFF0D060A.toInt(), 0xFFFFB6D5.toInt(), 0xFF5896),
        ThemePreset("mint", "薄荷绿", 0xFF040D0A.toInt(), 0xFF92FFD0.toInt(), 0xFF88AA),
        ThemePreset("amber", "琥珀暖", 0xFF0E0A04.toInt(), 0xFFFFD478.toInt(), 0xFF7870),
    )

    val isDynamicSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun isSystemDark(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    fun resolveFaceTheme(context: Context, themeId: String): ThemePreset {
        if (themeId == DYNAMIC_ID && isDynamicSupported) {
            return resolveDynamicFaceTheme(context)
        }
        return FIXED_THEMES.firstOrNull { it.id == themeId } ?: FIXED_THEMES.first()
    }

    private fun resolveDynamicFaceTheme(context: Context): ThemePreset {
        val dark = isSystemDark(context)
        return if (dark) {
            ThemePreset(
                id = DYNAMIC_ID,
                label = "跟随壁纸 (Material You)",
                bg = sysColor(context, android.R.color.system_neutral1_900),
                fg = sysColor(context, android.R.color.system_accent1_100),
                blushRgb = sysColor(context, android.R.color.system_accent3_200) and 0xFFFFFF,
                isLight = false,
                isDynamic = true,
            )
        } else {
            ThemePreset(
                id = DYNAMIC_ID,
                label = "跟随壁纸 (Material You)",
                bg = sysColor(context, android.R.color.system_neutral1_50),
                fg = sysColor(context, android.R.color.system_accent1_700),
                blushRgb = sysColor(context, android.R.color.system_accent3_300) and 0xFFFFFF,
                isLight = true,
                isDynamic = true,
            )
        }
    }

    fun resolveDialogPalette(context: Context, themeId: String): DialogPalette {
        if (themeId == DYNAMIC_ID && isDynamicSupported) {
            val dark = isSystemDark(context)
            return if (dark) {
                DialogPalette(
                    surface = withAlpha(sysColor(context, android.R.color.system_neutral1_900), 0xF0),
                    border = withAlpha(sysColor(context, android.R.color.system_accent2_300), 0x48),
                    text = sysColor(context, android.R.color.system_neutral1_50),
                    muted = sysColor(context, android.R.color.system_neutral2_200),
                    accent = sysColor(context, android.R.color.system_accent1_200),
                    onAccent = sysColor(context, android.R.color.system_accent1_900),
                    chipBg = withAlpha(sysColor(context, android.R.color.system_neutral2_700), 0x77),
                    chipBorder = withAlpha(sysColor(context, android.R.color.system_accent2_400), 0x55),
                    link = sysColor(context, android.R.color.system_accent1_200),
                    isLight = false,
                )
            } else {
                DialogPalette(
                    surface = withAlpha(sysColor(context, android.R.color.system_neutral1_10), 0xF5),
                    border = withAlpha(sysColor(context, android.R.color.system_accent2_500), 0x40),
                    text = sysColor(context, android.R.color.system_neutral1_900),
                    muted = sysColor(context, android.R.color.system_neutral2_700),
                    accent = sysColor(context, android.R.color.system_accent1_600),
                    onAccent = sysColor(context, android.R.color.system_neutral1_0),
                    chipBg = withAlpha(sysColor(context, android.R.color.system_accent2_100), 0xB8),
                    chipBorder = withAlpha(sysColor(context, android.R.color.system_accent2_400), 0x55),
                    link = sysColor(context, android.R.color.system_accent1_700),
                    isLight = true,
                )
            }
        }
        return DialogPalette(
            surface = 0xEE14161C.toInt(),
            border = 0x26FFFFFF,
            text = 0xFFF3F5F8.toInt(),
            muted = 0xFFB2B9C7.toInt(),
            accent = 0xFF1E93E5.toInt(),
            onAccent = 0xFFFFFFFF.toInt(),
            chipBg = 0x22FFFFFF,
            chipBorder = 0x33FFFFFF,
            link = 0xFF7ECBFF.toInt(),
            isLight = false,
        )
    }

    private fun sysColor(context: Context, resId: Int): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            context.getColor(resId)
        } else {
            @Suppress("DEPRECATION")
            context.resources.getColor(resId)
        }
    }

    fun withAlpha(color: Int, alpha: Int): Int {
        return Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))
    }
}
