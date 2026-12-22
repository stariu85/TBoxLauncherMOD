package vad.dashing.tbox.ui.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import vad.dashing.tbox.R
import vad.dashing.tbox.ui.rememberWrappedOnClick

/**
 * Unified design tokens and reusable components for the new settings UI.
 *
 * Scale is 10% smaller than the initial prototype across layout dimensions, spacing,
 * radii, icon sizes, and typography.
 * See `docs/NEW_SETTINGS_DESIGN_SYSTEM_RU.md` for full specification.
 */
internal object NewSettingsDesign {
    // --- Screen & workspace spacing ---
    val ScreenPaddingHorizontal = 11.dp
    val ScreenPaddingVertical = 7.dp
    val HeaderSpacing = 9.dp
    val WorkspaceTopPadding = 7.dp
    val WorkspaceColumnGap = 11.dp

    // --- Header ---
    val CloseButtonSize = 40.dp
    val CloseIconSize = 22.dp

    // --- Left category sidebar ---
    val SidebarWidth = 252.dp
    val PanelCornerRadius: androidx.compose.ui.unit.Dp
        @Composable get() = rememberFloatingScaledCornerRadius(14.dp)
    val SidebarPadding = 7.dp
    val SidebarItemSpacing = 5.dp
    val SidebarItemMinHeight = 52.dp
    val SidebarItemCornerRadius: androidx.compose.ui.unit.Dp
        @Composable get() = rememberFloatingScaledCornerRadius(11.dp)
    val SidebarItemPaddingHorizontal = 11.dp
    val SidebarItemPaddingVertical = 7.dp
    val SidebarItemContentSpacing = 11.dp
    val SidebarIconSize = 27.dp
    val SidebarDragHandleIconSize = 22.dp

    // --- Top subcategory tabs ---
    val TabsSpacing = 7.dp
    val TabCornerRadius: androidx.compose.ui.unit.Dp
        @Composable get() = rememberFloatingScaledCornerRadius(11.dp)
    val TabPaddingHorizontal = 14.dp
    val TabPaddingVertical = 9.dp

    // --- Content pane ---
    val ContentPadding = 14.dp
    val ContentSectionSpacing = 13.dp
    val BreadcrumbSpacing = 5.dp
    val SubcategoryTitleTopPadding = 4.dp
    val SubcategoryDescriptionTopPadding = 2.dp

    // --- Cards & controls ---
    val CardCornerRadius: androidx.compose.ui.unit.Dp
        @Composable get() = rememberFloatingScaledCornerRadius(13.dp)
    val CardPadding = 13.dp
    val CardCompactPadding = 7.dp
    val CardContentSpacing = 5.dp
    val CardRowListSpacing = 4.dp
    val ControlRowMinHeight = 54.dp
    val ControlRowCornerRadius: androidx.compose.ui.unit.Dp
        @Composable get() = rememberFloatingScaledCornerRadius(11.dp)
    val ControlRowPaddingHorizontal = 11.dp
    val ControlRowPaddingVertical = 7.dp
    val ControlLabelEndPadding = 11.dp
    val HelperTextPaddingHorizontal = 11.dp

    // --- Favorite star & reorder handle ---
    val FavoriteStarTouchSize = 28.dp
    val FavoriteStarIconSize = 17.dp
    val FavoriteStarLabelSpacing = 5.dp
    val DragHandleTouchWidth = 30.dp
    val DragHandleTouchMinHeight = 44.dp
    val DragHandleBarWidth = 14.dp
    val DragHandleBarHeight = 2.dp
    val DragHandleBarSpacing = 3.dp
    val DragHandleBarCornerRadius = 1.dp

    // --- Switch pill ---
    val SwitchWidth = 50.dp
    val SwitchHeight = 29.dp
    val SwitchThumbPadding = 3.5.dp
    val SwitchThumbSize = 22.dp

    // --- Info banner ---
    val InfoBannerSpacing = 13.dp
    val InfoBannerIconSize = 32.dp

    // --- Option chips & action buttons ---
    val OptionChipMinHeight = 44.dp
    val OptionChipCornerRadius: androidx.compose.ui.unit.Dp
        @Composable get() = rememberFloatingScaledCornerRadius(11.dp)
    val OptionChipPaddingHorizontal = 13.dp
    val OptionChipPaddingVertical = 7.dp
    val OptionGroupSpacing = 7.dp
    val ActionButtonMinHeight = 46.dp
    val ActionButtonCornerRadius: androidx.compose.ui.unit.Dp
        @Composable get() = rememberFloatingScaledCornerRadius(11.dp)
    val ActionButtonPaddingHorizontal = 14.dp

    // --- Typography ---
    val ScreenTitleSize = 28.sp
    val HeaderVersionSize = 11.2.sp
    val CategoryTitleSize = 20.sp
    val CategoryTitleMinSize = 12.sp
    val TabTitleSize = 18.sp
    val BreadcrumbSize = 16.sp
    val SubcategoryTitleSize = 25.sp
    val SubsectionTitleSize = 22.sp
    val SubcategoryDescriptionSize = 16.sp
    val BannerTitleSize = 19.sp
    val GroupTitleSize = 19.sp
    val ControlLabelSize = 20.sp
    val ControlValueSize = 20.sp
    val OptionChipTextSize = 17.sp
    val HelperTextSize = 15.sp

    // --- Theme-aware colors ---
    val BackgroundColor: Color get() = LauncherColors.SettingsBackground
    val SurfaceColor: Color get() = LauncherColors.SurfaceDark
    val CardColor: Color get() = LauncherColors.CardDark
    val CardElevatedColor: Color get() = LauncherColors.CardDarkElevated
    val BorderColor: Color get() = LauncherColors.SettingsBorder
    val AccentColor: Color get() = LauncherColors.BaseAccentCyan
    val SelectedTintColor: Color get() = AccentColor.copy(alpha = 0.15f)
    val OnAccentColor: Color
        get() = if (LauncherThemeState.darkTheme) LauncherColors.CanvasDark else Color.White
    val TextPrimaryColor: Color get() = LauncherColors.BaseTextPrimary
    val TextSecondaryColor: Color get() = LauncherColors.BaseTextSecondary
    val TextMutedColor: Color get() = LauncherColors.BaseTextMuted
    val DangerColor: Color get() = LauncherColors.BaseWarningRed
    val WarningColor: Color get() = LauncherColors.BaseWarningAmber
    val SuccessColor: Color get() = LauncherColors.BaseSuccessGreen
    val FavoriteStarActiveColor: Color
        get() = if (LauncherThemeState.darkTheme) Color(0xFFFACC15) else Color(0xFFEAB308)
    val FavoriteStarInactiveColor: Color
        get() = TextMutedColor.copy(alpha = 0.36f)
    val DragHandleInactiveColor: Color
        get() = TextMutedColor.copy(alpha = 0.35f)

    @Composable
    fun resolvedSurfaceColor(): Color {
        val alpha = LocalNewSettingsBackdropTokens.current.surfaceAlpha
        return if (alpha >= 0.999f) SurfaceColor else SurfaceColor.copy(alpha = alpha)
    }

    @Composable
    fun resolvedCardColor(): Color {
        val alpha = LocalNewSettingsBackdropTokens.current.cardAlpha
        return if (alpha >= 0.999f) CardColor else CardColor.copy(alpha = alpha)
    }

    @Composable
    fun resolvedCardElevatedColor(): Color {
        val alpha = LocalNewSettingsBackdropTokens.current.elevatedAlpha
        return if (alpha >= 0.999f) CardElevatedColor else CardElevatedColor.copy(alpha = alpha)
    }
}

internal data class NewSettingsBackdropTokens(
    val floatingUiEnabled: Boolean = false,
    val panelSurfaceAlpha: Float = 1f,
    val surfaceAlpha: Float = 1f,
    val cardAlpha: Float = 1f,
    val elevatedAlpha: Float = 1f,
)

internal fun resolveNewSettingsBackdropTokens(
    floatingUiEnabled: Boolean,
    panelTransparencyPercent: Int,
): NewSettingsBackdropTokens {
    if (!floatingUiEnabled) {
        return NewSettingsBackdropTokens()
    }
    val rawPanelAlpha = resolveFloatingPanelSurfaceAlpha(panelTransparencyPercent)
    // Main outer backdrop matches left/top/bottom panels (rawPanelAlpha), while inner panes
    // and item card surfaces keep reduced transparency (-40%) for legibility over wallpapers.
    val reducedPanelAlpha = (1f - (1f - rawPanelAlpha) * 0.60f).coerceIn(0.10f, 0.96f)
    val baseCardAlpha = (rawPanelAlpha * 0.65f).coerceIn(0.16f, 0.80f)
    val baseElevatedAlpha = (rawPanelAlpha * 0.78f).coerceIn(0.24f, 0.88f)
    return NewSettingsBackdropTokens(
        floatingUiEnabled = true,
        panelSurfaceAlpha = rawPanelAlpha,
        surfaceAlpha = (reducedPanelAlpha * 0.72f).coerceIn(0.34f, 0.85f),
        cardAlpha = (1f - (1f - baseCardAlpha) * 0.60f).coerceIn(0.46f, 0.90f),
        elevatedAlpha = (1f - (1f - baseElevatedAlpha) * 0.60f).coerceIn(0.52f, 0.92f),
    )
}

internal val LocalNewSettingsBackdropTokens = staticCompositionLocalOf {
    NewSettingsBackdropTokens()
}

internal val LocalNewSettingsDescriptionUnderTitle = staticCompositionLocalOf { false }

internal data class NewSettingsFavoriteController(
    val favoriteIds: Set<String> = emptySet(),
    val onToggleFavorite: (String) -> Unit = {},
)

internal val LocalNewSettingsFavoriteController = staticCompositionLocalOf<NewSettingsFavoriteController?> {
    null
}

internal data class NewSettingsOption<T>(
    val value: T,
    val label: String,
    val enabled: Boolean = true,
)

internal enum class NewSettingsButtonStyle {
    Primary,
    Secondary,
    Danger,
}

@Composable
internal fun rememberResolvedFavoriteProps(
    settingId: String?,
    isFavoriteOverride: Boolean?,
    onToggleFavoriteOverride: (() -> Unit)?,
): Pair<Boolean?, (() -> Unit)?> {
    val controller = LocalNewSettingsFavoriteController.current
    if ((isFavoriteOverride != null) && (onToggleFavoriteOverride != null)) {
        return isFavoriteOverride to onToggleFavoriteOverride
    }
    if ((settingId != null) && (controller != null)) {
        return (settingId in controller.favoriteIds) to { controller.onToggleFavorite(settingId) }
    }
    return null to null
}

@Composable
internal fun NewSettingsFavoriteStar(
    isFavorite: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val wrappedOnClick = rememberWrappedOnClick(onClick)
    val accessibilityLabel = stringResource(
        if (isFavorite) R.string.new_settings_favorite_remove
        else R.string.new_settings_favorite_add,
    )
    val starTint = if (isFavorite) {
        NewSettingsDesign.FavoriteStarActiveColor
    } else {
        NewSettingsDesign.FavoriteStarInactiveColor
    }

    Box(
        modifier = modifier
            .size(NewSettingsDesign.FavoriteStarTouchSize)
            .clip(CircleShape)
            .semantics {
                contentDescription = accessibilityLabel
                role = Role.Button
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = wrappedOnClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(NewSettingsDesign.FavoriteStarIconSize)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val outerR = size.minDimension * 0.46f
            val innerR = outerR * 0.42f
            val starPath = Path()
            for (i in 0 until 10) {
                val r = if (i % 2 == 0) outerR else innerR
                val angle = -PI / 2.0 + i * (PI / 5.0)
                val x = cx + (r * cos(angle)).toFloat()
                val y = cy + (r * sin(angle)).toFloat()
                if (i == 0) starPath.moveTo(x, y) else starPath.lineTo(x, y)
            }
            starPath.close()
            if (isFavorite) {
                drawPath(path = starPath, color = starTint, style = Fill)
            } else {
                drawPath(
                    path = starPath,
                    color = starTint,
                    style = Stroke(width = 1.4.dp.toPx(), join = StrokeJoin.Round),
                )
            }
        }
    }
}

@Composable
internal fun NewSettingsDragHandle(
    modifier: Modifier = Modifier,
    isDragging: Boolean = false,
) {
    val handleDesc = stringResource(R.string.new_settings_reorder_handle)
    val barColor = if (isDragging) {
        NewSettingsDesign.AccentColor
    } else {
        NewSettingsDesign.DragHandleInactiveColor
    }
    Box(
        modifier = modifier
            .width(NewSettingsDesign.DragHandleTouchWidth)
            .heightIn(min = NewSettingsDesign.DragHandleTouchMinHeight)
            .semantics { contentDescription = handleDesc },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.DragHandleBarSpacing),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            repeat(3) {
                Box(
                    modifier = Modifier
                        .width(NewSettingsDesign.DragHandleBarWidth)
                        .height(NewSettingsDesign.DragHandleBarHeight)
                        .clip(RoundedCornerShape(NewSettingsDesign.DragHandleBarCornerRadius))
                        .background(barColor),
                )
            }
        }
    }
}

@Composable
internal fun NewSettingsControlTitle(
    text: String,
    color: Color,
    isFavorite: Boolean?,
    onToggleFavorite: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.FavoriteStarLabelSpacing),
    ) {
        Text(
            text = text,
            color = color,
            fontSize = NewSettingsDesign.ControlLabelSize,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f, fill = false),
        )
        if ((isFavorite != null) && (onToggleFavorite != null)) {
            NewSettingsFavoriteStar(
                isFavorite = isFavorite,
                onClick = onToggleFavorite,
            )
        }
    }
}

@Composable
internal fun NewSettingsSectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    description: String? = null,
    compact: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
            .background(NewSettingsDesign.resolvedCardColor())
            .padding(
                if (compact) NewSettingsDesign.CardCompactPadding
                else NewSettingsDesign.CardPadding,
            ),
        verticalArrangement = Arrangement.spacedBy(
            if (compact) NewSettingsDesign.CardRowListSpacing
            else NewSettingsDesign.CardContentSpacing,
        ),
    ) {
        if (!title.isNullOrBlank()) {
            NewSettingsGroupTitle(
                title = title,
                modifier = Modifier.padding(horizontal = NewSettingsDesign.HelperTextPaddingHorizontal),
            )
        }
        if (!description.isNullOrBlank()) {
            NewSettingsHelperText(text = description)
        }
        content()
    }
}

@Composable
internal fun NewSettingsSubsectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    description: String? = null,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = NewSettingsDesign.TextPrimaryColor,
            fontSize = NewSettingsDesign.SubsectionTitleSize,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = NewSettingsDesign.SubcategoryTitleTopPadding),
        )
        if (!description.isNullOrBlank()) {
            Text(
                text = description,
                color = NewSettingsDesign.TextSecondaryColor,
                fontSize = NewSettingsDesign.SubcategoryDescriptionSize,
                modifier = Modifier.padding(top = NewSettingsDesign.SubcategoryDescriptionTopPadding),
            )
        }
    }
}

@Composable
internal fun NewSettingsGroupTitle(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        color = NewSettingsDesign.TextPrimaryColor,
        fontSize = NewSettingsDesign.GroupTitleSize,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier,
    )
}

@Composable
internal fun NewSettingsHelperText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = NewSettingsDesign.TextMutedColor,
) {
    Text(
        text = text,
        color = color,
        fontSize = NewSettingsDesign.HelperTextSize,
        modifier = modifier.padding(horizontal = NewSettingsDesign.HelperTextPaddingHorizontal),
    )
}

@Composable
internal fun NewSettingsInfoBanner(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Filled.Info,
    accentColor: Color = NewSettingsDesign.AccentColor,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(NewSettingsDesign.CardCornerRadius))
            .background(NewSettingsDesign.resolvedCardColor())
            .padding(NewSettingsDesign.CardPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.InfoBannerSpacing),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(NewSettingsDesign.InfoBannerIconSize),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = NewSettingsDesign.TextPrimaryColor,
                fontSize = NewSettingsDesign.BannerTitleSize,
                fontWeight = FontWeight.SemiBold,
            )
            if (message.isNotBlank()) {
                Text(
                    text = message,
                    color = NewSettingsDesign.TextMutedColor,
                    fontSize = NewSettingsDesign.HelperTextSize,
                    modifier = Modifier.padding(top = NewSettingsDesign.SubcategoryDescriptionTopPadding),
                )
            }
        }
    }
}

@Composable
internal fun NewSettingsToggleRow(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = onClick != null,
    description: String? = null,
    descriptionColor: Color = NewSettingsDesign.TextMutedColor,
    settingId: String? = null,
    isFavorite: Boolean? = null,
    onToggleFavorite: (() -> Unit)? = null,
) {
    val wrappedOnClick = onClick?.let { rememberWrappedOnClick(it) }
    val (resolvedFavorite, resolvedToggleFavorite) = rememberResolvedFavoriteProps(
        settingId = settingId,
        isFavoriteOverride = isFavorite,
        onToggleFavoriteOverride = onToggleFavorite,
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = NewSettingsDesign.ControlRowMinHeight)
            .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
            .then(
                if (enabled && (wrappedOnClick != null)) {
                    Modifier.clickable(onClick = wrappedOnClick)
                } else {
                    Modifier
                },
            )
            .padding(
                horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                vertical = NewSettingsDesign.ControlRowPaddingVertical,
            ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = NewSettingsDesign.ControlLabelEndPadding),
            verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.SubcategoryDescriptionTopPadding),
        ) {
            NewSettingsControlTitle(
                text = label,
                color = if (enabled) NewSettingsDesign.TextPrimaryColor else NewSettingsDesign.TextMutedColor,
                isFavorite = resolvedFavorite,
                onToggleFavorite = resolvedToggleFavorite,
            )
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    color = descriptionColor,
                    fontSize = NewSettingsDesign.HelperTextSize,
                )
            }
        }
        Box(
            modifier = Modifier
                .width(NewSettingsDesign.SwitchWidth)
                .height(NewSettingsDesign.SwitchHeight)
                .clip(CircleShape)
                .background(
                    if (active) NewSettingsDesign.AccentColor
                    else NewSettingsDesign.TextMutedColor.copy(alpha = 0.45f),
                ),
            contentAlignment = if (active) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .padding(NewSettingsDesign.SwitchThumbPadding)
                    .size(NewSettingsDesign.SwitchThumbSize)
                    .clip(CircleShape)
                    .background(if (enabled) Color.White else NewSettingsDesign.TextSecondaryColor),
            )
        }
    }
}

@Composable
internal fun NewSettingsValueRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    description: String? = null,
    accentValue: Boolean = false,
    settingId: String? = null,
    isFavorite: Boolean? = null,
    onToggleFavorite: (() -> Unit)? = null,
) {
    val wrappedOnClick = onClick?.let { rememberWrappedOnClick(it) }
    val (resolvedFavorite, resolvedToggleFavorite) = rememberResolvedFavoriteProps(
        settingId = settingId,
        isFavoriteOverride = isFavorite,
        onToggleFavoriteOverride = onToggleFavorite,
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = NewSettingsDesign.ControlRowMinHeight)
            .clip(RoundedCornerShape(NewSettingsDesign.ControlRowCornerRadius))
            .then(
                if (wrappedOnClick != null) {
                    Modifier.clickable(onClick = wrappedOnClick)
                } else {
                    Modifier
                },
            )
            .padding(
                horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                vertical = NewSettingsDesign.ControlRowPaddingVertical,
            ),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = NewSettingsDesign.ControlLabelEndPadding),
            verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.SubcategoryDescriptionTopPadding),
        ) {
            NewSettingsControlTitle(
                text = label,
                color = NewSettingsDesign.TextPrimaryColor,
                isFavorite = resolvedFavorite,
                onToggleFavorite = resolvedToggleFavorite,
            )
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    color = NewSettingsDesign.TextMutedColor,
                    fontSize = NewSettingsDesign.HelperTextSize,
                )
            }
        }
        Text(
            text = value,
            color = if (accentValue) NewSettingsDesign.AccentColor else NewSettingsDesign.TextSecondaryColor,
            fontSize = NewSettingsDesign.ControlValueSize,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun NewSettingsSliderRow(
    label: String,
    value: Float,
    valueText: String,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onValueChangeFinished: (() -> Unit)? = null,
    steps: Int = 0,
    enabled: Boolean = true,
    description: String? = null,
    settingId: String? = null,
    isFavorite: Boolean? = null,
    onToggleFavorite: (() -> Unit)? = null,
) {
    val (resolvedFavorite, resolvedToggleFavorite) = rememberResolvedFavoriteProps(
        settingId = settingId,
        isFavoriteOverride = isFavorite,
        onToggleFavoriteOverride = onToggleFavorite,
    )
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                vertical = NewSettingsDesign.ControlRowPaddingVertical,
            ),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.CardRowListSpacing),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NewSettingsControlTitle(
                text = label,
                color = if (enabled) NewSettingsDesign.TextPrimaryColor else NewSettingsDesign.TextMutedColor,
                isFavorite = resolvedFavorite,
                onToggleFavorite = resolvedToggleFavorite,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = NewSettingsDesign.ControlLabelEndPadding),
            )
            Text(
                text = valueText,
                color = if (enabled) NewSettingsDesign.AccentColor else NewSettingsDesign.TextMutedColor,
                fontSize = NewSettingsDesign.ControlValueSize,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            steps = steps,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            colors = SliderDefaults.colors(
                thumbColor = NewSettingsDesign.AccentColor,
                activeTrackColor = NewSettingsDesign.AccentColor,
                inactiveTrackColor = NewSettingsDesign.TextMutedColor.copy(alpha = 0.35f),
            ),
        )
        if (!description.isNullOrBlank()) {
            Text(
                text = description,
                color = NewSettingsDesign.TextMutedColor,
                fontSize = NewSettingsDesign.HelperTextSize,
            )
        }
    }
}

@Composable
internal fun <T> NewSettingsOptionGroup(
    options: List<NewSettingsOption<T>>,
    selectedValue: T?,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    description: String? = null,
    singleRowSegmented: Boolean = options.size <= 4,
    settingId: String? = null,
    isFavorite: Boolean? = null,
    onToggleFavorite: (() -> Unit)? = null,
) {
    val (resolvedFavorite, resolvedToggleFavorite) = rememberResolvedFavoriteProps(
        settingId = settingId,
        isFavoriteOverride = isFavorite,
        onToggleFavoriteOverride = onToggleFavorite,
    )
    val descriptionUnderTitle = LocalNewSettingsDescriptionUnderTitle.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                horizontal = NewSettingsDesign.ControlRowPaddingHorizontal,
                vertical = NewSettingsDesign.ControlRowPaddingVertical,
            ),
        verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
    ) {
        if (!title.isNullOrBlank()) {
            NewSettingsControlTitle(
                text = title,
                color = NewSettingsDesign.TextPrimaryColor,
                isFavorite = resolvedFavorite,
                onToggleFavorite = resolvedToggleFavorite,
            )
        }
        if (descriptionUnderTitle && !description.isNullOrBlank()) {
            Text(
                text = description,
                color = NewSettingsDesign.TextMutedColor,
                fontSize = NewSettingsDesign.HelperTextSize,
            )
        }
        if (singleRowSegmented) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
            ) {
                options.forEach { option ->
                    NewSettingsOptionChip(
                        label = option.label,
                        selected = option.value == selectedValue,
                        enabled = option.enabled,
                        onClick = { onSelect(option.value) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
                verticalArrangement = Arrangement.spacedBy(NewSettingsDesign.OptionGroupSpacing),
            ) {
                options.forEach { option ->
                    NewSettingsOptionChip(
                        label = option.label,
                        selected = option.value == selectedValue,
                        enabled = option.enabled,
                        onClick = { onSelect(option.value) },
                    )
                }
            }
        }
        if (!descriptionUnderTitle && !description.isNullOrBlank()) {
            Text(
                text = description,
                color = NewSettingsDesign.TextMutedColor,
                fontSize = NewSettingsDesign.HelperTextSize,
            )
        }
    }
}

@Composable
private fun NewSettingsOptionChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val wrappedOnClick = rememberWrappedOnClick(onClick)
    val bgColor = when {
        selected -> NewSettingsDesign.AccentColor
        else -> NewSettingsDesign.resolvedSurfaceColor()
    }
    val textColor = when {
        !enabled -> NewSettingsDesign.TextMutedColor
        selected -> NewSettingsDesign.OnAccentColor
        else -> NewSettingsDesign.TextSecondaryColor
    }
    Box(
        modifier = modifier
            .heightIn(min = NewSettingsDesign.OptionChipMinHeight)
            .clip(RoundedCornerShape(NewSettingsDesign.OptionChipCornerRadius))
            .background(bgColor)
            .then(
                if (enabled) Modifier.clickable(onClick = wrappedOnClick) else Modifier,
            )
            .padding(
                horizontal = NewSettingsDesign.OptionChipPaddingHorizontal,
                vertical = NewSettingsDesign.OptionChipPaddingVertical,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = NewSettingsDesign.OptionChipTextSize,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun NewSettingsActionButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: NewSettingsButtonStyle = NewSettingsButtonStyle.Secondary,
    enabled: Boolean = true,
    settingId: String? = null,
    isFavorite: Boolean? = null,
    onToggleFavorite: (() -> Unit)? = null,
) {
    val wrappedOnClick = rememberWrappedOnClick(onClick)
    val (resolvedFavorite, resolvedToggleFavorite) = rememberResolvedFavoriteProps(
        settingId = settingId,
        isFavoriteOverride = isFavorite,
        onToggleFavoriteOverride = onToggleFavorite,
    )
    val bgColor = when (style) {
        NewSettingsButtonStyle.Primary -> NewSettingsDesign.AccentColor
        NewSettingsButtonStyle.Secondary -> NewSettingsDesign.resolvedCardElevatedColor()
        NewSettingsButtonStyle.Danger -> NewSettingsDesign.DangerColor.copy(alpha = 0.16f)
    }
    val textColor = when {
        !enabled -> NewSettingsDesign.TextMutedColor
        style == NewSettingsButtonStyle.Primary -> NewSettingsDesign.OnAccentColor
        style == NewSettingsButtonStyle.Danger -> NewSettingsDesign.DangerColor
        else -> NewSettingsDesign.TextPrimaryColor
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = NewSettingsDesign.ActionButtonMinHeight)
            .clip(RoundedCornerShape(NewSettingsDesign.ActionButtonCornerRadius))
            .background(if (enabled) bgColor else NewSettingsDesign.resolvedSurfaceColor())
            .then(
                if (enabled) Modifier.clickable(onClick = wrappedOnClick) else Modifier,
            )
            .padding(
                horizontal = NewSettingsDesign.ActionButtonPaddingHorizontal,
                vertical = NewSettingsDesign.ControlRowPaddingVertical,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(NewSettingsDesign.FavoriteStarLabelSpacing),
        ) {
            Text(
                text = label,
                color = textColor,
                fontSize = NewSettingsDesign.ControlLabelSize,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if ((resolvedFavorite != null) && (resolvedToggleFavorite != null)) {
                NewSettingsFavoriteStar(
                    isFavorite = resolvedFavorite,
                    onClick = resolvedToggleFavorite,
                )
            }
        }
    }
}
