package com.dsgame.dslivestudio

import android.animation.ObjectAnimator

import android.Manifest
import android.hardware.display.DisplayManager
import android.content.ContentValues
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.media.MediaPlayer
import android.view.Surface
import android.view.OrientationEventListener
import android.view.TextureView
import android.app.Dialog
import android.widget.SeekBar
import android.widget.ScrollView
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.util.Size
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.net.HttpURLConnection
import java.net.URL
import java.net.Inet4Address
import java.net.NetworkInterface
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.TranslateAnimation
import android.view.animation.Animation
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import androidx.appcompat.app.AlertDialog
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.AudioSource
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.MixAudioSource
import com.pedro.library.rtmp.RtmpStream
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : ComponentActivity(), ConnectChecker {
    private lateinit var previewView: PreviewView
    private lateinit var previewFrame: FrameLayout
    private lateinit var status: TextView
    private lateinit var sceneOverlay: TextView
    private lateinit var sceneGraphics: SceneGraphicsView
    private lateinit var tournamentBracket: TournamentBracketOverlay
    private var playerAUri: Uri? = null
    private var playerBUri: Uri? = null
    private lateinit var cameraExecutor: ExecutorService
    private var cameraProvider: ProcessCameraProvider? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var imageAnalysis: ImageAnalysis? = null
    private var recording: Recording? = null
    private var compositorRecorder: CompositedVideoRecorder? = null
    private var compositorOutputUri: Uri? = null
    private var compositorTempFile: File? = null
    private var isCompositedRecording = false
    private var recordingWidth = 1280
    private var recordingHeight = 720
    private var recordingBitrate = 4_000_000
    private lateinit var qualityButton: Button
    private lateinit var microphoneButton: Button
    private lateinit var companionRecordButton: Button
    private var microphoneMuted = false
    private var rtmpStream: RtmpStream? = null
    private var activeLivePlatform = "YouTube"
    private var studioVideoSource: StudioVideoSource? = null
    private var liveMicrophoneSource: MicrophoneSource? = null
    private var liveMixAudioSource: MixAudioSource? = null
    private var lanAudioSource: LanPcmAudioSource? = null
    private var liveDslAudioMixerSource: DSLiveAudioMixerSource? = null
    private var lanAudioSender: LanAudioSender? = null
    private var remoteAudioSelected = false
    private lateinit var remoteAudioButton: Button
    private var audioMixEnabled = false
    private var audioSceneAuto = true
    private var activeSceneName = "MULAI"
    private lateinit var audioMixButton: Button
    private var screenCaptureEnabled = false
    private lateinit var dashboardRoot: LinearLayout
    private var dexDialog: Dialog? = null
    private var musicPlayer: MediaPlayer? = null
    private var selectedMusicUri: Uri? = null
    private val musicPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            selectedMusicUri = uri
            getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit().putString("selected_music_uri", uri.toString()).apply()
            prepareMusic(uri)
        }
    }
    private var videoPlayer: MediaPlayer? = null
    private var videoTexture: TextureView? = null
    private var videoSurface: Surface? = null
    private var liveVideoFrameBitmap: Bitmap? = null
    private var videoForceFullScreen = false
    private var videoVolume = 0.85f
    private var selectedVideoUri: Uri? = null
    private var videoFitMode = "FIT"
    private var videoLayoutMode = "FULL"
    private var cropLeftPct = 0
    private var cropTopPct = 0
    private var cropRightPct = 0
    private var cropBottomPct = 0
    private lateinit var screenCapturePreview: ImageView
    private var lastCaptureDisplay: Bitmap? = null
    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
                putExtra(ScreenCaptureService.EXTRA_AUDIO_ONLY, false)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
            screenCaptureEnabled = true
            screenCapturePreview.visibility = View.VISIBLE
            previewView.visibility = View.GONE
            networkHandler.removeCallbacks(capturePreviewTicker)
            networkHandler.post(capturePreviewTicker)
            if (videoTexture != null && !videoForceFullScreen) applyVideoPipLayout()
            status.text = "Screen Capture aktif • pindah ke aplikasi/game yang ingin disiarkan"
            Toast.makeText(this, "Layar siap ditangkap. Buka game setelah LIVE dimulai.", Toast.LENGTH_LONG).show()
        } else {
            status.text = "Izin Screen Capture dibatalkan."
        }
    }
    @Volatile private var isLiveStreaming = false
    @Volatile private var liveReconnectInProgress = false
    @Volatile private var liveReconnectAttempts = 0
    private var liveEndpoint: String? = null
    private val liveReconnectRunnable = Runnable { reconnectLiveStream() }
    private var preflightOverride = false
    private lateinit var liveButton: Button
    private val capturePreviewTicker = object : Runnable {
        override fun run() {
            if (!screenCaptureEnabled) return
            try {
                val source = ScreenCaptureFrames.copyLatest()
                if (source != null) {
                    val cropped = cropCaptureBitmap(source)
                    if (cropped !== source && !source.isRecycled) source.recycle()
                    val old = lastCaptureDisplay
                    lastCaptureDisplay = cropped
                    screenCapturePreview.setImageBitmap(cropped)
                    if (old != null && old !== cropped && !old.isRecycled) old.recycle()
                }
            } catch (_: Exception) { }
            if (screenCaptureEnabled) networkHandler.postDelayed(this, 100)
        }
    }
    private val liveFrame = object : Runnable {
        override fun run() {
            if (!isLiveStreaming) return
            try {
                val bitmap = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                canvas.drawColor(Color.BLACK)
                val cameraFrame = if (standbySourceActive) {
                    null
                } else if (screenCaptureEnabled) {
                    lastCaptureDisplay?.let { if (!it.isRecycled) it.copy(Bitmap.Config.ARGB_8888, false) else null }
                } else {
                    synchronized(cameraFrameLock) {
                        latestCameraFrame?.let { if (!it.isRecycled) it.copy(Bitmap.Config.ARGB_8888, false) else null }
                    }
                }
                if (cameraFrame != null) {
                    val sourceAspect = cameraFrame.width.toFloat() / cameraFrame.height.coerceAtLeast(1)
                    val targetAspect = 1280f / 720f
                    if (cameraOutputOrientation == "PORTRAIT" && sourceAspect < 1f) {
                        // Keep portrait framing intact inside the 16:9 program canvas.
                        val drawHeight = 720
                        val drawWidth = (drawHeight * sourceAspect).toInt().coerceAtLeast(1)
                        val left = (1280 - drawWidth) / 2
                        canvas.drawBitmap(cameraFrame, null, Rect(left, 0, left + drawWidth, drawHeight), null)
                    } else {
                        val crop = if (sourceAspect > targetAspect) {
                            val cropWidth = (cameraFrame.height * targetAspect).toInt().coerceAtLeast(1)
                            val left = (cameraFrame.width - cropWidth) / 2
                            Rect(left, 0, left + cropWidth, cameraFrame.height)
                        } else {
                            val cropHeight = (cameraFrame.width / targetAspect).toInt().coerceAtLeast(1)
                            val top = (cameraFrame.height - cropHeight) / 2
                            Rect(0, top, cameraFrame.width, top + cropHeight)
                        }
                        canvas.drawBitmap(cameraFrame, crop, Rect(0, 0, 1280, 720), null)
                    }
                    cameraFrame.recycle()
                }
                if (::previewFrame.isInitialized && previewFrame.width > 0 && previewFrame.height > 0) {
                    val save = canvas.save()
                    canvas.scale(1280f / previewFrame.width, 720f / previewFrame.height)
                    for (index in 0 until previewFrame.childCount) {
                        val child = previewFrame.getChildAt(index)
                        if (child === previewView || child === screenCapturePreview || child.visibility != View.VISIBLE) continue
                        val childSave = canvas.save()
                        canvas.translate(child.left.toFloat() + child.translationX, child.top.toFloat() + child.translationY)
                        if (child is TextureView) {
                            val frameWidth = child.width.coerceAtLeast(1)
                            val frameHeight = child.height.coerceAtLeast(1)
                            var frameBitmap = liveVideoFrameBitmap
                            if (frameBitmap == null || frameBitmap.width != frameWidth || frameBitmap.height != frameHeight || frameBitmap.isRecycled) {
                                if (frameBitmap != null && !frameBitmap.isRecycled) frameBitmap.recycle()
                                frameBitmap = Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888)
                                liveVideoFrameBitmap = frameBitmap
                            }
                            val captured = child.getBitmap(frameBitmap)
                            if (captured != null) {
                                canvas.drawBitmap(captured, null, Rect(0, 0, frameWidth, frameHeight), null)
                            }
                        } else {
                            child.draw(canvas)
                        }
                        canvas.restoreToCount(childSave)
                    }
                    canvas.restoreToCount(save)
                }
                val outputBitmap = if (programOutputLocked) {
                    programOutputBitmap?.let { if (!it.isRecycled) it.copy(Bitmap.Config.ARGB_8888, false) else null } ?: bitmap
                } else {
                    val oldProgramFrame = programOutputBitmap
                    programOutputBitmap = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                    if (oldProgramFrame != null && oldProgramFrame !== programOutputBitmap && !oldProgramFrame.isRecycled) oldProgramFrame.recycle()
                    bitmap
                }
                if (outputBitmap !== bitmap && !bitmap.isRecycled) bitmap.recycle()
                studioVideoSource?.updateFrame(outputBitmap) ?: outputBitmap.recycle()
            } catch (_: Exception) { }
            if (isLiveStreaming) networkHandler.postDelayed(this, 66)
        }
    }
    // Program Lock holds the last composed LIVE frame while the operator adjusts preview controls.
    @Volatile private var programOutputLocked = false
    @Volatile private var programOutputBitmap: Bitmap? = null
    private var recordingStartedAt = 0L
    private var recordingLastShownSecond = -1L
    private val compositorFrame = object : Runnable {
        override fun run() {
            if (!isCompositedRecording) return
            compositorRecorder?.drawFrame { canvas ->
                val frameWidth = previewFrame.width.coerceAtLeast(1)
                val frameHeight = previewFrame.height.coerceAtLeast(1)
                val scale = minOf(canvas.width.toFloat() / frameWidth, canvas.height.toFloat() / frameHeight)
                val save = canvas.save()
                canvas.scale(scale, scale)
                canvas.translate((canvas.width / scale - frameWidth) / 2f, (canvas.height / scale - frameHeight) / 2f)
                previewFrame.draw(canvas)
                canvas.restoreToCount(save)
            }
            if (isCompositedRecording) {
                val elapsed = ((SystemClock.elapsedRealtime() - recordingStartedAt) / 1000L).coerceAtLeast(0L)
                if (elapsed != recordingLastShownSecond) {
                    recordingLastShownSecond = elapsed
                    val hours = elapsed / 3600
                    val minutes = (elapsed % 3600) / 60
                    val seconds = elapsed % 60
                    val quality = if (recordingHeight == 1080) "1080p" else "720p"
                    status.text = "● REC %02d:%02d:%02d • %s".format(Locale.US, hours, minutes, seconds, quality)
                }
            }
            networkHandler.postDelayed(this, 50)
        }
    }
    private var lensFacing = CameraSelector.LENS_FACING_BACK
    // AUTO follows device rotation; LANDSCAPE/PORTRAIT lock the composed camera orientation.
    private var cameraOutputOrientation = "AUTO"
    // Physical handset orientation is tracked independently from the DeX display rotation.
    private var handsetRotation = Surface.ROTATION_0
    private var handsetOrientationListener: OrientationEventListener? = null
    private var displayRotationListener: DisplayManager.DisplayListener? = null
    private val overlayViews = mutableListOf<View>()
    private val marqueeAnimators = mutableMapOf<TextView, ObjectAnimator>()
    private var imageSizeDp = 112
    private var cameraLayoutMode = "PIP"
    private var remotePreviewWidthPercent = 30
    private var remotePreviewGravity = Gravity.TOP or Gravity.END
    private lateinit var remotePreview: ImageView
    private lateinit var remotePreview3: ImageView
    private var networkServer: LanCameraServer? = null
    private val networkHandler = Handler(Looper.getMainLooper())
    @Volatile private var latestJpeg: ByteArray? = null
    private val cameraFrameLock = Any()
    @Volatile private var latestCameraFrame: Bitmap? = null
    @Volatile private var lastProcessedCameraTimestampNs: Long = 0L
    @Volatile private var remoteActive = false
    @Volatile private var remoteActive3 = false
    @Volatile private var lastRemoteFrame2 = 0L
    @Volatile private var lastRemoteFrame3 = 0L
    private var remoteThread: Thread? = null
    private var remoteThread3: Thread? = null
    private val playerMatchLibrary by lazy { PlayerMatchLibrary(this) }
    private var selectedMatchId: String? = null
        set(value) {
            field = value
            getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
                .putString("selected_match_id", value).apply()
        }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.CAMERA] == true) startCamera()
        else status.text = "Izin kamera diperlukan untuk menggunakan studio."
    }

    private val audioCaptureLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == RESULT_OK && data != null) {
            val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
                putExtra(ScreenCaptureService.EXTRA_AUDIO_ONLY, true)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
            waitForAudioProjection(0)
        } else {
            status.text = "Izin audio internal dibatalkan. Mikrofon tetap dapat digunakan."
        }
    }
    private val imagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) addGalleryImage(uri)
    }
    private val videoPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            selectedVideoUri = uri
            getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit().putString("selected_video_uri", uri.toString()).apply()
            addVideoSource(uri)
        }
    }
    private val playerAImagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> savePlayerPhoto(uri, true) }
    private val playerBImagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? -> savePlayerPhoto(uri, false) }
    private var breakVideoUri: Uri? = null
    private var openingVideoUri: Uri? = null
    private var openingVideo2Uri: Uri? = null
    private var standbyImageUri: Uri? = null
    private var standbySourceActive = false
    private lateinit var standbyImageView: ImageView
    private val adPlaylist = mutableListOf<Uri>()
    private var adPlaylistIndex = 0
    private var adPlaylistActive = false
    private val adPlaylistPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
                if (!adPlaylist.contains(uri)) adPlaylist.add(uri)
            }
            persistAdPlaylist()
            status.text = "${uris.size} video iklan ditambahkan. Total: ${adPlaylist.size} video."
            Toast.makeText(this, "${uris.size} video iklan ditambahkan", Toast.LENGTH_SHORT).show()
        }
    }
    private val openingVideoPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            openingVideoUri = uri
            getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit().putString("opening_video_uri", uri.toString()).apply()
            status.text = "Opening 1 tersimpan."
        }
    }
    private val openingVideo2Picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            openingVideo2Uri = uri
            getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit().putString("opening_video2_uri", uri.toString()).apply()
            status.text = "Opening 2 tersimpan."
        }
    }
    private val standbyImagePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            stopVideoSource()
            standbyImageUri = uri
            getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit().putString("standby_image_uri", uri.toString()).apply()
            standbyImageView.setImageURI(uri)
            standbyImageView.visibility = View.VISIBLE
            standbySourceActive = true
            sceneGraphics.visibility = View.GONE
            sceneOverlay.visibility = View.GONE
            previewView.visibility = View.GONE
            status.text = "TAMPILAN STANDBY GAMBAR AKTIF • kamera disembunyikan"
        }
    }
    private val standbyVideoPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            sceneGraphics.visibility = View.GONE
            sceneOverlay.visibility = View.GONE
            addVideoSource(uri, loop = true, forceFullScreen = true, standby = true)
            status.text = "TAMPILAN STANDBY VIDEO AKTIF • kamera disembunyikan"
        }
    }
    private val breakVideoPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            breakVideoUri = uri
            getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
                .putString("break_video_uri", uri.toString()).apply()
            status.text = "Video iklan tersimpan. Tekan ISTIRAHAT untuk memutarnya."
            Toast.makeText(this, "Video iklan berhasil dipilih", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selectedMatchId = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
            .getString("selected_match_id", null)
        cameraExecutor = Executors.newSingleThreadExecutor()
        sceneTransitionMode = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
            .getString("scene_transition", "FADE") ?: "FADE"
        val qualityPrefs = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
        if (qualityPrefs.getString("recording_quality", "720p") == "1080p") {
            recordingWidth = 1920
            recordingHeight = 1080
            recordingBitrate = 8_000_000
        }
        cameraOutputOrientation = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
            .getString("camera_output_orientation", "AUTO") ?: "AUTO"
        audioSceneAuto = getSharedPreferences("ds_live_studio", MODE_PRIVATE).getBoolean("audio_scene_auto", true)
        remoteAudioSelected = getSharedPreferences("ds_live_studio", MODE_PRIVATE).getBoolean("remote_audio_selected", false)
        buildDashboard()
        val needed = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (needed.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) {
            startCamera()
        } else permissionLauncher.launch(needed)
    }

    private fun buildDashboard() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setBackgroundColor(0xFF080D18.toInt())
            clipChildren = false
            clipToPadding = false
        }
        val header = TextView(this).apply {
            text = "DS LIVE STUDIO\nDS GAME – RMD"
            textSize = 19f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(dp(4), dp(5), dp(4), dp(8))
        }
        root.addView(header)
        dashboardRoot = root
        previewView = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        }
        previewFrame = FrameLayout(this).apply { clipChildren = false }
        previewFrame.addView(previewView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        screenCapturePreview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_XY
            visibility = View.GONE
            contentDescription = "Sumber tangkap layar"
        }
        previewFrame.addView(screenCapturePreview, 0, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        standbyImageView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
            contentDescription = "Tampilan standby siaran"
        }
        previewFrame.addView(standbyImageView, 1, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        remotePreview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = dp(7).toFloat()
                setStroke(dp(2), 0xFF168BFF.toInt())
            }
            elevation = dp(8).toFloat()
        }
        previewFrame.addView(remotePreview, FrameLayout.LayoutParams(dp(150), dp(84), remotePreviewGravity).apply {
            setMargins(dp(8), dp(8), dp(8), dp(8))
        })
        remotePreview3 = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = dp(7).toFloat()
                setStroke(dp(2), 0xFFFFB020.toInt())
            }
            elevation = dp(9).toFloat()
        }
        previewFrame.addView(remotePreview3, FrameLayout.LayoutParams(dp(130), dp(73), Gravity.TOP or Gravity.START).apply {
            setMargins(dp(8), dp(8), dp(8), dp(8))
        })
        enableRemotePreviewDragging()
        val studioPrefs = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
        breakVideoUri = studioPrefs.getString("break_video_uri", null)?.let { Uri.parse(it) }
        try {
            val savedAds = JSONArray(studioPrefs.getString("ad_playlist", "[]") ?: "[]")
            for (i in 0 until savedAds.length()) {
                val uri = Uri.parse(savedAds.getString(i))
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
                adPlaylist.add(uri)
            }
        } catch (_: Exception) { }
        if (adPlaylist.isEmpty() && breakVideoUri != null) adPlaylist.add(breakVideoUri!!)
        openingVideoUri = studioPrefs.getString("opening_video_uri", null)?.let { Uri.parse(it) }
        openingVideo2Uri = studioPrefs.getString("opening_video2_uri", null)?.let { Uri.parse(it) }
        standbyImageUri = studioPrefs.getString("standby_image_uri", null)?.let { Uri.parse(it) }
        selectedVideoUri = studioPrefs.getString("selected_video_uri", null)?.let { Uri.parse(it) }
        videoVolume = studioPrefs.getFloat("video_volume", 0.85f).coerceIn(0f, 1f)
        videoFitMode = studioPrefs.getString("video_fit_mode", "FIT") ?: "FIT"
        videoLayoutMode = studioPrefs.getString("video_layout_mode", "FULL") ?: "FULL"
        playerAUri = studioPrefs.getString("player_a_photo", null)?.let { Uri.parse(it) }
        playerBUri = studioPrefs.getString("player_b_photo", null)?.let { Uri.parse(it) }
        sceneGraphics = SceneGraphicsView(this).apply {
            visibility = View.GONE
            isClickable = false
            val prefs = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
            headline = prefs.getString("scene_headline", "DS GAME") ?: "DS GAME"
            subtitle = prefs.getString("scene_subtitle", "SIARAN SEGERA DIMULAI") ?: "SIARAN SEGERA DIMULAI"
            teamA = prefs.getString("scene_team_a", "PLAYER 1") ?: "PLAYER 1"
            teamB = prefs.getString("scene_team_b", "PLAYER 2") ?: "PLAYER 2"
            scoreA = prefs.getInt("scene_score_a", 0)
            scoreB = prefs.getInt("scene_score_b", 0)
        }
        previewFrame.addView(sceneGraphics, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        tournamentBracket = TournamentBracketOverlay(this).apply {
            visibility = View.GONE
            isClickable = false
            contentDescription = "Bagan turnamen untuk grafis siaran"
        }
        previewFrame.addView(tournamentBracket, FrameLayout.LayoutParams(
            dp(420), dp(240), Gravity.TOP or Gravity.END
        ).apply { topMargin = dp(18); marginEnd = dp(18) })
        sceneOverlay = makeOverlayText("DS LIVE STUDIO", 17f)
        val overlayParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START
        ).apply { setMargins(dp(10), dp(10), dp(8), dp(8)) }
        previewFrame.addView(sceneOverlay, overlayParams)
        enableDragging(sceneOverlay)
        overlayViews.add(sceneOverlay)
        // Keep the preview at a practical height so camera and recording controls
        // remain visible on smaller Android screens without being pushed off-screen.
        root.addView(previewFrame, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(230)
        ))

        // Keep the camera preview in its own fixed region. All studio controls
        // live in a separate scrollable panel below it, so they never cover camera.
        val controlsScroll = android.widget.ScrollView(this).apply {
            isFillViewport = false
            isVerticalScrollBarEnabled = true
            clipToPadding = false
        }
        val controlsContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
        }
        controlsScroll.addView(controlsContainer, android.widget.FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))

        val sceneScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(5), 0, dp(5))
        }
        val sceneRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("MULAI", "MATCH", "ISTIRAHAT", "HASIL").forEach { scene ->
            sceneRow.addView(makeButton(scene) { applyScene(scene) },
                LinearLayout.LayoutParams(dp(104), dp(38)).apply { marginEnd = dp(6) })
        }
        sceneRow.addView(makeButton("HOST") { applyScene("HOST") },
            LinearLayout.LayoutParams(dp(82), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("ARENA") { applyScene("ARENA") },
            LinearLayout.LayoutParams(dp(82), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("VS PLAYER") { applyScene("VS PLAYER") },
            LinearLayout.LayoutParams(dp(108), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("DATA PEMAIN") { showPlayerInput() },
            LinearLayout.LayoutParams(dp(112), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("DAFTAR MATCH") { showSavedMatchPicker() },
            LinearLayout.LayoutParams(dp(112), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("SEMBUNYIKAN VS") { hidePlayerOverlay() },
            LinearLayout.LayoutParams(dp(120), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("OPENING 1") { openingVideoPicker.launch(arrayOf("video/*")) },
            LinearLayout.LayoutParams(dp(100), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("OPENING 2") { openingVideo2Picker.launch(arrayOf("video/*")) },
            LinearLayout.LayoutParams(dp(100), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("STANDBY GAMBAR") { standbyImagePicker.launch(arrayOf("image/*")) },
            LinearLayout.LayoutParams(dp(138), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("STANDBY VIDEO") { standbyVideoPicker.launch(arrayOf("video/*")) },
            LinearLayout.LayoutParams(dp(132), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("TAMPILKAN KAMERA") { showLiveCameraSource() },
            LinearLayout.LayoutParams(dp(144), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("TAMBAH IKLAN") { adPlaylistPicker.launch(arrayOf("video/*")) },
            LinearLayout.LayoutParams(dp(116), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("DAFTAR IKLAN") { showAdPlaylistDialog() },
            LinearLayout.LayoutParams(dp(116), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("EDIT INFO") { editSceneDetails() },
            LinearLayout.LayoutParams(dp(104), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("EDIT TEKS") { sceneOverlay.visibility = View.VISIBLE; editText(sceneOverlay) },
            LinearLayout.LayoutParams(dp(104), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("SIMPAN SCENE") { saveSceneDialog() },
            LinearLayout.LayoutParams(dp(116), dp(38)).apply { marginEnd = dp(6) })
        sceneRow.addView(makeButton("BUKA SCENE") { showSavedScenes() },
            LinearLayout.LayoutParams(dp(112), dp(38)))
        sceneRow.addView(makeButton("TRANSISI") { chooseSceneTransition() },
            LinearLayout.LayoutParams(dp(96), dp(38)).apply { marginStart = dp(6) })
        sceneScroll.addView(sceneRow)
        controlsContainer.addView(sceneScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
        ))

        val matchControlScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(2), 0, dp(4))
        }
        val matchControlRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        matchControlRow.addView(makeButton("INPUT MATCH BERIKUTNYA") { showPlayerInput() },
            LinearLayout.LayoutParams(dp(190), dp(40)).apply { marginEnd = dp(4) })
        matchControlRow.addView(makeButton("PILIH MATCH BAGAN") { showSavedMatchPicker() },
            LinearLayout.LayoutParams(dp(156), dp(40)).apply { marginEnd = dp(8) })
        matchControlRow.addView(makeButton("P1 −") { adjustMatchScore(true, -1) },
            LinearLayout.LayoutParams(dp(66), dp(40)).apply { marginEnd = dp(4) })
        matchControlRow.addView(makeButton("P1 +") { adjustMatchScore(true, 1) },
            LinearLayout.LayoutParams(dp(66), dp(40)).apply { marginEnd = dp(8) })
        matchControlRow.addView(makeButton("P2 −") { adjustMatchScore(false, -1) },
            LinearLayout.LayoutParams(dp(66), dp(40)).apply { marginEnd = dp(4) })
        matchControlRow.addView(makeButton("P2 +") { adjustMatchScore(false, 1) },
            LinearLayout.LayoutParams(dp(66), dp(40)).apply { marginEnd = dp(8) })
        matchControlRow.addView(makeButton("AKHIRI TANDING") { confirmEndMatch() },
            LinearLayout.LayoutParams(dp(150), dp(40)).apply { marginEnd = dp(4) })
        matchControlRow.addView(makeButton("KEMBALI MATCH") { returnToMatch() },
            LinearLayout.LayoutParams(dp(142), dp(40)).apply { marginEnd = dp(4) })
        matchControlRow.addView(makeButton("PERTANDINGAN BERIKUTNYA") { startNextMatch() },
            LinearLayout.LayoutParams(dp(210), dp(40)))
        matchControlScroll.addView(matchControlRow)
        controlsContainer.addView(matchControlScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(46)
        ))

        val toolsScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(2), 0, dp(4))
        }
        val toolsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        toolsRow.addView(makeButton("KAMERA HP INI") { toggleNetworkCamera() },
            LinearLayout.LayoutParams(dp(132), dp(42)).apply { marginEnd = dp(6) })
        toolsRow.addView(makeButton("+ TAMBAH TEKS") { promptAddText(false) },
            LinearLayout.LayoutParams(dp(132), dp(42)).apply { marginEnd = dp(6) })
        toolsRow.addView(makeButton("RUNNING TEXT") { promptAddText(true) },
            LinearLayout.LayoutParams(dp(132), dp(42)).apply { marginEnd = dp(6) })
        toolsRow.addView(makeButton("LOGO / GAMBAR") { imagePicker.launch(arrayOf("image/*")) },
            LinearLayout.LayoutParams(dp(142), dp(42)).apply { marginEnd = dp(6) })
        toolsRow.addView(makeButton("LOGO KE ATAS") { moveImagesToTop() },
            LinearLayout.LayoutParams(dp(120), dp(42)).apply { marginEnd = dp(6) })
        toolsRow.addView(makeButton("UKURAN LOGO") { chooseImageSize() },
            LinearLayout.LayoutParams(dp(120), dp(42)).apply { marginEnd = dp(6) })
        toolsRow.addView(makeButton("INPUT MUSIC") { showMusicControls() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)).apply { topMargin = dp(4) })
        toolsRow.addView(makeButton("VIDEO FILE") { videoPicker.launch(arrayOf("video/*")) },
            LinearLayout.LayoutParams(dp(112), dp(42)).apply { marginEnd = dp(6) })
        toolsRow.addView(makeButton("VIDEO OPTIONS") { showVideoOptions() },
            LinearLayout.LayoutParams(dp(126), dp(42)).apply { marginEnd = dp(6) })
        toolsRow.addView(makeButton("PLAY / PAUSE VIDEO") { toggleVideoPlayback() },
            LinearLayout.LayoutParams(dp(158), dp(42)).apply { marginEnd = dp(6) })
        toolsRow.addView(makeButton("STOP VIDEO") { stopVideoSource() },
            LinearLayout.LayoutParams(dp(104), dp(42)).apply { marginEnd = dp(6) })
        toolsRow.addView(makeButton("CROP AREA") { showCaptureCropDialog() },
            LinearLayout.LayoutParams(dp(112), dp(42)).apply { marginEnd = dp(6) })
        toolsRow.addView(makeButton("SCREEN CAPTURE") { toggleScreenCapture() },
            LinearLayout.LayoutParams(dp(142), dp(42)).apply { marginEnd = dp(6) })
        toolsRow.addView(makeButton("DEX WORKSPACE") { showDexWorkspace() },
            LinearLayout.LayoutParams(dp(142), dp(42)).apply { marginEnd = dp(6) })
        toolsRow.addView(makeButton("HAPUS TERAKHIR") { removeLastOverlay() },
            LinearLayout.LayoutParams(dp(132), dp(42)))
        toolsScroll.addView(toolsRow)
        controlsContainer.addView(toolsScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
        ))

        status = TextView(this).apply {
            text = "Menyiapkan kamera..."
            textSize = 12f
            maxLines = 2
            setTextColor(0xFF9DB5D1.toInt())
            setPadding(dp(3), dp(5), dp(3), dp(5))
        }
        controlsContainer.addView(status)
        val cameraRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        cameraRow.addView(makeButton("CAMERA 1") { stopRemoteCamera(); status.text = "Camera 1 • kamera HP utama" }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginEnd = dp(4) })
        cameraRow.addView(makeButton("CAMERA 2") { connectRemoteCamera(2) }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginStart = dp(2); marginEnd = dp(2) })
        cameraRow.addView(makeButton("CAMERA 3") { connectRemoteCamera(3) }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginStart = dp(4) })
        cameraRow.addView(makeButton("CEK KAMERA") { showCameraReadiness() }, LinearLayout.LayoutParams(0, dp(38), 1f).apply { marginStart = dp(4) })
        controlsContainer.addView(makeButton("ORIENTASI KAMERA: " + cameraOrientationLabel()) { showCameraOrientationOptions() }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)).apply { topMargin = dp(4) })
        controlsContainer.addView(cameraRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)))
        controlsContainer.addView(makeButton("PENGATURAN PERAN KAMERA") { showCameraRoleSettings() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)).apply { topMargin = dp(4) })
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        controls.addView(makeButton("GANTI KAMERA") { switchCamera() },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(4) })
        microphoneButton = makeButton("MIC: ON") { toggleMicrophoneMute() }
        controls.addView(microphoneButton,
            LinearLayout.LayoutParams(0, dp(48), 0.85f).apply { marginStart = dp(2); marginEnd = dp(2) })
        controls.addView(makeButton("REKAM") { toggleRecording() },
            LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(4) })
        controlsContainer.addView(controls, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
        ))
        audioMixButton = makeButton("AUDIO: MIC SAJA") { showAudioInputSettings() }
        controlsContainer.addView(audioMixButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(38)
        ).apply { topMargin = dp(4) })
        remoteAudioButton = makeButton("KIRIM MIC HP KE STUDIO") { showRemoteAudioSenderDialog() }
        controlsContainer.addView(remoteAudioButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(38)
        ).apply { topMargin = dp(4) })
        companionRecordButton = makeButton("REKAM CAMERA HP • NONAKTIF") { toggleCompanionRecording() }
        companionRecordButton.isEnabled = false
        controlsContainer.addView(companionRecordButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(40)
        ).apply { topMargin = dp(4) })
        val liveRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        liveButton = makeButton("PENGATURAN LIVE / MULAI") { showLiveSettings() }
        liveRow.addView(liveButton, LinearLayout.LayoutParams(0, dp(42), 1f))
        controlsContainer.addView(liveRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)))
        val qualityRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        qualityButton = makeButton("KUALITAS: " + if (recordingHeight == 1080) "1080p" else "720p") {
            showRecordingQualityOptions()
        }
        qualityRow.addView(qualityButton, LinearLayout.LayoutParams(0, dp(36), 1f))
        controlsContainer.addView(qualityRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)))
        val layoutRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        layoutRow.addView(makeButton("PIP") { setCameraLayout("PIP") }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginEnd = dp(3) })
        layoutRow.addView(makeButton("SPLIT") { setCameraLayout("SPLIT") }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginStart = dp(1); marginEnd = dp(1) })
        layoutRow.addView(makeButton("1 KAMERA") { setCameraLayout("SINGLE") }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginStart = dp(1); marginEnd = dp(1) })
        layoutRow.addView(makeButton("ATUR CAM 2") { showRemotePreviewOptions() }, LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginStart = dp(3) })
        controlsContainer.addView(layoutRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)))
        val cameraPresetScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, dp(2), 0, dp(4))
        }
        val cameraPresetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        cameraPresetRow.addView(makeButton("SHOT ARENA") { setCameraLayout("ARENA_ONLY") },
            LinearLayout.LayoutParams(dp(112), dp(38)).apply { marginEnd = dp(5) })
        cameraPresetRow.addView(makeButton("ARENA + PEMAIN") { setCameraLayout("ARENA_PLAYERS") },
            LinearLayout.LayoutParams(dp(148), dp(38)).apply { marginEnd = dp(5) })
        cameraPresetRow.addView(makeButton("SHOT HOST") { setCameraLayout("HOST_ONLY") },
            LinearLayout.LayoutParams(dp(112), dp(38)))
        cameraPresetScroll.addView(cameraPresetRow)
        controlsContainer.addView(cameraPresetScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(42)
        ))
        val footer = TextView(this).apply {
            text = "Geser elemen dengan jari • Rekaman komposit 720p"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(0xFF6E829D.toInt())
            setPadding(dp(2), dp(5), dp(2), dp(2))
            maxLines = 1
        }
        controlsContainer.addView(footer)
        root.addView(controlsScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)
    }

    private fun makeButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        textSize = 12f
        isAllCaps = false
        maxLines = 1
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        includeFontPadding = false
        setPadding(dp(3), 0, dp(3), 0)
        setTextColor(Color.WHITE)
        setBackgroundColor(0xFF126BC5.toInt())
        setOnClickListener { action() }
    }

    private fun makeOverlayText(value: String, size: Float): TextView = TextView(this).apply {
        text = value
        textSize = size
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        setPadding(dp(12), dp(7), dp(12), dp(7))
        background = GradientDrawable().apply {
            setColor(0xCC071426.toInt())
            cornerRadius = dp(8).toFloat()
            setStroke(dp(1), 0xFF168BFF.toInt())
        }
        isClickable = true
    }

    private fun enableDragging(view: View) {
        var downX = 0f
        var downY = 0f
        var downAt = 0L
        var startLeft = 0
        var startTop = 0
        view.setOnTouchListener { v, event ->
            val params = v.layoutParams as? FrameLayout.LayoutParams
                ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    downAt = event.eventTime
                    startLeft = params.leftMargin
                    startTop = params.topMargin
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    params.gravity = Gravity.TOP or Gravity.START
                    val maxLeft = (previewFrame.width - v.width).coerceAtLeast(0)
                    val maxTop = (previewFrame.height - v.height).coerceAtLeast(0)
                    params.leftMargin = (startLeft + dx).coerceIn(0, maxLeft)
                    params.topMargin = (startTop + dy).coerceIn(0, maxTop)
                    params.rightMargin = 0
                    params.bottomMargin = 0
                    v.layoutParams = params
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (v is ImageView && event.eventTime - downAt > 650) {
                        showImageOptions(v)
                    } else if (v is ImageView && kotlin.math.abs(event.rawX - downX) < dp(8) && kotlin.math.abs(event.rawY - downY) < dp(8)) {
                        showImageOptions(v)
                    } else {
                        v.performClick()
                    }
                    true
                }
                else -> true
            }
        }
        
    }

    private fun promptAddText(running: Boolean) {
        val input = EditText(this).apply { hint = if (running) "Teks ticker TV..." else "Tulisan baru..." }
        AlertDialog.Builder(this)
            .setTitle(if (running) "Buat ticker TV" else "Tambah tulisan")
            .setView(input)
            .setNegativeButton("BATAL", null)
            .setPositiveButton("TAMBAH") { _, _ ->
                val value = input.text.toString().trim()
                if (value.isNotEmpty()) {
                    if (running) {
                        overlayViews.filter { it.tag == "DS_TICKER_BANNER" }.toList().forEach { removeOverlay(it) }
                        val banner = FrameLayout(this).apply {
                            tag = "DS_TICKER_BANNER"
                            clipChildren = true
                            clipToPadding = true
                            setBackgroundColor(0xDD06101F.toInt())
                            elevation = dp(12).toFloat()
                        }
                        val text = makeOverlayText(value, 13f).apply {
                            tag = "running"
                            isSingleLine = true
                            ellipsize = null
                            gravity = Gravity.CENTER_VERTICAL or Gravity.START
                            setPadding(dp(5), 0, dp(5), 0)
                            setOnClickListener { editText(this) }
                        }
                        banner.addView(text, FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER_VERTICAL
                        ))
                        val prefs = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
                        val atTop = prefs.getBoolean("ticker_top", false)
                        previewFrame.addView(banner, FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(26),
                            if (atTop) Gravity.TOP else Gravity.BOTTOM
                        ))
                        overlayViews.add(banner)
                        banner.setOnClickListener { showTickerSettings(banner, text) }
                        startMarquee(text)
                        status.text = "Ticker TV aktif • banner full-width, scroll kontinu kanan ke kiri • ketuk banner untuk setelan"
                    } else {
                        val text = makeOverlayText(value, 17f)
                        text.setOnClickListener { editText(text) }
                        val params = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                            Gravity.TOP or Gravity.CENTER_HORIZONTAL
                        ).apply { topMargin = dp(14 + overlayViews.size * 42) }
                        previewFrame.addView(text, params)
                        overlayViews.add(text)
                        enableDragging(text)
                        status.text = "Tulisan ditambahkan • geser untuk mengatur posisi"
                    }
                }
            }.show()
    }

    private fun showTickerSettings(banner: FrameLayout, text: TextView) {
        val options = arrayOf("Kecepatan lambat", "Kecepatan normal", "Kecepatan cepat", "Pindah ke atas", "Pindah ke bawah", "Edit teks", "Hapus ticker")
        AlertDialog.Builder(this).setTitle("Pengaturan ticker TV").setItems(options) { _, which ->
            val prefs = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
            when (which) {
                0, 1, 2 -> {
                    prefs.edit().putInt("ticker_speed", which).apply()
                    startMarquee(text)
                    status.text = "Kecepatan ticker disimpan."
                }
                3, 4 -> {
                    val top = which == 3
                    prefs.edit().putBoolean("ticker_top", top).apply()
                    val params = banner.layoutParams as FrameLayout.LayoutParams
                    params.gravity = if (top) Gravity.TOP else Gravity.BOTTOM
                    banner.layoutParams = params
                    status.text = if (top) "Ticker dipindah ke atas." else "Ticker dipindah ke bawah."
                }
                5 -> editText(text)
                6 -> removeOverlay(banner)
            }
        }.show()
    }

    private fun startMarquee(view: TextView) {
        view.post {
            val frameWidth = previewFrame.width
            if (frameWidth <= 0) return@post
            view.measure(
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
                View.MeasureSpec.makeMeasureSpec(dp(26), View.MeasureSpec.AT_MOST)
            )
            val textWidth = view.measuredWidth.coerceAtLeast(dp(100))
            val prefs = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
            val speed = prefs.getInt("ticker_speed", 1).coerceIn(0, 2)
            val pxPerSecond = listOf(55, 90, 140)[speed]
            marqueeAnimators.remove(view)?.cancel()
            view.clearAnimation()
            view.animate().cancel()
            view.translationX = frameWidth.toFloat()
            val distance = frameWidth + textWidth
            val animator = ObjectAnimator.ofFloat(view, "translationX", frameWidth.toFloat(), -textWidth.toFloat()).apply {
                duration = (distance * 1000L / pxPerSecond).coerceAtLeast(3000L)
                repeatCount = Animation.INFINITE
                repeatMode = Animation.RESTART
                interpolator = android.view.animation.LinearInterpolator()
            }
            marqueeAnimators[view] = animator
            animator.start()
        }
    }

    private fun editText(view: TextView) {
        val input = EditText(this).apply {
            setText(view.text)
            setSelection(text.length)
            hint = "Masukkan tulisan"
        }
        AlertDialog.Builder(this)
            .setTitle("Edit tulisan")
            .setView(input)
            .setNegativeButton("BATAL", null)
            .setNeutralButton("HAPUS") { _, _ ->
                val parent = view.parent
                if (parent is FrameLayout && parent.tag == "DS_TICKER_BANNER") removeOverlay(parent) else removeOverlay(view)
            }
            .setPositiveButton("SIMPAN") { _, _ ->
                val value = input.text.toString().trim()
                if (value.isNotEmpty()) {
                    view.text = value
                    if (view.tag == "running") {
                        view.clearAnimation()
                        startMarquee(view)
                    }
                    status.text = "Tulisan diperbarui."
                }
            }.show()
    }

    private fun addGalleryImage(uri: Uri) {
        try {
            val input = contentResolver.openInputStream(uri) ?: return
            val file = File(filesDir, "overlay_${System.currentTimeMillis()}.img")
            input.use { source -> FileOutputStream(file).use { target -> source.copyTo(target) } }
            val existing = overlayViews.filterIsInstance<ImageView>().firstOrNull()
            if (existing != null) {
                existing.setImageURI(Uri.fromFile(file))
                existing.tag = file.absolutePath
                status.text = "Logo DS GAME diperbarui • posisi dan ukuran lama dipertahankan."
                return
            }
            val image = ImageView(this).apply {
                setImageURI(Uri.fromFile(file))
                scaleType = ImageView.ScaleType.FIT_CENTER
                background = GradientDrawable().apply {
                    setColor(0x00000000)
                    cornerRadius = dp(5).toFloat()
                }
                tag = file.absolutePath
            }
            val params = FrameLayout.LayoutParams(dp(imageSizeDp), dp(imageSizeDp),
                Gravity.TOP or Gravity.START).apply {
                leftMargin = dp(8)
                topMargin = 0
            }
            previewFrame.addView(image, params)
            overlayViews.add(image)
            enableDragging(image)
            status.text = "Logo ditambahkan • pilih logo lagi untuk mengganti, geser untuk posisi"
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal membuka gambar: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    private fun moveImagesToTop() {
        var moved = 0
        overlayViews.filterIsInstance<ImageView>().forEach { image ->
            val params = image.layoutParams as? FrameLayout.LayoutParams ?: return@forEach
            params.gravity = Gravity.TOP or Gravity.START
            params.leftMargin = dp(8)
            params.topMargin = 0
            params.rightMargin = 0
            params.bottomMargin = 0
            image.layoutParams = params
            moved++
        }
        if (moved > 0) {
            previewFrame.requestLayout()
            status.text = "Logo/gambar dipindah ke pojok kiri atas preview dan output streaming."
        } else {
            status.text = "Belum ada logo/gambar. Pilih LOGO / GAMBAR terlebih dahulu."
        }
    }

    private fun showImageOptions(image: ImageView) {
        val choices = arrayOf("Ukuran kecil", "Ukuran sedang", "Ukuran besar", "Ukuran ekstra besar", "HAPUS GAMBAR")
        AlertDialog.Builder(this).setTitle("Atur gambar")
            .setItems(choices) { _, which ->
                if (which == 4) {
                    removeOverlay(image)
                } else {
                    val size = listOf(80, 112, 160, 200)[which]
                    image.layoutParams = image.layoutParams.apply { width = dp(size); height = dp(size) }
                    status.text = "Ukuran gambar dipilih: $size dp."
                }
            }.show()
    }

    private fun enableRemotePreviewDragging() {
        var downX = 0f
        var downY = 0f
        var startLeft = 0
        var startTop = 0
        var moved = false
        remotePreview.setOnTouchListener { view, event ->
            if (cameraLayoutMode == "SPLIT") return@setOnTouchListener false
            val params = view.layoutParams as? FrameLayout.LayoutParams
                ?: return@setOnTouchListener false
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startLeft = view.left
                    startTop = view.top
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) > dp(3) || kotlin.math.abs(dy) > dp(3)) moved = true
                    if (moved) {
                        params.gravity = Gravity.TOP or Gravity.START
                        remotePreviewGravity = params.gravity
                        params.leftMargin = (startLeft + dx).coerceIn(0, (previewFrame.width - view.width).coerceAtLeast(0))
                        params.topMargin = (startTop + dy).coerceIn(0, (previewFrame.height - view.height).coerceAtLeast(0))
                        view.layoutParams = params
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) showRemotePreviewOptions()
                    true
                }
                else -> true
            }
        }
    }

    private fun showRemotePreviewOptions() {
        val choices = arrayOf(
            "Ukuran kecil • 20%",
            "Ukuran sedang • 25%",
            "Ukuran besar • 30%",
            "Ukuran ekstra besar • 40%",
            "Posisi kiri atas",
            "Posisi kanan atas",
            "Posisi kiri bawah",
            "Posisi kanan bawah"
        )
        AlertDialog.Builder(this)
            .setTitle("Atur tampilan CAMERA 2")
            .setItems(choices) { _, which ->
                when (which) {
                    0 -> remotePreviewWidthPercent = 20
                    1 -> remotePreviewWidthPercent = 25
                    2 -> remotePreviewWidthPercent = 30
                    3 -> remotePreviewWidthPercent = 40
                    4 -> remotePreviewGravity = Gravity.TOP or Gravity.START
                    5 -> remotePreviewGravity = Gravity.TOP or Gravity.END
                    6 -> remotePreviewGravity = Gravity.BOTTOM or Gravity.START
                    7 -> remotePreviewGravity = Gravity.BOTTOM or Gravity.END
                }
                applyRemotePreviewLayout()
                status.text = "Tampilan CAMERA 2 diperbarui • bisa digeser langsung di frame."
            }
            .show()
    }

    private fun applyRemotePreviewLayout() {
        previewFrame.post {
            if (previewFrame.width <= 0 || previewFrame.height <= 0 || cameraLayoutMode == "SPLIT") return@post
            val width = (previewFrame.width * remotePreviewWidthPercent / 100f).toInt().coerceAtLeast(dp(72))
            val height = (width * 9f / 16f).toInt().coerceAtLeast(dp(48))
            remotePreview.layoutParams = FrameLayout.LayoutParams(width, height, remotePreviewGravity).apply {
                setMargins(dp(8), dp(8), dp(8), dp(8))
            }
            val secondWidth = (previewFrame.width * 0.24f).toInt().coerceAtLeast(dp(68))
            remotePreview3.layoutParams = FrameLayout.LayoutParams(secondWidth, (secondWidth * 9f / 16f).toInt(), Gravity.BOTTOM or Gravity.START).apply {
                setMargins(dp(8), dp(8), dp(8), dp(8))
            }
        }
    }

    private fun showCameraRoleSettings() {
        val prefs = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
        val locked = prefs.getBoolean("camera_roles_locked", false)
        val arena = prefs.getString("camera_role_arena", "FOLD3") ?: "FOLD3"
        val host = prefs.getString("camera_role_host", "CAM3") ?: "CAM3"
        val player = prefs.getString("camera_role_player", "CAM2") ?: "CAM2"
        val sources = arrayOf("FOLD3", "CAM2", "CAM3")
        val labels = arrayOf("Fold3 / Kamera utama", "Kamera remote 2", "Kamera remote 3")
        val current = arrayOf(arena, host, player)
        val roles = arrayOf("ARENA", "HOST", "PEMAIN")
        val roleKeys = arrayOf("camera_role_arena", "camera_role_host", "camera_role_player")
        val items = arrayOf(
            "ARENA: ${labels[sources.indexOf(arena).coerceAtLeast(0)]}",
            "HOST: ${labels[sources.indexOf(host).coerceAtLeast(0)]}",
            "PEMAIN: ${labels[sources.indexOf(player).coerceAtLeast(0)]}",
            if (locked) "BUKA KUNCI PENGATURAN" else "KUNCI PENGATURAN"
        )
        AlertDialog.Builder(this).setTitle("PENGATURAN PERAN KAMERA")
            .setMessage(if (locked) "Pengaturan terkunci. Buka kunci untuk mengubah sumber kamera." else "Pilih sumber untuk setiap peran sebelum LIVE.")
            .setItems(items) { _, which ->
                if (which == 3) {
                    prefs.edit().putBoolean("camera_roles_locked", !locked).apply()
                    Toast.makeText(this, if (locked) "Pengaturan kamera dibuka." else "Pengaturan kamera dikunci.", Toast.LENGTH_SHORT).show()
                    showCameraRoleSettings()
                } else if (locked) {
                    Toast.makeText(this, "Buka kunci pengaturan terlebih dahulu.", Toast.LENGTH_SHORT).show()
                } else {
                    AlertDialog.Builder(this).setTitle("Pilih kamera untuk ${roles[which]}")
                        .setItems(labels) { _, selected ->
                            prefs.edit().putString(roleKeys[which], sources[selected]).apply()
                            Toast.makeText(this, "${roles[which]} menggunakan ${labels[selected]}.", Toast.LENGTH_SHORT).show()
                            showCameraRoleSettings()
                        }.setNegativeButton("BATAL", null).show()
                }
            }.setNegativeButton("TUTUP", null).show()
    }

    private fun cameraRoleSource(role: String): String {
        val prefs = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
        val defaultSource = when (role) {
            "ARENA" -> "FOLD3"
            "HOST" -> "CAM3"
            else -> "CAM2"
        }
        return prefs.getString("camera_role_${role.lowercase(Locale.US)}", defaultSource) ?: defaultSource
    }

    private fun cameraSourceReady(source: String): Boolean = when (source) {
        "FOLD3" -> cameraProvider != null
        "CAM2" -> isRemoteCameraReady(2)
        "CAM3" -> isRemoteCameraReady(3)
        else -> false
    }

    private fun cameraSourceView(source: String): View? = when (source) {
        "FOLD3" -> previewView
        "CAM2" -> remotePreview
        "CAM3" -> remotePreview3
        else -> null
    }

    private fun applyConfiguredCameraScene(mode: String) {
        val fullRole = if (mode == "HOST_ONLY") "HOST" else "ARENA"
        val fullSource = cameraRoleSource(fullRole)
        val pipSource = if (mode == "ARENA_PLAYERS") cameraRoleSource("PEMAIN") else null
        if (!cameraSourceReady(fullSource)) {
            status.text = "Sumber kamera $fullRole belum siap: $fullSource. Periksa koneksi kamera."
            showCameraReadiness()
            return
        }
        if (pipSource != null && !cameraSourceReady(pipSource)) {
            status.text = "Sumber kamera PEMAIN belum siap: $pipSource."
            showCameraReadiness()
            return
        }
        previewFrame.post {
            listOf(previewView, remotePreview, remotePreview3).forEach { it.visibility = View.GONE }
            val mainView = cameraSourceView(fullSource) ?: return@post
            mainView.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER
            )
            if (mainView is ImageView) mainView.scaleType = ImageView.ScaleType.CENTER_CROP
            mainView.visibility = View.VISIBLE
            if (pipSource != null && pipSource != fullSource) {
                val pipView = cameraSourceView(pipSource) ?: return@post
                val w = (previewFrame.width * 0.28f).toInt().coerceAtLeast(dp(100))
                pipView.layoutParams = FrameLayout.LayoutParams(w, (w * 9f / 16f).toInt(), Gravity.TOP or Gravity.END)
                    .apply { setMargins(dp(8), dp(8), dp(8), dp(8)) }
                if (pipView is ImageView) pipView.scaleType = ImageView.ScaleType.CENTER_CROP
                pipView.visibility = View.VISIBLE
                pipView.bringToFront()
            }
            if (::sceneOverlay.isInitialized) sceneOverlay.bringToFront()
            status.text = when (mode) {
                "HOST_ONLY" -> "SHOT HOST • sumber: $fullSource"
                "ARENA_PLAYERS" -> "SHOT ARENA + PEMAIN • arena: $fullSource • pemain: $pipSource"
                else -> "SHOT ARENA • sumber: $fullSource"
            }
        }
    }

    private fun setCameraLayout(mode: String) {
        if (mode == "ARENA_ONLY" || mode == "ARENA_PLAYERS" || mode == "HOST_ONLY") {
            cameraLayoutMode = mode
            applyConfiguredCameraScene(mode)
            return
        }
        cameraLayoutMode = mode
        previewFrame.post {
            val frameWidth = previewFrame.width
            val frameHeight = previewFrame.height
            if (frameWidth <= 0 || frameHeight <= 0) return@post
            val halfWidth = (frameWidth / 2).coerceAtLeast(dp(1))
            when (cameraLayoutMode) {
                "SPLIT" -> {
                    previewView.layoutParams = FrameLayout.LayoutParams(halfWidth, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START)
                    remotePreview.layoutParams = FrameLayout.LayoutParams(halfWidth, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END)
                    previewView.visibility = View.VISIBLE
                    remotePreview.visibility = if (isRemoteCameraReady(2)) View.VISIBLE else View.GONE
                    remotePreview3.visibility = if (isRemoteCameraReady(3)) View.VISIBLE else View.GONE
                    if (isRemoteCameraReady(3)) {
                        val w = (frameWidth * 0.25f).toInt().coerceAtLeast(dp(72))
                        remotePreview3.layoutParams = FrameLayout.LayoutParams(w, (w * 9f / 16f).toInt(), Gravity.BOTTOM or Gravity.END)
                    }
                }
                "SINGLE", "ARENA_ONLY" -> {
                    previewView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    previewView.visibility = View.VISIBLE
                    remotePreview.visibility = View.GONE
                    remotePreview3.visibility = View.GONE
                }
                "ARENA_PLAYERS" -> {
                    previewView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    previewView.visibility = View.VISIBLE
                    remotePreview.layoutParams = FrameLayout.LayoutParams(
                        (frameWidth * 0.28f).toInt().coerceAtLeast(dp(100)),
                        (frameWidth * 0.28f * 9f / 16f).toInt().coerceAtLeast(dp(56)),
                        Gravity.TOP or Gravity.END
                    ).apply { setMargins(dp(8), dp(8), dp(8), dp(8)) }
                    remotePreview.visibility = if (isRemoteCameraReady(2)) View.VISIBLE else View.GONE
                    remotePreview3.visibility = View.GONE
                }
                "HOST_ONLY" -> {
                    if (!isRemoteCameraReady(3)) {
                        previewView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        previewView.visibility = View.VISIBLE
                        remotePreview.visibility = View.GONE
                        remotePreview3.visibility = View.GONE
                        status.text = "SHOT HOST belum siap • sambungkan CAMERA 3 terlebih dahulu."
                        return@post
                    }
                    remotePreview3.layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER
                    )
                    remotePreview3.scaleType = ImageView.ScaleType.CENTER_CROP
                    remotePreview3.visibility = View.VISIBLE
                    previewView.visibility = View.GONE
                    remotePreview.visibility = View.GONE
                }
                "REMOTE_SINGLE" -> {
                    val chosen = if (isRemoteCameraReady(2)) remotePreview else remotePreview3
                    chosen.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    chosen.scaleType = ImageView.ScaleType.CENTER_CROP
                    chosen.visibility = if (isRemoteCameraReady(2) || isRemoteCameraReady(3)) View.VISIBLE else View.GONE
                    if (chosen === remotePreview) remotePreview3.visibility = View.GONE else remotePreview.visibility = View.GONE
                    val pipWidth = (frameWidth * 0.25f).toInt().coerceAtLeast(dp(88))
                    previewView.layoutParams = FrameLayout.LayoutParams(pipWidth, (pipWidth * 9f / 16f).toInt(), Gravity.BOTTOM or Gravity.END)
                    previewView.visibility = View.VISIBLE
                    previewView.bringToFront()
                }
                else -> {
                    previewView.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    previewView.visibility = View.VISIBLE
                    applyRemotePreviewLayout()
                    remotePreview.visibility = if (isRemoteCameraReady(2)) View.VISIBLE else View.GONE
                    remotePreview3.visibility = if (isRemoteCameraReady(3)) View.VISIBLE else View.GONE
                }
            }
        }
        if (mode == "HOST_ONLY" && !isRemoteCameraReady(3)) return
        status.text = when (mode) {
            "SPLIT" -> "Multi-camera • Fold3 + kamera tambahan sesuai koneksi."
            "SINGLE", "ARENA_ONLY" -> "SHOT ARENA • kamera utama terkunci pada kamera Fold3."
            "ARENA_PLAYERS" -> if (isRemoteCameraReady(2)) "SHOT ARENA + PEMAIN • kamera pemain tampil sebagai PIP." else "Kamera pemain belum siap • sambungkan CAMERA 2."
            "HOST_ONLY" -> "SHOT HOST • kamera host layar penuh, tanpa PIP pemain."
            "REMOTE_SINGLE" -> if (isRemoteCameraReady(2) || isRemoteCameraReady(3)) "Kamera remote utama • Fold3 sebagai PIP." else "Kamera remote belum terhubung."
            else -> "HOST utama • kamera remote tampil sebagai PIP bila terhubung."
        }
    }

    private fun chooseImageSize() {
        val sizes = arrayOf("Kecil (80 dp)", "Sedang (112 dp)", "Besar (160 dp)", "Ekstra besar (200 dp)")
        AlertDialog.Builder(this).setTitle("Ukuran logo/gambar")
            .setItems(sizes) { _, which ->
                imageSizeDp = listOf(80, 112, 160, 200)[which]
                overlayViews.filterIsInstance<ImageView>().forEach { image ->
                    image.layoutParams = image.layoutParams.apply {
                        width = dp(imageSizeDp)
                        height = dp(imageSizeDp)
                    }
                }
                status.text = "Ukuran gambar diperbarui."
            }.show()
    }

    private fun removeLastOverlay() {
        val view = overlayViews.lastOrNull()
        if (view == null || view === sceneOverlay) {
            Toast.makeText(this, "Tidak ada elemen tambahan untuk dihapus.", Toast.LENGTH_SHORT).show()
            return
        }
        removeOverlay(view)
    }

    private fun removeOverlay(view: View) {
        if (view === sceneOverlay) return
        marqueeAnimators.remove(view)?.cancel()
        view.clearAnimation()
        previewFrame.removeView(view)
        overlayViews.remove(view)
        status.text = "Elemen overlay dihapus."
    }

    private var sceneTransitionMode = "FADE"

    private fun showSceneTransition(action: () -> Unit) {
        if (sceneTransitionMode == "CUT" || !::previewFrame.isInitialized) {
            action()
            return
        }
        previewFrame.animate().cancel()
        previewFrame.animate().alpha(0.18f).setDuration(140).withEndAction {
            action()
            previewFrame.animate().alpha(1f).setDuration(220).start()
        }.start()
    }

    private fun chooseSceneTransition() {
        val options = arrayOf("FADE", "CUT")
        val selected = if (sceneTransitionMode == "FADE") 0 else 1
        AlertDialog.Builder(this).setTitle("Transisi antar scene")
            .setSingleChoiceItems(options, selected) { dialog, which ->
                sceneTransitionMode = options[which]
                getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
                    .putString("scene_transition", sceneTransitionMode).apply()
                status.text = "Transisi scene: $sceneTransitionMode"
                dialog.dismiss()
            }.setNegativeButton("TUTUP", null).show()
    }

    private fun applyScene(scene: String) {
        showSceneTransition {
            activeSceneName = scene
            applySceneAudio(scene)
            val selected = if (scene == "VS PLAYER") "VS" else scene
            when (selected) {
                "HOST" -> {
                    val source = cameraRoleSource("HOST")
                    if (!cameraSourceReady(source)) {
                        status.text = "Sumber HOST belum siap: $source. Sambungkan kamera terlebih dahulu."
                        showCameraReadiness()
                        return@showSceneTransition
                    }
                    setCameraLayout("HOST_ONLY")
                }
                "ARENA" -> {
                    val source = cameraRoleSource("ARENA")
                    if (!cameraSourceReady(source)) {
                        status.text = "Sumber ARENA belum siap: $source. Sambungkan kamera terlebih dahulu."
                        showCameraReadiness()
                        return@showSceneTransition
                    }
                    setCameraLayout("ARENA_ONLY")
                }
                "VS" -> {
                    setCameraLayout("SINGLE")
                    sceneGraphics.playerAImage = loadPlayerBitmap(playerAUri)
                    sceneGraphics.playerBImage = loadPlayerBitmap(playerBUri)
                }
            }
            when {
                scene == "ISTIRAHAT" && adPlaylist.isNotEmpty() -> {
                    sceneGraphics.visibility = View.GONE
                    sceneOverlay.visibility = View.GONE
                    adPlaylistActive = true
                    adPlaylistIndex = 0
                    playAdPlaylistItem()
                    status.text = "PLAYLIST IKLAN AKTIF • ${adPlaylist.size} VIDEO"
                }
                scene == "MULAI" && (openingVideoUri != null || openingVideo2Uri != null) -> {
                    standbyImageView.visibility = View.GONE
                    sceneGraphics.visibility = View.GONE
                    sceneOverlay.visibility = View.GONE
                    playOpeningSequence(1)
                    status.text = "OPENING DS GAME AKTIF • kamera disembunyikan"
                }
                else -> {
                    adPlaylistActive = false
                    if (videoTexture != null) stopVideoSource()
                    standbySourceActive = false
                    standbyImageView.visibility = View.GONE
                    previewView.visibility = if (screenCaptureEnabled) View.GONE else View.VISIBLE
                    sceneGraphics.scene = selected
                    sceneGraphics.visibility = View.VISIBLE
                    sceneOverlay.visibility = View.GONE
                }
            }
            sceneOverlay.text = when (selected) {
                "MULAI" -> "DS LIVE STUDIO  •  SEGERA DIMULAI"
                "MATCH" -> "DS GAME  •  MATCH BERLANGSUNG"
                "ISTIRAHAT" -> "DS GAME  •  ISTIRAHAT"
                "HASIL" -> "DS GAME  •  HASIL PERTANDINGAN"
                else -> scene
            }
            if ((scene != "ISTIRAHAT" || adPlaylist.isEmpty()) &&
                (scene != "MULAI" || openingVideoUri == null)) status.text = "Scene aktif: $scene"
        }
    }


    private fun refreshTournamentBracket() {
        val matches = playerMatchLibrary.matches().sortedWith(
            compareBy<StudioMatch> {
                Regex("BABAK\\s+(\\d+)", RegexOption.IGNORE_CASE)
                    .find(it.eventName)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE
            }.thenBy {
                Regex("MATCH\\s+(\\d+)", RegexOption.IGNORE_CASE)
                    .find(it.eventName)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE
            }
        )
        val players = playerMatchLibrary.players().associateBy { it.id }
        fun playerName(id: String?) = id?.let { players[it]?.name } ?: "MENUNGGU"
        fun liveWinner(match: StudioMatch): String {
            val winnerId = match.winnerId
            if (match.state == "COMPLETED" && winnerId != null) return playerName(winnerId)
            // Only a confirmed completed result advances visually to the next round.
            // A temporary score lead must not appear as a semifinalist before the match ends.
            return "MENUNGGU"
        }
        val rounds = matches.filter { Regex("BABAK\\s+\\d+", RegexOption.IGNORE_CASE).containsMatchIn(it.eventName) }
            .groupBy { Regex("BABAK\\s+(\\d+)", RegexOption.IGNORE_CASE)
                .find(it.eventName)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0 }
            .toSortedMap()
        // Render each actual generated round from match records. This supports 2..128 entrants
        // and avoids labeling a 4-player tournament as quarter-finals.
        tournamentBracket.bracketRounds = rounds.values.map { round ->
            round.sortedBy { Regex("MATCH\\s+(\\d+)", RegexOption.IGNORE_CASE)
                .find(it.eventName)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 999 }
                .map { match ->
                    val a = playerName(match.playerAId)
                    val hasOpponent = match.playerBId.isNotBlank()
                    val b = if (hasOpponent) playerName(match.playerBId) else "BYE"
                    val result = if (match.state == "COMPLETED" && !match.winnerId.isNullOrBlank())
                        "→ ${playerName(match.winnerId)}" else "→ MENUNGGU"
                    if (hasOpponent) "${a} vs ${b} ${result}" else "${a} • BYE ${result}"
                }
        }
        val podium = playerMatchLibrary.podiumIds()
        tournamentBracket.champion = podium.first?.let { playerName(it) } ?: "FINAL BELUM"
        tournamentBracket.runnerUp = podium.second?.let { playerName(it) } ?: "MENUNGGU FINAL"
        tournamentBracket.thirdPlace = podium.third?.let { playerName(it) } ?: "MENUNGGU JUARA 3"
        tournamentBracket.invalidate()
    }

    private fun persistMatchScores() {
        getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
            .putInt("scene_score_a", sceneGraphics.scoreA)
            .putInt("scene_score_b", sceneGraphics.scoreB).apply()
        sceneGraphics.invalidate()
    }

    private fun adjustMatchScore(playerA: Boolean, delta: Int) {
        if (playerA) sceneGraphics.scoreA = (sceneGraphics.scoreA + delta).coerceIn(0, 99)
        else sceneGraphics.scoreB = (sceneGraphics.scoreB + delta).coerceIn(0, 99)
        persistMatchScores()
        selectedMatchId?.let { playerMatchLibrary.updateScore(it, sceneGraphics.scoreA, sceneGraphics.scoreB) }
        refreshTournamentBracket()
        status.text = "SKOR ${sceneGraphics.teamA}: ${sceneGraphics.scoreA}  •  ${sceneGraphics.teamB}: ${sceneGraphics.scoreB}"
    }

    private fun confirmEndMatch() {
        AlertDialog.Builder(this)
            .setTitle("Akhiri pertandingan?")
            .setMessage("Skor akhir ${sceneGraphics.teamA} ${sceneGraphics.scoreA} – ${sceneGraphics.scoreB} ${sceneGraphics.teamB}. Tampilkan hasil dan pemenang di siaran?")
            .setNegativeButton("LANJUT MATCH", null)
            .setPositiveButton("AKHIRI & TAMPILKAN HASIL") { _, _ ->
                val matchId = selectedMatchId
                if (matchId.isNullOrBlank()) {
                    Toast.makeText(this, "Pilih pertandingan dari bagan atau mulai Match Berikutnya sebelum menyimpan hasil.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val activeMatch = playerMatchLibrary.matches().firstOrNull { it.id == matchId }
                if (activeMatch == null || activeMatch.state == "COMPLETED") {
                    selectedMatchId = null
                    Toast.makeText(this, "Match tidak ditemukan atau sudah selesai. Pilih match aktif berikutnya.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                persistMatchScores()
                val winnerId = playerMatchLibrary.finishMatchAndAdvance(matchId, sceneGraphics.scoreA, sceneGraphics.scoreB)
                if (winnerId == null) {
                    val message = if (sceneGraphics.scoreA == sceneGraphics.scoreB)
                        "Skor seri belum dapat menentukan pemenang. Ubah skor sebelum mengakhiri match."
                    else "Match tidak berhasil disimpan. Periksa kembali daftar pertandingan, lalu coba lagi."
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                refreshTournamentBracket()
                selectedMatchId = null
                sceneGraphics.playerAImage = loadPlayerBitmap(playerAUri)
                sceneGraphics.playerBImage = loadPlayerBitmap(playerBUri)
                applyScene("HASIL")
                val winner = when {
                    sceneGraphics.scoreA > sceneGraphics.scoreB -> sceneGraphics.teamA
                    sceneGraphics.scoreB > sceneGraphics.scoreA -> sceneGraphics.teamB
                    else -> "HASIL SERI"
                }
                status.text = if (winner == "HASIL SERI") "PERTANDINGAN BERAKHIR • HASIL SERI"
                    else "PEMENANG: $winner • skor & babak berikutnya tersimpan di DAFTAR MATCH"
            }.show()
    }

    private fun returnToMatch() {
        persistMatchScores()
        applyScene("MATCH")
        status.text = "Kembali ke MATCH • skor tetap ${sceneGraphics.scoreA} - ${sceneGraphics.scoreB}"
    }

    private fun startNextMatch() {
        refreshTournamentBracket()
        val nextMatch = playerMatchLibrary.nextUpcomingMatch()
        if (nextMatch != null) {
            val playerMap = playerMatchLibrary.players().associateBy { it.id }
            val a = playerMap[nextMatch.playerAId]
            val b = playerMap[nextMatch.playerBId]
            sceneGraphics.teamA = a?.name ?: "PLAYER 1"
            sceneGraphics.teamB = b?.name ?: "PLAYER 2"
            sceneGraphics.headline = nextMatch.eventName
            playerAUri = a?.photoUri?.let { Uri.parse(it) }
            playerBUri = b?.photoUri?.let { Uri.parse(it) }
            sceneGraphics.playerAImage = loadPlayerBitmap(playerAUri)
            sceneGraphics.playerBImage = loadPlayerBitmap(playerBUri)
            sceneGraphics.scoreA = nextMatch.scoreA
            sceneGraphics.scoreB = nextMatch.scoreB
            selectedMatchId = nextMatch.id
            persistMatchScores()
            playerMatchLibrary.setMatchState(nextMatch.id, "SELECTED")
            refreshTournamentBracket()
            applyScene("VS PLAYER")
            status.text = "MATCH BERIKUTNYA • ${sceneGraphics.teamA} vs ${sceneGraphics.teamB}"
            return
        }
        val tournamentChampion = playerMatchLibrary.championId()
        val tournamentMatches = playerMatchLibrary.matches().any {
            it.eventName.startsWith("BABAK ", true) ||
                it.eventName.startsWith("WINNERS BRACKET", true) ||
                it.eventName.startsWith("LOSERS BRACKET", true) ||
                it.eventName.startsWith("ROUND ROBIN", true) ||
                it.eventName.startsWith("GRAND FINAL", true) ||
                it.eventName.startsWith("RESET FINAL", true)
        }
        if (tournamentMatches) {
            if (!tournamentChampion.isNullOrBlank()) {
                val playerNames = playerMatchLibrary.players().associate { it.id to it.name }
                val championName = playerNames[tournamentChampion] ?: "Belum tersedia"
                if (playerMatchLibrary.tournamentFormat() == "SINGLE_ELIMINATION") {
                    val podium = playerMatchLibrary.podiumIds()
                    val first = playerNames[podium.first] ?: "Belum tersedia"
                    val second = playerNames[podium.second] ?: "Belum tersedia"
                    val third = playerNames[podium.third] ?: "Belum tersedia"
                    AlertDialog.Builder(this)
                        .setTitle("TURNAMEN SELESAI")
                        .setMessage("JUARA 1: $first\\nJUARA 2: $second\\nJUARA 3: $third")
                        .setPositiveButton("LIHAT PODIUM") { _, _ -> showTournamentPodiumOnProgram() }
                        .setNegativeButton("TUTUP", null)
                        .show()
                    status.text = "TURNAMEN SELESAI • podium Single Elimination dihitung dari bagan."
                } else {
                    AlertDialog.Builder(this)
                        .setTitle("TURNAMEN SELESAI")
                        .setMessage("JUARA: $championName\\nFormat: ${playerMatchLibrary.tournamentFormat()}")
                        .setPositiveButton("TUTUP", null)
                        .show()
                    status.text = "TURNAMEN SELESAI • JUARA: $championName"
                }
            } else {
                AlertDialog.Builder(this)
                    .setTitle("BELUM ADA MATCH BERIKUTNYA")
                    .setMessage("Bagan turnamen masih aktif, tetapi tidak ditemukan match UPCOMING. Periksa EDITOR BAGAN dan DAFTAR MATCH. Match manual tidak dibuat agar bagan tidak terpisah.")
                    .setPositiveButton("OK", null)
                    .show()
                status.text = "PERIKSA BAGAN • tidak ada match berikutnya yang bisa dimulai."
            }
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Pertandingan berikutnya?")
            .setMessage("Belum ada match UPCOMING di daftar. Buat pertandingan baru atau lanjutkan dengan pasangan pemain saat ini?")
            .setNegativeButton("BATAL", null)
            .setPositiveButton("GUNAKAN PASANGAN SAAT INI") { _, _ ->
                sceneGraphics.scoreA = 0
                sceneGraphics.scoreB = 0
                persistMatchScores()
                sceneGraphics.playerAImage = loadPlayerBitmap(playerAUri)
                sceneGraphics.playerBImage = loadPlayerBitmap(playerBUri)
                applyScene("VS PLAYER")
                status.text = "PERTANDINGAN BARU SIAP • skor 0 - 0"
            }
            .setNeutralButton("BUAT MATCH") { _, _ -> showPlayerInput() }
            .show()
    }

    private fun savePlayerPhoto(uri: Uri?, playerA: Boolean) {
        if (uri == null) return
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
        if (playerA) {
            playerAUri = uri
            sceneGraphics.playerAImage = loadPlayerBitmap(uri)
        } else {
            playerBUri = uri
            sceneGraphics.playerBImage = loadPlayerBitmap(uri)
        }
        getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
            .putString(if (playerA) "player_a_photo" else "player_b_photo", uri.toString()).apply()
        sceneGraphics.invalidate()
        status.text = if (playerA) "Foto Player 1 tersimpan." else "Foto Player 2 tersimpan."
    }

    private fun loadPlayerBitmap(uri: Uri?): Bitmap? {
        if (uri == null) return null
        return try { contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) } } catch (_: Exception) { null }
    }

    private var tournamentPhotoIndex = -1
    private val tournamentPhotoPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null && tournamentPhotoIndex >= 0) {
            try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
            val prefs = getSharedPreferences("ds_live_tournament", MODE_PRIVATE)
            val photos = JSONArray(prefs.getString("photos", "[]") ?: "[]")
            while (photos.length() <= tournamentPhotoIndex) photos.put("")
            photos.put(tournamentPhotoIndex, uri.toString())
            prefs.edit().putString("photos", photos.toString()).apply()
            Toast.makeText(this, "Foto pemain " + (tournamentPhotoIndex + 1) + " tersimpan", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showSingleEliminationMenu() {
        val actions = arrayOf(
            "1. EDIT PESERTA / FOTO / ACAK BAGAN",
            "2. PILIH MATCH DARI BAGAN",
            "3. MULAI / LANJUTKAN MATCH BERIKUTNYA",
            "4. TAMPILKAN VS PLAYER",
            "5. AKHIRI MATCH / SIMPAN HASIL",
            "6. TAMPILKAN / SEMBUNYIKAN BAGAN",
            "7. ATUR POSISI / UKURAN BAGAN",
            "8. LIHAT HASIL TURNAMEN",
            "9. AKHIRI TURNAMEN • TAMPILKAN PARA JUARA",
            "10. TURNAMEN BARU • ARSIPKAN HASIL LAMA",
            "11. RIWAYAT TURNAMEN"
        )
        AlertDialog.Builder(this)
            .setTitle("SINGLE ELIMINATION • KONTROL TURNAMEN")
            .setItems(actions) { _, which ->
                when (which) {
                    0 -> showTournamentEditor()
                    1 -> showSavedMatchPicker()
                    2 -> startNextMatch()
                    3 -> {
                        val matchId = selectedMatchId
                        val match = matchId?.let { id -> playerMatchLibrary.matches().firstOrNull { it.id == id } }
                        if (match == null) {
                            selectedMatchId = null
                            Toast.makeText(this, "Belum ada match aktif. Pilih match dari bagan atau tekan MULAI MATCH BERIKUTNYA.", Toast.LENGTH_LONG).show()
                        } else if (match.state == "COMPLETED") {
                            Toast.makeText(this, "Match ini sudah selesai. Pilih match berikutnya untuk menampilkan VS Player.", Toast.LENGTH_LONG).show()
                        } else {
                            val playerMap = playerMatchLibrary.players().associateBy { it.id }
                            val a = playerMap[match.playerAId]
                            val b = playerMap[match.playerBId]
                            sceneGraphics.teamA = a?.name ?: "PLAYER 1"
                            sceneGraphics.teamB = b?.name ?: "PLAYER 2"
                            sceneGraphics.headline = match.eventName
                            playerAUri = a?.photoUri?.let { Uri.parse(it) }
                            playerBUri = b?.photoUri?.let { Uri.parse(it) }
                            sceneGraphics.playerAImage = loadPlayerBitmap(playerAUri)
                            sceneGraphics.playerBImage = loadPlayerBitmap(playerBUri)
                            sceneGraphics.scoreA = match.scoreA
                            sceneGraphics.scoreB = match.scoreB
                            playerMatchLibrary.setMatchState(match.id, "SELECTED")
                            getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
                                .putString("scene_team_a", sceneGraphics.teamA)
                                .putString("scene_team_b", sceneGraphics.teamB)
                                .putString("scene_headline", sceneGraphics.headline)
                                .putString("player_a_photo", playerAUri?.toString())
                                .putString("player_b_photo", playerBUri?.toString()).apply()
                            persistMatchScores()
                            refreshTournamentBracket()
                            applyScene("VS PLAYER")
                        }
                    }
                    4 -> confirmEndMatch()
                    5 -> {
                        tournamentBracket.visibleBracket = !tournamentBracket.visibleBracket
                        status.text = if (tournamentBracket.visibleBracket) "Bagan turnamen tampil di PROGRAM OUTPUT" else "Bagan turnamen disembunyikan"
                    }
                    6 -> AlertDialog.Builder(this).setTitle("PENGATURAN BAGAN")
                        .setItems(arrayOf("POSISI KIRI / KANAN", "UKURAN NORMAL / BESAR")) { _, setting ->
                            if (setting == 0) {
                                val lp = tournamentBracket.layoutParams as FrameLayout.LayoutParams
                                lp.gravity = if (lp.gravity and Gravity.END == Gravity.END) Gravity.TOP or Gravity.START else Gravity.TOP or Gravity.END
                                tournamentBracket.layoutParams = lp
                                status.text = "Posisi bagan diperbarui"
                            } else {
                                val lp = tournamentBracket.layoutParams as FrameLayout.LayoutParams
                                val big = lp.width < dp(500)
                                lp.width = dp(if (big) 560 else 420)
                                lp.height = dp(if (big) 315 else 240)
                                tournamentBracket.layoutParams = lp
                                status.text = if (big) "Bagan ukuran besar" else "Bagan ukuran normal"
                            }
                        }.setNegativeButton("KEMBALI", null).show()
                    7 -> {
                        refreshTournamentBracket()
                        val podium = playerMatchLibrary.podiumIds()
                        val ids = listOf(podium.first, podium.second, podium.third)
                        val playerNames = playerMatchLibrary.players().associate { it.id to it.name }
                        val labels = ids.mapIndexed { index, id ->
                            (index + 1).toString() + ". " + (id?.let { playerNames[it] } ?: "BELUM DITENTUKAN")
                        }
                        AlertDialog.Builder(this).setTitle("HASIL SINGLE ELIMINATION")
                            .setMessage(labels.joinToString("\n"))
                            .setPositiveButton("OK", null).show()
                    }
                    8 -> showTournamentPodiumOnProgram()
                    9 -> confirmStartNewTournament()
                    10 -> showTournamentHistory()
                }
            }
            .setNegativeButton("TUTUP", null)
            .show()
    }

    /**
     * Starts a clean tournament session only after the operator confirms.
     * Existing matches are archived first, including unfinished matches, so no result is silently lost.
     */
    private fun confirmStartNewTournament() {
        val current = playerMatchLibrary.matches()
        val unfinished = current.count { it.state != "COMPLETED" }
        val message = when {
            current.isEmpty() -> "Belum ada turnamen aktif. Buat bagan baru dengan daftar peserta baru?"
            unfinished > 0 -> "Masih ada $unfinished pertandingan yang belum selesai. Data turnamen saat ini akan disimpan ke RIWAYAT TURNAMEN, lalu bagan aktif dikosongkan. Lanjutkan?"
            else -> "Turnamen sebelumnya akan disimpan ke RIWAYAT TURNAMEN. Hasil lama tetap bisa dilihat, lalu kamu dapat memasukkan peserta baru. Lanjutkan?"
        }
        AlertDialog.Builder(this)
            .setTitle("MULAI TURNAMEN BARU?")
            .setMessage(message)
            .setNegativeButton("BATAL", null)
            .setPositiveButton("ARSIPKAN & LANJUT") { _, _ ->
                val archived = playerMatchLibrary.archiveCurrentTournament()
                selectedMatchId = null
                val tournamentPrefs = getSharedPreferences("ds_live_tournament", MODE_PRIVATE)
                tournamentPrefs.edit()
                    .putString("names", "[]")
                    .putString("photos", "[]")
                    .apply()
                playerAUri = null
                playerBUri = null
                sceneGraphics.teamA = "PLAYER 1"
                sceneGraphics.teamB = "PLAYER 2"
                sceneGraphics.headline = "TURNAMEN BARU"
                sceneGraphics.scoreA = 0
                sceneGraphics.scoreB = 0
                sceneGraphics.playerAImage = null
                sceneGraphics.playerBImage = null
                sceneGraphics.podiumFirst = ""
                sceneGraphics.podiumSecond = ""
                sceneGraphics.podiumThird = ""
                tournamentBracket.visibleBracket = false
                tournamentBracket.titleText = "DS GAME • TURNAMEN"
                getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
                    .putString("scene_team_a", "PLAYER 1")
                    .putString("scene_team_b", "PLAYER 2")
                    .putString("scene_headline", "TURNAMEN BARU")
                    .remove("player_a_photo")
                    .remove("player_b_photo")
                    .apply()
                refreshTournamentBracket()
                applyScene("MULAI")
                status.text = if (archived) "Turnamen lama masuk arsip • profil pemain tetap tersimpan • siap membuat turnamen baru."
                    else "Sesi turnamen siap • masukkan peserta baru."
                showTournamentEditor()
            }
            .show()
    }

    private fun showTournamentHistory() {
        val history = playerMatchLibrary.tournamentHistoryLabels()
        if (history.isEmpty()) {
            AlertDialog.Builder(this).setTitle("RIWAYAT TURNAMEN")
                .setMessage("Belum ada turnamen yang diarsipkan. Gunakan menu TURNAMEN BARU setelah ada data turnamen.")
                .setPositiveButton("OK", null).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("RIWAYAT TURNAMEN • TERBARU DI ATAS")
            .setItems(history.toTypedArray()) { _, index ->
                val details = playerMatchLibrary.tournamentHistoryDetails(index)
                    ?: "Rincian arsip tidak tersedia."
                AlertDialog.Builder(this)
                    .setTitle("RINCIAN TURNAMEN LAMA")
                    .setMessage(details)
                    .setPositiveButton("TUTUP", null)
                    .show()
            }
            .setPositiveButton("TUTUP", null)
            .show()
    }

    private fun showTournamentPodiumOnProgram() {
        val championId = playerMatchLibrary.championId()
        if (championId.isNullOrBlank()) {
            AlertDialog.Builder(this).setTitle("TURNAMEN BELUM SELESAI")
                .setMessage("Selesaikan seluruh pertandingan final terlebih dahulu. Setelah juara ditentukan, podium dapat ditampilkan di layar siaran.")
                .setPositiveButton("OK", null).show()
            return
        }
        val podium = playerMatchLibrary.podiumIds()
        val playerMap = playerMatchLibrary.players().associateBy { it.id }
        val names = playerMap.mapValues { it.value.name }
        val first = podium.first?.let { names[it] } ?: "BELUM DITENTUKAN"
        val second = podium.second?.let { names[it] } ?: "BELUM DITENTUKAN"
        val third = podium.third?.let { names[it] } ?: "BELUM DITENTUKAN"
        fun loadPodiumPhoto(playerId: String?): Bitmap? {
            val photoUri = playerId?.let { playerMap[it]?.photoUri } ?: return null
            return try {
                contentResolver.openInputStream(Uri.parse(photoUri))?.use { BitmapFactory.decodeStream(it) }
            } catch (_: Exception) { null }
        }
        if (podium.first == null || podium.second == null) {
            Toast.makeText(this, "Data juara 1 dan 2 belum lengkap.", Toast.LENGTH_LONG).show()
            return
        }
        sceneGraphics.podiumFirst = first
        sceneGraphics.podiumSecond = second
        sceneGraphics.podiumThird = third
        sceneGraphics.podiumFirstImage = loadPodiumPhoto(podium.first)
        sceneGraphics.podiumSecondImage = loadPodiumPhoto(podium.second)
        sceneGraphics.podiumThirdImage = loadPodiumPhoto(podium.third)
        sceneGraphics.headline = "HASIL TURNAMEN • SINGLE ELIMINATION"
        applyScene("PODIUM")
        status.text = "PODIUM TURNAMEN DITAMPILKAN • JUARA 1: $first • JUARA 2: $second • JUARA 3: $third"
    }

    private fun showTournamentTypeMenu() {
        val options = arrayOf(
            "SINGLE ELIMINATION",
            "DOUBLE ELIMINATION",
            "ROUND ROBIN",
            "LIHAT KLASEMEN ROUND ROBIN"
        )
        AlertDialog.Builder(this)
            .setTitle("DS TOURNAMENT • PILIH JENIS")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showTournamentEditor("SINGLE_ELIMINATION")
                    1 -> showTournamentEditor("DOUBLE_ELIMINATION")
                    2 -> showTournamentEditor("ROUND_ROBIN")
                    3 -> showRoundRobinStandings()
                }
            }
            .setNegativeButton("TUTUP", null)
            .show()
    }

    private fun showRoundRobinStandings() {
        if (playerMatchLibrary.tournamentFormat() != "ROUND_ROBIN") {
            AlertDialog.Builder(this).setTitle("KLASEMEN ROUND ROBIN")
                .setMessage("Belum ada turnamen Round Robin aktif. Buat turnamen Round Robin dahulu.")
                .setPositiveButton("OK", null).show()
            return
        }
        val names = playerMatchLibrary.players().associate { it.id to it.name }
        val rows = playerMatchLibrary.roundRobinStandings().mapIndexed { index, standing ->
            "${index + 1}. ${names[standing.playerId] ?: "Pemain"} • ${standing.points} poin • ${standing.wins} menang / ${standing.losses} kalah • skor ${standing.pointsFor}:${standing.pointsAgainst}"
        }
        AlertDialog.Builder(this).setTitle("KLASEMEN • ROUND ROBIN")
            .setMessage(if (rows.isEmpty()) "Belum ada hasil pertandingan." else rows.joinToString("\\n"))
            .setPositiveButton("SELESAI", null).show()
    }

    private fun showTournamentEditor(format: String = "SINGLE_ELIMINATION") {
        val prefs = getSharedPreferences("ds_live_tournament", MODE_PRIVATE)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        root.addView(TextView(this).apply { text = "$format • EDITOR PESERTA DAN BAGAN"; textSize = 17f; setTextColor(Color.CYAN) })
        val supportedTournamentType = format
        val count = EditText(this).apply { hint = "Jumlah peserta 2–128"; inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText(prefs.getInt("count", 8).coerceAtLeast(2).toString()) }
        root.addView(count)
        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(rows)
        val fields = mutableListOf<EditText>()
        fun makeRows() {
            rows.removeAllViews(); fields.clear()
            val n = (count.text.toString().toIntOrNull() ?: 8).coerceIn(2, 128)
            val savedNames = JSONArray(prefs.getString("names", "[]") ?: "[]")
            val savedPhotos = JSONArray(prefs.getString("photos", "[]") ?: "[]")
            for (i in 0 until n) {
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                val field = EditText(this).apply { hint = "Nama pemain " + (i + 1); setText(savedNames.optString(i).takeIf { it.isNotBlank() } ?: ("PLAYER " + (i + 1))); textSize = 14f }
                fields.add(field); row.addView(field, LinearLayout.LayoutParams(0, dp(46), 1f))
                row.addView(makeButton(if (savedPhotos.optString(i).isNotBlank()) "FOTO ✓" else "FOTO") { tournamentPhotoIndex = i; tournamentPhotoPicker.launch(arrayOf("image/*")) }, LinearLayout.LayoutParams(dp(62), dp(38)))
                rows.addView(row)
            }
        }
        root.addView(makeButton("BUAT DAFTAR PESERTA") { makeRows() })
        makeRows()
        val scroll = ScrollView(this).apply { addView(root) }
        val dialog = AlertDialog.Builder(this).setView(scroll).setPositiveButton("SIMPAN & ACAK BAGAN", null).setNegativeButton("BATAL", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = (count.text.toString().toIntOrNull() ?: 8).coerceIn(2, 128)
                if (fields.size != n) { makeRows(); Toast.makeText(this, "Daftar dibuat ulang, isi nama lalu simpan", Toast.LENGTH_LONG).show(); return@setOnClickListener }
                val names = JSONArray(); fields.forEach { names.put(it.text.toString().trim().ifBlank { "PLAYER" }) }
                prefs.edit().putInt("count", n).putString("names", names.toString())
                    .putString("tournament_type", supportedTournamentType).apply()
                val photos = JSONArray(prefs.getString("photos", "[]") ?: "[]")
                val roster = fields.mapIndexed { i, field ->
                    playerMatchLibrary.saveTournamentPlayer(field.text.toString(), photos.optString(i).takeIf { it.isNotBlank() })
                }
                try {
                    when (format) {
                        "SINGLE_ELIMINATION" -> playerMatchLibrary.createSingleEliminationBracket(roster.map { it.id }, shuffle = true)
                        "DOUBLE_ELIMINATION" -> playerMatchLibrary.createDoubleEliminationBracket(roster.map { it.id }, shuffle = true)
                        "ROUND_ROBIN" -> playerMatchLibrary.createRoundRobinBracket(roster.map { it.id }, shuffle = false)
                        else -> error("Format turnamen tidak dikenal")
                    }
                } catch (error: Exception) {
                    Toast.makeText(this, error.message ?: "Gagal membuat bagan", Toast.LENGTH_LONG).show()
                    return@setOnClickListener
                }
                val firstMatch = playerMatchLibrary.nextUpcomingMatch()
                tournamentBracket.titleText = "DS GAME • TURNAMEN"
                refreshTournamentBracket()
                if (firstMatch != null) {
                    val playerMap = playerMatchLibrary.players().associateBy { it.id }
                    val a = playerMap[firstMatch.playerAId]
                    val b = playerMap[firstMatch.playerBId]
                    sceneGraphics.teamA = a?.name ?: "PLAYER 1"
                    sceneGraphics.teamB = b?.name ?: "PLAYER 2"
                    playerAUri = a?.photoUri?.let { Uri.parse(it) }
                    playerBUri = b?.photoUri?.let { Uri.parse(it) }
                    sceneGraphics.headline = firstMatch.eventName
                    sceneGraphics.scoreA = firstMatch.scoreA
                    sceneGraphics.scoreB = firstMatch.scoreB
                    sceneGraphics.playerAImage = loadPlayerBitmap(playerAUri)
                    sceneGraphics.playerBImage = loadPlayerBitmap(playerBUri)
                    selectedMatchId = firstMatch.id
                    playerMatchLibrary.setMatchState(firstMatch.id, "SELECTED")
                    persistMatchScores()
                    refreshTournamentBracket()
                    applyScene("VS PLAYER")
                }
                status.text = "Bagan diacak dan disimpan • ${roster.size} peserta • BYE dan babak berikutnya dihitung otomatis"
                Toast.makeText(this, "Data turnamen tersimpan", Toast.LENGTH_LONG).show()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun showPlayerInput() {
        val prefs = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
        val nameA = EditText(this).apply { hint = "Nama Player 1"; setSingleLine(true); setText(sceneGraphics.teamA) }
        val nameB = EditText(this).apply { hint = "Nama Player 2"; setSingleLine(true); setText(sceneGraphics.teamB) }
        val event = EditText(this).apply { hint = "Nama turnamen / pertandingan"; setSingleLine(true); setText(sceneGraphics.headline) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
            addView(nameA); addView(nameB); addView(event)
            addView(makeButton("PILIH FOTO PLAYER 1") { playerAImagePicker.launch(arrayOf("image/*")) })
            addView(makeButton("PILIH FOTO PLAYER 2") { playerBImagePicker.launch(arrayOf("image/*")) })
            addView(makeButton("PILIH PEMAIN TERSIMPAN") { showSavedPlayerPicker(nameA, nameB) })
        }
        AlertDialog.Builder(this).setTitle("DATA PEMAIN")
            .setMessage("Pilih pemain tersimpan atau masukkan pemain baru. Profil disimpan lokal di Fold3.")
            .setView(box).setNegativeButton("BATAL", null)
            .setPositiveButton("SIMPAN & BUAT MATCH") { _, _ ->
                sceneGraphics.teamA = nameA.text.toString().trim().ifBlank { "PLAYER 1" }
                sceneGraphics.teamB = nameB.text.toString().trim().ifBlank { "PLAYER 2" }
                sceneGraphics.headline = event.text.toString().trim().ifBlank { "DS GAME" }
                val activeTournament = playerMatchLibrary.matches().any {
                    (it.eventName.startsWith("BABAK ", true) || it.eventName.startsWith("JUARA 3", true) ||
                        it.eventName.startsWith("WINNERS BRACKET", true) || it.eventName.startsWith("LOSERS BRACKET", true) ||
                        it.eventName.startsWith("ROUND ROBIN", true) || it.eventName.startsWith("GRAND FINAL", true) ||
                        it.eventName.startsWith("RESET FINAL", true)) && it.state != "COMPLETED"
                } && playerMatchLibrary.championId().isNullOrBlank()
                if (activeTournament) {
                    Toast.makeText(this, "Turnamen Single Elimination masih berjalan. Selesaikan bagan dahulu agar match manual tidak bercampur dengan jadwal turnamen.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                val a = playerMatchLibrary.savePlayer(sceneGraphics.teamA, playerAUri?.toString())
                val b = playerMatchLibrary.savePlayer(sceneGraphics.teamB, playerBUri?.toString())
                playerMatchLibrary.saveMatch(a.id, b.id, sceneGraphics.headline)
                prefs.edit().putString("scene_team_a", sceneGraphics.teamA)
                    .putString("scene_team_b", sceneGraphics.teamB)
                    .putString("scene_headline", sceneGraphics.headline).apply()
                sceneGraphics.playerAImage = loadPlayerBitmap(playerAUri)
                sceneGraphics.playerBImage = loadPlayerBitmap(playerBUri)
                status.text = "Profil pemain tersimpan • pertandingan ditambahkan ke daftar."
                Toast.makeText(this, "Pemain dan pertandingan tersimpan.", Toast.LENGTH_SHORT).show()
            }.setNeutralButton("DAFTAR MATCH") { _, _ -> showSavedMatchPicker() }
            .show()
    }

    private fun showSavedPlayerPicker(nameA: EditText, nameB: EditText) {
        val players = playerMatchLibrary.players()
        if (players.isEmpty()) {
            Toast.makeText(this, "Belum ada pemain tersimpan. Simpan pemain pertama dahulu.", Toast.LENGTH_LONG).show()
            return
        }
        val labels = players.map { it.name }.toTypedArray()
        AlertDialog.Builder(this).setTitle("PILIH PLAYER 1")
            .setItems(labels) { _, first ->
                val a = players[first]
                nameA.setText(a.name)
                playerAUri = a.photoUri?.let { Uri.parse(it) }
                sceneGraphics.playerAImage = loadPlayerBitmap(playerAUri)
                AlertDialog.Builder(this).setTitle("PILIH PLAYER 2")
                    .setItems(labels) { _, second ->
                        val b = players[second]
                        nameB.setText(b.name)
                        playerBUri = b.photoUri?.let { Uri.parse(it) }
                        sceneGraphics.playerBImage = loadPlayerBitmap(playerBUri)
                        status.text = "Pemain dipilih: ${a.name} vs ${b.name}"
                    }.setNegativeButton("BATAL", null).show()
            }.setNegativeButton("BATAL", null).show()
    }

    private fun showSavedMatchPicker() {
        val matches = playerMatchLibrary.matches().sortedWith(
            compareBy<StudioMatch> {
                Regex("BABAK\\s+(\\d+)", RegexOption.IGNORE_CASE)
                    .find(it.eventName)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE
            }.thenBy {
                Regex("MATCH\\s+(\\d+)", RegexOption.IGNORE_CASE)
                    .find(it.eventName)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE
            }
        )
        val players = playerMatchLibrary.players().associateBy { it.id }
        if (matches.isEmpty()) {
            AlertDialog.Builder(this).setTitle("DAFTAR PERTANDINGAN")
                .setMessage("Belum ada pertandingan tersimpan.")
                .setPositiveButton("OK", null).show()
            return
        }
        val labels = matches.map { match ->
            "${match.eventName} • ${players[match.playerAId]?.name ?: "Player 1"} vs ${players[match.playerBId]?.name ?: if (match.playerBId.isBlank()) "BYE" else "Player 2"} • ${when (match.state) { "SELECTED" -> "SEDANG DIPILIH"; "UPCOMING" -> "BELUM DIMULAI"; "COMPLETED" -> "SELESAI"; else -> match.state }}"
        }.toTypedArray()
        AlertDialog.Builder(this).setTitle("DAFTAR MATCH • pilih untuk tindakan")
            .setItems(labels) { _, index ->
                val match = matches[index]
                val isBracketMatch = match.eventName.startsWith("BABAK ", true) ||
                    match.eventName.startsWith("JUARA 3", true)
                // Bracket-generated matches must not be deleted individually:
                // doing so would break winner advancement and podium calculation.
                val actions = if (isBracketMatch) arrayOf("PILIH / TAMPILKAN MATCH")
                    else arrayOf("PILIH / TAMPILKAN MATCH", "HAPUS MATCH INI")
                AlertDialog.Builder(this).setTitle(labels[index])
                    .setItems(actions) { _, action ->
                        if (action == 1) {
                            AlertDialog.Builder(this).setTitle("HAPUS PERTANDINGAN?")
                                .setMessage("Data pertandingan ini akan dihapus. Profil pemain tetap tersimpan.")
                                .setNegativeButton("BATAL", null)
                                .setPositiveButton("HAPUS") { _, _ ->
                                    playerMatchLibrary.deleteMatch(match.id)
                                    if (selectedMatchId == match.id) selectedMatchId = null
                                    Toast.makeText(this, "Pertandingan dihapus.", Toast.LENGTH_SHORT).show()
                                    showSavedMatchPicker()
                                }.show()
                        } else {
                            if (match.state == "COMPLETED") {
                                val winnerName = players[match.winnerId]?.name ?: "PEMENANG"
                                Toast.makeText(this, "Match sudah selesai. Pemenang: $winnerName • hasil tetap tersimpan.", Toast.LENGTH_LONG).show()
                                return@setItems
                            }
                            val a = players[match.playerAId]
                            val b = players[match.playerBId]
                            sceneGraphics.teamA = a?.name ?: "PLAYER 1"
                            sceneGraphics.teamB = b?.name ?: "PLAYER 2"
                            sceneGraphics.headline = match.eventName
                            playerAUri = a?.photoUri?.let { Uri.parse(it) }
                            playerBUri = b?.photoUri?.let { Uri.parse(it) }
                            sceneGraphics.playerAImage = loadPlayerBitmap(playerAUri)
                            sceneGraphics.playerBImage = loadPlayerBitmap(playerBUri)
                            sceneGraphics.scoreA = 0
                            sceneGraphics.scoreB = 0
                            // Do not persist this temporary zero against the previously selected match.
                            getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
                                .putString("scene_team_a", sceneGraphics.teamA)
                                .putString("scene_team_b", sceneGraphics.teamB)
                                .putString("scene_headline", sceneGraphics.headline)
                                .putString("player_a_photo", playerAUri?.toString())
                                .putString("player_b_photo", playerBUri?.toString()).apply()
                            selectedMatchId = match.id
                            sceneGraphics.scoreA = match.scoreA
                            sceneGraphics.scoreB = match.scoreB
                            persistMatchScores()
                            playerMatchLibrary.setMatchState(match.id, "SELECTED")
                            refreshTournamentBracket()
                            applyScene("VS PLAYER")
                            status.text = "MATCH DIPILIH • ${sceneGraphics.teamA} vs ${sceneGraphics.teamB}"
                        }
                    }.setNegativeButton("KEMBALI", null).show()
            }
            .setNegativeButton("TUTUP", null)
            .setNeutralButton("HAPUS SEMUA") { _, _ ->
                val hasTournamentBracket = matches.any {
                    it.eventName.startsWith("BABAK ", true) || it.eventName.startsWith("JUARA 3", true)
                }
                if (hasTournamentBracket) {
                    AlertDialog.Builder(this).setTitle("BAGAN TURNAMEN TERLINDUNGI")
                        .setMessage("Match dari bagan tidak dapat dihapus lewat menu ini karena akan merusak sinkronisasi babak, hasil, dan podium. Selesaikan turnamen terlebih dahulu.")
                        .setPositiveButton("OK", null).show()
                } else {
                    AlertDialog.Builder(this).setTitle("HAPUS SEMUA MATCH MANUAL?")
                        .setMessage("Semua jadwal manual akan dihapus. Profil pemain tetap tersimpan.")
                        .setNegativeButton("BATAL", null)
                        .setPositiveButton("HAPUS SEMUA") { _, _ ->
                            playerMatchLibrary.deleteAllMatches()
                            selectedMatchId = null
                            refreshTournamentBracket()
                            Toast.makeText(this, "Semua daftar pertandingan dihapus.", Toast.LENGTH_SHORT).show()
                            status.text = "Daftar pertandingan dikosongkan • profil pemain tetap aman."
                        }.show()
                }
            }.show()
    }

    private fun hidePlayerOverlay() {
        if (::sceneGraphics.isInitialized) {
            sceneGraphics.visibility = View.GONE
            status.text = "Overlay pemain disembunyikan • kamera dan live tetap berjalan."
        }
    }

    private fun showCameraReadiness() {
        val localReady = cameraProvider != null
        val message = buildString {
            append("CAMERA 1 / FOLD 3: ").append(if (localReady) "READY" else "BELUM SIAP").append("\n")
            append("CAMERA 2 / SUMBER REMOTE 1: ").append(if (isRemoteCameraReady(2)) "READY • VIDEO MASUK" else "BELUM SIAP / SINYAL HILANG").append("\n")
            append("CAMERA 3 / SUMBER REMOTE 2: ").append(if (isRemoteCameraReady(3)) "READY • VIDEO MASUK" else "BELUM SIAP / SINYAL HILANG").append("\n\n")
            append("Pastikan gambar bergerak dan framing benar pada preview setiap kamera tambahan (Android atau iPhone). Jika belum siap, sambungkan sebelum LIVE.")
        }
        AlertDialog.Builder(this).setTitle("CAMERA READINESS CHECK")
            .setMessage(message)
            .setPositiveButton("OK", null)
            .setNeutralButton("SAMBUNG CAM 2") { _, _ -> connectRemoteCamera(2) }
            .setNegativeButton("SAMBUNG CAM 3") { _, _ -> connectRemoteCamera(3) }
            .show()
    }

    private fun editSceneDetails() {
        val prefs = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
        val fields = listOf(
            EditText(this).apply { hint = "Judul / nama acara"; setSingleLine(true); setText(sceneGraphics.headline) },
            EditText(this).apply { hint = "Subjudul / keterangan"; setSingleLine(true); setText(sceneGraphics.subtitle) },
            EditText(this).apply { hint = "Nama pemain / tim 1"; setSingleLine(true); setText(sceneGraphics.teamA) },
            EditText(this).apply { hint = "Nama pemain / tim 2"; setSingleLine(true); setText(sceneGraphics.teamB) },
            EditText(this).apply { hint = "Skor tim 1"; inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText(sceneGraphics.scoreA.toString()) },
            EditText(this).apply { hint = "Skor tim 2"; inputType = android.text.InputType.TYPE_CLASS_NUMBER; setText(sceneGraphics.scoreB.toString()) }
        )
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
            fields.forEach { addView(it) }
        }
        AlertDialog.Builder(this)
            .setTitle("EDIT INFORMASI SCENE")
            .setMessage("Informasi ini dipakai pada tampilan MATCH dan HASIL. Judul dan subjudul dipakai pada MULAI dan ISTIRAHAT.")
            .setView(layout)
            .setNegativeButton("BATAL", null)
            .setPositiveButton("SIMPAN") { _, _ ->
                val title = fields[0].text.toString().trim().ifBlank { "DS GAME" }
                val sub = fields[1].text.toString().trim().ifBlank { "SIARAN SEGERA DIMULAI" }
                val a = fields[2].text.toString().trim().ifBlank { "PLAYER 1" }
                val b = fields[3].text.toString().trim().ifBlank { "PLAYER 2" }
                val sa = fields[4].text.toString().toIntOrNull()?.coerceIn(0, 99) ?: 0
                val sb = fields[5].text.toString().toIntOrNull()?.coerceIn(0, 99) ?: 0
                sceneGraphics.headline = title
                sceneGraphics.subtitle = sub
                sceneGraphics.teamA = a
                sceneGraphics.teamB = b
                sceneGraphics.scoreA = sa
                sceneGraphics.scoreB = sb
                prefs.edit().putString("scene_headline", title).putString("scene_subtitle", sub)
                    .putString("scene_team_a", a).putString("scene_team_b", b)
                    .putInt("scene_score_a", sa).putInt("scene_score_b", sb).apply()
                sceneGraphics.invalidate()
                status.text = "Informasi scene berhasil disimpan."
            }.show()
    }



    private fun savedScenes(): JSONArray {
        val raw = getSharedPreferences("ds_live_studio", MODE_PRIVATE).getString("saved_scenes", "[]") ?: "[]"
        return try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
    }

    private fun saveSceneDialog() {
        val input = EditText(this).apply { hint = "Contoh: LIVE UTAMA"; setSingleLine(true) }
        AlertDialog.Builder(this).setTitle("Simpan scene")
            .setMessage("Simpan layout kamera, posisi PIP, logo dan tulisan saat ini.")
            .setView(input).setNegativeButton("BATAL", null)
            .setPositiveButton("SIMPAN") { _, _ ->
                val scenes = savedScenes()
                val name = input.text.toString().trim().ifBlank { "SCENE " + (scenes.length() + 1) }
                val snapshot = JSONObject()
                snapshot.put("name", name)
                snapshot.put("cameraLayout", cameraLayoutMode)
                snapshot.put("pipWidth", remotePreviewWidthPercent)
                snapshot.put("pipGravity", remotePreviewGravity)
                snapshot.put("sceneTitle", sceneOverlay.text.toString())
                val elements = JSONArray()
                overlayViews.filter { it !== sceneOverlay }.forEach { view ->
                    val item = JSONObject()
                    item.put("x", view.left)
                    item.put("y", view.top)
                    item.put("width", view.width.takeIf { it > 0 } ?: dp(112))
                    item.put("height", view.height.takeIf { it > 0 } ?: dp(112))
                    if (view is TextView) {
                        item.put("type", "text")
                        item.put("text", view.text.toString())
                        item.put("textSize", view.textSize / resources.displayMetrics.scaledDensity)
                        item.put("running", view.tag == "running")
                    } else if (view is ImageView) {
                        item.put("type", "image")
                        item.put("path", view.tag as? String ?: "")
                    }
                    elements.put(item)
                }
                snapshot.put("elements", elements)
                val old = (0 until scenes.length()).firstOrNull {
                    scenes.optJSONObject(it)?.optString("name")?.equals(name, true) == true
                }
                if (old != null) scenes.put(old, snapshot) else scenes.put(snapshot)
                getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
                    .putString("saved_scenes", scenes.toString()).apply()
                status.text = "Scene '" + name + "' berhasil disimpan di HP ini."
                Toast.makeText(this, "Scene tersimpan.", Toast.LENGTH_SHORT).show()
            }.show()
    }

    private fun showSavedScenes() {
        val scenes = savedScenes()
        if (scenes.length() == 0) {
            AlertDialog.Builder(this).setTitle("Scene tersimpan")
                .setMessage("Belum ada scene. Atur kamera dan overlay, lalu tekan SIMPAN SCENE.")
                .setPositiveButton("OK", null).show()
            return
        }
        val names = Array(scenes.length()) { i ->
            scenes.optJSONObject(i)?.optString("name", "Scene " + (i + 1)) ?: "Scene " + (i + 1)
        }
        AlertDialog.Builder(this).setTitle("Pilih scene")
            .setItems(names) { _, which -> loadSavedScene(scenes.optJSONObject(which)) }
            .setNegativeButton("TUTUP", null)
            .setNeutralButton("HAPUS SCENE") { _, _ -> deleteSavedSceneDialog() }
            .show()
    }

    private fun deleteSavedSceneDialog() {
        val scenes = savedScenes()
        if (scenes.length() == 0) return
        val names = Array(scenes.length()) { i ->
            scenes.optJSONObject(i)?.optString("name", "Scene " + (i + 1)) ?: "Scene " + (i + 1)
        }
        AlertDialog.Builder(this).setTitle("Pilih scene yang dihapus")
            .setItems(names) { _, which ->
                val updated = JSONArray()
                for (i in 0 until scenes.length()) if (i != which) updated.put(scenes.getJSONObject(i))
                getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
                    .putString("saved_scenes", updated.toString()).apply()
                status.text = "Scene '" + names[which] + "' dihapus."
            }.setNegativeButton("BATAL", null).show()
    }

    private fun loadSavedScene(scene: JSONObject?) {
        if (scene == null) return
        try {
            overlayViews.toList().filter { it !== sceneOverlay }.forEach { view ->
                (view as? TextView)?.let { marqueeAnimators.remove(it)?.cancel() }
                view.clearAnimation()
                previewFrame.removeView(view)
            }
            overlayViews.removeAll { it !== sceneOverlay }
            sceneOverlay.text = scene.optString("sceneTitle", "DS LIVE STUDIO")
            cameraLayoutMode = scene.optString("cameraLayout", "PIP")
            remotePreviewWidthPercent = scene.optInt("pipWidth", 30).coerceIn(20, 40)
            remotePreviewGravity = scene.optInt("pipGravity", Gravity.TOP or Gravity.END)
            val elements = scene.optJSONArray("elements") ?: JSONArray()
            for (i in 0 until elements.length()) {
                val item = elements.optJSONObject(i) ?: continue
                val x = item.optInt("x", dp(12)).coerceAtLeast(0)
                val y = item.optInt("y", dp(12)).coerceAtLeast(0)
                val width = item.optInt("width", dp(112)).coerceAtLeast(dp(40))
                val height = item.optInt("height", dp(112)).coerceAtLeast(dp(40))
                val view: View = when (item.optString("type")) {
                    "text" -> {
                        val text = makeOverlayText(item.optString("text"), item.optDouble("textSize", 17.0).toFloat())
                        if (item.optBoolean("running")) text.tag = "running"
                        text.setOnClickListener { editText(text) }
                        text
                    }
                    "image" -> {
                        val path = item.optString("path")
                        val file = File(path)
                        if (!file.exists()) continue
                        ImageView(this).apply {
                            tag = path
                            setImageURI(Uri.fromFile(file))
                            scaleType = ImageView.ScaleType.FIT_CENTER
                        }
                    }
                    else -> continue
                }
                previewFrame.addView(view, FrameLayout.LayoutParams(width, height,
                    Gravity.TOP or Gravity.START).apply { leftMargin = x; topMargin = y })
                overlayViews.add(view)
                enableDragging(view)
                if (view is TextView && view.tag == "running") startMarquee(view)
            }
            setCameraLayout(cameraLayoutMode)
            status.text = "Scene '" + scene.optString("name") + "' berhasil dibuka."
        } catch (e: Exception) {
            status.text = "Gagal membuka scene: " + e.localizedMessage
        }
    }

    private fun toggleNetworkCamera() {
        if (networkServer != null) {
            networkHandler.removeCallbacksAndMessages(null)
            if (recording != null) recording?.stop()
            networkServer?.stop()
            networkServer = null
            latestJpeg = null
            companionRecordButton.isEnabled = false
            companionRecordButton.text = "REKAM CAMERA HP • NONAKTIF"
            status.text = "Mode kamera jaringan dimatikan."
            return
        }
        try {
            networkServer = LanCameraServer(8765) { latestJpeg }.also { it.start() }
            companionRecordButton.isEnabled = true
            companionRecordButton.text = "REKAM CAMERA HP • MULAI"
            val ip = localIpv4Address() ?: "IP tidak ditemukan"
            status.text = "KAMERA JARINGAN AKTIF • Wi-Fi sama • http://$ip:8765"
            AlertDialog.Builder(this).setTitle("HP ini menjadi kamera jaringan")
                .setMessage("Hubungkan HP utama ke Wi-Fi yang sama.\nAlamat kamera:\nhttp://$ip:8765\n\nPada HP studio, tekan CAMERA 2 atau CAMERA 3 lalu masukkan alamat IP ini.")
                .setPositiveButton("OK", null).show()
        } catch (e: Exception) {
            networkServer = null
            status.text = "Gagal memulai kamera jaringan: ${e.localizedMessage}"
        }
    }

    private fun toggleCompanionRecording() {
        if (networkServer == null) {
            Toast.makeText(this, "Aktifkan KAMERA HP INI terlebih dahulu.", Toast.LENGTH_SHORT).show()
            return
        }
        val activeRecording = recording
        if (activeRecording != null) {
            activeRecording.stop()
            companionRecordButton.text = "MENYIMPAN VIDEO CAMERA HP..."
            companionRecordButton.isEnabled = false
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Izin mikrofon diperlukan untuk merekam dengan suara.", Toast.LENGTH_LONG).show()
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
            return
        }
        val capture = videoCapture
        if (capture == null) {
            Toast.makeText(this, "Kamera belum siap. Tunggu beberapa saat.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val name = "DS_CAMERA_2_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis()) + ".mp4"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/DS Live Camera")
            }
            val output = MediaStoreOutputOptions.Builder(
                contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            ).setContentValues(values).build()
            val pending = capture.output.prepareRecording(this, output).withAudioEnabled()
            recording = pending.start(ContextCompat.getMainExecutor(this)) { event ->
                when (event) {
                    is VideoRecordEvent.Start -> {
                        companionRecordButton.text = "STOP REKAM CAMERA HP"
                        companionRecordButton.isEnabled = true
                        status.text = "● CAMERA HP MEREKAM • Kamera depan/belakang tetap dikirim ke Fold3"
                    }
                    is VideoRecordEvent.Finalize -> {
                        recording = null
                        companionRecordButton.text = "REKAM CAMERA HP • MULAI"
                        companionRecordButton.isEnabled = networkServer != null
                        if (event.hasError()) {
                            status.text = "Rekaman kamera HP gagal: ${event.error}"
                            Toast.makeText(this, status.text, Toast.LENGTH_LONG).show()
                        } else {
                            status.text = "Video kamera HP tersimpan • Movies/DS Live Camera"
                            Toast.makeText(this, "Video kamera berhasil disimpan.", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        } catch (e: Exception) {
            recording = null
            companionRecordButton.text = "REKAM CAMERA HP • MULAI"
            companionRecordButton.isEnabled = networkServer != null
            status.text = "Gagal memulai rekaman kamera HP: ${e.localizedMessage}"
        }
    }

    private fun localIpv4Address(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
            // Prefer the Wi-Fi interface; do not accidentally advertise a VPN/mobile-data IP.
            val wifiAddress = interfaces
                .filter { it.name.startsWith("wlan", true) || it.name.startsWith("wifi", true) || it.name.startsWith("ap", true) }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress && it.hostAddress?.startsWith("169.254.") != true }
            val privateAddress = interfaces.flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { address ->
                    val ip = address.hostAddress ?: ""
                    !address.isLoopbackAddress && (
                        ip.startsWith("192.168.") ||
                        ip.startsWith("10.") ||
                        (ip.startsWith("172.") && ip.split(".").getOrNull(1)?.toIntOrNull() in 16..31)
                    )
                }
            (wifiAddress ?: privateAddress)?.hostAddress
        } catch (_: Exception) { null }
    }

    private fun connectRemoteCamera(number: Int) {
        val input = EditText(this).apply { hint = "Contoh: 192.168.1.25"; setSingleLine(true) }
        AlertDialog.Builder(this).setTitle("Sambungkan CAMERA $number")
            .setMessage("Masukkan IP sumber kamera di jaringan Wi-Fi yang sama. Sumber harus menyediakan endpoint JPEG /snapshot pada port 8765.")
            .setView(input).setNegativeButton("BATAL", null)
            .setPositiveButton("SAMBUNG") { _, _ ->
                val host = input.text.toString().trim().removePrefix("http://").removeSuffix("/").removeSuffix(":8765")
                if (host.isNotBlank()) startRemotePreview(host, number)
            }.show()
    }

    private fun startRemotePreview(host: String, number: Int) {
        if (number !in 2..3) return
        stopRemoteCamera(number)
        val target = if (number == 2) remotePreview else remotePreview3
        if (number == 2) remoteActive = true else remoteActive3 = true
        target.visibility = View.VISIBLE
        setCameraLayout(cameraLayoutMode)
        status.text = "Menghubungkan CAMERA $number ke $host (stream)..."
        val worker = Thread {
            while (if (number == 2) remoteActive else remoteActive3) {
                var connection: HttpURLConnection? = null
                try {
                    connection = (URL("http://$host:8765/stream").openConnection() as HttpURLConnection).apply {
                        connectTimeout = 2500
                        readTimeout = 5000
                        useCaches = false
                    }
                    val input = java.io.BufferedInputStream(connection.inputStream)
                    while (if (number == 2) remoteActive else remoteActive3) {
                        var line = readMjpegLine(input) ?: break
                        if (!line.startsWith("--")) continue
                        var length = -1
                        while (true) {
                            line = readMjpegLine(input) ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Content-Length:", true)) length = line.substringAfter(":").trim().toIntOrNull() ?: -1
                        }
                        if (length <= 0 || length > 2_000_000) break
                        val bytes = ByteArray(length)
                        var offset = 0
                        while (offset < length) {
                            val count = input.read(bytes, offset, length - offset)
                            if (count <= 0) throw java.io.EOFException("MJPEG frame terputus")
                            offset += count
                        }
                        if (input.read() == 13) input.read()
                        val decodeOptions = BitmapFactory.Options().apply {
                            inPreferredConfig = Bitmap.Config.RGB_565
                            inDither = true
                        }
                        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
                            ?: throw IllegalStateException("Frame JPEG tidak valid")
                        runOnUiThread {
                            val stillActive = if (number == 2) remoteActive else remoteActive3
                            if (stillActive) {
                                val old = target.drawable
                                target.setImageBitmap(bitmap)
                                if (number == 2) lastRemoteFrame2 = SystemClock.elapsedRealtime() else lastRemoteFrame3 = SystemClock.elapsedRealtime()
                                if (old is android.graphics.drawable.BitmapDrawable) {
                                    val oldBitmap = old.bitmap
                                    if (oldBitmap !== bitmap && !oldBitmap.isRecycled) oldBitmap.recycle()
                                }
                                status.text = "CAMERA $number TERHUBUNG • $host • stream Wi-Fi"
                            } else bitmap.recycle()
                        }
                    }
                } catch (_: Exception) {
                    runOnUiThread {
                        if (if (number == 2) remoteActive else remoteActive3) {
                            status.text = "CAMERA $number kehilangan sinyal • reconnect stream..."
                            setCameraLayout(cameraLayoutMode)
                        }
                    }
                    try { Thread.sleep(500) } catch (_: InterruptedException) { break }
                } finally { connection?.disconnect() }
            }
        }.apply { name = "DS-Remote-MJPEG-$number"; isDaemon = true }
        if (number == 2) remoteThread = worker else remoteThread3 = worker
        worker.start()
    }

    private fun readMjpegLine(input: java.io.BufferedInputStream): String? {
        val bytes = java.io.ByteArrayOutputStream()
        while (bytes.size() < 1024) {
            val value = input.read()
            if (value < 0) return if (bytes.size() == 0) null else bytes.toString("US-ASCII")
            if (value == 10) break
            if (value != 13) bytes.write(value)
        }
        return bytes.toString("US-ASCII")
    }

    private fun isRemoteCameraReady(number: Int): Boolean {
        val now = SystemClock.elapsedRealtime()
        return when (number) {
            2 -> remoteActive && lastRemoteFrame2 > 0L && now - lastRemoteFrame2 < 3000L
            3 -> remoteActive3 && lastRemoteFrame3 > 0L && now - lastRemoteFrame3 < 3000L
            else -> false
        }
    }

    private fun stopRemoteCamera(number: Int? = null) {
        if (number == null || number == 2) {
            remoteActive = false
            remoteThread?.interrupt()
            remoteThread = null
            remotePreview.setImageDrawable(null)
            remotePreview.visibility = View.GONE
        }
        if (number == null || number == 3) {
            remoteActive3 = false
            remoteThread3?.interrupt()
            remoteThread3 = null
            remotePreview3.setImageDrawable(null)
            remotePreview3.visibility = View.GONE
        }
        previewView.visibility = View.VISIBLE
        if (::previewFrame.isInitialized) setCameraLayout(cameraLayoutMode)
    }

    private fun cameraOrientationLabel(): String = when (cameraOutputOrientation) {
        "LANDSCAPE" -> "LANDSCAPE"
        "PORTRAIT" -> "POTRET"
        else -> "OTOMATIS"
    }

    private fun showCameraOrientationOptions() {
        val labels = arrayOf(
            "Otomatis • mengikuti posisi perangkat",
            "Landscape • kamera mendatar",
            "Potret • kamera tegak"
        )
        val values = arrayOf("AUTO", "LANDSCAPE", "PORTRAIT")
        val selected = values.indexOf(cameraOutputOrientation).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Orientasi kamera siaran")
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                cameraOutputOrientation = values[which]
                getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
                    .putString("camera_output_orientation", cameraOutputOrientation)
                    .apply()
                if (::status.isInitialized) status.text = "Orientasi output kamera: ${cameraOrientationLabel()}. Preview siaran akan mengikuti pilihan ini."
                dialog.dismiss()
                refreshCameraDisplayRotation()
                Toast.makeText(this, "Orientasi kamera: ${cameraOrientationLabel()}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("TUTUP", null)
            .show()
    }

    /**
     * In Samsung DeX the app window/display can stay landscape while the
     * handset is physically rotated. AUTO must use the handset orientation
     * sensor directly; inferring rotation from preview bounds incorrectly
     * forces the camera into the DeX window's orientation.
     *
     * LANDSCAPE/PORTRAIT remain display-independent fixed output choices:
     * they use the current display rotation as CameraX's base target and the
     * analyzer applies the requested final aspect/orientation afterward.
     */
    private fun effectiveCameraRotation(): Int {
        return if (cameraOutputOrientation == "AUTO") {
            handsetRotation
        } else {
            previewView.display?.rotation ?: windowManager.defaultDisplay.rotation
        }
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                cameraProvider = future.get()
                val targetRotation = effectiveCameraRotation()
                val preview = Preview.Builder().setTargetRotation(targetRotation).build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.fromOrderedList(
                        listOf(Quality.HD, Quality.SD)
                    )).build()
                videoCapture = VideoCapture.withOutput(recorder).also { it.targetRotation = targetRotation }
                imageAnalysis = ImageAnalysis.Builder()
                    .setTargetRotation(targetRotation)
                    .setTargetResolution(Size(640, 360))
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build().also { analysis ->
                        analysis.setAnalyzer(cameraExecutor) { image ->
                            try {
                                // Limit expensive conversion to 15 fps; native CameraX preview stays smooth.
                                val timestamp = image.imageInfo.timestamp
                                if (timestamp - lastProcessedCameraTimestampNs < 66_000_000L) {
                                    return@setAnalyzer
                                }
                                lastProcessedCameraTimestampNs = timestamp
                                val needsNetworkFrame = networkServer != null
                                val needsProgramFrame = isLiveStreaming || isCompositedRecording
                                if (needsNetworkFrame || needsProgramFrame) {
                                    // Encode once, then share the JPEG with LAN and the compositor.
                                    val jpeg = imageProxyToJpeg(image)
                                    if (needsNetworkFrame) latestJpeg = jpeg
                                    if (needsProgramFrame) {
                                        val decoded = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
                                        if (decoded != null) {
                                            val metadataDegrees = image.imageInfo.rotationDegrees
                                            val matrix = android.graphics.Matrix().apply { postRotate(metadataDegrees.toFloat()) }
                                            var oriented: Bitmap = decoded
                                            if (metadataDegrees != 0) {
                                                val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                                                if (rotated !== decoded) decoded.recycle()
                                                oriented = rotated
                                            }
                                            val wantsPortrait = cameraOutputOrientation == "PORTRAIT"
                                            val isPortrait = oriented.height > oriented.width
                                            val mustRotate = cameraOutputOrientation != "AUTO" && wantsPortrait != isPortrait
                                            if (mustRotate) {
                                                val correction = android.graphics.Matrix().apply { postRotate(90f) }
                                                val corrected = Bitmap.createBitmap(oriented, 0, 0, oriented.width, oriented.height, correction, true)
                                                if (corrected !== oriented) oriented.recycle()
                                                oriented = corrected
                                            }
                                            synchronized(cameraFrameLock) {
                                                val previous = latestCameraFrame
                                                latestCameraFrame = oriented
                                                if (previous != null && previous !== oriented && !previous.isRecycled) previous.recycle()
                                            }
                                        }
                                    }
                                }
                            } catch (_: Exception) {
                            } finally {
                                image.close()
                            }
                        }
                    }
                bindUseCases(preview)
                status.text = "Kamera aktif • kualitas FHD jika didukung perangkat"
            } catch (e: Exception) {
                status.text = "Kamera gagal dibuka: ${e.localizedMessage}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun imageProxyToJpeg(image: ImageProxy): ByteArray {
        val width = image.width
        val height = image.height
        val ySize = width * height
        val nv21 = ByteArray(ySize + ySize / 2)
        val y = image.planes[0]
        val u = image.planes[1]
        val v = image.planes[2]
        var outputOffset = 0
        for (row in 0 until height) {
            val rowOffset = row * y.rowStride
            for (col in 0 until width) {
                nv21[outputOffset++] = y.buffer.get(rowOffset + col * y.pixelStride)
            }
        }
        val chromaHeight = height / 2
        val chromaWidth = width / 2
        for (row in 0 until chromaHeight) {
            for (col in 0 until chromaWidth) {
                val vuIndex = row * v.rowStride + col * v.pixelStride
                val uIndex = row * u.rowStride + col * u.pixelStride
                nv21[outputOffset++] = v.buffer.get(vuIndex)
                nv21[outputOffset++] = u.buffer.get(uIndex)
            }
        }
        val output = java.io.ByteArrayOutputStream()
        YuvImage(nv21, ImageFormat.NV21, width, height, null)
            .compressToJpeg(Rect(0, 0, width, height), 60, output)
        return output.toByteArray()
    }

    private fun bindUseCases(preview: Preview) {
        val rotation = effectiveCameraRotation()
        preview.targetRotation = rotation
        videoCapture?.targetRotation = rotation
        imageAnalysis?.targetRotation = rotation
        val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
        try {
            cameraProvider?.unbindAll()
            cameraProvider?.bindToLifecycle(this, selector, preview, videoCapture, imageAnalysis)
        } catch (e: Exception) {
            status.text = "Tidak dapat mengaktifkan kamera ini."
        }
    }

    private fun refreshCameraDisplayRotation() {
        if (!::previewView.isInitialized) return
        previewView.post {
            val rotation = effectiveCameraRotation()
            videoCapture?.targetRotation = rotation
            imageAnalysis?.targetRotation = rotation
            val preview = Preview.Builder().setTargetRotation(rotation).build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            bindUseCases(preview)
        }
    }

    override fun onResume() {
        super.onResume()
        val manager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        if (displayRotationListener == null) {
            displayRotationListener = object : DisplayManager.DisplayListener {
                override fun onDisplayAdded(displayId: Int) {}
                override fun onDisplayRemoved(displayId: Int) {}
                override fun onDisplayChanged(displayId: Int) {
                    val previewDisplayId = if (::previewView.isInitialized) previewView.display?.displayId else null
                    if (previewDisplayId == null || displayId == previewDisplayId) refreshCameraDisplayRotation()
                }
            }
        }
        manager.registerDisplayListener(displayRotationListener, Handler(Looper.getMainLooper()))
        if (handsetOrientationListener == null) {
            handsetOrientationListener = object : OrientationEventListener(this) {
                override fun onOrientationChanged(orientation: Int) {
                    if (orientation == ORIENTATION_UNKNOWN) return
                    val next = when {
                        orientation >= 315 || orientation < 45 -> Surface.ROTATION_0
                        orientation >= 45 && orientation < 135 -> Surface.ROTATION_270
                        orientation >= 135 && orientation < 225 -> Surface.ROTATION_180
                        else -> Surface.ROTATION_90
                    }
                    if (next != handsetRotation) {
                        handsetRotation = next
                        if (cameraOutputOrientation == "AUTO") refreshCameraDisplayRotation()
                    }
                }
            }
        }
        if (handsetOrientationListener?.canDetectOrientation() == true) handsetOrientationListener?.enable()
        refreshCameraDisplayRotation()
    }

    override fun onPause() {
        val manager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        displayRotationListener?.let { manager.unregisterDisplayListener(it) }
        handsetOrientationListener?.disable()
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        refreshCameraDisplayRotation()
    }

    private fun switchCamera() {
        if (recording != null) {
            Toast.makeText(this, "Hentikan rekaman sebelum mengganti kamera.", Toast.LENGTH_SHORT).show()
            return
        }
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        val rotation = previewView.display?.rotation ?: Surface.ROTATION_0
        val preview = Preview.Builder().setTargetRotation(rotation).build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
        bindUseCases(preview)
        status.text = if (lensFacing == CameraSelector.LENS_FACING_BACK) "Kamera belakang aktif" else "Kamera depan aktif"
    }

    private fun showRecordingQualityOptions() {
        if (isCompositedRecording) {
            Toast.makeText(this, "Hentikan rekaman sebelum mengubah kualitas.", Toast.LENGTH_SHORT).show()
            return
        }
        val options = arrayOf("720p • lebih ringan (4 Mbps)", "1080p • lebih tajam (8 Mbps)")
        AlertDialog.Builder(this)
            .setTitle("Kualitas rekaman")
            .setItems(options) { _, which ->
                val prefs = getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
                if (which == 0) {
                    recordingWidth = 1280
                    recordingHeight = 720
                    recordingBitrate = 4_000_000
                    prefs.putString("recording_quality", "720p")
                } else {
                    recordingWidth = 1920
                    recordingHeight = 1080
                    recordingBitrate = 8_000_000
                    prefs.putString("recording_quality", "1080p")
                }
                prefs.apply()
                status.text = "Kualitas rekaman: " + if (recordingHeight == 1080) "1080p" else "720p"
                Toast.makeText(this, status.text, Toast.LENGTH_SHORT).show()
                qualityButton.text = "KUALITAS: " + if (recordingHeight == 1080) "1080p" else "720p"
            }
            .setNegativeButton("BATAL", null)
            .show()
    }



    private fun cropCaptureBitmap(source: Bitmap): Bitmap {
        val left = (source.width * cropLeftPct / 100f).toInt().coerceIn(0, source.width - 2)
        val top = (source.height * cropTopPct / 100f).toInt().coerceIn(0, source.height - 2)
        val rightMargin = (source.width * cropRightPct / 100f).toInt()
        val bottomMargin = (source.height * cropBottomPct / 100f).toInt()
        val width = (source.width - left - rightMargin).coerceAtLeast(2)
        val height = (source.height - top - bottomMargin).coerceAtLeast(2)
        if (left == 0 && top == 0 && width == source.width && height == source.height) return source
        return Bitmap.createBitmap(source, left, top, width, height)
    }

    private fun showCaptureCropDialog() {
        val values = intArrayOf(cropLeftPct, cropTopPct, cropRightPct, cropBottomPct)
        val names = arrayOf("Potong kiri", "Potong atas", "Potong kanan", "Potong bawah")
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(6), dp(18), dp(6))
        }
        val bars = ArrayList<SeekBar>()
        names.forEachIndexed { index, name ->
            box.addView(TextView(this).apply {
                text = name + ": " + values[index] + "%"
                setTextColor(Color.WHITE)
            })
            val bar = SeekBar(this).apply {
                max = 45
                progress = values[index]
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        values[index] = progress
                        (box.getChildAt(index * 2) as TextView).text = name + ": " + progress + "%"
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                    override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                })
            }
            bars.add(bar)
            box.addView(bar)
        }
        AlertDialog.Builder(this).setTitle("Pilih area tangkap layar")
            .setMessage("Potong tepi layar untuk mengambil hanya bagian video yang diperlukan.")
            .setView(box).setNeutralButton("RESET", null)
            .setNegativeButton("BATAL", null)
            .setPositiveButton("TERAPKAN") { _, _ ->
                cropLeftPct = values[0]
                cropTopPct = values[1]
                cropRightPct = values[2]
                cropBottomPct = values[3]
                status.text = "Crop area diperbarui: kiri " + cropLeftPct + "%, atas " + cropTopPct +
                    "%, kanan " + cropRightPct + "%, bawah " + cropBottomPct + "%"
            }.create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                        bars.forEach { it.progress = 0 }
                        cropLeftPct = 0
                        cropTopPct = 0
                        cropRightPct = 0
                        cropBottomPct = 0
                    }
                }
                dialog.show()
            }
    }

    private fun playOpeningSequence(slot: Int) {
        val uri = when (slot) {
            1 -> openingVideoUri ?: openingVideo2Uri
            2 -> openingVideo2Uri
            else -> null
        }
        if (uri == null) {
            applyScene("HOST")
            return
        }
        val nextSlot = if (slot == 1 && openingVideoUri != null && openingVideo2Uri != null) 2 else 3
        addVideoSource(uri, loop = false, forceFullScreen = true, standby = true,
            onComplete = {
                if (nextSlot == 2) playOpeningSequence(2) else applyScene("HOST")
            },
            onError = {
                status.text = "Opening gagal diputar; kembali ke scene HOST."
                applyScene("HOST")
            })
    }

    private fun showLiveCameraSource() {
        adPlaylistActive = false
        if (videoTexture != null) stopVideoSource()
        standbySourceActive = false
        standbyImageView.visibility = View.GONE
        sceneGraphics.visibility = View.GONE
        sceneOverlay.visibility = View.GONE
        previewView.visibility = if (screenCaptureEnabled) View.GONE else View.VISIBLE
        status.text = "KAMERA LIVE AKTIF • tampilan standby dimatikan"
    }

    private fun persistAdPlaylist() {
        val json = JSONArray()
        adPlaylist.forEach { json.put(it.toString()) }
        getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
            .putString("ad_playlist", json.toString())
            .putString("break_video_uri", adPlaylist.firstOrNull()?.toString())
            .apply()
        breakVideoUri = adPlaylist.firstOrNull()
    }

    private fun playAdPlaylistItem() {
        if (!adPlaylistActive || adPlaylist.isEmpty()) return
        if (adPlaylistIndex >= adPlaylist.size) adPlaylistIndex = 0
        val uri = adPlaylist[adPlaylistIndex]
        status.text = "IKLAN ${adPlaylistIndex + 1}/${adPlaylist.size}"
        addVideoSource(uri, loop = false, forceFullScreen = true, standby = true,
            onComplete = { advanceAdPlaylistItem() },
            onError = {
                status.text = "Video iklan gagal; lanjut ke video berikutnya."
                advanceAdPlaylistItem()
            })
    }

    private fun advanceAdPlaylistItem() {
        if (!adPlaylistActive || adPlaylist.isEmpty()) return
        adPlaylistIndex = (adPlaylistIndex + 1) % adPlaylist.size
        playAdPlaylistItem()
    }

    private fun showAdPlaylistDialog() {
        val labels = adPlaylist.mapIndexed { index, uri ->
            val name = uri.lastPathSegment?.substringAfterLast('/') ?: "Video iklan ${index + 1}"
            "${index + 1}. $name"
        }.toTypedArray()
        if (adPlaylist.isEmpty()) {
            AlertDialog.Builder(this).setTitle("Daftar video iklan")
                .setMessage("Belum ada video iklan. Tekan TAMBAH IKLAN untuk memilih beberapa video sekaligus.")
                .setPositiveButton("TAMBAH IKLAN") { _, _ -> adPlaylistPicker.launch(arrayOf("video/*")) }
                .setNegativeButton("TUTUP", null).show()
            return
        }
        AlertDialog.Builder(this).setTitle("DAFTAR IKLAN • ${adPlaylist.size} VIDEO")
            .setItems(labels) { _, which ->
                AlertDialog.Builder(this).setTitle("Video iklan ${which + 1}")
                    .setItems(arrayOf("Hapus video ini", "Pindahkan ke urutan pertama", "Batal")) { _, action ->
                        when (action) {
                            0 -> {
                                adPlaylist.removeAt(which)
                                persistAdPlaylist()
                                showAdPlaylistDialog()
                            }
                            1 -> {
                                val selected = adPlaylist.removeAt(which)
                                adPlaylist.add(0, selected)
                                persistAdPlaylist()
                                showAdPlaylistDialog()
                            }
                        }
                    }.show()
            }
            .setPositiveButton("TAMBAH VIDEO") { _, _ -> adPlaylistPicker.launch(arrayOf("video/*")) }
            .setNeutralButton("KOSONGKAN") { _, _ ->
                adPlaylistActive = false
                stopVideoSource()
                adPlaylist.clear()
                persistAdPlaylist()
                status.text = "Daftar iklan dikosongkan."
            }
            .setNegativeButton("TUTUP", null).show()
    }

    private fun addVideoSource(
        uri: Uri,
        loop: Boolean = true,
        forceFullScreen: Boolean = true,
        standby: Boolean = false,
        onComplete: (() -> Unit)? = null,
        onError: (() -> Unit)? = null
    ) {
        try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Exception) { }
        stopVideoSource()
        standbySourceActive = standby
        standbyImageView.visibility = View.GONE
        videoForceFullScreen = forceFullScreen
        if (forceFullScreen) {
            videoLayoutMode = "FULL"
            videoFitMode = "CROP"
        }
        val texture = TextureView(this)
        videoTexture = texture
        previewFrame.addView(texture, 1, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER
        ))
        texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, width: Int, height: Int) {
                try {
                    val surface = Surface(st)
                    videoSurface = surface
                    val player = MediaPlayer()
                    videoPlayer = player
                    player.setDataSource(this@MainActivity, uri)
                    player.setSurface(surface)
                    player.isLooping = loop
                    player.setOnCompletionListener { onComplete?.invoke() }
                    player.setVolume(videoVolume, videoVolume)
                    player.setOnVideoSizeChangedListener { _, _, _ -> applyVideoTransform() }
                    player.setOnPreparedListener {
                        it.setVolume(videoVolume, videoVolume)
                        applyVideoLayout(videoLayoutMode)
                        applyVideoTransform()
                        it.start()
                        status.text = "VIDEO LOKAL AKTIF • " + videoFitMode
                        if (!screenCaptureEnabled) previewView.visibility = View.GONE
                    }
                    player.setOnErrorListener { _, what, extra ->
                        status.text = "Video gagal diputar: " + what + "/" + extra
                        networkHandler.post {
                            stopVideoSource()
                            onError?.invoke()
                        }
                        true
                    }
                    player.prepareAsync()
                } catch (e: Exception) {
                    status.text = "Gagal membuka video: " + (e.localizedMessage ?: "error")
                    stopVideoSource()
                    onError?.invoke()
                }
            }
            override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, width: Int, height: Int) {
                applyVideoTransform()
            }
            override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                videoSurface?.release()
                videoSurface = null
                return true
            }
            override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) = Unit
        }
        status.text = "Menyiapkan video lokal..."
    }

    private fun applyVideoLayout(mode: String) {
        val texture = videoTexture ?: return
        videoLayoutMode = mode
        if (mode != "FULL") videoForceFullScreen = false
        val width = (previewFrame.width * 0.34f).toInt().coerceAtLeast(dp(120))
        val height = (width * 9f / 16f).toInt()
        texture.layoutParams = when (mode) {
            "PIP_TR" -> FrameLayout.LayoutParams(width, height, Gravity.TOP or Gravity.END).apply {
                setMargins(dp(10), dp(10), dp(10), dp(10))
            }
            "PIP_BL" -> FrameLayout.LayoutParams(width, height, Gravity.BOTTOM or Gravity.START).apply {
                setMargins(dp(10), dp(10), dp(10), dp(10))
            }
            else -> FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit().putString("video_layout_mode", mode).apply()
        if (mode != "FULL") enableDragging(texture)
        texture.bringToFront()
        sceneOverlay.bringToFront()
        remotePreview.bringToFront()
        remotePreview3.bringToFront()
        applyVideoTransform()
    }

    private fun applyVideoPipLayout() {
        if (!videoForceFullScreen) applyVideoLayout("PIP_TR")
    }

    private fun applyVideoTransform() {
        val texture = videoTexture ?: return
        val player = videoPlayer ?: return
        val vw = texture.width.toFloat()
        val vh = texture.height.toFloat()
        val videoW = player.videoWidth.toFloat()
        val videoH = player.videoHeight.toFloat()
        if (vw <= 0f || vh <= 0f || videoW <= 0f || videoH <= 0f) return
        val sourceAspect = videoW / videoH
        val viewAspect = vw / vh
        val scaleX: Float
        val scaleY: Float
        if (videoFitMode == "FIT") {
            if (sourceAspect > viewAspect) {
                scaleX = 1f
                scaleY = viewAspect / sourceAspect
            } else {
                scaleX = sourceAspect / viewAspect
                scaleY = 1f
            }
        } else {
            if (sourceAspect > viewAspect) {
                scaleX = sourceAspect / viewAspect
                scaleY = 1f
            } else {
                scaleX = 1f
                scaleY = viewAspect / sourceAspect
            }
        }
        val matrix = Matrix().apply {
            setScale(scaleX, scaleY, vw / 2f, vh / 2f)
        }
        texture.setTransform(matrix)
    }

    private fun toggleVideoPlayback() {
        val player = videoPlayer
        if (player == null) {
            val uri = selectedVideoUri
            if (uri != null) addVideoSource(uri)
            else {
                Toast.makeText(this, "Pilih VIDEO FILE terlebih dahulu.", Toast.LENGTH_SHORT).show()
                videoPicker.launch(arrayOf("video/*"))
            }
            return
        }
        try {
            if (player.isPlaying) {
                player.pause()
                status.text = "VIDEO DIJEDA"
            } else {
                player.start()
                status.text = "VIDEO DIPUTAR"
            }
        } catch (e: Exception) {
            status.text = "Kontrol video gagal: " + e.localizedMessage
        }
    }

    private fun stopVideoSource() {
        try { videoPlayer?.stop() } catch (_: Exception) { }
        try { videoPlayer?.release() } catch (_: Exception) { }
        videoPlayer = null
        videoSurface?.release()
        videoSurface = null
        videoTexture?.let { previewFrame.removeView(it) }
        videoTexture = null
        liveVideoFrameBitmap?.let { if (!it.isRecycled) it.recycle() }
        liveVideoFrameBitmap = null
        videoForceFullScreen = false
        if (!screenCaptureEnabled) previewView.visibility = View.VISIBLE
    }

    private fun showVideoOptions() {
        if (videoTexture == null) {
            AlertDialog.Builder(this).setTitle("Sumber video")
                .setMessage("Pilih VIDEO FILE untuk memasukkan rekaman ke scene.")
                .setPositiveButton("PILIH VIDEO") { _, _ -> videoPicker.launch(arrayOf("video/*")) }
                .setNegativeButton("TUTUP", null).show()
            return
        }
        val options = arrayOf("Video layar penuh", "PIP kanan atas", "PIP kiri bawah", "FIT • tampil utuh", "CROP • isi layar", "Atur volume video", "Hapus video")
        AlertDialog.Builder(this).setTitle("Pengaturan video")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> applyVideoLayout("FULL")
                    1 -> applyVideoLayout("PIP_TR")
                    2 -> applyVideoLayout("PIP_BL")
                    3 -> {
                        videoFitMode = "FIT"
                        getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit().putString("video_fit_mode", videoFitMode).apply()
                        applyVideoTransform()
                        status.text = "Mode FIT aktif • seluruh gambar video terlihat"
                    }
                    4 -> {
                        videoFitMode = "CROP"
                        getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit().putString("video_fit_mode", videoFitMode).apply()
                        applyVideoTransform()
                        status.text = "Mode CROP aktif • video memenuhi area"
                    }
                    5 -> showVideoVolume()
                    6 -> stopVideoSource()
                }
            }.show()
    }

    private fun showVideoVolume() {
        val seek = SeekBar(this).apply { max = 100; progress = (videoVolume * 100).toInt() }
        AlertDialog.Builder(this).setTitle("Volume video lokal")
            .setMessage("Atur level suara playback video. Audio internal aplikasi video call memerlukan jalur tangkap audio Android terpisah.")
            .setView(seek).setNegativeButton("BATAL", null)
            .setPositiveButton("SIMPAN") { _, _ ->
                videoVolume = seek.progress / 100f
                videoPlayer?.setVolume(videoVolume, videoVolume)
                getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit().putFloat("video_volume", videoVolume).apply()
                status.text = "Volume playback video: " + seek.progress + "%"
            }.show()
    }

    private fun showDexWorkspace() {
        if (dexDialog?.isShowing == true) return
        val parent = previewFrame.parent as? ViewGroup ?: return
        parent.removeView(previewFrame)
        val dialog = Dialog(this)
        dexDialog = dialog
        val workspace = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xFF080D18.toInt())
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val compactDex = resources.configuration.screenWidthDp < 1000
        val sideWidth = if (compactDex) 190 else 245
        fun makePanel(title: String): LinearLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                setColor(0xFF151E2C.toInt())
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), 0xFF263D58.toInt())
            }
            addView(TextView(this@MainActivity).apply {
                text = title
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
                setPadding(0, 0, 0, dp(10))
            })
        }
        fun addAction(panel: LinearLayout, label: String, action: () -> Unit) {
            panel.addView(makeButton(label, action), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40)
            ).apply { bottomMargin = dp(5) })
        }
        fun addScrollPanel(title: String, width: Int, actions: List<Pair<String, () -> Unit>>): View {
            val panel = makePanel(title)
            actions.forEach { addAction(panel, it.first, it.second) }
            return android.widget.ScrollView(this).apply {
                isVerticalScrollBarEnabled = true
                clipToPadding = false
                layoutParams = LinearLayout.LayoutParams(dp(width), ViewGroup.LayoutParams.MATCH_PARENT).apply { marginEnd = dp(8) }
                addView(panel, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
        }

        val sceneActions = listOf(
            "MULAI" to { applyScene("MULAI") },
            "ISTIRAHAT / IKLAN" to { applyScene("ISTIRAHAT") },
            "HOST" to { applyScene("HOST") },
            "ARENA" to { applyScene("ARENA") },
            "OPENING 1" to { openingVideoPicker.launch(arrayOf("video/*")) },
            "OPENING 2" to { openingVideo2Picker.launch(arrayOf("video/*")) },
            "STANDBY GAMBAR" to { standbyImagePicker.launch(arrayOf("image/*")) },
            "STANDBY VIDEO" to { standbyVideoPicker.launch(arrayOf("video/*")) },
            "TAMPILKAN KAMERA" to { showLiveCameraSource() },
            "TAMBAH IKLAN" to { adPlaylistPicker.launch(arrayOf("video/*")) },
            "DAFTAR / KELOLA IKLAN" to { showAdPlaylistDialog() },
            "EDIT TEKS OVERLAY" to { sceneOverlay.visibility = View.VISIBLE; editText(sceneOverlay) },
            "PENGATURAN AUDIO SCENE" to { showAudioInputSettings() },
            "SIMPAN SCENE" to { saveSceneDialog() },
            "BUKA SCENE" to { showSavedScenes() },
            "TRANSISI SCENE" to { chooseSceneTransition() }
        )
        val matchActions = listOf(
            "TAMPILKAN SCENE MATCH" to { applyScene("MATCH") },
            "SINGLE ELIMINATION • MENU KHUSUS" to { showSingleEliminationMenu() },
            "JENIS TURNAMEN • PILIH MODE" to { showTournamentTypeMenu() },
            "BAGAN TURNAMEN • TAMPILKAN / SEMBUNYIKAN" to { tournamentBracket.visibleBracket = !tournamentBracket.visibleBracket; status.text = if (tournamentBracket.visibleBracket) "Bagan turnamen tampil di PROGRAM OUTPUT" else "Bagan turnamen disembunyikan" },
            "BAGAN • POSISI KIRI / KANAN" to { val lp = tournamentBracket.layoutParams as FrameLayout.LayoutParams; lp.gravity = if (lp.gravity and Gravity.END == Gravity.END) Gravity.TOP or Gravity.START else Gravity.TOP or Gravity.END; tournamentBracket.layoutParams = lp; status.text = "Posisi bagan diperbarui" },
            "BAGAN • UKURAN NORMAL / BESAR" to { val lp = tournamentBracket.layoutParams as FrameLayout.LayoutParams; val big = lp.width < dp(500); lp.width = dp(if (big) 560 else 420); lp.height = dp(if (big) 315 else 240); tournamentBracket.layoutParams = lp; status.text = if (big) "Bagan ukuran besar" else "Bagan ukuran normal" },
            "TAMPILKAN VS PLAYER" to { applyScene("VS PLAYER") },
            "TAMPILKAN HASIL" to { applyScene("HASIL") },
            "DATA PEMAIN • NAMA / TIM" to { showPlayerInput() },
            "DAFTAR MATCH • PILIH / KELOLA" to { showSavedMatchPicker() },
            "SEMBUNYIKAN VS PLAYER" to { hidePlayerOverlay() },
            "EDIT INFO PERTANDINGAN" to { editSceneDetails() },
            "SKOR PLAYER 1  +1" to { adjustMatchScore(true, 1) },
            "SKOR PLAYER 1  -1" to { adjustMatchScore(true, -1) },
            "SKOR PLAYER 2  +1" to { adjustMatchScore(false, 1) },
            "SKOR PLAYER 2  -1" to { adjustMatchScore(false, -1) },
            "AKHIRI PERTANDINGAN • TAMPILKAN HASIL" to { confirmEndMatch() },
            "KEMBALI KE MATCH AKTIF" to { returnToMatch() },
            "MULAI MATCH BERIKUTNYA" to { startNextMatch() }
        )
        val graphicsActions = listOf(
            "+ TEKS" to { promptAddText(false) },
            "RUNNING TEXT TV" to { promptAddText(true) },
            "LOGO / GAMBAR" to { imagePicker.launch(arrayOf("image/*")) },
            "LOGO KE POJOK ATAS" to { moveImagesToTop() },
            "UKURAN LOGO" to { chooseImageSize() },
            "HAPUS OVERLAY TERAKHIR" to { removeLastOverlay() },
            "INPUT MUSIC • PILIH FILE" to { musicPicker.launch(arrayOf("audio/*")) },
            "MUSIC PLAY / PAUSE" to { toggleMusicPlayback() },
            "MUSIC STOP" to { stopMusicPlayback() },
            "MUSIC VOLUME" to { showMusicVolume() },
            "VIDEO FILE" to { videoPicker.launch(arrayOf("video/*")) },
            "VIDEO OPTIONS / FIT / CROP" to { showVideoOptions() },
            "PLAY / PAUSE VIDEO" to { toggleVideoPlayback() },
            "STOP VIDEO" to { stopVideoSource() },
            "SCREEN CAPTURE" to { toggleScreenCapture() },
            "CROP SCREEN CAPTURE" to { showCaptureCropDialog() },
            "DEX WORKSPACE / TUTUP" to { dialog.dismiss() }
        )
        val cameraActions = listOf(
            "CAMERA 1 • HP STUDIO" to { stopRemoteCamera(); status.text = "Camera 1 • kamera HP utama" },
            "SAMBUNG CAMERA 2" to { connectRemoteCamera(2) },
            "SAMBUNG CAMERA 3" to { connectRemoteCamera(3) },
            "CEK KAMERA" to { showCameraReadiness() },
            "ORIENTASI AUTO / LANDSCAPE / POTRET" to { showCameraOrientationOptions() },
            "PENGATURAN PERAN KAMERA" to { showCameraRoleSettings() },
            "GANTI KAMERA DEPAN / BELAKANG" to { switchCamera() },
            "LAYOUT PIP" to { setCameraLayout("PIP") },
            "LAYOUT SPLIT" to { setCameraLayout("SPLIT") },
            "1 KAMERA" to { setCameraLayout("SINGLE") },
            "SHOT ARENA" to { setCameraLayout("ARENA_ONLY") },
            "ARENA + PEMAIN" to { setCameraLayout("ARENA_PLAYERS") },
            "SHOT HOST" to { setCameraLayout("HOST_ONLY") },
            "ATUR CAMERA 2" to { showRemotePreviewOptions() },
            "KAMERA HP INI VIA WI-FI" to { toggleNetworkCamera() },
            "REKAM CAMERA HP" to { toggleCompanionRecording() }
        )
        val audioActions = listOf(
            ("MIC HP: " + if (microphoneMuted) "MUTE" else "ON") to { toggleMicrophoneMute() },
            "INPUT MUSIC" to { showMusicControls() },
            "INPUT AUDIO" to { showAudioInputSettings() },
            "MIXER AUDIO • LEVEL" to { showAudioMixerSettings() },
            "KIRIM MIC HP KE STUDIO" to { showRemoteAudioSenderDialog() },
            "KUALITAS REKAM 720 / 1080P" to { showRecordingQualityOptions() },
            "REKAM MP4" to { toggleRecording() },
            "PENGATURAN LIVE / MULAI" to { showLiveSettings() },
            "🔒 PROGRAM LOCK / BUKA" to { toggleProgramOutputLock() },
            "TUTUP WORKSPACE DEX" to { dialog.dismiss() }
        )
        workspace.addView(addScrollPanel("SCENES • OPENING • IKLAN", sideWidth, sceneActions))
        workspace.addView(addScrollPanel("MATCH CONTROL • PERTANDINGAN", sideWidth, matchActions))
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(8) }
        }
        center.addView(TextView(this).apply {
            text = "PROGRAM PREVIEW • 1280 × 720"
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(0xFFE6F0FF.toInt())
            setPadding(dp(4), dp(4), dp(4), dp(8))
        })
        center.addView(previewFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val quick = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            "PIP" to { setCameraLayout("PIP") },
            "SPLIT" to { setCameraLayout("SPLIT") },
            "ARENA" to { setCameraLayout("ARENA_ONLY") },
            "HOST" to { setCameraLayout("HOST_ONLY") },
            "SIMPAN SCENE" to { saveSceneDialog() }
        ).forEach { item ->
            quick.addView(makeButton(item.first, item.second), LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(4) })
        }
        center.addView(quick, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)))
        val dexQuickActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            "LIVE / STOP" to { showLiveSettings() },
            "🔒 PROGRAM LOCK / BUKA" to { toggleProgramOutputLock() },
            "MUSIC" to { showMusicControls() },
            "MIC MUTE" to { toggleMicrophoneMute() },
            "MATCH" to { applyScene("MATCH") },
            "DEX TUTUP" to { dialog.dismiss() }
        ).forEach { item ->
            dexQuickActions.addView(makeButton(item.first, item.second), LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(4) })
        }
        center.addView(dexQuickActions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))
        workspace.addView(center)
        workspace.addView(addScrollPanel("SOURCES • GRAFIS • VIDEO", sideWidth, graphicsActions))
        workspace.addView(addScrollPanel("SOURCES • KAMERA • AUDIO • LIVE", sideWidth, cameraActions + audioActions))
        dialog.setContentView(workspace)
        dialog.setOnDismissListener {
            (previewFrame.parent as? ViewGroup)?.removeView(previewFrame)
            dashboardRoot.addView(previewFrame, 1.coerceAtMost(dashboardRoot.childCount), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(230)
            ))
            dexDialog = null
        }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        if (screenCaptureEnabled && videoTexture != null && !videoForceFullScreen) applyVideoPipLayout()
    }

    private fun toggleScreenCapture() {
        if (screenCaptureEnabled) {
            stopScreenCapture()
        } else if (ScreenCaptureService.activeProjection != null && ScreenCaptureService.activeProjectionHasVideo) {
            screenCaptureEnabled = true
            screenCapturePreview.visibility = View.VISIBLE
            previewView.visibility = View.GONE
            networkHandler.removeCallbacks(capturePreviewTicker)
            networkHandler.post(capturePreviewTicker)
            status.text = "Screen Capture aktif menggunakan izin yang sudah diberikan."
        } else {
            if (ScreenCaptureService.activeProjection != null) {
                if (audioMixEnabled) {
                    try { rtmpStream?.changeAudioSource(MicrophoneSource()) } catch (_: Exception) { }
                    audioMixEnabled = false
                    liveMixAudioSource = null
                    updateAudioMixButton()
                }
                stopService(Intent(this, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
            }
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
        }
    }

    private fun stopScreenCapture() {
        screenCaptureEnabled = false
        if (audioMixEnabled) {
            try { rtmpStream?.changeAudioSource(MicrophoneSource()) } catch (_: Exception) { }
            audioMixEnabled = false
            liveMixAudioSource = null
            updateAudioMixButton()
        }
        networkHandler.removeCallbacks(capturePreviewTicker)
        stopService(Intent(this, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
        ScreenCaptureFrames.clear()
        screenCapturePreview.setImageDrawable(null)
        screenCapturePreview.visibility = View.GONE
        lastCaptureDisplay?.let { if (!it.isRecycled) it.recycle() }
        lastCaptureDisplay = null
        if (videoTexture == null) previewView.visibility = View.VISIBLE
        else videoTexture?.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        status.text = "Screen Capture dihentikan • kembali ke sumber studio"
    }

    private fun toggleProgramOutputLock() {
        if (!isLiveStreaming) {
            Toast.makeText(this, "PROGRAM LOCK aktif saat LIVE berjalan. Mulai LIVE dulu.", Toast.LENGTH_LONG).show()
            return
        }
        if (!programOutputLocked) {
            val current = programOutputBitmap
            if (current == null || current.isRecycled) {
                status.text = "PROGRAM LOCK gagal: frame output belum tersedia."
                return
            }
            programOutputLocked = true
            status.text = "🔒 PROGRAM OUTPUT DIKUNCI • perubahan scene/source tidak masuk LIVE sampai lock dibuka"
        } else {
            programOutputLocked = false
            status.text = "PROGRAM OUTPUT DIBUKA • output kembali mengikuti komposisi preview"
        }
    }

    private fun showLiveSettings() {
        if (isLiveStreaming) {
            stopLiveStream()
            return
        }
        val allCamerasReady = cameraProvider != null && isRemoteCameraReady(2) && isRemoteCameraReady(3)
        if (!allCamerasReady && !preflightOverride) {
            val missing = buildList {
                if (cameraProvider == null) add("Fold 3")
                if (!isRemoteCameraReady(2)) add("Sumber Remote 1 / Camera 2")
                if (!isRemoteCameraReady(3)) add("Sumber Remote 2 / Camera 3")
            }
            AlertDialog.Builder(this).setTitle("PEMERIKSAAN SEBELUM LIVE")
                .setMessage("Kamera belum semuanya siap: ${missing.joinToString(", ")}. Periksa preview terlebih dahulu. Kamu tetap bisa melanjutkan dengan kamera yang tersedia jika memang diperlukan.")
                .setNegativeButton("CEK KAMERA") { _, _ -> showCameraReadiness() }
                .setPositiveButton("LANJUT DENGAN KAMERA TERSEDIA") { _, _ ->
                    preflightOverride = true
                    showLiveSettings()
                }
                .show()
            return
        }
        preflightOverride = false
        val prefs = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
        val platforms = arrayOf("YouTube", "Facebook", "TikTok")
        fun platformId(name: String) = name.lowercase(Locale.US)
        fun defaultServer(name: String): String = when (name) {
            "YouTube" -> "rtmp://a.rtmp.youtube.com/live2"
            else -> ""
        }
        var selected = prefs.getString("live_platform", "YouTube") ?: "YouTube"
        if (selected !in platforms) selected = "YouTube"
        fun serverFor(name: String): String {
            val id = platformId(name)
            val legacy = if (name == "YouTube") prefs.getString("rtmp_server", null) else null
            return prefs.getString("rtmp_server_$id", legacy ?: defaultServer(name)) ?: defaultServer(name)
        }
        fun keyFor(name: String): String {
            val id = platformId(name)
            val legacy = if (name == "YouTube") prefs.getString("rtmp_key", "") else ""
            return prefs.getString("rtmp_key_$id", legacy) ?: ""
        }
        val platformButton = makeButton("PLATFORM: $selected") { }
        val server = EditText(this).apply {
            hint = "URL server RTMP/RTMPS"
            setSingleLine(true)
            setText(serverFor(selected))
            textSize = 14f
        }
        val key = EditText(this).apply {
            hint = "Tempel Stream Key $selected"
            setSingleLine(true)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(keyFor(selected))
            textSize = 14f
        }
        val help = TextView(this).apply {
            textSize = 12f
            setTextColor(0xFF9DB5D1.toInt())
            setPadding(0, dp(8), 0, dp(4))
            text = "Pilih satu platform untuk setiap siaran. URL dan Stream Key disimpan terpisah di HP. Facebook/TikTok: salin Server URL dan Stream Key dari halaman Live akun Anda."
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
            addView(platformButton)
            addView(server)
            addView(key)
            addView(help)
        }
        platformButton.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Pilih platform siaran")
                .setSingleChoiceItems(platforms, platforms.indexOf(selected)) { choiceDialog, which ->
                    val old = selected
                    selected = platforms[which]
                    // Keep edits for the previous platform before switching fields.
                    prefs.edit()
                        .putString("rtmp_server_${platformId(old)}", server.text.toString().trim())
                        .putString("rtmp_key_${platformId(old)}", key.text.toString().trim())
                        .apply()
                    platformButton.text = "PLATFORM: $selected"
                    server.setText(serverFor(selected))
                    server.hint = if (selected == "YouTube") "rtmp://a.rtmp.youtube.com/live2" else "Tempel Server URL dari $selected Live"
                    key.setText(keyFor(selected))
                    key.hint = "Tempel Stream Key $selected"
                    choiceDialog.dismiss()
                }
                .setNegativeButton("BATAL", null)
                .show()
        }
        server.hint = if (selected == "YouTube") "rtmp://a.rtmp.youtube.com/live2" else "Tempel Server URL dari $selected Live"
        AlertDialog.Builder(this)
            .setTitle("DS LIVE STUDIO • LIVE")
            .setMessage("Siaran langsung ke satu platform pada satu waktu. Tidak memakai VPS/distributor berbayar. Pastikan akun menyediakan akses RTMP dan jangan bagikan Stream Key.")
            .setView(layout)
            .setNegativeButton("BATAL", null)
            .setNeutralButton("SIMPAN", null)
            .setPositiveButton("MULAI LIVE", null)
            .create().also { dialog ->
                dialog.setOnShowListener {
                    dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                        val base = server.text.toString().trim().trimEnd('/')
                        val streamKey = key.text.toString().trim()
                        if (base.isNotBlank() && !(base.startsWith("rtmp://") || base.startsWith("rtmps://"))) {
                            Toast.makeText(this, "URL harus diawali rtmp:// atau rtmps://", Toast.LENGTH_LONG).show()
                            return@setOnClickListener
                        }
                        prefs.edit()
                            .putString("live_platform", selected)
                            .putString("rtmp_server_${platformId(selected)}", base)
                            .putString("rtmp_key_${platformId(selected)}", streamKey)
                            .apply()
                        Toast.makeText(this, "Pengaturan $selected disimpan di HP.", Toast.LENGTH_SHORT).show()
                    }
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                        val base = server.text.toString().trim().trimEnd('/')
                        val streamKey = key.text.toString().trim()
                        if (!(base.startsWith("rtmp://") || base.startsWith("rtmps://")) || streamKey.isBlank()) {
                            Toast.makeText(this, "Isi Server URL dan Stream Key $selected dengan benar.", Toast.LENGTH_LONG).show()
                            return@setOnClickListener
                        }
                        prefs.edit()
                            .putString("live_platform", selected)
                            .putString("rtmp_server_${platformId(selected)}", base)
                            .putString("rtmp_key_${platformId(selected)}", streamKey)
                            .apply()
                        activeLivePlatform = selected
                        dialog.dismiss()
                        startLiveStream("$base/$streamKey")
                    }
                }
                dialog.show()
            }
    }

    private fun showAudioMixerSettings() {
        val prefs = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
        val labels = arrayOf("MIC REMOTE / HP KAMERA", "MIC LOKAL / HP STUDIO", "AUDIO INTERNAL / MUSIK")
        val keys = arrayOf("mixer_remote_gain", "mixer_local_gain", "mixer_internal_gain")
        val defaults = floatArrayOf(1f, 0f, 1f)
        val gains = FloatArray(3) { i -> prefs.getFloat(keys[i], defaults[i]).coerceIn(0f, 2f) }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val bars = ArrayList<SeekBar>()
        labels.forEachIndexed { index, label ->
            val valueText = TextView(this).apply {
                text = "$label • ${(gains[index] * 100).toInt()}%"
                setTextColor(Color.WHITE)
            }
            box.addView(valueText)
            val bar = SeekBar(this).apply {
                max = 200
                progress = (gains[index] * 100).toInt()
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                        gains[index] = progress / 100f
                        valueText.text = "$label • $progress%"
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
                    override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
                })
            }
            bars.add(bar)
            box.addView(bar)
        }
        AlertDialog.Builder(this).setTitle("AUDIO MIXER • LEVEL TERPISAH")
            .setMessage("Atur level masing-masing sumber. Audio internal otomatis aktif pada scene MULAI dan dimatikan pada ISTIRAHAT; mikrofon remote tetap berjalan.")
            .setView(box).setNegativeButton("BATAL", null)
            .setPositiveButton("SIMPAN") { _, _ ->
                prefs.edit().putFloat(keys[0], gains[0]).putFloat(keys[1], gains[1]).putFloat(keys[2], gains[2]).apply()
                liveDslAudioMixerSource?.apply {
                    remoteMicVolume = if (microphoneMuted) 0f else gains[0]
                    localMicVolume = gains[1]
                    internalVolume = if (activeSceneName == "MULAI") gains[2] else 0f
                }
                liveMixAudioSource?.apply {
                    microphoneVolume = if (microphoneMuted) 0f else gains[1]
                    internalVolume = gains[2]
                }
                status.text = "Level mixer audio tersimpan • Remote ${ (gains[0] * 100).toInt()}% • Lokal ${(gains[1] * 100).toInt()}% • Internal ${(gains[2] * 100).toInt()}%"
            }.show()
    }

    private fun prepareMusic(uri: Uri) {
        try {
            musicPlayer?.release()
            val volume = getSharedPreferences("ds_live_studio", MODE_PRIVATE).getFloat("music_volume", 0.65f)
            musicPlayer = MediaPlayer().apply {
                setAudioAttributes(android.media.AudioAttributes.Builder()
                    .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                    .setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setAllowedCapturePolicy(android.media.AudioAttributes.ALLOW_CAPTURE_BY_ALL)
                    .build())
                setDataSource(this@MainActivity, uri)
                isLooping = true
                setVolume(volume, volume)
                setOnPreparedListener { player ->
                    player.start()
                    status.text = "MUSIC DIPUTAR • untuk audio LIVE aktifkan INPUT AUDIO internal"
                }
                setOnErrorListener { _, what, extra ->
                    status.text = "Gagal memutar musik ($what/$extra). Coba file audio lain."
                    true
                }
                prepareAsync()
            }
        } catch (e: Exception) {
            status.text = "Gagal menyiapkan musik: ${e.localizedMessage}"
        }
    }

    private fun showMusicControls() {
        val options = arrayOf("PILIH FILE MUSIC", "PLAY / PAUSE", "STOP MUSIC", "ATUR VOLUME MUSIC")
        AlertDialog.Builder(this).setTitle("INPUT MUSIC • DS LIVE STUDIO")
            .setMessage("Musik diputar dari HP studio. Agar terdengar di siaran, aktifkan INPUT AUDIO > AUDIO INTERNAL + MIKROFON atau mode otomatis pada scene MULAI. Izin Screen Capture audio Android diperlukan untuk menangkap audio internal ke LIVE.")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> musicPicker.launch(arrayOf("audio/*"))
                    1 -> toggleMusicPlayback()
                    2 -> stopMusicPlayback()
                    3 -> showMusicVolume()
                }
            }.setNegativeButton("TUTUP", null).show()
    }

    private fun toggleMusicPlayback() {
        val player = musicPlayer
        if (player == null) {
            selectedMusicUri?.let { prepareMusic(it) } ?: musicPicker.launch(arrayOf("audio/*"))
            return
        }
        try {
            if (player.isPlaying) {
                player.pause()
                status.text = "MUSIC PAUSE"
            } else {
                player.start()
                status.text = "MUSIC PLAY • aktif"
            }
        } catch (e: Exception) {
            status.text = "Kontrol musik gagal: ${e.localizedMessage}"
        }
    }

    private fun stopMusicPlayback() {
        try { musicPlayer?.stop(); musicPlayer?.release() } catch (_: Exception) { }
        musicPlayer = null
        status.text = "MUSIC STOP"
    }

    private fun showMusicVolume() {
        val prefs = getSharedPreferences("ds_live_studio", MODE_PRIVATE)
        val seek = SeekBar(this).apply {
            max = 100
            progress = (prefs.getFloat("music_volume", 0.65f) * 100).toInt()
        }
        AlertDialog.Builder(this).setTitle("VOLUME MUSIC")
            .setMessage("Level pemutar musik di HP studio. Volume akhir LIVE juga dipengaruhi mixer audio internal.")
            .setView(seek).setNegativeButton("BATAL", null)
            .setPositiveButton("SIMPAN") { _, _ ->
                val value = seek.progress / 100f
                prefs.edit().putFloat("music_volume", value).apply()
                musicPlayer?.setVolume(value, value)
                status.text = "Volume music: ${seek.progress}%"
            }.show()
    }

    private fun showAudioInputSettings() {
        val options = arrayOf(
            "OTOMATIS PER SCENE",
            "MIKROFON HP STUDIO SAJA",
            "MIKROFON HP REMOTE VIA WI-FI",
            "AUDIO INTERNAL + MIKROFON"
        )
        val selected = if (audioSceneAuto) 0 else if (remoteAudioSelected) 2 else if (audioMixEnabled) 3 else 1
        AlertDialog.Builder(this)
            .setTitle("INPUT AUDIO")
            .setMessage(
                "Pilih sumber audio siaran. Mode otomatis: MULAI/persiapan memakai audio internal + mikrofon jika izin tersedia; HOST, MATCH, ARENA dan ISTIRAHAT memakai mikrofon saja. Saat ISTIRAHAT, audio internal dimatikan tetapi mikrofon host tetap aktif.\n\n" +
                "MIC REMOTE + MIXER: mikrofon HP kamera masuk lewat Wi-Fi port 8766, terpisah dari video JPEG port 8765. Jika izin audio internal sudah aktif, mixer dapat menggabungkan mic remote dengan musik/audio internal. Pada scene MULAI audio internal aktif; saat ISTIRAHAT audio internal dimatikan sementara mic remote tetap hidup. Level tiap sumber dapat diatur melalui MIXER AUDIO • LEVEL. IP HP studio: ${localIpv4Address() ?: "tidak ditemukan"}. Pilih MIC HP REMOTE di HP studio, mulai LIVE, lalu tekan KIRIM MIC HP KE STUDIO di HP kamera. Kedua HP harus satu Wi-Fi."
            )
            .setSingleChoiceItems(options, selected) { dialog, which ->
                when (which) {
                    0 -> {
                        audioSceneAuto = true
                        remoteAudioSelected = false
                        getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
                            .putBoolean("audio_scene_auto", true).putBoolean("remote_audio_selected", false).apply()
                        applySceneAudio(activeSceneName)
                        status.text = "INPUT AUDIO: otomatis per scene"
                    }
                    1 -> {
                        audioSceneAuto = false
                        remoteAudioSelected = false
                        getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
                            .putBoolean("audio_scene_auto", false).putBoolean("remote_audio_selected", false).apply()
                        if (isLiveStreaming) switchToLocalMicrophone() else setLiveAudioInternal(false)
                        status.text = "INPUT AUDIO: mikrofon HP studio"
                    }
                    2 -> {
                        audioSceneAuto = false
                        remoteAudioSelected = true
                        getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
                            .putBoolean("audio_scene_auto", false).putBoolean("remote_audio_selected", true).apply()
                        activateRemoteAudio()
                    }
                    3 -> {
                        audioSceneAuto = false
                        remoteAudioSelected = false
                        getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit()
                            .putBoolean("audio_scene_auto", false).putBoolean("remote_audio_selected", false).apply()
                        if (ScreenCaptureService.activeProjection != null) setLiveAudioInternal(true) else toggleAudioMix()
                    }
                }
                dialog.dismiss()
            }
            .setNegativeButton("TUTUP", null)
            .show()
    }

    private fun applySceneAudio(scene: String) {
        if (remoteAudioSelected) {
            liveDslAudioMixerSource?.internalVolume = if (scene == "MULAI") 1.0f else 0.0f
            if (isLiveStreaming) status.text = if (scene == "MULAI") "AUDIO MIXER • musik/internal + MIC REMOTE" else "AUDIO MIXER • MIC REMOTE tetap aktif, musik/internal OFF"
            return
        }
        if (!audioSceneAuto) return
        // Internal playback audio is needed for opening and break/ad videos.
        val needsInternalAudio = scene == "MULAI" || (scene == "ISTIRAHAT" && adPlaylist.isNotEmpty())
        if (!needsInternalAudio && remoteAudioSelected) {
            activateRemoteAudio()
            return
        }
        if (needsInternalAudio && ScreenCaptureService.activeProjection == null) {
            status.text = "Scene persiapan aktif • tekan INPUT AUDIO dan izinkan AUDIO INTERNAL + MIKROFON untuk musik dari aplikasi lain."
            return
        }
        setLiveAudioInternal(needsInternalAudio)
    }

    private fun setLiveAudioInternal(enabled: Boolean) {
        if (enabled) {
            val projection = ScreenCaptureService.activeProjection
            if (projection == null) {
                audioMixEnabled = false
                updateAudioMixButton()
                status.text = "Audio internal belum diizinkan. Tekan INPUT AUDIO untuk memberi izin."
                return
            }
            enableAudioMix(projection)
            return
        }
        audioMixEnabled = false
        // Keep the active encoder/audio source alive while LIVE. Only mute its
        // internal-audio channel; replacing the source during a scene transition
        // can interrupt the RTMP connection on some devices.
        liveMixAudioSource?.internalVolume = 0f
        liveDslAudioMixerSource?.internalVolume = 0f
        updateAudioMixButton()
        if (!screenCaptureEnabled && !isLiveStreaming) {
            stopService(Intent(this, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
            ScreenCaptureFrames.clear()
        }
        if (isLiveStreaming) status.text = "Audio internal OFF • mikrofon tetap aktif • LIVE dipertahankan."
    }

    private fun switchToLocalMicrophone() {
        try {
            val wasInternalAudio = audioMixEnabled
            val mic = MicrophoneSource()
            if (microphoneMuted) mic.mute()
            if (isLiveStreaming) rtmpStream?.changeAudioSource(mic)
            liveMicrophoneSource = if (isLiveStreaming) mic else null
            liveMixAudioSource = null
            lanAudioSource = null
            liveDslAudioMixerSource = null
            audioMixEnabled = false
            if (wasInternalAudio && !screenCaptureEnabled) {
                stopService(Intent(this, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
                ScreenCaptureFrames.clear()
            }
            updateAudioMixButton()
        } catch (e: Exception) {
            status.text = "Gagal mengaktifkan mikrofon lokal: " + e.localizedMessage
        }
    }

    private fun activateRemoteAudio() {
        try {
            val wasInternalAudio = audioMixEnabled
            val projection = ScreenCaptureService.activeProjection
            val source = DSLiveAudioMixerSource(projection, 8766) { connected ->
                runOnUiThread {
                    if (connected) status.text = "MIC REMOTE TERHUBUNG • mixer audio aktif"
                    else if (remoteAudioSelected && isLiveStreaming) status.text = "MIC REMOTE MENUNGGU • mencoba sambung ulang dari HP kamera"
                }
            }.apply {
                localMicVolume = getSharedPreferences("ds_live_studio", MODE_PRIVATE).getFloat("mixer_local_gain", 0f)
                internalVolume = if (activeSceneName == "MULAI") getSharedPreferences("ds_live_studio", MODE_PRIVATE).getFloat("mixer_internal_gain", 1f) else 0f
                remoteMicVolume = if (microphoneMuted) 0f else getSharedPreferences("ds_live_studio", MODE_PRIVATE).getFloat("mixer_remote_gain", 1f)
            }
            if (isLiveStreaming) rtmpStream?.changeAudioSource(source)
            liveDslAudioMixerSource = source
            lanAudioSource = null
            liveMicrophoneSource = null
            liveMixAudioSource = null
            audioMixEnabled = projection != null
            if (wasInternalAudio && !screenCaptureEnabled) {
                stopService(Intent(this, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
                ScreenCaptureFrames.clear()
            }
            updateAudioMixButton()
            status.text = if (isLiveStreaming) "PENERIMA MIC REMOTE AKTIF • port 8766 • menunggu HP kamera"
                else "MIC REMOTE DIPILIH • penerima akan aktif saat LIVE dimulai"
        } catch (e: Exception) {
            status.text = "Gagal menyiapkan penerima audio remote: " + e.localizedMessage
        }
    }

    private fun showRemoteAudioSenderDialog() {
        val current = lanAudioSender
        if (current?.isRunning() == true) {
            current.stop()
            lanAudioSender = null
            remoteAudioButton.text = "KIRIM MIC HP KE STUDIO"
            status.text = "Pengiriman mikrofon remote dihentikan."
            return
        }
        if (recording != null) {
            Toast.makeText(this, "Hentikan rekaman lokal kamera terlebih dahulu agar mikrofon bisa dipakai untuk audio remote.", Toast.LENGTH_LONG).show()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
            Toast.makeText(this, "Izinkan mikrofon untuk mengirim audio.", Toast.LENGTH_LONG).show()
            return
        }
        val input = EditText(this).apply {
            hint = "IP HP studio, contoh 192.168.1.10"
            setSingleLine(true)
            setText(getSharedPreferences("ds_live_studio", MODE_PRIVATE).getString("remote_audio_host", ""))
        }
        AlertDialog.Builder(this).setTitle("KIRIM AUDIO MIC KE STUDIO")
            .setMessage("Di HP studio: pilih INPUT AUDIO > MIKROFON HP REMOTE VIA WI-FI, lalu mulai LIVE. Masukkan IP HP studio di sini. Kedua HP harus berada pada Wi-Fi yang sama. Port audio: 8766.")
            .setView(input)
            .setNegativeButton("BATAL", null)
            .setPositiveButton("MULAI KIRIM") { _, _ ->
                val host = input.text.toString().trim()
                if (host.isBlank()) {
                    Toast.makeText(this, "IP HP studio wajib diisi.", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                getSharedPreferences("ds_live_studio", MODE_PRIVATE).edit().putString("remote_audio_host", host).apply()
                val sender = LanAudioSender(host, 8766) { message ->
                    runOnUiThread {
                        status.text = message
                        remoteAudioButton.text = if (message.contains("TERHUBUNG")) "STOP KIRIM MIC REMOTE" else "KIRIM MIC HP KE STUDIO"
                    }
                }
                lanAudioSender = sender
                sender.start()
                remoteAudioButton.text = "STOP KIRIM MIC REMOTE"
            }.show()
    }

    private fun toggleAudioMix() {
        if (audioMixEnabled) {
            audioMixEnabled = false
            liveMixAudioSource?.internalVolume = 0f
            liveDslAudioMixerSource?.internalVolume = 0f
            updateAudioMixButton()
            if (!screenCaptureEnabled && !isLiveStreaming) {
                stopService(Intent(this, ScreenCaptureService::class.java).setAction(ScreenCaptureService.ACTION_STOP))
                ScreenCaptureFrames.clear()
            }
            status.text = if (isLiveStreaming) "Audio internal OFF • mikrofon tetap aktif • LIVE tidak dihentikan."
                else "Audio internal mati • mikrofon saja aktif."
            return
        }
        if (android.os.Build.VERSION.SDK_INT < 29) {
            Toast.makeText(this, "Audio internal memerlukan Android 10 atau lebih baru.", Toast.LENGTH_LONG).show()
            return
        }
        val active = ScreenCaptureService.activeProjection
        if (active != null) {
            enableAudioMix(active)
        } else {
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            audioCaptureLauncher.launch(manager.createScreenCaptureIntent())
        }
    }

    private fun waitForAudioProjection(attempt: Int) {
        val projection = ScreenCaptureService.activeProjection
        if (projection != null) {
            enableAudioMix(projection)
        } else if (attempt < 12) {
            networkHandler.postDelayed({ waitForAudioProjection(attempt + 1) }, 250)
        } else {
            status.text = "Izin diterima, tetapi layanan audio internal belum siap. Coba lagi."
            Toast.makeText(this, status.text, Toast.LENGTH_LONG).show()
        }
    }

    private fun enableAudioMix(projection: android.media.projection.MediaProjection) {
        try {
            audioMixEnabled = true
            updateAudioMixButton()
            val internalLevel = if (activeSceneName == "MULAI") {
                getSharedPreferences("ds_live_studio", MODE_PRIVATE).getFloat("mixer_internal_gain", 1f)
            } else 0f
            if (isLiveStreaming) {
                val mixer = liveDslAudioMixerSource
                if (mixer != null) {
                    mixer.internalVolume = internalLevel
                } else {
                    val currentMix = liveMixAudioSource
                    if (currentMix != null) {
                        currentMix.internalVolume = internalLevel
                        currentMix.microphoneVolume = if (microphoneMuted) 0f else 1.5f
                    } else {
                        val mix = MixAudioSource(projection)
                        mix.microphoneVolume = if (microphoneMuted) 0f else 1.5f
                        mix.internalVolume = internalLevel
                        rtmpStream?.changeAudioSource(mix)
                        liveMicrophoneSource = null
                        liveMixAudioSource = mix
                    }
                }
            }
            status.text = if (internalLevel > 0f) "Audio internal + mikrofon aktif."
                else "Audio internal disiapkan • akan aktif pada scene MULAI; mikrofon tetap aktif."
        } catch (e: Exception) {
            audioMixEnabled = false
            updateAudioMixButton()
            status.text = "Gagal mengaktifkan audio campuran: ${e.localizedMessage}"
            Toast.makeText(this, status.text, Toast.LENGTH_LONG).show()
        }
    }

    private fun updateAudioMixButton() {
        if (::audioMixButton.isInitialized) {
            audioMixButton.text = when {
                remoteAudioSelected -> "AUDIO: MIXER MIC REMOTE + INTERNAL"
                audioMixEnabled -> "AUDIO: INTERNAL + MIC (AKTIF)"
                else -> "AUDIO: MIC STUDIO"
            }
        }
    }

    private fun startLiveStream(endpoint: String) {
        if (isCompositedRecording) {
            Toast.makeText(this, "Hentikan rekaman lokal sebelum memulai LIVE pada versi ini.", Toast.LENGTH_LONG).show()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
            return
        }
        try {
            val source = StudioVideoSource()
            val mixSource = if (audioMixEnabled) {
                val projection = ScreenCaptureService.activeProjection
                    ?: throw IllegalStateException("Izin Screen Capture audio belum aktif. Tekan AUDIO: MIC SAJA lalu aktifkan AUDIO INTERNAL + MIC.")
                MixAudioSource(projection).apply { microphoneVolume = if (microphoneMuted) 0f else 1.5f }
            } else null
            val selectedAudio: AudioSource = when {
                remoteAudioSelected -> DSLiveAudioMixerSource(ScreenCaptureService.activeProjection, 8766) { connected ->
                    runOnUiThread {
                        if (connected) status.text = "MIC REMOTE TERHUBUNG • mixer audio aktif"
                        else if (remoteAudioSelected && isLiveStreaming) status.text = "MIC REMOTE MENUNGGU • mencoba sambung ulang dari HP kamera"
                    }
                }.apply {
                    localMicVolume = getSharedPreferences("ds_live_studio", MODE_PRIVATE).getFloat("mixer_local_gain", 0f)
                    internalVolume = if (activeSceneName == "MULAI") getSharedPreferences("ds_live_studio", MODE_PRIVATE).getFloat("mixer_internal_gain", 1f) else 0f
                    remoteMicVolume = if (microphoneMuted) 0f else getSharedPreferences("ds_live_studio", MODE_PRIVATE).getFloat("mixer_remote_gain", 1f)
                }.also { liveDslAudioMixerSource = it }
                mixSource != null -> mixSource
                else -> MicrophoneSource().apply { if (microphoneMuted) mute() }
            }
            val micSource = selectedAudio as? MicrophoneSource
            val stream = RtmpStream(this, this, source, selectedAudio)
            val prepared = stream.prepareVideo(1280, 720, 2_500_000, 15, 2, 0) &&
                stream.prepareAudio(44100, false, 64000, true, true)
            if (!prepared) throw IllegalStateException("Encoder video/audio tidak dapat disiapkan")
            studioVideoSource = source
            liveMicrophoneSource = micSource
            liveMixAudioSource = mixSource
            if (selectedAudio is LanPcmAudioSource) lanAudioSource = selectedAudio
            if (selectedAudio !is DSLiveAudioMixerSource) liveDslAudioMixerSource = null
            rtmpStream = stream
            liveEndpoint = endpoint
            isLiveStreaming = true
            liveReconnectInProgress = false
            stream.startStream(endpoint)
            networkHandler.post(liveFrame)
            liveButton.text = "HENTIKAN LIVE"
            status.text = "Menghubungkan ke $activeLivePlatform Live..."
        } catch (e: Exception) {
            isLiveStreaming = false
            networkHandler.removeCallbacks(liveFrame)
            try { rtmpStream?.release() } catch (_: Exception) { }
            rtmpStream = null
            studioVideoSource = null
            liveMicrophoneSource = null
            liveMixAudioSource = null
            liveDslAudioMixerSource = null
            status.text = "Gagal memulai LIVE: ${e.localizedMessage}"
            Toast.makeText(this, status.text, Toast.LENGTH_LONG).show()
        }
    }

    private fun stopLiveStream() {
        isLiveStreaming = false
        liveReconnectInProgress = false
        liveReconnectAttempts = 0
        liveEndpoint = null
        networkHandler.removeCallbacks(liveReconnectRunnable)
        programOutputLocked = false
        programOutputBitmap?.let { if (!it.isRecycled) it.recycle() }
        programOutputBitmap = null
        networkHandler.removeCallbacks(liveFrame)
        try { rtmpStream?.release() } catch (_: Exception) { }
        rtmpStream = null
        studioVideoSource = null
        liveMicrophoneSource = null
        liveMixAudioSource = null
        lanAudioSource = null
        liveDslAudioMixerSource = null
        liveButton.text = "PENGATURAN LIVE / MULAI"
        status.text = "Siaran LIVE dihentikan."
    }

    private fun scheduleLiveReconnect(reason: String) {
        if (!isLiveStreaming || liveEndpoint.isNullOrBlank() || liveReconnectInProgress) return
        liveReconnectInProgress = true
        liveReconnectAttempts = (liveReconnectAttempts + 1).coerceAtMost(12)
        val delayMs = minOf(30_000L, 3_000L * liveReconnectAttempts)
        networkHandler.removeCallbacks(liveReconnectRunnable)
        runOnUiThread {
            if (isLiveStreaming) status.text = "LIVE YouTube terputus • mencoba sambung ulang ${liveReconnectAttempts}/12 dalam ${delayMs / 1000}s • $reason"
        }
        networkHandler.postDelayed(liveReconnectRunnable, delayMs)
    }

    private fun reconnectLiveStream() {
        if (!isLiveStreaming) { liveReconnectInProgress = false; return }
        val endpoint = liveEndpoint ?: run { liveReconnectInProgress = false; return }
        try {
            status.text = "Memulihkan koneksi YouTube LIVE…"
            val oldStream = rtmpStream
            rtmpStream = null
            try { oldStream?.stopStream() } catch (_: Exception) { }
            try { oldStream?.release() } catch (_: Exception) { }
            studioVideoSource = null
            liveMicrophoneSource = null
            liveMixAudioSource = null
            liveDslAudioMixerSource = null
            lanAudioSource = null
            liveReconnectInProgress = false
            startLiveStream(endpoint)
            if (isLiveStreaming) {
                status.text = "Koneksi dipulihkan • menunggu YouTube menerima LIVE…"
            } else {
                // Keep the operator's LIVE intent active and retry if encoder/connection setup failed.
                isLiveStreaming = true
                liveReconnectInProgress = false
                scheduleLiveReconnect("gagal memulai ulang stream")
            }
        } catch (e: Exception) {
            liveReconnectInProgress = false
            scheduleLiveReconnect(e.localizedMessage ?: "gagal membuat ulang encoder")
        }
    }

    override fun onConnectionStarted(url: String) { runOnUiThread { if (isLiveStreaming) status.text = "Menghubungkan ke server LIVE…" } }
    override fun onConnectionSuccess() { liveReconnectInProgress = false; liveReconnectAttempts = 0; networkHandler.removeCallbacks(liveReconnectRunnable); runOnUiThread { status.text = "● LIVE TERHUBUNG • $activeLivePlatform"; liveButton.text = "HENTIKAN LIVE" } }
    override fun onConnectionFailed(reason: String) { runOnUiThread { if (isLiveStreaming) status.text = "Koneksi LIVE gagal: $reason" }; scheduleLiveReconnect(reason) }
    override fun onNewBitrate(bitrate: Long) { runOnUiThread { if (isLiveStreaming) status.text = "● LIVE • ${"%.0f".format(Locale.US, bitrate / 1000f)} kbps" } }
    override fun onDisconnect() { runOnUiThread { if (isLiveStreaming) status.text = "Koneksi LIVE terputus • pemulihan otomatis disiapkan" }; scheduleLiveReconnect("disconnect RTMP") }
    override fun onAuthError() { runOnUiThread { status.text = "Stream Key $activeLivePlatform ditolak. Periksa Server URL dan Stream Key."; stopLiveStream() } }
    override fun onAuthSuccess() { runOnUiThread { status.text = "Autentikasi server LIVE berhasil." } }

    private fun toggleMicrophoneMute() {
        microphoneMuted = !microphoneMuted
        compositorRecorder?.setMicrophoneMuted(microphoneMuted)
        if (microphoneMuted) {
            liveMicrophoneSource?.mute()
            liveMixAudioSource?.microphoneVolume = 0f
            lanAudioSource?.mute()
            liveDslAudioMixerSource?.localMicVolume = 0f
        } else {
            liveMicrophoneSource?.unMute()
            liveMixAudioSource?.microphoneVolume = 1.5f
            lanAudioSource?.unMute()
            liveDslAudioMixerSource?.localMicVolume = getSharedPreferences("ds_live_studio", MODE_PRIVATE).getFloat("mixer_local_gain", 0f)
        }
        microphoneButton.text = if (microphoneMuted) "MIC HP: MUTE" else "MIC HP: ON"
        status.text = if (microphoneMuted) "Mikrofon HP studio dibisukan • audio video tetap berjalan"
            else "Mikrofon HP studio aktif"
    }

    private fun toggleRecording() {
        if (!isCompositedRecording &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            Toast.makeText(this, "Izinkan mikrofon agar video memiliki suara.", Toast.LENGTH_LONG).show()
            permissionLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
            return
        }
        if (isCompositedRecording) {
            isCompositedRecording = false
            networkHandler.removeCallbacks(compositorFrame)
            status.text = "Menyelesaikan video gabungan..."
            val recorder = compositorRecorder
            val temp = compositorTempFile
            val uri = compositorOutputUri
            compositorRecorder = null
            Thread {
                try {
                    recorder?.stop()
                    if (temp == null || uri == null) throw IllegalStateException("Lokasi video tidak tersedia")
                    contentResolver.openOutputStream(uri, "w")?.use { output ->
                        temp.inputStream().use { input -> input.copyTo(output) }
                    } ?: throw IllegalStateException("Tidak dapat menyimpan video")
                    temp.delete()
                    runOnUiThread { status.text = "Video gabungan berhasil disimpan • Movies/DS Live Studio"; Toast.makeText(this, "Video berhasil disimpan.", Toast.LENGTH_LONG).show() }
                } catch (e: Exception) {
                    uri?.let { contentResolver.delete(it, null, null) }
                    runOnUiThread { status.text = "Gagal membuat video: ${e.localizedMessage}"; Toast.makeText(this, status.text, Toast.LENGTH_LONG).show() }
                }
            }.start()
            return
        }
        if (previewFrame.width <= 0 || previewFrame.height <= 0) {
            Toast.makeText(this, "Preview belum siap.", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val name = "DS_LIVE_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis()) + ".mp4"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/DS Live Studio")
            }
            compositorOutputUri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Tidak dapat membuat file video")
            compositorTempFile = File(cacheDir, "composited_${System.currentTimeMillis()}.mp4")
            compositorRecorder = CompositedVideoRecorder(compositorTempFile!!, recordingWidth, recordingHeight, recordingBitrate)
            compositorRecorder!!.start()
            isCompositedRecording = true
            recordingStartedAt = SystemClock.elapsedRealtime()
            recordingLastShownSecond = -1L
            networkHandler.post(compositorFrame)
            status.text = "● REC 00:00:00 • " + if (recordingHeight == 1080) "1080p" else "720p"
        } catch (e: Exception) {
            isCompositedRecording = false
            compositorRecorder = null
            compositorOutputUri?.let { contentResolver.delete(it, null, null) }
            compositorOutputUri = null
            status.text = "Gagal memulai rekaman: ${e.localizedMessage}"
            Toast.makeText(this, status.text, Toast.LENGTH_LONG).show()
        }
    }
    override fun onDestroy() {
        recording?.stop()
        if (isLiveStreaming) stopLiveStream()
        if (screenCaptureEnabled) stopScreenCapture()
        stopVideoSource()
        try { musicPlayer?.release() } catch (_: Exception) { }
        musicPlayer = null
        dexDialog?.dismiss()
        stopRemoteCamera()
        lanAudioSender?.stop()
        lanAudioSender = null
        synchronized(cameraFrameLock) {
            latestCameraFrame?.recycle()
            latestCameraFrame = null
        }
        networkHandler.removeCallbacksAndMessages(null)
        networkServer?.stop()
        networkServer = null
        cameraExecutor.shutdown()
        super.onDestroy()
    }
}
