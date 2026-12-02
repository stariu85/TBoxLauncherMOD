package vad.dashing.tbox.update

import android.content.Context
import android.content.Intent
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import vad.dashing.tbox.PackagePresenceCache
import vad.dashing.tbox.SharedHttpClient

object DclInstallManager {
    const val PACKAGE_NAME = "vad.dashing.dclinstall"
    private const val TAG = "DclInstallManager"
    private const val LAUNCH_ACTIVITY = "vad.dashing.dclinstall.InstallActivity"
    private const val APK_FILE_NAME = "DclInstall.apk"
    private const val APK_URL =
        "https://raw.githubusercontent.com/volgunov-ad/TBox/preRelease/tools/dcl_install/DclInstall.apk"

    private val client: OkHttpClient = SharedHttpClient.client.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun isInstalled(context: Context, forceRefresh: Boolean = false): Boolean =
        PackagePresenceCache.isInstalled(
            context = context.applicationContext,
            packageName = PACKAGE_NAME,
            forceRefresh = forceRefresh,
        )

    fun open(context: Context): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(PACKAGE_NAME)
            ?: Intent().setClassName(PACKAGE_NAME, LAUNCH_ACTIVITY)
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launchIntent)
            true
        }.onFailure { error ->
            Log.e(TAG, "Failed to open DCLinstall", error)
        }.getOrDefault(false)
    }

    suspend fun downloadAndInstall(context: Context) {
        val appContext = context.applicationContext
        val apkFile = File(appContext.cacheDir, APK_FILE_NAME)
        withContext(Dispatchers.IO) {
            downloadApk(appContext, apkFile)
        }
        withContext(Dispatchers.Main) {
            ApkInstaller.install(appContext, apkFile)
        }
        PackagePresenceCache.invalidate(PACKAGE_NAME)
    }

    private suspend fun downloadApk(context: Context, destination: File) {
        val request = Request.Builder()
            .url(APK_URL)
            .header("User-Agent", "TBoxLauncher")
            .get()
            .build()
        val coroutineContext = currentCoroutineContext()
        val call = client.newCall(request)
        val cancelHandle = coroutineContext.job.invokeOnCompletion { cause ->
            if (cause is CancellationException) {
                call.cancel()
            }
        }
        val tempFile = File(destination.parentFile, "${destination.name}.part")
        var completed = false
        try {
            coroutineContext.ensureActive()
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("DCLinstall download failed: HTTP ${response.code}")
                }
                val body = response.body ?: throw IOException("DCLinstall download body is empty")
                tempFile.outputStream().use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            coroutineContext.ensureActive()
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                        }
                    }
                }
            }
            coroutineContext.ensureActive()
            if (!ApkVerifier.verifyPackageName(context, tempFile, PACKAGE_NAME)) {
                throw IOException("Downloaded APK is not DCLinstall")
            }
            if (destination.exists() && !destination.delete()) {
                throw IOException("Failed to replace cached DCLinstall APK")
            }
            if (!tempFile.renameTo(destination)) {
                throw IOException("Failed to finalize DCLinstall download")
            }
            completed = true
        } catch (error: IOException) {
            if (!coroutineContext.isActive) {
                throw CancellationException("DCLinstall download canceled", error)
            }
            throw error
        } finally {
            if (!completed) {
                tempFile.delete()
            }
            cancelHandle.dispose()
        }
    }
}
