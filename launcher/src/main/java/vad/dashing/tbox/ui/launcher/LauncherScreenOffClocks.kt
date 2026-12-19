package vad.dashing.tbox.ui.launcher

import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

internal enum class ScreenOffDateFormatMode(val code: Int) {
    WEEKDAY_DATE_WORDS(0),
    DATE_WORDS_WEEKDAY(1),
    WEEKDAY_DATE_NUMERIC(2),
    DATE_NUMERIC_WEEKDAY(3);

    fun next(): ScreenOffDateFormatMode =
        entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromCode(code: Int): ScreenOffDateFormatMode =
            entries.firstOrNull { it.code == code } ?: WEEKDAY_DATE_WORDS
    }
}

internal enum class ScreenOffClockStyle(
    val code: Int,
    val hasSeconds: Boolean,
) {
    DIGITAL_CLASSIC(code = 0, hasSeconds = false),
    DIGITAL_TALL_GLASS(code = 5, hasSeconds = false),
    ANALOG_CONCENTRIC_NEON(code = 1, hasSeconds = true),
    ANALOG_MINIMAL_WHITE(code = 2, hasSeconds = true),
    ANALOG_STATION_WHITE(code = 3, hasSeconds = true),
    DIGITAL_RING_CYAN(code = 4, hasSeconds = false);

    fun next(): ScreenOffClockStyle =
        entries[(ordinal + 1) % entries.size]

    companion object {
        fun fromCode(code: Int): ScreenOffClockStyle =
            entries.firstOrNull { it.code == code } ?: DIGITAL_CLASSIC
    }
}

internal data class ScreenOffClockAngles(
    val hourDegrees: Float,
    val minuteDegrees: Float,
    val secondDegrees: Float,
    val ringHourSweepDegrees: Float,
    val ringMinuteSweepDegrees: Float,
)

internal fun calculateScreenOffClockAngles(
    timeMillis: Long,
    timeZone: TimeZone = TimeZone.getDefault(),
): ScreenOffClockAngles {
    val calendar = Calendar.getInstance(timeZone).apply {
        timeInMillis = timeMillis
    }
    val hour12 = calendar.get(Calendar.HOUR)
    val minute = calendar.get(Calendar.MINUTE)
    val second = calendar.get(Calendar.SECOND)

    val hourDegrees = ((hour12 + minute / 60f + second / 3600f) / 12f) * 360f
    val minuteDegrees = ((minute + second / 60f) / 60f) * 360f
    val secondDegrees = (second / 60f) * 360f
    val ringHourSweepDegrees = ((hour12 + minute / 60f) / 12f) * 360f
    val ringMinuteSweepDegrees = (minute / 60f) * 360f

    return ScreenOffClockAngles(
        hourDegrees = hourDegrees,
        minuteDegrees = minuteDegrees,
        secondDegrees = secondDegrees,
        ringHourSweepDegrees = ringHourSweepDegrees,
        ringMinuteSweepDegrees = ringMinuteSweepDegrees,
    )
}

internal fun formatScreenOffClockTime(
    timeMillis: Long,
    is24Hour: Boolean,
    locale: Locale = Locale.getDefault(),
): String {
    val pattern = if (is24Hour) "HH:mm" else "h:mm"
    return SimpleDateFormat(pattern, locale).format(Date(timeMillis))
}

internal fun formatScreenOffClockDate(
    timeMillis: Long,
    mode: ScreenOffDateFormatMode,
    locale: Locale = Locale.getDefault(),
): String {
    val (weekday, datePart) = extractScreenOffDateParts(timeMillis, mode, locale)
    val combined = when (mode) {
        ScreenOffDateFormatMode.WEEKDAY_DATE_WORDS,
        ScreenOffDateFormatMode.WEEKDAY_DATE_NUMERIC,
        -> "$weekday, $datePart"

        ScreenOffDateFormatMode.DATE_WORDS_WEEKDAY,
        ScreenOffDateFormatMode.DATE_NUMERIC_WEEKDAY,
        -> "$datePart, $weekday"
    }
    return capitalizeFirstChar(combined, locale)
}

internal fun formatScreenOffClockDateLines(
    timeMillis: Long,
    mode: ScreenOffDateFormatMode,
    locale: Locale = Locale.getDefault(),
): Pair<String, String> {
    val (weekday, datePart) = extractScreenOffDateParts(timeMillis, mode, locale)
    val weekdayCap = capitalizeFirstChar(weekday, locale)
    val dateCap = capitalizeFirstChar(datePart, locale)
    return when (mode) {
        ScreenOffDateFormatMode.WEEKDAY_DATE_WORDS,
        ScreenOffDateFormatMode.WEEKDAY_DATE_NUMERIC,
        -> weekdayCap to dateCap

        ScreenOffDateFormatMode.DATE_WORDS_WEEKDAY,
        ScreenOffDateFormatMode.DATE_NUMERIC_WEEKDAY,
        -> dateCap to weekdayCap
    }
}

private fun extractScreenOffDateParts(
    timeMillis: Long,
    mode: ScreenOffDateFormatMode,
    locale: Locale,
): Pair<String, String> {
    val date = Date(timeMillis)
    val weekday = SimpleDateFormat("EEEE", locale).format(date)
    val datePart = when (mode) {
        ScreenOffDateFormatMode.WEEKDAY_DATE_WORDS,
        ScreenOffDateFormatMode.DATE_WORDS_WEEKDAY,
        -> SimpleDateFormat("d MMMM", locale).format(date)

        ScreenOffDateFormatMode.WEEKDAY_DATE_NUMERIC,
        ScreenOffDateFormatMode.DATE_NUMERIC_WEEKDAY,
        -> SimpleDateFormat("dd.MM.yyyy", locale).format(date)
    }
    return weekday to datePart
}

private fun capitalizeFirstChar(value: String, locale: Locale): String =
    value.replaceFirstChar { ch ->
        if (ch.isLowerCase()) ch.titlecase(locale) else ch.toString()
    }

private data class TallGlassClockGeometry(
    val digitsPath: android.graphics.Path,
    val colonPath: android.graphics.Path,
    val widthPx: Float,
    val heightPx: Float,
    val padPx: Float,
)

private fun buildTallGlassClockGeometry(
    timeText: String,
    digitHeightPx: Float,
    padPx: Float,
): TallGlassClockGeometry {
    val condensedBase = Typeface.create("sans-serif-condensed", Typeface.NORMAL)
    val typeface = Typeface.create(condensedBase, 500, false)
    val measurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        this.textScaleX = 0.48f
        this.textSize = digitHeightPx * 1.4f
    }

    val refPath = android.graphics.Path()
    val refBounds = RectF()
    measurePaint.getTextPath("0", 0, 1, 0f, 0f, refPath)
    refPath.computeBounds(refBounds, true)
    if (refBounds.height() > 1f) {
        measurePaint.textSize *= digitHeightPx / refBounds.height()
        refPath.reset()
        measurePaint.getTextPath("0", 0, 1, 0f, 0f, refPath)
        refPath.computeBounds(refBounds, true)
    }

    val digitsPath = android.graphics.Path()
    val colonPath = android.graphics.Path()
    val glyphPath = android.graphics.Path()
    val glyphBounds = RectF()

    val digitGap = digitHeightPx * 0.056f
    val colonDotRadius = digitHeightPx * 0.036f
    val colonSideGap = digitHeightPx * 0.044f

    var cursorX = padPx
    var lastWasDigit = false

    for (ch in timeText) {
        if (ch == ':') {
            if (lastWasDigit) {
                cursorX -= digitGap
            }
            val dotCenterX = cursorX + colonSideGap + colonDotRadius
            colonPath.addCircle(
                dotCenterX,
                padPx + digitHeightPx * 0.30f,
                colonDotRadius,
                android.graphics.Path.Direction.CW,
            )
            colonPath.addCircle(
                dotCenterX,
                padPx + digitHeightPx * 0.70f,
                colonDotRadius,
                android.graphics.Path.Direction.CW,
            )
            cursorX = dotCenterX + colonDotRadius + colonSideGap
            lastWasDigit = false
        } else {
            glyphPath.reset()
            measurePaint.getTextPath(ch.toString(), 0, 1, 0f, 0f, glyphPath)
            glyphPath.computeBounds(glyphBounds, true)
            if (glyphBounds.width() > 0f) {
                glyphPath.offset(-glyphBounds.left + cursorX, -refBounds.top + padPx)
                digitsPath.addPath(glyphPath)
                cursorX += glyphBounds.width() + digitGap
                lastWasDigit = true
            }
        }
    }

    if (lastWasDigit) {
        cursorX -= digitGap
    }

    val totalWidthPx = max(cursorX + padPx, digitHeightPx * 0.5f)
    val totalHeightPx = digitHeightPx + padPx * 2f
    return TallGlassClockGeometry(
        digitsPath = digitsPath,
        colonPath = colonPath,
        widthPx = totalWidthPx,
        heightPx = totalHeightPx,
        padPx = padPx,
    )
}

@Composable
internal fun ScreenOffTallGlassDigitalClock(
    timeText: String,
    digitHeight: Dp,
    onClockClick: () -> Unit,
) {
    val density = LocalDensity.current
    val digitHeightPx = with(density) { digitHeight.toPx() }
    val padPx = with(density) { 4.dp.toPx() }
    val cornerRadiusPx = digitHeightPx * 0.022f

    val geometry = remember(timeText, digitHeightPx, padPx) {
        buildTallGlassClockGeometry(
            timeText = timeText,
            digitHeightPx = digitHeightPx,
            padPx = padPx,
        )
    }

    val widthDp = with(density) { geometry.widthPx.toDp() }
    val heightDp = with(density) { geometry.heightPx.toDp() }

    val fillShader = remember(geometry.heightPx, geometry.padPx) {
        LinearGradient(
            0f,
            geometry.padPx,
            0f,
            geometry.heightPx - geometry.padPx,
            intArrayOf(
                0xFFE2E8F5.toInt(),
                0xFF9AA3BA.toInt(),
                0xFF5D657A.toInt(),
            ),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
    }

    val digitsFillPaint = remember(fillShader, cornerRadiusPx) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = fillShader
            pathEffect = CornerPathEffect(cornerRadiusPx)
        }
    }

    val colonFillPaint = remember(fillShader) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = fillShader
        }
    }

    Box(
        modifier = Modifier
            .size(width = widthDp, height = heightDp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClockClick,
            ),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                native.drawPath(geometry.digitsPath, digitsFillPaint)
                native.drawPath(geometry.colonPath, colonFillPaint)
            }
        }
    }
}

@Composable
internal fun ScreenOffConcentricNeonClock(
    angles: ScreenOffClockAngles,
    clockSize: Dp,
    onClockClick: () -> Unit,
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val numeralFontSizeSp = remember(clockSize, density) {
        with(density) { (clockSize * 0.058f).toSp() }
    }
    val defaultNumeralStyle = remember(numeralFontSizeSp) {
        TextStyle(
            color = Color(0xFFD0D5DC),
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.ExtraBold,
            fontSize = numeralFontSizeSp,
            lineHeight = numeralFontSizeSp,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Center,
                trim = LineHeightStyle.Trim.Both,
            ),
        )
    }
    val activeHourNumeralStyle = remember(numeralFontSizeSp) {
        TextStyle(
            color = Color(0xFF22E533),
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.ExtraBold,
            fontSize = numeralFontSizeSp,
            lineHeight = numeralFontSizeSp,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Center,
                trim = LineHeightStyle.Trim.Both,
            ),
        )
    }
    val defaultNumerals = remember(textMeasurer, defaultNumeralStyle) {
        (1..12).associateWith { h -> textMeasurer.measure(h.toString(), defaultNumeralStyle) }
    }
    val activeNumerals = remember(textMeasurer, activeHourNumeralStyle) {
        (1..12).associateWith { h -> textMeasurer.measure(h.toString(), activeHourNumeralStyle) }
    }

    // Highlight the hour numeral closest to the green hour marker when within ~12°
    val highlightedHour = remember(angles.hourDegrees) {
        val nearest = (((angles.hourDegrees + 15f) % 360f) / 30f).toInt()
        val hourNumber = if (nearest == 0) 12 else nearest
        val targetDeg = (hourNumber % 12) * 30f
        val diff = kotlin.math.abs(((angles.hourDegrees - targetDeg + 540f) % 360f) - 180f)
        if (diff <= 14f) hourNumber else null
    }

    Box(
        modifier = Modifier
            .size(clockSize)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClockClick,
            ),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)

            val greenColor = Color(0xFF1CE82C)
            val redColor = Color(0xFFE81515)
            val cyanColor = Color(0xFF15C8E8)

            // 4 layered concentric gray discs with soft drop shadows between rings
            val ringRadii = floatArrayOf(
                radius * 0.99f,
                radius * 0.745f,
                radius * 0.595f,
                radius * 0.445f,
            )
            ringRadii.forEachIndexed { index, discR ->
                if (index > 0) {
                    // Multi-layered soft drop shadow cast onto the larger disc below
                    val shadowShift = Offset(radius * 0.006f, radius * 0.012f)
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.22f),
                        radius = discR + radius * 0.036f,
                        center = center + shadowShift,
                    )
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.34f),
                        radius = discR + radius * 0.020f,
                        center = center + shadowShift,
                    )
                    drawCircle(
                        color = Color.Black.copy(alpha = 0.48f),
                        radius = discR + radius * 0.008f,
                        center = center + shadowShift * 0.5f,
                    )
                }

                // Matte gray concentric disc surface
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF3A3E45),
                            Color(0xFF32363C),
                            Color(0xFF2B2E34),
                        ),
                        start = Offset(center.x - discR, center.y - discR),
                        end = Offset(center.x + discR, center.y + discR),
                    ),
                    radius = discR,
                    center = center,
                )

                // Subtle rim bevel around each concentric circle
                drawCircle(
                    color = if (index == 0) Color(0xFF525864) else Color(0xFF474C56),
                    radius = discR,
                    center = center,
                    style = Stroke(width = 1.2.dp.toPx()),
                )
            }

            // Hour numerals 1..12 on the outermost ring
            val numeralRadius = radius * 0.875f
            for (h in 1..12) {
                val angleDeg = (h % 12) * 30f
                val pos = pointOnCircle(center, angleDeg, numeralRadius)
                val isHighlighted = h == highlightedHour
                if (isHighlighted) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                greenColor.copy(alpha = 0.42f),
                                greenColor.copy(alpha = 0.14f),
                                Color.Transparent,
                            ),
                            center = pos,
                            radius = radius * 0.11f,
                        ),
                        radius = radius * 0.11f,
                        center = pos,
                    )
                }
                val layoutResult = if (isHighlighted) activeNumerals[h] else defaultNumerals[h]
                if (layoutResult != null) {
                    drawText(
                        textLayoutResult = layoutResult,
                        topLeft = Offset(
                            x = pos.x - layoutResult.size.width / 2f,
                            y = pos.y - layoutResult.size.height / 2f,
                        ),
                    )
                }
            }

            // Glowing colored orbit dots along the boundary of the second concentric ring
            val dotOrbitRadius = ringRadii[1]
            val dotRadius = radius * 0.038f
            drawGlowingMarkerDot(
                center = pointOnCircle(center, angles.minuteDegrees, dotOrbitRadius),
                dotRadius = dotRadius,
                color = redColor,
            )
            drawGlowingMarkerDot(
                center = pointOnCircle(center, angles.secondDegrees, dotOrbitRadius),
                dotRadius = dotRadius,
                color = cyanColor,
            )
            drawGlowingMarkerDot(
                center = pointOnCircle(center, angles.hourDegrees, dotOrbitRadius),
                dotRadius = dotRadius,
                color = greenColor,
            )

            // Three colored hands inside the inner central disc
            val innerDiscRadius = ringRadii[3]
            // Red minute hand (longest)
            drawGlowingHand(
                center = center,
                angleDegrees = angles.minuteDegrees,
                length = innerDiscRadius * 0.78f,
                strokeWidth = radius * 0.025f,
                color = redColor,
            )
            // Cyan second hand (medium)
            drawGlowingHand(
                center = center,
                angleDegrees = angles.secondDegrees,
                length = innerDiscRadius * 0.67f,
                strokeWidth = radius * 0.019f,
                color = cyanColor,
            )
            // Green hour hand (shortest)
            drawGlowingHand(
                center = center,
                angleDegrees = angles.hourDegrees,
                length = innerDiscRadius * 0.50f,
                strokeWidth = radius * 0.023f,
                color = greenColor,
            )

            // Crisp white center hub with subtle shadow
            val hubRadius = radius * 0.044f
            drawCircle(
                color = Color.Black.copy(alpha = 0.45f),
                radius = hubRadius * 1.15f,
                center = center + Offset(0f, radius * 0.01f),
            )
            drawCircle(
                color = Color.White,
                radius = hubRadius,
                center = center,
            )
        }
    }
}

private fun DrawScope.drawGlowingMarkerDot(
    center: Offset,
    dotRadius: Float,
    color: Color,
) {
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                color.copy(alpha = 0.70f),
                color.copy(alpha = 0.28f),
                Color.Transparent,
            ),
            center = center,
            radius = dotRadius * 2.8f,
        ),
        radius = dotRadius * 2.8f,
        center = center,
    )
    drawCircle(
        color = color,
        radius = dotRadius,
        center = center,
    )
}

private fun DrawScope.drawGlowingHand(
    center: Offset,
    angleDegrees: Float,
    length: Float,
    strokeWidth: Float,
    color: Color,
) {
    val end = pointOnCircle(center, angleDegrees, length)
    drawLine(
        color = color.copy(alpha = 0.24f),
        start = center,
        end = end,
        strokeWidth = strokeWidth * 2.4f,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = color,
        start = center,
        end = end,
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
}

@Composable
internal fun ScreenOffMinimalWhiteClock(
    angles: ScreenOffClockAngles,
    clockSize: Dp,
    onClockClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(clockSize)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClockClick,
            ),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val bezelWidth = radius * 0.052f
            val faceRadius = radius - bezelWidth

            // Subtle outer highlight so the bezel stays cleanly defined on pure black
            drawCircle(
                color = Color(0xFF565C66),
                radius = radius,
                center = center,
            )

            // Dark metallic bezel
            drawCircle(
                color = Color(0xFF2D3138),
                radius = radius - 1.5.dp.toPx(),
                center = center,
            )

            val facePath = Path().apply {
                addOval(
                    androidx.compose.ui.geometry.Rect(
                        left = center.x - faceRadius,
                        top = center.y - faceRadius,
                        right = center.x + faceRadius,
                        bottom = center.y + faceRadius,
                    ),
                )
            }

            clipPath(facePath) {
                // Deep black dial with subtle tonal depth
                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF14161A),
                            Color(0xFF090A0C),
                            Color(0xFF000000),
                        ),
                        start = Offset(center.x, center.y - faceRadius),
                        end = Offset(center.x, center.y + faceRadius),
                    ),
                    radius = faceRadius,
                    center = center,
                )

                // Soft inner top shadow cast by the bezel
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.78f to Color.Transparent,
                            0.93f to Color.Black.copy(alpha = 0.45f),
                            1.0f to Color.Black.copy(alpha = 0.80f),
                        ),
                        center = center + Offset(0f, faceRadius * 0.09f),
                        radius = faceRadius * 1.03f,
                    ),
                    radius = faceRadius * 1.08f,
                    center = center,
                )

                val handWhite = Color(0xFFF3F4F6)
                val handShadow = Color.Black

                // White hour hand
                drawFloatingHandWithShadow(
                    center = center,
                    angleDegrees = angles.hourDegrees,
                    startRadius = 0f,
                    endRadius = faceRadius * 0.54f,
                    strokeWidth = faceRadius * 0.105f,
                    color = handWhite,
                    shadowColor = handShadow,
                    shadowOffset = Offset(0f, faceRadius * 0.032f),
                    shadowAlphaScale = 0.55f,
                )

                // White minute hand
                drawFloatingHandWithShadow(
                    center = center,
                    angleDegrees = angles.minuteDegrees,
                    startRadius = 0f,
                    endRadius = faceRadius * 0.77f,
                    strokeWidth = faceRadius * 0.080f,
                    color = handWhite,
                    shadowColor = handShadow,
                    shadowOffset = Offset(0f, faceRadius * 0.030f),
                    shadowAlphaScale = 0.55f,
                )

                // Central white hub with subtle shadow
                val hubRadius = faceRadius * 0.125f
                drawCircle(
                    color = Color.Black.copy(alpha = 0.45f),
                    radius = hubRadius * 1.06f,
                    center = center + Offset(0f, faceRadius * 0.025f),
                )
                drawCircle(
                    color = Color(0xFFE5E7EB),
                    radius = hubRadius,
                    center = center,
                )

                // Orange second hand
                val orange = Color(0xFFFF4F00)
                drawFloatingHandWithShadow(
                    center = center,
                    angleDegrees = angles.secondDegrees,
                    startRadius = 0f,
                    endRadius = faceRadius * 0.78f,
                    strokeWidth = faceRadius * 0.022f,
                    color = orange,
                    shadowColor = handShadow,
                    shadowOffset = Offset(0f, faceRadius * 0.024f),
                    shadowAlphaScale = 0.45f,
                )

                // Orange center cap
                drawCircle(
                    color = orange,
                    radius = faceRadius * 0.052f,
                    center = center,
                )
            }
        }
    }
}

@Composable
internal fun ScreenOffStationWhiteClock(
    angles: ScreenOffClockAngles,
    clockSize: Dp,
    onClockClick: () -> Unit,
) {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val numeralFontSizeSp = remember(clockSize, density) {
        with(density) { (clockSize * 0.112f).toSp() }
    }
    val numeralStyle = remember(numeralFontSizeSp) {
        TextStyle(
            color = Color(0xFFF3F4F6),
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold,
            fontSize = numeralFontSizeSp,
            lineHeight = numeralFontSizeSp,
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Center,
                trim = LineHeightStyle.Trim.Both,
            ),
        )
    }
    val measuredNumerals = remember(textMeasurer, numeralStyle) {
        mapOf(
            0 to textMeasurer.measure("12", numeralStyle),
            3 to textMeasurer.measure("3", numeralStyle),
            6 to textMeasurer.measure("6", numeralStyle),
            9 to textMeasurer.measure("9", numeralStyle),
        )
    }

    Box(
        modifier = Modifier
            .size(clockSize)
            .clip(CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClockClick,
            ),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            val bezelWidth = radius * 0.105f
            val faceRadius = radius - bezelWidth
            val dialInk = Color(0xFFF3F4F6)

            // Subtle outer edge so thick dark bezel stands out cleanly on pure black
            drawCircle(
                color = Color(0xFF4C525C),
                radius = radius,
                center = center,
            )

            // Thick classic dark bezel
            drawCircle(
                color = Color(0xFF23272D),
                radius = radius - 1.5.dp.toPx(),
                center = center,
            )

            // Pure black dial face
            drawCircle(
                color = Color.Black,
                radius = faceRadius,
                center = center,
            )

            // 60 tick marks around the perimeter
            for (i in 0 until 60) {
                val angleDeg = i * 6f
                val isCardinal = i % 15 == 0
                val isHour = i % 5 == 0
                val outerR = faceRadius * 0.94f
                val innerR = when {
                    isCardinal -> faceRadius * 0.835f
                    isHour -> faceRadius * 0.70f
                    else -> faceRadius * 0.875f
                }
                val strokeWidth = when {
                    isCardinal -> faceRadius * 0.036f
                    isHour -> faceRadius * 0.034f
                    else -> faceRadius * 0.015f
                }
                val start = pointOnCircle(center, angleDeg, innerR)
                val end = pointOnCircle(center, angleDeg, outerR)
                drawLine(
                    color = dialInk,
                    start = start,
                    end = end,
                    strokeWidth = strokeWidth,
                    cap = StrokeCap.Butt,
                )
            }

            // Cardinal numerals: 12, 3, 6, 9
            val numeralRadius = faceRadius * 0.67f
            measuredNumerals.forEach { (hourIndex, layoutResult) ->
                val angleDeg = hourIndex * 30f
                val pos = pointOnCircle(center, angleDeg, numeralRadius)
                drawText(
                    textLayoutResult = layoutResult,
                    topLeft = Offset(
                        x = pos.x - layoutResult.size.width / 2f,
                        y = pos.y - layoutResult.size.height / 2f,
                    ),
                )
            }

            // White hour hand with tail past center
            drawLine(
                color = Color.White,
                start = pointOnCircle(center, angles.hourDegrees + 180f, faceRadius * 0.14f),
                end = pointOnCircle(center, angles.hourDegrees, faceRadius * 0.49f),
                strokeWidth = faceRadius * 0.044f,
                cap = StrokeCap.Round,
            )

            // White minute hand with tail past center
            drawLine(
                color = Color.White,
                start = pointOnCircle(center, angles.minuteDegrees + 180f, faceRadius * 0.14f),
                end = pointOnCircle(center, angles.minuteDegrees, faceRadius * 0.73f),
                strokeWidth = faceRadius * 0.038f,
                cap = StrokeCap.Round,
            )

            // Center pivot
            drawCircle(
                color = Color.White,
                radius = faceRadius * 0.042f,
                center = center,
            )

            // Tapered red second hand with counterweight tail
            val rad = clockAngleToRadians(angles.secondDegrees)
            val dir = Offset(cos(rad).toFloat(), sin(rad).toFloat())
            val perp = Offset(-dir.y, dir.x)
            val tailCenter = center - dir * (faceRadius * 0.155f)
            val tipCenter = center + dir * (faceRadius * 0.65f)
            val tailHalfW = faceRadius * 0.015f
            val tipHalfW = faceRadius * 0.004f

            val secondHandPath = Path().apply {
                moveTo(tailCenter.x - perp.x * tailHalfW, tailCenter.y - perp.y * tailHalfW)
                lineTo(tailCenter.x + perp.x * tailHalfW, tailCenter.y + perp.y * tailHalfW)
                lineTo(tipCenter.x + perp.x * tipHalfW, tipCenter.y + perp.y * tipHalfW)
                lineTo(tipCenter.x - perp.x * tipHalfW, tipCenter.y - perp.y * tipHalfW)
                close()
            }
            drawPath(
                path = secondHandPath,
                color = Color(0xFFE5252E),
            )
            drawCircle(
                color = Color.White,
                radius = faceRadius * 0.020f,
                center = center,
            )
        }
    }
}

@Composable
internal fun ScreenOffCyanRingClockLayout(
    timeText: String,
    dateLineTop: String,
    dateLineBottom: String,
    angles: ScreenOffClockAngles,
    ringSize: Dp,
    onClockClick: () -> Unit,
    onDateClick: () -> Unit,
) {
    val density = LocalDensity.current
    val timeFontSizeSp = remember(ringSize, density) {
        with(density) { (ringSize * 0.23f).toSp() }
    }
    val topDateFontSizeSp = remember(ringSize, density) {
        with(density) { (ringSize * 0.078f).toSp() }
    }
    val bottomDateFontSizeSp = remember(ringSize, density) {
        with(density) { (ringSize * 0.122f).toSp() }
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            horizontalAlignment = Alignment.End,
            modifier = Modifier
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDateClick,
                )
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            Text(
                text = dateLineTop,
                color = Color(0xFFD1D5DB),
                style = TextStyle(
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Normal,
                    fontSize = topDateFontSizeSp,
                    lineHeight = topDateFontSizeSp,
                    fontFeatureSettings = "tnum",
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both,
                    ),
                ),
                maxLines = 1,
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = dateLineBottom,
                color = Color.White,
                style = TextStyle(
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Medium,
                    fontSize = bottomDateFontSizeSp,
                    lineHeight = bottomDateFontSizeSp,
                    fontFeatureSettings = "tnum",
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both,
                    ),
                ),
                maxLines = 1,
            )
        }

        Spacer(modifier = Modifier.width(24.dp))

        Box(
            modifier = Modifier
                .size(ringSize)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClockClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = size.minDimension / 2f
                val center = Offset(size.width / 2f, size.height / 2f)

                val trackColor = Color(0xFF282D33)
                val outerCyan = Color(0xFF3CEBFF)
                val innerCyan = Color(0xFF26D9F2)

                // Outer ring: minutes progress (thinner)
                val outerRadius = radius - 18.dp.toPx()
                val outerStroke = 3.5.dp.toPx()
                drawProgressRingWithDot(
                    center = center,
                    radius = outerRadius,
                    strokeWidth = outerStroke,
                    trackColor = trackColor,
                    arcColor = outerCyan,
                    sweepDegrees = angles.ringMinuteSweepDegrees,
                    dotRadius = 5.5.dp.toPx(),
                )

                // Inner ring: hours progress (thicker)
                val innerRadius = outerRadius - 22.dp.toPx()
                val innerStroke = 6.5.dp.toPx()
                drawProgressRingWithDot(
                    center = center,
                    radius = innerRadius,
                    strokeWidth = innerStroke,
                    trackColor = trackColor,
                    arcColor = innerCyan,
                    sweepDegrees = angles.ringHourSweepDegrees,
                    dotRadius = 8.dp.toPx(),
                )
            }

            Text(
                text = timeText,
                color = Color.White,
                style = TextStyle(
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Medium,
                    fontSize = timeFontSizeSp,
                    lineHeight = timeFontSizeSp,
                    fontFeatureSettings = "tnum",
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both,
                    ),
                ),
                maxLines = 1,
            )
        }
    }
}

private fun DrawScope.drawProgressRingWithDot(
    center: Offset,
    radius: Float,
    strokeWidth: Float,
    trackColor: Color,
    arcColor: Color,
    sweepDegrees: Float,
    dotRadius: Float,
) {
    val topLeft = Offset(center.x - radius, center.y - radius)
    val arcSize = Size(radius * 2f, radius * 2f)

    // Background track
    drawCircle(
        color = trackColor,
        radius = radius,
        center = center,
        style = Stroke(width = strokeWidth),
    )

    if (sweepDegrees > 0.25f) {
        // Soft neon glow layers
        drawArc(
            color = arcColor.copy(alpha = 0.14f),
            startAngle = -90f,
            sweepAngle = sweepDegrees,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth * 3.4f, cap = StrokeCap.Round),
        )
        drawArc(
            color = arcColor.copy(alpha = 0.28f),
            startAngle = -90f,
            sweepAngle = sweepDegrees,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth * 2.0f, cap = StrokeCap.Round),
        )
        // Main crisp cyan arc
        drawArc(
            color = arcColor,
            startAngle = -90f,
            sweepAngle = sweepDegrees,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )
    }

    // Glowing white endpoint dot
    val dotCenter = pointOnCircle(center, sweepDegrees, radius)
    drawCircle(
        brush = Brush.radialGradient(
            colors = listOf(
                arcColor.copy(alpha = 0.55f),
                arcColor.copy(alpha = 0.15f),
                Color.Transparent,
            ),
            center = dotCenter,
            radius = dotRadius * 2.2f,
        ),
        radius = dotRadius * 2.2f,
        center = dotCenter,
    )
    drawCircle(
        color = Color.White,
        radius = dotRadius,
        center = dotCenter,
    )
}

private fun DrawScope.drawFloatingHandWithShadow(
    center: Offset,
    angleDegrees: Float,
    startRadius: Float,
    endRadius: Float,
    strokeWidth: Float,
    color: Color,
    shadowColor: Color,
    shadowOffset: Offset,
    shadowAlphaScale: Float = 1f,
) {
    val start = pointOnCircle(center, angleDegrees, startRadius)
    val end = pointOnCircle(center, angleDegrees, endRadius)

    // Layered soft drop shadow
    drawLine(
        color = shadowColor.copy(alpha = 0.12f * shadowAlphaScale),
        start = start + shadowOffset * 1.15f,
        end = end + shadowOffset * 1.15f,
        strokeWidth = strokeWidth * 1.55f,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = shadowColor.copy(alpha = 0.20f * shadowAlphaScale),
        start = start + shadowOffset,
        end = end + shadowOffset,
        strokeWidth = strokeWidth * 1.25f,
        cap = StrokeCap.Round,
    )
    drawLine(
        color = shadowColor.copy(alpha = 0.28f * shadowAlphaScale),
        start = start + shadowOffset * 0.7f,
        end = end + shadowOffset * 0.7f,
        strokeWidth = strokeWidth * 1.05f,
        cap = StrokeCap.Round,
    )

    // Main hand
    drawLine(
        color = color,
        start = start,
        end = end,
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
    )
}

private fun clockAngleToRadians(angleDegrees: Float): Double =
    (angleDegrees - 90.0) * PI / 180.0

private fun pointOnCircle(center: Offset, angleDegrees: Float, radius: Float): Offset {
    val rad = clockAngleToRadians(angleDegrees)
    return Offset(
        x = center.x + (cos(rad) * radius).toFloat(),
        y = center.y + (sin(rad) * radius).toFloat(),
    )
}
