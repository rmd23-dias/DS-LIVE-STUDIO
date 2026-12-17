package com.dsgame.dslivecamera

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.ImageFormat
import android.graphics.YuvImage
import android.graphics.Rect
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.*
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
    private var provider: ProcessCameraProvider? = null
    private var selector = CameraSelector.DEFAULT_BACK_CAMERA
    private var server: SnapshotServer? = null
    private var connected = false
    private lateinit var preview: PreviewView
    private lateinit var ip: EditText
    private lateinit var status: TextView
    private lateinit var connect: Button
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        buildUi()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO), 10)
        } else startCamera()
    }
    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(18,18,18,18); setBackgroundColor(0xff10151c.toInt()) }
        preview = PreviewView(this).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        root.addView(preview, LinearLayout.LayoutParams(-1,0,1f))
        val title = TextView(this).apply { text="DS LIVE CAMERA • REMOTE"; textSize=20f; setTextColor(0xff35c8ff.toInt()); gravity=1 }
        root.addView(title)
        ip = EditText(this).apply { hint="IP DS LIVE STUDIO (contoh 192.168.1.10)"; setSingleLine(); setTextColor(-1); setHintTextColor(0xffaaaaaa.toInt()) }
        root.addView(ip)
        connect = Button(this).apply { text="CONNECT VIDEO"; setOnClickListener { toggleConnect() } }
        root.addView(connect)
        root.addView(Button(this).apply { text="GANTI KAMERA DEPAN / BELAKANG"; setOnClickListener { selector=if(selector==CameraSelector.DEFAULT_BACK_CAMERA) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA; startCamera() } })
        status = TextView(this).apply { text="Siap • masukkan IP Studio"; setTextColor(0xffeeeeee.toInt()); gravity=1 }
        root.addView(status)
        root.addView(TextView(this).apply { text="Saat CONNECT layar dipertahankan menyala. Pastikan kedua HP satu jaringan Wi-Fi."; setTextColor(0xffbbbbbb.toInt()); gravity=1 })
        setContentView(root)
    }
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
                    try { jpeg=toJpeg(image) } catch (_:Exception){} finally { image.close() }
                }
                provider?.unbindAll()
                provider?.bindToLifecycle(this,selector,p,analysis)
                status.text="Kamera siap • HTTP snapshot port 8765"
            } catch(e:Exception) { status.text="Kamera gagal: ${e.localizedMessage}" }
        },ContextCompat.getMainExecutor(this))
    }
    private fun toJpeg(image:ImageProxy):ByteArray {
        val y=image.planes[0].buffer; val u=image.planes[1].buffer; val v=image.planes[2].buffer
        val ySize=y.remaining(); val uSize=u.remaining(); val vSize=v.remaining()
        val nv21=ByteArray(ySize+uSize+vSize); y.get(nv21,0,ySize)
        val row=image.planes[1].rowStride; val pixel=image.planes[1].pixelStride
        var pos=ySize
        val ub=ByteArray(uSize); u.get(ub); val vb=ByteArray(vSize); v.get(vb)
        for(r in 0 until image.height/2) for(c in 0 until image.width/2) { val idx=r*row+c*pixel; if(idx<vb.size && idx<ub.size){nv21[pos++]=vb[idx];nv21[pos++]=ub[idx]} }
        val out=ByteArrayOutputStream()
        YuvImage(nv21,ImageFormat.NV21,image.width,image.height,null).compressToJpeg(Rect(0,0,image.width,image.height),65,out)
        return out.toByteArray()
    }
    private fun toggleConnect() {
        if(connected){ server?.stop();server=null;connected=false;connect.text="CONNECT VIDEO";window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);status.text="Terputus • layar kembali normal";return }
        val host=ip.text.toString().trim()
        if(host.isBlank()){ip.error="Masukkan IP Studio";return}
        server=SnapshotServer(8765){jpeg}.also{it.start()}
        connected=true;connect.text="PUTUS";window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        status.text="Terhubung • kirim alamat ini di Studio: http://IP-HP:8765/snapshot"
        Toast.makeText(this,"Kamera remote aktif. Di Studio masukkan IP HP kamera.",Toast.LENGTH_LONG).show()
    }
    override fun onDestroy(){server?.stop();provider?.unbindAll();executor.shutdown();window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);super.onDestroy()}
}
private class SnapshotServer(private val port:Int, private val frame:()->ByteArray?) {
    private val running=AtomicBoolean(false); private var socket:ServerSocket?=null
    fun start(){if(!running.compareAndSet(false,true))return;Thread{try{socket=ServerSocket(port);while(running.get()){val c=socket!!.accept();Thread{serve(c)}.start()}}catch(_:Exception){}}.start()}
    private fun serve(s:Socket){s.use{c->try{val input=BufferedInputStream(c.getInputStream());var req="";while(!req.endsWith("\r\n\r\n")&&req.length<2048){val b=input.read();if(b<0)break;req+=b.toChar()};val path=req.lineSequence().firstOrNull()?.split(" ")?.getOrNull(1);val out=BufferedOutputStream(c.getOutputStream());val body=if(path=="/snapshot")frame() else "DS LIVE CAMERA READY".toByteArray();if(body==null){out.write("HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())}else{out.write("HTTP/1.1 200 OK\r\nContent-Type: ${if(path=="/snapshot")"image/jpeg" else "text/plain"}\r\nContent-Length: ${body.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray());out.write(body)};out.flush()}catch(_:Exception){}}}
    fun stop(){running.set(false);try{socket?.close()}catch(_:Exception){}}
}