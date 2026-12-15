package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.mbcan.MbCanSignal

class CustomWidgetModelTest {

    @Test
    fun appWidgetKindIsExcludedFromTopShadeWhileOtherKindsAreSupported() {
        val telemetry = CustomWidgetSpec(id = "t", name = "Telemetry", kind = CustomWidgetKind.TELEMETRY)
        val controls = CustomWidgetSpec(id = "c", name = "Controls", kind = CustomWidgetKind.CONTROLS)
        val hybrid = CustomWidgetSpec(id = "h", name = "Hybrid", kind = CustomWidgetKind.HYBRID)
        val appWidget = CustomWidgetSpec(
            id = "a",
            name = "External",
            kind = CustomWidgetKind.APP_WIDGET,
            appWidgetId = 42,
        )

        assertTrue(telemetry.supportsTopShade())
        assertTrue(controls.supportsTopShade())
        assertTrue(hybrid.supportsTopShade())
        assertFalse(appWidget.supportsTopShade())
    }

    @Test
    fun metricCatalogKeysAreUniqueAndCoverAllCategories() {
        val metrics = CustomWidgetMetricCatalog.metrics
        assertEquals(metrics.size, metrics.map { it.key }.toSet().size)
        assertTrue(metrics.size >= 55)
        CustomWidgetMetricCategory.entries.forEach { category ->
            assertTrue(
                "Category $category should contain at least one metric",
                metrics.any { it.category == category },
            )
        }
        // Key trip stats metrics exist
        assertTrue(CustomWidgetMetricCatalog.find("trip_auto_moving_avg_speed") != null)
        assertTrue(CustomWidgetMetricCatalog.find("trip_auto_idle_fuel") != null)
        assertTrue(CustomWidgetMetricCatalog.find("trip_auto_max_gearbox_temp") != null)
        assertTrue(CustomWidgetMetricCatalog.find("trip_b_fuel_consumed") != null)
    }

    @Test
    fun templatesBuildValidSpecsAndPassNormalization() {
        assertEquals(8, CustomWidgetTemplates.all.size)
        CustomWidgetTemplates.all.forEachIndexed { index, tpl ->
            val raw = tpl.build("id_$index", "Name $index", 1_000L)
            val normalized = normalizeCustomWidgetSpec(raw)
            assertEquals(raw.internalCols, normalized.internalCols)
            assertEquals(raw.internalRows, normalized.internalRows)
            assertTrue(raw.blocks.isNotEmpty())
            assertTrue(raw.supportsTopShade())
        }
    }

    @Test
    fun seatControlTemplateContainsDriverPassengerSeatsAndSixMemorySlots() {
        val tpl = CustomWidgetTemplates.all.first { it.templateId == "seat_control" }
        val spec = normalizeCustomWidgetSpec(tpl.build("seat_1", "Seat Control", 1_000L))

        assertEquals(CustomWidgetKind.CONTROLS, spec.kind)
        assertEquals(6, spec.internalCols)
        assertEquals(2, spec.internalRows)
        assertEquals(8, spec.blocks.size)

        val driverBlock = spec.blocks[0]
        val passengerBlock = spec.blocks[1]
        assertEquals("seat_adjust", driverBlock.key)
        assertEquals(3, driverBlock.colSpan)
        assertTrue(isSeatAdjustBlock(driverBlock))
        assertEquals("passenger_seat_adjust", passengerBlock.key)
        assertEquals(3, passengerBlock.colSpan)
        assertTrue(isSeatAdjustBlock(passengerBlock))

        val memoryBlocks = spec.blocks.drop(2)
        assertEquals(6, memoryBlocks.size)
        memoryBlocks.forEachIndexed { index, block ->
            assertEquals(CustomWidgetBlockType.ACTION, block.type)
            assertEquals("seat_memory_${index + 1}", block.key)
            assertEquals(1, block.colSpan)
            assertFalse(isSeatAdjustBlock(block))
        }

        assertEquals(3.2f, resolveWidgetRowWeight(listOf(driverBlock, passengerBlock)), 0.001f)
        assertEquals(1.0f, resolveWidgetRowWeight(memoryBlocks), 0.001f)
    }

    @Test
    fun resolveWidgetSeatWidthFitsTighterDimensionAndNeverDropsBelowMinimum() {
        val aspect = SEAT_VIEW_WIDTH / SEAT_VIEW_HEIGHT
        val heightBound = resolveWidgetSeatWidthDp(maxWidthDp = 300f, maxHeightDp = 150f, labelReserveDp = 17f)
        assertEquals((150f - 10f - 17f) * aspect, heightBound, 0.01f)

        val widthBound = resolveWidgetSeatWidthDp(maxWidthDp = 100f, maxHeightDp = 240f, labelReserveDp = 17f)
        assertEquals(100f - 12f, widthBound, 0.01f)

        val minBound = resolveWidgetSeatWidthDp(maxWidthDp = 10f, maxHeightDp = 10f, labelReserveDp = 17f)
        assertEquals(24f, minBound, 0.01f)
    }

    @Test
    fun normalizeClampsGridSpansAppearanceAndBlockColSpans() {
        val dirty = CustomWidgetSpec(
            id = "dirty",
            name = "Dirty",
            kind = CustomWidgetKind.HYBRID,
            defaultSpanX = 99,
            defaultSpanY = 0,
            internalCols = 10,
            internalRows = -2,
            cornerRadiusDp = 100,
            paddingDp = 0,
            fontScale = 3.0f,
            iconScale = 0.1f,
            blocks = listOf(
                CustomWidgetBlockSpec("b1", CustomWidgetBlockType.METRIC, "speed", colSpan = 99),
            ),
        )

        val normalized = normalizeCustomWidgetSpec(dirty)
        assertEquals(12, normalized.defaultSpanX)
        assertEquals(1, normalized.defaultSpanY)
        assertEquals(6, normalized.internalCols)
        assertEquals(1, normalized.internalRows)
        assertEquals(32, normalized.cornerRadiusDp)
        assertEquals(2, normalized.paddingDp)
        assertEquals(1.8f, normalized.fontScale, 0.001f)
        assertEquals(0.6f, normalized.iconScale, 0.001f)
        assertEquals(6, normalized.blocks.single().colSpan)
    }

    @Test
    fun collectRequiredCanSignalsAggregatesMetricActionAndMacroSignals() {
        val spec = CustomWidgetSpec(
            id = "sig",
            name = "Signals",
            kind = CustomWidgetKind.HYBRID,
            blocks = listOf(
                CustomWidgetBlockSpec("m1", CustomWidgetBlockType.METRIC, "speed"),
                CustomWidgetBlockSpec("m2", CustomWidgetBlockType.METRIC, "engine_temp"),
                CustomWidgetBlockSpec("a1", CustomWidgetBlockType.ACTION, "steering_heat"),
                CustomWidgetBlockSpec(
                    id = "mac",
                    type = CustomWidgetBlockType.MACRO,
                    key = "macro",
                    macroActions = listOf("bsd", "ngp"),
                ),
            ),
        )

        val signals = collectRequiredCanSignalsForWidget(spec)
        assertTrue(MbCanSignal.CarSpeed in signals)
        assertTrue(MbCanSignal.EngineTemperature in signals)
        assertTrue(MbCanSignal.SteeringWheelHeat in signals)
        assertTrue(MbCanSignal.CarSettingsVehicleParams in signals)
        assertTrue(MbCanSignal.TjaIca in signals)

        val appWidgetSignals = collectRequiredCanSignalsForWidget(
            spec.copy(kind = CustomWidgetKind.APP_WIDGET),
        )
        assertTrue(appWidgetSignals.isEmpty())
    }

    @Test
    fun clampAppWidgetScaleHandlesBoundsNonFiniteAndRounding() {
        assertEquals(1.0f, clampAppWidgetScale(Float.NaN), 0.001f)
        assertEquals(1.0f, clampAppWidgetScale(Float.POSITIVE_INFINITY), 0.001f)
        assertEquals(APP_WIDGET_SCALE_MIN, clampAppWidgetScale(0.1f), 0.001f)
        assertEquals(APP_WIDGET_SCALE_MAX, clampAppWidgetScale(5.0f), 0.001f)
        assertEquals(1.35f, clampAppWidgetScale(1.352f), 0.001f)

        val normalized = normalizeCustomWidgetSpec(
            CustomWidgetSpec(
                id = "aw",
                name = "Music",
                kind = CustomWidgetKind.APP_WIDGET,
                appWidgetId = 7,
                appWidgetScale = 3.2f,
            ),
        )
        assertEquals(APP_WIDGET_SCALE_MAX, normalized.appWidgetScale, 0.001f)
    }
}
