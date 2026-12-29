package com.zgqinc.kerfusouo

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.view.View
import android.view.Window
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.Toast
import kotlin.math.abs

/**
 * Fullscreen landscape host Activity implementing 0u0-derived sensor/touch bindings,
 * SharedPreferences persistence, opt-in Material You dynamic palette & icon switching,
 * and launcher shortcuts.
 */
class MainActivity : Activity(), SensorEventListener, KerfusFaceView.Listener {
    private lateinit var faceView: KerfusFaceView
    private var sensorManager: SensorManager? = null
    private var accelSensor: Sensor? = null
    private var vibrator: Vibrator? = null
    private lateinit var prefs: SharedPreferences

    private var hasLastAccel = false
    private var lastAx = 0f
    private var lastAy = 0f
    private var lastAz = 0f
    private var shakeEnergy = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        @Suppress("DEPRECATION")
        window.addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)

        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        @Suppress("DEPRECATION")
        vibrator = getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        accelSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        faceView = KerfusFaceView(this, this)
        loadPrefs()
        setContentView(faceView)
        applyThemeBars()
        applyImmersive()
        LauncherIconSwitcher.sync(this, faceView.themeId == KerfusTheme.DYNAMIC_ID)
        handleShortcutIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        handleShortcutIntent(intent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Re-resolve Material You palette live when system light/dark mode or wallpaper changes.
        if (faceView.themeId == KerfusTheme.DYNAMIC_ID) {
            applyThemeBars()
            faceView.notifyThemeChanged()
        }
    }

    private fun handleShortcutIntent(intent: Intent?) {
        val expr = intent?.getStringExtra("expr") ?: return
        if (expr.isNotEmpty()) {
            val hold = if (expr == "idle" || expr == "sleep") 0f else 4.2f
            faceView.setExpression(expr, hold, notify = true)
        }
    }

    private fun loadPrefs() {
        faceView.lockEmotions = prefs.getBoolean("lockEmotions", false)
        faceView.staticMood = prefs.getBoolean("staticMood", false)
        faceView.disableMouthStretch = prefs.getBoolean("disableMouthStretch", false)
        faceView.disableTiltWink = prefs.getBoolean("disableTiltWink", false)
        faceView.allowSleep = prefs.getBoolean("allowSleep", true)
        faceView.hideCornerBtn = prefs.getBoolean("hideCornerBtn", false)
        faceView.showToast = prefs.getBoolean("showToast", false)
        faceView.mood = prefs.getInt("mood", 0).coerceIn(0, 20)
        faceView.lastFixedThemeId = prefs.getString("lastFixedThemeId", KerfusTheme.CLASSIC_ID) ?: KerfusTheme.CLASSIC_ID
        val storedTheme = prefs.getString("themeId", KerfusTheme.CLASSIC_ID) ?: KerfusTheme.CLASSIC_ID
        faceView.themeId = if (storedTheme == KerfusTheme.DYNAMIC_ID && !KerfusTheme.isDynamicSupported) {
            KerfusTheme.CLASSIC_ID
        } else {
            storedTheme
        }
        faceView.applyKeepScreenOn()
    }

    private fun savePrefs() {
        prefs.edit()
            .putBoolean("lockEmotions", faceView.lockEmotions)
            .putBoolean("staticMood", faceView.staticMood)
            .putBoolean("disableMouthStretch", faceView.disableMouthStretch)
            .putBoolean("disableTiltWink", faceView.disableTiltWink)
            .putBoolean("allowSleep", faceView.allowSleep)
            .putBoolean("hideCornerBtn", faceView.hideCornerBtn)
            .putBoolean("showToast", faceView.showToast)
            .putInt("mood", faceView.mood)
            .putString("themeId", faceView.themeId)
            .putString("lastFixedThemeId", faceView.lastFixedThemeId)
            .apply()
    }

    private fun applyThemeBars() {
        val theme = faceView.currentTheme()
        window.setBackgroundDrawable(ColorDrawable(theme.bg))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            @Suppress("DEPRECATION")
            window.statusBarColor = theme.bg
            @Suppress("DEPRECATION")
            window.navigationBarColor = theme.bg
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (theme.isLight) mask else 0, mask)
        }
    }

    private fun applyImmersive() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.let { ctrl ->
                ctrl.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                ctrl.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
    }

    override fun onResume() {
        super.onResume()
        applyThemeBars()
        applyImmersive()
        accelSensor?.let { sensor ->
            sensorManager?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }
        faceView.setPaused(false)
    }

    override fun onPause() {
        super.onPause()
        sensorManager?.unregisterListener(this)
        faceView.setPaused(true)
        savePrefs()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive()
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val ax = event.values[0] / 9.81f
        val ay = event.values[1] / 9.81f
        val az = event.values[2] / 9.81f

        if (hasLastAccel) {
            // Mirror 0u0 v1.611 exact shake thresholds: wake=0.12g, add=1.50g, decay<=0.70g, dizzy>15
            val delta = abs(ax - lastAx) + abs(ay - lastAy) + abs(az - lastAz)
            if (delta > 0.12f) {
                faceView.onMotionWake()
            }
            if (delta > 1.50f) {
                shakeEnergy += 2
            } else if (delta > 0f && delta <= 0.70f && shakeEnergy > 0) {
                shakeEnergy -= 1
            }
            if (shakeEnergy > 15) {
                shakeEnergy = 0
                faceView.triggerDizzy()
            }
        }
        lastAx = ax
        lastAy = ay
        lastAz = az
        hasLastAccel = true

        // Landscape tilt axis drives matching-eye wink (0u0 threshold ~0.40g)
        faceView.onTiltUpdate(ay)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onMoodChanged(mood: Int) {
        savePrefs()
    }

    override fun onHaptic(durationMs: Int) {
        val vib = vibrator ?: return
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

    override fun onOpenSettings() {
        SettingsDialog(this, faceView, object : SettingsDialog.Callbacks {
            override fun onPrefsChanged(themeChanged: Boolean) {
                savePrefs()
                if (themeChanged) {
                    applyThemeBars()
                    LauncherIconSwitcher.sync(this@MainActivity, faceView.themeId == KerfusTheme.DYNAMIC_ID)
                }
            }

            override fun onSelectExpr(expr: String) {
                val hold = if (expr == "idle" || expr == "sleep") 0f else 4.2f
                faceView.setExpression(expr, hold, notify = true)
            }

            override fun onTriggerDizzy() {
                faceView.triggerDizzy()
            }
        }).show()
    }

    override fun onToast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val PREFS_NAME = "kerfus_ouo_prefs"
    }
}
