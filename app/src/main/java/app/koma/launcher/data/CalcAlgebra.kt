package app.koma.launcher.data

import java.math.BigInteger

internal typealias Mat = List<List<Frac>>

/** A complex number in doubles, for finding roots numerically. */
internal class Cx(val re: Double, val im: Double) {
    operator fun plus(o: Cx) = Cx(re + o.re, im + o.im)
    operator fun minus(o: Cx) = Cx(re - o.re, im - o.im)
    operator fun times(o: Cx) = Cx(re * o.re - im * o.im, re * o.im + im * o.re)
    operator fun div(o: Cx): Cx {
        val d = o.re * o.re + o.im * o.im
        return Cx((re * o.re + im * o.im) / d, (im * o.re - re * o.im) / d)
    }
    fun abs(): Double = Math.hypot(re, im)
}

internal fun isqrt(n: BigInteger): BigInteger {
    if (n.signum() == 0) return n
    var x = BigInteger.ONE.shiftLeft((n.bitLength() + 1) / 2)
    while (true) {
        val y = (x + n / x).shiftRight(1)
        if (y >= x) return x
        x = y
    }
}

/** Polynomials as coefficient lists, lowest power first. */
internal object Poly {
    fun trim(p: List<Frac>): List<Frac> {
        var e = p.size
        while (e > 0 && p[e - 1].signum == 0) e--
        return p.subList(0, e)
    }

    fun add(a: List<Frac>, b: List<Frac>): List<Frac> = List(maxOf(a.size, b.size)) { (a.getOrNull(it) ?: Frac.ZERO) + (b.getOrNull(it) ?: Frac.ZERO) }
    fun neg(a: List<Frac>): List<Frac> = a.map { -it }
    fun sub(a: List<Frac>, b: List<Frac>): List<Frac> = add(a, neg(b))

    fun mul(a: List<Frac>, b: List<Frac>): List<Frac> {
        if (a.isEmpty() || b.isEmpty()) return emptyList()
        val out = MutableList(a.size + b.size - 1) { Frac.ZERO }
        for (i in a.indices) for (j in b.indices) out[i + j] = out[i + j] + a[i] * b[j]
        return trim(out)
    }

    fun eval(p: List<Frac>, x: Frac): Frac {
        var r = Frac.ZERO
        for (k in p.indices.reversed()) r = r * x + p[k]
        return r
    }

    /** Divides by (x − r), which must divide it exactly. */
    fun divideByRoot(p: List<Frac>, r: Frac): List<Frac> {
        val n = p.size - 1
        val out = MutableList(n) { Frac.ZERO }
        var carry = Frac.ZERO
        for (k in n downTo 1) {
            carry = p[k] + carry * r
            out[k - 1] = carry
        }
        return out
    }

    /** Clears fractions and takes out any common factor, so the coefficients are small whole numbers. */
    fun integerise(p: List<Frac>): List<Frac> {
        var l = BigInteger.ONE
        for (c in p) l = l / l.gcd(c.d) * c.d
        var g = BigInteger.ZERO
        val scaled = p.map { it * Frac.of(l) }
        for (c in scaled) g = g.gcd(c.n)
        if (g.signum() == 0) return scaled
        return scaled.map { it / Frac.of(g) }
    }

    fun show(p: List<Frac>, v: String): String {
        val sb = StringBuilder()
        for (k in p.indices.reversed()) {
            val c = p[k]
            if (c.signum == 0) continue
            val a = c.abs()
            if (sb.isEmpty()) { if (c.signum < 0) sb.append("-") } else sb.append(if (c.signum < 0) " − " else " + ")
            val coef = if (a == Frac.ONE && k > 0) "" else if (a.isInt) a.toString() else "($a)"
            sb.append(coef)
            if (k >= 1) sb.append(v)
            if (k >= 2) sb.append(CalcFmt.sup(k))
        }
        return if (sb.isEmpty()) "0" else sb.toString()
    }
}

/** Reads an expression in one unknown, with brackets, powers and products, into a polynomial. */
private class PolyParser(src: String) {
    private val s = src.replace(" ", "").replace("−", "-").replace("²", "^2").replace("³", "^3").replace("×", "*").replace("·", "*")
    private var i = 0
    var variable: Char? = null

    fun parse(): List<Frac> {
        val r = expr()
        if (i < s.length) throw CalcError("Unexpected '${s[i]}'")
        return Poly.trim(r)
    }

    private fun peek(): Char? = if (i < s.length) s[i] else null

    private fun expr(): List<Frac> {
        var r = term()
        while (true) {
            when (peek()) {
                '+' -> { i++; r = Poly.add(r, term()) }
                '-' -> { i++; r = Poly.sub(r, term()) }
                else -> return r
            }
        }
    }

    private fun term(): List<Frac> {
        var r = factor()
        while (true) {
            val c = peek() ?: return r
            when {
                c == '*' -> { i++; r = Poly.mul(r, factor()) }
                c == '/' -> {
                    i++
                    val d = Poly.trim(factor())
                    if (d.size != 1) throw CalcError("Divide only by a number")
                    r = r.map { it / d[0] }
                }
                c.isDigit() || c.isLetter() || c == '(' || c == '.' -> r = Poly.mul(r, factor())
                else -> return r
            }
        }
    }

    private fun factor(): List<Frac> {
        val c = peek() ?: throw CalcError("The equation ends too soon")
        if (c == '-') { i++; return Poly.neg(factor()) }
        if (c == '+') { i++; return factor() }
        var base = atom()
        if (peek() == '^') {
            i++
            val st = i
            while (i < s.length && s[i].isDigit()) i++
            if (st == i || i - st > 3) throw CalcError("Powers must be whole numbers")
            val e = s.substring(st, i).toInt()
            if (e > 12) throw CalcError("Powers up to 12")
            var r = listOf(Frac.ONE)
            repeat(e) { r = Poly.mul(r, base) }
            base = r
        }
        return base
    }

    private fun atom(): List<Frac> {
        val c = peek() ?: throw CalcError("The equation ends too soon")
        if (c == '(') {
            i++
            val r = expr()
            if (peek() != ')') throw CalcError("A bracket is not closed")
            i++
            return r
        }
        if (c.isDigit() || c == '.') {
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            return listOf(Frac.parse(s.substring(st, i)))
        }
        if (c.isLetter()) {
            if (variable == null) variable = c else if (variable != c) throw CalcError("Use one letter for the unknown")
            i++
            return listOf(Frac.ZERO, Frac.ONE)
        }
        throw CalcError("Unexpected '$c'")
    }
}

internal class Solved(val roots: List<String>, val steps: List<String>)

/** Finds the roots of a polynomial: exactly where they are rational, with a formula for quadratics, and numerically otherwise. */
internal object PolySolver {
    private fun divisors(n: BigInteger): List<BigInteger> {
        val v = n.toLong()
        val out = ArrayList<Long>()
        var i = 1L
        while (i * i <= v) {
            if (v % i == 0L) { out.add(i); if (i != v / i) out.add(v / i) }
            i++
        }
        return out.sorted().map { BigInteger.valueOf(it) }
    }

    private fun rationalRoot(p: List<Frac>): Frac? {
        val a0 = p[0].n.abs()
        val an = p.last().n.abs()
        val limit = BigInteger.TEN.pow(12)
        if (a0 > limit || an > limit) return null
        val top = divisors(a0)
        val bottom = divisors(an)
        if (top.size.toLong() * bottom.size > 200_000L) return null
        for (q in bottom) for (pp in top) {
            if (pp.gcd(q) != BigInteger.ONE) continue
            for (sign in intArrayOf(1, -1)) {
                val cand = Frac.of(if (sign > 0) pp else pp.negate(), q)
                if (Poly.eval(p, cand).signum == 0) return cand
            }
        }
        return null
    }

    private fun numeric(p: List<Frac>): List<Cx> {
        val n = p.size - 1
        val lead = p.last().toDouble()
        val c = DoubleArray(n + 1) { p[it].toDouble() / lead }
        val roots = Array(n) { k ->
            var z = Cx(1.0, 0.0)
            val seed = Cx(0.4, 0.9)
            repeat(k) { z = z * seed }
            z
        }
        repeat(1000) {
            var moved = 0.0
            for (k in 0 until n) {
                var fz = Cx(c[n], 0.0)
                for (j in n - 1 downTo 0) fz = fz * roots[k] + Cx(c[j], 0.0)
                var den = Cx(1.0, 0.0)
                for (j in 0 until n) if (j != k) den = den * (roots[k] - roots[j])
                val step = fz / den
                roots[k] = roots[k] - step
                moved = maxOf(moved, step.abs())
            }
            if (moved < 1e-14) return roots.toList()
        }
        return roots.toList()
    }

    fun solve(poly: List<Frac>, v: String): Solved {
        var p = Poly.trim(poly)
        val steps = ArrayList<String>()
        val roots = ArrayList<Frac>()
        val others = ArrayList<String>()
        steps.add("Degree ${p.size - 1}: ${Poly.show(p, v)} = 0")
        val clean = Poly.integerise(p)
        if (clean != p) steps.add("Clear the fractions: ${Poly.show(clean, v)} = 0")
        p = clean
        while (p.size > 1 && p[0].signum == 0) {
            roots.add(Frac.ZERO)
            p = p.drop(1)
            steps.add("$v is a factor, so $v = 0 is a root")
        }
        while (p.size - 1 >= 3) {
            val r = rationalRoot(p) ?: break
            roots.add(r)
            steps.add("$v = $r is a root (it makes the polynomial 0)")
            p = Poly.integerise(Poly.divideByRoot(p, r))
            steps.add("Divide it out: ${Poly.show(p, v)} = 0")
        }
        when (p.size - 1) {
            1 -> {
                val r = -p[0] / p[1]
                roots.add(r)
                steps.add("${Poly.show(p, v)} = 0 gives $v = $r")
            }
            2 -> {
                val a = p[2]
                val b = p[1]
                val c = p[0]
                val d = b * b - Frac.of(4) * a * c
                steps.add("Quadratic formula: $v = (−b ± √D) ÷ 2a, where D = b² − 4ac")
                steps.add("a = $a, b = $b, c = $c, so D = $d")
                val two = Frac.of(2) * a
                val exactRoot = if (d.signum >= 0) {
                    val sn = isqrt(d.n)
                    val sd = isqrt(d.d)
                    if (sn * sn == d.n && sd * sd == d.d) Frac.of(sn, sd) else null
                } else null
                when {
                    exactRoot != null -> {
                        roots.add((-b + exactRoot) / two)
                        roots.add((-b - exactRoot) / two)
                        steps.add(if (d.signum == 0) "D = 0, so there is one repeated root" else "D is a perfect square, so both roots are rational")
                    }
                    d.signum > 0 -> {
                        val s = Math.sqrt(d.toDouble())
                        val t = two.toDouble()
                        others.add(CalcFmt.num((-b.toDouble() + s) / t))
                        others.add(CalcFmt.num((-b.toDouble() - s) / t))
                        steps.add("D is positive but not a perfect square, so the roots are real and irrational: ${(-b).plain()} ± √$d over ${two.plain()}")
                    }
                    else -> {
                        val re = (-b / two).toDouble()
                        val im = Math.sqrt(-d.toDouble()) / Math.abs(two.toDouble())
                        others.add(CalcFmt.cx(re, im))
                        others.add(CalcFmt.cx(re, -im))
                        steps.add("D is negative, so the roots are a conjugate pair of complex numbers")
                    }
                }
            }
            0 -> Unit
            else -> {
                steps.add("No more rational roots, so the rest are found numerically")
                for (z in numeric(p)) others.add(CalcFmt.cx(z.re, z.im))
            }
        }
        val grouped = roots.groupBy { it }.toSortedMap()
        val out = ArrayList<String>()
        for ((r, list) in grouped) {
            val times = when (list.size) { 1 -> ""; 2 -> "  (twice)"; 3 -> "  (three times)"; else -> "  (${list.size} times)" }
            out.add((if (r.isInt) r.toString() else r.full()) + times)
        }
        out.addAll(others)
        if (others.isEmpty() && roots.isNotEmpty()) {
            val lead = Poly.trim(poly).last()
            val fx = grouped.entries.joinToString("") { (r, list) ->
                val base = when {
                    r.signum == 0 -> v
                    r.signum > 0 -> "($v − $r)"
                    else -> "($v + ${r.abs()})"
                }
                base + if (list.size > 1) CalcFmt.sup(list.size) else ""
            }
            val lp = when {
                lead == Frac.ONE -> ""
                lead == -Frac.ONE -> "-"
                lead.isInt -> lead.toString()
                else -> "($lead)"
            }
            steps.add("Factorised: $lp$fx")
        }
        return Solved(out, steps)
    }
}

/** Equations in one unknown and systems of linear equations. */
object EquationTools {
    private fun unknown(n: Int, k: Int): String = if (n <= 3) listOf("x", "y", "z")[k] else "x" + CalcFmt.sub(k + 1)

    private fun label(count: Int, k: Int, v: String): String = if (count == 1) v else v + CalcFmt.sub(k + 1)

    private val solve: CalcTool = CalcTool(
        "equation", "Solve an equation", "One unknown, any form up to power 10: brackets and products are fine",
        listOf(ToolField("eq", "Equation", ToolIn.TEXT, "x^2 - 5x + 6 = 0", "x^2 - 5x + 6 = 0")),
    ) { f ->
        val sides = f.t("eq").split("=")
        if (sides.size > 2) throw CalcError("Use one = sign")
        val lp = PolyParser(sides[0])
        val rp = PolyParser(sides.getOrElse(1) { "0" }.ifBlank { "0" })
        val l = lp.parse()
        val r = rp.parse()
        val a = lp.variable
        val b = rp.variable
        if (a != null && b != null && a != b) throw CalcError("Use one letter for the unknown")
        val v = (a ?: b ?: 'x').toString()
        val poly = Poly.trim(Poly.sub(l, r))
        when {
            poly.isEmpty() -> ToolOut(listOf("Solution = every value of $v works"))
            poly.size == 1 -> ToolOut(listOf("Solution = none"), listOf("Both sides cannot be equal: ${poly[0]} = 0 is false"))
            poly.size - 1 > 10 -> throw CalcError("Up to power 10")
            else -> {
                val s = PolySolver.solve(poly, v)
                val steps = ArrayList<String>()
                steps.add("Move everything to one side: ${Poly.show(poly, v)} = 0")
                steps.addAll(s.steps)
                val n = s.roots.size
                ToolOut(s.roots.mapIndexed { k, t -> "${label(n, k, v)} = $t" }, steps)
            }
        }
    }

    private fun term(c: Frac, name: String): String = if (c == Frac.ONE) name else if (c == -Frac.ONE) "-$name" else "$c$name"

    private fun expr(constant: Frac, terms: List<Pair<Frac, String>>): String {
        val sb = StringBuilder()
        if (constant.signum != 0 || terms.isEmpty()) sb.append(constant.toString())
        for ((c, name) in terms) {
            if (c.signum == 0) continue
            val a = if (c.abs() == Frac.ONE) "" else if (c.abs().isInt) c.abs().toString() else "(${c.abs()})"
            if (sb.isEmpty()) sb.append(if (c.signum < 0) "-" else "") else sb.append(if (c.signum < 0) " − " else " + ")
            sb.append(a).append(name)
        }
        return sb.toString()
    }

    private val system: CalcTool = CalcTool(
        "system", "Linear equations", "Any number of equations and unknowns, solved by row reduction",
        listOf(ToolField("m", "Coefficients, then the constant in the last column", ToolIn.MATRIX, default = "2,1,5;1,-1,1")),
    ) { f ->
        val m = Mx.parse(f.t("m"))
        val cols = m[0].size - 1
        if (cols < 1) throw CalcError("Add a column for the constants")
        val steps = ArrayList<String>()
        steps.add("Each row is one equation: the numbers before the last column multiply the unknowns, and the last column is what it equals.")
        steps.add("Augmented matrix:")
        steps.addAll(Mx.show(m))
        val (r, pivots) = Mx.rref(m, steps, cols)
        steps.add("Reduced form:")
        steps.addAll(Mx.show(r))
        val bad = r.firstOrNull { row -> (0 until cols).all { row[it].signum == 0 } && row[cols].signum != 0 }
        if (bad != null) return@CalcTool ToolOut(listOf("Solution = none"), steps + "A row reads 0 = ${bad[cols]}, which cannot be true, so the equations disagree.")
        val free = (0 until cols).filter { it !in pivots }
        val answer = ArrayList<String>()
        if (free.isEmpty()) {
            for (k in 0 until cols) answer.add("${unknown(cols, k)} = ${r[k][cols].full()}")
        } else {
            steps.add("There are fewer independent equations than unknowns, so ${free.size} unknown${if (free.size > 1) "s are" else " is"} free: " + free.joinToString(", ") { unknown(cols, it) })
            answer.add("Solutions = infinitely many")
            for (k in 0 until cols) {
                if (k in free) answer.add("${unknown(cols, k)} = free")
                else {
                    val row = r[pivots.indexOf(k)]
                    answer.add("${unknown(cols, k)} = " + expr(row[cols], free.map { -row[it] to unknown(cols, it) }))
                }
            }
        }
        ToolOut(answer, steps)
    }

    val group: ToolGroup = ToolGroup("EQUATIONS", "tool_equation", listOf(solve, system, Graphing.tool))
}

/** Matrix arithmetic, row reduction, determinants, inverses and eigenvalues, for any size. */
internal object Mx {
    fun parse(text: String): Mat {
        val rows = text.split(';', '\n').map { it.trim() }.filter { it.isNotEmpty() }
        if (rows.isEmpty()) throw CalcError("Enter a matrix")
        val m = rows.map { r -> r.split(Regex("[,\\s]+")).filter { it.isNotEmpty() }.map { Frac.parse(it) } }
        val w = m[0].size
        if (m.any { it.size != w }) throw CalcError("Every row needs the same number of entries")
        if (m.size > 60 || w > 60) throw CalcError("Up to 60 rows and columns")
        return m
    }

    fun show(m: Mat): List<String> {
        if (m.isEmpty() || m[0].isEmpty()) return emptyList()
        val cells = m.map { r -> r.map { it.toString() } }
        val widths = m[0].indices.map { c -> cells.maxOf { it[c].length } }
        return cells.map { r -> "[ " + r.indices.joinToString("  ") { c -> r[c].padStart(widths[c]) } + " ]" }
    }

    fun mul(a: Mat, b: Mat): Mat {
        if (a[0].size != b.size) throw CalcError("The columns of the first matrix must match the rows of the second")
        return List(a.size) { i -> List(b[0].size) { j -> a[i].indices.fold(Frac.ZERO) { s, k -> s + a[i][k] * b[k][j] } } }
    }

    fun combine(a: Mat, b: Mat, sign: Int): Mat {
        if (a.size != b.size || a[0].size != b[0].size) throw CalcError("Both matrices must be the same size")
        return List(a.size) { i -> List(a[0].size) { j -> if (sign > 0) a[i][j] + b[i][j] else a[i][j] - b[i][j] } }
    }

    fun transpose(a: Mat): Mat = List(a[0].size) { j -> List(a.size) { i -> a[i][j] } }

    fun identity(n: Int): Mat = List(n) { i -> List(n) { j -> if (i == j) Frac.ONE else Frac.ZERO } }

    fun square(a: Mat) { if (a.size != a[0].size) throw CalcError("This needs a square matrix") }

    private fun rowOp(r: Int, from: Int, k: Frac): String = "R${r + 1} ← R${r + 1} ${if (k.signum < 0) "+" else "−"} ${k.abs()}·R${from + 1}"

    /** Reduces the first [cols] columns to row-reduced form, writing each row operation to [steps]. Returns the matrix and its pivot columns. */
    fun rref(m: Mat, steps: MutableList<String>?, cols: Int = m[0].size): Pair<Mat, List<Int>> {
        val a = m.map { it.toMutableList() }.toMutableList()
        val pivots = ArrayList<Int>()
        var row = 0
        for (col in 0 until cols) {
            if (row >= a.size) break
            val p = (row until a.size).firstOrNull { a[it][col].signum != 0 } ?: continue
            if (p != row) {
                val t = a[p]; a[p] = a[row]; a[row] = t
                steps?.add("Swap R${row + 1} and R${p + 1}")
            }
            val piv = a[row][col]
            if (piv != Frac.ONE) {
                for (j in a[row].indices) a[row][j] = a[row][j] / piv
                steps?.add("R${row + 1} ← R${row + 1} ÷ $piv")
            }
            for (i in a.indices) {
                if (i == row) continue
                val k = a[i][col]
                if (k.signum == 0) continue
                for (j in a[i].indices) a[i][j] = a[i][j] - k * a[row][j]
                steps?.add(rowOp(i, row, k))
            }
            pivots.add(col)
            row++
        }
        return a to pivots
    }

    fun det(m: Mat, steps: MutableList<String>?): Frac {
        square(m)
        val n = m.size
        val a = m.map { it.toMutableList() }.toMutableList()
        var det = Frac.ONE
        var swaps = 0
        for (c in 0 until n) {
            val p = (c until n).firstOrNull { a[it][c].signum != 0 } ?: run {
                steps?.add("Column ${c + 1} has no pivot, so the determinant is 0")
                return Frac.ZERO
            }
            if (p != c) {
                val t = a[p]; a[p] = a[c]; a[c] = t
                det = -det
                swaps++
                steps?.add("Swap R${c + 1} and R${p + 1} (this flips the sign)")
            }
            det = det * a[c][c]
            for (r in c + 1 until n) {
                val k = a[r][c] / a[c][c]
                if (k.signum == 0) continue
                for (j in c until n) a[r][j] = a[r][j] - k * a[c][j]
                steps?.add(rowOp(r, c, k))
            }
        }
        steps?.add("Triangular form:")
        steps?.addAll(show(a))
        steps?.add("Determinant = product of the diagonal" + if (swaps % 2 == 1) ", with the sign flipped for the row swaps" else "")
        return det
    }

    fun inverse(m: Mat, steps: MutableList<String>?): Mat? {
        square(m)
        val n = m.size
        val aug = List(n) { i -> m[i] + identity(n)[i] }
        val (r, pivots) = rref(aug, steps, n)
        if (pivots.size < n) return null
        return r.map { it.subList(n, 2 * n) }
    }

    fun trace(m: Mat): Frac = m.indices.fold(Frac.ZERO) { s, i -> s + m[i][i] }

    /** Coefficients of det(λI − A), highest power first, by the Faddeev–LeVerrier method. */
    fun charPoly(a: Mat): List<Frac> {
        val n = a.size
        var mk: Mat = List(n) { List(n) { Frac.ZERO } }
        var c = Frac.ONE
        val out = arrayListOf(Frac.ONE)
        for (k in 1..n) {
            val id = identity(n)
            mk = combine(mul(a, mk), List(n) { i -> List(n) { j -> id[i][j] * c } }, 1)
            c = -trace(mul(a, mk)) / Frac.of(k.toLong())
            out.add(c)
        }
        return out
    }
}

object MatrixTools {
    private const val A_HINT = "Matrix A"

    private val info: CalcTool = CalcTool(
        "matrix", "Determinant, inverse and more", "Transpose, row reduction, rank and eigenvalues of a matrix of any size",
        listOf(
            ToolField("a", A_HINT, ToolIn.MATRIX, default = "2,1;5,3"),
            ToolField(
                "op", "Show", ToolIn.CHOICE, default = "inverse",
                options = listOf("inverse" to "INVERSE", "det" to "DETERMINANT", "transpose" to "TRANSPOSE", "rref" to "ROW-REDUCED FORM", "eigen" to "EIGENVALUES"),
            ),
        ),
    ) { f ->
        val a = Mx.parse(f.t("a"))
        val square = a.size == a[0].size
        val answer = arrayListOf("Size = ${a.size} × ${a[0].size}")
        val (_, pivots) = Mx.rref(a, null)
        answer.add("Rank = ${pivots.size}")
        if (square) {
            answer.add("Determinant = ${Mx.det(a, null).full()}")
            answer.add("Trace = ${Mx.trace(a)}")
        }
        val steps = ArrayList<String>()
        var table: List<String> = emptyList()
        when (f.t("op")) {
            "det" -> { Mx.square(a); Mx.det(a, steps) }
            "transpose" -> {
                table = Mx.show(Mx.transpose(a))
                steps.add("Rows become columns: entry (i, j) moves to (j, i).")
            }
            "rref" -> {
                steps.add("Row operations to reach row-reduced form:")
                val (r, _) = Mx.rref(a, steps)
                table = Mx.show(r)
            }
            "eigen" -> {
                Mx.square(a)
                if (a.size > 10) throw CalcError("Eigenvalues are worked out up to 10 × 10")
                val cp = Mx.charPoly(a)
                val asc = cp.reversed()
                steps.add("Characteristic polynomial det(λI − A) = ${Poly.show(asc, "λ")}")
                val s = PolySolver.solve(asc, "λ")
                steps.addAll(s.steps.drop(1))
                s.roots.forEachIndexed { k, t -> answer.add("λ${CalcFmt.sub(k + 1)} = $t") }
            }
            else -> {
                Mx.square(a)
                val inv = Mx.inverse(a, steps)
                if (inv == null) {
                    answer.add("Inverse = none, the determinant is 0")
                } else {
                    table = Mx.show(inv)
                    answer.add("Inverse = shown below")
                }
            }
        }
        ToolOut(answer, steps, table)
    }

    private val arith: CalcTool = CalcTool(
        "matrixarith", "Add, subtract, multiply", "Two matrices of any compatible sizes",
        listOf(
            ToolField("a", A_HINT, ToolIn.MATRIX, default = "1,2;3,4"),
            ToolField("op", "Operation", ToolIn.CHOICE, default = "mul", options = listOf("mul" to "A × B", "add" to "A + B", "sub" to "A − B", "mulba" to "B × A")),
            ToolField("b", "Matrix B", ToolIn.MATRIX, default = "5,6;7,8"),
        ),
    ) { f ->
        val a = Mx.parse(f.t("a"))
        val b = Mx.parse(f.t("b"))
        val op = f.t("op")
        val r = when (op) {
            "add" -> Mx.combine(a, b, 1)
            "sub" -> Mx.combine(a, b, -1)
            "mulba" -> Mx.mul(b, a)
            else -> Mx.mul(a, b)
        }
        val steps = ArrayList<String>()
        if (op == "add" || op == "sub") steps.add("Each entry is the sum or difference of the entries in the same place.")
        else {
            val (x, y) = if (op == "mulba") b to a else a to b
            steps.add("Entry (i, j) is row i of the first matrix times column j of the second, added up.")
            val terms = x[0].indices.joinToString(" + ") { k -> "${x[0][k]}×${y[k][0]}" }
            steps.add("For example, entry (1, 1) = $terms = ${r[0][0]}")
        }
        ToolOut(listOf("Size = ${r.size} × ${r[0].size}", "Result = shown below"), steps, Mx.show(r))
    }

    private val power: CalcTool = CalcTool(
        "matrixpower", "Matrix power", "A multiplied by itself n times",
        listOf(ToolField("a", A_HINT, ToolIn.MATRIX, default = "1,1;1,0"), ToolField("n", "Power n", ToolIn.TEXT, "10", "10")),
    ) { f ->
        val a = Mx.parse(f.t("a"))
        Mx.square(a)
        val n = Parse.small(f.t("n"), 0, 100, "n")
        var r = Mx.identity(a.size)
        var base: Mat = a
        var e = n
        while (e > 0) {
            if (e and 1 == 1) r = Mx.mul(r, base)
            e = e shr 1
            if (e > 0) base = Mx.mul(base, base)
        }
        ToolOut(listOf("Result = A^$n"), listOf("Worked by repeated squaring, so only about ${32 - Integer.numberOfLeadingZeros(maxOf(n, 1))} multiplications are needed."), Mx.show(r))
    }

    val group: ToolGroup = ToolGroup("MATRICES", "tool_matrix", listOf(info, arith, power))
}

/** An exact complex number. */
internal class CFrac(val re: Frac, val im: Frac) {
    operator fun plus(o: CFrac) = CFrac(re + o.re, im + o.im)
    operator fun minus(o: CFrac) = CFrac(re - o.re, im - o.im)
    operator fun times(o: CFrac) = CFrac(re * o.re - im * o.im, re * o.im + im * o.re)
    operator fun div(o: CFrac): CFrac {
        val d = o.modSq()
        if (d.signum == 0) throw CalcError("Division by zero")
        val t = this * o.conj()
        return CFrac(t.re / d, t.im / d)
    }
    fun conj() = CFrac(re, -im)
    fun modSq(): Frac = re * re + im * im
    fun abs(): Double = Math.sqrt(modSq().toDouble())
    fun arg(): Double = Math.atan2(im.toDouble(), re.toDouble())
    val isZero: Boolean get() = re.signum == 0 && im.signum == 0

    fun pow(n: Int): CFrac {
        if (n < 0) return CFrac(Frac.ONE, Frac.ZERO) / pow(-n)
        var r = CFrac(Frac.ONE, Frac.ZERO)
        var b = this
        var e = n
        while (e > 0) {
            if (e and 1 == 1) r = r * b
            e = e shr 1
            if (e > 0) b = b * b
        }
        return r
    }

    override fun toString(): String {
        if (im.signum == 0) return re.toString()
        val ia = im.abs()
        val imag = (if (ia == Frac.ONE) "" else if (ia.isInt) ia.toString() else "($ia)") + "i"
        return if (re.signum == 0) (if (im.signum < 0) "-" else "") + imag else "$re ${if (im.signum < 0) "−" else "+"} $imag"
    }

    fun decimal(): String = CalcFmt.cx(re.toDouble(), im.toDouble())

    companion object {
        fun parse(text: String): CFrac {
            val s = text.trim().replace(" ", "").replace("−", "-").replace('j', 'i').replace('I', 'i')
            if (s.isEmpty()) throw CalcError("Enter a complex number such as 3+4i")
            if (!s.endsWith("i")) return CFrac(Frac.parse(s), Frac.ZERO)
            val body = s.dropLast(1)
            var k = -1
            for (i in body.length - 1 downTo 1) {
                val c = body[i]
                if ((c == '+' || c == '-') && body[i - 1] != 'e' && body[i - 1] != 'E') { k = i; break }
            }
            val re = if (k < 0) Frac.ZERO else Frac.parse(body.substring(0, k))
            val imText = if (k < 0) body else body.substring(k)
            val im = when (imText) { "", "+" -> Frac.ONE; "-" -> -Frac.ONE; else -> Frac.parse(imText) }
            return CFrac(re, im)
        }
    }
}

object ComplexTools {
    private fun polar(z: CFrac): List<String> {
        val r = z.abs()
        val th = z.arg()
        return listOf(
            "Modulus = ${CalcFmt.num(r)}",
            "Argument = ${CalcFmt.num(th)} rad = ${CalcFmt.num(Math.toDegrees(th))}°",
        )
    }

    private val arith: CalcTool = CalcTool(
        "complexarith", "Add, subtract, multiply, divide", "Exact answers, with the working",
        listOf(
            ToolField("a", "First number", ToolIn.TEXT, "3+4i", "3+4i"),
            ToolField("op", "Operation", ToolIn.CHOICE, default = "*", options = listOf("+" to "ADD", "-" to "SUBTRACT", "*" to "MULTIPLY", "/" to "DIVIDE")),
            ToolField("b", "Second number", ToolIn.TEXT, "1-2i", "1-2i"),
        ),
    ) { f ->
        val a = CFrac.parse(f.t("a"))
        val b = CFrac.parse(f.t("b"))
        val op = f.t("op")
        val steps = ArrayList<String>()
        val r = when (op) {
            "-" -> {
                steps.add("Subtract the real parts and the imaginary parts: (${a.re} − ${b.re}) + (${a.im} − ${b.im})i")
                a - b
            }
            "*" -> {
                steps.add("(a + bi)(c + di) = (ac − bd) + (ad + bc)i")
                steps.add("ac − bd = ${a.re * b.re} − ${a.im * b.im}, ad + bc = ${a.re * b.im} + ${a.im * b.re}")
                a * b
            }
            "/" -> {
                if (b.isZero) throw CalcError("Division by zero")
                val num = a * b.conj()
                steps.add("Multiply top and bottom by the conjugate of the second number: ${b.conj()}")
                steps.add("Top = $num")
                steps.add("Bottom = c² + d² = ${b.modSq()}")
                a / b
            }
            else -> {
                steps.add("Add the real parts and the imaginary parts: (${a.re} + ${b.re}) + (${a.im} + ${b.im})i")
                a + b
            }
        }
        val answer = arrayListOf("Result = $r")
        if (!(r.re.isInt && r.im.isInt)) answer.add("Decimal = ${r.decimal()}")
        if (!r.isZero) answer.addAll(polar(r))
        ToolOut(answer, steps)
    }

    private val power: CalcTool = CalcTool(
        "complexpower", "Powers", "A complex number raised to a whole power",
        listOf(ToolField("z", "Number", ToolIn.TEXT, "1+i", "1+i"), ToolField("n", "Power n", ToolIn.TEXT, "8", "8")),
    ) { f ->
        val z = CFrac.parse(f.t("z"))
        val n = Parse.small(f.t("n"), -100, 100, "n")
        if (z.isZero && n < 0) throw CalcError("Division by zero")
        val r = z.pow(n)
        val answer = arrayListOf("Result = $r")
        if (!(r.re.isInt && r.im.isInt)) answer.add("Decimal = ${r.decimal()}")
        val steps = ArrayList<String>()
        if (!z.isZero) {
            steps.add("In polar form z = r(cos θ + i sin θ), so zⁿ = rⁿ(cos nθ + i sin nθ) (de Moivre)")
            steps.add("r = ${CalcFmt.num(z.abs())}, θ = ${CalcFmt.num(z.arg())} rad")
        }
        ToolOut(answer, steps)
    }

    private val polarTool: CalcTool = CalcTool(
        "polar", "Polar form and roots", "Modulus, argument, conjugate and the nth roots",
        listOf(ToolField("z", "Number", ToolIn.TEXT, "-8", "-8"), ToolField("n", "Roots to find (1 for none)", ToolIn.TEXT, "3", "3")),
    ) { f ->
        val z = CFrac.parse(f.t("z"))
        val n = Parse.small(f.t("n"), 1, 24, "n")
        val answer = ArrayList<String>()
        val steps = ArrayList<String>()
        answer.addAll(polar(z))
        answer.add("Polar form = ${CalcFmt.num(z.abs())}(cos ${CalcFmt.num(z.arg())} + i sin ${CalcFmt.num(z.arg())})")
        answer.add("Conjugate = ${z.conj()}")
        if (!z.isZero) {
            val rr = z.abs()
            steps.add("Modulus = √(re² + im²) = √${z.modSq()}")
            steps.add("Argument = atan2(im, re)")
            if (n >= 2) {
                val root = Math.pow(rr, 1.0 / n)
                steps.add("The $n roots have modulus ${CalcFmt.num(root)} and arguments (θ + 2πk) ÷ $n for k = 0 to ${n - 1}")
                for (k in 0 until n) {
                    val th = (z.arg() + 2 * Math.PI * k) / n
                    answer.add("Root ${k + 1} = ${CalcFmt.cx(root * Math.cos(th), root * Math.sin(th))}")
                }
            }
        }
        ToolOut(answer, steps)
    }

    val group: ToolGroup = ToolGroup("COMPLEX NUMBERS", "tool_complex", listOf(arith, power, polarTool))
}
