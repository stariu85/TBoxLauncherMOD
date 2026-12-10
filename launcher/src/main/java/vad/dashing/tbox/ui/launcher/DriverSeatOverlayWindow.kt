package vad.dashing.tbox.ui.launcher

import android.content.Context

internal object DriverSeatOverlayWindow {
    private val host = SeatAdjustOverlayHost(
        spec = DriverSeatAdjustSpec,
        hidePeer = { PassengerSeatOverlayWindow.hide() },
    )

    fun isShowing(): Boolean = host.isShowing()

    fun show(
        context: Context,
        onDismiss: () -> Unit = {},
    ): Boolean = host.show(context, onDismiss)

    fun hide(): Unit = host.hide()
}
