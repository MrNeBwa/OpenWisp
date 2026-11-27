package com.wispflow.app.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class DrainStepResult {
    CONTINUE,
    COMPLETE,
    STALLED,
    TIMED_OUT
}

/**
 * Lightweight streaming PCM-16 mono player used for instant Raw vs Denoised A/B comparison
 * and enrolled voiceprint playback.
 */
class AudioPreviewPlayer {
    companion object {
        private const val CHUNK_SAMPLES = 2048
        private const val DRAIN_POLL_MS = 20L
        private const val DRAIN_MARGIN_MS = 350L
        private const val MIN_DRAIN_WAIT_MS = 250L
        private const val MAX_DRAIN_WAIT_MS = 3000L
        internal const val STALL_TIMEOUT_MS = 220L

        internal fun computeMaxDrainWaitMs(
            writtenSamples: Int,
            bufferSizeBytes: Int,
            sampleRate: Int
        ): Long {
            if (writtenSamples <= 0 || sampleRate <= 0) return 0L
            val bufferFrames = (bufferSizeBytes / 2).coerceAtLeast(0)
            val maxBufferedFrames = min(writtenSamples, bufferFrames)
            val bufferedMs = (maxBufferedFrames * 1000L) / sampleRate
            return (bufferedMs + DRAIN_MARGIN_MS).coerceIn(MIN_DRAIN_WAIT_MS, MAX_DRAIN_WAIT_MS)
        }

        internal fun evaluateDrainStep(
            headFrames: Long,
            targetFrames: Int,
            lastHeadFrames: Long,
            elapsedSinceProgressMs: Long,
            elapsedTotalMs: Long,
            maxWaitMs: Long,
            stallTimeoutMs: Long = STALL_TIMEOUT_MS
        ): DrainStepResult {
            if (targetFrames <= 0 || headFrames >= targetFrames.toLong()) {
                return DrainStepResult.COMPLETE
            }
            if (elapsedTotalMs >= maxWaitMs) {
                return DrainStepResult.TIMED_OUT
            }
            if (lastHeadFrames >= 0L && headFrames <= lastHeadFrames && elapsedSinceProgressMs >= stallTimeoutMs) {
                return DrainStepResult.STALLED
            }
            return DrainStepResult.CONTINUE
        }
    }

    private class ManagedTrack(private val track: AudioTrack) {
        private val trackLock = Any()
        private var released = false
        private var interrupted = false

        fun playSafely(): Boolean {
            synchronized(trackLock) {
                if (released || interrupted) return false
                return try {
                    track.play()
                    true
                } catch (_: Throwable) {
                    false
                }
            }
        }

        fun stopForDrain(): Boolean {
            synchronized(trackLock) {
                if (released || interrupted) return false
                return try {
                    track.stop()
                    true
                } catch (_: Throwable) {
                    false
                }
            }
        }

        fun playbackHeadPositionSafely(): Long? {
            synchronized(trackLock) {
                if (released || interrupted) return null
                return try {
                    track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                } catch (_: Throwable) {
                    null
                }
            }
        }

        fun interrupt() {
            synchronized(trackLock) {
                if (released || interrupted) return
                interrupted = true
                try {
                    track.pause()
                    track.flush()
                    track.stop()
                } catch (_: Throwable) {
                }
            }
        }

        fun releaseSafely() {
            synchronized(trackLock) {
                if (released) return
                released = true
                try {
                    track.release()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val lock = Any()
    private val drainSignal = Object()
    private val generation = AtomicLong(0L)
    private var activeTrack: ManagedTrack? = null
    private var playThread: Thread? = null

    fun playPcm(samples: FloatArray, sampleRate: Int = 16000) {
        stop()
        if (samples.isEmpty() || sampleRate <= 0) return

        val pcm = floatToPcm16(samples)
        val token = generation.incrementAndGet()
        _isPlaying.value = true

        val thread = Thread({
            var managed: ManagedTrack? = null
            try {
                val minBufBytes = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBufBytes <= 0) return@Thread

                val bufBytes = max(minBufBytes, CHUNK_SAMPLES * 2 * 2)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(bufBytes)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                if (track.state != AudioTrack.STATE_INITIALIZED) {
                    try {
                        track.release()
                    } catch (_: Throwable) {
                    }
                    return@Thread
                }

                val currentManaged = ManagedTrack(track)
                synchronized(lock) {
                    if (generation.get() != token) {
                        currentManaged.releaseSafely()
                        return@Thread
                    }
                    managed = currentManaged
                    activeTrack = currentManaged
                }

                if (!currentManaged.playSafely()) return@Thread

                var offset = 0
                while (offset < pcm.size && generation.get() == token) {
                    val count = min(CHUNK_SAMPLES, pcm.size - offset)
                    val written = track.write(pcm, offset, count, AudioTrack.WRITE_BLOCKING)
                    if (written <= 0) break
                    offset += written
                }

                if (offset > 0 && generation.get() == token && currentManaged.stopForDrain()) {
                    waitForDrain(
                        managed = currentManaged,
                        writtenSamples = offset,
                        bufferSizeBytes = bufBytes,
                        sampleRate = sampleRate,
                        token = token
                    )
                }
            } catch (_: Throwable) {
                // Ignore AudioTrack hardware/environment failures safely
            } finally {
                synchronized(lock) {
                    if (activeTrack === managed) {
                        activeTrack = null
                    }
                    if (playThread === Thread.currentThread()) {
                        playThread = null
                    }
                    if (generation.get() == token) {
                        _isPlaying.value = false
                    }
                }
                managed?.releaseSafely()
            }
        }, "WispAudioPreview")

        synchronized(lock) {
            if (generation.get() == token) {
                playThread = thread
                thread.start()
            }
        }
    }

    fun stop() {
        val token = generation.incrementAndGet()
        synchronized(drainSignal) {
            drainSignal.notifyAll()
        }
        val trackToStop: ManagedTrack?
        val threadToJoin: Thread?
        synchronized(lock) {
            trackToStop = activeTrack
            activeTrack = null
            threadToJoin = playThread
            playThread = null
        }
        _isPlaying.value = false

        trackToStop?.interrupt()
        if (threadToJoin != null && threadToJoin !== Thread.currentThread()) {
            try {
                threadToJoin.join(300L)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        if (generation.get() == token) {
            _isPlaying.value = false
        }
    }

    fun release() {
        stop()
    }

    private fun waitForDrain(
        managed: ManagedTrack,
        writtenSamples: Int,
        bufferSizeBytes: Int,
        sampleRate: Int,
        token: Long
    ) {
        val maxWaitMs = computeMaxDrainWaitMs(writtenSamples, bufferSizeBytes, sampleRate)
        if (maxWaitMs <= 0L) return

        val startMs = monotonicMs()
        var lastHead = -1L
        var lastProgressMs = startMs

        while (generation.get() == token) {
            val head = managed.playbackHeadPositionSafely() ?: break
            val nowMs = monotonicMs()
            if (head > lastHead) {
                lastHead = head
                lastProgressMs = nowMs
            }
            val step = evaluateDrainStep(
                headFrames = head,
                targetFrames = writtenSamples,
                lastHeadFrames = lastHead,
                elapsedSinceProgressMs = nowMs - lastProgressMs,
                elapsedTotalMs = nowMs - startMs,
                maxWaitMs = maxWaitMs
            )
            if (step != DrainStepResult.CONTINUE) break

            val remainingMs = (maxWaitMs - (nowMs - startMs)).coerceAtLeast(1L)
            synchronized(drainSignal) {
                if (generation.get() != token) return
                try {
                    drainSignal.wait(min(DRAIN_POLL_MS, remainingMs))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
            }
        }
    }

    private fun monotonicMs(): Long = System.nanoTime() / 1_000_000L

    private fun floatToPcm16(samples: FloatArray): ShortArray {
        return ShortArray(samples.size) { i ->
            val s = samples[i]
            val safe = if (s.isFinite()) s.coerceIn(-1f, 1f) else 0f
            (safe * 32767f).roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
        }
    }
}
