package app.koma.launcher.ui

import android.graphics.Rect
import android.os.Build
import android.view.View

/**
 * Parts of the screen where the phone's back swipe must leave a drag alone. The system takes one list per window, so several
 * parts of Koma (the alphabet rail, the resize handles in edit mode) each register under their own name and this joins them.
 */
internal object GestureZones {
    private val sources = HashMap<String, List<Rect>>()

    fun set(view: View, source: String, rects: List<Rect>) {
        sources[source] = rects
        apply(view)
    }

    fun clear(view: View, source: String) {
        if (sources.remove(source) != null) apply(view)
    }

    private fun apply(view: View) {
        if (Build.VERSION.SDK_INT >= 29) view.systemGestureExclusionRects = sources.values.flatten()
    }

    /**
     * The strips down the screen's side edges that cover [rects] (bounds in the window) lying near an edge. The system honours at most
     * 200dp of each edge, so a longer stretch is cut down to 200dp around its middle.
     */
    fun edgeStrips(rects: List<Rect>, width: Int, density: Float): List<Rect> {
        val near = (72f * density).toInt()
        val strip = (48f * density).toInt()
        val cap = (200f * density).toInt()
        val out = ArrayList<Rect>()
        for (left in listOf(true, false)) {
            val side = rects.filter { if (left) it.left < near else it.right > width - near }
            if (side.isEmpty()) continue
            var top = side.minOf { it.top }
            var bottom = side.maxOf { it.bottom }
            if (bottom - top > cap) {
                val mid = (top + bottom) / 2
                top = mid - cap / 2
                bottom = mid + cap / 2
            }
            out += if (left) Rect(0, top, strip, bottom) else Rect(width - strip, top, width, bottom)
        }
        return out
    }
}
