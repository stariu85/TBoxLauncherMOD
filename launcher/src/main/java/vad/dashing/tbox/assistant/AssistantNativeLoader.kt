package vad.dashing.tbox.assistant

import android.content.Context
import android.system.Os
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile
import vad.dashing.tbox.BuildConfig
import vad.dashing.tbox.DclLogRecorder

internal data class AssistantNativeFileEntry(
    val size: Long,
    val sha256: String,
)

internal data class AssistantNativeManifest(
    val bundleId: String,
    val files: Map<String, AssistantNativeFileEntry>,
)

/**
 * Manages on-demand installation and explicit loading of the voice assistant's native arm64-v8a
 * libraries (llama.cpp + sherpa-onnx / ONNX Runtime) stored outside the base APK.
 */
internal object AssistantNativeLoader {
    private const val TAG = "AssistantNativeLoader"
    const val BUNDLE_FILE_NAME = "assistant_libs_arm64.zip"
    const val BUNDLE_APPROX_SIZE_BYTES = 23L * 1024L * 1024L
    const val MANIFEST_FILE_NAME = "manifest.json"
    private const val LIBS_ROOT_DIR = "assistant_libs"
    private const val ABI_DIR_NAME = "arm64-v8a"
    private const val LLAMA_LIB_PATH_PROPERTY = "net.ladenthin.llama.lib.path"
    private const val GGML_BACKEND_PATH_ENV = "GGML_BACKEND_PATH"
    private const val CPU_INFO_PATH = "/proc/cpuinfo"
    const val FALLBACK_CPU_BACKEND_LIB = "libggml-cpu-android_armv8.0_1.so"
    private const val MAX_MANIFEST_BYTES = 256 * 1024
    private const val MAX_ENTRY_BYTES = 100L * 1024L * 1024L

    internal data class CpuBackendCandidate(
        val fileName: String,
        val requiredFeatures: Set<String>,
    )

    // Ordered by ggml_backend_score descending; requirements match AT_HWCAP/AT_HWCAP2 checks in
    // net.ladenthin:llama-android:6.0.0 modular CPU backend libraries.
    internal val CPU_BACKEND_CANDIDATES: List<CpuBackendCandidate> = listOf(
        CpuBackendCandidate(
            "libggml-cpu-android_armv9.2_2.so",
            setOf("fphp", "asimdhp", "asimddp", "sve", "sve2", "i8mm", "sme"),
        ),
        CpuBackendCandidate(
            "libggml-cpu-android_armv9.2_1.so",
            setOf("fphp", "asimdhp", "asimddp", "sve", "i8mm", "sme"),
        ),
        CpuBackendCandidate(
            "libggml-cpu-android_armv9.0_1.so",
            setOf("fphp", "asimdhp", "asimddp", "sve2", "i8mm"),
        ),
        CpuBackendCandidate(
            "libggml-cpu-android_armv8.6_1.so",
            setOf("fphp", "asimdhp", "asimddp", "i8mm"),
        ),
        CpuBackendCandidate(
            "libggml-cpu-android_armv8.2_2.so",
            setOf("fphp", "asimdhp", "asimddp"),
        ),
        CpuBackendCandidate(
            "libggml-cpu-android_armv8.2_1.so",
            setOf("asimddp"),
        ),
        CpuBackendCandidate(
            FALLBACK_CPU_BACKEND_LIB,
            emptySet(),
        ),
    )

    private val RELEVANT_CPU_FEATURES: Set<String> =
        CPU_BACKEND_CANDIDATES.flatMapTo(linkedSetOf()) { it.requiredFeatures }

    val LLAMA_PRELOAD_ORDER: List<String> = listOf(
        "libggml-base.so",
        "libggml.so",
        "libllama.so",
        "libmtmd.so",
    )
    const val LLAMA_ENTRY_LIB = "libjllama.so"

    val SHERPA_PRELOAD_ORDER: List<String> = listOf(
        "libonnxruntime.so",
    )
    const val SHERPA_ENTRY_LIB = "libsherpa-onnx-jni.so"

    val REQUIRED_FILES: List<String> =
        LLAMA_PRELOAD_ORDER + LLAMA_ENTRY_LIB + SHERPA_PRELOAD_ORDER + SHERPA_ENTRY_LIB

    private val BUNDLE_ID_REGEX = Regex(""""bundleId"\s*:\s*"([^"]+)"""")
    private val FILES_BLOCK_REGEX = Regex(""""files"\s*:\s*\{""")
    private val FILE_ENTRY_REGEX = Regex(""""([A-Za-z0-9._+-]+\.so)"\s*:\s*\{([^}]*)\}""")
    private val SIZE_REGEX = Regex(""""size"\s*:\s*(\d+)""")
    private val SHA256_REGEX = Regex(""""sha256"\s*:\s*"([0-9a-fA-F]{64})"""")

    private val loadLock = Any()

    @Volatile
    private var appContextRef: Context? = null

    @Volatile
    private var ortLoaded: Boolean = false

    @Volatile
    private var sherpaLoaded: Boolean = false

    @Volatile
    private var llamaLoaded: Boolean = false

    val currentBundleId: String
        get() = BuildConfig.ASSISTANT_LIBS_BUNDLE_ID

    fun init(context: Context) {
        appContextRef = context.applicationContext
    }

    fun libsDir(context: Context): File =
        File(File(context.filesDir, LIBS_ROOT_DIR), ABI_DIR_NAME)

    fun areLibrariesReady(context: Context): Boolean =
        areLibrariesReadyInDir(libsDir(context), currentBundleId)

    internal fun areLibrariesReadyInDir(dir: File, expectedBundleId: String): Boolean {
        val manifestFile = File(dir, MANIFEST_FILE_NAME)
        if (!manifestFile.isFile || manifestFile.length() <= 0L || manifestFile.length() > MAX_MANIFEST_BYTES) {
            return false
        }
        val manifest = runCatching {
            parseManifest(manifestFile.readText(Charsets.UTF_8))
        }.getOrNull() ?: return false
        if (manifest.bundleId != expectedBundleId) return false
        if (!REQUIRED_FILES.all { manifest.files.containsKey(it) }) return false
        return manifest.files.all { (name, meta) ->
            val file = File(dir, name)
            file.isFile && file.length() == meta.size && meta.size > 0L
        }
    }

    fun installedBundleSizeBytes(context: Context): Long =
        installedBundleSizeBytesInDir(libsDir(context), currentBundleId)

    internal fun installedBundleSizeBytesInDir(dir: File, expectedBundleId: String): Long {
        if (!areLibrariesReadyInDir(dir, expectedBundleId)) return 0L
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".so") }
            ?.sumOf { it.length() }
            ?: 0L
    }

    /**
     * Entry point called by patched `com.k2fsa.sherpa.onnx.*` static initializers instead of
     * `System.loadLibrary("sherpa-onnx-jni")`.
     */
    @JvmStatic
    fun loadSherpaLibrary(libName: String) {
        if (libName != "sherpa-onnx-jni") {
            System.loadLibrary(libName)
            return
        }
        if (sherpaLoaded) return
        val ctx = appContextRef
            ?: throw UnsatisfiedLinkError(
                "AssistantNativeLoader не инициализирован перед загрузкой sherpa-onnx",
            )
        ensureSherpaLoaded(ctx).getOrThrow()
    }

    /**
     * Entry point called by patched `ai.onnxruntime.OnnxRuntime` instead of
     * `System.loadLibrary("onnxruntime")`.
     */
    @JvmStatic
    fun loadOrtLibrary(libName: String) {
        if (libName != "onnxruntime") {
            System.loadLibrary(libName)
            return
        }
        if (ortLoaded) return
        val ctx = appContextRef
            ?: throw UnsatisfiedLinkError(
                "AssistantNativeLoader не инициализирован перед загрузкой onnxruntime",
            )
        ensureOrtLoaded(ctx).getOrThrow()
    }

    fun ensureOrtLoaded(context: Context): Result<Unit> = runCatching {
        synchronized(loadLock) {
            init(context)
            if (ortLoaded) return@runCatching
            val dir = libsDir(context)
            check(areLibrariesReadyInDir(dir, currentBundleId)) {
                "Нативные библиотеки ассистента не скачаны или устарели"
            }
            for (name in SHERPA_PRELOAD_ORDER) {
                val file = File(dir, name)
                check(file.isFile && file.length() > 0L) { "Не найден файл $name" }
                System.load(file.absolutePath)
            }
            ortLoaded = true
            Log.i(TAG, "ONNX Runtime loaded from ${dir.absolutePath}")
            DclLogRecorder.log("Assistant", "Loaded ONNX Runtime from ${dir.absolutePath}")
        }
    }

    fun ensureSherpaLoaded(context: Context): Result<Unit> = runCatching {
        synchronized(loadLock) {
            init(context)
            if (sherpaLoaded) return@runCatching
            val dir = libsDir(context)
            check(areLibrariesReadyInDir(dir, currentBundleId)) {
                "Нативные библиотеки ассистента не скачаны или устарели"
            }
            if (!ortLoaded) {
                for (name in SHERPA_PRELOAD_ORDER) {
                    val file = File(dir, name)
                    check(file.isFile && file.length() > 0L) { "Не найден файл $name" }
                    System.load(file.absolutePath)
                }
                ortLoaded = true
            }
            val entry = File(dir, SHERPA_ENTRY_LIB)
            check(entry.isFile && entry.length() > 0L) { "Не найден файл $SHERPA_ENTRY_LIB" }
            System.load(entry.absolutePath)
            sherpaLoaded = true
            Log.i(TAG, "sherpa-onnx native libs loaded from ${dir.absolutePath}")
            DclLogRecorder.log("Assistant", "Loaded sherpa-onnx libs from ${dir.absolutePath}")
        }
    }

    fun ensureLlamaLoaded(context: Context): Result<Unit> = runCatching {
        synchronized(loadLock) {
            init(context)
            if (llamaLoaded) return@runCatching
            val dir = libsDir(context)
            check(areLibrariesReadyInDir(dir, currentBundleId)) {
                "Нативные библиотеки ассистента не скачаны или устарели"
            }
            for (name in LLAMA_PRELOAD_ORDER) {
                val file = File(dir, name)
                check(file.isFile && file.length() > 0L) { "Не найден файл $name" }
                System.load(file.absolutePath)
            }
            System.setProperty(LLAMA_LIB_PATH_PROPERTY, dir.absolutePath)
            // libjllama.so JNI_OnLoad searches CPU backend modules by bare soname (APK nativeLibraryDir),
            // which fails when libs live in filesDir. llama_backend_init() then calls ggml_backend_load_all(),
            // which loads the single file pointed to by GGML_BACKEND_PATH.
            val cpuInfo = runCatching { File(CPU_INFO_PATH).readText(Charsets.UTF_8) }.getOrDefault("")
            val commonFeatures = parseCommonCpuFeatures(cpuInfo)
            val cpuBackend = selectCpuBackendFile(dir, commonFeatures)
            if (cpuBackend != null) {
                Os.setenv(GGML_BACKEND_PATH_ENV, cpuBackend.absolutePath, true)
                val matched = commonFeatures.intersect(RELEVANT_CPU_FEATURES).sorted()
                Log.i(
                    TAG,
                    "llama.cpp deps preloaded; $LLAMA_LIB_PATH_PROPERTY=${dir.absolutePath}; " +
                        "$GGML_BACKEND_PATH_ENV=${cpuBackend.name}; features=$matched",
                )
                DclLogRecorder.log(
                    "Assistant",
                    "Preloaded llama.cpp libs from ${dir.absolutePath}; " +
                        "$GGML_BACKEND_PATH_ENV=${cpuBackend.name} (features=$matched)",
                )
            } else {
                Log.w(TAG, "No compatible libggml-cpu-android_*.so found in ${dir.absolutePath}")
                DclLogRecorder.log(
                    "Assistant",
                    "WARN: no compatible libggml-cpu-android_*.so found in ${dir.absolutePath}",
                )
            }
            llamaLoaded = true
        }
    }

    /**
     * Parses `/proc/cpuinfo` and returns the intersection of `Features` flags across all CPU cores
     * so big.LITTLE cores never receive an unsupported instruction set.
     */
    internal fun parseCommonCpuFeatures(cpuInfoText: String): Set<String> {
        var common: MutableSet<String>? = null
        for (rawLine in cpuInfoText.lineSequence()) {
            val colonIndex = rawLine.indexOf(':')
            if (colonIndex <= 0) continue
            val key = rawLine.substring(0, colonIndex).trim()
            if (!key.equals("Features", ignoreCase = true)) continue
            val tokens = rawLine.substring(colonIndex + 1)
                .trim()
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .mapTo(linkedSetOf()) { it.lowercase(Locale.US) }
            if (common == null) {
                common = tokens
            } else {
                common.retainAll(tokens)
            }
        }
        return common ?: emptySet()
    }

    internal fun selectCpuBackendFile(dir: File, commonCpuFeatures: Set<String>): File? {
        for (candidate in CPU_BACKEND_CANDIDATES) {
            if (!commonCpuFeatures.containsAll(candidate.requiredFeatures)) continue
            val file = File(dir, candidate.fileName)
            if (file.isFile && file.length() > 0L) {
                return file
            }
        }
        return null
    }

    fun installFromZip(context: Context, zipFile: File): Result<Unit> = runCatching {
        installFromZipToDir(
            zipFile = zipFile,
            targetDir = libsDir(context),
            expectedBundleId = currentBundleId,
        )
        Log.i(TAG, "Installed assistant native bundle $currentBundleId")
        DclLogRecorder.log("Assistant", "Installed native bundle $currentBundleId")
    }

    internal fun installFromZipToDir(
        zipFile: File,
        targetDir: File,
        expectedBundleId: String,
    ) {
        if (!zipFile.isFile || zipFile.length() <= 0L) {
            throw IOException("Архив $BUNDLE_FILE_NAME пуст или отсутствует")
        }
        val parent = targetDir.parentFile ?: throw IOException("Некорректный путь установки: $targetDir")
        if (!parent.exists()) {
            parent.mkdirs()
        }
        val stagingDir = File(parent, "${targetDir.name}.staging")
        val backupDir = File(parent, "${targetDir.name}.backup")
        deleteDirectoryForce(stagingDir)
        if (!stagingDir.mkdirs()) {
            throw IOException("Не удалось создать временную папку ${stagingDir.name}")
        }

        try {
            val extractedFiles = linkedSetOf<String>()
            ZipFile(zipFile).use { zip ->
                val manifestEntry = zip.getEntry(MANIFEST_FILE_NAME)
                    ?: throw IOException("В архиве $BUNDLE_FILE_NAME отсутствует $MANIFEST_FILE_NAME")
                if (manifestEntry.size > MAX_MANIFEST_BYTES) {
                    throw IOException("Файл $MANIFEST_FILE_NAME превышает допустимый размер")
                }
                val manifestText = zip.getInputStream(manifestEntry).use { input ->
                    val bytes = input.readBytes()
                    if (bytes.size > MAX_MANIFEST_BYTES) {
                        throw IOException("Файл $MANIFEST_FILE_NAME превышает допустимый размер")
                    }
                    String(bytes, Charsets.UTF_8)
                }
                val manifest = parseManifest(manifestText)
                if (manifest.bundleId != expectedBundleId) {
                    throw IOException(
                        "Неверная версия библиотек: ожидалась $expectedBundleId, получена ${manifest.bundleId}",
                    )
                }
                val missingRequired = REQUIRED_FILES.filterNot { manifest.files.containsKey(it) }
                if (missingRequired.isNotEmpty()) {
                    throw IOException("В $MANIFEST_FILE_NAME отсутствуют обязательные файлы: $missingRequired")
                }

                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val name = entry.name
                    if (entry.isDirectory) {
                        throw IOException("Неожиданная папка в архиве: $name")
                    }
                    if (!isSafeFlatEntryName(name)) {
                        throw IOException("Недопустимое имя файла в архиве: $name")
                    }
                    if (name == MANIFEST_FILE_NAME) {
                        continue
                    }
                    val expectedMeta = manifest.files[name]
                        ?: throw IOException("Лишний файл в архиве: $name")
                    if (expectedMeta.size <= 0L || expectedMeta.size > MAX_ENTRY_BYTES) {
                        throw IOException("Недопустимый размер $name: ${expectedMeta.size}")
                    }

                    val outFile = File(stagingDir, name)
                    val digest = MessageDigest.getInstance("SHA-256")
                    var written = 0L
                    zip.getInputStream(entry).use { input ->
                        FileOutputStream(outFile).use { output ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read <= 0) break
                                written += read
                                if (written > MAX_ENTRY_BYTES || written > expectedMeta.size) {
                                    throw IOException("Файл $name превышает размер из $MANIFEST_FILE_NAME")
                                }
                                digest.update(buffer, 0, read)
                                output.write(buffer, 0, read)
                            }
                        }
                    }
                    if (written != expectedMeta.size) {
                        throw IOException(
                            "Несовпадение размера $name: ожидалось ${expectedMeta.size}, получено $written",
                        )
                    }
                    val actualSha = digest.digest().toHexLower()
                    if (!actualSha.equals(expectedMeta.sha256, ignoreCase = true)) {
                        throw IOException("Несовпадение SHA-256 для $name")
                    }
                    outFile.setReadOnly()
                    extractedFiles += name
                }

                val missingFiles = manifest.files.keys - extractedFiles
                if (missingFiles.isNotEmpty()) {
                    throw IOException("В архиве не хватает файлов: $missingFiles")
                }

                val stagedManifest = File(stagingDir, MANIFEST_FILE_NAME)
                stagedManifest.writeText(manifestText, Charsets.UTF_8)
                stagedManifest.setReadOnly()
            }

            deleteDirectoryForce(backupDir)
            if (targetDir.exists() && !targetDir.renameTo(backupDir)) {
                throw IOException("Не удалось подготовить замену старых библиотек")
            }
            if (!stagingDir.renameTo(targetDir)) {
                if (backupDir.exists()) {
                    backupDir.renameTo(targetDir)
                }
                throw IOException("Не удалось активировать новые библиотеки ассистента")
            }
            deleteDirectoryForce(backupDir)
        } catch (error: Throwable) {
            deleteDirectoryForce(stagingDir)
            throw error
        }
    }

    fun deleteInstalled(context: Context) {
        val dir = libsDir(context)
        deleteDirectoryForce(dir)
        val parent = dir.parentFile
        if (parent != null) {
            deleteDirectoryForce(File(parent, "${dir.name}.staging"))
            deleteDirectoryForce(File(parent, "${dir.name}.backup"))
        }
    }

    internal fun isSafeFlatEntryName(name: String): Boolean {
        if (name.isBlank() || name.startsWith(".")) return false
        if (name.contains('/') || name.contains('\\') || name.contains("..")) return false
        return name == MANIFEST_FILE_NAME || name.endsWith(".so")
    }

    internal fun parseManifest(text: String): AssistantNativeManifest {
        val bundleId = BUNDLE_ID_REGEX.find(text)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: throw IllegalArgumentException("В manifest.json отсутствует bundleId")

        val filesStart = FILES_BLOCK_REGEX.find(text)
            ?: throw IllegalArgumentException("В manifest.json отсутствует блок files")
        val blockStart = filesStart.range.last
        var depth = 0
        var blockEnd = -1
        for (i in blockStart until text.length) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        blockEnd = i
                        break
                    }
                }
            }
        }
        if (blockEnd <= blockStart) {
            throw IllegalArgumentException("Некорректный блок files в manifest.json")
        }
        val filesBody = text.substring(blockStart + 1, blockEnd)
        val files = linkedMapOf<String, AssistantNativeFileEntry>()
        for (match in FILE_ENTRY_REGEX.findAll(filesBody)) {
            val fileName = match.groupValues[1]
            if (!isSafeFlatEntryName(fileName) || fileName == MANIFEST_FILE_NAME) {
                throw IllegalArgumentException("Недопустимое имя файла в manifest.json: $fileName")
            }
            val body = match.groupValues[2]
            val size = SIZE_REGEX.find(body)?.groupValues?.get(1)?.toLongOrNull()
                ?: throw IllegalArgumentException("Не указан size для $fileName")
            val sha256 = SHA256_REGEX.find(body)?.groupValues?.get(1)?.lowercase(Locale.US)
                ?: throw IllegalArgumentException("Не указан sha256 для $fileName")
            files[fileName] = AssistantNativeFileEntry(size = size, sha256 = sha256)
        }
        if (files.isEmpty()) {
            throw IllegalArgumentException("Блок files в manifest.json пуст")
        }
        return AssistantNativeManifest(bundleId = bundleId, files = files)
    }

    private fun deleteDirectoryForce(dir: File) {
        if (!dir.exists()) return
        dir.walkBottomUp().forEach { file ->
            if (!file.canWrite()) {
                runCatching { file.setWritable(true) }
            }
            runCatching { file.delete() }
        }
    }

    private fun ByteArray.toHexLower(): String = buildString(size * 2) {
        for (b in this@toHexLower) {
            val v = b.toInt() and 0xFF
            append("0123456789abcdef"[v ushr 4])
            append("0123456789abcdef"[v and 0x0F])
        }
    }
}
