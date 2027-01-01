package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material.icons.outlined.Polyline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FilterNone
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Polyline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.EditorTool
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAmberDim
import com.example.ui.theme.StudioOnAmber
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioRaised
import com.example.ui.theme.StudioTeal
import com.example.ui.theme.StudioTealDim
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary

@Composable
fun StudioTopBar(
    sceneTitle: String,
    resolutionWidth: Int,
    resolutionHeight: Int,
    fps: Int,
    activeTool: EditorTool,
    onionSkinEnabled: Boolean,
    layersPanelOpen: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    isCompact: Boolean,
    onSelectTool: (EditorTool) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onToggleOnionSkin: () -> Unit,
    onToggleLayers: () -> Unit,
    onExportClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = StudioPanel,
        modifier = modifier.fillMaxWidth()
    ) {
        Column {
            if (isCompact) {
                // Two clean rows on compact portrait phones so nothing truncates or cramps
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(StudioAmber)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = sceneTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = StudioTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.studio_resolution_fps, resolutionWidth, resolutionHeight, fps),
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioTextMuted
                        )
                    }
                    IconButton(
                        onClick = onToggleLayers,
                        modifier = Modifier.testTag("toggle_layers_button")
                    ) {
                        Icon(
                            imageVector = if (layersPanelOpen) Icons.Rounded.Layers else Icons.Outlined.Layers,
                            contentDescription = stringResource(R.string.action_layers),
                            tint = if (layersPanelOpen) StudioAmber else StudioTextSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Button(
                        onClick = onExportClick,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StudioAmber,
                            contentColor = StudioOnAmber
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(36.dp)
                            .testTag("export_video_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileDownload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_export),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
                HorizontalDivider(color = StudioOutline.copy(alpha = 0.6f), thickness = 1.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    ToolButtonsRow(activeTool, onSelectTool)
                    Spacer(Modifier.width(6.dp))
                    OnionSkinButton(onionSkinEnabled, onToggleOnionSkin)
                    IconButton(
                        onClick = onUndo,
                        enabled = canUndo,
                        modifier = Modifier.testTag("undo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = stringResource(R.string.action_undo),
                            tint = if (canUndo) StudioTextPrimary else StudioTextMuted.copy(alpha = 0.45f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onRedo,
                        enabled = canRedo,
                        modifier = Modifier.testTag("redo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Redo,
                            contentDescription = stringResource(R.string.action_redo),
                            tint = if (canRedo) StudioTextPrimary else StudioTextMuted.copy(alpha = 0.45f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            } else {
                // Single unified studio top toolbar for landscape phones & tablets
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(StudioAmber)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(0.9f)) {
                        Text(
                            text = sceneTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = StudioTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.studio_resolution_fps, resolutionWidth, resolutionHeight, fps),
                            style = MaterialTheme.typography.labelSmall,
                            color = StudioTextMuted
                        )
                    }

                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .clip(RoundedCornerShape(12.dp))
                            .background(StudioRaised.copy(alpha = 0.65f))
                            .border(1.dp, StudioOutline, RoundedCornerShape(12.dp))
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ToolButtonsRow(activeTool, onSelectTool)
                    }

                    Spacer(Modifier.width(8.dp))
                    OnionSkinButton(onionSkinEnabled, onToggleOnionSkin)
                    IconButton(
                        onClick = onUndo,
                        enabled = canUndo,
                        modifier = Modifier.testTag("undo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Undo,
                            contentDescription = stringResource(R.string.action_undo),
                            tint = if (canUndo) StudioTextPrimary else StudioTextMuted.copy(alpha = 0.45f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onRedo,
                        enabled = canRedo,
                        modifier = Modifier.testTag("redo_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Redo,
                            contentDescription = stringResource(R.string.action_redo),
                            tint = if (canRedo) StudioTextPrimary else StudioTextMuted.copy(alpha = 0.45f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onToggleLayers,
                        modifier = Modifier.testTag("toggle_layers_button")
                    ) {
                        Icon(
                            imageVector = if (layersPanelOpen) Icons.Rounded.Layers else Icons.Outlined.Layers,
                            contentDescription = stringResource(R.string.action_layers),
                            tint = if (layersPanelOpen) StudioAmber else StudioTextSecondary,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Button(
                        onClick = onExportClick,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = StudioAmber,
                            contentColor = StudioOnAmber
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(38.dp)
                            .testTag("export_video_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileDownload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_export),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
            HorizontalDivider(color = StudioOutline, thickness = 1.dp)
        }
    }
}

@Composable
private fun ToolButtonsRow(
    activeTool: EditorTool,
    onSelectTool: (EditorTool) -> Unit
) {
    ToolChip(
        icon = if (activeTool == EditorTool.SELECT) Icons.Rounded.NearMe else Icons.Outlined.NearMe,
        label = stringResource(R.string.tool_select),
        selected = activeTool == EditorTool.SELECT,
        testTag = "tool_select_button",
        onClick = { onSelectTool(EditorTool.SELECT) }
    )
    ToolChip(
        icon = if (activeTool == EditorTool.BRUSH) Icons.Rounded.Brush else Icons.Outlined.Brush,
        label = stringResource(R.string.tool_brush),
        selected = activeTool == EditorTool.BRUSH,
        testTag = "tool_brush_button",
        onClick = { onSelectTool(EditorTool.BRUSH) }
    )
    ToolChip(
        icon = Icons.Outlined.AutoFixHigh,
        label = stringResource(R.string.tool_eraser),
        selected = activeTool == EditorTool.ERASER,
        testTag = "tool_eraser_button",
        onClick = { onSelectTool(EditorTool.ERASER) }
    )
    ToolChip(
        icon = if (activeTool == EditorTool.VECTOR) Icons.Rounded.Polyline else Icons.Outlined.Polyline,
        label = stringResource(R.string.tool_vector),
        selected = activeTool == EditorTool.VECTOR,
        testTag = "tool_vector_button",
        onClick = { onSelectTool(EditorTool.VECTOR) }
    )
    ToolChip(
        icon = Icons.Rounded.AccountTree,
        label = stringResource(R.string.tool_bone),
        selected = activeTool == EditorTool.BONE,
        testTag = "tool_bone_button",
        onClick = { onSelectTool(EditorTool.BONE) }
    )
}

@Composable
private fun ToolChip(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (selected) StudioAmberDim else androidx.compose.ui.graphics.Color.Transparent)
                .border(
                    width = if (selected) 1.dp else 0.dp,
                    color = if (selected) StudioAmber.copy(alpha = 0.7f) else androidx.compose.ui.graphics.Color.Transparent,
                    shape = RoundedCornerShape(8.dp)
                )
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) StudioAmber else StudioTextSecondary,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun OnionSkinButton(
    enabled: Boolean,
    onToggle: () -> Unit
) {
    IconButton(
        onClick = onToggle,
        modifier = Modifier.testTag("toggle_onion_skin_button")
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (enabled) StudioTealDim else androidx.compose.ui.graphics.Color.Transparent)
                .border(
                    width = if (enabled) 1.dp else 0.dp,
                    color = if (enabled) StudioTeal.copy(alpha = 0.7f) else androidx.compose.ui.graphics.Color.Transparent,
                    shape = RoundedCornerShape(8.dp)
                )
        ) {
            Icon(
                imageVector = if (enabled) Icons.Rounded.FilterNone else Icons.Outlined.Visibility,
                contentDescription = stringResource(R.string.action_onion_skin),
                tint = if (enabled) StudioTeal else StudioTextSecondary,
                modifier = Modifier.size(19.dp)
            )
        }
    }
}
