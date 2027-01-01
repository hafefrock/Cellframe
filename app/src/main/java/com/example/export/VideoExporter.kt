package com.example.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.engine.AnimationRenderer
import com.example.engine.KeyframeInterpolator
import com.example.engine.SceneData
import com.example.engine.ScriptEngine
import com.example.engine.SkiaCanvasRenderer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.coroutines.coroutineContext

data class ExportConfig(
    val width: Int = 1280,
    val height: Int = 720,
    val fps: Int = 24,
    val startFrame: Int = 0,
    val endFrame: Int = 47,
    val bitRate: Int = 4_000_000
)

data class ExportProgress(
    val isExporting: Boolean = false,
    val currentFrame: Int = 0,
    val totalFrames: Int = 0,
    val fraction: Float = 0f,
    val outputLabel: String? = null,
    val errorMessage: String? = null,
    val isComplete: Boolean = false
)

/**
 * Offscreen MP4 exporter using native Android [MediaCodec] (H.264/AVC) + [MediaMuxer].
 * Reuses the exact same [AnimationRenderer] + [ScriptEngine] pipeline as the live viewport.
 * Saves to `Movies/CelFrame` via MediaStore on API 29+ (zero storage permissions needed).
 */
class VideoExporter(
    private val context: Context,
    private val renderer: AnimationRenderer = SkiaCanvasRenderer()
) {
    suspend fun exportToMp4(
        scene: SceneData,
        scriptEngine: ScriptEngine,
        config: ExportConfig,
        onProgress: (ExportProgress) -> Unit
    ): ExportProgress = withContext(Dispatchers.IO) {
        val safeStart = config.startFrame.coerceIn(0, (scene.totalFrames - 1).coerceAtLeast(0))
        val safeEnd = config.endFrame.coerceIn(safeStart, (scene.totalFrames - 1).coerceAtLeast(0))
        val frameCount = (safeEnd - safeStart + 1).coerceAtLeast(1)

        // Ensure even dimensions required by H.264 encoders
        val outWidth = (config.width / 2) * 2
        val outHeight = (config.height / 2) * 2
        val fileName = "CelFrame_${scene.id}_${System.currentTimeMillis()}.mp4"
        val tempFile = File(context.cacheDir, fileName)

        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var trackIndex = -1
        var inputSurface: android.view.Surface? = null
        val frameBitmap = Bitmap.createBitmap(scene.width, scene.height, Bitmap.Config.ARGB_8888)
        val bitmapCanvas = Canvas(frameBitmap)
        val srcRect = Rect(0, 0, scene.width, scene.height)
        val dstRect = Rect(0, 0, outWidth, outHeight)

        try {
            val format = MediaFormat.createVideoFormat(
                MediaFormat.MIMETYPE_VIDEO_AVC,
                outWidth,
                outHeight
            ).apply {
                setInteger(
                    MediaFormat.KEY_COLOR_FORMAT,
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                )
                setInteger(MediaFormat.KEY_BIT_RATE, config.bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, config.fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = encoder.createInputSurface()
            encoder.start()

            muxer = MediaMuxer(tempFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val bufferInfo = MediaCodec.BufferInfo()
            val transformBuffer = scene.allocateTransformBuffer()
            val frameDurationUs = 1_000_000L / config.fps.coerceAtLeast(1)

            for (i in 0 until frameCount) {
                coroutineContext.ensureActive()
                val frameIdx = safeStart + i
                val timeSec = frameIdx.toDouble() / config.fps.coerceAtLeast(1).toDouble()

                // Evaluate scene identically to the viewport
                KeyframeInterpolator.evaluateSceneInto(scene, frameIdx, transformBuffer)
                scriptEngine.evaluateFrame(frameIdx, timeSec, transformBuffer, timeoutMs = 32L)

                // Render full-res scene offscreen (no guides, optional clean render)
                renderer.renderScene(
                    canvas = bitmapCanvas,
                    scene = scene,
                    frameIndex = frameIdx,
                    transformBuffer = transformBuffer,
                    selectedLayerId = null,
                    showGuides = false,
                    showOnionSkin = false
                )

                val surfaceCanvas = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    inputSurface.lockHardwareCanvas()
                } else {
                    inputSurface.lockCanvas(null)
                }
                try {
                    surfaceCanvas.drawBitmap(frameBitmap, srcRect, dstRect, null)
                } finally {
                    inputSurface.unlockCanvasAndPost(surfaceCanvas)
                }

                // Drain available encoded packets
                drainEncoder(
                    encoder = encoder,
                    muxer = muxer,
                    bufferInfo = bufferInfo,
                    endOfStream = false,
                    trackIndexRef = trackIndex,
                    muxerStartedRef = muxerStarted,
                    ptsOverrideUs = i * frameDurationUs,
                    onMuxerState = { newTrack, started ->
                        trackIndex = newTrack
                        muxerStarted = started
                    }
                )

                val done = i + 1
                onProgress(
                    ExportProgress(
                        isExporting = true,
                        currentFrame = done,
                        totalFrames = frameCount,
                        fraction = done / frameCount.toFloat()
                    )
                )
            }

            // Signal end of stream and flush remaining frames
            encoder.signalEndOfInputStream()
            drainEncoder(
                encoder = encoder,
                muxer = muxer,
                bufferInfo = bufferInfo,
                endOfStream = true,
                trackIndexRef = trackIndex,
                muxerStartedRef = muxerStarted,
                ptsOverrideUs = -1L,
                onMuxerState = { newTrack, started ->
                    trackIndex = newTrack
                    muxerStarted = started
                }
            )

            if (muxerStarted) {
                muxer.stop()
            }
            muxer.release()
            muxer = null
            encoder.stop()
            encoder.release()
            encoder = null
            inputSurface.release()
            inputSurface = null

            val savedLabel = persistToMoviesGallery(tempFile, fileName)
            ExportProgress(
                isExporting = false,
                currentFrame = frameCount,
                totalFrames = frameCount,
                fraction = 1f,
                outputLabel = savedLabel,
                isComplete = true
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            ExportProgress(
                isExporting = false,
                currentFrame = 0,
                totalFrames = frameCount,
                fraction = 0f,
                errorMessage = "Export error: ${t.message ?: t::class.simpleName}"
            )
        } finally {
            frameBitmap.recycle()
            runCatching { inputSurface?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching {
                if (muxerStarted) muxer?.stop()
                muxer?.release()
            }
            if (tempFile.exists()) {
                runCatching { tempFile.delete() }
            }
        }
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        bufferInfo: MediaCodec.BufferInfo,
        endOfStream: Boolean,
        trackIndexRef: Int,
        muxerStartedRef: Boolean,
        ptsOverrideUs: Long,
        onMuxerState: (Int, Boolean) -> Unit
    ) {
        var trackIndex = trackIndexRef
        var muxerStarted = muxerStartedRef
        var attempts = 0
        val maxAttempts = if (endOfStream) 120 else 8

        while (attempts < maxAttempts) {
            val outIndex = encoder.dequeueOutputBuffer(bufferInfo, 10_000L)
            when {
                outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) break
                    attempts++
                }
                outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        trackIndex = muxer.addTrack(encoder.outputFormat)
                        muxer.start()
                        muxerStarted = true
                        onMuxerState(trackIndex, true)
                    }
                }
                outIndex >= 0 -> {
                    val encodedData = encoder.getOutputBuffer(outIndex)
                    if (encodedData != null) {
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size > 0 && muxerStarted) {
                            encodedData.position(bufferInfo.offset)
                            encodedData.limit(bufferInfo.offset + bufferInfo.size)
                            if (ptsOverrideUs >= 0L) {
                                bufferInfo.presentationTimeUs = ptsOverrideUs
                            }
                            muxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                        }
                    }
                    encoder.releaseOutputBuffer(outIndex, false)
                    if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break
                    }
                }
            }
        }
    }

    private fun persistToMoviesGallery(sourceFile: File, displayName: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_MOVIES}/CelFrame"
                )
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(sourceFile).use { input ->
                        input.copyTo(out)
                    }
                }
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                return "Movies/CelFrame/$displayName"
            }
        }
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "CelFrame")
        if (!dir.exists()) dir.mkdirs()
        val dest = File(dir, displayName)
        sourceFile.copyTo(dest, overwrite = true)
        return dest.name
    }
}
