package com.dsgame.dslivestudio

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.BufferedOutputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captures this phone's microphone and sends PCM16 mono packets to the DS LIVE Studio receiver.
 */
class LanAudioSender(
    private val host: String,
    private val port: Int = 8766,
    private val onStatus: (String) -> Unit = {}
) {
    private val running = AtomicBoolean(false)
    @Volatile private var socket: Socket? = null
    @Volatile private var recorder: AudioRecord? = null
    private var worker: Thread? = null

    fun start() {
        if (!running.compareAndSet(false, true)) return
        worker = Thread({
            val sampleRate = 44100
            val minBuffer = AudioRecord.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuffer <= 0) {
                running.set(false)
                onStatus("Mikrofon tidak mendukung format audio 44.1 kHz.")
                return@Thread
            }
            val bufferSize = maxOf(minBuffer * 2, 8192)
            val audio = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize
                )
            } catch (e: Exception) {
                running.set(false)
                onStatus("Gagal membuka mikrofon: ${e.localizedMessage}")
                return@Thread
            }
            recorder = audio
            if (audio.state != AudioRecord.STATE_INITIALIZED) {
                running.set(false)
                try { audio.release() } catch (_: Exception) { }
                recorder = null
                onStatus("Perangkat tidak dapat menginisialisasi mikrofon.")
                return@Thread
            }
            try {
                audio.startRecording()
                val buffer = ByteArray(2048)
                onStatus("Mikrofon aktif • mencari DS LIVE STUDIO di $host:$port")
                while (running.get()) {
                    var activeSocket: Socket? = null
                    try {
                        activeSocket = Socket()
                        activeSocket.tcpNoDelay = true
                        activeSocket.connect(InetSocketAddress(host, port), 2500)
                        socket = activeSocket
                        val output = DataOutputStream(BufferedOutputStream(activeSocket.getOutputStream()))
                        output.write(byteArrayOf(0x44, 0x53, 0x41, 0x31))
                        output.flush()
                        onStatus("AUDIO REMOTE TERHUBUNG • $host")
                        while (running.get() && activeSocket.isConnected && !activeSocket.isClosed) {
                            val count = audio.read(buffer, 0, buffer.size)
                            if (count > 0) {
                                output.writeInt(count)
                                output.write(buffer, 0, count)
                                output.flush()
                            } else if (count < 0) {
                                throw IllegalStateException("AudioRecord read error: $count")
                            }
                        }
                    } catch (e: Exception) {
                        if (running.get()) onStatus("Audio remote terputus • mencoba sambung ulang...")
                    } finally {
                        try { activeSocket?.close() } catch (_: Exception) { }
                        if (socket === activeSocket) socket = null
                    }
                    if (running.get()) try { Thread.sleep(900) } catch (_: InterruptedException) { break }
                }
            } catch (e: Exception) {
                if (running.get()) onStatus("Pengiriman audio berhenti: ${e.localizedMessage}")
            } finally {
                try { if (audio.recordingState == AudioRecord.RECORDSTATE_RECORDING) audio.stop() } catch (_: Exception) { }
                try { audio.release() } catch (_: Exception) { }
                recorder = null
                running.set(false)
                onStatus("Pengiriman audio remote berhenti.")
            }
        }, "DS-LAN-Audio-Sender").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running.set(false)
        try { socket?.close() } catch (_: Exception) { }
        try {
            val audio = recorder
            if (audio?.recordingState == AudioRecord.RECORDSTATE_RECORDING) audio.stop()
        } catch (_: Exception) { }
        worker?.interrupt()
    }

    fun isRunning(): Boolean = running.get()
}
