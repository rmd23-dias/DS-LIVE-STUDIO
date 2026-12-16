package com.dsgame.dslivestudio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.WindowManager

object ScreenCaptureFrames {
    @Volatile private var latestBitmap: Bitmap? = null

    @Synchronized fun publish(bitmap: Bitmap) {
        val old = latestBitmap
        latestBitmap = bitmap
        if (old != null && !old.isRecycled) old.recycle()
    }

    @Synchronized fun copyLatest(): Bitmap? {
        val current = latestBitmap ?: return null
        return if (current.isRecycled) null else current.copy(Bitmap.Config.ARGB_8888, false)
    }

    @Synchronized fun clear() {
        latestBitmap?.let { if (!it.isRecycled) it.recycle() }
        latestBitmap = null
    }
}

class ScreenCaptureService : Service() {
    companion object {
        const val EXTRA_RESULT_CODE = "screen_result_code"
        const val EXTRA_RESULT_DATA = "screen_result_data"
        const val ACTION_STOP = "com.dsgame.dslivestudio.STOP_SCREEN_CAPTURE"
        const val EXTRA_AUDIO_ONLY = "audio_only"
        private const val CHANNEL_ID = "ds_screen_capture"
        private const val NOTIFICATION_ID = 4102
        @Volatile var activeProjection: MediaProjection? = null
            private set
        @Volatile var activeProjectionHasVideo: Boolean = false
            private set
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var screenWidth = 1280
    private var screenHeight = 720
    private var audioOnly = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        audioOnly = intent?.getBooleanExtra(EXTRA_AUDIO_ONLY, false) ?: false
        if (projection == null) {
            val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
            val resultData = if (Build.VERSION.SDK_INT >= 33) {
                intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent?.getParcelableExtra(EXTRA_RESULT_DATA)
            }
            if (resultData == null || resultCode == 0) {
                stopSelf()
                return START_NOT_STICKY
            }
            try {
                val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                projection = manager.getMediaProjection(resultCode, resultData)
                activeProjection = projection
                activeProjectionHasVideo = !audioOnly
                startProjection()
            } catch (_: Exception) {
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun startProjection() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels.coerceAtLeast(1)
        screenHeight = metrics.heightPixels.coerceAtLeast(1)
        worker = HandlerThread("DS-Screen-Capture").also { it.start() }
        workerHandler = Handler(worker!!.looper)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopSelf()
            }
        }, workerHandler)
        if (audioOnly) return
        imageReader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 3)
        imageReader?.setOnImageAvailableListener({ reader ->
            var image: Image? = null
            try {
                image = reader.acquireLatestImage()
                if (image != null) {
                    val plane = image.planes[0]
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * screenWidth
                    val paddedWidth = screenWidth + rowPadding / pixelStride
                    val padded = Bitmap.createBitmap(paddedWidth, screenHeight, Bitmap.Config.ARGB_8888)
                    padded.copyPixelsFromBuffer(plane.buffer)
                    if (paddedWidth == screenWidth) {
                        ScreenCaptureFrames.publish(padded)
                    } else {
                        val cropped = Bitmap.createBitmap(padded, 0, 0, screenWidth, screenHeight)
                        padded.recycle()
                        ScreenCaptureFrames.publish(cropped)
                    }
                }
            } catch (_: Exception) {
            } finally {
                image?.close()
            }
        }, workerHandler)
        virtualDisplay = projection?.createVirtualDisplay(
            "DS-LIVE-STUDIO-Screen",
            screenWidth,
            screenHeight,
            metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            workerHandler
        )
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "DS LIVE Screen Capture", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, ScreenCaptureService::class.java).setAction(ACTION_STOP)
        val pending = PendingIntent.getService(
            this, 4102, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("DS LIVE STUDIO • Screen Capture aktif")
                .setContentText("Buka game/aplikasi yang ingin disiarkan. Tekan Hentikan untuk selesai.")
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "Hentikan", pending)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentTitle("DS LIVE STUDIO • Screen Capture aktif")
                .setContentText("Perekaman layar sedang berjalan.")
                .setOngoing(true)
                .addAction(android.R.drawable.ic_media_pause, "Hentikan", pending)
                .build()
        }
    }

    override fun onDestroy() {
        virtualDisplay?.release()
        imageReader?.close()
        projection?.stop()
        if (activeProjection === projection) {
            activeProjection = null
            activeProjectionHasVideo = false
        }
        worker?.quitSafely()
        ScreenCaptureFrames.clear()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
