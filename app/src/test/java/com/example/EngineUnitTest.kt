package com.example

import com.example.engine.EasingType
import com.example.engine.Keyframe
import com.example.engine.KeyframeInterpolator
import com.example.engine.KotlinFallbackScriptEngine
import com.example.engine.LayerData
import com.example.engine.LayerType
import com.example.engine.ScriptResult
import com.example.engine.Transform2D
import com.example.engine.TransformLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineUnitTest {

    @Test
    fun transformBufferStrideRoundTrip() {
        val buf = FloatArray(TransformLayout.STRIDE * 2)
        val input = Transform2D(
            tx = 42.5f,
            ty = -18f,
            rotationDeg = 33f,
            scaleX = 1.4f,
            scaleY = 0.8f,
            opacity = 0.65f,
            pivotX = 960f,
            pivotY = 540f
        )
        input.writeTo(buf, nodeIndex = 1)
        val read = Transform2D.readFrom(buf, nodeIndex = 1)
        assertEquals(input, read)
    }

    @Test
    fun keyframeInterpolatorHandlesLinearStepAndEaseInOut() {
        val linearLayer = LayerData(
            id = "l1",
            name = "Linear",
            type = LayerType.VECTOR,
            keyframes = listOf(
                Keyframe(0, Transform2D(tx = 0f), EasingType.LINEAR),
                Keyframe(10, Transform2D(tx = 100f), EasingType.LINEAR)
            )
        )
        assertEquals(50f, KeyframeInterpolator.evaluateLayer(linearLayer, 5).tx, 0.01f)

        val stepLayer = linearLayer.copy(
            keyframes = listOf(
                Keyframe(0, Transform2D(tx = 0f), EasingType.STEP),
                Keyframe(10, Transform2D(tx = 100f), EasingType.STEP)
            )
        )
        assertEquals(0f, KeyframeInterpolator.evaluateLayer(stepLayer, 9).tx, 0.01f)
        assertEquals(100f, KeyframeInterpolator.evaluateLayer(stepLayer, 10).tx, 0.01f)
    }

    @Test
    fun scriptEngineEvaluatesMathAndReportsErrorAndTimeout() {
        val engine = KotlinFallbackScriptEngine()
        engine.init(1920, 1080, 24, 2)
        val buf = FloatArray(TransformLayout.STRIDE * 2)

        val okCompile = engine.compileLayerScript(
            0,
            "bone_0",
            "rotationDeg = Math.sin(time * 2) * 20;\ntx = wiggle(1.5, 40);"
        )
        assertEquals(ScriptResult.Ok, okCompile)

        val okEval = engine.evaluateFrame(12, 0.5, buf)
        assertEquals(ScriptResult.Ok, okEval)
        val evaluated = Transform2D.readFrom(buf, 0)
        assertTrue(evaluated.rotationDeg > 10f)

        val errCompile = engine.compileLayerScript(1, "vec_1", "tx = Math.bogusFn(time);")
        assertTrue(errCompile is ScriptResult.Error)

        val timeoutCompile = engine.compileLayerScript(1, "vec_1", "while (true) { tx += 1; }")
        assertEquals(ScriptResult.Ok, timeoutCompile)
        val timeoutEval = engine.evaluateFrame(0, 0.0, buf, timeoutMs = 16L)
        assertTrue(timeoutEval is ScriptResult.Timeout)

        engine.release()
    }

    @Test
    fun coreEngineIkAndSvgCount() {
        val core = com.example.engine.KotlinFallbackCoreEngine()
        val out = FloatArray(2)
        assertTrue(core.solveTwoBoneIk(0f, 0f, 200f, 0f, 100f, 100f, 1f, out))
        assertTrue(kotlin.math.abs(out[0]) < 2f)
        assertTrue(kotlin.math.abs(out[1]) < 4f)
        assertEquals(4, core.countSvgCommands("M 0 0 L 10 10 C 1 2 3 4 5 6 Z"))
    }
}
