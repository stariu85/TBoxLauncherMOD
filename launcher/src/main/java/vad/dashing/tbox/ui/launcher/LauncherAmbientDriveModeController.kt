package vad.dashing.tbox.ui.launcher

import android.content.Context
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import vad.dashing.tbox.CanDataRepository
import vad.dashing.tbox.DclLogRecorder
import vad.dashing.tbox.mbcan.AmbientLightDomain
import vad.dashing.tbox.mbcan.MbCanAvailability
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.MbCanSignal
import vad.dashing.tbox.mbcan.UniversalCanRepository
import vad.dashing.tbox.resolveDriveModeDisplayLabel

private const val DRIVE_MODE_RAW_SMART = 6
private val DRIVE_MODE_OFFROAD_RANGE = 3..5

internal enum class AmbientDriveModeSourcePreference {
    AUTO,
    PREFER_PROPERTY,
    PREFER_GEARBOX_CAN,
}

internal data class AmbientDriveModeInputs(
    val driveModeRaw: Int?,
    val driveModeWetRaw: Int?,
    val gearBoxDriveMode: String,
    val is6DctGearbox: Boolean,
)

internal data class AmbientDriveModeColorDecision(
    val shouldApplyColor: Int?,
    val nextLastAppliedKey: String?,
)

internal fun normalizeLiveGearBoxDriveMode(gearBoxDriveMode: String?): String? {
    val raw = gearBoxDriveMode?.trim().orEmpty()
    if (raw.isBlank() || raw.equals("N/A", ignoreCase = true)) return null
    val normalized = when (raw.uppercase(Locale.ROOT)) {
        "ECO", "ЭКО" -> "ECO"
        "NOR", "NORMAL", "COMFORT", "КОМФОРТ", "НОРМА" -> "NOR"
        "SPT", "SPORT", "СПОРТ" -> "SPT"
        "SNOW", "СНЕГ" -> "SNOW"
        "MUD", "ГРЯЗЬ" -> "MUD"
        "SAND", "ПЕСОК" -> "SAND"
        else -> null
    }
    return normalized?.takeIf { AmbientLightDomain.colorForDriveMode(it) != null }
}

internal fun resolveNextAmbientDriveModeSourcePreference(
    previous: AmbientDriveModeInputs?,
    current: AmbientDriveModeInputs,
    previousPreference: AmbientDriveModeSourcePreference,
): AmbientDriveModeSourcePreference {
    if (previous == null || current.is6DctGearbox != previous.is6DctGearbox) {
        return AmbientDriveModeSourcePreference.AUTO
    }
    val propertyChanged = if (current.is6DctGearbox) {
        previous.driveModeWetRaw != null && current.driveModeWetRaw != previous.driveModeWetRaw
    } else {
        previous.driveModeRaw != null && current.driveModeRaw != previous.driveModeRaw
    }
    val prevLiveGearBox = normalizeLiveGearBoxDriveMode(previous.gearBoxDriveMode)
    val currLiveGearBox = normalizeLiveGearBoxDriveMode(current.gearBoxDriveMode)
    val gearBoxChanged = currLiveGearBox != null && currLiveGearBox != prevLiveGearBox

    return when {
        propertyChanged && !gearBoxChanged -> AmbientDriveModeSourcePreference.PREFER_PROPERTY
        gearBoxChanged -> AmbientDriveModeSourcePreference.PREFER_GEARBOX_CAN
        else -> previousPreference
    }
}

internal fun resolveAmbientDriveModeLabel(
    driveModeRaw: Int?,
    driveModeWetRaw: Int?,
    gearBoxDriveMode: String?,
    is6DctGearbox: Boolean,
    sourcePreference: AmbientDriveModeSourcePreference = AmbientDriveModeSourcePreference.AUTO,
): String {
    val liveGearBoxMode = normalizeLiveGearBoxDriveMode(gearBoxDriveMode)
    if (is6DctGearbox) {
        if (sourcePreference == AmbientDriveModeSourcePreference.PREFER_PROPERTY) {
            val wetLabel = resolveDriveModeDisplayLabel(
                driveModeRaw = null,
                driveModeWetRaw = driveModeWetRaw,
                gearBoxDriveMode = null,
                is6DCT = true,
            )
            if (wetLabel.isNotBlank()) return wetLabel
            if (liveGearBoxMode != null) return liveGearBoxMode
        } else if (liveGearBoxMode != null) {
            return liveGearBoxMode
        }
        return resolveDriveModeDisplayLabel(
            driveModeRaw = driveModeRaw,
            driveModeWetRaw = driveModeWetRaw,
            gearBoxDriveMode = gearBoxDriveMode,
            is6DCT = true,
        )
    }

    // Standard / 7DCT:
    // 1) In SMART mode (raw == 6), the car switches automatically between ECO/NOR/SPT on CAN 0x300.
    if (driveModeRaw == DRIVE_MODE_RAW_SMART) {
        return liveGearBoxMode ?: "SMART"
    }
    // 2) Offroad modes (SNOW=3, MUD=4, SAND=5) are not encoded distinctly in CAN 0x300 (which stays NOR/N/A).
    //    Only override from CAN 0x300 if CAN explicitly moved to ECO/SPT on a live gearbox transition.
    if (driveModeRaw in DRIVE_MODE_OFFROAD_RANGE) {
        if (sourcePreference == AmbientDriveModeSourcePreference.PREFER_GEARBOX_CAN &&
            liveGearBoxMode != null &&
            liveGearBoxMode != "NOR"
        ) {
            return liveGearBoxMode
        }
        return resolveDriveModeDisplayLabel(
            driveModeRaw = driveModeRaw,
            driveModeWetRaw = driveModeWetRaw,
            gearBoxDriveMode = gearBoxDriveMode,
            is6DCT = false,
        )
    }
    // 3) Standard modes (NOR/SPT/ECO): when CAN 0x300 updated without a property write/push, prefer live CAN.
    if (sourcePreference == AmbientDriveModeSourcePreference.PREFER_GEARBOX_CAN && liveGearBoxMode != null) {
        return liveGearBoxMode
    }
    return resolveDriveModeDisplayLabel(
        driveModeRaw = driveModeRaw,
        driveModeWetRaw = driveModeWetRaw,
        gearBoxDriveMode = gearBoxDriveMode,
        is6DCT = false,
    )
}

internal fun resolveAmbientDriveModeColorDecision(
    linkEnabled: Boolean,
    canAvailable: Boolean,
    atmoLightMode: Int?,
    atmoLightColor: Int?,
    driveModeRaw: Int?,
    driveModeWetRaw: Int?,
    gearBoxDriveMode: String?,
    is6DctGearbox: Boolean,
    lastAppliedKey: String?,
    sourcePreference: AmbientDriveModeSourcePreference = AmbientDriveModeSourcePreference.AUTO,
): AmbientDriveModeColorDecision {
    if (!linkEnabled || !canAvailable || atmoLightMode != AmbientLightDomain.MODE_FORCE) {
        return AmbientDriveModeColorDecision(
            shouldApplyColor = null,
            nextLastAppliedKey = null,
        )
    }
    val driveMode = resolveAmbientDriveModeLabel(
        driveModeRaw = driveModeRaw,
        driveModeWetRaw = driveModeWetRaw,
        gearBoxDriveMode = gearBoxDriveMode,
        is6DctGearbox = is6DctGearbox,
        sourcePreference = sourcePreference,
    ).trim().uppercase(Locale.ROOT)
    val targetColor = AmbientLightDomain.colorForDriveMode(driveMode)
        ?: return AmbientDriveModeColorDecision(
            shouldApplyColor = null,
            nextLastAppliedKey = null,
        )
    val key = "$driveMode:$targetColor"
    if (key == lastAppliedKey) {
        return AmbientDriveModeColorDecision(
            shouldApplyColor = null,
            nextLastAppliedKey = lastAppliedKey,
        )
    }
    if (atmoLightColor == targetColor) {
        return AmbientDriveModeColorDecision(
            shouldApplyColor = null,
            nextLastAppliedKey = key,
        )
    }
    return AmbientDriveModeColorDecision(
        shouldApplyColor = targetColor,
        nextLastAppliedKey = key,
    )
}

/**
 * Emulates OEM "ambient light linked to driving mode" in the launcher by watching the
 * active drive mode and updating [MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR] when
 * ambient lighting is in [AmbientLightDomain.MODE_FORCE].
 */
object LauncherAmbientDriveModeController {
    private const val SOURCE_ID = "ambient_drive_mode_link"
    private const val INPUT_DEBOUNCE_MS = 80L
    private const val RETRY_DELAY_MS = 1_500L
    private const val MAX_RETRIES = 2

    private val REQUIRED_SIGNALS = setOf(
        MbCanSignal.AmbientLight,
        MbCanSignal.CarSettingsVehicleParams,
    )

    private data class TrackedDriveModeInputs(
        val inputs: AmbientDriveModeInputs? = null,
        val sourcePreference: AmbientDriveModeSourcePreference = AmbientDriveModeSourcePreference.AUTO,
    )

    private data class ObservedInputs(
        val linkEnabled: Boolean,
        val canAvailable: Boolean,
        val atmoLightMode: Int?,
        val driveMode: AmbientDriveModeInputs,
        val sourcePreference: AmbientDriveModeSourcePreference,
    )

    private val started = AtomicBoolean(false)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var lastAppliedKey: String? = null

    @OptIn(FlowPreview::class)
    fun start(context: Context) {
        if (!started.compareAndSet(false, true)) return
        val appCtx = context.applicationContext

        val linkEnabledFlow = LauncherAppConfigStore.ambientDriveModeLinkRevisionFlow
            .map { LauncherAppConfigStore.ambientDriveModeLinkEnabled(appCtx) }
            .distinctUntilChanged()

        scope.launch {
            linkEnabledFlow.collectLatest { enabled ->
                UniversalCanRepository.setSourceSignals(
                    SOURCE_ID,
                    if (enabled) REQUIRED_SIGNALS else emptySet(),
                )
            }
        }

        val availabilityFlow = UniversalCanRepository.availability
            .map { it is MbCanAvailability.Available }
            .distinctUntilChanged()

        // Keep CarSettingsVehicleParams synced promptly when live CAN 0x300 reports an automatic switch
        // (for example, auto-exiting SNOW/MUD/SAND to NOR).
        scope.launch {
            var previousLiveMode: String? = null
            combine(
                linkEnabledFlow,
                availabilityFlow,
                CanDataRepository.gearBoxDriveMode
                    .map(::normalizeLiveGearBoxDriveMode)
                    .distinctUntilChanged(),
            ) { linkEnabled, canAvailable, liveMode ->
                Triple(linkEnabled, canAvailable, liveMode)
            }
                .distinctUntilChanged()
                .collectLatest { (linkEnabled, canAvailable, liveMode) ->
                    val changed = liveMode != null && liveMode != previousLiveMode
                    previousLiveMode = liveMode
                    if (changed && linkEnabled && canAvailable) {
                        UniversalCanRepository.execute(
                            MbCanCommand.RefreshSignal(MbCanSignal.CarSettingsVehicleParams),
                        )
                    }
                }
        }

        val trackedDriveModeFlow = combine(
            UniversalCanRepository.carSettingsDriveMode,
            UniversalCanRepository.carSettingsDriveMode6dctWet,
            CanDataRepository.gearBoxDriveMode,
            CanDataRepository.is6DctGearbox,
        ) { driveRaw, driveWetRaw, gearBoxDriveMode, is6Dct ->
            AmbientDriveModeInputs(
                driveModeRaw = driveRaw,
                driveModeWetRaw = driveWetRaw,
                gearBoxDriveMode = gearBoxDriveMode,
                is6DctGearbox = is6Dct,
            )
        }
            .distinctUntilChanged()
            .scan(TrackedDriveModeInputs()) { previous, current ->
                TrackedDriveModeInputs(
                    inputs = current,
                    sourcePreference = resolveNextAmbientDriveModeSourcePreference(
                        previous = previous.inputs,
                        current = current,
                        previousPreference = previous.sourcePreference,
                    ),
                )
            }
            .drop(1)

        scope.launch {
            combine(
                linkEnabledFlow,
                availabilityFlow,
                UniversalCanRepository.atmoLightMode,
                trackedDriveModeFlow,
            ) { linkEnabled, canAvailable, atmoMode, tracked ->
                ObservedInputs(
                    linkEnabled = linkEnabled,
                    canAvailable = canAvailable,
                    atmoLightMode = atmoMode,
                    driveMode = tracked.inputs!!,
                    sourcePreference = tracked.sourcePreference,
                )
            }
                .distinctUntilChanged()
                .debounce(INPUT_DEBOUNCE_MS.milliseconds)
                .collectLatest { inputs ->
                    val decision = resolveAmbientDriveModeColorDecision(
                        linkEnabled = inputs.linkEnabled,
                        canAvailable = inputs.canAvailable,
                        atmoLightMode = inputs.atmoLightMode,
                        atmoLightColor = UniversalCanRepository.atmoLightColor.value,
                        driveModeRaw = inputs.driveMode.driveModeRaw,
                        driveModeWetRaw = inputs.driveMode.driveModeWetRaw,
                        gearBoxDriveMode = inputs.driveMode.gearBoxDriveMode,
                        is6DctGearbox = inputs.driveMode.is6DctGearbox,
                        lastAppliedKey = lastAppliedKey,
                        sourcePreference = inputs.sourcePreference,
                    )
                    val color = decision.shouldApplyColor
                    if (color == null) {
                        lastAppliedKey = decision.nextLastAppliedKey
                        return@collectLatest
                    }

                    var attempt = 0
                    while (currentCoroutineContext().isActive) {
                        val res = UniversalCanRepository.execute(
                            MbCanCommand.SetProperty(
                                MbCanKnownVehiclePropertyId.ATMO_LIGHT_COLOR,
                                color,
                            ),
                            recordInProfile = false,
                        )
                        if (res.success) {
                            lastAppliedKey = decision.nextLastAppliedKey
                            DclLogRecorder.log(
                                "AMBIENT_DRIVE_MODE",
                                "Applied ambient color=$color key=${decision.nextLastAppliedKey}",
                            )
                            break
                        }
                        attempt++
                        if (attempt > MAX_RETRIES) {
                            DclLogRecorder.log(
                                "AMBIENT_DRIVE_MODE",
                                "Failed to apply ambient color=$color after $attempt attempts: ${res.message}",
                            )
                            break
                        }
                        delay(RETRY_DELAY_MS)
                    }
                }
        }
    }
}
