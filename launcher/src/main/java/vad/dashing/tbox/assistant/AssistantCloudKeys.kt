package vad.dashing.tbox.assistant

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.SharedHttpClient
import vad.dashing.tbox.update.YandexDiskClient

internal data class AssistantCloudKeysData(
    val deepseekApiKey: String = "",
    val yandexApiKey: String = "",
)

internal data class AssistantCloudKeysStatus(
    val hasDeepSeekKey: Boolean = false,
    val hasYandexKey: Boolean = false,
    val hasManualDeepSeekKey: Boolean = false,
    val hasManualYandexKey: Boolean = false,
    val isLoading: Boolean = false,
    val lastError: String? = null,
)

/**
 * Provides API keys for DeepSeek and Yandex SpeechKit:
 * 1. User-entered manual keys (highest priority, never overwritten by cloud sync).
 * 2. Fallback test keys fetched from `keys.txt` in the public Mail.ru Cloud folder
 *    (line 1 = DeepSeek, line 2 = Yandex SpeechKit).
 *
 * All keys are stored privately in `tbox_assistant_cloud_keys` (excluded from launcher backups)
 * and are never logged or exposed in UI status state.
 */
internal object AssistantCloudKeys {
    private const val TAG = "AssistantCloudKeys"
    internal const val PREFS_NAME = "tbox_assistant_cloud_keys"
    private const val KEY_DEEPSEEK = "deepseek_api_key"
    private const val KEY_YANDEX = "yandex_api_key"
    private const val KEY_MANUAL_DEEPSEEK = "manual_deepseek_api_key"
    private const val KEY_MANUAL_YANDEX = "manual_yandex_api_key"
    private const val KEY_UPDATED_AT_MS = "updated_at_ms"

    const val DEFAULT_KEYS_MAILRU_URL = "https://cloud.mail.ru/public/EXgu/4YwYZ5DXC"
    const val DEFAULT_KEYS_FILE_NAME = "keys.txt"
    private const val CACHE_TTL_MS = 6L * 60L * 60L * 1000L
    private const val MIN_KEY_LENGTH = 10

    private val mutex = Mutex()
    private val mailRuClient by lazy {
        YandexDiskClient(
            client = SharedHttpClient.client.newBuilder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .followRedirects(true)
                .build(),
        )
    }

    @Volatile
    private var cachedKeys: AssistantCloudKeysData? = null

    @Volatile
    private var cachedManualKeys: AssistantCloudKeysData? = null

    @Volatile
    private var cachedAtMs: Long = 0L

    private val _status = MutableStateFlow(AssistantCloudKeysStatus())
    val status: StateFlow<AssistantCloudKeysStatus> = _status.asStateFlow()

    fun isNetworkAvailable(context: Context): Boolean {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun getManualDeepSeekKey(context: Context): String =
        loadManualFromPrefsIfNeeded(context.applicationContext).deepseekApiKey

    fun setManualDeepSeekKey(context: Context, key: String) {
        val appContext = context.applicationContext
        val sanitized = key.trim()
        val current = loadManualFromPrefsIfNeeded(appContext)
        if (current.deepseekApiKey == sanitized) return
        val updated = current.copy(deepseekApiKey = sanitized)
        cachedManualKeys = updated
        saveManualToPrefs(appContext, updated)
        publishStatus(loadFromPrefsIfNeeded(appContext), updated, lastError = null)
        DclLogRecorder.log("Assistant", "Manual DeepSeek key updated: present=${sanitized.isNotEmpty()}")
    }

    fun getManualYandexKey(context: Context): String =
        loadManualFromPrefsIfNeeded(context.applicationContext).yandexApiKey

    fun setManualYandexKey(context: Context, key: String) {
        val appContext = context.applicationContext
        val sanitized = key.trim()
        val current = loadManualFromPrefsIfNeeded(appContext)
        if (current.yandexApiKey == sanitized) return
        val updated = current.copy(yandexApiKey = sanitized)
        cachedManualKeys = updated
        saveManualToPrefs(appContext, updated)
        publishStatus(loadFromPrefsIfNeeded(appContext), updated, lastError = null)
        DclLogRecorder.log("Assistant", "Manual Yandex key updated: present=${sanitized.isNotEmpty()}")
    }

    fun isUsingManualDeepSeekKey(context: Context): Boolean =
        getManualDeepSeekKey(context).isNotBlank()

    fun isUsingManualYandexKey(context: Context): Boolean =
        getManualYandexKey(context).isNotBlank()

    fun refreshStatusFromCache(context: Context) {
        val appContext = context.applicationContext
        val cloud = loadFromPrefsIfNeeded(appContext)
        val manual = loadManualFromPrefsIfNeeded(appContext)
        publishStatus(cloud, manual, lastError = _status.value.lastError)
    }

    suspend fun getDeepSeekKey(
        context: Context,
        forceRefresh: Boolean = false,
    ): String? {
        val appContext = context.applicationContext
        val manual = loadManualFromPrefsIfNeeded(appContext).deepseekApiKey
        if (manual.isNotBlank()) return manual
        val cloud = ensureKeys(appContext, forceRefresh).deepseekApiKey
        return resolveEffectiveKey(manual, cloud).takeIf { it.isNotBlank() }
    }

    suspend fun getYandexKey(
        context: Context,
        forceRefresh: Boolean = false,
    ): String? {
        val appContext = context.applicationContext
        val manual = loadManualFromPrefsIfNeeded(appContext).yandexApiKey
        if (manual.isNotBlank()) return manual
        val cloud = ensureKeys(appContext, forceRefresh).yandexApiKey
        return resolveEffectiveKey(manual, cloud).takeIf { it.isNotBlank() }
    }

    suspend fun refresh(context: Context): Boolean {
        val appContext = context.applicationContext
        val cloud = ensureKeys(appContext, forceRefresh = true)
        val manual = loadManualFromPrefsIfNeeded(appContext)
        return resolveEffectiveKey(manual.deepseekApiKey, cloud.deepseekApiKey).isNotBlank() ||
            resolveEffectiveKey(manual.yandexApiKey, cloud.yandexApiKey).isNotBlank()
    }

    internal fun resolveEffectiveKey(manualKey: String, cloudKey: String): String {
        val manual = manualKey.trim()
        return manual.ifEmpty { cloudKey.trim() }
    }

    private suspend fun ensureKeys(
        appContext: Context,
        forceRefresh: Boolean,
    ): AssistantCloudKeysData = mutex.withLock {
        val local = loadFromPrefsIfNeeded(appContext)
        val manual = loadManualFromPrefsIfNeeded(appContext)
        val now = System.currentTimeMillis()
        val hasAnyLocal = local.deepseekApiKey.isNotBlank() || local.yandexApiKey.isNotBlank()
        val cacheFresh = hasAnyLocal && cachedAtMs > 0L && (now - cachedAtMs) < CACHE_TTL_MS

        if (!forceRefresh && cacheFresh) {
            return@withLock local
        }
        if (!isNetworkAvailable(appContext)) {
            val hasEffectiveBoth =
                resolveEffectiveKey(manual.deepseekApiKey, local.deepseekApiKey).isNotBlank() &&
                    resolveEffectiveKey(manual.yandexApiKey, local.yandexApiKey).isNotBlank()
            if (!hasAnyLocal && !hasEffectiveBoth) {
                publishStatus(local, manual, lastError = "Нет интернета для загрузки ключей")
            }
            return@withLock local
        }

        _status.update { it.copy(isLoading = true, lastError = null) }
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val raw = mailRuClient.fetchText(DEFAULT_KEYS_MAILRU_URL, DEFAULT_KEYS_FILE_NAME)
                parseKeysText(raw)
                    ?: throw IllegalStateException("Файл $DEFAULT_KEYS_FILE_NAME не содержит корректных ключей")
            }
        }
        fetched.fold(
            onSuccess = { parsed ->
                val merged = AssistantCloudKeysData(
                    deepseekApiKey = parsed.deepseekApiKey.ifBlank { local.deepseekApiKey },
                    yandexApiKey = parsed.yandexApiKey.ifBlank { local.yandexApiKey },
                )
                saveToPrefs(appContext, merged, now)
                cachedKeys = merged
                cachedAtMs = now
                publishStatus(merged, manual, lastError = null, isLoading = false)
                DclLogRecorder.log(
                    "Assistant",
                    "Cloud keys loaded: deepseek=${merged.deepseekApiKey.isNotBlank()} " +
                        "yandex=${merged.yandexApiKey.isNotBlank()}",
                )
                merged
            },
            onFailure = { error ->
                val msg = error.message ?: error.javaClass.simpleName
                Log.w(TAG, "Failed to load cloud keys: $msg")
                DclLogRecorder.log("Assistant", "Cloud keys load failed: $msg")
                publishStatus(local, manual, lastError = msg, isLoading = false)
                local
            },
        )
    }

    private fun publishStatus(
        cloud: AssistantCloudKeysData,
        manual: AssistantCloudKeysData,
        lastError: String?,
        isLoading: Boolean = false,
    ) {
        val hasManualDeepSeek = manual.deepseekApiKey.isNotBlank()
        val hasManualYandex = manual.yandexApiKey.isNotBlank()
        _status.value = AssistantCloudKeysStatus(
            hasDeepSeekKey = resolveEffectiveKey(manual.deepseekApiKey, cloud.deepseekApiKey).isNotBlank(),
            hasYandexKey = resolveEffectiveKey(manual.yandexApiKey, cloud.yandexApiKey).isNotBlank(),
            hasManualDeepSeekKey = hasManualDeepSeek,
            hasManualYandexKey = hasManualYandex,
            isLoading = isLoading,
            lastError = lastError,
        )
    }

    internal fun parseKeysText(raw: String): AssistantCloudKeysData? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase()
        if (lower.startsWith("<!doctype") || lower.startsWith("<html") || lower.contains("<body")) {
            return null
        }

        val lines = trimmed
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("//") }
            .toList()
        if (lines.isEmpty()) return null

        var deepseek = ""
        var yandex = ""
        val positional = mutableListOf<String>()

        for (line in lines) {
            val sepIdx = line.indexOfAny(charArrayOf('=', ':'))
            if (sepIdx > 0) {
                val label = line.substring(0, sepIdx).trim().lowercase()
                val value = sanitizeKeyToken(line.substring(sepIdx + 1))
                if (value.isNotEmpty()) {
                    when {
                        label.contains("deepseek") -> deepseek = value
                        label.contains("yandex") || label.contains("speechkit") -> yandex = value
                        else -> positional.add(value)
                    }
                    continue
                }
            }
            val token = sanitizeKeyToken(line)
            if (token.isNotEmpty()) {
                positional.add(token)
            }
        }

        if (deepseek.isEmpty()) {
            deepseek = positional.firstOrNull().orEmpty()
        }
        if (yandex.isEmpty()) {
            yandex = positional.firstOrNull { it != deepseek }.orEmpty()
        }

        if (deepseek.isEmpty() && yandex.isEmpty()) return null
        return AssistantCloudKeysData(
            deepseekApiKey = deepseek,
            yandexApiKey = yandex,
        )
    }

    private fun sanitizeKeyToken(raw: String): String {
        val token = raw.trim().trim('"', '\'', '`')
        if (token.length < MIN_KEY_LENGTH) return ""
        if (token.any { it.isWhitespace() || it == '<' || it == '>' }) return ""
        return token
    }

    private fun loadFromPrefsIfNeeded(appContext: Context): AssistantCloudKeysData {
        cachedKeys?.let { return it }
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val loaded = AssistantCloudKeysData(
            deepseekApiKey = prefs.getString(KEY_DEEPSEEK, null)?.trim().orEmpty(),
            yandexApiKey = prefs.getString(KEY_YANDEX, null)?.trim().orEmpty(),
        )
        cachedKeys = loaded
        cachedAtMs = prefs.getLong(KEY_UPDATED_AT_MS, 0L)
        return loaded
    }

    private fun loadManualFromPrefsIfNeeded(appContext: Context): AssistantCloudKeysData {
        cachedManualKeys?.let { return it }
        val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val loaded = AssistantCloudKeysData(
            deepseekApiKey = prefs.getString(KEY_MANUAL_DEEPSEEK, null)?.trim().orEmpty(),
            yandexApiKey = prefs.getString(KEY_MANUAL_YANDEX, null)?.trim().orEmpty(),
        )
        cachedManualKeys = loaded
        return loaded
    }

    private fun saveToPrefs(appContext: Context, keys: AssistantCloudKeysData, updatedAtMs: Long) {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DEEPSEEK, keys.deepseekApiKey)
            .putString(KEY_YANDEX, keys.yandexApiKey)
            .putLong(KEY_UPDATED_AT_MS, updatedAtMs)
            .apply()
    }

    private fun saveManualToPrefs(appContext: Context, manual: AssistantCloudKeysData) {
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MANUAL_DEEPSEEK, manual.deepseekApiKey)
            .putString(KEY_MANUAL_YANDEX, manual.yandexApiKey)
            .apply()
    }
}
