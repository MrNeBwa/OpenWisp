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

/**
 * Lightweight streaming PCM-16 mono player used for instant Raw vs Denoised A/B comparison
 * and enrolled voiceprint playback.
 */
class AudioPreviewPlayer {
    companion object {
        private const val CHUNK_SAMPLES = 2048
    }

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val lock = Any()
    private val generation = AtomicLong(0L)
    private var activeTrack: AudioTrack? = null
    private var playThread: Thread? = null

    fun playPcm(samples: FloatArray, sampleRate: Int = 16000) {
        stop()
        if (samples.isEmpty() || sampleRate <= 0) return

        val pcm = floatToPcm16(samples)
        val token = generation.incrementAndGet()
        _isPlaying.value = true

        val thread = Thread({
            var track: AudioTrack? = null
            try {
                val minBufBytes = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                if (minBufBytes <= 0) return@Thread

                val bufBytes = max(minBufBytes, CHUNK_SAMPLES * 2 * 2)
                track = AudioTrack.Builder()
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
                    return@Thread
                }

                synchronized(lock) {
                    if (generation.get() != token) {
                        return@Thread
                    }
                    activeTrack = track
                }

                track.play()

                var offset = 0
                while (offset < pcm.size && generation.get() == token) {
                    val count = min(CHUNK_SAMPLES, pcm.size - offset)
                    val written = track.write(pcm, offset, count, AudioTrack.WRITE_BLOCKING)
                    if (written <= 0) break
                    offset += written
                }

                if (generation.get() == token) {
                    try {
                        track.stop()
                    } catch (_: Throwable) {
                    }
                }
            } catch (_: Throwable) {
                // Ignore AudioTrack hardware/environment failures safely
            } finally {
                synchronized(lock) {
                    if (activeTrack === track) {
                        activeTrack = null
                    }
                    if (generation.get() == token) {
                        _isPlaying.value = false
                    }
                }
                try {
                    track?.release()
                } catch (_: Throwable) {
                }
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
        val trackToStop: AudioTrack?
        val threadToJoin: Thread?
        synchronized(lock) {
            trackToStop = activeTrack
            activeTrack = null
            threadToJoin = playThread
            playThread = null
        }
        _isPlaying.value = false

        try {
            trackToStop?.pause()
            trackToStop?.flush()
            trackToStop?.stop()
        } catch (_: Throwable) {
        }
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
