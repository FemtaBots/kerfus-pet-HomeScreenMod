package com.zgqinc.kerfusouo.ui.theme

import android.content.Context
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.zgqinc.kerfusouo.R

private const val THEME_ANIM_MS = 220

data class KerfusFacePalette(
    val id: String,
    @param:StringRes val labelRes: Int,
    val bg: Int,
    val fg: Int,
    val blushRgb: Int,
    val isLight: Boolean = false,
    val isDynamic: Boolean = false,
)

object KerfusThemeConfig {
    const val CLASSIC_ID = "classic"
    const val DYNAMIC_ID = "dynamic"

    val isDynamicSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val FIXED_THEMES: List<KerfusFacePalette> = listOf(
        KerfusFacePalette("classic", R.string.theme_classic, 0xFF000000.toInt(), 0xFFFDFDFD.toInt(), 0xFF82AA),
        KerfusFacePalette("charcoal", R.string.theme_charcoal, 0xFF19191B.toInt(), 0xFFF4F4F6.toInt(), 0xFF88B2),
        KerfusFacePalette("bellabot", R.string.theme_bellabot, 0xFF040A10.toInt(), 0xFF6BE7FF.toInt(), 0xFF70B8),
        KerfusFacePalette("sakura", R.string.theme_sakura, 0xFF0D060A.toInt(), 0xFFFFB6D5.toInt(), 0xFF5896),
        KerfusFacePalette("mint", R.string.theme_mint, 0xFF040D0A.toInt(), 0xFF92FFD0.toInt(), 0xFF88AA),
        KerfusFacePalette("amber", R.string.theme_amber, 0xFF0E0A04.toInt(), 0xFFFFD478.toInt(), 0xFF7870),
    )

    fun resolveFixed(themeId: String): KerfusFacePalette =
        FIXED_THEMES.firstOrNull { it.id == themeId } ?: FIXED_THEMES.first()

    fun resolveDynamic(context: Context, darkTheme: Boolean, oledBlack: Boolean = false): KerfusFacePalette {
        if (!isDynamicSupported) return FIXED_THEMES.first()
        // Pure OLED black always pairs with dark-mode accent foreground so the face stays legible in system light mode.
        val useDarkTokens = darkTheme || oledBlack
        return if (useDarkTokens) {
            KerfusFacePalette(
                id = DYNAMIC_ID,
                labelRes = R.string.theme_dynamic,
                bg = if (oledBlack) 0xFF000000.toInt() else context.getColor(android.R.color.system_neutral1_900),
                fg = context.getColor(android.R.color.system_accent1_100),
                blushRgb = context.getColor(android.R.color.system_accent3_200) and 0xFFFFFF,
                isLight = false,
                isDynamic = true,
            )
        } else {
            KerfusFacePalette(
                id = DYNAMIC_ID,
                labelRes = R.string.theme_dynamic,
                bg = context.getColor(android.R.color.system_neutral1_50),
                fg = context.getColor(android.R.color.system_accent1_700),
                blushRgb = context.getColor(android.R.color.system_accent3_300) and 0xFFFFFF,
                isLight = true,
                isDynamic = true,
            )
        }
    }
}

val LocalKerfusFacePalette = staticCompositionLocalOf { KerfusThemeConfig.FIXED_THEMES.first() }

private val DefaultFixedColorScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF1E93E5),
    onPrimary = Color.White,
    secondary = Color(0xFF6BE7FF),
    secondaryContainer = Color(0xFF193247),
    onSecondaryContainer = Color(0xFFD5ECFF),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF3F5F8),
    surface = Color(0xFF14161C),
    onSurface = Color(0xFFF3F5F8),
    surfaceVariant = Color(0xFF1F232C),
    onSurfaceVariant = Color(0xFFB2B9C7),
    surfaceContainerLowest = Color(0xFF0C0D11),
    surfaceContainerLow = Color(0xFF14161C),
    surfaceContainer = Color(0xFF181B22),
    surfaceContainerHigh = Color(0xFF1F232C),
    surfaceContainerHighest = Color(0xFF282D38),
    outline = Color(0x66FFFFFF),
    outlineVariant = Color(0x33FFFFFF),
)

/**
 * Material 3 theme wrapper. Uses official dynamicDarkColorScheme/dynamicLightColorScheme
 * ONLY when [themeId] == [KerfusThemeConfig.DYNAMIC_ID] on Android 12+.
 * Animates both the M3 surface/accent tokens and the face palette for smooth transitions.
 */
@Composable
fun KerfusTheme(
    themeId: String,
    oledDynamicBg: Boolean = false,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val useDynamic = themeId == KerfusThemeConfig.DYNAMIC_ID && KerfusThemeConfig.isDynamicSupported

    val targetColorScheme = if (useDynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (oledDynamicBg) {
            dynamicDarkColorScheme(context).copy(
                background = Color.Black,
                surface = Color.Black,
                surfaceContainerLowest = Color.Black,
                surfaceContainerLow = Color(0xFF08080A),
                surfaceContainer = Color(0xFF0D0D10),
                surfaceContainerHigh = Color(0xFF141418),
                surfaceContainerHighest = Color(0xFF1C1C22),
            )
        } else if (darkTheme) {
            dynamicDarkColorScheme(context)
        } else {
            dynamicLightColorScheme(context)
        }
    } else {
        val fixed = KerfusThemeConfig.resolveFixed(themeId)
        DefaultFixedColorScheme.copy(
            background = Color(fixed.bg),
            onPrimary = Color.White,
        )
    }

    val targetFacePalette = if (useDynamic) {
        KerfusThemeConfig.resolveDynamic(context, darkTheme, oledBlack = oledDynamicBg)
    } else {
        KerfusThemeConfig.resolveFixed(themeId)
    }

    val animSpec = tween<Color>(durationMillis = THEME_ANIM_MS, easing = FastOutSlowInEasing)
    val animatedScheme = targetColorScheme.copy(
        primary = animateColorAsState(targetColorScheme.primary, animSpec, label = "primary").value,
        onPrimary = animateColorAsState(targetColorScheme.onPrimary, animSpec, label = "onPrimary").value,
        secondary = animateColorAsState(targetColorScheme.secondary, animSpec, label = "secondary").value,
        secondaryContainer = animateColorAsState(targetColorScheme.secondaryContainer, animSpec, label = "secondaryContainer").value,
        onSecondaryContainer = animateColorAsState(targetColorScheme.onSecondaryContainer, animSpec, label = "onSecondaryContainer").value,
        background = animateColorAsState(targetColorScheme.background, animSpec, label = "background").value,
        onBackground = animateColorAsState(targetColorScheme.onBackground, animSpec, label = "onBackground").value,
        surface = animateColorAsState(targetColorScheme.surface, animSpec, label = "surface").value,
        onSurface = animateColorAsState(targetColorScheme.onSurface, animSpec, label = "onSurface").value,
        surfaceVariant = animateColorAsState(targetColorScheme.surfaceVariant, animSpec, label = "surfaceVariant").value,
        onSurfaceVariant = animateColorAsState(targetColorScheme.onSurfaceVariant, animSpec, label = "onSurfaceVariant").value,
        surfaceContainerLowest = animateColorAsState(targetColorScheme.surfaceContainerLowest, animSpec, label = "surfaceContainerLowest").value,
        surfaceContainerLow = animateColorAsState(targetColorScheme.surfaceContainerLow, animSpec, label = "surfaceContainerLow").value,
        surfaceContainer = animateColorAsState(targetColorScheme.surfaceContainer, animSpec, label = "surfaceContainer").value,
        surfaceContainerHigh = animateColorAsState(targetColorScheme.surfaceContainerHigh, animSpec, label = "surfaceContainerHigh").value,
        surfaceContainerHighest = animateColorAsState(targetColorScheme.surfaceContainerHighest, animSpec, label = "surfaceContainerHighest").value,
        outline = animateColorAsState(targetColorScheme.outline, animSpec, label = "outline").value,
        outlineVariant = animateColorAsState(targetColorScheme.outlineVariant, animSpec, label = "outlineVariant").value,
    )

    val animatedBg by animateColorAsState(Color(targetFacePalette.bg), animSpec, label = "faceBg")
    val animatedFg by animateColorAsState(Color(targetFacePalette.fg), animSpec, label = "faceFg")
    val animatedBlush by animateColorAsState(
        Color((0xFF shl 24) or (targetFacePalette.blushRgb and 0xFFFFFF)),
        animSpec,
        label = "faceBlush",
    )

    val animatedFacePalette = targetFacePalette.copy(
        bg = animatedBg.toOpaqueInt(),
        fg = animatedFg.toOpaqueInt(),
        blushRgb = animatedBlush.toOpaqueInt() and 0xFFFFFF,
    )

    CompositionLocalProvider(LocalKerfusFacePalette provides animatedFacePalette) {
        MaterialTheme(
            colorScheme = animatedScheme,
            content = content,
        )
    }
}

fun Color.toOpaqueInt(): Int = this.toArgb() or (0xFF shl 24)
