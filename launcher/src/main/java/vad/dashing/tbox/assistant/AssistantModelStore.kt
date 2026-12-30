package vad.dashing.tbox.assistant

import android.content.Context
import android.os.StatFs
import android.util.Log
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.update.YandexDiskClient

internal data class AssistantModelFileStatus(
    val spec: AssistantModelSpec,
    val exists: Boolean,
    val sizeBytes: Long,
    val isDownloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long? = null,
)

internal data class AssistantModelsUiState(
    val files: List<AssistantModelFileStatus> = emptyList(),
    val isDownloading: Boolean = false,
    val currentFileName: String? = null,
    val currentFileDownloadedBytes: Long = 0L,
    val currentFileTotalBytes: Long? = null,
    val completedCount: Int = 0,
    val totalCount: Int = AssistantConfig.REQUIRED_MODELS.size,
    val freeSpaceBytes: Long = 0L,
    val totalDownloadedBytes: Long = 0L,
    val errorMessage: String? = null,
) {
    val isReady: Boolean
        get() = files.size == AssistantConfig.REQUIRED_MODELS.size && files.all { it.exists && it.sizeBytes > 0L }

    val currentProgressFraction: Float?
        get() {
            val total = currentFileTotalBytes ?: return null
            if (total <= 0L) return null
            return (currentFileDownloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }
}

internal object AssistantModelStore {
    private const val TAG = "AssistantModelStore"
    private const val PROGRESS_EMIT_STEP_BYTES = 256L * 1024L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val diskClient = YandexDiskClient()
    private var downloadJob: Job? = null

    private val _state = MutableStateFlow(AssistantModelsUiState())
    val state: StateFlow<AssistantModelsUiState> = _state.asStateFlow()

    fun refresh(context: Context) {
        val dir = AssistantConfig.modelsDir(context)
        val statuses = AssistantConfig.REQUIRED_MODELS.map { spec ->
            val (exists, size) = inspectSpec(context, dir, spec)
            AssistantModelFileStatus(
                spec = spec,
                exists = exists,
                sizeBytes = size,
            )
        }
        val freeBytes = readFreeSpaceBytes(dir)
        val totalDownloaded = statuses.sumOf { it.sizeBytes }
        val completed = statuses.count { it.exists }
        _state.update { prev ->
            prev.copy(
                files = statuses,
                completedCount = completed,
                totalCount = AssistantConfig.REQUIRED_MODELS.size,
                freeSpaceBytes = freeBytes,
                totalDownloadedBytes = totalDownloaded,
            )
        }
    }

    fun areAllModelsPresent(context: Context): Boolean {
        val dir = AssistantConfig.modelsDir(context)
        return AssistantConfig.REQUIRED_MODELS.all { spec ->
            inspectSpec(context, dir, spec).first
        }
    }

    fun areAudioModelsPresent(context: Context): Boolean {
        val dir = AssistantConfig.modelsDir(context)
        return AssistantConfig.REQUIRED_MODELS
            .filter { it.kind != AssistantModelKind.LLM }
            .all { spec -> inspectSpec(context, dir, spec).first }
    }

    fun isLlmModelPresent(context: Context): Boolean {
        val dir = AssistantConfig.modelsDir(context)
        val spec = AssistantConfig.REQUIRED_MODELS.firstOrNull { it.kind == AssistantModelKind.LLM }
            ?: return false
        return inspectSpec(context, dir, spec).first
    }

    private fun inspectSpec(context: Context, dir: File, spec: AssistantModelSpec): Pair<Boolean, Long> {
        if (spec.kind == AssistantModelKind.NATIVE_LIBS) {
            val ready = AssistantNativeLoader.areLibrariesReady(context)
            val size = if (ready) AssistantNativeLoader.installedBundleSizeBytes(context) else 0L
            return ready to size
        }
        val file = File(dir, spec.fileName)
        val exists = file.isFile && file.length() > 0L
        return exists to if (exists) file.length() else 0L
    }

    fun startDownload(context: Context, publicUrl: String) {
        val trimmedUrl = publicUrl.trim()
        if (trimmedUrl.isBlank()) {
            _state.update {
                it.copy(
                    errorMessage = "Не указана ссылка на папку Облака Mail.ru",
                )
            }
            return
        }
        if (downloadJob?.isActive == true) return

        val appContext = context.applicationContext
        AssistantConfig.setModelsMailRuUrl(appContext, trimmedUrl)

        downloadJob = scope.launch {
            val dir = AssistantConfig.modelsDir(appContext)
            if (!dir.exists()) {
                dir.mkdirs()
            }
            refresh(appContext)

            val missingSpecs = AssistantConfig.REQUIRED_MODELS.filter { spec ->
                !inspectSpec(appContext, dir, spec).first
            }
            if (missingSpecs.isEmpty()) {
                _state.update { it.copy(isDownloading = false, errorMessage = null) }
                return@launch
            }

            val requiredBytes = missingSpecs.sumOf { spec ->
                if (spec.kind == AssistantModelKind.NATIVE_LIBS) {
                    90L * 1024L * 1024L
                } else {
                    spec.approxSizeBytes
                }
            }
            val freeBytes = readFreeSpaceBytes(dir)
            if (freeBytes in 1L until (requiredBytes + 100L * 1024L * 1024L)) {
                _state.update {
                    it.copy(
                        isDownloading = false,
                        errorMessage = "Недостаточно памяти: свободно ${formatBytes(freeBytes)}, нужно ~${formatBytes(requiredBytes)}",
                    )
                }
                return@launch
            }

            _state.update {
                it.copy(
                    isDownloading = true,
                    errorMessage = null,
                    currentFileName = null,
                    currentFileDownloadedBytes = 0L,
                    currentFileTotalBytes = null,
                )
            }

            try {
                for (spec in missingSpecs) {
                    val isNativeBundle = spec.kind == AssistantModelKind.NATIVE_LIBS
                    val destination = if (isNativeBundle) {
                        File(dir, "${spec.fileName}.bundle")
                    } else {
                        File(dir, spec.fileName)
                    }
                    val remoteSize = runCatching {
                        diskClient.fetchPublicResourceSize(trimmedUrl, spec.fileName)
                    }.getOrNull()

                    _state.update { prev ->
                        prev.copy(
                            currentFileName = spec.fileName,
                            currentFileDownloadedBytes = 0L,
                            currentFileTotalBytes = remoteSize ?: spec.approxSizeBytes,
                            files = prev.files.map { st ->
                                if (st.spec.kind == spec.kind) {
                                    st.copy(
                                        isDownloading = true,
                                        downloadedBytes = 0L,
                                        totalBytes = remoteSize ?: spec.approxSizeBytes,
                                    )
                                } else {
                                    st.copy(isDownloading = false)
                                }
                            },
                        )
                    }

                    var lastEmitted = 0L
                    Log.i(TAG, "Downloading ${spec.fileName} from $trimmedUrl")
                    DclLogRecorder.log("Assistant", "Download start: ${spec.fileName} from $trimmedUrl")
                    try {
                        diskClient.downloadToFile(
                            publicKey = trimmedUrl,
                            path = spec.fileName,
                            destination = destination,
                        ) { downloaded, total ->
                            val effectiveTotal = total ?: remoteSize ?: spec.approxSizeBytes
                            if (downloaded - lastEmitted >= PROGRESS_EMIT_STEP_BYTES || downloaded == effectiveTotal) {
                                lastEmitted = downloaded
                                _state.update { prev ->
                                    prev.copy(
                                        currentFileDownloadedBytes = downloaded,
                                        currentFileTotalBytes = effectiveTotal,
                                        files = prev.files.map { st ->
                                            if (st.spec.kind == spec.kind) {
                                                st.copy(downloadedBytes = downloaded, totalBytes = effectiveTotal)
                                            } else {
                                                st
                                            }
                                        },
                                    )
                                }
                            }
                        }

                        if (!destination.isFile || destination.length() <= 0L) {
                            throw IOException("Скачанный файл ${spec.fileName} пуст")
                        }
                        if (isNativeBundle) {
                            Log.i(TAG, "Installing native bundle ${spec.fileName} (${destination.length()} bytes)")
                            DclLogRecorder.log("Assistant", "Installing native bundle: ${spec.fileName}")
                            AssistantNativeLoader.installFromZip(appContext, destination).getOrThrow()
                        } else {
                            Log.i(TAG, "Downloaded ${spec.fileName}: ${destination.length()} bytes")
                            DclLogRecorder.log("Assistant", "Download done: ${spec.fileName} (${destination.length()} bytes)")
                            if (spec.kind == AssistantModelKind.LLM) {
                                removeLegacyLlmFiles(dir, currentFileName = spec.fileName)
                            }
                        }
                    } finally {
                        if (isNativeBundle && destination.exists()) {
                            runCatching { destination.delete() }
                        }
                    }
                    refresh(appContext)
                }

                _state.update {
                    it.copy(
                        isDownloading = false,
                        currentFileName = null,
                        currentFileDownloadedBytes = 0L,
                        currentFileTotalBytes = null,
                        errorMessage = null,
                    )
                }
            } catch (cancelled: CancellationException) {
                Log.i(TAG, "Assistant model download canceled")
                DclLogRecorder.log("Assistant", "Download canceled")
                refresh(appContext)
                _state.update {
                    it.copy(
                        isDownloading = false,
                        currentFileName = null,
                        currentFileDownloadedBytes = 0L,
                        currentFileTotalBytes = null,
                        errorMessage = null,
                    )
                }
            } catch (error: Throwable) {
                Log.e(TAG, "Assistant model download failed", error)
                DclLogRecorder.log("Assistant", "Download failed: ${error.message ?: error.javaClass.simpleName}")
                refresh(appContext)
                _state.update {
                    it.copy(
                        isDownloading = false,
                        currentFileName = null,
                        currentFileDownloadedBytes = 0L,
                        currentFileTotalBytes = null,
                        errorMessage = error.message ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
    }

    fun deleteAll(context: Context) {
        cancelDownload()
        AssistantOrchestrator.unloadModels()
        val dir = AssistantConfig.modelsDir(context)
        if (dir.exists()) {
            dir.listFiles()?.forEach { file ->
                runCatching { file.delete() }
            }
        }
        AssistantNativeLoader.deleteInstalled(context)
        _state.update { it.copy(errorMessage = null) }
        refresh(context)
    }

    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L)
        return when {
            b >= 1024L * 1024L * 1024L -> "%.2f ГБ".format(b / (1024.0 * 1024.0 * 1024.0))
            b >= 1024L * 1024L -> "%.1f МБ".format(b / (1024.0 * 1024.0))
            b >= 1024L -> "%.0f КБ".format(b / 1024.0)
            else -> "$b Б"
        }
    }

    private fun removeLegacyLlmFiles(dir: File, currentFileName: String) {
        for (legacyName in AssistantConfig.LEGACY_LLM_FILE_NAMES) {
            if (legacyName == currentFileName) continue
            val legacyFile = File(dir, legacyName)
            if (legacyFile.isFile) {
                val size = legacyFile.length()
                val deleted = runCatching { legacyFile.delete() }.getOrDefault(false)
                if (deleted) {
                    Log.i(TAG, "Removed legacy LLM file $legacyName ($size bytes)")
                    DclLogRecorder.log("Assistant", "Removed legacy LLM: $legacyName ($size bytes)")
                } else {
                    Log.w(TAG, "Failed to remove legacy LLM file $legacyName")
                }
            }
        }
    }

    private fun readFreeSpaceBytes(dir: File): Long {
        return runCatching {
            val probe = if (dir.exists()) dir else dir.parentFile ?: return 0L
            StatFs(probe.absolutePath).availableBytes
        }.getOrDefault(0L)
    }
}
