package com.zgqinc.kerfusouo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Real-time interactive Kerfus face view combining 0u0-derived touch/sensor physics,
 * exact cubic-Bezier keyframe clips, 01_idle.svg wander clips, smooth crossfades,
 * and opt-in Material You dynamic palette support.
 */
class KerfusFaceView(
    context: Context,
    private val listener: Listener,
) : View(context) {

    interface Listener {
        fun onMoodChanged(mood: Int)
        fun onHaptic(durationMs: Int)
        fun onOpenSettings()
        fun onToast(message: String)
    }

    private class ShapeLayer(
        val isCircle: Boolean,
        val path: Path?,
        val cx: Float,
        val cy: Float,
        val r: Float,
        val fillColor: Int,
        val isPrimaryWhite: Boolean,
        val alpha: Float,
    )

    private class ClipData(
        val fps: Int,
        val frames: List<List<ShapeLayer>>,
        val timeline: IntArray,
    ) {
        val dur: Float = timeline.size / fps.toFloat()
    }

    private class IdleFrame(
        val brows: Array<FloatArray>, // 2 x 6 quadratic coords
        val rects: Array<FloatArray>, // 4 x 5 (x, y, w, h, rx)
    )

    private class IdleClipData(
        val fps: Int,
        val frames: List<IdleFrame>,
    )

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val menuPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blitPaint = Paint()
    private val random = Random()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val tmpRect = RectF()
    private val tmpPath = Path()
    private val clipCirclePath = Path()
    private val dizzySpiralPath = Path()
    private val idleNosePath = parseSvgPath(
        "M959.4 672.3C988.9 672.3 1001.2 683 1001.2 698.2C1001.2 714 983.1 728.7 959.4 728.7C935.7 728.7 917.6 714 917.6 698.2C917.6 683 929.9 672.3 959.4 672.3Z"
    )
    private val dizzyNosePath = parseSvgPath(
        "M960 674.19C989.91 674.19 1002.38 684.98 1002.38 700.31C1002.38 716.21 984.01 730.97 960 730.97C935.99 730.97 917.62 716.21 917.62 700.31C917.62 684.98 930.09 674.19 960 674.19Z"
    )

    @Volatile
    private var posesReady = false
    private val clips = HashMap<String, ClipData>()
    private val idleClips = ArrayList<IdleClipData>()

    // Preferences (mirrored from MainActivity)
    var lockEmotions = false
    var staticMood = false
    var disableMouthStretch = false
    var disableTiltWink = false
    var allowSleep = true
    var hideCornerBtn = false
    var showToast = false
    var mood = 0
    var themeId = KerfusTheme.CLASSIC_ID
    var lastFixedThemeId = KerfusTheme.CLASSIC_ID

    // Runtime state (0u0-derived state machine)
    var expr: String = "idle"
        private set
    private var clipTime = 0f
    private var prevExpr: String? = null
    private var prevClipTime = 0f
    private var fadeProgress = 1f
    private var exprTimer = 0f
    private var transBitmap: Bitmap? = null
    private var transCanvas: Canvas? = null

    private var idleSeconds = 0f
    private var idleClipIdx = -1
    private var idleClipTime = 0f
    private var idleClipCooldown = 5.5f
    private var blinkTimer = 2.8f
    private var blinkPhase = 0f
    private var winkSide = 0
    private var pokeL = 0f
    private var pokeR = 0f
    private var eyeScaleY = 1f
    private var eyeScaleVel = 0f
    private var gazeX = 0f
    private var gazeY = 0f
    private var targetGazeX = 0f
    private var targetGazeY = 0f
    private var patEnergy = 0f
    private var patDistAcc = 0f
    private var patMoodTick = 0f
    private var patActive = false
    private var blushAlpha = 0f
    private var mouthPullX = 0f
    private var mouthPullY = 0f
    private var mouthVelX = 0f
    private var mouthVelY = 0f
    private var mouthDragging = false
    private var cheekSide = 0
    private var cheekPullX = 0f
    private var cheekPullY = 0f
    private var dizzyTime = 0f
    private var moodDriftTick = 0f
    private var cornerBtnAlpha = 0.35f
    private var cornerWakeTimer = 2.4f
    private var paused = false

    // Touch tracking
    private var drawScale = 1f
    private var offX = 0f
    private var offY = 0f
    private var pointerDown = false
    private var pointerMode = "none"
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragSpeedAcc = 0f
    private var downTimeMs = 0L
    private var lastTapMs = 0L
    private var lastFrameNs = 0L

    init {
        isFocusable = true
        keepScreenOn = !allowSleep
        loadAssetsAsync(context.applicationContext)
    }

    fun currentTheme(): KerfusTheme.ThemePreset = KerfusTheme.resolveFaceTheme(context, themeId)

    fun notifyThemeChanged() {
        invalidate()
        postInvalidateOnAnimation()
    }

    private fun loadAssetsAsync(appCtx: Context) {
        // Parse the Bezier pose bundle off the UI thread so cold startup stays instant.
        Thread({
            try {
                val jsonText = appCtx.assets.open("kerfus_poses.json").use { input ->
                    BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).use { br ->
                        br.readText()
                    }
                }
                val root = JSONObject(jsonText)

                val spiralArr = root.getJSONArray("dizzySpiral")
                val spiral = Path()
                for (i in 0 until spiralArr.length()) {
                    val pt = spiralArr.getJSONArray(i)
                    val x = pt.getDouble(0).toFloat()
                    val y = pt.getDouble(1).toFloat()
                    if (i == 0) spiral.moveTo(x, y) else spiral.lineTo(x, y)
                }

                val loadedClips = HashMap<String, ClipData>()
                val clipsObj = root.getJSONObject("clips")
                val names = clipsObj.names()
                if (names != null) {
                    for (ni in 0 until names.length()) {
                        val key = names.getString(ni)
                        val c = clipsObj.getJSONObject(key)
                        val fps = c.getInt("fps")
                        val frArr = c.getJSONArray("frames")
                        val frames = ArrayList<List<ShapeLayer>>(frArr.length())
                        for (fi in 0 until frArr.length()) {
                            val lyArr = frArr.getJSONArray(fi)
                            val layers = ArrayList<ShapeLayer>(lyArr.length())
                            for (li in 0 until lyArr.length()) {
                                val ly = lyArr.getJSONObject(li)
                                val tp = ly.getString("t")
                                val hex = ly.getString("f")
                                val col = Color.parseColor(hex)
                                val op = ly.getDouble("o").toFloat()
                                if (tp == "p") {
                                    layers.add(
                                        ShapeLayer(
                                            isCircle = false,
                                            path = parseSvgPath(ly.getString("d")),
                                            cx = 0f,
                                            cy = 0f,
                                            r = 0f,
                                            fillColor = col,
                                            isPrimaryWhite = hex.equals("#fdfdfd", ignoreCase = true),
                                            alpha = op,
                                        )
                                    )
                                } else {
                                    layers.add(
                                        ShapeLayer(
                                            isCircle = true,
                                            path = null,
                                            cx = ly.getDouble("x").toFloat(),
                                            cy = ly.getDouble("y").toFloat(),
                                            r = ly.getDouble("r").toFloat(),
                                            fillColor = col,
                                            isPrimaryWhite = false,
                                            alpha = op,
                                        )
                                    )
                                }
                            }
                            frames.add(layers)
                        }
                        val seqArr = c.getJSONArray("seq")
                        val tlList = ArrayList<Int>()
                        for (si in 0 until seqArr.length()) {
                            val pair = seqArr.getJSONArray(si)
                            val fIdx = pair.getInt(0)
                            val hold = pair.getInt(1)
                            repeat(hold) { tlList.add(fIdx) }
                        }
                        loadedClips[key] = ClipData(fps, frames, tlList.toIntArray())
                    }
                }

                val loadedIdle = ArrayList<IdleClipData>()
                val icArr = root.optJSONArray("idleClips")
                if (icArr != null) {
                    for (ci in 0 until icArr.length()) {
                        val ic = icArr.getJSONObject(ci)
                        val fps = ic.getInt("fps")
                        val frs = ic.getJSONArray("frames")
                        val list = ArrayList<IdleFrame>(frs.length())
                        for (fi in 0 until frs.length()) {
                            val fr = frs.getJSONObject(fi)
                            val bs = fr.getJSONArray("b")
                            val brows = Array(2) { bi ->
                                val ba = bs.getJSONArray(bi)
                                FloatArray(6) { j -> ba.getDouble(j).toFloat() }
                            }
                            val rs = fr.getJSONArray("r")
                            val rects = Array(4) { ri ->
                                val ra = rs.getJSONArray(ri)
                                FloatArray(5) { j -> ra.getDouble(j).toFloat() }
                            }
                            list.add(IdleFrame(brows, rects))
                        }
                        loadedIdle.add(IdleClipData(fps, list))
                    }
                }

                mainHandler.post {
                    dizzySpiralPath.set(spiral)
                    clips.clear()
                    clips.putAll(loadedClips)
                    idleClips.clear()
                    idleClips.addAll(loadedIdle)
                    posesReady = true
                    invalidate()
                }
            } catch (e: Exception) {
                mainHandler.post { listener.onToast("资源加载失败: ${e.message}") }
            }
        }, "KerfusPoseLoader").start()
    }

    fun setExpression(name: String, holdSec: Float = 0f, notify: Boolean = false) {
        val changed = name != expr
        if (changed) {
            idleClipIdx = -1
            idleClipTime = 0f
            if (!paused) {
                prevExpr = expr
                prevClipTime = clipTime
                fadeProgress = 0f
            } else {
                prevExpr = null
                fadeProgress = 1f
            }
            expr = name
            clipTime = 0f
        } else if (name != "sleep" && name != "dizzy" && name != "idle") {
            clipTime = 0f
        }

        val cd = clips[name]
        exprTimer = when {
            name == "idle" || name == "sleep" || lockEmotions -> 0f
            cd != null -> max(0.5f, cd.dur - 0.14f)
            holdSec > 0f -> holdSec
            name == "dizzy" -> 4.0f
            else -> 3.0f
        }
        idleSeconds = 0f
        if (changed && notify && showToast) {
            listener.onToast(labelFor(name))
        }
        postInvalidateOnAnimation()
    }

    fun updateMood(value: Int) {
        val clamped = value.coerceIn(0, 20)
        if (clamped != mood) {
            mood = clamped
            listener.onMoodChanged(mood)
        }
    }

    fun setPaused(p: Boolean) {
        paused = p
        if (!p) lastFrameNs = 0L
        postInvalidateOnAnimation()
    }

    fun onTiltUpdate(normX: Float) {
        if (disableTiltWink) {
            winkSide = 0
            return
        }
        if (abs(normX) >= 0.40f && expr == "idle") {
            winkSide = if (normX < 0f) -1 else 1
        } else if (abs(normX) < 0.25f) {
            winkSide = 0
        }
    }

    fun onMotionWake() {
        idleSeconds = 0f
        if (expr == "sleep") {
            setExpression("idle", 0f, false)
        }
    }

    fun triggerDizzy() {
        listener.onHaptic(45)
        setExpression("dizzy", 4.2f, true)
    }

    fun applyKeepScreenOn() {
        keepScreenOn = !allowSleep
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            transBitmap?.recycle()
            transBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                transCanvas = Canvas(it)
            }
        }
        val pad = if (w < h) 0.96f else 0.94f
        drawScale = min((w * pad) / SRC_W, (h * pad) / SRC_H)
        offX = (w - SRC_W * drawScale) * 0.5f
        offY = (h - SRC_H * drawScale) * 0.5f
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        transBitmap?.recycle()
        transBitmap = null
        transCanvas = null
    }

    private fun cornerBtnSizePx(): Float = 44f * resources.displayMetrics.density

    private fun isCornerMenuHit(x: Float, y: Float): Boolean {
        val sz = cornerBtnSizePx()
        val pad = 12f * resources.displayMetrics.density
        return x >= width - sz - pad * 1.5f && y <= sz + pad * 1.5f
    }

    private fun hitZone(fx: Float, fy: Float): String = when {
        fx > 430 && fx < 1490 && fy < 290 -> "headpat"
        fx > 820 && fx < 1100 && fy > 615 && fy < 745 -> "nose"
        !disableMouthStretch && fx > 720 && fx < 1200 && fy >= 745 && fy < 935 -> "mouth"
        fx > 140 && fx < 430 && fy > 600 && fy < 920 -> "cheekL"
        fx > 1490 && fx < 1780 && fy > 600 && fy < 920 -> "cheekR"
        fx > 200 && fx < 860 && fy > 230 && fy < 840 -> "eyeL"
        fx > 1060 && fx < 1720 && fy > 230 && fy < 840 -> "eyeR"
        else -> "bg"
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x
        val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cornerWakeTimer = 2.6f
                idleSeconds = 0f
                idleClipIdx = -1
                idleClipTime = 0f
                if (isCornerMenuHit(x, y)) {
                    listener.onHaptic(18)
                    listener.onOpenSettings()
                    return true
                }
                pointerDown = true
                downX = x; lastX = x
                downY = y; lastY = y
                downTimeMs = SystemClock.uptimeMillis()
                dragSpeedAcc = 0f
                patDistAcc = 0f

                if (expr == "sleep") {
                    setExpression("idle", 0f, false)
                    eyeScaleY = 0.72f
                    listener.onHaptic(18)
                    pointerMode = "none"
                    return true
                }

                val fx = (x - offX) / drawScale
                val fy = (y - offY) / drawScale
                val zone = hitZone(fx, fy)
                when (zone) {
                    "headpat" -> {
                        pointerMode = "headpat"
                        patActive = true
                    }
                    "mouth" -> {
                        pointerMode = "mouth"
                        mouthDragging = true
                    }
                    "cheekL", "cheekR" -> {
                        pointerMode = zone
                        cheekSide = if (zone == "cheekL") -1 else 1
                    }
                    else -> pointerMode = zone
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val fx = (x - offX) / drawScale
                val fy = (y - offY) / drawScale
                targetGazeX = ((fx - SRC_W * 0.5f) / 680f).coerceIn(-1f, 1f)
                targetGazeY = ((fy - SRC_H * 0.5f) / 420f).coerceIn(-1f, 1f)
                if (!pointerDown) return true

                cornerWakeTimer = 2.6f
                idleSeconds = 0f
                val dx = x - lastX
                val dy = y - lastY
                val dist = hypot(dx, dy)
                lastX = x; lastY = y

                when (pointerMode) {
                    "headpat" -> {
                        patDistAcc += dist
                        patActive = true
                        if (expr == "idle" && patDistAcc > 420f && mood <= 4) {
                            patDistAcc = 0f
                            listener.onHaptic(22)
                            setExpression(if (random.nextFloat() < 0.55f) "happy_1" else "happy_3", 2.8f, true)
                        }
                    }
                    "mouth" -> {
                        val dpx = (x - downX) / drawScale
                        val dpy = (y - downY) / drawScale
                        mouthPullX = (dpx * 0.65f).coerceIn(-120f, 120f)
                        mouthPullY = (dpy * 0.72f).coerceIn(-25f, 145f)
                        if (expr != "idle") setExpression("idle", 0f, false)
                    }
                    "cheekL", "cheekR" -> {
                        val dpx = (x - downX) / drawScale
                        val dpy = (y - downY) / drawScale
                        cheekPullX = (dpx * 0.6f).coerceIn(-90f, 90f)
                        cheekPullY = (dpy * 0.5f).coerceIn(-55f, 55f)
                        blushAlpha = min(0.85f, blushAlpha + 0.04f)
                        if (expr != "idle") setExpression("idle", 0f, false)
                    }
                    "bg", "eyeL", "eyeR" -> {
                        if (abs(dx) > 18f) dragSpeedAcc += dist
                        if (dragSpeedAcc > 950f) {
                            dragSpeedAcc = 0f
                            pointerMode = "none"
                            triggerDizzy()
                        }
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (!pointerDown) return true
                val now = SystemClock.uptimeMillis()
                val elapsed = now - downTimeMs
                val moved = hypot(x - downX, y - downY)
                val mode = pointerMode
                pointerDown = false
                pointerMode = "none"
                patActive = false
                mouthDragging = false

                if (elapsed < 350 && moved < 13f * resources.displayMetrics.density) {
                    when (mode) {
                        "eyeL", "eyeR" -> {
                            if (mode == "eyeL") pokeL = 1f else pokeR = 1f
                            eyeScaleY = 0.72f
                            blushAlpha = max(blushAlpha, 0.75f)
                            listener.onHaptic(24)
                            if (!staticMood) updateMood(mood + 2)
                            when {
                                mood >= 18 -> setExpression("angry_2", 4.0f, true)
                                mood >= 11 -> setExpression("angry_1", 3.4f, true)
                                else -> {
                                    setExpression("idle", 0f, false)
                                    blinkPhase = 0.01f
                                    if (showToast) listener.onToast("戳到眼睛啦")
                                }
                            }
                        }
                        "nose" -> {
                            eyeScaleY = 0.78f
                            blushAlpha = max(blushAlpha, 0.75f)
                            listener.onHaptic(20)
                            if (mood >= 15) {
                                setExpression("angry_1", 3.2f, true)
                            } else {
                                val picks = arrayOf("happy_1", "happy_2", "happy_3")
                                setExpression(picks[random.nextInt(picks.size)], 3.0f, true)
                                if (!staticMood) updateMood(mood - 1)
                            }
                        }
                        "bg" -> {
                            if (now - lastTapMs < 280) {
                                listener.onOpenSettings()
                            } else if (expr == "idle") {
                                blinkPhase = 0.01f
                            }
                            lastTapMs = now
                        }
                    }
                }
                return true
            }
        }
        return super.onTouchEvent(e)
    }

    private fun tick(dt: Float) {
        if (cornerWakeTimer > 0f) {
            cornerWakeTimer -= dt
            cornerBtnAlpha += (0.85f - cornerBtnAlpha) * min(1f, dt * 10f)
        } else {
            val target = if (hideCornerBtn) 0f else 0.28f
            cornerBtnAlpha += (target - cornerBtnAlpha) * min(1f, dt * 5f)
        }

        if (paused) return

        clipTime += dt
        if (prevExpr != null) {
            prevClipTime += dt
            fadeProgress = min(1f, fadeProgress + dt / TRANSITION_SEC)
            if (fadeProgress >= 1f) prevExpr = null
        }
        if (expr == "dizzy" || prevExpr == "dizzy") dizzyTime += dt

        val tx = if (expr == "idle") targetGazeX else 0f
        val ty = if (expr == "idle") targetGazeY else 0f
        val gzRate = 1f - exp(-8f * dt)
        gazeX += (tx - gazeX) * gzRate
        gazeY += (ty - gazeY) * gzRate

        eyeScaleVel += ((1f - eyeScaleY) * 220f - eyeScaleVel * 18f) * dt
        eyeScaleY += eyeScaleVel * dt

        if (!mouthDragging) {
            mouthVelX += (-mouthPullX * 190f - mouthVelX * 14f) * dt
            mouthVelY += (-mouthPullY * 190f - mouthVelY * 14f) * dt
            mouthPullX += mouthVelX * dt
            mouthPullY += mouthVelY * dt
            if (abs(mouthPullX) < 0.2f) mouthPullX = 0f
            if (abs(mouthPullY) < 0.2f) mouthPullY = 0f
        }

        if (pointerMode != "cheekL" && pointerMode != "cheekR") {
            val cr = exp(-10f * dt)
            cheekPullX *= cr
            cheekPullY *= cr
            if (abs(cheekPullX) < 0.2f && abs(cheekPullY) < 0.2f) {
                cheekSide = 0
                cheekPullX = 0f
                cheekPullY = 0f
            }
        }

        pokeL = max(0f, pokeL - dt * 3.8f)
        pokeR = max(0f, pokeR - dt * 3.8f)
        blushAlpha = max(0f, blushAlpha - dt * 0.45f)

        if (patActive) {
            patEnergy = min(1f, patEnergy + dt * 6f)
            patMoodTick += dt
            if (patMoodTick >= 0.35f && !staticMood) {
                patMoodTick = 0f
                if (mood > 0) updateMood(mood - 1)
            }
        } else {
            patEnergy = max(0f, patEnergy - dt * 3.5f)
            patMoodTick = 0f
        }

        if (expr == "idle") {
            val idleBusy = pointerDown || winkSide != 0 || pokeL > 0f || pokeR > 0f || mouthDragging ||
                abs(mouthPullY) > 1f || abs(cheekPullX) > 1f || patEnergy > 0.05f
            if (idleBusy && idleClipIdx >= 0) {
                idleClipIdx = -1
                idleClipTime = 0f
                idleClipCooldown = 4.5f + random.nextFloat() * 5.0f
            }
            if (idleClipIdx >= 0 && idleClipIdx < idleClips.size) {
                val ic = idleClips[idleClipIdx]
                idleClipTime += dt
                if (idleClipTime >= ic.frames.size / ic.fps.toFloat()) {
                    idleClipIdx = -1
                    idleClipTime = 0f
                    idleClipCooldown = 5.0f + random.nextFloat() * 6.5f
                    blinkTimer = 2.6f + random.nextFloat() * 2.8f
                }
            } else {
                if (!idleBusy && idleClips.isNotEmpty() && mood <= 10 && abs(gazeX) < 0.08f && abs(gazeY) < 0.08f) {
                    idleClipCooldown -= dt
                    if (idleClipCooldown <= 0f) {
                        idleClipIdx = random.nextInt(idleClips.size)
                        idleClipTime = 0f
                        blinkPhase = 0f
                        gazeX = 0f
                        gazeY = 0f
                    }
                }
                if (idleClipIdx < 0) {
                    if (blinkPhase > 0f) {
                        blinkPhase += dt * 4.6f
                        if (blinkPhase >= 1f) {
                            blinkPhase = 0f
                            eyeScaleY = 0.86f
                        }
                    } else {
                        blinkTimer -= dt
                        if (blinkTimer <= 0f) {
                            blinkPhase = 0.01f
                            blinkTimer = 2.4f + random.nextFloat() * 3.4f
                        }
                    }
                }
            }
        }

        if (expr != "idle" && expr != "sleep" && exprTimer > 0f && !lockEmotions) {
            exprTimer -= dt
            if (exprTimer <= 0f) {
                setExpression("idle", 0f, false)
            }
        }

        if (expr == "idle" && !pointerDown) {
            idleSeconds += dt
            if (!staticMood && idleSeconds > 14f) {
                moodDriftTick += dt
                if (moodDriftTick > 3.5f) {
                    moodDriftTick = 0f
                    if (mood < 14) updateMood(mood + 1)
                }
            }
            if (allowSleep && !lockEmotions && idleSeconds > 22f) {
                setExpression("sleep", 0f, false)
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        val nowNs = SystemClock.elapsedRealtimeNanos()
        val dt = if (lastFrameNs == 0L) 0.016f else ((nowNs - lastFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastFrameNs = nowNs
        tick(dt)

        val theme = currentTheme()
        val outPrev = prevExpr
        val tc = transCanvas
        val tb = transBitmap
        if (outPrev != null && fadeProgress < 1f && tc != null && tb != null) {
            val t = fadeProgress
            val eased = t * t * (3f - 2f * t)
            drawExprTo(canvas, outPrev, prevClipTime, theme)
            drawExprTo(tc, expr, clipTime, theme)
            blitPaint.alpha = (eased * 255f).roundToInt()
            canvas.drawBitmap(tb, 0f, 0f, blitPaint)
        } else {
            drawExprTo(canvas, expr, clipTime, theme)
        }

        if (cornerBtnAlpha > 0.02f) {
            val d = resources.displayMetrics.density
            val sz = cornerBtnSizePx()
            val cx = width - sz * 0.5f - 10f * d
            val cy = sz * 0.5f + 10f * d
            menuPaint.color = theme.fg
            menuPaint.alpha = (cornerBtnAlpha * 48f).roundToInt()
            canvas.drawCircle(cx, cy, 18f * d, menuPaint)
            menuPaint.alpha = (cornerBtnAlpha * 235f).roundToInt()
            val rDot = 2.1f * d
            canvas.drawCircle(cx - 6.5f * d, cy, rDot, menuPaint)
            canvas.drawCircle(cx, cy, rDot, menuPaint)
            canvas.drawCircle(cx + 6.5f * d, cy, rDot, menuPaint)
        }

        if (!paused || cornerWakeTimer > 0f || cornerBtnAlpha > 0.02f) {
            postInvalidateOnAnimation()
        }
    }

    private fun drawExprTo(c: Canvas, key: String, timeSec: Float, theme: KerfusTheme.ThemePreset) {
        c.drawColor(theme.bg)
        c.save()
        c.translate(offX, offY)
        c.scale(drawScale, drawScale)
        when {
            key == "dizzy" && !dizzySpiralPath.isEmpty -> drawDizzyFace(c, theme)
            key != "idle" && posesReady && clips.containsKey(key) -> drawClipFace(c, key, timeSec, theme)
            else -> drawIdleFace(c, theme)
        }
        c.restore()
    }

    private fun drawIdleClipFrame(c: Canvas, clip: IdleClipData, timeSec: Float, theme: KerfusTheme.ThemePreset) {
        val fg = theme.fg
        val fi = min(clip.frames.size - 1, (max(0f, timeSec) * clip.fps).toInt())
        val fr = clip.frames[fi]

        strokePaint.color = fg
        strokePaint.strokeWidth = 68f
        tmpPath.reset()
        for (b in fr.brows) {
            tmpPath.moveTo(b[0], b[1])
            tmpPath.quadTo(b[2], b[3], b[4], b[5])
        }
        c.drawPath(tmpPath, strokePaint)

        fillPaint.color = fg
        val pairs = arrayOf(0 to 1, 2 to 3)
        for ((oi, hi) in pairs) {
            val o = fr.rects[oi]
            val h = fr.rects[hi]
            tmpPath.reset()
            tmpPath.fillType = Path.FillType.EVEN_ODD
            tmpRect.set(o[0], o[1], o[0] + o[2], o[1] + o[3])
            val orx = max(0f, min(o[2] * 0.5f, min(o[3] * 0.5f, o[4])))
            tmpPath.addRoundRect(tmpRect, orx, orx, Path.Direction.CW)
            if (h[2] > 1f && h[3] > 1f) {
                tmpRect.set(h[0], h[1], h[0] + h[2], h[1] + h[3])
                val irx = max(0f, min(h[2] * 0.5f, min(h[3] * 0.5f, h[4])))
                tmpPath.addRoundRect(tmpRect, irx, irx, Path.Direction.CW)
            }
            c.drawPath(tmpPath, fillPaint)
        }

        drawSharedBlush(c, theme, 0f, 0f)
        fillPaint.color = fg
        c.drawPath(idleNosePath, fillPaint)

        strokePaint.color = fg
        strokePaint.strokeWidth = 30f
        tmpPath.reset()
        tmpRect.set(841.5f, 711f, 959.5f, 829f)
        tmpPath.addArc(tmpRect, 180f, -180f)
        tmpRect.set(959.5f, 711f, 1077.5f, 829f)
        tmpPath.arcTo(tmpRect, 180f, -180f, false)
        c.drawPath(tmpPath, strokePaint)

        strokePaint.strokeWidth = 23.5f
        c.drawLine(161.1f, 783.1f, 230.9f, 783.1f, strokePaint)
        c.drawLine(161.3f, 872.2f, 230.7f, 854.8f, strokePaint)
        c.drawLine(1687.3f, 783.1f, 1757.3f, 783.1f, strokePaint)
        c.drawLine(1687.6f, 854.8f, 1756.9f, 872.2f, strokePaint)
    }

    private fun drawIdleFace(c: Canvas, theme: KerfusTheme.ThemePreset) {
        if (idleClipIdx in idleClips.indices) {
            drawIdleClipFrame(c, idleClips[idleClipIdx], idleClipTime, theme)
            return
        }
        val fg = theme.fg
        val blinkClose = if (blinkPhase > 0f) {
            if (blinkPhase < 0.5f) blinkPhase * 2f else (1f - blinkPhase) * 2f
        } else {
            0f
        }
        val grumpyBrow = if (mood > 10) min(1f, (mood - 10) / 10f) else 0f

        // Eyebrows locked to exact 01_idle.svg rest so idleClips have 0.0px jump.
        strokePaint.color = fg
        strokePaint.strokeWidth = 68f
        val browLift = patEnergy * 12f + grumpyBrow * 22f
        val browDeg = grumpyBrow * 24f
        c.save()
        c.translate(752f, 129f + browLift)
        c.rotate(browDeg)
        c.drawLine(-39.4f, 0f, 39.4f, 0f, strokePaint)
        c.restore()
        c.save()
        c.translate(1166f, 129f + browLift)
        c.rotate(-browDeg)
        c.drawLine(-39.4f, 0f, 39.4f, 0f, strokePaint)
        c.restore()

        fillPaint.color = fg
        val cxs = floatArrayOf(522f, 1390f)
        val sides = intArrayOf(-1, 1)
        val pokes = floatArrayOf(pokeL, pokeR)
        for (i in 0..1) {
            val localClose = max(
                blinkClose,
                max(
                    if (winkSide == sides[i]) 0.96f else 0f,
                    max(if (pokes[i] > 0.25f) 0.95f else 0f, patEnergy * 0.85f),
                ),
            )
            val sy = max(0.16f, (1f - localClose * 0.84f) * eyeScaleY)
            val sx = 1f + localClose * 0.14f + (1f - eyeScaleY) * 0.12f
            val ow = 584f * sx
            val oh = 584f * sy
            val orx = min(ow * 0.5f, min(oh * 0.5f, 292f * (1f - localClose * 0.65f)))
            val holeScale = max(0f, 1f - localClose * 1.45f)
            val iw = 404f * holeScale * sx
            val ih = 404f * holeScale * sy
            val irx = min(iw * 0.5f, ih * 0.5f)
            val ex = cxs[i] + gazeX * 24f * (1f - localClose) * 0.35f
            val ey = 540f + gazeY * 16f * (1f - localClose) * 0.35f

            tmpPath.reset()
            tmpPath.fillType = Path.FillType.EVEN_ODD
            tmpRect.set(ex - ow * 0.5f, ey - oh * 0.5f, ex + ow * 0.5f, ey + oh * 0.5f)
            tmpPath.addRoundRect(tmpRect, orx, orx, Path.Direction.CW)
            if (iw > 1f && ih > 1f) {
                tmpRect.set(ex - iw * 0.5f, ey - ih * 0.5f, ex + iw * 0.5f, ey + ih * 0.5f)
                tmpPath.addRoundRect(tmpRect, irx, irx, Path.Direction.CW)
            }
            c.drawPath(tmpPath, fillPaint)
        }

        drawSharedBlush(
            c,
            theme,
            if (cheekSide < 0) cheekPullX * 0.5f else 0f,
            if (cheekSide < 0) cheekPullY * 0.5f else 0f,
            if (cheekSide > 0) cheekPullX * 0.5f else 0f,
            if (cheekSide > 0) cheekPullY * 0.5f else 0f,
        )

        fillPaint.color = fg
        c.drawPath(idleNosePath, fillPaint)

        strokePaint.color = fg
        strokePaint.strokeWidth = 30f
        tmpPath.reset()
        when {
            mood > 13 && abs(mouthPullY) < 10f && abs(mouthPullX) < 10f -> {
                tmpPath.moveTo(855.5f, 815f)
                tmpPath.quadTo(959.5f, 745f, 1063.5f, 815f)
            }
            mouthPullY > 14f || abs(mouthPullX) > 12f -> {
                val mx = mouthPullX
                val my = mouthPullY
                tmpPath.moveTo(841.5f + mx * 0.15f, 770f + my * 0.08f)
                tmpPath.quadTo(900.5f + mx * 0.35f, 829f + my, 959.5f + mx * 0.5f, 770f + my * 0.32f)
                tmpPath.quadTo(1018.5f + mx * 0.35f, 829f + my, 1077.5f + mx * 0.15f, 770f + my * 0.08f)
            }
            else -> {
                tmpRect.set(841.5f, 711f, 959.5f, 829f)
                tmpPath.addArc(tmpRect, 180f, -180f)
                tmpRect.set(959.5f, 711f, 1077.5f, 829f)
                tmpPath.arcTo(tmpRect, 180f, -180f, false)
            }
        }
        c.drawPath(tmpPath, strokePaint)

        strokePaint.strokeWidth = 23.5f
        val ldx = if (cheekSide < 0) cheekPullX else 0f
        val ldy = if (cheekSide < 0) cheekPullY else 0f
        val rdx = if (cheekSide > 0) cheekPullX else 0f
        val rdy = if (cheekSide > 0) cheekPullY else 0f
        c.drawLine(161.1f + ldx, 783.1f + ldy, 230.9f + ldx * 0.5f, 783.1f + ldy * 0.5f, strokePaint)
        c.drawLine(161.3f + ldx, 872.2f + ldy, 230.7f + ldx * 0.5f, 854.8f + ldy * 0.5f, strokePaint)
        c.drawLine(1687.3f + rdx * 0.5f, 783.1f + rdy * 0.5f, 1757.3f + rdx, 783.1f + rdy, strokePaint)
        c.drawLine(1687.6f + rdx * 0.5f, 854.8f + rdy * 0.5f, 1756.9f + rdx, 872.2f + rdy, strokePaint)
    }

    private fun drawSharedBlush(
        c: Canvas,
        theme: KerfusTheme.ThemePreset,
        ldx: Float,
        ldy: Float,
        rdx: Float = 0f,
        rdy: Float = 0f,
    ) {
        val blush = max(blushAlpha, max(if (mood <= 1) 0.26f else 0f, patEnergy * 0.72f))
        if (blush <= 0.01f) return
        val alpha = (blush * 122f).roundToInt().coerceIn(0, 255)
        fillPaint.color = (alpha shl 24) or (theme.blushRgb and 0xFFFFFF)
        val lx = 355f + ldx
        val ly = 750f + ldy
        tmpRect.set(lx - 86f, ly - 38f, lx + 86f, ly + 38f)
        c.drawOval(tmpRect, fillPaint)
        val rx = 1560f + rdx
        val ry = 750f + rdy
        tmpRect.set(rx - 86f, ry - 38f, rx + 86f, ry + 38f)
        c.drawOval(tmpRect, fillPaint)
    }

    private fun drawDizzyFace(c: Canvas, theme: KerfusTheme.ThemePreset) {
        val fg = theme.fg
        val angL = -dizzyTime * 270f
        val angR = angL + 180f

        strokePaint.color = fg
        strokePaint.strokeWidth = 74.51f
        c.save()
        c.translate(751.8f, 130.16f)
        c.rotate(-10.02f)
        c.drawLine(-36.58f, 0f, 36.58f, 0f, strokePaint)
        c.restore()
        c.save()
        c.translate(1168.2f, 130.16f)
        c.rotate(10.02f)
        c.drawLine(-36.58f, 0f, 36.58f, 0f, strokePaint)
        c.restore()

        val cxs = floatArrayOf(527.63f, 1392.37f)
        val angs = floatArrayOf(angL, angR)
        for (i in 0..1) {
            val cx = cxs[i]
            val cy = 540f
            c.save()
            clipCirclePath.reset()
            clipCirclePath.addCircle(cx, cy, 287.42f, Path.Direction.CW)
            c.clipPath(clipCirclePath)
            fillPaint.color = fg
            c.drawRect(cx - 295f, cy - 295f, cx + 295f, cy + 295f, fillPaint)
            c.translate(cx, cy)
            c.rotate(angs[i])
            strokePaint.color = theme.bg
            strokePaint.strokeWidth = 58.77f
            c.drawPath(dizzySpiralPath, strokePaint)
            c.restore()
        }

        fillPaint.color = fg
        c.drawPath(dizzyNosePath, fillPaint)

        strokePaint.color = fg
        strokePaint.strokeWidth = 17.49f
        tmpPath.reset()
        tmpPath.moveTo(960f, 816.52f)
        tmpPath.cubicTo(957.31f, 876.06f, 912.57f, 920.8f, 865.14f, 921.48f)
        tmpPath.moveTo(960f, 816.52f)
        tmpPath.cubicTo(962.69f, 876.06f, 1007.43f, 920.8f, 1054.86f, 921.48f)
        tmpPath.moveTo(908.04f, 919.79f)
        tmpPath.quadTo(960f, 965f, 1011.96f, 919.79f)
        c.drawPath(tmpPath, strokePaint)

        val ph = dizzyTime * PI * 2.0
        strokePaint.strokeWidth = 24.89f
        drawWave(c, 150.96f, 241.79f, 783.95f, 783.95f, 1.0, ph)
        drawWave(c, 150.96f, 241.79f, 872.0f, 855.0f, 1.0, ph)
        drawWave(c, 1678.21f, 1769.04f, 783.95f, 783.95f, -1.0, ph)
        drawWave(c, 1678.21f, 1769.04f, 855.0f, 872.0f, -1.0, ph)
    }

    private fun drawWave(c: Canvas, x0: Float, x1: Float, y0: Float, y1: Float, dir: Double, ph: Double) {
        tmpPath.reset()
        for (i in 0..20) {
            val u = i / 20f
            val x = x0 + (x1 - x0) * u
            val y = y0 + (y1 - y0) * u + (4.1 * sin(u * 4.2 * PI + dir * ph)).toFloat()
            if (i == 0) tmpPath.moveTo(x, y) else tmpPath.lineTo(x, y)
        }
        c.drawPath(tmpPath, strokePaint)
    }

    private fun drawClipFace(c: Canvas, key: String, timeSec: Float, theme: KerfusTheme.ThemePreset) {
        val cd = clips[key] ?: return
        val rawIdx = (max(0f, timeSec) * cd.fps).toInt()
        val len = cd.timeline.size
        val lockRange = LOCK_HOLD_RANGE[key]
        val ti = when {
            key == "sleep" -> rawIdx % len
            lockEmotions && lockRange != null && rawIdx >= lockRange.second -> {
                val span = max(1, lockRange.second - lockRange.first)
                lockRange.first + ((rawIdx - lockRange.first) % span)
            }
            else -> min(len - 1, rawIdx)
        }
        for (ly in cd.frames[cd.timeline[ti]]) {
            val baseColor = if (ly.isPrimaryWhite) theme.fg else ly.fillColor
            val alpha = (ly.alpha * 255f).roundToInt().coerceIn(0, 255)
            fillPaint.color = (alpha shl 24) or (baseColor and 0xFFFFFF)
            if (ly.isCircle) {
                c.drawCircle(ly.cx, ly.cy, ly.r, fillPaint)
            } else {
                ly.path?.let { c.drawPath(it, fillPaint) }
            }
        }
    }

    companion object {
        const val SRC_W = 1920f
        const val SRC_H = 1080f
        private const val TRANSITION_SEC = 0.22f

        private val LOCK_HOLD_RANGE = mapOf(
            "happy_1" to (18 to 22),
            "happy_2" to (24 to 38),
            "happy_3" to (12 to 46),
            "angry_1" to (20 to 48),
            "angry_2" to (12 to 82),
        )

        private fun labelFor(key: String): String = when (key) {
            "happy_1" -> "开心 ><"
            "happy_2" -> "歪头 Wink"
            "happy_3" -> "星星眼"
            "angry_1" -> "生气"
            "angry_2" -> "暴怒"
            "sleep" -> "睡觉"
            "dizzy" -> "眩晕"
            else -> "待机"
        }

        /** Parse closed/open SVG paths containing M/L/C/Z commands emitted by subpixel_bezier.py. */
        private fun parseSvgPath(d: String): Path {
            val p = Path().apply { fillType = Path.FillType.EVEN_ODD }
            val len = d.length
            var i = 0
            var cmd = '\u0000'
            val nums = FloatArray(6)
            while (i < len) {
                while (i < len && (d[i] <= ' ' || d[i] == ',')) i++
                if (i >= len) break
                val ch = d[i]
                if (ch in 'A'..'Z' || ch in 'a'..'z') {
                    cmd = ch
                    i++
                }
                if (cmd == 'Z' || cmd == 'z') {
                    p.close()
                    cmd = '\u0000'
                    continue
                }
                val need = if (cmd == 'C') 6 else 2
                var got = 0
                while (got < need && i < len) {
                    while (i < len && (d[i] <= ' ' || d[i] == ',')) i++
                    if (i >= len) break
                    val nc = d[i]
                    if (nc in 'A'..'Z' || nc in 'a'..'z') break
                    val start = i
                    if (nc == '-' || nc == '+') i++
                    while (i < len && (d[i] in '0'..'9' || d[i] == '.')) i++
                    nums[got++] = d.substring(start, i).toFloat()
                }
                when {
                    cmd == 'M' && got == 2 -> {
                        p.moveTo(nums[0], nums[1])
                        cmd = 'L'
                    }
                    cmd == 'L' && got == 2 -> p.lineTo(nums[0], nums[1])
                    cmd == 'C' && got == 6 -> p.cubicTo(nums[0], nums[1], nums[2], nums[3], nums[4], nums[5])
                }
            }
            return p
        }
    }
}
