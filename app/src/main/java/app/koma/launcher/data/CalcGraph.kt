package app.koma.launcher.data

import kotlin.math.abs
import kotlin.math.max

fun interface GNode { fun eval(v: DoubleArray): Double }

/** Which slot of the variable array each letter uses. */
object GVar {
    const val X = 0
    const val Y = 1
    const val T = 2
    const val A = 3
    const val COUNT = 7
}

enum class GKind { EXPLICIT, IMPLICIT, PARAMETRIC, POLAR }

/**
 * A curve ready to draw. EXPLICIT: y = [a] of x. IMPLICIT: [a] of x and y equals 0. PARAMETRIC: x = [a], y = [b] over t from
 * [t0] to [t1]. POLAR: r = [a] of the angle t.
 */
class GPlot(val kind: GKind, val a: GNode, val b: GNode?, val t0: Double, val t1: Double, val uses: Set<Int>)

class GPoint(val kind: String, val eq: Int, val x: Double, val y: Double, val other: Int = -1)

private val funcs: Map<String, (Double) -> Double> = mapOf(
    "sin" to { x -> Math.sin(x) }, "cos" to { x -> Math.cos(x) }, "tan" to { x -> Math.tan(x) },
    "asin" to { x -> Math.asin(x) }, "acos" to { x -> Math.acos(x) }, "atan" to { x -> Math.atan(x) },
    "sinh" to { x -> Math.sinh(x) }, "cosh" to { x -> Math.cosh(x) }, "tanh" to { x -> Math.tanh(x) },
    "sec" to { x -> 1.0 / Math.cos(x) }, "csc" to { x -> 1.0 / Math.sin(x) }, "cot" to { x -> 1.0 / Math.tan(x) },
    "sqrt" to { x -> Math.sqrt(x) }, "cbrt" to { x -> Math.cbrt(x) }, "abs" to { x -> Math.abs(x) },
    "ln" to { x -> Math.log(x) }, "log" to { x -> Math.log10(x) }, "exp" to { x -> Math.exp(x) },
    "floor" to { x -> Math.floor(x) }, "ceil" to { x -> Math.ceil(x) }, "round" to { x -> Math.floor(x + 0.5) },
    "sign" to { x -> Math.signum(x) },
)

private val funcNames: List<String> = funcs.keys.sortedByDescending { it.length }

private class GParser(src: String) {
    private val s = src.lowercase().replace(" ", "").replace("²", "^2").replace("³", "^3").replace("π", "pi").replace("θ", "theta")
        .replace("−", "-").replace("×", "*").replace("·", "*").replace("÷", "/").replace("√", "sqrt")
    private var i = 0
    val uses = HashSet<Int>()

    fun parse(): GNode {
        val n = expr()
        if (i < s.length) throw CalcError("Unexpected '${s[i]}'")
        return n
    }

    private fun peek(): Char? = if (i < s.length) s[i] else null

    private fun expr(): GNode {
        var l = term()
        while (true) {
            when (peek()) {
                '+' -> { i++; val a = l; val b = term(); l = GNode { v -> a.eval(v) + b.eval(v) } }
                '-' -> { i++; val a = l; val b = term(); l = GNode { v -> a.eval(v) - b.eval(v) } }
                else -> return l
            }
        }
    }

    private fun term(): GNode {
        var l = unary()
        while (true) {
            val c = peek() ?: return l
            val a = l
            when {
                c == '*' -> { i++; val b = unary(); l = GNode { v -> a.eval(v) * b.eval(v) } }
                c == '/' -> { i++; val b = unary(); l = GNode { v -> a.eval(v) / b.eval(v) } }
                c.isDigit() || c == '.' || c.isLetter() || c == '(' -> { val b = unary(); l = GNode { v -> a.eval(v) * b.eval(v) } }
                else -> return l
            }
        }
    }

    private fun unary(): GNode {
        val c = peek()
        if (c == '-') { i++; val a = unary(); return GNode { v -> -a.eval(v) } }
        if (c == '+') { i++; return unary() }
        return power()
    }

    private fun power(): GNode {
        val base = atom()
        if (peek() == '^') {
            i++
            val e = exponent()
            return GNode { v -> Math.pow(base.eval(v), e.eval(v)) }
        }
        return base
    }

    private fun exponent(): GNode {
        if (peek() == '-') { i++; val a = exponent(); return GNode { v -> -a.eval(v) } }
        return power()
    }

    private fun atom(): GNode {
        val c = peek() ?: throw CalcError("The equation ends too soon")
        if (c == '(') {
            i++
            val e = expr()
            if (peek() != ')') throw CalcError("A bracket is not closed")
            i++
            return e
        }
        if (c.isDigit() || c == '.') {
            val st = i
            var dot = false
            while (i < s.length && (s[i].isDigit() || (s[i] == '.' && !dot))) { if (s[i] == '.') dot = true; i++ }
            val d = s.substring(st, i).toDoubleOrNull() ?: throw CalcError("Not a number: ${s.substring(st, i)}")
            return GNode { d }
        }
        if (c.isLetter()) {
            for (name in funcNames) {
                if (!s.startsWith(name, i)) continue
                i += name.length
                val arg = if (peek() == '(') atom() else power()
                val f = funcs.getValue(name)
                return GNode { v -> f(arg.eval(v)) }
            }
            if (s.startsWith("theta", i)) { i += 5; uses.add(GVar.T); return GNode { v -> v[GVar.T] } }
            if (s.startsWith("pi", i)) { i += 2; return GNode { Math.PI } }
            i++
            val slot = when (c) {
                'x' -> GVar.X
                'y' -> GVar.Y
                't' -> GVar.T
                'a' -> GVar.A
                'b' -> GVar.A + 1
                'c' -> GVar.A + 2
                'd' -> GVar.A + 3
                'e' -> return GNode { Math.E }
                else -> throw CalcError("Unknown '$c'")
            }
            uses.add(slot)
            return GNode { v -> v[slot] }
        }
        throw CalcError("Unexpected '$c'")
    }
}

object Graphing {
    val tool: CalcTool = CalcTool("graph", "Graph plotter", "Plot equations, zoom, trace and find roots", emptyList()) { ToolOut(emptyList()) }

    private fun parse(text: String): Pair<GNode, Set<Int>> {
        val p = GParser(text)
        val n = p.parse()
        return n to p.uses
    }

    private fun splitTop(s: String): List<String>? {
        val parts = ArrayList<String>()
        var depth = 0
        var st = 0
        for (k in s.indices) {
            when (s[k]) {
                '(' -> depth++
                ')' -> { depth--; if (depth < 0) return null }
                ',' -> if (depth == 0) { parts.add(s.substring(st, k)); st = k + 1 }
            }
        }
        if (depth != 0) return null
        parts.add(s.substring(st))
        return parts
    }

    /** Reads one equation. Throws [CalcError] with a short message when it can't be read. */
    fun compile(raw: String): GPlot {
        val text = raw.trim()
        if (text.isEmpty()) throw CalcError("Type an equation")
        if (text.startsWith("(") && text.endsWith(")")) {
            val parts = splitTop(text.substring(1, text.length - 1))
            if (parts != null && (parts.size == 2 || parts.size == 4)) {
                val (fx, ux) = parse(parts[0])
                val (fy, uy) = parse(parts[1])
                var t0 = -10.0
                var t1 = 10.0
                if (parts.size == 4) {
                    t0 = parse(parts[2]).first.eval(DoubleArray(GVar.COUNT))
                    t1 = parse(parts[3]).first.eval(DoubleArray(GVar.COUNT))
                    if (!t0.isFinite() || !t1.isFinite() || t1 <= t0) throw CalcError("The range must go up")
                }
                return GPlot(GKind.PARAMETRIC, fx, fy, t0, t1, ux + uy)
            }
        }
        val eq = text.indexOf('=')
        if (eq < 0) {
            val (f, u) = parse(text)
            if (GVar.Y in u) throw CalcError("Write it as an equation, such as x^2 + y^2 = 9")
            return GPlot(GKind.EXPLICIT, f, null, 0.0, 0.0, u)
        }
        val l = text.substring(0, eq).trim()
        val r = text.substring(eq + 1).trim()
        if (l.isEmpty() || r.isEmpty()) throw CalcError("Both sides of = need something")
        val ll = l.lowercase().replace(" ", "")
        val rl = r.lowercase().replace(" ", "")
        if (ll == "r" || ll == "r(theta)" || ll == "r(θ)" || ll == "r(t)") {
            val (f, u) = parse(r)
            return GPlot(GKind.POLAR, f, null, 0.0, 4 * Math.PI, u)
        }
        if (ll == "y" || rl == "y") {
            val (f, u) = parse(if (ll == "y") r else l)
            if (GVar.Y !in u) return GPlot(GKind.EXPLICIT, f, null, 0.0, 0.0, u)
        }
        val (f, u) = parse("($l)-($r)")
        return GPlot(GKind.IMPLICIT, f, null, 0.0, 0.0, u)
    }

    private fun bisect(f: (Double) -> Double, lo0: Double, hi0: Double): Double {
        var lo = lo0
        var hi = hi0
        val flo = f(lo)
        repeat(60) {
            val mid = (lo + hi) / 2
            val fm = f(mid)
            if ((fm < 0) == (flo < 0)) lo = mid else hi = mid
        }
        return (lo + hi) / 2
    }

    /** Roots, peaks, dips, the y-intercept and crossings of the explicit curves between [x0] and [x1]. [v] holds the a to d values. */
    fun analyse(plots: List<Pair<Int, GPlot>>, v: DoubleArray, x0: Double, x1: Double): List<GPoint> {
        val out = ArrayList<GPoint>()
        val n = 1500
        val step = (x1 - x0) / n
        if (!(step > 0) || !step.isFinite()) return out
        val ex = plots.filter { it.second.kind == GKind.EXPLICIT }
        fun f(p: GPlot, x: Double): Double { v[GVar.X] = x; return p.a.eval(v) }
        val ys = ex.map { (_, p) -> DoubleArray(n + 1) { k -> f(p, x0 + k * step) } }
        for ((idx, pair) in ex.withIndex()) {
            val eq = pair.first
            val p = pair.second
            val y = ys[idx]
            var last = Double.NaN
            var count = 0
            for (k in 0 until n) {
                val a = y[k]
                val b = y[k + 1]
                if (!a.isFinite() || !b.isFinite()) continue
                var r = Double.NaN
                if (a == 0.0) r = x0 + k * step
                else if (a * b < 0) r = bisect({ f(p, it) }, x0 + k * step, x0 + (k + 1) * step)
                if (r.isNaN()) continue
                if (abs(f(p, r)) > 1e-4 * (1 + max(abs(a), abs(b)))) continue
                if (!last.isNaN() && abs(r - last) < step * 0.5) continue
                last = r
                if (count++ < 10) out.add(GPoint("ROOT", eq, r, 0.0))
            }
            var turns = 0
            for (k in 1 until n) {
                val a = y[k - 1]
                val b = y[k]
                val c = y[k + 1]
                if (!a.isFinite() || !b.isFinite() || !c.isFinite() || abs(b) > 1e5) continue
                val d1 = b - a
                val d2 = c - b
                if (!((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0))) continue
                val isMax = d1 > 0
                var lo = x0 + (k - 1) * step
                var hi = x0 + (k + 1) * step
                repeat(60) {
                    val m1 = lo + (hi - lo) / 3
                    val m2 = hi - (hi - lo) / 3
                    val better = if (isMax) f(p, m1) < f(p, m2) else f(p, m1) > f(p, m2)
                    if (better) lo = m1 else hi = m2
                }
                val xv = (lo + hi) / 2
                val fv = f(p, xv)
                if (!fv.isFinite() || abs(fv) > 1e6 || abs(fv - b) > abs(d1) + abs(d2) + 1e-9) continue
                if (turns++ < 10) {
                    out.add(GPoint(if (isMax) "MAX" else "MIN", eq, xv, fv))
                    if (abs(fv) < 1e-7 && out.none { it.kind == "ROOT" && it.eq == eq && abs(it.x - xv) < step * 3 }) out.add(GPoint("ROOT", eq, xv, 0.0))
                }
            }
            if (x0 <= 0.0 && 0.0 <= x1) {
                val yv = f(p, 0.0)
                if (yv.isFinite()) out.add(GPoint("Y-INT", eq, 0.0, yv))
            }
        }
        for (i in ex.indices) for (j in i + 1 until ex.size) {
            val pi = ex[i].second
            val pj = ex[j].second
            var count = 0
            for (k in 0 until n) {
                val a = ys[i][k] - ys[j][k]
                val b = ys[i][k + 1] - ys[j][k + 1]
                if (!a.isFinite() || !b.isFinite() || a * b >= 0) continue
                val r = bisect({ f(pi, it) - f(pj, it) }, x0 + k * step, x0 + (k + 1) * step)
                val yr = f(pi, r)
                if (!yr.isFinite() || abs(yr - f(pj, r)) > 1e-4 * (1 + abs(yr))) continue
                if (count++ < 6) out.add(GPoint("CROSS", ex[i].first, r, yr, ex[j].first))
            }
        }
        return out.take(40)
    }
}
