package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vad.dashing.tbox.R

class LauncherContactPresetsTest {

    @Test
    fun actionKeyHelpersEncodeAndDecodePresetIds() {
        assertEquals("dest_preset:dst_123", destinationPresetActionKey("dst_123"))
        assertEquals("dst_123", destinationPresetIdFromActionKey("dest_preset:dst_123"))
        assertNull(destinationPresetIdFromActionKey("dest_preset:"))
        assertNull(destinationPresetIdFromActionKey("phone_dial:ph_1"))

        assertEquals("phone_dial:ph_abc", phonePresetActionKey("ph_abc"))
        assertEquals("ph_abc", phonePresetIdFromActionKey("phone_dial:ph_abc"))
        assertNull(phonePresetIdFromActionKey("phone_dial:"))
        assertNull(phonePresetIdFromActionKey("dest_preset:dst_123"))
    }

    @Test
    fun phoneIconResResolvesKnownIconsAndFallsBackToPhoneIcon() {
        assertEquals(R.drawable.ic_widget_phone, phoneIconRes("phone"))
        assertEquals(R.drawable.ic_destination_heart, phoneIconRes("heart"))
        assertEquals(R.drawable.ic_widget_phone, phoneIconRes("unknown_icon"))
    }

    @Test
    fun phoneIconsIncludeAllProfileIconsWithUniqueKeys() {
        val keys = LAUNCHER_PHONE_ICONS.map { it.key }
        assertEquals(keys.size, keys.distinct().size)

        val profileCount = LauncherProfilesStore.profileIconResIds.size
        assertEquals(20 + profileCount, LAUNCHER_PHONE_ICONS.size)

        for (index in 0 until profileCount) {
            val key = phoneProfileIconKey(index)
            assertEquals(LauncherProfilesStore.iconResFor(index), phoneIconRes(key))
        }
    }

    @Test
    fun homeItemModelsPreserveContactPresetKeysSpansAndSlotMoves() {
        val presetDest = LauncherHomeItem.Destination(
            title = "Дом",
            url = "https://yandex.ru/maps/?ll=37.6,55.7",
            iconName = "home",
            slotIndex = 0,
            colorHue = 120f,
            presetId = "dst_home",
        )
        assertEquals("dest_preset:dst_home@0", presetDest.key)
        assertEquals(2, homeItemSpan(presetDest))
        assertEquals(2, homeItemSpanX(presetDest, 5))
        assertEquals("dest_preset:dst_home@3", presetDest.withSlot(3).key)

        val legacyDest = LauncherHomeItem.Destination(
            title = "Старый адрес",
            url = "https://yandex.ru/maps/?ll=37.6,55.7",
            iconName = "house",
            slotIndex = 1,
            colorHue = null,
            presetId = null,
        )
        assertEquals("destination@1", legacyDest.key)

        val phone = LauncherHomeItem.PhoneContact(
            presetId = "ph_1",
            name = "Мама",
            number = "+79990001122",
            showNumber = false,
            iconName = "heart",
            slotIndex = 2,
            colorHue = 330f,
        )
        assertEquals("phone_dial:ph_1@2", phone.key)
        assertFalse(phone.showNumber)
        assertEquals(2, homeItemSpan(phone))
        assertEquals(2, homeItemSpanX(phone, 5))
        assertEquals("phone_dial:ph_1@6", phone.withSlot(6).key)

        val occupied = listOf(presetDest)
        val availableSlot = findDestinationHomeSlot(occupied, targetSlot = -1, gridColumns = 5)
        assertTrue(availableSlot != null && availableSlot >= 2)
    }

    @Test
    fun contactsSettingsSubcategoryIdsAreDistinctAndStable() {
        assertEquals("contacts", NEW_SETTINGS_CATEGORY_CONTACTS_ID)
        assertEquals("destinations", NEW_SETTINGS_SUBCATEGORY_CONTACTS_DESTINATIONS_ID)
        assertEquals("phones", NEW_SETTINGS_SUBCATEGORY_CONTACTS_PHONES_ID)
        assertEquals("phone_book", NEW_SETTINGS_SUBCATEGORY_CONTACTS_PHONE_BOOK_ID)
    }
}
