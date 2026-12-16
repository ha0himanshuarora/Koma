package app.koma.launcher.ui

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BlurTest {
    private fun grey(v: Int) = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
    private fun red(p: Int) = (p shr 16) and 255

    @Test fun theRadiusGrowsWithTheAmountAndNeverGoesBelowTwo() {
        assertEquals(2, blurRadius(0))
        assertEquals(34, blurRadius(100))
        assertTrue(blurRadius(50) in 15..19)
        var last = 0
        for (a in 0..100 step 10) {
            assertTrue(blurRadius(a) >= last)
            last = blurRadius(a)
        }
    }

    @Test fun aFlatPictureStaysFlat() {
        val px = IntArray(40 * 30) { grey(120) }
        assertArrayEquals(px, blurPixels(px, 40, 30, 80))
    }

    @Test fun theInputIsLeftAlone() {
        val px = IntArray(20 * 20) { if (it % 20 < 10) grey(255) else grey(0) }
        val copy = px.copyOf()
        blurPixels(px, 20, 20, 50)
        assertArrayEquals(copy, px)
    }

    @Test fun theSizeIsKept() {
        assertEquals(36 * 24, blurPixels(IntArray(36 * 24) { grey(10) }, 36, 24, 30).size)
    }

    @Test fun aHardEdgeBecomesASmoothRamp() {
        val w = 60
        val h = 10
        val px = IntArray(w * h) { if (it % w < w / 2) grey(255) else grey(0) }
        val out = blurPixels(px, w, h, 40)
        val row = IntArray(w) { red(out[5 * w + it]) }
        // Bright on the left, dark on the right, and falling all the way across.
        assertTrue(row.first() > 200)
        assertTrue(row.last() < 55)
        for (i in 1 until w) assertTrue("value rose at $i", row[i] <= row[i - 1])
        // The edge itself is now somewhere in between.
        assertTrue(row[w / 2] in 60..195)
    }

    @Test fun theResultIsFullyOpaque() {
        val px = IntArray(16 * 16) { if (it % 2 == 0) grey(255) else grey(0) }
        assertTrue(blurPixels(px, 16, 16, 60).all { (it ushr 24) == 255 })
    }
}
