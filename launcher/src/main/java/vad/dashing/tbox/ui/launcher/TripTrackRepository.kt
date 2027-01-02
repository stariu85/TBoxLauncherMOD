package vad.dashing.tbox.ui.launcher

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder

internal const val TRIP_TRACK_SAMPLE_INTERVAL_MS = 30_000L
internal const val TRIP_TRACK_INITIAL_FIX_RETRY_MS = 5_000L
internal const val TRIP_TRACK_BASE_SCALE_DP_PER_KM = 30f
internal const val TRIP_TRACK_EDGE_PADDING_DP = 6f
internal const val TRIP_TRACK_SPEED_GREEN_THRESHOLD_KMH = 60f
internal const val TRIP_TRACK_SPEED_YELLOW_THRESHOLD_KMH = 20f
internal const val TRIP_TRACK_DIR_NAME = "DCLtracks"

internal data class TripTrackPoint(
    val lat: Double,
    val lon: Double,
    val speedKmh: Float,
    val timestampMs: Long,
    val altitudeMeters: Double? = null,
)

internal data class TripTrackStats(
    val distanceKm: Double,
    val minSpeedKmh: Float?,
    val maxSpeedKmh: Float?,
    val elevationDeltaMeters: Double?,
)

internal enum class TripTrackSpeedColorCategory {
    RED,
    YELLOW,
    GREEN,
}

internal data class TripTrackCanvasPoint(
    val x: Float,
    val y: Float,
    val speedKmh: Float,
    val speedCategory: TripTrackSpeedColorCategory,
)

internal data class TripTrackProjection(
    val points: List<TripTrackCanvasPoint>,
    val scalePxPerKm: Float,
    val originX: Float,
    val originY: Float,
    val isScaledDown: Boolean,
)

internal fun isValidTrackCoordinate(lat: Double, lon: Double): Boolean =
    lat.isFinite() &&
        lon.isFinite() &&
        lat in -90.0..90.0 &&
        lon in -180.0..180.0 &&
        (kotlin.math.abs(lat) > 0.001 || kotlin.math.abs(lon) > 0.001)

internal const val TRIP_TRACK_COLOR_RED_ARGB: Int = 0xFFEF4444.toInt()
internal const val TRIP_TRACK_COLOR_YELLOW_ARGB: Int = 0xFFEAB308.toInt()
internal const val TRIP_TRACK_COLOR_GREEN_ARGB: Int = 0xFF22C55E.toInt()

internal fun resolveTrackSegmentSpeedColorCategory(speedKmh: Float): TripTrackSpeedColorCategory {
    val safeSpeed = if (speedKmh.isFinite() && speedKmh >= 0f) speedKmh else 0f
    return when {
        safeSpeed > TRIP_TRACK_SPEED_GREEN_THRESHOLD_KMH -> TripTrackSpeedColorCategory.GREEN
        safeSpeed >= TRIP_TRACK_SPEED_YELLOW_THRESHOLD_KMH -> TripTrackSpeedColorCategory.YELLOW
        else -> TripTrackSpeedColorCategory.RED
    }
}

/**
 * Smoothly interpolates the track color by speed:
 * - <= 20 km/h: pure red (`#EF4444`)
 * - 20..40 km/h: smooth red -> yellow (`#EAB308`)
 * - 40..60 km/h: smooth yellow -> green (`#22C55E`)
 * - >= 60 km/h: pure green (`#22C55E`)
 */
internal fun resolveTrackSpeedColorArgb(speedKmh: Float): Int {
    val safeSpeed = if (speedKmh.isFinite() && speedKmh >= 0f) speedKmh else 0f
    val midSpeed = (TRIP_TRACK_SPEED_YELLOW_THRESHOLD_KMH + TRIP_TRACK_SPEED_GREEN_THRESHOLD_KMH) / 2f
    return when {
        safeSpeed <= TRIP_TRACK_SPEED_YELLOW_THRESHOLD_KMH -> TRIP_TRACK_COLOR_RED_ARGB
        safeSpeed <= midSpeed -> {
            val t = (safeSpeed - TRIP_TRACK_SPEED_YELLOW_THRESHOLD_KMH) /
                (midSpeed - TRIP_TRACK_SPEED_YELLOW_THRESHOLD_KMH)
            lerpArgb(TRIP_TRACK_COLOR_RED_ARGB, TRIP_TRACK_COLOR_YELLOW_ARGB, t)
        }
        safeSpeed < TRIP_TRACK_SPEED_GREEN_THRESHOLD_KMH -> {
            val t = (safeSpeed - midSpeed) /
                (TRIP_TRACK_SPEED_GREEN_THRESHOLD_KMH - midSpeed)
            lerpArgb(TRIP_TRACK_COLOR_YELLOW_ARGB, TRIP_TRACK_COLOR_GREEN_ARGB, t)
        }
        else -> TRIP_TRACK_COLOR_GREEN_ARGB
    }
}

private fun lerpArgb(from: Int, to: Int, fraction: Float): Int {
    val t = fraction.coerceIn(0f, 1f)
    val a = ((from ushr 24) and 0xFF) + (((to ushr 24) and 0xFF) - ((from ushr 24) and 0xFF)) * t
    val r = ((from ushr 16) and 0xFF) + (((to ushr 16) and 0xFF) - ((from ushr 16) and 0xFF)) * t
    val g = ((from ushr 8) and 0xFF) + (((to ushr 8) and 0xFF) - ((from ushr 8) and 0xFF)) * t
    val b = (from and 0xFF) + ((to and 0xFF) - (from and 0xFF)) * t
    return (a.toInt().coerceIn(0, 255) shl 24) or
        (r.toInt().coerceIn(0, 255) shl 16) or
        (g.toInt().coerceIn(0, 255) shl 8) or
        b.toInt().coerceIn(0, 255)
}

/**
 * Projects GPS points onto a north-up canvas:
 * - Start point starts at the center of the canvas.
 * - Initial scale is 30 dp per 1 km (`baseScalePxPerKm`).
 * - Once any point comes within 6 dp (`edgePaddingPx`) of an edge, the start point shifts
 *   away from the center until it would also approach 6 dp of the opposite edge.
 * - When the full track extent exceeds the padded canvas size, the scale decreases
 *   proportionally so the entire route always stays visible inside the padding.
 */
internal fun projectTripTrackPoints(
    points: List<TripTrackPoint>,
    widthPx: Float,
    heightPx: Float,
    density: Float,
    baseScaleDpPerKm: Float = TRIP_TRACK_BASE_SCALE_DP_PER_KM,
    edgePaddingDp: Float = TRIP_TRACK_EDGE_PADDING_DP,
): TripTrackProjection {
    val safeW = if (widthPx.isFinite() && widthPx > 0f) widthPx else 1f
    val safeH = if (heightPx.isFinite() && heightPx > 0f) heightPx else 1f
    val safeDensity = if (density.isFinite() && density > 0f) density else 1f
    val centerX = safeW / 2f
    val centerY = safeH / 2f
    val baseScale = baseScaleDpPerKm * safeDensity
    if (points.isEmpty()) {
        return TripTrackProjection(
            points = emptyList(),
            scalePxPerKm = baseScale,
            originX = centerX,
            originY = centerY,
            isScaledDown = false,
        )
    }

    val paddingPx = (edgePaddingDp * safeDensity)
        .coerceIn(0f, (min(safeW, safeH) / 2f) - 0.5f)
        .coerceAtLeast(0f)

    val start = points.first()
    val cosLat = cos(Math.toRadians(start.lat)).coerceAtLeast(0.01)
    val localXKm = DoubleArray(points.size)
    val localYKm = DoubleArray(points.size)

    var minXKm = 0.0
    var maxXKm = 0.0
    var minYKm = 0.0
    var maxYKm = 0.0

    for (i in points.indices) {
        val p = points[i]
        val xKm = (p.lon - start.lon) * 111.320 * cosLat
        // North is always up on canvas (-Y).
        val yKm = -(p.lat - start.lat) * 110.574
        localXKm[i] = xKm
        localYKm[i] = yKm
        if (xKm < minXKm) minXKm = xKm
        if (xKm > maxXKm) maxXKm = xKm
        if (yKm < minYKm) minYKm = yKm
        if (yKm > maxYKm) maxYKm = yKm
    }

    val availW = (safeW - 2f * paddingPx).coerceAtLeast(1f)
    val availH = (safeH - 2f * paddingPx).coerceAtLeast(1f)
    val spanXKm = maxXKm - minXKm
    val spanYKm = maxYKm - minYKm

    val fitScaleX = if (spanXKm > 1e-6) (availW / spanXKm).toFloat() else baseScale
    val fitScaleY = if (spanYKm > 1e-6) (availH / spanYKm).toFloat() else baseScale
    val scale = min(baseScale, min(fitScaleX, fitScaleY))
    val isScaledDown = scale < baseScale - 1e-3f

    val minOriginX = paddingPx - (minXKm * scale).toFloat()
    val maxOriginX = (safeW - paddingPx) - (maxXKm * scale).toFloat()
    val originX = if (minOriginX <= maxOriginX) {
        centerX.coerceIn(minOriginX, maxOriginX)
    } else {
        (minOriginX + maxOriginX) / 2f
    }

    val minOriginY = paddingPx - (minYKm * scale).toFloat()
    val maxOriginY = (safeH - paddingPx) - (maxYKm * scale).toFloat()
    val originY = if (minOriginY <= maxOriginY) {
        centerY.coerceIn(minOriginY, maxOriginY)
    } else {
        (minOriginY + maxOriginY) / 2f
    }

    val projected = ArrayList<TripTrackCanvasPoint>(points.size)
    for (i in points.indices) {
        projected.add(
            TripTrackCanvasPoint(
                x = originX + (localXKm[i] * scale).toFloat(),
                y = originY + (localYKm[i] * scale).toFloat(),
                speedKmh = points[i].speedKmh,
                speedCategory = resolveTrackSegmentSpeedColorCategory(points[i].speedKmh),
            ),
        )
    }

    return TripTrackProjection(
        points = projected,
        scalePxPerKm = scale,
        originX = originX,
        originY = originY,
        isScaledDown = isScaledDown,
    )
}

internal fun computeTripTrackDistanceKm(points: List<TripTrackPoint>): Double {
    if (points.size < 2) return 0.0
    var totalKm = 0.0
    for (i in 1 until points.size) {
        totalKm += haversineKm(
            lat1 = points[i - 1].lat,
            lon1 = points[i - 1].lon,
            lat2 = points[i].lat,
            lon2 = points[i].lon,
        )
    }
    return totalKm
}

internal fun computeTripTrackStats(points: List<TripTrackPoint>): TripTrackStats {
    if (points.isEmpty()) {
        return TripTrackStats(
            distanceKm = 0.0,
            minSpeedKmh = null,
            maxSpeedKmh = null,
            elevationDeltaMeters = null,
        )
    }
    var minSpeed = Float.POSITIVE_INFINITY
    var maxSpeed = Float.NEGATIVE_INFINITY
    var minAlt = Double.POSITIVE_INFINITY
    var maxAlt = Double.NEGATIVE_INFINITY
    var altCount = 0

    for (p in points) {
        val speed = if (p.speedKmh.isFinite() && p.speedKmh >= 0f) p.speedKmh else 0f
        if (speed < minSpeed) minSpeed = speed
        if (speed > maxSpeed) maxSpeed = speed
        val alt = p.altitudeMeters
        if (alt != null && alt.isFinite()) {
            if (alt < minAlt) minAlt = alt
            if (alt > maxAlt) maxAlt = alt
            altCount++
        }
    }

    return TripTrackStats(
        distanceKm = computeTripTrackDistanceKm(points),
        minSpeedKmh = if (minSpeed.isFinite()) minSpeed else null,
        maxSpeedKmh = if (maxSpeed.isFinite()) maxSpeed else null,
        elevationDeltaMeters = if (altCount >= 2) (maxAlt - minAlt).coerceAtLeast(0.0) else null,
    )
}

internal fun formatTripTrackDuration(durationSeconds: Long): String {
    val safeSec = durationSeconds.coerceAtLeast(0L)
    val hours = safeSec / 3600L
    val minutes = (safeSec % 3600L) / 60L
    val seconds = safeSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val earthRadiusKm = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val rLat1 = Math.toRadians(lat1)
    val rLat2 = Math.toRadians(lat2)
    val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
        cos(rLat1) * cos(rLat2) * sin(dLon / 2.0) * sin(dLon / 2.0)
    val c = 2.0 * asin(min(1.0, sqrt(max(0.0, a))))
    return earthRadiusKm * c
}

internal fun buildTripTrackFileName(startTimestampMs: Long): String {
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(startTimestampMs))
    return "dcl_track_$stamp.gpx"
}

internal fun buildTripTrackGpx(points: List<TripTrackPoint>): String {
    val isoFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }
    val distanceKm = computeTripTrackDistanceKm(points)
    return buildString(capacity = 256 + points.size * 128) {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<gpx version=\"1.1\" creator=\"TBoxLauncher\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        append("  <trk>\n")
        val titleTime = points.firstOrNull()?.let { isoFormat.format(Date(it.timestampMs)) } ?: ""
        append("    <name>DCL Track ").append(titleTime).append("</name>\n")
        append("    <desc>").append(String.format(Locale.US, "%.2f km, %d points", distanceKm, points.size)).append("</desc>\n")
        append("    <trkseg>\n")
        points.forEach { p ->
            val latStr = String.format(Locale.US, "%.6f", p.lat)
            val lonStr = String.format(Locale.US, "%.6f", p.lon)
            val speedMs = (p.speedKmh.coerceAtLeast(0f) / 3.6f)
            val speedMsStr = String.format(Locale.US, "%.2f", speedMs)
            val speedKmhStr = String.format(Locale.US, "%.1f", p.speedKmh.coerceAtLeast(0f))
            append("      <trkpt lat=\"").append(latStr).append("\" lon=\"").append(lonStr).append("\">\n")
            val alt = p.altitudeMeters
            if (alt != null && alt.isFinite()) {
                append("        <ele>").append(String.format(Locale.US, "%.1f", alt)).append("</ele>\n")
            }
            append("        <time>").append(isoFormat.format(Date(p.timestampMs))).append("</time>\n")
            append("        <speed>").append(speedMsStr).append("</speed>\n")
            append("        <extensions><speed_kmh>").append(speedKmhStr).append("</speed_kmh></extensions>\n")
            append("      </trkpt>\n")
        }
        append("    </trkseg>\n")
        append("  </trk>\n")
        append("</gpx>\n")
    }
}

internal object TripTrackRepository {
    private const val TAG = "TripTrackRepository"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var samplerJob: Job? = null

    private val _points = MutableStateFlow<List<TripTrackPoint>>(emptyList())
    val points: StateFlow<List<TripTrackPoint>> = _points.asStateFlow()

    fun start(context: Context) {
        val appCtx = context.applicationContext
        if (CanDataRepository.isEngineRunning() && hasPlacedTripTrackWidget(appCtx)) {
            startSamplingLocked(appCtx, resetExisting = false)
        }
    }

    fun ensureSamplingIfActive(context: Context) {
        val appCtx = context.applicationContext
        if (!hasPlacedTripTrackWidget(appCtx)) return
        if (CanDataRepository.isEngineRunning()) {
            startSamplingLocked(appCtx, resetExisting = false)
        } else if (_points.value.isEmpty()) {
            scope.launch {
                captureSample(appCtx)
            }
        }
    }

    fun onEngineStarted(context: Context) {
        val appCtx = context.applicationContext
        if (!hasPlacedTripTrackWidget(appCtx)) {
            clearPoints()
            stopSampling()
            return
        }
        startSamplingLocked(appCtx, resetExisting = true)
    }

    fun onEngineStopped(context: Context) {
        val appCtx = context.applicationContext
        stopSampling()
        if (!hasPlacedTripTrackWidget(appCtx)) return
        val shouldSave = LauncherCustomWidgetStore.getTripTrackSaveOnTripEnd(appCtx)
        scope.launch {
            captureSample(appCtx, forceAppendOnStop = true)
            val snapshot = _points.value
            if (shouldSave && snapshot.size >= 2) {
                saveTrackToDownloads(appCtx, snapshot)
            }
        }
    }

    fun clearPoints() {
        synchronized(lock) {
            _points.value = emptyList()
        }
    }

    private fun startSamplingLocked(appCtx: Context, resetExisting: Boolean) {
        synchronized(lock) {
            if (resetExisting) {
                _points.value = emptyList()
            }
            if (samplerJob?.isActive == true) {
                if (resetExisting) {
                    scope.launch { captureSample(appCtx) }
                }
                return
            }
            samplerJob = scope.launch {
                while (isActive) {
                    if (!CanDataRepository.isEngineRunning() || !hasPlacedTripTrackWidget(appCtx)) {
                        break
                    }
                    val captured = captureSample(appCtx)
                    val waitMs = if (_points.value.isEmpty() && !captured) {
                        TRIP_TRACK_INITIAL_FIX_RETRY_MS
                    } else {
                        TRIP_TRACK_SAMPLE_INTERVAL_MS
                    }
                    delay(waitMs)
                }
            }
        }
    }

    private fun stopSampling() {
        synchronized(lock) {
            samplerJob?.cancel()
            samplerJob = null
        }
    }

    private fun captureSample(context: Context, forceAppendOnStop: Boolean = false): Boolean {
        val fix = resolveLiveGpsFix(context) ?: return false
        val lat = fix.lat
        val lon = fix.lon
        if (!isValidTrackCoordinate(lat, lon)) return false
        val speedKmh = (CanDataRepository.carSpeedAccurate.value ?: CanDataRepository.carSpeed.value ?: 0f)
            .let { if (it.isFinite() && it >= 0f) it else 0f }
        val nowMs = System.currentTimeMillis()
        val point = TripTrackPoint(
            lat = lat,
            lon = lon,
            speedKmh = speedKmh,
            timestampMs = nowMs,
            altitudeMeters = fix.altitudeMeters,
        )
        synchronized(lock) {
            val current = _points.value
            if (forceAppendOnStop && current.isNotEmpty()) {
                val last = current.last()
                val samePlace = kotlin.math.abs(last.lat - lat) < 1e-6 &&
                    kotlin.math.abs(last.lon - lon) < 1e-6
                if (samePlace && nowMs - last.timestampMs < 2_000L) {
                    return true
                }
            }
            _points.value = current + point
        }
        return true
    }

    internal fun hasPlacedTripTrackWidget(context: Context): Boolean {
        val onDesktop = LauncherHomeStore.loadAllPagesItems(context)
            .any { it is LauncherHomeItem.CustomWidget && it.widgetId == BUILTIN_TRIP_TRACK_WIDGET_ID }
        if (onDesktop) return true
        val shadeActionKey = LauncherCustomWidgetStore.topShadeActionKeyForWidget(BUILTIN_TRIP_TRACK_WIDGET_ID)
        return LauncherTopShadeConfigStore.getTiles(context)
            .any { it.type == TopShadeTileType.CUSTOM_WIDGET && it.actionKey == shadeActionKey }
    }

    @Suppress("DEPRECATION")
    private fun saveTrackToDownloads(
        context: Context,
        points: List<TripTrackPoint>,
    ): String? {
        val startMs = points.first().timestampMs
        val fileName = buildTripTrackFileName(startMs)
        val gpxBytes = buildTripTrackGpx(points).toByteArray(Charsets.UTF_8)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val savedViaMediaStore = runCatching {
                val resolver = context.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/gpx+xml")
                    put(
                        MediaStore.Downloads.RELATIVE_PATH,
                        "${Environment.DIRECTORY_DOWNLOADS}/$TRIP_TRACK_DIR_NAME",
                    )
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@runCatching null
                val wrote = runCatching {
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(gpxBytes)
                        out.flush()
                    } ?: error("openOutputStream returned null")
                }.isSuccess
                if (!wrote) {
                    runCatching { resolver.delete(uri, null, null) }
                    return@runCatching null
                }
                val complete = ContentValues().apply {
                    put(MediaStore.Downloads.IS_PENDING, 0)
                }
                resolver.update(uri, complete, null, null)
                "${Environment.DIRECTORY_DOWNLOADS}/$TRIP_TRACK_DIR_NAME/$fileName"
            }.onFailure { err ->
                Log.w(TAG, "MediaStore save failed for $fileName: ${err.message}")
            }.getOrNull()
            if (savedViaMediaStore != null) {
                DclLogRecorder.log("TripTrack", "Track saved: $savedViaMediaStore (${points.size} pts, ${gpxBytes.size}B)")
                return savedViaMediaStore
            }
        }

        return runCatching {
            val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            val targetDir = File(downloadsDir, TRIP_TRACK_DIR_NAME)
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                error("Cannot create directory ${targetDir.absolutePath}")
            }
            var targetFile = File(targetDir, fileName)
            var suffix = 1
            while (targetFile.exists()) {
                val baseName = fileName.removeSuffix(".gpx")
                targetFile = File(targetDir, "${baseName}_$suffix.gpx")
                suffix++
            }
            targetFile.writeBytes(gpxBytes)
            runCatching {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(targetFile.absolutePath),
                    arrayOf("application/gpx+xml"),
                    null,
                )
            }
            DclLogRecorder.log("TripTrack", "Track saved: ${targetFile.absolutePath} (${points.size} pts, ${gpxBytes.size}B)")
            targetFile.absolutePath
        }.onFailure { err ->
            Log.w(TAG, "Direct save failed for $fileName: ${err.message}")
            DclLogRecorder.log("TripTrack", "Track save failed: ${err.message ?: err.javaClass.simpleName}")
        }.getOrNull()
    }
}
