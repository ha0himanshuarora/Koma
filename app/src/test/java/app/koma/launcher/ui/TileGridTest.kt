package app.koma.launcher.ui

import app.koma.launcher.data.Kind
import app.koma.launcher.data.Tile
import org.junit.Assert.assertEquals
import org.junit.Test

class TileGridTest {
    private fun tile(id: String, w: Int, h: Int) = Tile(id, Kind.SPACE, w, h)
    private fun spots(cells: List<Cell>) = cells.map { it.col to it.row }

    @Test fun noTilesNoCells() {
        assertEquals(emptyList<Cell>(), pack(emptyList(), 4))
    }

    @Test fun smallTilesFillARowLeftToRight() {
        val cells = pack(List(4) { tile("t$it", 1, 1) }, 4)
        assertEquals(listOf(0 to 0, 1 to 0, 2 to 0, 3 to 0), spots(cells))
    }

    @Test fun aFullRowPushesTheNextTileDown() {
        val cells = pack(List(5) { tile("t$it", 1, 1) }, 4)
        assertEquals(1, cells.last().row)
        assertEquals(0, cells.last().col)
    }

    @Test fun aTileTooWideForTheRestOfTheRowMovesDown() {
        val cells = pack(listOf(tile("a", 3, 1), tile("b", 2, 1)), 4)
        assertEquals(listOf(0 to 0, 0 to 1), spots(cells))
    }

    @Test fun aTileWiderThanTheGridIsShrunkToFit() {
        val cells = pack(listOf(tile("a", 6, 1), tile("b", 1, 1)), 4)
        assertEquals(listOf(0 to 0, 0 to 1), spots(cells))
    }

    @Test fun smallTilesFillTheHoleBesideATallOne() {
        val cells = pack(listOf(tile("tall", 2, 2), tile("a", 1, 1), tile("b", 1, 1), tile("c", 1, 1), tile("d", 1, 1)), 4)
        assertEquals(listOf(0 to 0, 2 to 0, 3 to 0, 2 to 1, 3 to 1), spots(cells))
    }

    @Test fun noTwoTilesShareACell() {
        val tiles = listOf(
            tile("a", 2, 2), tile("b", 1, 1), tile("c", 4, 1), tile("d", 1, 3), tile("e", 3, 1), tile("f", 2, 2), tile("g", 1, 1),
        )
        val cells = pack(tiles, 4)
        val taken = HashSet<Pair<Int, Int>>()
        tiles.zip(cells).forEach { (t, c) ->
            for (dr in 0 until t.h) for (dc in 0 until minOf(t.w, 4)) {
                assertEquals("cell ${c.col + dc},${c.row + dr} used twice", true, taken.add((c.col + dc) to (c.row + dr)))
            }
        }
    }

    @Test fun everyTileStaysInsideTheColumns() {
        val tiles = List(12) { tile("t$it", 1 + it % 4, 1 + it % 2) }
        val cells = pack(tiles, 4)
        tiles.zip(cells).forEach { (t, c) -> assertEquals(true, c.col + minOf(t.w, 4) <= 4) }
    }
}
