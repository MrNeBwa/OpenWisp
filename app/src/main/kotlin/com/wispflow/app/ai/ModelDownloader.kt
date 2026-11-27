package com.wispflow.app.ai

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.wispflow.app.data.LocalModelSpec
import com.wispflow.app.data.ModelCatalog
import com.wispflow.app.data.ModelFilePart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

data class DownloadTaskState(
    val modelId: String,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val isDownloading: Boolean = false,
    val error: String? = null
) {
    val progress: Float
        get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

class ModelDownloader(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _downloads = MutableStateFlow<Map<String, DownloadTaskState>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadTaskState>> = _downloads.asStateFlow()

    fun startDownload(spec: LocalModelSpec, onCompleted: (() -> Unit)? = null) {
        if (activeJobs[spec.id]?.isActive == true) return

        val job = scope.launch {
            val totalSpecBytes = spec.expectedBytes
            _downloads.update {
                it + (spec.id to DownloadTaskState(
                    modelId = spec.id,
                    downloadedBytes = existingBytesForSpec(spec),
                    totalBytes = totalSpecBytes,
                    isDownloading = true,
                    error = null
                ))
            }

            try {
                var completedBefore = 0L
                for (part in spec.files) {
                    val targetFile = ModelCatalog.fileFor(context, spec, part)
                    val minSize = if (part.expectedBytes < 4096L) 16L else (part.expectedBytes * 0.95).toLong()
                    if (targetFile.exists() && targetFile.length() >= minSize) {
                        completedBefore += targetFile.length()
                        continue
                    }
                    val partFile = File(targetFile.parentFile, "${part.relativeName}.part")
                    downloadPartWithResume(
                        specId = spec.id,
                        part = part,
                        partFile = partFile,
                        targetFile = targetFile,
                        baseCompletedBytes = completedBefore,
                        totalSpecBytes = totalSpecBytes
                    )
                    completedBefore += targetFile.length()
                }
                _downloads.update { it - spec.id }
                onCompleted?.invoke()
            } catch (_: CancellationException) {
                _downloads.update { it - spec.id }
            } catch (e: Exception) {
                _downloads.update {
                    it + (spec.id to DownloadTaskState(
                        modelId = spec.id,
                        downloadedBytes = existingBytesForSpec(spec),
                        totalBytes = totalSpecBytes,
                        isDownloading = false,
                        error = e.message ?: "Ошибка загрузки"
                    ))
                }
            } finally {
                activeJobs.remove(spec.id)
            }
        }
        activeJobs[spec.id] = job
    }

    fun cancelDownload(modelId: String) {
        activeJobs.remove(modelId)?.cancel()
        _downloads.update { it - modelId }
    }

    fun deleteModel(spec: LocalModelSpec) {
        cancelDownload(spec.id)
        for (part in spec.files) {
            val target = ModelCatalog.fileFor(context, spec, part)
            val partFile = File(target.parentFile, "${part.relativeName}.part")
            if (target.exists()) target.delete()
            if (partFile.exists()) partFile.delete()
        }
        if (spec.subDir != null) {
            val dir = File(ModelCatalog.modelsDir(context), spec.subDir)
            if (dir.exists() && dir.listFiles().isNullOrEmpty()) {
                dir.delete()
            }
        }
    }

    suspend fun importModelFromUri(uri: Uri, prefix: String): File = withContext(Dispatchers.IO) {
        val displayName = resolveDisplayName(uri) ?: "${prefix}_${System.currentTimeMillis()}.bin"
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val outFile = File(ModelCatalog.modelsDir(context), "imported_$safeName")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(outFile).use { output ->
                val buf = ByteArray(128 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                }
                output.flush()
            }
        } ?: throw IllegalStateException("Не удалось открыть выбранный файл")
        outFile
    }

    private fun existingBytesForSpec(spec: LocalModelSpec): Long {
        var total = 0L
        for (part in spec.files) {
            val target = ModelCatalog.fileFor(context, spec, part)
            val partFile = File(target.parentFile, "${part.relativeName}.part")
            total += when {
                target.exists() -> target.length()
                partFile.exists() -> partFile.length()
                else -> 0L
            }
        }
        return total
    }

    private fun resolveDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun downloadPartWithResume(
        specId: String,
        part: ModelFilePart,
        partFile: File,
        targetFile: File,
        baseCompletedBytes: Long,
        totalSpecBytes: Long
    ) = withContext(Dispatchers.IO) {
        targetFile.parentFile?.let { if (!it.exists()) it.mkdirs() }

        var existingBytes = if (partFile.exists()) partFile.length() else 0L
        if (existingBytes > part.expectedBytes) {
            partFile.delete()
            existingBytes = 0L
        }

        val conn = openFollowingRedirects(part.url, existingBytes)
        try {
            val code = conn.responseCode
            val isResumed = (code == HttpURLConnection.HTTP_PARTIAL && existingBytes > 0L)
            if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                throw IllegalStateException("HTTP $code при загрузке ${part.relativeName}")
            }

            if (!isResumed) {
                existingBytes = 0L
                if (partFile.exists()) partFile.delete()
            }

            var downloaded = existingBytes
            var lastTickTime = System.currentTimeMillis()
            var lastTickBytes = downloaded

            conn.inputStream.use { input ->
                RandomAccessFile(partFile, "rw").use { raf ->
                    raf.seek(existingBytes)
                    val buffer = ByteArray(64 * 1024)
                    while (isActive) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        raf.write(buffer, 0, read)
                        downloaded += read

                        val now = System.currentTimeMillis()
                        if (now - lastTickTime >= 300L) {
                            val dtSec = ((now - lastTickTime) / 1000.0).coerceAtLeast(0.1)
                            val speed = ((downloaded - lastTickBytes) / dtSec).toLong()
                            lastTickTime = now
                            lastTickBytes = downloaded

                            _downloads.update {
                                it + (specId to DownloadTaskState(
                                    modelId = specId,
                                    downloadedBytes = baseCompletedBytes + downloaded,
                                    totalBytes = totalSpecBytes,
                                    speedBytesPerSec = speed,
                                    isDownloading = true,
                                    error = null
                                ))
                            }
                        }
                    }
                    raf.fd.sync()
                }
            }

            if (!isActive) throw CancellationException()

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun openFollowingRedirects(initialUrl: String, rangeStart: Long): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(8) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "WispFlow-Android/2.1")
                if (rangeStart > 0L) {
                    setRequestProperty("Range", "bytes=$rangeStart-")
                }
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) {
                    throw IllegalStateException("Пустой редирект ($code)")
                }
                currentUrl = URL(URL(currentUrl), loc).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Слишком много редиректов при скачивании")
    }
}
