package com.zgqinc.kerfusouo.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zgqinc.kerfusouo.data.KerfusPoseRepository
import com.zgqinc.kerfusouo.data.SettingsRepository
import com.zgqinc.kerfusouo.domain.FacePhysicsEngine
import com.zgqinc.kerfusouo.ui.theme.KerfusThemeConfig
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Unidirectional Data Flow (MVVM) ViewModel bridging DataStore settings,
 * async Bezier pose loading, and the headless FacePhysicsEngine.
 */
class KerfusViewModel(application: Application) : AndroidViewModel(application) {
    private val settingsRepo = SettingsRepository(application)
    private val poseRepo = KerfusPoseRepository(application)

    val engine = FacePhysicsEngine()

    private val _uiState = MutableStateFlow(KerfusUiState())
    val uiState: StateFlow<KerfusUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<KerfusEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<KerfusEvent> = _events.asSharedFlow()

    val engineCallbacks = object : FacePhysicsEngine.Callbacks {
        override fun onExpressionChanged(expr: Expression, notify: Boolean) {
            _uiState.update { it.copy(currentExpr = expr) }
            if (notify && _uiState.value.settings.showToast) {
                _events.tryEmit(KerfusEvent.Toast(expr.label))
            }
        }

        override fun onMoodChanged(newMood: Int) {
            updateSettings { it.copy(mood = newMood.coerceIn(0, 20)) }
        }

        override fun onHaptic(durationMs: Int) {
            _events.tryEmit(KerfusEvent.Haptic(durationMs))
        }

        override fun onToast(message: String) {
            _events.tryEmit(KerfusEvent.Toast(message))
        }
    }

    init {
        viewModelScope.launch {
            val loadedSettings = settingsRepo.settingsFlow.first()
            _uiState.update { it.copy(settings = loadedSettings) }
            _events.tryEmit(KerfusEvent.SyncIcon(loadedSettings.themeId == KerfusThemeConfig.DYNAMIC_ID))
        }
        viewModelScope.launch {
            runCatching { poseRepo.loadPoses() }
                .onSuccess { bundle -> _uiState.update { it.copy(poses = bundle) } }
                .onFailure { err -> _events.tryEmit(KerfusEvent.Toast("资源加载失败: ${err.message}")) }
        }
    }

    fun updateSettings(transform: (UserSettings) -> UserSettings) {
        val previous = _uiState.value.settings
        val next = transform(previous)
        if (next == previous) return
        _uiState.update { it.copy(settings = next) }
        if (next.themeId != previous.themeId) {
            _events.tryEmit(KerfusEvent.SyncIcon(next.themeId == KerfusThemeConfig.DYNAMIC_ID))
        }
        viewModelScope.launch {
            settingsRepo.save(next)
        }
    }

    fun setDynamicPaletteEnabled(enabled: Boolean) {
        if (!KerfusThemeConfig.isDynamicSupported) return
        updateSettings { cur ->
            if (enabled) {
                val fixed = if (cur.themeId != KerfusThemeConfig.DYNAMIC_ID) cur.themeId else cur.lastFixedThemeId
                cur.copy(themeId = KerfusThemeConfig.DYNAMIC_ID, lastFixedThemeId = fixed)
            } else {
                cur.copy(themeId = cur.lastFixedThemeId.ifEmpty { KerfusThemeConfig.CLASSIC_ID })
            }
        }
    }

    fun selectFixedTheme(themeId: String) {
        updateSettings { it.copy(themeId = themeId, lastFixedThemeId = themeId) }
    }

    fun selectExpression(expr: Expression, holdSec: Float = 0f, notify: Boolean = true) {
        val state = _uiState.value
        engine.setExpression(expr, state.poses, state.settings, engineCallbacks, holdSec, notify, state.isPaused)
    }

    fun triggerDizzy() {
        _events.tryEmit(KerfusEvent.Haptic(45))
        selectExpression(Expression.DIZZY, holdSec = 4.2f, notify = true)
    }

    fun setSettingsOpen(open: Boolean) {
        _uiState.update { it.copy(isSettingsOpen = open) }
    }

    fun setPaused(paused: Boolean) {
        _uiState.update { it.copy(isPaused = paused) }
    }

    fun onAccelerometer(axG: Float, ayG: Float, azG: Float) {
        val state = _uiState.value
        engine.onAccelerometer(axG, ayG, azG, state.poses, state.settings, engineCallbacks)
    }
}
