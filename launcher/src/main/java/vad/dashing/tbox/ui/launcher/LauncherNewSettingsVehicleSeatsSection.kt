package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vad.dashing.tbox.R

/**
 * Car Settings → Seats: the same interactive driver/passenger seats as the ADAS
 * overlays, rendered at up to 2× their overlay size, with the seat memory profiles
 * in the left gutter and the stock mirror/seat adjustment button centered above.
 */
@Composable
internal fun NewSettingsVehicleSeatsSection(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val memoryController = rememberSeatMemoryProfileController()
    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        val sideColumnWidth = 88.dp
        val sideGap = 20.dp
        val seatGap = 40.dp
        val actionButtonHeight = 52.dp
        val actionButtonGap = 14.dp
        val actionButtonBlockHeight = actionButtonGap + actionButtonHeight
        val seatAspect = SEAT_VIEW_WIDTH / SEAT_VIEW_HEIGHT
        val seatWidth = resolveNewSettingsSeatWidth(
            maxWidth = maxWidth,
            maxHeight = maxHeight,
            sideColumnWidth = sideColumnWidth,
            sideGap = sideGap,
            seatGap = seatGap,
            actionButtonBlockHeight = actionButtonBlockHeight,
        )
        val seatHeight = seatWidth / seatAspect
        val buttonWidth = minOf(maxWidth, 900.dp)

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // Wide enough for the complete label in both Russian and English.
            Box(modifier = Modifier.width(buttonWidth)) {
                NewSettingsActionButton(
                    label = stringResource(R.string.new_settings_vehicle_seats_mirror_button),
                    onClick = {
                        closeVehicleSettingsOverlay(context, restoreHiddenApps = false)
                        launchMirrorAdjustSettingsEmbedded(context)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(actionButtonHeight),
                )
            }
            Spacer(modifier = Modifier.height(actionButtonGap))
            Box(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .width(sideColumnWidth)
                        .height(seatHeight),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    for (row in 0 until LAUNCHER_MEMORY_PRESET_COUNT / 2) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            for (column in 0 until 2) {
                                val slot = row * 2 + column + 1
                                SeatMemoryProfileButton(
                                    slot = slot,
                                    active = memoryController.activeSlot == slot,
                                    onClick = { memoryController.apply(slot) },
                                    width = 40.dp,
                                    height = 44.dp,
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(seatGap),
                    verticalAlignment = Alignment.Top,
                ) {
                    SeatAdjustmentControl(
                        spec = DriverSeatAdjustSpec,
                        seatWidth = seatWidth,
                        modifier = Modifier.width(seatWidth),
                        showHint = false,
                    )
                    SeatAdjustmentControl(
                        spec = PassengerSeatAdjustSpec,
                        seatWidth = seatWidth,
                        modifier = Modifier.width(seatWidth),
                        showHint = false,
                    )
                }
            }
            // Balances the action button above so the seats themselves stay exactly
            // in the vertical center of the tab.
            Spacer(modifier = Modifier.height(actionButtonBlockHeight))
        }
    }
}

/**
 * Overlay seats are 240dp wide; the settings tab may show them at up to 2×.
 * The result also fits the available width/height so the tab never clips and
 * leaves a symmetric gutter for the memory buttons on the left.
 */
internal fun resolveNewSettingsSeatWidth(
    maxWidth: Dp,
    maxHeight: Dp,
    sideColumnWidth: Dp = 88.dp,
    sideGap: Dp = 20.dp,
    seatGap: Dp = 40.dp,
    actionButtonBlockHeight: Dp = 66.dp,
): Dp {
    val seatAspect = SEAT_VIEW_WIDTH / SEAT_VIEW_HEIGHT
    val byWidth = ((maxWidth - (sideColumnWidth + sideGap) * 2 - seatGap) / 2)
        .coerceAtLeast(1.dp)
    val byHeight = ((maxHeight - actionButtonBlockHeight * 2) * seatAspect)
        .coerceAtLeast(1.dp)
    return minOf(480.dp, byWidth, byHeight)
}

@Composable
private fun SeatMemoryProfileButton(
    slot: Int,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 64.dp,
    height: Dp = 58.dp,
) {
    val shape = RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius)
    val background = if (active) {
        NewSettingsDesign.AccentColor.copy(alpha = 0.22f)
    } else {
        NewSettingsDesign.resolvedCardColor()
    }
    Box(
        modifier = modifier
            .size(width = width, height = height)
            .clip(shape)
            .background(background)
            .then(
                if (active) {
                    Modifier.border(1.5.dp, NewSettingsDesign.AccentColor, shape)
                } else {
                    Modifier
                }
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "M$slot",
            color = if (active) NewSettingsDesign.AccentColor else NewSettingsDesign.TextPrimaryColor,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
