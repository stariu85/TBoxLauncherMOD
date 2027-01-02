package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlin.math.roundToInt
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.R

private fun speedToTrackColor(speedKmh: Float): Color =
    Color(resolveTrackSpeedColorArgb(speedKmh))

private val PreviewSampleTrackPoints: List<TripTrackPoint> = listOf(
    TripTrackPoint(55.7500, 37.6100, 10f, 0L, altitudeMeters = 148.0),
    TripTrackPoint(55.7525, 37.6120, 15f, 30_000L, altitudeMeters = 154.0),
    TripTrackPoint(55.7560, 37.6175, 35f, 60_000L, altitudeMeters = 169.0),
    TripTrackPoint(55.7580, 37.6260, 52f, 90_000L, altitudeMeters = 182.0),
    TripTrackPoint(55.7565, 37.6370, 74f, 120_000L, altitudeMeters = 175.0),
    TripTrackPoint(55.7535, 37.6460, 82f, 150_000L, altitudeMeters = 160.0),
    TripTrackPoint(55.7485, 37.6480, 48f, 180_000L, altitudeMeters = 141.0),
    TripTrackPoint(55.7460, 37.6435, 12f, 210_000L, altitudeMeters = 145.0),
)

@Composable
internal fun LauncherStandardTripTrackWidget(
    surface: CustomWidgetRenderSurface,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val recordedPoints by TripTrackRepository.points.collectAsStateWithLifecycle()
    val tripDurationSec by CanDataRepository.localTripDurationSeconds.collectAsStateWithLifecycle()

    LaunchedEffect(surface) {
        if (surface != CustomWidgetRenderSurface.PREVIEW) {
            TripTrackRepository.ensureSamplingIfActive(context)
        }
    }

    val isPreviewPlaceholder = surface == CustomWidgetRenderSurface.PREVIEW && recordedPoints.isEmpty()
    val displayPoints = if (isPreviewPlaceholder) PreviewSampleTrackPoints else recordedPoints
    val stats = remember(displayPoints) { computeTripTrackStats(displayPoints) }
    val displayDurationSec = remember(tripDurationSec, displayPoints, isPreviewPlaceholder) {
        if (isPreviewPlaceholder) {
            ((displayPoints.last().timestampMs - displayPoints.first().timestampMs) / 1000L).coerceAtLeast(0L)
        } else {
            tripDurationSec ?: if (displayPoints.size >= 2) {
                ((displayPoints.last().timestampMs - displayPoints.first().timestampMs) / 1000L).coerceAtLeast(0L)
            } else {
                0L
            }
        }
    }

    val gridColor = if (isDark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.08f)
    val labelPrimary = if (isDark) Color.White.copy(alpha = 0.90f) else Color(0xFF111827)
    val labelSecondary = if (isDark) Color.White.copy(alpha = 0.62f) else Color(0xFF4B5563)
    val markerOutline = if (isDark) Color(0xFF0F172A) else Color.White
    val badgeBg = if (isDark) Color.Black.copy(alpha = 0.42f) else Color.White.copy(alpha = 0.72f)
    val kmUnit = stringResource(R.string.unit_km)
    val kmhUnit = stringResource(R.string.unit_kmh)
    val meterUnit = stringResource(R.string.unit_meter)

    Box(modifier = modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            val cx = w / 2f
            val cy = h / 2f
            val crossStroke = 1.dp.toPx()
            drawLine(
                color = gridColor,
                start = Offset(0f, cy),
                end = Offset(w, cy),
                strokeWidth = crossStroke,
            )
            drawLine(
                color = gridColor,
                start = Offset(cx, 0f),
                end = Offset(cx, h),
                strokeWidth = crossStroke,
            )

            if (displayPoints.isEmpty()) {
                val r = 4.dp.toPx()
                drawCircle(
                    color = labelSecondary.copy(alpha = 0.35f),
                    radius = r * 1.9f,
                    center = Offset(cx, cy),
                )
                drawCircle(
                    color = labelSecondary,
                    radius = r,
                    center = Offset(cx, cy),
                )
                return@Canvas
            }

            val projection = projectTripTrackPoints(
                points = displayPoints,
                widthPx = w,
                heightPx = h,
                density = density,
            )
            val projected = projection.points
            val strokePx = 3.5.dp.toPx()

            for (i in 1 until projected.size) {
                val prev = projected[i - 1]
                val curr = projected[i]
                val startOffset = Offset(prev.x, prev.y)
                val endOffset = Offset(curr.x, curr.y)
                val startColor = speedToTrackColor(prev.speedKmh)
                val endColor = speedToTrackColor(curr.speedKmh)
                val dx = endOffset.x - startOffset.x
                val dy = endOffset.y - startOffset.y
                if (dx * dx + dy * dy > 0.25f) {
                    val brush = Brush.linearGradient(
                        colors = listOf(startColor, endColor),
                        start = startOffset,
                        end = endOffset,
                    )
                    drawLine(
                        brush = brush,
                        start = startOffset,
                        end = endOffset,
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round,
                    )
                } else {
                    drawLine(
                        color = endColor,
                        start = startOffset,
                        end = endOffset,
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round,
                    )
                }
            }

            // Start point marker
            val startPt = projected.first()
            drawCircle(
                color = markerOutline,
                radius = 4.5.dp.toPx(),
                center = Offset(startPt.x, startPt.y),
            )
            drawCircle(
                color = if (isDark) Color.White else Color(0xFF1F2937),
                radius = 2.8.dp.toPx(),
                center = Offset(startPt.x, startPt.y),
            )

            // Current / last point marker
            if (projected.size >= 2) {
                val lastPt = projected.last()
                val lastColor = speedToTrackColor(lastPt.speedKmh)
                drawCircle(
                    color = lastColor.copy(alpha = 0.28f),
                    radius = 8.5.dp.toPx(),
                    center = Offset(lastPt.x, lastPt.y),
                )
                drawCircle(
                    color = markerOutline,
                    radius = 5.2.dp.toPx(),
                    center = Offset(lastPt.x, lastPt.y),
                )
                drawCircle(
                    color = lastColor,
                    radius = 3.5.dp.toPx(),
                    center = Offset(lastPt.x, lastPt.y),
                )
            }
        }

        // North indicator (north is always up)
        Text(
            text = stringResource(R.string.widget_trip_track_north_short),
            color = labelSecondary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 4.dp),
        )

        // Top-left: Vmin / Vmax stacked badge
        val vMinText = stats.minSpeedKmh?.let { "${it.roundToInt()} $kmhUnit" } ?: "--"
        val vMaxText = stats.maxSpeedKmh?.let { "${it.roundToInt()} $kmhUnit" } ?: "--"
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(badgeBg)
                .padding(horizontal = 6.dp, vertical = 3.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Text(
                text = "Vmin= $vMinText",
                color = labelPrimary,
                fontSize = 9.5.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = "Vmax= $vMaxText",
                color = labelPrimary,
                fontSize = 9.5.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        // Top-right: Trip duration timer
        Text(
            text = formatTripTrackDuration(displayDurationSec),
            color = labelPrimary,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(6.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(badgeBg)
                .padding(horizontal = 6.dp, vertical = 3.dp),
        )

        if (displayPoints.isEmpty()) {
            Text(
                text = stringResource(R.string.widget_trip_track_waiting_gps),
                color = labelSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp),
            )
        } else {
            // Bottom-left: total distance
            Text(
                text = String.format(Locale.US, "%.1f %s", stats.distanceKm, kmUnit),
                color = labelPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(badgeBg)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            )
        }

        // Bottom-right: elevation difference (HΔ)
        val elevText = stats.elevationDeltaMeters?.let { "${it.roundToInt()} $meterUnit" } ?: "--"
        Text(
            text = "HΔ= $elevText",
            color = labelPrimary,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(badgeBg)
                .padding(horizontal = 6.dp, vertical = 3.dp),
        )
    }
}
