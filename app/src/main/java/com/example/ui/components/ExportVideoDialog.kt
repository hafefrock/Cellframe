package com.example.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.SceneData
import com.example.export.ExportConfig
import com.example.export.ExportProgress
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioError
import com.example.ui.theme.StudioOnAmber
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioSuccess
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary

@Composable
fun ExportVideoDialog(
    scene: SceneData,
    progress: ExportProgress,
    onStartExport: (ExportConfig) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedResIdx by remember { mutableIntStateOf(0) } // 0 = 720p, 1 = 1080p
    var selectedFps by remember { mutableIntStateOf(scene.fps) }
    val resOptions = listOf(
        Triple("720p HD", 1280, 720),
        Triple("1080p FHD", 1920, 1080)
    )
    val fpsOptions = listOf(12, 24, 30)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = StudioPanel,
        icon = {
            Icon(
                imageVector = Icons.Rounded.MovieCreation,
                contentDescription = null,
                tint = StudioAmber,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = stringResource(R.string.export_dialog_title),
                style = MaterialTheme.typography.titleMedium,
                color = StudioTextPrimary
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Renders via native MediaCodec (H.264 MP4) + MediaMuxer using the same SkiaCanvasRenderer pipeline.",
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioTextSecondary
                )

                Text(
                    text = "Resolution",
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioTextPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    resOptions.forEachIndexed { idx, (label, _, _) ->
                        FilterChip(
                            selected = selectedResIdx == idx,
                            enabled = !progress.isExporting,
                            onClick = { selectedResIdx = idx },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = StudioAmber.copy(alpha = 0.2f),
                                selectedLabelColor = StudioAmber
                            )
                        )
                    }
                }

                Text(
                    text = "Frame Rate",
                    style = MaterialTheme.typography.labelMedium,
                    color = StudioTextPrimary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    fpsOptions.forEach { fps ->
                        FilterChip(
                            selected = selectedFps == fps,
                            enabled = !progress.isExporting,
                            onClick = { selectedFps = fps },
                            label = { Text("$fps fps") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = StudioAmber.copy(alpha = 0.2f),
                                selectedLabelColor = StudioAmber
                            )
                        )
                    }
                }

                if (progress.isExporting) {
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { progress.fraction },
                        color = StudioAmber,
                        trackColor = StudioOutline,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("export_progress_bar")
                    )
                    Text(
                        text = "Encoding frame ${progress.currentFrame} / ${progress.totalFrames} (${(progress.fraction * 100).toInt()}%)",
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioTextSecondary
                    )
                }

                if (progress.isComplete) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = StudioSuccess,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = progress.outputLabel ?: stringResource(R.string.export_complete),
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioSuccess
                        )
                    }
                }

                progress.errorMessage?.let { err ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = StudioError,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = StudioError
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.export_cancel),
                    color = StudioTextSecondary
                )
            }
        },
        confirmButton = {
            val (_, w, h) = resOptions[selectedResIdx]
            Button(
                onClick = {
                    onStartExport(
                        ExportConfig(
                            width = w,
                            height = h,
                            fps = selectedFps,
                            startFrame = 0,
                            endFrame = (scene.totalFrames - 1).coerceAtLeast(0),
                            bitRate = if (w >= 1920) 6_000_000 else 3_500_000
                        )
                    )
                },
                enabled = !progress.isExporting,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = StudioAmber,
                    contentColor = StudioOnAmber
                ),
                modifier = Modifier.testTag("start_export_confirm_button")
            ) {
                Text(stringResource(R.string.export_start))
            }
        }
    )
}
