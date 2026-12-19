package com.dsgame.dslivecamera

import android.Manifest
import android.content.pm.PackageManager
import android.content.ClipboardManager
import android.content.ClipData
import android.graphics.ImageFormat
import android.graphics.YuvImage
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.*
import android.net.wifi.WifiManager
import java.net.Inet4Address
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

class CameraActivity : AppCompatActivity() {
    @Volatile private var jpeg: ByteArray? = null
    @Volatile private var lastEncodedTimestampNs: Long = 0L
    private var provider: ProcessCameraProvider? = null
    private var selector = CameraSelector.DEFAULT_BACK_CAMERA
    private var server: SnapshotServer? = null
    private var connected = false
    private lateinit var preview: PreviewView
    private lateinit var ip: EditText
    private lateinit var status: TextView
    private lateinit var ipDisplay: TextView
    private lateinit var connect: Button
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        refreshIp()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO), 10)
        } else startCamera()
    }
    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18,18,18,18); setBackgroundColor(0xff10151c.toInt()) }
        preview = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.PERFORMANCE }
        root.addView(preview, LinearLayout.LayoutParams(-1,0,1f))
        val title = TextView(this).apply { text="DS LIVE CAMERA • REMOTE"; textSize=20f; setTextColor(0xff35c8ff.toInt()); gravity=1 }
        root.addView(title)
        ipDisplay = TextView(this).apply { text="IP Wi-Fi: mencari alamat…\nPort: 8765"; textSize=18f; setTextColor(0xff35c8ff.toInt()); gravity=1; setPadding(0,12,0,6) }
        root.addView(ipDisplay)
        root.addView(Button(this).apply { text="SALIN IP"; setOnClickListener {
            val address = getWifiIp()
            if(address.isBlank()) Toast.makeText(this@CameraActivity,"IP belum tersedia. Sambungkan HP ke Wi-Fi dulu.",Toast.LENGTH_LONG).show()
            else { (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("IP DS LIVE CAMERA",address)); Toast.makeText(this@CameraActivity,"IP disalin: $address",Toast.LENGTH_SHORT).show() }
        } })
        root.addView(Button(this).apply { text="REFRESH IP"; setOnClickListener { refreshIp() } })
        ip = EditText(this).apply { hint="Opsional: label / catatan kamera"; setSingleLine(); setTextColor(-1); setHintTextColor(0xffaaaaaa.toInt()) }
        root.addView(ip)
        connect = Button(this).apply { text="CONNECT VIDEO"; setOnClickListener { toggleConnect() } }
        root.addView(connect)
        root.addView(Button(this).apply { text="GANTI KAMERA DEPAN / BELAKANG"; setOnClickListener { selector=if(selector==CameraSelector.DEFAULT_BACK_CAMERA) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA; startCamera() } })
        status = TextView(this).apply { text="Siap • kamera belum terhubung"; setTextColor(0xffeeeeee.toInt()); gravity=1 }
        root.addView(status)
        root.addView(TextView(this).apply { text="Sambungkan HP kamera dan Studio ke Wi-Fi yang sama. Tekan CONNECT VIDEO, lalu masukkan IP di atas dan port 8765 pada Studio."; setTextColor(0xffbbbbbb.toInt()); gravity=1 })
        setContentView(root)
    }
    // Prefer active network interfaces: WifiManager.connectionInfo.ipAddress
    // can return 0 on recent Android versions/OEM Wi-Fi implementations.
    private fun getWifiIp(): String {
        return try {
            val candidates = mutableListOf<Pair<Int, String>>()
            val interfaces = java.net.NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val network = interfaces.nextElement()
                if (!network.isUp || network.isLoopback) continue
                val name = network.name.lowercase()
                val priority = if (name.startsWith("wlan") || name.startsWith("wifi")) 0 else 1
                val addresses = network.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (address is Inet4Address && !address.isLoopbackAddress && !address.isLinkLocalAddress) {
                        candidates.add(priority to address.hostAddress)
                    }
                }
            }
            candidates.sortedBy { it.first }.firstOrNull()?.second ?: run {
                val wifi = applicationContext.getSystemService(WIFI_SERVICE) as WifiManager
                val value = wifi.connectionInfo.ipAddress
                if (value == 0) "" else String.format("%d.%d.%d.%d",
                    value and 0xff, value shr 8 and 0xff, value shr 16 and 0xff, value shr 24 and 0xff)
            }
        } catch (_: Exception) { "" }
    }
    private fun refreshIp() {
        val address = getWifiIp()
        ipDisplay.text = if (address.isBlank())
            "IP Wi-Fi: belum terdeteksi\\nPastikan Wi-Fi tersambung, lalu refresh\\nPort: 8765"
        else "IP Wi-Fi: $address\\nPort: 8765"
    }
    override fun onResume() { super.onResume(); if(::ipDisplay.isInitialized) refreshIp() }
    override fun onRequestPermissionsResult(requestCode:Int, permissions:Array<out String>, grantResults:IntArray) {
        super.onRequestPermissionsResult(requestCode,permissions,grantResults)
        if(requestCode==10 && grantResults.isNotEmpty() && grantResults[0]==PackageManager.PERMISSION_GRANTED) startCamera() else status.text="Izin kamera diperlukan"
    }
    private fun startCamera() {
        val future=ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                provider=future.get()
                val p=Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                val analysis=ImageAnalysis.Builder().setTargetResolution(android.util.Size(640,360)).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(executor) { image ->
                    try {
                        // Limit network JPEG encoding to 15 fps to reduce CPU load.
                        val timestamp = image.imageInfo.timestamp
                        if (timestamp - lastEncodedTimestampNs >= 66_000_000L) {
                            lastEncodedTimestampNs = timestamp
                            jpeg = toJpeg(image)
                        }
                    } catch (_:Exception) {
                    } finally {
                        image.close()
                    }
                }
                provider?.unbindAll()
                provider?.bindToLifecycle(this,selector,p,analysis)
                status.text="Kamera siap • HTTP snapshot port 8765"
            } catch(e:Exception) { status.text="Kamera gagal: ${e.localizedMessage}" }
        },ContextCompat.getMainExecutor(this))
    }
    // Convert YUV_420_888 using each plane's row/pixel stride. Do not copy the
    // padded Y plane wholesale: that shifts chroma and can corrupt/slow JPEG frames.
    private fun toJpeg(image:ImageProxy):ByteArray {
        val width = image.width
        val height = image.height
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val nv21 = ByteArray(width * height * 3 / 2)
        val yBuffer = yPlane.buffer.duplicate()
        var output = 0
        for (row in 0 until height) {
            val rowStart = row * yPlane.rowStride
            if (yPlane.pixelStride == 1) {
                yBuffer.position(rowStart)
                yBuffer.get(nv21, output, width)
                output += width
            } else {
                for (col in 0 until width) {
                    nv21[output++] = yBuffer.get(rowStart + col * yPlane.pixelStride)
                }
            }
        }
        val uBuffer = uPlane.buffer.duplicate()
        val vBuffer = vPlane.buffer.duplicate()
        for (row in 0 until height / 2) {
            val uRow = row * uPlane.rowStride
            val vRow = row * vPlane.rowStride
            for (col in 0 until width / 2) {
                nv21[output++] = vBuffer.get(vRow + col * vPlane.pixelStride)
                nv21[output++] = uBuffer.get(uRow + col * uPlane.pixelStride)
            }
        }
        val out = ByteArrayOutputStream(width * height / 3)
        YuvImage(nv21, ImageFormat.NV21, width, height, null)
            .compressToJpeg(Rect(0, 0, width, height), 60, out)
        return out.toByteArray()
    }
    private fun toggleConnect() {
        if(connected){ server?.stop();server=null;connected=false;connect.text="CONNECT VIDEO";window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);status.text="Terputus • layar kembali normal";return }
        refreshIp()
        server=SnapshotServer(8765){jpeg}.also{it.start()}
        connected=true;connect.text="PUTUS";window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        status.text="Kamera aktif • IP ${getWifiIp()} • port 8765"
        Toast.makeText(this,"Kamera remote aktif. Gunakan IP ${getWifiIp()} port 8765 di Studio.",Toast.LENGTH_LONG).show()
    }
    override fun onDestroy(){server?.stop();provider?.unbindAll();executor.shutdown();window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);super.onDestroy()}
}
private class SnapshotServer(private val port:Int, private val frame:()->ByteArray?) {
    private val running=AtomicBoolean(false); private var socket:ServerSocket?=null
    fun start(){if(!running.compareAndSet(false,true))return;Thread{try{socket=ServerSocket(port);while(running.get()){val c=socket!!.accept();Thread{serve(c)}.start()}}catch(_:Exception){}}.start()}
    private fun serve(s:Socket){s.use{c->try{c.soTimeout=2500;val input=BufferedInputStream(c.getInputStream());var req="";while(!req.endsWith("\r\n\r\n")&&req.length<2048){val b=input.read();if(b<0)break;req+=b.toChar()};val path=req.lineSequence().firstOrNull()?.split(" ")?.getOrNull(1);val out=BufferedOutputStream(c.getOutputStream());if(path=="/stream"){out.write("HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=dsframe\r\nCache-Control: no-store\r\nConnection: keep-alive\r\n\r\n".toByteArray());out.flush();while(running.get()){val body=frame();if(body==null){Thread.sleep(25);continue};out.write("--dsframe\r\nContent-Type: image/jpeg\r\nContent-Length: ${body.size}\r\n\r\n".toByteArray());out.write(body);out.write("\r\n".toByteArray());out.flush();Thread.sleep(60)}}else{val body=if(path=="/snapshot")frame() else "DS LIVE CAMERA READY".toByteArray();if(body==null){out.write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())}else{out.write("HTTP/1.1 200 OK\r\nContent-Type: ${if(path=="/snapshot")"image/jpeg" else "text/plain"}\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray());out.write(body)};out.flush()}}catch(_:Exception){}}}
    fun stop(){running.set(false);try{socket?.close()}catch(_:Exception){}}
}