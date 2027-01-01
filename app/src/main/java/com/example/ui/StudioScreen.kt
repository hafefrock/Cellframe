package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.ExportVideoDialog
import com.example.ui.components.ExpressionEditorSheet
import com.example.ui.components.LayerPanel
import com.example.ui.components.StudioCanvasViewport
import com.example.ui.components.StudioTopBar
import com.example.ui.components.TimelinePanel
import com.example.ui.state.EditorViewModel
import com.example.ui.theme.StudioPanel
import com.example.ui.theme.StudioVoid

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen(viewModel: EditorViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var compactLayersSheetOpen by remember { mutableStateOf(false) }

    LaunchedEffect(state.statusNotice) {
        val msg = state.statusNotice ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearStatusNotice()
    }

    Scaffold(
        containerColor = StudioVoid,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(StudioVoid)
                .windowInsetsPadding(WindowInsets.safeDrawing)
        ) {
            val isCompact = maxWidth < 720.dp

            Column(modifier = Modifier.fillMaxSize()) {
                // 1. Top Studio Toolbar
                StudioTopBar(
                    sceneTitle = state.scene.title,
                    resolutionWidth = state.scene.width,
                    resolutionHeight = state.scene.height,
                    fps = state.scene.fps,
                    activeTool = state.activeTool,
                    onionSkinEnabled = state.scene.onionSkinEnabled,
                    layersPanelOpen = if (isCompact) compactLayersSheetOpen else state.layersPanelOpen,
                    canUndo = state.canUndo,
                    canRedo = state.canRedo,
                    isCompact = isCompact,
                    onSelectTool = viewModel::selectTool,
                    onUndo = viewModel::undo,
                    onRedo = viewModel::redo,
                    onToggleOnionSkin = viewModel::toggleOnionSkin,
                    onToggleLayers = {
                        if (isCompact) compactLayersSheetOpen = !compactLayersSheetOpen
                        else viewModel.toggleLayersPanel()
                    },
                    onExportClick = viewModel::openExportDialog
                )

                // 2. Main Workspace Row (Canvas Viewport + Collapsible Right Layer Panel on Landscape/Tablet)
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        StudioCanvasViewport(
                            scene = state.scene,
                            currentFrame = state.currentFrame,
                            transformBuffer = state.transformBuffer,
                            transformRevision = state.transformRevision,
                            activeTool = state.activeTool,
                            selectedLayerId = state.selectedLayerId,
                            brushColorArgb = state.brushColorArgb,
                            brushSize = state.brushSize,
                            vectorShapePreset = state.vectorShapePreset,
                            backendLabel = state.backendLabel,
                            onCommitStroke = viewModel::addRasterStroke,
                            onAddVectorShape = viewModel::addVectorShapeAt,
                            onMoveSelectedLayer = viewModel::moveSelectedLayer,
                            onSetPivot = viewModel::setSelectedLayerPivot,
                            onSelectBrushColor = viewModel::setBrushColor,
                            onBrushSizeChange = viewModel::setBrushSize,
                            onCycleVectorPreset = viewModel::cycleVectorPreset,
                            onClearCurrentCel = viewModel::clearCurrentCel
                        )
                    }

                    if (!isCompact) {
                        AnimatedVisibility(
                            visible = state.layersPanelOpen,
                            enter = expandHorizontally(),
                            exit = shrinkHorizontally()
                        ) {
                            LayerPanel(
                                layers = state.scene.layers,
                                selectedLayerId = state.selectedLayerId,
                                layerScriptStatuses = state.layerScriptStatuses,
                                onSelectLayer = viewModel::selectLayer,
                                onAddLayer = viewModel::addLayer,
                                onDeleteLayer = viewModel::deleteLayer,
                                onToggleVisibility = viewModel::toggleLayerVisibility,
                                onToggleLock = viewModel::toggleLayerLock,
                                onCycleParent = viewModel::cycleLayerParent,
                                onOpenExpressionEditor = viewModel::openExpressionEditor,
                                modifier = Modifier.width(268.dp)
                            )
                        }
                    }
                }

                // 3. Bottom Timeline & Playback Dopesheet
                TimelinePanel(
                    scene = state.scene,
                    currentFrame = state.currentFrame,
                    isPlaying = state.isPlaying,
                    selectedLayerId = state.selectedLayerId,
                    onTogglePlayback = viewModel::togglePlayback,
                    onStepFrame = viewModel::stepFrame,
                    onSeekFrame = viewModel::seekFrame,
                    onSelectLayer = viewModel::selectLayer,
                    onAddBlankCel = viewModel::addBlankCel,
                    onDuplicateCel = viewModel::duplicateCurrentCel,
                    onToggleKeyframe = viewModel::toggleKeyframeAtCurrentFrame
                )
            }

            // Compact Portrait Modal Layer Sheet
            if (isCompact && compactLayersSheetOpen) {
                val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
                ModalBottomSheet(
                    onDismissRequest = { compactLayersSheetOpen = false },
                    sheetState = sheetState,
                    containerColor = StudioPanel
                ) {
                    LayerPanel(
                        layers = state.scene.layers,
                        selectedLayerId = state.selectedLayerId,
                        layerScriptStatuses = state.layerScriptStatuses,
                        onSelectLayer = viewModel::selectLayer,
                        onAddLayer = viewModel::addLayer,
                        onDeleteLayer = viewModel::deleteLayer,
                        onToggleVisibility = viewModel::toggleLayerVisibility,
                        onToggleLock = viewModel::toggleLayerLock,
                        onCycleParent = viewModel::cycleLayerParent,
                        onOpenExpressionEditor = { layerId ->
                            compactLayersSheetOpen = false
                            viewModel.openExpressionEditor(layerId)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp)
                    )
                }
            }
        }
    }

    // JS Expression Editor Bottom Sheet
    val exprLayer = state.expressionEditorLayer
    if (exprLayer != null) {
        ExpressionEditorSheet(
            layer = exprLayer,
            draftCode = state.expressionDraftText,
            result = state.expressionDraftResult,
            onDraftChange = viewModel::updateExpressionDraft,
            onApply = { viewModel.applyExpression() },
            onSimulateError = viewModel::simulateExpressionError,
            onTestTimeout = viewModel::simulateExpressionTimeout,
            onDismiss = viewModel::dismissExpressionEditor
        )
    }

    // Export Video Dialog (MediaCodec H.264 MP4)
    if (state.showExportDialog) {
        ExportVideoDialog(
            scene = state.scene,
            progress = state.exportProgress,
            onStartExport = viewModel::startExport,
            onDismiss = viewModel::dismissExportDialog
        )
    }
}
