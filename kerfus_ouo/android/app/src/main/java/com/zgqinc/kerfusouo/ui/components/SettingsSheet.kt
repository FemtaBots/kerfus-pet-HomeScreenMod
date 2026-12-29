package com.zgqinc.kerfusouo.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zgqinc.kerfusouo.R
import com.zgqinc.kerfusouo.ui.Expression
import com.zgqinc.kerfusouo.ui.KerfusUiState
import com.zgqinc.kerfusouo.ui.UserSettings
import com.zgqinc.kerfusouo.ui.theme.KerfusThemeConfig
import kotlin.math.roundToInt

/**
 * Material 3 settings sheet. Dynamic Monet colors apply to the sheet and face ONLY when
 * the Wallpaper palette chip is active; the themed launcher icon switch is independent.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    state: KerfusUiState,
    onDismiss: () -> Unit,
    onSelectExpr: (Expression) -> Unit,
    onUpdateSettings: ((UserSettings) -> UserSettings) -> Unit,
    onToggleDynamicIcon: (Boolean) -> Unit,
    onToggleWallpaperPalette: () -> Unit,
    onSelectFixedTheme: (String) -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val settings = state.settings
    val dynamicSupported = KerfusThemeConfig.isDynamicSupported
    val dynamicPaletteActive = dynamicSupported && settings.themeId == KerfusThemeConfig.DYNAMIC_ID
    val dynamicIconEnabled = dynamicSupported && settings.useDynamicIcon
    val isDark = isSystemInDarkTheme()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.titleLarge,
                )
                IconButton(onClick = onDismiss) {
                    Icon(
                        painter = painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.cd_close),
                    )
                }
            }

            SectionTitle(stringResource(R.string.section_expressions))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (expr in Expression.entries) {
                    FilterChip(
                        selected = expr == state.currentExpr,
                        onClick = {
                            onSelectExpr(expr)
                            onDismiss()
                        },
                        label = { Text(stringResource(expr.labelRes)) },
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            SectionTitle(stringResource(R.string.section_theme_icon))

            ToggleRow(
                title = stringResource(
                    if (dynamicSupported) R.string.label_dynamic_icon else R.string.label_dynamic_icon_unsupported
                ),
                checked = dynamicIconEnabled,
                enabled = dynamicSupported && !state.isApplyingIcon,
                onCheckedChange = onToggleDynamicIcon,
            )
            Text(
                text = stringResource(R.string.hint_dynamic_icon),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for (preset in KerfusThemeConfig.FIXED_THEMES) {
                    val active = preset.id == settings.themeId
                    val presetLabel = stringResource(preset.labelRes)
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color(preset.fg))
                            .border(
                                width = if (active) 3.dp else 1.5.dp,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape = CircleShape,
                            )
                            .clickable { onSelectFixedTheme(preset.id) }
                            .semantics { contentDescription = presetLabel },
                    )
                }
                if (dynamicSupported) {
                    val mdyPreview = KerfusThemeConfig.resolveDynamic(context, isDark)
                    FilterChip(
                        selected = dynamicPaletteActive,
                        onClick = onToggleWallpaperPalette,
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(Color(mdyPreview.fg))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                            )
                        },
                        label = { Text(stringResource(R.string.chip_wallpaper)) },
                    )
                }
            }
            Text(
                text = stringResource(
                    if (dynamicPaletteActive) R.string.hint_palette_dynamic else R.string.hint_palette_fixed
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            SectionTitle(stringResource(R.string.section_interactions))

            ToggleRow(stringResource(R.string.toggle_lock_emotions), settings.lockEmotions) { v ->
                onUpdateSettings { it.copy(lockEmotions = v) }
            }
            ToggleRow(stringResource(R.string.toggle_static_mood), settings.staticMood) { v ->
                onUpdateSettings { it.copy(staticMood = v) }
            }
            ToggleRow(stringResource(R.string.toggle_disable_mouth_stretch), settings.disableMouthStretch) { v ->
                onUpdateSettings { it.copy(disableMouthStretch = v) }
            }
            ToggleRow(stringResource(R.string.toggle_disable_tilt_wink), settings.disableTiltWink) { v ->
                onUpdateSettings { it.copy(disableTiltWink = v) }
            }
            ToggleRow(stringResource(R.string.toggle_allow_sleep), settings.allowSleep) { v ->
                onUpdateSettings { it.copy(allowSleep = v) }
            }
            ToggleRow(stringResource(R.string.toggle_hide_corner_btn), settings.hideCornerBtn) { v ->
                onUpdateSettings { it.copy(hideCornerBtn = v) }
            }
            ToggleRow(stringResource(R.string.toggle_show_toast), settings.showToast) { v ->
                onUpdateSettings { it.copy(showToast = v) }
            }

            Spacer(modifier = Modifier.height(4.dp))
            SectionTitle(stringResource(R.string.label_mood_value, settings.mood))
            Slider(
                value = settings.mood.toFloat(),
                onValueChange = { value ->
                    val rounded = value.roundToInt().coerceIn(0, 20)
                    onUpdateSettings { it.copy(mood = rounded) }
                },
                valueRange = 0f..20f,
                steps = 19,
            )

            Text(
                text = "github.com/ZGQ-inc/kerfus-pet · MIT / CC BY-NC-SA 4.0",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ZGQ-inc/kerfus-pet"))
                        )
                    }
                    .padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun ToggleRow(
    title: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        )
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
        )
    }
}
