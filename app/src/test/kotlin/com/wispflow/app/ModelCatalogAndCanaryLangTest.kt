package com.wispflow.app

import com.wispflow.app.ai.ModelDownloader
import com.wispflow.app.ai.SherpaSttEngine
import com.wispflow.app.data.DenoiserEngineKind
import com.wispflow.app.data.DeviceCapabilities
import com.wispflow.app.data.DeviceRamTier
import com.wispflow.app.data.ModelCatalog
import com.wispflow.app.data.ModelFilePart
import com.wispflow.app.data.ModelKind
import com.wispflow.app.data.SttEngineKind
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket

class ModelCatalogAndCanaryLangTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun deviceCapabilitiesClassifiesCompact6GbAndFlagship12Gb() {
        val sm7150 = DeviceCapabilities.classify(
            totalRamMb = 5633L,
            totalCores = 8,
            bigCores = 2,
            cpuFeatures = "fp asimd evtstrm aes pmull sha1 sha2 crc32 atomics fphp asimdhp cpuid asimdrdm lrcpc dcpop asimddp"
        )
        assertEquals(DeviceRamTier.COMPACT_6GB, sm7150.ramTier)
        assertEquals("canary-180m-flash-int8", sm7150.recommendedSttId)
        assertEquals("qwen3.5-0.8b-q4_k_m", sm7150.recommendedLlmId)
        assertEquals(1536, sm7150.recommendedContextSize)
        assertTrue(sm7150.hasDotProd)
        assertFalse(sm7150.hasI8mm)
        assertTrue(sm7150.recommendedThreads in 2..4)

        val sd8g3 = DeviceCapabilities.classify(
            totalRamMb = 12288L,
            totalCores = 8,
            bigCores = 6,
            cpuFeatures = "fp asimd asimdhp asimddp i8mm sve2"
        )
        assertEquals(DeviceRamTier.FLAGSHIP_12GB, sd8g3.ramTier)
        assertEquals("parakeet-tdt-0.6b-v3-int8", sd8g3.recommendedSttId)
        assertEquals("qwen3.5-2b-q4_k_m", sd8g3.recommendedLlmId)
        assertEquals(2048, sd8g3.recommendedContextSize)
        assertTrue(sd8g3.hasDotProd)
        assertTrue(sd8g3.hasI8mm)

        val mid8gb = DeviceCapabilities.classify(
            totalRamMb = 7800L,
            totalCores = 8,
            bigCores = 4,
            cpuFeatures = "fp asimd asimdhp asimddp"
        )
        assertEquals(DeviceRamTier.STANDARD_8GB, mid8gb.ramTier)
        assertEquals("parakeet-tdt-0.6b-v3-int8", mid8gb.recommendedSttId)
        assertEquals("qwen3.5-2b-q4_k_m", mid8gb.recommendedLlmId)
        assertEquals(2048, mid8gb.recommendedContextSize)
    }

    @Test
    fun resolveCanaryLanguageHandlesExplicitAutoAndUnsupportedCodes() {
        assertEquals("de", SherpaSttEngine.resolveCanaryLanguage("de", "en"))
        assertEquals("de", SherpaSttEngine.resolveCanaryLanguage("auto", "de"))
        assertEquals("en", SherpaSttEngine.resolveCanaryLanguage("auto", "ru"))
        assertEquals("en", SherpaSttEngine.resolveCanaryLanguage("pl", "de"))
        assertEquals("fr", SherpaSttEngine.resolveCanaryLanguage("FR", "en"))
        assertEquals("es", SherpaSttEngine.resolveCanaryLanguage("es-ES", "en"))
        assertEquals("de", SherpaSttEngine.resolveCanaryLanguage("auto", "de_DE"))
    }

    @Test
    fun modelCatalogHasUniqueIdsValidUrlsAndCuratedModels() {
        val all = ModelCatalog.allModels
        val ids = all.map { it.id }
        assertEquals("Catalog IDs must be unique", ids.size, ids.toSet().size)
        assertTrue(all.isNotEmpty())

        for (spec in all) {
            assertTrue("${spec.id} must have >= 1 file", spec.files.isNotEmpty())
            assertTrue("${spec.id} expectedBytes must be > 0", spec.expectedBytes > 0L)
            for (part in spec.files) {
                assertTrue("${spec.id}/${part.relativeName} must use https://", part.url.startsWith("https://"))
                assertTrue("${spec.id}/${part.relativeName} expectedBytes must be > 0", part.expectedBytes > 0L)
            }
        }

        val canary = ModelCatalog.findById("canary-180m-flash-int8")
        assertNotNull(canary)
        assertEquals(ModelKind.STT, canary!!.kind)
        assertEquals(SttEngineKind.SHERPA_NEMO_CANARY, canary.sttEngine)
        assertEquals(132_678_643L + 74_437_848L + 53_555L, canary.expectedBytes)

        val qwen08 = ModelCatalog.findById("qwen3.5-0.8b-q4_k_m")
        assertNotNull(qwen08)
        assertEquals(ModelKind.LLM, qwen08!!.kind)
        assertEquals(532_517_120L, qwen08.expectedBytes)
        assertTrue(qwen08.isQwen3Thinking)

        val qwen2b = ModelCatalog.findById("qwen3.5-2b-q4_k_m")
        assertNotNull(qwen2b)
        assertEquals(1_280_835_840L, qwen2b!!.expectedBytes)
        assertTrue(qwen2b.isQwen3Thinking)

        val dpdf2 = ModelCatalog.findById("dpdfnet-2")
        assertNotNull(dpdf2)
        assertEquals(ModelKind.DENOISER, dpdf2!!.kind)
        assertEquals(DenoiserEngineKind.DPDFNET, dpdf2.denoiserEngine)
        assertEquals(10_249_356L, dpdf2.expectedBytes)

        val dpdf4 = ModelCatalog.findById("dpdfnet-4")
        assertNotNull(dpdf4)
        assertEquals(ModelKind.DENOISER, dpdf4!!.kind)
        assertEquals(11_707_436L, dpdf4.expectedBytes)

        val voxlock = ModelCatalog.findById("voxlock-int8")
        assertNotNull(voxlock)
        assertEquals(ModelKind.DENOISER, voxlock!!.kind)
        assertEquals(DenoiserEngineKind.VOXLOCK, voxlock.denoiserEngine)
        assertEquals(72_508_647L, voxlock.expectedBytes)
        assertTrue(voxlock.isTarBz2Archive)
        assertEquals(listOf("enroll.onnx", "chunk_int8.onnx"), voxlock.requiredExtractedFiles)
    }

    @Test
    fun extractTarBz2SafelyFlattensSingleRootDirAndRejectsTraversal() {
        val validArchive = tempFolder.newFile("voxlock.tar.bz2")
        createTarBz2(
            validArchive,
            listOf(
                "sherpa-onnx-voxlock-int8/" to null,
                "sherpa-onnx-voxlock-int8/enroll.onnx" to "enroll-bytes".toByteArray(),
                "sherpa-onnx-voxlock-int8/chunk_int8.onnx" to "chunk-bytes".toByteArray()
            )
        )

        val destDir = tempFolder.newFolder("voxlock-out")
        ModelDownloader.extractTarBz2Safely(validArchive, destDir)

        val enroll = File(destDir, "enroll.onnx")
        val chunk = File(destDir, "chunk_int8.onnx")
        assertTrue("enroll.onnx should be flattened into destDir", enroll.exists())
        assertTrue("chunk_int8.onnx should be flattened into destDir", chunk.exists())
        assertEquals("enroll-bytes", enroll.readText())
        assertEquals("chunk-bytes", chunk.readText())
        assertFalse(File(destDir, "sherpa-onnx-voxlock-int8").exists())

        val evilArchive = tempFolder.newFile("evil.tar.bz2")
        createTarBz2(
            evilArchive,
            listOf("../evil.onnx" to "pwned".toByteArray())
        )
        val evilDestParent = tempFolder.newFolder("sandbox")
        val evilDest = File(evilDestParent, "target").apply { mkdirs() }
        try {
            ModelDownloader.extractTarBz2Safely(evilArchive, evilDest)
            fail("Expected SecurityException for path traversal entry")
        } catch (_: SecurityException) {
            // expected
        }
        assertFalse("Escaped file must never be written", File(evilDestParent, "evil.onnx").exists())

        val nestedEvilArchive = tempFolder.newFile("nested-evil.tar.bz2")
        createTarBz2(
            nestedEvilArchive,
            listOf("subdir/../../evil2.onnx" to "pwned".toByteArray())
        )
        try {
            ModelDownloader.extractTarBz2Safely(nestedEvilArchive, evilDest)
            fail("Expected SecurityException for nested path traversal entry")
        } catch (_: SecurityException) {
            // expected
        }
        assertFalse("Nested escaped file must never be written", File(evilDestParent, "evil2.onnx").exists())
    }

    @Test
    fun voxlockDownloadedCheckRequiresExtractedOnnxFilesOver100Kb() {
        val voxlock = ModelCatalog.findById("voxlock-int8")!!
        val dir = tempFolder.newFolder("voxlock-check")

        assertFalse(ModelCatalog.isDownloadedInDir(dir, voxlock))

        File(dir, "enroll.onnx").writeBytes(ByteArray(150_000))
        File(dir, "chunk_int8.onnx").writeBytes(ByteArray(50_000))
        assertFalse("chunk_int8.onnx <= 100 KB must be rejected", ModelCatalog.isDownloadedInDir(dir, voxlock))

        File(dir, "chunk_int8.onnx").writeBytes(ByteArray(150_000))
        assertTrue(ModelCatalog.isDownloadedInDir(dir, voxlock))
    }

    @Test
    fun extractTarBz2SafelyRejectsTruncatedArchiveAndLeavesDestClean() {
        val fullArchive = tempFolder.newFile("full-voxlock.tar.bz2")
        val payloadA = ByteArray(16_384) { (it % 251).toByte() }
        val payloadB = ByteArray(16_384) { ((it * 7) % 251).toByte() }
        createTarBz2(
            fullArchive,
            listOf(
                "sherpa-onnx-voxlock-int8/" to null,
                "sherpa-onnx-voxlock-int8/enroll.onnx" to payloadA,
                "sherpa-onnx-voxlock-int8/chunk_int8.onnx" to payloadB
            )
        )
        val fullBytes = fullArchive.readBytes()
        assertTrue(fullBytes.size > 100)

        val truncatedArchive = tempFolder.newFile("truncated-voxlock.tar.bz2")
        truncatedArchive.writeBytes(fullBytes.copyOf(fullBytes.size / 2))

        val destDir = tempFolder.newFolder("truncated-out")
        try {
            ModelDownloader.extractTarBz2Safely(truncatedArchive, destDir)
            fail("Expected IOException for truncated tar.bz2 archive")
        } catch (_: IOException) {
            // expected
        }

        val leftovers = destDir.listFiles()?.toList().orEmpty()
        assertTrue(
            "No .staging_* or half-extracted files may remain, found: ${leftovers.map { it.name }}",
            leftovers.isEmpty()
        )
    }

    @Test
    fun downloadPartWithResumeToFileCleansPartOnHttp416AndTruncatedStreams() {
        val (server, thread) = startHttpMockServer { requestLine, out ->
            val path = requestLine.split(" ").getOrElse(1) { "/" }
            when (path) {
                "/http416" -> {
                    out.write(
                        "HTTP/1.1 416 Range Not Satisfiable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII)
                    )
                }

                "/truncated-chunked" -> {
                    out.write(
                        "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII)
                    )
                    out.write("80\r\n".toByteArray(Charsets.US_ASCII))
                    out.write(ByteArray(128) { 0x2A })
                    out.write("\r\n0\r\n\r\n".toByteArray(Charsets.US_ASCII))
                }

                "/truncated-length" -> {
                    out.write(
                        "HTTP/1.1 200 OK\r\nContent-Length: 10000\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII)
                    )
                    out.write(ByteArray(128) { 0x2B })
                }

                "/partial-206-truncated" -> {
                    out.write(
                        "HTTP/1.1 206 Partial Content\r\nContent-Length: 9500\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII)
                    )
                    out.write(ByteArray(200) { 0x2C })
                }

                "/ok200" -> {
                    val body = ByteArray(10_000) { (it % 127).toByte() }
                    out.write(
                        "HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII)
                    )
                    out.write(body)
                }

                else -> {
                    out.write(
                        "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                            .toByteArray(Charsets.US_ASCII)
                    )
                }
            }
        }

        try {
            val baseUrl = "http://127.0.0.1:${server.localPort}"
            val workDir = tempFolder.newFolder("dl-test")

            // 1. HTTP 416 deletes stale .part and never creates targetFile
            val part416 = ModelFilePart("model416.bin", "$baseUrl/http416", 10_000L)
            val partFile416 = File(workDir, "model416.bin.part").apply { writeBytes(ByteArray(512)) }
            val target416 = File(workDir, "model416.bin")
            try {
                ModelDownloader.downloadPartWithResumeToFile(part416, partFile416, target416)
                fail("Expected IOException on HTTP 416")
            } catch (_: IOException) {
                // expected
            }
            assertFalse("HTTP 416 must delete .part", partFile416.exists())
            assertFalse("HTTP 416 must not create targetFile", target416.exists())

            // 2. Truncated chunked HTTP 200 stream deletes .part and never promotes targetFile
            val partChunked = ModelFilePart("chunked.bin", "$baseUrl/truncated-chunked", 10_000L)
            val partFileChunked = File(workDir, "chunked.bin.part")
            val targetChunked = File(workDir, "chunked.bin")
            try {
                ModelDownloader.downloadPartWithResumeToFile(partChunked, partFileChunked, targetChunked)
                fail("Expected IOException on truncated chunked HTTP 200")
            } catch (_: IOException) {
                // expected
            }
            assertFalse("Truncated chunked stream must delete .part", partFileChunked.exists())
            assertFalse("Truncated chunked stream must not promote targetFile", targetChunked.exists())

            // 3. Truncated Content-Length HTTP 200 stream deletes .part and never promotes targetFile
            val partLen = ModelFilePart("len.bin", "$baseUrl/truncated-length", 10_000L)
            val partFileLen = File(workDir, "len.bin.part")
            val targetLen = File(workDir, "len.bin")
            try {
                ModelDownloader.downloadPartWithResumeToFile(partLen, partFileLen, targetLen)
                fail("Expected IOException on truncated Content-Length HTTP 200")
            } catch (_: IOException) {
                // expected
            }
            assertFalse("Truncated Content-Length stream must delete .part", partFileLen.exists())
            assertFalse("Truncated Content-Length stream must not promote targetFile", targetLen.exists())

            // 4. Truncated HTTP 206 resume stream deletes .part and never promotes targetFile
            val part206 = ModelFilePart("resume.bin", "$baseUrl/partial-206-truncated", 10_000L)
            val partFile206 = File(workDir, "resume.bin.part").apply { writeBytes(ByteArray(500)) }
            val target206 = File(workDir, "resume.bin")
            try {
                ModelDownloader.downloadPartWithResumeToFile(part206, partFile206, target206)
                fail("Expected IOException on truncated HTTP 206 resume")
            } catch (_: IOException) {
                // expected
            }
            assertFalse("Truncated 206 stream must delete .part", partFile206.exists())
            assertFalse("Truncated 206 stream must not promote targetFile", target206.exists())

            // 5. Complete HTTP 200 stream promotes cleanly and removes .part
            val partOk = ModelFilePart("ok.bin", "$baseUrl/ok200", 10_000L)
            val partFileOk = File(workDir, "ok.bin.part")
            val targetOk = File(workDir, "ok.bin")
            ModelDownloader.downloadPartWithResumeToFile(partOk, partFileOk, targetOk)
            assertTrue("Complete download must promote targetFile", targetOk.exists())
            assertEquals(10_000L, targetOk.length())
            assertFalse("Promoted download must remove .part", partFileOk.exists())

            // 6. finalizeDownloadedPart rejects Content-Length shortfall even when >= 95% minSize
            val partMismatch = ModelFilePart("mismatch.bin", "$baseUrl/ok200", 10_000L)
            val partFileMismatch = File(workDir, "mismatch.bin.part").apply { writeBytes(ByteArray(9_600)) }
            val targetMismatch = File(workDir, "mismatch.bin")
            try {
                ModelDownloader.finalizeDownloadedPart(
                    part = partMismatch,
                    partFile = partFileMismatch,
                    targetFile = targetMismatch,
                    downloadedBytes = 9_600L,
                    expectedStreamEndBytes = 10_000L
                )
                fail("Expected IOException when stream ends before expected Content-Length")
            } catch (_: IOException) {
                // expected
            }
            assertFalse("Content-Length mismatch must delete .part", partFileMismatch.exists())
            assertFalse("Content-Length mismatch must not promote targetFile", targetMismatch.exists())
        } finally {
            server.close()
            thread.join(1_000L)
        }
    }

    private fun startHttpMockServer(
        handler: (requestLine: String, out: OutputStream) -> Unit
    ): Pair<ServerSocket, Thread> {
        val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val thread = Thread {
            while (!server.isClosed) {
                val client = try {
                    server.accept()
                } catch (_: IOException) {
                    break
                }
                try {
                    client.use { sock ->
                        val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                        val requestLine = reader.readLine().orEmpty()
                        while (true) {
                            val line = reader.readLine()
                            if (line.isNullOrEmpty()) break
                        }
                        val out = sock.getOutputStream()
                        handler(requestLine, out)
                        out.flush()
                    }
                } catch (_: IOException) {
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        return server to thread
    }

    private fun createTarBz2(outFile: File, entries: List<Pair<String, ByteArray?>>) {
        FileOutputStream(outFile).use { fos ->
            BufferedOutputStream(fos).use { bos ->
                BZip2CompressorOutputStream(bos).use { bzOut ->
                    TarArchiveOutputStream(bzOut).use { tarOut ->
                        tarOut.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX)
                        for ((name, payload) in entries) {
                            val entry = TarArchiveEntry(name)
                            if (payload != null) {
                                entry.size = payload.size.toLong()
                                tarOut.putArchiveEntry(entry)
                                tarOut.write(payload)
                                tarOut.closeArchiveEntry()
                            } else {
                                tarOut.putArchiveEntry(entry)
                                tarOut.closeArchiveEntry()
                            }
                        }
                        tarOut.finish()
                    }
                }
            }
        }
    }
}
