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
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.zgqinc.kerfusouo.ui.Expression
import com.zgqinc.kerfusouo.ui.KerfusUiState
import com.zgqinc.kerfusouo.ui.UserSettings
import com.zgqinc.kerfusouo.ui.theme.KerfusThemeConfig
import kotlin.math.roundToInt

/**
 * Material 3 settings sheet. Its surface, accent, switches, chips, and slider automatically
 * use dynamic Monet colors ONLY when the Material You palette is enabled.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    state: KerfusUiState,
    onDismiss: () -> Unit,
    onSelectExpr: (Expression) -> Unit,
    onUpdateSettings: ((UserSettings) -> UserSettings) -> Unit,
    onToggleDynamicPalette: (Boolean) -> Unit,
    onSelectFixedTheme: (String) -> Unit,
    onTriggerDizzy: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val settings = state.settings
    val dynamicSupported = KerfusThemeConfig.isDynamicSupported
    val dynamicEnabled = dynamicSupported && settings.themeId == KerfusThemeConfig.DYNAMIC_ID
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
                    text = "Kerfuś OuO 设置",
                    style = MaterialTheme.typography.titleLarge,
                )
                TextButton(onClick = onDismiss) {
                    Text("关闭")
                }
            }

            SectionTitle("快捷表情")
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
                        label = { Text(expr.label) },
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            SectionTitle("主题与图标")

            ToggleRow(
                title = if (dynamicSupported) "启用 Material You 动态调色盘（同步图标）" else "Material You 动态调色盘（需 Android 12+）",
                checked = dynamicEnabled,
                enabled = dynamicSupported,
                onCheckedChange = onToggleDynamicPalette,
            )
            Text(
                text = if (dynamicEnabled) {
                    "已启用壁纸取色（Material 3 动态色 + 桌面主题/单色图标）"
                } else {
                    "固定配色预设（不使用 MDY 取色与主题图标）"
                },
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
                            .semantics { contentDescription = preset.label },
                    )
                }
                if (dynamicSupported) {
                    val mdyPreview = KerfusThemeConfig.resolveDynamic(context, isDark)
                    FilterChip(
                        selected = dynamicEnabled,
                        onClick = { onToggleDynamicPalette(true) },
                        leadingIcon = {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .clip(CircleShape)
                                    .background(Color(mdyPreview.fg))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                            )
                        },
                        label = { Text("壁纸") },
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
            SectionTitle("交互开关（0u0 逻辑）")

            ToggleRow("锁定当前表情", settings.lockEmotions) { v ->
                onUpdateSettings { it.copy(lockEmotions = v) }
            }
            ToggleRow("固定心情（停止自动变化）", settings.staticMood) { v ->
                onUpdateSettings { it.copy(staticMood = v) }
            }
            ToggleRow("禁用嘴部拉伸", settings.disableMouthStretch) { v ->
                onUpdateSettings { it.copy(disableMouthStretch = v) }
            }
            ToggleRow("禁用倾斜眨眼（重力）", settings.disableTiltWink) { v ->
                onUpdateSettings { it.copy(disableTiltWink = v) }
            }
            ToggleRow("允许挂机睡觉（关闭常亮）", settings.allowSleep) { v ->
                onUpdateSettings { it.copy(allowSleep = v) }
            }
            ToggleRow("隐藏右上角按钮（双击空白打开）", settings.hideCornerBtn) { v ->
                onUpdateSettings { it.copy(hideCornerBtn = v) }
            }
            ToggleRow("显示操作提示（Toast）", settings.showToast) { v ->
                onUpdateSettings { it.copy(showToast = v) }
            }

            Spacer(modifier = Modifier.height(4.dp))
            SectionTitle("心情值：${settings.mood} / 20")
            Slider(
                value = settings.mood.toFloat(),
                onValueChange = { value ->
                    val rounded = value.roundToInt().coerceIn(0, 20)
                    onUpdateSettings { it.copy(mood = rounded) }
                },
                valueRange = 0f..20f,
                steps = 19,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "github.com/ZGQ-inc/kerfus-pet · MIT / CC BY-NC-SA 4.0",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/ZGQ-inc/kerfus-pet"))
                            )
                        },
                )
                Button(
                    onClick = {
                        onTriggerDizzy()
                        onDismiss()
                    },
                ) {
                    Text("摇晃眩晕")
                }
            }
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
