package com.example.engine

import kotlin.math.min

/**
 * Pure Kotlin keyframe interpolator writing directly into the flat [TransformLayout] FloatArray.
 * Runs BEFORE [ScriptEngine.evaluateFrame] so JS expressions can read/override interpolated
 * base values (`tx`, `ty`, `rotationDeg`, `scaleX`, `scaleY`, `opacity`, `pivotX`, `pivotY`).
 */
object KeyframeInterpolator {

    fun evaluateSceneInto(scene: SceneData, frameIndex: Int, outBuffer: FloatArray) {
        val required = scene.layers.size * TransformLayout.STRIDE
        if (outBuffer.size < required) return

        scene.layers.forEachIndexed { idx, layer ->
            val transform = evaluateLayer(layer, frameIndex)
            transform.writeTo(outBuffer, idx)
        }
    }

    fun evaluateLayer(layer: LayerData, frameIndex: Int): Transform2D {
        val keys = layer.keyframes
        if (keys.isEmpty()) return Transform2D()

        val sorted = keys.sortedBy { it.frameIndex }
        if (frameIndex <= sorted.first().frameIndex) return sorted.first().transform
        if (frameIndex >= sorted.last().frameIndex) return sorted.last().transform

        for (i in 0 until sorted.lastIndex) {
            val a = sorted[i]
            val b = sorted[i + 1]
            if (frameIndex == a.frameIndex) return a.transform
            if (frameIndex == b.frameIndex) return b.transform
            if (frameIndex in a.frameIndex..b.frameIndex) {
                val span = (b.frameIndex - a.frameIndex).toFloat().coerceAtLeast(1f)
                val rawT = ((frameIndex - a.frameIndex) / span).coerceIn(0f, 1f)
                val t = applyEasing(rawT, a.easing)
                return lerp(a.transform, b.transform, t)
            }
        }
        return sorted.last().transform
    }

    private fun applyEasing(t: Float, easing: EasingType): Float = when (easing) {
        EasingType.LINEAR -> t
        EasingType.STEP -> if (t < 1f) 0f else 1f
        EasingType.EASE_IN_OUT -> {
            // Smooth cubic Hermite ease-in-out
            t * t * (3f - 2f * t)
        }
    }

    private fun lerp(a: Transform2D, b: Transform2D, t: Float): Transform2D = Transform2D(
        tx = a.tx + (b.tx - a.tx) * t,
        ty = a.ty + (b.ty - a.ty) * t,
        rotationDeg = a.rotationDeg + (b.rotationDeg - a.rotationDeg) * t,
        scaleX = a.scaleX + (b.scaleX - a.scaleX) * t,
        scaleY = a.scaleY + (b.scaleY - a.scaleY) * t,
        opacity = (a.opacity + (b.opacity - a.opacity) * t).coerceIn(0f, 1f),
        pivotX = a.pivotX + (b.pivotX - a.pivotX) * t,
        pivotY = a.pivotY + (b.pivotY - a.pivotY) * t
    )

    /** Helper to compute world transform matrix values walking parent-child chain safely. */
    fun hasCycle(layers: List<LayerData>, layerId: String, candidateParentId: String?): Boolean {
        if (candidateParentId == null) return false
        if (candidateParentId == layerId) return true
        val map = layers.associateBy { it.id }
        var cur = candidateParentId
        var steps = 0
        val limit = min(layers.size + 1, 64)
        while (cur != null && steps < limit) {
            if (cur == layerId) return true
            cur = map[cur]?.parentId
            steps++
        }
        return false
    }
}
