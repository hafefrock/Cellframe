package com.example.engine

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.os.Build

/**
 * Renderer boundary matching [ScriptEngine]'s decoupling philosophy.
 * Renders a [SceneData] + flat [transformBuffer] onto a native Android Skia [Canvas].
 * Reused identically by both the interactive Viewport and the offscreen MP4 exporter.
 */
interface AnimationRenderer {
    fun renderScene(
        canvas: Canvas,
        scene: SceneData,
        frameIndex: Int,
        transformBuffer: FloatArray,
        selectedLayerId: String? = null,
        showGuides: Boolean = true,
        showOnionSkin: Boolean = scene.onionSkinEnabled
    )
}

class SkiaCanvasRenderer : AnimationRenderer {

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val eraserPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }
    private val guidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val guideFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val pathCache = mutableMapOf<String, Path>()
    private val reusablePath = Path()
    private val reusableMatrix = Matrix()
    private val stageBounds = RectF()

    override fun renderScene(
        canvas: Canvas,
        scene: SceneData,
        frameIndex: Int,
        transformBuffer: FloatArray,
        selectedLayerId: String?,
        showGuides: Boolean,
        showOnionSkin: Boolean
    ) {
        val w = scene.width.toFloat()
        val h = scene.height.toFloat()
        stageBounds.set(0f, 0f, w, h)

        // Stage background fill
        fillPaint.color = scene.backgroundColorArgb.toInt()
        fillPaint.alpha = 255
        fillPaint.colorFilter = null
        canvas.drawRect(stageBounds, fillPaint)

        // Build fast lookup for layer indices & world transforms
        val indexById = HashMap<String, Int>(scene.layers.size)
        val layerById = HashMap<String, LayerData>(scene.layers.size)
        scene.layers.forEachIndexed { idx, layer ->
            indexById[layer.id] = idx
            layerById[layer.id] = layer
        }

        // Apply CAMERA layer inverse transform if present
        val cameraLayer = scene.layers.firstOrNull { it.type == LayerType.CAMERA && it.isVisible }
        val cameraSave = canvas.save()
        if (cameraLayer != null) {
            val camIdx = indexById[cameraLayer.id] ?: -1
            if (camIdx >= 0 && (camIdx + 1) * TransformLayout.STRIDE <= transformBuffer.size) {
                val camT = Transform2D.readFrom(transformBuffer, camIdx)
                canvas.translate(w / 2f, h / 2f)
                canvas.scale(1f / camT.scaleX.coerceAtLeast(0.1f), 1f / camT.scaleY.coerceAtLeast(0.1f))
                canvas.rotate(-camT.rotationDeg)
                canvas.translate(-w / 2f - camT.tx, -h / 2f - camT.ty)
            }
        }

        // Subtle film stage horizon / studio grid (only when guides visible)
        if (showGuides) {
            drawSubtleGrid(canvas, w, h)
        }

        // Onion Skinning pass: render previous frames (teal) and next frames (coral) behind current
        if (showOnionSkin) {
            val prevCount = scene.onionSkinPrevFrames.coerceIn(0, 4)
            for (offset in prevCount downTo 1) {
                val ghostFrame = frameIndex - offset
                if (ghostFrame >= 0) {
                    val ghostAlpha = (0.34f / offset).coerceIn(0.08f, 0.34f)
                    val ghostBuf = evaluateGhostBuffer(scene, ghostFrame)
                    drawLayerStack(
                        canvas = canvas,
                        scene = scene,
                        frameIndex = ghostFrame,
                        transformBuffer = ghostBuf,
                        indexById = indexById,
                        layerById = layerById,
                        alphaMultiplier = ghostAlpha,
                        tintColor = Color.rgb(45, 212, 191), // Studio Teal
                        includeNonSelected = true,
                        selectedLayerId = selectedLayerId
                    )
                }
            }
            val nextCount = scene.onionSkinNextFrames.coerceIn(0, 4)
            for (offset in nextCount downTo 1) {
                val ghostFrame = frameIndex + offset
                if (ghostFrame < scene.totalFrames) {
                    val ghostAlpha = (0.28f / offset).coerceIn(0.08f, 0.28f)
                    val ghostBuf = evaluateGhostBuffer(scene, ghostFrame)
                    drawLayerStack(
                        canvas = canvas,
                        scene = scene,
                        frameIndex = ghostFrame,
                        transformBuffer = ghostBuf,
                        indexById = indexById,
                        layerById = layerById,
                        alphaMultiplier = ghostAlpha,
                        tintColor = Color.rgb(251, 113, 133), // Studio Coral-Rose
                        includeNonSelected = true,
                        selectedLayerId = selectedLayerId
                    )
                }
            }
        }

        // Active frame pass
        drawLayerStack(
            canvas = canvas,
            scene = scene,
            frameIndex = frameIndex,
            transformBuffer = transformBuffer,
            indexById = indexById,
            layerById = layerById,
            alphaMultiplier = 1f,
            tintColor = null,
            includeNonSelected = true,
            selectedLayerId = selectedLayerId
        )

        // Bone / Pivot / Hierarchy rig overlay guides
        if (showGuides) {
            drawRigGuides(canvas, scene, transformBuffer, indexById, layerById, selectedLayerId)
        }

        canvas.restoreToCount(cameraSave)

        // Action-safe / title-safe subtle cinema frame border
        if (showGuides) {
            guidePaint.color = Color.argb(46, 241, 245, 249)
            guidePaint.strokeWidth = 2f
            val insetX = w * 0.05f
            val insetY = h * 0.05f
            canvas.drawRect(insetX, insetY, w - insetX, h - insetY, guidePaint)
        }
    }

    private fun evaluateGhostBuffer(scene: SceneData, ghostFrame: Int): FloatArray {
        val buf = scene.allocateTransformBuffer()
        KeyframeInterpolator.evaluateSceneInto(scene, ghostFrame, buf)
        return buf
    }

    private fun drawLayerStack(
        canvas: Canvas,
        scene: SceneData,
        frameIndex: Int,
        transformBuffer: FloatArray,
        indexById: Map<String, Int>,
        layerById: Map<String, LayerData>,
        alphaMultiplier: Float,
        tintColor: Int?,
        includeNonSelected: Boolean,
        selectedLayerId: String?
    ) {
        for (layer in scene.layers) {
            if (!layer.isVisible || layer.type == LayerType.CAMERA || layer.type == LayerType.BONE) {
                continue
            }
            if (!includeNonSelected && layer.id != selectedLayerId) continue

            val cel = layer.celAtFrame(frameIndex) ?: continue
            if (cel.strokes.isEmpty() && cel.shapes.isEmpty()) continue

            val worldMatrix = buildWorldMatrix(layer, transformBuffer, indexById, layerById)
            val opacity = computeWorldOpacity(layer, transformBuffer, indexById, layerById) * alphaMultiplier
            if (opacity <= 0.01f) continue

            val layerSave = canvas.save()
            canvas.concat(worldMatrix)

            // Use offscreen layer only when needed (eraser strokes or opacity < 1)
            val needsSaveLayer = opacity < 0.99f || tintColor != null || cel.strokes.any { it.isEraser }
            val alphaInt = (opacity * 255f).toInt().coerceIn(0, 255)
            val offscreenSave = if (needsSaveLayer) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    canvas.saveLayerAlpha(stageBounds, alphaInt)
                } else {
                    @Suppress("DEPRECATION")
                    canvas.saveLayerAlpha(stageBounds, alphaInt, Canvas.ALL_SAVE_FLAG)
                }
            } else -1

            val filter = if (tintColor != null) {
                PorterDuffColorFilter(tintColor, PorterDuff.Mode.SRC_IN)
            } else null

            // Render vector shapes first
            for (shape in cel.shapes) {
                val path = pathCache.getOrPut(shape.id + ":" + shape.pathData.hashCode()) {
                    SvgPathParser.parse(shape.pathData)
                }
                if ((shape.fillColorArgb ushr 24) > 0L) {
                    fillPaint.color = shape.fillColorArgb.toInt()
                    fillPaint.colorFilter = filter
                    canvas.drawPath(path, fillPaint)
                }
                if (shape.strokeWidth > 0f && (shape.strokeColorArgb ushr 24) > 0L) {
                    strokePaint.color = shape.strokeColorArgb.toInt()
                    strokePaint.strokeWidth = shape.strokeWidth
                    strokePaint.colorFilter = filter
                    canvas.drawPath(path, strokePaint)
                }
            }

            // Render raster freehand strokes with variable pressure modulation
            for (stroke in cel.strokes) {
                drawPressureStroke(canvas, stroke, filter)
            }

            if (offscreenSave != -1) {
                canvas.restoreToCount(offscreenSave)
            }
            canvas.restoreToCount(layerSave)
        }
    }

    private fun drawPressureStroke(
        canvas: Canvas,
        stroke: RasterStrokeData,
        tintFilter: PorterDuffColorFilter?
    ) {
        val pts = stroke.points
        if (pts.size < 3) return

        val paint = if (stroke.isEraser) {
            eraserPaint
        } else {
            strokePaint.also {
                it.color = stroke.colorArgb.toInt()
                it.colorFilter = tintFilter
            }
        }

        if (pts.size == 3) {
            val r = (stroke.baseWidth * pts[2].coerceIn(0.2f, 2f)) / 2f
            val dotPaint = if (stroke.isEraser) eraserPaint else fillPaint.also {
                it.color = stroke.colorArgb.toInt()
                it.colorFilter = tintFilter
            }
            canvas.drawCircle(pts[0], pts[1], r.coerceAtLeast(1.5f), dotPaint)
            return
        }

        // Draw segmented smooth lines with pressure width for expressive ink strokes
        var i = 0
        while (i + 5 < pts.size) {
            val x0 = pts[i]
            val y0 = pts[i + 1]
            val p0 = pts[i + 2]
            val x1 = pts[i + 3]
            val y1 = pts[i + 4]
            val p1 = pts[i + 5]
            val avgPressure = ((p0 + p1) * 0.5f).coerceIn(0.18f, 2.2f)
            paint.strokeWidth = (stroke.baseWidth * avgPressure).coerceAtLeast(1.5f)
            canvas.drawLine(x0, y0, x1, y1, paint)
            i += 3
        }
    }

    private fun drawRigGuides(
        canvas: Canvas,
        scene: SceneData,
        transformBuffer: FloatArray,
        indexById: Map<String, Int>,
        layerById: Map<String, LayerData>,
        selectedLayerId: String?
    ) {
        for (layer in scene.layers) {
            if (!layer.isVisible) continue
            val isSelected = layer.id == selectedLayerId
            if (layer.type != LayerType.BONE && !isSelected) continue

            val idx = indexById[layer.id] ?: continue
            val localT = Transform2D.readFrom(transformBuffer, idx)
            val worldMatrix = buildWorldMatrix(layer, transformBuffer, indexById, layerById)

            val pivot = floatArrayOf(localT.pivotX, localT.pivotY)
            worldMatrix.mapPoints(pivot)

            // Draw parent-child hierarchy bone link
            val parentId = layer.parentId
            if (parentId != null && layerById.containsKey(parentId)) {
                val pLayer = layerById.getValue(parentId)
                val pIdx = indexById[parentId] ?: -1
                if (pIdx >= 0) {
                    val pLocal = Transform2D.readFrom(transformBuffer, pIdx)
                    val pWorld = buildWorldMatrix(pLayer, transformBuffer, indexById, layerById)
                    val pPivot = floatArrayOf(pLocal.pivotX, pLocal.pivotY)
                    pWorld.mapPoints(pPivot)

                    guidePaint.color = if (isSelected) Color.argb(230, 255, 179, 71) else Color.argb(150, 167, 139, 250)
                    guidePaint.strokeWidth = if (isSelected) 5f else 3f
                    canvas.drawLine(pPivot[0], pPivot[1], pivot[0], pivot[1], guidePaint)
                }
            }

            // Draw pivot diamond / crosshair handle
            val r = if (isSelected) 22f else 14f
            reusablePath.reset()
            reusablePath.moveTo(pivot[0], pivot[1] - r)
            reusablePath.lineTo(pivot[0] + r, pivot[1])
            reusablePath.lineTo(pivot[0], pivot[1] + r)
            reusablePath.lineTo(pivot[0] - r, pivot[1])
            reusablePath.close()

            guideFillPaint.color = if (isSelected) Color.argb(220, 255, 179, 71) else Color.argb(170, 167, 139, 250)
            canvas.drawPath(reusablePath, guideFillPaint)
            guidePaint.color = Color.argb(240, 11, 14, 20)
            guidePaint.strokeWidth = 3.5f
            canvas.drawPath(reusablePath, guidePaint)

            if (isSelected) {
                guidePaint.color = Color.argb(190, 255, 179, 71)
                guidePaint.strokeWidth = 3f
                canvas.drawCircle(pivot[0], pivot[1], r * 1.65f, guidePaint)
            }
        }
    }

    private fun drawSubtleGrid(canvas: Canvas, w: Float, h: Float) {
        guidePaint.color = Color.argb(20, 148, 163, 184)
        guidePaint.strokeWidth = 1.5f
        val step = 120f
        var x = step
        while (x < w) {
            canvas.drawLine(x, 0f, x, h, guidePaint)
            x += step
        }
        var y = step
        while (y < h) {
            canvas.drawLine(0f, y, w, y, guidePaint)
            y += step
        }
        // Center rule-of-thirds cross
        guidePaint.color = Color.argb(38, 148, 163, 184)
        canvas.drawLine(w / 2f, 0f, w / 2f, h, guidePaint)
        canvas.drawLine(0f, h / 2f, w, h / 2f, guidePaint)
    }

    /**
     * Composes world transform matrix walking from root down to [layer].
     * Reads directly from flat [transformBuffer] using [TransformLayout.STRIDE].
     */
    fun buildWorldMatrix(
        layer: LayerData,
        transformBuffer: FloatArray,
        indexById: Map<String, Int>,
        layerById: Map<String, LayerData>
    ): Matrix {
        val chain = ArrayList<LayerData>(4)
        var cur: LayerData? = layer
        var guard = 0
        while (cur != null && guard < 32) {
            chain.add(cur)
            cur = cur.parentId?.let { layerById[it] }
            guard++
        }
        val result = Matrix()
        for (i in chain.lastIndex downTo 0) {
            val node = chain[i]
            val idx = indexById[node.id] ?: continue
            val t = Transform2D.readFrom(transformBuffer, idx)
            reusableMatrix.reset()
            reusableMatrix.postTranslate(-t.pivotX, -t.pivotY)
            reusableMatrix.postScale(t.scaleX, t.scaleY)
            reusableMatrix.postRotate(t.rotationDeg)
            reusableMatrix.postTranslate(t.pivotX + t.tx, t.pivotY + t.ty)
            result.preConcat(reusableMatrix)
        }
        return result
    }

    private fun computeWorldOpacity(
        layer: LayerData,
        transformBuffer: FloatArray,
        indexById: Map<String, Int>,
        layerById: Map<String, LayerData>
    ): Float {
        var opacity = 1f
        var cur: LayerData? = layer
        var guard = 0
        while (cur != null && guard < 32) {
            val idx = indexById[cur.id]
            if (idx != null) {
                opacity *= Transform2D.readFrom(transformBuffer, idx).opacity.coerceIn(0f, 1f)
            }
            cur = cur.parentId?.let { layerById[it] }
            guard++
        }
        return opacity.coerceIn(0f, 1f)
    }
}
