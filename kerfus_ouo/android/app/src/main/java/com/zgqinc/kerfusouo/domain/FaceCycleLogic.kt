package com.zgqinc.kerfusouo.domain

import com.zgqinc.kerfusouo.ui.Expression

/**
 * Offline face-cycle rules for the phone home-app:
 * tap walks every bundled expression, a 450 ms hold shows the cute face,
 * and idle time triggers a short wink back to the default face.
 */
object FaceCycleLogic {
    val FACE_ORDER: List<Expression> = listOf(
        Expression.IDLE,
        Expression.HAPPY_1,
        Expression.HAPPY_2,
        Expression.HAPPY_3,
        Expression.ANGRY_1,
        Expression.ANGRY_2,
        Expression.SLEEP,
        Expression.DIZZY,
    )

    val DEFAULT_FACE: Expression = Expression.IDLE
    val CUTE_FACE: Expression = Expression.HAPPY_1
    val WINK_FACE: Expression = Expression.HAPPY_2

    const val LONG_PRESS_MS: Long = 450L
    const val IDLE_AFTER_MS: Long = 8_000L
    const val WINK_DURATION_MS: Long = 400L
    const val IDLE_CHECK_MS: Long = 1_000L
    const val WINK_COOLDOWN_MS: Long = 12_000L

    fun nextTapFace(current: Expression): Expression {
        val index = FACE_ORDER.indexOf(current)
        val nextIndex = if (index < 0) 0 else (index + 1) % FACE_ORDER.size
        return FACE_ORDER[nextIndex]
    }

    fun shouldIdleWink(
        nowMs: Long,
        lastInteractionMs: Long,
        lastWinkMs: Long,
        current: Expression,
    ): Boolean {
        return current != WINK_FACE &&
            nowMs - lastInteractionMs >= IDLE_AFTER_MS &&
            nowMs - lastWinkMs >= WINK_COOLDOWN_MS
    }
}
