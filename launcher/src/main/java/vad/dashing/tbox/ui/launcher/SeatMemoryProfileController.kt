package vad.dashing.tbox.ui.launcher

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vad.dashing.tbox.R
import vad.dashing.tbox.mbcan.MbCanCommand
import vad.dashing.tbox.mbcan.MbCanKnownVehiclePropertyId
import vad.dashing.tbox.mbcan.UniversalCanRepository

/**
 * Applies one stored driver mirror + seat memory slot through the same two stock
 * requests the ADAS DRV1..DRV3 buttons use.
 */
internal suspend fun applySeatMemoryProfile(slot: Int) {
    UniversalCanRepository.execute(
        MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.MIRROR_SET_DRIVER_MIRROR_LOCATION, slot)
    )
    UniversalCanRepository.execute(
        MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.SEAT_POSITION_CALLOUTREQ, slot)
    )
    delay(1000L)
    UniversalCanRepository.execute(
        MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.MIRROR_SET_DRIVER_MIRROR_LOCATION, 0)
    )
    UniversalCanRepository.execute(
        MbCanCommand.SetProperty(MbCanKnownVehiclePropertyId.SEAT_POSITION_CALLOUTREQ, 0)
    )
}

/** Outlives the composable so the release-to-0 requests still run after a tab/panel closes. */
private val SeatMemoryProfileScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

/**
 * Shared recall state for the ADAS DRV1..DRV3 bar, the shade memory tiles and the
 * Car Settings → Seats tab. Keeps the requested slot highlighted while the requests
 * are running, then clears it after the tail delay.
 */
@Stable
internal class SeatMemoryProfileController(
    private val context: Context,
) {
    var activeSlot by mutableStateOf<Int?>(null)
        private set
    private var job: Job? = null

    fun apply(slot: Int) {
        activeSlot = slot
        job?.cancel()
        Toast.makeText(
            context,
            context.getString(R.string.top_shade_seat_memory_toast, slot),
            Toast.LENGTH_SHORT,
        ).show()
        job = SeatMemoryProfileScope.launch {
            applySeatMemoryProfile(slot)
            delay(1500L)
            withContext(Dispatchers.Main.immediate) {
                if (activeSlot == slot) activeSlot = null
            }
        }
    }
}

@Composable
internal fun rememberSeatMemoryProfileController(): SeatMemoryProfileController {
    val context = LocalContext.current
    return remember(context) {
        SeatMemoryProfileController(context.applicationContext)
    }
}
