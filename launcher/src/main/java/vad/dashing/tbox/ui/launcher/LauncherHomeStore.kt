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
    ) : LauncherHomeItem() {
        override val key: String = "destination@$slotIndex"
    }

    fun withSlot(newSlot: Int): LauncherHomeItem = when (this) {
        is App -> copy(slotIndex = newSlot)
        is Split -> copy(presetId = presetId, slotIndex = newSlot)
        is TbmAutomation -> copy(slotIndex = newSlot)
        is Destination -> copy(slotIndex = newSlot)
    }
}

internal fun homeItemSpan(item: LauncherHomeItem): Int =
    if (item is LauncherHomeItem.Destination) 2 else 1

internal fun homeItemOccupiedSlots(item: LauncherHomeItem): List<Int> =
    item.slotIndex.let { start -> List(homeItemSpan(item)) { offset -> start + offset } }

internal fun findDestinationHomeSlot(
    items: List<LauncherHomeItem>,
    targetSlot: Int,
    gridColumns: Int,
    maxSlot: Int = 1000,
): Int? {
    val columns = gridColumns.coerceAtLeast(2)
    val occupied = items.flatMap(::homeItemOccupiedSlots).toSet()
    val candidates = buildList {
        if (targetSlot >= 0) add(targetSlot)
        addAll(0..maxSlot)
    }
    return candidates.firstOrNull { slot ->
        slot / columns == (slot + 1) / columns && slot !in occupied && slot + 1 !in occupied
    }
}

private fun canPlaceHomeItem(
    item: LauncherHomeItem,
    slot: Int,
    gridColumns: Int,
    items: List<LauncherHomeItem>,
    excluded: Set<LauncherHomeItem>,
): Boolean {
    if (slot < 0 || gridColumns <= 0) return false
    val span = homeItemSpan(item)
    if (slot / gridColumns != (slot + span - 1) / gridColumns) return false
    val targetSlots = List(span) { offset -> slot + offset }
    return items.asSequence()
        .filter { it !in excluded }
        .flatMap { homeItemOccupiedSlots(it).asSequence() }
        .none { it in targetSlots }
}

internal fun moveHomeItems(
    items: List<LauncherHomeItem>,
    fromSlot: Int,
    toSlot: Int,
    gridColumns: Int,
): List<LauncherHomeItem> {
    if (fromSlot == toSlot) return items
    val fromItem = items.firstOrNull { it.slotIndex == fromSlot } ?: return items
    val targetItem = items.firstOrNull { it != fromItem && toSlot in homeItemOccupiedSlots(it) }
    val excluded = setOfNotNull(fromItem, targetItem)
    if (!canPlaceHomeItem(fromItem, toSlot, gridColumns, items, excluded)) return items
    if (targetItem != null &&
        !canPlaceHomeItem(targetItem, fromSlot, gridColumns, items, excluded)
    ) {
        return items
    }
    return items.map { item ->
        when (item) {
            fromItem -> item.withSlot(toSlot)
            targetItem -> item.withSlot(fromSlot)
            else -> item
        }
    }
}

internal object LauncherHomeStore {
    private const val PREFS = "tbox_launcher_app_config"
    private const val KEY_HOME = "home_items_json"
    private const val KEY_AUTOSTART = "autostart_item_key"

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

    const val DEFAULT_HOME_ITEMS_RAW = "[{\"type\":\"app\",\"package\":\"ru.yandex.yandexnavi\",\"slot\":0}]"

    fun loadItems(context: Context): List<LauncherHomeItem> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_HOME, null)
        if (!raw.isNullOrBlank()) {
            return parseItems(raw)
        }
        val fromGrid = migrateFromGrid(context)
        if (fromGrid.isNotEmpty()) {
            return fromGrid
        }
        return parseItems(DEFAULT_HOME_ITEMS_RAW).also { saveItems(context, it) }
    }

    fun saveItems(context: Context, items: List<LauncherHomeItem>) {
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
                        .put("slot", item.slotIndex),
                )
            }
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HOME, array.toString())
            .apply()
        notifyChanged()
    }

    private fun occupiedSlots(items: List<LauncherHomeItem>): Set<Int> =
        items.flatMap(::homeItemOccupiedSlots).toSet()

    fun addApp(context: Context, packageName: String, targetSlot: Int = -1) {
        val items = loadItems(context).toMutableList()
        val occupiedSlots = occupiedSlots(items)
        val slot = if (targetSlot >= 0 && targetSlot !in occupiedSlots) {
            targetSlot
        } else {
            (0..1000).first { it !in occupiedSlots }
        }
        items.add(LauncherHomeItem.App(packageName, slot))
        saveItems(context, items)
    }

    fun addSplit(context: Context, presetId: String, targetSlot: Int = -1) {
        val items = loadItems(context).toMutableList()
        val occupiedSlots = occupiedSlots(items)
        val slot = if (targetSlot >= 0 && targetSlot !in occupiedSlots) {
            targetSlot
        } else {
            (0..1000).first { it !in occupiedSlots }
        }
        items.add(LauncherHomeItem.Split(presetId, slot))
        saveItems(context, items)
    }

    fun addTbmAutomation(
        context: Context,
        automationId: String,
        automationName: String,
        iconName: String,
        targetSlot: Int = -1,
    ) {
        val items = loadItems(context).toMutableList()
        val occupiedSlots = occupiedSlots(items)
        val slot = if (targetSlot >= 0 && targetSlot !in occupiedSlots) {
            targetSlot
        } else {
            (0..1000).first { it !in occupiedSlots }
        }
        items.add(LauncherHomeItem.TbmAutomation(automationId, automationName, iconName, slot))
        saveItems(context, items)
    }

    fun addDestination(
        context: Context,
        title: String,
        url: String,
        iconName: String,
        colorHue: Float? = null,
        targetSlot: Int = -1,
    ) {
        val items = loadItems(context).toMutableList()
        val slot = findDestinationHomeSlot(
            items = items,
            targetSlot = targetSlot,
            gridColumns = LauncherAppConfigStore.gridColumns(context),
        ) ?: return
        items.add(LauncherHomeItem.Destination(title.trim(), url.trim(), iconName, slot, colorHue))
        saveItems(context, items)
    }

    fun updateDestination(
        context: Context,
        slotIndex: Int,
        title: String,
        url: String,
        iconName: String,
        colorHue: Float?,
    ) {
        val items = loadItems(context).toMutableList()
        val index = items.indexOfFirst { it.slotIndex == slotIndex && it is LauncherHomeItem.Destination }
        if (index >= 0) {
            val current = items[index] as LauncherHomeItem.Destination
            items[index] = current.copy(
                title = title.trim(),
                url = url.trim(),
                iconName = iconName,
                colorHue = colorHue,
            )
            saveItems(context, items)
        }
    }

    fun updateTbmAutomation(
        context: Context,
        slotIndex: Int,
        newIconName: String,
        newAutomationName: String,
    ) {
        val items = loadItems(context).toMutableList()
        val idx = items.indexOfFirst { it.slotIndex == slotIndex }
        if (idx >= 0) {
            val current = items[idx]
            if (current is LauncherHomeItem.TbmAutomation) {
                items[idx] = current.copy(iconName = newIconName, automationName = newAutomationName)
                saveItems(context, items)
            }
        }
    }

    fun updateTbmAutomationIcon(
        context: Context,
        slotIndex: Int,
        newIconName: String,
    ) {
        val items = loadItems(context).toMutableList()
        val idx = items.indexOfFirst { it.slotIndex == slotIndex }
        if (idx >= 0) {
            val current = items[idx]
            if (current is LauncherHomeItem.TbmAutomation) {
                items[idx] = current.copy(iconName = newIconName)
                saveItems(context, items)
            }
        }
    }

    fun removeAtSlot(context: Context, slotIndex: Int) {
        val items = loadItems(context).toMutableList()
        val item = items.firstOrNull { slotIndex in homeItemOccupiedSlots(it) } ?: return
        items.remove(item)
        saveItems(context, items)
        if (autostartKey(context) == item.key) setAutostartKey(context, null)
    }

    fun replaceAtSlot(context: Context, slotIndex: Int, newItem: LauncherHomeItem) {
        val items = loadItems(context).toMutableList()
        val item = items.firstOrNull { it.slotIndex == slotIndex }
        if (item != null) {
            val idx = items.indexOf(item)
            items[idx] = newItem.withSlot(slotIndex)
        } else {
            items.add(newItem.withSlot(slotIndex))
        }
        saveItems(context, items)
    }

    fun moveItem(context: Context, fromSlot: Int, toSlot: Int) {
        val items = loadItems(context)
        val fromItem = items.firstOrNull { it.slotIndex == fromSlot } ?: return
        val targetItem = items.firstOrNull { it != fromItem && toSlot in homeItemOccupiedSlots(it) }
        val updated = moveHomeItems(
            items = items,
            fromSlot = fromSlot,
            toSlot = toSlot,
            gridColumns = LauncherAppConfigStore.gridColumns(context),
        )
        if (updated == items) return
        val currentAutostart = autostartKey(context)
        if (currentAutostart == fromItem.key) {
            setAutostartKey(context, fromItem.withSlot(toSlot).key)
        } else if (targetItem != null && currentAutostart == targetItem.key) {
            setAutostartKey(context, targetItem.withSlot(fromSlot).key)
        }
        saveItems(context, updated)
    }

    private fun parseItems(raw: String): List<LauncherHomeItem> =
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
