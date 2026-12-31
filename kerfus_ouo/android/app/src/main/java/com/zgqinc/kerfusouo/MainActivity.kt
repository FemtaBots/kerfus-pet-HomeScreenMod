package com.zgqinc.kerfusouo

import android.content.Context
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
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zgqinc.kerfusouo.ui.KerfusEvent
import com.zgqinc.kerfusouo.ui.KerfusViewModel
import com.zgqinc.kerfusouo.ui.components.KerfusFaceCanvas
import com.zgqinc.kerfusouo.ui.theme.KerfusTheme

/**
 * Face-only home-app host: opens straight to the Kerfuś face, stays landscape
 * immersive, and ignores Back so the launcher never drops to a blank screen.
 */
class MainActivity : ComponentActivity(), SensorEventListener {
    private val viewModel: KerfusViewModel by viewModels()
    private var sensorManager: SensorManager? = null
    private var accelSensor: Sensor? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        applyImmersive()

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    // Home-app: stay on the face instead of finishing to a blank screen.
                }
            },
        )

        setContent {
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(Unit) {
                viewModel.events.collect { event ->
                    when (event) {
                        is KerfusEvent.Haptic -> triggerHaptic(event.durationMs)
                        is KerfusEvent.ToastRes, is KerfusEvent.SyncIcon -> Unit
                    }
                }
            }

            KerfusTheme(themeId = uiState.settings.themeId, oledDynamicBg = true) {
                Box(modifier = Modifier.fillMaxSize()) {
                    KerfusFaceCanvas(
                        engine = viewModel.engine,
                        poses = uiState.poses,
                        settings = uiState.settings,
                        paused = uiState.isPaused,
                        callbacks = viewModel.engineCallbacks,
                        onTap = viewModel::onFaceTap,
                        onLongPress = viewModel::onFaceLongPress,
                    )
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Stay on the face; do not leave the home-app.
    }

    private fun applyImmersive() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            )
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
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
