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
