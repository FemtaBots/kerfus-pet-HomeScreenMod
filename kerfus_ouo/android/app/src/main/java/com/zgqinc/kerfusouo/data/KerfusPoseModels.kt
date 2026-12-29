package com.zgqinc.kerfusouo.data

import android.graphics.Path

data class ShapeLayer(
    val isCircle: Boolean,
    val path: Path?,
    val cx: Float,
    val cy: Float,
    val r: Float,
    val fillColor: Int,
    val isPrimaryWhite: Boolean,
    val alpha: Float,
)

data class ClipData(
    val fps: Int,
    val frames: List<List<ShapeLayer>>,
    val timeline: IntArray,
) {
    val durationSec: Float = timeline.size / fps.toFloat()
}

data class IdleFrame(
    val brows: Array<FloatArray>, // 2 x 6 quadratic coords
    val rects: Array<FloatArray>, // 4 x 5 (x, y, w, h, rx)
)

data class IdleClipData(
    val fps: Int,
    val frames: List<IdleFrame>,
)

data class KerfusPoseBundle(
    val clips: Map<String, ClipData>,
    val idleClips: List<IdleClipData>,
    val dizzySpiralPath: Path,
)
