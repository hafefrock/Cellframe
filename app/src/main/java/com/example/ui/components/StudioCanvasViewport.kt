package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ChangeHistory
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.AnimationRenderer
import com.example.engine.EditorTool
import com.example.engine.SceneData
import com.example.engine.SkiaCanvasRenderer
import com.example.ui.theme.BrushPalette
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioVoid
import kotlin.math.hypot
import kotlin.math.min

/**
 * Interactive 16:9 film stage viewport.
 * Renders the flat FloatArray transform buffer via [AnimationRenderer] (Skia native Canvas),
 * supports two-finger pan/pinch-zoom, pressure-sensitive freehand drawing, vector shape stamping,
 * layer transform dragging, and bone pivot repositioning.
 */
@Composable
fun StudioCanvasViewport(
    scene: SceneData,
    currentFrame: Int,
    transformBuffer: FloatArray,
    transformRevision: Int,
    activeTool: EditorTool,
    selectedLayerId: String?,
    brushColorArgb: Long,
    brushSize: Float,
    vectorShapePreset: Int,
    backendLabel: String,
    onCommitStroke: (FloatArray, Boolean) -> Unit,
    onAddVectorShape: (Float, Float) -> Unit,
    onMoveSelectedLayer: (Float, Float, Boolean) -> Unit,
    onSetPivot: (Float, Float, Boolean) -> Unit,
    onSelectBrushColor: (Long) -> Unit,
    onBrushSizeChange: (Float) -> Unit,
    onCycleVectorPreset: () -> Unit,
    onClearCurrentCel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val renderer: AnimationRenderer = remember { SkiaCanvasRenderer() }

    var userScale by remember { mutableFloatStateOf(1f) }
    var userPan by remember { mutableStateOf(Offset.Zero) }

    // Live stroke preview stored in scene coordinates [x, y, pressure]
    val liveStrokePoints = remember { mutableStateListOf<Float>() }
    var isPinching by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    colors = listOf(Color(0xFF161C27), StudioVoid)
                )
            )
            .clipToBounds()
    ) {
        val vpWidthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val vpHeightPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val paddingPx = with(androidx.compose.ui.platform.LocalDensity.current) { 20.dp.toPx() }

        val fitScale = min(
            (vpWidthPx - paddingPx * 2f).coerceAtLeast(1f) / scene.width.toFloat(),
            (vpHeightPx - paddingPx * 2f).coerceAtLeast(1f) / scene.height.toFloat()
        ).coerceAtLeast(0.05f)

        val totalScale = fitScale * userScale
        val stageOriginX = (vpWidthPx - scene.width * totalScale) / 2f + userPan.x
        val stageOriginY = (vpHeightPx - scene.height * totalScale) / 2f + userPan.y

        fun screenToScene(pos: Offset): Offset = Offset(
            x = (pos.x - stageOriginX) / totalScale,
            y = (pos.y - stageOriginY) / totalScale
        )

        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("animation_canvas_viewport")
                .pointerInput(activeTool, selectedLayerId, scene.width, scene.height, totalScale, stageOriginX, stageOriginY) {
                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        val downScene = screenToScene(firstDown.position)
                        var didRecordUndoForDrag = false
                        var moved = false
                        liveStrokePoints.clear()

                        // Determine initial gesture handling based on active tool
                        val isDrawingTool = activeTool == EditorTool.BRUSH || activeTool == EditorTool.ERASER
                        if (isDrawingTool) {
                            val initPressure = firstDown.pressure.takeIf { it > 0.05f && it != 1f } ?: 0.72f
                            liveStrokePoints.add(downScene.x)
                            liveStrokePoints.add(downScene.y)
                            liveStrokePoints.add(initPressure)
                        }
                        var prevScene = downScene
                        var lastMultiTouch = false

                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }

                            if (pressed.size >= 2) {
                                // Two-finger pan & pinch zoom
                                lastMultiTouch = true
                                isPinching = true
                                liveStrokePoints.clear()
                                val zoom = event.calculateZoom()
                                val pan = event.calculatePan()
                                val centroid = event.calculateCentroid(useCurrent = false)
                                val newScale = (userScale * zoom).coerceIn(0.45f, 5.0f)
                                val appliedZoom = newScale / userScale
                                userScale = newScale
                                // Zoom smoothly toward pinch centroid
                                val relX = centroid.x - vpWidthPx / 2f - userPan.x
                                val relY = centroid.y - vpHeightPx / 2f - userPan.y
                                userPan = Offset(
                                    x = userPan.x + pan.x - relX * (appliedZoom - 1f),
                                    y = userPan.y + pan.y - relY * (appliedZoom - 1f)
                                )
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            } else if (pressed.size == 1 && !lastMultiTouch) {
                                val change = pressed[0]
                                val curScene = screenToScene(change.position)
                                val dist = hypot(curScene.x - prevScene.x, curScene.y - prevScene.y)

                                when (activeTool) {
                                    EditorTool.BRUSH, EditorTool.ERASER -> {
                                        if (dist > 2f) {
                                            moved = true
                                            // Simulate expressive stylus taper from speed if pressure is constant
                                            val rawP = change.pressure
                                            val pressure = if (rawP > 0.05f && rawP != 1f) {
                                                rawP.coerceIn(0.2f, 1.8f)
                                            } else {
                                                (1.15f - (dist / 95f)).coerceIn(0.32f, 1.15f)
                                            }
                                            liveStrokePoints.add(curScene.x)
                                            liveStrokePoints.add(curScene.y)
                                            liveStrokePoints.add(pressure)
                                            prevScene = curScene
                                            change.consume()
                                        }
                                    }
                                    EditorTool.SELECT -> {
                                        if (dist > 1.5f) {
                                            moved = true
                                            onMoveSelectedLayer(
                                                curScene.x - prevScene.x,
                                                curScene.y - prevScene.y,
                                                !didRecordUndoForDrag
                                            )
                                            didRecordUndoForDrag = true
                                            prevScene = curScene
                                            change.consume()
                                        }
                                    }
                                    EditorTool.BONE -> {
                                        if (dist > 1.5f) {
                                            moved = true
                                            onSetPivot(
                                                curScene.x.coerceIn(0f, scene.width.toFloat()),
                                                curScene.y.coerceIn(0f, scene.height.toFloat()),
                                                !didRecordUndoForDrag
                                            )
                                            didRecordUndoForDrag = true
                                            prevScene = curScene
                                            change.consume()
                                        }
                                    }
                                    EditorTool.VECTOR -> {
                                        if (dist > 8f) moved = true
                                    }
                                }
                            }
                        } while (event.changes.any { it.pressed })

                        isPinching = false
                        if (!lastMultiTouch) {
                            when (activeTool) {
                                EditorTool.BRUSH, EditorTool.ERASER -> {
                                    if (liveStrokePoints.size >= 3) {
                                        val snapshot = liveStrokePoints.toFloatArray()
                                        liveStrokePoints.clear()
                                        onCommitStroke(snapshot, activeTool == EditorTool.ERASER)
                                    }
                                }
                                EditorTool.VECTOR -> {
                                    if (!moved &&
                                        downScene.x in 0f..scene.width.toFloat() &&
                                        downScene.y in 0f..scene.height.toFloat()
                                    ) {
                                        onAddVectorShape(downScene.x, downScene.y)
                                    }
                                }
                                EditorTool.BONE -> {
                                    if (!moved &&
                                        downScene.x in 0f..scene.width.toFloat() &&
                                        downScene.y in 0f..scene.height.toFloat()
                                    ) {
                                        onSetPivot(downScene.x, downScene.y, true)
                                    }
                                }
                                EditorTool.SELECT -> Unit
                            }
                        }
                        liveStrokePoints.clear()
                    }
                }
        ) {
            // Read revision to trigger immediate redraw on buffer mutations
            val rev = transformRevision
            if (rev < 0) return@Canvas

            val stageW = scene.width * totalScale
            val stageH = scene.height * totalScale

            // Drop-shadow stage bezel
            drawRect(
                color = Color.Black.copy(alpha = 0.55f),
                topLeft = Offset(stageOriginX + 4f, stageOriginY + 10f),
                size = androidx.compose.ui.geometry.Size(stageW, stageH)
            )

            drawIntoCanvas { composeCanvas ->
                val native = composeCanvas.nativeCanvas
                val save = native.save()
                native.clipRect(stageOriginX, stageOriginY, stageOriginX + stageW, stageOriginY + stageH)
                native.translate(stageOriginX, stageOriginY)
                native.scale(totalScale, totalScale)

                renderer.renderScene(
                    canvas = native,
                    scene = scene,
                    frameIndex = currentFrame,
                    transformBuffer = transformBuffer,
                    selectedLayerId = selectedLayerId,
                    showGuides = true,
                    showOnionSkin = scene.onionSkinEnabled
                )
                native.restoreToCount(save)
            }

            // Active live stroke overlay
            if (liveStrokePoints.size >= 6) {
                val path = Path()
                path.moveTo(
                    stageOriginX + liveStrokePoints[0] * totalScale,
                    stageOriginY + liveStrokePoints[1] * totalScale
                )
                var i = 3
                while (i + 2 < liveStrokePoints.size) {
                    path.lineTo(
                        stageOriginX + liveStrokePoints[i] * totalScale,
                        stageOriginY + liveStrokePoints[i + 1] * totalScale
                    )
                    i += 3
                }
                drawPath(
                    path = path,
                    color = if (activeTool == EditorTool.ERASER) {
                        Color(0xAAFFFFFF)
                    } else Color(brushColorArgb),
                    style = Stroke(
                        width = (if (activeTool == EditorTool.ERASER) brushSize * 2.2f else brushSize) * totalScale,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            }

            // Crisp 16:9 film gate border
            drawRect(
                color = StudioOutline,
                topLeft = Offset(stageOriginX, stageOriginY),
                size = androidx.compose.ui.geometry.Size(stageW, stageH),
                style = Stroke(width = 1.5.dp.toPx())
            )
        }

        // Top-left engine badge (shows hybrid V8 readiness honestly)
        Surface(
            color = StudioPanel.copy(alpha = 0.88f),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp)
                .border(1.dp, StudioOutline, RoundedCornerShape(8.dp))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(StudioTeal)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = backendLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioTextSecondary
                )
            }
        }

        // Top-right view controls (zoom readout + reset view)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
        ) {
            if (userScale != 1f || userPan != Offset.Zero || isPinching) {
                Surface(
                    color = StudioPanel.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.border(1.dp, StudioOutline, RoundedCornerShape(8.dp))
                ) {
                    Text(
                        text = "${(userScale * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioTextPrimary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            IconButton(
                onClick = {
                    userScale = 1f
                    userPan = Offset.Zero
                },
                modifier = Modifier.testTag("reset_view_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.CenterFocusStrong,
                    contentDescription = stringResource(R.string.action_reset_view),
                    tint = StudioTextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Bottom floating contextual tool HUD (brush swatches/size, vector shape selector)
        AnimatedVisibility(
            visible = activeTool == EditorTool.BRUSH || activeTool == EditorTool.ERASER || activeTool == EditorTool.VECTOR,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp, start = 10.dp, end = 10.dp)
        ) {
            Surface(
                color = StudioPanel.copy(alpha = 0.94f),
                shape = RoundedCornerShape(14.dp),
                tonalElevation = 6.dp,
                modifier = Modifier.border(1.dp, StudioOutline, RoundedCornerShape(14.dp))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    if (activeTool == EditorTool.BRUSH || activeTool == EditorTool.VECTOR) {
                        BrushPalette.take(6).forEach { swatch ->
                            val swatchArgb = swatch.toArgb().toLong() and 0xFFFFFFFFL
                            val isSelected = swatchArgb == brushColorArgb
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .clickable { onSelectBrushColor(swatchArgb) }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(if (isSelected) 22.dp else 18.dp)
                                        .clip(CircleShape)
                                        .background(swatch)
                                        .border(
                                            width = if (isSelected) 2.dp else 1.dp,
                                            color = if (isSelected) StudioAmber else Color.White.copy(alpha = 0.25f),
                                            shape = CircleShape
                                        )
                                )
                            }
                        }
                    }

                    if (activeTool == EditorTool.BRUSH || activeTool == EditorTool.ERASER) {
                        Slider(
                            value = brushSize,
                            onValueChange = onBrushSizeChange,
                            valueRange = 4f..48f,
                            colors = SliderDefaults.colors(
                                thumbColor = StudioAmber,
                                activeTrackColor = StudioAmber,
                                inactiveTrackColor = StudioOutline
                            ),
                            modifier = Modifier
                                .width(84.dp)
                                .testTag("brush_size_slider")
                        )
                        IconButton(
                            onClick = onClearCurrentCel,
                            modifier = Modifier.testTag("clear_cel_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteSweep,
                                contentDescription = stringResource(R.string.action_clear_frame),
                                tint = StudioTextSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }

                    if (activeTool == EditorTool.VECTOR) {
                        IconButton(
                            onClick = onCycleVectorPreset,
                            modifier = Modifier.testTag("cycle_vector_shape_button")
                        ) {
                            Icon(
                                imageVector = when (vectorShapePreset % 3) {
                                    0 -> Icons.Rounded.Star
                                    1 -> Icons.Rounded.Circle
                                    else -> Icons.Rounded.ChangeHistory
                                },
                                contentDescription = "Switch Vector Shape",
                                tint = StudioAmber,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = "Tap stage",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioTextSecondary,
                            modifier = Modifier.padding(end = 6.dp)
                        )
                    }
                }
            }
        }
    }
}
