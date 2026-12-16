package app.koma.launcher.data

import app.koma.launcher.FakePrefs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefsTest {
    // ---- the three old styles become the Default style ----

    @Test fun oldGlassBecomesDefaultWithItsSettings() {
        val p = Prefs(FakePrefs(mapOf("tile_style" to "glass")))
        assertEquals("default", p.tileStyle)
        assertEquals(42, p.styleAlpha)
        assertEquals(0, p.styleTint)
        assertEquals(50, p.styleBorder)
    }

    @Test fun oldTintedGlassBecomesDefaultWithItsSettings() {
        val p = Prefs(FakePrefs(mapOf("tile_style" to "tint")))
        assertEquals("default", p.tileStyle)
        assertEquals(32, p.styleAlpha)
        assertEquals(100, p.styleTint)
        assertEquals(90, p.styleBorder)
    }

    @Test fun oldSolidBecomesPlainDefault() {
        val p = Prefs(FakePrefs(mapOf("tile_style" to "solid")))
        assertEquals("default", p.tileStyle)
        assertTrue(p.plainStyle)
        assertFalse(p.seeThrough)
    }

    @Test fun aFreshInstallIsPlainDefault() {
        val p = Prefs(FakePrefs())
        assertEquals("default", p.tileStyle)
        assertTrue(p.plainStyle)
    }

    @Test fun materialStylesAreLeftAlone() {
        val p = Prefs(FakePrefs(mapOf("tile_style" to "metal")))
        assertEquals("metal", p.tileStyle)
        assertFalse(p.seeThrough)
    }

    @Test fun theStyleMigrationRunsOnlyOnce() {
        val fake = FakePrefs(mapOf("tile_style" to "glass"))
        Prefs(fake)
        fake.edit().putInt("style_alpha", 70).putString("tile_style", "default").apply()
        val p = Prefs(fake)
        assertEquals(70, p.styleAlpha)
        assertTrue(fake.getBoolean("style_v2", false))
    }

    @Test fun theOldDrawerPanelStyleIsForgotten() {
        val fake = FakePrefs(mapOf("tile_style" to "glass", "drawer_panel_style" to "tint"))
        Prefs(fake)
        assertFalse(fake.contains("drawer_panel_style"))
    }

    @Test fun seeThroughNeedsTransparencyAndTheDefaultStyle() {
        val p = Prefs(FakePrefs())
        p.styleAlpha = 10
        assertTrue(p.seeThrough)
        p.tileStyle = "wood"
        assertFalse(p.seeThrough)
    }

    // ---- swipe up and search ----

    @Test fun searchSwitchOnAndNoGestureBecomesSwipeUpSearch() {
        val fake = FakePrefs(mapOf("home_search" to true))
        val p = Prefs(fake)
        assertEquals("search", Gestures.parse(p.homeGestures)["up"])
        assertFalse(fake.contains("home_search"))
    }

    @Test fun searchSwitchDefaultsToOnForExistingInstalls() {
        val p = Prefs(FakePrefs())
        assertEquals("search", Gestures.parse(p.homeGestures)["up"])
    }

    @Test fun searchSwitchOffLeavesSwipeUpEmpty() {
        val p = Prefs(FakePrefs(mapOf("home_search" to false)))
        assertNull(Gestures.parse(p.homeGestures)["up"])
    }

    @Test fun anExistingSwipeUpGestureWinsOverTheOldSwitch() {
        val raw = Gestures.set("", "up", "app:com.example/Main")
        val p = Prefs(FakePrefs(mapOf("home_search" to true, "home_gestures" to raw)))
        assertEquals("app:com.example/Main", Gestures.parse(p.homeGestures)["up"])
    }

    @Test fun otherGesturesSurviveTheSwipeMigration() {
        val raw = Gestures.set("", "long", "edit")
        val p = Prefs(FakePrefs(mapOf("home_search" to true, "home_gestures" to raw)))
        val g = Gestures.parse(p.homeGestures)
        assertEquals("edit", g["long"])
        assertEquals("search", g["up"])
    }

    @Test fun theSwipeMigrationRunsOnlyOnce() {
        val fake = FakePrefs(mapOf("home_search" to true))
        val first = Prefs(fake)
        first.homeGestures = Gestures.set(first.homeGestures, "up", "")
        val second = Prefs(fake)
        assertNull(Gestures.parse(second.homeGestures)["up"])
    }

    // ---- saved looks ----

    @Test fun aLookKeepsTheDefaultStyleSettings() {
        val a = Prefs(FakePrefs())
        a.styleAlpha = 70
        a.styleTint = 20
        a.styleBorder = 40
        a.styleBlur = 60
        a.styleGrain = 30
        val snap = JSONObject(a.lookSnapshot().toString())
        val b = Prefs(FakePrefs())
        b.restoreLook(snap)
        assertEquals("default", b.tileStyle)
        assertEquals(70, b.styleAlpha)
        assertEquals(20, b.styleTint)
        assertEquals(40, b.styleBorder)
        assertEquals(60, b.styleBlur)
        assertEquals(30, b.styleGrain)
    }

    @Test fun oldLooksWithTheThreeOldStylesRestoreAsDefault() {
        for (old in listOf("solid", "glass", "tint")) {
            val b = Prefs(FakePrefs())
            b.restoreLook(JSONObject().put("tile_style", old))
            assertEquals(old, "default", b.tileStyle)
        }
    }

    @Test fun aLookWithoutTheNewSettingsLeavesThemAlone() {
        val b = Prefs(FakePrefs())
        b.styleBlur = 50
        b.restoreLook(JSONObject().put("tile_style", "default"))
        assertEquals(50, b.styleBlur)
    }
}
