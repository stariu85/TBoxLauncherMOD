package vad.dashing.tbox.assistant

import android.content.Context
import android.os.StatFs
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipFile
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

internal data class AssistantTtsModelStatus(
    val model: AssistantTtsModel,
    val isInstalled: Boolean = false,
    val sizeBytes: Long = 0L,
    val isDownloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long? = null,
    val errorMessage: String? = null,
) {
    val progressFraction: Float?
        get() {
            val total = totalBytes ?: return null
            if (total <= 0L) return null
            return (downloadedBytes.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }
}

internal data class AssistantTtsStoreUiState(
    val models: Map<AssistantTtsModel, AssistantTtsModelStatus> =
        AssistantTtsModel.entries.associateWith { AssistantTtsModelStatus(model = it) },
    val activeDownloadModel: AssistantTtsModel? = null,
    val freeSpaceBytes: Long = 0L,
) {
    fun statusOf(model: AssistantTtsModel): AssistantTtsModelStatus =
        models[model] ?: AssistantTtsModelStatus(model = model)

    val isDownloading: Boolean
        get() = activeDownloadModel != null
}

/**
 * Downloads, validates, extracts, and deletes optional offline TTS model bundles
 * (`tts_supertonic3_mobile.zip` and `tts_teratts_v2.zip`) from the configured Mail.ru Cloud folder.
 */
internal object AssistantTtsStore {
    private const val TAG = "AssistantTtsStore"
    private const val PROGRESS_EMIT_STEP_BYTES = 256L * 1024L
    private const val FREE_SPACE_MARGIN_BYTES = 120L * 1024L * 1024L
    private const val MAX_EXTRACTED_FILE_BYTES = 512L * 1024L * 1024L
    private const val MAX_TOTAL_EXTRACTED_BYTES = 1024L * 1024L * 1024L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val diskClient = YandexDiskClient()
    private var downloadJob: Job? = null

    private val _state = MutableStateFlow(AssistantTtsStoreUiState())
    val state: StateFlow<AssistantTtsStoreUiState> = _state.asStateFlow()

    fun refresh(context: Context) {
        val rootDir = AssistantConfig.modelsDir(context)
        val freeBytes = readFreeSpaceBytes(rootDir)
        _state.update { prev ->
            val updated = AssistantTtsModel.entries.associateWith { model ->
                val dir = AssistantConfig.ttsModelDir(context, model)
                val ready = isModelInstalledInDir(dir, model)
                val size = if (ready) directorySizeBytes(dir) else 0L
                val existing = prev.statusOf(model)
                existing.copy(
                    isInstalled = ready,
                    sizeBytes = size,
                )
            }
            prev.copy(
                models = updated,
                freeSpaceBytes = freeBytes,
            )
        }
    }

    fun isModelInstalled(context: Context, model: AssistantTtsModel): Boolean =
        isModelInstalledInDir(AssistantConfig.ttsModelDir(context, model), model)

    internal fun isModelInstalledInDir(dir: File, model: AssistantTtsModel): Boolean {
        if (!dir.isDirectory) return false
        return model.requiredFiles.all { rel ->
            val f = File(dir, rel)
            f.isFile && f.length() > 0L
        }
    }

    fun startDownload(context: Context, model: AssistantTtsModel, publicUrl: String) {
        val trimmedUrl = publicUrl.trim()
        if (trimmedUrl.isBlank()) {
            updateModelStatus(model) {
                it.copy(errorMessage = "Не указана ссылка на папку Облака Mail.ru")
            }
            return
        }
        if (downloadJob?.isActive == true) return

        val appContext = context.applicationContext
        AssistantConfig.setModelsMailRuUrl(appContext, trimmedUrl)

        downloadJob = scope.launch {
            val rootDir = AssistantConfig.modelsDir(appContext)
            if (!rootDir.exists()) {
                rootDir.mkdirs()
            }
            refresh(appContext)

            val freeBytes = readFreeSpaceBytes(rootDir)
            // Zip + extracted copy temporarily coexist before zip deletion.
            val neededBytes = model.approxSizeBytes * 2L + FREE_SPACE_MARGIN_BYTES
            if (freeBytes in 1L until neededBytes) {
                updateModelStatus(model) {
                    it.copy(
                        isDownloading = false,
                        errorMessage = "Недостаточно памяти: свободно ${AssistantModelStore.formatBytes(freeBytes)}, " +
                            "нужно ~${AssistantModelStore.formatBytes(neededBytes)}",
                    )
                }
                return@launch
            }

            val tempZip = File(rootDir, "${model.zipFileName}.download")
            val stagingDir = File(rootDir, "${model.dirName}.staging")
            val targetDir = AssistantConfig.ttsModelDir(appContext, model)

            _state.update { prev ->
                prev.copy(
                    activeDownloadModel = model,
                    models = prev.models + (
                        model to prev.statusOf(model).copy(
                            isDownloading = true,
                            downloadedBytes = 0L,
                            totalBytes = model.approxSizeBytes,
                            errorMessage = null,
                        )
                    ),
                )
            }

            try {
                val remoteSize = runCatching {
                    diskClient.fetchPublicResourceSize(trimmedUrl, model.zipFileName)
                }.getOrNull()
                val expectedTotal = remoteSize ?: model.approxSizeBytes
                updateModelStatus(model) {
                    it.copy(downloadedBytes = 0L, totalBytes = expectedTotal)
                }

                Log.i(TAG, "Downloading TTS bundle ${model.zipFileName} from $trimmedUrl")
                DclLogRecorder.log("Assistant", "TTS download start: ${model.zipFileName}")

                var lastEmitted = 0L
                diskClient.downloadToFile(
                    publicKey = trimmedUrl,
                    path = model.zipFileName,
                    destination = tempZip,
                ) { downloaded, total ->
                    val effectiveTotal = total ?: expectedTotal
                    if (downloaded - lastEmitted >= PROGRESS_EMIT_STEP_BYTES || downloaded == effectiveTotal) {
                        lastEmitted = downloaded
                        updateModelStatus(model) {
                            it.copy(downloadedBytes = downloaded, totalBytes = effectiveTotal)
                        }
                    }
                }

                if (!tempZip.isFile || tempZip.length() <= 0L) {
                    throw IOException("Скачанный архив ${model.zipFileName} пуст")
                }

                Log.i(TAG, "Extracting TTS bundle ${model.zipFileName} (${tempZip.length()} bytes)")
                DclLogRecorder.log("Assistant", "TTS extracting: ${model.zipFileName}")
                extractZipSafely(tempZip, stagingDir, model)

                if (targetDir.exists()) {
                    targetDir.deleteRecursively()
                }
                if (!stagingDir.renameTo(targetDir)) {
                    stagingDir.copyRecursively(targetDir, overwrite = true)
                    stagingDir.deleteRecursively()
                }

                if (!isModelInstalledInDir(targetDir, model)) {
                    throw IOException("После распаковки ${model.zipFileName} не найдены обязательные файлы")
                }

                Log.i(TAG, "TTS bundle installed: ${model.id} (${directorySizeBytes(targetDir)} bytes)")
                DclLogRecorder.log("Assistant", "TTS download done: ${model.zipFileName}")

                _state.update { prev ->
                    prev.copy(
                        activeDownloadModel = null,
                        models = prev.models + (
                            model to prev.statusOf(model).copy(
                                isDownloading = false,
                                isInstalled = true,
                                sizeBytes = directorySizeBytes(targetDir),
                                downloadedBytes = 0L,
                                totalBytes = null,
                                errorMessage = null,
                            )
                        ),
                    )
                }
                refresh(appContext)
            } catch (_: CancellationException) {
                Log.i(TAG, "TTS download canceled: ${model.zipFileName}")
                DclLogRecorder.log("Assistant", "TTS download canceled: ${model.zipFileName}")
                _state.update { prev ->
                    prev.copy(
                        activeDownloadModel = null,
                        models = prev.models + (
                            model to prev.statusOf(model).copy(
                                isDownloading = false,
                                downloadedBytes = 0L,
                                totalBytes = null,
                                errorMessage = null,
                            )
                        ),
                    )
                }
                refresh(appContext)
            } catch (error: Throwable) {
                Log.e(TAG, "TTS download failed: ${model.zipFileName}", error)
                DclLogRecorder.log(
                    "Assistant",
                    "TTS download failed (${model.zipFileName}): ${error.message ?: error.javaClass.simpleName}",
                )
                _state.update { prev ->
                    prev.copy(
                        activeDownloadModel = null,
                        models = prev.models + (
                            model to prev.statusOf(model).copy(
                                isDownloading = false,
                                downloadedBytes = 0L,
                                totalBytes = null,
                                errorMessage = error.message ?: error.javaClass.simpleName,
                            )
                        ),
                    )
                }
                refresh(appContext)
            } finally {
                if (tempZip.exists()) runCatching { tempZip.delete() }
                if (stagingDir.exists()) runCatching { stagingDir.deleteRecursively() }
            }
        }
    }

    fun cancelDownload() {
        downloadJob?.cancel()
        downloadJob = null
    }

    fun deleteModel(context: Context, model: AssistantTtsModel) {
        if (_state.value.activeDownloadModel == model) {
            cancelDownload()
        }
        AssistantTtsEngine.releaseIfModel(model)
        val dir = AssistantConfig.ttsModelDir(context, model)
        if (dir.exists()) {
            runCatching { dir.deleteRecursively() }
        }
        updateModelStatus(model) {
            it.copy(
                isInstalled = false,
                sizeBytes = 0L,
                errorMessage = null,
            )
        }
        refresh(context)
    }

    /**
     * Extracts [zipFile] into [destDir], rejecting Zip-Slip entries, stripping a single common
     * top-level wrapper folder when present, and validating [model]'s required files.
     */
    internal fun extractZipSafely(
        zipFile: File,
        destDir: File,
        model: AssistantTtsModel,
    ) {
        if (destDir.exists()) {
            destDir.deleteRecursively()
        }
        if (!destDir.mkdirs()) {
            throw IOException("Не удалось создать каталог ${destDir.name}")
        }
        val destCanonical = destDir.canonicalFile

        ZipFile(zipFile).use { zip ->
            val fileEntries = zip.entries().toList().filter { !it.isDirectory }
            if (fileEntries.isEmpty()) {
                throw IOException("Архив ${zipFile.name} пуст")
            }

            // Detect optional single top-level wrapper folder (e.g. `tts_teratts_v2/models/...`).
            val commonPrefix = detectCommonTopLevelPrefix(fileEntries.map { it.name })
            var totalBytes = 0L

            for (entry in fileEntries) {
                val normalized = entry.name.replace('\\', '/').trimStart('/')
                if (normalized.isEmpty() || normalized.startsWith("__MACOSX/")) continue
                if (normalized.split('/').any { it == ".." }) {
                    throw SecurityException("Небезопасный путь в архиве: ${entry.name}")
                }
                val stripped = if (commonPrefix != null && normalized.startsWith(commonPrefix)) {
                    normalized.removePrefix(commonPrefix)
                } else {
                    normalized
                }
                if (stripped.isEmpty()) continue
                val outFile = File(destCanonical, stripped).canonicalFile
                val rootPrefix = destCanonical.path + File.separator
                if (!outFile.path.startsWith(rootPrefix)) {
                    throw SecurityException("Обнаружен выход за пределы каталога: ${entry.name}")
                }
                outFile.parentFile?.mkdirs()

                var entryBytes = 0L
                zip.getInputStream(entry).use { input ->
                    FileOutputStream(outFile).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            entryBytes += read
                            totalBytes += read
                            if (entryBytes > MAX_EXTRACTED_FILE_BYTES) {
                                throw IOException("Файл в архиве слишком велик: ${entry.name}")
                            }
                            if (totalBytes > MAX_TOTAL_EXTRACTED_BYTES) {
                                throw IOException("Общий размер архива превышает допустимый лимит")
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }
            }
        }

        val missing = model.requiredFiles.filter { rel ->
            val f = File(destCanonical, rel)
            !f.isFile || f.length() <= 0L
        }
        if (missing.isNotEmpty()) {
            throw IOException("В архиве не найдены файлы: ${missing.joinToString(", ")}")
        }
    }

    private fun detectCommonTopLevelPrefix(entryNames: List<String>): String? {
        val meaningful = entryNames
            .map { it.replace('\\', '/').trimStart('/') }
            .filter { it.isNotEmpty() && !it.startsWith("__MACOSX/") }
        if (meaningful.isEmpty()) return null
        val firstSegments = meaningful.map { name ->
            val slash = name.indexOf('/')
            if (slash <= 0) return null
            val seg = name.substring(0, slash)
            if (seg == "." || seg == "..") return null
            "$seg/"
        }.toSet()
        return firstSegments.singleOrNull()
    }

    private fun updateModelStatus(
        model: AssistantTtsModel,
        transform: (AssistantTtsModelStatus) -> AssistantTtsModelStatus,
    ) {
        _state.update { prev ->
            prev.copy(
                models = prev.models + (model to transform(prev.statusOf(model))),
            )
        }
    }

    private fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    private fun readFreeSpaceBytes(dir: File): Long = runCatching {
        val probe = if (dir.exists()) dir else dir.parentFile ?: return 0L
        StatFs(probe.absolutePath).availableBytes
    }.getOrDefault(0L)
}
