package vad.dashing.tbox.assistant

import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AssistantNativeLoaderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun isSafeFlatEntryName_rejectsTraversalAndUnexpectedFiles() {
        assertTrue(AssistantNativeLoader.isSafeFlatEntryName("manifest.json"))
        assertTrue(AssistantNativeLoader.isSafeFlatEntryName("libllama.so"))
        assertTrue(AssistantNativeLoader.isSafeFlatEntryName("libggml-cpu-android_armv8.2_1.so"))

        assertFalse(AssistantNativeLoader.isSafeFlatEntryName(""))
        assertFalse(AssistantNativeLoader.isSafeFlatEntryName("../libllama.so"))
        assertFalse(AssistantNativeLoader.isSafeFlatEntryName("arm64-v8a/libllama.so"))
        assertFalse(AssistantNativeLoader.isSafeFlatEntryName("arm64-v8a\\libllama.so"))
        assertFalse(AssistantNativeLoader.isSafeFlatEntryName(".hidden.so"))
        assertFalse(AssistantNativeLoader.isSafeFlatEntryName("evil.txt"))
    }

    @Test
    fun installFromZipToDir_validBundleInstallsAndVerifies() {
        val bundleId = "llama-6.0.0_sherpa-2.0.1_arm64-v8a"
        val files = AssistantNativeLoader.REQUIRED_FILES.associateWith { name ->
            "stub-binary-content-for-$name".toByteArray(Charsets.UTF_8)
        }
        val zip = createBundleZip(bundleId, files)
        val targetDir = File(tempFolder.root, "assistant_libs/arm64-v8a")

        AssistantNativeLoader.installFromZipToDir(zip, targetDir, bundleId)

        assertTrue(AssistantNativeLoader.areLibrariesReadyInDir(targetDir, bundleId))
        assertFalse(AssistantNativeLoader.areLibrariesReadyInDir(targetDir, "other-bundle-id"))
        val expectedBytes = files.values.sumOf { it.size.toLong() }
        assertEquals(expectedBytes, AssistantNativeLoader.installedBundleSizeBytesInDir(targetDir, bundleId))
        assertEquals(0L, AssistantNativeLoader.installedBundleSizeBytesInDir(targetDir, "other-bundle-id"))
    }

    @Test(expected = Exception::class)
    fun installFromZipToDir_rejectsBundleIdMismatch() {
        val files = AssistantNativeLoader.REQUIRED_FILES.associateWith { name ->
            "content-$name".toByteArray(Charsets.UTF_8)
        }
        val zip = createBundleZip("old-version", files)
        val targetDir = File(tempFolder.root, "libs/arm64-v8a")

        AssistantNativeLoader.installFromZipToDir(zip, targetDir, "expected-version")
    }

    @Test(expected = Exception::class)
    fun installFromZipToDir_rejectsSha256Mismatch() {
        val bundleId = "llama-test"
        val files = AssistantNativeLoader.REQUIRED_FILES.associateWith { name ->
            "content-$name".toByteArray(Charsets.UTF_8)
        }
        val manifest = buildManifestJson(bundleId, files).replace(
            sha256Hex(files.getValue("libllama.so")),
            "0".repeat(64),
        )
        val zip = tempFolder.newFile("bad-sha.zip")
        ZipOutputStream(FileOutputStream(zip)).use { zos ->
            files.forEach { (name, data) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
            zos.putNextEntry(ZipEntry(AssistantNativeLoader.MANIFEST_FILE_NAME))
            zos.write(manifest.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        AssistantNativeLoader.installFromZipToDir(zip, File(tempFolder.root, "out/arm64-v8a"), bundleId)
    }

    @Test(expected = Exception::class)
    fun installFromZipToDir_rejectsZipSlipEntry() {
        val bundleId = "llama-test"
        val files = AssistantNativeLoader.REQUIRED_FILES.associateWith { name ->
            "content-$name".toByteArray(Charsets.UTF_8)
        }
        val zip = tempFolder.newFile("zip-slip.zip")
        ZipOutputStream(FileOutputStream(zip)).use { zos ->
            files.forEach { (name, data) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
            zos.putNextEntry(ZipEntry("../escape.so"))
            zos.write("bad".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry(AssistantNativeLoader.MANIFEST_FILE_NAME))
            zos.write(buildManifestJson(bundleId, files).toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        AssistantNativeLoader.installFromZipToDir(zip, File(tempFolder.root, "out/arm64-v8a"), bundleId)
    }

    @Test
    fun parseCommonCpuFeatures_intersectsAcrossCores() {
        val cpuInfo = """
            processor	: 0
            Features	: fp asimd evtstrm fphp asimdhp asimddp i8mm

            processor	: 7
            Features	: fp asimd evtstrm FPHP ASIMDHP asimddp
        """.trimIndent()

        val common = AssistantNativeLoader.parseCommonCpuFeatures(cpuInfo)

        assertEquals(setOf("fp", "asimd", "evtstrm", "fphp", "asimdhp", "asimddp"), common)
    }

    @Test
    fun parseCommonCpuFeatures_handlesMissingOrEmptyFeatures() {
        assertTrue(AssistantNativeLoader.parseCommonCpuFeatures("").isEmpty())
        assertTrue(AssistantNativeLoader.parseCommonCpuFeatures("processor : 0\nFeatures : \n").isEmpty())
    }

    @Test
    fun selectCpuBackendFile_picksHighestSupportedPresentModule() {
        val dir = tempFolder.newFolder("cpu_backends")
        val allNames = listOf(
            "libggml-cpu-android_armv8.0_1.so",
            "libggml-cpu-android_armv8.2_1.so",
            "libggml-cpu-android_armv8.2_2.so",
            "libggml-cpu-android_armv8.6_1.so",
            "libggml-cpu-android_armv9.0_1.so",
            "libggml-cpu-android_armv9.2_1.so",
            "libggml-cpu-android_armv9.2_2.so",
        )
        allNames.forEach { File(dir, it).writeText("stub") }

        assertEquals(
            "libggml-cpu-android_armv8.0_1.so",
            AssistantNativeLoader.selectCpuBackendFile(dir, emptySet())?.name,
        )
        assertEquals(
            "libggml-cpu-android_armv8.2_1.so",
            AssistantNativeLoader.selectCpuBackendFile(dir, setOf("asimddp"))?.name,
        )
        assertEquals(
            "libggml-cpu-android_armv8.2_2.so",
            AssistantNativeLoader.selectCpuBackendFile(dir, setOf("fphp", "asimdhp", "asimddp"))?.name,
        )
        assertEquals(
            "libggml-cpu-android_armv8.6_1.so",
            AssistantNativeLoader.selectCpuBackendFile(dir, setOf("fphp", "asimdhp", "asimddp", "i8mm"))?.name,
        )
        assertEquals(
            "libggml-cpu-android_armv9.2_2.so",
            AssistantNativeLoader.selectCpuBackendFile(
                dir,
                setOf("fphp", "asimdhp", "asimddp", "sve", "sve2", "i8mm", "sme"),
            )?.name,
        )
    }

    @Test
    fun selectCpuBackendFile_fallsBackWhenPreferredFileMissing() {
        val dir = tempFolder.newFolder("cpu_backends_partial")
        File(dir, "libggml-cpu-android_armv8.0_1.so").writeText("stub")

        assertEquals(
            "libggml-cpu-android_armv8.0_1.so",
            AssistantNativeLoader.selectCpuBackendFile(dir, setOf("fphp", "asimdhp", "asimddp"))?.name,
        )
    }

    @Test
    fun selectCpuBackendFile_returnsNullWhenNoCompatibleModuleExists() {
        val dir = tempFolder.newFolder("cpu_backends_only_v9")
        File(dir, "libggml-cpu-android_armv9.2_2.so").writeText("stub")

        assertEquals(
            null,
            AssistantNativeLoader.selectCpuBackendFile(dir, setOf("fphp", "asimdhp", "asimddp")),
        )
    }

    private fun createBundleZip(bundleId: String, files: Map<String, ByteArray>): File {
        val zip = tempFolder.newFile("bundle.zip")
        ZipOutputStream(FileOutputStream(zip)).use { zos ->
            files.forEach { (name, data) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
            zos.putNextEntry(ZipEntry(AssistantNativeLoader.MANIFEST_FILE_NAME))
            zos.write(buildManifestJson(bundleId, files).toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        return zip
    }

    private fun buildManifestJson(bundleId: String, files: Map<String, ByteArray>): String {
        val entries = files.entries.joinToString(",\n") { (name, data) ->
            """    "$name": {"size": ${data.size}, "sha256": "${sha256Hex(data)}"}"""
        }
        return """
            {
              "bundleId": "$bundleId",
              "abi": "arm64-v8a",
              "files": {
            $entries
              }
            }
        """.trimIndent()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
