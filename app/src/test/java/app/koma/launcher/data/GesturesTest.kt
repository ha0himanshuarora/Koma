package app.koma.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GesturesTest {
    @Test fun blankAndBrokenInputGiveNoGestures() {
        assertTrue(Gestures.parse("").isEmpty())
        assertTrue(Gestures.parse("   ").isEmpty())
        assertTrue(Gestures.parse("{not json").isEmpty())
    }

    @Test fun parseReadsNameToAction() {
        assertEquals(mapOf("up" to "search", "double" to "lock"), Gestures.parse("""{"up":"search","double":"lock"}"""))
    }

    @Test fun parseDropsEmptyActions() {
        assertEquals(mapOf("up" to "search"), Gestures.parse("""{"up":"search","down":""}"""))
    }

    @Test fun setAddsAndReplaces() {
        val one = Gestures.set("", "up", "search")
        assertEquals(mapOf("up" to "search"), Gestures.parse(one))
        val two = Gestures.set(one, "up", "notes")
        assertEquals(mapOf("up" to "notes"), Gestures.parse(two))
        val three = Gestures.set(two, "long", "edit")
        assertEquals(mapOf("up" to "notes", "long" to "edit"), Gestures.parse(three))
    }

    @Test fun settingNothingRemovesTheGesture() {
        val raw = Gestures.set(Gestures.set("", "up", "search"), "down", "shade")
        assertEquals(mapOf("down" to "shade"), Gestures.parse(Gestures.set(raw, "up", "")))
    }

    @Test fun removingTheLastGestureGivesAnEmptyString() {
        assertEquals("", Gestures.set(Gestures.set("", "up", "search"), "up", ""))
    }

    @Test fun appGesturesKeepTheirKey() {
        val raw = Gestures.set("", "up", "app:com.example/Main")
        assertEquals("app:com.example/Main", Gestures.parse(raw)["up"])
    }

    @Test fun everyHomeGestureNameHasALabel() {
        assertEquals(listOf("double", "long", "up", "down"), Gestures.homeNames.map { it.first })
        assertTrue(Gestures.homeNames.all { it.second.isNotBlank() })
    }

    @Test fun searchIsAnAvailableAction() {
        assertTrue(Gestures.actions.any { it.first == "search" })
        assertEquals("" to "NOTHING", Gestures.actions.first())
    }

    @Test fun anActionAnotherGestureUsesIsNotOffered() {
        val all = mapOf("up" to "search", "down" to "notes")
        val forDouble = Gestures.available(all, "double").map { it.first }
        assertTrue("" in forDouble)
        assertTrue("search" !in forDouble)
        assertTrue("notes" !in forDouble)
        assertTrue("focus" in forDouble)
    }

    @Test fun aGestureStillSeesItsOwnAction() {
        val all = mapOf("up" to "search", "down" to "notes")
        assertTrue("search" in Gestures.available(all, "up").map { it.first })
    }

    @Test fun assigningAnActionTakesItFromTheGestureThatHadIt() {
        val raw = Gestures.set(Gestures.set("", "up", "search"), "long", "edit")
        val after = Gestures.parse(Gestures.assign(raw, "down", "search"))
        assertEquals(mapOf("down" to "search", "long" to "edit"), after)
    }

    @Test fun assigningAnAppTakesItFromTheOtherGesture() {
        val raw = Gestures.set("", "up", "app:com.example/Main")
        val after = Gestures.parse(Gestures.assign(raw, "double", "app:com.example/Main"))
        assertEquals(mapOf("double" to "app:com.example/Main"), after)
    }

    @Test fun assigningNothingJustClearsTheGesture() {
        val raw = Gestures.set(Gestures.set("", "up", "search"), "down", "notes")
        assertEquals(mapOf("down" to "notes"), Gestures.parse(Gestures.assign(raw, "up", "")))
    }
}
