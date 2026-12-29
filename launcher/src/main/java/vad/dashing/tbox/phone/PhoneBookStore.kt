package vad.dashing.tbox.phone

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Persistent local cache for the Bluetooth phone book and call log snapshot.
 * Stored as a JSON file in `filesDir` (separate from quick-dial presets).
 */
internal object PhoneBookStore {
    private const val TAG = "PhoneBookStore"
    private const val CACHE_FILE_NAME = "bt_phone_book_cache.json"

    private val lock = Any()
    @Volatile
    private var loaded = false

    private val _snapshot = MutableStateFlow<PhoneBookSnapshot?>(null)
    val snapshotFlow: StateFlow<PhoneBookSnapshot?> = _snapshot.asStateFlow()

    suspend fun ensureLoaded(context: Context): PhoneBookSnapshot? {
        if (loaded) return _snapshot.value
        return withContext(Dispatchers.IO) {
            synchronized(lock) {
                if (loaded) return@synchronized _snapshot.value
                val file = cacheFile(context)
                val parsed = if (file.exists()) {
                    runCatching {
                        PhoneBookLogic.decodeSnapshotJson(file.readText(Charsets.UTF_8))
                    }.onFailure { err ->
                        Log.w(TAG, "Failed to read phone book cache", err)
                    }.getOrNull()
                } else {
                    null
                }
                _snapshot.value = parsed
                loaded = true
                parsed
            }
        }
    }

    suspend fun save(context: Context, snapshot: PhoneBookSnapshot) {
        withContext(Dispatchers.IO) {
            val encoded = PhoneBookLogic.encodeSnapshotJson(snapshot)
            synchronized(lock) {
                val dest = cacheFile(context)
                val tmp = File(dest.parentFile, "${dest.name}.tmp")
                runCatching {
                    dest.parentFile?.mkdirs()
                    FileOutputStream(tmp).use { it.write(encoded.toByteArray(Charsets.UTF_8)) }
                    if (!tmp.renameTo(dest)) {
                        dest.writeText(encoded, Charsets.UTF_8)
                        tmp.delete()
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Failed to write phone book cache", err)
                    runCatching { tmp.delete() }
                }
                _snapshot.value = snapshot
                loaded = true
            }
        }
    }

    suspend fun clear(context: Context) {
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val file = cacheFile(context)
                runCatching {
                    if (file.exists()) {
                        file.delete()
                    }
                }.onFailure { err ->
                    Log.w(TAG, "Failed to clear phone book cache", err)
                }
                _snapshot.value = null
                loaded = true
            }
        }
    }

    private fun cacheFile(context: Context): File =
        File(context.applicationContext.filesDir, CACHE_FILE_NAME)
}
