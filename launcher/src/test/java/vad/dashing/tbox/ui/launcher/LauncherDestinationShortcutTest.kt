package vad.dashing.tbox.ui.launcher

import android.content.Intent
import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import vad.dashing.tbox.R

class LauncherDestinationShortcutTest {

    @Test
    fun destinationLink_normalizesSupportedSchemes() {
        assertEquals(
            "https://maps.yandex.ru/?ll=37.61,55.75",
            normalizeDestinationLink("maps.yandex.ru/?ll=37.61,55.75"),
        )
        assertEquals(
            "https://yandex.ru/maps/org/1",
            normalizeDestinationLink("https://yandex.ru/maps/org/1"),
        )
        assertEquals(
            "geo:55.751244,37.618423",
            normalizeDestinationLink("geo:55.751244,37.618423"),
        )
        assertEquals(
            "yandexnavi://show_point_on_map?lat=55.75&lon=37.61",
            normalizeDestinationLink("yandexnavi://show_point_on_map?lat=55.75&lon=37.61"),
        )
        assertEquals(
            "yandexmaps://maps.yandex.ru/?ll=37.61,55.75",
            normalizeDestinationLink("yandexmaps://maps.yandex.ru/?ll=37.61,55.75"),
        )
    }

    @Test
    fun destinationLink_normalizesAndValidatesCoordinatePairs() {
        val normalized = normalizeDestinationLink("55.806361, 37.584887")
        assertEquals(
            "yandexnavi://build_route_on_map?lat_to=55.806361&lon_to=37.584887",
            normalized,
        )
        assertEquals(normalized, normalizeDestinationLink(normalized!!))
        assertEquals(
            "yandexnavi://build_route_on_map?lat_to=0&lon_to=0",
            normalizeDestinationLink("0, 0"),
        )
        assertEquals(
            "yandexnavi://build_route_on_map?lat_to=-55.806361&lon_to=-37.584887",
            normalizeDestinationLink("-55.806361,-37.584887"),
        )
        assertEquals(
            "yandexmaps://build_route_on_map?lat_to=55.806361&lon_to=37.584887",
            fallbackYandexMapsUrl(normalized),
        )
        assertNull(fallbackYandexMapsUrl("https://yandex.ru/maps/org/1"))
        assertNull(normalizeDestinationLink("90.1, 37.584887"))
        assertNull(normalizeDestinationLink("55.806361, 180.1"))
    }

    @Test
    fun destinationViewIntentFlags_deliverDeepLinkToAlreadyRunningTask() {
        assertEquals(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP,
            DESTINATION_VIEW_INTENT_FLAGS,
        )
    }

    @Test
    fun destinationLink_rejectsInvalidOrUnsupportedValues() {
        assertNull(normalizeDestinationLink(""))
        assertNull(normalizeDestinationLink("https://"))
        assertNull(normalizeDestinationLink("ftp://example.com/address"))
        assertNull(normalizeDestinationLink("https://yandex.ru/maps/address with spaces"))
    }

    @Test
    fun destinationIconSet_containsAllUniqueChoices() {
        assertEquals(19, LAUNCHER_DESTINATION_ICONS.size)
        assertEquals(19, LAUNCHER_DESTINATION_ICONS.map { it.key }.toSet().size)
        assertEquals(R.drawable.ic_destination_location, destinationIconRes("unknown"))
        assertNull(destination().colorHue)
    }

    @Test
    fun destinationColor_defaultsByThemeAndCustomValueOverridesBothThemes() {
        assertEquals(Color(0xFF374151), destinationContentColor(null, darkTheme = false))
        assertEquals(Color(0xFFD1D5DB), destinationContentColor(null, darkTheme = true))
        assertEquals(Color(0xFF374151), destinationContentColor(LAUNCHER_DESTINATION_GRAPHITE, true))
        assertEquals(Color(0xFFD1D5DB), destinationContentColor(LAUNCHER_DESTINATION_LIGHT_GRAY, false))

        val customColor = destinationHueColor(25f)
        assertEquals(customColor, destinationContentColor(25f, darkTheme = false))
        assertEquals(customColor, destinationContentColor(25f, darkTheme = true))
    }

    @Test
    fun destinationPlacement_reservesTwoSlotsAndDoesNotWrapRows() {
        val destination = destination(0)
        assertEquals(listOf(0, 1), homeItemOccupiedSlots(destination))
        assertEquals(2, homeItemSpan(destination))

        val items = listOf(destination, LauncherHomeItem.App("app", 2))
        assertEquals(3, findDestinationHomeSlot(items, targetSlot = 2, gridColumns = 6))
        val occupiedRow = (0 until 5).map { LauncherHomeItem.App("app$it", it) }
        assertEquals(6, findDestinationHomeSlot(occupiedRow, targetSlot = 5, gridColumns = 6))
    }

    @Test
    fun destinationMove_swapsWithSingleItemWhenBothFit() {
        val destination = destination(0)
        val app = LauncherHomeItem.App("app", 2)
        val moved = moveHomeItems(listOf(destination, app), fromSlot = 0, toSlot = 2, gridColumns = 6)

        assertEquals(0, moved.filterIsInstance<LauncherHomeItem.App>().single().slotIndex)
        assertEquals(2, moved.filterIsInstance<LauncherHomeItem.Destination>().single().slotIndex)
    }

    @Test
    fun destinationMove_rejectsOverlapAndAllowsMovingSingleOutOfItsWay() {
        val destination = destination(0)
        val blocked = listOf(
            destination,
            LauncherHomeItem.App("first", 2),
            LauncherHomeItem.App("second", 3),
        )
        assertEquals(blocked, moveHomeItems(blocked, fromSlot = 0, toSlot = 2, gridColumns = 6))

        val app = LauncherHomeItem.App("app", 4)
        val moved = moveHomeItems(listOf(destination, app), fromSlot = 4, toSlot = 1, gridColumns = 6)
        assertEquals(1, moved.filterIsInstance<LauncherHomeItem.App>().single().slotIndex)
        assertEquals(4, moved.filterIsInstance<LauncherHomeItem.Destination>().single().slotIndex)

        val relocated = moveHomeItems(listOf(destination(4)), fromSlot = 4, toSlot = 6, gridColumns = 6)
        assertEquals(6, relocated.filterIsInstance<LauncherHomeItem.Destination>().single().slotIndex)
    }

    @Test
    fun destinationOpenInProgramWindow_defaultsToFalseAndTargetsCurrentPageOnly() {
        assertFalse(destination().openInProgramWindow)
        assertFalse(
            LauncherDestinationPreset(
                id = "dst_1",
                title = "Дом",
                url = "https://maps.yandex.ru/",
            ).openInProgramWindow,
        )

        val packages = listOf("ru.yandex.yandexnavi", "ru.yandex.yandexmaps")
        val naviWidget = LauncherHomeItem.ProgramWindow(
            windowId = "win_navi",
            packageName = "ru.yandex.yandexnavi",
            col = 0,
            row = 0,
            slotIndex = 0,
        )
        val mapsSession = VirtualDisplayProgramWindowSession(
            windowId = "win_maps",
            packageName = "ru.yandex.yandexmaps",
            slot = VirtualDisplaySlot.SECONDARY,
            pageIndex = 1,
        )

        // Active session on current page wins over cold widget of higher-priority package.
        assertEquals(
            DestinationProgramWindowTarget.ActiveSession("win_maps", "ru.yandex.yandexmaps"),
            resolveDestinationProgramWindowTarget(
                packages = packages,
                currentPage = 1,
                mainCoversDesktop = false,
                sessionsOnCurrentPage = listOf(mapsSession),
                widgetsOnCurrentPage = listOf(naviWidget),
            ),
        )

        // Cold widget on current page is selected when no active session exists.
        assertEquals(
            DestinationProgramWindowTarget.ColdWidget("win_navi", "ru.yandex.yandexnavi"),
            resolveDestinationProgramWindowTarget(
                packages = packages,
                currentPage = 1,
                mainCoversDesktop = false,
                sessionsOnCurrentPage = emptyList(),
                widgetsOnCurrentPage = listOf(naviWidget),
            ),
        )

        // Covered desktop falls back to EMBEDDED (returns null).
        assertNull(
            resolveDestinationProgramWindowTarget(
                packages = packages,
                currentPage = 1,
                mainCoversDesktop = true,
                sessionsOnCurrentPage = listOf(mapsSession),
                widgetsOnCurrentPage = listOf(naviWidget),
            ),
        )

        // Session on another page or suspended session falls back (returns null).
        assertNull(
            resolveDestinationProgramWindowTarget(
                packages = packages,
                currentPage = 0,
                mainCoversDesktop = false,
                sessionsOnCurrentPage = listOf(mapsSession),
                widgetsOnCurrentPage = emptyList(),
            ),
        )
        assertNull(
            resolveDestinationProgramWindowTarget(
                packages = packages,
                currentPage = 1,
                mainCoversDesktop = false,
                sessionsOnCurrentPage = listOf(mapsSession.copy(pageSuspended = true)),
                widgetsOnCurrentPage = emptyList(),
            ),
        )
    }

    private fun destination(slot: Int = 0) = LauncherHomeItem.Destination(
        title = "Дом",
        url = "https://maps.yandex.ru/",
        iconName = "house",
        slotIndex = slot,
    )
}
