package vad.dashing.tbox.phone

import com.mengbo.mbCan.defines.MBAudioSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.BackgroundService

class CallAudioRouteControllerTest {

    @Test
    fun shouldSwitchMbCanToHandsfree_onlyForDialingActiveHeld() {
        assertFalse(shouldSwitchMbCanToHandsfree(PhoneCallState.UNKNOWN))
        assertFalse(shouldSwitchMbCanToHandsfree(PhoneCallState.IDLE))
        assertFalse(shouldSwitchMbCanToHandsfree(PhoneCallState.INCOMING))
        assertTrue(shouldSwitchMbCanToHandsfree(PhoneCallState.DIALING))
        assertTrue(shouldSwitchMbCanToHandsfree(PhoneCallState.ACTIVE))
        assertTrue(shouldSwitchMbCanToHandsfree(PhoneCallState.HELD))
    }

    @Test
    fun shouldRestoreMbCanSource_onlyWhenSwitchedAndIdle() {
        assertFalse(shouldRestoreMbCanSource(PhoneCallState.IDLE, switchedToHandsfree = false))
        assertFalse(shouldRestoreMbCanSource(PhoneCallState.ACTIVE, switchedToHandsfree = true))
        assertFalse(shouldRestoreMbCanSource(PhoneCallState.DIALING, switchedToHandsfree = true))
        assertFalse(shouldRestoreMbCanSource(PhoneCallState.HELD, switchedToHandsfree = true))
        assertFalse(shouldRestoreMbCanSource(PhoneCallState.INCOMING, switchedToHandsfree = true))
        assertFalse(shouldRestoreMbCanSource(PhoneCallState.UNKNOWN, switchedToHandsfree = true))
        assertTrue(shouldRestoreMbCanSource(PhoneCallState.IDLE, switchedToHandsfree = true))
    }

    @Test
    fun resolveCallStateWhenProxyCallsUnavailable_preservesActiveCallUnlessLostOrDisconnected() {
        assertEquals(
            PhoneCallState.ACTIVE,
            resolveCallStateWhenProxyCallsUnavailable(
                previousState = PhoneCallState.ACTIVE,
                observerActive = true,
                proxyLost = true,
                hasCallExtra = true,
                hfpConnected = false,
            ),
        )
        assertEquals(
            PhoneCallState.IDLE,
            resolveCallStateWhenProxyCallsUnavailable(
                previousState = PhoneCallState.ACTIVE,
                observerActive = true,
                proxyLost = true,
                hasCallExtra = false,
                hfpConnected = true,
            ),
        )
        assertEquals(
            PhoneCallState.IDLE,
            resolveCallStateWhenProxyCallsUnavailable(
                previousState = PhoneCallState.DIALING,
                observerActive = false,
                proxyLost = true,
                hasCallExtra = false,
                hfpConnected = false,
            ),
        )
        assertEquals(
            PhoneCallState.IDLE,
            resolveCallStateWhenProxyCallsUnavailable(
                previousState = PhoneCallState.ACTIVE,
                observerActive = false,
                proxyLost = false,
                hasCallExtra = false,
                hfpConnected = false,
            ),
        )
        assertEquals(
            PhoneCallState.DIALING,
            resolveCallStateWhenProxyCallsUnavailable(
                previousState = PhoneCallState.DIALING,
                observerActive = false,
                proxyLost = false,
                hasCallExtra = false,
                hfpConnected = true,
            ),
        )
        assertEquals(
            PhoneCallState.ACTIVE,
            resolveCallStateWhenProxyCallsUnavailable(
                previousState = PhoneCallState.ACTIVE,
                observerActive = true,
                proxyLost = false,
                hasCallExtra = false,
                hfpConnected = true,
            ),
        )
        assertEquals(
            PhoneCallState.UNKNOWN,
            resolveCallStateWhenProxyCallsUnavailable(
                previousState = PhoneCallState.UNKNOWN,
                observerActive = false,
                proxyLost = false,
                hasCallExtra = false,
                hfpConnected = true,
            ),
        )
    }

    @Test
    fun resolveDesiredExperimentalRouteActive_onlyTogglesOnDefinitiveStatesAndRespectsSetting() {
        assertFalse(
            resolveDesiredExperimentalRouteActive(
                currentDesired = true,
                callState = PhoneCallState.ACTIVE,
                settingEnabled = false,
            ),
        )
        assertTrue(
            resolveDesiredExperimentalRouteActive(
                currentDesired = false,
                callState = PhoneCallState.DIALING,
                settingEnabled = true,
            ),
        )
        assertTrue(
            resolveDesiredExperimentalRouteActive(
                currentDesired = false,
                callState = PhoneCallState.ACTIVE,
                settingEnabled = true,
            ),
        )
        assertTrue(
            resolveDesiredExperimentalRouteActive(
                currentDesired = false,
                callState = PhoneCallState.HELD,
                settingEnabled = true,
            ),
        )
        assertFalse(
            resolveDesiredExperimentalRouteActive(
                currentDesired = true,
                callState = PhoneCallState.IDLE,
                settingEnabled = true,
            ),
        )
        assertTrue(
            resolveDesiredExperimentalRouteActive(
                currentDesired = true,
                callState = PhoneCallState.UNKNOWN,
                settingEnabled = true,
            ),
        )
        assertFalse(
            resolveDesiredExperimentalRouteActive(
                currentDesired = false,
                callState = PhoneCallState.INCOMING,
                settingEnabled = true,
            ),
        )
    }

    @Test
    fun resolveMbCanSourceToSave_keepsInitialNonHandsfreeSource() {
        assertEquals(
            MBAudioSource.eAUDIO_SOURCE_RADIO.value,
            resolveMbCanSourceToSave(
                currentSavedSource = null,
                observedSource = MBAudioSource.eAUDIO_SOURCE_RADIO.value,
            ),
        )
        assertEquals(
            MBAudioSource.eAUDIO_SOURCE_MEDIA.value,
            resolveMbCanSourceToSave(
                currentSavedSource = MBAudioSource.eAUDIO_SOURCE_MEDIA.value,
                observedSource = MBAudioSource.eAUDIO_SOURCE_RADIO.value,
            ),
        )
        assertNull(
            resolveMbCanSourceToSave(
                currentSavedSource = null,
                observedSource = MBAudioSource.eAUDIO_SOURCE_HANDSFREE.value,
            ),
        )
        assertNull(
            resolveMbCanSourceToSave(
                currentSavedSource = null,
                observedSource = -1,
            ),
        )
    }

    @Test
    fun resolveCallAudioRestoreTarget_restoresSavedOnlyWhileStillOnHandsfree() {
        val media = MBAudioSource.eAUDIO_SOURCE_MEDIA.value
        val radio = MBAudioSource.eAUDIO_SOURCE_RADIO.value
        val handsfree = MBAudioSource.eAUDIO_SOURCE_HANDSFREE.value

        assertEquals(radio, resolveCallAudioRestoreTarget(savedSource = radio, liveSource = handsfree))
        assertEquals(media, resolveCallAudioRestoreTarget(savedSource = null, liveSource = handsfree))
        assertEquals(radio, resolveCallAudioRestoreTarget(savedSource = radio, liveSource = null))
        assertNull(resolveCallAudioRestoreTarget(savedSource = radio, liveSource = media))
        assertNull(resolveCallAudioRestoreTarget(savedSource = null, liveSource = null))
    }

    @Test
    fun incomingCallRightWheelHelpers_matchKeyCode28AndIncomingOnly() {
        assertTrue(BackgroundService.isRightWheelJoyPress(keyCode = 28, keyAction = 0))
        assertFalse(BackgroundService.isRightWheelJoyPress(keyCode = 28, keyAction = 1))
        assertFalse(BackgroundService.isRightWheelJoyPress(keyCode = 582, keyAction = 0))

        assertTrue(BackgroundService.isRightWheelJoyRelease(keyCode = 28, keyAction = 1))
        assertFalse(BackgroundService.isRightWheelJoyRelease(keyCode = 28, keyAction = 0))
        assertFalse(BackgroundService.isRightWheelJoyRelease(keyCode = 33, keyAction = 1))

        assertTrue(BackgroundService.shouldInterceptIncomingCallWheel(PhoneCallState.INCOMING))
        assertFalse(BackgroundService.shouldInterceptIncomingCallWheel(PhoneCallState.IDLE))
        assertFalse(BackgroundService.shouldInterceptIncomingCallWheel(PhoneCallState.DIALING))
        assertFalse(BackgroundService.shouldInterceptIncomingCallWheel(PhoneCallState.ACTIVE))
        assertFalse(BackgroundService.shouldInterceptIncomingCallWheel(PhoneCallState.HELD))
        assertFalse(BackgroundService.shouldInterceptIncomingCallWheel(PhoneCallState.UNKNOWN))
    }
}
