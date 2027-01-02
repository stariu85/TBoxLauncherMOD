package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import vad.dashing.tbox.R
import java.util.UUID

internal object LauncherCustomWidgetStore {
    internal const val PREFS_NAME = "tbox_launcher_custom_widgets"
    private const val KEY_WIDGETS_JSON = "custom_widgets_json"
    private const val KEY_BUILTIN_MEDIA_TEXT_SCALE = "builtin_media_player_text_scale"
    private const val KEY_BUILTIN_MEDIA_CONTROLS_SCALE = "builtin_media_player_controls_scale"
    private const val KEY_BUILTIN_VEHICLE_STATUS_TEXT_SCALE = "builtin_vehicle_status_text_scale"
    private const val KEY_BUILTIN_ODOMETER_TEXT_SCALE = "builtin_odometer_text_scale"
    private const val KEY_BUILTIN_FUEL_TEXT_SCALE = "builtin_fuel_text_scale"
    private const val KEY_BUILTIN_TEMPERATURE_TEXT_SCALE = "builtin_temperature_text_scale"
    private const val KEY_BUILTIN_SETTINGS_TEXT_SCALE = "builtin_settings_text_scale"
    private const val KEY_BUILTIN_TRIP_TRACK_SAVE_ON_END = "builtin_trip_track_save_on_end"

    private val _revision = MutableStateFlow(0)
    internal val revisionFlow: StateFlow<Int> = _revision

    internal fun notifyChanged() {
        _revision.value++
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun newId(): String = "cw_${UUID.randomUUID().toString().take(8)}"

    private fun standardBuiltInTextScaleKey(kind: CustomWidgetKind): String? = when (kind) {
        CustomWidgetKind.VEHICLE_STATUS -> KEY_BUILTIN_VEHICLE_STATUS_TEXT_SCALE
        CustomWidgetKind.ODOMETER -> KEY_BUILTIN_ODOMETER_TEXT_SCALE
        CustomWidgetKind.FUEL -> KEY_BUILTIN_FUEL_TEXT_SCALE
        CustomWidgetKind.TEMPERATURE -> KEY_BUILTIN_TEMPERATURE_TEXT_SCALE
        CustomWidgetKind.SETTINGS -> KEY_BUILTIN_SETTINGS_TEXT_SCALE
        else -> null
    }

    private fun buildStandardBuiltInSpec(
        context: Context,
        kind: CustomWidgetKind,
        textScale: Float,
    ): CustomWidgetSpec? = when (kind) {
        CustomWidgetKind.VEHICLE_STATUS -> buildBuiltinVehicleStatusWidgetSpec(
            localizedName = context.getString(R.string.widget_builder_builtin_vehicle_status_name),
            textScale = textScale,
        )
        CustomWidgetKind.ODOMETER -> buildBuiltinOdometerWidgetSpec(
            localizedName = context.getString(R.string.widget_builder_builtin_odometer_name),
            textScale = textScale,
        )
        CustomWidgetKind.FUEL -> buildBuiltinFuelWidgetSpec(
            localizedName = context.getString(R.string.widget_builder_builtin_fuel_name),
            textScale = textScale,
        )
        CustomWidgetKind.TEMPERATURE -> buildBuiltinTemperatureWidgetSpec(
            localizedName = context.getString(R.string.widget_builder_builtin_temperature_name),
            textScale = textScale,
        )
        CustomWidgetKind.SETTINGS -> buildBuiltinSettingsWidgetSpec(
            localizedName = context.getString(R.string.widget_builder_builtin_settings_name),
            textScale = textScale,
        )
        else -> null
    }

    private fun builtinWidgets(context: Context): List<CustomWidgetSpec> {
        val sp = prefs(context)
        val mediaTextScale = clampMediaPlayerWidgetScale(
            sp.getFloat(KEY_BUILTIN_MEDIA_TEXT_SCALE, MEDIA_PLAYER_WIDGET_SCALE_MIN),
        )
        val mediaControlsScale = clampMediaPlayerWidgetScale(
            sp.getFloat(KEY_BUILTIN_MEDIA_CONTROLS_SCALE, MEDIA_PLAYER_WIDGET_SCALE_MIN),
        )
        val vehicleStatusTextScale = clampStandardWidgetTextScale(
            sp.getFloat(KEY_BUILTIN_VEHICLE_STATUS_TEXT_SCALE, STANDARD_WIDGET_TEXT_SCALE_DEFAULT),
        )
        val odometerTextScale = clampStandardWidgetTextScale(
            sp.getFloat(KEY_BUILTIN_ODOMETER_TEXT_SCALE, STANDARD_WIDGET_TEXT_SCALE_DEFAULT),
        )
        val fuelTextScale = clampStandardWidgetTextScale(
            sp.getFloat(KEY_BUILTIN_FUEL_TEXT_SCALE, STANDARD_WIDGET_TEXT_SCALE_DEFAULT),
        )
        val temperatureTextScale = clampStandardWidgetTextScale(
            sp.getFloat(KEY_BUILTIN_TEMPERATURE_TEXT_SCALE, STANDARD_WIDGET_TEXT_SCALE_DEFAULT),
        )
        val settingsTextScale = clampStandardWidgetTextScale(
            sp.getFloat(KEY_BUILTIN_SETTINGS_TEXT_SCALE, STANDARD_WIDGET_TEXT_SCALE_DEFAULT),
        )
        val saveTrackOnTripEnd = sp.getBoolean(KEY_BUILTIN_TRIP_TRACK_SAVE_ON_END, false)
        return listOf(
            buildBuiltinMediaPlayerWidgetSpec(
                localizedName = context.getString(R.string.widget_builder_builtin_media_player_name),
                textScale = mediaTextScale,
                controlsScale = mediaControlsScale,
            ),
            buildBuiltinVehicleStatusWidgetSpec(
                localizedName = context.getString(R.string.widget_builder_builtin_vehicle_status_name),
                textScale = vehicleStatusTextScale,
            ),
            buildBuiltinOdometerWidgetSpec(
                localizedName = context.getString(R.string.widget_builder_builtin_odometer_name),
                textScale = odometerTextScale,
            ),
            buildBuiltinFuelWidgetSpec(
                localizedName = context.getString(R.string.widget_builder_builtin_fuel_name),
                textScale = fuelTextScale,
            ),
            buildBuiltinTemperatureWidgetSpec(
                localizedName = context.getString(R.string.widget_builder_builtin_temperature_name),
                textScale = temperatureTextScale,
            ),
            buildBuiltinSettingsWidgetSpec(
                localizedName = context.getString(R.string.widget_builder_builtin_settings_name),
                textScale = settingsTextScale,
            ),
            buildBuiltinTripTrackWidgetSpec(
                localizedName = context.getString(R.string.widget_builder_builtin_trip_track_name),
                saveTrackOnTripEnd = saveTrackOnTripEnd,
            ),
        )
    }

    fun getTripTrackSaveOnTripEnd(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BUILTIN_TRIP_TRACK_SAVE_ON_END, false)

    fun updateBuiltinTripTrackSaveOnTripEnd(
        context: Context,
        saveOnTripEnd: Boolean,
    ): CustomWidgetSpec {
        prefs(context).edit()
            .putBoolean(KEY_BUILTIN_TRIP_TRACK_SAVE_ON_END, saveOnTripEnd)
            .apply()
        notifyChanged()
        return buildBuiltinTripTrackWidgetSpec(
            localizedName = context.getString(R.string.widget_builder_builtin_trip_track_name),
            saveTrackOnTripEnd = saveOnTripEnd,
        )
    }

    fun updateBuiltinMediaPlayerScales(
        context: Context,
        textScale: Float,
        controlsScale: Float,
    ): CustomWidgetSpec {
        val cleanText = clampMediaPlayerWidgetScale(textScale)
        val cleanControls = clampMediaPlayerWidgetScale(controlsScale)
        prefs(context).edit()
            .putFloat(KEY_BUILTIN_MEDIA_TEXT_SCALE, cleanText)
            .putFloat(KEY_BUILTIN_MEDIA_CONTROLS_SCALE, cleanControls)
            .apply()
        notifyChanged()
        return buildBuiltinMediaPlayerWidgetSpec(
            localizedName = context.getString(R.string.widget_builder_builtin_media_player_name),
            textScale = cleanText,
            controlsScale = cleanControls,
        )
    }

    fun updateBuiltinStandardWidgetTextScale(
        context: Context,
        kind: CustomWidgetKind,
        textScale: Float,
    ): CustomWidgetSpec? {
        val key = standardBuiltInTextScaleKey(kind) ?: return null
        val cleanText = clampStandardWidgetTextScale(textScale)
        prefs(context).edit()
            .putFloat(key, cleanText)
            .apply()
        notifyChanged()
        return buildStandardBuiltInSpec(context, kind, cleanText)
    }

    fun loadWidgets(context: Context): List<CustomWidgetSpec> {
        val builtins = builtinWidgets(context)
        val raw = prefs(context).getString(KEY_WIDGETS_JSON, null)
        val userWidgets = if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            parseWidgetsJson(raw).filterNot { it.isBuiltIn() }
        }
        return builtins + userWidgets
    }

    fun getWidget(context: Context, widgetId: String): CustomWidgetSpec? =
        loadWidgets(context).firstOrNull { it.id == widgetId }

    fun saveWidgets(context: Context, widgets: List<CustomWidgetSpec>) {
        val normalized = widgets
            .filterNot { it.isBuiltIn() }
            .map(::normalizeCustomWidgetSpec)
        val array = JSONArray()
        normalized.forEach { w -> array.put(encodeWidget(w)) }
        prefs(context).edit().putString(KEY_WIDGETS_JSON, array.toString()).apply()
        TripReportWidgetsRepository.syncWidgets(context, normalized)
        notifyChanged()
    }

    fun upsertWidget(context: Context, spec: CustomWidgetSpec): CustomWidgetSpec {
        if (spec.isBuiltIn()) {
            return when {
                spec.kind == CustomWidgetKind.MEDIA_PLAYER -> updateBuiltinMediaPlayerScales(
                    context = context,
                    textScale = spec.fontScale,
                    controlsScale = spec.iconScale,
                )
                spec.kind == CustomWidgetKind.TRIP_TRACK -> updateBuiltinTripTrackSaveOnTripEnd(
                    context = context,
                    saveOnTripEnd = spec.saveTrackOnTripEnd,
                )
                spec.kind.isStandardDesktopBuiltIn() -> updateBuiltinStandardWidgetTextScale(
                    context = context,
                    kind = spec.kind,
                    textScale = spec.fontScale,
                ) ?: getWidget(context, spec.id) ?: spec
                else -> getWidget(context, spec.id) ?: spec
            }
        }
        val now = System.currentTimeMillis()
        val clean = normalizeCustomWidgetSpec(
            spec.copy(
                createdAtMs = if (spec.createdAtMs > 0L) spec.createdAtMs else now,
                updatedAtMs = now,
            ),
        )
        val current = loadWidgets(context).filterNot { it.isBuiltIn() }.toMutableList()
        val idx = current.indexOfFirst { it.id == clean.id }
        val isNewWidget = idx < 0
        if (idx >= 0) {
            current[idx] = clean
        } else {
            current.add(clean)
        }
        if (isNewWidget && LauncherTripReportExport.isTripReportWidget(clean)) {
            TripReportWidgetsRepository.initNewWidget(context, clean)
        }
        saveWidgets(context, current)
        return clean
    }

    fun updateAppWidgetScale(context: Context, widgetId: String, scale: Float): CustomWidgetSpec? {
        val existing = getWidget(context, widgetId) ?: return null
        if (existing.kind != CustomWidgetKind.APP_WIDGET) return existing
        val clamped = clampAppWidgetScale(scale)
        if (kotlin.math.abs(existing.appWidgetScale - clamped) < 0.001f) return existing
        return upsertWidget(context, existing.copy(appWidgetScale = clamped))
    }

    fun updateAppWidgetDpi(context: Context, widgetId: String, dpi: Int): CustomWidgetSpec? {
        val existing = getWidget(context, widgetId) ?: return null
        if (existing.kind != CustomWidgetKind.APP_WIDGET) return existing
        val clamped = clampAppWidgetDpi(dpi)
        if (existing.appWidgetDpi == clamped) return existing
        return upsertWidget(context, existing.copy(appWidgetDpi = clamped))
    }

    fun duplicateWidget(context: Context, widgetId: String, copySuffix: String = " (copy)"): CustomWidgetSpec? {
        val existing = getWidget(context, widgetId) ?: return null
        if (!existing.isDuplicatable()) {
            // AppWidget instances have unique system appWidgetIds and built-in widgets cannot be duplicated.
            return null
        }
        val now = System.currentTimeMillis()
        val copy = existing.copy(
            id = newId(),
            name = "${existing.name}$copySuffix",
            blocks = existing.blocks.mapIndexed { idx, b -> b.copy(id = "blk_${idx}_${now % 10000}") },
            createdAtMs = now,
            updatedAtMs = now,
        )
        return upsertWidget(context, copy)
    }

    fun deleteWidget(context: Context, widgetId: String) {
        val current = loadWidgets(context).toMutableList()
        val target = current.firstOrNull { it.id == widgetId } ?: return
        if (!target.isDeletable()) return
        if (target.kind == CustomWidgetKind.APP_WIDGET && target.appWidgetId > 0) {
            LauncherAppWidgetManager.deleteAppWidgetId(context, target.appWidgetId)
        }
        current.removeAll { it.id == widgetId }
        TripReportWidgetsRepository.removeWidget(context, widgetId)
        saveWidgets(context, current)

        // Clean up desktop placements referencing this widget
        LauncherHomeStore.removeWidgetReferences(context, widgetId)

        // Clean up Top Shade tiles referencing this widget
        val shadeActionKey = topShadeActionKeyForWidget(widgetId)
        val shadeTiles = LauncherTopShadeConfigStore.getTiles(context)
        val filteredShade = shadeTiles.filterNot {
            it.type == TopShadeTileType.CUSTOM_WIDGET && it.actionKey == shadeActionKey
        }
        if (filteredShade.size != shadeTiles.size) {
            LauncherTopShadeConfigStore.setTiles(context, filteredShade)
        }
    }

    fun removeActionKeyReferences(context: Context, actionKey: String) {
        if (actionKey.isBlank()) return
        val current = loadWidgets(context)
        var changed = false
        val updated = current.map { spec ->
            val nextBlocks = spec.blocks.mapNotNull { block ->
                when (block.type) {
                    CustomWidgetBlockType.ACTION -> {
                        if (block.key == actionKey) {
                            changed = true
                            null
                        } else {
                            block
                        }
                    }
                    CustomWidgetBlockType.MACRO -> {
                        val nextActions = block.macroActions.filterNot { it == actionKey }
                        if (nextActions.size != block.macroActions.size) {
                            changed = true
                            block.copy(macroActions = nextActions)
                        } else {
                            block
                        }
                    }
                    else -> block
                }
            }
            if (nextBlocks.size != spec.blocks.size || nextBlocks != spec.blocks) {
                spec.copy(blocks = nextBlocks)
            } else {
                spec
            }
        }
        if (changed) {
            saveWidgets(context, updated)
        }
    }

    internal fun topShadeActionKeyForWidget(widgetId: String): String = "widget:$widgetId"

    internal fun widgetIdFromTopShadeActionKey(actionKey: String): String? =
        if (actionKey.startsWith("widget:")) actionKey.removePrefix("widget:").takeIf { it.isNotBlank() } else null

    internal fun parseWidgetsJson(raw: String): List<CustomWidgetSpec> =
        runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val kind = runCatching {
                        CustomWidgetKind.valueOf(obj.optString("kind", CustomWidgetKind.TELEMETRY.name))
                    }.getOrDefault(CustomWidgetKind.TELEMETRY)
                    val bgMode = runCatching {
                        CustomWidgetBgMode.valueOf(obj.optString("bgMode", CustomWidgetBgMode.THEME_GLASS.name))
                    }.getOrDefault(CustomWidgetBgMode.THEME_GLASS)
                    val blocksArr = obj.optJSONArray("blocks") ?: JSONArray()
                    val blocks = buildList {
                        for (j in 0 until blocksArr.length()) {
                            val bObj = blocksArr.optJSONObject(j) ?: continue
                            val bType = runCatching {
                                CustomWidgetBlockType.valueOf(bObj.optString("type", CustomWidgetBlockType.METRIC.name))
                            }.getOrDefault(CustomWidgetBlockType.METRIC)
                            val bStyle = runCatching {
                                CustomWidgetBlockStyle.valueOf(bObj.optString("style", CustomWidgetBlockStyle.AUTO.name))
                            }.getOrDefault(CustomWidgetBlockStyle.AUTO)
                            val macroArr = bObj.optJSONArray("macroActions")
                            val macroList = buildList {
                                if (macroArr != null) {
                                    for (k in 0 until macroArr.length()) {
                                        val act = macroArr.optString(k)
                                        if (act.isNotBlank()) add(act)
                                    }
                                }
                            }
                            add(
                                CustomWidgetBlockSpec(
                                    id = bObj.optString("id", "b_$j"),
                                    type = bType,
                                    key = bObj.optString("key"),
                                    customLabel = bObj.optString("customLabel", ""),
                                    colSpan = bObj.optInt("colSpan", 1),
                                    style = bStyle,
                                    macroActions = macroList,
                                ),
                            )
                        }
                    }
                    add(
                        normalizeCustomWidgetSpec(
                            CustomWidgetSpec(
                                id = id,
                                name = obj.optString("name", "Widget"),
                                kind = kind,
                                defaultSpanX = obj.optInt("defaultSpanX", 2),
                                defaultSpanY = obj.optInt("defaultSpanY", 2),
                                internalCols = obj.optInt("internalCols", 2),
                                internalRows = obj.optInt("internalRows", 2),
                                showHeader = obj.optBoolean("showHeader", true),
                                bgMode = bgMode,
                                cornerRadiusDp = obj.optInt("cornerRadiusDp", 18),
                                paddingDp = obj.optInt("paddingDp", 8),
                                fontScale = obj.optDouble("fontScale", 1.0).toFloat(),
                                iconScale = obj.optDouble("iconScale", 1.0).toFloat(),
                                showBorder = obj.optBoolean("showBorder", true),
                                blocks = blocks,
                                appWidgetId = obj.optInt("appWidgetId", -1),
                                appWidgetProviderPackage = obj.optString("appWidgetProviderPackage", ""),
                                appWidgetProviderClass = obj.optString("appWidgetProviderClass", ""),
                                appWidgetScale = obj.optDouble("appWidgetScale", 1.0).toFloat(),
                                appWidgetDpi = obj.optInt("appWidgetDpi", APP_WIDGET_DPI_AUTO),
                                tripReportResetMode = parseTripReportResetMode(
                                    obj.optString("tripReportResetMode", TripReportResetMode.MANUAL.name),
                                ),
                                saveTrackOnTripEnd = obj.optBoolean("saveTrackOnTripEnd", false),
                                camdPreset = obj.optString("camdPreset", ""),
                                camdShowVideoButton = obj.optBoolean("camdShowVideoButton", false),
                                camdShowPhotoButton = obj.optBoolean("camdShowPhotoButton", false),
                                camdVideoDurationMinutes = vad.dashing.tbox.camd.clampCamdWidgetVideoDurationMinutes(
                                    obj.optInt(
                                        "camdVideoDurationMinutes",
                                        vad.dashing.tbox.camd.CAMD_WIDGET_DEFAULT_VIDEO_DURATION_MIN,
                                    ),
                                ),
                                createdAtMs = obj.optLong("createdAtMs", 0L),
                                updatedAtMs = obj.optLong("updatedAtMs", 0L),
                            ),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())

    internal fun parseTripReportResetMode(raw: String?): TripReportResetMode {
        if (raw.isNullOrBlank()) return TripReportResetMode.MANUAL
        return runCatching { TripReportResetMode.valueOf(raw) }
            .getOrDefault(TripReportResetMode.MANUAL)
    }

    private fun encodeWidget(w: CustomWidgetSpec): JSONObject {
        val blocksArr = JSONArray()
        w.blocks.forEach { b ->
            val macroArr = JSONArray()
            b.macroActions.forEach { macroArr.put(it) }
            blocksArr.put(
                JSONObject()
                    .put("id", b.id)
                    .put("type", b.type.name)
                    .put("key", b.key)
                    .put("customLabel", b.customLabel)
                    .put("colSpan", b.colSpan)
                    .put("style", b.style.name)
                    .put("macroActions", macroArr),
            )
        }
        return JSONObject()
            .put("id", w.id)
            .put("name", w.name)
            .put("kind", w.kind.name)
            .put("defaultSpanX", w.defaultSpanX)
            .put("defaultSpanY", w.defaultSpanY)
            .put("internalCols", w.internalCols)
            .put("internalRows", w.internalRows)
            .put("showHeader", w.showHeader)
            .put("bgMode", w.bgMode.name)
            .put("cornerRadiusDp", w.cornerRadiusDp)
            .put("paddingDp", w.paddingDp)
            .put("fontScale", w.fontScale.toDouble())
            .put("iconScale", w.iconScale.toDouble())
            .put("showBorder", w.showBorder)
            .put("blocks", blocksArr)
            .put("appWidgetId", w.appWidgetId)
            .put("appWidgetProviderPackage", w.appWidgetProviderPackage)
            .put("appWidgetProviderClass", w.appWidgetProviderClass)
            .put("appWidgetScale", w.appWidgetScale.toDouble())
            .put("appWidgetDpi", w.appWidgetDpi)
            .put("tripReportResetMode", w.tripReportResetMode.name)
            .put("saveTrackOnTripEnd", w.saveTrackOnTripEnd)
            .put("camdPreset", w.camdPreset)
            .put("camdShowVideoButton", w.camdShowVideoButton)
            .put("camdShowPhotoButton", w.camdShowPhotoButton)
            .put("camdVideoDurationMinutes", w.camdVideoDurationMinutes)
            .put("createdAtMs", w.createdAtMs)
            .put("updatedAtMs", w.updatedAtMs)
    }
}
