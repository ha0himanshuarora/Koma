package app.koma.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.CalcError
import app.koma.launcher.data.CalcFmt
import app.koma.launcher.data.GKind
import app.koma.launcher.data.GPlot
import app.koma.launcher.data.GPoint
import app.koma.launcher.data.GVar
import app.koma.launcher.data.Graphing
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin

private val fallbackColors = listOf(Color(0xFF4F8CFF), Color(0xFFFF6B6B), Color(0xFF3DD68C), Color(0xFFFFB84D), Color(0xFFB07CFF), Color(0xFF2EC4D6))

/** The six colours graphs draw lines, bars and points in. The theme's own colours come first, and the defaults fill in any it lacks. */
internal var lineColors: List<Color> = fallbackColors
    private set

internal fun useChartColors(pal: Palette) {
    val own = pal.all.distinct()
    lineColors = List(fallbackColors.size) { own.getOrNull(it) ?: fallbackColors[it] }
}

private const val MAX_EQS = 6

internal class GEq(val id: Int, text: String) {
    var text by mutableStateOf(text)
    var visible by mutableStateOf(true)
}

internal class Trace(val eq: Int, val x: Double, val y: Double)

/** What the graph plotter shows, kept while the Calculator is open. */
internal class GraphState {
    val eqs = mutableStateListOf(GEq(0, "sin(x)"))
    private var nextId = 1
    var cx by mutableDoubleStateOf(0.0)
    var cy by mutableDoubleStateOf(0.0)
    var scale by mutableDoubleStateOf(48.0)
    var w by mutableIntStateOf(0)
    var h by mutableIntStateOf(0)
    val params = mutableStateListOf(1.0, 1.0, 1.0, 1.0)
    var trace by mutableStateOf<Trace?>(null)
    var showPoints by mutableStateOf(true)

    fun add() { if (eqs.size < MAX_EQS) eqs.add(GEq(nextId++, "")) }
    fun reset() { cx = 0.0; cy = 0.0; scale = 48.0; trace = null }
    fun zoom(f: Double) { scale = (scale * f).coerceIn(0.02, 1e6) }
    fun vars(): DoubleArray = DoubleArray(GVar.COUNT).also { for (k in 0 until 4) it[GVar.A + k] = params[k] }
}

/** The plane as it is on screen: world point (x, y) sits at pixel (sx, sy). */
private class VP(val cx: Double, val cy: Double, val sc: Double, val w: Float, val h: Float) {
    fun sx(x: Double): Double = w / 2.0 + (x - cx) * sc
    fun sy(y: Double): Double = h / 2.0 - (y - cy) * sc
    fun wx(px: Float): Double = cx + (px - w / 2.0) / sc
    fun wy(py: Float): Double = cy - (py - h / 2.0) / sc
}

private fun compileGraph(text: String): Pair<GPlot?, String> =
    if (text.isBlank()) null to "" else try { Graphing.compile(text) to "" } catch (e: CalcError) { null to (e.message ?: "Can't read this") } catch (e: Exception) { null to "Can't read this" }

private fun buildPath(p: GPlot, v: DoubleArray, vp: VP): Path {
    val path = Path()
    var pen = false
    var py = 0.0
    fun put(px: Float, sy: Double) {
        if (!sy.isFinite() || abs(sy) > 20000) { pen = false; return }
        if (pen && abs(sy - py) > vp.h * 1.5) pen = false
        if (pen) path.lineTo(px, sy.toFloat()) else path.moveTo(px, sy.toFloat())
        pen = true
        py = sy
    }
    when (p.kind) {
        GKind.EXPLICIT -> {
            val n = (vp.w / 2).toInt() + 1
            for (k in 0..n) {
                val px = k * 2f
                v[GVar.X] = vp.wx(px)
                val y = p.a.eval(v)
                if (!y.isFinite()) pen = false else put(px, vp.sy(y))
            }
        }
        GKind.PARAMETRIC, GKind.POLAR -> {
            val n = 1800
            for (k in 0..n) {
                v[GVar.T] = p.t0 + (p.t1 - p.t0) * k / n
                val x: Double
                val y: Double
                if (p.kind == GKind.POLAR) {
                    val r = p.a.eval(v)
                    x = r * cos(v[GVar.T]); y = r * sin(v[GVar.T])
                } else {
                    x = p.a.eval(v); y = p.b!!.eval(v)
                }
                val px = vp.sx(x)
                if (!x.isFinite() || !y.isFinite() || abs(px) > 20000) { pen = false; continue }
                put(px.toFloat(), vp.sy(y))
            }
        }
        GKind.IMPLICIT -> implicit(p, v, vp, path)
    }
    return path
}

/** Marching squares over a grid of 6 px cells. */
private fun implicit(p: GPlot, v: DoubleArray, vp: VP, path: Path) {
    val step = 6f
    val cols = (vp.w / step).toInt() + 2
    val rows = (vp.h / step).toInt() + 2
    val f = DoubleArray(cols * rows)
    for (j in 0 until rows) for (i in 0 until cols) {
        v[GVar.X] = vp.wx(i * step)
        v[GVar.Y] = vp.wy(j * step)
        f[j * cols + i] = p.a.eval(v)
    }
    fun cross(a: Double, b: Double): Double = a / (a - b)
    for (j in 0 until rows - 1) for (i in 0 until cols - 1) {
        val tl = f[j * cols + i]
        val tr = f[j * cols + i + 1]
        val bl = f[(j + 1) * cols + i]
        val br = f[(j + 1) * cols + i + 1]
        if (!tl.isFinite() || !tr.isFinite() || !bl.isFinite() || !br.isFinite()) continue
        val x0 = i * step
        val y0 = j * step
        val pts = ArrayList<Offset>(4)
        val top = (tl < 0) != (tr < 0)
        val right = (tr < 0) != (br < 0)
        val bottom = (bl < 0) != (br < 0)
        val left = (tl < 0) != (bl < 0)
        val pt = if (top) Offset(x0 + (cross(tl, tr) * step).toFloat(), y0) else null
        val pr = if (right) Offset(x0 + step, y0 + (cross(tr, br) * step).toFloat()) else null
        val pb = if (bottom) Offset(x0 + (cross(bl, br) * step).toFloat(), y0 + step) else null
        val pl = if (left) Offset(x0, y0 + (cross(tl, bl) * step).toFloat()) else null
        for (o in listOf(pt, pr, pb, pl)) if (o != null) pts.add(o)
        fun seg(a: Offset, b: Offset) { path.moveTo(a.x, a.y); path.lineTo(b.x, b.y) }
        if (pts.size == 2) seg(pts[0], pts[1])
        else if (pts.size == 4) {
            val centre = (tl + tr + bl + br) / 4
            if ((centre < 0) == (tl < 0)) { seg(pt!!, pr!!); seg(pb!!, pl!!) } else { seg(pt!!, pl!!); seg(pb!!, pr!!) }
        }
    }
}

/** The point on curve [p] closest to the tap at pixel ([tx], [ty]), with its distance in pixels, or null. */
private fun nearest(p: GPlot, v: DoubleArray, vp: VP, tx: Float, ty: Float): Triple<Double, Double, Double>? {
    when (p.kind) {
        GKind.EXPLICIT -> {
            val x = vp.wx(tx)
            v[GVar.X] = x
            val y = p.a.eval(v)
            if (!y.isFinite()) return null
            return Triple(x, y, abs(vp.sy(y) - ty))
        }
        GKind.PARAMETRIC, GKind.POLAR -> {
            var best: Triple<Double, Double, Double>? = null
            val n = 2400
            for (k in 0..n) {
                v[GVar.T] = p.t0 + (p.t1 - p.t0) * k / n
                val x: Double
                val y: Double
                if (p.kind == GKind.POLAR) { val r = p.a.eval(v); x = r * cos(v[GVar.T]); y = r * sin(v[GVar.T]) } else { x = p.a.eval(v); y = p.b!!.eval(v) }
                if (!x.isFinite() || !y.isFinite()) continue
                val d = hypot(vp.sx(x) - tx, vp.sy(y) - ty)
                if (best == null || d < best.third) best = Triple(x, y, d)
            }
            return best
        }
        GKind.IMPLICIT -> {
            var x = vp.wx(tx)
            var y = vp.wy(ty)
            val h = 1e-5 / vp.sc * 100
            fun fx(a: Double, b: Double): Double { v[GVar.X] = a; v[GVar.Y] = b; return p.a.eval(v) }
            repeat(40) {
                val f0 = fx(x, y)
                val gx = (fx(x + h, y) - fx(x - h, y)) / (2 * h)
                val gy = (fx(x, y + h) - fx(x, y - h)) / (2 * h)
                val g2 = gx * gx + gy * gy
                if (!f0.isFinite() || !(g2 > 1e-30)) return@repeat
                x -= f0 * gx / g2
                y -= f0 * gy / g2
            }
            val res = fx(x, y)
            if (!res.isFinite() || abs(res) > 1e-4 || !x.isFinite() || !y.isFinite()) return null
            return Triple(x, y, hypot(vp.sx(x) - tx, vp.sy(y) - ty))
        }
    }
    @Suppress("UNREACHABLE_CODE")
    return null
}

private fun niceStep(sc: Double): Double {
    val raw = 70.0 / sc
    val p = 10.0.pow(floor(log10(raw)))
    val m = raw / p
    return p * (if (m <= 1) 1.0 else if (m <= 2) 2.0 else if (m <= 5) 5.0 else 10.0)
}

private fun DrawScope.drawGrid(vp: VP, tm: TextMeasurer, ink: Color) {
    val step = niceStep(vp.sc)
    val x0 = vp.wx(0f)
    val x1 = vp.wx(vp.w)
    val y1 = vp.wy(0f)
    val y0 = vp.wy(vp.h)
    val grid = ink.copy(alpha = 0.08f)
    val axis = ink.copy(alpha = 0.45f)
    val label = monoStyle(ink.copy(alpha = 0.5f), 9)
    val kx0 = ceil(x0 / step).toLong()
    val kx1 = floor(x1 / step).toLong()
    val ky0 = ceil(y0 / step).toLong()
    val ky1 = floor(y1 / step).toLong()
    val axisY = vp.sy(0.0).toFloat().coerceIn(4f, vp.h - 16f)
    val axisX = vp.sx(0.0).toFloat().coerceIn(4f, vp.w - 44f)
    if (kx1 - kx0 > 400 || ky1 - ky0 > 400) return
    for (k in kx0..kx1) {
        val x = vp.sx(k * step).toFloat()
        drawLine(if (k == 0L) axis else grid, Offset(x, 0f), Offset(x, vp.h), strokeWidth = if (k == 0L) 2f else 1f)
        if (k != 0L) drawText(tm, CalcFmt.num(k * step, 6), Offset(x + 3f, axisY + 2f), style = label)
    }
    for (k in ky0..ky1) {
        val y = vp.sy(k * step).toFloat()
        drawLine(if (k == 0L) axis else grid, Offset(0f, y), Offset(vp.w, y), strokeWidth = if (k == 0L) 2f else 1f)
        if (k != 0L) drawText(tm, CalcFmt.num(k * step, 6), Offset(axisX + 4f, y + 2f), style = label)
    }
    drawText(tm, "0", Offset(axisX + 4f, axisY + 2f), style = label)
}

@Composable
internal fun GraphScreen(g: GraphState) {
    val pal = LocalPalette.current
    useChartColors(pal)
    val compiled = g.eqs.map { e -> remember(e.text) { compileGraph(e.text) } }
    val plots = compiled.mapIndexedNotNull { i, c -> val p = c.first; if (p != null && g.eqs[i].visible) i to p else null }
    val used = compiled.flatMap { it.first?.uses ?: emptySet() }.filter { it >= GVar.A }.toSortedSet()
    var pts: List<GPoint> = emptyList()
    if (g.showPoints && g.w > 0 && g.scale > 0) {
        val x0 = g.cx - g.w / 2.0 / g.scale
        val x1 = g.cx + g.w / 2.0 / g.scale
        pts = Graphing.analyse(plots, g.vars(), x0, x1)
    }
    Column(Modifier.fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PlotView(g, plots, pts, Modifier.weight(1f).fillMaxWidth())
        Column(
            Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            g.eqs.forEachIndexed { i, e ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val col = lineColors[i % lineColors.size]
                        Box(Modifier.size(30.dp).clickable { e.visible = !e.visible }, contentAlignment = Alignment.Center) {
                            Box(Modifier.size(16.dp).clip(KomaCorner(6.dp)).background(if (e.visible) col else col.copy(alpha = 0.25f)))
                        }
                        Box(Modifier.weight(1f).clip(KomaCorner(14.dp)).background(surfaceColor()).padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Field(e.text, { e.text = it; g.trace = null }, "y = x^2", Modifier.fillMaxWidth())
                        }
                        if (g.eqs.size > 1) Box(Modifier.size(36.dp).clip(KomaCorner(12.dp)).background(surfaceColor(0.1f)).clickable { g.eqs.remove(e); g.trace = null }, contentAlignment = Alignment.Center) {
                            Glyph("close", pal.onGround, 16.dp, 2.2f)
                        }
                    }
                    val err = compiled[i].second
                    if (err.isNotEmpty()) BasicText(err, style = bodyStyle(Decline, 13), modifier = Modifier.padding(start = 38.dp))
                }
            }
            if (g.eqs.size < MAX_EQS) Pill("ADD EQUATION", surfaceColor(0.12f), pal.onGround, height = 36) { g.add() }
            BasicText(
                "y = x^2    x^2 + y^2 = 9    r = 1 + cos(θ)    (cos(t), sin(t))    a*sin(b*x)",
                style = monoStyle(pal.onGround.copy(alpha = 0.45f), 9), modifier = Modifier.padding(horizontal = 4.dp),
            )
            for (slot in used) {
                val k = slot - GVar.A
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText("${"abcd"[k]} = ${CalcFmt.num(g.params[k], 3)}", style = monoStyle(pal.onGround, 12), modifier = Modifier.width(88.dp))
                    MiniSlider(g.params[k], -10.0, 10.0, Modifier.weight(1f)) { g.params[k] = it; g.trace = null }
                }
            }
            Group { SwitchRow("Roots and peaks", "Mark zeros, peaks, dips and crossings", on = g.showPoints) { g.showPoints = it } }
            if (g.showPoints && pts.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().clip(KomaCorner(14.dp)).background(surfaceColor()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (pt in pts.take(14)) {
                        val col = lineColors[pt.eq % lineColors.size]
                        val name = if (pt.other >= 0) "f${pt.eq + 1} × f${pt.other + 1}" else "f${pt.eq + 1}"
                        val value = when (pt.kind) {
                            "ROOT" -> "x = ${CalcFmt.num(pt.x, 6)}"
                            else -> "(${CalcFmt.num(pt.x, 5)}, ${CalcFmt.num(pt.y, 5)})"
                        }
                        BasicText("${pt.kind}  $name  $value", style = monoStyle(col, 11))
                    }
                    if (pts.size > 14) BasicText("and ${pts.size - 14} more", style = monoStyle(pal.onGround.copy(alpha = 0.5f), 10))
                }
            }
        }
    }
}

@Composable
private fun PlotView(g: GraphState, plots: List<Pair<Int, GPlot>>, pts: List<GPoint>, modifier: Modifier) {
    val pal = LocalPalette.current
    val tm = rememberTextMeasurer()
    val cur by rememberUpdatedState(plots)
    Box(modifier.clip(KomaCorner(20.dp)).background(deepBg())) {
        Canvas(
            Modifier.fillMaxSize()
                .onSizeChanged { g.w = it.width; g.h = it.height }
                .pointerInput(Unit) {
                    detectTransformGestures { centroid, pan, zoom, _ ->
                        if (g.w == 0) return@detectTransformGestures
                        val mx = g.w / 2f
                        val my = g.h / 2f
                        g.cx -= pan.x / g.scale
                        g.cy += pan.y / g.scale
                        if (zoom != 1f) {
                            val wx = g.cx + (centroid.x - mx) / g.scale
                            val wy = g.cy - (centroid.y - my) / g.scale
                            g.scale = (g.scale * zoom).coerceIn(0.02, 1e6)
                            g.cx = wx - (centroid.x - mx) / g.scale
                            g.cy = wy + (centroid.y - my) / g.scale
                        }
                    }
                }
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = { g.reset() },
                        onTap = { at ->
                            val vp = VP(g.cx, g.cy, g.scale, g.w.toFloat(), g.h.toFloat())
                            val vars = g.vars()
                            var best: Trace? = null
                            var bestD = 56.0
                            for ((i, p) in cur) {
                                val r = nearest(p, vars, vp, at.x, at.y) ?: continue
                                if (r.third < bestD) { bestD = r.third; best = Trace(i, r.first, r.second) }
                            }
                            g.trace = best
                        },
                    )
                },
        ) {
            val vp = VP(g.cx, g.cy, g.scale, size.width, size.height)
            val vars = g.vars()
            drawGrid(vp, tm, pal.onGround)
            for ((i, p) in plots) {
                drawPath(buildPath(p, vars, vp), lineColors[i % lineColors.size], style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
            for (pt in pts) {
                val c = Offset(vp.sx(pt.x).toFloat(), vp.sy(pt.y).toFloat())
                drawCircle(pal.ground, 5.dp.toPx(), c)
                drawCircle(if (pt.kind == "CROSS") pal.onGround else lineColors[pt.eq % lineColors.size], 3.5.dp.toPx(), c)
            }
            g.trace?.let { t ->
                val c = Offset(vp.sx(t.x).toFloat(), vp.sy(t.y).toFloat())
                val col = lineColors[t.eq % lineColors.size]
                drawLine(col.copy(alpha = 0.35f), Offset(c.x, 0f), Offset(c.x, size.height), strokeWidth = 1f)
                drawLine(col.copy(alpha = 0.35f), Offset(0f, c.y), Offset(size.width, c.y), strokeWidth = 1f)
                drawCircle(pal.ground, 8.dp.toPx(), c)
                drawCircle(col, 6.dp.toPx(), c)
            }
        }
        g.trace?.let { t ->
            Box(Modifier.align(Alignment.TopStart).padding(10.dp).clip(KomaCorner(12.dp)).background(surfaceColor(0.2f)).padding(horizontal = 10.dp, vertical = 6.dp)) {
                BasicText("f${t.eq + 1}   x = ${CalcFmt.num(t.x, 6)}   y = ${CalcFmt.num(t.y, 6)}", style = monoStyle(lineColors[t.eq % lineColors.size], 11, bold = true))
            }
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PlotBtn("+") { g.zoom(1.5) }
            PlotBtn("−") { g.zoom(1 / 1.5) }
            PlotBtn("⌂") { g.reset() }
        }
    }
}

@Composable
private fun PlotBtn(text: String, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Box(Modifier.size(38.dp).clip(KomaCorner(12.dp)).background(surfaceColor(0.18f)).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        BasicText(text, style = bodyStyle(pal.onGround, 20, medium = true))
    }
}

@Composable
private fun MiniSlider(value: Double, min: Double, max: Double, modifier: Modifier, onChange: (Double) -> Unit) {
    val pal = LocalPalette.current
    var w by remember { mutableIntStateOf(1) }
    fun set(x: Float) {
        val f = (x / w).coerceIn(0f, 1f)
        onChange(Math.round((min + f * (max - min)) * 10) / 10.0)
    }
    val frac = ((value - min) / (max - min)).toFloat().coerceIn(0f, 1f)
    Canvas(
        modifier.height(36.dp)
            .onSizeChanged { w = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) { detectTapGestures { set(it.x) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { change, _ -> change.consume(); set(change.position.x) } },
    ) {
        val cy = size.height / 2
        drawLine(pal.onGround.copy(alpha = 0.15f), Offset(0f, cy), Offset(size.width, cy), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
        drawLine(pal.tiles[0], Offset(0f, cy), Offset(size.width * frac, cy), strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
        drawCircle(pal.tiles[0], 10.dp.toPx(), Offset(size.width * frac, cy))
    }
}
