package com.wispflow.app.data

import android.app.ActivityManager
import android.content.Context
import java.io.File
import java.util.Locale

enum class DeviceRamTier {
    COMPACT_6GB,
    STANDARD_8GB,
    FLAGSHIP_12GB
}

data class DeviceProfile(
    val totalRamMb: Long,
    val availRamMb: Long,
    val totalCores: Int,
    val bigCores: Int,
    val hasDotProd: Boolean,
    val hasI8mm: Boolean,
    val ramTier: DeviceRamTier,
    val recommendedSttId: String,
    val recommendedLlmId: String,
    val recommendedContextSize: Int,
    val recommendedThreads: Int
)

object DeviceCapabilities {
    private const val COMPACT_MAX_RAM_MB = 6_800L
    private const val FLAGSHIP_MIN_RAM_MB = 10_000L

    fun inspect(context: Context): DeviceProfile {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(1024L)
        val availRamMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(0L)
        val totalCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(2)
        val bigCores = detectBigCoreCount(totalCores)
        val cpuFeatures = readCpuFeatures()

        return buildProfile(
            totalRamMb = totalRamMb,
            availRamMb = availRamMb,
            totalCores = totalCores,
            bigCores = bigCores,
            cpuFeatures = cpuFeatures
        )
    }

    fun classify(
        totalRamMb: Long,
        totalCores: Int,
        bigCores: Int,
        cpuFeatures: String
    ): DeviceProfile {
        return buildProfile(
            totalRamMb = totalRamMb,
            availRamMb = 0L,
            totalCores = totalCores,
            bigCores = bigCores,
            cpuFeatures = cpuFeatures
        )
    }

    private fun buildProfile(
        totalRamMb: Long,
        availRamMb: Long,
        totalCores: Int,
        bigCores: Int,
        cpuFeatures: String
    ): DeviceProfile {
        val safeCores = totalCores.coerceAtLeast(2)
        val safeBigCores = bigCores.coerceIn(1, safeCores)
        val featureTokens = cpuFeatures
            .lowercase(Locale.ROOT)
            .split(Regex("[\\s,:]+"))
            .filter { it.isNotEmpty() }
            .toSet()

        val hasDotProd = featureTokens.contains("asimddp") || featureTokens.contains("dotprod")
        val hasI8mm = featureTokens.contains("i8mm")

        val ramTier = when {
            totalRamMb >= FLAGSHIP_MIN_RAM_MB -> DeviceRamTier.FLAGSHIP_12GB
            totalRamMb >= COMPACT_MAX_RAM_MB -> DeviceRamTier.STANDARD_8GB
            else -> DeviceRamTier.COMPACT_6GB
        }

        val recommendedSttId = when (ramTier) {
            DeviceRamTier.COMPACT_6GB -> "canary-180m-flash-int8"
            DeviceRamTier.STANDARD_8GB,
            DeviceRamTier.FLAGSHIP_12GB -> "parakeet-tdt-0.6b-v3-int8"
        }

        val recommendedLlmId = when (ramTier) {
            DeviceRamTier.COMPACT_6GB -> "qwen3.5-0.8b-q4_k_m"
            DeviceRamTier.STANDARD_8GB,
            DeviceRamTier.FLAGSHIP_12GB -> "qwen3.5-2b-q4_k_m"
        }

        val recommendedContextSize = when (ramTier) {
            DeviceRamTier.COMPACT_6GB -> 1536
            DeviceRamTier.STANDARD_8GB,
            DeviceRamTier.FLAGSHIP_12GB -> 2048
        }

        val recommendedThreads = when {
            safeBigCores <= 2 -> safeCores.coerceIn(2, 4)
            ramTier == DeviceRamTier.FLAGSHIP_12GB && safeBigCores >= 5 -> (safeBigCores - 1).coerceIn(4, 5)
            else -> safeCores.coerceIn(2, 4)
        }

        return DeviceProfile(
            totalRamMb = totalRamMb,
            availRamMb = availRamMb,
            totalCores = safeCores,
            bigCores = safeBigCores,
            hasDotProd = hasDotProd,
            hasI8mm = hasI8mm,
            ramTier = ramTier,
            recommendedSttId = recommendedSttId,
            recommendedLlmId = recommendedLlmId,
            recommendedContextSize = recommendedContextSize,
            recommendedThreads = recommendedThreads
        )
    }

    private fun detectBigCoreCount(totalCores: Int): Int {
        var minFreq = Long.MAX_VALUE
        var maxFreq = 0L
        val freqs = LongArray(totalCores)
        for (i in 0 until totalCores) {
            val freqFile = File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")
            val freq = try {
                if (freqFile.canRead()) freqFile.readText().trim().toLongOrNull() ?: 0L else 0L
            } catch (_: Exception) {
                0L
            }
            freqs[i] = freq
            if (freq > 0L) {
                if (freq < minFreq) minFreq = freq
                if (freq > maxFreq) maxFreq = freq
            }
        }
        if (maxFreq <= minFreq || minFreq == Long.MAX_VALUE) {
            return (totalCores / 2).coerceAtLeast(1)
        }
        val perfCount = freqs.count { it > minFreq }
        return if (perfCount > 0) perfCount else (totalCores / 2).coerceAtLeast(1)
    }

    private fun readCpuFeatures(): String {
        return try {
            val cpuInfo = File("/proc/cpuinfo")
            if (!cpuInfo.canRead()) return ""
            cpuInfo.useLines { lines ->
                lines.firstOrNull { line ->
                    line.startsWith("Features", ignoreCase = true)
                }?.substringAfter(':', "")?.trim().orEmpty()
            }
        } catch (_: Exception) {
            ""
        }
    }
}
