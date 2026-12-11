package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import vad.dashing.tbox.mbcan.AmbientLightDomain

class LauncherAmbientDriveModeControllerTest {

    @Test
    fun resolveDecision_requiresLinkEnabledCanAvailableAndForceMode() {
        val disabled = resolveAmbientDriveModeColorDecision(
            linkEnabled = false,
            canAvailable = true,
            atmoLightMode = AmbientLightDomain.MODE_FORCE,
            atmoLightColor = AmbientLightDomain.COLOR_PINK,
            driveModeRaw = 2, // ECO
            driveModeWetRaw = null,
            gearBoxDriveMode = "",
            is6DctGearbox = false,
            lastAppliedKey = "ECO:3",
        )
        assertNull(disabled.shouldApplyColor)
        assertNull(disabled.nextLastAppliedKey)

        val modeOnNotForce = resolveAmbientDriveModeColorDecision(
            linkEnabled = true,
            canAvailable = true,
            atmoLightMode = AmbientLightDomain.MODE_ON,
            atmoLightColor = AmbientLightDomain.COLOR_PINK,
            driveModeRaw = 2, // ECO
            driveModeWetRaw = null,
            gearBoxDriveMode = "",
            is6DctGearbox = false,
            lastAppliedKey = "ECO:3",
        )
        assertNull(modeOnNotForce.shouldApplyColor)
        assertNull(modeOnNotForce.nextLastAppliedKey)

        val canUnavailable = resolveAmbientDriveModeColorDecision(
            linkEnabled = true,
            canAvailable = false,
            atmoLightMode = AmbientLightDomain.MODE_FORCE,
            atmoLightColor = AmbientLightDomain.COLOR_PINK,
            driveModeRaw = 2,
            driveModeWetRaw = null,
            gearBoxDriveMode = "",
            is6DctGearbox = false,
            lastAppliedKey = "ECO:3",
        )
        assertNull(canUnavailable.shouldApplyColor)
        assertNull(canUnavailable.nextLastAppliedKey)
    }

    @Test
    fun resolveDecision_mapsAll7DctDriveModesToExpectedColors() {
        val cases = listOf(
            2 to AmbientLightDomain.COLOR_GREEN, // ECO
            0 to AmbientLightDomain.COLOR_BLUE, // NOR
            1 to AmbientLightDomain.COLOR_RED, // SPT
            3 to AmbientLightDomain.COLOR_CYAN, // SNOW
            4 to AmbientLightDomain.COLOR_ORANGE, // MUD
            5 to AmbientLightDomain.COLOR_YELLOW, // SAND
        )

        for ((raw, expectedColor) in cases) {
            val decision = resolveAmbientDriveModeColorDecision(
                linkEnabled = true,
                canAvailable = true,
                atmoLightMode = AmbientLightDomain.MODE_FORCE,
                atmoLightColor = AmbientLightDomain.COLOR_VIOLET,
                driveModeRaw = raw,
                driveModeWetRaw = null,
                gearBoxDriveMode = "",
                is6DctGearbox = false,
                lastAppliedKey = null,
            )
            assertEquals(expectedColor, decision.shouldApplyColor)
        }
    }

    @Test
    fun resolveDecision_skipsRedundantWriteWhenColorMatchesOrKeyAlreadyApplied() {
        val alreadySameColor = resolveAmbientDriveModeColorDecision(
            linkEnabled = true,
            canAvailable = true,
            atmoLightMode = AmbientLightDomain.MODE_FORCE,
            atmoLightColor = AmbientLightDomain.COLOR_RED,
            driveModeRaw = 1, // SPT
            driveModeWetRaw = null,
            gearBoxDriveMode = "",
            is6DctGearbox = false,
            lastAppliedKey = null,
        )
        assertNull(alreadySameColor.shouldApplyColor)
        assertEquals("SPT:6", alreadySameColor.nextLastAppliedKey)

        val alreadyAppliedKey = resolveAmbientDriveModeColorDecision(
            linkEnabled = true,
            canAvailable = true,
            atmoLightMode = AmbientLightDomain.MODE_FORCE,
            atmoLightColor = AmbientLightDomain.COLOR_PINK,
            driveModeRaw = 1, // SPT
            driveModeWetRaw = null,
            gearBoxDriveMode = "",
            is6DctGearbox = false,
            lastAppliedKey = "SPT:6",
        )
        assertNull(alreadyAppliedKey.shouldApplyColor)
        assertEquals("SPT:6", alreadyAppliedKey.nextLastAppliedKey)
    }

    @Test
    fun resolveDecision_uses6DctWetAndGearboxFallback() {
        val wetEco = resolveAmbientDriveModeColorDecision(
            linkEnabled = true,
            canAvailable = true,
            atmoLightMode = AmbientLightDomain.MODE_FORCE,
            atmoLightColor = AmbientLightDomain.COLOR_BLUE,
            driveModeRaw = 0, // NOR on std, ignored on 6DCT when wetRaw present
            driveModeWetRaw = 1, // ECO on 6DCT
            gearBoxDriveMode = "",
            is6DctGearbox = true,
            lastAppliedKey = null,
        )
        assertEquals(AmbientLightDomain.COLOR_GREEN, wetEco.shouldApplyColor)
        assertEquals("ECO:3", wetEco.nextLastAppliedKey)

        val gearboxFallback = resolveAmbientDriveModeColorDecision(
            linkEnabled = true,
            canAvailable = true,
            atmoLightMode = AmbientLightDomain.MODE_FORCE,
            atmoLightColor = AmbientLightDomain.COLOR_BLUE,
            driveModeRaw = null,
            driveModeWetRaw = null,
            gearBoxDriveMode = "SPT",
            is6DctGearbox = true,
            lastAppliedKey = null,
        )
        assertEquals(AmbientLightDomain.COLOR_RED, gearboxFallback.shouldApplyColor)
        assertEquals("SPT:6", gearboxFallback.nextLastAppliedKey)
    }

    @Test
    fun resolveDecision_smartModeFollowsAutomaticGearboxCanTransitions() {
        val eco = resolveAmbientDriveModeColorDecision(
            linkEnabled = true,
            canAvailable = true,
            atmoLightMode = AmbientLightDomain.MODE_FORCE,
            atmoLightColor = AmbientLightDomain.COLOR_BLUE,
            driveModeRaw = 6, // SMART
            driveModeWetRaw = null,
            gearBoxDriveMode = "ECO",
            is6DctGearbox = false,
            lastAppliedKey = null,
        )
        assertEquals(AmbientLightDomain.COLOR_GREEN, eco.shouldApplyColor)
        assertEquals("ECO:3", eco.nextLastAppliedKey)

        val sport = resolveAmbientDriveModeColorDecision(
            linkEnabled = true,
            canAvailable = true,
            atmoLightMode = AmbientLightDomain.MODE_FORCE,
            atmoLightColor = AmbientLightDomain.COLOR_GREEN,
            driveModeRaw = 6, // SMART stays 6
            driveModeWetRaw = null,
            gearBoxDriveMode = "SPT",
            is6DctGearbox = false,
            lastAppliedKey = eco.nextLastAppliedKey,
        )
        assertEquals(AmbientLightDomain.COLOR_RED, sport.shouldApplyColor)
        assertEquals("SPT:6", sport.nextLastAppliedKey)

        val normal = resolveAmbientDriveModeColorDecision(
            linkEnabled = true,
            canAvailable = true,
            atmoLightMode = AmbientLightDomain.MODE_FORCE,
            atmoLightColor = AmbientLightDomain.COLOR_RED,
            driveModeRaw = 6,
            driveModeWetRaw = null,
            gearBoxDriveMode = "NOR",
            is6DctGearbox = false,
            lastAppliedKey = sport.nextLastAppliedKey,
        )
        assertEquals(AmbientLightDomain.COLOR_BLUE, normal.shouldApplyColor)
        assertEquals("NOR:1", normal.nextLastAppliedKey)

        val unknownCanInSmart = resolveAmbientDriveModeColorDecision(
            linkEnabled = true,
            canAvailable = true,
            atmoLightMode = AmbientLightDomain.MODE_FORCE,
            atmoLightColor = AmbientLightDomain.COLOR_BLUE,
            driveModeRaw = 6,
            driveModeWetRaw = null,
            gearBoxDriveMode = "N/A",
            is6DctGearbox = false,
            lastAppliedKey = normal.nextLastAppliedKey,
        )
        assertNull(unknownCanInSmart.shouldApplyColor)
        assertNull(unknownCanInSmart.nextLastAppliedKey)
    }

    @Test
    fun resolveDecision_6DctAutomaticGearboxCanOverridesStaleWetTxProperty() {
        val initial = AmbientDriveModeInputs(
            driveModeRaw = 0,
            driveModeWetRaw = 0, // stale TX SPT
            gearBoxDriveMode = "SPT",
            is6DctGearbox = true,
        )
        val pref0 = resolveNextAmbientDriveModeSourcePreference(
            previous = null,
            current = initial,
            previousPreference = AmbientDriveModeSourcePreference.AUTO,
        )
        assertEquals(AmbientDriveModeSourcePreference.AUTO, pref0)

        // Car automatically switches to NOR on CAN 0x300 while driveModeWetRaw stays 0 (SPT).
        val autoNormal = initial.copy(gearBoxDriveMode = "NOR")
        val pref1 = resolveNextAmbientDriveModeSourcePreference(
            previous = initial,
            current = autoNormal,
            previousPreference = pref0,
        )
        assertEquals(AmbientDriveModeSourcePreference.PREFER_GEARBOX_CAN, pref1)

        val decision = resolveAmbientDriveModeColorDecision(
            linkEnabled = true,
            canAvailable = true,
            atmoLightMode = AmbientLightDomain.MODE_FORCE,
            atmoLightColor = AmbientLightDomain.COLOR_RED,
            driveModeRaw = autoNormal.driveModeRaw,
            driveModeWetRaw = autoNormal.driveModeWetRaw,
            gearBoxDriveMode = autoNormal.gearBoxDriveMode,
            is6DctGearbox = true,
            lastAppliedKey = "SPT:6",
            sourcePreference = pref1,
        )
        assertEquals(AmbientLightDomain.COLOR_BLUE, decision.shouldApplyColor)
        assertEquals("NOR:1", decision.nextLastAppliedKey)

        // Manual tap to ECO updates driveModeWetRaw=1 before CAN 0x300 catches up.
        val manualEco = autoNormal.copy(driveModeWetRaw = 1)
        val pref2 = resolveNextAmbientDriveModeSourcePreference(
            previous = autoNormal,
            current = manualEco,
            previousPreference = pref1,
        )
        assertEquals(AmbientDriveModeSourcePreference.PREFER_PROPERTY, pref2)

        val manualDecision = resolveAmbientDriveModeColorDecision(
            linkEnabled = true,
            canAvailable = true,
            atmoLightMode = AmbientLightDomain.MODE_FORCE,
            atmoLightColor = AmbientLightDomain.COLOR_BLUE,
            driveModeRaw = manualEco.driveModeRaw,
            driveModeWetRaw = manualEco.driveModeWetRaw,
            gearBoxDriveMode = manualEco.gearBoxDriveMode,
            is6DctGearbox = true,
            lastAppliedKey = decision.nextLastAppliedKey,
            sourcePreference = pref2,
        )
        assertEquals(AmbientLightDomain.COLOR_GREEN, manualDecision.shouldApplyColor)
        assertEquals("ECO:3", manualDecision.nextLastAppliedKey)
    }

    @Test
    fun resolveDecision_7DctAutomaticGearboxCanSwitchUpdatesEvenIfPropertyIsStale() {
        val initial = AmbientDriveModeInputs(
            driveModeRaw = 1, // SPT
            driveModeWetRaw = null,
            gearBoxDriveMode = "SPT",
            is6DctGearbox = false,
        )
        val pref0 = resolveNextAmbientDriveModeSourcePreference(
            previous = null,
            current = initial,
            previousPreference = AmbientDriveModeSourcePreference.AUTO,
        )
        // Car automatically switches SPT -> NOR in CAN 0x300 while driveModeRaw stays 1.
        val autoNormal = initial.copy(gearBoxDriveMode = "NOR")
        val pref1 = resolveNextAmbientDriveModeSourcePreference(
            previous = initial,
            current = autoNormal,
            previousPreference = pref0,
        )
        assertEquals(AmbientDriveModeSourcePreference.PREFER_GEARBOX_CAN, pref1)

        val decision = resolveAmbientDriveModeColorDecision(
            linkEnabled = true,
            canAvailable = true,
            atmoLightMode = AmbientLightDomain.MODE_FORCE,
            atmoLightColor = AmbientLightDomain.COLOR_RED,
            driveModeRaw = autoNormal.driveModeRaw,
            driveModeWetRaw = autoNormal.driveModeWetRaw,
            gearBoxDriveMode = autoNormal.gearBoxDriveMode,
            is6DctGearbox = false,
            lastAppliedKey = "SPT:6",
            sourcePreference = pref1,
        )
        assertEquals(AmbientLightDomain.COLOR_BLUE, decision.shouldApplyColor)
        assertEquals("NOR:1", decision.nextLastAppliedKey)
    }

    @Test
    fun resolveDecision_7DctOffroadModeIsNotOverriddenByCanNormal() {
        val initial = AmbientDriveModeInputs(
            driveModeRaw = 1, // SPT
            driveModeWetRaw = null,
            gearBoxDriveMode = "SPT",
            is6DctGearbox = false,
        )
        // User selects SNOW (3); CAN 0x300 reports NOR because 0x300 has no SNOW value.
        val snowSelected = initial.copy(driveModeRaw = 3)
        val pref1 = resolveNextAmbientDriveModeSourcePreference(
            previous = initial,
            current = snowSelected,
            previousPreference = AmbientDriveModeSourcePreference.AUTO,
        )
        val snowSettledCan = snowSelected.copy(gearBoxDriveMode = "NOR")
        val pref2 = resolveNextAmbientDriveModeSourcePreference(
            previous = snowSelected,
            current = snowSettledCan,
            previousPreference = pref1,
        )
        val decision = resolveAmbientDriveModeColorDecision(
            linkEnabled = true,
            canAvailable = true,
            atmoLightMode = AmbientLightDomain.MODE_FORCE,
            atmoLightColor = AmbientLightDomain.COLOR_RED,
            driveModeRaw = snowSettledCan.driveModeRaw,
            driveModeWetRaw = snowSettledCan.driveModeWetRaw,
            gearBoxDriveMode = snowSettledCan.gearBoxDriveMode,
            is6DctGearbox = false,
            lastAppliedKey = "SPT:6",
            sourcePreference = pref2,
        )
        assertEquals(AmbientLightDomain.COLOR_CYAN, decision.shouldApplyColor)
        assertEquals("SNOW:2", decision.nextLastAppliedKey)
    }
}
