package vad.dashing.tbox.ui.launcher

import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import vad.dashing.tbox.R
import java.net.URI

internal const val LAUNCHER_DESTINATION_DEFAULT_HUE = 190f

internal fun destinationHueColor(hue: Float): Color =
    Color.hsv(hue.coerceIn(0f, 360f), 0.72f, 0.95f)

internal data class LauncherDestinationIconOption(
    val key: String,
    @DrawableRes val drawableRes: Int,
)

internal val LAUNCHER_DESTINATION_ICONS = listOf(
    LauncherDestinationIconOption("house", R.drawable.ic_destination_house),
    LauncherDestinationIconOption("wrench", R.drawable.ic_destination_wrench),
    LauncherDestinationIconOption("tree", R.drawable.ic_destination_tree),
    LauncherDestinationIconOption("man", R.drawable.ic_destination_man),
    LauncherDestinationIconOption("wallet", R.drawable.ic_destination_wallet),
    LauncherDestinationIconOption("shopping_cart", R.drawable.ic_destination_shopping_cart),
    LauncherDestinationIconOption("shop", R.drawable.ic_destination_shop),
    LauncherDestinationIconOption("location", R.drawable.ic_destination_location),
    LauncherDestinationIconOption("heart", R.drawable.ic_destination_heart),
    LauncherDestinationIconOption("globe", R.drawable.ic_destination_globe),
    LauncherDestinationIconOption("clock", R.drawable.ic_destination_clock),
    LauncherDestinationIconOption("beer", R.drawable.ic_destination_beer),
    LauncherDestinationIconOption("basketball", R.drawable.ic_destination_basketball),
    LauncherDestinationIconOption("book", R.drawable.ic_destination_book),
    LauncherDestinationIconOption("briefcase", R.drawable.ic_destination_briefcase),
    LauncherDestinationIconOption("bank", R.drawable.ic_destination_bank),
    LauncherDestinationIconOption("building", R.drawable.ic_destination_building),
    LauncherDestinationIconOption("home", R.drawable.ic_destination_home),
    LauncherDestinationIconOption("swap", R.drawable.ic_swap_horizontal_circle),
)

@DrawableRes
internal fun destinationIconRes(key: String): Int =
    LAUNCHER_DESTINATION_ICONS.firstOrNull { it.key == key }?.drawableRes
        ?: R.drawable.ic_destination_location

private val DESTINATION_COORDINATES_PATTERN =
    Regex("^([+-]?\\d+(?:\\.\\d+)?)\\s*,\\s*([+-]?\\d+(?:\\.\\d+)?)$")

internal fun normalizeDestinationLink(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isBlank()) return null
    val coordinates = DESTINATION_COORDINATES_PATTERN.matchEntire(trimmed)
    if (coordinates != null) {
        val latitude = coordinates.groupValues[1]
        val longitude = coordinates.groupValues[2]
        val lat = latitude.toDouble()
        val lon = longitude.toDouble()
        return if (lat in -90.0..90.0 && lon in -180.0..180.0) {
            "geo:$latitude,$longitude"
        } else {
            null
        }
    }
    if (trimmed.any(Char::isWhitespace)) return null
    val hasScheme = Regex("^[A-Za-z][A-Za-z0-9+.-]*:").containsMatchIn(trimmed)
    val candidate = if (hasScheme) trimmed else "https://$trimmed"
    val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
    return when (uri.scheme?.lowercase()) {
        "http", "https" -> if (!uri.host.isNullOrBlank()) candidate else null
        "geo", "yandexnavi", "yandexmaps" -> {
            if (uri.schemeSpecificPart.isNotBlank()) candidate else null
        }
        else -> null
    }
}
