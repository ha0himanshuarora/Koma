package app.koma.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StackTest {
    private fun stack(kids: List<Tile>) = Tile("stack", Kind.STACK, 2, 2, stackArg(kids))

    @Test fun aStackReadsBackItsComponentsInOrder() {
        val kids = listOf(Tile("a", Kind.CLOCK, 2, 2, "digital"), Tile("b", Kind.DATE, 2, 2), Tile("c", Kind.APP, 2, 2, "pkg/Main", "MAIL", "mail", 3))
        val back = stack(kids).children()
        assertEquals(listOf("a", "b", "c"), back.map { it.id })
        assertEquals(listOf(Kind.CLOCK, Kind.DATE, Kind.APP), back.map { it.kind })
        assertEquals("pkg/Main", back[2].arg)
        assertEquals("MAIL", back[2].label)
        assertEquals("mail", back[2].glyph)
        assertEquals(3, back[2].color)
    }

    @Test fun componentsTakeTheStacksSize() {
        val back = Tile("s", Kind.STACK, 4, 2, stackArg(listOf(Tile("a", Kind.DATE, 1, 1)))).children()
        assertEquals(4, back.single().w)
        assertEquals(2, back.single().h)
    }

    @Test fun duplicateIdsGetNewOnesSoNothingIsLost() {
        val kids = listOf(Tile("same", Kind.DATE, 2, 2), Tile("same", Kind.CLOCK, 2, 2), Tile("", Kind.APP, 2, 2))
        val back = stack(kids).children()
        assertEquals(3, back.size)
        assertEquals(3, back.map { it.id }.toSet().size)
        assertTrue(back.none { it.id.isEmpty() })
    }

    @Test fun aStackNeverHoldsAnotherStack() {
        val inner = Tile("inner", Kind.STACK, 2, 2)
        val back = stack(listOf(Tile("a", Kind.DATE, 2, 2), inner)).children()
        assertEquals(listOf("a"), back.map { it.id })
    }

    @Test fun anEmptyOrBrokenStackHasNoComponents() {
        assertTrue(Tile("s", Kind.STACK, 2, 2, "").children().isEmpty())
        assertTrue(Tile("s", Kind.STACK, 2, 2, "{broken").children().isEmpty())
    }

    @Test fun otherKindsHaveNoComponents() {
        assertTrue(Tile("x", Kind.DATE, 2, 2, stackArg(listOf(Tile("a", Kind.CLOCK, 2, 2)))).children().isEmpty())
    }

    @Test fun theFirstVersionsPlainArrayIsStillRead() {
        val old = """[{"id":"one","k":"DATE","a":"","l":"","g":"","c":-1},{"id":"two","k":"CLOCK","a":"digital","l":"","g":"","c":2}]"""
        val back = Tile("s", Kind.STACK, 2, 2, old).children()
        assertEquals(listOf("one", "two"), back.map { it.id })
        assertEquals("digital", back[1].arg)
        assertEquals(2, back[1].color)
    }

    @Test fun unknownKindsAreSkipped() {
        val raw = """[{"id":"one","k":"NOPE"},{"id":"two","k":"DATE"}]"""
        assertEquals(listOf("two"), Tile("s", Kind.STACK, 2, 2, raw).children().map { it.id })
    }
}
