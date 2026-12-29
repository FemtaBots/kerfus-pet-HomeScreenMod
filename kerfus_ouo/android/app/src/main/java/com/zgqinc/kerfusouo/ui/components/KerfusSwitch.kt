package com.zgqinc.kerfusouo.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val TrackWidth = 52.dp
private val TrackHeight = 32.dp
private val ThumbOffSize = 16.dp
private val ThumbOnSize = 24.dp
private val ThumbPressedSize = 28.dp
private val ThumbStartCenter = 16.dp
private val ThumbEndCenter = 36.dp
private val ThumbTravel = ThumbEndCenter - ThumbStartCenter

/**
 * Interactive Material 3 styled switch supporting both instant tap and 1:1 horizontal drag.
 * Uses a single [Animatable] so releasing a drag continues seamlessly from the finger position.
 */
@Composable
fun KerfusSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val travelPx = with(density) { ThumbTravel.toPx() }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val currentChecked by rememberUpdatedState(checked)
    val currentOnChange by rememberUpdatedState(onCheckedChange)
    val currentEnabled by rememberUpdatedState(enabled)

    val progress = remember { Animatable(if (checked) 1f else 0f) }
    var isDragging by remember { mutableStateOf(false) }
    // Track accumulated drag synchronously so high-frequency touch deltas never drop.
    var dragPos by remember { mutableFloatStateOf(if (checked) 1f else 0f) }
    var lastMidState by remember { mutableStateOf(checked) }

    val snapSpring = remember {
        spring<Float>(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 750f,
        )
    }

    LaunchedEffect(checked, isDragging) {
        if (!isDragging) {
            progress.animateTo(if (checked) 1f else 0f, snapSpring)
        }
    }

    val dragState = rememberDraggableState { delta ->
        if (!currentEnabled) return@rememberDraggableState
        val next = (dragPos + delta / travelPx).coerceIn(0f, 1f)
        dragPos = next
        scope.launch { progress.snapTo(next) }
        val mid = next >= 0.5f
        if (mid != lastMidState) {
            lastMidState = mid
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    val t = progress.value.coerceIn(0f, 1f)
    val colorScheme = MaterialTheme.colorScheme
    val trackColor = lerp(colorScheme.surfaceContainerHighest, colorScheme.primary, t)
    val borderColor = lerp(colorScheme.outline, colorScheme.primary, t)
    val thumbColor = lerp(colorScheme.outline, colorScheme.onPrimary, t)
    val borderWidth = lerp(2.dp, 0.dp, t)

    val targetThumbSize = when {
        isDragging || isPressed -> ThumbPressedSize
        else -> lerp(ThumbOffSize, ThumbOnSize, t)
    }
    val thumbSize by animateDpAsState(
        targetValue = targetThumbSize,
        animationSpec = tween(durationMillis = 90, easing = FastOutSlowInEasing),
        label = "switchThumbSize",
    )

    val centerX = lerp(ThumbStartCenter, ThumbEndCenter, t)
    val thumbLeftPx = with(density) { (centerX - thumbSize / 2f).toPx() }.roundToInt()

    Box(
        modifier = modifier
            .size(width = TrackWidth, height = TrackHeight)
            .alpha(if (enabled) 1f else 0.38f)
            .clip(CircleShape)
            .background(trackColor)
            .then(
                if (borderWidth > 0.dp) {
                    Modifier.border(width = borderWidth, color = borderColor, shape = CircleShape)
                } else {
                    Modifier
                }
            )
            .semantics {
                role = Role.Switch
                toggleableState = ToggleableState(checked)
            }
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                enabled = enabled,
                interactionSource = interactionSource,
                onDragStarted = {
                    isDragging = true
                    dragPos = progress.value
                    lastMidState = dragPos >= 0.5f
                },
                onDragStopped = { velocity ->
                    val target = when {
                        velocity > 350f -> true
                        velocity < -350f -> false
                        else -> dragPos >= 0.5f
                    }
                    isDragging = false
                    if (target != currentChecked) {
                        currentOnChange(target)
                    } else {
                        scope.launch { progress.animateTo(if (target) 1f else 0f, snapSpring) }
                    }
                },
            )
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = { currentOnChange(!currentChecked) },
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .offset { IntOffset(x = thumbLeftPx, y = 0) }
                .size(thumbSize)
                .clip(CircleShape)
                .background(thumbColor),
        )
    }
}
