package vad.dashing.tbox.ui.launcher

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

sealed class LauncherHomeItem {
    abstract val key: String
    abstract val slotIndex: Int

    data class App(val packageName: String, override val slotIndex: Int) : LauncherHomeItem() {
        override val key: String = "app:$packageName@$slotIndex"
    }

    data class Split(val presetId: String, override val slotIndex: Int) : LauncherHomeItem() {
        override val key: String = "split:$presetId@$slotIndex"
    }

    data class TbmAutomation(
        val automationId: String,
        val automationName: String,
        val iconName: String,
        override val slotIndex: Int,
    ) : LauncherHomeItem() {
        override val key: String = "tbm_auto:$automationId@$slotIndex"
    }

    data class Destination(
        val title: String,
        val url: String,
        val iconName: String,
        override val slotIndex: Int,
        val colorHue: Float? = null,
        val presetId: String? = null,
        val openInProgramWindow: Boolean = false,
    ) : LauncherHomeItem() {
        override val key: String =
            if (!presetId.isNullOrBlank()) "dest_preset:$presetId@$slotIndex" else "destination@$slotIndex"
    }

    data class PhoneContact(
        val presetId: String,
        val name: String,
        val number: String,
        val showNumber: Boolean = true,
        val iconName: String = "phone",
        override val slotIndex: Int,
        val colorHue: Float? = null,
    ) : LauncherHomeItem() {
        override val key: String = "phone_dial:$presetId@$slotIndex"
    }

    data class Dialer(
        override val slotIndex: Int,
    ) : LauncherHomeItem() {
        override val key: String = "dcl_dialer@$slotIndex"
    }

    data class CustomWidget(
        val widgetId: String,
        val col: Int,
        val row: Int,
        val spanX: Int = 2,
        val spanY: Int = 2,
        override val slotIndex: Int = 0,
    ) : LauncherHomeItem() {
        override val key: String = "widget:$widgetId@$slotIndex"
    }

    /**
     * A persistent desktop widget that opens the bound app in its own VD surface.
     * [spanX]/[spanY] are grid slots; the default is 2×3.
     */
    data class ProgramWindow(
        val windowId: String,
        val packageName: String,
        val col: Int,
        val row: Int,
        val spanX: Int = 2,
        val spanY: Int = 3,
        override val slotIndex: Int = 0,
    ) : LauncherHomeItem() {
        override val key: String = "program_window:$windowId@$slotIndex"
    }

    fun withSlot(newSlot: Int): LauncherHomeItem = when (this) {
        is App -> copy(slotIndex = newSlot)
        is Split -> copy(presetId = presetId, slotIndex = newSlot)
        is TbmAutomation -> copy(slotIndex = newSlot)
        is Destination -> copy(slotIndex = newSlot)
        is PhoneContact -> copy(slotIndex = newSlot)
        is Dialer -> copy(slotIndex = newSlot)
        is CustomWidget -> copy(slotIndex = newSlot)
        is ProgramWindow -> copy(slotIndex = newSlot)
    }

    fun withColRow(newCol: Int, newRow: Int, gridColumns: Int): LauncherHomeItem {
        val cols = gridColumns.coerceAtLeast(1)
        val safeCol = newCol.coerceIn(0, cols - 1)
        val safeRow = newRow.coerceAtLeast(0)
        val newSlot = safeRow * cols + safeCol
        return when (this) {
            is CustomWidget -> copy(col = safeCol, row = safeRow, slotIndex = newSlot)
            is ProgramWindow -> copy(col = safeCol, row = safeRow, slotIndex = newSlot)
            else -> withSlot(newSlot)
        }
    }
}

internal fun areHomeItemsGridSized(item: LauncherHomeItem): Boolean =
    item is LauncherHomeItem.CustomWidget || item is LauncherHomeItem.ProgramWindow

internal fun homeItemSpan(item: LauncherHomeItem): Int =
    when (item) {
        is LauncherHomeItem.Destination -> 2
        is LauncherHomeItem.PhoneContact -> 2
        is LauncherHomeItem.CustomWidget -> item.spanX.coerceAtLeast(1)
        is LauncherHomeItem.ProgramWindow -> item.spanX.coerceAtLeast(1)
        else -> 1
    }

internal fun homeItemOccupiedSlots(item: LauncherHomeItem): List<Int> =
    item.slotIndex.let { start -> List(homeItemSpan(item)) { offset -> start + offset } }

internal fun homeItemCol(item: LauncherHomeItem, gridColumns: Int): Int {
    val cols = gridColumns.coerceAtLeast(1)
    return if (areHomeItemsGridSized(item)) {
        val sx = homeItemSpanX(item, cols)
        when (item) {
            is LauncherHomeItem.CustomWidget -> item.col.coerceIn(0, (cols - sx).coerceAtLeast(0))
            is LauncherHomeItem.ProgramWindow -> item.col.coerceIn(0, (cols - sx).coerceAtLeast(0))
            else -> 0
        }
    } else {
        item.slotIndex.coerceAtLeast(0) % cols
    }
}

internal fun homeItemRow(item: LauncherHomeItem, gridColumns: Int): Int {
    val cols = gridColumns.coerceAtLeast(1)
    return if (areHomeItemsGridSized(item)) {
        when (item) {
            is LauncherHomeItem.CustomWidget -> item.row.coerceAtLeast(0)
            is LauncherHomeItem.ProgramWindow -> item.row.coerceAtLeast(0)
            else -> 0
        }
    } else {
        item.slotIndex.coerceAtLeast(0) / cols
    }
}

internal fun homeItemSpanX(item: LauncherHomeItem, gridColumns: Int): Int {
    val cols = gridColumns.coerceAtLeast(1)
    return when (item) {
        is LauncherHomeItem.CustomWidget -> item.spanX.coerceIn(1, cols)
        is LauncherHomeItem.ProgramWindow -> item.spanX.coerceIn(1, cols)
        is LauncherHomeItem.Destination -> 2.coerceAtMost(cols)
        is LauncherHomeItem.PhoneContact -> 2.coerceAtMost(cols)
        else -> 1
    }
}

internal fun homeItemSpanY(item: LauncherHomeItem): Int =
    when (item) {
        is LauncherHomeItem.CustomWidget -> item.spanY.coerceIn(1, GRID_ROWS_MAX)
        is LauncherHomeItem.ProgramWindow -> item.spanY.coerceIn(1, GRID_ROWS_MAX)
        else -> 1
    }

/**
 * Returns true when a program-window widget fits vertically inside `[0, gridRows)`.
 */
internal fun programWindowFitsVertically(
    item: LauncherHomeItem.ProgramWindow,
    gridRows: Int,
): Boolean {
    val safeRows = gridRows.coerceAtLeast(1)
    return item.row >= 0 && item.row + homeItemSpanY(item) <= safeRows
}

internal fun removeOutOfBoundsProgramWindows(
    items: List<LauncherHomeItem>,
    gridRows: Int,
): Pair<List<LauncherHomeItem>, List<LauncherHomeItem.ProgramWindow>> {
    val kept = mutableListOf<LauncherHomeItem>()
    val removed = mutableListOf<LauncherHomeItem.ProgramWindow>()
    for (item in items) {
        if (item is LauncherHomeItem.ProgramWindow && !programWindowFitsVertically(item, gridRows)) {
            removed += item
        } else {
            kept += item
        }
    }
    return kept to removed
}

internal fun homeItemOccupiedCells2D(
    item: LauncherHomeItem,
    gridColumns: Int,
): List<Pair<Int, Int>> {
    val startCol = homeItemCol(item, gridColumns)
    val startRow = homeItemRow(item, gridColumns)
    val sx = homeItemSpanX(item, gridColumns)
    val sy = homeItemSpanY(item)
    return buildList(sx * sy) {
        for (r in startRow until startRow + sy) {
            for (c in startCol until startCol + sx) {
                add(c to r)
            }
        }
    }
}

internal fun canPlaceHomeItem2D(
    col: Int,
    row: Int,
    spanX: Int,
    spanY: Int,
    gridColumns: Int,
    items: List<LauncherHomeItem>,
    excluded: Set<LauncherHomeItem> = emptySet(),
    maxRows: Int = Int.MAX_VALUE,
): Boolean {
    val cols = gridColumns.coerceAtLeast(1)
    if (col < 0 || row < 0 || spanX < 1 || spanY < 1) return false
    if (col + spanX > cols) return false
    if (maxRows < Int.MAX_VALUE && row + spanY > maxRows) return false
    val occupied = items.asSequence()
        .filter { it !in excluded }
        .flatMap { homeItemOccupiedCells2D(it, cols).asSequence() }
        .toSet()
    for (r in row until row + spanY) {
        for (c in col until col + spanX) {
            if ((c to r) in occupied) return false
        }
    }
    return true
}

internal fun findAvailableArea2D(
    items: List<LauncherHomeItem>,
    spanX: Int,
    spanY: Int,
    gridColumns: Int,
    preferredCol: Int = -1,
    preferredRow: Int = -1,
    maxRows: Int = 50,
): Pair<Int, Int>? {
    val cols = gridColumns.coerceAtLeast(1)
    val sx = spanX.coerceIn(1, cols)
    val sy = spanY.coerceIn(1, maxRows.coerceAtLeast(1))
    if (preferredCol >= 0 && preferredRow >= 0 &&
        canPlaceHomeItem2D(
            col = preferredCol,
            row = preferredRow,
            spanX = sx,
            spanY = sy,
            gridColumns = cols,
            items = items,
            maxRows = maxRows,
        )
    ) {
        return preferredCol to preferredRow
    }
    for (r in 0..(maxRows - sy)) {
        for (c in 0..(cols - sx)) {
            if (canPlaceHomeItem2D(c, r, sx, sy, cols, items, maxRows = maxRows)) {
                return c to r
            }
        }
    }
    return null
}

internal data class HomeWidgetPlacement(
    val col: Int,
    val row: Int,
    val spanX: Int,
    val spanY: Int,
)

/**
 * Generates allowed `(spanX, spanY)` candidates fitting inside [gridColumns]×[gridRows],
 * ordered from minimal shrinking (largest area, fewest reduction steps, closest aspect ratio)
 * down to the widget's minimum allowed size. Returns empty when even the minimum size does not fit.
 */
internal fun buildWidgetPlacementCandidates(
    desiredSpanX: Int,
    desiredSpanY: Int,
    gridColumns: Int,
    gridRows: Int,
    constraint: CustomWidgetSizeConstraint? = null,
): List<Pair<Int, Int>> {
    val cols = gridColumns.coerceAtLeast(1)
    val rows = gridRows.coerceAtLeast(1)
    val allowedSizes = constraint?.allowedSizes
    if (allowedSizes != null) {
        val fitting = allowedSizes
            .filter { (sx, sy) -> sx in 1..cols && sy in 1..rows }
            .distinct()
        if (fitting.isEmpty()) return emptyList()
        val targetX = desiredSpanX.coerceIn(1, cols)
        val targetY = desiredSpanY.coerceIn(1, rows)
        val targetAspect = targetX.toFloat() / targetY.toFloat()
        val shrunk = fitting.filter { (sx, sy) -> sx <= targetX && sy <= targetY }
        val sortedShrunk = shrunk.sortedWith(
            compareByDescending<Pair<Int, Int>> { it.first * it.second }
                .thenBy { (targetX - it.first) + (targetY - it.second) }
                .thenBy { kotlin.math.abs((it.first.toFloat() / it.second.toFloat()) - targetAspect) }
                .thenByDescending { it.first },
        )
        val larger = (fitting - sortedShrunk.toSet()).sortedWith(
            compareBy<Pair<Int, Int>> { kotlin.math.abs(it.first - targetX) + kotlin.math.abs(it.second - targetY) }
                .thenBy { it.first * it.second },
        )
        return sortedShrunk + larger
    }

    val minX = (constraint?.minSpanX ?: 1).coerceAtLeast(1)
    val maxX = (constraint?.maxSpanX ?: GRID_COLUMNS_MAX).coerceAtMost(cols)
    val minY = (constraint?.minSpanY ?: 1).coerceAtLeast(1)
    val maxY = (constraint?.maxSpanY ?: GRID_ROWS_MAX).coerceAtMost(rows)
    if (minX > maxX || minY > maxY) return emptyList()

    val targetX = desiredSpanX.coerceIn(minX, maxX)
    val targetY = desiredSpanY.coerceIn(minY, maxY)
    val targetAspect = targetX.toFloat() / targetY.toFloat()
    return buildList {
        for (sx in targetX downTo minX) {
            for (sy in targetY downTo minY) {
                add(sx to sy)
            }
        }
    }.sortedWith(
        compareByDescending<Pair<Int, Int>> { it.first * it.second }
            .thenBy { (targetX - it.first) + (targetY - it.second) }
            .thenBy { kotlin.math.abs((it.first.toFloat() / it.second.toFloat()) - targetAspect) }
            .thenByDescending { it.first },
    )
}

internal fun findWidgetPlacement2D(
    items: List<LauncherHomeItem>,
    desiredSpanX: Int,
    desiredSpanY: Int,
    gridColumns: Int,
    gridRows: Int,
    constraint: CustomWidgetSizeConstraint? = null,
    preferredCol: Int = -1,
    preferredRow: Int = -1,
): HomeWidgetPlacement? {
    val cols = gridColumns.coerceAtLeast(1)
    val rows = gridRows.coerceAtLeast(1)
    val candidates = buildWidgetPlacementCandidates(
        desiredSpanX = desiredSpanX,
        desiredSpanY = desiredSpanY,
        gridColumns = cols,
        gridRows = rows,
        constraint = constraint,
    )
    for ((sx, sy) in candidates) {
        val found = findAvailableArea2D(
            items = items,
            spanX = sx,
            spanY = sy,
            gridColumns = cols,
            preferredCol = preferredCol,
            preferredRow = preferredRow,
            maxRows = rows,
        )
        if (found != null) {
            return HomeWidgetPlacement(
                col = found.first,
                row = found.second,
                spanX = sx,
                spanY = sy,
            )
        }
    }
    return null
}

internal fun moveHomeItem2D(
    items: List<LauncherHomeItem>,
    item: LauncherHomeItem,
    targetCol: Int,
    targetRow: Int,
    gridColumns: Int,
    maxRows: Int = Int.MAX_VALUE,
): List<LauncherHomeItem> {
    val cols = gridColumns.coerceAtLeast(1)
    val fromCol = homeItemCol(item, cols)
    val fromRow = homeItemRow(item, cols)
    if (fromCol == targetCol && fromRow == targetRow) return items

    val sx = homeItemSpanX(item, cols)
    val sy = homeItemSpanY(item)
    if (targetCol < 0 || targetRow < 0 || targetCol + sx > cols) return items
    if (maxRows < Int.MAX_VALUE && targetRow + sy > maxRows) return items

    val targetCells = buildSet {
        for (r in targetRow until targetRow + sy) {
            for (c in targetCol until targetCol + sx) {
                add(c to r)
            }
        }
    }

    val overlapping = items.filter { other ->
        other != item && homeItemOccupiedCells2D(other, cols).any { it in targetCells }
    }

    if (overlapping.isEmpty()) {
        return items.map { cur ->
            if (cur == item) cur.withColRow(targetCol, targetRow, cols) else cur
        }
    }

    if (overlapping.size == 1) {
        val targetItem = overlapping.first()
        val excluded = setOf(item, targetItem)
        val tSx = homeItemSpanX(targetItem, cols)
        val tSy = homeItemSpanY(targetItem)
        val canPlaceMoved = canPlaceHomeItem2D(targetCol, targetRow, sx, sy, cols, items, excluded, maxRows = maxRows)
        val canPlaceSwapped = canPlaceHomeItem2D(fromCol, fromRow, tSx, tSy, cols, items, excluded, maxRows = maxRows)
        if (canPlaceMoved && canPlaceSwapped) {
            return items.map { cur ->
                when (cur) {
                    item -> cur.withColRow(targetCol, targetRow, cols)
                    targetItem -> cur.withColRow(fromCol, fromRow, cols)
                    else -> cur
                }
            }
        }
    }

    return items
}

internal fun canMoveHomeItem2D(
    items: List<LauncherHomeItem>,
    item: LauncherHomeItem,
    targetCol: Int,
    targetRow: Int,
    gridColumns: Int,
    maxRows: Int = Int.MAX_VALUE,
): Boolean {
    val cols = gridColumns.coerceAtLeast(1)
    val fromCol = homeItemCol(item, cols)
    val fromRow = homeItemRow(item, cols)
    if (fromCol == targetCol && fromRow == targetRow) return true

    val sx = homeItemSpanX(item, cols)
    val sy = homeItemSpanY(item)
    if (targetCol < 0 || targetRow < 0 || targetCol + sx > cols) return false
    if (maxRows < Int.MAX_VALUE && targetRow + sy > maxRows) return false

    val targetCells = buildSet {
        for (r in targetRow until targetRow + sy) {
            for (c in targetCol until targetCol + sx) {
                add(c to r)
            }
        }
    }

    val overlapping = items.filter { other ->
        other != item && homeItemOccupiedCells2D(other, cols).any { it in targetCells }
    }
    if (overlapping.isEmpty()) return true
    if (overlapping.size == 1) {
        val targetItem = overlapping.first()
        val excluded = setOf(item, targetItem)
        val tSx = homeItemSpanX(targetItem, cols)
        val tSy = homeItemSpanY(targetItem)
        return canPlaceHomeItem2D(targetCol, targetRow, sx, sy, cols, items, excluded, maxRows = maxRows) &&
            canPlaceHomeItem2D(fromCol, fromRow, tSx, tSy, cols, items, excluded, maxRows = maxRows)
    }
    return false
}

internal fun resizeHomeItem2D(
    items: List<LauncherHomeItem>,
    item: LauncherHomeItem,
    newSpanX: Int,
    newSpanY: Int,
    gridColumns: Int,
    maxRows: Int = 50,
    spec: CustomWidgetSpec? = null,
): List<LauncherHomeItem> {
    if (!areHomeItemsGridSized(item)) return items
    val cols = gridColumns.coerceAtLeast(1)
    val col = homeItemCol(item, cols)
    val row = homeItemRow(item, cols)
    val maxAvailX = (cols - col).coerceAtLeast(1)
    val maxAvailY = (maxRows - row).coerceIn(1, GRID_ROWS_MAX)
    val constraint = if (item is LauncherHomeItem.CustomWidget) spec?.sizeConstraint() else null
    val currentSpanX = homeItemSpanX(item, cols)
    val currentSpanY = homeItemSpanY(item)
    val sx: Int
    val sy: Int
    if (constraint != null) {
        val resolved = resolveConstrainedWidgetResizeSpan(
            spec = spec,
            currentSpanX = currentSpanX,
            currentSpanY = currentSpanY,
            desiredSpanX = newSpanX,
            desiredSpanY = newSpanY,
            maxAvailableSpanX = maxAvailX,
            maxAvailableSpanY = maxAvailY,
            axis = WidgetResizeAxis.BOTH,
        )
        sx = resolved.first
        sy = resolved.second
        if (!constraint.isAllowed(sx, sy)) return items
    } else {
        sx = newSpanX.coerceIn(1, maxAvailX)
        sy = newSpanY.coerceIn(1, maxAvailY)
    }
    if (sx == currentSpanX && sy == currentSpanY) return items
    if (!canPlaceHomeItem2D(col, row, sx, sy, cols, items, excluded = setOf(item), maxRows = maxRows)) {
        return items
    }
    return items.map { cur ->
        if (cur == item) {
            when (item) {
                is LauncherHomeItem.CustomWidget -> item.copy(
                    col = col,
                    row = row,
                    spanX = sx,
                    spanY = sy,
                    slotIndex = row * cols + col,
                )
                is LauncherHomeItem.ProgramWindow -> item.copy(
                    col = col,
                    row = row,
                    spanX = sx,
                    spanY = sy,
                    slotIndex = row * cols + col,
                )
                else -> cur
            }
        } else {
            cur
        }
    }
}

internal fun buildDefaultTopWidgetsForGrid(gridColumns: Int): List<LauncherHomeItem.CustomWidget> {
    val cols = gridColumns.coerceAtLeast(GRID_COLUMNS_MIN)
    return when {
        cols >= 13 -> listOf(
            LauncherHomeItem.CustomWidget(BUILTIN_VEHICLE_STATUS_WIDGET_ID, col = 0, row = 0, spanX = 1, spanY = 1, slotIndex = 0),
            LauncherHomeItem.CustomWidget(BUILTIN_ODOMETER_WIDGET_ID, col = 1, row = 0, spanX = 3, spanY = 1, slotIndex = 1),
            LauncherHomeItem.CustomWidget(BUILTIN_FUEL_WIDGET_ID, col = 4, row = 0, spanX = 3, spanY = 1, slotIndex = 4),
            LauncherHomeItem.CustomWidget(BUILTIN_TEMPERATURE_WIDGET_ID, col = 7, row = 0, spanX = 3, spanY = 1, slotIndex = 7),
            LauncherHomeItem.CustomWidget(BUILTIN_SETTINGS_WIDGET_ID, col = 10, row = 0, spanX = 3, spanY = 1, slotIndex = 10),
        )
        cols == 12 -> listOf(
            LauncherHomeItem.CustomWidget(BUILTIN_VEHICLE_STATUS_WIDGET_ID, col = 0, row = 0, spanX = 1, spanY = 1, slotIndex = 0),
            LauncherHomeItem.CustomWidget(BUILTIN_ODOMETER_WIDGET_ID, col = 1, row = 0, spanX = 3, spanY = 1, slotIndex = 1),
            LauncherHomeItem.CustomWidget(BUILTIN_FUEL_WIDGET_ID, col = 4, row = 0, spanX = 3, spanY = 1, slotIndex = 4),
            LauncherHomeItem.CustomWidget(BUILTIN_TEMPERATURE_WIDGET_ID, col = 7, row = 0, spanX = 2, spanY = 1, slotIndex = 7),
            LauncherHomeItem.CustomWidget(BUILTIN_SETTINGS_WIDGET_ID, col = 9, row = 0, spanX = 3, spanY = 1, slotIndex = 9),
        )
        cols == 11 -> listOf(
            LauncherHomeItem.CustomWidget(BUILTIN_VEHICLE_STATUS_WIDGET_ID, col = 0, row = 0, spanX = 1, spanY = 1, slotIndex = 0),
            LauncherHomeItem.CustomWidget(BUILTIN_ODOMETER_WIDGET_ID, col = 1, row = 0, spanX = 3, spanY = 1, slotIndex = 1),
            LauncherHomeItem.CustomWidget(BUILTIN_FUEL_WIDGET_ID, col = 4, row = 0, spanX = 2, spanY = 1, slotIndex = 4),
            LauncherHomeItem.CustomWidget(BUILTIN_TEMPERATURE_WIDGET_ID, col = 6, row = 0, spanX = 2, spanY = 1, slotIndex = 6),
            LauncherHomeItem.CustomWidget(BUILTIN_SETTINGS_WIDGET_ID, col = 8, row = 0, spanX = 3, spanY = 1, slotIndex = 8),
        )
        cols == 10 -> listOf(
            LauncherHomeItem.CustomWidget(BUILTIN_VEHICLE_STATUS_WIDGET_ID, col = 0, row = 0, spanX = 1, spanY = 1, slotIndex = 0),
            LauncherHomeItem.CustomWidget(BUILTIN_ODOMETER_WIDGET_ID, col = 1, row = 0, spanX = 2, spanY = 1, slotIndex = 1),
            LauncherHomeItem.CustomWidget(BUILTIN_FUEL_WIDGET_ID, col = 3, row = 0, spanX = 2, spanY = 1, slotIndex = 3),
            LauncherHomeItem.CustomWidget(BUILTIN_TEMPERATURE_WIDGET_ID, col = 5, row = 0, spanX = 2, spanY = 1, slotIndex = 5),
            LauncherHomeItem.CustomWidget(BUILTIN_SETTINGS_WIDGET_ID, col = 7, row = 0, spanX = 3, spanY = 1, slotIndex = 7),
        )
        else -> {
            val specs = listOf(
                BUILTIN_VEHICLE_STATUS_WIDGET_ID to (1 to 1),
                BUILTIN_ODOMETER_WIDGET_ID to (2 to 1),
                BUILTIN_FUEL_WIDGET_ID to (2 to 1),
                BUILTIN_TEMPERATURE_WIDGET_ID to (2 to 1),
                BUILTIN_SETTINGS_WIDGET_ID to (3.coerceAtMost(cols) to 1),
            )
            val placed = mutableListOf<LauncherHomeItem.CustomWidget>()
            for ((widgetId, spans) in specs) {
                val pos = findAvailableArea2D(
                    items = placed,
                    spanX = spans.first,
                    spanY = spans.second,
                    gridColumns = cols,
                    maxRows = GRID_ROWS_MAX,
                ) ?: continue
                placed += LauncherHomeItem.CustomWidget(
                    widgetId = widgetId,
                    col = pos.first,
                    row = pos.second,
                    spanX = spans.first,
                    spanY = spans.second,
                    slotIndex = pos.second * cols + pos.first,
                )
            }
            placed
        }
    }
}

internal fun findDestinationHomeSlot(
    items: List<LauncherHomeItem>,
    targetSlot: Int,
    gridColumns: Int,
    maxSlot: Int = 1000,
    gridRows: Int = Int.MAX_VALUE,
): Int? {
    val columns = gridColumns.coerceAtLeast(2)
    val prefCol = if (targetSlot >= 0) targetSlot % columns else -1
    val prefRow = if (targetSlot >= 0) targetSlot / columns else -1
    val maxRows = if (gridRows < Int.MAX_VALUE) {
        gridRows.coerceAtLeast(1)
    } else {
        (maxSlot / columns).coerceAtLeast(20)
    }
    val pos = findAvailableArea2D(
        items = items,
        spanX = 2,
        spanY = 1,
        gridColumns = columns,
        preferredCol = prefCol,
        preferredRow = prefRow,
        maxRows = maxRows,
    ) ?: return null
    val slot = pos.second * columns + pos.first
    return if (slot <= maxSlot) slot else null
}

internal fun moveHomeItems(
    items: List<LauncherHomeItem>,
    fromSlot: Int,
    toSlot: Int,
    gridColumns: Int,
): List<LauncherHomeItem> {
    if (fromSlot == toSlot || gridColumns <= 0) return items
    val fromItem = items.firstOrNull { it.slotIndex == fromSlot } ?: return items
    val targetCol = toSlot % gridColumns
    val targetRow = toSlot / gridColumns
    return moveHomeItem2D(items, fromItem, targetCol, targetRow, gridColumns)
}

internal object LauncherHomeStore {
    private const val PREFS = "tbox_launcher_app_config"
    private const val KEY_HOME = "home_items_json"
    private const val KEY_AUTOSTART = "autostart_item_key"

    internal fun homeItemsKeyForPage(page: Int): String =
        when (val normalized = LauncherAppConfigStore.normalizeHomePage(page)) {
            0 -> KEY_HOME
            else -> "${KEY_HOME}_page_$normalized"
        }

    private val _revision = MutableStateFlow(0)
    internal val revisionFlow: StateFlow<Int> = _revision

    internal fun notifyChanged() {
        _revision.value++
    }

    /** Key ([LauncherHomeItem.key]) of the single shortcut launched at launcher start; null = off. */
    fun autostartKey(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_AUTOSTART, null)
            ?.takeIf { it.isNotBlank() }

    fun setAutostartKey(context: Context, key: String?) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .apply { if (key == null) remove(KEY_AUTOSTART) else putString(KEY_AUTOSTART, key) }
            .apply()
        notifyChanged()
    }

    const val DEFAULT_HOME_ITEMS_RAW =
        "[{\"type\":\"custom_widget\",\"widgetId\":\"builtin_vehicle_status\",\"col\":0,\"row\":0,\"spanX\":1,\"spanY\":1,\"slot\":0}," +
            "{\"type\":\"custom_widget\",\"widgetId\":\"builtin_odometer\",\"col\":1,\"row\":0,\"spanX\":3,\"spanY\":1,\"slot\":1}," +
            "{\"type\":\"custom_widget\",\"widgetId\":\"builtin_fuel\",\"col\":4,\"row\":0,\"spanX\":3,\"spanY\":1,\"slot\":4}," +
            "{\"type\":\"custom_widget\",\"widgetId\":\"builtin_temperature\",\"col\":7,\"row\":0,\"spanX\":3,\"spanY\":1,\"slot\":7}," +
            "{\"type\":\"custom_widget\",\"widgetId\":\"builtin_settings\",\"col\":10,\"row\":0,\"spanX\":3,\"spanY\":1,\"slot\":10}," +
            "{\"type\":\"app\",\"package\":\"ru.yandex.yandexnavi\",\"slot\":13}]"

    fun loadItems(
        context: Context,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ): List<LauncherHomeItem> {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(homeItemsKeyForPage(normalizedPage), null)
        if (!raw.isNullOrBlank()) {
            return parseItems(raw)
        }
        if (normalizedPage != 0) {
            return emptyList()
        }
        val fromGrid = migrateFromGrid(context)
        if (fromGrid.isNotEmpty()) {
            return fromGrid
        }
        return parseItems(DEFAULT_HOME_ITEMS_RAW).also { saveItems(context, it, page = 0) }
    }

    fun loadAllPagesItems(context: Context): List<LauncherHomeItem> =
        buildList {
            for (page in 0 until HOME_PAGE_COUNT) {
                addAll(loadItems(context, page = page))
            }
        }

    internal fun encodeItems(items: List<LauncherHomeItem>): String {
        val array = JSONArray()
        items.forEach { item ->
            when (item) {
                is LauncherHomeItem.App -> array.put(
                    JSONObject().put("type", "app").put("package", item.packageName).put("slot", item.slotIndex),
                )
                is LauncherHomeItem.Split -> array.put(
                    JSONObject().put("type", "split").put("id", item.presetId).put("slot", item.slotIndex),
                )
                is LauncherHomeItem.TbmAutomation -> array.put(
                    JSONObject()
                        .put("type", "tbm_automation")
                        .put("id", item.automationId)
                        .put("name", item.automationName)
                        .put("icon", item.iconName)
                        .put("slot", item.slotIndex),
                )
                is LauncherHomeItem.Destination -> array.put(
                    JSONObject()
                        .put("type", "destination")
                        .put("title", item.title)
                        .put("url", item.url)
                        .put("icon", item.iconName)
                        .put("color_hue", item.colorHue?.toDouble() ?: JSONObject.NULL)
                        .put("presetId", item.presetId ?: JSONObject.NULL)
                        .put("open_in_program_window", item.openInProgramWindow)
                        .put("slot", item.slotIndex),
                )
                is LauncherHomeItem.PhoneContact -> array.put(
                    JSONObject()
                        .put("type", "phone_contact")
                        .put("presetId", item.presetId)
                        .put("name", item.name)
                        .put("number", item.number)
                        .put("show_number", item.showNumber)
                        .put("icon", item.iconName)
                        .put("color_hue", item.colorHue?.toDouble() ?: JSONObject.NULL)
                        .put("slot", item.slotIndex),
                )
                is LauncherHomeItem.Dialer -> array.put(
                    JSONObject()
                        .put("type", "dcl_dialer")
                        .put("slot", item.slotIndex),
                )
                is LauncherHomeItem.CustomWidget -> array.put(
                    JSONObject()
                        .put("type", "custom_widget")
                        .put("widgetId", item.widgetId)
                        .put("col", item.col)
                        .put("row", item.row)
                        .put("spanX", item.spanX)
                        .put("spanY", item.spanY)
                        .put("slot", item.slotIndex),
                )
                is LauncherHomeItem.ProgramWindow -> array.put(
                    JSONObject()
                        .put("type", "program_window")
                        .put("windowId", item.windowId)
                        .put("package", item.packageName)
                        .put("col", item.col)
                        .put("row", item.row)
                        .put("spanX", item.spanX)
                        .put("spanY", item.spanY)
                        .put("slot", item.slotIndex),
                )
            }
        }
        return array.toString()
    }

    fun saveItems(
        context: Context,
        items: List<LauncherHomeItem>,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ) {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(homeItemsKeyForPage(normalizedPage), encodeItems(items))
            .apply()
        notifyChanged()
    }

    private fun resolveSingleCellSlot(
        context: Context,
        items: List<LauncherHomeItem>,
        targetSlot: Int,
        page: Int,
    ): Int? {
        val cols = LauncherAppConfigStore.gridColumns(context, page = page).coerceAtLeast(1)
        val rows = LauncherAppConfigStore.gridRows(context, page = page).coerceAtLeast(1)
        val prefCol = if (targetSlot >= 0) targetSlot % cols else -1
        val prefRow = if (targetSlot >= 0) targetSlot / cols else -1
        val pos = findAvailableArea2D(
            items = items,
            spanX = 1,
            spanY = 1,
            gridColumns = cols,
            preferredCol = prefCol,
            preferredRow = prefRow,
            maxRows = rows,
        ) ?: return null
        return pos.second * cols + pos.first
    }

    fun addApp(
        context: Context,
        packageName: String,
        targetSlot: Int = -1,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ): Boolean {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage).toMutableList()
        val slot = resolveSingleCellSlot(context, items, targetSlot, normalizedPage) ?: return false
        items.add(LauncherHomeItem.App(packageName, slot))
        saveItems(context, items, page = normalizedPage)
        return true
    }

    fun addSplit(
        context: Context,
        presetId: String,
        targetSlot: Int = -1,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ): Boolean {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage).toMutableList()
        val slot = resolveSingleCellSlot(context, items, targetSlot, normalizedPage) ?: return false
        items.add(LauncherHomeItem.Split(presetId, slot))
        saveItems(context, items, page = normalizedPage)
        return true
    }

    fun addTbmAutomation(
        context: Context,
        automationId: String,
        automationName: String,
        iconName: String,
        targetSlot: Int = -1,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ): Boolean {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage).toMutableList()
        val slot = resolveSingleCellSlot(context, items, targetSlot, normalizedPage) ?: return false
        items.add(LauncherHomeItem.TbmAutomation(automationId, automationName, iconName, slot))
        saveItems(context, items, page = normalizedPage)
        return true
    }

    fun addDialer(
        context: Context,
        targetSlot: Int = -1,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ): Boolean {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage).toMutableList()
        val slot = resolveSingleCellSlot(context, items, targetSlot, normalizedPage) ?: return false
        items.add(LauncherHomeItem.Dialer(slot))
        saveItems(context, items, page = normalizedPage)
        return true
    }

    fun addDestination(
        context: Context,
        title: String,
        url: String,
        iconName: String,
        colorHue: Float? = null,
        presetId: String? = null,
        openInProgramWindow: Boolean = false,
        targetSlot: Int = -1,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ): Boolean {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage).toMutableList()
        val slot = findDestinationHomeSlot(
            items = items,
            targetSlot = targetSlot,
            gridColumns = LauncherAppConfigStore.gridColumns(context, page = normalizedPage),
            gridRows = LauncherAppConfigStore.gridRows(context, page = normalizedPage),
        ) ?: return false
        items.add(
            LauncherHomeItem.Destination(
                title = title.trim(),
                url = url.trim(),
                iconName = iconName,
                slotIndex = slot,
                colorHue = colorHue,
                presetId = presetId?.takeIf { it.isNotBlank() },
                openInProgramWindow = openInProgramWindow,
            ),
        )
        saveItems(context, items, page = normalizedPage)
        return true
    }

    fun addDestinationPreset(
        context: Context,
        preset: LauncherDestinationPreset,
        targetSlot: Int = -1,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ): Boolean = addDestination(
        context = context,
        title = preset.title,
        url = preset.url,
        iconName = preset.iconName,
        colorHue = preset.colorHue,
        presetId = preset.id,
        openInProgramWindow = preset.openInProgramWindow,
        targetSlot = targetSlot,
        page = page,
    )

    fun addPhoneContact(
        context: Context,
        preset: LauncherPhonePreset,
        targetSlot: Int = -1,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ): Boolean {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage).toMutableList()
        val slot = findDestinationHomeSlot(
            items = items,
            targetSlot = targetSlot,
            gridColumns = LauncherAppConfigStore.gridColumns(context, page = normalizedPage),
            gridRows = LauncherAppConfigStore.gridRows(context, page = normalizedPage),
        ) ?: return false
        items.add(
            LauncherHomeItem.PhoneContact(
                presetId = preset.id,
                name = preset.name.trim(),
                number = preset.number.trim(),
                showNumber = preset.showNumber,
                iconName = preset.iconName,
                slotIndex = slot,
                colorHue = preset.colorHue,
            ),
        )
        saveItems(context, items, page = normalizedPage)
        return true
    }

    fun addCustomWidget(
        context: Context,
        widgetId: String,
        spanX: Int = 2,
        spanY: Int = 2,
        targetSlot: Int = -1,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ): Boolean {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage).toMutableList()
        val cols = LauncherAppConfigStore.gridColumns(context, page = normalizedPage).coerceAtLeast(1)
        val rows = LauncherAppConfigStore.gridRows(context, page = normalizedPage).coerceAtLeast(1)
        val spec = LauncherCustomWidgetStore.getWidget(context, widgetId)
        val constraint = spec?.sizeConstraint()
        val prefCol = if (targetSlot >= 0) targetSlot % cols else -1
        val prefRow = if (targetSlot >= 0) targetSlot / cols else -1

        val placement = findWidgetPlacement2D(
            items = items,
            desiredSpanX = spanX,
            desiredSpanY = spanY,
            gridColumns = cols,
            gridRows = rows,
            constraint = constraint,
            preferredCol = prefCol,
            preferredRow = prefRow,
        ) ?: return false
        val slot = placement.row * cols + placement.col
        items.add(
            LauncherHomeItem.CustomWidget(
                widgetId = widgetId,
                col = placement.col,
                row = placement.row,
                spanX = placement.spanX,
                spanY = placement.spanY,
                slotIndex = slot,
            ),
        )
        saveItems(context, items, page = normalizedPage)
        return true
    }

    const val MAX_PROGRAM_WINDOWS = 4

    fun countProgramWindows(context: Context): Int =
        loadAllPagesItems(context).count { it is LauncherHomeItem.ProgramWindow }

    /**
     * Adds a program-window widget in the first free area of the default 2×3 size.
     * Returns false at the four-window limit, for a blank package, or when no area fits.
     */
    fun addProgramWindow(
        context: Context,
        packageName: String,
        targetSlot: Int = -1,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
        windowId: String = java.util.UUID.randomUUID().toString(),
    ): Boolean {
        if (packageName.isBlank()) return false
        if (countProgramWindows(context) >= MAX_PROGRAM_WINDOWS) return false
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage).toMutableList()
        val cols = LauncherAppConfigStore.gridColumns(context, page = normalizedPage).coerceAtLeast(1)
        val rows = LauncherAppConfigStore.gridRows(context, page = normalizedPage).coerceAtLeast(1)
        val preferredCol = if (targetSlot >= 0) targetSlot % cols else -1
        val preferredRow = if (targetSlot >= 0) targetSlot / cols else -1
        val spanX = 2.coerceAtMost(cols)
        val spanY = 3
        if (spanY > rows) return false
        val area = findAvailableArea2D(
            items = items,
            spanX = spanX,
            spanY = spanY,
            gridColumns = cols,
            preferredCol = preferredCol,
            preferredRow = preferredRow,
            maxRows = rows,
        ) ?: return false
        items.add(
            LauncherHomeItem.ProgramWindow(
                windowId = windowId,
                packageName = packageName,
                col = area.first,
                row = area.second,
                spanX = spanX,
                spanY = spanY,
                slotIndex = area.second * cols + area.first,
            ),
        )
        saveItems(context, items, page = normalizedPage)
        return true
    }

    fun updateDestination(
        context: Context,
        slotIndex: Int,
        title: String,
        url: String,
        iconName: String,
        colorHue: Float?,
        openInProgramWindow: Boolean = false,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ) {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage).toMutableList()
        val index = items.indexOfFirst { it.slotIndex == slotIndex && it is LauncherHomeItem.Destination }
        if (index >= 0) {
            val current = items[index] as LauncherHomeItem.Destination
            items[index] = current.copy(
                title = title.trim(),
                url = url.trim(),
                iconName = iconName,
                colorHue = colorHue,
                openInProgramWindow = openInProgramWindow,
            )
            saveItems(context, items, page = normalizedPage)
        }
    }

    fun syncDestinationPresetSnapshots(context: Context, preset: LauncherDestinationPreset) {
        for (page in 0 until HOME_PAGE_COUNT) {
            val items = loadItems(context, page = page)
            var changed = false
            val updated = items.map { item ->
                if (item is LauncherHomeItem.Destination && item.presetId == preset.id) {
                    changed = true
                    item.copy(
                        title = preset.title,
                        url = preset.url,
                        iconName = preset.iconName,
                        colorHue = preset.colorHue,
                        openInProgramWindow = preset.openInProgramWindow,
                    )
                } else {
                    item
                }
            }
            if (changed) {
                saveItems(context, updated, page = page)
            }
        }
    }

    fun syncPhonePresetSnapshots(context: Context, preset: LauncherPhonePreset) {
        for (page in 0 until HOME_PAGE_COUNT) {
            val items = loadItems(context, page = page)
            var changed = false
            val updated = items.map { item ->
                if (item is LauncherHomeItem.PhoneContact && item.presetId == preset.id) {
                    changed = true
                    item.copy(
                        name = preset.name,
                        number = preset.number,
                        showNumber = preset.showNumber,
                        iconName = preset.iconName,
                        colorHue = preset.colorHue,
                    )
                } else {
                    item
                }
            }
            if (changed) {
                saveItems(context, updated, page = page)
            }
        }
    }

    fun updateTbmAutomation(
        context: Context,
        slotIndex: Int,
        newIconName: String,
        newAutomationName: String,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ) {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage).toMutableList()
        val idx = items.indexOfFirst { it.slotIndex == slotIndex }
        if (idx >= 0) {
            val current = items[idx]
            if (current is LauncherHomeItem.TbmAutomation) {
                items[idx] = current.copy(iconName = newIconName, automationName = newAutomationName)
                saveItems(context, items, page = normalizedPage)
            }
        }
    }

    fun updateTbmAutomationIcon(
        context: Context,
        slotIndex: Int,
        newIconName: String,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ) {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage).toMutableList()
        val idx = items.indexOfFirst { it.slotIndex == slotIndex }
        if (idx >= 0) {
            val current = items[idx]
            if (current is LauncherHomeItem.TbmAutomation) {
                items[idx] = current.copy(iconName = newIconName)
                saveItems(context, items, page = normalizedPage)
            }
        }
    }

    fun removeAtSlot(
        context: Context,
        slotIndex: Int,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ) {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage).toMutableList()
        val item = items.firstOrNull { slotIndex in homeItemOccupiedSlots(it) } ?: return
        items.remove(item)
        saveItems(context, items, page = normalizedPage)
        if (autostartKey(context) == item.key) setAutostartKey(context, null)
    }

    fun removeItem(
        context: Context,
        item: LauncherHomeItem,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ) {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage).toMutableList()
        if (!items.remove(item)) return
        saveItems(context, items, page = normalizedPage)
        if (autostartKey(context) == item.key) setAutostartKey(context, null)
    }

    fun removeProgramWindowsOutsideRows(
        context: Context,
        gridRows: Int,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ): List<LauncherHomeItem.ProgramWindow> {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage)
        val (kept, removed) = removeOutOfBoundsProgramWindows(items, gridRows)
        if (removed.isEmpty()) return emptyList()
        saveItems(context, kept, page = normalizedPage)
        val currentAutostart = autostartKey(context)
        if (currentAutostart != null && removed.any { it.key == currentAutostart }) {
            setAutostartKey(context, null)
        }
        return removed
    }

    fun removeWidgetReferences(context: Context, widgetId: String) {
        for (page in 0 until HOME_PAGE_COUNT) {
            val items = loadItems(context, page = page)
            val filtered = items.filterNot { it is LauncherHomeItem.CustomWidget && it.widgetId == widgetId }
            if (filtered.size != items.size) {
                saveItems(context, filtered, page = page)
            }
        }
    }

    fun removeSplitReferences(context: Context, presetId: String) {
        for (page in 0 until HOME_PAGE_COUNT) {
            val items = loadItems(context, page = page)
            val filtered = items.filterNot { it is LauncherHomeItem.Split && it.presetId == presetId }
            if (filtered.size != items.size) {
                saveItems(context, filtered, page = page)
            }
        }
        val currentAutostart = autostartKey(context)
        if (currentAutostart != null &&
            currentAutostart.startsWith("split:") &&
            currentAutostart.removePrefix("split:").substringBefore('@') == presetId
        ) {
            setAutostartKey(context, null)
        }
    }

    fun removeDestinationPresetReferences(context: Context, presetId: String) {
        for (page in 0 until HOME_PAGE_COUNT) {
            val items = loadItems(context, page = page)
            val filtered = items.filterNot { it is LauncherHomeItem.Destination && it.presetId == presetId }
            if (filtered.size != items.size) {
                saveItems(context, filtered, page = page)
            }
        }
        val currentAutostart = autostartKey(context)
        if (currentAutostart != null &&
            currentAutostart.startsWith(DESTINATION_PRESET_ACTION_PREFIX) &&
            currentAutostart.removePrefix(DESTINATION_PRESET_ACTION_PREFIX).substringBefore('@') == presetId
        ) {
            setAutostartKey(context, null)
        }
    }

    fun removePhonePresetReferences(context: Context, presetId: String) {
        for (page in 0 until HOME_PAGE_COUNT) {
            val items = loadItems(context, page = page)
            val filtered = items.filterNot { it is LauncherHomeItem.PhoneContact && it.presetId == presetId }
            if (filtered.size != items.size) {
                saveItems(context, filtered, page = page)
            }
        }
        val currentAutostart = autostartKey(context)
        if (currentAutostart != null &&
            currentAutostart.startsWith(PHONE_DIAL_ACTION_PREFIX) &&
            currentAutostart.removePrefix(PHONE_DIAL_ACTION_PREFIX).substringBefore('@') == presetId
        ) {
            setAutostartKey(context, null)
        }
    }

    fun removeOrphanSplitReferences(context: Context, validPresetIds: Set<String>) {
        for (page in 0 until HOME_PAGE_COUNT) {
            val items = loadItems(context, page = page)
            val filtered = items.filterNot { it is LauncherHomeItem.Split && it.presetId !in validPresetIds }
            if (filtered.size != items.size) {
                saveItems(context, filtered, page = page)
            }
        }
        val currentAutostart = autostartKey(context)
        if (currentAutostart != null && currentAutostart.startsWith("split:")) {
            val splitId = currentAutostart.removePrefix("split:").substringBefore('@')
            if (splitId !in validPresetIds) {
                setAutostartKey(context, null)
            }
        }
    }

    fun replaceAtSlot(
        context: Context,
        slotIndex: Int,
        newItem: LauncherHomeItem,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ) {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage).toMutableList()
        val item = items.firstOrNull { it.slotIndex == slotIndex }
        if (item != null) {
            val idx = items.indexOf(item)
            items[idx] = newItem.withSlot(slotIndex)
        } else {
            items.add(newItem.withSlot(slotIndex))
        }
        saveItems(context, items, page = normalizedPage)
    }

    fun moveItem(
        context: Context,
        fromSlot: Int,
        toSlot: Int,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ) {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage)
        val fromItem = items.firstOrNull { it.slotIndex == fromSlot } ?: return
        val cols = LauncherAppConfigStore.gridColumns(context, page = normalizedPage).coerceAtLeast(1)
        moveItem2D(context, fromItem, toSlot % cols, toSlot / cols, page = normalizedPage)
    }

    fun moveItem2D(
        context: Context,
        item: LauncherHomeItem,
        targetCol: Int,
        targetRow: Int,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
        maxRows: Int? = null,
    ) {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage)
        val cols = LauncherAppConfigStore.gridColumns(context, page = normalizedPage).coerceAtLeast(1)
        val effectiveMaxRows = (maxRows ?: LauncherAppConfigStore.gridRows(context, page = normalizedPage))
            .coerceAtLeast(1)
        val fromCol = homeItemCol(item, cols)
        val fromRow = homeItemRow(item, cols)
        val updated = moveHomeItem2D(
            items = items,
            item = item,
            targetCol = targetCol,
            targetRow = targetRow,
            gridColumns = cols,
            maxRows = effectiveMaxRows,
        )
        if (updated == items) return
        val currentAutostart = autostartKey(context)
        if (currentAutostart != null) {
            if (currentAutostart == item.key) {
                setAutostartKey(context, item.withColRow(targetCol, targetRow, cols).key)
            } else {
                val movedTarget = items.firstOrNull { it != item && currentAutostart == it.key }
                if (movedTarget != null && updated.none { it == movedTarget }) {
                    setAutostartKey(context, movedTarget.withColRow(fromCol, fromRow, cols).key)
                }
            }
        }
        saveItems(context, updated, page = normalizedPage)
    }

    fun resizeItem2D(
        context: Context,
        item: LauncherHomeItem,
        newSpanX: Int,
        newSpanY: Int,
        maxRows: Int? = null,
        page: Int = LauncherAppConfigStore.homeCurrentPage(context),
    ) {
        val normalizedPage = LauncherAppConfigStore.normalizeHomePage(page)
        val items = loadItems(context, page = normalizedPage)
        val cols = LauncherAppConfigStore.gridColumns(context, page = normalizedPage).coerceAtLeast(1)
        val effectiveMaxRows = (maxRows ?: LauncherAppConfigStore.gridRows(context, page = normalizedPage))
            .coerceAtLeast(1)
        val spec = (item as? LauncherHomeItem.CustomWidget)?.let {
            LauncherCustomWidgetStore.getWidget(context, it.widgetId)
        }
        val updated = resizeHomeItem2D(
            items = items,
            item = item,
            newSpanX = newSpanX,
            newSpanY = newSpanY,
            gridColumns = cols,
            maxRows = effectiveMaxRows,
            spec = spec,
        )
        if (updated == items) return
        saveItems(context, updated, page = normalizedPage)
    }

    internal fun parseItems(raw: String): List<LauncherHomeItem> =
        runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val slot = if (obj.has("slot")) obj.optInt("slot", i) else i
                    when (obj.optString("type")) {
                        "app" -> obj.optString("package").takeIf { it.isNotBlank() }?.let { add(LauncherHomeItem.App(it, slot)) }
                        "split" -> obj.optString("id").takeIf { it.isNotBlank() }?.let { add(LauncherHomeItem.Split(it, slot)) }
                        "tbm_automation" -> {
                            val autoId = obj.optString("id")
                            val autoName = obj.optString("name")
                            val autoIcon = obj.optString("icon", "bolt")
                            if (autoId.isNotBlank()) {
                                add(LauncherHomeItem.TbmAutomation(autoId, autoName, autoIcon, slot))
                            }
                        }
                        "destination" -> {
                            val title = obj.optString("title").trim()
                            val url = obj.optString("url").trim()
                            if (title.isNotBlank() && url.isNotBlank()) {
                                val presetId = if (obj.has("presetId") && !obj.isNull("presetId")) {
                                    obj.optString("presetId").trim().takeIf { it.isNotBlank() }
                                } else {
                                    null
                                }
                                add(
                                    LauncherHomeItem.Destination(
                                        title = title,
                                        url = url,
                                        iconName = obj.optString("icon", "house"),
                                        slotIndex = slot,
                                        colorHue = if (
                                            obj.has("color_hue") && !obj.isNull("color_hue")
                                        ) {
                                            normalizeDestinationColorValue(obj.optDouble("color_hue").toFloat())
                                        } else {
                                            null
                                        },
                                        presetId = presetId,
                                        openInProgramWindow = obj.optBoolean("open_in_program_window", false),
                                    ),
                                )
                            }
                        }
                        "phone_contact" -> {
                            val presetId = obj.optString("presetId").trim()
                            val name = obj.optString("name").trim()
                            val number = obj.optString("number").trim()
                            if (presetId.isNotBlank() && name.isNotBlank() && number.isNotBlank()) {
                                add(
                                    LauncherHomeItem.PhoneContact(
                                        presetId = presetId,
                                        name = name,
                                        number = number,
                                        showNumber = obj.optBoolean("show_number", true),
                                        iconName = obj.optString("icon", "phone").ifBlank { "phone" },
                                        slotIndex = slot,
                                        colorHue = if (
                                            obj.has("color_hue") && !obj.isNull("color_hue")
                                        ) {
                                            normalizeDestinationColorValue(obj.optDouble("color_hue").toFloat())
                                        } else {
                                            null
                                        },
                                    ),
                                )
                            }
                        }
                        "dcl_dialer" -> {
                            add(LauncherHomeItem.Dialer(slotIndex = slot))
                        }
                        "custom_widget" -> {
                            val widgetId = obj.optString("widgetId").trim()
                            if (widgetId.isNotBlank()) {
                                val col = obj.optInt("col", 0).coerceAtLeast(0)
                                val row = obj.optInt("row", 0).coerceAtLeast(0)
                                val spanX = obj.optInt("spanX", 2).coerceIn(1, GRID_COLUMNS_MAX)
                                val spanY = obj.optInt("spanY", 2).coerceIn(1, GRID_ROWS_MAX)
                                add(
                                    LauncherHomeItem.CustomWidget(
                                        widgetId = widgetId,
                                        col = col,
                                        row = row,
                                        spanX = spanX,
                                        spanY = spanY,
                                        slotIndex = slot,
                                    ),
                                )
                            }
                        }
                        "program_window" -> {
                            val windowId = obj.optString("windowId").trim()
                            val packageName = obj.optString("package").trim()
                            if (windowId.isNotBlank() && packageName.isNotBlank()) {
                                val col = obj.optInt("col", 0).coerceAtLeast(0)
                                val row = obj.optInt("row", 0).coerceAtLeast(0)
                                val spanX = obj.optInt("spanX", 2).coerceIn(1, GRID_COLUMNS_MAX)
                                val spanY = obj.optInt("spanY", 3).coerceIn(1, GRID_ROWS_MAX)
                                add(
                                    LauncherHomeItem.ProgramWindow(
                                        windowId = windowId,
                                        packageName = packageName,
                                        col = col,
                                        row = row,
                                        spanX = spanX,
                                        spanY = spanY,
                                        slotIndex = slot,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
        }.getOrDefault(emptyList())

    private fun migrateFromGrid(context: Context): List<LauncherHomeItem> =
        LauncherAppConfigStore.gridPackages(context)
            .filter { it.isNotBlank() }
            .mapIndexed { idx, pkg -> LauncherHomeItem.App(pkg, idx) }
            .also { if (it.isNotEmpty()) saveItems(context, it) }
}
