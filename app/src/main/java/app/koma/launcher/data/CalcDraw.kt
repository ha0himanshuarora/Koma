package app.koma.launcher.data

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * One piece of a drawing, in world units with y pointing up. [role] is 0 for the main fill, 1 for a dashed guide,
 * 2 for a thin outline and 3 for a second fill. The numbers in [d] depend on [kind]:
 * POLY x y pairs, LINE x1 y1 x2 y2, CIRCLE x y r, ELLIPSE x y a b, WEDGE x y r start sweep (degrees, anticlockwise),
 * LABEL x y align dx dy (align 0 centre, 1 starts at x, 2 ends at x; dx and dy are screen offsets in dp),
 * DOT x y, ARC x y r start sweep.
 */
class Prim(val kind: Int, val d: DoubleArray, val text: String = "", val role: Int = 0) {
    companion object { const val POLY = 0; const val LINE = 1; const val CIRCLE = 2; const val ELLIPSE = 3; const val WEDGE = 4; const val LABEL = 5; const val DOT = 6; const val ARC = 7 }
}

class DrawChart(val prims: List<Prim>) : Chart()

private typealias P = Pair<Double, Double>

/** Builds a drawing with grab points, and the drag that turns a moved grab point back into input values. */
internal class Sketch {
    val prims = ArrayList<Prim>()
    val grips = ArrayList<Handle>()
    var drag: (Int, Double, Double) -> Map<String, String> = { _, _, _ -> emptyMap() }

    fun poly(role: Int, pts: List<P>) { prims.add(Prim(Prim.POLY, DoubleArray(pts.size * 2) { if (it % 2 == 0) pts[it / 2].first else pts[it / 2].second }, "", role)) }
    fun line(a: P, b: P, role: Int = 1) { prims.add(Prim(Prim.LINE, doubleArrayOf(a.first, a.second, b.first, b.second), "", role)) }
    fun circle(x: Double, y: Double, r: Double, role: Int = 0) { prims.add(Prim(Prim.CIRCLE, doubleArrayOf(x, y, r), "", role)) }
    fun ellipse(x: Double, y: Double, a: Double, b: Double, role: Int = 0) { prims.add(Prim(Prim.ELLIPSE, doubleArrayOf(x, y, a, b), "", role)) }
    fun wedge(x: Double, y: Double, r: Double, start: Double, sweep: Double, role: Int = 0) { prims.add(Prim(Prim.WEDGE, doubleArrayOf(x, y, r, start, sweep), "", role)) }
    fun arc(x: Double, y: Double, r: Double, start: Double, sweep: Double) { prims.add(Prim(Prim.ARC, doubleArrayOf(x, y, r, start, sweep), "", 2)) }
    fun dot(p: P) { prims.add(Prim(Prim.DOT, doubleArrayOf(p.first, p.second))) }
    fun label(p: P, text: String, align: Int = 0, dx: Double = 0.0, dy: Double = 0.0, role: Int = 0) {
        prims.add(Prim(Prim.LABEL, doubleArrayOf(p.first, p.second, align.toDouble(), dx, dy), text, role))
    }
    fun grip(p: P, move: Int = 3) { grips.add(Handle(p.first, p.second, move)) }

    /** The upper or lower half of an ellipse as line segments. */
    fun halfEllipse(x: Double, y: Double, a: Double, b: Double, lower: Boolean, role: Int) {
        val pts = ellipsePoints(x, y, a, b, lower)
        for (i in 0 until pts.size - 1) line(pts[i], pts[i + 1], role)
    }

    /** A label beside the middle of an edge, on the side away from [inside]. */
    fun side(a: P, b: P, text: String, inside: P, gap: Double = 14.0) {
        val mx = (a.first + b.first) / 2
        val my = (a.second + b.second) / 2
        var nx = -(b.second - a.second)
        var ny = b.first - a.first
        val len = hypot(nx, ny).coerceAtLeast(1e-12)
        nx /= len; ny /= len
        if (nx * (mx - inside.first) + ny * (my - inside.second) < 0) { nx = -nx; ny = -ny }
        label(mx to my, text, 0, nx * gap, -ny * gap)
    }

    /** A small square marking a right angle at [at], between directions [u] and [v]. */
    fun square(at: P, u: P, v: P, s: Double) {
        val a = (at.first + u.first * s) to (at.second + u.second * s)
        val c = (at.first + v.first * s) to (at.second + v.second * s)
        val b = (a.first + v.first * s) to (a.second + v.second * s)
        line(a, b, 2); line(b, c, 2)
    }

    fun chart(): DrawChart = DrawChart(prims)
    fun attach(o: ToolOut): ToolOut = if (grips.isEmpty()) o else o.draggable(grips, drag)
}

internal fun ellipsePoints(x: Double, y: Double, a: Double, b: Double, lower: Boolean, n: Int = 24): List<P> =
    (0..n).map { i ->
        val t = if (lower) PI + PI * i / n else PI * i / n
        (x + a * cos(t)) to (y + b * sin(t))
    }

internal object Draw {
    private fun fmt(d: Double): String = CalcFmt.num(d, 5)

    /** A value rounded to a tidy step for a drawing about [ref] across, as text for an input box. */
    fun snap(v: Double, ref: Double): String {
        val step = 10.0.pow(floor(log10(max(ref, 1e-9) / 30)))
        return CalcFmt.put(Math.rint(v / step) * step)
    }

    /** "Area = 12.5" lines turned into "A = 12.5" for writing on a drawing. */
    fun info(ans: List<String>, names: Map<String, String>): String =
        ans.mapNotNull { line ->
            val at = line.indexOf(" = ")
            if (at < 0) return@mapNotNull null
            val short = names[line.substring(0, at)] ?: return@mapNotNull null
            val num = line.substring(at + 3).toDoubleOrNull() ?: return@mapNotNull null
            "$short = ${fmt(num)}"
        }.joinToString("\n")

    private fun mid(a: P, b: P): P = (a.first + b.first) / 2 to (a.second + b.second) / 2

    fun flat(k: String, v: List<Double>, info: String): Sketch {
        val sk = Sketch()
        val ref = when (k) { "poly" -> v[1]; "sector" -> v[0]; else -> v.max() }
        val lo = ref * 0.05
        fun s(x: Double) = snap(x, ref)
        when (k) {
            "circle" -> {
                val r = v[0]
                sk.circle(0.0, 0.0, r)
                sk.line(0.0 to 0.0, r to 0.0, 2)
                sk.label(r / 2 to 0.0, "r = ${fmt(r)}", 0, 0.0, -11.0)
                sk.label(0.0 to 0.0, info, 0, 0.0, 26.0, 1)
                sk.grip(r to 0.0)
                sk.drag = { _, x, y -> mapOf("v" to s(max(hypot(x, y), lo))) }
            }
            "rect" -> {
                val l = v[0]; val w = v[1]
                sk.poly(0, listOf(0.0 to 0.0, l to 0.0, l to w, 0.0 to w))
                val c = l / 2 to w / 2
                sk.side(0.0 to 0.0, l to 0.0, "l = ${fmt(l)}", c)
                sk.side(l to 0.0, l to w, "w = ${fmt(w)}", c)
                sk.square(0.0 to 0.0, 1.0 to 0.0, 0.0 to 1.0, min(l, w) * 0.1)
                sk.label(c, info, 0, 0.0, 0.0, 1)
                sk.grip(l to w)
                sk.drag = { _, x, y -> mapOf("v" to s(max(x, lo)) + " " + s(max(y, lo))) }
            }
            "tri" -> {
                val b = v[0]; val h = v[1]; val ax = 0.4 * b
                sk.poly(0, listOf(0.0 to 0.0, b to 0.0, ax to h))
                sk.line(ax to h, ax to 0.0)
                sk.square(ax to 0.0, -1.0 to 0.0, 0.0 to 1.0, min(b, h) * 0.08)
                sk.side(0.0 to 0.0, b to 0.0, "b = ${fmt(b)}", ax to h / 3)
                sk.label(ax to h / 2, "h = ${fmt(h)}", 1, 5.0, 0.0)
                sk.label((b + ax) / 2 to h / 4, info, 0, 6.0, 8.0, 1)
                sk.grip(b to 0.0, 1)
                sk.grip(ax to h, 2)
                sk.drag = { i, x, y -> mapOf("v" to if (i == 0) s(max(x, lo)) + " " + CalcFmt.put(h) else CalcFmt.put(b) + " " + s(max(y, lo))) }
            }
            "heron" -> {
                val a = v[0]; val b = v[1]; val c = v[2]
                val cx = (b * b + c * c - a * a) / (2 * c)
                val cy = sqrt(max(b * b - cx * cx, 0.0))
                val pa = 0.0 to 0.0; val pb = c to 0.0; val pc = cx to cy
                val g = (cx + c) / 3 to cy / 3
                sk.poly(0, listOf(pa, pb, pc))
                sk.side(pb, pc, "a = ${fmt(a)}", g); sk.side(pa, pc, "b = ${fmt(b)}", g); sk.side(pa, pb, "c = ${fmt(c)}", g)
                sk.label(g, info, 0, 0.0, 0.0, 1)
                sk.grip(pc)
                sk.grip(pb, 1)
                sk.drag = { i, x, y ->
                    if (i == 0) {
                        val yy = max(y, 0.08 * c)
                        mapOf("v" to s(hypot(x - c, yy)) + " " + s(hypot(x, yy)) + " " + CalcFmt.put(c))
                    } else {
                        val e = 1e-3 * ref
                        val nc = x.coerceIn(kotlin.math.abs(a - b) + e, a + b - e)
                        mapOf("v" to CalcFmt.put(a) + " " + CalcFmt.put(b) + " " + s(nc))
                    }
                }
            }
            "trap" -> {
                val a = v[0]; val b = v[1]; val h = v[2]
                val off = (a - b) / 2
                val tl = off to h; val tr = off + b to h
                sk.poly(0, listOf(0.0 to 0.0, a to 0.0, tr, tl))
                sk.line(tl, off to 0.0)
                val c = a / 2 to h / 2
                sk.side(0.0 to 0.0, a to 0.0, "a = ${fmt(a)}", c)
                sk.side(tl, tr, "b = ${fmt(b)}", c)
                sk.label(off to h / 2, "h = ${fmt(h)}", 1, 5.0, 0.0)
                if (v.size >= 4) sk.side(a to 0.0, tr, "s = ${fmt(v[3])}", c)
                sk.label(a * 0.62 to h * 0.28, info, 0, 0.0, 0.0, 1)
                sk.grip(a to 0.0, 1)
                sk.grip((a + b) / 2 to h)
                sk.drag = { i, x, y ->
                    val na = if (i == 0) max(x, lo) else a
                    val nb = if (i == 1) max(2 * x - a, lo) else b
                    val nh = if (i == 1) max(y, lo) else h
                    val tail = if (v.size >= 4) " " + s(hypot(nh, (na - nb) / 2)) else ""
                    mapOf("v" to s(na) + " " + s(nb) + " " + s(nh) + tail)
                }
            }
            "para" -> {
                val b = v[0]; val h = v[1]
                val off = if (v.size >= 3 && v[2] > h) sqrt(v[2] * v[2] - h * h) else 0.3 * b
                val tl = off to h; val tr = b + off to h
                sk.poly(0, listOf(0.0 to 0.0, b to 0.0, tr, tl))
                sk.line(tl, off to 0.0)
                sk.square(off to 0.0, 1.0 to 0.0, 0.0 to 1.0, min(b, h) * 0.08)
                val c = (b + off) / 2 to h / 2
                sk.side(0.0 to 0.0, b to 0.0, "b = ${fmt(b)}", c)
                sk.label(off to h / 2, "h = ${fmt(h)}", 2, -5.0, 0.0)
                if (v.size >= 3) sk.side(b to 0.0, tr, "s = ${fmt(v[2])}", c)
                sk.label(c, info, 0, 14.0, 0.0, 1)
                sk.grip(b to 0.0, 1)
                sk.grip(tr, if (v.size >= 3) 3 else 2)
                sk.drag = { i, x, y ->
                    if (i == 0) mapOf("v" to s(max(x, lo)) + " " + CalcFmt.put(h) + (if (v.size >= 3) " " + CalcFmt.put(v[2]) else ""))
                    else {
                        val nh = max(y, lo)
                        mapOf("v" to CalcFmt.put(b) + " " + s(nh) + (if (v.size >= 3) " " + s(max(hypot(x - b, nh), nh * 1.01)) else ""))
                    }
                }
            }
            "rhombus" -> {
                val d1 = v[0]; val d2 = v[1]
                sk.poly(0, listOf(d1 / 2 to 0.0, 0.0 to d2 / 2, -d1 / 2 to 0.0, 0.0 to -d2 / 2))
                sk.line(-d1 / 2 to 0.0, d1 / 2 to 0.0); sk.line(0.0 to -d2 / 2, 0.0 to d2 / 2)
                sk.label(d1 / 4 to 0.0, "d₁ = ${fmt(d1)}", 0, 0.0, -11.0)
                sk.label(0.0 to d2 / 4, "d₂ = ${fmt(d2)}", 1, 6.0, 0.0)
                sk.side(d1 / 2 to 0.0, 0.0 to -d2 / 2, "s = ${fmt(sqrt(d1 * d1 + d2 * d2) / 2)}", 0.0 to 0.0)
                sk.label(-d1 / 4 to -d2 / 4, info, 0, 0.0, 0.0, 1)
                sk.grip(d1 / 2 to 0.0, 1)
                sk.grip(0.0 to d2 / 2, 2)
                sk.drag = { i, x, y -> mapOf("v" to if (i == 0) s(max(2 * x, lo)) + " " + CalcFmt.put(d2) else CalcFmt.put(d1) + " " + s(max(2 * y, lo))) }
            }
            "poly" -> {
                val n = v[0].toInt(); val a = v[1]
                val rr = a / (2 * sin(PI / n))
                if (n <= 120) {
                    val pts = (0 until n).map { i -> val t = -PI / 2 - PI / n + 2 * PI * i / n; rr * cos(t) to rr * sin(t) }
                    sk.poly(0, pts)
                    sk.side(pts[0], pts[1], "a = ${fmt(a)}", 0.0 to 0.0)
                    sk.grip(pts[1])
                } else {
                    sk.circle(0.0, 0.0, rr)
                    sk.grip(rr to 0.0)
                }
                sk.label(0.0 to 0.0, "n = $n\n$info", 0, 0.0, 0.0, 1)
                sk.drag = { _, x, y -> mapOf("v" to "$n " + snap(2 * max(hypot(x, y), rr * 0.05) * sin(PI / n), a)) }
            }
            "sector" -> {
                val r = v[0]; val ang = v[1]
                sk.wedge(0.0, 0.0, r, 0.0, ang)
                sk.arc(0.0, 0.0, r * 0.2, 0.0, ang)
                val half = Math.toRadians(ang / 2)
                sk.label(r / 2 to 0.0, "r = ${fmt(r)}", 0, 0.0, 13.0)
                sk.label(r * 0.36 * cos(half) to r * 0.36 * sin(half), "${fmt(ang)}°", 0, 0.0, 0.0, 2)
                sk.label(r * 0.68 * cos(half) to r * 0.68 * sin(half), info, 0, 0.0, 0.0, 1)
                val end = Math.toRadians(ang)
                sk.grip(r to 0.0, 1)
                sk.grip(r * cos(end) to r * sin(end))
                sk.drag = { i, x, y ->
                    if (i == 0) mapOf("v" to s(max(x, lo)) + " " + CalcFmt.put(ang))
                    else {
                        var deg = Math.toDegrees(atan2(y, x))
                        if (deg <= 0) deg += 360
                        mapOf("v" to CalcFmt.put(r) + " " + Math.rint(deg).coerceIn(1.0, 359.0).toInt())
                    }
                }
            }
            else -> {
                val a = v[0]; val b = v[1]
                sk.ellipse(0.0, 0.0, a, b)
                sk.line(0.0 to 0.0, a to 0.0, 2); sk.line(0.0 to 0.0, 0.0 to b, 2)
                sk.label(a / 2 to 0.0, "a = ${fmt(a)}", 0, 0.0, 13.0)
                sk.label(0.0 to b / 2, "b = ${fmt(b)}", 1, 6.0, 0.0)
                sk.label(-a * 0.45 to -b * 0.4, info, 0, 0.0, 0.0, 1)
                sk.grip(a to 0.0, 1)
                sk.grip(0.0 to b, 2)
                sk.drag = { i, x, y -> mapOf("v" to if (i == 0) s(max(x, lo)) + " " + CalcFmt.put(b) else CalcFmt.put(a) + " " + s(max(y, lo))) }
            }
        }
        return sk
    }

    private fun p3(x: Double, y: Double, z: Double): P = x + 0.4 * y to z + 0.3 * y

    fun solid(k: String, v: List<Double>, info: String): Sketch {
        val sk = Sketch()
        val ref = v.maxOrNull() ?: 1.0
        val lo = ref * 0.05
        fun s(x: Double) = snap(x, ref)
        fun foot(x: Double, y: Double) = sk.label(x to y, info, 0, 0.0, 34.0, 1)
        when (k) {
            "cube", "cuboid" -> {
                val l = v[0]; val w = if (k == "cube") l else v[1]; val h = if (k == "cube") l else v[2]
                sk.line(p3(0.0, w, 0.0), p3(l, w, 0.0)); sk.line(p3(0.0, w, 0.0), p3(0.0, 0.0, 0.0)); sk.line(p3(0.0, w, 0.0), p3(0.0, w, h))
                sk.poly(0, listOf(p3(0.0, 0.0, 0.0), p3(l, 0.0, 0.0), p3(l, 0.0, h), p3(0.0, 0.0, h)))
                sk.poly(0, listOf(p3(0.0, 0.0, h), p3(l, 0.0, h), p3(l, w, h), p3(0.0, w, h)))
                sk.poly(0, listOf(p3(l, 0.0, 0.0), p3(l, w, 0.0), p3(l, w, h), p3(l, 0.0, h)))
                val front = p3(l / 2, 0.0, h / 2)
                sk.side(p3(0.0, 0.0, 0.0), p3(l, 0.0, 0.0), (if (k == "cube") "a = " else "l = ") + fmt(l), front)
                sk.side(p3(0.0, 0.0, 0.0), p3(0.0, 0.0, h), (if (k == "cube") "a = " else "h = ") + fmt(h), front)
                if (k == "cuboid") sk.side(p3(l, 0.0, 0.0), p3(l, w, 0.0), "w = ${fmt(w)}", p3(l, w / 2, h / 2))
                foot(l / 2, 0.0)
                if (k == "cube") {
                    sk.grip(l to l)
                    sk.drag = { _, x, y -> mapOf("v" to s(max((x + y) / 2, lo))) }
                } else {
                    sk.grip(l to h)
                    sk.grip(p3(l, w, 0.0))
                    sk.drag = { i, x, y ->
                        if (i == 0) mapOf("v" to s(max(x, lo)) + " " + CalcFmt.put(w) + " " + s(max(y, lo)))
                        else mapOf("v" to CalcFmt.put(l) + " " + s(max(((x - l) * 0.4 + y * 0.3) / 0.25, lo)) + " " + CalcFmt.put(h))
                    }
                }
            }
            "sphere" -> {
                val r = v[0]
                sk.circle(0.0, 0.0, r)
                sk.ellipse(0.0, 0.0, r, 0.3 * r, 1)
                sk.line(0.0 to 0.0, r to 0.0, 2); sk.dot(0.0 to 0.0)
                sk.label(r / 2 to 0.0, "r = ${fmt(r)}", 0, 0.0, -11.0)
                foot(0.0, -r)
                sk.grip(r to 0.0)
                sk.drag = { _, x, y -> mapOf("v" to s(max(hypot(x, y), lo))) }
            }
            "hemi" -> {
                val r = v[0]
                sk.wedge(0.0, 0.0, r, 0.0, 180.0)
                sk.poly(0, ellipsePoints(0.0, 0.0, r, 0.3 * r, true))
                sk.halfEllipse(0.0, 0.0, r, 0.3 * r, false, 2)
                sk.line(0.0 to 0.0, r to 0.0, 2)
                sk.label(r / 2 to 0.0, "r = ${fmt(r)}", 0, 0.0, -11.0)
                foot(0.0, -0.3 * r)
                sk.grip(r to 0.0)
                sk.drag = { _, x, y -> mapOf("v" to s(max(hypot(x, y), lo))) }
            }
            "cyl" -> {
                val r = v[0]; val h = v[1]; val e = 0.3 * r
                val body = ArrayList<P>()
                body.add(-r to h); body.add(-r to 0.0)
                body.addAll(ellipsePoints(0.0, 0.0, r, e, true))
                body.add(r to h)
                body.addAll(ellipsePoints(0.0, h, r, e, true).reversed())
                sk.poly(0, body)
                sk.ellipse(0.0, h, r, e, 3)
                sk.line(0.0 to h, r to h, 2)
                sk.label(r / 2 to h, "r = ${fmt(r)}", 0, 0.0, -11.0)
                sk.side(-r to 0.0, -r to h, "h = ${fmt(h)}", 0.0 to h / 2)
                foot(0.0, -e)
                sk.grip(r to h)
                sk.drag = { _, x, y -> mapOf("v" to s(max(x, lo)) + " " + s(max(y, lo))) }
            }
            "cone" -> {
                val r = v[0]; val h = v[1]; val e = 0.3 * r
                val body = ArrayList<P>()
                body.add(0.0 to h); body.add(r to 0.0)
                body.addAll(ellipsePoints(0.0, 0.0, r, e, true).reversed())
                sk.poly(0, body)
                sk.halfEllipse(0.0, 0.0, r, e, false, 2)
                sk.line(0.0 to 0.0, 0.0 to h)
                sk.line(0.0 to 0.0, r to 0.0, 2)
                sk.label(r / 2 to 0.0, "r = ${fmt(r)}", 0, 0.0, 13.0)
                sk.label(0.0 to h / 2, "h = ${fmt(h)}", 1, 5.0, 0.0)
                sk.side(0.0 to h, r to 0.0, "l = ${fmt(sqrt(r * r + h * h))}", 0.0 to h / 3)
                foot(0.0, -e)
                sk.grip(r to 0.0, 1)
                sk.grip(0.0 to h, 2)
                sk.drag = { i, x, y -> mapOf("v" to if (i == 0) s(max(x, lo)) + " " + CalcFmt.put(h) else CalcFmt.put(r) + " " + s(max(y, lo))) }
            }
            "pyr" -> {
                val a = v[0]; val h = v[1]
                val f0 = 0.0 to 0.0; val f1 = a to 0.0; val b0 = p3(0.0, a, 0.0); val b1 = p3(a, a, 0.0)
                val cen = 0.7 * a to 0.15 * a
                val apex = cen.first to cen.second + h
                sk.line(b0, b1); sk.line(b0, f0); sk.line(b0, apex)
                sk.poly(0, listOf(f0, f1, apex))
                sk.poly(0, listOf(f1, b1, apex))
                sk.line(apex, cen)
                sk.side(f0, f1, "a = ${fmt(a)}", cen)
                sk.label(cen.first to cen.second + h / 2, "h = ${fmt(h)}", 1, 5.0, 0.0)
                foot(a / 2, 0.0)
                sk.grip(f1, 1)
                sk.grip(apex, 2)
                sk.drag = { i, x, y -> mapOf("v" to if (i == 0) s(max(x, lo)) + " " + CalcFmt.put(h) else CalcFmt.put(a) + " " + s(max(y - 0.15 * a, lo))) }
            }
            else -> {
                val b = v[0]; val h = v[1]; val len = v[2]
                val bx = 0.4 * b; val dx = 0.4 * len; val dy = 0.3 * len
                sk.line(0.0 to 0.0, dx to dy); sk.line(dx to dy, b + dx to dy); sk.line(dx to dy, bx + dx to h + dy)
                sk.poly(0, listOf(0.0 to 0.0, b to 0.0, bx to h))
                sk.poly(0, listOf(b to 0.0, bx to h, bx + dx to h + dy, b + dx to dy))
                sk.line(bx to h, bx to 0.0)
                sk.side(0.0 to 0.0, b to 0.0, "b = ${fmt(b)}", bx to h / 3)
                sk.label(bx to h / 2, "h = ${fmt(h)}", 2, -5.0, 0.0)
                sk.side(b to 0.0, b + dx to dy, "L = ${fmt(len)}", b * 0.7 to h / 2)
                foot(b / 2, 0.0)
                sk.grip(b to 0.0, 1)
                sk.grip(bx to h, 2)
                sk.grip(b + dx to dy)
                sk.drag = { i, x, y ->
                    when (i) {
                        0 -> mapOf("v" to s(max(x, lo)) + " " + CalcFmt.put(h) + " " + CalcFmt.put(len))
                        1 -> mapOf("v" to CalcFmt.put(b) + " " + s(max(y, lo)) + " " + CalcFmt.put(len))
                        else -> mapOf("v" to CalcFmt.put(b) + " " + CalcFmt.put(h) + " " + s(max(((x - b) * 0.4 + y * 0.3) / 0.25, lo)))
                    }
                }
            }
        }
        return sk
    }

    /** A triangle drawn to scale. Dragging a corner rewrites the three sides. */
    fun triangle(a: Double, b: Double, c: Double, angA: Double, angB: Double, angC: Double, info: String): Sketch {
        val sk = Sketch()
        val ref = max(a, max(b, c))
        val pa = 0.0 to 0.0; val pb = c to 0.0; val pc = b * cos(angA) to b * sin(angA)
        val g = (pa.first + pb.first + pc.first) / 3 to (pa.second + pb.second + pc.second) / 3
        sk.poly(0, listOf(pa, pb, pc))
        sk.side(pb, pc, "a = ${fmt(a)}", g); sk.side(pa, pc, "b = ${fmt(b)}", g); sk.side(pa, pb, "c = ${fmt(c)}", g)
        val rr = min(a, min(b, c)) * 0.14
        fun corner(p: P, name: String, ang: Double, startDeg: Double) {
            sk.arc(p.first, p.second, rr, startDeg, Math.toDegrees(ang))
            var ux = g.first - p.first; var uy = g.second - p.second
            val len = hypot(ux, uy).coerceAtLeast(1e-12)
            ux /= len; uy /= len
            sk.label(p, "$name = ${fmt(Math.toDegrees(ang))}°", 0, ux * 34, -uy * 34, 2)
        }
        corner(pa, "A", angA, 0.0)
        corner(pb, "B", angB, 180.0 - Math.toDegrees(angB))
        corner(pc, "C", angC, Math.toDegrees(atan2(-pc.second, -pc.first)))
        sk.label(c / 2 to 0.0, info, 0, 0.0, 36.0, 1)
        sk.grip(pc)
        sk.grip(pb, 1)
        sk.drag = { i, x, y ->
            val keep = mapOf("A" to "", "B" to "", "C" to "")
            if (i == 0) {
                val yy = max(y, 0.08 * c)
                keep + mapOf("a" to snap(hypot(x - c, yy), ref), "b" to snap(hypot(x, yy), ref), "c" to CalcFmt.put(c))
            } else {
                val e = 1e-3 * ref
                keep + mapOf("a" to CalcFmt.put(a), "b" to CalcFmt.put(b), "c" to snap(x.coerceIn(kotlin.math.abs(a - b) + e, a + b - e), ref))
            }
        }
        return sk
    }

    /** Points, the segment or triangle they make, and the axes. [pts] holds x, y for each point. */
    fun coords(pts: List<P>, circle: Triple<Double, Double, Double>?, centroid: P?): Sketch {
        val sk = Sketch()
        val xs = pts.map { it.first } + 0.0
        val ys = pts.map { it.second } + 0.0
        val span = max(xs.max() - xs.min(), ys.max() - ys.min()).coerceAtLeast(1.0)
        val x0 = xs.min() - span * 0.15; val x1 = xs.max() + span * 0.15
        val y0 = ys.min() - span * 0.15; val y1 = ys.max() + span * 0.15
        sk.line(x0 to 0.0, x1 to 0.0); sk.line(0.0 to y0, 0.0 to y1)
        if (circle != null && circle.third < span * 6) sk.circle(circle.first, circle.second, circle.third, 1)
        if (pts.size == 3) sk.poly(0, pts) else sk.line(pts[0], pts[1], 0)
        for ((i, p) in pts.withIndex()) {
            sk.dot(p)
            sk.label(p, "P${i + 1} (${fmt(p.first)}, ${fmt(p.second)})", 1, 8.0, -12.0, 1)
        }
        if (centroid != null) { sk.dot(centroid); sk.label(centroid, "G", 1, 6.0, 10.0, 2) }
        val ref = max(span, pts.maxOf { max(kotlin.math.abs(it.first), kotlin.math.abs(it.second)) })
        for (p in pts) sk.grip(p)
        sk.drag = { i, x, y -> mapOf(listOf("p", "q", "r")[i] to snap(x, ref) + " " + snap(y, ref)) }
        return sk
    }
}
