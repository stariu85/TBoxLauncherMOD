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
import kotlinx.coroutines.flow.map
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

internal data class AmbientDriveModeColorDecision(
    val shouldApplyColor: Int?,
    val nextLastAppliedKey: String?,
)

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
): AmbientDriveModeColorDecision {
    if (!linkEnabled || !canAvailable || atmoLightMode != AmbientLightDomain.MODE_FORCE) {
        return AmbientDriveModeColorDecision(
            shouldApplyColor = null,
            nextLastAppliedKey = null,
        )
    }
    val driveMode = resolveDriveModeDisplayLabel(
        driveModeRaw = driveModeRaw,
        driveModeWetRaw = driveModeWetRaw,
        gearBoxDriveMode = gearBoxDriveMode,
        is6DCT = is6DctGearbox,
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

    private data class DriveModeInputs(
        val driveModeRaw: Int?,
        val driveModeWetRaw: Int?,
        val gearBoxDriveMode: String,
        val is6DctGearbox: Boolean,
    )

    private data class ObservedInputs(
        val linkEnabled: Boolean,
        val canAvailable: Boolean,
        val atmoLightMode: Int?,
        val driveMode: DriveModeInputs,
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

        val driveModeFlow = combine(
            UniversalCanRepository.carSettingsDriveMode,
            UniversalCanRepository.carSettingsDriveMode6dctWet,
            CanDataRepository.gearBoxDriveMode,
            CanDataRepository.is6DctGearbox,
        ) { driveRaw, driveWetRaw, gearBoxDriveMode, is6Dct ->
            DriveModeInputs(
                driveModeRaw = driveRaw,
                driveModeWetRaw = driveWetRaw,
                gearBoxDriveMode = gearBoxDriveMode,
                is6DctGearbox = is6Dct,
            )
        }

        scope.launch {
            combine(
                linkEnabledFlow,
                UniversalCanRepository.availability.map { it is MbCanAvailability.Available },
                UniversalCanRepository.atmoLightMode,
                driveModeFlow,
            ) { linkEnabled, canAvailable, atmoMode, driveMode ->
                ObservedInputs(
                    linkEnabled = linkEnabled,
                    canAvailable = canAvailable,
                    atmoLightMode = atmoMode,
                    driveMode = driveMode,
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
