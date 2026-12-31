package com.zgqinc.kerfusouo.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import com.zgqinc.kerfusouo.data.IdleClipData
import com.zgqinc.kerfusouo.data.KerfusPoseBundle
import com.zgqinc.kerfusouo.data.KerfusPoseRepository
import com.zgqinc.kerfusouo.domain.FacePhysicsEngine
import com.zgqinc.kerfusouo.ui.Expression
import com.zgqinc.kerfusouo.ui.UserSettings
import com.zgqinc.kerfusouo.ui.theme.KerfusFacePalette
import com.zgqinc.kerfusouo.ui.theme.LocalKerfusFacePalette
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val SRC_W = 1920f
private const val SRC_H = 1080f

/**
 * Pure Jetpack Compose vector canvas driven by [withFrameNanos].
 * Recomposition is isolated to the draw phase via [drawTick], and transitions use a
 * double-buffered offscreen Bitmap for zero-dip smoothstep crossfades across all themes.
 */
@Composable
fun KerfusFaceCanvas(
    engine: FacePhysicsEngine,
    poses: KerfusPoseBundle?,
    settings: UserSettings,
    paused: Boolean,
    callbacks: FacePhysicsEngine.Callbacks,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalKerfusFacePalette.current
    val density = LocalDensity.current.density

    val latestPoses by rememberUpdatedState(poses)
    val latestSettings by rememberUpdatedState(settings)
    val latestPaused by rememberUpdatedState(paused)
    val latestCallbacks by rememberUpdatedState(callbacks)
    val latestOpenSettings by rememberUpdatedState(onOpenSettings)

    val renderer = remember { KerfusCanvasRenderer() }
    var drawTick by remember { mutableLongStateOf(0L) }
    var viewW by remember { mutableLongStateOf(1L) }
    var viewH by remember { mutableLongStateOf(1L) }

    DisposableEffect(Unit) {
        onDispose { renderer.release() }
    }

    LaunchedEffect(Unit) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                val dt = if (lastNs == 0L) 0.016f else ((frameNs - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = frameNs
                engine.tick(dt, latestPaused, latestPoses, latestSettings, latestCallbacks)
                drawTick = frameNs
            }
        }
    }

    fun computeTransform(w: Float, h: Float): Triple<Float, Float, Float> {
        val pad = if (w < h) 0.96f else 0.94f
        val scale = min((w * pad) / SRC_W, (h * pad) / SRC_H)
        val ox = (w - SRC_W * scale) * 0.5f
        val oy = (h - SRC_H * scale) * 0.5f
        return Triple(scale, ox, oy)
    }

    fun hitZone(fx: Float, fy: Float, disableMouth: Boolean): String = when {
        fx > 430 && fx < 1490 && fy < 290 -> "headpat"
        fx > 820 && fx < 1100 && fy > 615 && fy < 745 -> "nose"
        !disableMouth && fx > 720 && fx < 1200 && fy >= 745 && fy < 935 -> "mouth"
        fx > 140 && fx < 430 && fy > 600 && fy < 920 -> "cheekL"
        fx > 1490 && fx < 1780 && fy > 600 && fy < 920 -> "cheekR"
        fx > 200 && fx < 860 && fy > 230 && fy < 840 -> "eyeL"
        fx > 1060 && fx < 1720 && fy > 230 && fy < 840 -> "eyeR"
        else -> "bg"
    }

    val lastTapMs = remember { LongArray(1) }

    Canvas(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { size ->
                viewW = size.width.toLong().coerceAtLeast(1L)
                viewH = size.height.toLong().coerceAtLeast(1L)
                renderer.ensureBuffer(size.width, size.height)
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val w = size.width.toFloat()
                    val h = size.height.toFloat()
                    val (scale, ox, oy) = computeTransform(w, h)

                    engine.wakeCornerButton()
                    engine.cancelIdleClip()

                    val cornerSz = 44f * density
                    val cornerPad = 12f * density
                    if (down.position.x >= w - cornerSz - cornerPad * 1.5f && down.position.y <= cornerSz + cornerPad * 1.5f) {
                        latestCallbacks.onHaptic(18)
                        latestOpenSettings()
                        down.consume()
                        return@awaitEachGesture
                    }

                    val downPos = down.position
                    var lastPos = downPos
                    val downTimeMs = SystemClock.uptimeMillis()
                    engine.pointerDown = true
                    engine.resetDragShake()
                    engine.resetPatDist()

                    if (engine.expr == Expression.SLEEP) {
                        engine.wakeFromSleep(latestPoses, latestSettings, latestCallbacks)
                        latestCallbacks.onHaptic(18)
                        engine.pointerMode = "none"
                    } else {
                        val fx = (downPos.x - ox) / scale
                        val fy = (downPos.y - oy) / scale
                        val zone = hitZone(fx, fy, latestSettings.disableMouthStretch)
                        engine.pointerMode = zone
                        when (zone) {
                            "headpat" -> engine.patActive = true
                            "mouth" -> engine.mouthDragging = true
                            "cheekL" -> engine.cheekSide = -1
                            "cheekR" -> engine.cheekSide = 1
                        }
                    }

                    var ended = false
                    while (!ended) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: event.changes.firstOrNull()
                        if (change == null || !change.pressed) {
                            ended = true
                            val upPos = change?.position ?: lastPos
                            val now = SystemClock.uptimeMillis()
                            val elapsed = now - downTimeMs
                            val moved = hypot(upPos.x - downPos.x, upPos.y - downPos.y)
                            val mode = engine.pointerMode
                            engine.pointerDown = false
                            engine.pointerMode = "none"
                            engine.patActive = false
                            engine.mouthDragging = false

                            if (elapsed < 350 && moved < 13f * density) {
                                when (mode) {
                                    "eyeL" -> engine.onTapEye(-1, latestPoses, latestSettings, latestCallbacks)
                                    "eyeR" -> engine.onTapEye(1, latestPoses, latestSettings, latestCallbacks)
                                    "nose" -> engine.onTapNose(latestPoses, latestSettings, latestCallbacks)
                                    "bg" -> {
                                        if (now - lastTapMs[0] < 280) {
                                            latestOpenSettings()
                                        } else {
                                            engine.onTapBackground()
                                        }
                                        lastTapMs[0] = now
                                    }
                                }
                            }
                        } else {
                            val pos = change.position
                            val fx = (pos.x - ox) / scale
                            val fy = (pos.y - oy) / scale
                            engine.onGazeTarget((fx - SRC_W * 0.5f) / 680f, (fy - SRC_H * 0.5f) / 420f)
                            engine.wakeCornerButton()
                            val dx = pos.x - lastPos.x
                            val dy = pos.y - lastPos.y
                            val dist = hypot(dx, dy)
                            lastPos = pos

                            when (engine.pointerMode) {
                                "headpat" -> engine.onHeadPatMove(dist, latestPoses, latestSettings, latestCallbacks)
                                "mouth" -> {
                                    val dpx = (pos.x - downPos.x) / scale
                                    val dpy = (pos.y - downPos.y) / scale
                                    engine.mouthPullX = (dpx * 0.65f).coerceIn(-120f, 120f)
                                    engine.mouthPullY = (dpy * 0.72f).coerceIn(-25f, 145f)
                                    if (engine.expr != Expression.IDLE) {
                                        engine.setExpression(
                                            Expression.IDLE,
                                            latestPoses,
                                            latestSettings,
                                            latestCallbacks,
                                            style = FacePhysicsEngine.TransitionStyle.SNAPPY,
                                        )
                                    }
                                }
                                "cheekL", "cheekR" -> {
                                    val dpx = (pos.x - downPos.x) / scale
                                    val dpy = (pos.y - downPos.y) / scale
                                    engine.cheekPullX = (dpx * 0.6f).coerceIn(-90f, 90f)
                                    engine.cheekPullY = (dpy * 0.5f).coerceIn(-55f, 55f)
                                    engine.addBlush(0.04f)
                                    if (engine.expr != Expression.IDLE) {
                                        engine.setExpression(
                                            Expression.IDLE,
                                            latestPoses,
                                            latestSettings,
                                            latestCallbacks,
                                            style = FacePhysicsEngine.TransitionStyle.SNAPPY,
                                        )
                                    }
                                }
                                "bg", "eyeL", "eyeR" -> {
                                    if (engine.onDragShake(dx, dist, latestPoses, latestSettings, latestCallbacks)) {
                                        engine.pointerMode = "none"
                                    }
                                }
                            }
                            change.consume()
                        }
                    }
                }
            },
    ) {
        // Reading drawTick scopes 60/120Hz invalidation strictly to this Canvas draw phase.
        @Suppress("UNUSED_VARIABLE")
        val frameToken = drawTick
        val (scale, ox, oy) = computeTransform(size.width, size.height)
        drawIntoCanvas { composeCanvas ->
            renderer.renderFrame(
                canvas = composeCanvas.nativeCanvas,
                w = size.width.toInt().coerceAtLeast(viewW.toInt()),
                h = size.height.toInt().coerceAtLeast(viewH.toInt()),
                scale = scale,
                offX = ox,
                offY = oy,
                density = density,
                engine = engine,
                poses = latestPoses,
                settings = latestSettings,
                palette = palette,
            )
        }
    }
}

private class KerfusCanvasRenderer {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val menuPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val blitPaint = Paint()
    private val tmpRect = RectF()
    private val tmpPath = Path()
    private val clipCirclePath = Path()
    private val idleNosePath = KerfusPoseRepository.parseSvgPath(
        "M959.4 672.3C988.9 672.3 1001.2 683 1001.2 698.2C1001.2 714 983.1 728.7 959.4 728.7C935.7 728.7 917.6 714 917.6 698.2C917.6 683 929.9 672.3 959.4 672.3Z"
    )
    private val dizzyNosePath = KerfusPoseRepository.parseSvgPath(
        "M960 674.19C989.91 674.19 1002.38 684.98 1002.38 700.31C1002.38 716.21 984.01 730.97 960 730.97C935.99 730.97 917.62 716.21 917.62 700.31C917.62 684.98 930.09 674.19 960 674.19Z"
    )

    private var transBitmap: Bitmap? = null
    private var transCanvas: AndroidCanvas? = null

    fun ensureBuffer(w: Int, h: Int) {
        if (w <= 0 || h <= 0) return
        val cur = transBitmap
        if (cur != null && cur.width == w && cur.height == h) return
        cur?.recycle()
        transBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
            transCanvas = AndroidCanvas(it)
        }
    }

    fun release() {
        transBitmap?.recycle()
        transBitmap = null
        transCanvas = null
    }

    fun renderFrame(
        canvas: AndroidCanvas,
        w: Int,
        h: Int,
        scale: Float,
        offX: Float,
        offY: Float,
        density: Float,
        engine: FacePhysicsEngine,
        poses: KerfusPoseBundle?,
        settings: UserSettings,
        palette: KerfusFacePalette,
    ) {
        val prev = engine.prevExpr
        val tb = transBitmap
        val tc = transCanvas
        if (prev != null && engine.fadeProgress < 1f && tb != null && tc != null) {
            val t = engine.fadeProgress
            // Snappy touch reactions use fast-start ease-out cubic; calm drift/sleep uses smoothstep.
            val eased = if (engine.transitionEaseOut) {
                val inv = 1f - t
                1f - inv * inv * inv
            } else {
                t * t * (3f - 2f * t)
            }
            drawExprTo(canvas, prev, engine.prevClipTime, scale, offX, offY, engine, poses, settings, palette)
            drawExprTo(tc, engine.expr, engine.clipTime, scale, offX, offY, engine, poses, settings, palette)
            blitPaint.alpha = (eased * 255f).roundToInt()
            canvas.drawBitmap(tb, 0f, 0f, blitPaint)
        } else {
            drawExprTo(canvas, engine.expr, engine.clipTime, scale, offX, offY, engine, poses, settings, palette)
        }

        // Auto-fading corner "..." menu button (mirrors 0u0)
        if (engine.cornerBtnAlpha > 0.02f) {
            val sz = 44f * density
            val cx = w - sz * 0.5f - 10f * density
            val cy = sz * 0.5f + 10f * density
            menuPaint.color = palette.fg
            menuPaint.alpha = (engine.cornerBtnAlpha * 48f).roundToInt()
            canvas.drawCircle(cx, cy, 18f * density, menuPaint)
            menuPaint.alpha = (engine.cornerBtnAlpha * 235f).roundToInt()
            val rDot = 2.1f * density
            canvas.drawCircle(cx - 6.5f * density, cy, rDot, menuPaint)
            canvas.drawCircle(cx, cy, rDot, menuPaint)
            canvas.drawCircle(cx + 6.5f * density, cy, rDot, menuPaint)
        }
    }

    private fun drawExprTo(
        c: AndroidCanvas,
        expr: Expression,
        timeSec: Float,
        scale: Float,
        offX: Float,
        offY: Float,
        engine: FacePhysicsEngine,
        poses: KerfusPoseBundle?,
        settings: UserSettings,
        palette: KerfusFacePalette,
    ) {
        c.drawColor(palette.bg)
        c.save()
        c.translate(offX + engine.faceJiggleX * scale, offY + engine.faceJiggleY * scale)
        c.scale(scale, scale)
        when {
            expr == Expression.DIZZY && poses != null && !poses.dizzySpiralPath.isEmpty -> {
                drawDizzyFace(c, engine, poses.dizzySpiralPath, palette)
            }
            expr != Expression.IDLE && poses != null && poses.clips.containsKey(expr.id) -> {
                drawClipFace(c, expr.id, timeSec, poses, settings, palette)
            }
            else -> {
                val idleClips = poses?.idleClips.orEmpty()
                if (engine.idleClipIdx in idleClips.indices) {
                    drawIdleClipFrame(c, idleClips[engine.idleClipIdx], engine.idleClipTime, engine, settings, palette)
                } else {
                    drawIdleFace(c, engine, settings, palette)
                }
            }
        }
        c.restore()
    }

    private fun drawIdleClipFrame(
        c: AndroidCanvas,
        clip: IdleClipData,
        timeSec: Float,
        engine: FacePhysicsEngine,
        settings: UserSettings,
        palette: KerfusFacePalette,
    ) {
        val fg = palette.fg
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
        for ((oi, hi) in arrayOf(0 to 1, 2 to 3)) {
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

        drawSharedBlush(c, engine, settings, palette, 0f, 0f, 0f, 0f)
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

    private fun drawIdleFace(
        c: AndroidCanvas,
        engine: FacePhysicsEngine,
        settings: UserSettings,
        palette: KerfusFacePalette,
    ) {
        val fg = palette.fg
        val blinkClose = if (engine.blinkPhase > 0f) {
            if (engine.blinkPhase < 0.5f) engine.blinkPhase * 2f else (1f - engine.blinkPhase) * 2f
        } else {
            0f
        }
        val grumpyBrow = if (settings.mood > 10) min(1f, (settings.mood - 10) / 10f) else 0f

        strokePaint.color = fg
        strokePaint.strokeWidth = 68f
        val browLift = engine.patEnergy * 12f + grumpyBrow * 22f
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
        val pokes = floatArrayOf(engine.pokeL, engine.pokeR)
        for (i in 0..1) {
            val localClose = max(
                blinkClose,
                max(
                    if (engine.winkSide == sides[i]) 0.96f else 0f,
                    max(if (pokes[i] > 0.25f) 0.95f else 0f, engine.patEnergy * 0.85f),
                ),
            )
            val sy = max(0.16f, (1f - localClose * 0.84f) * engine.eyeScaleY)
            val sx = 1f + localClose * 0.14f + (1f - engine.eyeScaleY) * 0.12f
            val ow = 584f * sx
            val oh = 584f * sy
            val orx = min(ow * 0.5f, min(oh * 0.5f, 292f * (1f - localClose * 0.65f)))
            val holeScale = max(0f, 1f - localClose * 1.45f)
            val iw = 404f * holeScale * sx
            val ih = 404f * holeScale * sy
            val irx = min(iw * 0.5f, ih * 0.5f)
            val ex = cxs[i] + engine.gazeX * 24f * (1f - localClose) * 0.35f
            val ey = 540f + engine.gazeY * 16f * (1f - localClose) * 0.35f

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
            engine,
            settings,
            palette,
            if (engine.cheekSide < 0) engine.cheekPullX * 0.5f else 0f,
            if (engine.cheekSide < 0) engine.cheekPullY * 0.5f else 0f,
            if (engine.cheekSide > 0) engine.cheekPullX * 0.5f else 0f,
            if (engine.cheekSide > 0) engine.cheekPullY * 0.5f else 0f,
        )

        fillPaint.color = fg
        c.drawPath(idleNosePath, fillPaint)

        strokePaint.color = fg
        strokePaint.strokeWidth = 30f
        tmpPath.reset()
        val mx = engine.mouthPullX
        val my = engine.mouthPullY
        when {
            settings.mood > 13 && kotlin.math.abs(my) < 10f && kotlin.math.abs(mx) < 10f -> {
                tmpPath.moveTo(855.5f, 815f)
                tmpPath.quadTo(959.5f, 745f, 1063.5f, 815f)
            }
            my > 14f || kotlin.math.abs(mx) > 12f -> {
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
        val ldx = if (engine.cheekSide < 0) engine.cheekPullX else 0f
        val ldy = if (engine.cheekSide < 0) engine.cheekPullY else 0f
        val rdx = if (engine.cheekSide > 0) engine.cheekPullX else 0f
        val rdy = if (engine.cheekSide > 0) engine.cheekPullY else 0f
        c.drawLine(161.1f + ldx, 783.1f + ldy, 230.9f + ldx * 0.5f, 783.1f + ldy * 0.5f, strokePaint)
        c.drawLine(161.3f + ldx, 872.2f + ldy, 230.7f + ldx * 0.5f, 854.8f + ldy * 0.5f, strokePaint)
        c.drawLine(1687.3f + rdx * 0.5f, 783.1f + rdy * 0.5f, 1757.3f + rdx, 783.1f + rdy, strokePaint)
        c.drawLine(1687.6f + rdx * 0.5f, 854.8f + rdy * 0.5f, 1756.9f + rdx, 872.2f + rdy, strokePaint)
    }

    private fun drawSharedBlush(
        c: AndroidCanvas,
        engine: FacePhysicsEngine,
        settings: UserSettings,
        palette: KerfusFacePalette,
        ldx: Float,
        ldy: Float,
        rdx: Float,
        rdy: Float,
    ) {
        val blush = max(engine.blushAlpha, max(if (settings.mood <= 1) 0.26f else 0f, engine.patEnergy * 0.72f))
        if (blush <= 0.01f) return
        val alpha = (blush * 122f).roundToInt().coerceIn(0, 255)
        fillPaint.color = (alpha shl 24) or (palette.blushRgb and 0xFFFFFF)
        tmpRect.set(355f + ldx - 86f, 750f + ldy - 38f, 355f + ldx + 86f, 750f + ldy + 38f)
        c.drawOval(tmpRect, fillPaint)
        tmpRect.set(1560f + rdx - 86f, 750f + rdy - 38f, 1560f + rdx + 86f, 750f + rdy + 38f)
        c.drawOval(tmpRect, fillPaint)
    }

    private fun drawDizzyFace(
        c: AndroidCanvas,
        engine: FacePhysicsEngine,
        spiralPath: Path,
        palette: KerfusFacePalette,
    ) {
        val fg = palette.fg
        val angL = -engine.dizzyTime * 270f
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
            strokePaint.color = palette.bg
            strokePaint.strokeWidth = 58.77f
            c.drawPath(spiralPath, strokePaint)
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

        val ph = engine.dizzyTime * PI * 2.0
        strokePaint.strokeWidth = 24.89f
        drawWave(c, 150.96f, 241.79f, 783.95f, 783.95f, 1.0, ph)
        drawWave(c, 150.96f, 241.79f, 872.0f, 855.0f, 1.0, ph)
        drawWave(c, 1678.21f, 1769.04f, 783.95f, 783.95f, -1.0, ph)
        drawWave(c, 1678.21f, 1769.04f, 855.0f, 872.0f, -1.0, ph)
    }

    private fun drawWave(c: AndroidCanvas, x0: Float, x1: Float, y0: Float, y1: Float, dir: Double, ph: Double) {
        tmpPath.reset()
        for (i in 0..20) {
            val u = i / 20f
            val x = x0 + (x1 - x0) * u
            val y = y0 + (y1 - y0) * u + (4.1 * sin(u * 4.2 * PI + dir * ph)).toFloat()
            if (i == 0) tmpPath.moveTo(x, y) else tmpPath.lineTo(x, y)
        }
        c.drawPath(tmpPath, strokePaint)
    }

    private fun drawClipFace(
        c: AndroidCanvas,
        key: String,
        timeSec: Float,
        poses: KerfusPoseBundle,
        settings: UserSettings,
        palette: KerfusFacePalette,
    ) {
        val cd = poses.clips[key] ?: return
        val rawIdx = (max(0f, timeSec) * cd.fps).toInt()
        val len = cd.timeline.size
        val lockRange = FacePhysicsEngine.LOCK_HOLD_RANGES[key]
        val ti = when {
            key == "sleep" -> rawIdx % len
            settings.lockEmotions && lockRange != null && rawIdx >= lockRange.last -> {
                val span = max(1, lockRange.last - lockRange.first)
                lockRange.first + ((rawIdx - lockRange.first) % span)
            }
            else -> min(len - 1, rawIdx)
        }
        for (ly in cd.frames[cd.timeline[ti]]) {
            val baseColor = if (ly.isPrimaryWhite) palette.fg else ly.fillColor
            val alpha = (ly.alpha * 255f).roundToInt().coerceIn(0, 255)
            fillPaint.color = (alpha shl 24) or (baseColor and 0xFFFFFF)
            if (ly.isCircle) {
                c.drawCircle(ly.cx, ly.cy, ly.r, fillPaint)
            } else {
                ly.path?.let { c.drawPath(it, fillPaint) }
            }
        }
    }
}
