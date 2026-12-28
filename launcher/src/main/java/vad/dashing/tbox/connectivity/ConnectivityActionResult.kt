package vad.dashing.tbox.connectivity

data class ConnectivityActionResult(
    val success: Boolean,
    val message: String,
) {
    companion object {
        fun ok(message: String): ConnectivityActionResult =
            ConnectivityActionResult(success = true, message = message)

        fun failure(message: String): ConnectivityActionResult =
            ConnectivityActionResult(success = false, message = message)
    }
}
