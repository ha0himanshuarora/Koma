package app.koma.launcher.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.BarsChart
import app.koma.launcher.data.BoxChart
import app.koma.launcher.data.CalcFmt
import app.koma.launcher.data.Chart
import app.koma.launcher.data.ClusterChart
import app.koma.launcher.data.CurveChart
import app.koma.launcher.data.DNode
import app.koma.launcher.data.DendroChart
import app.koma.launcher.data.DrawChart
import app.koma.launcher.data.FramesChart
import app.koma.launcher.data.GVar
import app.koma.launcher.data.Handle
import app.koma.launcher.data.DotChart
import app.koma.launcher.data.LinesChart
import app.koma.launcher.data.NetChart
import app.koma.launcher.data.PieChart
import app.koma.launcher.data.Prim
import app.koma.launcher.data.ScatterChart
import app.koma.launcher.data.StemChart
import app.koma.launcher.data.VennChart
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private class Plot(val l: Float, val t: Float, val r: Float, val b: Float) {
    val w: Float get() = r - l
    val h: Float get() = b - t
}

/** Where the chart last drawn put its axes, so a touch can be turned back into a value. */
private class AxisMap {
    var ok = false
    private var l = 0f
    private var t = 0f
    private var w = 1f
    private var h = 1f
    private var xlo = 0.0
    private var xhi = 1.0
    private var ylo = 0.0
    private var yhi = 1.0

    fun set(p: Plot, xlo: Double, xhi: Double, ylo: Double, yhi: Double) {
        ok = true; l = p.l; t = p.t; w = p.w; h = p.h
        this.xlo = xlo; this.xhi = xhi; this.ylo = ylo; this.yhi = yhi
    }

    fun snapshot(): DoubleArray = doubleArrayOf(l.toDouble(), t.toDouble(), w.toDouble(), h.toDouble(), xlo, xhi, ylo, yhi)

    fun restore(s: DoubleArray) {
        ok = true; l = s[0].toFloat(); t = s[1].toFloat(); w = s[2].toFloat(); h = s[3].toFloat()
        xlo = s[4]; xhi = s[5]; ylo = s[6]; yhi = s[7]
    }

    fun px(x: Double): Float = l + ((x - xlo) / (xhi - xlo)).toFloat() * w
    fun py(y: Double): Float = t + h - ((y - ylo) / (yhi - ylo)).toFloat() * h
    fun x(px: Float): Double = xlo + (px - l) / w * (xhi - xlo)
    fun y(py: Float): Double = ylo + (t + h - py) / h * (yhi - ylo)
}

/** A range widened to round numbers, and the step between ticks. */
private fun niceAxis(lo0: Double, hi0: Double): Triple<Double, Double, Double> {
    var lo = lo0
    var hi = hi0
    if (hi - lo < 1e-12) { hi = lo + 1; lo -= 0.0 }
    val raw = (hi - lo) / 5
    val p = 10.0.pow(floor(log10(raw)))
    val m = raw / p
    val step = p * (if (m <= 1) 1.0 else if (m <= 2) 2.0 else if (m <= 5) 5.0 else 10.0)
    return Triple(floor(lo / step + 1e-9) * step, ceil(hi / step - 1e-9) * step, step)
}

private fun tick(v: Double): String = CalcFmt.num(v, 5)

@Composable
internal fun ChartCard(chart: Chart, handles: List<Handle> = emptyList(), onDrag: ((Int, Double, Double) -> Unit)? = null) {
    useChartColors(LocalPalette.current)
    if (chart is FramesChart) { FramesView(chart, handles, onDrag); return }
    val h = when (chart) {
        is PieChart -> 300
        is BoxChart -> 110 + 56 * chart.names.size
        is DotChart -> 120 + 80 * chart.names.size
        is StemChart -> 84 + 22 * chart.stems.size + (if (chart.title.isEmpty()) 0 else 20)
        is NetChart -> 340
        is ClusterChart, is DendroChart, is VennChart, is DrawChart -> 300
        is CurveChart -> 280
        else -> 260
    }
    Box(Modifier.fillMaxWidth().height(h.dp).clip(KomaCorner(22.dp)).background(surfaceColor())) {
        if (chart is NetChart) NetView(chart) else PlotCanvas(chart, handles, onDrag)
    }
}

@Composable
private fun PlotCanvas(chart: Chart, handles: List<Handle>, onDrag: ((Int, Double, Double) -> Unit)?) {
    val pal = LocalPalette.current
    val tm = rememberTextMeasurer()
    val ink = pal.onGround
    val label = monoStyle(ink.copy(alpha = 0.55f), 9)
    val map = remember { AxisMap() }
    val grips by rememberUpdatedState(handles)
    val move by rememberUpdatedState(onDrag)
    var grabbed by remember { mutableIntStateOf(-1) }
    // A drawing keeps its scale while one of its points is held, so the shape grows under the finger instead of refitting.
    var frozen by remember { mutableStateOf<DoubleArray?>(null) }
    Canvas(
        Modifier.fillMaxSize().padding(14.dp).pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val cb = move
                if (cb == null || !map.ok) return@awaitEachGesture
                var hit = -1
                var best = 26.dp.toPx()
                for ((i, h) in grips.withIndex()) {
                    val d = hypot(map.px(h.x) - down.position.x, map.py(h.y) - down.position.y)
                    if (d < best) { best = d; hit = i }
                }
                if (hit < 0) return@awaitEachGesture
                down.consume()
                frozen = map.snapshot()
                grabbed = hit
                // Keep the spot that was touched under the finger, in value terms.
                val dx = map.x(down.position.x) - grips[hit].x
                val dy = map.y(down.position.y) - grips[hit].y
                drag(down.id) { ch ->
                    val h = grips.getOrNull(hit) ?: return@drag
                    val x = if (h.move and 1 != 0) map.x(ch.position.x) - dx else h.x
                    val y = if (h.move and 2 != 0) map.y(ch.position.y) - dy else h.y
                    cb(hit, x, y)
                    ch.consume()
                }
                grabbed = -1
                frozen = null
            }
        },
    ) {
        val plot = Plot(46.dp.toPx(), 8.dp.toPx(), size.width - 6.dp.toPx(), size.height - 24.dp.toPx())
        map.ok = false
        when (chart) {
            is BarsChart -> drawBars(chart, plot, tm, ink, pal.tiles[0], label, map)
            is LinesChart -> drawLines(chart, plot, tm, ink, pal.tiles[0], label, map)
            is PieChart -> drawPie(chart, tm, ink, label)
            is ScatterChart -> drawScatter(chart, plot, tm, ink, pal.tiles[0], label, map)
            is BoxChart -> drawBoxes(chart, plot, tm, ink, label)
            is DotChart -> drawDots(chart, plot, tm, ink, label)
            is StemChart -> drawStem(chart, tm, ink)
            is CurveChart -> drawCurve(chart, plot, tm, ink, label, map)
            is ClusterChart -> drawClusters(chart, plot, tm, ink, label, map)
            is DendroChart -> drawDendro(chart, plot, tm, ink, label)
            is VennChart -> drawVenn(chart, tm, ink)
            is DrawChart -> drawSketch(chart, tm, ink, handles.isNotEmpty(), if (grabbed >= 0) frozen else null, map)
            else -> Unit
        }
        if (map.ok) drawGrips(handles, map, if (chart is DrawChart) Plot(0f, 0f, size.width, size.height) else plot, chart is CurveChart, grabbed, ink)
    }
}

/** The grab points of a draggable chart. Sideways handles on a curve also get a line down to the axis. */
private fun DrawScope.drawGrips(handles: List<Handle>, m: AxisMap, p: Plot, guide: Boolean, grabbed: Int, ink: Color) {
    val many = handles.size > 24
    for ((i, h) in handles.withIndex()) {
        val o = Offset(m.px(h.x), m.py(h.y))
        if (o.x < p.l - 2 || o.x > p.r + 2 || o.y < p.t - 2 || o.y > p.b + 2) continue
        val on = i == grabbed
        if (guide && h.move == 1) drawLine(ink.copy(alpha = 0.5f), Offset(o.x, m.py(0.0).coerceIn(p.t, p.b)), o, strokeWidth = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
        if (many && !on) {
            val s = 15.dp.toPx()
            drawRoundRect(ink.copy(alpha = 0.55f), Offset(o.x - s / 2, o.y - s / 2), Size(s, s), CornerRadius(5.dp.toPx()), style = Stroke(1.5.dp.toPx()))
            continue
        }
        val s = (if (on) 22.dp else 16.dp).toPx()
        val rim = 2.dp.toPx()
        drawRoundRect(Color.White, Offset(o.x - s / 2 - rim, o.y - s / 2 - rim), Size(s + 2 * rim, s + 2 * rim), CornerRadius(8.dp.toPx()))
        drawRoundRect(lineColors[1], Offset(o.x - s / 2, o.y - s / 2), Size(s, s), CornerRadius(6.dp.toPx()), style = if (on) Fill else Stroke(3.dp.toPx()))
    }
}

private fun DrawScope.text(tm: TextMeasurer, s: String, x: Float, y: Float, style: TextStyle, alignRight: Boolean = false, centre: Boolean = false) {
    val w = tm.measure(s, style).size.width
    val px = if (alignRight) x - w else if (centre) x - w / 2f else x
    drawText(tm, s, Offset(px, y), style = style)
}

private fun DrawScope.yAxis(p: Plot, lo: Double, hi: Double, step: Double, tm: TextMeasurer, ink: Color, style: TextStyle) {
    var v = lo
    var guard = 0
    while (v <= hi + step * 1e-6 && guard++ < 40) {
        val y = p.b - ((v - lo) / (hi - lo)).toFloat() * p.h
        drawLine(ink.copy(alpha = if (abs(v) < step * 1e-6) 0.4f else 0.08f), Offset(p.l, y), Offset(p.r, y), strokeWidth = if (abs(v) < step * 1e-6) 2f else 1f)
        text(tm, tick(v), p.l - 6.dp.toPx(), y - 6.dp.toPx(), style, alignRight = true)
        v += step
    }
}

private fun DrawScope.xAxis(p: Plot, lo: Double, hi: Double, step: Double, tm: TextMeasurer, ink: Color, style: TextStyle) {
    var v = lo
    var guard = 0
    while (v <= hi + step * 1e-6 && guard++ < 40) {
        val x = p.l + ((v - lo) / (hi - lo)).toFloat() * p.w
        drawLine(ink.copy(alpha = 0.08f), Offset(x, p.t), Offset(x, p.b), strokeWidth = 1f)
        text(tm, tick(v), x, p.b + 5.dp.toPx(), style, centre = true)
        v += step
    }
}

private fun DrawScope.drawBars(c: BarsChart, p: Plot, tm: TextMeasurer, ink: Color, col: Color, style: TextStyle, m: AxisMap) {
    val (lo, hi, step) = niceAxis(min(0.0, c.values.min()), max(0.0, c.values.max()))
    yAxis(p, lo, hi, step, tm, ink, style)
    val n = c.values.size
    m.set(p, 0.0, n.toDouble(), lo, hi)
    val slot = p.w / n
    val y0 = p.b - ((0 - lo) / (hi - lo)).toFloat() * p.h
    for (i in 0 until n) {
        val y = p.b - ((c.values[i] - lo) / (hi - lo)).toFloat() * p.h
        val bw = if (c.touching) slot - 1.5f else slot * 0.66f
        val x = p.l + i * slot + (slot - bw) / 2
        val barCol = when (c.marks.getOrElse(i) { 0 }) { 0 -> col; 1 -> lineColors[3]; 2 -> lineColors[1]; 3 -> lineColors[2]; else -> lineColors[4] }
        drawRoundRect(barCol, Offset(x, min(y, y0)), Size(bw, abs(y0 - y).coerceAtLeast(1f)), CornerRadius(if (c.touching) 2f else 8f))
        if (n <= 16 && abs(c.values[i]) > (hi - lo) * 0.004) text(tm, tick(c.values[i]), x + bw / 2, (if (c.values[i] >= 0) y - 14.dp.toPx() else y + 2.dp.toPx()), style, centre = true)
        if (!c.touching) {
            val every = ceil(n / 7.0).toInt()
            if (i % every == 0) text(tm, c.labels[i].take(8), p.l + i * slot + slot / 2, p.b + 5.dp.toPx(), style, centre = true)
        }
    }
    if (c.touching && c.edges.isNotEmpty()) {
        val every = ceil(c.edges.size / 8.0).toInt()
        for ((i, e) in c.edges.withIndex()) if (i % every == 0) text(tm, e, p.l + i * slot, p.b + 5.dp.toPx(), style, centre = true)
    }
}

private fun DrawScope.drawLines(c: LinesChart, p: Plot, tm: TextMeasurer, ink: Color, col: Color, style: TextStyle, m: AxisMap) {
    val (ylo, yhi, ystep) = niceAxis(min(0.0, c.ys.min()), max(0.0, c.ys.max()))
    yAxis(p, ylo, yhi, ystep, tm, ink, style)
    val n = c.xs.size
    val xlo: Double
    val xhi: Double
    if (c.xLabels.isNotEmpty()) {
        xlo = -0.5; xhi = n - 0.5
        val every = ceil(n / 7.0).toInt()
        for (i in 0 until n) if (i % every == 0) text(tm, c.xLabels[i].take(8), p.l + ((i - xlo) / (xhi - xlo)).toFloat() * p.w, p.b + 5.dp.toPx(), style, centre = true)
    } else {
        val (a, b, s) = niceAxis(c.xs.min(), c.xs.max())
        xlo = a; xhi = b
        xAxis(p, a, b, s, tm, ink, style)
    }
    m.set(p, xlo, xhi, ylo, yhi)
    val path = Path()
    for (i in 0 until n) {
        val x = p.l + ((c.xs[i] - xlo) / (xhi - xlo)).toFloat() * p.w
        val y = p.b - ((c.ys[i] - ylo) / (yhi - ylo)).toFloat() * p.h
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    drawPath(path, col, style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    for (i in 0 until n) {
        val x = p.l + ((c.xs[i] - xlo) / (xhi - xlo)).toFloat() * p.w
        val y = p.b - ((c.ys[i] - ylo) / (yhi - ylo)).toFloat() * p.h
        drawRoundRect(col, Offset(x - 4.dp.toPx(), y - 4.dp.toPx()), Size(8.dp.toPx(), 8.dp.toPx()), CornerRadius(3.dp.toPx()))
    }
}

private fun DrawScope.drawPie(c: PieChart, tm: TextMeasurer, ink: Color, style: TextStyle) {
    val total = c.values.sum()
    val d = min(size.height, size.width * 0.55f)
    val r = d / 2
    val cx = r
    val cy = size.height / 2
    var a = -90f
    for (i in c.values.indices) {
        val sweep = (c.values[i] / total * 360).toFloat()
        drawArc(lineColors[i % lineColors.size], a, sweep, true, Offset(cx - r, cy - r), Size(d, d))
        a += sweep
    }
    val rows = min(c.values.size, 9)
    val lx = d + 18.dp.toPx()
    val gap = min(22.dp.toPx(), size.height / rows)
    var y = cy - gap * rows / 2
    for (i in 0 until rows) {
        drawRoundRect(lineColors[i % lineColors.size], Offset(lx, y + 3.dp.toPx()), Size(10.dp.toPx(), 10.dp.toPx()), CornerRadius(3.dp.toPx()))
        text(tm, c.labels[i].take(10) + "  " + CalcFmt.num(c.values[i] / total * 100, 3) + "%", lx + 16.dp.toPx(), y + 2.dp.toPx(), monoStyle(ink, 10))
        y += gap
    }
    if (c.values.size > rows) text(tm, "and ${c.values.size - rows} more", lx + 16.dp.toPx(), y + 2.dp.toPx(), style)
}

private fun DrawScope.drawScatter(c: ScatterChart, p: Plot, tm: TextMeasurer, ink: Color, col: Color, style: TextStyle, m: AxisMap) {
    val (xlo, xhi, xstep) = niceAxis(c.xs.min(), c.xs.max())
    val dlo = c.ys.min()
    val dhi = c.ys.max()
    val span = max(dhi - dlo, 1e-9)
    val curveY = c.curve?.let { fn -> (0..120).map { fn(xlo + (xhi - xlo) * it / 120).coerceIn(dlo - 2 * span, dhi + 2 * span) } }?.filter { it.isFinite() } ?: emptyList()
    val (ylo, yhi, ystep) = niceAxis(min(dlo, curveY.minOrNull() ?: dlo), max(dhi, curveY.maxOrNull() ?: dhi))
    yAxis(p, ylo, yhi, ystep, tm, ink, style)
    xAxis(p, xlo, xhi, xstep, tm, ink, style)
    m.set(p, xlo, xhi, ylo, yhi)
    fun sx(x: Double) = p.l + ((x - xlo) / (xhi - xlo)).toFloat() * p.w
    fun sy(y: Double) = p.b - ((y - ylo) / (yhi - ylo)).toFloat() * p.h
    val curve = c.curve
    if (curve != null) {
        val path = Path()
        var pen = false
        for (k in 0..120) {
            val x = xlo + (xhi - xlo) * k / 120
            val y = curve(x)
            if (!y.isFinite() || y < ylo - (yhi - ylo) * 2 || y > yhi + (yhi - ylo) * 2) { pen = false; continue }
            if (pen) path.lineTo(sx(x), sy(y)) else path.moveTo(sx(x), sy(y))
            pen = true
        }
        drawPath(path, lineColors[1], style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    } else if (c.slope != null && c.intercept != null) {
        drawLine(lineColors[1], Offset(sx(xlo), sy(c.slope * xlo + c.intercept)), Offset(sx(xhi), sy(c.slope * xhi + c.intercept)), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
    }
    for (i in c.xs.indices) drawRoundRect(col, Offset(sx(c.xs[i]) - 4.5.dp.toPx(), sy(c.ys[i]) - 4.5.dp.toPx()), Size(9.dp.toPx(), 9.dp.toPx()), CornerRadius(3.dp.toPx()))
}

private fun DrawScope.drawBoxes(c: BoxChart, p: Plot, tm: TextMeasurer, ink: Color, style: TextStyle) {
    val all = c.stats.flatMap { listOf(it.min, it.max) }
    val (lo, hi, step) = niceAxis(all.min(), all.max())
    xAxis(p, lo, hi, step, tm, ink, style)
    fun sx(x: Double) = p.l + ((x - lo) / (hi - lo)).toFloat() * p.w
    val rowH = p.h / c.stats.size
    for ((i, b) in c.stats.withIndex()) {
        val col = lineColors[i % lineColors.size]
        val cy = p.t + rowH * i + rowH / 2
        val bh = min(rowH * 0.5f, 36.dp.toPx())
        drawLine(col, Offset(sx(b.whiskerLo), cy), Offset(sx(b.q1), cy), strokeWidth = 2.dp.toPx())
        drawLine(col, Offset(sx(b.q3), cy), Offset(sx(b.whiskerHi), cy), strokeWidth = 2.dp.toPx())
        drawLine(col, Offset(sx(b.whiskerLo), cy - bh / 4), Offset(sx(b.whiskerLo), cy + bh / 4), strokeWidth = 2.dp.toPx())
        drawLine(col, Offset(sx(b.whiskerHi), cy - bh / 4), Offset(sx(b.whiskerHi), cy + bh / 4), strokeWidth = 2.dp.toPx())
        drawRoundRect(col.copy(alpha = 0.35f), Offset(sx(b.q1), cy - bh / 2), Size(max(sx(b.q3) - sx(b.q1), 2f), bh), CornerRadius(8f))
        drawRoundRect(col, Offset(sx(b.q1), cy - bh / 2), Size(max(sx(b.q3) - sx(b.q1), 2f), bh), CornerRadius(8f), style = Stroke(2.dp.toPx()))
        drawLine(col, Offset(sx(b.median), cy - bh / 2), Offset(sx(b.median), cy + bh / 2), strokeWidth = 3.dp.toPx())
        for (o in b.outliers) drawRoundRect(col, Offset(sx(o) - 3.dp.toPx(), cy - 3.dp.toPx()), Size(6.dp.toPx(), 6.dp.toPx()), CornerRadius(2.dp.toPx()))
        if (c.names.size > 1) text(tm, c.names[i].take(12), p.l + 4.dp.toPx(), cy - bh / 2 - 14.dp.toPx(), monoStyle(col, 10, bold = true))
    }
}

private fun DrawScope.drawDots(c: DotChart, p: Plot, tm: TextMeasurer, ink: Color, style: TextStyle) {
    val all = c.groups.flatten()
    val (lo, hi, step) = niceAxis(all.min(), all.max())
    xAxis(p, lo, hi, step, tm, ink, style)
    val rowH = p.h / c.groups.size
    val gap = 2.dp.toPx()
    for ((g, values) in c.groups.withIndex()) {
        val col = lineColors[g % lineColors.size]
        val base = p.t + rowH * (g + 1)
        val room = rowH - (if (c.groups.size > 1) 18.dp.toPx() else 4.dp.toPx())
        // Dots sit at their true place on the line and stack when they would overlap. Shrink them if a stack would not fit.
        var d = 9.dp.toPx()
        var placed: List<Pair<Float, Int>> = emptyList()
        while (true) {
            val last = ArrayList<Float>()
            val out = ArrayList<Pair<Float, Int>>()
            for (v in values.sorted()) {
                val x = p.l + ((v - lo) / (hi - lo)).toFloat() * p.w
                var k = last.indexOfFirst { x - it >= d + gap }
                if (k < 0) { last.add(x); k = last.size - 1 } else last[k] = x
                out.add(x to k)
            }
            placed = out
            val levels = (out.maxOfOrNull { it.second } ?: 0) + 1
            if (levels * (d + gap) <= room || d <= 4.dp.toPx()) break
            d -= 1.dp.toPx()
        }
        drawLine(ink.copy(alpha = 0.25f), Offset(p.l, base), Offset(p.r, base), strokeWidth = 1.dp.toPx())
        for ((x, k) in placed) {
            val y = base - d / 2 - 1.dp.toPx() - k * (d + gap)
            drawRoundRect(col, Offset(x - d / 2, y - d / 2), Size(d, d), CornerRadius(d / 3))
        }
        if (c.groups.size > 1) text(tm, c.names[g].take(12), p.l + 4.dp.toPx(), p.t + rowH * g + 2.dp.toPx(), monoStyle(col, 10, bold = true))
    }
}

private fun DrawScope.drawStem(c: StemChart, tm: TextMeasurer, ink: Color) {
    val mono = monoStyle(ink, 13)
    val leafStyle = monoStyle(lineColors[0], 13, bold = true)
    val row = 22.dp.toPx()
    var y = 4.dp.toPx()
    if (c.title.isNotEmpty()) { text(tm, c.title.take(16), 0f, y, monoStyle(lineColors[0], 11, bold = true)); y += 20.dp.toPx() }
    val stemW = c.stems.maxOf { tm.measure(it, mono).size.width }
    val split = stemW + 10.dp.toPx()
    val cw = tm.measure("0 ", leafStyle).size.width / 2f
    val room = max(1, ((size.width - split - 14.dp.toPx()) / cw).toInt())
    drawLine(ink.copy(alpha = 0.4f), Offset(split, y), Offset(split, y + row * c.stems.size), strokeWidth = 1.5.dp.toPx())
    for (i in c.stems.indices) {
        text(tm, c.stems[i], split - 8.dp.toPx(), y + i * row, mono, alignRight = true)
        val l = c.leaves[i]
        if (l.isNotEmpty()) text(tm, if (l.length > room) l.take(room - 1) + "…" else l, split + 10.dp.toPx(), y + i * row, leafStyle)
    }
    text(tm, "KEY  " + c.key.uppercase(), 0f, y + row * c.stems.size + 10.dp.toPx(), monoStyle(ink.copy(alpha = 0.55f), 10))
}

// ---- networks -----------------------------------------------------------------------------------

/** Spreads the nodes with springs between neighbours and a push between every pair. Positions run from 0 to 1. */
private fun layoutNet(c: NetChart): List<Offset> {
    val n = c.nodes.size
    c.fixed?.let { fx ->
        val x0 = fx.minOf { it[0] }
        val x1 = fx.maxOf { it[0] }
        val y0 = fx.minOf { it[1] }
        val y1 = fx.maxOf { it[1] }
        return fx.map { Offset(((it[0] - x0) / max(x1 - x0, 1e-6)).toFloat(), (1 - (it[1] - y0) / max(y1 - y0, 1e-6)).toFloat()) }
    }
    if (n == 1) return listOf(Offset(0.5f, 0.5f))
    val px = DoubleArray(n) { 0.5 + 0.4 * cos(2 * PI * it / n) }
    val py = DoubleArray(n) { 0.5 + 0.4 * sin(2 * PI * it / n) }
    val k = 0.9 * sqrt(1.0 / n)
    var temp = 0.1
    repeat(220) {
        val dx = DoubleArray(n)
        val dy = DoubleArray(n)
        for (i in 0 until n) for (j in i + 1 until n) {
            var vx = px[i] - px[j]
            var vy = py[i] - py[j]
            var d = hypot(vx, vy)
            if (d < 1e-4) { vx = 1e-3 * (i + 1); vy = 1e-3 * (j + 1); d = hypot(vx, vy) }
            val f = k * k / d
            dx[i] += vx / d * f; dy[i] += vy / d * f
            dx[j] -= vx / d * f; dy[j] -= vy / d * f
        }
        for (e in c.edges) {
            if (e.a == e.b) continue
            val vx = px[e.a] - px[e.b]
            val vy = py[e.a] - py[e.b]
            val d = hypot(vx, vy).coerceAtLeast(1e-4)
            val f = d * d / k
            dx[e.a] -= vx / d * f; dy[e.a] -= vy / d * f
            dx[e.b] += vx / d * f; dy[e.b] += vy / d * f
        }
        for (i in 0 until n) {
            val d = hypot(dx[i], dy[i]).coerceAtLeast(1e-9)
            val m = min(d, temp)
            px[i] += dx[i] / d * m; py[i] += dy[i] / d * m
        }
        temp *= 0.97
    }
    val x0 = px.min(); val x1 = px.max(); val y0 = py.min(); val y1 = py.max()
    return List(n) { Offset(((px[it] - x0) / max(x1 - x0, 1e-6)).toFloat(), ((py[it] - y0) / max(y1 - y0, 1e-6)).toFloat()) }
}

@Composable
private fun NetView(c: NetChart) {
    val pal = LocalPalette.current
    val tm = rememberTextMeasurer()
    val pos = remember(c.key) { mutableStateListOf<Offset>().also { it.addAll(layoutNet(c)) } }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val ink = pal.onGround
    Canvas(
        Modifier.fillMaxSize()
            .onSizeChanged { box = it }
            .pointerInput(c) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val pad = 30.dp.toPx()
                    val aw = size.width - 2 * pad
                    val ah = size.height - 2 * pad
                    var hit = -1
                    var best = 28.dp.toPx()
                    for (i in pos.indices) {
                        val d = hypot(pad + pos[i].x * aw - down.position.x, pad + pos[i].y * ah - down.position.y)
                        if (d < best) { best = d; hit = i }
                    }
                    if (hit < 0) return@awaitEachGesture
                    down.consume()
                    drag(down.id) { ch ->
                        val d = ch.positionChange()
                        pos[hit] = Offset((pos[hit].x + d.x / aw).coerceIn(0f, 1f), (pos[hit].y + d.y / ah).coerceIn(0f, 1f))
                        ch.consume()
                    }
                }
            },
    ) {
        if (box.width == 0) return@Canvas
        val pad = 30.dp.toPx()
        val aw = size.width - 2 * pad
        val ah = size.height - 2 * pad
        fun at(i: Int) = Offset(pad + pos[i].x * aw, pad + pos[i].y * ah)
        val r = 16.dp.toPx()
        val mark = pal.tiles[0]
        val groups = HashMap<String, MutableList<Int>>()
        for ((i, e) in c.edges.withIndex()) groups.getOrPut("${min(e.a, e.b)}-${max(e.a, e.b)}") { ArrayList() }.add(i)
        val labelStyle = monoStyle(ink, 10, bold = true)
        for ((i, e) in c.edges.withIndex()) {
            val on = i in c.markedEdges
            val act = i in c.activeEdges
            val col = if (act) lineColors[3] else if (on) mark else ink.copy(alpha = 0.4f)
            val sw = if (on || act) 4.dp.toPx() else 2.dp.toPx()
            val p0 = at(e.a)
            val p1 = at(e.b)
            var labelAt: Offset
            if (e.a == e.b) {
                val ctr = Offset(p0.x, p0.y - r - 9.dp.toPx())
                drawCircle(col, 10.dp.toPx(), ctr, style = Stroke(sw))
                labelAt = Offset(ctr.x, ctr.y - 18.dp.toPx())
            } else {
                val grp = groups.getValue("${min(e.a, e.b)}-${max(e.a, e.b)}")
                val k = grp.indexOf(i)
                val off = (k - (grp.size - 1) / 2f) * 22.dp.toPx() * (if (e.a < e.b) 1f else -1f)
                val mid = Offset((p0.x + p1.x) / 2, (p0.y + p1.y) / 2)
                val dl = hypot(p1.x - p0.x, p1.y - p0.y).coerceAtLeast(1f)
                val nx = -(p1.y - p0.y) / dl
                val ny = (p1.x - p0.x) / dl
                val ctrl = Offset(mid.x + nx * off * 2, mid.y + ny * off * 2)
                val d0 = Offset(ctrl.x - p0.x, ctrl.y - p0.y).let { val l = hypot(it.x, it.y).coerceAtLeast(1f); Offset(it.x / l, it.y / l) }
                val d1 = Offset(p1.x - ctrl.x, p1.y - ctrl.y).let { val l = hypot(it.x, it.y).coerceAtLeast(1f); Offset(it.x / l, it.y / l) }
                val s = Offset(p0.x + d0.x * r, p0.y + d0.y * r)
                val t = Offset(p1.x - d1.x * r, p1.y - d1.y * r)
                val path = Path()
                path.moveTo(s.x, s.y)
                path.quadraticTo(ctrl.x, ctrl.y, t.x, t.y)
                drawPath(path, col, style = Stroke(sw, cap = StrokeCap.Round))
                if (e.directed) {
                    val ah2 = 11.dp.toPx()
                    val pn = Offset(-d1.y, d1.x)
                    val tri = Path()
                    tri.moveTo(t.x, t.y)
                    tri.lineTo(t.x - d1.x * ah2 + pn.x * ah2 * 0.45f, t.y - d1.y * ah2 + pn.y * ah2 * 0.45f)
                    tri.lineTo(t.x - d1.x * ah2 - pn.x * ah2 * 0.45f, t.y - d1.y * ah2 - pn.y * ah2 * 0.45f)
                    tri.close()
                    drawPath(tri, col)
                }
                labelAt = Offset(0.25f * s.x + 0.5f * ctrl.x + 0.25f * t.x, 0.25f * s.y + 0.5f * ctrl.y + 0.25f * t.y)
            }
            if (e.weight != null) {
                val s = CalcFmt.num(e.weight, 4)
                val m = tm.measure(s, labelStyle).size
                drawRoundRect(pal.ground, Offset(labelAt.x - m.width / 2f - 4.dp.toPx(), labelAt.y - m.height / 2f - 2.dp.toPx()), Size(m.width + 8.dp.toPx(), m.height + 4.dp.toPx()), CornerRadius(6.dp.toPx()))
                drawText(tm, s, Offset(labelAt.x - m.width / 2f, labelAt.y - m.height / 2f), style = labelStyle)
            }
        }
        for (i in c.nodes.indices) {
            val ctr = at(i)
            val state = c.nodeState.getOrElse(i) { 0 }
            val colorIdx = c.nodeColors.getOrElse(i) { -1 }
            val on = i in c.markedNodes || state == 1
            val fill = when {
                colorIdx >= 0 -> lineColors[colorIdx % lineColors.size]
                on -> mark
                state == 2 -> mark.copy(alpha = 0.4f)
                else -> pal.ground
            }
            val strong = colorIdx >= 0 || on
            val corner = CornerRadius(r * 0.6f)
            drawRoundRect(pal.ground, Offset(ctr.x - r, ctr.y - r), Size(2 * r, 2 * r), corner)
            drawRoundRect(fill, Offset(ctr.x - r, ctr.y - r), Size(2 * r, 2 * r), corner)
            drawRoundRect(if (state == 3) mark else if (strong) fill else ink.copy(alpha = 0.5f), Offset(ctr.x - r, ctr.y - r), Size(2 * r, 2 * r), corner, style = Stroke(if (state == 3) 4.dp.toPx() else 2.dp.toPx()))
            val st = monoStyle(if (strong) pal.ink else ink, 11, bold = true)
            val name = c.nodes[i].take(4)
            val m = tm.measure(name, st).size
            drawText(tm, name, Offset(ctr.x - m.width / 2f, ctr.y - m.height / 2f), style = st)
            val note = c.nodeNotes.getOrElse(i) { "" }
            if (note.isNotEmpty()) {
                val ns = monoStyle(ink, 9, bold = true)
                val nm = tm.measure(note, ns).size
                drawText(tm, note, Offset(ctr.x - nm.width / 2f, ctr.y + r + 2.dp.toPx()), style = ns)
            }
        }
    }
}

// ---- player and the newer charts ----------------------------------------------------------------

@Composable
private fun FramesView(c: FramesChart, handles: List<Handle>, onDrag: ((Int, Double, Double) -> Unit)?) {
    val pal = LocalPalette.current
    var idx by remember(c.frames.size) { mutableIntStateOf(0) }
    var playing by remember(c.frames.size) { mutableStateOf(false) }
    val last = c.frames.size - 1
    LaunchedEffect(playing) {
        while (playing && idx < last) { delay(900); idx++ }
        playing = false
    }
    val at = idx.coerceIn(0, last)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ChartCard(c.frames[at], handles, onDrag)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable
            fun Btn(text: String, weight: Float, on: Boolean = false, onClick: () -> Unit) {
                Box(
                    Modifier.weight(weight).height(44.dp).clip(KomaCorner(14.dp)).background(if (on) pal.tiles[0] else surfaceColor(0.12f)).clickable(onClick = onClick),
                    contentAlignment = androidx.compose.ui.Alignment.Center,
                ) { BasicText(text, style = monoStyle(if (on) pal.ink else pal.onGround, 11, bold = true)) }
            }
            Btn("BACK", 1f) { playing = false; idx = maxOf(0, at - 1) }
            Btn(if (playing) "PAUSE" else "PLAY", 1.4f, true) { if (playing) playing = false else { if (at >= last) idx = 0; playing = true } }
            Btn("NEXT", 1f) { playing = false; idx = minOf(last, at + 1) }
        }
        Column(Modifier.fillMaxWidth().clip(KomaCorner(18.dp)).background(surfaceColor()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            BasicText("STEP ${at + 1} OF ${last + 1}", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 9, bold = true))
            BasicText(c.notes[at], style = bodyStyle(pal.onGround, 15))
        }
    }
}

private fun DrawScope.drawCurve(c: CurveChart, p: Plot, tm: TextMeasurer, ink: Color, style: TextStyle, m: AxisMap) {
    val v = DoubleArray(GVar.COUNT)
    val n = 240
    val xs = (0..n).map { c.xlo + (c.xhi - c.xlo) * it / n }
    val ys = xs.map { v[GVar.X] = it; c.f.eval(v) }
    val all = ArrayList<Double>()
    all.add(0.0)
    all.addAll(ys.filter { it.isFinite() && abs(it) < 1e4 })
    for (q in c.points) all.add(q[1])
    for (q in c.segs) { all.add(q[1]); all.add(q[3]) }
    for (q in c.quads) { all.add(q[2]); all.add(q[3]) }
    val (ylo, yhi, ystep) = niceAxis(all.min(), all.max())
    val (xlo, xhi, xstep) = niceAxis(c.xlo, c.xhi)
    yAxis(p, ylo, yhi, ystep, tm, ink, style)
    xAxis(p, xlo, xhi, xstep, tm, ink, style)
    m.set(p, xlo, xhi, ylo, yhi)
    fun sx(x: Double) = p.l + ((x - xlo) / (xhi - xlo)).toFloat() * p.w
    fun sy(y: Double) = p.b - ((y - ylo) / (yhi - ylo)).toFloat() * p.h
    fun fAt(x: Double): Double { v[GVar.X] = x; return c.f.eval(v).let { if (it.isFinite()) it else 0.0 } }
    if (c.smooth) {
        // Shaded areas follow the curve itself and are filled in one piece, so no seams show between slices.
        val qs = c.quads.sortedBy { it[0] }
        var i = 0
        while (i < qs.size) {
            var j = i
            while (j + 1 < qs.size && abs(qs[j + 1][0] - qs[j][1]) < 1e-9 * (1 + abs(qs[j][1]))) j++
            val path = Path()
            path.moveTo(sx(qs[i][0]), sy(0.0))
            path.lineTo(sx(qs[i][0]), sy(fAt(qs[i][0])))
            for (k in i..j) path.lineTo(sx(qs[k][1]), sy(fAt(qs[k][1])))
            path.lineTo(sx(qs[j][1]), sy(0.0))
            path.close()
            drawPath(path, lineColors[0].copy(alpha = 0.28f))
            i = j + 1
        }
    } else for (q in c.quads) {
        val path = Path()
        path.moveTo(sx(q[0]), sy(0.0)); path.lineTo(sx(q[0]), sy(q[2])); path.lineTo(sx(q[1]), sy(q[3])); path.lineTo(sx(q[1]), sy(0.0)); path.close()
        drawPath(path, lineColors[0].copy(alpha = 0.22f))
        drawPath(path, lineColors[0].copy(alpha = 0.7f), style = Stroke(1.dp.toPx()))
    }
    val curve = Path()
    var pen = false
    for (k in 0..n) {
        val y = ys[k]
        if (!y.isFinite() || y < ylo - (yhi - ylo) * 3 || y > yhi + (yhi - ylo) * 3) { pen = false; continue }
        if (pen) curve.lineTo(sx(xs[k]), sy(y)) else curve.moveTo(sx(xs[k]), sy(y))
        pen = true
    }
    drawPath(curve, lineColors[0], style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    for (q in c.segs) drawLine(lineColors[q[4].toInt() % lineColors.size], Offset(sx(q[0]), sy(q[1])), Offset(sx(q[2]), sy(q[3])), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
    for (q in c.points) {
        val o = Offset(sx(q[0]), sy(q[1]))
        drawRoundRect(lineColors[q[2].toInt() % lineColors.size], Offset(o.x - 5.dp.toPx(), o.y - 5.dp.toPx()), Size(10.dp.toPx(), 10.dp.toPx()), CornerRadius(3.dp.toPx()))
    }
}

private fun DrawScope.drawClusters(c: ClusterChart, p: Plot, tm: TextMeasurer, ink: Color, style: TextStyle, m: AxisMap) {
    val px = (c.xs.max() - c.xs.min()) * 0.08 + 1e-9
    val py = (c.ys.max() - c.ys.min()) * 0.08 + 1e-9
    var x0 = c.xs.min() - px
    var x1 = c.xs.max() + px
    var y0 = c.ys.min() - py
    var y1 = c.ys.max() + py
    for (e in c.ellipses) { val r = max(e[2], e[3]); x0 = min(x0, e[0] - r); x1 = max(x1, e[0] + r); y0 = min(y0, e[1] - r); y1 = max(y1, e[1] + r) }
    val (ylo, yhi, ystep) = niceAxis(y0, y1)
    val (xlo, xhi, xstep) = niceAxis(x0, x1)
    yAxis(p, ylo, yhi, ystep, tm, ink, style)
    xAxis(p, xlo, xhi, xstep, tm, ink, style)
    m.set(p, xlo, xhi, ylo, yhi)
    fun sx(x: Double) = p.l + ((x - xlo) / (xhi - xlo)).toFloat() * p.w
    fun sy(y: Double) = p.b - ((y - ylo) / (yhi - ylo)).toFloat() * p.h
    for ((i, e) in c.ellipses.withIndex()) {
        val path = Path()
        val ca = Math.cos(e[4])
        val sa = Math.sin(e[4])
        for (k in 0..64) {
            val t = 2 * Math.PI * k / 64
            val ex = e[2] * Math.cos(t)
            val ey = e[3] * Math.sin(t)
            val x = e[0] + ex * ca - ey * sa
            val y = e[1] + ex * sa + ey * ca
            if (k == 0) path.moveTo(sx(x), sy(y)) else path.lineTo(sx(x), sy(y))
        }
        path.close()
        drawPath(path, lineColors[i % lineColors.size].copy(alpha = 0.12f))
        drawPath(path, lineColors[i % lineColors.size], style = Stroke(2.dp.toPx()))
    }
    for (i in c.xs.indices) {
        val l = c.labels[i]
        val base = if (l < 0) ink.copy(alpha = 0.35f) else lineColors[l % lineColors.size]
        val col = base.copy(alpha = base.alpha * (c.alpha.getOrNull(i) ?: 1f))
        drawRoundRect(col, Offset(sx(c.xs[i]) - 4.5.dp.toPx(), sy(c.ys[i]) - 4.5.dp.toPx()), Size(9.dp.toPx(), 9.dp.toPx()), CornerRadius(3.dp.toPx()))
    }
    for (j in c.cx.indices) {
        val o = Offset(sx(c.cx[j]), sy(c.cy[j]))
        val s = 16.dp.toPx()
        drawRoundRect(Color.White, Offset(o.x - s / 2 - 2.dp.toPx(), o.y - s / 2 - 2.dp.toPx()), Size(s + 4.dp.toPx(), s + 4.dp.toPx()), CornerRadius(6.dp.toPx()))
        drawRoundRect(lineColors[j % lineColors.size], Offset(o.x - s / 2, o.y - s / 2), Size(s, s), CornerRadius(5.dp.toPx()))
    }
}

/** Two or three overlapping circles in a box, with the elements of each region written inside it. */
private fun DrawScope.drawVenn(c: VennChart, tm: TextMeasurer, ink: Color) {
    val n = c.names.size
    val w = size.width
    val h = size.height
    val r = if (n == 2) min(h * 0.34f, w * 0.29f) else min(h * 0.24f, w * 0.23f)
    val centres = if (n == 2) listOf(Offset(w / 2 - r * 0.55f, h / 2), Offset(w / 2 + r * 0.55f, h / 2))
    else listOf(Offset(w / 2 - r * 0.55f, h / 2 - r * 0.32f), Offset(w / 2 + r * 0.55f, h / 2 - r * 0.32f), Offset(w / 2, h / 2 + r * 0.58f))
    val corner = 14.dp.toPx()
    val box = Path().apply { addRoundRect(RoundRect(0f, 0f, w, h, CornerRadius(corner))) }
    val circles = centres.map { o -> Path().apply { addOval(Rect(o, r)) } }
    for (m in c.shaded) {
        var region = box
        for (i in 0 until n) region = Path.combine(if (m shr i and 1 == 1) PathOperation.Intersect else PathOperation.Difference, region, circles[i])
        drawPath(region, lineColors[3].copy(alpha = 0.5f))
    }
    drawRoundRect(ink.copy(alpha = 0.35f), Offset.Zero, size, CornerRadius(corner), style = Stroke(1.5.dp.toPx()))
    text(tm, "U", 10.dp.toPx(), 7.dp.toPx(), monoStyle(ink.copy(alpha = 0.6f), 11, bold = true))
    for (i in 0 until n) {
        drawPath(circles[i], lineColors[i].copy(alpha = 0.1f))
        drawPath(circles[i], lineColors[i], style = Stroke(2.5.dp.toPx()))
        val above = i < 2
        text(tm, c.names[i], centres[i].x, if (above) centres[i].y - r - 20.dp.toPx() else centres[i].y + r + 4.dp.toPx(), monoStyle(lineColors[i], 13, bold = true), centre = true)
    }
    // Each region's text sits at the middle of the area it covers.
    val sx = DoubleArray(1 shl n)
    val sy = DoubleArray(1 shl n)
    val cnt = IntArray(1 shl n)
    val step = 5.dp.toPx()
    var y = step / 2
    while (y < h) {
        var x = step / 2
        while (x < w) {
            var m = 0
            for (i in 0 until n) if (hypot(x - centres[i].x, y - centres[i].y) <= r) m = m or (1 shl i)
            sx[m] += x.toDouble(); sy[m] += y.toDouble(); cnt[m]++
            x += step
        }
        y += step
    }
    val line = 14.dp.toPx()
    val body = monoStyle(ink, 11)
    for (m in 0 until (1 shl n)) {
        val items = c.regions[m]
        if (items.isEmpty()) continue
        val cap = if (m == 0) 6 else if (n == 2) 5 else if (m == (1 shl n) - 1) 2 else 3
        val rows = if (items.size <= cap) items.map { it.take(7) } else listOf(items.size.toString() + " items")
        val top = (if (m == 0) h - 12.dp.toPx() - rows.size * line else if (cnt[m] > 0) (sy[m] / cnt[m]).toFloat() - rows.size * line / 2 else continue)
        val cx = if (m == 0) w - 12.dp.toPx() else (sx[m] / cnt[m]).toFloat()
        for ((k, t) in rows.withIndex()) text(tm, t, cx, top + k * line, if (items.size > cap) monoStyle(ink, 11, bold = true) else body, alignRight = m == 0, centre = m != 0)
    }
}

/** Shapes, solids and triangles drawn from their pieces, to scale, with labels. */
private fun DrawScope.drawSketch(c: DrawChart, tm: TextMeasurer, ink: Color, dynamic: Boolean, frozen: DoubleArray?, m: AxisMap) {
    if (frozen != null) m.restore(frozen) else {
        var x0 = Double.MAX_VALUE
        var x1 = -Double.MAX_VALUE
        var y0 = Double.MAX_VALUE
        var y1 = -Double.MAX_VALUE
        fun see(x: Double, y: Double) { x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
        for (q in c.prims) {
            val d = q.d
            when (q.kind) {
                Prim.POLY -> for (i in 0 until d.size / 2) see(d[2 * i], d[2 * i + 1])
                Prim.LINE -> { see(d[0], d[1]); see(d[2], d[3]) }
                Prim.CIRCLE -> { see(d[0] - d[2], d[1] - d[2]); see(d[0] + d[2], d[1] + d[2]) }
                Prim.ELLIPSE -> { see(d[0] - d[2], d[1] - d[3]); see(d[0] + d[2], d[1] + d[3]) }
                Prim.WEDGE -> {
                    see(d[0], d[1])
                    for (k in 0..24) { val t = Math.toRadians(d[3] + d[4] * k / 24); see(d[0] + d[2] * cos(t), d[1] + d[2] * sin(t)) }
                }
                Prim.LABEL, Prim.DOT -> see(d[0], d[1])
            }
        }
        if (x1 - x0 < 1e-9) { x0 -= 1; x1 += 1 }
        if (y1 - y0 < 1e-9) { y0 -= 1; y1 += 1 }
        val mx = 38.dp.toPx()
        val top = 26.dp.toPx()
        val aw = size.width - 2 * mx
        val ah = size.height - top - 44.dp.toPx()
        // Room is left around the shape so it can grow when a point is dragged out.
        val sc = min(aw / (x1 - x0), ah / (y1 - y0)).toFloat() * (if (dynamic) 0.66f else 0.92f)
        val wpx = (x1 - x0).toFloat() * sc
        val hpx = (y1 - y0).toFloat() * sc
        val l = mx + (aw - wpx) / 2
        val t = top + (ah - hpx) / 2
        m.set(Plot(l, t, l + wpx, t + hpx), x0, x1, y0, y1)
    }
    val unit = m.px(1.0) - m.px(0.0)
    val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
    val joined = StrokeJoin.Round
    fun fillOf(role: Int): Color? = when (role) { 0 -> lineColors[0].copy(alpha = 0.28f); 3 -> lineColors[1].copy(alpha = 0.25f); else -> null }
    fun edgeOf(role: Int): Color = when (role) { 0 -> lineColors[0]; 3 -> lineColors[1]; 1 -> ink.copy(alpha = 0.5f); else -> ink.copy(alpha = 0.7f) }
    fun strokeOf(role: Int): Stroke = Stroke(width = (if (role == 0 || role == 3) 2.5.dp else 1.5.dp).toPx(), cap = StrokeCap.Round, join = joined, pathEffect = if (role == 1) dash else null)
    for (q in c.prims) {
        val d = q.d
        when (q.kind) {
            Prim.POLY -> {
                val path = Path()
                for (i in 0 until d.size / 2) { val x = m.px(d[2 * i]); val y = m.py(d[2 * i + 1]); if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
                path.close()
                fillOf(q.role)?.let { drawPath(path, it) }
                drawPath(path, edgeOf(q.role), style = strokeOf(q.role))
            }
            Prim.LINE -> drawLine(edgeOf(q.role), Offset(m.px(d[0]), m.py(d[1])), Offset(m.px(d[2]), m.py(d[3])), strokeWidth = (if (q.role == 0) 2.5.dp else 1.5.dp).toPx(), cap = StrokeCap.Round, pathEffect = if (q.role == 1) dash else null)
            Prim.CIRCLE -> {
                val o = Offset(m.px(d[0]), m.py(d[1]))
                fillOf(q.role)?.let { drawCircle(it, (d[2] * unit).toFloat(), o) }
                drawCircle(edgeOf(q.role), (d[2] * unit).toFloat(), o, style = strokeOf(q.role))
            }
            Prim.ELLIPSE -> {
                val o = Offset(m.px(d[0]) - (d[2] * unit).toFloat(), m.py(d[1]) - (d[3] * unit).toFloat())
                val sz = Size((2 * d[2] * unit).toFloat(), (2 * d[3] * unit).toFloat())
                fillOf(q.role)?.let { drawOval(it, o, sz) }
                drawOval(edgeOf(q.role), o, sz, style = strokeOf(q.role))
            }
            Prim.WEDGE, Prim.ARC -> {
                val r = (d[2] * unit).toFloat()
                val o = Offset(m.px(d[0]) - r, m.py(d[1]) - r)
                val sz = Size(2 * r, 2 * r)
                val wedge = q.kind == Prim.WEDGE
                if (wedge) fillOf(q.role)?.let { drawArc(it, -d[3].toFloat(), -d[4].toFloat(), true, o, sz) }
                drawArc(edgeOf(q.role), -d[3].toFloat(), -d[4].toFloat(), wedge, o, sz, style = strokeOf(q.role))
            }
            Prim.DOT -> {
                val s = 9.dp.toPx()
                drawRoundRect(lineColors[0], Offset(m.px(d[0]) - s / 2, m.py(d[1]) - s / 2), Size(s, s), CornerRadius(3.dp.toPx()))
            }
            Prim.LABEL -> {
                val style = when (q.role) { 1 -> monoStyle(lineColors[0], 11, bold = true); 2 -> monoStyle(ink.copy(alpha = 0.6f), 10); else -> monoStyle(ink.copy(alpha = 0.85f), 11) }
                val lines = q.text.split("\n")
                val lineH = 14.dp.toPx()
                val cx = m.px(d[0]) + d[3].dp.toPx()
                val cy = m.py(d[1]) + d[4].dp.toPx()
                for ((i, ln) in lines.withIndex()) {
                    val w = tm.measure(ln, style).size.width
                    val x = when (d[2].toInt()) { 1 -> cx; 2 -> cx - w; else -> cx - w / 2f }
                    drawText(tm, ln, Offset(x, cy - lines.size * lineH / 2 + i * lineH), style = style)
                }
            }
        }
    }
}

private fun leafOrder(n: DNode, out: MutableList<Int>) {
    if (n.left == null) { out.add(n.leaf); return }
    leafOrder(n.left, out)
    leafOrder(n.right!!, out)
}

private fun paint(n: DNode, cut: Double, out: MutableMap<DNode, Int>, next: IntArray, current: Int) {
    var cur = current
    if (cur < 0 && (n.left == null || n.height <= cut)) cur = next[0]++
    if (cur >= 0) out[n] = cur
    if (n.left != null) { paint(n.left, cut, out, next, cur); paint(n.right!!, cut, out, next, cur) }
}

private fun DrawScope.drawDendro(c: DendroChart, p: Plot, tm: TextMeasurer, ink: Color, style: TextStyle) {
    val order = ArrayList<Int>()
    leafOrder(c.root, order)
    val n = order.size
    val (lo, hi, step) = niceAxis(0.0, c.root.height)
    yAxis(p, lo, hi, step, tm, ink, style)
    val colour = HashMap<DNode, Int>()
    if (c.cut != null) paint(c.root, c.cut, colour, intArrayOf(0), -1)
    fun yOf(h: Double) = p.b - ((h - lo) / (hi - lo)).toFloat() * p.h
    val slot = p.w / n
    fun draw(node: DNode): Pair<Float, Float> {
        if (node.left == null) {
            val x = p.l + (order.indexOf(node.leaf) + 0.5f) * slot
            return x to yOf(0.0)
        }
        val (xl, yl) = draw(node.left)
        val (xr, yr) = draw(node.right!!)
        val y = yOf(node.height)
        val k = colour[node]
        val col = if (k != null) lineColors[k % lineColors.size] else ink.copy(alpha = 0.55f)
        val w = 2.dp.toPx()
        drawLine(col, Offset(xl, yl), Offset(xl, y), strokeWidth = w)
        drawLine(col, Offset(xr, yr), Offset(xr, y), strokeWidth = w)
        drawLine(col, Offset(xl, y), Offset(xr, y), strokeWidth = w)
        return (xl + xr) / 2 to y
    }
    draw(c.root)
    val every = ceil(n / 18.0).toInt()
    for (i in 0 until n) if (i % every == 0) text(tm, (order[i] + 1).toString(), p.l + (i + 0.5f) * slot, p.b + 5.dp.toPx(), style, centre = true)
    if (c.cut != null) {
        val y = yOf(c.cut)
        drawLine(ink.copy(alpha = 0.6f), Offset(p.l, y), Offset(p.r, y), strokeWidth = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
    }
}
