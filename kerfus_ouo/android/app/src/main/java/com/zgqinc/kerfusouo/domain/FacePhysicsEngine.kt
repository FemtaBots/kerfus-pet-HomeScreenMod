package com.zgqinc.kerfusouo.domain

import com.zgqinc.kerfusouo.data.KerfusPoseBundle
import com.zgqinc.kerfusouo.ui.Expression
import com.zgqinc.kerfusouo.ui.UserSettings
import java.util.Random
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Headless 60/120Hz physics & expression state machine modeled on 0u0 v1.611 behavior.
 * Kept free of Android View/Compose dependencies so per-frame updates avoid UI recomposition.
 */
class FacePhysicsEngine {
    /**
     * Separates snappy touch/reaction transitions from calm ambient transitions so
     * direct interactions never feel sluggish while drift/sleep stays soft.
     */
    enum class TransitionStyle(val durationSec: Float, val snappyEaseOut: Boolean) {
        SNAPPY(0.12f, true),
        EXPRESSIVE(0.20f, false),
        CALM(0.28f, false),
        SLEEP(0.36f, false),
    }

    interface Callbacks {
        fun onExpressionChanged(expr: Expression, notify: Boolean)
        fun onMoodChanged(newMood: Int)
        fun onHaptic(durationMs: Int)
        fun onEyePoked()
    }

    private val random = Random()

    var expr: Expression = Expression.IDLE
        private set
    var clipTime: Float = 0f
        private set
    var prevExpr: Expression? = null
        private set
    var prevClipTime: Float = 0f
        private set
    var fadeProgress: Float = 1f
        private set
    private var transitionDurationSec: Float = TransitionStyle.CALM.durationSec
    var transitionEaseOut: Boolean = false
        private set
    private var exprTimer: Float = 0f

    var idleClipIdx: Int = -1
        private set
    var idleClipTime: Float = 0f
        private set
    private var idleClipCooldown: Float = 5.5f
    private var idleSeconds: Float = 0f
    private var moodDriftTick: Float = 0f

    var blinkPhase: Float = 0f
        private set
    private var blinkTimer: Float = 2.8f
    var winkSide: Int = 0
        private set
    var pokeL: Float = 0f
        private set
    var pokeR: Float = 0f
        private set
    var eyeScaleY: Float = 1f
        private set
    private var eyeScaleVel: Float = 0f
    var gazeX: Float = 0f
        private set
    var gazeY: Float = 0f
        private set
    private var targetGazeX: Float = 0f
    private var targetGazeY: Float = 0f

    var patEnergy: Float = 0f
        private set
    var patActive: Boolean = false
    private var patDistAcc: Float = 0f
    private var patMoodTick: Float = 0f
    var blushAlpha: Float = 0f
        private set

    var mouthPullX: Float = 0f
    var mouthPullY: Float = 0f
    private var mouthVelX: Float = 0f
    private var mouthVelY: Float = 0f
    var mouthDragging: Boolean = false

    var cheekSide: Int = 0
    var cheekPullX: Float = 0f
    var cheekPullY: Float = 0f
    var dizzyTime: Float = 0f
        private set
    var cornerBtnAlpha: Float = 0.35f
        private set
    var cornerWakeTimer: Float = 2.6f

    var pointerDown: Boolean = false
    var pointerMode: String = "none"
    private var dragSpeedAcc: Float = 0f

    // Accelerometer shake accumulation (0u0 exact g thresholds)
    private var hasLastAccel = false
    private var lastAx = 0f
    private var lastAy = 0f
    private var lastAz = 0f
    private var shakeEnergy = 0

    fun setExpression(
        next: Expression,
        poses: KerfusPoseBundle?,
        settings: UserSettings,
        callbacks: Callbacks,
        holdSec: Float = 0f,
        notify: Boolean = false,
        paused: Boolean = false,
        style: TransitionStyle = TransitionStyle.CALM,
    ) {
        val changed = next != expr
        if (changed) {
            idleClipIdx = -1
            idleClipTime = 0f
            if (!paused) {
                prevExpr = expr
                prevClipTime = clipTime
                fadeProgress = 0f
                transitionDurationSec = style.durationSec
                transitionEaseOut = style.snappyEaseOut
            } else {
                prevExpr = null
                fadeProgress = 1f
            }
            expr = next
            clipTime = 0f
        } else if (next != Expression.SLEEP && next != Expression.DIZZY && next != Expression.IDLE) {
            clipTime = 0f
        }

        val clip = poses?.clips?.get(next.id)
        exprTimer = when {
            next == Expression.IDLE || next == Expression.SLEEP || settings.lockEmotions -> 0f
            clip != null -> max(0.5f, clip.durationSec - 0.14f)
            holdSec > 0f -> holdSec
            next == Expression.DIZZY -> 4.0f
            else -> 3.0f
        }
        idleSeconds = 0f
        if (changed) {
            callbacks.onExpressionChanged(next, notify)
        }
    }

    fun onGazeTarget(normX: Float, normY: Float) {
        targetGazeX = normX.coerceIn(-1f, 1f)
        targetGazeY = normY.coerceIn(-1f, 1f)
    }

    fun cancelIdleClip() {
        idleClipIdx = -1
        idleClipTime = 0f
    }

    fun wakeFromSleep(poses: KerfusPoseBundle?, settings: UserSettings, callbacks: Callbacks) {
        idleSeconds = 0f
        if (expr == Expression.SLEEP) {
            setExpression(Expression.IDLE, poses, settings, callbacks, notify = false, style = TransitionStyle.SNAPPY)
            eyeScaleY = 0.72f
        }
    }

    fun onHeadPatMove(dist: Float, poses: KerfusPoseBundle?, settings: UserSettings, callbacks: Callbacks) {
        patDistAcc += dist
        patActive = true
        if (expr == Expression.IDLE && patDistAcc > 420f && settings.mood <= 4) {
            patDistAcc = 0f
            callbacks.onHaptic(22)
            val pick = if (random.nextFloat() < 0.55f) Expression.HAPPY_1 else Expression.HAPPY_3
            setExpression(pick, poses, settings, callbacks, holdSec = 2.8f, notify = true, style = TransitionStyle.EXPRESSIVE)
        }
    }

    fun resetPatDist() {
        patDistAcc = 0f
    }

    fun addBlush(delta: Float) {
        blushAlpha = min(0.85f, blushAlpha + delta)
    }

    fun onDragShake(dx: Float, dist: Float, poses: KerfusPoseBundle?, settings: UserSettings, callbacks: Callbacks): Boolean {
        if (abs(dx) > 18f) dragSpeedAcc += dist
        if (dragSpeedAcc > 950f) {
            dragSpeedAcc = 0f
            callbacks.onHaptic(45)
            setExpression(Expression.DIZZY, poses, settings, callbacks, holdSec = 4.2f, notify = true, style = TransitionStyle.SNAPPY)
            return true
        }
        return false
    }

    fun resetDragShake() {
        dragSpeedAcc = 0f
    }

    fun onTapEye(side: Int, poses: KerfusPoseBundle?, settings: UserSettings, callbacks: Callbacks) {
        if (side < 0) pokeL = 1f else pokeR = 1f
        eyeScaleY = 0.72f
        blushAlpha = max(blushAlpha, 0.75f)
        callbacks.onHaptic(24)
        val nextMood = if (!settings.staticMood) (settings.mood + 2).coerceIn(0, 20) else settings.mood
        if (nextMood != settings.mood) callbacks.onMoodChanged(nextMood)
        when {
            nextMood >= 18 -> setExpression(Expression.ANGRY_2, poses, settings, callbacks, holdSec = 4.0f, notify = true, style = TransitionStyle.SNAPPY)
            nextMood >= 11 -> setExpression(Expression.ANGRY_1, poses, settings, callbacks, holdSec = 3.4f, notify = true, style = TransitionStyle.SNAPPY)
            else -> {
                setExpression(Expression.IDLE, poses, settings, callbacks, notify = false, style = TransitionStyle.SNAPPY)
                blinkPhase = 0.01f
                if (settings.showToast) callbacks.onEyePoked()
            }
        }
    }

    fun onTapNose(poses: KerfusPoseBundle?, settings: UserSettings, callbacks: Callbacks) {
        eyeScaleY = 0.78f
        blushAlpha = max(blushAlpha, 0.75f)
        callbacks.onHaptic(20)
        if (settings.mood >= 15) {
            setExpression(Expression.ANGRY_1, poses, settings, callbacks, holdSec = 3.2f, notify = true, style = TransitionStyle.SNAPPY)
        } else {
            val picks = arrayOf(Expression.HAPPY_1, Expression.HAPPY_2, Expression.HAPPY_3)
            setExpression(picks[random.nextInt(picks.size)], poses, settings, callbacks, holdSec = 3.0f, notify = true, style = TransitionStyle.SNAPPY)
            if (!settings.staticMood && settings.mood > 0) callbacks.onMoodChanged(settings.mood - 1)
        }
    }

    fun onTapBackground() {
        if (expr == Expression.IDLE) blinkPhase = 0.01f
    }

    fun onAccelerometer(
        axG: Float,
        ayG: Float,
        azG: Float,
        poses: KerfusPoseBundle?,
        settings: UserSettings,
        callbacks: Callbacks,
    ) {
        if (hasLastAccel) {
            val delta = abs(axG - lastAx) + abs(ayG - lastAy) + abs(azG - lastAz)
            if (delta > 0.12f) {
                idleSeconds = 0f
                if (expr == Expression.SLEEP) {
                    setExpression(Expression.IDLE, poses, settings, callbacks, notify = false, style = TransitionStyle.SNAPPY)
                }
            }
            if (delta > 1.50f) {
                shakeEnergy += 2
            } else if (delta > 0f && delta <= 0.70f && shakeEnergy > 0) {
                shakeEnergy -= 1
            }
            if (shakeEnergy > 15) {
                shakeEnergy = 0
                callbacks.onHaptic(45)
                setExpression(Expression.DIZZY, poses, settings, callbacks, holdSec = 4.2f, notify = true, style = TransitionStyle.SNAPPY)
            }
        }
        lastAx = axG
        lastAy = ayG
        lastAz = azG
        hasLastAccel = true

        if (settings.disableTiltWink) {
            winkSide = 0
        } else if (abs(ayG) >= 0.40f && expr == Expression.IDLE) {
            winkSide = if (ayG < 0f) -1 else 1
        } else if (abs(ayG) < 0.25f) {
            winkSide = 0
        }
    }

    fun wakeCornerButton() {
        cornerWakeTimer = 2.6f
    }

    fun tick(
        dt: Float,
        paused: Boolean,
        poses: KerfusPoseBundle?,
        settings: UserSettings,
        callbacks: Callbacks,
    ) {
        if (cornerWakeTimer > 0f) {
            cornerWakeTimer -= dt
            cornerBtnAlpha += (0.85f - cornerBtnAlpha) * min(1f, dt * 14f)
        } else {
            val target = if (settings.hideCornerBtn) 0f else 0.28f
            cornerBtnAlpha += (target - cornerBtnAlpha) * min(1f, dt * 3.6f)
        }

        if (paused) return

        clipTime += dt
        if (prevExpr != null) {
            prevClipTime += dt
            fadeProgress = min(1f, fadeProgress + dt / max(0.01f, transitionDurationSec))
            if (fadeProgress >= 1f) prevExpr = null
        }
        if (expr == Expression.DIZZY || prevExpr == Expression.DIZZY) dizzyTime += dt

        val tx = if (expr == Expression.IDLE) targetGazeX else 0f
        val ty = if (expr == Expression.IDLE) targetGazeY else 0f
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
            if (patMoodTick >= 0.35f && !settings.staticMood) {
                patMoodTick = 0f
                if (settings.mood > 0) callbacks.onMoodChanged(settings.mood - 1)
            }
        } else {
            patEnergy = max(0f, patEnergy - dt * 3.5f)
            patMoodTick = 0f
        }

        val idleClips = poses?.idleClips.orEmpty()
        if (expr == Expression.IDLE) {
            val idleBusy = pointerDown || winkSide != 0 || pokeL > 0f || pokeR > 0f || mouthDragging ||
                abs(mouthPullY) > 1f || abs(cheekPullX) > 1f || patEnergy > 0.05f
            if (idleBusy && idleClipIdx >= 0) {
                idleClipIdx = -1
                idleClipTime = 0f
                idleClipCooldown = 4.5f + random.nextFloat() * 5.0f
            }
            if (idleClipIdx in idleClips.indices) {
                val ic = idleClips[idleClipIdx]
                idleClipTime += dt
                if (idleClipTime >= ic.frames.size / ic.fps.toFloat()) {
                    idleClipIdx = -1
                    idleClipTime = 0f
                    idleClipCooldown = 5.0f + random.nextFloat() * 6.5f
                    blinkTimer = 2.6f + random.nextFloat() * 2.8f
                }
            } else {
                if (!idleBusy && idleClips.isNotEmpty() && settings.mood <= 10 && abs(gazeX) < 0.08f && abs(gazeY) < 0.08f) {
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

        if (expr != Expression.IDLE && expr != Expression.SLEEP && exprTimer > 0f && !settings.lockEmotions) {
            exprTimer -= dt
            if (exprTimer <= 0f) {
                setExpression(Expression.IDLE, poses, settings, callbacks, notify = false, style = TransitionStyle.CALM)
            }
        }

        if (expr == Expression.IDLE && !pointerDown) {
            idleSeconds += dt
            if (!settings.staticMood && idleSeconds > 14f) {
                moodDriftTick += dt
                if (moodDriftTick > 3.5f) {
                    moodDriftTick = 0f
                    if (settings.mood < 14) callbacks.onMoodChanged(settings.mood + 1)
                }
            }
            if (settings.allowSleep && !settings.lockEmotions && idleSeconds > 22f) {
                setExpression(Expression.SLEEP, poses, settings, callbacks, notify = false, style = TransitionStyle.SLEEP)
            }
        }
    }

    companion object {
        val LOCK_HOLD_RANGES: Map<String, IntRange> = mapOf(
            Expression.HAPPY_1.id to 18..22,
            Expression.HAPPY_2.id to 24..38,
            Expression.HAPPY_3.id to 12..46,
            Expression.ANGRY_1.id to 20..48,
            Expression.ANGRY_2.id to 12..82,
        )
    }
}
