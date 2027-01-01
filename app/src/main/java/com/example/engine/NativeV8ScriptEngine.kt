package com.example.engine

/**
 * Native V8 [ScriptEngine] implementation backed by `libscript_v8.so` (C++ NDK).
 *
 * When built via GitHub Actions (`-PenableNativeV8=true`), `libscript_v8.so` is bundled
 * for `arm64-v8a` with 16 KB page alignment and [ScriptEngineFactory.create] automatically
 * activates this V8 runtime. Inside Google AI Studio Build mode (no NDK/C++ toolchain),
 * [isAvailable] evaluates to `false` and [ScriptEngineFactory] falls back cleanly to
 * [KotlinFallbackScriptEngine].
 */
class NativeV8ScriptEngine : ScriptEngine {

    override val backendName: String = "V8 Native (arm64-v8a)"

    override fun init(sceneWidth: Int, sceneHeight: Int, fps: Int, nodeCount: Int) {
        nativeInit(sceneWidth, sceneHeight, fps, nodeCount)
    }

    override fun compileLayerScript(layerIndex: Int, layerId: String, jsSource: String): ScriptResult {
        val code = nativeCompileLayer(layerIndex, layerId, jsSource)
        return mapStatus(code, fallbackLayerId = layerId, timeoutMs = 16L)
    }

    override fun evaluateFrame(
        frameIndex: Int,
        timeSec: Double,
        outTransformBuffer: FloatArray,
        timeoutMs: Long
    ): ScriptResult {
        val code = nativeEvaluateFrame(frameIndex, timeSec, outTransformBuffer, timeoutMs)
        return mapStatus(code, fallbackLayerId = null, timeoutMs = timeoutMs)
    }

    override fun runMacro(jsSource: String, timeoutMs: Long): ScriptResult {
        val code = nativeRunMacro(jsSource, timeoutMs)
        return mapStatus(code, fallbackLayerId = null, timeoutMs = timeoutMs)
    }

    override fun release() {
        nativeRelease()
    }

    private fun mapStatus(code: Int, fallbackLayerId: String?, timeoutMs: Long): ScriptResult =
        when (code) {
            STATUS_OK -> ScriptResult.Ok
            STATUS_TIMEOUT -> ScriptResult.Timeout(
                layerId = nativeLastErrorLayerId().ifEmpty { fallbackLayerId },
                timeoutMs = timeoutMs
            )
            else -> ScriptResult.Error(
                layerId = nativeLastErrorLayerId().ifEmpty { fallbackLayerId },
                message = nativeLastErrorMessage().ifEmpty { "JavaScript runtime error" },
                line = nativeLastErrorLine()
            )
        }

    // JNI declarations mapped 1:1 to app/src/main/cpp/script_v8.cpp
    private external fun nativeInit(width: Int, height: Int, fps: Int, nodeCount: Int): Int
    private external fun nativeCompileLayer(layerIndex: Int, layerId: String, jsSource: String): Int
    private external fun nativeEvaluateFrame(
        frameIndex: Int,
        timeSec: Double,
        transformBuffer: FloatArray,
        timeoutMs: Long
    ): Int
    private external fun nativeRunMacro(jsSource: String, timeoutMs: Long): Int
    private external fun nativeRelease()
    private external fun nativeLastErrorMessage(): String
    private external fun nativeLastErrorLayerId(): String
    private external fun nativeLastErrorLine(): Int

    companion object {
        private const val STATUS_OK = 0
        private const val STATUS_ERROR = 1
        private const val STATUS_TIMEOUT = 2

        val isAvailable: Boolean by lazy {
            runCatching {
                System.loadLibrary("script_v8")
                true
            }.getOrDefault(false)
        }
    }
}

/**
 * Selects the embedded V8 runtime whenever `libscript_v8.so` is bundled in the APK
 * (GitHub Actions build), or gracefully falls back to [KotlinFallbackScriptEngine]
 * inside Google AI Studio Build mode.
 */
object ScriptEngineFactory {
    fun create(): ScriptEngine =
        if (NativeV8ScriptEngine.isAvailable) {
            NativeV8ScriptEngine()
        } else {
            KotlinFallbackScriptEngine()
        }
}
