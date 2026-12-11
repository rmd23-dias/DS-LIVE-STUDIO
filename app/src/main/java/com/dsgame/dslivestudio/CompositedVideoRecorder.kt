package com.dsgame.dslivestudio

import android.graphics.Canvas
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Encodes the complete studio preview to MP4 with synchronized H.264 video and AAC microphone audio.
 */
class CompositedVideoRecorder(
    private val output: File,
    private val width: Int = 1280,
    private val height: Int = 720,
    private val bitRate: Int = 4_000_000
) {
    private data class PendingSample(
        val isAudio: Boolean,
        val bytes: ByteArray,
        val presentationTimeUs: Long,
        val flags: Int
    )

    private val sampleRate = 48_000
    private val channelCount = 1
    private val muxerLock = Any()
    private val pendingSamples = mutableListOf<PendingSample>()
    private var videoEncoder: MediaCodec? = null
    private var audioEncoder: MediaCodec? = null
    private var audioRecord: AudioRecord? = null
    private var inputSurface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var videoDrainThread: Thread? = null
    private var audioDrainThread: Thread? = null
    private var audioInputThread: Thread? = null
    private val running = AtomicBoolean(false)
    @Volatile private var muxerStarted = false
    @Volatile private var videoTrackIndex = -1
    @Volatile private var audioTrackIndex = -1
    @Volatile private var videoFormat: MediaFormat? = null
    @Volatile private var audioFormat: MediaFormat? = null
    @Volatile private var failure: Throwable? = null
    @Volatile private var microphoneMuted = false

    fun setMicrophoneMuted(muted: Boolean) {
        microphoneMuted = muted
    }

    fun start() {
        output.parentFile?.mkdirs()
        val videoFormatConfig = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, 20)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }
        val video = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        video.configure(videoFormatConfig, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = video.createInputSurface()

        val minAudioBuffer = AudioRecord.getMinBufferSize(
            sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        if (minAudioBuffer <= 0) throw IllegalStateException("Format mikrofon tidak didukung")
        val audioBufferSize = (minAudioBuffer * 2).coerceAtLeast(8192)
        val recorder = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            audioBufferSize
        )
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            throw IllegalStateException("Mikrofon tidak dapat diaktifkan")
        }

        val audioFormatConfig = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channelCount).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val audio = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        audio.configure(audioFormatConfig, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)

        videoEncoder = video
        audioEncoder = audio
        audioRecord = recorder
        muxer = MediaMuxer(output.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        video.start()
        audio.start()
        recorder.startRecording()
        running.set(true)

        videoDrainThread = Thread({ safelyDrain(video, false) }, "DS-Video-Encoder").apply { start() }
        audioDrainThread = Thread({ safelyDrain(audio, true) }, "DS-Audio-Encoder").apply { start() }
        audioInputThread = Thread({ feedMicrophone(audio, recorder, audioBufferSize) }, "DS-Microphone").apply { start() }
    }

    fun drawFrame(draw: (Canvas) -> Unit) {
        if (!running.get()) return
        val surface = inputSurface ?: return
        try {
            val canvas = surface.lockCanvas(null)
            try {
                canvas.drawColor(android.graphics.Color.BLACK)
                val save = canvas.save()
                val scale = minOf(width.toFloat() / canvas.width, height.toFloat() / canvas.height)
                canvas.scale(scale, scale)
                val left = (width / scale - canvas.width) / 2f
                val top = (height / scale - canvas.height) / 2f
                canvas.translate(left, top)
                draw(canvas)
                canvas.restoreToCount(save)
            } finally {
                surface.unlockCanvasAndPost(canvas)
            }
        } catch (t: Throwable) {
            failure = t
        }
    }

    private fun feedMicrophone(codec: MediaCodec, recorder: AudioRecord, bufferSize: Int) {
        val pcm = ByteArray(bufferSize.coerceAtMost(32_768))
        var samplesFed = 0L
        var firstPresentationTimeUs = 0L
        try {
            while (running.get()) {
                val inputIndex = codec.dequeueInputBuffer(10_000)
                if (inputIndex < 0) continue
                val input = codec.getInputBuffer(inputIndex) ?: continue
                input.clear()
                val read = recorder.read(pcm, 0, minOf(pcm.size, input.remaining()), AudioRecord.READ_BLOCKING)
                if (read > 0) {
                    if (firstPresentationTimeUs == 0L) firstPresentationTimeUs = System.nanoTime() / 1_000L
                    if (microphoneMuted) java.util.Arrays.fill(pcm, 0, read, 0.toByte())
                    input.put(pcm, 0, read)
                    val pts = firstPresentationTimeUs + samplesFed * 1_000_000L / sampleRate
                    codec.queueInputBuffer(inputIndex, 0, read, pts, 0)
                    samplesFed += read / 2L
                } else {
                    codec.queueInputBuffer(inputIndex, 0, 0, System.nanoTime() / 1_000L, 0)
                    if (read < 0) throw IllegalStateException("Mikrofon gagal membaca audio ($read)")
                }
            }
            queueAudioEndOfStream(codec, firstPresentationTimeUs + samplesFed * 1_000_000L / sampleRate)
        } catch (t: Throwable) {
            if (running.get()) failure = t
            try { queueAudioEndOfStream(codec, System.nanoTime() / 1_000L) } catch (_: Exception) { }
        }
    }

    private fun queueAudioEndOfStream(codec: MediaCodec, pts: Long) {
        while (true) {
            val index = codec.dequeueInputBuffer(10_000)
            if (index >= 0) {
                codec.queueInputBuffer(index, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                return
            }
        }
    }

    private fun safelyDrain(codec: MediaCodec, audio: Boolean) {
        try {
            drainLoop(codec, audio)
        } catch (t: Throwable) {
            failure = t
        }
    }

    private fun drainLoop(codec: MediaCodec, audio: Boolean) {
        val info = MediaCodec.BufferInfo()
        var outputDone = false
        while (!outputDone) {
            val index = codec.dequeueOutputBuffer(info, 10_000)
            when {
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    synchronized(muxerLock) {
                        if (audio) audioFormat = codec.outputFormat else videoFormat = codec.outputFormat
                        startMuxerIfReadyLocked()
                    }
                }
                index >= 0 -> {
                    val buffer: ByteBuffer? = codec.getOutputBuffer(index)
                    if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && buffer != null) {
                        val bytes = ByteArray(info.size)
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        buffer.get(bytes)
                        synchronized(muxerLock) {
                            val sample = PendingSample(audio, bytes, info.presentationTimeUs, info.flags)
                            if (muxerStarted) writeSampleLocked(sample) else pendingSamples.add(sample)
                        }
                    }
                    outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(index, false)
                }
            }
        }
    }

    private fun startMuxerIfReadyLocked() {
        if (muxerStarted || videoFormat == null || audioFormat == null) return
        val activeMuxer = muxer ?: throw IllegalStateException("Muxer tidak tersedia")
        videoTrackIndex = activeMuxer.addTrack(videoFormat!!)
        audioTrackIndex = activeMuxer.addTrack(audioFormat!!)
        activeMuxer.start()
        muxerStarted = true
        pendingSamples.sortedBy { it.presentationTimeUs }.forEach { writeSampleLocked(it) }
        pendingSamples.clear()
    }

    private fun writeSampleLocked(sample: PendingSample) {
        val activeMuxer = muxer ?: return
        val track = if (sample.isAudio) audioTrackIndex else videoTrackIndex
        val info = MediaCodec.BufferInfo().apply {
            set(0, sample.bytes.size, sample.presentationTimeUs, sample.flags)
        }
        activeMuxer.writeSampleData(track, ByteBuffer.wrap(sample.bytes), info)
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        try { audioRecord?.stop() } catch (_: Exception) { }
        try { audioInputThread?.join(5_000) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        try { videoEncoder?.signalEndOfInputStream() } catch (_: Exception) { }
        try { videoDrainThread?.join(10_000) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        try { audioDrainThread?.join(10_000) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }

        try { audioRecord?.release() } catch (_: Exception) { }
        try { videoEncoder?.stop() } catch (_: Exception) { }
        try { audioEncoder?.stop() } catch (_: Exception) { }
        try { videoEncoder?.release() } catch (_: Exception) { }
        try { audioEncoder?.release() } catch (_: Exception) { }
        try { inputSurface?.release() } catch (_: Exception) { }
        synchronized(muxerLock) {
            try { if (muxerStarted) muxer?.stop() } catch (_: Exception) { }
            try { muxer?.release() } catch (_: Exception) { }
            muxer = null
        }
        videoEncoder = null
        audioEncoder = null
        audioRecord = null
        inputSurface = null
        if (!muxerStarted) throw IllegalStateException("Tidak berhasil menyiapkan audio dan video MP4")
        failure?.let { throw IllegalStateException("Perekaman audio/video gagal", it) }
    }
}
