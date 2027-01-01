package com.example.engine

import kotlin.math.cos
import kotlin.math.sin

/**
 * Provides a ready-to-animate starter 2D film shot ("Lantern Swing") demonstrating:
 *  - Hybrid layering (CAMERA, BONE root, VECTOR rigged body & lantern, RASTER cel-on-twos flame).
 *  - Parent-child rigging hierarchy.
 *  - Live JS expression driving pendulum swing & gentle bobbing.
 *  - Traditional animation holds (durationFrames = 2 -> animate on twos) so Onion Skinning shines immediately.
 */
object DemoSceneFactory {

    fun createStarterScene(): SceneData {
        val cameraLayer = LayerData(
            id = "cam_main",
            name = "Camera A",
            type = LayerType.CAMERA,
            colorTagArgb = 0xFF38BDF8L,
            keyframes = listOf(
                Keyframe(0, Transform2D(tx = 0f, ty = 0f, scaleX = 1f, scaleY = 1f), EasingType.EASE_IN_OUT),
                Keyframe(48, Transform2D(tx = 20f, ty = -10f, scaleX = 1.05f, scaleY = 1.05f), EasingType.EASE_IN_OUT),
                Keyframe(95, Transform2D(tx = 0f, ty = 0f, scaleX = 1f, scaleY = 1f), EasingType.EASE_IN_OUT)
            )
        )

        val backdropLayer = LayerData(
            id = "vec_bg",
            name = "Backdrop Moon",
            type = LayerType.VECTOR,
            colorTagArgb = 0xFF64748BL,
            keyframes = listOf(
                Keyframe(0, Transform2D(pivotX = 960f, pivotY = 540f))
            ),
            cels = listOf(
                CelFrame(
                    id = "cel_bg_0",
                    startFrame = 0,
                    durationFrames = 96,
                    shapes = listOf(
                        // Crescent / warm studio moon halo
                        VectorShapeData(
                            id = "moon_halo",
                            pathData = circlePath(1360f, 300f, 210f),
                            fillColorArgb = 0x1CFFCB74L,
                            strokeColorArgb = 0x00000000L,
                            strokeWidth = 0f
                        ),
                        VectorShapeData(
                            id = "moon_disc",
                            pathData = circlePath(1360f, 300f, 128f),
                            fillColorArgb = 0xFFFFE5B4L,
                            strokeColorArgb = 0x00000000L,
                            strokeWidth = 0f
                        ),
                        // Layered distant ridge silhouettes
                        VectorShapeData(
                            id = "hill_far",
                            pathData = "M 0 840 Q 420 670 960 790 T 1920 730 L 1920 1080 L 0 1080 Z",
                            fillColorArgb = 0xFF1F293AL,
                            strokeColorArgb = 0x00000000L,
                            strokeWidth = 0f
                        ),
                        VectorShapeData(
                            id = "hill_near",
                            pathData = "M 0 920 Q 520 820 1100 900 T 1920 840 L 1920 1080 L 0 1080 Z",
                            fillColorArgb = 0xFF121824L,
                            strokeColorArgb = 0xFF2D3A4FL,
                            strokeWidth = 3f
                        )
                    )
                )
            )
        )

        val rootBone = LayerData(
            id = "bone_rig",
            name = "Lantern Pivot",
            type = LayerType.BONE,
            colorTagArgb = 0xFFA78BFA.toLong(),
            expressionScript = "rotationDeg = Math.sin(time * 2.8) * 14;\nty = Math.cos(time * 2.8) * 8;",
            keyframes = listOf(
                Keyframe(0, Transform2D(tx = 0f, ty = 0f, pivotX = 960f, pivotY = 230f), EasingType.EASE_IN_OUT)
            )
        )

        val lanternLayer = LayerData(
            id = "vec_lantern",
            name = "Paper Lantern",
            type = LayerType.VECTOR,
            parentId = "bone_rig",
            colorTagArgb = 0xFFFFB347L,
            keyframes = listOf(
                Keyframe(0, Transform2D(pivotX = 960f, pivotY = 560f), EasingType.EASE_IN_OUT)
            ),
            cels = listOf(
                CelFrame(
                    id = "cel_lantern_0",
                    startFrame = 0,
                    durationFrames = 96,
                    shapes = listOf(
                        // Hanging cord
                        VectorShapeData(
                            id = "cord",
                            pathData = "M 956 230 L 964 230 L 964 410 L 956 410 Z",
                            fillColorArgb = 0xFFCBD5E1L,
                            strokeColorArgb = 0x00000000L,
                            strokeWidth = 0f
                        ),
                        // Top wooden cap
                        VectorShapeData(
                            id = "cap_top",
                            pathData = "M 865 405 L 1055 405 L 1040 440 L 880 440 Z",
                            fillColorArgb = 0xFF2B221EL,
                            strokeColorArgb = 0xFFFFB347L,
                            strokeWidth = 5f
                        ),
                        // Outer glow halo
                        VectorShapeData(
                            id = "glow",
                            pathData = circlePath(960f, 595f, 250f),
                            fillColorArgb = 0x26FFB347L,
                            strokeColorArgb = 0x00000000L,
                            strokeWidth = 0f
                        ),
                        // Main paper lantern body
                        VectorShapeData(
                            id = "body",
                            pathData = "M 840 440 C 755 510 755 680 845 750 L 1075 750 C 1165 680 1165 510 1080 440 Z",
                            fillColorArgb = 0xFFFFB347L,
                            strokeColorArgb = 0xFFFF6B4AL,
                            strokeWidth = 8f
                        ),
                        // Inner warm core
                        VectorShapeData(
                            id = "core",
                            pathData = "M 895 480 C 855 540 855 650 900 715 L 1020 715 C 1065 650 1065 540 1025 480 Z",
                            fillColorArgb = 0xFFFFF3C4L,
                            strokeColorArgb = 0x00000000L,
                            strokeWidth = 0f
                        ),
                        // Bottom wooden rim
                        VectorShapeData(
                            id = "cap_bottom",
                            pathData = "M 870 750 L 1050 750 L 1030 785 L 890 785 Z",
                            fillColorArgb = 0xFF2B221EL,
                            strokeColorArgb = 0xFFFF6B4AL,
                            strokeWidth = 5f
                        )
                    )
                )
            )
        )

        // Frame-by-frame RASTER layer (animated on twos: durationFrames = 2!)
        val sparkCels = (0 until 12).map { i ->
            val phase = i * 0.55
            val swayX = (sin(phase) * 38f).toFloat()
            val tailTipX = (sin(phase + 0.9) * 65f).toFloat()
            val sparkPoints = buildTasselStroke(960f, 785f, 960f + swayX, 865f, 960f + tailTipX, 955f)
            val emberPoints = buildArcEmber(960f + (cos(phase * 1.4) * 185f).toFloat(), 540f - i * 16f)
            CelFrame(
                id = "cel_spark_$i",
                startFrame = i * 2,
                durationFrames = 2,
                strokes = listOf(
                    RasterStrokeData(
                        id = "tassel_$i",
                        points = sparkPoints,
                        colorArgb = 0xFFFF6B4AL,
                        baseWidth = 22f
                    ),
                    RasterStrokeData(
                        id = "ember_$i",
                        points = emberPoints,
                        colorArgb = 0xFF2DD4BFL,
                        baseWidth = 10f
                    )
                )
            )
        }

        val rasterLayer = LayerData(
            id = "ras_tassel",
            name = "Ink Tassel (2s)",
            type = LayerType.RASTER,
            parentId = "bone_rig",
            colorTagArgb = 0xFF2DD4BFL,
            expressionScript = "opacity = 0.85 + Math.sin(time * 5) * 0.15;",
            keyframes = listOf(
                Keyframe(0, Transform2D(pivotX = 960f, pivotY = 785f))
            ),
            cels = sparkCels
        )

        val scratchLayer = LayerData(
            id = "ras_sketch",
            name = "Draw Layer",
            type = LayerType.RASTER,
            colorTagArgb = 0xFFFB7185L,
            keyframes = listOf(
                Keyframe(0, Transform2D(pivotX = 960f, pivotY = 540f))
            ),
            cels = listOf(
                CelFrame(id = "cel_sketch_0", startFrame = 0, durationFrames = 4)
            )
        )

        return SceneData(
            id = "scene_lantern_01",
            title = "Shot 01 · Lantern Swing",
            width = 1920,
            height = 1080,
            fps = 24,
            totalFrames = 96,
            backgroundColorArgb = 0xFF151C2AL,
            onionSkinEnabled = true,
            onionSkinPrevFrames = 2,
            onionSkinNextFrames = 1,
            layers = listOf(
                cameraLayer,
                backdropLayer,
                rootBone,
                lanternLayer,
                rasterLayer,
                scratchLayer
            )
        )
    }

    private fun circlePath(cx: Float, cy: Float, r: Float): String {
        val k = r * 0.5522848f
        return "M ${cx - r} $cy " +
            "C ${cx - r} ${cy - k} ${cx - k} ${cy - r} $cx ${cy - r} " +
            "C ${cx + k} ${cy - r} ${cx + r} ${cy - k} ${cx + r} $cy " +
            "C ${cx + r} ${cy + k} ${cx + k} ${cy + r} $cx ${cy + r} " +
            "C ${cx - k} ${cy + r} ${cx - r} ${cy + k} ${cx - r} $cy Z"
    }

    private fun buildTasselStroke(
        x0: Float, y0: Float,
        x1: Float, y1: Float,
        x2: Float, y2: Float
    ): FloatArray {
        val steps = 10
        val out = FloatArray((steps + 1) * 3)
        for (i in 0..steps) {
            val t = i / steps.toFloat()
            val inv = 1f - t
            val x = inv * inv * x0 + 2f * inv * t * x1 + t * t * x2
            val y = inv * inv * y0 + 2f * inv * t * y1 + t * t * y2
            val p = (1.15f - t * 0.85f).coerceIn(0.25f, 1.2f)
            out[i * 3] = x
            out[i * 3 + 1] = y
            out[i * 3 + 2] = p
        }
        return out
    }

    private fun buildArcEmber(cx: Float, cy: Float): FloatArray {
        return floatArrayOf(
            cx - 18f, cy + 10f, 0.45f,
            cx, cy - 6f, 0.95f,
            cx + 16f, cy - 18f, 0.35f
        )
    }

    /** Preset geometric vector shapes inserted by the Vector tool. */
    fun presetVectorPath(kind: Int, cx: Float, cy: Float, radius: Float = 85f): String = when (kind % 3) {
        0 -> {
            // 4-point film star sparkle
            "M $cx ${cy - radius} " +
                "Q $cx $cy ${cx + radius} $cy " +
                "Q $cx $cy $cx ${cy + radius} " +
                "Q $cx $cy ${cx - radius} $cy " +
                "Q $cx $cy $cx ${cy - radius} Z"
        }
        1 -> circlePath(cx, cy, radius * 0.72f)
        else -> {
            // Keyframe diamond
            "M $cx ${cy - radius} L ${cx + radius * 0.78f} $cy L $cx ${cy + radius} L ${cx - radius * 0.78f} $cy Z"
        }
    }
}
