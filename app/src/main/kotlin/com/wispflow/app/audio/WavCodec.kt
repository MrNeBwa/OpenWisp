package com.wispflow.app.audio

import java.io.ByteArrayOutputStream
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Stateless PCM-16 mono WAV encoder/decoder shared by VoiceEnrollmentManager and OpenAiCompatibleClient.
 */
object WavCodec {
    private const val WAV_HEADER_BYTES = 44
    private const val PCM_FORMAT = 1
    private const val MONO_CHANNELS = 1
    private const val BITS_PER_SAMPLE = 16

    fun encodePcm16MonoWav(samples: FloatArray, sampleRate: Int = 16000): ByteArray {
        require(sampleRate > 0) { "sampleRate must be positive, got $sampleRate" }
        val dataSize = samples.size * 2
        val byteRate = sampleRate * MONO_CHANNELS * (BITS_PER_SAMPLE / 8)
        val blockAlign = MONO_CHANNELS * (BITS_PER_SAMPLE / 8)
        val out = ByteArrayOutputStream(WAV_HEADER_BYTES + dataSize)

        // RIFF chunk descriptor
        out.writeAscii("RIFF")
        out.writeIntLe(36 + dataSize)
        out.writeAscii("WAVE")

        // fmt sub-chunk
        out.writeAscii("fmt ")
        out.writeIntLe(16) // PCM fmt chunk size
        out.writeShortLe(PCM_FORMAT)
        out.writeShortLe(MONO_CHANNELS)
        out.writeIntLe(sampleRate)
        out.writeIntLe(byteRate)
        out.writeShortLe(blockAlign)
        out.writeShortLe(BITS_PER_SAMPLE)

        // data sub-chunk
        out.writeAscii("data")
        out.writeIntLe(dataSize)
        for (sample in samples) {
            val safe = if (sample.isNaN()) 0f else sample.coerceIn(-1f, 1f)
            val pcm = (safe * 32767f).roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out.write(pcm and 0xFF)
            out.write((pcm shr 8) and 0xFF)
        }
        return out.toByteArray()
    }

    fun decodePcm16MonoWav(wavBytes: ByteArray): Pair<FloatArray, Int> {
        require(wavBytes.size >= WAV_HEADER_BYTES) {
            "WAV payload too short (${wavBytes.size} bytes)"
        }
        require(wavBytes.asciiAt(0, 4) == "RIFF" && wavBytes.asciiAt(8, 4) == "WAVE") {
            "Invalid RIFF/WAVE header"
        }

        var sampleRate = -1
        var audioFormat = -1
        var channels = -1
        var bitsPerSample = -1
        var dataOffset = -1
        var dataBytes = 0

        var offset = 12
        while (offset + 8 <= wavBytes.size) {
            val chunkId = wavBytes.asciiAt(offset, 4)
            val rawChunkSize = wavBytes.readUInt32Le(offset + 4)
            val bodyStart = offset + 8
            val available = (wavBytes.size - bodyStart).coerceAtLeast(0)
            val boundedSize = min(rawChunkSize, available.toLong()).toInt()

            when (chunkId) {
                "fmt " -> {
                    require(boundedSize >= 16) { "Truncated fmt chunk ($boundedSize bytes)" }
                    audioFormat = wavBytes.readUInt16Le(bodyStart)
                    channels = wavBytes.readUInt16Le(bodyStart + 2)
                    sampleRate = wavBytes.readUInt32Le(bodyStart + 4).toInt()
                    bitsPerSample = wavBytes.readUInt16Le(bodyStart + 14)
                }

                "data" -> {
                    dataOffset = bodyStart
                    dataBytes = boundedSize
                    break
                }
            }

            val padded = boundedSize + (boundedSize and 1)
            val next = bodyStart + padded
            if (next <= offset) break
            offset = next
        }

        require(audioFormat == PCM_FORMAT) { "Unsupported WAV audio format: $audioFormat" }
        require(channels == MONO_CHANNELS) { "Expected mono WAV, got $channels channels" }
        require(bitsPerSample == BITS_PER_SAMPLE) { "Expected 16-bit PCM WAV, got $bitsPerSample bits" }
        require(sampleRate > 0) { "Invalid WAV sample rate: $sampleRate" }
        require(dataOffset >= 0) { "WAV missing data chunk" }

        val sampleCount = dataBytes / 2
        val samples = FloatArray(sampleCount)
        for (i in 0 until sampleCount) {
            val idx = dataOffset + i * 2
            val lo = wavBytes[idx].toInt() and 0xFF
            val hi = wavBytes[idx + 1].toInt()
            val pcm = (hi shl 8) or lo
            samples[i] = (pcm / 32767f).coerceIn(-1f, 1f)
        }
        return samples to sampleRate
    }

    private fun ByteArrayOutputStream.writeAscii(s: String) {
        write(s.toByteArray(Charsets.US_ASCII))
    }

    private fun ByteArrayOutputStream.writeIntLe(v: Int) {
        write(v and 0xFF)
        write((v ushr 8) and 0xFF)
        write((v ushr 16) and 0xFF)
        write((v ushr 24) and 0xFF)
    }

    private fun ByteArrayOutputStream.writeShortLe(v: Int) {
        write(v and 0xFF)
        write((v ushr 8) and 0xFF)
    }

    private fun ByteArray.asciiAt(offset: Int, len: Int): String =
        String(this, offset, len, Charsets.US_ASCII)

    private fun ByteArray.readUInt16Le(offset: Int): Int =
        (this[offset].toInt() and 0xFF) or ((this[offset + 1].toInt() and 0xFF) shl 8)

    private fun ByteArray.readUInt32Le(offset: Int): Long =
        (this[offset].toLong() and 0xFFL) or
            ((this[offset + 1].toLong() and 0xFFL) shl 8) or
            ((this[offset + 2].toLong() and 0xFFL) shl 16) or
            ((this[offset + 3].toLong() and 0xFFL) shl 24)
}
