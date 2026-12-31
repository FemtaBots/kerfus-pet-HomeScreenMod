package com.zgqinc.kerfusouo.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zgqinc.kerfusouo.R
import com.zgqinc.kerfusouo.data.KerfusPoseRepository
import com.zgqinc.kerfusouo.data.SettingsRepository
import com.zgqinc.kerfusouo.domain.FaceCycleLogic
import com.zgqinc.kerfusouo.domain.FacePhysicsEngine
import com.zgqinc.kerfusouo.ui.theme.KerfusThemeConfig
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Unidirectional Data Flow (MVVM) ViewModel bridging DataStore settings,
 * async Bezier pose loading, and the headless FacePhysicsEngine.
 */
class KerfusViewModel(application: Application) : AndroidViewModel(application) {
    private val settingsRepo = SettingsRepository(application)
    private val poseRepo = KerfusPoseRepository(application)

    val engine = FacePhysicsEngine()

    private var lastInteractionMs: Long = System.currentTimeMillis()
    private var lastWinkMs: Long = 0L
    private var winkJob: Job? = null
    private var idleJob: Job? = null

    private val _uiState = MutableStateFlow(KerfusUiState())
    val uiState: StateFlow<KerfusUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<KerfusEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<KerfusEvent> = _events.asSharedFlow()

    val engineCallbacks = object : FacePhysicsEngine.Callbacks {
        override fun onExpressionChanged(expr: Expression, notify: Boolean) {
            _uiState.update { it.copy(currentExpr = expr) }
            if (notify && _uiState.value.settings.showToast) {
                _events.tryEmit(KerfusEvent.ToastRes(expr.labelRes))
            }
        }

        override fun onMoodChanged(newMood: Int) {
            updateSettings { it.copy(mood = newMood.coerceIn(0, 20)) }
        }

        override fun onHaptic(durationMs: Int) {
            _events.tryEmit(KerfusEvent.Haptic(durationMs))
        }

        override fun onEyePoked() {
            _events.tryEmit(KerfusEvent.ToastRes(R.string.toast_poked_eye))
        }
    }

    init {
        viewModelScope.launch {
            val loadedSettings = settingsRepo.settingsFlow.first()
            _uiState.update {
                it.copy(
                    settings = loadedSettings.copy(
                        lockEmotions = true,
                        staticMood = true,
                        disableMouthStretch = true,
                        allowSleep = false,
                        hideCornerBtn = true,
                        showToast = false,
                        themeId = KerfusThemeConfig.CLASSIC_ID,
                    ),
                )
            }
        }
        viewModelScope.launch {
            runCatching { poseRepo.loadPoses() }
                .onSuccess { bundle -> _uiState.update { it.copy(poses = bundle) } }
                .onFailure { err ->
                    _events.tryEmit(KerfusEvent.ToastRes(R.string.toast_load_failed, arg = err.message.orEmpty()))
                }
        }
        startIdleWinkLoop()
    }

    fun onFaceTap() {
        markInteraction()
        val next = FaceCycleLogic.nextTapFace(engine.expr)
        showFace(next)
    }

    fun onFaceLongPress() {
        markInteraction()
        showFace(FaceCycleLogic.CUTE_FACE)
        engineCallbacks.onHaptic(22)
    }

    private fun startIdleWinkLoop() {
        idleJob?.cancel()
        idleJob = viewModelScope.launch {
            while (isActive) {
                delay(FaceCycleLogic.IDLE_CHECK_MS)
                if (_uiState.value.isPaused) continue
                val now = System.currentTimeMillis()
                if (!FaceCycleLogic.shouldIdleWink(now, lastInteractionMs, lastWinkMs, engine.expr)) {
                    continue
                }
                lastWinkMs = now
                showFace(FaceCycleLogic.WINK_FACE)
                winkJob?.cancel()
                winkJob = viewModelScope.launch {
                    delay(FaceCycleLogic.WINK_DURATION_MS)
                    if (System.currentTimeMillis() - lastInteractionMs >= FaceCycleLogic.IDLE_CHECK_MS) {
                        showFace(FaceCycleLogic.DEFAULT_FACE)
                    }
                }
            }
        }
    }

    private fun markInteraction() {
        lastInteractionMs = System.currentTimeMillis()
        winkJob?.cancel()
        winkJob = null
    }

    private fun showFace(expr: Expression) {
        val state = _uiState.value
        engine.setExpression(
            expr,
            state.poses,
            state.settings.copy(lockEmotions = true),
            engineCallbacks,
            holdSec = 0f,
            notify = false,
            paused = state.isPaused,
            FacePhysicsEngine.TransitionStyle.SNAPPY,
        )
    }

    fun updateSettings(transform: (UserSettings) -> UserSettings) {
        val previous = _uiState.value.settings
        val next = transform(previous)
        if (next == previous) return
        _uiState.update { it.copy(settings = next) }
        viewModelScope.launch {
            settingsRepo.save(next)
        }
    }

    /**
     * Toggles the wallpaper-derived palette for face & M3 UI only (does not touch launcher icon).
     */
    fun toggleWallpaperPalette() {
        if (!KerfusThemeConfig.isDynamicSupported) return
        updateSettings { cur ->
            if (cur.themeId == KerfusThemeConfig.DYNAMIC_ID) {
                cur.copy(themeId = cur.lastFixedThemeId.ifEmpty { KerfusThemeConfig.CLASSIC_ID })
            } else {
                cur.copy(themeId = KerfusThemeConfig.DYNAMIC_ID, lastFixedThemeId = cur.themeId)
            }
        }
    }

    /**
     * Switches the launcher icon independently of the face palette.
     * Flushes DataStore and shows a warning Toast before closing the app to apply the alias change.
     */
    fun setDynamicIconEnabled(enabled: Boolean) {
        if (!KerfusThemeConfig.isDynamicSupported) return
        val state = _uiState.value
        if (state.isApplyingIcon || state.settings.useDynamicIcon == enabled) return
        val next = state.settings.copy(useDynamicIcon = enabled)
        _uiState.update { it.copy(settings = next, isApplyingIcon = true) }
        viewModelScope.launch {
            settingsRepo.save(next)
            // Always show this warning regardless of the interaction showToast toggle.
            _events.emit(KerfusEvent.ToastRes(R.string.toast_icon_applying_close, longDuration = true))
            delay(ICON_APPLY_DELAY_MS)
            _events.emit(KerfusEvent.SyncIcon(useDynamic = enabled, applyWithClose = true))
        }
    }

    fun selectFixedTheme(themeId: String) {
        updateSettings { it.copy(themeId = themeId, lastFixedThemeId = themeId) }
    }

    fun setOledDynamicBg(enabled: Boolean) {
        updateSettings { it.copy(oledDynamicBg = enabled) }
    }

    fun selectExpression(expr: Expression, holdSec: Float = 0f, notify: Boolean = true) {
        val state = _uiState.value
        engine.setExpression(
            expr,
            state.poses,
            state.settings,
            engineCallbacks,
            holdSec,
            notify,
            state.isPaused,
            FacePhysicsEngine.TransitionStyle.SNAPPY,
        )
    }

    fun setSettingsOpen(open: Boolean) {
        _uiState.update { it.copy(isSettingsOpen = open) }
    }

    fun setPaused(paused: Boolean) {
        _uiState.update { it.copy(isPaused = paused) }
        if (!paused) {
            lastInteractionMs = System.currentTimeMillis()
        }
    }

    fun onAccelerometer(axG: Float, ayG: Float, azG: Float, timestampNs: Long) {
        val state = _uiState.value
        engine.onAccelerometer(axG, ayG, azG, timestampNs, state.poses, state.settings, engineCallbacks)
    }

    fun resetSensors() {
        engine.resetSensors()
    }

    private companion object {
        const val ICON_APPLY_DELAY_MS = 950L
    }
}
