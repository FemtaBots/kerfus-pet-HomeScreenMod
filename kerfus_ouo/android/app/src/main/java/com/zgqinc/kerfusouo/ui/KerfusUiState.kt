package com.zgqinc.kerfusouo.ui

import com.zgqinc.kerfusouo.data.KerfusPoseBundle
import com.zgqinc.kerfusouo.ui.theme.KerfusThemeConfig

enum class Expression(val id: String, val label: String) {
    IDLE("idle", "待机"),
    HAPPY_1("happy_1", "开心 ><"),
    HAPPY_2("happy_2", "歪头 Wink"),
    HAPPY_3("happy_3", "星星眼"),
    ANGRY_1("angry_1", "生气"),
    ANGRY_2("angry_2", "暴怒"),
    SLEEP("sleep", "睡觉"),
    DIZZY("dizzy", "眩晕");

    companion object {
        fun fromId(id: String?): Expression = entries.firstOrNull { it.id == id } ?: IDLE
    }
}

data class UserSettings(
    val lockEmotions: Boolean = false,
    val staticMood: Boolean = false,
    val disableMouthStretch: Boolean = false,
    val disableTiltWink: Boolean = false,
    val allowSleep: Boolean = true,
    val hideCornerBtn: Boolean = false,
    val showToast: Boolean = false,
    val mood: Int = 0,
    val themeId: String = KerfusThemeConfig.CLASSIC_ID,
    val lastFixedThemeId: String = KerfusThemeConfig.CLASSIC_ID,
)

data class KerfusUiState(
    val settings: UserSettings = UserSettings(),
    val currentExpr: Expression = Expression.IDLE,
    val poses: KerfusPoseBundle? = null,
    val isPaused: Boolean = false,
    val isSettingsOpen: Boolean = false,
)

sealed interface KerfusEvent {
    data class Toast(val message: String) : KerfusEvent
    data class Haptic(val durationMs: Int) : KerfusEvent
    data class SyncIcon(val useDynamic: Boolean) : KerfusEvent
}
