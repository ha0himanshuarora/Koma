package app.koma.launcher.data

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Sorting, root finding, integration and curve fitting, drawn as they work. */
object MethodTools {
    private fun fmt(d: Double): String = CalcFmt.num(d, 6)

    // ---- sorting ---------------------------------------------------------------------------

    private class Sorter(val a: DoubleArray) {
        val frames = ArrayList<Chart>()
        val notes = ArrayList<String>()
        var compares = 0
        var moves = 0
        val done = BooleanArray(a.size)
        val labels = a.indices.map { "" }

        fun snap(note: String, marks: Map<Int, Int> = emptyMap()) {
            if (frames.size >= 700) return
            frames.add(BarsChart(labels, a.toList(), true, emptyList(), a.indices.map { marks[it] ?: if (done[it]) 3 else 0 }))
            notes.add(note)
        }

        fun swap(i: Int, j: Int) { val t = a[i]; a[i] = a[j]; a[j] = t; moves++ }
    }

    private fun bubble(s: Sorter) {
        val n = s.a.size
        for (i in 0 until n - 1) {
            var any = false
            for (j in 0 until n - 1 - i) {
                s.compares++
                s.snap("Compare ${fmt(s.a[j])} and ${fmt(s.a[j + 1])}.", mapOf(j to 1, j + 1 to 1))
                if (s.a[j] > s.a[j + 1]) { s.swap(j, j + 1); any = true; s.snap("Swap them.", mapOf(j to 2, j + 1 to 2)) }
            }
            s.done[n - 1 - i] = true
            if (!any) break
        }
        s.done.fill(true)
    }

    private fun insertion(s: Sorter) {
        val n = s.a.size
        for (i in 1 until n) {
            var j = i
            while (j > 0) {
                s.compares++
                s.snap("Compare ${fmt(s.a[j - 1])} and ${fmt(s.a[j])}.", mapOf(j - 1 to 1, j to 1))
                if (s.a[j - 1] <= s.a[j]) break
                s.swap(j - 1, j)
                s.snap("Move ${fmt(s.a[j - 1])} left.", mapOf(j - 1 to 2, j to 2))
                j--
            }
        }
        s.done.fill(true)
    }

    private fun selection(s: Sorter) {
        val n = s.a.size
        for (i in 0 until n - 1) {
            var m = i
            for (j in i + 1 until n) {
                s.compares++
                s.snap("Look for the smallest. ${fmt(s.a[j])} against ${fmt(s.a[m])}.", mapOf(j to 1, m to 4))
                if (s.a[j] < s.a[m]) m = j
            }
            if (m != i) { s.swap(i, m); s.snap("Put the smallest, ${fmt(s.a[i])}, in place.", mapOf(i to 2, m to 2)) }
            s.done[i] = true
        }
        s.done.fill(true)
    }

    private fun merge(s: Sorter, lo: Int, hi: Int) {
        if (hi - lo < 1) return
        val mid = (lo + hi) / 2
        merge(s, lo, mid)
        merge(s, mid + 1, hi)
        val tmp = s.a.copyOfRange(lo, hi + 1)
        var i = 0
        var j = mid - lo + 1
        val lm = mid - lo
        val hm = hi - lo
        for (k in lo..hi) {
            if (i <= lm && j <= hm) s.compares++
            if (j > hm || (i <= lm && tmp[i] <= tmp[j])) s.a[k] = tmp[i++] else s.a[k] = tmp[j++]
            s.moves++
            s.snap("Merge: write ${fmt(s.a[k])} into place.", (lo..hi).associateWith { 1 } + (k to 2))
        }
    }

    private fun quick(s: Sorter, lo: Int, hi: Int) {
        if (lo >= hi) { if (lo == hi) s.done[lo] = true; return }
        val pivot = s.a[hi]
        var i = lo
        for (j in lo until hi) {
            s.compares++
            s.snap("Compare ${fmt(s.a[j])} with the pivot ${fmt(pivot)}.", mapOf(j to 1, hi to 4))
            if (s.a[j] < pivot) { if (i != j) { s.swap(i, j); s.snap("Move it to the small side.", mapOf(i to 2, j to 2, hi to 4)) }; i++ }
        }
        if (i != hi) { s.swap(i, hi); s.snap("Put the pivot in its final place.", mapOf(i to 2, hi to 2)) }
        s.done[i] = true
        quick(s, lo, i - 1)
        quick(s, i + 1, hi)
    }

    private fun heap(s: Sorter) {
        val n = s.a.size
        fun sift(start: Int, end: Int) {
            var r = start
            while (2 * r + 1 <= end) {
                var c = 2 * r + 1
                s.compares++
                if (c + 1 <= end && s.a[c] < s.a[c + 1]) c++
                s.snap("Compare the children of position ${r + 1}.", mapOf(r to 1, c to 1))
                if (s.a[r] < s.a[c]) { s.swap(r, c); s.snap("Swap with the larger child.", mapOf(r to 2, c to 2)); r = c } else return
            }
        }
        for (st in (n - 2) / 2 downTo 0) sift(st, n - 1)
        for (end in n - 1 downTo 1) {
            s.swap(0, end)
            s.done[end] = true
            s.snap("Move the largest, ${fmt(s.a[end])}, to the end.", mapOf(0 to 2))
            sift(0, end - 1)
        }
        s.done.fill(true)
    }

    private val sorting: CalcTool = CalcTool(
        "sorting", "Sorting", "Watch the bars sort themselves",
        listOf(
            ToolField("nums", "Numbers (up to 30)", ToolIn.LIST, "5, 3, 8", "5, 3, 8, 1, 9, 2, 7, 4, 6"),
            ToolField(
                "algo", "Method", ToolIn.CHOICE, default = "bubble",
                options = listOf("bubble" to "BUBBLE", "insertion" to "INSERTION", "selection" to "SELECTION", "merge" to "MERGE", "quick" to "QUICK", "heap" to "HEAP"),
            ),
        ),
    ) { f ->
        val xs = Parse.fracs(f.t("nums")).map { it.toDouble() }
        if (xs.size < 2) throw CalcError("Enter at least two numbers")
        if (xs.size > 30) throw CalcError("Up to 30 numbers")
        val s = Sorter(xs.toDoubleArray())
        s.snap("Start. Bars are the numbers, in the order you gave.")
        when (f.t("algo")) {
            "insertion" -> insertion(s)
            "selection" -> selection(s)
            "merge" -> merge(s, 0, xs.size - 1)
            "quick" -> quick(s, 0, xs.size - 1)
            "heap" -> heap(s)
            else -> bubble(s)
        }
        s.done.fill(true)
        s.snap("Sorted.")
        val how = mapOf(
            "bubble" to "Bubble sort compares neighbours and swaps them when they are the wrong way round. After each pass the largest number has settled at the end.",
            "insertion" to "Insertion sort takes each number in turn and moves it left until it meets a smaller one.",
            "selection" to "Selection sort finds the smallest number in the rest of the list and puts it next in line.",
            "merge" to "Merge sort splits the list in halves, sorts each half, and merges them by taking the smaller front number each time.",
            "quick" to "Quick sort picks a pivot, moves smaller numbers before it and larger ones after it, then sorts each side.",
            "heap" to "Heap sort arranges the numbers so the largest sits at the front, moves it to the end, and repeats.",
        )
        ToolOut(
            listOf("Sorted = " + s.a.joinToString(", ") { fmt(it) }, "Comparisons = ${s.compares}", (if (f.t("algo") == "merge") "Writes = " else "Swaps = ") + s.moves),
            listOf(how.getValue(f.t("algo").ifEmpty { "bubble" })) + if (s.frames.size >= 700) listOf("Playback shows the first 700 steps.") else emptyList(),
            emptyList(), FramesChart(s.frames, s.notes),
        )
    }

    // ---- root finding and integration -------------------------------------------------------

    private fun fn(text: String): (Double) -> Double {
        val p = Graphing.compile(text)
        if (p.kind != GKind.EXPLICIT) throw CalcError("Write it as a function of x, such as x^3 - 2x - 5")
        val v = DoubleArray(GVar.COUNT)
        for (k in 3 until 7) v[k] = 1.0
        return { x -> v[GVar.X] = x; p.a.eval(v) }
    }

    private fun gnode(text: String): GNode {
        val p = Graphing.compile(text)
        val v = DoubleArray(GVar.COUNT)
        for (k in 3 until 7) v[k] = 1.0
        return GNode { w -> v[GVar.X] = w[GVar.X]; p.a.eval(v) }
    }

    private class Iter(val x: Double, val fx: Double, val segs: List<DoubleArray>, val pts: List<DoubleArray>, val note: String)

    private val roots: CalcTool = CalcTool(
        "roots", "Root finding", "Newton, bisection, secant and false position, drawn on the curve",
        listOf(
            ToolField("f", "Function f(x)", ToolIn.TEXT, "x^3 - 2x - 5", "x^3 - 2x - 5"),
            ToolField("m", "Method", ToolIn.CHOICE, default = "newton", options = listOf("newton" to "NEWTON", "bisect" to "BISECTION", "secant" to "SECANT", "false" to "FALSE POSITION")),
            ToolField("a", "Start, or left end", ToolIn.TEXT, "2", "2"),
            ToolField("b", "Right end (all but Newton)", ToolIn.TEXT, "3", "3"),
        ),
    ) { f ->
        val g = fn(f.t("f"))
        val node = gnode(f.t("f"))
        val method = f.t("m")
        val a0 = constValue(f.t("a"))
        val b0 = constValue(f.t("b").ifEmpty { "0" })
        val its = ArrayList<Iter>()
        var root = Double.NaN
        when (method) {
            "newton" -> {
                var x = a0
                for (k in 1..30) {
                    val fx = g(x)
                    val h = 1e-6 * (1 + abs(x))
                    val d = (g(x + h) - g(x - h)) / (2 * h)
                    if (!fx.isFinite() || !d.isFinite() || d == 0.0) throw CalcError("Newton can't continue at x = ${fmt(x)}, the slope is 0 or undefined")
                    val nx = x - fx / d
                    its.add(Iter(x, fx, listOf(doubleArrayOf(x, fx, nx, 0.0, 1.0), doubleArrayOf(nx, 0.0, nx, g(nx), 2.0)), listOf(doubleArrayOf(x, fx, 3.0)), "Step $k: at x = ${fmt(x)} follow the tangent down to the axis. It lands at ${fmt(nx)}."))
                    if (abs(nx - x) < 1e-12 || abs(g(nx)) < 1e-13) { x = nx; break }
                    x = nx
                }
                root = x
            }
            "secant", "false" -> {
                var x0 = a0
                var x1 = b0
                if (x0 == x1) throw CalcError("Use two different starting values")
                var f0 = g(x0)
                var f1 = g(x1)
                if (method == "false" && f0 * f1 > 0) throw CalcError("f must change sign between the two ends")
                for (k in 1..40) {
                    if (f1 == f0) throw CalcError("The line is flat, so the method can't continue")
                    val x2 = x1 - f1 * (x1 - x0) / (f1 - f0)
                    val f2 = g(x2)
                    its.add(Iter(x2, f2, listOf(doubleArrayOf(x0, f0, x2, 0.0, 1.0), doubleArrayOf(x2, 0.0, x2, f2, 2.0)), listOf(doubleArrayOf(x0, f0, 3.0), doubleArrayOf(x1, f1, 3.0)), "Step $k: the line through the last two points meets the axis at ${fmt(x2)}."))
                    if (abs(f2) < 1e-13 || abs(x2 - x1) < 1e-12) { root = x2; break }
                    if (method == "false") { if (f0 * f2 < 0) { x1 = x2; f1 = f2 } else { x0 = x2; f0 = f2 } } else { x0 = x1; f0 = f1; x1 = x2; f1 = f2 }
                    root = x2
                }
            }
            else -> {
                var lo = a0
                var hi = b0
                if (lo > hi) { val t = lo; lo = hi; hi = t }
                var flo = g(lo)
                val fhi = g(hi)
                if (flo * fhi > 0) throw CalcError("f must change sign between the two ends")
                for (k in 1..60) {
                    val mid = (lo + hi) / 2
                    val fm = g(mid)
                    its.add(Iter(mid, fm, listOf(doubleArrayOf(lo, 0.0, lo, flo, 1.0), doubleArrayOf(hi, 0.0, hi, g(hi), 1.0)), listOf(doubleArrayOf(mid, fm, 3.0)), "Step $k: the root is between ${fmt(lo)} and ${fmt(hi)}. Try the middle, ${fmt(mid)}."))
                    if (abs(fm) < 1e-13 || (hi - lo) < 1e-12) { root = mid; break }
                    if (flo * fm < 0) hi = mid else { lo = mid; flo = fm }
                    root = mid
                }
            }
        }
        if (its.isEmpty()) throw CalcError("No steps to show")
        val allX = its.map { it.x } + listOf(a0, if (method == "newton") a0 else b0)
        var xlo = allX.min()
        var xhi = allX.max()
        val pad = max((xhi - xlo) * 0.35, 0.5)
        xlo -= pad; xhi += pad
        val frames = its.map { CurveChart(node, xlo, xhi, it.pts + doubleArrayOf(it.x, 0.0, 2.0), it.segs.map { s -> s }) }
        val notes = its.map { it.note }
        val table = ArrayList<String>()
        table.add("Step  x                f(x)")
        for ((i, it) in its.withIndex()) table.add((i + 1).toString().padEnd(4) + "  " + fmt(it.x).padEnd(15) + "  " + CalcFmt.num(it.fx, 4))
        ToolOut(
            listOf("Root = ${CalcFmt.num(root, 12)}", "f(root) = ${CalcFmt.num(g(root), 3)}", "Steps = ${its.size}"),
            listOf(when (method) {
                "newton" -> "Newton's method: x ← x − f(x) ÷ f′(x). The slope is found numerically. It converges fast near a root but can fail where the slope is 0."
                "secant" -> "Secant method: like Newton, but the slope comes from the line through the last two points."
                "false" -> "False position: the secant line, but one end always keeps the sign change, so the root stays trapped."
                else -> "Bisection: halve the interval and keep the half where f changes sign. Slow but sure."
            }),
            table, FramesChart(frames, notes),
        )
    }

    private val integral: CalcTool = CalcTool(
        "integral", "Integration", "Area under a curve by rectangles, trapezoids or Simpson",
        listOf(
            ToolField("f", "Function f(x)", ToolIn.TEXT, "x^2", "x^2"),
            ToolField("a", "From", ToolIn.TEXT, "0", "0"),
            ToolField("b", "To", ToolIn.TEXT, "3", "3"),
            ToolField("n", "Slices", ToolIn.TEXT, "6", "6"),
            ToolField("m", "Method", ToolIn.CHOICE, default = "trap", options = listOf("left" to "LEFT", "right" to "RIGHT", "mid" to "MIDPOINT", "trap" to "TRAPEZOID", "simpson" to "SIMPSON")),
        ),
    ) { f ->
        val g = fn(f.t("f"))
        val node = gnode(f.t("f"))
        val a = constValue(f.t("a"))
        val b = constValue(f.t("b"))
        if (!(b > a)) throw CalcError("'To' must be bigger than 'From'")
        var n = Parse.small(f.t("n"), 1, 5000, "Slices")
        val method = f.t("m")
        if (method == "simpson" && n % 2 == 1) n++
        val h = (b - a) / n
        var sum = 0.0
        val quads = ArrayList<DoubleArray>()
        when (method) {
            "left" -> for (i in 0 until n) { val y = g(a + i * h); sum += y * h; quads.add(doubleArrayOf(a + i * h, a + (i + 1) * h, y, y)) }
            "right" -> for (i in 1..n) { val y = g(a + i * h); sum += y * h; quads.add(doubleArrayOf(a + (i - 1) * h, a + i * h, y, y)) }
            "mid" -> for (i in 0 until n) { val y = g(a + (i + 0.5) * h); sum += y * h; quads.add(doubleArrayOf(a + i * h, a + (i + 1) * h, y, y)) }
            "simpson" -> {
                sum = g(a) + g(b)
                for (i in 1 until n) sum += g(a + i * h) * (if (i % 2 == 1) 4 else 2)
                sum *= h / 3
                for (i in 0 until n) quads.add(doubleArrayOf(a + i * h, a + (i + 1) * h, g(a + i * h), g(a + (i + 1) * h)))
            }
            else -> {
                for (i in 0 until n) { val y0 = g(a + i * h); val y1 = g(a + (i + 1) * h); sum += (y0 + y1) / 2 * h; quads.add(doubleArrayOf(a + i * h, a + (i + 1) * h, y0, y1)) }
            }
        }
        if (!sum.isFinite()) throw CalcError("The function isn't defined everywhere on this range")
        val m2 = 4000
        val h2 = (b - a) / m2
        var ref = g(a) + g(b)
        for (i in 1 until m2) ref += g(a + i * h2) * (if (i % 2 == 1) 4 else 2)
        ref *= h2 / 3
        val pad = (b - a) * 0.15
        val chart = CurveChart(node, a - pad, b + pad, emptyList(), emptyList(), if (quads.size > 200) emptyList() else quads)
        ToolOut(
            listOf("Estimate = ${CalcFmt.num(sum, 10)}", "Accurate value = ${CalcFmt.num(ref, 10)}", "Error = ${CalcFmt.num(abs(sum - ref), 3)}", "Slices = $n"),
            listOf(
                when (method) {
                    "left" -> "Left rectangles: each slice has the height of f at its left end."
                    "right" -> "Right rectangles: each slice has the height of f at its right end."
                    "mid" -> "Midpoint rectangles: each slice has the height of f at its middle."
                    "simpson" -> "Simpson's rule fits a parabola through each pair of slices: (h ÷ 3)(f₀ + 4f₁ + 2f₂ + … + f_n). It needs an even number of slices."
                    else -> "Trapezoids: each slice has a slanted top joining f at its two ends."
                },
                "The accurate value comes from Simpson's rule with 4000 slices.",
            ),
            emptyList(), chart,
        )
    }

    // ---- curve fitting ---------------------------------------------------------------------

    /** Least squares by the normal equations. Rows of [cols] are the basis functions evaluated at each point. */
    private fun lsq(cols: List<DoubleArray>, y: DoubleArray): DoubleArray {
        val k = cols.size
        val a = Array(k) { i -> DoubleArray(k + 1) { j -> if (j < k) cols[i].indices.sumOf { cols[i][it] * cols[j][it] } else cols[i].indices.sumOf { cols[i][it] * y[it] } } }
        for (c in 0 until k) {
            var p = c
            for (r in c + 1 until k) if (abs(a[r][c]) > abs(a[p][c])) p = r
            if (abs(a[p][c]) < 1e-12) throw CalcError("These points don't determine this curve. Add more points or use a lower degree.")
            val t = a[p]; a[p] = a[c]; a[c] = t
            for (r in 0 until k) if (r != c) {
                val m = a[r][c] / a[c][c]
                for (j in c..k) a[r][j] -= m * a[c][j]
            }
        }
        return DoubleArray(k) { a[it][k] / a[it][it] }
    }

    private fun poly(coef: DoubleArray): String {
        val sb = StringBuilder("y = ")
        var first = true
        for (d in coef.indices.reversed()) {
            val c = coef[d]
            if (abs(c) < 1e-12) continue
            sb.append(if (first) (if (c < 0) "-" else "") else if (c < 0) " − " else " + ")
            val ac = abs(c)
            sb.append(if (ac == 1.0 && d > 0) "" else CalcFmt.num(ac, 5))
            if (d >= 1) sb.append("x")
            if (d >= 2) sb.append(CalcFmt.sup(d))
            first = false
        }
        return if (first) "y = 0" else sb.toString()
    }

    private val fitting: CalcTool = CalcTool(
        "fit", "Curve fitting", "Fit a line, polynomial, exponential, power, log or logistic curve",
        listOf(
            ToolField("pts", "x and y, one pair per line", ToolIn.LINES, "1, 2\n2, 4.1", "1, 2.7\n2, 7.4\n3, 20.1\n4, 54.6\n5, 148"),
            ToolField(
                "m", "Curve", ToolIn.CHOICE, default = "exp",
                options = listOf("1" to "LINE", "2" to "QUADRATIC", "3" to "CUBIC", "4" to "QUARTIC", "exp" to "EXPONENTIAL", "pow" to "POWER", "log" to "LOGARITHMIC", "logistic" to "LOGISTIC"),
            ),
            ToolField("at", "Predict y at x (optional)", ToolIn.TEXT, "6", ""),
        ),
    ) { f ->
        val (xs, ys) = ChartTools.xyPoints(f.t("pts"), 500)
        val n = xs.size
        val x = xs.toDoubleArray()
        val y = ys.toDoubleArray()
        val m = f.t("m")
        val model: (Double) -> Double
        val eq: String
        val steps = ArrayList<String>()
        when (m) {
            "exp" -> {
                if (ys.any { it <= 0 }) throw CalcError("Exponential needs every y above 0")
                val c = lsq(listOf(DoubleArray(n) { 1.0 }, x), DoubleArray(n) { ln(y[it]) })
                val a = exp(c[0]); val b = c[1]
                model = { t -> a * exp(b * t) }
                eq = "y = ${CalcFmt.num(a, 5)} · e^(${CalcFmt.num(b, 5)}x)"
                steps.add("Taking ln of y turns y = a·e^(bx) into a straight line: ln y = ln a + b·x. A line is fitted to (x, ln y).")
            }
            "pow" -> {
                if (ys.any { it <= 0 } || xs.any { it <= 0 }) throw CalcError("A power curve needs x and y above 0")
                val c = lsq(listOf(DoubleArray(n) { 1.0 }, DoubleArray(n) { ln(x[it]) }), DoubleArray(n) { ln(y[it]) })
                val a = exp(c[0]); val b = c[1]
                model = { t -> a * t.pow(b) }
                eq = "y = ${CalcFmt.num(a, 5)} · x^${CalcFmt.num(b, 5)}"
                steps.add("Taking ln of both sides turns y = a·x^b into ln y = ln a + b·ln x, a straight line.")
            }
            "log" -> {
                if (xs.any { it <= 0 }) throw CalcError("A log curve needs every x above 0")
                val c = lsq(listOf(DoubleArray(n) { 1.0 }, DoubleArray(n) { ln(x[it]) }), y)
                model = { t -> c[0] + c[1] * ln(t) }
                eq = "y = ${CalcFmt.num(c[0], 5)} ${if (c[1] < 0) "−" else "+"} ${CalcFmt.num(abs(c[1]), 5)}·ln(x)"
                steps.add("A line is fitted to (ln x, y).")
            }
            "logistic" -> {
                val top = ys.max() * 1.1
                if (ys.any { it <= 0 }) throw CalcError("Logistic needs every y above 0")
                val c = lsq(listOf(DoubleArray(n) { 1.0 }, x), DoubleArray(n) { ln(top / y[it] - 1) })
                model = { t -> top / (1 + exp(c[0] + c[1] * t)) }
                eq = "y = ${CalcFmt.num(top, 5)} ÷ (1 + e^(${CalcFmt.num(c[0], 4)} ${if (c[1] < 0) "−" else "+"} ${CalcFmt.num(abs(c[1]), 4)}x))"
                steps.add("The ceiling is set to 1.1 × the largest y (${CalcFmt.num(top, 5)}). Then ln(ceiling ÷ y − 1) = a + b·x is a straight line, which is fitted.")
            }
            else -> {
                val d = m.toInt()
                if (n < d + 1) throw CalcError("A degree $d curve needs at least ${d + 1} points")
                val c = lsq((0..d).map { k -> DoubleArray(n) { x[it].pow(k) } }, y)
                model = { t -> c.indices.sumOf { c[it] * t.pow(it) } }
                eq = poly(c)
                steps.add("Least squares: the coefficients that make the sum of (y − curve)² smallest, found by solving the normal equations.")
            }
        }
        val mean = y.average()
        var ssRes = 0.0
        var ssTot = 0.0
        for (i in 0 until n) { ssRes += (y[i] - model(x[i])).pow(2); ssTot += (y[i] - mean).pow(2) }
        val out = arrayListOf("Curve = $eq")
        if (ssTot > 0) out.add("R² = ${CalcFmt.num(1 - ssRes / ssTot, 6)}")
        if (f.t("at").isNotEmpty()) { val at = Frac.parse(f.t("at")).toDouble(); out.add("y at x = ${fmt(at)} is ${CalcFmt.num(model(at), 8)}") }
        steps.add("R² is 1 when the curve passes through every point, and near 0 when it explains nothing.")
        val table = ArrayList<String>()
        table.add("x          y          fitted")
        for (i in 0 until min(n, 40)) table.add(fmt(x[i]).padEnd(9) + "  " + fmt(y[i]).padEnd(9) + "  " + CalcFmt.num(model(x[i]), 6))
        ChartTools.pointGrips(ToolOut(out, steps, table, ScatterChart(xs, ys, null, null, model)), "pts", f.t("pts"), xs, ys)
    }

    val group: ToolGroup = ToolGroup("ALGORITHMS AND METHODS", "tool_sort", listOf(sorting, roots, integral, fitting))
}
