package app.koma.launcher.data

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** Linear programming and assignment. */
object OptimTools {
    private fun fmt(d: Double): String = CalcFmt.num(d, 8)

    private class Row(val c: DoubleArray, val b: Double, val type: Int)

    private const val BIG = 1e6

    private fun solveSystem(a: Array<DoubleArray>, b: DoubleArray): DoubleArray? {
        val n = b.size
        val m = Array(n) { i -> DoubleArray(n + 1) { j -> if (j < n) a[i][j] else b[i] } }
        for (col in 0 until n) {
            var piv = col
            for (r in col + 1 until n) if (abs(m[r][col]) > abs(m[piv][col])) piv = r
            if (abs(m[piv][col]) < 1e-10) return null
            val t = m[col]; m[col] = m[piv]; m[piv] = t
            for (r in 0 until n) if (r != col) {
                val k = m[r][col] / m[col][col]
                if (k != 0.0) for (j in col..n) m[r][j] -= k * m[col][j]
            }
        }
        return DoubleArray(n) { m[it][n] / m[it][it] }
    }

    private val lp: CalcTool = CalcTool(
        "lp", "Linear programming", "Best value of a linear goal under limits, with the feasible region",
        listOf(
            ToolField("k", "Goal", ToolIn.CHOICE, default = "max", options = listOf("max" to "MAXIMISE", "min" to "MINIMISE")),
            ToolField("c", "Goal: the number multiplying each variable", ToolIn.LIST, "3 5", "3 5"),
            ToolField("rows", "Limits, one per line: numbers, then <=, >= or =, then the limit. Variables are never below 0", ToolIn.LINES, "1 0 <= 4\n0 2 <= 12\n3 2 <= 18", "1 0 <= 4\n0 2 <= 12\n3 2 <= 18"),
        ),
    ) { f ->
        val obj = Parse.fracs(f.t("c")).map { it.toDouble() }.toDoubleArray()
        val n = obj.size
        if (n < 1 || n > 6) throw CalcError("Use 1 to 6 variables")
        val maxi = f.t("k") == "max"
        val rows = ArrayList<Row>()
        for (line in f.t("rows").lines().map { it.trim() }.filter { it.isNotEmpty() }) {
            val cleaned = line.replace("≤", "<=").replace("≥", ">=")
            val toks = Regex("<=|>=|=|<|>|[^\\s<>=]+").findAll(cleaned).map { it.value }.toList()
            val oi = toks.indexOfFirst { it == "<=" || it == ">=" || it == "=" || it == "<" || it == ">" }
            if (oi != n || toks.size != n + 2) throw CalcError("Each limit needs $n numbers, a sign and a limit: $line")
            rows.add(Row(DoubleArray(n) { Frac.parse(toks[it]).toDouble() }, Frac.parse(toks[n + 1]).toDouble(), when (toks[oi]) { "<=", "<" -> 0; ">=", ">" -> 1; else -> 2 }))
        }
        if (rows.isEmpty() || rows.size > 15) throw CalcError("Give 1 to 15 limits")
        val planes = ArrayList<Pair<DoubleArray, Double>>()
        for (r in rows) planes.add(r.c to r.b)
        for (i in 0 until n) { planes.add(DoubleArray(n) { if (it == i) 1.0 else 0.0 } to 0.0) }
        for (i in 0 until n) { planes.add(DoubleArray(n) { if (it == i) 1.0 else 0.0 } to BIG) }
        val h = planes.size
        // count combinations
        var combos = 1.0
        for (i in 0 until n) combos = combos * (h - i) / (i + 1)
        if (combos > 600000) throw CalcError("Too many limits for this many variables")
        fun feasible(x: DoubleArray): Boolean {
            for (i in 0 until n) if (x[i] < -1e-7 || x[i] > BIG + 1e-3) return false
            for (r in rows) {
                var s = 0.0
                for (i in 0 until n) s += r.c[i] * x[i]
                val tol = 1e-7 * (1 + abs(r.b))
                when (r.type) { 0 -> if (s > r.b + tol) return false; 1 -> if (s < r.b - tol) return false; else -> if (abs(s - r.b) > tol) return false }
            }
            return true
        }
        val verts = ArrayList<DoubleArray>()
        val pick = IntArray(n) { it }
        while (true) {
            val x = solveSystem(Array(n) { planes[pick[it]].first }, DoubleArray(n) { planes[pick[it]].second })
            if (x != null && feasible(x) && verts.none { v -> v.indices.all { abs(v[it] - x[it]) < 1e-7 * (1 + abs(x[it])) } }) verts.add(x)
            var i = n - 1
            while (i >= 0 && pick[i] == h - n + i) i--
            if (i < 0) break
            pick[i]++
            for (j in i + 1 until n) pick[j] = pick[j - 1] + 1
        }
        if (verts.isEmpty()) throw CalcError("No solution: the limits can't all be met")
        fun value(x: DoubleArray): Double { var s = 0.0; for (i in 0 until n) s += obj[i] * x[i]; return s }
        val best = if (maxi) verts.maxByOrNull { value(it) }!! else verts.minByOrNull { value(it) }!!
        val unbounded = best.any { it >= BIG - 1 }
        val names = if (n <= 3) listOf("x", "y", "z") else (1..n).map { "x$it" }
        val table = ArrayList<String>()
        table.add("Corner point".padEnd(26) + "Goal value")
        for (v in verts.filter { vv -> vv.none { it >= BIG - 1 } }.sortedBy { if (maxi) -value(it) else value(it) }.take(40)) {
            table.add(("(" + v.joinToString(", ") { fmt(it) } + ")").padEnd(26) + fmt(value(v)))
        }
        if (unbounded) return@CalcTool ToolOut(listOf(if (maxi) "No best value: it can grow without limit" else "No best value: it can fall without limit"), listOf("The region is open in the direction that improves the goal."), table)
        val ties = verts.count { abs(value(it) - value(best)) < 1e-7 * (1 + abs(value(best))) }
        val ans = arrayListOf("${if (maxi) "Maximum" else "Minimum"} = ${fmt(value(best))}")
        for (i in 0 until n) ans.add("${names[i]} = ${fmt(best[i])}")
        if (ties > 1) ans.add("Also best along the edge between $ties corner points")
        var chart: Chart? = null
        if (n == 2) {
            val poly = verts.filter { v -> v.none { it >= BIG - 1 } }
            if (poly.size >= 3) {
                val cx = poly.sumOf { it[0] } / poly.size
                val cy = poly.sumOf { it[1] } / poly.size
                val sorted = poly.sortedBy { atan2(it[1] - cy, it[0] - cx) }
                chart = LinesChart(sorted.map { it[0] } + sorted[0][0], sorted.map { it[1] } + sorted[0][1])
            }
        }
        ToolOut(ans, listOf("The best value of a straight-line goal is always at a corner of the allowed region.", "Every corner was found and tried, and the best is shown first in the table."), table, chart)
    }

    private val assign: CalcTool = CalcTool(
        "assign", "Assignment problem", "Match rows to columns for the least (or most) total",
        listOf(
            ToolField("k", "Goal", ToolIn.CHOICE, default = "min", options = listOf("min" to "LEAST COST", "max" to "MOST PROFIT")),
            ToolField("m", "Cost of each row for each column. Rows must be no more than columns", ToolIn.MATRIX, default = "9,2,7,8;6,4,3,7;5,8,1,8;7,6,9,4"),
        ),
    ) { f ->
        val m = Mx.parse(f.t("m"))
        val n = m.size
        val w = m[0].size
        if (n > w) throw CalcError("There are more rows than columns")
        if (n > 40) throw CalcError("Up to 40 rows")
        val sign = if (f.t("k") == "max") -1.0 else 1.0
        val a = Array(n + 1) { i -> DoubleArray(w + 1) { j -> if (i == 0 || j == 0) 0.0 else sign * m[i - 1][j - 1].toDouble() } }
        val u = DoubleArray(n + 1)
        val v = DoubleArray(w + 1)
        val p = IntArray(w + 1)
        val way = IntArray(w + 1)
        for (i in 1..n) {
            p[0] = i
            var j0 = 0
            val minv = DoubleArray(w + 1) { Double.MAX_VALUE }
            val used = BooleanArray(w + 1)
            do {
                used[j0] = true
                val i0 = p[j0]
                var delta = Double.MAX_VALUE
                var j1 = 0
                for (j in 1..w) if (!used[j]) {
                    val cur = a[i0][j] - u[i0] - v[j]
                    if (cur < minv[j]) { minv[j] = cur; way[j] = j0 }
                    if (minv[j] < delta) { delta = minv[j]; j1 = j }
                }
                for (j in 0..w) if (used[j]) { u[p[j]] += delta; v[j] -= delta } else minv[j] -= delta
                j0 = j1
            } while (p[j0] != 0)
            do { val j1 = way[j0]; p[j0] = p[j1]; j0 = j1 } while (j0 != 0)
        }
        val ans = ArrayList<String>()
        var total = Frac.ZERO
        for (j in 1..w) if (p[j] != 0) {
            val cost = m[p[j] - 1][j - 1]
            total += cost
            ans.add("Row ${p[j]} to column $j (${cost.plain()})")
        }
        ans.sortBy { it.substringAfter("Row ").substringBefore(" ").toInt() }
        ans.add(0, "${if (sign < 0) "Most profit" else "Least cost"} = ${total.plain()}")
        ToolOut(ans, listOf("Hungarian method: subtract row and column minimums, then adjust until every row can take its own zero."))
    }

    val group: ToolGroup = ToolGroup("OPTIMISATION", "tool_optim", listOf(lp, assign))
}

/** Frequencies in a list of samples, convolution and smoothing. */
object SignalTools {
    private fun fmt(d: Double): String = CalcFmt.num(d, 6)

    private val fourier: CalcTool = CalcTool(
        "dft", "Frequency spectrum", "Which frequencies are in a list of samples (Fourier transform)",
        listOf(
            ToolField("x", "Samples, up to 512", ToolIn.LIST, "0 1 0 -1 0 1 0 -1 0 1 0 -1 0 1 0 -1", "0 1 0 -1 0 1 0 -1 0 1 0 -1 0 1 0 -1"),
            ToolField("r", "Samples per second", ToolIn.TEXT, "16", "16"),
        ),
    ) { f ->
        val x = Parse.fracs(f.t("x")).map { it.toDouble() }
        val n = x.size
        if (n < 4 || n > 512) throw CalcError("Enter 4 to 512 samples")
        val rate = Frac.parse(f.t("r").ifEmpty { "1" }).toDouble()
        if (rate <= 0) throw CalcError("The rate must be above 0")
        val half = n / 2
        val amp = DoubleArray(half + 1)
        val ph = DoubleArray(half + 1)
        for (k in 0..half) {
            var re = 0.0
            var im = 0.0
            for (t in 0 until n) {
                val ang = -2 * PI * k * t / n
                re += x[t] * cos(ang)
                im += x[t] * sin(ang)
            }
            amp[k] = hypot(re, im) / n * (if (k == 0 || (n % 2 == 0 && k == half)) 1 else 2)
            ph[k] = Math.toDegrees(atan2(im, re))
        }
        val top = amp.max()
        for (k in 0..half) if (amp[k] < 1e-9 * (1 + top)) { amp[k] = 0.0; ph[k] = 0.0 }
        var peak = 1
        for (k in 1..half) if (amp[k] > amp[peak]) peak = k
        if (amp[peak] < 1e-9 * (1 + amp[0])) {
            return@CalcTool ToolOut(listOf("No changing frequency: the samples are constant", "Level = ${fmt(amp[0])}"))
        }
        val freq = { k: Int -> k * rate / n }
        val table = ArrayList<String>()
        table.add("Bin  Frequency    Strength     Phase")
        for (k in 0..half) if (amp[k] > 1e-9 * (1 + amp[peak]) || k == 0) table.add(k.toString().padEnd(4) + " " + fmt(freq(k)).padEnd(12) + fmt(amp[k]).padEnd(12) + " " + fmt(ph[k]) + "°")
        val shown = minOf(half, 64)
        ToolOut(
            listOf("Strongest frequency = ${fmt(freq(peak))} (strength ${fmt(amp[peak])})", "Average level (0 frequency) = ${fmt(amp[0])}", "Highest frequency shown = ${fmt(freq(half))}"),
            listOf("Each bin k compares the samples with a wave of k cycles over the whole list.", "Strength is the height of that wave. Frequencies above half the sampling rate can't be told apart."),
            table,
            BarsChart((0..shown).map { fmt(freq(it)) }, (0..shown).map { amp[it] }),
            listOf(LinesChart(x.indices.map { it / rate }, x)),
        )
    }

    private val conv: CalcTool = CalcTool(
        "conv", "Convolution", "Slide one list across another (the same as multiplying polynomials)",
        listOf(
            ToolField("a", "First list", ToolIn.LIST, "1 2 3", "1 2 3"),
            ToolField("b", "Second list", ToolIn.LIST, "0 1 0.5", "0 1 0.5"),
        ),
    ) { f ->
        val a = Parse.fracs(f.t("a"))
        val b = Parse.fracs(f.t("b"))
        if (a.isEmpty() || b.isEmpty() || a.size > 200 || b.size > 200) throw CalcError("Each list needs 1 to 200 numbers")
        val out = MutableList(a.size + b.size - 1) { Frac.ZERO }
        for (i in a.indices) for (j in b.indices) out[i + j] = out[i + j] + a[i] * b[j]
        ToolOut(
            listOf("Result = ${out.joinToString(", ") { it.plain() }}"),
            listOf("Each output term is the sum of a[i] × b[j] with i + j fixed."),
            emptyList(),
            BarsChart(out.indices.map { it.toString() }, out.map { it.toDouble() }),
        )
    }

    private val smooth: CalcTool = CalcTool(
        "smooth", "Moving average", "Smooth a noisy list",
        listOf(
            ToolField("x", "Values", ToolIn.LIST, "3 5 4 8 9 7 12 10 14 13", "3 5 4 8 9 7 12 10 14 13"),
            ToolField("w", "Window (2 to 20)", ToolIn.TEXT, "3", "3"),
        ),
    ) { f ->
        val x = Parse.fracs(f.t("x")).map { it.toDouble() }
        val w = Parse.small(f.t("w").ifEmpty { "3" }, 2, 20, "The window")
        if (x.size < w || x.size > 1000) throw CalcError("Give at least $w values")
        val ys = (0..x.size - w).map { i -> x.subList(i, i + w).sum() / w }
        ToolOut(
            listOf("Average of every $w neighbours = ${ys.joinToString(", ") { fmt(it) }}"),
            listOf("Each value is the mean of $w values in a row, so ${w - 1} fewer values come out."),
            emptyList(),
            LinesChart(x.indices.map { it.toDouble() }, x),
            listOf(LinesChart(ys.indices.map { it + (w - 1) / 2.0 }, ys)),
        )
    }

    val group: ToolGroup = ToolGroup("SIGNALS", "tool_signal", listOf(fourier, conv, smooth))
}
