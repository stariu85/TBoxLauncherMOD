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
    fun builtinMediaPlayerWidgetIsReadOnlyUndeletable3x2AndSupportsTopShade() {
        val media = buildBuiltinMediaPlayerWidgetSpec("Media player")

        assertEquals(BUILTIN_MEDIA_PLAYER_WIDGET_ID, media.id)
        assertEquals(CustomWidgetKind.MEDIA_PLAYER, media.kind)
        assertEquals(3, media.defaultSpanX)
        assertEquals(2, media.defaultSpanY)
        assertTrue(media.isBuiltIn())
        assertTrue(media.isEditable())
        assertFalse(media.isDeletable())
        assertFalse(media.isDuplicatable())
        assertTrue(media.supportsTopShade())
        assertTrue(collectRequiredCanSignalsForWidget(media).isEmpty())

        assertEquals(1.0f, mediaPlayerPercentToScale(0), 0.001f)
        assertEquals(1.5f, mediaPlayerPercentToScale(50), 0.001f)
        assertEquals(2.0f, mediaPlayerPercentToScale(100), 0.001f)
        assertEquals(2.0f, mediaPlayerPercentToScale(150), 0.001f)
        assertEquals(1.0f, mediaPlayerPercentToScale(-20), 0.001f)
        assertEquals(0, mediaPlayerScaleToPercent(1.0f))
        assertEquals(50, mediaPlayerScaleToPercent(1.5f))
        assertEquals(100, mediaPlayerScaleToPercent(2.0f))
        assertEquals(0, mediaPlayerScaleToPercent(Float.NaN))

        val normalizedMedia = normalizeCustomWidgetSpec(
            buildBuiltinMediaPlayerWidgetSpec("Media player", textScale = 2.0f, controlsScale = 2.0f),
        )
        assertEquals(2.0f, normalizedMedia.fontScale, 0.001f)
        assertEquals(2.0f, normalizedMedia.iconScale, 0.001f)

        val normal = CustomWidgetSpec(id = "cw_1", name = "Trip", kind = CustomWidgetKind.TELEMETRY)
        assertFalse(normal.isBuiltIn())
        assertTrue(normal.isEditable())
        assertTrue(normal.isDeletable())
        assertTrue(normal.isDuplicatable())
    }

    @Test
    fun builtinStandardDesktopWidgetsHaveExpectedDefaultsAndSizeConstraints() {
        val vehicleStatus = buildBuiltinVehicleStatusWidgetSpec("Vehicle status")
        val odometer = buildBuiltinOdometerWidgetSpec("Odometer")
        val fuel = buildBuiltinFuelWidgetSpec("Fuel")
        val temperature = buildBuiltinTemperatureWidgetSpec("Temperature")
        val settings = buildBuiltinSettingsWidgetSpec("Settings")

        val all = listOf(vehicleStatus, odometer, fuel, temperature, settings)
        all.forEach { spec ->
            assertTrue(spec.isBuiltIn())
            assertTrue(spec.isEditable())
            assertFalse(spec.isDeletable())
            assertFalse(spec.isDuplicatable())
            assertTrue(spec.kind.isStandardDesktopBuiltIn())
            assertTrue(spec.supportsTopShade())
            assertEquals(1.0f, spec.fontScale, 0.001f)
        }

        assertEquals(1, vehicleStatus.defaultSpanX)
        assertEquals(1, vehicleStatus.defaultSpanY)
        assertEquals(listOf(1 to 1, 2 to 1), vehicleStatus.sizeConstraint().allowedSizes)
        assertTrue(vehicleStatus.sizeConstraint().canResizeHorizontal())
        assertFalse(vehicleStatus.sizeConstraint().canResizeVertical())

        listOf(odometer, fuel, temperature).forEach { metric ->
            assertEquals(3, metric.defaultSpanX)
            assertEquals(1, metric.defaultSpanY)
            assertEquals(2, metric.sizeConstraint().minSpanX)
            assertEquals(1, metric.sizeConstraint().minSpanY)
            assertEquals(1, metric.sizeConstraint().maxSpanY)
            assertTrue(metric.sizeConstraint().canResizeHorizontal())
            assertFalse(metric.sizeConstraint().canResizeVertical())
        }

        assertEquals(3, settings.defaultSpanX)
        assertEquals(1, settings.defaultSpanY)
        assertEquals(null, settings.sizeConstraint().allowedSizes)
        assertEquals(1, settings.sizeConstraint().minSpanX)
        assertEquals(1, settings.sizeConstraint().minSpanY)
        assertTrue(settings.sizeConstraint().canResizeHorizontal())
        assertTrue(settings.sizeConstraint().canResizeVertical())

        assertEquals(0.6f, clampStandardWidgetTextScale(0.1f), 0.001f)
        assertEquals(2.0f, clampStandardWidgetTextScale(5.0f), 0.001f)
        assertEquals(1.0f, clampStandardWidgetTextScale(Float.NaN), 0.001f)
        assertEquals(1.35f, clampStandardWidgetTextScale(1.352f), 0.001f)
    }

    @Test
    fun resolveConstrainedWidgetResizeSpanEnforcesStandardWidgetRules() {
        val vehicleStatus = buildBuiltinVehicleStatusWidgetSpec("Vehicle status")
        assertEquals(
            2 to 1,
            resolveConstrainedWidgetResizeSpan(
                spec = vehicleStatus,
                currentSpanX = 1,
                currentSpanY = 1,
                desiredSpanX = 4,
                desiredSpanY = 3,
                maxAvailableSpanX = 8,
                maxAvailableSpanY = 8,
                axis = WidgetResizeAxis.HORIZONTAL,
            ),
        )
        assertEquals(
            1 to 1,
            resolveConstrainedWidgetResizeSpan(
                spec = vehicleStatus,
                currentSpanX = 2,
                currentSpanY = 1,
                desiredSpanX = 1,
                desiredSpanY = 1,
                maxAvailableSpanX = 8,
                maxAvailableSpanY = 8,
                axis = WidgetResizeAxis.HORIZONTAL,
            ),
        )

        val odometer = buildBuiltinOdometerWidgetSpec("Odometer")
        assertEquals(
            2 to 1,
            resolveConstrainedWidgetResizeSpan(
                spec = odometer,
                currentSpanX = 3,
                currentSpanY = 1,
                desiredSpanX = 1,
                desiredSpanY = 2,
                maxAvailableSpanX = 8,
                maxAvailableSpanY = 8,
                axis = WidgetResizeAxis.HORIZONTAL,
            ),
        )

        val settings = buildBuiltinSettingsWidgetSpec("Settings")
        // Settings widget is freely resizable in both axes
        assertEquals(
            2 to 1,
            resolveConstrainedWidgetResizeSpan(
                spec = settings,
                currentSpanX = 3,
                currentSpanY = 1,
                desiredSpanX = 2,
                desiredSpanY = 1,
                maxAvailableSpanX = 8,
                maxAvailableSpanY = 8,
                axis = WidgetResizeAxis.HORIZONTAL,
            ),
        )
        assertEquals(
            4 to 2,
            resolveConstrainedWidgetResizeSpan(
                spec = settings,
                currentSpanX = 3,
                currentSpanY = 1,
                desiredSpanX = 4,
                desiredSpanY = 2,
                maxAvailableSpanX = 8,
                maxAvailableSpanY = 8,
                axis = WidgetResizeAxis.BOTH,
            ),
        )
        assertEquals(
            1 to 4,
            resolveConstrainedWidgetResizeSpan(
                spec = settings,
                currentSpanX = 1,
                currentSpanY = 2,
                desiredSpanX = 1,
                desiredSpanY = 4,
                maxAvailableSpanX = 8,
                maxAvailableSpanY = 8,
                axis = WidgetResizeAxis.VERTICAL,
            ),
        )
    }

    @Test
    fun resolveCornerSafeHorizontalPaddingShiftsTextAwayFromLargeCorners() {
        assertEquals(
            10f,
            resolveCornerSafeHorizontalPaddingDp(
                cornerRadiusDp = 4f,
                baseHorizontalPaddingDp = 10f,
                verticalPaddingDp = 6f,
                maxHeightDp = 120f,
            ),
            0.001f,
        )
        assertEquals(
            10f,
            resolveCornerSafeHorizontalPaddingDp(
                cornerRadiusDp = 16f,
                baseHorizontalPaddingDp = 10f,
                verticalPaddingDp = 6f,
                maxHeightDp = 120f,
            ),
            0.001f,
        )
        val largeCornerPad = resolveCornerSafeHorizontalPaddingDp(
            cornerRadiusDp = 60f,
            baseHorizontalPaddingDp = 10f,
            verticalPaddingDp = 6f,
            maxHeightDp = 180f,
        )
        assertTrue("Expected large corner padding > 30dp, got $largeCornerPad", largeCornerPad > 30f)

        val pillCornerPad = resolveCornerSafeHorizontalPaddingDp(
            cornerRadiusDp = 60f,
            baseHorizontalPaddingDp = 10f,
            verticalPaddingDp = 6f,
            maxHeightDp = 70f,
        )
        assertTrue("Expected pill corner padding > 15dp, got $pillCornerPad", pillCornerPad > 15f)
        assertTrue("Pill padding should be clamped by height/2", pillCornerPad < largeCornerPad)
    }

    @Test
    fun customWidgetInnerCornerRadiiFollowTheInterfaceRadius() {
        val default = resolveCustomWidgetCornerRadii(16f)
        assertEquals(16f, default.outer, 0.001f)
        assertEquals(12f, default.block, 0.001f)
        assertEquals(8f, default.compactBlock, 0.001f)

        val large = resolveCustomWidgetCornerRadii(30f)
        assertEquals(30f, large.outer, 0.001f)
        assertEquals(19f, large.block, 0.001f)
        assertEquals(15f, large.compactBlock, 0.001f)

        val small = resolveCustomWidgetCornerRadii(4f)
        assertEquals(4f, small.outer, 0.001f)
        assertEquals(0f, small.block, 0.001f)
        assertEquals(0f, small.compactBlock, 0.001f)

        // Top shade radii may exceed the interface range and are clamped like ADAS buttons.
        assertEquals(19f, resolveCustomWidgetCornerRadii(80f).block, 0.001f)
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
        assertEquals(10, CustomWidgetTemplates.all.size)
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
    fun camdCameraTemplateHasExpectedDefaultsAndIsDeletable() {
        val tpl = CustomWidgetTemplates.all.first { it.templateId == "camd_camera" }
        val spec = normalizeCustomWidgetSpec(tpl.build("cam_1", "Camera", 1_000L))

        assertEquals(CustomWidgetKind.CAMD_CAMERA, spec.kind)
        assertFalse(spec.isBuiltIn())
        assertTrue(spec.isEditable())
        assertTrue(spec.isDeletable())
        assertTrue(spec.isDuplicatable())
        assertTrue(spec.supportsTopShade())
        assertEquals("", spec.camdPreset)
        assertTrue(spec.camdShowVideoButton)
        assertTrue(spec.camdShowPhotoButton)
        assertEquals(5, spec.camdVideoDurationMinutes)
        assertEquals(1, normalizeCustomWidgetSpec(spec.copy(camdVideoDurationMinutes = -5)).camdVideoDurationMinutes)
        assertEquals(31, normalizeCustomWidgetSpec(spec.copy(camdVideoDurationMinutes = 99)).camdVideoDurationMinutes)
        assertTrue(collectRequiredCanSignalsForWidget(spec).isEmpty())
    }

    @Test
    fun tripReportTemplateIsAListWithAllScreenshotMetrics() {
        val template = CustomWidgetTemplates.all.first { it.templateId == "trip_report" }
        val spec = normalizeCustomWidgetSpec(template.build("trip_report_id", "Trip report", 1_000L))

        assertEquals(CustomWidgetKind.LIST, spec.kind)
        assertEquals(1, spec.internalCols)
        assertEquals(21, spec.blocks.size)
        assertEquals(21, spec.blocks.map { it.key }.toSet().size)
        assertTrue(spec.blocks.all { it.type == CustomWidgetBlockType.METRIC })
        assertTrue(spec.blocks.all { it.key in TRIP_REPORT_METRIC_KEYS })
        assertFalse(spec.showHeader)
        assertTrue(LauncherTripReportExport.isTripReportWidget(spec))
        assertFalse(
            LauncherTripReportExport.isTripReportWidget(
                spec.copy(kind = CustomWidgetKind.TELEMETRY),
            ),
        )
    }

    @Test
    fun listWidgetNormalizationKeepsOnlyDataBlocksWithoutButtonStyles() {
        val raw = CustomWidgetSpec(
            id = "list",
            name = "List",
            kind = CustomWidgetKind.LIST,
            internalCols = 2,
            blocks = listOf(
                CustomWidgetBlockSpec(
                    id = "speed",
                    type = CustomWidgetBlockType.METRIC,
                    key = "speed",
                    colSpan = 2,
                    style = CustomWidgetBlockStyle.VALUE_LARGE,
                ),
                CustomWidgetBlockSpec(
                    id = "heating",
                    type = CustomWidgetBlockType.ACTION,
                    key = "steering_heat",
                ),
                CustomWidgetBlockSpec(
                    id = "reset",
                    type = CustomWidgetBlockType.MACRO,
                    key = "macro",
                    macroActions = listOf("bsd"),
                ),
                CustomWidgetBlockSpec(
                    id = "tpms",
                    type = CustomWidgetBlockType.TPMS_QUAD,
                    key = "tpms_quad",
                ),
                CustomWidgetBlockSpec(
                    id = "clock",
                    type = CustomWidgetBlockType.CLOCK_DATE,
                    key = "clock_date",
                    colSpan = 2,
                    style = CustomWidgetBlockStyle.COMPACT,
                ),
            ),
        )

        val normalized = normalizeCustomWidgetSpec(raw)

        assertEquals(listOf("speed", "clock"), normalized.blocks.map { it.id })
        assertTrue(normalized.blocks.all { it.colSpan == 1 })
        assertTrue(normalized.blocks.all { it.style == CustomWidgetBlockStyle.AUTO })
        assertTrue(normalized.supportsTopShade())
        assertTrue(normalized.isEditable())
        assertTrue(normalized.isDeletable())
        assertTrue(normalized.isDuplicatable())
    }

    @Test
    fun listWidgetBlocksAreAllowedOnlyForDataTypes() {
        assertTrue(CustomWidgetBlockType.METRIC.isAllowedInListWidget())
        assertTrue(CustomWidgetBlockType.CLOCK_DATE.isAllowedInListWidget())
        assertFalse(CustomWidgetBlockType.ACTION.isAllowedInListWidget())
        assertFalse(CustomWidgetBlockType.MACRO.isAllowedInListWidget())
        assertFalse(CustomWidgetBlockType.TPMS_QUAD.isAllowedInListWidget())
    }

    @Test
    fun distributeListWidgetBlocksFillsColumnsTopToBottomAndBalancesSizes() {
        val blocks = (1..5).map { index ->
            CustomWidgetBlockSpec("b$index", CustomWidgetBlockType.METRIC, "speed")
        }

        assertEquals(
            listOf(listOf("b1", "b2", "b3"), listOf("b4", "b5")),
            distributeListWidgetBlocks(blocks, 2).map { column -> column.map { it.id } },
        )
        assertEquals(
            listOf(listOf("b1"), listOf("b2"), listOf("b3"), listOf("b4"), listOf("b5")),
            distributeListWidgetBlocks(blocks, 6).map { column -> column.map { it.id } },
        )
        assertEquals(
            listOf(listOf("b1", "b2", "b3", "b4", "b5")),
            distributeListWidgetBlocks(blocks, 1).map { column -> column.map { it.id } },
        )
        assertTrue(distributeListWidgetBlocks(emptyList(), 3).isEmpty())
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
        assertEquals(GRID_COLUMNS_MAX, normalized.defaultSpanX)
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
                appWidgetDpi = 999,
            ),
        )
        assertEquals(APP_WIDGET_SCALE_MAX, normalized.appWidgetScale, 0.001f)
        assertEquals(APP_WIDGET_DPI_MAX, normalized.appWidgetDpi)
    }

    @Test
    fun clampAppWidgetDpiPreservesAutoAndClampsPositiveRange() {
        assertEquals(APP_WIDGET_DPI_AUTO, clampAppWidgetDpi(0))
        assertEquals(APP_WIDGET_DPI_AUTO, clampAppWidgetDpi(-120))
        assertEquals(APP_WIDGET_DPI_MIN, clampAppWidgetDpi(80))
        assertEquals(APP_WIDGET_DPI_MAX, clampAppWidgetDpi(720))
        assertEquals(320, clampAppWidgetDpi(320))
    }

    @Test
    fun computeAppWidgetHostLayoutScalesLogicalSizeAndDpInverseToTargetDpi() {
        val autoLayout = computeAppWidgetHostLayout(
            containerWidthPx = 400,
            containerHeightPx = 200,
            systemDensity = 1.0f,
            systemDensityDpi = 160,
            appWidgetDpi = APP_WIDGET_DPI_AUTO,
            appWidgetScale = 1.0f,
        )
        assertEquals(160, autoLayout.resolvedDpi)
        assertEquals(1.0f, autoLayout.dpiFactor, 0.001f)
        assertEquals(400, autoLayout.hostWidthPx)
        assertEquals(200, autoLayout.hostHeightPx)
        assertEquals(400, autoLayout.reportWidthDp)
        assertEquals(200, autoLayout.reportHeightDp)
        assertEquals(1.0f, autoLayout.totalScale, 0.001f)

        val doubledDpi = computeAppWidgetHostLayout(
            containerWidthPx = 400,
            containerHeightPx = 200,
            systemDensity = 1.0f,
            systemDensityDpi = 160,
            appWidgetDpi = 320,
            appWidgetScale = 1.25f,
        )
        assertEquals(320, doubledDpi.resolvedDpi)
        assertEquals(2.0f, doubledDpi.dpiFactor, 0.001f)
        assertEquals(200, doubledDpi.hostWidthPx)
        assertEquals(100, doubledDpi.hostHeightPx)
        assertEquals(200, doubledDpi.reportWidthDp)
        assertEquals(100, doubledDpi.reportHeightDp)
        assertEquals(2.5f, doubledDpi.totalScale, 0.001f)

        val reducedDpi = computeAppWidgetHostLayout(
            containerWidthPx = 300,
            containerHeightPx = 150,
            systemDensity = 1.0f,
            systemDensityDpi = 160,
            appWidgetDpi = 120,
            appWidgetScale = 1.0f,
        )
        assertEquals(120, reducedDpi.resolvedDpi)
        assertEquals(0.75f, reducedDpi.dpiFactor, 0.001f)
        assertEquals(400, reducedDpi.hostWidthPx)
        assertEquals(200, reducedDpi.hostHeightPx)
        assertEquals(400, reducedDpi.reportWidthDp)
        assertEquals(200, reducedDpi.reportHeightDp)
        assertEquals(0.75f, reducedDpi.totalScale, 0.001f)
    }

    @Test
    fun parseTripReportResetModeHandlesAllValuesAndLegacyFallback() {
        assertEquals(TripReportResetMode.MANUAL, LauncherCustomWidgetStore.parseTripReportResetMode(null))
        assertEquals(TripReportResetMode.MANUAL, LauncherCustomWidgetStore.parseTripReportResetMode(""))
        assertEquals(TripReportResetMode.MANUAL, LauncherCustomWidgetStore.parseTripReportResetMode("MANUAL"))
        assertEquals(TripReportResetMode.END_OF_DAY, LauncherCustomWidgetStore.parseTripReportResetMode("END_OF_DAY"))
        assertEquals(TripReportResetMode.END_OF_MONTH, LauncherCustomWidgetStore.parseTripReportResetMode("END_OF_MONTH"))
        assertEquals(TripReportResetMode.MANUAL, LauncherCustomWidgetStore.parseTripReportResetMode("UNKNOWN"))
        assertEquals(
            TripReportResetMode.MANUAL,
            CustomWidgetSpec(id = "cw_default", name = "Default", kind = CustomWidgetKind.LIST).tripReportResetMode,
        )
    }
}
