package vad.dashing.tbox.mbcan

import androidx.compose.runtime.Immutable

/** Door / tailgate / parking brake state for launcher and vehicle UI. */
@Immutable
data class VehicleBodyState(
    val doorFlOpen: Boolean = false,
    val doorFrOpen: Boolean = false,
    val doorRlOpen: Boolean = false,
    val doorRrOpen: Boolean = false,
    val tailgateOpen: Boolean = false,
    val hoodOpen: Boolean = false,
    val parkingBrakeOn: Boolean = false,
) {
    fun anyDoorOpen(): Boolean =
        doorFlOpen || doorFrOpen || doorRlOpen || doorRrOpen || tailgateOpen || hoodOpen
}

/**
 * OEM CEM body status observed on the Android 9 head unit:
 * 1 = closed, 2 = open. 0/other values are invalid/unknown and must not raise
 * a warning, otherwise every closed door is shown as open.
 */
internal fun decodeMbCanDoorByte(status: Byte, previousOpen: Boolean = false): Boolean {
    val v = status.toInt() and 0xFF
    return when (v) {
        2 -> true
        1 -> false
        else -> previousOpen
    }
}

internal fun decodeMbCanTrunkByte(status: Byte, previousOpen: Boolean = false): Boolean =
    decodeMbCanDoorByte(status, previousOpen)

/**
 * Decodes EPB (electronic parking brake) engagement on Android 9 mbCAN from:
 * - [epbActuatorSts]: `MBCanEpsStatus.getnEPB_ActuatorSts()` (`eMBCAN_VEHICLE_EPB_STATUS`, type 52):
 *   2 = clamped/applied (0 = released, 1 = clamping/released, 3 = releasing).
 * - [epbParkLampSts]: `MBCanVehicleBcmStatus.getEPBParkLampSts()` (`eMBCAN_VEHICLE_BCM_STATUS`, type 21):
 *   OEM CEM convention 2 = lamp ON (applied), 1 = lamp OFF (released), 0 = unknown.
 */
internal fun decodeMbCanParkingBrake(
    epbActuatorSts: Byte?,
    epbParkLampSts: Byte?,
    previousOn: Boolean = false,
): Boolean {
    val actuator = epbActuatorSts?.let { it.toInt() and 0xFF }
    val lamp = epbParkLampSts?.let { it.toInt() and 0xFF }
    if (actuator == 2 || lamp == 2) return true
    if (lamp == 1 || actuator == 0 || actuator == 1 || actuator == 3) return false
    return previousOn
}

internal fun decodeVhalDoorOpen(raw: Int?, previousOpen: Boolean = false): Boolean = when (raw) {
    2 -> true
    1 -> false
    else -> previousOpen
}
