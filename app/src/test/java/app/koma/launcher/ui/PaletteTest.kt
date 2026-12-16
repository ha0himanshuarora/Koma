package app.koma.launcher.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaletteTest {
    /** WCAG contrast ratio between two opaque colours, 1 to 21. */
    private fun contrast(a: Color, b: Color): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    private val all = Palettes.presets.flatMap { listOf(it.dark, it.light) }

    @Test fun thereAreTenPresetsWithUniqueIds() {
        assertEquals(10, Palettes.presets.size)
        assertEquals(10, Palettes.presets.map { it.id }.toSet().size)
    }

    @Test fun everyPaletteHasFiveTileColours() {
        assertTrue(all.all { it.tiles.size == 5 })
    }

    @Test fun darkVersionsAreDarkAndLightVersionsAreLight() {
        Palettes.presets.forEach {
            assertTrue("${it.id} dark", it.dark.isDark)
            assertFalse("${it.id} light", it.light.isDark)
        }
    }

    @Test fun textOnTheGroundIsEasyToRead() {
        all.forEach { assertTrue("${it.id} ground ${contrast(it.onGround, it.ground)}", contrast(it.onGround, it.ground) >= 7f) }
    }

    @Test fun inkIsReadableOnEveryTileColour() {
        // Large tile labels and icons need 3:1.
        all.forEach { p ->
            p.tiles.forEachIndexed { i, tile ->
                val c = contrast(p.ink, tile)
                assertTrue("${p.id} tile $i contrast $c", c >= 3f)
            }
        }
    }

    @Test fun anUnknownPaletteFallsBackToAmber() {
        assertEquals("amber", Palettes.byId("nope", dark = true).id)
        assertTrue(Palettes.byId("nope", dark = true).isDark)
    }

    @Test fun byIdPicksTheRequestedMode() {
        assertTrue(Palettes.byId("mint", dark = true).isDark)
        assertFalse(Palettes.byId("mint", dark = false).isDark)
    }

    @Test fun withExtraKeepsTheRestAndAddsColours() {
        val p = Palettes.amber.dark.withExtra(listOf(Color.Red, Color.Blue))
        assertEquals(7, p.all.size)
        assertEquals(Palettes.amber.dark.ground, p.ground)
        assertEquals(Palettes.amber.dark.ink, p.ink)
    }
}
