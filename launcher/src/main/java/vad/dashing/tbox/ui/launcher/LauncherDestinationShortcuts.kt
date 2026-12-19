package vad.dashing.tbox.ui.launcher

import android.content.Intent
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import vad.dashing.tbox.R
import java.net.URI

internal const val LAUNCHER_DESTINATION_DEFAULT_HUE = 190f
internal const val LAUNCHER_DESTINATION_GRAPHITE = -1f
internal const val LAUNCHER_DESTINATION_LIGHT_GRAY = -2f

internal fun destinationHueColor(hue: Float): Color =
    Color.hsv(hue.coerceIn(0f, 360f), 0.72f, 0.95f)

internal fun destinationContentColor(colorValue: Float?, darkTheme: Boolean): Color = when (colorValue) {
    null -> if (darkTheme) Color(0xFFD1D5DB) else Color(0xFF374151)
    LAUNCHER_DESTINATION_GRAPHITE -> Color(0xFF374151)
    LAUNCHER_DESTINATION_LIGHT_GRAY -> Color(0xFFD1D5DB)
    else -> destinationHueColor(colorValue)
}

internal fun normalizeDestinationColorValue(value: Float?): Float? = when {
    value == null -> null
    value == LAUNCHER_DESTINATION_GRAPHITE || value == LAUNCHER_DESTINATION_LIGHT_GRAY -> value
    value.isFinite() -> value.coerceIn(0f, 360f)
    else -> null
}

internal data class LauncherDestinationSystemColorOption(
    val value: Float,
    val color: Color,
)

internal val LAUNCHER_DESTINATION_SYSTEM_COLORS = listOf(
    LauncherDestinationSystemColorOption(LAUNCHER_DESTINATION_GRAPHITE, Color(0xFF374151)),
    LauncherDestinationSystemColorOption(LAUNCHER_DESTINATION_LIGHT_GRAY, Color(0xFFD1D5DB)),
    LauncherDestinationSystemColorOption(190f, destinationHueColor(190f)),
    LauncherDestinationSystemColorOption(217f, destinationHueColor(217f)),
    LauncherDestinationSystemColorOption(145f, destinationHueColor(145f)),
    LauncherDestinationSystemColorOption(40f, destinationHueColor(40f)),
    LauncherDestinationSystemColorOption(0f, destinationHueColor(0f)),
    LauncherDestinationSystemColorOption(275f, destinationHueColor(275f)),
)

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
            "yandexnavi://build_route_on_map?lat_to=$latitude&lon_to=$longitude"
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

internal fun fallbackYandexMapsUrl(normalizedUrl: String): String? {
    if (!normalizedUrl.startsWith("yandexnavi://", ignoreCase = true)) return null
    return "yandexmaps://" + normalizedUrl.substring("yandexnavi://".length)
}

/**
 * Flags for delivering ACTION_VIEW deep links (e.g. yandexnavi://build_route_on_map)
 * to both cold-started and already running navigation tasks without resetting the task
 * or silently bringing the existing task to front without delivering the new URI.
 */
internal const val DESTINATION_VIEW_INTENT_FLAGS =
    Intent.FLAG_ACTIVITY_NEW_TASK or
        Intent.FLAG_ACTIVITY_CLEAR_TOP or
        Intent.FLAG_ACTIVITY_SINGLE_TOP

internal fun buildDestinationViewIntent(packageName: String, url: String): Intent =
    Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        setPackage(packageName)
        addFlags(DESTINATION_VIEW_INTENT_FLAGS)
    }
