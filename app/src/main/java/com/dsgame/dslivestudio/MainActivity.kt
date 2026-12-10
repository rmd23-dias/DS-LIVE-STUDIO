package com.dsgame.dslivestudio

import android.Manifest
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import androidx.appcompat.app.AlertDialog
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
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
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    private lateinit var previewView: PreviewView
    private lateinit var status: TextView
    private lateinit var sceneOverlay: TextView
    private lateinit var cameraExecutor: ExecutorService
    private var cameraProvider: ProcessCameraProvider? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var lensFacing = CameraSelector.LENS_FACING_BACK

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result[Manifest.permission.CAMERA] == true) startCamera()
        else status.text = "Izin kamera diperlukan untuk menggunakan studio."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cameraExecutor = Executors.newSingleThreadExecutor()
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
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(dp(4), dp(5), dp(4), dp(8))
        }
        root.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        previewView = PreviewView(this).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
        val previewFrame = FrameLayout(this)
        previewFrame.addView(previewView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        sceneOverlay = TextView(this).apply {
            text = "DS LIVE STUDIO"
            textSize = 17f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = GradientDrawable().apply {
                setColor(0xCC071426.toInt())
                cornerRadius = dp(8).toFloat()
                setStroke(dp(1), 0xFF168BFF.toInt())
            }
        }
        val overlayParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { setMargins(dp(8), dp(8), dp(8), dp(12)) }
        previewFrame.addView(sceneOverlay, overlayParams)
        root.addView(previewFrame, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        val sceneScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(0, dp(5), 0, dp(5))
        }
        val sceneRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        listOf("MULAI", "MATCH", "ISTIRAHAT", "HASIL").forEach { scene ->
            val sceneButton = makeButton(scene) { applyScene(scene) }
            sceneRow.addView(sceneButton, LinearLayout.LayoutParams(
                dp(104), dp(38)
            ).apply { marginEnd = dp(6) })
        }
        val editOverlay = makeButton("EDIT TEKS") { editOverlayText() }
        sceneRow.addView(editOverlay, LinearLayout.LayoutParams(dp(104), dp(38)))
        sceneScroll.addView(sceneRow)
        root.addView(sceneScroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
        ))
        status = TextView(this).apply {
            text = "Menyiapkan kamera..."
            textSize = 12f
            maxLines = 2
            setTextColor(0xFF9DB5D1.toInt())
            setPadding(dp(3), dp(6), dp(3), dp(6))
        }
        root.addView(status, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val switch = makeButton("GANTI KAMERA") { switchCamera() }
        val record = makeButton("REKAM") { toggleRecording() }
        controls.addView(switch, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
            marginEnd = dp(5)
        })
        controls.addView(record, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
            marginStart = dp(5)
        })
        root.addView(controls, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
        ))
        val footer = TextView(this).apply {
            text = "Scene & overlay preview • Rekaman lokal hingga 1080p"
            textSize = 10f
            gravity = Gravity.CENTER
            setTextColor(0xFF6E829D.toInt())
            setPadding(dp(2), dp(6), dp(2), dp(2))
            maxLines = 1
        }
        root.addView(footer)
        setContentView(root)
    }

    private fun makeButton(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        textSize = 13f
        isAllCaps = false
        maxLines = 1
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        includeFontPadding = false
        setPadding(dp(3), 0, dp(3), 0)
        insetTop = 0
        insetBottom = 0
        setTextColor(0xFFFFFFFF.toInt())
        setBackgroundColor(0xFF126BC5.toInt())
        setOnClickListener { action() }
    }

    private fun applyScene(scene: String) {
        sceneOverlay.text = when (scene) {
            "MULAI" -> "DS LIVE STUDIO  •  SEGERA DIMULAI"
            "MATCH" -> "DS GAME  •  MATCH BERLANGSUNG"
            "ISTIRAHAT" -> "DS GAME  •  ISTIRAHAT"
            "HASIL" -> "DS GAME  •  HASIL PERTANDINGAN"
            else -> scene
        }
        status.text = "Scene preview: $scene"
    }

    private fun editOverlayText() {
        val input = EditText(this).apply {
            setText(sceneOverlay.text)
            setSelection(text.length)
            hint = "Masukkan teks overlay"
        }
        AlertDialog.Builder(this)
            .setTitle("Ubah teks overlay")
            .setView(input)
            .setNegativeButton("BATAL", null)
            .setPositiveButton("SIMPAN") { _, _ ->
                val value = input.text.toString().trim()
                if (value.isNotEmpty()) {
                    sceneOverlay.text = value
                    status.text = "Teks overlay diperbarui."
                }
            }
            .show()
    }

    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                cameraProvider = future.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.fromOrderedList(
                        listOf(Quality.FHD, Quality.HD, Quality.SD)
                    ))
                    .build()
                videoCapture = VideoCapture.withOutput(recorder)
                bindUseCases(preview)
                status.text = "Kamera aktif • kualitas FHD jika didukung perangkat"
            } catch (e: Exception) {
                status.text = "Kamera gagal dibuka: ${e.localizedMessage}"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun bindUseCases(preview: Preview) {
        val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
        try {
            cameraProvider?.unbindAll()
            cameraProvider?.bindToLifecycle(this, selector, preview, videoCapture)
        } catch (e: Exception) {
            status.text = "Tidak dapat mengaktifkan kamera ini."
        }
    }

    private fun switchCamera() {
        if (recording != null) {
            Toast.makeText(this, "Hentikan rekaman sebelum mengganti kamera.", Toast.LENGTH_SHORT).show()
            return
        }
        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK)
            CameraSelector.LENS_FACING_FRONT else CameraSelector.LENS_FACING_BACK
        val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
        bindUseCases(preview)
        status.text = if (lensFacing == CameraSelector.LENS_FACING_BACK) "Kamera belakang aktif" else "Kamera depan aktif"
    }

    private fun toggleRecording() {
        val capture = videoCapture ?: run {
            Toast.makeText(this, "Kamera belum siap.", Toast.LENGTH_SHORT).show()
            return
        }
        if (recording != null) {
            recording?.stop()
            recording = null
            status.text = "Menyimpan rekaman..."
            return
        }
        val name = "DS_LIVE_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(System.currentTimeMillis()) + ".mp4"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/DS Live Studio")
        }
        val output = MediaStoreOutputOptions.Builder(
            contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(values).build()
        var pending = capture.output.prepareRecording(this, output)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            pending = pending.withAudioEnabled()
        }
        recording = pending.start(ContextCompat.getMainExecutor(this)) { event ->
            when (event) {
                is VideoRecordEvent.Start -> status.text = "● MEREKAM • Movies/DS Live Studio"
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    status.text = if (!event.hasError()) "Rekaman berhasil disimpan." else "Rekaman gagal: ${event.error}"
                    Toast.makeText(this, status.text, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onDestroy() {
        recording?.stop()
        cameraExecutor.shutdown()
        super.onDestroy()
    }
}