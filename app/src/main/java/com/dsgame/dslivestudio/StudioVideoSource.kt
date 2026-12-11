package com.dsgame.dslivestudio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.view.Surface
import com.pedro.encoder.input.sources.video.VideoSource

/**
 * Feeds the rendered DS LIVE STUDIO composition to RootEncoder.
 * Frames are supplied by MainActivity from previewFrame, so overlays and PIP
 * are part of the live output rather than the raw camera feed.
 */
class StudioVideoSource : VideoSource() {
    private val frameLock = Any()
    @Volatile private var running = false
    private var surface: Surface? = null
    private var frame: Bitmap? = null
    private var renderThread: Thread? = null

    override fun create(width: Int, height: Int, fps: Int, rotation: Int): Boolean = true

    fun updateFrame(bitmap: Bitmap) {
        synchronized(frameLock) {
            val old = frame
            frame = bitmap
            if (old != null && old !== bitmap && !old.isRecycled) old.recycle()
        }
    }

    override fun start(surfaceTexture: SurfaceTexture) {
        if (running) return
        surfaceTexture.setDefaultBufferSize(width, height)
        surface = Surface(surfaceTexture)
        running = true
        renderThread = Thread({
            val destination = Rect(0, 0, width, height)
            val interval = (1000L / fps.coerceAtLeast(1)).coerceAtLeast(1L)
            while (running) {
                try {
                    val target = surface ?: break
                    val canvas: Canvas = target.lockCanvas(null)
                    try {
                        canvas.drawColor(android.graphics.Color.BLACK)
                        synchronized(frameLock) {
                            val current = frame
                            if (current != null && !current.isRecycled) {
                                canvas.drawBitmap(current, null, destination, null)
                            }
                        }
                    } finally {
                        target.unlockCanvasAndPost(canvas)
                    }
                } catch (_: Exception) {
                }
                try { Thread.sleep(interval) } catch (_: InterruptedException) { break }
            }
        }, "DS-Live-RTMP-Frames").apply { start() }
    }

    override fun stop() {
        running = false
        renderThread?.interrupt()
        try { renderThread?.join(1500) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        renderThread = null
        try { surface?.release() } catch (_: Exception) { }
        surface = null
    }

    override fun release() {
        stop()
        synchronized(frameLock) {
            frame?.let { if (!it.isRecycled) it.recycle() }
            frame = null
        }
    }

    override fun isRunning(): Boolean = running
}
