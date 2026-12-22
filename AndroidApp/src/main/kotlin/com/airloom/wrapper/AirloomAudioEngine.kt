package com.airloom.wrapper

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.sqrt

/**
 * Low-latency push-to-talk PCM audio engine built on [AudioRecord] and [AudioTrack].
 *
 * Defaults to 8 kHz, 16-bit mono PCM in 20 ms frames (320 bytes/frame), which keeps
 * each [AirloomPacket] (14-byte header + 320-byte payload = 334 bytes) compact enough
 * for BLE 5.0 extended ATT MTUs and Wi-Fi Aware frames without extra fragmentation.
 */
class AirloomAudioEngine(
    val sampleRateHz: Int = DEFAULT_SAMPLE_RATE_HZ,
    val frameDurationMs: Int = DEFAULT_FRAME_DURATION_MS,
    private val onFrameCaptured: (ByteArray) -> Unit,
    private val onTxLevelChanged: (Float) -> Unit = {},
    private val onIncomingAudio: (senderNodeID: Int, level: Float) -> Unit = { _, _ -> },
    private val onError: (String) -> Unit = {},
) {
    companion object {
        const val DEFAULT_SAMPLE_RATE_HZ = 8_000
        const val DEFAULT_FRAME_DURATION_MS = 20
        private const val BYTES_PER_SAMPLE = 2
        private const val MAX_PLAYBACK_QUEUE_FRAMES = 64
        private const val PLAYBACK_POLL_TIMEOUT_MS = 150L
        private const val SPEAKER_IDLE_TIMEOUT_MS = 350L
    }

    init {
        require(sampleRateHz > 0) { "sampleRateHz must be positive" }
        require(frameDurationMs > 0) { "frameDurationMs must be positive" }
    }

    private data class PlaybackFrame(
        val pcmBytes: ByteArray,
        val senderNodeID: Int,
    )

    val frameSamples: Int = (sampleRateHz * frameDurationMs) / 1000
    val frameBytes: Int = frameSamples * BYTES_PER_SAMPLE

    private val isTransmitting = AtomicBoolean(false)
    private val isPlaybackRunning = AtomicBoolean(false)
    private val isReleased = AtomicBoolean(false)

    private val stateLock = Any()
    private var captureThread: Thread? = null
    private var playbackThread: Thread? = null

    @Volatile
    private var audioRecord: AudioRecord? = null

    @Volatile
    private var audioTrack: AudioTrack? = null

    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null

    private val playbackQueue = ArrayBlockingQueue<PlaybackFrame>(MAX_PLAYBACK_QUEUE_FRAMES)

    val transmitting: Boolean
        get() = isTransmitting.get()

    val playing: Boolean
        get() = isPlaybackRunning.get()

    /**
     * Starts microphone capture for push-to-talk transmission.
     * Caller must hold `android.permission.RECORD_AUDIO` before invoking this method.
     *
     * @return true if capture started (or was already active), false on failure.
     */
    @SuppressLint("MissingPermission")
    fun startTransmit(): Boolean {
        if (isReleased.get()) return false
        if (!isTransmitting.compareAndSet(false, true)) return true

        val record = createAudioRecord()
        if (record == null) {
            isTransmitting.set(false)
            return false
        }

        val sessionId = record.audioSessionId
        val aec = if (AcousticEchoCanceler.isAvailable()) {
            runCatching {
                AcousticEchoCanceler.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
        } else {
            null
        }
        val ns = if (NoiseSuppressor.isAvailable()) {
            runCatching {
                NoiseSuppressor.create(sessionId)?.apply { enabled = true }
            }.getOrNull()
        } else {
            null
        }

        val started = runCatching {
            record.startRecording()
            record.recordingState == AudioRecord.RECORDSTATE_RECORDING
        }.getOrElse { error ->
            onError("Failed to start microphone capture: ${error.message ?: error.javaClass.simpleName}")
            false
        }

        if (!started) {
            safeReleaseEffects(aec, ns)
            runCatching { record.release() }
            isTransmitting.set(false)
            return false
        }

        synchronized(stateLock) {
            if (isReleased.get() || !isTransmitting.get()) {
                safeReleaseEffects(aec, ns)
                runCatching {
                    record.stop()
                    record.release()
                }
                return false
            }
            audioRecord = record
            echoCanceler = aec
            noiseSuppressor = ns
            captureThread = thread(start = true, name = "Airloom-AudioCapture") {
                runCaptureLoop(record)
            }
        }
        return true
    }

    /** Stops push-to-talk microphone capture and releases the active [AudioRecord]. */
    fun stopTransmit() {
        isTransmitting.set(false)

        val threadToJoin: Thread?
        val recordToRelease: AudioRecord?
        val aecToRelease: AcousticEchoCanceler?
        val nsToRelease: NoiseSuppressor?

        synchronized(stateLock) {
            threadToJoin = captureThread
            captureThread = null
            recordToRelease = audioRecord
            audioRecord = null
            aecToRelease = echoCanceler
            echoCanceler = null
            nsToRelease = noiseSuppressor
            noiseSuppressor = null
        }

        runCatching { recordToRelease?.stop() }
        if (threadToJoin != null && threadToJoin !== Thread.currentThread()) {
            runCatching { threadToJoin.join(500) }
        }
        safeReleaseEffects(aecToRelease, nsToRelease)
        runCatching { recordToRelease?.release() }
        onTxLevelChanged(0f)
    }

    /** Starts the streaming [AudioTrack] playback worker for incoming mesh voice frames. */
    fun startPlayback(): Boolean {
        if (isReleased.get()) return false
        if (!isPlaybackRunning.compareAndSet(false, true)) return true

        val track = createAudioTrack()
        if (track == null) {
            isPlaybackRunning.set(false)
            return false
        }

        val started = runCatching {
            track.play()
            track.playState == AudioTrack.PLAYSTATE_PLAYING
        }.getOrElse { error ->
            onError("Failed to start audio playback: ${error.message ?: error.javaClass.simpleName}")
            false
        }

        if (!started) {
            runCatching { track.release() }
            isPlaybackRunning.set(false)
            return false
        }

        synchronized(stateLock) {
            if (isReleased.get() || !isPlaybackRunning.get()) {
                runCatching {
                    track.stop()
                    track.release()
                }
                return false
            }
            audioTrack = track
            playbackThread = thread(start = true, name = "Airloom-AudioPlayback") {
                runPlaybackLoop(track)
            }
        }
        return true
    }

    /** Stops incoming audio playback and clears queued frames. */
    fun stopPlayback() {
        isPlaybackRunning.set(false)
        playbackQueue.clear()

        val threadToJoin: Thread?
        val trackToRelease: AudioTrack?

        synchronized(stateLock) {
            threadToJoin = playbackThread
            playbackThread = null
            trackToRelease = audioTrack
            audioTrack = null
        }

        runCatching { trackToRelease?.pause() }
        runCatching { trackToRelease?.flush() }
        runCatching { trackToRelease?.stop() }
        if (threadToJoin != null && threadToJoin !== Thread.currentThread()) {
            runCatching { threadToJoin.join(500) }
        }
        runCatching { trackToRelease?.release() }
        onIncomingAudio(0, 0f)
    }

    /**
     * Enqueues a decoded PCM voice payload from the mesh router without blocking the JNI thread.
     * Drops the oldest frame if the queue is full to keep intercom latency bounded.
     */
    fun enqueuePlayback(pcmBytes: ByteArray, senderNodeID: Int) {
        if (isReleased.get() || pcmBytes.size < BYTES_PER_SAMPLE) return
        if (!isPlaybackRunning.get()) {
            startPlayback()
        }
        val frame = PlaybackFrame(pcmBytes.copyOf(), senderNodeID)
        while (!playbackQueue.offer(frame)) {
            if (playbackQueue.poll() == null) break
        }
    }

    /** Releases all capture and playback resources. Safe to call multiple times. */
    fun release() {
        if (!isReleased.compareAndSet(false, true)) return
        stopTransmit()
        stopPlayback()
    }

    private fun runCaptureLoop(record: AudioRecord) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val frameBuffer = ByteArray(frameBytes)
        var filled = 0

        try {
            while (isTransmitting.get() && !isReleased.get()) {
                val read = record.read(frameBuffer, filled, frameBytes - filled, AudioRecord.READ_BLOCKING)
                if (read > 0) {
                    filled += read
                    if (filled >= frameBytes) {
                        val level = computeNormalizedRms(frameBuffer, frameBytes)
                        onTxLevelChanged(level)
                        onFrameCaptured(frameBuffer.copyOf())
                        filled = 0
                    }
                } else if (read < 0) {
                    if (isTransmitting.get()) {
                        onError("AudioRecord read error ($read)")
                    }
                    break
                }
            }
        } catch (error: Exception) {
            if (isTransmitting.get()) {
                onError("Audio capture interrupted: ${error.message ?: error.javaClass.simpleName}")
            }
        } finally {
            isTransmitting.set(false)
            onTxLevelChanged(0f)
        }
    }

    private fun runPlaybackLoop(track: AudioTrack) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        var lastAudioTimestampMs = 0L
        var activeSpeakerId = 0

        try {
            while (isPlaybackRunning.get() && !isReleased.get()) {
                val frame = playbackQueue.poll(PLAYBACK_POLL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                val now = System.currentTimeMillis()
                if (frame != null) {
                    // Align write length to 16-bit PCM sample boundary
                    val writableBytes = frame.pcmBytes.size - (frame.pcmBytes.size % BYTES_PER_SAMPLE)
                    if (writableBytes >= BYTES_PER_SAMPLE) {
                        val level = computeNormalizedRms(frame.pcmBytes, writableBytes)
                        activeSpeakerId = frame.senderNodeID
                        lastAudioTimestampMs = now
                        onIncomingAudio(activeSpeakerId, level)
                        track.write(frame.pcmBytes, 0, writableBytes, AudioTrack.WRITE_BLOCKING)
                    }
                } else if (activeSpeakerId != 0 && now - lastAudioTimestampMs >= SPEAKER_IDLE_TIMEOUT_MS) {
                    activeSpeakerId = 0
                    onIncomingAudio(0, 0f)
                }
            }
        } catch (_: InterruptedException) {
            // Normal shutdown
        } catch (error: Exception) {
            if (isPlaybackRunning.get()) {
                onError("Audio playback interrupted: ${error.message ?: error.javaClass.simpleName}")
            }
        } finally {
            onIncomingAudio(0, 0f)
        }
    }

    @SuppressLint("MissingPermission")
    private fun createAudioRecord(): AudioRecord? {
        val minBufSize = AudioRecord.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBufSize <= 0) {
            onError("Device does not support $sampleRateHz Hz mono 16-bit audio capture")
            return null
        }

        val bufferSize = maxOf(minBufSize * 2, frameBytes * 4)
        val audioSources = listOf(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.MIC,
        )

        var lastError: String? = null
        for (source in audioSources) {
            try {
                val record = AudioRecord(
                    source,
                    sampleRateHz,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize,
                )
                if (record.state == AudioRecord.STATE_INITIALIZED) {
                    return record
                }
                record.release()
            } catch (error: SecurityException) {
                onError("Microphone permission is required for push-to-talk")
                return null
            } catch (error: Exception) {
                lastError = error.message ?: error.javaClass.simpleName
            }
        }

        onError("Unable to initialize AudioRecord${lastError?.let { ": $it" } ?: ""}")
        return null
    }

    private fun createAudioTrack(): AudioTrack? {
        val minBufSize = AudioTrack.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        if (minBufSize <= 0) {
            onError("Device does not support $sampleRateHz Hz mono 16-bit audio playback")
            return null
        }

        val bufferSize = maxOf(minBufSize * 2, frameBytes * 6)
        return try {
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        // USAGE_MEDIA routes walkie-talkie audio to the loudspeaker by default
                        // (and still respects connected headsets) without forcing call mode.
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRateHz)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(bufferSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()

            if (track.state == AudioTrack.STATE_INITIALIZED) {
                track
            } else {
                track.release()
                onError("AudioTrack failed to initialize")
                null
            }
        } catch (error: Exception) {
            onError("Unable to initialize AudioTrack: ${error.message ?: error.javaClass.simpleName}")
            null
        }
    }

    private fun safeReleaseEffects(aec: AcousticEchoCanceler?, ns: NoiseSuppressor?) {
        runCatching { aec?.release() }
        runCatching { ns?.release() }
    }

    private fun computeNormalizedRms(pcmBytes: ByteArray, length: Int): Float {
        val sampleCount = length / BYTES_PER_SAMPLE
        if (sampleCount == 0) return 0f
        var sumSquares = 0.0
        var idx = 0
        while (idx + 1 < length) {
            val lo = pcmBytes[idx].toInt() and 0xFF
            val hi = pcmBytes[idx + 1].toInt()
            val sample = (hi shl 8) or lo
            val normalized = sample / 32768.0
            sumSquares += normalized * normalized
            idx += 2
        }
        val rms = sqrt(sumSquares / sampleCount).toFloat()
        // Mild visual boost so normal speech spans the level meter clearly
        return (rms * 3.5f).coerceIn(0f, 1f)
    }
}
