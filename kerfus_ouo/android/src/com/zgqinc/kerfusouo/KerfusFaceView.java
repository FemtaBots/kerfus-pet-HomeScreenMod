package com.zgqinc.kerfusouo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Real-time interactive Kerfus face view combining 0u0-derived touch/sensor physics
 * with exact cubic-Bezier keyframe clips parsed from assets/kerfus_poses.json.
 */
public class KerfusFaceView extends View {
    public interface Listener {
        void onMoodChanged(int mood);
        void onHaptic(int durationMs);
        void onOpenSettings();
        void onToast(String message);
    }

    public static final float SRC_W = 1920f;
    public static final float SRC_H = 1080f;

    public static final class ThemePreset {
        public final String id;
        public final String label;
        public final int bg;
        public final int fg;
        public final int blushRgb;

        public ThemePreset(String id, String label, int bg, int fg, int blushRgb) {
            this.id = id;
            this.label = label;
            this.bg = bg;
            this.fg = fg;
            this.blushRgb = blushRgb;
        }
    }

    public static final ThemePreset[] THEMES = new ThemePreset[]{
            new ThemePreset("classic", "经典白黑", 0xFF000000, 0xFFFDFDFD, 0xFF82AA),
            new ThemePreset("charcoal", "深灰屏", 0xFF19191B, 0xFFF4F4F6, 0xFF88B2),
            new ThemePreset("bellabot", "BellaBot 青", 0xFF040A10, 0xFF6BE7FF, 0xFF70B8),
            new ThemePreset("sakura", "樱花粉", 0xFF0D060A, 0xFFFFB6D5, 0xFF5896),
            new ThemePreset("mint", "薄荷绿", 0xFF040D0A, 0xFF92FFD0, 0xFF88AA),
            new ThemePreset("amber", "琥珀暖", 0xFF0E0A04, 0xFFFFD478, 0xFF7870),
    };

    private static final class ShapeLayer {
        final boolean isCircle;
        final Path path;
        final float cx, cy, r;
        final int fillColor;
        final boolean isPrimaryWhite;
        final float alpha;

        ShapeLayer(Path path, int fillColor, boolean isPrimaryWhite, float alpha) {
            this.isCircle = false;
            this.path = path;
            this.cx = 0; this.cy = 0; this.r = 0;
            this.fillColor = fillColor;
            this.isPrimaryWhite = isPrimaryWhite;
            this.alpha = alpha;
        }

        ShapeLayer(float cx, float cy, float r, int fillColor, float alpha) {
            this.isCircle = true;
            this.path = null;
            this.cx = cx; this.cy = cy; this.r = r;
            this.fillColor = fillColor;
            this.isPrimaryWhite = false;
            this.alpha = alpha;
        }
    }

    private static final class ClipData {
        final int fps;
        final float dur;
        final List<List<ShapeLayer>> frames;
        final int[] timeline;

        ClipData(int fps, List<List<ShapeLayer>> frames, int[] timeline) {
            this.fps = fps;
            this.dur = timeline.length / (float) fps;
            this.frames = frames;
            this.timeline = timeline;
        }
    }

    private static final float TRANSITION_SEC = 0.22f;
    private static final Map<String, int[]> LOCK_HOLD_RANGE = new HashMap<>();
    static {
        LOCK_HOLD_RANGE.put("happy_1", new int[]{18, 22});
        LOCK_HOLD_RANGE.put("happy_2", new int[]{24, 38});
        LOCK_HOLD_RANGE.put("happy_3", new int[]{12, 46});
        LOCK_HOLD_RANGE.put("angry_1", new int[]{20, 48});
        LOCK_HOLD_RANGE.put("angry_2", new int[]{12, 82});
    }

    private final Listener listener;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint menuPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random random = new Random();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final RectF tmpRect = new RectF();
    private final Path tmpPath = new Path();
    private final Path idleNosePath;
    private final Path dizzyNosePath;
    private final Path dizzySpiralPath = new Path();
    private final Path clipCirclePath = new Path();

    private static final class IdleFrame {
        final float[][] brows; // 2 x 6 quadratic coords
        final float[][] rects; // 4 x 5 (x, y, w, h, rx)

        IdleFrame(float[][] brows, float[][] rects) {
            this.brows = brows;
            this.rects = rects;
        }
    }

    private static final class IdleClipData {
        final int fps;
        final List<IdleFrame> frames;

        IdleClipData(int fps, List<IdleFrame> frames) {
            this.fps = fps;
            this.frames = frames;
        }
    }

    private volatile boolean posesReady = false;
    private final Map<String, ClipData> clips = new HashMap<>();
    private final List<IdleClipData> idleClips = new ArrayList<>();

    // Preferences (mirrored from MainActivity)
    public boolean lockEmotions = false;
    public boolean staticMood = false;
    public boolean disableMouthStretch = false;
    public boolean disableTiltWink = false;
    public boolean allowSleep = true;
    public boolean hideCornerBtn = false;
    public boolean showToast = false;
    public int mood = 0;
    public String themeId = "classic";

    // Runtime state (0u0-derived state machine)
    private String expr = "idle";
    private float clipTime = 0f;
    private String prevExpr = null;
    private float prevClipTime = 0f;
    private float fadeProgress = 1f;
    private float exprTimer = 0f;
    private android.graphics.Bitmap transBitmap;
    private Canvas transCanvas;
    private final Paint blitPaint = new Paint();
    private float idleSeconds = 0f;
    private int idleClipIdx = -1;
    private float idleClipTime = 0f;
    private float idleClipCooldown = 5.5f;
    private float blinkTimer = 2.8f;
    private float blinkPhase = 0f;
    private int winkSide = 0;
    private float pokeL = 0f, pokeR = 0f;
    private float eyeScaleY = 1f, eyeScaleVel = 0f;
    private float gazeX = 0f, gazeY = 0f, targetGazeX = 0f, targetGazeY = 0f;
    private float patEnergy = 0f, patDistAcc = 0f, patMoodTick = 0f;
    private boolean patActive = false;
    private float blushAlpha = 0f;
    private float mouthPullX = 0f, mouthPullY = 0f, mouthVelX = 0f, mouthVelY = 0f;
    private boolean mouthDragging = false;
    private int cheekSide = 0;
    private float cheekPullX = 0f, cheekPullY = 0f;
    private float dizzyTime = 0f;
    private float moodDriftTick = 0f;
    private float cornerBtnAlpha = 0.35f;
    private float cornerWakeTimer = 2.4f;
    private boolean paused = false;

    // Touch tracking
    private float drawScale = 1f, offX = 0f, offY = 0f;
    private boolean pointerDown = false;
    private String pointerMode = "none";
    private float downX = 0f, downY = 0f, lastX = 0f, lastY = 0f, dragSpeedAcc = 0f;
    private long downTimeMs = 0L;
    private long lastTapMs = 0L;
    private long lastFrameNs = 0L;

    public KerfusFaceView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
        strokePaint.setStrokeJoin(Paint.Join.ROUND);

        idleNosePath = parseSvgPath(
                "M959.4 672.3C988.9 672.3 1001.2 683 1001.2 698.2C1001.2 714 983.1 728.7 959.4 728.7C935.7 728.7 917.6 714 917.6 698.2C917.6 683 929.9 672.3 959.4 672.3Z"
        );
        dizzyNosePath = parseSvgPath(
                "M960 674.19C989.91 674.19 1002.38 684.98 1002.38 700.31C1002.38 716.21 984.01 730.97 960 730.97C935.99 730.97 917.62 716.21 917.62 700.31C917.62 684.98 930.09 674.19 960 674.19Z"
        );
        setFocusable(true);
        setKeepScreenOn(!allowSleep);
        loadAssetsAsync(context.getApplicationContext());
    }

    private void loadAssetsAsync(final Context appCtx) {
        // Parse the ~834 KB Bezier pose bundle off the UI thread to keep startup instant.
        new Thread(() -> {
            try (InputStream is = appCtx.getAssets().open("kerfus_poses.json");
                 BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                StringBuilder sb = new StringBuilder(900_000);
                char[] buf = new char[16384];
                int n;
                while ((n = br.read(buf)) >= 0) sb.append(buf, 0, n);
                JSONObject root = new JSONObject(sb.toString());

                // Spiral path for 08_dizzy
                JSONArray sp = root.getJSONArray("dizzySpiral");
                final Path spiral = new Path();
                for (int i = 0; i < sp.length(); i++) {
                    JSONArray pt = sp.getJSONArray(i);
                    float x = (float) pt.getDouble(0);
                    float y = (float) pt.getDouble(1);
                    if (i == 0) spiral.moveTo(x, y);
                    else spiral.lineTo(x, y);
                }

                // Clips
                JSONObject clipsObj = root.getJSONObject("clips");
                final Map<String, ClipData> loaded = new HashMap<>();
                JSONArray names = clipsObj.names();
                if (names != null) {
                    for (int ni = 0; ni < names.length(); ni++) {
                        String key = names.getString(ni);
                        JSONObject c = clipsObj.getJSONObject(key);
                        int fps = c.getInt("fps");
                        JSONArray frArr = c.getJSONArray("frames");
                        List<List<ShapeLayer>> frames = new ArrayList<>(frArr.length());
                        for (int fi = 0; fi < frArr.length(); fi++) {
                            JSONArray lyArr = frArr.getJSONArray(fi);
                            List<ShapeLayer> layers = new ArrayList<>(lyArr.length());
                            for (int li = 0; li < lyArr.length(); li++) {
                                JSONObject ly = lyArr.getJSONObject(li);
                                String tp = ly.getString("t");
                                String hex = ly.getString("f");
                                int col = Color.parseColor(hex);
                                float op = (float) ly.getDouble("o");
                                if ("p".equals(tp)) {
                                    Path p = parseSvgPath(ly.getString("d"));
                                    boolean primary = "#fdfdfd".equalsIgnoreCase(hex);
                                    layers.add(new ShapeLayer(p, col, primary, op));
                                } else {
                                    layers.add(new ShapeLayer(
                                            (float) ly.getDouble("x"),
                                            (float) ly.getDouble("y"),
                                            (float) ly.getDouble("r"),
                                            col, op
                                    ));
                                }
                            }
                            frames.add(layers);
                        }
                        JSONArray seqArr = c.getJSONArray("seq");
                        List<Integer> tl = new ArrayList<>();
                        for (int si = 0; si < seqArr.length(); si++) {
                            JSONArray pair = seqArr.getJSONArray(si);
                            int fIdx = pair.getInt(0);
                            int hold = pair.getInt(1);
                            for (int h = 0; h < hold; h++) tl.add(fIdx);
                        }
                        int[] tlArr = new int[tl.size()];
                        for (int i = 0; i < tl.size(); i++) tlArr[i] = tl.get(i);
                        loaded.put(key, new ClipData(fps, frames, tlArr));
                    }
                }

                final List<IdleClipData> loadedIdle = new ArrayList<>();
                JSONArray icArr = root.optJSONArray("idleClips");
                if (icArr != null) {
                    for (int ci = 0; ci < icArr.length(); ci++) {
                        JSONObject ic = icArr.getJSONObject(ci);
                        int fps = ic.getInt("fps");
                        JSONArray frs = ic.getJSONArray("frames");
                        List<IdleFrame> list = new ArrayList<>(frs.length());
                        for (int fi = 0; fi < frs.length(); fi++) {
                            JSONObject fr = frs.getJSONObject(fi);
                            JSONArray bs = fr.getJSONArray("b");
                            float[][] brows = new float[2][6];
                            for (int bi = 0; bi < 2; bi++) {
                                JSONArray ba = bs.getJSONArray(bi);
                                for (int j = 0; j < 6; j++) brows[bi][j] = (float) ba.getDouble(j);
                            }
                            JSONArray rs = fr.getJSONArray("r");
                            float[][] rects = new float[4][5];
                            for (int ri = 0; ri < 4; ri++) {
                                JSONArray ra = rs.getJSONArray(ri);
                                for (int j = 0; j < 5; j++) rects[ri][j] = (float) ra.getDouble(j);
                            }
                            list.add(new IdleFrame(brows, rects));
                        }
                        loadedIdle.add(new IdleClipData(fps, list));
                    }
                }

                mainHandler.post(() -> {
                    dizzySpiralPath.set(spiral);
                    clips.clear();
                    clips.putAll(loaded);
                    idleClips.clear();
                    idleClips.addAll(loadedIdle);
                    posesReady = true;
                    invalidate();
                });
            } catch (Exception e) {
                mainHandler.post(() -> listener.onToast("资源加载失败: " + e.getMessage()));
            }
        }, "KerfusPoseLoader").start();
    }

    /** Parse closed/open SVG paths containing M/L/C/Z commands emitted by subpixel_bezier.py. */
    private static Path parseSvgPath(String d) {
        Path p = new Path();
        p.setFillType(Path.FillType.EVEN_ODD);
        int len = d.length();
        int i = 0;
        char cmd = 0;
        float[] nums = new float[6];
        while (i < len) {
            while (i < len && (d.charAt(i) <= ' ' || d.charAt(i) == ',')) i++;
            if (i >= len) break;
            char ch = d.charAt(i);
            if ((ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z')) {
                cmd = ch;
                i++;
            }
            if (cmd == 'Z' || cmd == 'z') {
                p.close();
                cmd = 0;
                continue;
            }
            int need = (cmd == 'C') ? 6 : 2;
            int got = 0;
            while (got < need && i < len) {
                while (i < len && (d.charAt(i) <= ' ' || d.charAt(i) == ',')) i++;
                if (i >= len) break;
                char nc = d.charAt(i);
                if ((nc >= 'A' && nc <= 'Z') || (nc >= 'a' && nc <= 'z')) break;
                int start = i;
                if (nc == '-' || nc == '+') i++;
                while (i < len && ((d.charAt(i) >= '0' && d.charAt(i) <= '9') || d.charAt(i) == '.')) i++;
                nums[got++] = Float.parseFloat(d.substring(start, i));
            }
            if (cmd == 'M' && got == 2) {
                p.moveTo(nums[0], nums[1]);
                cmd = 'L';
            } else if (cmd == 'L' && got == 2) {
                p.lineTo(nums[0], nums[1]);
            } else if (cmd == 'C' && got == 6) {
                p.cubicTo(nums[0], nums[1], nums[2], nums[3], nums[4], nums[5]);
            }
        }
        return p;
    }

    public ThemePreset getTheme() {
        for (ThemePreset t : THEMES) {
            if (t.id.equals(themeId)) return t;
        }
        return THEMES[0];
    }

    public String getExpr() {
        return expr;
    }

    public void setExpression(String name, float holdSec, boolean notify) {
        if (name == null) return;
        boolean changed = !name.equals(expr);
        if (changed) {
            idleClipIdx = -1;
            idleClipTime = 0f;
            if (!paused) {
                prevExpr = expr;
                prevClipTime = clipTime;
                fadeProgress = 0f;
            } else {
                prevExpr = null;
                fadeProgress = 1f;
            }
            expr = name;
            clipTime = 0f;
        } else if (!"sleep".equals(name) && !"dizzy".equals(name) && !"idle".equals(name)) {
            clipTime = 0f;
        }

        ClipData cd = clips.get(name);
        if ("idle".equals(name) || "sleep".equals(name) || lockEmotions) {
            exprTimer = 0f;
        } else if (cd != null) {
            // Play exact clip duration so exit blinks transition cleanly with zero freeze.
            exprTimer = Math.max(0.5f, cd.dur - 0.14f);
        } else if (holdSec > 0f) {
            exprTimer = holdSec;
        } else {
            exprTimer = "dizzy".equals(name) ? 4.0f : 3.0f;
        }
        idleSeconds = 0f;
        if (changed && notify && showToast) {
            listener.onToast(labelFor(name));
        }
        postInvalidateOnAnimation();
    }

    private static String labelFor(String key) {
        switch (key) {
            case "happy_1": return "开心 ><";
            case "happy_2": return "歪头 Wink";
            case "happy_3": return "星星眼";
            case "angry_1": return "生气";
            case "angry_2": return "暴怒";
            case "sleep": return "睡觉";
            case "dizzy": return "眩晕";
            default: return "待机";
        }
    }

    public void setMood(int val) {
        int clamped = Math.max(0, Math.min(20, val));
        if (clamped != mood) {
            mood = clamped;
            listener.onMoodChanged(mood);
        }
    }

    public void setPaused(boolean p) {
        paused = p;
        if (!p) lastFrameNs = 0L;
        postInvalidateOnAnimation();
    }

    public void onTiltUpdate(float normX) {
        if (disableTiltWink) {
            winkSide = 0;
            return;
        }
        if (Math.abs(normX) >= 0.40f && "idle".equals(expr)) {
            winkSide = normX < 0 ? -1 : 1;
        } else if (Math.abs(normX) < 0.25f) {
            winkSide = 0;
        }
    }

    public void onMotionWake() {
        idleSeconds = 0f;
        if ("sleep".equals(expr)) {
            setExpression("idle", 0f, false);
        }
    }

    public void triggerDizzy() {
        listener.onHaptic(45);
        setExpression("dizzy", 4.2f, true);
    }

    public void applyKeepScreenOn() {
        setKeepScreenOn(!allowSleep);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (w > 0 && h > 0) {
            if (transBitmap != null) transBitmap.recycle();
            transBitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888);
            transCanvas = new Canvas(transBitmap);
        }
        float pad = w < h ? 0.96f : 0.94f;
        drawScale = Math.min((w * pad) / SRC_W, (h * pad) / SRC_H);
        offX = (w - SRC_W * drawScale) * 0.5f;
        offY = (h - SRC_H * drawScale) * 0.5f;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (transBitmap != null) {
            transBitmap.recycle();
            transBitmap = null;
            transCanvas = null;
        }
    }

    private float cornerBtnSizePx() {
        return 44f * getResources().getDisplayMetrics().density;
    }

    private boolean isCornerMenuHit(float x, float y) {
        float sz = cornerBtnSizePx();
        float pad = 12f * getResources().getDisplayMetrics().density;
        return x >= getWidth() - sz - pad * 1.5f && y <= sz + pad * 1.5f;
    }

    private String hitZone(float fx, float fy) {
        if (fx > 430 && fx < 1490 && fy < 290) return "headpat";
        if (fx > 820 && fx < 1100 && fy > 615 && fy < 745) return "nose";
        if (!disableMouthStretch && fx > 720 && fx < 1200 && fy >= 745 && fy < 935) return "mouth";
        if (fx > 140 && fx < 430 && fy > 600 && fy < 920) return "cheekL";
        if (fx > 1490 && fx < 1780 && fy > 600 && fy < 920) return "cheekR";
        if (fx > 200 && fx < 860 && fy > 230 && fy < 840) return "eyeL";
        if (fx > 1060 && fx < 1720 && fy > 230 && fy < 840) return "eyeR";
        return "bg";
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        float x = e.getX();
        float y = e.getY();
        int action = e.getActionMasked();

        if (action == MotionEvent.ACTION_DOWN) {
            cornerWakeTimer = 2.6f;
            idleSeconds = 0f;
            idleClipIdx = -1;
            idleClipTime = 0f;
            if (isCornerMenuHit(x, y)) {
                listener.onHaptic(18);
                listener.onOpenSettings();
                return true;
            }
            pointerDown = true;
            downX = lastX = x;
            downY = lastY = y;
            downTimeMs = SystemClock.uptimeMillis();
            dragSpeedAcc = 0f;
            patDistAcc = 0f;

            if ("sleep".equals(expr)) {
                setExpression("idle", 0f, false);
                eyeScaleY = 0.72f;
                listener.onHaptic(18);
                pointerMode = "none";
                return true;
            }

            float fx = (x - offX) / drawScale;
            float fy = (y - offY) / drawScale;
            String zone = hitZone(fx, fy);
            if ("headpat".equals(zone)) {
                pointerMode = "headpat";
                patActive = true;
            } else if ("mouth".equals(zone)) {
                pointerMode = "mouth";
                mouthDragging = true;
            } else if ("cheekL".equals(zone) || "cheekR".equals(zone)) {
                pointerMode = zone;
                cheekSide = "cheekL".equals(zone) ? -1 : 1;
            } else {
                pointerMode = zone;
            }
            return true;
        }

        if (action == MotionEvent.ACTION_MOVE) {
            float fx = (x - offX) / drawScale;
            float fy = (y - offY) / drawScale;
            targetGazeX = clamp((fx - SRC_W * 0.5f) / 680f, -1f, 1f);
            targetGazeY = clamp((fy - SRC_H * 0.5f) / 420f, -1f, 1f);
            if (!pointerDown) return true;

            cornerWakeTimer = 2.6f;
            idleSeconds = 0f;
            float dx = x - lastX;
            float dy = y - lastY;
            float dist = (float) Math.hypot(dx, dy);
            lastX = x;
            lastY = y;

            if ("headpat".equals(pointerMode)) {
                patDistAcc += dist;
                patActive = true;
                if ("idle".equals(expr) && patDistAcc > 420f && mood <= 4) {
                    patDistAcc = 0f;
                    listener.onHaptic(22);
                    setExpression(random.nextFloat() < 0.55f ? "happy_1" : "happy_3", 2.8f, true);
                }
            } else if ("mouth".equals(pointerMode)) {
                float dpx = (x - downX) / drawScale;
                float dpy = (y - downY) / drawScale;
                mouthPullX = clamp(dpx * 0.65f, -120f, 120f);
                mouthPullY = clamp(dpy * 0.72f, -25f, 145f);
                if (!"idle".equals(expr)) setExpression("idle", 0f, false);
            } else if ("cheekL".equals(pointerMode) || "cheekR".equals(pointerMode)) {
                float dpx = (x - downX) / drawScale;
                float dpy = (y - downY) / drawScale;
                cheekPullX = clamp(dpx * 0.6f, -90f, 90f);
                cheekPullY = clamp(dpy * 0.5f, -55f, 55f);
                blushAlpha = Math.min(0.85f, blushAlpha + 0.04f);
                if (!"idle".equals(expr)) setExpression("idle", 0f, false);
            } else if ("bg".equals(pointerMode) || "eyeL".equals(pointerMode) || "eyeR".equals(pointerMode)) {
                if (Math.abs(dx) > 18f) dragSpeedAcc += dist;
                if (dragSpeedAcc > 950f) {
                    dragSpeedAcc = 0f;
                    pointerMode = "none";
                    triggerDizzy();
                }
            }
            return true;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (!pointerDown) return true;
            long now = SystemClock.uptimeMillis();
            long elapsed = now - downTimeMs;
            float moved = (float) Math.hypot(x - downX, y - downY);
            String mode = pointerMode;
            pointerDown = false;
            pointerMode = "none";
            patActive = false;
            mouthDragging = false;

            if (elapsed < 350 && moved < 26f * getResources().getDisplayMetrics().density / 2f) {
                if ("eyeL".equals(mode) || "eyeR".equals(mode)) {
                    if ("eyeL".equals(mode)) pokeL = 1f;
                    else pokeR = 1f;
                    eyeScaleY = 0.72f;
                    blushAlpha = Math.max(blushAlpha, 0.75f);
                    listener.onHaptic(24);
                    if (!staticMood) setMood(mood + 2);
                    if (mood >= 18) setExpression("angry_2", 4.0f, true);
                    else if (mood >= 11) setExpression("angry_1", 3.4f, true);
                    else {
                        setExpression("idle", 0f, false);
                        blinkPhase = 0.01f;
                        if (showToast) listener.onToast("戳到眼睛啦");
                    }
                } else if ("nose".equals(mode)) {
                    eyeScaleY = 0.78f;
                    blushAlpha = Math.max(blushAlpha, 0.75f);
                    listener.onHaptic(20);
                    if (mood >= 15) {
                        setExpression("angry_1", 3.2f, true);
                    } else {
                        String[] picks = new String[]{"happy_1", "happy_2", "happy_3"};
                        setExpression(picks[random.nextInt(picks.length)], 3.0f, true);
                        if (!staticMood) setMood(mood - 1);
                    }
                } else if ("bg".equals(mode)) {
                    if (now - lastTapMs < 280) {
                        listener.onOpenSettings();
                    } else if ("idle".equals(expr)) {
                        blinkPhase = 0.01f;
                    }
                    lastTapMs = now;
                }
            }
            return true;
        }
        return super.onTouchEvent(e);
    }

    private void tick(float dt) {
        if (cornerWakeTimer > 0f) {
            cornerWakeTimer -= dt;
            cornerBtnAlpha += (0.85f - cornerBtnAlpha) * Math.min(1f, dt * 10f);
        } else {
            float target = hideCornerBtn ? 0f : 0.28f;
            cornerBtnAlpha += (target - cornerBtnAlpha) * Math.min(1f, dt * 5f);
        }

        if (paused) return;

        clipTime += dt;
        if (prevExpr != null) {
            prevClipTime += dt;
            fadeProgress = Math.min(1f, fadeProgress + dt / TRANSITION_SEC);
            if (fadeProgress >= 1f) prevExpr = null;
        }
        if ("dizzy".equals(expr) || "dizzy".equals(prevExpr)) dizzyTime += dt;

        float tx = "idle".equals(expr) ? targetGazeX : 0f;
        float ty = "idle".equals(expr) ? targetGazeY : 0f;
        float gzRate = 1f - (float) Math.exp(-8f * dt);
        gazeX += (tx - gazeX) * gzRate;
        gazeY += (ty - gazeY) * gzRate;

        eyeScaleVel += ((1f - eyeScaleY) * 220f - eyeScaleVel * 18f) * dt;
        eyeScaleY += eyeScaleVel * dt;

        if (!mouthDragging) {
            mouthVelX += (-mouthPullX * 190f - mouthVelX * 14f) * dt;
            mouthVelY += (-mouthPullY * 190f - mouthVelY * 14f) * dt;
            mouthPullX += mouthVelX * dt;
            mouthPullY += mouthVelY * dt;
            if (Math.abs(mouthPullX) < 0.2f) mouthPullX = 0f;
            if (Math.abs(mouthPullY) < 0.2f) mouthPullY = 0f;
        }

        if (!"cheekL".equals(pointerMode) && !"cheekR".equals(pointerMode)) {
            float cr = (float) Math.exp(-10f * dt);
            cheekPullX *= cr;
            cheekPullY *= cr;
            if (Math.abs(cheekPullX) < 0.2f && Math.abs(cheekPullY) < 0.2f) {
                cheekSide = 0;
                cheekPullX = 0f;
                cheekPullY = 0f;
            }
        }

        pokeL = Math.max(0f, pokeL - dt * 3.8f);
        pokeR = Math.max(0f, pokeR - dt * 3.8f);
        blushAlpha = Math.max(0f, blushAlpha - dt * 0.45f);

        if (patActive) {
            patEnergy = Math.min(1f, patEnergy + dt * 6f);
            patMoodTick += dt;
            if (patMoodTick >= 0.35f && !staticMood) {
                patMoodTick = 0f;
                if (mood > 0) setMood(mood - 1);
            }
        } else {
            patEnergy = Math.max(0f, patEnergy - dt * 3.5f);
            patMoodTick = 0f;
        }

        if ("idle".equals(expr)) {
            boolean idleBusy = pointerDown || winkSide != 0 || pokeL > 0f || pokeR > 0f || mouthDragging
                    || Math.abs(mouthPullY) > 1f || Math.abs(cheekPullX) > 1f || patEnergy > 0.05f;
            if (idleBusy && idleClipIdx >= 0) {
                idleClipIdx = -1;
                idleClipTime = 0f;
                idleClipCooldown = 4.5f + random.nextFloat() * 5.0f;
            }
            if (idleClipIdx >= 0 && idleClipIdx < idleClips.size()) {
                IdleClipData ic = idleClips.get(idleClipIdx);
                idleClipTime += dt;
                if (idleClipTime >= ic.frames.size() / (float) ic.fps) {
                    idleClipIdx = -1;
                    idleClipTime = 0f;
                    idleClipCooldown = 5.0f + random.nextFloat() * 6.5f;
                    blinkTimer = 2.6f + random.nextFloat() * 2.8f;
                }
            } else {
                if (!idleBusy && !idleClips.isEmpty() && mood <= 10 && Math.abs(gazeX) < 0.08f && Math.abs(gazeY) < 0.08f) {
                    idleClipCooldown -= dt;
                    if (idleClipCooldown <= 0f) {
                        idleClipIdx = random.nextInt(idleClips.size());
                        idleClipTime = 0f;
                        blinkPhase = 0f;
                        gazeX = 0f;
                        gazeY = 0f;
                    }
                }
                if (idleClipIdx < 0) {
                    if (blinkPhase > 0f) {
                        blinkPhase += dt * 4.6f;
                        if (blinkPhase >= 1f) {
                            blinkPhase = 0f;
                            eyeScaleY = 0.86f;
                        }
                    } else {
                        blinkTimer -= dt;
                        if (blinkTimer <= 0f) {
                            blinkPhase = 0.01f;
                            blinkTimer = 2.4f + random.nextFloat() * 3.4f;
                        }
                    }
                }
            }
        }

        if (!"idle".equals(expr) && !"sleep".equals(expr) && exprTimer > 0f && !lockEmotions) {
            exprTimer -= dt;
            if (exprTimer <= 0f) {
                setExpression("idle", 0f, false);
            }
        }

        if ("idle".equals(expr) && !pointerDown) {
            idleSeconds += dt;
            if (!staticMood && idleSeconds > 14f) {
                moodDriftTick += dt;
                if (moodDriftTick > 3.5f) {
                    moodDriftTick = 0f;
                    if (mood < 14) setMood(mood + 1);
                }
            }
            if (allowSleep && !lockEmotions && idleSeconds > 22f) {
                setExpression("sleep", 0f, false);
            }
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long nowNs = SystemClock.elapsedRealtimeNanos();
        float dt = (lastFrameNs == 0L) ? 0.016f : clamp((nowNs - lastFrameNs) / 1_000_000_000f, 0.001f, 0.05f);
        lastFrameNs = nowNs;
        tick(dt);

        ThemePreset theme = getTheme();
        if (prevExpr != null && fadeProgress < 1f && transCanvas != null && transBitmap != null) {
            float t = fadeProgress;
            float e = t * t * (3f - 2f * t);
            drawExprTo(canvas, prevExpr, prevClipTime, theme);
            drawExprTo(transCanvas, expr, clipTime, theme);
            blitPaint.setAlpha(Math.round(e * 255f));
            canvas.drawBitmap(transBitmap, 0f, 0f, blitPaint);
        } else {
            drawExprTo(canvas, expr, clipTime, theme);
        }

        // Subtle auto-fading corner "..." menu button (mirrors 0u0's corner menu)
        if (cornerBtnAlpha > 0.02f) {
            float d = getResources().getDisplayMetrics().density;
            float sz = cornerBtnSizePx();
            float cx = getWidth() - sz * 0.5f - 10f * d;
            float cy = sz * 0.5f + 10f * d;
            menuPaint.setColor(theme.fg);
            menuPaint.setAlpha(Math.round(cornerBtnAlpha * 48f));
            canvas.drawCircle(cx, cy, 18f * d, menuPaint);
            menuPaint.setAlpha(Math.round(cornerBtnAlpha * 235f));
            float rDot = 2.1f * d;
            canvas.drawCircle(cx - 6.5f * d, cy, rDot, menuPaint);
            canvas.drawCircle(cx, cy, rDot, menuPaint);
            canvas.drawCircle(cx + 6.5f * d, cy, rDot, menuPaint);
        }

        if (!paused || cornerWakeTimer > 0f || cornerBtnAlpha > 0.02f) {
            postInvalidateOnAnimation();
        }
    }

    private void drawExprTo(Canvas c, String key, float timeSec, ThemePreset theme) {
        c.drawColor(theme.bg);
        c.save();
        c.translate(offX, offY);
        c.scale(drawScale, drawScale);
        if ("dizzy".equals(key) && !dizzySpiralPath.isEmpty()) {
            drawDizzyFace(c, theme);
        } else if (!"idle".equals(key) && posesReady && clips.containsKey(key)) {
            drawClipFace(c, key, timeSec, theme);
        } else {
            drawIdleFace(c, theme);
        }
        c.restore();
    }

    private void drawIdleClipFrame(Canvas c, IdleClipData clip, float timeSec, ThemePreset theme) {
        int fg = theme.fg;
        int fi = Math.min(clip.frames.size() - 1, (int) (Math.max(0f, timeSec) * clip.fps));
        IdleFrame fr = clip.frames.get(fi);

        strokePaint.setColor(fg);
        strokePaint.setStrokeWidth(68f);
        tmpPath.reset();
        for (int bi = 0; bi < 2; bi++) {
            float[] b = fr.brows[bi];
            tmpPath.moveTo(b[0], b[1]);
            tmpPath.quadTo(b[2], b[3], b[4], b[5]);
        }
        c.drawPath(tmpPath, strokePaint);

        fillPaint.setColor(fg);
        int[][] pairs = new int[][]{{0, 1}, {2, 3}};
        for (int[] pair : pairs) {
            float[] o = fr.rects[pair[0]];
            float[] h = fr.rects[pair[1]];
            tmpPath.reset();
            tmpPath.setFillType(Path.FillType.EVEN_ODD);
            tmpRect.set(o[0], o[1], o[0] + o[2], o[1] + o[3]);
            float orx = Math.max(0f, Math.min(o[2] * 0.5f, Math.min(o[3] * 0.5f, o[4])));
            tmpPath.addRoundRect(tmpRect, orx, orx, Path.Direction.CW);
            if (h[2] > 1f && h[3] > 1f) {
                tmpRect.set(h[0], h[1], h[0] + h[2], h[1] + h[3]);
                float irx = Math.max(0f, Math.min(h[2] * 0.5f, Math.min(h[3] * 0.5f, h[4])));
                tmpPath.addRoundRect(tmpRect, irx, irx, Path.Direction.CW);
            }
            c.drawPath(tmpPath, fillPaint);
        }

        float blush = Math.max(blushAlpha, mood <= 1 ? 0.26f : 0f);
        if (blush > 0.01f) {
            fillPaint.setColor((Math.round(blush * 122f) << 24) | (theme.blushRgb & 0xFFFFFF));
            tmpRect.set(355f - 86f, 750f - 38f, 355f + 86f, 750f + 38f);
            c.drawOval(tmpRect, fillPaint);
            tmpRect.set(1560f - 86f, 750f - 38f, 1560f + 86f, 750f + 38f);
            c.drawOval(tmpRect, fillPaint);
        }

        fillPaint.setColor(fg);
        c.drawPath(idleNosePath, fillPaint);

        strokePaint.setColor(fg);
        strokePaint.setStrokeWidth(30f);
        tmpPath.reset();
        tmpRect.set(841.5f, 711f, 959.5f, 829f);
        tmpPath.addArc(tmpRect, 180f, -180f);
        tmpRect.set(959.5f, 711f, 1077.5f, 829f);
        tmpPath.arcTo(tmpRect, 180f, -180f, false);
        c.drawPath(tmpPath, strokePaint);

        strokePaint.setStrokeWidth(23.5f);
        c.drawLine(161.1f, 783.1f, 230.9f, 783.1f, strokePaint);
        c.drawLine(161.3f, 872.2f, 230.7f, 854.8f, strokePaint);
        c.drawLine(1687.3f, 783.1f, 1757.3f, 783.1f, strokePaint);
        c.drawLine(1687.6f, 854.8f, 1756.9f, 872.2f, strokePaint);
    }

    private void drawIdleFace(Canvas c, ThemePreset theme) {
        if (idleClipIdx >= 0 && idleClipIdx < idleClips.size()) {
            drawIdleClipFrame(c, idleClips.get(idleClipIdx), idleClipTime, theme);
            return;
        }
        int fg = theme.fg;
        float blinkClose = blinkPhase > 0f ? (blinkPhase < 0.5f ? blinkPhase * 2f : (1f - blinkPhase) * 2f) : 0f;
        float grumpyBrow = mood > 10 ? Math.min(1f, (mood - 10) / 10f) : 0f;

        // Eyebrows locked to exact 01_idle.svg rest so idleClips transition with 0.0px jump.
        strokePaint.setColor(fg);
        strokePaint.setStrokeWidth(68f);
        float browLift = patEnergy * 12f + grumpyBrow * 22f;
        float browDeg = grumpyBrow * 24f;
        c.save();
        c.translate(752f, 129f + browLift);
        c.rotate(browDeg);
        c.drawLine(-39.4f, 0f, 39.4f, 0f, strokePaint);
        c.restore();
        c.save();
        c.translate(1166f, 129f + browLift);
        c.rotate(-browDeg);
        c.drawLine(-39.4f, 0f, 39.4f, 0f, strokePaint);
        c.restore();

        // Eyes locked to exact 01_idle.svg rest: L=(522,540), R=(1390,540), 584x584 / 404x404.
        fillPaint.setColor(fg);
        float[] cxs = new float[]{522f, 1390f};
        int[] sides = new int[]{-1, 1};
        float[] pokes = new float[]{pokeL, pokeR};
        for (int i = 0; i < 2; i++) {
            float localClose = Math.max(blinkClose, Math.max(winkSide == sides[i] ? 0.96f : 0f, Math.max(pokes[i] > 0.25f ? 0.95f : 0f, patEnergy * 0.85f)));
            float sy = Math.max(0.16f, (1f - localClose * 0.84f) * eyeScaleY);
            float sx = 1f + localClose * 0.14f + (1f - eyeScaleY) * 0.12f;
            float ow = 584f * sx, oh = 584f * sy;
            float orx = Math.min(ow * 0.5f, Math.min(oh * 0.5f, 292f * (1f - localClose * 0.65f)));
            float holeScale = Math.max(0f, 1f - localClose * 1.45f);
            float iw = 404f * holeScale * sx, ih = 404f * holeScale * sy;
            float irx = Math.min(iw * 0.5f, ih * 0.5f);
            float ex = cxs[i] + gazeX * 24f * (1f - localClose) * 0.35f;
            float ey = 540f + gazeY * 16f * (1f - localClose) * 0.35f;

            tmpPath.reset();
            tmpPath.setFillType(Path.FillType.EVEN_ODD);
            tmpRect.set(ex - ow * 0.5f, ey - oh * 0.5f, ex + ow * 0.5f, ey + oh * 0.5f);
            tmpPath.addRoundRect(tmpRect, orx, orx, Path.Direction.CW);
            if (iw > 1f && ih > 1f) {
                tmpRect.set(ex - iw * 0.5f, ey - ih * 0.5f, ex + iw * 0.5f, ey + ih * 0.5f);
                tmpPath.addRoundRect(tmpRect, irx, irx, Path.Direction.CW);
            }
            c.drawPath(tmpPath, fillPaint);
        }

        // Cheek blush
        float blush = Math.max(blushAlpha, Math.max(mood <= 1 ? 0.28f : 0f, patEnergy * 0.72f));
        if (blush > 0.01f) {
            fillPaint.setColor((Math.round(blush * 122f) << 24) | (theme.blushRgb & 0xFFFFFF));
            float lx = 355f + (cheekSide < 0 ? cheekPullX * 0.5f : 0f);
            float ly = 750f + (cheekSide < 0 ? cheekPullY * 0.5f : 0f);
            tmpRect.set(lx - 86f, ly - 38f, lx + 86f, ly + 38f);
            c.drawOval(tmpRect, fillPaint);
            float rx = 1560f + (cheekSide > 0 ? cheekPullX * 0.5f : 0f);
            float ry = 750f + (cheekSide > 0 ? cheekPullY * 0.5f : 0f);
            tmpRect.set(rx - 86f, ry - 38f, rx + 86f, ry + 38f);
            c.drawOval(tmpRect, fillPaint);
        }

        // Nose
        fillPaint.setColor(fg);
        c.drawPath(idleNosePath, fillPaint);

        // Mouth locked to exact shared baseline (841.5, 770)
        strokePaint.setColor(fg);
        strokePaint.setStrokeWidth(30f);
        tmpPath.reset();
        if (mood > 13 && Math.abs(mouthPullY) < 10f && Math.abs(mouthPullX) < 10f) {
            tmpPath.moveTo(855.5f, 815f);
            tmpPath.quadTo(959.5f, 745f, 1063.5f, 815f);
        } else if (mouthPullY > 14f || Math.abs(mouthPullX) > 12f) {
            float mx = mouthPullX, my = mouthPullY;
            tmpPath.moveTo(841.5f + mx * 0.15f, 770f + my * 0.08f);
            tmpPath.quadTo(900.5f + mx * 0.35f, 829f + my, 959.5f + mx * 0.5f, 770f + my * 0.32f);
            tmpPath.quadTo(1018.5f + mx * 0.35f, 829f + my, 1077.5f + mx * 0.15f, 770f + my * 0.08f);
        } else {
            tmpRect.set(841.5f, 711f, 959.5f, 829f);
            tmpPath.addArc(tmpRect, 180f, -180f);
            tmpRect.set(959.5f, 711f, 1077.5f, 829f);
            tmpPath.arcTo(tmpRect, 180f, -180f, false);
        }
        c.drawPath(tmpPath, strokePaint);

        // Whiskers locked to exact 01_idle.svg coordinates
        strokePaint.setStrokeWidth(23.5f);
        float ldx = cheekSide < 0 ? cheekPullX : 0f;
        float ldy = cheekSide < 0 ? cheekPullY : 0f;
        float rdx = cheekSide > 0 ? cheekPullX : 0f;
        float rdy = cheekSide > 0 ? cheekPullY : 0f;
        c.drawLine(161.1f + ldx, 783.1f + ldy, 230.9f + ldx * 0.5f, 783.1f + ldy * 0.5f, strokePaint);
        c.drawLine(161.3f + ldx, 872.2f + ldy, 230.7f + ldx * 0.5f, 854.8f + ldy * 0.5f, strokePaint);
        c.drawLine(1687.3f + rdx * 0.5f, 783.1f + rdy * 0.5f, 1757.3f + rdx, 783.1f + rdy, strokePaint);
        c.drawLine(1687.6f + rdx * 0.5f, 854.8f + rdy * 0.5f, 1756.9f + rdx, 872.2f + rdy, strokePaint);
    }

    private void drawDizzyFace(Canvas c, ThemePreset theme) {
        int fg = theme.fg;
        float angL = -dizzyTime * 270f;
        float angR = angL + 180f;

        strokePaint.setColor(fg);
        strokePaint.setStrokeWidth(74.51f);
        c.save();
        c.translate(751.8f, 130.16f);
        c.rotate(-10.02f);
        c.drawLine(-36.58f, 0f, 36.58f, 0f, strokePaint);
        c.restore();
        c.save();
        c.translate(1168.2f, 130.16f);
        c.rotate(10.02f);
        c.drawLine(-36.58f, 0f, 36.58f, 0f, strokePaint);
        c.restore();

        float[] cxs = new float[]{527.63f, 1392.37f};
        float[] angs = new float[]{angL, angR};
        for (int i = 0; i < 2; i++) {
            float cx = cxs[i], cy = 540f;
            c.save();
            clipCirclePath.reset();
            clipCirclePath.addCircle(cx, cy, 287.42f, Path.Direction.CW);
            c.clipPath(clipCirclePath);
            fillPaint.setColor(fg);
            c.drawRect(cx - 295f, cy - 295f, cx + 295f, cy + 295f, fillPaint);
            c.translate(cx, cy);
            c.rotate(angs[i]);
            strokePaint.setColor(theme.bg);
            strokePaint.setStrokeWidth(58.77f);
            c.drawPath(dizzySpiralPath, strokePaint);
            c.restore();
        }

        fillPaint.setColor(fg);
        c.drawPath(dizzyNosePath, fillPaint);

        strokePaint.setColor(fg);
        strokePaint.setStrokeWidth(17.49f);
        tmpPath.reset();
        tmpPath.moveTo(960f, 816.52f);
        tmpPath.cubicTo(957.31f, 876.06f, 912.57f, 920.8f, 865.14f, 921.48f);
        tmpPath.moveTo(960f, 816.52f);
        tmpPath.cubicTo(962.69f, 876.06f, 1007.43f, 920.8f, 1054.86f, 921.48f);
        tmpPath.moveTo(908.04f, 919.79f);
        tmpPath.quadTo(960f, 965f, 1011.96f, 919.79f);
        c.drawPath(tmpPath, strokePaint);

        double ph = dizzyTime * Math.PI * 2.0;
        strokePaint.setStrokeWidth(24.89f);
        drawWave(c, 150.96f, 241.79f, 783.95f, 783.95f, 1.0, ph);
        drawWave(c, 150.96f, 241.79f, 872.0f, 855.0f, 1.0, ph);
        drawWave(c, 1678.21f, 1769.04f, 783.95f, 783.95f, -1.0, ph);
        drawWave(c, 1678.21f, 1769.04f, 855.0f, 872.0f, -1.0, ph);
    }

    private void drawWave(Canvas c, float x0, float x1, float y0, float y1, double dir, double ph) {
        tmpPath.reset();
        for (int i = 0; i <= 20; i++) {
            float u = i / 20f;
            float x = x0 + (x1 - x0) * u;
            float y = y0 + (y1 - y0) * u + (float) (4.1 * Math.sin(u * 4.2 * Math.PI + dir * ph));
            if (i == 0) tmpPath.moveTo(x, y);
            else tmpPath.lineTo(x, y);
        }
        c.drawPath(tmpPath, strokePaint);
    }

    private void drawClipFace(Canvas c, String key, float timeSec, ThemePreset theme) {
        ClipData cd = clips.get(key);
        if (cd == null) return;
        int rawIdx = (int) (Math.max(0f, timeSec) * cd.fps);
        int len = cd.timeline.length;
        int ti;
        if ("sleep".equals(key)) {
            ti = rawIdx % len;
        } else if (lockEmotions && LOCK_HOLD_RANGE.containsKey(key)) {
            int[] range = LOCK_HOLD_RANGE.get(key);
            if (rawIdx >= range[1]) {
                int span = Math.max(1, range[1] - range[0]);
                ti = range[0] + ((rawIdx - range[0]) % span);
            } else {
                ti = rawIdx;
            }
        } else {
            ti = Math.min(len - 1, rawIdx);
        }
        List<ShapeLayer> layers = cd.frames.get(cd.timeline[ti]);
        for (ShapeLayer ly : layers) {
            int baseColor = ly.isPrimaryWhite ? theme.fg : ly.fillColor;
            int a = Math.max(0, Math.min(255, Math.round(ly.alpha * 255f)));
            fillPaint.setColor((a << 24) | (baseColor & 0xFFFFFF));
            if (ly.isCircle) {
                c.drawCircle(ly.cx, ly.cy, ly.r, fillPaint);
            } else {
                c.drawPath(ly.path, fillPaint);
            }
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }
}
