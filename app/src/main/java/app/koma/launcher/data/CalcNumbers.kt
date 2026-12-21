package app.koma.launcher.data

import java.math.BigInteger

private fun big(v: Long): BigInteger = BigInteger.valueOf(v)

/** HCF, LCM, primes, factorials, counting, fractions and modular arithmetic. */
object NumberTools {
    /** Euclid's method laid out as long division, one block per pair. Returns the HCF. */
    private fun euclidTable(a: BigInteger, b: BigInteger, out: MutableList<String>): BigInteger {
        var x = a.max(b)
        var y = a.min(b)
        var indent = 0
        out.add("HCF of $a and $b")
        while (y.signum() != 0) {
            val q = x / y
            val prod = q * y
            val r = x % y
            val pad = " ".repeat(indent)
            out.add("$pad$y ) $x ( $q")
            val under = indent + y.toString().length + 3
            val xs = x.toString().length
            out.add(" ".repeat(under + xs - prod.toString().length) + prod)
            out.add(" ".repeat(under) + "─".repeat(xs))
            out.add(" ".repeat(under + xs - r.toString().length) + r)
            indent = under + xs - r.toString().length
            x = y
            y = r
        }
        out.add("Last divisor = $x")
        return x
    }

    /** Pollard's rho: a factor of the composite [n], or null when the step budget [left] runs out. */
    private fun rho(n: BigInteger, left: IntArray): BigInteger? {
        if (n.mod(big(2)).signum() == 0) return big(2)
        var c = 1L
        while (left[0] > 0) {
            var x = big(2)
            var y = big(2)
            var d = BigInteger.ONE
            val bc = big(c)
            while (d == BigInteger.ONE) {
                var q = BigInteger.ONE
                for (k in 0 until 64) {
                    x = (x * x + bc).mod(n)
                    y = (y * y + bc).mod(n)
                    y = (y * y + bc).mod(n)
                    q = (q * (x - y).abs()).mod(n)
                }
                left[0] -= 64
                d = q.gcd(n)
                if (left[0] <= 0 && d == BigInteger.ONE) return null
            }
            if (d != n) return d
            c++
        }
        return null
    }

    private fun split(n: BigInteger, out: MutableMap<BigInteger, Int>, left: IntArray): Boolean {
        if (n == BigInteger.ONE) return true
        if (n.isProbablePrime(30)) { out[n] = (out[n] ?: 0) + 1; return true }
        val d = rho(n, left) ?: return false
        return split(d, out, left) && split(n / d, out, left)
    }

    /** The prime factors of [n] with their counts, or null when [n] is too hard to factor quickly. */
    private fun factorsOf(n: BigInteger, left: IntArray): Map<BigInteger, Int>? {
        val out = java.util.TreeMap<BigInteger, Int>()
        var m = n
        var p = 2L
        while (p < 20_000L && m > BigInteger.ONE) {
            val bp = big(p)
            while (m.mod(bp).signum() == 0) { out[bp] = (out[bp] ?: 0) + 1; m /= bp }
            p += if (p == 2L) 1 else 2
        }
        return if (split(m, out, left)) out else null
    }

    /** The prime-division ladder for the LCM. Returns null when the numbers are too many or too hard to factor to lay out. */
    private fun ladder(xs: List<BigInteger>, out: MutableList<String>): List<BigInteger>? {
        if (xs.size > 12) return null
        val left = intArrayOf(600_000)
        var cur = xs
        val all = java.util.TreeSet<BigInteger>()
        for (x in cur) all.addAll((factorsOf(x, left) ?: return null).keys)
        val used = ArrayList<BigInteger>()
        val rows = ArrayList<Pair<String, List<BigInteger>>>()
        for (p in all) {
            while (cur.any { it.mod(p).signum() == 0 }) {
                if (rows.size > 120) return null
                rows.add(p.toString() to cur)
                cur = cur.map { if (it.mod(p).signum() == 0) it / p else it }
                used.add(p)
            }
        }
        rows.add("" to cur)
        val w = xs.indices.map { c -> rows.maxOf { r -> r.second[c].toString().length } }
        val pw = rows.maxOf { it.first.length }
        for ((p, nums) in rows) out.add(p.padStart(pw) + " │ " + nums.withIndex().joinToString("  ") { (c, v) -> v.toString().padStart(w[c]) })
        return used
    }

    private val hcfLcm: CalcTool = CalcTool(
        "hcflcm", "HCF and LCM", "Also called GCD and GCF, for two or more numbers",
        listOf(ToolField("nums", "Numbers", ToolIn.LIST, "12, 18, 24", "12, 18, 24")),
    ) { f ->
        val xs = Parse.ints(f.t("nums"))
        if (xs.size < 2) throw CalcError("Enter at least two numbers")
        if (xs.size > 30) throw CalcError("Up to 30 numbers")
        if (xs.any { it.signum() <= 0 }) throw CalcError("Use numbers above zero")
        val steps = ArrayList<String>()
        val table = ArrayList<String>()
        var g = xs[0]
        var l = xs[0]
        for (i in 1 until xs.size) {
            val b = xs[i]
            if (table.isNotEmpty()) table.add("")
            val gcd = euclidTable(g, b, table)
            val lcm = l / l.gcd(b) * b
            steps.add("LCM of $l and $b = $l × $b ÷ ${l.gcd(b)} = $lcm")
            g = gcd
            l = lcm
        }
        steps.add(0, "HCF: divide the bigger number by the smaller, then the smaller by the remainder, until the remainder is 0. The last divisor is the HCF.")
        if (xs.size > 2) steps.add(1, "With more than two numbers, the HCF and LCM are found two at a time, carrying the result forward.")
        val lad = ArrayList<String>()
        val primes = ladder(xs, lad)
        if (primes != null) {
            table.add("")
            table.add("LCM by division")
            table.addAll(lad)
            steps.add("LCM by division: divide by a prime that goes into at least one number, carry down the rest, and stop when every number is 1. The LCM is the product of the divisors: ${primes.joinToString(" × ")} = $l")
        } else {
            steps.add("The division table for the LCM is left out because these numbers have too many digits to split into primes quickly. The LCM above is still exact.")
        }
        ToolOut(listOf("HCF = $g", "LCM = $l"), steps, table)
    }

    private fun divisors(n: BigInteger): List<BigInteger> {
        val v = n.toLong()
        val out = ArrayList<Long>()
        var i = 1L
        while (i * i <= v) {
            if (v % i == 0L) { out.add(i); if (i != v / i) out.add(v / i) }
            i++
        }
        return out.sorted().map { big(it) }
    }

    private val primeFactors: CalcTool = CalcTool(
        "factors", "Prime factors", "Prime factorisation, divisors and their sum",
        listOf(ToolField("n", "Number", ToolIn.TEXT, "360", "360")),
    ) { f ->
        val n = Parse.int(f.t("n"))
        if (n < big(2)) throw CalcError("Enter a whole number from 2")
        if (n > big(1_000_000_000_000_000L)) throw CalcError("Up to 15 digits")
        var m = n.toLong()
        val fs = LinkedHashMap<Long, Int>()
        val steps = ArrayList<String>()
        var p = 2L
        while (p * p <= m) {
            while (m % p == 0L) {
                steps.add("$m ÷ $p = ${m / p}")
                m /= p
                fs[p] = (fs[p] ?: 0) + 1
            }
            p += if (p == 2L) 1 else 2
        }
        if (m > 1) {
            steps.add("$m is prime")
            fs[m] = (fs[m] ?: 0) + 1
        }
        val product = fs.entries.joinToString(" × ") { (pr, e) -> if (e > 1) "$pr${CalcFmt.sup(e)}" else "$pr" }
        var count = BigInteger.ONE
        var sum = BigInteger.ONE
        for ((pr, e) in fs) {
            count *= big((e + 1).toLong())
            sum *= (big(pr).pow(e + 1) - BigInteger.ONE) / (big(pr) - BigInteger.ONE)
        }
        val answer = ArrayList<String>()
        answer.add(if (fs.size == 1 && fs.values.first() == 1) "Result = $n is prime" else "$n = $product")
        answer.add("Number of divisors = $count")
        answer.add("Sum of divisors = $sum")
        if (count <= big(64)) steps.add("Divisors: " + divisors(n).joinToString(", "))
        ToolOut(answer, steps)
    }

    private val primeCheck: CalcTool = CalcTool(
        "prime", "Is it prime?", "Test a number, with the primes either side",
        listOf(ToolField("n", "Number", ToolIn.TEXT, "97", "97")),
    ) { f ->
        val n = Parse.int(f.t("n"))
        if (n.signum() < 0) throw CalcError("Use zero or a positive number")
        if (n.bitLength() > 133) throw CalcError("Up to 40 digits")
        val prime = n.isProbablePrime(50)
        val answer = ArrayList<String>()
        val steps = ArrayList<String>()
        answer.add("Prime = " + if (prime) "Yes" else "No")
        if (!prime && n > big(3) && n <= big(1_000_000_000_000_000L)) {
            var p = 2L
            val v = n.toLong()
            while (p * p <= v && v % p != 0L) p += if (p == 2L) 1 else 2
            if (v % p == 0L) steps.add("$n = $p × ${v / p}")
        }
        answer.add("Next prime = ${n.nextProbablePrime()}")
        if (n > big(2)) {
            var q = n - BigInteger.ONE
            while (q > big(1) && !q.isProbablePrime(50)) q -= BigInteger.ONE
            answer.add("Previous prime = $q")
        }
        ToolOut(answer, steps)
    }

    private val factorial: CalcTool = CalcTool(
        "factorial", "Factorial", "n! for n up to 1000",
        listOf(ToolField("n", "n", ToolIn.TEXT, "10", "10")),
    ) { f ->
        val n = Parse.small(f.t("n"), 0, 1000, "n")
        var r = BigInteger.ONE
        for (i in 2..n) r *= big(i.toLong())
        val s = r.toString()
        val answer = ArrayList<String>()
        if (s.length <= 40) answer.add("$n! = $s")
        else answer.add("$n! = ${s[0]}.${s.substring(1, 10)} × 10${CalcFmt.sup(s.length - 1)}")
        answer.add("Digits = ${s.length}")
        val steps = ArrayList<String>()
        steps.add(if (n <= 12) (n downTo 1).joinToString(" × ").ifEmpty { "1" } + " = $s" else "Full value: $s")
        ToolOut(answer, steps)
    }

    private val combos: CalcTool = CalcTool(
        "ncr", "Permutations and combinations", "nPr, nCr and combinations with repeats",
        listOf(ToolField("n", "n (items)", ToolIn.TEXT, "10", "10"), ToolField("r", "r (chosen)", ToolIn.TEXT, "3", "3")),
    ) { f ->
        val n = Parse.small(f.t("n"), 0, 5000, "n")
        val r = Parse.small(f.t("r"), 0, 5000, "r")
        if (r > n) throw CalcError("r cannot be more than n")
        var perm = BigInteger.ONE
        for (i in 0 until r) perm *= big((n - i).toLong())
        var rf = BigInteger.ONE
        for (i in 2..r) rf *= big(i.toLong())
        val comb = perm / rf
        var rep = BigInteger.ONE
        val top = n + r - 1
        if (n > 0) {
            for (i in 0 until r) rep = rep * big((top - i).toLong()) / big((i + 1).toLong())
        } else if (r > 0) rep = BigInteger.ZERO
        ToolOut(
            listOf("P($n, $r) = $perm", "C($n, $r) = $comb", "C with repeats = $rep"),
            listOf(
                "nPr = n! ÷ (n − r)! = $perm",
                "nCr = nPr ÷ r! = $perm ÷ $rf = $comb",
                "With repeats: C(n + r − 1, r) = C($top, $r) = $rep",
            ),
        )
    }

    private fun mixed(v: Frac): String {
        if (v.isInt || v.abs() < Frac.ONE) return v.toString()
        val whole = v.n.abs() / v.d
        val rest = v.n.abs() % v.d
        return (if (v.signum < 0) "-" else "") + "$whole $rest/${v.d}"
    }

    private val fraction: CalcTool = CalcTool(
        "fraction", "Simplify a fraction", "Lowest terms, mixed number, decimal and percent",
        listOf(ToolField("a", "Fraction or decimal", ToolIn.TEXT, "18/24", "18/24")),
    ) { f ->
        val text = f.t("a")
        val v = Frac.parse(text)
        val steps = ArrayList<String>()
        val parts = text.split("/")
        if (parts.size == 2) {
            val a = runCatching { Parse.int(parts[0]) }.getOrNull()
            val b = runCatching { Parse.int(parts[1]) }.getOrNull()
            if (a != null && b != null && b.signum() != 0) {
                val g = a.gcd(b)
                steps.add("HCF of ${a.abs()} and ${b.abs()} is $g")
                steps.add("$a ÷ $g = ${a / g}, $b ÷ $g = ${b / g}")
            }
        }
        val answer = arrayListOf("Simplified = $v")
        if (!v.isInt && v.abs() > Frac.ONE) answer.add("Mixed number = ${mixed(v)}")
        answer.add("Decimal = ${v.dec(12)}")
        answer.add("Percent = ${(v * Frac.of(100)).dec(10)}%")
        ToolOut(answer, steps)
    }

    private val fracCalc: CalcTool = CalcTool(
        "fraccalc", "Fraction calculator", "Add, subtract, multiply or divide fractions",
        listOf(
            ToolField("a", "First", ToolIn.TEXT, "1/2", "1/2"),
            ToolField("op", "Operation", ToolIn.CHOICE, default = "+", options = listOf("+" to "ADD", "-" to "SUBTRACT", "*" to "MULTIPLY", "/" to "DIVIDE")),
            ToolField("b", "Second", ToolIn.TEXT, "3/4", "3/4"),
        ),
    ) { f ->
        val a = Frac.parse(f.t("a"))
        val b = Frac.parse(f.t("b"))
        val op = f.t("op")
        val r = when (op) { "-" -> a - b; "*" -> a * b; "/" -> a / b; else -> a + b }
        val symbol = when (op) { "-" -> "−"; "*" -> "×"; "/" -> "÷"; else -> "+" }
        val steps = ArrayList<String>()
        steps.add("$a $symbol $b")
        if ((op == "+" || op == "-") && a.d != b.d) {
            val l = a.d * b.d / a.d.gcd(b.d)
            steps.add("Common denominator: $l")
            steps.add("${a.n * (l / a.d)}/$l $symbol ${b.n * (l / b.d)}/$l")
        }
        steps.add("= $r")
        val answer = arrayListOf("Result = $r")
        if (!r.isInt) {
            if (r.abs() > Frac.ONE) answer.add("Mixed number = ${mixed(r)}")
            answer.add("Decimal = ${r.dec(12)}")
        }
        ToolOut(answer, steps)
    }

    private val modular: CalcTool = CalcTool(
        "modular", "Modular arithmetic", "Remainders, powers and inverses",
        listOf(
            ToolField("a", "a", ToolIn.TEXT, "7", "7"),
            ToolField("b", "Power b", ToolIn.TEXT, "128", "128"),
            ToolField("m", "Modulus m", ToolIn.TEXT, "13", "13"),
        ),
    ) { f ->
        val a = Parse.int(f.t("a"))
        val b = Parse.int(f.t("b"))
        val m = Parse.int(f.t("m"))
        if (m.signum() <= 0) throw CalcError("The modulus must be above zero")
        if (b.signum() < 0) throw CalcError("The power must be zero or more")
        val answer = arrayListOf("a mod m = ${a.mod(m)}", "a^b mod m = ${a.modPow(b, m)}")
        val inv = try { a.modInverse(m).toString() } catch (e: ArithmeticException) { "none, a and m share a factor" }
        answer.add("Inverse of a mod m = $inv")
        ToolOut(answer, listOf("a^b is worked by repeated squaring, keeping only the remainder after each step."))
    }

    val group: ToolGroup = ToolGroup("NUMBER THEORY", "tool_number", listOf(hcfLcm, primeFactors, primeCheck, factorial, combos, fraction, fracCalc, modular))
}

/** Statistics, regression, sequences and the binomial distribution. */
object StatsTools {
    private fun median(s: List<Frac>): Frac {
        val n = s.size
        return if (n % 2 == 1) s[n / 2] else (s[n / 2 - 1] + s[n / 2]) / Frac.of(2)
    }

    private fun sqrtText(v: Frac): String = CalcFmt.num(Math.sqrt(v.toDouble()))

    private val describe: CalcTool = CalcTool(
        "describe", "Descriptive statistics", "Mean, median, mode, spread and quartiles",
        listOf(ToolField("xs", "Numbers", ToolIn.LIST, "4, 8, 15, 16, 23, 42", "4, 8, 15, 16, 23, 42")),
    ) { f ->
        val xs = Parse.fracs(f.t("xs"))
        if (xs.isEmpty()) throw CalcError("Enter some numbers")
        if (xs.size > 2000) throw CalcError("Up to 2000 numbers")
        val n = xs.size
        val s = xs.sorted()
        val sum = xs.fold(Frac.ZERO) { a, b -> a + b }
        val mean = sum / Frac.of(n.toLong())
        val counts = LinkedHashMap<Frac, Int>()
        for (x in s) counts[x] = (counts[x] ?: 0) + 1
        val top = counts.values.max()
        val modes = if (top > 1) counts.filter { it.value == top }.keys.joinToString(", ") { it.plain() } else "none"
        val ss = xs.fold(Frac.ZERO) { a, x -> a + (x - mean) * (x - mean) }
        val answer = arrayListOf(
            "Count = $n", "Sum = ${sum.plain()}", "Mean = ${mean.plain()}", "Median = ${median(s).plain()}", "Mode = $modes",
            "Smallest = ${s.first().plain()}", "Largest = ${s.last().plain()}", "Range = ${(s.last() - s.first()).plain()}",
        )
        val steps = ArrayList<String>()
        steps.add("Sorted: " + s.joinToString(", ") { it.plain() })
        steps.add("Mean = sum ÷ n = ${sum.plain()} ÷ $n = ${mean.plain()}")
        if (n >= 2) {
            val lower = s.subList(0, n / 2)
            val upper = s.subList((n + 1) / 2, n)
            val q1 = median(lower)
            val q3 = median(upper)
            answer.add("Lower quartile = ${q1.plain()}")
            answer.add("Upper quartile = ${q3.plain()}")
            answer.add("Interquartile range = ${(q3 - q1).plain()}")
            steps.add("Quartiles are the medians of the lower and upper halves (the middle value is left out when n is odd)")
        }
        steps.add("Sum of squared differences = Σ(x − mean)² = ${ss.plain()}")
        val pv = ss / Frac.of(n.toLong())
        answer.add("Variance (population) = ${pv.plain()}")
        answer.add("Std deviation (population) = ${sqrtText(pv)}")
        steps.add("Population variance = ${ss.plain()} ÷ $n")
        if (n >= 2) {
            val sv = ss / Frac.of((n - 1).toLong())
            answer.add("Variance (sample) = ${sv.plain()}")
            answer.add("Std deviation (sample) = ${sqrtText(sv)}")
            steps.add("Sample variance = ${ss.plain()} ÷ ${n - 1}")
        }
        ToolOut(answer, steps)
    }

    private val regression: CalcTool = CalcTool(
        "regression", "Linear regression", "Best-fit line and correlation for pairs of numbers",
        listOf(
            ToolField("xs", "x values", ToolIn.LIST, "1, 2, 3, 4, 5", "1, 2, 3, 4, 5"),
            ToolField("ys", "y values", ToolIn.LIST, "2, 4, 5, 4, 5", "2, 4, 5, 4, 5"),
            ToolField("at", "Predict y at x (optional)", ToolIn.TEXT, "6"),
        ),
    ) { f ->
        val xs = Parse.fracs(f.t("xs"))
        val ys = Parse.fracs(f.t("ys"))
        if (xs.size != ys.size) throw CalcError("Give the same number of x and y values")
        if (xs.size < 2) throw CalcError("Enter at least two pairs")
        val n = Frac.of(xs.size.toLong())
        val sx = xs.fold(Frac.ZERO) { a, b -> a + b }
        val sy = ys.fold(Frac.ZERO) { a, b -> a + b }
        val sxy = xs.indices.fold(Frac.ZERO) { a, i -> a + xs[i] * ys[i] }
        val sxx = xs.fold(Frac.ZERO) { a, b -> a + b * b }
        val syy = ys.fold(Frac.ZERO) { a, b -> a + b * b }
        val dx = n * sxx - sx * sx
        val dy = n * syy - sy * sy
        if (dx.signum == 0) throw CalcError("The x values are all the same")
        val cov = n * sxy - sx * sy
        val slope = cov / dx
        val icpt = (sy - slope * sx) / n
        val answer = arrayListOf("Slope (m) = ${slope.plain()}", "Intercept (c) = ${icpt.plain()}")
        val mText = when { slope == Frac.ONE -> "x"; slope == -Frac.ONE -> "-x"; slope.signum == 0 -> ""; else -> slope.plain() + "x" }
        val cText = if (icpt.signum == 0) "" else if (mText.isEmpty()) icpt.plain() else (if (icpt.signum < 0) " − " else " + ") + icpt.abs().plain()
        answer.add(0, "Line = y = " + (mText + cText).ifEmpty { "0" })
        val steps = arrayListOf(
            "n = ${xs.size}, Σx = ${sx.plain()}, Σy = ${sy.plain()}, Σxy = ${sxy.plain()}, Σx² = ${sxx.plain()}, Σy² = ${syy.plain()}",
            "m = (nΣxy − ΣxΣy) ÷ (nΣx² − (Σx)²) = ${cov.plain()} ÷ ${dx.plain()}",
            "c = (Σy − mΣx) ÷ n",
        )
        if (dy.signum != 0) {
            val r = cov.toDouble() / Math.sqrt(dx.toDouble() * dy.toDouble())
            answer.add("Correlation (r) = ${CalcFmt.num(r)}")
            answer.add("R squared = ${CalcFmt.num(r * r)}")
            steps.add("r = (nΣxy − ΣxΣy) ÷ √((nΣx² − (Σx)²)(nΣy² − (Σy)²))")
        }
        val at = f.t("at")
        if (at.isNotEmpty()) {
            val x = Frac.parse(at)
            answer.add("Predicted y at x = $x is ${(slope * x + icpt).plain()}")
        }
        ToolOut(answer, steps)
    }

    private val sequence: CalcTool = CalcTool(
        "sequence", "Arithmetic and geometric sequences", "The nth term and the sum of the first n terms",
        listOf(
            ToolField("kind", "Type", ToolIn.CHOICE, default = "ap", options = listOf("ap" to "ARITHMETIC", "gp" to "GEOMETRIC")),
            ToolField("a", "First term (a)", ToolIn.TEXT, "3", "3"),
            ToolField("d", "Common difference or ratio", ToolIn.TEXT, "4", "4"),
            ToolField("n", "n (number of terms)", ToolIn.TEXT, "10", "10"),
        ),
    ) { f ->
        val gp = f.t("kind") == "gp"
        val a = Frac.parse(f.t("a"))
        val d = Frac.parse(f.t("d"))
        val n = Parse.small(f.t("n"), 1, 1000, "n")
        val nf = Frac.of(n.toLong())
        val nth: Frac
        val sum: Frac
        val steps = ArrayList<String>()
        if (gp) {
            nth = a * d.pow(n - 1)
            sum = if (d == Frac.ONE) a * nf else a * (d.pow(n) - Frac.ONE) / (d - Frac.ONE)
            steps.add("nth term = a × r^(n − 1)")
            steps.add("Sum = a × (rⁿ − 1) ÷ (r − 1)")
        } else {
            nth = a + (nf - Frac.ONE) * d
            sum = nf / Frac.of(2) * (a * Frac.of(2) + (nf - Frac.ONE) * d)
            steps.add("nth term = a + (n − 1) × d = ${a.plain()} + ${n - 1} × ${d.plain()}")
            steps.add("Sum = n ÷ 2 × (2a + (n − 1)d)")
        }
        val terms = ArrayList<String>()
        var t = a
        for (i in 0 until minOf(n, 10)) {
            terms.add(t.plain())
            t = if (gp) t * d else t + d
        }
        steps.add("First terms: " + terms.joinToString(", ") + if (n > 10) ", …" else "")
        val answer = arrayListOf("Term $n = ${nth.plain()}", "Sum of $n terms = ${sum.plain()}")
        if (gp && d.abs() < Frac.ONE) {
            answer.add("Sum to infinity = ${(a / (Frac.ONE - d)).plain()}")
            steps.add("Because |r| < 1, the sum to infinity is a ÷ (1 − r)")
        }
        ToolOut(answer, steps)
    }

    private val binomial: CalcTool = CalcTool(
        "binomial", "Binomial probability", "Chance of k successes in n tries",
        listOf(
            ToolField("n", "Tries (n)", ToolIn.TEXT, "10", "10"),
            ToolField("p", "Chance of success (p)", ToolIn.TEXT, "0.5", "0.5"),
            ToolField("k", "Successes (k)", ToolIn.TEXT, "3", "3"),
        ),
    ) { f ->
        val n = Parse.small(f.t("n"), 1, 300, "n")
        val p = Frac.parse(f.t("p"))
        if (p < Frac.ZERO || p > Frac.ONE) throw CalcError("p must be from 0 to 1")
        val k = Parse.small(f.t("k"), 0, n, "k")
        val q = Frac.ONE - p
        val pmf = ArrayList<Frac>()
        var c = BigInteger.ONE
        for (i in 0..n) {
            pmf.add(Frac.of(c) * p.pow(i) * q.pow(n - i))
            c = c * big((n - i).toLong()) / big((i + 1).toLong())
        }
        val upTo = pmf.subList(0, k + 1).fold(Frac.ZERO) { a, b -> a + b }
        val below = if (k == 0) Frac.ZERO else pmf.subList(0, k).fold(Frac.ZERO) { a, b -> a + b }
        val nf = Frac.of(n.toLong())
        ToolOut(
            listOf(
                "P(X = $k) = ${pmf[k].dec(8)}", "P(X ≤ $k) = ${upTo.dec(8)}", "P(X ≥ $k) = ${(Frac.ONE - below).dec(8)}",
                "Mean = ${(nf * p).plain()}", "Variance = ${(nf * p * q).plain()}",
            ),
            listOf("P(X = k) = C(n, k) × p^k × (1 − p)^(n − k)", "= C($n, $k) × ${p.plain()}^$k × ${q.plain()}^${n - k}"),
        )
    }

    val group: ToolGroup = ToolGroup("STATISTICS AND SEQUENCES", "tool_stats", listOf(describe, regression, sequence, binomial))
}
