package com.example.engine

/**
 * Execution outcome returned by any [ScriptEngine] implementation.
 * Both [KotlinFallbackScriptEngine] and a future C++ / V8 JNI engine emit
 * these exact states so the UI expression editor never needs to change.
 */
sealed class ScriptResult {
    data object Ok : ScriptResult()

    data class Error(
        val layerId: String?,
        val message: String,
        val line: Int = -1
    ) : ScriptResult()

    data class Timeout(
        val layerId: String?,
        val timeoutMs: Long
    ) : ScriptResult()
}

/**
 * Boundary interface between Jetpack Compose / ViewModel and the JS scripting runtime.
 *
 * Hybrid workflow swap point:
 *  - In Google AI Studio Build mode: bound to [KotlinFallbackScriptEngine] (pure Kotlin, no NDK).
 *  - After exporting to GitHub Actions: replace with `NativeV8ScriptEngine` calling `libscript_v8.so`
 *    via JNI and exposing `outTransformBuffer` as a zero-copy V8 Float32Array.
 */
interface ScriptEngine {
    /** Human-readable backend label for studio telemetry badge. */
    val backendName: String

    /** Called once when a scene opens or node count changes. */
    fun init(sceneWidth: Int, sceneHeight: Int, fps: Int, nodeCount: Int)

    /**
     * Compiles and caches the expression script for one layer or bone node.
     * On V8 C++ this compiles once on the dedicated script thread instead of per-frame.
     */
    fun compileLayerScript(layerIndex: Int, layerId: String, jsSource: String): ScriptResult

    /**
     * Evaluates all compiled layer expressions at [frameIndex] / [timeSec].
     * Implementations write transformed values directly into [outTransformBuffer]
     * using [TransformLayout] stride 8.
     */
    fun evaluateFrame(
        frameIndex: Int,
        timeSec: Double,
        outTransformBuffer: FloatArray,
        timeoutMs: Long = 16L
    ): ScriptResult

    /** Executes a one-shot plugin/macro script (e.g., auto-rigging or batch keyframes). */
    fun runMacro(jsSource: String, timeoutMs: Long = 2000L): ScriptResult

    /** Releases native isolate / script resources. Called from ViewModel.onCleared(). */
    fun release()
}
