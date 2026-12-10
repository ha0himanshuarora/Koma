package app.koma.launcher.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection

/*
 * Koma's one corner. Every button, toggle, card and tile is cut with it.
 *
 * It is a soft rectangle with a continuous (squircle) curve instead of a plain circular arc, and it never
 * rounds past a fraction of the shorter side, so a "pill" or "circle" turns into a soft box rather than a
 * capsule. Tiny things (dots, thin bars) stay fully round.
 *
 * Use KomaCorner(...) wherever RoundedCornerShape(...) would go, and KomaPill wherever CircleShape would.
 */

/** One corner as dp, percent of the shorter side, or raw pixels. */
data class KC(val dp: Float = 0f, val pct: Float = 0f, val px: Float = 0f) {
    fun at(m: Float, density: Float): Float = dp * density + pct * m / 100f + px
}

/** The most a corner may round, as a fraction of the shorter side. 0.5 would be a full pill. */
private const val CAP = 0.31f

/**
 * Radii asked for in code are eased down so the whole app reads squarer, big cards most of all: small corners lose a tenth,
 * and whatever a corner asks for beyond 14dp counts for half.
 */
private fun ease(px: Float, d: Float): Float {
    val dp = px / d
    return (if (dp <= 14f) dp * 0.9f else 12.6f + (dp - 14f) * 0.5f) * d
}

/** Shapes this small keep whatever rounding they were given, so dots and thin bars stay round. */
private const val SMALL_DP = 18f

/** Length of a continuous corner along each edge, in radii. */
private const val E = 1.52866483f

data class KomaShape(val tl: KC, val tr: KC, val br: KC, val bl: KC) : Shape {
    private fun radii(size: Size, d: Float): FloatArray {
        val m = minOf(size.width, size.height)
        val small = m <= SMALL_DP * d
        fun r(c: KC): Float {
            val raw = c.at(m, d).coerceAtLeast(0f)
            return if (small) raw.coerceAtMost(m / 2f) else minOf(ease(raw, d), m * CAP)
        }
        return floatArrayOf(r(tl), r(tr), r(br), r(bl))
    }

    /** The smallest corner radius this shape ends up with at this size, in pixels. */
    fun minRadius(size: Size, density: Float): Float = radii(size, density).minOrNull() ?: 0f

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val w = size.width
        val h = size.height
        val m = minOf(w, h)
        if (m <= 0f) return Outline.Rectangle(Rect(0f, 0f, w, h))
        val d = density.density
        val small = m <= SMALL_DP * d
        val rs = radii(size, d)
        val a = rs[0]
        val b = rs[1]
        val c = rs[2]
        val e = rs[3]
        if (small) {
            return Outline.Rounded(RoundRect(0f, 0f, w, h, CornerRadius(a), CornerRadius(b), CornerRadius(c), CornerRadius(e)))
        }
        val p = Path()
        // Corners in order, each with the direction we arrive along (a) and leave along (b).
        corner(p, 0f, 0f, 0f, 1f, 1f, 0f, a, true)
        corner(p, w, 0f, -1f, 0f, 0f, 1f, b, false)
        corner(p, w, h, 0f, -1f, -1f, 0f, c, false)
        corner(p, 0f, h, 1f, 0f, 0f, -1f, e, false)
        p.close()
        return Outline.Generic(p)
    }

    private fun corner(p: Path, cx: Float, cy: Float, ax: Float, ay: Float, bx: Float, by: Float, r: Float, first: Boolean) {
        fun x(u: Float, v: Float) = cx + ax * u * r + bx * v * r
        fun y(u: Float, v: Float) = cy + ay * u * r + by * v * r
        if (first) p.moveTo(x(E, 0f), y(E, 0f)) else p.lineTo(x(E, 0f), y(E, 0f))
        p.cubicTo(x(1.08849296f, 0f), y(1.08849296f, 0f), x(0.86840694f, 0f), y(0.86840694f, 0f), x(0.63149379f, 0.07491139f), y(0.63149379f, 0.07491139f))
        p.cubicTo(x(0.37282383f, 0.16905899f), y(0.37282383f, 0.16905899f), x(0.16905899f, 0.37282383f), y(0.16905899f, 0.37282383f), x(0.07491139f, 0.63149379f), y(0.07491139f, 0.63149379f))
        p.cubicTo(x(0f, 0.86840694f), y(0f, 0.86840694f), x(0f, 1.08849296f), y(0f, 1.08849296f), x(0f, E), y(0f, E))
    }
}

private fun all(c: KC) = KomaShape(c, c, c, c)

fun KomaCorner(radius: Dp): Shape = all(KC(dp = radius.value))
fun KomaCorner(percent: Int): Shape = all(KC(pct = percent.toFloat()))
fun KomaCorner(px: Float): Shape = all(KC(px = px))
fun KomaCorner(topStart: Dp = Dp(0f), topEnd: Dp = Dp(0f), bottomEnd: Dp = Dp(0f), bottomStart: Dp = Dp(0f)): Shape =
    KomaShape(KC(dp = topStart.value), KC(dp = topEnd.value), KC(dp = bottomEnd.value), KC(dp = bottomStart.value))

/** Where the app used a circle for a button or a pill for a bar: a soft box, round only when tiny. */
val KomaPill: Shape = all(KC(pct = 50f))
