package com.wispflow.app

import com.wispflow.app.ai.ModelDownloader
import com.wispflow.app.ai.SherpaSttEngine
import com.wispflow.app.data.DenoiserEngineKind
import com.wispflow.app.data.DeviceCapabilities
import com.wispflow.app.data.DeviceRamTier
import com.wispflow.app.data.ModelCatalog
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
import java.io.File
import java.io.FileOutputStream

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
