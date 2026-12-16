package com.dsgame.dslivestudio

import com.pedro.encoder.Frame
import com.pedro.encoder.input.audio.GetMicrophoneData
import com.pedro.encoder.input.sources.audio.AudioSource
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Receives mono PCM16 audio from a companion phone over the local Wi-Fi network.
 * Protocol: "DSA1" handshake, followed by repeated [4-byte length][PCM16 bytes] packets.
 */
class LanPcmAudioSource(
    private val port: Int = 8766,
    private val onConnectionChanged: (Boolean) -> Unit = {}
) : AudioSource() {
    private val running = AtomicBoolean(false)
    @Volatile private var server: ServerSocket? = null
    @Volatile private var client: Socket? = null
    @Volatile private var muted = false
    @Volatile var volume: Float = 1.0f
        set(value) { field = value.coerceIn(0f, 2f) }
    private var worker: Thread? = null

    override fun create(sampleRate: Int, isStereo: Boolean, echoCanceler: Boolean, noiseSuppressor: Boolean): Boolean {
        require(sampleRate == 44100) { "LAN audio currently requires 44.1 kHz" }
        require(!isStereo) { "LAN audio currently uses mono PCM" }
        return true
    }

    override fun start(getMicrophoneData: GetMicrophoneData) {
        this.getMicrophoneData = getMicrophoneData
        if (!running.compareAndSet(false, true)) return
        worker = Thread({
            try {
                server = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
                while (running.get()) {
                    var incoming: Socket? = null
                    try {
                        incoming = server?.accept() ?: break
                        incoming.tcpNoDelay = true
                        incoming.soTimeout = 5000
                        client = incoming
                        val input = DataInputStream(BufferedInputStream(incoming.getInputStream()))
                        val magic = ByteArray(4)
                        input.readFully(magic)
                        if (!magic.contentEquals(byteArrayOf(0x44, 0x53, 0x41, 0x31))) {
                            incoming.close()
                            client = null
                            continue
                        }
                        onConnectionChanged(true)
                        while (running.get() && !incoming.isClosed) {
                            val size = try { input.readInt() } catch (_: Exception) { break }
                            if (size !in 2..8192 || size % 2 != 0) break
                            val pcm = ByteArray(size)
                            input.readFully(pcm)
                            if (muted) {
                                pcm.fill(0)
                            } else if (volume != 1.0f) {
                                val gain = volume
                                var i = 0
                                while (i + 1 < pcm.size) {
                                    val sample = ((pcm[i].toInt() and 0xff) or (pcm[i + 1].toInt() shl 8)).toShort().toInt()
                                    val adjusted = (sample * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                                    pcm[i] = (adjusted and 0xff).toByte()
                                    pcm[i + 1] = ((adjusted shr 8) and 0xff).toByte()
                                    i += 2
                                }
                            }
                            this.getMicrophoneData?.inputPCMData(
                                Frame(pcm, 0, pcm.size, System.nanoTime() / 1000L)
                            )
                        }
                    } catch (_: Exception) {
                    } finally {
                        try { incoming?.close() } catch (_: Exception) { }
                        if (client === incoming) client = null
                        onConnectionChanged(false)
                    }
                }
            } catch (_: Exception) {
            } finally {
                running.set(false)
                try { server?.close() } catch (_: Exception) { }
                server = null
            }
        }, "DS-LAN-Audio-Receiver").apply {
            isDaemon = true
            start()
        }
    }

    fun mute() { muted = true }
    fun unMute() { muted = false }
    fun isMuted(): Boolean = muted

    override fun stop() {
        running.set(false)
        try { client?.close() } catch (_: Exception) { }
        try { server?.close() } catch (_: Exception) { }
        worker?.interrupt()
        try { worker?.join(1200) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        worker = null
        client = null
        server = null
        getMicrophoneData = null
    }

    override fun isRunning(): Boolean = running.get()
    override fun release() = stop()
}
