package vad.dashing.tbox.ui.launcher

import androidx.annotation.StringRes
import org.json.JSONArray
import org.json.JSONObject
import vad.dashing.tbox.R
import java.util.UUID

internal const val MAX_CUSTOM_ADAS_PANELS = 5
internal const val MAX_CUSTOM_ADAS_PANEL_PAGES = 5
internal const val MIN_CUSTOM_ADAS_PANEL_BUTTONS = 1
internal const val MAX_CUSTOM_ADAS_PANEL_BUTTONS = 4
internal const val CUSTOM_ADAS_PANEL_ID_PREFIX = "custom_"

internal fun isCustomAdasPanelId(panelId: String): Boolean =
    panelId.startsWith(CUSTOM_ADAS_PANEL_ID_PREFIX)

internal enum class AdasButtonCategory(@param:StringRes val titleRes: Int) {
    CRUISE_ADAS(R.string.adas_builder_cat_cruise_adas),
    DRIVE_CHASSIS(R.string.adas_builder_cat_drive_chassis),
    LIGHTS_WIPERS(R.string.adas_builder_cat_lights_wipers),
    BODY_SEATS(R.string.adas_builder_cat_body_seats),
    CAMERAS_DVR(R.string.adas_builder_cat_cameras_dvr),
    CONTACTS(R.string.adas_builder_cat_contacts),
}

internal enum class AdasAtomicButtonId(
    val id: String,
    val category: AdasButtonCategory,
    val shortLabel: String,
    @param:StringRes val titleRes: Int,
    val requiresCamd: Boolean = false,
) {
    // --- Cruise & ADAS ---
    ACC("acc", AdasButtonCategory.CRUISE_ADAS, "ACC", R.string.adas_builder_btn_acc),
    NGP("ngp", AdasButtonCategory.CRUISE_ADAS, "NGP", R.string.adas_builder_btn_ngp),
    SMART_ACC("smart_acc", AdasButtonCategory.CRUISE_ADAS, "Умн.ACC", R.string.adas_builder_btn_smart_acc),
    DIST("dist", AdasButtonCategory.CRUISE_ADAS, "DIST", R.string.adas_builder_btn_dist),
    PRESET_1("preset_1", AdasButtonCategory.CRUISE_ADAS, "Пресет 1", R.string.adas_builder_btn_preset_1),
    PRESET_2("preset_2", AdasButtonCategory.CRUISE_ADAS, "Пресет 2", R.string.adas_builder_btn_preset_2),
    PRESET_3("preset_3", AdasButtonCategory.CRUISE_ADAS, "Пресет 3", R.string.adas_builder_btn_preset_3),
    PRESET_4("preset_4", AdasButtonCategory.CRUISE_ADAS, "Пресет 4", R.string.adas_builder_btn_preset_4),
    LDW("ldw", AdasButtonCategory.CRUISE_ADAS, "LDW", R.string.adas_builder_btn_ldw),
    LKA("lka", AdasButtonCategory.CRUISE_ADAS, "LKA", R.string.adas_builder_btn_lka),
    FCW("fcw", AdasButtonCategory.CRUISE_ADAS, "FCW", R.string.adas_builder_btn_fcw),
    BSD("bsd", AdasButtonCategory.CRUISE_ADAS, "BSD", R.string.adas_builder_btn_bsd),
    DOW("dow", AdasButtonCategory.CRUISE_ADAS, "DOW", R.string.adas_builder_btn_dow),
    RAD("rad", AdasButtonCategory.CRUISE_ADAS, "RAD", R.string.adas_builder_btn_rad),

    // --- Drive & Chassis ---
    GEAR_INDICATOR("gear", AdasButtonCategory.DRIVE_CHASSIS, "КПП", R.string.adas_builder_btn_gear),
    DRIVE_ECO("drive_eco", AdasButtonCategory.DRIVE_CHASSIS, "ECO", R.string.adas_builder_btn_drive_eco),
    DRIVE_NOR("drive_nor", AdasButtonCategory.DRIVE_CHASSIS, "NOR", R.string.adas_builder_btn_drive_nor),
    DRIVE_SPT("drive_spt", AdasButtonCategory.DRIVE_CHASSIS, "SPT", R.string.adas_builder_btn_drive_spt),
    DRIVE_SNOW("drive_snow", AdasButtonCategory.DRIVE_CHASSIS, "SNOW", R.string.adas_builder_btn_drive_snow),
    DRIVE_MUD("drive_mud", AdasButtonCategory.DRIVE_CHASSIS, "MUD", R.string.adas_builder_btn_drive_mud),
    DRIVE_SAND("drive_sand", AdasButtonCategory.DRIVE_CHASSIS, "SAND", R.string.adas_builder_btn_drive_sand),
    ESC("esc", AdasButtonCategory.DRIVE_CHASSIS, "ESC", R.string.adas_builder_btn_esc),
    HDC("hdc", AdasButtonCategory.DRIVE_CHASSIS, "HDC", R.string.adas_builder_btn_hdc),
    HOLD("hold", AdasButtonCategory.DRIVE_CHASSIS, "HLD", R.string.adas_builder_btn_hold),

    // --- Lights & Wipers ---
    LIGHTS_CYCLE("lights_cycle", AdasButtonCategory.LIGHTS_WIPERS, "Свет", R.string.adas_builder_btn_lights_cycle),
    HMA("hma", AdasButtonCategory.LIGHTS_WIPERS, "HMA", R.string.adas_builder_btn_hma),
    REAR_FOG("rear_fog", AdasButtonCategory.LIGHTS_WIPERS, "ПТФ", R.string.adas_builder_btn_rear_fog),
    WIPER_SERVICE("wiper_service", AdasButtonCategory.LIGHTS_WIPERS, "Сервис", R.string.adas_builder_btn_wiper_service),
    WIPER_AUTO("wiper_auto", AdasButtonCategory.LIGHTS_WIPERS, "Авто", R.string.adas_builder_btn_wiper_auto),

    // --- Body & Seats ---
    TRUNK("trunk", AdasButtonCategory.BODY_SEATS, "Багаж", R.string.adas_builder_btn_trunk),
    WINDOWS("windows", AdasButtonCategory.BODY_SEATS, "Окна", R.string.adas_builder_btn_windows),
    MIRRORS_FOLD("mirrors_fold", AdasButtonCategory.BODY_SEATS, "Зерк", R.string.adas_builder_btn_mirrors_fold),
    SEAT_DRIVER("seat_driver", AdasButtonCategory.BODY_SEATS, "Водит.", R.string.adas_builder_btn_seat_driver),
    SEAT_PASSENGER("seat_passenger", AdasButtonCategory.BODY_SEATS, "Пасс.", R.string.adas_builder_btn_seat_passenger),
    SEAT_SETTINGS("seat_settings", AdasButtonCategory.BODY_SEATS, "Настр.", R.string.adas_builder_btn_seat_settings),
    DRV_1("drv_1", AdasButtonCategory.BODY_SEATS, "DRV1", R.string.adas_builder_btn_drv1),
    DRV_2("drv_2", AdasButtonCategory.BODY_SEATS, "DRV2", R.string.adas_builder_btn_drv2),
    DRV_3("drv_3", AdasButtonCategory.BODY_SEATS, "DRV3", R.string.adas_builder_btn_drv3),
    DRV_4("drv_4", AdasButtonCategory.BODY_SEATS, "DRV4", R.string.adas_builder_btn_drv4),
    DRV_5("drv_5", AdasButtonCategory.BODY_SEATS, "DRV5", R.string.adas_builder_btn_drv5),
    DRV_6("drv_6", AdasButtonCategory.BODY_SEATS, "DRV6", R.string.adas_builder_btn_drv6),

    // --- Cameras & DVR ---
    CAM_LEFT_RIGHT("cam_lr", AdasButtonCategory.CAMERAS_DVR, "Л/П", R.string.adas_builder_btn_cam_lr, requiresCamd = true),
    CAM_FRONT_REAR("cam_fr", AdasButtonCategory.CAMERAS_DVR, "П/З", R.string.adas_builder_btn_cam_fr, requiresCamd = true),
    CAM_360("cam_360", AdasButtonCategory.CAMERAS_DVR, "360°", R.string.adas_builder_btn_cam_360, requiresCamd = true),
    DVR_REC("dvr_rec", AdasButtonCategory.CAMERAS_DVR, "REC", R.string.adas_builder_btn_dvr_rec, requiresCamd = true),
    DVR_SOS("dvr_sos", AdasButtonCategory.CAMERAS_DVR, "SOS", R.string.adas_builder_btn_dvr_sos, requiresCamd = true);

    companion object {
        private val byId = entries.associateBy { it.id }
        fun find(id: String): AdasAtomicButtonId? = byId[id]
    }
}

internal fun isCustomAdasButtonId(id: String): Boolean =
    AdasAtomicButtonId.find(id) != null ||
        destinationPresetIdFromActionKey(id) != null ||
        phonePresetIdFromActionKey(id) != null

internal enum class CustomAdasPanelPlacement {
    TOP,
    BOTTOM,
    QUICK_MENU,
    HIDDEN,
}

internal data class CustomAdasPanelPageSpec(
    val id: String,
    val name: String = "",
    val buttons: List<String> = listOf(AdasAtomicButtonId.ACC.id),
)

internal data class CustomAdasSmartRules(
    val enabled: Boolean = false,
    val parkStartPageIndex: Int = 0,
    val drivePageIndex: Int = 0,
    val parkReturnPageIndex: Int = 0,
    val preserveManualSwipe: Boolean = true,
)

internal data class CustomAdasPanelSpec(
    val id: String,
    val name: String,
    val enabled: Boolean = true,
    val defaultPageIndex: Int = 0,
    val pages: List<CustomAdasPanelPageSpec> = listOf(
        CustomAdasPanelPageSpec(id = "p_0", buttons = listOf(AdasAtomicButtonId.ACC.id, AdasAtomicButtonId.NGP.id)),
    ),
    val smartRules: CustomAdasSmartRules = CustomAdasSmartRules(),
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

internal enum class SmartAdasGearPhase {
    PARK_IDLE,
    DRIVE,
    REVERSE,
}

internal data class SmartAdasPanelTransition(
    val targetPage: Int,
    val nextWasInDrive: Boolean,
    val nextPhase: SmartAdasGearPhase,
    val didAutoSwitch: Boolean,
)

internal fun resolveSmartAdasGearPhase(activeGear: Char?): SmartAdasGearPhase = when (activeGear) {
    'D', 'M' -> SmartAdasGearPhase.DRIVE
    'R' -> SmartAdasGearPhase.REVERSE
    else -> SmartAdasGearPhase.PARK_IDLE
}

/**
 * Pure P -> D -> P state machine for smart custom ADAS panels.
 *
 * - Entering D/M sets [wasInDrive] = true and switches to [CustomAdasSmartRules.drivePageIndex].
 * - Entering R keeps [wasInDrive] intact without forcing a page switch.
 * - Entering P when [wasInDrive] == true resets [wasInDrive] = false and switches to [CustomAdasSmartRules.parkReturnPageIndex].
 * - Initial P state (before driving) maps to [CustomAdasSmartRules.parkStartPageIndex].
 * - If [CustomAdasSmartRules.preserveManualSwipe] is true and the user manually swiped while staying in the same gear phase,
 *   the page is preserved until the gear phase actually changes.
 */
internal fun resolveSmartAdasPanelPage(
    rules: CustomAdasSmartRules,
    pageCount: Int,
    activeGear: Char?,
    wasInDrive: Boolean,
    previousPhase: SmartAdasGearPhase?,
    currentPage: Int,
    manuallySwipedInPhase: Boolean,
): SmartAdasPanelTransition {
    val safeCount = pageCount.coerceAtLeast(1)
    val clampedCurrent = currentPage.coerceIn(0, safeCount - 1)
    val nextPhase = resolveSmartAdasGearPhase(activeGear)

    if (!rules.enabled) {
        return SmartAdasPanelTransition(
            targetPage = clampedCurrent,
            nextWasInDrive = wasInDrive,
            nextPhase = nextPhase,
            didAutoSwitch = false,
        )
    }

    val phaseChanged = previousPhase != null && previousPhase != nextPhase
    if (rules.preserveManualSwipe && manuallySwipedInPhase && !phaseChanged) {
        return SmartAdasPanelTransition(
            targetPage = clampedCurrent,
            nextWasInDrive = when (nextPhase) {
                SmartAdasGearPhase.DRIVE -> true
                SmartAdasGearPhase.PARK_IDLE -> if (wasInDrive) false else false
                SmartAdasGearPhase.REVERSE -> wasInDrive
            },
            nextPhase = nextPhase,
            didAutoSwitch = false,
        )
    }

    return when (nextPhase) {
        SmartAdasGearPhase.DRIVE -> {
            val target = rules.drivePageIndex.coerceIn(0, safeCount - 1)
            val shouldSwitch = previousPhase == null || previousPhase != SmartAdasGearPhase.DRIVE || !rules.preserveManualSwipe
            SmartAdasPanelTransition(
                targetPage = if (shouldSwitch) target else clampedCurrent,
                nextWasInDrive = true,
                nextPhase = nextPhase,
                didAutoSwitch = shouldSwitch && target != clampedCurrent,
            )
        }
        SmartAdasGearPhase.REVERSE -> {
            SmartAdasPanelTransition(
                targetPage = clampedCurrent,
                nextWasInDrive = wasInDrive,
                nextPhase = nextPhase,
                didAutoSwitch = false,
            )
        }
        SmartAdasGearPhase.PARK_IDLE -> {
            if (wasInDrive) {
                val target = rules.parkReturnPageIndex.coerceIn(0, safeCount - 1)
                SmartAdasPanelTransition(
                    targetPage = target,
                    nextWasInDrive = false,
                    nextPhase = nextPhase,
                    didAutoSwitch = target != clampedCurrent,
                )
            } else if (previousPhase == null) {
                val target = rules.parkStartPageIndex.coerceIn(0, safeCount - 1)
                SmartAdasPanelTransition(
                    targetPage = target,
                    nextWasInDrive = false,
                    nextPhase = nextPhase,
                    didAutoSwitch = target != clampedCurrent,
                )
            } else {
                SmartAdasPanelTransition(
                    targetPage = clampedCurrent,
                    nextWasInDrive = false,
                    nextPhase = nextPhase,
                    didAutoSwitch = false,
                )
            }
        }
    }
}

internal fun newCustomAdasPanelId(): String =
    "${CUSTOM_ADAS_PANEL_ID_PREFIX}${UUID.randomUUID().toString().take(8)}"

internal fun newCustomAdasPageId(index: Int = 0): String =
    "pg_${index}_${UUID.randomUUID().toString().take(6)}"

internal fun normalizeCustomAdasPanelSpec(spec: CustomAdasPanelSpec): CustomAdasPanelSpec {
    val safeId = spec.id.trim().let { raw ->
        when {
            raw.isBlank() -> newCustomAdasPanelId()
            isCustomAdasPanelId(raw) -> raw
            else -> "$CUSTOM_ADAS_PANEL_ID_PREFIX$raw"
        }
    }
    val safeName = spec.name.trim().ifBlank { "Панель" }.take(28)
    val rawPages = spec.pages.take(MAX_CUSTOM_ADAS_PANEL_PAGES)
    val cleanPages = rawPages.mapIndexed { idx, page ->
        val validButtons = page.buttons
            .filter(::isCustomAdasButtonId)
            .take(MAX_CUSTOM_ADAS_PANEL_BUTTONS)
            .ifEmpty { listOf(AdasAtomicButtonId.ACC.id) }
        page.copy(
            id = page.id.trim().ifBlank { "p_$idx" },
            name = page.name.trim().take(20),
            buttons = validButtons,
        )
    }.ifEmpty {
        listOf(
            CustomAdasPanelPageSpec(
                id = "p_0",
                buttons = listOf(AdasAtomicButtonId.ACC.id, AdasAtomicButtonId.NGP.id),
            ),
        )
    }
    val maxPageIndex = cleanPages.lastIndex
    val cleanRules = spec.smartRules.copy(
        parkStartPageIndex = spec.smartRules.parkStartPageIndex.coerceIn(0, maxPageIndex),
        drivePageIndex = spec.smartRules.drivePageIndex.coerceIn(0, maxPageIndex),
        parkReturnPageIndex = spec.smartRules.parkReturnPageIndex.coerceIn(0, maxPageIndex),
    )
    return spec.copy(
        id = safeId,
        name = safeName,
        defaultPageIndex = spec.defaultPageIndex.coerceIn(0, maxPageIndex),
        pages = cleanPages,
        smartRules = cleanRules,
    )
}

internal fun normalizeCustomAdasPanelsList(panels: List<CustomAdasPanelSpec>): List<CustomAdasPanelSpec> {
    val seenIds = mutableSetOf<String>()
    return panels.asSequence()
        .map(::normalizeCustomAdasPanelSpec)
        .filter { seenIds.add(it.id) }
        .take(MAX_CUSTOM_ADAS_PANELS)
        .toList()
}

internal enum class CustomAdasPanelTemplate {
    EMPTY_SINGLE,
    HIGHWAY_CRUISE,
    CITY_LIGHTS_CAMERAS,
    SMART_TRIP_PDP,
}

internal fun buildCustomAdasPanelFromTemplate(
    template: CustomAdasPanelTemplate,
    name: String,
    nowMs: Long = System.currentTimeMillis(),
): CustomAdasPanelSpec {
    val id = newCustomAdasPanelId()
    return when (template) {
        CustomAdasPanelTemplate.EMPTY_SINGLE -> CustomAdasPanelSpec(
            id = id,
            name = name,
            pages = listOf(
                CustomAdasPanelPageSpec(
                    id = newCustomAdasPageId(0),
                    buttons = listOf(AdasAtomicButtonId.ACC.id, AdasAtomicButtonId.NGP.id),
                ),
            ),
            createdAtMs = nowMs,
            updatedAtMs = nowMs,
        )
        CustomAdasPanelTemplate.HIGHWAY_CRUISE -> CustomAdasPanelSpec(
            id = id,
            name = name,
            pages = listOf(
                CustomAdasPanelPageSpec(
                    id = newCustomAdasPageId(0),
                    buttons = listOf(
                        AdasAtomicButtonId.ACC.id,
                        AdasAtomicButtonId.NGP.id,
                        AdasAtomicButtonId.SMART_ACC.id,
                        AdasAtomicButtonId.DIST.id,
                    ),
                ),
                CustomAdasPanelPageSpec(
                    id = newCustomAdasPageId(1),
                    buttons = listOf(
                        AdasAtomicButtonId.PRESET_1.id,
                        AdasAtomicButtonId.PRESET_2.id,
                        AdasAtomicButtonId.PRESET_3.id,
                        AdasAtomicButtonId.PRESET_4.id,
                    ),
                ),
            ),
            createdAtMs = nowMs,
            updatedAtMs = nowMs,
        )
        CustomAdasPanelTemplate.CITY_LIGHTS_CAMERAS -> CustomAdasPanelSpec(
            id = id,
            name = name,
            pages = listOf(
                CustomAdasPanelPageSpec(
                    id = newCustomAdasPageId(0),
                    buttons = listOf(
                        AdasAtomicButtonId.LIGHTS_CYCLE.id,
                        AdasAtomicButtonId.HMA.id,
                        AdasAtomicButtonId.CAM_360.id,
                        AdasAtomicButtonId.DVR_REC.id,
                    ),
                ),
                CustomAdasPanelPageSpec(
                    id = newCustomAdasPageId(1),
                    buttons = listOf(
                        AdasAtomicButtonId.BSD.id,
                        AdasAtomicButtonId.HOLD.id,
                        AdasAtomicButtonId.WIPER_AUTO.id,
                    ),
                ),
            ),
            createdAtMs = nowMs,
            updatedAtMs = nowMs,
        )
        CustomAdasPanelTemplate.SMART_TRIP_PDP -> CustomAdasPanelSpec(
            id = id,
            name = name,
            defaultPageIndex = 0,
            pages = listOf(
                CustomAdasPanelPageSpec(
                    id = newCustomAdasPageId(0),
                    buttons = listOf(
                        AdasAtomicButtonId.DRV_1.id,
                        AdasAtomicButtonId.DRV_2.id,
                        AdasAtomicButtonId.DRV_3.id,
                        AdasAtomicButtonId.SEAT_DRIVER.id,
                    ),
                ),
                CustomAdasPanelPageSpec(
                    id = newCustomAdasPageId(1),
                    buttons = listOf(
                        AdasAtomicButtonId.ACC.id,
                        AdasAtomicButtonId.NGP.id,
                        AdasAtomicButtonId.SMART_ACC.id,
                        AdasAtomicButtonId.DIST.id,
                    ),
                ),
                CustomAdasPanelPageSpec(
                    id = newCustomAdasPageId(2),
                    buttons = listOf(
                        AdasAtomicButtonId.TRUNK.id,
                        AdasAtomicButtonId.WINDOWS.id,
                        AdasAtomicButtonId.MIRRORS_FOLD.id,
                        AdasAtomicButtonId.CAM_360.id,
                    ),
                ),
            ),
            smartRules = CustomAdasSmartRules(
                enabled = true,
                parkStartPageIndex = 0,
                drivePageIndex = 1,
                parkReturnPageIndex = 2,
                preserveManualSwipe = true,
            ),
            createdAtMs = nowMs,
            updatedAtMs = nowMs,
        )
    }
}

internal fun encodeCustomAdasPanelsJson(panels: List<CustomAdasPanelSpec>): String {
    val cleanList = normalizeCustomAdasPanelsList(panels)
    val array = JSONArray()
    cleanList.forEach { panel ->
        val pagesArr = JSONArray()
        panel.pages.forEach { page ->
            val btnsArr = JSONArray()
            page.buttons.forEach { btnsArr.put(it) }
            pagesArr.put(
                JSONObject()
                    .put("id", page.id)
                    .put("name", page.name)
                    .put("buttons", btnsArr),
            )
        }
        val smartObj = JSONObject()
            .put("enabled", panel.smartRules.enabled)
            .put("parkStartPageIndex", panel.smartRules.parkStartPageIndex)
            .put("drivePageIndex", panel.smartRules.drivePageIndex)
            .put("parkReturnPageIndex", panel.smartRules.parkReturnPageIndex)
            .put("preserveManualSwipe", panel.smartRules.preserveManualSwipe)
        array.put(
            JSONObject()
                .put("id", panel.id)
                .put("name", panel.name)
                .put("enabled", panel.enabled)
                .put("defaultPageIndex", panel.defaultPageIndex)
                .put("pages", pagesArr)
                .put("smartRules", smartObj)
                .put("createdAtMs", panel.createdAtMs)
                .put("updatedAtMs", panel.updatedAtMs),
        )
    }
    return array.toString()
}

internal fun parseCustomAdasPanelsJson(raw: String?): List<CustomAdasPanelSpec> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val array = JSONArray(raw)
        val parsed = buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
                val pagesArr = obj.optJSONArray("pages") ?: JSONArray()
                val pages = buildList {
                    for (j in 0 until pagesArr.length()) {
                        val pObj = pagesArr.optJSONObject(j) ?: continue
                        val btnsArr = pObj.optJSONArray("buttons") ?: JSONArray()
                        val btns = buildList {
                            for (k in 0 until btnsArr.length()) {
                                val btnId = btnsArr.optString(k)
                                if (btnId.isNotBlank()) add(btnId)
                            }
                        }
                        add(
                            CustomAdasPanelPageSpec(
                                id = pObj.optString("id", "p_$j"),
                                name = pObj.optString("name", ""),
                                buttons = btns,
                            ),
                        )
                    }
                }
                val smartObj = obj.optJSONObject("smartRules")
                val smartRules = if (smartObj != null) {
                    CustomAdasSmartRules(
                        enabled = smartObj.optBoolean("enabled", false),
                        parkStartPageIndex = smartObj.optInt("parkStartPageIndex", 0),
                        drivePageIndex = smartObj.optInt("drivePageIndex", 0),
                        parkReturnPageIndex = smartObj.optInt("parkReturnPageIndex", 0),
                        preserveManualSwipe = smartObj.optBoolean("preserveManualSwipe", true),
                    )
                } else {
                    CustomAdasSmartRules()
                }
                add(
                    CustomAdasPanelSpec(
                        id = id,
                        name = obj.optString("name", ""),
                        enabled = obj.optBoolean("enabled", true),
                        defaultPageIndex = obj.optInt("defaultPageIndex", 0),
                        pages = pages,
                        smartRules = smartRules,
                        createdAtMs = obj.optLong("createdAtMs", 0L),
                        updatedAtMs = obj.optLong("updatedAtMs", 0L),
                    ),
                )
            }
        }
        normalizeCustomAdasPanelsList(parsed)
    }.getOrDefault(emptyList())
}
