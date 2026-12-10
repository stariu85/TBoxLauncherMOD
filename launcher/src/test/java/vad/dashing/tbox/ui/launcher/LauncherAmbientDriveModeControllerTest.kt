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
}
