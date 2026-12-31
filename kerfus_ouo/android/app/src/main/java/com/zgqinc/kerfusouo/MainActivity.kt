package com.zgqinc.kerfusouo

import android.content.Context
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.Surface
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zgqinc.kerfusouo.ui.Expression
import com.zgqinc.kerfusouo.ui.KerfusEvent
import com.zgqinc.kerfusouo.ui.KerfusViewModel
import com.zgqinc.kerfusouo.ui.components.KerfusFaceCanvas
import com.zgqinc.kerfusouo.ui.components.SettingsSheet
import com.zgqinc.kerfusouo.ui.theme.KerfusTheme
import com.zgqinc.kerfusouo.ui.theme.LauncherIconSwitcher
import com.zgqinc.kerfusouo.ui.theme.LocalKerfusFacePalette

/**
 * Single-activity Jetpack Compose + Material 3 host for Kerfuś OuO.
 */
class MainActivity : ComponentActivity(), SensorEventListener {
    private val viewModel: KerfusViewModel by viewModels()
    private var sensorManager: SensorManager? = null
    private var accelSensor: Sensor? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        applyImmersive()

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()
            val hostView = LocalView.current

            LaunchedEffect(Unit) {
                viewModel.events.collect { event ->
                    when (event) {
                        is KerfusEvent.ToastRes -> {
                            val msg = if (event.arg != null) getString(event.resId, event.arg) else getString(event.resId)
                            val duration = if (event.longDuration) Toast.LENGTH_LONG else Toast.LENGTH_SHORT
                            Toast.makeText(this@MainActivity, msg, duration).show()
                        }
                        is KerfusEvent.Haptic -> triggerHaptic(event.durationMs)
                        is KerfusEvent.SyncIcon -> {
                            LauncherIconSwitcher.sync(this@MainActivity, event.useDynamic, event.applyWithClose)
                            if (event.applyWithClose) {
                                // Fallback close in case a ROM defers process teardown after disabling the alias.
                                finishAndRemoveTask()
                            }
                        }
                    }
                }
            }

            LaunchedEffect(uiState.settings.allowSleep) {
                if (!uiState.settings.allowSleep) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            KerfusTheme(
                themeId = uiState.settings.themeId,
                oledDynamicBg = uiState.settings.oledDynamicBg,
            ) {
                val palette = LocalKerfusFacePalette.current
                LaunchedEffect(palette.isLight) {
                    val insetsCtrl = WindowCompat.getInsetsController(window, hostView)
                    insetsCtrl.isAppearanceLightStatusBars = palette.isLight
                    insetsCtrl.isAppearanceLightNavigationBars = palette.isLight
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    KerfusFaceCanvas(
                        engine = viewModel.engine,
                        poses = uiState.poses,
                        settings = uiState.settings,
                        paused = uiState.isPaused,
                        callbacks = viewModel.engineCallbacks,
                        onOpenSettings = { viewModel.setSettingsOpen(true) },
                    )
                    if (uiState.isSettingsOpen) {
                        SettingsSheet(
                            state = uiState,
                            onDismiss = { viewModel.setSettingsOpen(false) },
                            onSelectExpr = { expr ->
                                val hold = if (expr == Expression.IDLE || expr == Expression.SLEEP) 0f else 4.2f
                                viewModel.selectExpression(expr, holdSec = hold, notify = true)
                            },
                            onUpdateSettings = viewModel::updateSettings,
                            onToggleDynamicIcon = viewModel::setDynamicIconEnabled,
                            onToggleWallpaperPalette = viewModel::toggleWallpaperPalette,
                            onToggleOledDynamicBg = viewModel::setOledDynamicBg,
                            onSelectFixedTheme = viewModel::selectFixedTheme,
                        )
                    }
                }
            }
        }

        handleShortcutIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShortcutIntent(intent)
    }

    private fun handleShortcutIntent(intent: Intent?) {
        val exprId = intent?.getStringExtra("expr") ?: return
        if (exprId.isNotEmpty()) {
            val expr = Expression.fromId(exprId)
            val hold = if (expr == Expression.IDLE || expr == Expression.SLEEP) 0f else 4.2f
            viewModel.selectExpression(expr, holdSec = hold, notify = true)
        }
    }

    private fun applyImmersive() {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    override fun onResume() {
        super.onResume()
        applyImmersive()
        accelSensor?.let { sensor ->
            sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        viewModel.setPaused(false)
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(this)
        viewModel.resetSensors()
        viewModel.setPaused(true)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val rawX = event.values[0] / 9.81f
        val rawY = event.values[1] / 9.81f
        val rawZ = event.values[2] / 9.81f
        @Suppress("DEPRECATION")
        val rotation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display?.rotation ?: Surface.ROTATION_90
        } else {
            windowManager.defaultDisplay.rotation
        }
        // Remap sensor axes into screen coordinates (matches 0u0 filterAccelerometer orientation handling).
        val (axG, ayG) = when (rotation) {
            Surface.ROTATION_90 -> -rawY to rawX
            Surface.ROTATION_180 -> rawX to -rawY
            Surface.ROTATION_270 -> rawY to -rawX
            else -> -rawX to rawY
        }
        viewModel.onAccelerometer(
            axG = axG,
            ayG = ayG,
            azG = rawZ,
            timestampNs = event.timestamp,
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun triggerHaptic(durationMs: Int) {
        val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return
        if (!vib.hasVibrator()) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createOneShot(durationMs.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(durationMs.toLong())
            }
        } catch (_: SecurityException) {
            // Ignore if vibration blocked by device policy
        }
    }
}
