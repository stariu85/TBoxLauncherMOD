package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

class TripTrackTest {
    @Test
    fun builtinTripTrackWidgetIsBuiltInAndNonDeletable() {
        val spec = buildBuiltinTripTrackWidgetSpec(localizedName = "Трек", saveTrackOnTripEnd = true)
        assertEquals(BUILTIN_TRIP_TRACK_WIDGET_ID, spec.id)
        assertEquals(CustomWidgetKind.TRIP_TRACK, spec.kind)
        assertTrue(spec.isBuiltIn())
        assertFalse(spec.isDeletable())
        assertFalse(spec.isDuplicatable())
        assertTrue(spec.saveTrackOnTripEnd)
        assertTrue(spec.supportsTopShade())
        assertFalse(spec.kind.isStandardDesktopBuiltIn())
        assertTrue(collectRequiredCanSignalsForWidget(spec).isEmpty())
    }

    @Test
    fun speedColorCategoryMatchesThresholds() {
        assertEquals(TripTrackSpeedColorCategory.RED, resolveTrackSegmentSpeedColorCategory(0f))
        assertEquals(TripTrackSpeedColorCategory.RED, resolveTrackSegmentSpeedColorCategory(12.5f))
        assertEquals(TripTrackSpeedColorCategory.RED, resolveTrackSegmentSpeedColorCategory(19.99f))
        assertEquals(TripTrackSpeedColorCategory.YELLOW, resolveTrackSegmentSpeedColorCategory(20f))
        assertEquals(TripTrackSpeedColorCategory.YELLOW, resolveTrackSegmentSpeedColorCategory(45f))
        assertEquals(TripTrackSpeedColorCategory.YELLOW, resolveTrackSegmentSpeedColorCategory(60f))
        assertEquals(TripTrackSpeedColorCategory.GREEN, resolveTrackSegmentSpeedColorCategory(60.1f))
        assertEquals(TripTrackSpeedColorCategory.GREEN, resolveTrackSegmentSpeedColorCategory(110f))
        assertEquals(TripTrackSpeedColorCategory.RED, resolveTrackSegmentSpeedColorCategory(Float.NaN))
        assertEquals(TripTrackSpeedColorCategory.RED, resolveTrackSegmentSpeedColorCategory(-5f))
    }

    @Test
    fun smoothSpeedColorInterpolatesBetweenRedYellowAndGreen() {
        assertEquals(TRIP_TRACK_COLOR_RED_ARGB, resolveTrackSpeedColorArgb(0f))
        assertEquals(TRIP_TRACK_COLOR_RED_ARGB, resolveTrackSpeedColorArgb(20f))
        assertEquals(TRIP_TRACK_COLOR_YELLOW_ARGB, resolveTrackSpeedColorArgb(40f))
        assertEquals(TRIP_TRACK_COLOR_GREEN_ARGB, resolveTrackSpeedColorArgb(60f))
        assertEquals(TRIP_TRACK_COLOR_GREEN_ARGB, resolveTrackSpeedColorArgb(110f))

        // Midpoints are smoothly blended between neighboring anchors
        val orange = resolveTrackSpeedColorArgb(30f)
        val orangeR = (orange ushr 16) and 0xFF
        val orangeG = (orange ushr 8) and 0xFF
        assertTrue(orangeR in 230..240)
        assertTrue(orangeG in 115..135)

        val lime = resolveTrackSpeedColorArgb(50f)
        val limeR = (lime ushr 16) and 0xFF
        val limeG = (lime ushr 8) and 0xFF
        assertTrue(limeR in 120..145)
        assertTrue(limeG in 180..195)
    }

    @Test
    fun northIsAlwaysUpAndStartPointBeginsInCenter() {
        val startLat = 55.75
        val startLon = 37.62
        val dLat1Km = 1.0 / 110.574
        val dLon1Km = 1.0 / (111.320 * cos(Math.toRadians(startLat)))

        val points = listOf(
            TripTrackPoint(startLat, startLon, 0f, 0L),
            TripTrackPoint(startLat + dLat1Km, startLon, 40f, 30_000L), // 1 km north
            TripTrackPoint(startLat + dLat1Km, startLon + dLon1Km, 75f, 60_000L), // 1 km east
        )
        // Large canvas: 300dp x 300dp at density 2.0 => 600x600 px, 1 km = 60 px
        val projection = projectTripTrackPoints(points, widthPx = 600f, heightPx = 600f, density = 2f)

        assertFalse(projection.isScaledDown)
        assertEquals(60f, projection.scalePxPerKm, 0.01f)
        // Start stays in the exact center (300, 300)
        assertEquals(300f, projection.points[0].x, 0.01f)
        assertEquals(300f, projection.points[0].y, 0.01f)
        // North moves UP (-Y) by 60 px
        assertEquals(300f, projection.points[1].x, 0.1f)
        assertEquals(240f, projection.points[1].y, 0.1f)
        // East moves RIGHT (+X) by 60 px
        assertEquals(360f, projection.points[2].x, 0.1f)
        assertEquals(240f, projection.points[2].y, 0.1f)
    }

    @Test
    fun startShiftsWhenPointApproachesEdgeMarginThenScalesDownWhenSpanExceedsCanvas() {
        val startLat = 55.75
        val startLon = 37.62
        val dLon1Km = 1.0 / (111.320 * cos(Math.toRadians(startLat)))

        // Canvas: 100dp x 100dp at density 1.0 => 100x100 px, padding = 6px, usable width = 88px.
        // Initial scale = 30px/km. Half usable width from center = 44px (~1.466 km).
        // Case 1: 2 km east -> span 60px <= 88px, so NO scaling, start shifts left so end hits x=94.
        val shiftPoints = listOf(
            TripTrackPoint(startLat, startLon, 10f, 0L),
            TripTrackPoint(startLat, startLon + 2.0 * dLon1Km, 50f, 30_000L),
        )
        val shiftProj = projectTripTrackPoints(shiftPoints, widthPx = 100f, heightPx = 100f, density = 1f)
        assertFalse(shiftProj.isScaledDown)
        assertEquals(30f, shiftProj.scalePxPerKm, 0.01f)
        assertEquals(34f, shiftProj.points[0].x, 0.15f)
        assertEquals(94f, shiftProj.points[1].x, 0.15f)

        // Case 2: 4 km east -> span 120px > 88px, so scale shrinks to 22px/km, start pinned at x=6, end at x=94.
        val scalePoints = listOf(
            TripTrackPoint(startLat, startLon, 10f, 0L),
            TripTrackPoint(startLat, startLon + 4.0 * dLon1Km, 80f, 30_000L),
        )
        val scaleProj = projectTripTrackPoints(scalePoints, widthPx = 100f, heightPx = 100f, density = 1f)
        assertTrue(scaleProj.isScaledDown)
        assertEquals(22f, scaleProj.scalePxPerKm, 0.1f)
        assertEquals(6f, scaleProj.points[0].x, 0.15f)
        assertEquals(94f, scaleProj.points[1].x, 0.15f)
    }

    @Test
    fun buildsValidGpxAndFileName() {
        val points = listOf(
            TripTrackPoint(55.751244, 37.618423, 18.0f, 1_700_000_000_000L, altitudeMeters = 152.3),
            TripTrackPoint(55.760000, 37.620000, 65.5f, 1_700_000_030_000L, altitudeMeters = 194.8),
        )
        val gpx = buildTripTrackGpx(points)
        assertTrue(gpx.contains("<gpx version=\"1.1\""))
        assertTrue(gpx.contains("<trkpt lat=\"55.751244\" lon=\"37.618423\">"))
        assertTrue(gpx.contains("<ele>152.3</ele>"))
        assertTrue(gpx.contains("<trkpt lat=\"55.760000\" lon=\"37.620000\">"))
        assertTrue(gpx.contains("<ele>194.8</ele>"))
        assertTrue(gpx.contains("<speed_kmh>18.0</speed_kmh>"))
        assertTrue(gpx.contains("<speed_kmh>65.5</speed_kmh>"))
        assertTrue(gpx.contains("</gpx>"))

        val fileName = buildTripTrackFileName(1_700_000_000_000L)
        assertTrue(fileName.startsWith("dcl_track_"))
        assertTrue(fileName.endsWith(".gpx"))
    }

    @Test
    fun computesStatsAndFormatsDuration() {
        val emptyStats = computeTripTrackStats(emptyList())
        assertEquals(0.0, emptyStats.distanceKm, 0.001)
        assertEquals(null, emptyStats.minSpeedKmh)
        assertEquals(null, emptyStats.maxSpeedKmh)
        assertEquals(null, emptyStats.elevationDeltaMeters)

        val singleAltPoints = listOf(
            TripTrackPoint(55.75, 37.62, 12f, 0L, altitudeMeters = 150.0),
            TripTrackPoint(55.76, 37.62, 74f, 60_000L, altitudeMeters = null),
        )
        val singleAltStats = computeTripTrackStats(singleAltPoints)
        assertEquals(12f, singleAltStats.minSpeedKmh!!, 0.01f)
        assertEquals(74f, singleAltStats.maxSpeedKmh!!, 0.01f)
        assertEquals(null, singleAltStats.elevationDeltaMeters)

        val fullPoints = listOf(
            TripTrackPoint(55.75, 37.62, 10f, 0L, altitudeMeters = 148.0),
            TripTrackPoint(55.755, 37.625, 82f, 30_000L, altitudeMeters = 182.0),
            TripTrackPoint(55.76, 37.63, 25f, 60_000L, altitudeMeters = 141.0),
        )
        val fullStats = computeTripTrackStats(fullPoints)
        assertEquals(10f, fullStats.minSpeedKmh!!, 0.01f)
        assertEquals(82f, fullStats.maxSpeedKmh!!, 0.01f)
        assertEquals(41.0, fullStats.elevationDeltaMeters!!, 0.01)

        assertEquals("00:00", formatTripTrackDuration(0L))
        assertEquals("03:30", formatTripTrackDuration(210L))
        assertEquals("1:05:42", formatTripTrackDuration(3942L))
    }
}
