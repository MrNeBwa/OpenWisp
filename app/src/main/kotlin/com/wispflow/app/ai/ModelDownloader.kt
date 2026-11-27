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
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.ProtocolException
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
    companion object {
        private const val BUFFER_BYTES = 64 * 1024

        fun extractTarBz2Safely(archive: File, destDir: File) {
            if (!archive.exists()) {
                throw IllegalArgumentException("Archive does not exist: ${archive.absolutePath}")
            }
            if (!destDir.exists() && !destDir.mkdirs()) {
                throw IOException("Failed to create destination directory: ${destDir.absolutePath}")
            }

            val stagingDir = File(destDir, ".staging_${System.nanoTime()}")
            if (!stagingDir.mkdirs()) {
                throw IOException("Failed to create staging directory: ${stagingDir.absolutePath}")
            }

            try {
                val stagingCanonical = stagingDir.canonicalPath
                var extractedFileCount = 0
                val buffer = ByteArray(BUFFER_BYTES)

                FileInputStream(archive).use { fis ->
                    BufferedInputStream(fis).use { bis ->
                        BZip2CompressorInputStream(bis).use { bzIn ->
                            TarArchiveInputStream(bzIn).use { tarIn ->
                                while (true) {
                                    val entry = tarIn.nextEntry ?: break
                                    if (!tarIn.canReadEntryData(entry)) continue

                                    if (entry.isSymbolicLink || entry.isLink) {
                                        throw SecurityException("Unsafe link entry in archive: ${entry.name}")
                                    }
                                    if (!entry.isDirectory && !entry.isFile) {
                                        throw SecurityException("Unsupported non-file entry in archive: ${entry.name}")
                                    }

                                    val normalized = entry.name.replace('\\', '/')
                                    if (normalized.startsWith("/") || Regex("^[A-Za-z]:").containsMatchIn(normalized)) {
                                        throw SecurityException("Absolute path entry rejected: ${entry.name}")
                                    }

                                    var segments = normalized.split('/').filter { it.isNotEmpty() }
                                    while (segments.firstOrNull() == ".") {
                                        segments = segments.drop(1)
                                    }
                                    if (segments.any { it == ".." }) {
                                        throw SecurityException("Path traversal entry rejected: ${entry.name}")
                                    }
                                    if (segments.isEmpty()) continue

                                    val relPath = segments.joinToString(File.separator)
                                    val outFile = File(stagingDir, relPath)
                                    val outCanonical = outFile.canonicalPath
                                    if (outCanonical != stagingCanonical &&
                                        !outCanonical.startsWith(stagingCanonical + File.separator)
                                    ) {
                                        throw SecurityException("Path traversal outside destination rejected: ${entry.name}")
                                    }

                                    if (entry.isDirectory) {
                                        if (!outFile.exists() && !outFile.mkdirs()) {
                                            throw IOException("Failed to create directory: ${outFile.absolutePath}")
                                        }
                                    } else {
                                        outFile.parentFile?.let { parent ->
                                            if (!parent.exists() && !parent.mkdirs()) {
                                                throw IOException("Failed to create parent directory: ${parent.absolutePath}")
                                            }
                                        }
                                        FileOutputStream(outFile).use { fos ->
                                            var entryBytesRead = 0L
                                            while (true) {
                                                val read = tarIn.read(buffer)
                                                if (read == -1) break
                                                fos.write(buffer, 0, read)
                                                entryBytesRead += read
                                            }
                                            if (entry.size > 0L && entryBytesRead < entry.size) {
                                                throw EOFException("Truncated archive entry: ${entry.name}")
                                            }
                                            fos.flush()
                                        }
                                        extractedFileCount++
                                    }
                                }
                            }
                        }
                    }
                }

                if (extractedFileCount == 0) {
                    throw IOException("Archive contained no extractable files: ${archive.name}")
                }

                val topChildren = stagingDir.listFiles()?.toList().orEmpty()
                val sourceRoot = if (topChildren.size == 1 && topChildren[0].isDirectory) {
                    topChildren[0]
                } else {
                    stagingDir
                }

                for (child in sourceRoot.listFiles().orEmpty()) {
                    val target = File(destDir, child.name)
                    if (target.exists()) {
                        target.deleteRecursively()
                    }
                    if (!child.renameTo(target)) {
                        child.copyRecursively(target, overwrite = true)
                        child.deleteRecursively()
                    }
                }
            } finally {
                stagingDir.deleteRecursively()
            }
        }

        internal fun finalizeDownloadedPart(
            part: ModelFilePart,
            partFile: File,
            targetFile: File,
            downloadedBytes: Long,
            expectedStreamEndBytes: Long? = null
        ) {
            val minSize = ModelCatalog.minExpectedBytes(part.expectedBytes)
            if (!partFile.exists() || downloadedBytes < minSize || partFile.length() < minSize) {
                partFile.delete()
                throw IOException(
                    "Incomplete download for ${part.relativeName}: received $downloadedBytes bytes (minimum $minSize)"
                )
            }
            if (expectedStreamEndBytes != null && expectedStreamEndBytes > 0L && downloadedBytes < expectedStreamEndBytes) {
                partFile.delete()
                throw IOException(
                    "Truncated download stream for ${part.relativeName}: received $downloadedBytes of $expectedStreamEndBytes bytes"
                )
            }

            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!partFile.renameTo(targetFile)) {
                try {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                } catch (e: Exception) {
                    targetFile.delete()
                    partFile.delete()
                    throw e
                }
            }
        }

        internal fun downloadPartWithResumeToFile(
            part: ModelFilePart,
            partFile: File,
            targetFile: File,
            isCanceled: () -> Boolean = { false },
            onProgress: (downloadedBytes: Long, speedBytesPerSec: Long) -> Unit = { _, _ -> }
        ) {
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
                    if (code in 400..499) {
                        partFile.delete()
                    }
                    throw IOException("HTTP $code downloading ${part.relativeName}")
                }

                if (!isResumed) {
                    existingBytes = 0L
                    if (partFile.exists()) partFile.delete()
                }

                val contentLength = conn.contentLengthLong
                val expectedStreamEndBytes = if (contentLength > 0L) {
                    if (isResumed) existingBytes + contentLength else contentLength
                } else {
                    null
                }

                var downloaded = existingBytes
                var lastTickTime = System.currentTimeMillis()
                var lastTickBytes = downloaded

                try {
                    conn.inputStream.use { input ->
                        RandomAccessFile(partFile, "rw").use { raf ->
                            raf.seek(existingBytes)
                            val buffer = ByteArray(BUFFER_BYTES)
                            while (!isCanceled()) {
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
                                    onProgress(downloaded, speed)
                                }
                            }
                            raf.fd.sync()
                        }
                    }
                } catch (e: IOException) {
                    val isPrematureStreamEnd = e is EOFException ||
                        e is ProtocolException ||
                        e.message?.contains("Premature EOF", ignoreCase = true) == true
                    if (isPrematureStreamEnd || downloaded == 0L) {
                        partFile.delete()
                    }
                    throw e
                }

                if (isCanceled()) throw CancellationException()

                finalizeDownloadedPart(
                    part = part,
                    partFile = partFile,
                    targetFile = targetFile,
                    downloadedBytes = downloaded,
                    expectedStreamEndBytes = expectedStreamEndBytes
                )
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
                    setRequestProperty("User-Agent", "OpenWisp-Android/3.0")
                    if (rangeStart > 0L) {
                        setRequestProperty("Range", "bytes=$rangeStart-")
                    }
                }
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (loc.isNullOrBlank()) {
                        throw IllegalStateException("Empty redirect ($code)")
                    }
                    currentUrl = URL(URL(currentUrl), loc).toString()
                } else {
                    return conn
                }
            }
            throw IllegalStateException("Too many redirects while downloading")
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _downloads = MutableStateFlow<Map<String, DownloadTaskState>>(emptyMap())
    val downloads: StateFlow<Map<String, DownloadTaskState>> = _downloads.asStateFlow()

    fun startDownload(spec: LocalModelSpec, onCompleted: (() -> Unit)? = null) {
        if (activeJobs[spec.id]?.isActive == true) return

        val job = scope.launch {
            val totalSpecBytes = spec.expectedBytes
            if (ModelCatalog.isDownloaded(context, spec)) {
                _downloads.update { it - spec.id }
                onCompleted?.invoke()
                return@launch
            }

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
                val destDir = ModelCatalog.dirFor(context, spec)
                for (part in spec.files) {
                    val targetFile = ModelCatalog.fileFor(context, spec, part)
                    val partFile = File(targetFile.parentFile, "${part.relativeName}.part")
                    val minSize = ModelCatalog.minExpectedBytes(part.expectedBytes)
                    if (!(targetFile.exists() && targetFile.length() >= minSize)) {
                        downloadPartWithResume(
                            specId = spec.id,
                            part = part,
                            partFile = partFile,
                            targetFile = targetFile,
                            baseCompletedBytes = completedBefore,
                            totalSpecBytes = totalSpecBytes
                        )
                    }
                    completedBefore += targetFile.length()

                    if (spec.isTarBz2Archive && part.relativeName.endsWith(".tar.bz2", ignoreCase = true)) {
                        try {
                            extractTarBz2Safely(targetFile, destDir)
                        } catch (e: Exception) {
                            partFile.delete()
                            throw e
                        } finally {
                            targetFile.delete()
                        }
                    }
                }
                if (!ModelCatalog.isDownloaded(context, spec)) {
                    throw IOException("Downloaded files for ${spec.id} failed verification")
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
                        error = e.message ?: "Download failed"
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
        val dir = ModelCatalog.dirFor(context, spec)
        for (part in spec.files) {
            val target = ModelCatalog.fileFor(context, spec, part)
            val partFile = File(target.parentFile, "${part.relativeName}.part")
            if (target.exists()) target.delete()
            if (partFile.exists()) partFile.delete()
        }
        for (extracted in spec.requiredExtractedFiles) {
            val f = File(dir, extracted)
            if (f.exists()) f.deleteRecursively()
        }
        if (spec.subDir != null && dir.exists() && dir.listFiles().isNullOrEmpty()) {
            dir.delete()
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
        } ?: throw IllegalStateException("Unable to open selected file")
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
        downloadPartWithResumeToFile(
            part = part,
            partFile = partFile,
            targetFile = targetFile,
            isCanceled = { !isActive },
            onProgress = { downloaded, speed ->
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
        )
    }
}
