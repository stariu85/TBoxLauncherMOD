package vad.dashing.tbox.mbcan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.HeadUnitCanMode
import vad.dashing.tbox.ui.launcher.HeadUnitBrightnessDomain

class CarSettingsDomainsTest {

    @Test
    fun audioDomain_encodesAndDecodesSpeedVolumeAndBalance() {
        assertEquals(CarSettingsAudioDomain.VOLUME_SPEED_UI_OFF, CarSettingsAudioDomain.decodeVolumeSpeedMbCan(0))
        assertEquals(CarSettingsAudioDomain.VOLUME_SPEED_UI_HIGH, CarSettingsAudioDomain.decodeVolumeSpeedMbCan(3))
        assertNull(CarSettingsAudioDomain.decodeVolumeSpeedMbCan(4))

        assertEquals(0, CarSettingsAudioDomain.encodeVolumeSpeedMbCan(CarSettingsAudioDomain.VOLUME_SPEED_UI_OFF))
        assertEquals(3, CarSettingsAudioDomain.encodeVolumeSpeedMbCan(CarSettingsAudioDomain.VOLUME_SPEED_UI_HIGH))
        assertNull(CarSettingsAudioDomain.encodeVolumeSpeedMbCan(0))

        assertEquals(1, CarSettingsAudioDomain.decodeVolumeSpeedVhal(1))
        assertEquals(4, CarSettingsAudioDomain.encodeVolumeSpeedVhal(4))
        assertNull(CarSettingsAudioDomain.decodeVolumeSpeedVhal(0))

        assertEquals(-7, CarSettingsAudioDomain.decodeBalanceFader(0))
        assertEquals(0, CarSettingsAudioDomain.decodeBalanceFader(7))
        assertEquals(7, CarSettingsAudioDomain.decodeBalanceFader(14))
        assertNull(CarSettingsAudioDomain.decodeBalanceFader(15))

        assertEquals(0, CarSettingsAudioDomain.encodeBalanceFader(-7))
        assertEquals(7, CarSettingsAudioDomain.encodeBalanceFader(0))
        assertEquals(14, CarSettingsAudioDomain.encodeBalanceFader(7))
        assertNull(CarSettingsAudioDomain.encodeBalanceFader(8))
    }

    @Test
    fun adasDomain_encodesAndDecodesFcwLdwAndAccTimeGap() {
        assertEquals(FcwSensitivity.Far, CarSettingsAdasDomain.decodeFcwSensitivityMbCan(3))
        assertEquals(FcwSensitivity.Standard, CarSettingsAdasDomain.decodeFcwSensitivityMbCan(1))
        assertEquals(FcwSensitivity.Near, CarSettingsAdasDomain.decodeFcwSensitivityMbCan(2))
        assertNull(CarSettingsAdasDomain.decodeFcwSensitivityMbCan(0))
        assertEquals(3, CarSettingsAdasDomain.encodeFcwSensitivityVhal(FcwSensitivity.Far))

        assertEquals(LdwSensitivity.High, CarSettingsAdasDomain.decodeLdwSensitivityVhal(1))
        assertEquals(LdwSensitivity.Low, CarSettingsAdasDomain.decodeLdwSensitivityVhal(0))
        assertNull(CarSettingsAdasDomain.decodeLdwSensitivityVhal(2))

        assertEquals(AccTimeGap.Medium, CarSettingsAdasDomain.decodeAccTimeGapStatus(0))
        assertEquals(AccTimeGap.Far, CarSettingsAdasDomain.decodeAccTimeGapStatus(1))
        assertEquals(AccTimeGap.Near, CarSettingsAdasDomain.decodeAccTimeGapStatus(2))
        assertNull(CarSettingsAdasDomain.decodeAccTimeGapStatus(3))

        assertEquals(1, CarSettingsAdasDomain.encodeAccTimeGapRequest(AccTimeGap.Medium))
        assertEquals(2, CarSettingsAdasDomain.encodeAccTimeGapRequest(AccTimeGap.Far))
        assertEquals(3, CarSettingsAdasDomain.encodeAccTimeGapRequest(AccTimeGap.Near))
    }

    @Test
    fun locksLightsDomain_handlesFollowMeHomeRemoteFeedbackBeamAndTurnFlash() {
        assertEquals(FollowMeHomeMode.Sec30, FollowMeHomeMode.fromMbCanRaw(30))
        assertEquals(FollowMeHomeMode.Sec60, FollowMeHomeMode.fromVhalRaw(2))
        assertEquals(FollowMeHomeMode.Off, FollowMeHomeMode.fromVhalRaw(3))
        assertNull(FollowMeHomeMode.fromVhalRaw(0))

        assertEquals(
            CarSettingsLocksLightsDomain.REMOTE_LOCK_FEEDBACK_LIGHT_HORN,
            CarSettingsLocksLightsDomain.decodeRemoteLockFeedbackVhal(0),
        )
        assertEquals(
            1,
            CarSettingsLocksLightsDomain.encodeRemoteLockFeedbackVhal(
                CarSettingsLocksLightsDomain.REMOTE_LOCK_FEEDBACK_LIGHT_HORN,
            ),
        )
        assertEquals(2, CarSettingsLocksLightsDomain.encodeRemoteLockFeedbackVhal(CarSettingsLocksLightsDomain.REMOTE_LOCK_FEEDBACK_LIGHT))
        assertEquals(3, CarSettingsLocksLightsDomain.encodeRemoteLockFeedbackVhal(CarSettingsLocksLightsDomain.REMOTE_LOCK_FEEDBACK_HORN))

        assertEquals(4, CarSettingsLocksLightsDomain.decodeLowBeamHeightVhal(0))
        assertEquals(1, CarSettingsLocksLightsDomain.decodeLowBeamHeightVhal(3))
        assertEquals(4, CarSettingsLocksLightsDomain.encodeLowBeamHeightVhal(1))
        assertEquals(1, CarSettingsLocksLightsDomain.encodeLowBeamHeightVhal(4))

        assertEquals(1, CarSettingsLocksLightsDomain.decodeTurnFlashCountVhal(0))
        assertEquals(3, CarSettingsLocksLightsDomain.decodeTurnFlashCountVhal(2))
        assertEquals(3, CarSettingsLocksLightsDomain.turnFlashCountBlinks(1))
        assertEquals(5, CarSettingsLocksLightsDomain.turnFlashCountBlinks(2))
        assertEquals(7, CarSettingsLocksLightsDomain.turnFlashCountBlinks(3))
    }

    @Test
    fun hudAndBrightnessDomain_encodesOverspeedAndHuBrightness() {
        assertEquals(30, CarSettingsHudDomain.decodeOverspeedKmh(0))
        assertEquals(120, CarSettingsHudDomain.decodeOverspeedKmh(18))
        assertEquals(170, CarSettingsHudDomain.decodeOverspeedKmh(28))
        assertNull(CarSettingsHudDomain.decodeOverspeedKmh(29))

        assertEquals(0, CarSettingsHudDomain.encodeOverspeedKmh(30))
        assertEquals(18, CarSettingsHudDomain.encodeOverspeedKmh(120))
        assertEquals(28, CarSettingsHudDomain.encodeOverspeedKmh(170))
        assertNull(CarSettingsHudDomain.encodeOverspeedKmh(175))
        assertNull(CarSettingsHudDomain.encodeOverspeedKmh(32))
        assertNull(CarSettingsHudDomain.encodeOverspeedKmh(25))

        assertEquals(1, HeadUnitBrightnessDomain.decodeUiLevel(10))
        assertEquals(8, HeadUnitBrightnessDomain.decodeUiLevel(80))
        assertEquals(10, HeadUnitBrightnessDomain.decodeUiLevel(100))
        assertEquals(10, HeadUnitBrightnessDomain.encodeRawLevel(1))
        assertEquals(100, HeadUnitBrightnessDomain.encodeRawLevel(10))
    }

    @Test
    fun ambientAndClimateAndSlaDomains_decodeAndEncodeCorrectly() {
        assertEquals(1, AmbientLightDomain.brightnessRawForLevel(1, android10 = false))
        assertEquals(0, AmbientLightDomain.brightnessRawForLevel(1, android10 = true))
        assertEquals(8, AmbientLightDomain.brightnessRawForLevel(8, android10 = false))
        assertEquals(7, AmbientLightDomain.brightnessRawForLevel(8, android10 = true))
        assertEquals(8, AmbientLightDomain.brightnessLevelFromRaw(7, android10 = true))
        assertEquals(8, AmbientLightDomain.brightnessLevelFromRaw(8, android10 = false))

        assertEquals(AmbientLightDomain.COLOR_GREEN, AmbientLightDomain.colorForDriveMode("ECO"))
        assertEquals(AmbientLightDomain.COLOR_BLUE, AmbientLightDomain.colorForDriveMode("NOR"))
        assertEquals(AmbientLightDomain.COLOR_RED, AmbientLightDomain.colorForDriveMode("SPT"))
        assertEquals(AmbientLightDomain.COLOR_CYAN, AmbientLightDomain.colorForDriveMode("SNOW"))
        assertEquals(AmbientLightDomain.COLOR_ORANGE, AmbientLightDomain.colorForDriveMode("MUD"))
        assertEquals(AmbientLightDomain.COLOR_YELLOW, AmbientLightDomain.colorForDriveMode("SAND"))
        assertNull(AmbientLightDomain.colorForDriveMode("SMART"))
        assertNull(AmbientLightDomain.colorForDriveMode(""))

        assertEquals(HvacCustomMode.Eco, HvacCustomMode.fromMbCanRaw(1))
        assertEquals(HvacCustomMode.Comfort, HvacCustomMode.fromVhalRaw(1))
        assertEquals(HvacCustomMode.Strong, HvacCustomMode.fromVhalRaw(2))
        assertEquals(HvacCustomMode.Comfort, nextHvacCustomMode(HvacCustomMode.Eco))
        assertEquals(HvacCustomMode.Strong, nextHvacCustomMode(HvacCustomMode.Comfort))
        assertEquals(HvacCustomMode.Eco, nextHvacCustomMode(HvacCustomMode.Strong))
        assertEquals(HvacCustomMode.Eco, nextHvacCustomMode(null))

        assertEquals(MbCanBinaryState.On, SlaSpeedLimitDomain.decodeSlaOnOffRaw(SlaSpeedLimitDomain.SLA_SWITCH_ON))
        assertEquals(MbCanBinaryState.Off, SlaSpeedLimitDomain.decodeSlaOnOffRaw(SlaSpeedLimitDomain.SLA_SWITCH_OFF))
        assertEquals(MbCanBinaryState.On, SlaSpeedLimitDomain.decodeSlaOnOffVhalRaw(1))
        assertEquals(MbCanBinaryState.Off, SlaSpeedLimitDomain.decodeSlaOnOffVhalRaw(0))
        assertEquals(SlaSpeedLimitDomain.SLA_SWITCH_ON, SlaSpeedLimitDomain.encodeSlaSwitchOn(true))
        assertEquals(SlaSpeedLimitDomain.SLA_SWITCH_OFF, SlaSpeedLimitDomain.encodeSlaSwitchOn(false))
    }

    @Test
    fun bodyComfortDomain_handlesShadeRoofWindowsAndBytes() {
        assertEquals(1, BodyComfortDomain.percentToWrite(0))
        assertEquals(6, BodyComfortDomain.percentToWrite(50))
        assertEquals(11, BodyComfortDomain.percentToWrite(100))

        assertTrue(BodyComfortDomain.shadeRoofTilted(BodyComfortDomain.SUNROOF_STATUS_TILT))
        assertTrue(BodyComfortDomain.shadeRoofTilted(MbCanKnownVehiclePropertyId.SUNROOF_TILT))
        assertEquals(
            BodyComfortDomain.roofTiltWriteValues,
            BodyComfortDomain.selectedShadeRoofWriteValues(
                raw = BodyComfortDomain.SUNROOF_STATUS_TILT,
                lastCommand = null,
                allowTilt = true,
            ),
        )

        assertEquals(WindowPanePosition.Closed, BodyComfortDomain.decodeWindowA10Status(1))
        assertEquals(WindowPanePosition.Open, BodyComfortDomain.decodeWindowA10Status(2))
        assertNull(BodyComfortDomain.decodeWindowA10Status(9))

        assertEquals(20, BodyComfortDomain.nearestWindowA9Step(18))
        assertEquals(80, BodyComfortDomain.nearestWindowA9Step(75))
        assertTrue(BodyComfortWrite.isAllowedWindowValue(80, android10 = false))
        assertFalse(BodyComfortWrite.isAllowedWindowValue(50, android10 = false))
        assertTrue(BodyComfortWrite.isAllowedWindowValue(MbCanKnownVehiclePropertyId.WINDOW_A10_VENT, android10 = true))
        assertEquals(
            BodyComfortWrite.WINDOW_A9_PERCENT_STEPS,
            BodyComfortWrite.windowValues(HeadUnitCanMode.Android9MbCan),
        )

        val flOnly = BodyComfortWrite.a9WindowBytes(MbCanKnownVehiclePropertyId.WINDOW_FL_POS, 20)
        assertEquals(BodyComfortWrite.A9WindowBytes(fr = -1, fl = 20, rr = -1, rl = -1), flOnly)
        val all = BodyComfortWrite.a9WindowBytes(MbCanKnownVehiclePropertyId.WINDOW_POS, 0)
        assertEquals(BodyComfortWrite.A9WindowBytes(fr = 0, fl = 0, rr = 0, rl = 0), all)
    }

    @Test
    fun firmwareVehicleJsonMapper_separatesAudioIdsFromVehicleIds() {
        assertEquals(
            FirmwareVehicleJsonMapper.VHAL_AUDIO_VOL_VSC_MOD_REQ_ID,
            FirmwareVehicleJsonMapper.resolveAudioWritePropertyId(MbCanKnownAudioPropertyId.VOLUME_SPEED),
        )
        assertEquals(
            FirmwareVehicleJsonMapper.VHAL_AUDIO_VOL_VSC_MOD_REQ_ID,
            FirmwareVehicleJsonMapper.resolveAudioReadPropertyId(MbCanKnownAudioPropertyId.VOLUME_SPEED),
        )
        // Must not collide with vehicle write ID 13 (DOW_SWITCH)
        assertTrue(
            FirmwareVehicleJsonMapper.resolveWritePropertyId(MbCanKnownVehiclePropertyId.DOW_SWITCH) !=
                FirmwareVehicleJsonMapper.resolveAudioWritePropertyId(MbCanKnownAudioPropertyId.VOLUME_SPEED),
        )
        assertEquals(
            listOf(289415306, 289415307, 289415305, 289415312),
            FirmwareVehicleJsonMapper.resolveWindowWritePropertyIds(MbCanKnownVehiclePropertyId.WINDOW_POS),
        )
    }
}
