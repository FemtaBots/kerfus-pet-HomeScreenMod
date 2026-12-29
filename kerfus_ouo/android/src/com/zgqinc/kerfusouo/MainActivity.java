package com.zgqinc.kerfusouo;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Toast;

/**
 * Fullscreen landscape host Activity implementing 0u0's Android bindings:
 * accelerometer shake/tilt, haptics, SharedPreferences, keep-screen-on, and launcher shortcuts.
 */
public class MainActivity extends Activity implements SensorEventListener, KerfusFaceView.Listener {
    private static final String PREFS = "kerfus_ouo_prefs";

    private KerfusFaceView faceView;
    private SensorManager sensorManager;
    private Sensor accelSensor;
    private Vibrator vibrator;
    private SharedPreferences prefs;

    private boolean hasLastAccel = false;
    private float lastAx, lastAy, lastAz;
    private int shakeEnergy = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager != null) {
            accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        }

        faceView = new KerfusFaceView(this, this);
        loadPrefs();
        setContentView(faceView);
        applyImmersive();
        handleShortcutIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleShortcutIntent(intent);
    }

    private void handleShortcutIntent(Intent intent) {
        if (intent == null) return;
        String expr = intent.getStringExtra("expr");
        if (expr != null && !expr.isEmpty()) {
            float hold = ("idle".equals(expr) || "sleep".equals(expr)) ? 0f : 4.2f;
            faceView.setExpression(expr, hold, true);
        }
    }

    private void loadPrefs() {
        faceView.lockEmotions = prefs.getBoolean("lockEmotions", false);
        faceView.staticMood = prefs.getBoolean("staticMood", false);
        faceView.disableMouthStretch = prefs.getBoolean("disableMouthStretch", false);
        faceView.disableTiltWink = prefs.getBoolean("disableTiltWink", false);
        faceView.allowSleep = prefs.getBoolean("allowSleep", true);
        faceView.hideCornerBtn = prefs.getBoolean("hideCornerBtn", false);
        faceView.showToast = prefs.getBoolean("showToast", false);
        faceView.mood = Math.max(0, Math.min(20, prefs.getInt("mood", 0)));
        faceView.themeId = prefs.getString("themeId", "classic");
        faceView.applyKeepScreenOn();
    }

    private void savePrefs() {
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
                .apply();
    }

    private void applyImmersive() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController ctrl = getWindow().getInsetsController();
            if (ctrl != null) {
                ctrl.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                ctrl.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            );
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        applyImmersive();
        if (sensorManager != null && accelSensor != null) {
            sensorManager.registerListener(this, accelSensor, SensorManager.SENSOR_DELAY_GAME);
        }
        faceView.setPaused(false);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
        faceView.setPaused(true);
        savePrefs();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyImmersive();
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() != Sensor.TYPE_ACCELEROMETER) return;
        float ax = event.values[0] / 9.81f;
        float ay = event.values[1] / 9.81f;
        float az = event.values[2] / 9.81f;

        if (hasLastAccel) {
            // Mirror 0u0 v1.611 exact shake thresholds: wake=0.12g, add=1.50g, decay<=0.70g, dizzy>15
            float delta = Math.abs(ax - lastAx) + Math.abs(ay - lastAy) + Math.abs(az - lastAz);
            if (delta > 0.12f) {
                faceView.onMotionWake();
            }
            if (delta > 1.50f) {
                shakeEnergy += 2;
            } else if (delta > 0f && delta <= 0.70f && shakeEnergy > 0) {
                shakeEnergy -= 1;
            }
            if (shakeEnergy > 15) {
                shakeEnergy = 0;
                faceView.triggerDizzy();
            }
        }
        lastAx = ax;
        lastAy = ay;
        lastAz = az;
        hasLastAccel = true;

        // Landscape tilt axis drives matching-eye wink (0u0 threshold ~0.40g)
        faceView.onTiltUpdate(ay);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // No-op
    }

    @Override
    public void onMoodChanged(int mood) {
        savePrefs();
    }

    @Override
    public void onHaptic(int durationMs) {
        if (vibrator == null || !vibrator.hasVibrator()) return;
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrator.vibrate(durationMs);
            }
        } catch (SecurityException ignored) {
            // Ignore if vibration blocked by device policy
        }
    }

    @Override
    public void onOpenSettings() {
        new SettingsDialog(this, faceView, new SettingsDialog.Callbacks() {
            @Override
            public void onPrefsChanged() {
                savePrefs();
            }

            @Override
            public void onSelectExpr(String expr) {
                float hold = ("idle".equals(expr) || "sleep".equals(expr)) ? 0f : 4.2f;
                faceView.setExpression(expr, hold, true);
            }

            @Override
            public void onTriggerDizzy() {
                faceView.triggerDizzy();
            }
        }).show();
    }

    @Override
    public void onToast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
