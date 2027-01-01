package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddBox
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.engine.LayerData
import com.example.engine.SceneData
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAmberDim
import com.example.ui.theme.StudioCoral
import com.example.ui.theme.StudioOnAmber
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioRaised
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioTrackBed

@Composable
fun TimelinePanel(
    scene: SceneData,
    currentFrame: Int,
    isPlaying: Boolean,
    selectedLayerId: String?,
    onTogglePlayback: () -> Unit,
    onStepFrame: (Int) -> Unit,
    onSeekFrame: (Int) -> Unit,
    onSelectLayer: (String) -> Unit,
    onAddBlankCel: () -> Unit,
    onDuplicateCel: () -> Unit,
    onToggleKeyframe: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedLayer = scene.layers.firstOrNull { it.id == selectedLayerId }
    val hasKeyAtCurrent = selectedLayer?.hasKeyframeAt(currentFrame) == true

    val totalSeconds = currentFrame / scene.fps.coerceAtLeast(1)
    val mins = totalSeconds / 60
    val secs = totalSeconds % 60
    val frameRem = currentFrame % scene.fps.coerceAtLeast(1)
    val timecodeText = "%02d:%02d:%02d · F%02d".format(mins, secs, frameRem, currentFrame + 1)

    Surface(
        color = StudioPanel,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = StudioOutline, thickness = 1.dp)

            // Transport & Cel Action Strip
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                IconButton(
                    onClick = { onStepFrame(-1) },
                    modifier = Modifier.testTag("prev_frame_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = stringResource(R.string.action_prev_frame),
                        tint = StudioTextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                IconButton(
                    onClick = onTogglePlayback,
                    modifier = Modifier.testTag("play_pause_button")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(StudioAmber)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(
                                if (isPlaying) R.string.action_pause else R.string.action_play
                            ),
                            tint = StudioOnAmber,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                IconButton(
                    onClick = { onStepFrame(1) },
                    modifier = Modifier.testTag("next_frame_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = stringResource(R.string.action_next_frame),
                        tint = StudioTextPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }

                Spacer(Modifier.width(6.dp))

                Surface(
                    color = StudioTrackBed,
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.border(1.dp, StudioOutline, RoundedCornerShape(6.dp))
                ) {
                    Text(
                        text = timecodeText,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = StudioAmber,
                        modifier = Modifier
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                            .testTag("timeline_timecode")
                    )
                }

                Spacer(Modifier.weight(1f))

                IconButton(
                    onClick = onAddBlankCel,
                    modifier = Modifier.testTag("add_cel_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddBox,
                        contentDescription = stringResource(R.string.action_add_frame),
                        tint = StudioTextSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                IconButton(
                    onClick = onDuplicateCel,
                    modifier = Modifier.testTag("duplicate_cel_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.action_duplicate_frame),
                        tint = StudioTextSecondary,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = onToggleKeyframe,
                    modifier = Modifier.testTag("toggle_keyframe_button")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (hasKeyAtCurrent) StudioAmberDim else Color.Transparent)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Diamond,
                            contentDescription = stringResource(
                                if (hasKeyAtCurrent) R.string.action_remove_keyframe else R.string.action_add_keyframe
                            ),
                            tint = if (hasKeyAtCurrent) StudioAmber else StudioTextSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            // Timeline Dopesheet Grid (Left fixed layer labels + Right scrollable frame tracks)
            val density = LocalDensity.current
            val cellWidthDp = 18.dp
            val cellWidthPx = with(density) { cellWidthDp.toPx() }
            val trackHeightDp = 24.dp
            val rulerHeightDp = 20.dp
            val totalGridWidthDp = cellWidthDp * scene.totalFrames
            val scrollState = rememberScrollState()
            val textMeasurer = rememberTextMeasurer()
            val rulerTextStyle = TextStyle(
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 9.sp,
                color = StudioTextMuted
            )

            // Show up to 4 visible tracks compactly (prioritizing selected layer + rigged layers)
            val trackLayers = scene.layers.reversed().take(5)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(StudioTrackBed)
                    .padding(bottom = 4.dp)
            ) {
                // Fixed Layer Header Column
                Column(
                    modifier = Modifier
                        .width(104.dp)
                        .background(StudioPanel)
                ) {
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier
                            .height(rulerHeightDp)
                            .padding(horizontal = 8.dp)
                    ) {
                        Text(
                            text = "${scene.fps} FPS",
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioTextMuted
                        )
                    }
                    trackLayers.forEach { layer ->
                        val isSel = layer.id == selectedLayerId
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(trackHeightDp)
                                .background(if (isSel) StudioAmberDim.copy(alpha = 0.45f) else Color.Transparent)
                                .padding(horizontal = 6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(Color(layer.colorTagArgb))
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = layer.name,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                color = if (isSel) StudioAmber else StudioTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Horizontally Scrollable Ruler + Tracks + Scrubber
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(scrollState)
                ) {
                    val totalHeightDp = rulerHeightDp + trackHeightDp * trackLayers.size
                    Canvas(
                        modifier = Modifier
                            .width(totalGridWidthDp)
                            .height(totalHeightDp)
                            .testTag("timeline_scrubber_track")
                            .pointerInput(scene.totalFrames, trackLayers) {
                                detectTapGestures { offset ->
                                    val frame = (offset.x / cellWidthPx).toInt().coerceIn(0, scene.totalFrames - 1)
                                    onSeekFrame(frame)
                                    val rulerPx = with(density) { rulerHeightDp.toPx() }
                                    val trackPx = with(density) { trackHeightDp.toPx() }
                                    if (offset.y > rulerPx) {
                                        val rowIdx = ((offset.y - rulerPx) / trackPx).toInt()
                                        trackLayers.getOrNull(rowIdx)?.let { onSelectLayer(it.id) }
                                    }
                                }
                            }
                            .pointerInput(scene.totalFrames) {
                                detectHorizontalDragGestures { change, _ ->
                                    change.consume()
                                    val frame = (change.position.x / cellWidthPx).toInt()
                                        .coerceIn(0, scene.totalFrames - 1)
                                    onSeekFrame(frame)
                                }
                            }
                    ) {
                        val rulerPx = with(density) { rulerHeightDp.toPx() }
                        val rowPx = with(density) { trackHeightDp.toPx() }

                        // Ruler background
                        drawRect(
                            color = StudioRaised,
                            topLeft = Offset.Zero,
                            size = Size(size.width, rulerPx)
                        )

                        // Frame ticks & numbers
                        for (f in 0 until scene.totalFrames) {
                            val x = f * cellWidthPx
                            val isMajor = f % 6 == 0
                            drawLine(
                                color = if (isMajor) StudioOutline else StudioOutline.copy(alpha = 0.3f),
                                start = Offset(x, if (isMajor) 2f else rulerPx - 6f),
                                end = Offset(x, size.height),
                                strokeWidth = 1f
                            )
                            if (isMajor) {
                                drawText(
                                    textMeasurer = textMeasurer,
                                    text = "${f + 1}",
                                    topLeft = Offset(x + 3f, 2f),
                                    style = rulerTextStyle
                                )
                            }
                        }

                        // Layer cel blocks & keyframe diamonds
                        trackLayers.forEachIndexed { rowIdx, layer ->
                            val topY = rulerPx + rowIdx * rowPx
                            val isSelected = layer.id == selectedLayerId
                            if (isSelected) {
                                drawRect(
                                    color = StudioAmberDim.copy(alpha = 0.25f),
                                    topLeft = Offset(0f, topY),
                                    size = Size(size.width, rowPx)
                                )
                            }
                            drawLine(
                                color = StudioOutline.copy(alpha = 0.5f),
                                start = Offset(0f, topY + rowPx),
                                end = Offset(size.width, topY + rowPx),
                                strokeWidth = 1f
                            )

                            val tagColor = Color(layer.colorTagArgb)
                            layer.cels.forEach { cel ->
                                val x = cel.startFrame * cellWidthPx + 1.5f
                                val w = (cel.durationFrames * cellWidthPx - 3f).coerceAtLeast(4f)
                                val hasArt = cel.strokes.isNotEmpty() || cel.shapes.isNotEmpty()
                                drawRoundRect(
                                    color = if (hasArt) tagColor.copy(alpha = 0.42f) else StudioOutline.copy(alpha = 0.55f),
                                    topLeft = Offset(x, topY + 3f),
                                    size = Size(w, rowPx - 6f),
                                    cornerRadius = CornerRadius(4f, 4f)
                                )
                                // Exposure dot on first frame of cel (shows hold/animate-on-twos clearly)
                                drawCircle(
                                    color = if (hasArt) tagColor else StudioTextMuted,
                                    radius = 3.2f,
                                    center = Offset(x + 6f, topY + rowPx / 2f)
                                )
                            }

                            // Keyframe diamonds
                            val diamondPath = Path()
                            layer.keyframes.forEach { kf ->
                                val cx = kf.frameIndex * cellWidthPx + cellWidthPx / 2f
                                val cy = topY + rowPx / 2f
                                val r = 5.5f
                                diamondPath.reset()
                                diamondPath.moveTo(cx, cy - r)
                                diamondPath.lineTo(cx + r, cy)
                                diamondPath.lineTo(cx, cy + r)
                                diamondPath.lineTo(cx - r, cy)
                                diamondPath.close()
                                drawPath(diamondPath, color = StudioAmber)
                            }
                        }

                        // Playhead scrubber line + cap
                        val playX = currentFrame * cellWidthPx + cellWidthPx / 2f
                        drawRect(
                            color = StudioCoral,
                            topLeft = Offset(playX - 6f, 0f),
                            size = Size(12f, rulerPx * 0.72f)
                        )
                        drawLine(
                            color = StudioCoral,
                            start = Offset(playX, 0f),
                            end = Offset(playX, size.height),
                            strokeWidth = 2.5f
                        )
                    }
                }
            }
        }
    }
}
