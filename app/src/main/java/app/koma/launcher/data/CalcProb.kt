package app.koma.launcher.data

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Gamma, beta and the cumulative curves built on them. */
internal object Special {
    private val lanczos = doubleArrayOf(
        0.99999999999980993, 676.5203681218851, -1259.1392167224028, 771.32342877765313, -176.61502916214059,
        12.507343278686905, -0.13857109526572012, 9.9843695780195716e-6, 1.5056327351493116e-7,
    )

    fun lgamma(x: Double): Double {
        if (x < 0.5) return ln(PI / abs(sin(PI * x))) - lgamma(1 - x)
        val xx = x - 1
        var a = lanczos[0]
        val t = xx + 7.5
        for (i in 1..8) a += lanczos[i] / (xx + i)
        return 0.5 * ln(2 * PI) + (xx + 0.5) * ln(t) - t + ln(a)
    }

    /** Regularised lower incomplete gamma P(a, x). */
    fun gammaP(a: Double, x: Double): Double {
        if (x <= 0) return 0.0
        if (x.isInfinite()) return 1.0
        if (x < a + 1) {
            var ap = a
            var sum = 1 / a
            var del = sum
            for (i in 1..1000) {
                ap += 1
                del *= x / ap
                sum += del
                if (abs(del) < abs(sum) * 1e-15) break
            }
            return sum * exp(-x + a * ln(x) - lgamma(a))
        }
        var b = x + 1 - a
        var c = 1e300
        var d = 1 / b
        var h = d
        for (i in 1..1000) {
            val an = -i * (i - a)
            b += 2
            d = an * d + b
            if (abs(d) < 1e-300) d = 1e-300
            c = b + an / c
            if (abs(c) < 1e-300) c = 1e-300
            d = 1 / d
            val del = d * c
            h *= del
            if (abs(del - 1) < 1e-15) break
        }
        return 1 - exp(-x + a * ln(x) - lgamma(a)) * h
    }

    private fun betaCf(x: Double, a: Double, b: Double): Double {
        val qab = a + b
        val qap = a + 1
        val qam = a - 1
        var c = 1.0
        var d = 1 - qab * x / qap
        if (abs(d) < 1e-300) d = 1e-300
        d = 1 / d
        var h = d
        for (m in 1..1000) {
            val m2 = 2 * m
            var aa = m * (b - m) * x / ((qam + m2) * (a + m2))
            d = 1 + aa * d
            if (abs(d) < 1e-300) d = 1e-300
            c = 1 + aa / c
            if (abs(c) < 1e-300) c = 1e-300
            d = 1 / d
            h *= d * c
            aa = -(a + m) * (qab + m) * x / ((a + m2) * (qap + m2))
            d = 1 + aa * d
            if (abs(d) < 1e-300) d = 1e-300
            c = 1 + aa / c
            if (abs(c) < 1e-300) c = 1e-300
            d = 1 / d
            val del = d * c
            h *= del
            if (abs(del - 1) < 1e-15) break
        }
        return h
    }

    /** Regularised incomplete beta I_x(a, b). */
    fun betaI(x: Double, a: Double, b: Double): Double {
        if (x <= 0) return 0.0
        if (x >= 1) return 1.0
        val bt = exp(lgamma(a + b) - lgamma(a) - lgamma(b) + a * ln(x) + b * ln(1 - x))
        return if (x < (a + 1) / (a + b + 2)) bt * betaCf(x, a, b) / a else 1 - bt * betaCf(1 - x, b, a) / b
    }

    fun normPdf(z: Double): Double = exp(-z * z / 2) / sqrt(2 * PI)

    fun normCdf(z: Double): Double {
        if (z.isInfinite()) return if (z > 0) 1.0 else 0.0
        val p = 0.5 * gammaP(0.5, z * z / 2)
        return if (z >= 0) 0.5 + p else 0.5 - p
    }

    fun tPdf(x: Double, v: Double): Double = exp(lgamma((v + 1) / 2) - lgamma(v / 2)) / sqrt(v * PI) * (1 + x * x / v).pow(-(v + 1) / 2)

    fun tCdf(t: Double, v: Double): Double {
        if (t.isInfinite()) return if (t > 0) 1.0 else 0.0
        val p = 0.5 * betaI(v / (v + t * t), v / 2, 0.5)
        return if (t > 0) 1 - p else p
    }

    fun chiPdf(x: Double, k: Double): Double = if (x <= 0) 0.0 else exp((k / 2 - 1) * ln(x) - x / 2 - (k / 2) * ln(2.0) - lgamma(k / 2))

    fun chiCdf(x: Double, k: Double): Double = gammaP(k / 2, x / 2)

    /** The x where an increasing [cdf] reaches [p], found by halving. */
    fun invert(cdf: (Double) -> Double, p: Double, lo0: Double, hi0: Double): Double {
        var lo = lo0
        var hi = hi0
        for (i in 0 until 200) {
            val mid = (lo + hi) / 2
            if (cdf(mid) < p) lo = mid else hi = mid
        }
        return (lo + hi) / 2
    }

    /** Slices that fill a curve down to the axis between [a] and [b], for CurveChart. */
    fun shade(pdf: (Double) -> Double, a: Double, b: Double, into: MutableList<DoubleArray>) {
        if (!(b > a)) return
        val n = 80
        val w = (b - a) / n
        for (i in 0 until n) {
            val x0 = a + i * w
            val y = pdf(x0 + w / 2)
            if (y.isFinite()) into.add(doubleArrayOf(x0, x0 + w, 0.0, y))
        }
    }
}

/** Distributions, Bayes and expected value. */
object ProbTools {
    private fun fmt(d: Double): String = CalcFmt.num(d, 6)

    private fun d(t: String): Double = Frac.parse(t).toDouble()

    private class Dist(
        val name: String, val discrete: Boolean, val pdf: (Double) -> Double, val cdf: (Double) -> Double,
        val lo: Double, val hi: Double, val mean: Double, val sd: Double, val formula: String,
    )

    private fun make(kind: String, p: List<Double>): Dist {
        fun need(n: Int, what: String) { if (p.size < n) throw CalcError(what) }
        return when (kind) {
            "normal" -> {
                need(2, "Enter the mean and the standard deviation")
                val m = p[0]; val s = p[1]
                if (s <= 0) throw CalcError("The standard deviation must be above 0")
                Dist("Normal(${fmt(m)}, ${fmt(s)})", false, { x -> Special.normPdf((x - m) / s) / s }, { x -> Special.normCdf((x - m) / s) }, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY, m, s, "f(x) = e^(−(x − μ)² ÷ 2σ²) ÷ (σ√2π)")
            }
            "uniform" -> {
                need(2, "Enter the lowest and the highest value")
                val a = p[0]; val b = p[1]
                if (b <= a) throw CalcError("The highest value must be above the lowest")
                Dist("Uniform(${fmt(a)}, ${fmt(b)})", false, { x -> if (x in a..b) 1 / (b - a) else 0.0 }, { x -> ((x - a) / (b - a)).coerceIn(0.0, 1.0) }, a, b, (a + b) / 2, (b - a) / sqrt(12.0), "f(x) = 1 ÷ (b − a)")
            }
            "expo" -> {
                need(1, "Enter the rate")
                val l = p[0]
                if (l <= 0) throw CalcError("The rate must be above 0")
                Dist("Exponential(${fmt(l)})", false, { x -> if (x < 0) 0.0 else l * exp(-l * x) }, { x -> if (x < 0) 0.0 else 1 - exp(-l * x) }, 0.0, Double.POSITIVE_INFINITY, 1 / l, 1 / l, "f(x) = λe^(−λx)")
            }
            "binom" -> {
                need(2, "Enter n and p")
                val n = p[0].toInt(); val q = p[1]
                if (n < 1 || n > 100000 || q <= 0 || q >= 1) throw CalcError("n must be a whole number from 1 and p between 0 and 1")
                val pmf = { k: Double -> if (k < 0 || k > n || k != floor(k)) 0.0 else exp(Special.lgamma(n + 1.0) - Special.lgamma(k + 1) - Special.lgamma(n - k + 1.0) + k * ln(q) + (n - k) * ln(1 - q)) }
                Dist("Binomial($n, ${fmt(q)})", true, pmf, { x -> 0.0 }, 0.0, n.toDouble(), n * q, sqrt(n * q * (1 - q)), "P(X = k) = C(n, k) p^k (1 − p)^(n − k)")
            }
            "poisson" -> {
                need(1, "Enter the average rate")
                val l = p[0]
                if (l <= 0 || l > 100000) throw CalcError("The rate must be above 0")
                val pmf = { k: Double -> if (k < 0 || k != floor(k)) 0.0 else exp(-l + k * ln(l) - Special.lgamma(k + 1)) }
                Dist("Poisson(${fmt(l)})", true, pmf, { x -> 0.0 }, 0.0, ceil(l + 12 * sqrt(l) + 30), l, sqrt(l), "P(X = k) = e^(−λ) λ^k ÷ k!")
            }
            else -> {
                need(1, "Enter p")
                val q = p[0]
                if (q <= 0 || q >= 1) throw CalcError("p must be between 0 and 1")
                val top = min(100000.0, ceil(60 / -ln(1 - q)) + 50)
                val pmf = { k: Double -> if (k < 1 || k != floor(k)) 0.0 else (1 - q).pow(k - 1) * q }
                Dist("Geometric(${fmt(q)})", true, pmf, { x -> 0.0 }, 1.0, top, 1 / q, sqrt(1 - q) / q, "P(X = k) = (1 − p)^(k − 1) p, the first success on try k")
            }
        }
    }

    private val dist: CalcTool = CalcTool(
        "distribution", "Distributions", "Normal, binomial, Poisson, uniform, exponential and geometric",
        listOf(
            ToolField(
                "k", "Distribution", ToolIn.CHOICE, default = "normal", options = listOf("normal" to "NORMAL", "binom" to "BINOMIAL", "poisson" to "POISSON", "uniform" to "UNIFORM", "expo" to "EXPONENTIAL", "geo" to "GEOMETRIC"),
                presets = mapOf(
                    "normal" to mapOf("p" to "0 1", "a" to "-1", "b" to "1", "q" to ""),
                    "binom" to mapOf("p" to "10 0.5", "a" to "3", "b" to "5", "q" to ""),
                    "poisson" to mapOf("p" to "4", "a" to "2", "b" to "6", "q" to ""),
                    "uniform" to mapOf("p" to "0 10", "a" to "2", "b" to "5", "q" to ""),
                    "expo" to mapOf("p" to "0.5", "a" to "0", "b" to "2", "q" to ""),
                    "geo" to mapOf("p" to "0.2", "a" to "1", "b" to "3", "q" to ""),
                ),
            ),
            ToolField(
                "p", "Parameters", ToolIn.LIST, "0 1", "0 1",
                labels = "k" to mapOf("normal" to "Mean and standard deviation", "binom" to "Tries n and chance of success p", "poisson" to "Average rate", "uniform" to "Lowest and highest value", "expo" to "Rate", "geo" to "Chance of success each try"),
            ),
            ToolField("a", "From (blank for no lower limit)", ToolIn.TEXT, "-1", "-1"),
            ToolField("b", "To (blank for no upper limit)", ToolIn.TEXT, "1", "1"),
            ToolField("q", "Or: the value below which this share lies, 0 to 1 (optional)", ToolIn.TEXT, "e.g. 0.95", ""),
        ),
    ) { f ->
        val ds = make(f.t("k"), Parse.list(f.t("p")).map { d(it) })
        val a = if (f.t("a").isEmpty()) Double.NEGATIVE_INFINITY else d(f.t("a"))
        val b = if (f.t("b").isEmpty()) Double.POSITIVE_INFINITY else d(f.t("b"))
        if (b < a) throw CalcError("To must not be below From")
        val ans = ArrayList<String>()
        val steps = ArrayList<String>()
        steps.add(ds.formula)
        val prob: Double
        val shaded = ArrayList<DoubleArray>()
        val chart: Chart
        val grips = ArrayList<Handle>()
        var move: ((Int, Double, Double) -> Map<String, String>)? = null
        if (ds.discrete) {
            val k0 = max(ceil(a), ds.lo)
            val k1 = min(floor(b), ds.hi)
            var s = 0.0
            var k = k0
            while (k <= k1) { s += ds.pdf(k); k += 1.0 }
            prob = min(1.0, s)
            val from = max(ds.lo, floor(ds.mean - 4 * ds.sd - 1))
            val to = min(ds.hi, ceil(ds.mean + 4 * ds.sd + 1))
            val ks = generateSequence(from) { it + 1 }.takeWhile { it <= to }.take(80).toList()
            chart = BarsChart(ks.map { fmt(it) }, ks.map { ds.pdf(it) }, false, emptyList(), ks.map { if (it in k0..k1) 2 else 0 })
            val i0 = ks.indexOfFirst { it >= k0 }
            val i1 = ks.indexOfLast { it <= k1 }
            if (i0 >= 0 && i1 >= i0) {
                grips.add(Handle(i0 + 0.5, ds.pdf(ks[i0]), 1))
                grips.add(Handle(i1 + 0.5, ds.pdf(ks[i1]), 1))
                move = { i, x, _ ->
                    val k = ks[floor(x).toInt().coerceIn(0, ks.size - 1)]
                    if (i == 0) mapOf("a" to fmt(min(k, k1))) else mapOf("b" to fmt(max(k, k0)))
                }
            }
            steps.add("Adds P(X = k) for every whole k from ${fmt(k0)} to ${fmt(k1)}")
            if (f.t("q").isNotEmpty()) {
                val q = d(f.t("q"))
                if (q <= 0 || q >= 1) throw CalcError("The share must be between 0 and 1")
                var c = 0.0
                var kk = ds.lo
                while (kk <= ds.hi && c < q) { c += ds.pdf(kk); if (c < q) kk += 1.0 }
                ans.add("Smallest k with P(X ≤ k) ≥ ${fmt(q)} = ${fmt(kk)}")
            }
        } else {
            prob = ds.cdf(b) - ds.cdf(a)
            val lo = if (ds.lo.isInfinite()) ds.mean - 4 * ds.sd else ds.lo - (ds.hi - ds.lo) * 0.1
            val hi = if (ds.hi.isInfinite()) ds.mean + 4 * ds.sd else ds.hi + (ds.hi - ds.lo) * 0.1
            val xlo = if (ds.name.startsWith("Exponential")) -ds.sd * 0.3 else lo
            val xhi = if (ds.name.startsWith("Exponential")) ds.mean + 5 * ds.sd else hi
            Special.shade(ds.pdf, max(a, xlo), min(b, xhi), shaded)
            chart = CurveChart(GNode { v -> ds.pdf(v[0]) }, xlo, xhi, emptyList(), emptyList(), shaded, true)
            grips.add(Handle(if (a.isInfinite()) xlo else a.coerceIn(xlo, xhi), ds.pdf(if (a.isInfinite()) xlo else a.coerceIn(xlo, xhi)), 1))
            grips.add(Handle(if (b.isInfinite()) xhi else b.coerceIn(xlo, xhi), ds.pdf(if (b.isInfinite()) xhi else b.coerceIn(xlo, xhi)), 1))
            move = { i, x, _ ->
                val v = x.coerceIn(xlo, xhi)
                if (i == 0) mapOf("a" to CalcFmt.put(min(v, b))) else mapOf("b" to CalcFmt.put(max(v, a)))
            }
            steps.add("The area under the curve between ${fmt(a)} and ${fmt(b)} is CDF(${fmt(b)}) − CDF(${fmt(a)})")
            if (f.t("q").isNotEmpty()) {
                val q = d(f.t("q"))
                if (q <= 0 || q >= 1) throw CalcError("The share must be between 0 and 1")
                val x = Special.invert(ds.cdf, q, if (ds.lo.isInfinite()) ds.mean - 40 * ds.sd else ds.lo, if (ds.hi.isInfinite()) ds.mean + 40 * ds.sd else ds.hi)
                ans.add("x with P(X ≤ x) = ${fmt(q)} is ${fmt(x)}")
            }
            if (ds.name.startsWith("Normal")) {
                val z = if (a.isInfinite()) "" else "z(${fmt(a)}) = ${fmt((a - ds.mean) / ds.sd)}"
                val z2 = if (b.isInfinite()) "" else "z(${fmt(b)}) = ${fmt((b - ds.mean) / ds.sd)}"
                steps.add("Standardise: z = (x − μ) ÷ σ. " + listOf(z, z2).filter { it.isNotEmpty() }.joinToString(", "))
            }
        }
        if (!(a.isInfinite() && b.isInfinite())) ans.add(0, "P(${if (a.isInfinite()) "X" else fmt(a) + " ≤ X"}${if (b.isInfinite()) "" else " ≤ " + fmt(b)}) = ${CalcFmt.num(prob, 8)}")
        ans.add("Mean = ${fmt(ds.mean)}")
        ans.add("Standard deviation = ${fmt(ds.sd)}")
        val out = ToolOut(ans, steps, emptyList(), chart)
        move?.let { out.draggable(grips, it) } ?: out
    }

    private val bayes: CalcTool = CalcTool(
        "bayes", "Bayes' theorem", "Chance of A once B has happened",
        listOf(
            ToolField("pa", "P(A), how common A is", ToolIn.TEXT, "0.01", "0.01"),
            ToolField("pba", "P(B | A), chance of B when A is true", ToolIn.TEXT, "0.95", "0.95"),
            ToolField("pbn", "P(B | not A), chance of B when A is false", ToolIn.TEXT, "0.05", "0.05"),
        ),
    ) { f ->
        val pa = Frac.parse(f.t("pa"))
        val pba = Frac.parse(f.t("pba"))
        val pbn = Frac.parse(f.t("pbn"))
        for (x in listOf(pa, pba, pbn)) if (x < Frac.ZERO || x > Frac.ONE) throw CalcError("Chances must be from 0 to 1")
        val pb = pba * pa + pbn * (Frac.ONE - pa)
        if (pb.signum == 0) throw CalcError("B can never happen with these numbers")
        val post = pba * pa / pb
        val tp = pba * pa * Frac.of(10000)
        val fp = pbn * (Frac.ONE - pa) * Frac.of(10000)
        ToolOut(
            listOf("P(A | B) = ${post.dec(8)}", "P(B) = ${pb.dec(8)}", "P(not A | B) = ${(Frac.ONE - post).dec(8)}"),
            listOf(
                "P(A | B) = P(B | A) × P(A) ÷ P(B)",
                "P(B) = P(B | A) × P(A) + P(B | not A) × P(not A) = ${pb.dec(8)}",
                "Out of 10000 cases: ${tp.dec(6)} have A and B, ${fp.dec(6)} have B without A.",
            ),
            emptyList(),
            BarsChart(listOf("A and B", "B only"), listOf(tp.toDouble(), fp.toDouble())),
        )
    }

    private val expected: CalcTool = CalcTool(
        "expected", "Expected value", "Mean, variance and spread from values and their chances",
        listOf(
            ToolField("x", "Values", ToolIn.LIST, "1 2 3 4 5 6", "1 2 3 4 5 6"),
            ToolField("p", "Chances (blank if all equal)", ToolIn.LIST, "1/6 1/6 1/6 1/6 1/6 1/6", ""),
        ),
    ) { f ->
        val xs = Parse.fracs(f.t("x"))
        if (xs.size < 2 || xs.size > 40) throw CalcError("Enter 2 to 40 values")
        val ps = if (f.t("p").isEmpty()) xs.map { Frac.of(1L) / Frac.of(xs.size.toLong()) } else Parse.fracs(f.t("p"))
        if (ps.size != xs.size) throw CalcError("Give one chance for each value")
        val total = ps.fold(Frac.ZERO) { a, b -> a + b }
        if (total != Frac.ONE) throw CalcError("The chances add up to ${total.plain()}, they must make 1")
        if (ps.any { it < Frac.ZERO }) throw CalcError("A chance can't be negative")
        var e = Frac.ZERO
        var e2 = Frac.ZERO
        for (i in xs.indices) { e += xs[i] * ps[i]; e2 += xs[i] * xs[i] * ps[i] }
        val v = e2 - e * e
        ToolOut(
            listOf("E(X) = ${e.full()}", "Variance = ${v.full()}", "Standard deviation = ${fmt(sqrt(v.toDouble()))}"),
            listOf("E(X) = Σ x × P(x)", "Var(X) = E(X²) − E(X)² = ${e2.plain()} − ${(e * e).plain()}"),
            emptyList(),
            BarsChart(xs.map { it.plain() }, ps.map { it.toDouble() }),
        )
    }

    val group: ToolGroup = ToolGroup("PROBABILITY", "tool_prob", listOf(dist, bayes, expected))
}

/** Hypothesis tests and confidence intervals. */
object InferTools {
    private fun fmt(d: Double): String = CalcFmt.num(d, 6)

    private fun nums(t: String): List<Double> = Parse.fracs(t).map { it.toDouble() }

    private fun mean(x: List<Double>): Double = x.sum() / x.size

    private fun sd(x: List<Double>): Double {
        val m = mean(x)
        return sqrt(x.sumOf { (it - m) * (it - m) } / (x.size - 1))
    }

    private fun alphaOf(t: String): Double {
        val a = Frac.parse(t.ifEmpty { "0.05" }).toDouble()
        if (a <= 0 || a >= 0.5) throw CalcError("The significance level must be between 0 and 0.5, such as 0.05")
        return a
    }

    private fun verdict(p: Double, alpha: Double): String =
        if (p < alpha) "p < ${fmt(alpha)}: reject the null hypothesis" else "p ≥ ${fmt(alpha)}: not enough evidence to reject the null hypothesis"

    private fun pvalue(cdf: (Double) -> Double, stat: Double, tail: String): Double = when (tail) {
        "left" -> cdf(stat)
        "right" -> 1 - cdf(stat)
        else -> 2 * min(cdf(stat), 1 - cdf(stat))
    }

    private fun curve(pdf: (Double) -> Double, stat: Double, tail: String, xlo: Double, xhi: Double, crit: Double?): Chart {
        val sh = ArrayList<DoubleArray>()
        when (tail) {
            "left" -> Special.shade(pdf, xlo, min(stat, xhi), sh)
            "right" -> Special.shade(pdf, max(stat, xlo), xhi, sh)
            else -> { Special.shade(pdf, xlo, min(-abs(stat), xhi), sh); Special.shade(pdf, max(abs(stat), xlo), xhi, sh) }
        }
        val pts = listOf(doubleArrayOf(stat, pdf(stat), 1.0))
        return CurveChart(GNode { v -> pdf(v[0]) }, xlo, xhi, pts, emptyList(), sh, true)
    }

    private val test: CalcTool = CalcTool(
        "test", "Hypothesis test", "t, z, proportion, paired and chi-square tests with the p-value",
        listOf(
            ToolField(
                "k", "Test", ToolIn.CHOICE, default = "t1", options = listOf("t1" to "ONE SAMPLE t", "t2" to "TWO SAMPLE t", "tp" to "PAIRED t", "z" to "z TEST", "prop" to "PROPORTION", "chi" to "CHI-SQUARE"),
                presets = mapOf(
                    "t1" to mapOf("a" to "5.1 4.9 5.6 5.8 6.1 5.3 5.9", "b" to "", "mu" to "5"),
                    "t2" to mapOf("a" to "5 6 7 8 9", "b" to "4 5 5 6 6", "mu" to ""),
                    "tp" to mapOf("a" to "5 6 7 8 9", "b" to "4 5 5 6 6", "mu" to ""),
                    "z" to mapOf("a" to "52 10 25", "b" to "", "mu" to "50"),
                    "prop" to mapOf("a" to "60 100", "b" to "", "mu" to "0.5"),
                    "chi" to mapOf("a" to "10 20 30", "b" to "", "mu" to ""),
                ),
            ),
            ToolField(
                "a", "Data", ToolIn.LIST, "5.1 4.9 5.6 5.8 6.1 5.3 5.9", "5.1 4.9 5.6 5.8 6.1 5.3 5.9",
                labels = "k" to mapOf("t1" to "Numbers", "t2" to "First sample", "tp" to "Before", "z" to "Sample mean, known sd, number in sample", "prop" to "Successes, tries", "chi" to "Observed counts"),
            ),
            ToolField(
                "b", "Second list", ToolIn.LIST, "", "",
                labels = "k" to mapOf("t1" to "Not used", "t2" to "Second sample", "tp" to "After", "z" to "Not used", "prop" to "Not used", "chi" to "Expected counts (blank for equal)"),
            ),
            ToolField(
                "mu", "Value to test against", ToolIn.TEXT, "5", "5",
                labels = "k" to mapOf("t1" to "Mean to test against", "t2" to "Not used", "tp" to "Not used", "z" to "Mean to test against", "prop" to "Proportion to test against, 0 to 1", "chi" to "Not used"),
            ),
            ToolField("tail", "Alternative", ToolIn.CHOICE, default = "two", options = listOf("two" to "DIFFERENT", "left" to "LESS", "right" to "GREATER")),
            ToolField("al", "Significance level", ToolIn.TEXT, "0.05", "0.05"),
        ),
    ) { f ->
        val alpha = alphaOf(f.t("al"))
        val tail = f.t("tail")
        val kind = f.t("k")
        val mu = if (f.t("mu").isEmpty()) 0.0 else Frac.parse(f.t("mu")).toDouble()
        val a = nums(f.t("a"))
        val steps = ArrayList<String>()
        val ans = ArrayList<String>()
        val stat: Double
        val p: Double
        val chart: Chart
        val sym = when (tail) { "left" -> "<"; "right" -> ">"; else -> "≠" }
        when (kind) {
            "t1", "tp", "t2" -> {
                val x: List<Double>
                val y: List<Double>?
                if (kind == "tp") {
                    val b = nums(f.t("b"))
                    if (a.size != b.size) throw CalcError("Paired samples need the same count")
                    x = a.indices.map { a[it] - b[it] }
                    y = null
                    steps.add("Work with the differences: ${x.take(8).joinToString(", ") { fmt(it) }}${if (x.size > 8) ", …" else ""}")
                } else {
                    x = a
                    y = if (kind == "t2") nums(f.t("b")) else null
                }
                if (x.size < 2 || (y != null && y.size < 2)) throw CalcError("Each sample needs at least 2 numbers")
                val df: Double
                if (y == null) {
                    val n = x.size
                    val s = sd(x)
                    if (s == 0.0) throw CalcError("All the numbers are the same")
                    val target = if (kind == "tp") 0.0 else mu
                    stat = (mean(x) - target) / (s / sqrt(n.toDouble()))
                    df = n - 1.0
                    steps.add("t = (x̄ − μ₀) ÷ (s ÷ √n) = (${fmt(mean(x))} − ${fmt(target)}) ÷ (${fmt(s)} ÷ √$n)")
                    ans.add("Mean = ${fmt(mean(x))}")
                    ans.add("Sample sd = ${fmt(s)}")
                } else {
                    val v1 = sd(x).pow(2) / x.size
                    val v2 = sd(y).pow(2) / y.size
                    if (v1 + v2 == 0.0) throw CalcError("All the numbers are the same")
                    stat = (mean(x) - mean(y)) / sqrt(v1 + v2)
                    df = (v1 + v2).pow(2) / (v1.pow(2) / (x.size - 1) + v2.pow(2) / (y.size - 1))
                    steps.add("Welch's t = (x̄₁ − x̄₂) ÷ √(s₁²÷n₁ + s₂²÷n₂)")
                    ans.add("Means = ${fmt(mean(x))} and ${fmt(mean(y))}")
                }
                p = pvalue({ t -> Special.tCdf(t, df) }, stat, tail)
                ans.add(0, "t = ${fmt(stat)}")
                ans.add("Degrees of freedom = ${fmt(df)}")
                val w = max(4.0, abs(stat) + 1.5)
                chart = curve({ t -> Special.tPdf(t, df) }, stat, tail, -w, w, null)
            }
            "z" -> {
                if (a.size < 3) throw CalcError("Enter the sample mean, the known sd and n")
                val n = a[2]
                if (n < 1 || a[1] <= 0) throw CalcError("n must be at least 1 and sd above 0")
                stat = (a[0] - mu) / (a[1] / sqrt(n))
                p = pvalue({ z -> Special.normCdf(z) }, stat, tail)
                steps.add("z = (x̄ − μ₀) ÷ (σ ÷ √n) = (${fmt(a[0])} − ${fmt(mu)}) ÷ (${fmt(a[1])} ÷ √${fmt(n)})")
                ans.add("z = ${fmt(stat)}")
                val w = max(4.0, abs(stat) + 1.5)
                chart = curve({ z -> Special.normPdf(z) }, stat, tail, -w, w, null)
            }
            "prop" -> {
                if (a.size < 2) throw CalcError("Enter the successes and the number of tries")
                val x = a[0]; val n = a[1]
                if (n < 1 || x < 0 || x > n) throw CalcError("Successes can't be more than the tries")
                if (mu <= 0 || mu >= 1) throw CalcError("The proportion to test against must be between 0 and 1")
                val ph = x / n
                stat = (ph - mu) / sqrt(mu * (1 - mu) / n)
                p = pvalue({ z -> Special.normCdf(z) }, stat, tail)
                steps.add("z = (p̂ − p₀) ÷ √(p₀(1 − p₀) ÷ n), with p̂ = ${fmt(ph)}")
                ans.add("z = ${fmt(stat)}")
                ans.add("Sample proportion = ${fmt(ph)}")
                val w = max(4.0, abs(stat) + 1.5)
                chart = curve({ z -> Special.normPdf(z) }, stat, tail, -w, w, null)
            }
            else -> {
                if (a.size < 2) throw CalcError("Enter at least two counts")
                val total = a.sum()
                val e = if (f.t("b").isEmpty()) a.map { total / a.size } else nums(f.t("b"))
                if (e.size != a.size) throw CalcError("Give one expected count for each observed count")
                if (e.any { it <= 0 }) throw CalcError("Expected counts must be above 0")
                val es = e.map { it * total / e.sum() }
                stat = a.indices.sumOf { (a[it] - es[it]).pow(2) / es[it] }
                val df = a.size - 1.0
                p = 1 - Special.chiCdf(stat, df)
                steps.add("χ² = Σ (observed − expected)² ÷ expected")
                steps.add("Expected: ${es.joinToString(", ") { fmt(it) }}")
                ans.add("χ² = ${fmt(stat)}")
                ans.add("Degrees of freedom = ${fmt(df)}")
                val sh = ArrayList<DoubleArray>()
                val hi = max(stat * 1.6, df * 2 + 10)
                Special.shade({ x -> Special.chiPdf(x, df) }, stat, hi, sh)
                chart = CurveChart(GNode { v -> Special.chiPdf(v[0], df) }, 0.0, hi, listOf(doubleArrayOf(stat, Special.chiPdf(stat, df), 1.0)), emptyList(), sh, true)
                ans.add("p-value = ${CalcFmt.num(p, 4)}")
                ans.add(verdict(p, alpha))
                return@CalcTool ToolOut(ans, steps, emptyList(), chart)
            }
        }
        if (kind in listOf("t1", "z", "prop")) steps.add(0, "Null hypothesis: the value is ${fmt(mu)}. Alternative: it is $sym ${fmt(mu)}.")
        ans.add("p-value = ${CalcFmt.num(p, 4)}")
        ans.add(verdict(p, alpha))
        val out = ToolOut(ans, steps, emptyList(), chart)
        if (kind == "z") {
            val sd = a[1]; val n = a[2]
            out.draggable(listOf(Handle(stat, Special.normPdf(stat), 1))) { _, x, _ -> mapOf("a" to CalcFmt.put(mu + x * sd / sqrt(n)) + " " + fmt(sd) + " " + fmt(n)) }
        } else if (kind == "prop") {
            val n = a[1]
            out.draggable(listOf(Handle(stat, Special.normPdf(stat), 1))) { _, x, _ ->
                val hits = Math.round(mu * n + x * sqrt(mu * (1 - mu) * n)).coerceIn(0L, n.toLong())
                mapOf("a" to "$hits " + fmt(n))
            }
        } else out
    }

    private val ci: CalcTool = CalcTool(
        "ci", "Confidence interval", "A range for the true mean, from your numbers",
        listOf(
            ToolField("a", "Numbers", ToolIn.LIST, "5.1 4.9 5.6 5.8 6.1 5.3 5.9", "5.1 4.9 5.6 5.8 6.1 5.3 5.9"),
            ToolField("c", "Confidence, in percent", ToolIn.TEXT, "95", "95"),
        ),
    ) { f ->
        val x = nums(f.t("a"))
        if (x.size < 2) throw CalcError("Enter at least 2 numbers")
        val c = Frac.parse(f.t("c")).toDouble()
        if (c <= 50 || c >= 100) throw CalcError("Confidence must be between 50 and 100")
        val n = x.size
        val s = sd(x)
        val df = n - 1.0
        val tcrit = Special.invert({ t -> Special.tCdf(t, df) }, 1 - (1 - c / 100) / 2, 0.0, 200.0)
        val moe = tcrit * s / sqrt(n.toDouble())
        val m = mean(x)
        val w = max(4.0, tcrit + 1.5)
        val sh = ArrayList<DoubleArray>()
        Special.shade({ t -> Special.tPdf(t, df) }, -tcrit, tcrit, sh)
        ToolOut(
            listOf("${fmt(c)}% interval = ${fmt(m - moe)} to ${fmt(m + moe)}", "Mean = ${fmt(m)}", "Margin of error = ${fmt(moe)}"),
            listOf("Interval = x̄ ± t × s ÷ √n", "s = ${fmt(s)}, n = $n, t(${n - 1}) = ${fmt(tcrit)}"),
            emptyList(),
            CurveChart(GNode { v -> Special.tPdf(v[0], df) }, -w, w, emptyList(), emptyList(), sh, true),
        )
    }

    val group: ToolGroup = ToolGroup("TESTS", "tool_prob", listOf(test, ci))
}
