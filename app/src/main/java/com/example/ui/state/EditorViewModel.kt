package com.example.ui.state

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.engine.CelFrame
import com.example.engine.DemoSceneFactory
import com.example.engine.EasingType
import com.example.engine.EditorTool
import com.example.engine.Keyframe
import com.example.engine.KeyframeInterpolator
import com.example.engine.LayerData
import com.example.engine.ScriptEngineFactory
import com.example.engine.LayerType
import com.example.engine.RasterStrokeData
import com.example.engine.SceneData
import com.example.engine.ScriptEngine
import com.example.engine.ScriptResult
import com.example.engine.Transform2D
import com.example.engine.TransformLayout
import com.example.engine.VectorShapeData
import com.example.export.ExportConfig
import com.example.export.ExportProgress
import com.example.export.VideoExporter
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

data class EditorUiState(
    val scene: SceneData,
    val currentFrame: Int = 4,
    val isPlaying: Boolean = false,
    val activeTool: EditorTool = EditorTool.BRUSH,
    val selectedLayerId: String? = "ras_sketch",
    val brushColorArgb: Long = 0xFFFF6B4AL,
    val brushSize: Float = 16f,
    val vectorShapePreset: Int = 0,
    val transformBuffer: FloatArray,
    val transformRevision: Int = 0,
    val layerScriptStatuses: Map<String, ScriptResult> = emptyMap(),
    val expressionEditorLayerId: String? = null,
    val expressionDraftText: String = "",
    val expressionDraftResult: ScriptResult? = null,
    val showExportDialog: Boolean = false,
    val exportProgress: ExportProgress = ExportProgress(),
    val layersPanelOpen: Boolean = true,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val backendLabel: String = "",
    val statusNotice: String? = null
) {
    val selectedLayer: LayerData?
        get() = scene.layers.firstOrNull { it.id == selectedLayerId }

    val expressionEditorLayer: LayerData?
        get() = scene.layers.firstOrNull { it.id == expressionEditorLayerId }
}

/**
 * Single source of truth for the CelFrame 2D animation studio.
 *
 * Hybrid workflow note:
 * To switch from the pure-Kotlin AI Studio fallback to your C++ / V8 NDK runtime
 * in GitHub Actions, replace `KotlinFallbackScriptEngine()` below with `NativeV8ScriptEngine()`.
 * Zero changes are required in any Composable screen.
 */
class EditorViewModel(
    application: Application
) : AndroidViewModel(application) {

    // Automatically selects NativeV8ScriptEngine (C++/NDK) when libscript_v8.so is bundled
    // via GitHub Actions (-PenableNativeV8=true), or KotlinFallbackScriptEngine in AI Studio.
    private val scriptEngine: ScriptEngine = ScriptEngineFactory.create()
    private val videoExporter = VideoExporter(application.applicationContext)

    private val undoStack = ArrayDeque<SceneData>()
    private val redoStack = ArrayDeque<SceneData>()
    private var playbackJob: Job? = null
    private var exportJob: Job? = null
    private var transformBuffer: FloatArray

    private val _uiState: MutableStateFlow<EditorUiState>
    val uiState: StateFlow<EditorUiState>

    init {
        val initialScene = DemoSceneFactory.createStarterScene()
        transformBuffer = initialScene.allocateTransformBuffer()
        _uiState = MutableStateFlow(
            EditorUiState(
                scene = initialScene,
                currentFrame = 4,
                selectedLayerId = "ras_sketch",
                transformBuffer = transformBuffer,
                backendLabel = scriptEngine.backendName
            )
        )
        uiState = _uiState.asStateFlow()
        initAndCompileScene(initialScene, frame = 4)
    }

    private fun initAndCompileScene(scene: SceneData, frame: Int) {
        if (transformBuffer.size != scene.layers.size * TransformLayout.STRIDE) {
            transformBuffer = scene.allocateTransformBuffer()
        }
        scriptEngine.init(scene.width, scene.height, scene.fps, scene.layers.size)
        val statuses = mutableMapOf<String, ScriptResult>()
        scene.layers.forEachIndexed { idx, layer ->
            val result = scriptEngine.compileLayerScript(idx, layer.id, layer.expressionScript)
            statuses[layer.id] = result
        }
        evaluateBufferForFrame(scene, frame, statuses)
    }

    private fun evaluateBufferForFrame(
        scene: SceneData,
        frameIndex: Int,
        knownCompileStatuses: Map<String, ScriptResult>? = null
    ) {
        if (transformBuffer.size != scene.layers.size * TransformLayout.STRIDE) {
            transformBuffer = scene.allocateTransformBuffer()
        }
        // Step 1: Keyframe interpolation fills flat FloatArray base values
        KeyframeInterpolator.evaluateSceneInto(scene, frameIndex, transformBuffer)

        // Step 2: ScriptEngine evaluates JS expressions directly over FloatArray
        val timeSec = frameIndex.toDouble() / scene.fps.coerceAtLeast(1).toDouble()
        val evalResult = scriptEngine.evaluateFrame(
            frameIndex = frameIndex,
            timeSec = timeSec,
            outTransformBuffer = transformBuffer,
            timeoutMs = 16L
        )

        _uiState.update { state ->
            val merged = (knownCompileStatuses ?: state.layerScriptStatuses).toMutableMap()
            when (evalResult) {
                is ScriptResult.Ok -> { /* keep compile statuses */ }
                is ScriptResult.Error -> evalResult.layerId?.let { merged[it] = evalResult }
                is ScriptResult.Timeout -> evalResult.layerId?.let { merged[it] = evalResult }
            }
            state.copy(
                scene = scene,
                currentFrame = frameIndex,
                transformBuffer = transformBuffer,
                transformRevision = state.transformRevision + 1,
                layerScriptStatuses = merged,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty()
            )
        }
    }

    private fun pushUndoSnapshot(current: SceneData) {
        undoStack.addLast(current)
        if (undoStack.size > MAX_UNDO_STEPS) {
            undoStack.removeFirst()
        }
        redoStack.clear()
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(_uiState.value.scene)
        initAndCompileScene(prev, _uiState.value.currentFrame.coerceIn(0, prev.totalFrames - 1))
        showNotice("Undo")
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(_uiState.value.scene)
        initAndCompileScene(next, _uiState.value.currentFrame.coerceIn(0, next.totalFrames - 1))
        showNotice("Redo")
    }

    // --- Playback & Timeline ---

    fun togglePlayback() {
        if (_uiState.value.isPlaying) {
            stopPlayback()
        } else {
            startPlayback()
        }
    }

    private fun startPlayback() {
        playbackJob?.cancel()
        _uiState.update { it.copy(isPlaying = true) }
        playbackJob = viewModelScope.launch {
            while (isActive) {
                val state = _uiState.value
                val fps = state.scene.fps.coerceIn(1, 60)
                val frameDelayMs = (1000L / fps).coerceAtLeast(16L)
                val nextFrame = (state.currentFrame + 1) % state.scene.totalFrames.coerceAtLeast(1)
                evaluateBufferForFrame(state.scene, nextFrame)
                delay(frameDelayMs)
            }
        }
    }

    fun stopPlayback() {
        playbackJob?.cancel()
        playbackJob = null
        _uiState.update { it.copy(isPlaying = false) }
    }

    fun seekFrame(frameIndex: Int) {
        val state = _uiState.value
        val clamped = frameIndex.coerceIn(0, (state.scene.totalFrames - 1).coerceAtLeast(0))
        if (clamped == state.currentFrame) return
        evaluateBufferForFrame(state.scene, clamped)
    }

    fun stepFrame(delta: Int) {
        stopPlayback()
        val state = _uiState.value
        val next = (state.currentFrame + delta).coerceIn(0, (state.scene.totalFrames - 1).coerceAtLeast(0))
        evaluateBufferForFrame(state.scene, next)
    }

    // --- Tools & Brush ---

    fun selectTool(tool: EditorTool) {
        _uiState.update { it.copy(activeTool = tool) }
    }

    fun setBrushColor(colorArgb: Long) {
        _uiState.update { it.copy(brushColorArgb = colorArgb) }
    }

    fun setBrushSize(size: Float) {
        _uiState.update { it.copy(brushSize = size.coerceIn(4f, 64f)) }
    }

    fun cycleVectorPreset() {
        _uiState.update { it.copy(vectorShapePreset = (it.vectorShapePreset + 1) % 3) }
    }

    fun toggleOnionSkin() {
        val scene = _uiState.value.scene
        val updated = scene.copy(onionSkinEnabled = !scene.onionSkinEnabled)
        _uiState.update { it.copy(scene = updated, transformRevision = it.transformRevision + 1) }
    }

    fun toggleLayersPanel() {
        _uiState.update { it.copy(layersPanelOpen = !it.layersPanelOpen) }
    }

    fun setLayersPanelOpen(open: Boolean) {
        _uiState.update { it.copy(layersPanelOpen = open) }
    }

    // --- Canvas Interactions ---

    fun addRasterStroke(points: FloatArray, isEraser: Boolean) {
        if (points.size < 3) return
        val state = _uiState.value
        val targetLayer = resolveEditableLayer(state, preferredType = LayerType.RASTER) ?: run {
            showNotice("Select or add an unlocked Raster layer to draw")
            return
        }

        pushUndoSnapshot(state.scene)
        val stroke = RasterStrokeData(
            id = UUID.randomUUID().toString(),
            points = points,
            colorArgb = state.brushColorArgb,
            baseWidth = if (isEraser) state.brushSize * 2.2f else state.brushSize,
            isEraser = isEraser
        )
        val frame = state.currentFrame
        val updatedLayers = state.scene.layers.map { layer ->
            if (layer.id != targetLayer.id) layer
            else {
                val existingCel = layer.celAtFrame(frame)
                val updatedCels = if (existingCel != null) {
                    layer.cels.map { cel ->
                        if (cel.id == existingCel.id) cel.copy(strokes = cel.strokes + stroke) else cel
                    }
                } else {
                    (layer.cels + CelFrame(
                        id = "cel_${UUID.randomUUID()}",
                        startFrame = frame,
                        durationFrames = 2,
                        strokes = listOf(stroke)
                    )).sortedBy { it.startFrame }
                }
                layer.copy(cels = updatedCels)
            }
        }

        val updatedScene = state.scene.copy(layers = updatedLayers)
        _uiState.update { it.copy(selectedLayerId = targetLayer.id) }
        evaluateBufferForFrame(updatedScene, frame)
    }

    fun addVectorShapeAt(x: Float, y: Float) {
        val state = _uiState.value
        val targetLayer = resolveEditableLayer(state, preferredType = LayerType.VECTOR) ?: run {
            showNotice("Select or add an unlocked Vector layer")
            return
        }

        pushUndoSnapshot(state.scene)
        val shape = VectorShapeData(
            id = "vec_${UUID.randomUUID()}",
            pathData = DemoSceneFactory.presetVectorPath(state.vectorShapePreset, x, y, radius = 92f),
            fillColorArgb = state.brushColorArgb,
            strokeColorArgb = 0xFFF1F5F9L,
            strokeWidth = 5f
        )
        val frame = state.currentFrame
        val updatedLayers = state.scene.layers.map { layer ->
            if (layer.id != targetLayer.id) layer
            else {
                val existingCel = layer.celAtFrame(frame)
                val updatedCels = if (existingCel != null) {
                    layer.cels.map { cel ->
                        if (cel.id == existingCel.id) cel.copy(shapes = cel.shapes + shape) else cel
                    }
                } else {
                    (layer.cels + CelFrame(
                        id = "cel_${UUID.randomUUID()}",
                        startFrame = frame,
                        durationFrames = 12,
                        shapes = listOf(shape)
                    )).sortedBy { it.startFrame }
                }
                layer.copy(cels = updatedCels)
            }
        }

        val updatedScene = state.scene.copy(layers = updatedLayers)
        _uiState.update { it.copy(selectedLayerId = targetLayer.id) }
        evaluateBufferForFrame(updatedScene, frame)
        showNotice("Vector shape added")
    }

    fun moveSelectedLayer(dx: Float, dy: Float, recordUndo: Boolean = false) {
        val state = _uiState.value
        val layer = state.selectedLayer ?: return
        if (layer.isLocked) return

        val idx = state.scene.layerIndexById(layer.id)
        if (idx < 0) return

        if (recordUndo) pushUndoSnapshot(state.scene)

        val frame = state.currentFrame
        val current = KeyframeInterpolator.evaluateLayer(layer, frame)
        val updatedT = current.copy(tx = current.tx + dx, ty = current.ty + dy)
        updateLayerKeyframeAt(layer.id, frame, updatedT)
    }

    fun setSelectedLayerPivot(x: Float, y: Float, recordUndo: Boolean = false) {
        val state = _uiState.value
        val layer = state.selectedLayer ?: return
        if (layer.isLocked) return

        if (recordUndo) pushUndoSnapshot(state.scene)

        val frame = state.currentFrame
        val current = KeyframeInterpolator.evaluateLayer(layer, frame)
        val updatedT = current.copy(pivotX = x, pivotY = y)
        updateLayerKeyframeAt(layer.id, frame, updatedT)
    }

    private fun updateLayerKeyframeAt(layerId: String, frame: Int, transform: Transform2D) {
        val state = _uiState.value
        val updatedLayers = state.scene.layers.map { layer ->
            if (layer.id != layerId) layer
            else {
                val existing = layer.keyframes.firstOrNull { it.frameIndex == frame }
                val newKeys = if (existing != null) {
                    layer.keyframes.map { kf ->
                        if (kf.frameIndex == frame) kf.copy(transform = transform) else kf
                    }
                } else {
                    (layer.keyframes + Keyframe(frame, transform, EasingType.EASE_IN_OUT))
                        .sortedBy { it.frameIndex }
                }
                layer.copy(keyframes = newKeys)
            }
        }
        evaluateBufferForFrame(state.scene.copy(layers = updatedLayers), frame)
    }

    private fun resolveEditableLayer(state: EditorUiState, preferredType: LayerType): LayerData? {
        val current = state.selectedLayer
        if (current != null && !current.isLocked && current.type == preferredType) return current
        return state.scene.layers.lastOrNull { it.type == preferredType && !it.isLocked && it.isVisible }
    }

    // --- Layer Management ---

    fun selectLayer(layerId: String) {
        _uiState.update { it.copy(selectedLayerId = layerId, transformRevision = it.transformRevision + 1) }
    }

    fun addLayer(type: LayerType) {
        val state = _uiState.value
        pushUndoSnapshot(state.scene)
        val count = state.scene.layers.count { it.type == type } + 1
        val color = when (type) {
            LayerType.RASTER -> 0xFF2DD4BFL
            LayerType.VECTOR -> 0xFFFFB347L
            LayerType.BONE -> 0xFFA78BFA.toLong()
            LayerType.CAMERA -> 0xFF38BDF8L
        }
        val newLayer = LayerData(
            id = "${type.name.lowercase()}_${UUID.randomUUID().toString().take(6)}",
            name = "${type.name.lowercase().replaceFirstChar { it.uppercase() }} $count",
            type = type,
            colorTagArgb = color,
            keyframes = listOf(
                Keyframe(
                    frameIndex = 0,
                    transform = Transform2D(pivotX = state.scene.width / 2f, pivotY = state.scene.height / 2f)
                )
            ),
            cels = if (type == LayerType.RASTER || type == LayerType.VECTOR) {
                listOf(CelFrame(id = "cel_${UUID.randomUUID()}", startFrame = state.currentFrame, durationFrames = 2))
            } else emptyList()
        )
        val updatedScene = state.scene.copy(layers = state.scene.layers + newLayer)
        _uiState.update { it.copy(selectedLayerId = newLayer.id) }
        initAndCompileScene(updatedScene, state.currentFrame)
        showNotice("Added ${newLayer.name}")
    }

    fun deleteLayer(layerId: String) {
        val state = _uiState.value
        if (state.scene.layers.size <= 1) {
            showNotice("Scene needs at least one layer")
            return
        }
        pushUndoSnapshot(state.scene)
        val remaining = state.scene.layers
            .filterNot { it.id == layerId }
            .map { if (it.parentId == layerId) it.copy(parentId = null) else it }
        val updatedScene = state.scene.copy(layers = remaining)
        val newSelected = if (state.selectedLayerId == layerId) remaining.lastOrNull()?.id else state.selectedLayerId
        _uiState.update { it.copy(selectedLayerId = newSelected) }
        initAndCompileScene(updatedScene, state.currentFrame)
    }

    fun toggleLayerVisibility(layerId: String) {
        val state = _uiState.value
        val updated = state.scene.layers.map {
            if (it.id == layerId) it.copy(isVisible = !it.isVisible) else it
        }
        _uiState.update {
            it.copy(scene = state.scene.copy(layers = updated), transformRevision = it.transformRevision + 1)
        }
    }

    fun toggleLayerLock(layerId: String) {
        val state = _uiState.value
        val updated = state.scene.layers.map {
            if (it.id == layerId) it.copy(isLocked = !it.isLocked) else it
        }
        _uiState.update { it.copy(scene = state.scene.copy(layers = updated)) }
    }

    fun cycleLayerParent(layerId: String) {
        val state = _uiState.value
        val layer = state.scene.layers.firstOrNull { it.id == layerId } ?: return
        val candidates: List<String?> = listOf(null) + state.scene.layers
            .filter { it.id != layerId && (it.type == LayerType.BONE || it.type == LayerType.VECTOR) }
            .filterNot { KeyframeInterpolator.hasCycle(state.scene.layers, layerId, it.id) }
            .map { it.id }
        val curIdx = candidates.indexOf(layer.parentId)
        val nextParent = candidates[(curIdx + 1) % candidates.size]
        pushUndoSnapshot(state.scene)
        val updated = state.scene.layers.map {
            if (it.id == layerId) it.copy(parentId = nextParent) else it
        }
        evaluateBufferForFrame(state.scene.copy(layers = updated), state.currentFrame)
    }

    // --- Cel / Keyframe Timeline Actions ---

    fun addBlankCel() {
        val state = _uiState.value
        val layer = state.selectedLayer ?: return
        if (layer.type == LayerType.BONE || layer.type == LayerType.CAMERA) {
            showNotice("Use Keyframe on ${layer.type.name} layers")
            return
        }
        pushUndoSnapshot(state.scene)
        val frame = state.currentFrame
        val newCel = CelFrame(
            id = "cel_${UUID.randomUUID()}",
            startFrame = frame,
            durationFrames = 2
        )
        val adjusted = layer.cels.mapNotNull { cel ->
            if (cel.containsFrame(frame)) {
                val leftDur = frame - cel.startFrame
                if (leftDur > 0) cel.copy(durationFrames = leftDur) else null
            } else cel
        } + newCel
        val updatedLayers = state.scene.layers.map {
            if (it.id == layer.id) it.copy(cels = adjusted.sortedBy { c -> c.startFrame }) else it
        }
        evaluateBufferForFrame(state.scene.copy(layers = updatedLayers), frame)
        showNotice("Blank cel at F${frame + 1}")
    }

    fun duplicateCurrentCel() {
        val state = _uiState.value
        val layer = state.selectedLayer ?: return
        val sourceCel = layer.celAtFrame(state.currentFrame) ?: run {
            showNotice("No cel to duplicate here")
            return
        }
        pushUndoSnapshot(state.scene)
        val insertAt = sourceCel.endFrameExclusive.coerceAtMost(state.scene.totalFrames - 1)
        val dupCel = sourceCel.copy(
            id = "cel_${UUID.randomUUID()}",
            startFrame = insertAt,
            durationFrames = sourceCel.durationFrames
        )
        val updatedLayers = state.scene.layers.map {
            if (it.id == layer.id) it.copy(cels = (it.cels + dupCel).sortedBy { c -> c.startFrame }) else it
        }
        evaluateBufferForFrame(state.scene.copy(layers = updatedLayers), insertAt)
        showNotice("Duplicated cel to F${insertAt + 1}")
    }

    fun clearCurrentCel() {
        val state = _uiState.value
        val layer = state.selectedLayer ?: return
        val cel = layer.celAtFrame(state.currentFrame) ?: return
        pushUndoSnapshot(state.scene)
        val updatedLayers = state.scene.layers.map {
            if (it.id != layer.id) it
            else it.copy(cels = it.cels.map { c -> if (c.id == cel.id) c.copy(strokes = emptyList(), shapes = emptyList()) else c })
        }
        evaluateBufferForFrame(state.scene.copy(layers = updatedLayers), state.currentFrame)
        showNotice("Cleared cel")
    }

    fun toggleKeyframeAtCurrentFrame() {
        val state = _uiState.value
        val layer = state.selectedLayer ?: return
        pushUndoSnapshot(state.scene)
        val frame = state.currentFrame
        val exists = layer.hasKeyframeAt(frame)
        val updatedKeys = if (exists) {
            layer.keyframes.filterNot { it.frameIndex == frame }
        } else {
            val evaluated = KeyframeInterpolator.evaluateLayer(layer, frame)
            (layer.keyframes + Keyframe(frame, evaluated, EasingType.EASE_IN_OUT)).sortedBy { it.frameIndex }
        }
        val updatedLayers = state.scene.layers.map {
            if (it.id == layer.id) it.copy(keyframes = updatedKeys) else it
        }
        evaluateBufferForFrame(state.scene.copy(layers = updatedLayers), frame)
        showNotice(if (exists) "Removed keyframe" else "Added keyframe at F${frame + 1}")
    }

    // --- JS Expression Editor ---

    fun openExpressionEditor(layerId: String) {
        val state = _uiState.value
        val layer = state.scene.layers.firstOrNull { it.id == layerId } ?: return
        _uiState.update {
            it.copy(
                selectedLayerId = layerId,
                expressionEditorLayerId = layerId,
                expressionDraftText = layer.expressionScript,
                expressionDraftResult = state.layerScriptStatuses[layerId] ?: ScriptResult.Ok
            )
        }
    }

    fun updateExpressionDraft(text: String) {
        _uiState.update { it.copy(expressionDraftText = text) }
    }

    fun dismissExpressionEditor() {
        _uiState.update { it.copy(expressionEditorLayerId = null, expressionDraftResult = null) }
    }

    fun applyExpression(jsSource: String? = null) {
        val state = _uiState.value
        val layer = state.expressionEditorLayer ?: return
        val code = jsSource ?: state.expressionDraftText
        val layerIdx = state.scene.layerIndexById(layer.id)
        if (layerIdx < 0) return

        pushUndoSnapshot(state.scene)
        val compileResult = scriptEngine.compileLayerScript(layerIdx, layer.id, code)

        // Update scene script text regardless so user can fix errors in place
        val updatedLayers = state.scene.layers.map {
            if (it.id == layer.id) it.copy(expressionScript = code) else it
        }
        val updatedScene = state.scene.copy(layers = updatedLayers)
        val statuses = state.layerScriptStatuses.toMutableMap()

        if (compileResult is ScriptResult.Ok) {
            KeyframeInterpolator.evaluateSceneInto(updatedScene, state.currentFrame, transformBuffer)
            val timeSec = state.currentFrame.toDouble() / updatedScene.fps.coerceAtLeast(1).toDouble()
            val runtimeResult = scriptEngine.evaluateFrame(state.currentFrame, timeSec, transformBuffer, timeoutMs = 16L)
            val finalResult = if (runtimeResult is ScriptResult.Ok) {
                ScriptResult.Ok
            } else {
                runtimeResult
            }
            statuses[layer.id] = finalResult
            _uiState.update {
                it.copy(
                    scene = updatedScene,
                    expressionDraftText = code,
                    expressionDraftResult = finalResult,
                    layerScriptStatuses = statuses,
                    transformBuffer = transformBuffer,
                    transformRevision = it.transformRevision + 1
                )
            }
        } else {
            statuses[layer.id] = compileResult
            _uiState.update {
                it.copy(
                    scene = updatedScene,
                    expressionDraftText = code,
                    expressionDraftResult = compileResult,
                    layerScriptStatuses = statuses
                )
            }
        }
    }

    fun simulateExpressionError() {
        applyExpression("tx = Math.unknownFn(time) * 80;\nrotationDeg = invalidToken;")
    }

    fun simulateExpressionTimeout() {
        applyExpression("while (true) { tx += 1; }")
    }

    // --- Export MP4 ---

    fun openExportDialog() {
        stopPlayback()
        _uiState.update {
            it.copy(
                showExportDialog = true,
                exportProgress = ExportProgress()
            )
        }
    }

    fun dismissExportDialog() {
        exportJob?.cancel()
        _uiState.update {
            it.copy(
                showExportDialog = false,
                exportProgress = ExportProgress()
            )
        }
    }

    fun startExport(config: ExportConfig) {
        exportJob?.cancel()
        val state = _uiState.value
        _uiState.update {
            it.copy(
                exportProgress = ExportProgress(
                    isExporting = true,
                    currentFrame = 0,
                    totalFrames = (config.endFrame - config.startFrame + 1).coerceAtLeast(1),
                    fraction = 0f
                )
            )
        }
        exportJob = viewModelScope.launch {
            val result = videoExporter.exportToMp4(
                scene = state.scene,
                scriptEngine = scriptEngine,
                config = config,
                onProgress = { progress ->
                    _uiState.update { it.copy(exportProgress = progress) }
                }
            )
            // Restore viewport transform buffer for current frame after offscreen export
            evaluateBufferForFrame(_uiState.value.scene, _uiState.value.currentFrame)
            _uiState.update { it.copy(exportProgress = result) }
        }
    }

    fun clearStatusNotice() {
        _uiState.update { it.copy(statusNotice = null) }
    }

    private fun showNotice(msg: String) {
        _uiState.update { it.copy(statusNotice = msg) }
    }

    override fun onCleared() {
        playbackJob?.cancel()
        exportJob?.cancel()
        scriptEngine.release()
        super.onCleared()
    }

    companion object {
        private const val MAX_UNDO_STEPS = 40
    }
}
