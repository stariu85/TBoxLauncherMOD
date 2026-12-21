package vad.dashing.tbox.ui.launcher

import kotlin.math.roundToInt

/** Window rectangle in pixels, relative to the top-left corner of the VD work area. */
internal data class VirtualDisplayWindowBounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)

    fun isEmpty(): Boolean = width <= 0 || height <= 0
}

internal const val FREE_WINDOW_MIN_WIDTH_DP = 320
internal const val FREE_WINDOW_MIN_HEIGHT_DP = 220
internal const val MAX_FREE_WINDOW_DISPLAYS = 3

/**
 * Minimum free-window size in physical pixels for the effective launcher density
 * (resource density multiplied by [LauncherDevScaleState.scale]).
 */
internal fun resolveFreeWindowMinSizePx(density: Float): Pair<Int, Int> =
    (FREE_WINDOW_MIN_WIDTH_DP * density).roundToInt().coerceAtLeast(200) to
        (FREE_WINDOW_MIN_HEIGHT_DP * density).roundToInt().coerceAtLeast(200)

/**
 * An additional visible free-window VD. The most recently launched window is the state's
 * primary window; entries here are older windows (bounds are measured relative to the work
 * area, like [VirtualDisplayUiState.freeWindowBounds]). For the primary window `null` means
 * the full work area; an extra window always carries concrete bounds.
 */
internal data class VirtualDisplayFreeWindowEntry(
    val packageName: String,
    val slot: VirtualDisplaySlot,
    val bounds: VirtualDisplayWindowBounds?,
)

internal enum class FreeWindowTransform {
    MOVE,
    LEFT,
    RIGHT,
    BOTTOM,
}

internal fun fullVirtualDisplayWindowBounds(
    workWidth: Int,
    workHeight: Int,
): VirtualDisplayWindowBounds = VirtualDisplayWindowBounds(
    left = 0,
    top = 0,
    right = workWidth.coerceAtLeast(0),
    bottom = workHeight.coerceAtLeast(0),
)

/** null means «not resized from the initial state» — the whole work area is occupied. */
internal fun isFreeWindowFullBounds(
    bounds: VirtualDisplayWindowBounds?,
    workWidth: Int,
    workHeight: Int,
): Boolean {
    if (bounds == null) return true
    if (workWidth <= 0 || workHeight <= 0) return false
    return bounds.left <= 0 &&
        bounds.top <= 0 &&
        bounds.right >= workWidth &&
        bounds.bottom >= workHeight
}

internal fun resolveFreeWindowBounds(
    bounds: VirtualDisplayWindowBounds?,
    workWidth: Int,
    workHeight: Int,
    minWidth: Int,
    minHeight: Int,
): VirtualDisplayWindowBounds? {
    if (workWidth <= 0 || workHeight <= 0) return null
    val full = fullVirtualDisplayWindowBounds(workWidth, workHeight)
    if (bounds == null) return full
    return clampFreeWindowBounds(
        bounds = bounds,
        workWidth = workWidth,
        workHeight = workHeight,
        minWidth = minWidth,
        minHeight = minHeight,
    )
}

internal fun clampFreeWindowBounds(
    bounds: VirtualDisplayWindowBounds,
    workWidth: Int,
    workHeight: Int,
    minWidth: Int,
    minHeight: Int,
): VirtualDisplayWindowBounds {
    val safeWorkWidth = workWidth.coerceAtLeast(1)
    val safeWorkHeight = workHeight.coerceAtLeast(1)
    val safeMinWidth = minWidth.coerceIn(1, safeWorkWidth)
    val safeMinHeight = minHeight.coerceIn(1, safeWorkHeight)
    val width = bounds.width.coerceIn(safeMinWidth, safeWorkWidth)
    val height = bounds.height.coerceIn(safeMinHeight, safeWorkHeight)
    val left = bounds.left.coerceIn(0, safeWorkWidth - width)
    val top = bounds.top.coerceIn(0, safeWorkHeight - height)
    return VirtualDisplayWindowBounds(
        left = left,
        top = top,
        right = left + width,
        bottom = top + height,
    )
}

/**
 * Applies one resizing gesture to the bounds captured at drag start.
 * A move keeps the size; an edge drag moves only that edge and never lets the window
 * leave the work area or become smaller than the configured minimum.
 */
internal fun transformFreeWindowBounds(
    start: VirtualDisplayWindowBounds,
    transform: FreeWindowTransform,
    dx: Int,
    dy: Int,
    workWidth: Int,
    workHeight: Int,
    minWidth: Int,
    minHeight: Int,
): VirtualDisplayWindowBounds {
    val safeWorkWidth = workWidth.coerceAtLeast(1)
    val safeWorkHeight = workHeight.coerceAtLeast(1)
    val safeMinWidth = minWidth.coerceIn(1, safeWorkWidth)
    val safeMinHeight = minHeight.coerceIn(1, safeWorkHeight)
    val clampedStart = clampFreeWindowBounds(
        bounds = start,
        workWidth = safeWorkWidth,
        workHeight = safeWorkHeight,
        minWidth = safeMinWidth,
        minHeight = safeMinHeight,
    )
    return when (transform) {
        FreeWindowTransform.MOVE -> {
            val left = (clampedStart.left + dx).coerceIn(0, safeWorkWidth - clampedStart.width)
            val top = (clampedStart.top + dy).coerceIn(0, safeWorkHeight - clampedStart.height)
            clampedStart.copy(
                left = left,
                top = top,
                right = left + clampedStart.width,
                bottom = top + clampedStart.height,
            )
        }
        FreeWindowTransform.LEFT -> {
            val left = (clampedStart.left + dx).coerceIn(0, clampedStart.right - safeMinWidth)
            clampedStart.copy(left = left)
        }
        FreeWindowTransform.RIGHT -> {
            val right = (clampedStart.right + dx).coerceIn(clampedStart.left + safeMinWidth, safeWorkWidth)
            clampedStart.copy(right = right)
        }
        FreeWindowTransform.BOTTOM -> {
            val bottom = (clampedStart.bottom + dy).coerceIn(clampedStart.top + safeMinHeight, safeWorkHeight)
            clampedStart.copy(bottom = bottom)
        }
    }
}

internal fun encodeFreeWindowBounds(bounds: VirtualDisplayWindowBounds): String =
    "${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}"

internal fun decodeFreeWindowBounds(raw: String?): VirtualDisplayWindowBounds? {
    if (raw.isNullOrBlank()) return null
    val parts = raw.split(',').map { it.trim().toIntOrNull() ?: return null }
    if (parts.size != 4) return null
    val bounds = VirtualDisplayWindowBounds(parts[0], parts[1], parts[2], parts[3])
    if (bounds.left < 0 || bounds.top < 0 || bounds.isEmpty()) return null
    return bounds
}

internal fun shouldHideDesktopContentForVisibleVd(
    floatingUiEnabled: Boolean,
    state: VirtualDisplayUiState,
): Boolean = floatingUiEnabled &&
    state.hasAnyVisible &&
    !state.isFreeWindowDesktopExposed

/** Visible slots for any layout mode; used by focus, pause/resume and reconciliation. */
internal fun VirtualDisplayUiState.visibleVirtualDisplaySlots(): Set<VirtualDisplaySlot> = when (mode) {
    VirtualDisplayLayoutMode.HIDDEN -> emptySet()
    VirtualDisplayLayoutMode.SPLIT -> setOf(primarySlot, secondarySlot)
    VirtualDisplayLayoutMode.FREE_WINDOW -> buildSet {
        add(primarySlot)
        additionalFreeWindows.forEach { add(it.slot) }
    }
    VirtualDisplayLayoutMode.EMBEDDED,
    VirtualDisplayLayoutMode.FULL_WIDTH,
    -> setOf(primarySlot)
}

/**
 * All visible free windows in draw/z-order: older extras first, the primary window last.
 * Primary bounds stay `null` when it occupies the full work area.
 */
internal fun VirtualDisplayUiState.visibleFreeWindowEntries(): List<VirtualDisplayFreeWindowEntry> {
    if (mode != VirtualDisplayLayoutMode.FREE_WINDOW || !hasAnyVisible) return emptyList()
    val primary = primaryPackage?.takeIf { it.isNotBlank() }?.let {
        VirtualDisplayFreeWindowEntry(
            packageName = it,
            slot = primarySlot,
            bounds = freeWindowBounds,
        )
    }
    return if (primary == null) {
        additionalFreeWindows
    } else {
        additionalFreeWindows + primary
    }
}

internal fun VirtualDisplayUiState.freeWindowEntryForSlot(
    slot: VirtualDisplaySlot,
): VirtualDisplayFreeWindowEntry? = visibleFreeWindowEntries().firstOrNull { it.slot == slot }

/** Updates bounds of either the primary free window or one of the additional ones. */
internal fun VirtualDisplayUiState.withFreeWindowBounds(
    slot: VirtualDisplaySlot,
    bounds: VirtualDisplayWindowBounds?,
    revision: Long,
): VirtualDisplayUiState {
    if (mode != VirtualDisplayLayoutMode.FREE_WINDOW) return this
    if (slot == primarySlot) {
        return copy(freeWindowBounds = bounds, revision = revision)
    }
    val index = additionalFreeWindows.indexOfFirst { it.slot == slot }
    if (index < 0) return this
    val entries = additionalFreeWindows.toMutableList()
    entries[index] = entries[index].copy(bounds = bounds)
    return copy(additionalFreeWindows = entries, revision = revision)
}

/** Older free windows that may stay on screen when a new one is launched. */
internal fun retainedFreeWindowsForNextLaunch(
    state: VirtualDisplayUiState,
    launchingPackage: String,
    maxVisible: Int = MAX_FREE_WINDOW_DISPLAYS,
): List<VirtualDisplayFreeWindowEntry> {
    if (state.mode != VirtualDisplayLayoutMode.FREE_WINDOW || !state.hasAnyVisible) return emptyList()
    val keepCount = (maxVisible - 1).coerceAtLeast(0)
    if (keepCount == 0) return emptyList()
    return state.visibleFreeWindowEntries()
        .asSequence()
        .filter { it.packageName != launchingPackage }
        .filter {
            it.bounds != null &&
                !isFreeWindowFullBounds(
                    bounds = it.bounds,
                    workWidth = state.freeWindowWorkWidth,
                    workHeight = state.freeWindowWorkHeight,
                )
        }
        .toList()
        .takeLast(keepCount)
}

/**
 * Picks a VD slot for a newly launched free window while avoiding all retained windows.
 * Existing package slots are reused first; then a preferred group's free slot; then any
 * other non-reserved slot. Preferred group is only a preference — three free windows may
 * all belong to one category.
 */
internal fun selectFreeWindowSlotForLaunch(
    slotPackages: Map<VirtualDisplaySlot, Collection<String>>,
    lastAllocatedSlot: VirtualDisplaySlot?,
    packageName: String,
    preferredGroup: VirtualDisplayGroup?,
    reservedSlots: Set<VirtualDisplaySlot>,
): VirtualDisplaySlot? {
    val candidates = VirtualDisplaySlot.values().filter { it !in reservedSlots }
    if (candidates.isEmpty()) return null
    candidates.firstOrNull { slot ->
        packageName in (slotPackages[slot] ?: emptyList())
    }?.let { return it }

    val preferred = preferredGroup?.slots?.filter { it in candidates }.orEmpty()
    val ordered = preferred + candidates.filterNot { it in preferred }
    ordered.firstOrNull { slot ->
        (slotPackages[slot] ?: emptyList()).isEmpty()
    }?.let { return it }
    val lastIndex = lastAllocatedSlot?.let { ordered.indexOf(it) } ?: -1
    return ordered[(lastIndex + 1).mod(ordered.size)]
}

/**
 * True when the union of visible free-window rectangles covers the whole work area
 * (so no interactive desktop is exposed). Uses coordinate compression; there are at most
 * three windows, so this is cheap and exact.
 */
internal fun isWorkAreaCoveredByFreeWindows(
    workWidth: Int,
    workHeight: Int,
    windows: List<VirtualDisplayWindowBounds?>,
): Boolean {
    if (workWidth <= 0 || workHeight <= 0) return true
    val full = fullVirtualDisplayWindowBounds(workWidth, workHeight)
    val rects = windows.map { bounds ->
        val b = bounds ?: full
        VirtualDisplayWindowBounds(
            left = b.left.coerceIn(0, workWidth),
            top = b.top.coerceIn(0, workHeight),
            right = b.right.coerceIn(0, workWidth),
            bottom = b.bottom.coerceIn(0, workHeight),
        )
    }.filterNot { it.isEmpty() }
    if (rects.isEmpty()) return false
    val xs = (listOf(0, workWidth) + rects.flatMap { listOf(it.left, it.right) })
        .distinct()
        .sorted()
    val ys = (listOf(0, workHeight) + rects.flatMap { listOf(it.top, it.bottom) })
        .distinct()
        .sorted()
    for (xi in 0 until xs.lastIndex) {
        for (yi in 0 until ys.lastIndex) {
            val coversCell = rects.any { rect ->
                rect.left <= xs[xi] &&
                    rect.right >= xs[xi + 1] &&
                    rect.top <= ys[yi] &&
                    rect.bottom >= ys[yi + 1]
            }
            if (!coversCell) return false
        }
    }
    return true
}
