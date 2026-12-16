package vad.dashing.tbox.ui.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class LauncherTopShadeLocalizationTest {

    @Test
    fun defaultAndLegacyTileTitlesHaveResources() {
        LauncherTopShadeConfigStore.DEFAULT_TILES.forEach { tile ->
            assertNotNull(
                "Missing title resource for ${tile.actionKey}",
                topShadeTileTitleResource(tile.actionKey),
            )
        }
        assertNotNull(topShadeTileTitleResource("recirc"))
        assertNotNull(topShadeTileTitleResource("seat_mirror_settings"))
        assertNotNull(quickControlTitleRes("seat_mirror_settings"))
        assertTrue(QUICK_CONTROL_CATALOG.any { it.actionKey == "seat_mirror_settings" })
        assertNull(topShadeTileTitleResource("com.example.app"))
    }

    @Test
    fun shadeResourcesHaveMatchingEnglishTranslations() {
        val defaultStrings = readTopShadeStrings("src/main/res/values/top_shade_strings.xml")
        val englishStrings = readTopShadeStrings("src/en/res/values/top_shade_strings.xml")

        assertTrue(defaultStrings.isNotEmpty())
        assertEquals(defaultStrings.keys, englishStrings.keys)
        englishStrings.forEach { (name, value) ->
            assertTrue("Empty English string: $name", value.isNotBlank())
            assertFalse("Cyrillic text in English string: $name", value.contains(CYRILLIC_TEXT))
            assertEquals(
                "Format arguments differ for $name",
                FORMAT_ARGUMENT.findAll(defaultStrings.getValue(name)).map { it.value }.toList(),
                FORMAT_ARGUMENT.findAll(value).map { it.value }.toList(),
            )
        }
    }

    private fun readTopShadeStrings(relativePath: String): Map<String, String> {
        val file = File(relativePath).let {
            if (it.isFile) it else File("launcher", relativePath)
        }
        check(file.isFile) { "Missing resource file: ${file.absolutePath}" }
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
        val strings = document.getElementsByTagName("string")
        return (0 until strings.length).associate { index ->
            val node = strings.item(index)
            node.attributes.getNamedItem("name").nodeValue to node.textContent
        }
    }

    private companion object {
        val CYRILLIC_TEXT = Regex("[А-Яа-яЁё]")
        val FORMAT_ARGUMENT = Regex("%(?:\\d+\\$)?[a-zA-Z%]")
    }
}
