package app.koma.launcher.data

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/** What a tool wants drawn above its answer. */
sealed class Chart

/** [marks] colours single bars: 0 normal, 1 compared, 2 moved, 3 in place, 4 pivot. */
class BarsChart(val labels: List<String>, val values: List<Double>, val touching: Boolean = false, val edges: List<String> = emptyList(), val marks: List<Int> = emptyList()) : Chart()
class LinesChart(val xs: List<Double>, val ys: List<Double>, val xLabels: List<String> = emptyList()) : Chart()
class PieChart(val labels: List<String>, val values: List<Double>) : Chart()
class ScatterChart(val xs: List<Double>, val ys: List<Double>, val slope: Double?, val intercept: Double?, val curve: ((Double) -> Double)? = null) : Chart()
class BoxStats(val min: Double, val q1: Double, val median: Double, val q3: Double, val max: Double, val whiskerLo: Double, val whiskerHi: Double, val outliers: List<Double>)
class BoxChart(val names: List<String>, val stats: List<BoxStats>) : Chart()
/** One row of dots for each named group. */
class DotChart(val names: List<String>, val groups: List<List<Double>>) : Chart()

/** A stem and leaf plot: [stems] and the [leaves] beside each, with a [key] to read it. */
class StemChart(val title: String, val stems: List<String>, val leaves: List<String>, val key: String) : Chart()

/** The same picture at several moments, played one after the other with a note for each. */
class FramesChart(val frames: List<Chart>, val notes: List<String>) : Chart()

/**
 * A function drawn with extra marks. [points] are x, y, colour; [segs] are x1, y1, x2, y2, colour; [quads] are x0, x1, y0, y1 and are
 * filled down to the axis. Colours are indexes into the line colours.
 */
class CurveChart(val f: GNode, val xlo: Double, val xhi: Double, val points: List<DoubleArray> = emptyList(), val segs: List<DoubleArray> = emptyList(), val quads: List<DoubleArray> = emptyList(), val smooth: Boolean = false) : Chart()

/** Points coloured by [labels] (-1 is noise). [ellipses] are centre x, y, half-width, half-height and angle. */
class ClusterChart(
    val xs: List<Double>, val ys: List<Double>, val labels: List<Int>,
    val cx: List<Double> = emptyList(), val cy: List<Double> = emptyList(),
    val alpha: List<Float> = emptyList(), val ellipses: List<DoubleArray> = emptyList(),
) : Chart()

/** Overlapping circles. [regions] is indexed by a bit mask (bit 0 is A, bit 1 is B, bit 2 is C, 0 is outside all of them) and holds the elements in each. */
class VennChart(val names: List<String>, val regions: List<List<String>>, val shaded: Set<Int>) : Chart()

class DNode(val leaf: Int, val height: Double, val left: DNode?, val right: DNode?)
class DendroChart(val root: DNode, val cut: Double?, val count: Int) : Chart()

/** Bar, line, pie, histogram, scatter, box, dot and stem-and-leaf. */
object ChartTools {
    internal fun num(t: String): Double = Frac.parse(t).toDouble()

    private fun fmt(d: Double): String = CalcFmt.num(d, 6)

    private fun linesOf(text: String): List<String> = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

    private fun nums(text: String): List<Double> = text.split(Regex("[,;\\s]+")).filter { it.isNotBlank() }.map { num(it) }

    /** "Jan 10" or "Jan, 10" on each line becomes a label and a value. A lone number gets its line number as label. */
    internal fun pairs(text: String): List<Pair<String, Double>> {
        val ls = linesOf(text)
        if (ls.isEmpty()) throw CalcError("Enter some data")
        if (ls.size > 60) throw CalcError("Up to 60 lines")
        return ls.mapIndexed { i, l ->
            val cut = if (l.contains(',')) l.lastIndexOf(',') else l.lastIndexOfAny(charArrayOf(' ', '\t'))
            if (cut < 0) (i + 1).toString() to num(l) else l.substring(0, cut).trim().trim(',').trim() to num(l.substring(cut + 1))
        }
    }

    /** Points typed as "x, y" on each line. */
    internal fun xyPoints(text: String, max: Int): Pair<List<Double>, List<Double>> {
        val p = pairs(text)
        if (p.size < 2) throw CalcError("Enter at least two points")
        if (p.size > max) throw CalcError("Up to $max points")
        return p.map { num(it.first.ifEmpty { "x" }) } to p.map { it.second }
    }

    /** Handles on every point of an "x, y" list, and the drag that rewrites that line of the [key] box. */
    internal fun pointGrips(out: ToolOut, key: String, text: String, xs: List<Double>, ys: List<Double>): ToolOut {
        val lines = linesOf(text)
        if (lines.size != xs.size) return out
        return out.draggable(xs.indices.map { Handle(xs[it], ys[it]) }) { i, x, y ->
            val l = lines.toMutableList()
            l[i] = CalcFmt.put(x) + ", " + CalcFmt.put(y)
            mapOf(key to l.joinToString("\n"))
        }
    }

    private fun median(s: List<Double>): Double = if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2

    private fun boxOf(values: List<Double>): BoxStats {
        val s = values.sorted()
        val n = s.size
        val lower = s.subList(0, n / 2)
        val upper = s.subList((n + 1) / 2, n)
        val q1 = if (lower.isEmpty()) s[0] else median(lower)
        val q3 = if (upper.isEmpty()) s[n - 1] else median(upper)
        val iqr = q3 - q1
        val lo = q1 - 1.5 * iqr
        val hi = q3 + 1.5 * iqr
        val inside = s.filter { it >= lo && it <= hi }
        return BoxStats(s[0], q1, median(s), q3, s[n - 1], inside.first(), inside.last(), s.filter { it < lo || it > hi })
    }

    private val bars: CalcTool = CalcTool(
        "bars", "Bar, line and pie", "Compare values by label",
        listOf(
            ToolField("data", "Label and value, one per line", ToolIn.LINES, "Jan 10\nFeb 25", "Jan 10\nFeb 25\nMar 18\nApr 30"),
            ToolField("type", "Chart", ToolIn.CHOICE, default = "bar", options = listOf("bar" to "BAR", "line" to "LINE", "pie" to "PIE")),
        ),
    ) { f ->
        val p = pairs(f.t("data"))
        val labels = p.map { it.first }
        val values = p.map { it.second }
        val total = values.sum()
        val hi = values.indices.maxByOrNull { values[it] }!!
        val lo = values.indices.minByOrNull { values[it] }!!
        val out = arrayListOf("Total = ${fmt(total)}", "Average = ${fmt(total / values.size)}", "Highest = ${labels[hi]} (${fmt(values[hi])})", "Lowest = ${labels[lo]} (${fmt(values[lo])})")
        val type = f.t("type")
        val table = ArrayList<String>()
        val steps = ArrayList<String>()
        val chart: Chart = when (type) {
            "line" -> LinesChart(values.indices.map { it.toDouble() }, values, labels)
            "pie" -> {
                if (values.any { it < 0 }) throw CalcError("A pie chart needs values from 0 up")
                if (total <= 0) throw CalcError("The values add up to 0")
                val w = labels.maxOf { it.length }
                table.add("Label".padEnd(w) + "  Value  Share   Angle")
                for (i in values.indices) {
                    val share = values[i] / total * 100
                    table.add(labels[i].padEnd(w) + "  " + fmt(values[i]).padEnd(5) + "  " + (CalcFmt.num(share, 3) + "%").padEnd(6) + "  " + CalcFmt.num(share * 3.6, 4) + "°")
                }
                steps.add("Each slice is its value ÷ the total. The angle is that share of 360°.")
                PieChart(labels, values)
            }
            else -> BarsChart(labels, values)
        }
        val grips = when (type) {
            "line" -> values.indices.map { Handle(it.toDouble(), values[it], 2) }
            "pie" -> emptyList()
            else -> values.indices.map { Handle(it + 0.5, values[it], 2) }
        }
        ToolOut(out, steps, table, chart).draggable(grips) { i, _, y -> mapOf("data" to p.indices.joinToString("\n") { k -> p[k].first + ", " + CalcFmt.put(if (k == i) y else p[k].second) }) }
    }

    private fun niceWidth(raw: Double): Double {
        val p = 10.0.pow(floor(log10(raw)))
        val m = raw / p
        return p * (if (m <= 1) 1.0 else if (m <= 2) 2.0 else if (m <= 5) 5.0 else 10.0)
    }

    private val histogram: CalcTool = CalcTool(
        "histogram", "Histogram and ogive", "Group numbers into classes",
        listOf(
            ToolField("nums", "Numbers", ToolIn.LIST, "12, 15, 18, 22", "12, 15, 18, 22, 25, 31, 35, 41, 44, 52, 38, 29"),
            ToolField("width", "Class width (leave empty for automatic)", ToolIn.TEXT, "10", ""),
            ToolField("type", "Chart", ToolIn.CHOICE, default = "hist", options = listOf("hist" to "HISTOGRAM", "poly" to "FREQUENCY POLYGON", "ogive" to "OGIVE")),
        ),
    ) { f ->
        val xs = nums(f.t("nums")).sorted()
        if (xs.size < 2) throw CalcError("Enter at least two numbers")
        if (xs.size > 2000) throw CalcError("Up to 2000 numbers")
        val n = xs.size
        val steps = ArrayList<String>()
        val width: Double
        if (f.t("width").isBlank()) {
            val k = ceil(ln(n.toDouble()) / ln(2.0)).toInt() + 1
            width = if (xs.last() == xs.first()) 1.0 else niceWidth((xs.last() - xs.first()) / k)
            steps.add("No width given, so about ${k} classes are used (1 + log₂ n), which gives a width of ${fmt(width)}.")
        } else {
            width = num(f.t("width"))
            if (!(width > 0)) throw CalcError("The width must be above 0")
        }
        val start = floor(xs.first() / width + 1e-9) * width
        val k = floor((xs.last() - start) / width + 1e-9).toInt() + 1
        if (k > 60) throw CalcError("That makes $k classes. Use a wider class width.")
        val freq = IntArray(k)
        for (x in xs) freq[floor((x - start) / width + 1e-9).toInt().coerceIn(0, k - 1)]++
        val edges = (0..k).map { start + it * width }
        val names = (0 until k).map { fmt(edges[it]) + " - " + fmt(edges[it + 1]) }
        val w = names.maxOf { it.length }
        val table = ArrayList<String>()
        table.add("Class".padEnd(w) + "  Freq  Cum")
        var cum = 0
        val cums = IntArray(k)
        for (i in 0 until k) { cum += freq[i]; cums[i] = cum; table.add(names[i].padEnd(w) + "  " + freq[i].toString().padEnd(4) + "  " + cum) }
        steps.add("A class includes its lower value and leaves out its upper one, so 20 belongs to 20 - 30.")
        val chart: Chart = when (f.t("type")) {
            "poly" -> {
                val mids = (0 until k).map { (edges[it] + edges[it + 1]) / 2 }
                LinesChart(listOf(mids.first() - width) + mids + listOf(mids.last() + width), listOf(0.0) + freq.map { it.toDouble() } + listOf(0.0))
            }
            "ogive" -> LinesChart(edges, listOf(0.0) + cums.map { it.toDouble() })
            else -> BarsChart(names, freq.map { it.toDouble() }, true, edges.map { fmt(it) })
        }
        val top = freq.indices.maxByOrNull { freq[it] }!!
        val out = ToolOut(listOf("Numbers = $n", "Classes = $k", "Class width = ${fmt(width)}", "Most common class = ${names[top]}"), steps, table, chart)
        val type = f.t("type")
        if (type == "ogive") return@CalcTool out
        val grips = (0 until k).map { i -> if (type == "poly") Handle((edges[i] + edges[i + 1]) / 2, freq[i].toDouble(), 2) else Handle(i + 0.5, freq[i].toDouble(), 2) }
        // Dragging a bar up adds numbers in the middle of its class, and dragging it down removes some. The width is kept as it was.
        out.draggable(grips) { i, _, y ->
            val inClass = xs.filter { floor((it - start) / width + 1e-9).toInt().coerceIn(0, k - 1) == i }
            val floorAt = if (i == 0 || i == k - 1) 1 else 0
            val want = Math.round(y).toInt().coerceIn(floorAt, 200)
            val rest = xs.filter { it !in inClass }
            val kept = if (want <= inClass.size) inClass.take(want) else inClass + List(want - inClass.size) { (edges[i] + edges[i + 1]) / 2 }
            mapOf("nums" to (rest + kept).sorted().joinToString(" ") { CalcFmt.put(it) }, "width" to CalcFmt.put(width))
        }
    }

    private val scatter: CalcTool = CalcTool(
        "scatter", "Scatter plot", "Points with a line of best fit",
        listOf(ToolField("pts", "x and y, one pair per line", ToolIn.LINES, "1, 2\n2, 4.1", "1, 2\n2, 4.1\n3, 5.9\n4, 8.2\n5, 9.8")),
    ) { f ->
        val p = pairs(f.t("pts"))
        if (p.size < 2) throw CalcError("Enter at least two points")
        val xs = p.map { num(it.first.ifEmpty { "x" }) }
        val ys = p.map { it.second }
        val n = xs.size
        val mx = xs.sum() / n
        val my = ys.sum() / n
        var sxx = 0.0
        var sxy = 0.0
        var syy = 0.0
        for (i in 0 until n) { sxx += (xs[i] - mx) * (xs[i] - mx); sxy += (xs[i] - mx) * (ys[i] - my); syy += (ys[i] - my) * (ys[i] - my) }
        val out = ArrayList<String>()
        out.add("Points = $n")
        val slope = if (sxx > 0) sxy / sxx else null
        val icpt = if (slope != null) my - slope * mx else null
        if (slope != null && icpt != null) out.add("Line of best fit = y = " + (if (abs(slope) < 1e-12) fmt(icpt) else (if (slope == 1.0) "x" else if (slope == -1.0) "-x" else fmt(slope) + "x") + (if (abs(icpt) < 1e-12) "" else (if (icpt < 0) " − " else " + ") + fmt(abs(icpt))))) else out.add("Line of best fit = none, every x is the same")
        val steps = arrayListOf("Slope m = Σ(x − x̄)(y − ȳ) ÷ Σ(x − x̄)², and the line passes through the mean point (x̄, ȳ) = (${fmt(mx)}, ${fmt(my)}).")
        if (sxx > 0 && syy > 0) {
            val r = sxy / sqrt(sxx * syy)
            out.add("Correlation r = ${fmt(r)}")
            out.add("r² = ${fmt(r * r)}")
            val s = abs(r)
            out.add("Strength = " + (if (s >= 0.7) "strong" else if (s >= 0.4) "moderate" else "weak") + if (r > 0.05) ", positive" else if (r < -0.05) ", negative" else "")
            steps.add("r = Σ(x − x̄)(y − ȳ) ÷ √(Σ(x − x̄)² × Σ(y − ȳ)²). It runs from -1 to 1.")
        }
        pointGrips(ToolOut(out, steps, emptyList(), ScatterChart(xs, ys, slope, icpt)), "pts", f.t("pts"), xs, ys)
    }

    /** Each line is a set of numbers. A name and a colon in front names it, and a line without one is called Set 1, Set 2 and so on. */
    private fun groupsOf(text: String): List<Pair<String, List<Double>>> {
        val lines = linesOf(text)
        val out = LinkedHashMap<String, MutableList<Double>>()
        for ((i, l) in lines.withIndex()) {
            val c = l.indexOf(':')
            val name = if (c >= 0) l.substring(0, c).trim().ifEmpty { "Set ${i + 1}" } else if (lines.size > 1) "Set ${i + 1}" else "Data"
            out.getOrPut(name) { ArrayList() }.addAll(nums(if (c >= 0) l.substring(c + 1) else l))
        }
        out.values.removeAll { it.isEmpty() }
        if (out.isEmpty()) throw CalcError("Enter some numbers")
        if (out.size > 6) throw CalcError("Up to 6 sets")
        return out.map { it.key to it.value }
    }

    private fun stem(title: String, values: List<Double>): StemChart {
        if (values.any { it < 0 }) throw CalcError("Stem and leaf needs numbers from 0 up")
        val s = values.sorted()
        val allInt = s.all { it == floor(it) }
        val unit: Double = if (allInt) 10.0.pow(maxOf(0, s.last().toLong().toString().length - 2)) else 0.1
        val scaled = s.map { floor(it / unit + 1e-9).toLong() }
        val lo = scaled.first() / 10
        val hi = scaled.last() / 10
        if (hi - lo > 80) throw CalcError("Too spread out for a stem and leaf plot")
        val stems = (lo..hi).toList()
        val ex = scaled.first()
        return StemChart(
            title, stems.map { it.toString() }, stems.map { st -> scaled.filter { it / 10 == st }.joinToString(" ") { (it % 10).toString() } },
            "${ex / 10} | ${ex % 10} means ${fmt(ex * unit)}",
        )
    }

    private val boxes: CalcTool = CalcTool(
        "box", "Box, dot and stem plots", "Spread, median and outliers of numbers",
        listOf(
            ToolField("data", "Numbers, one set per line (a name and a colon in front is optional)", ToolIn.LINES, "12, 15, 17, 18\nClass B: 3 5 8", "12, 15, 17, 18, 21, 22, 25, 30, 48"),
            ToolField("type", "Plot", ToolIn.CHOICE, default = "box", options = listOf("box" to "BOX", "dot" to "DOT", "stem" to "STEM AND LEAF")),
        ),
    ) { f ->
        val groups = groupsOf(f.t("data"))
        val all = groups.flatMap { it.second }.sorted()
        if (all.size > 2000) throw CalcError("Up to 2000 numbers")
        val out = ArrayList<String>()
        val table = ArrayList<String>()
        val steps = ArrayList<String>()
        var chart: Chart? = null
        var more: List<Chart> = emptyList()
        when (f.t("type")) {
            "dot" -> {
                out.add("Numbers = ${all.size}")
                out.add("Mean = ${fmt(all.sum() / all.size)}")
                out.add("Median = ${fmt(median(all))}")
                val counts = all.groupingBy { it }.eachCount()
                val top = counts.values.max()
                out.add("Most common = " + if (top == 1) "none, every value is different" else counts.filter { it.value == top }.keys.joinToString(", ") { fmt(it) } + " ($top times)")
                steps.add("Every number is one dot above its place on the number line. Dots that land close together stack up, so a tall stack shows where the numbers bunch.")
                if (groups.size > 1) steps.add("Each set has its own row, on the same number line, so you can compare them.")
                chart = DotChart(groups.map { it.first }, groups.map { it.second })
            }
            "stem" -> {
                out.add("Numbers = ${all.size}")
                val plots = groups.map { stem(if (groups.size > 1) it.first else "", it.second) }
                chart = plots.first()
                more = plots.drop(1)
                steps.add("The stem is the leading digits and the leaf is the last digit. Leaves are in order. Read the key under the plot to see what one leaf means.")
            }
            else -> {
                val stats = groups.map { boxOf(it.second) }
                if (groups.size == 1) {
                    val b = stats[0]
                    out.addAll(listOf("Minimum = ${fmt(b.min)}", "Q1 = ${fmt(b.q1)}", "Median = ${fmt(b.median)}", "Q3 = ${fmt(b.q3)}", "Maximum = ${fmt(b.max)}", "IQR = ${fmt(b.q3 - b.q1)}", "Mean = ${fmt(all.sum() / all.size)}"))
                    out.add("Outliers = " + if (b.outliers.isEmpty()) "none" else b.outliers.joinToString(", ") { fmt(it) })
                } else {
                    val w = groups.maxOf { it.first.length }
                    table.add("".padEnd(w) + "  Min   Q1    Median  Q3    Max")
                    for ((i, g) in groups.withIndex()) {
                        val b = stats[i]
                        table.add(g.first.padEnd(w) + "  " + listOf(b.min, b.q1, b.median, b.q3, b.max).joinToString("  ") { fmt(it).padEnd(4) })
                        if (b.outliers.isNotEmpty()) table.add("".padEnd(w) + "  outliers: " + b.outliers.joinToString(", ") { fmt(it) })
                    }
                    out.add("Groups = ${groups.size}")
                }
                steps.add("Q1 is the median of the lower half and Q3 the median of the upper half (the middle value is left out when there is an odd count).")
                steps.add("A value is an outlier when it is more than 1.5 × IQR below Q1 or above Q3. The whiskers stop at the last values that are not outliers.")
                chart = BoxChart(groups.map { it.first }, stats)
            }
        }
        ToolOut(out, steps, table, chart, more)
    }

    val group: ToolGroup = ToolGroup("CHARTS", "tool_charts", listOf(bars, histogram, scatter, boxes))
}
