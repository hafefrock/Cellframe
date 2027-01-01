package com.example.engine

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Bridge contract for the memory-safe Rust core engine (`libanim_engine.so`).
 *
 * Hybrid architecture:
 *  - Rust (`engine_rust/` -> `libanim_engine.so`): scene transform math, 2-bone IK solver,
 *    sparse 256x256 tile raster cache, and SVG command helpers.
 *  - C++ (`app/src/main/cpp/` -> `libscript_v8.so`): thin V8 Isolate scripting wrapper.
 *  - Kotlin / Jetpack Compose: UI, timeline, gestures, and Skia viewport / MediaCodec export.
 */
interface AnimationCoreEngine {
    val backendName: String

    fun solveTwoBoneIk(
        rootX: Float,
        rootY: Float,
        targetX: Float,
        targetY: Float,
        lenA: Float,
        lenB: Float,
        bendDir: Float = 1f,
        outAnglesDeg: FloatArray
    ): Boolean

    fun countSvgCommands(pathData: String): Int

    fun tileCacheCount(): Int

    fun clearTileCache()
}

/**
 * JNI wrapper calling `libanim_engine.so` (built by `cargo-ndk` in GitHub Actions
 * for both `arm64-v8a` and `armeabi-v7a`).
 */
class NativeRustCoreEngine : AnimationCoreEngine {

    override val backendName: String = "Rust Core (ARM)"

    override fun solveTwoBoneIk(
        rootX: Float,
        rootY: Float,
        targetX: Float,
        targetY: Float,
        lenA: Float,
        lenB: Float,
        bendDir: Float,
        outAnglesDeg: FloatArray
    ): Boolean {
        if (outAnglesDeg.size < 2) return false
        return nativeSolveTwoBoneIk(rootX, rootY, targetX, targetY, lenA, lenB, bendDir, outAnglesDeg) == 0
    }

    override fun countSvgCommands(pathData: String): Int =
        nativeCountSvgCommands(pathData)

    override fun tileCacheCount(): Int =
        nativeTileCacheCount()

    override fun clearTileCache() {
        nativeTileCacheClear()
    }

    companion object {
        val isAvailable: Boolean by lazy {
            runCatching {
                System.loadLibrary("anim_engine")
                true
            }.getOrDefault(false)
        }

        @JvmStatic
        private external fun nativeTransformStride(): Int

        @JvmStatic
        private external fun nativeSolveTwoBoneIk(
            rootX: Float,
            rootY: Float,
            targetX: Float,
            targetY: Float,
            lenA: Float,
            lenB: Float,
            bendDir: Float,
            outAnglesDeg: FloatArray
        ): Int

        @JvmStatic
        private external fun nativeLerpTransform(
            aBuf: FloatArray,
            bBuf: FloatArray,
            rawT: Float,
            easing: Int,
            outBuf: FloatArray
        ): Int

        @JvmStatic
        private external fun nativeCountSvgCommands(pathData: String): Int

        @JvmStatic
        private external fun nativeTileCacheCount(): Int

        @JvmStatic
        private external fun nativeTileCacheClear()
    }
}

/**
 * Pure-Kotlin fallback matching [NativeRustCoreEngine] inside Google AI Studio Build mode.
 */
class KotlinFallbackCoreEngine : AnimationCoreEngine {

    override val backendName: String = "Kotlin Core Fallback"

    override fun solveTwoBoneIk(
        rootX: Float,
        rootY: Float,
        targetX: Float,
        targetY: Float,
        lenA: Float,
        lenB: Float,
        bendDir: Float,
        outAnglesDeg: FloatArray
    ): Boolean {
        if (outAnglesDeg.size < 2) return false
        val a = lenA.coerceAtLeast(0.001f)
        val b = lenB.coerceAtLeast(0.001f)
        val dx = targetX - rootX
        val dy = targetY - rootY
        val rawDist = sqrt(dx * dx + dy * dy)
        val d = rawDist.coerceIn(abs(a - b) + 0.001f, a + b - 0.001f)
        val dir = if (bendDir >= 0f) 1f else -1f
        val cosA = ((a * a + d * d - b * b) / (2f * a * d)).coerceIn(-1f, 1f)
        val cosB = ((a * a + b * b - d * d) / (2f * a * b)).coerceIn(-1f, 1f)
        val baseAngle = atan2(dy, dx)
        outAnglesDeg[0] = ((baseAngle - dir * acos(cosA)) * (180.0 / PI)).toFloat()
        outAnglesDeg[1] = ((dir * (PI.toFloat() - acos(cosB))) * (180.0 / PI)).toFloat()
        return true
    }

    override fun countSvgCommands(pathData: String): Int =
        pathData.count { it in "MmLlHhVvCcSsQqTtZz" }

    override fun tileCacheCount(): Int = 0

    override fun clearTileCache() = Unit
}

object AnimationCoreFactory {
    fun create(): AnimationCoreEngine =
        if (NativeRustCoreEngine.isAvailable) {
            NativeRustCoreEngine()
        } else {
            KotlinFallbackCoreEngine()
        }
}
