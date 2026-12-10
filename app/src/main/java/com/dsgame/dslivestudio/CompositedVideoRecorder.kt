package com.dsgame.dslivestudio

import android.graphics.Canvas
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Encodes the studio preview container as a single H.264 video track.
 * The caller draws the complete preview frame (camera + overlays) into the input surface.
 */
class CompositedVideoRecorder(
    private val output: File,
    private val width: Int = 1280,
    private val height: Int = 720
) {
    private var encoder: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var drainThread: Thread? = null
    private val running = AtomicBoolean(false)
    @Volatile private var muxerStarted = false
    @Volatile private var trackIndex = -1
    @Volatile private var failure: Throwable? = null

    fun start() {
        output.parentFile?.mkdirs()
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 20)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = codec.createInputSurface()
        encoder = codec
        muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        codec.start()
        running.set(true)
        drainThread = Thread { drainLoop() }.apply { name = "DS-Video-Encoder"; start() }
    }

    fun drawFrame(draw: (Canvas) -> Unit) {
        if (!running.get()) return
        val surface = inputSurface ?: return
        try {
            val canvas = surface.lockCanvas(null)
            try {
                canvas.drawColor(android.graphics.Color.BLACK)
                val save = canvas.save()
                canvas.scale(width.toFloat() / canvas.width, height.toFloat() / canvas.height)
                draw(canvas)
                canvas.restoreToCount(save)
            } finally {
                surface.unlockCanvasAndPost(canvas)
            }
        } catch (t: Throwable) {
            failure = t
        }
    }

    private fun drainLoop(endOfStream: Boolean = false) {
        val codec = encoder ?: return
        val info = MediaCodec.BufferInfo()
        var outputDone = false
        while (!outputDone) {
            val index = codec.dequeueOutputBuffer(info, 10_000)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!running.get() && endOfStream) outputDone = true
                }
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (muxerStarted) throw IllegalStateException("Encoder format changed twice")
                    trackIndex = muxer!!.addTrack(codec.outputFormat)
                    muxer!!.start()
                    muxerStarted = true
                }
                index >= 0 -> {
                    val buffer: ByteBuffer = codec.getOutputBuffer(index)!!
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0 && muxerStarted) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        muxer!!.writeSampleData(trackIndex, buffer, info)
                    }
                    outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(index, false)
                }
            }
        }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try {
            encoder?.signalEndOfInputStream()
            val codec = encoder
            if (codec != null) {
                val info = MediaCodec.BufferInfo()
                var done = false
                while (!done) {
                    val index = codec.dequeueOutputBuffer(info, 10_000)
                    when {
                        index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            if (!muxerStarted) {
                                trackIndex = muxer!!.addTrack(codec.outputFormat)
                                muxer!!.start()
                                muxerStarted = true
                            }
                        }
                        index >= 0 -> {
                            val buffer = codec.getOutputBuffer(index)!!
                            if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                            if (info.size > 0 && muxerStarted) {
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                muxer!!.writeSampleData(trackIndex, buffer, info)
                            }
                            done = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            codec.releaseOutputBuffer(index, false)
                        }
                    }
                }
            }
        } finally {
            try { encoder?.stop() } catch (_: Exception) { }
            try { encoder?.release() } catch (_: Exception) { }
            try { inputSurface?.release() } catch (_: Exception) { }
            try { if (muxerStarted) muxer?.stop() } catch (_: Exception) { }
            try { muxer?.release() } catch (_: Exception) { }
            encoder = null
            inputSurface = null
            muxer = null
        }
        failure?.let { throw IllegalStateException("Video compositor failed", it) }
    }
}
