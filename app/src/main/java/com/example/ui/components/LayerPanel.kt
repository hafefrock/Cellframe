package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Brush
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Polyline
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.LayerData
import com.example.engine.LayerType
import com.example.engine.ScriptResult
import com.example.ui.theme.StudioAmber
import com.example.ui.theme.StudioAmberDim
import com.example.ui.theme.StudioError
import com.example.ui.theme.StudioOutline
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioRaised
import com.example.ui.theme.StudioSuccess
import com.example.ui.theme.StudioTextMuted
import com.example.ui.theme.StudioTextPrimary
import com.example.ui.theme.StudioTextSecondary
import com.example.ui.theme.StudioTrackBed
import com.example.ui.theme.StudioWarning

@Composable
fun LayerPanel(
    layers: List<LayerData>,
    selectedLayerId: String?,
    layerScriptStatuses: Map<String, ScriptResult>,
    onSelectLayer: (String) -> Unit,
    onAddLayer: (LayerType) -> Unit,
    onDeleteLayer: (String) -> Unit,
    onToggleVisibility: (String) -> Unit,
    onToggleLock: (String) -> Unit,
    onCycleParent: (String) -> Unit,
    onOpenExpressionEditor: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddMenu by remember { mutableStateOf(false) }

    Surface(
        color = StudioPanel,
        modifier = modifier
            .fillMaxHeight()
            .border(1.dp, StudioOutline)
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Header
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp)
            ) {
                Text(
                    text = stringResource(R.string.action_layers),
                    style = MaterialTheme.typography.titleSmall,
                    color = StudioTextPrimary,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "${layers.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioTextMuted
                )
                Box {
                    IconButton(
                        onClick = { showAddMenu = true },
                        modifier = Modifier.testTag("add_layer_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.action_add_layer),
                            tint = StudioAmber,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showAddMenu,
                        onDismissRequest = { showAddMenu = false },
                        containerColor = StudioRaised
                    ) {
                        LayerType.entries.forEach { type ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "New ${type.name.lowercase().replaceFirstChar { it.uppercase() }}",
                                        color = StudioTextPrimary
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = layerTypeIcon(type),
                                        contentDescription = null,
                                        tint = StudioAmber,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                onClick = {
                                    showAddMenu = false
                                    onAddLayer(type)
                                }
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = StudioOutline, thickness = 1.dp)

            // Layer list (top-most layer displayed first like film compositors)
            val displayList = remember(layers) { layers.reversed() }
            val nameById = remember(layers) { layers.associate { it.id to it.name } }

            LazyColumn(
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(displayList, key = { it.id }) { layer ->
                    val isSelected = layer.id == selectedLayerId
                    val scriptResult = layerScriptStatuses[layer.id]
                    val parentName = layer.parentId?.let { nameById[it] }

                    LayerRowCard(
                        layer = layer,
                        isSelected = isSelected,
                        parentName = parentName,
                        scriptResult = scriptResult,
                        onSelect = { onSelectLayer(layer.id) },
                        onToggleVisibility = { onToggleVisibility(layer.id) },
                        onToggleLock = { onToggleLock(layer.id) },
                        onCycleParent = { onCycleParent(layer.id) },
                        onDelete = { onDeleteLayer(layer.id) },
                        onOpenExpression = { onOpenExpressionEditor(layer.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun LayerRowCard(
    layer: LayerData,
    isSelected: Boolean,
    parentName: String?,
    scriptResult: ScriptResult?,
    onSelect: () -> Unit,
    onToggleVisibility: () -> Unit,
    onToggleLock: () -> Unit,
    onCycleParent: () -> Unit,
    onDelete: () -> Unit,
    onOpenExpression: () -> Unit
) {
    val bg = if (isSelected) StudioAmberDim.copy(alpha = 0.55f) else StudioTrackBed
    val border = if (isSelected) StudioAmber.copy(alpha = 0.75f) else StudioOutline
    val hasScript = layer.expressionScript.isNotBlank()
    val scriptStatusColor = when (scriptResult) {
        is ScriptResult.Error -> StudioError
        is ScriptResult.Timeout -> StudioWarning
        is ScriptResult.Ok, null -> if (hasScript) StudioSuccess else StudioTextMuted
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (parentName != null) 10.dp else 0.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .clickable(onClick = onSelect)
            .testTag("layer_card_${layer.id}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 2.dp, top = 2.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 3.dp, height = 26.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color(layer.colorTagArgb))
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = layerTypeIcon(layer.type),
                contentDescription = layer.type.name,
                tint = Color(layer.colorTagArgb),
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = layer.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (layer.isVisible) StudioTextPrimary else StudioTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (parentName != null) "↳ $parentName" else layer.type.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = StudioTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onToggleVisibility,
                modifier = Modifier.testTag("layer_vis_${layer.id}")
            ) {
                Icon(
                    imageVector = if (layer.isVisible) Icons.Rounded.Visibility else Icons.Outlined.VisibilityOff,
                    contentDescription = "Toggle visibility",
                    tint = if (layer.isVisible) StudioTextSecondary else StudioTextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = onToggleLock,
                modifier = Modifier.testTag("layer_lock_${layer.id}")
            ) {
                Icon(
                    imageVector = if (layer.isLocked) Icons.Rounded.Lock else Icons.Outlined.LockOpen,
                    contentDescription = "Toggle lock",
                    tint = if (layer.isLocked) StudioAmber else StudioTextMuted,
                    modifier = Modifier.size(17.dp)
                )
            }
        }

        // Secondary action row: JS Expression chip + parent link + delete
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 2.dp, bottom = 2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(6.dp))
                    .background(StudioPanel)
                    .border(
                        width = 1.dp,
                        color = if (hasScript) scriptStatusColor.copy(alpha = 0.6f) else StudioOutline,
                        shape = RoundedCornerShape(6.dp)
                    )
                    .clickable(onClick = onOpenExpression)
                    .padding(horizontal = 8.dp, vertical = 5.dp)
                    .testTag("layer_expression_button_${layer.id}")
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(scriptStatusColor)
                )
                Spacer(Modifier.width(5.dp))
                Icon(
                    imageVector = Icons.Rounded.Code,
                    contentDescription = null,
                    tint = scriptStatusColor,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.action_js_expression),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasScript) StudioTextPrimary else StudioTextSecondary
                )
            }

            Spacer(Modifier.weight(1f))

            if (layer.type != LayerType.CAMERA) {
                IconButton(
                    onClick = onCycleParent,
                    modifier = Modifier.testTag("layer_parent_${layer.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Link,
                        contentDescription = "Cycle parent layer",
                        tint = if (parentName != null) StudioAmber else StudioTextMuted,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
            if (isSelected) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("layer_delete_${layer.id}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Delete layer",
                        tint = StudioError.copy(alpha = 0.85f),
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}

private fun layerTypeIcon(type: LayerType) = when (type) {
    LayerType.RASTER -> Icons.Rounded.Brush
    LayerType.VECTOR -> Icons.Rounded.Polyline
    LayerType.BONE -> Icons.Rounded.AccountTree
    LayerType.CAMERA -> Icons.Rounded.Videocam
}
