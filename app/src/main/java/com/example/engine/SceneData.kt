package com.example.engine

/**
 * Layer categories supported by the CelFrame scene graph.
 * Kept flat & enum-based so C++ / JNI bridges can map ordinals directly.
 */
enum class LayerType {
    RASTER,   // Frame-by-frame drawing (strokes)
    VECTOR,   // Bezier / SVG path shapes
    BONE,     // Rigging / pivot hierarchy transform node
    CAMERA    // Camera framing & pan/zoom node
}

enum class EasingType {
    LINEAR,
    EASE_IN_OUT,
    STEP
}

enum class EditorTool {
    SELECT,
    BRUSH,
    ERASER,
    VECTOR,
    BONE
}

/**
 * Fixed-stride flat memory layout for node transforms inside FloatArray.
 * Matches the exact index order expected by a native C++ / V8 Float32Array
 * via zero-copy v8::ArrayBuffer backing store.
 */
object TransformLayout {
    const val STRIDE = 8
    const val TX = 0
    const val TY = 1
    const val ROTATION_DEG = 2
    const val SCALE_X = 3
    const val SCALE_Y = 4
    const val OPACITY = 5
    const val PIVOT_X = 6
    const val PIVOT_Y = 7
}

data class Transform2D(
    val tx: Float = 0f,
    val ty: Float = 0f,
    val rotationDeg: Float = 0f,
    val scaleX: Float = 1f,
    val scaleY: Float = 1f,
    val opacity: Float = 1f,
    val pivotX: Float = 0f,
    val pivotY: Float = 0f
) {
    fun writeTo(buffer: FloatArray, nodeIndex: Int) {
        val base = nodeIndex * TransformLayout.STRIDE
        if (base + TransformLayout.STRIDE > buffer.size) return
        buffer[base + TransformLayout.TX] = tx
        buffer[base + TransformLayout.TY] = ty
        buffer[base + TransformLayout.ROTATION_DEG] = rotationDeg
        buffer[base + TransformLayout.SCALE_X] = scaleX
        buffer[base + TransformLayout.SCALE_Y] = scaleY
        buffer[base + TransformLayout.OPACITY] = opacity
        buffer[base + TransformLayout.PIVOT_X] = pivotX
        buffer[base + TransformLayout.PIVOT_Y] = pivotY
    }

    companion object {
        fun readFrom(buffer: FloatArray, nodeIndex: Int): Transform2D {
            val base = nodeIndex * TransformLayout.STRIDE
            if (base + TransformLayout.STRIDE > buffer.size) return Transform2D()
            return Transform2D(
                tx = buffer[base + TransformLayout.TX],
                ty = buffer[base + TransformLayout.TY],
                rotationDeg = buffer[base + TransformLayout.ROTATION_DEG],
                scaleX = buffer[base + TransformLayout.SCALE_X],
                scaleY = buffer[base + TransformLayout.SCALE_Y],
                opacity = buffer[base + TransformLayout.OPACITY],
                pivotX = buffer[base + TransformLayout.PIVOT_X],
                pivotY = buffer[base + TransformLayout.PIVOT_Y]
            )
        }
    }
}

data class Keyframe(
    val frameIndex: Int,
    val transform: Transform2D,
    val easing: EasingType = EasingType.LINEAR
)

/**
 * Vector shape stored as standard SVG path data (M, L, H, V, C, S, Q, Z).
 * Parsed natively without WebView by [SvgPathParser].
 */
data class VectorShapeData(
    val id: String,
    val pathData: String,
    val fillColorArgb: Long,
    val strokeColorArgb: Long,
    val strokeWidth: Float
)

/**
 * Hand-drawn raster stroke with flat interleaved triples: [x0, y0, p0, x1, y1, p1, ...].
 * Ready for direct float buffer transfer to C++ / Skia native engine.
 */
data class RasterStrokeData(
    val id: String,
    val points: FloatArray,
    val colorArgb: Long,
    val baseWidth: Float,
    val isEraser: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RasterStrokeData) return false
        return id == other.id &&
            colorArgb == other.colorArgb &&
            baseWidth == other.baseWidth &&
            isEraser == other.isEraser &&
            points.contentEquals(other.points)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + points.contentHashCode()
        result = 31 * result + colorArgb.hashCode()
        result = 31 * result + baseWidth.hashCode()
        result = 31 * result + isEraser.hashCode()
        return result
    }
}

/**
 * Represents one exposure cel on the timeline.
 * Supports traditional animation holds (durationFrames = 2 means "animate on twos").
 */
data class CelFrame(
    val id: String,
    val startFrame: Int,
    val durationFrames: Int = 1,
    val strokes: List<RasterStrokeData> = emptyList(),
    val shapes: List<VectorShapeData> = emptyList()
) {
    val endFrameExclusive: Int get() = startFrame + durationFrames.coerceAtLeast(1)

    fun containsFrame(frame: Int): Boolean =
        frame >= startFrame && frame < endFrameExclusive
}

data class LayerData(
    val id: String,
    val name: String,
    val type: LayerType,
    val parentId: String? = null,
    val isVisible: Boolean = true,
    val isLocked: Boolean = false,
    val expressionScript: String = "",
    val keyframes: List<Keyframe> = emptyList(),
    val cels: List<CelFrame> = emptyList(),
    val colorTagArgb: Long = 0xFFFFB347L
) {
    fun celAtFrame(frameIndex: Int): CelFrame? =
        cels.firstOrNull { it.containsFrame(frameIndex) }

    fun hasKeyframeAt(frameIndex: Int): Boolean =
        keyframes.any { it.frameIndex == frameIndex }
}

data class SceneData(
    val id: String,
    val title: String,
    val width: Int = 1920,
    val height: Int = 1080,
    val fps: Int = 24,
    val totalFrames: Int = 96,
    val backgroundColorArgb: Long = 0xFF161C29L,
    val onionSkinEnabled: Boolean = true,
    val onionSkinPrevFrames: Int = 2,
    val onionSkinNextFrames: Int = 1,
    val layers: List<LayerData> = emptyList()
) {
    /**
     * Allocates the flat node transform buffer consumed by [ScriptEngine]
     * and [AnimationRenderer]. Stride is [TransformLayout.STRIDE] (8 floats).
     */
    fun allocateTransformBuffer(): FloatArray {
        return FloatArray(layers.size * TransformLayout.STRIDE).also { buf ->
            layers.forEachIndexed { idx, layer ->
                val initial = layer.keyframes.minByOrNull { it.frameIndex }?.transform ?: Transform2D()
                initial.writeTo(buf, idx)
            }
        }
    }

    fun layerIndexById(layerId: String?): Int =
        if (layerId == null) -1 else layers.indexOfFirst { it.id == layerId }
}
