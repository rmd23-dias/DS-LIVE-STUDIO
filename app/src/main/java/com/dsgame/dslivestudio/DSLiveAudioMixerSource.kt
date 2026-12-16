package com.dsgame.dslivestudio

import com.pedro.encoder.Frame
import com.pedro.encoder.input.audio.GetMicrophoneData
import com.pedro.encoder.input.sources.audio.AudioSource
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.MixAudioSource
import android.media.projection.MediaProjection
import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Central PCM mixer for studio/local audio and the remote Wi-Fi microphone.
 * Audio format is mono PCM16 at 44.1 kHz, matching DS LIVE STUDIO prepareAudio().
 */
class DSLiveAudioMixerSource(
    private val projection: MediaProjection?,
    private val port: Int = 8766,
    private val onRemoteConnectionChanged: (Boolean) -> Unit = {}
) : AudioSource() {

    private class PcmQueue {
        private val chunks = ArrayDeque<ByteArray>()
        private var headOffset = 0
        private var available = 0

        @Synchronized fun offer(bytes: ByteArray) {
            if (bytes.isEmpty()) return
            // Bound latency/memory to roughly 500 ms. Drop oldest audio on overload.
            while (available + bytes.size > 44100 && chunks.isNotEmpty()) {
                val first = chunks.removeFirst()
                available -= first.size - headOffset
                headOffset = 0
            }
            chunks.addLast(bytes)
            available += bytes.size
            (this as java.lang.Object).notifyAll()
        }

        @Synchronized fun take(size: Int, waitMs: Long): ByteArray {
            val deadline = System.currentTimeMillis() + waitMs
            while (available == 0 && waitMs > 0) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) break
                try { (this as java.lang.Object).wait(left) } catch (_: InterruptedException) { break }
            }
            val out = ByteArray(size)
            var written = 0
            while (written < size && chunks.isNotEmpty()) {
                val first = chunks.peekFirst()
                val count = minOf(size - written, first.size - headOffset)
                System.arraycopy(first, headOffset, out, written, count)
                written += count
                headOffset += count
                available -= count
                if (headOffset >= first.size) {
                    chunks.removeFirst()
                    headOffset = 0
                }
            }
            return out
        }

        @Synchronized fun clear() {
            chunks.clear()
            headOffset = 0
            available = 0
        }
    }

    private val running = AtomicBoolean(false)
    private val localPcm = PcmQueue()
    private val remotePcm = PcmQueue()
    private var localSource: AudioSource? = null
    private var remoteSource: LanPcmAudioSource? = null
    private var mixerThread: Thread? = null

    @Volatile var remoteMicVolume: Float = 1.0f
        set(value) { field = value.coerceIn(0f, 2f) }
    @Volatile var localMicVolume: Float = 0.0f
        set(value) { field = value.coerceIn(0f, 2f); applyLocalLevels() }
    @Volatile var internalVolume: Float = 1.0f
        set(value) { field = value.coerceIn(0f, 2f); applyLocalLevels() }

    private val localCallback = object : GetMicrophoneData {
        override fun inputPCMData(frame: Frame) {
            localPcm.offer(frame.buffer.copyOfRange(frame.offset, frame.offset + frame.size))
        }
    }
    private val remoteCallback = object : GetMicrophoneData {
        override fun inputPCMData(frame: Frame) {
            remotePcm.offer(frame.buffer.copyOfRange(frame.offset, frame.offset + frame.size))
        }
    }

    override fun create(sampleRate: Int, isStereo: Boolean, echoCanceler: Boolean, noiseSuppressor: Boolean): Boolean {
        require(sampleRate == 44100) { "DS LIVE mixer requires 44.1 kHz" }
        require(!isStereo) { "DS LIVE mixer currently uses mono PCM" }
        val local = if (projection != null) MixAudioSource(projection) else MicrophoneSource()
        val localReady = local.init(sampleRate, false, echoCanceler, noiseSuppressor)
        if (!localReady) return false
        localSource = local
        val remote = LanPcmAudioSource(port, onRemoteConnectionChanged)
        if (!remote.init(sampleRate, false, false, false)) {
            local.release()
            localSource = null
            return false
        }
        remoteSource = remote
        applyLocalLevels()
        return true
    }

    private fun applyLocalLevels() {
        when (val source = localSource) {
            is MixAudioSource -> {
                source.microphoneVolume = localMicVolume
                source.internalVolume = internalVolume
            }
            is MicrophoneSource -> source.microphoneVolume = localMicVolume
        }
    }

    override fun start(getMicrophoneData: GetMicrophoneData) {
        this.getMicrophoneData = getMicrophoneData
        if (!running.compareAndSet(false, true)) return
        localPcm.clear()
        remotePcm.clear()
        localSource?.start(localCallback)
        remoteSource?.volume = 1.0f
        remoteSource?.start(remoteCallback)

        mixerThread = Thread({
            val bytesPerFrame = 2048
            while (running.get()) {
                // 23.2 ms of mono PCM16. A missing input is treated as silence.
                val local = localPcm.take(bytesPerFrame, 18)
                val remote = remotePcm.take(bytesPerFrame, 0)
                val mixed = ByteArray(bytesPerFrame)
                var i = 0
                while (i + 1 < bytesPerFrame) {
                    val a = ((local[i].toInt() and 0xff) or (local[i + 1].toInt() shl 8)).toShort().toInt()
                    val b = ((remote[i].toInt() and 0xff) or (remote[i + 1].toInt() shl 8)).toShort().toInt()
                    val value = (a + b * remoteMicVolume).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    mixed[i] = (value and 0xff).toByte()
                    mixed[i + 1] = ((value shr 8) and 0xff).toByte()
                    i += 2
                }
                this.getMicrophoneData?.inputPCMData(Frame(mixed, 0, mixed.size, System.nanoTime() / 1000L))
            }
        }, "DS-LIVE-Audio-Mixer").apply {
            isDaemon = true
            start()
        }
    }

    fun setRemoteMicMuted(muted: Boolean) {
        remoteSource?.let { if (muted) it.mute() else it.unMute() }
        if (muted) remoteMicVolume = 0f else if (remoteMicVolume == 0f) remoteMicVolume = 1f
    }

    override fun stop() {
        running.set(false)
        try { mixerThread?.interrupt() } catch (_: Exception) { }
        try { mixerThread?.join(800) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        mixerThread = null
        try { remoteSource?.stop() } catch (_: Exception) { }
        try { localSource?.stop() } catch (_: Exception) { }
        localPcm.clear()
        remotePcm.clear()
        getMicrophoneData = null
    }

    override fun isRunning(): Boolean = running.get()

    override fun release() {
        stop()
        try { remoteSource?.release() } catch (_: Exception) { }
        try { localSource?.release() } catch (_: Exception) { }
        remoteSource = null
        localSource = null
    }
}
