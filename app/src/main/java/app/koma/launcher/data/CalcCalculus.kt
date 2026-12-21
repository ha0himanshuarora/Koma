package app.koma.launcher.data

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** A formula in x that can be differentiated, integrated and printed. */
private sealed class E
private class N(val v: Double) : E()
private object X : E()
private class Add(val a: E, val b: E) : E()
private class Mul(val a: E, val b: E) : E()
private class Pw(val a: E, val b: E) : E()
private class Fn(val name: String, val a: E) : E()

private val fnNames = listOf("asin", "acos", "atan", "sinh", "cosh", "tanh", "sin", "cos", "tan", "exp", "ln", "log", "sqrt", "abs")

private fun isN(e: E, v: Double): Boolean = e is N && e.v == v

private fun coefOf(e: E): Double = if (e is Mul && e.a is N) e.a.v else if (e is N) e.v else 1.0

private fun restOf(e: E): E = if (e is Mul && e.a is N) e.b else if (e is N) N(1.0) else e

/** x raised to a power, as that power, or null if this isn't one. */
private fun xPower(e: E): Double? = when {
    e === X -> 1.0
    e is Pw && e.a === X && e.b is N -> e.b.v
    else -> null
}

private fun add(a: E, b: E): E = when {
    a is N && b is N -> N(a.v + b.v)
    isN(a, 0.0) -> b
    isN(b, 0.0) -> a
    else -> Add(a, b)
}

private fun mul(a: E, b: E): E {
    if (a is N && b is N) return N(a.v * b.v)
    if (isN(a, 0.0) || isN(b, 0.0)) return N(0.0)
    if (isN(a, 1.0)) return b
    if (isN(b, 1.0)) return a
    if (b is N) return mul(b, a)
    val c = coefOf(a) * coefOf(b)
    val ra = restOf(a)
    val rb = restOf(b)
    val pa = xPower(ra)
    val pb = xPower(rb)
    val core: E = if (pa != null && pb != null) pw(X, N(pa + pb)) else if (isN(ra, 1.0)) rb else if (isN(rb, 1.0)) ra else Mul(ra, rb)
    return if (c == 1.0) core else if (core is N) N(c * core.v) else Mul(N(c), core)
}

private fun pw(a: E, b: E): E = when {
    a is N && a.v == Math.E && b !is N -> Fn("exp", b)
    isN(b, 0.0) -> N(1.0)
    isN(b, 1.0) -> a
    a is N && b is N -> N(a.v.pow(b.v))
    a is Pw && a.b is N && b is N -> pw(a.a, N(a.b.v * b.v))
    else -> Pw(a, b)
}

private fun neg(a: E): E = mul(N(-1.0), a)

private class EParser(src: String) {
    private val s = src.lowercase().replace(" ", "").replace("²", "^2").replace("³", "^3").replace("π", "pi").replace("−", "-").replace("×", "*").replace("·", "*").replace("÷", "/").replace("√", "sqrt")
    private var i = 0

    fun parse(): E {
        if (s.isEmpty()) throw CalcError("Type a function of x")
        val e = expr()
        if (i < s.length) throw CalcError("Unexpected '${s[i]}'")
        return e
    }

    private fun expr(): E {
        var r = term()
        while (i < s.length && (s[i] == '+' || s[i] == '-')) {
            val op = s[i++]
            val t = term()
            r = add(r, if (op == '-') neg(t) else t)
        }
        return r
    }

    private fun startsFactor(): Boolean = i < s.length && (s[i] == '(' || s[i].isLetter() || s[i].isDigit() || s[i] == '.')

    private fun term(): E {
        var r = unary()
        while (i < s.length) {
            val c = s[i]
            if (c == '*') { i++; r = mul(r, unary()) }
            else if (c == '/') { i++; r = mul(r, pw(unary(), N(-1.0))) }
            else if (startsFactor()) r = mul(r, unary())
            else break
        }
        return r
    }

    private fun unary(): E {
        if (i < s.length && s[i] == '-') { i++; return neg(unary()) }
        if (i < s.length && s[i] == '+') { i++; return unary() }
        return power()
    }

    private fun power(): E {
        val b = atom()
        if (i < s.length && s[i] == '^') { i++; return pw(b, unary()) }
        return b
    }

    private fun atom(): E {
        if (i >= s.length) throw CalcError("The formula ends too soon")
        val c = s[i]
        if (c == '(') {
            i++
            val e = expr()
            if (i >= s.length || s[i] != ')') throw CalcError("Missing )")
            i++
            return e
        }
        if (c.isDigit() || c == '.') {
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            return N(s.substring(st, i).toDoubleOrNull() ?: throw CalcError("Not a number"))
        }
        if (s.startsWith("pi", i)) { i += 2; return N(PI) }
        for (n in fnNames) if (s.startsWith(n, i)) {
            i += n.length
            val arg = if (i < s.length && s[i] == '(') atom() else power()
            return when (n) {
                "sqrt" -> pw(arg, N(0.5))
                "log" -> mul(Fn("ln", arg), N(1 / ln(10.0)))
                else -> Fn(n, arg)
            }
        }
        if (c == 'x') { i++; return X }
        if (c == 'e') { i++; return N(Math.E) }
        throw CalcError("Unexpected '$c'. Use x as the variable")
    }
}

private fun parseE(text: String): E = EParser(text).parse()

/** A number such as 2, 0.5, pi/2 or 3e... evaluated once. */
internal fun constValue(text: String): Double {
    val v = ev(parseE(text.trim()), 0.0)
    if (!v.isFinite()) throw CalcError("Not a number: $text")
    return v
}

private fun ev(e: E, x: Double): Double = when (e) {
    is N -> e.v
    is Add -> ev(e.a, x) + ev(e.b, x)
    is Mul -> ev(e.a, x) * ev(e.b, x)
    is Pw -> ev(e.a, x).pow(ev(e.b, x))
    is Fn -> {
        val t = ev(e.a, x)
        when (e.name) {
            "sin" -> Math.sin(t); "cos" -> Math.cos(t); "tan" -> Math.tan(t)
            "asin" -> Math.asin(t); "acos" -> Math.acos(t); "atan" -> Math.atan(t)
            "sinh" -> Math.sinh(t); "cosh" -> Math.cosh(t); "tanh" -> Math.tanh(t)
            "exp" -> exp(t); "ln" -> ln(t); "sign" -> Math.signum(t); else -> abs(t)
        }
    }
    else -> x
}

private fun diff(e: E): E = when (e) {
    is N -> N(0.0)
    is Add -> add(diff(e.a), diff(e.b))
    is Mul -> add(mul(diff(e.a), e.b), mul(e.a, diff(e.b)))
    is Pw -> if (e.b is N) mul(mul(e.b, pw(e.a, N(e.b.v - 1))), diff(e.a))
    else mul(e, add(mul(diff(e.b), Fn("ln", e.a)), mul(e.b, mul(diff(e.a), pw(e.a, N(-1.0))))))
    is Fn -> {
        val d = diff(e.a)
        val a = e.a
        mul(
            when (e.name) {
                "sin" -> Fn("cos", a)
                "cos" -> neg(Fn("sin", a))
                "tan" -> pw(Fn("cos", a), N(-2.0))
                "exp" -> e
                "ln" -> pw(a, N(-1.0))
                "asin" -> pw(add(N(1.0), neg(pw(a, N(2.0)))), N(-0.5))
                "acos" -> neg(pw(add(N(1.0), neg(pw(a, N(2.0)))), N(-0.5)))
                "atan" -> pw(add(N(1.0), pw(a, N(2.0))), N(-1.0))
                "sinh" -> Fn("cosh", a)
                "cosh" -> Fn("sinh", a)
                "tanh" -> pw(Fn("cosh", a), N(-2.0))
                else -> Fn("sign", a)
            },
            d,
        )
    }
    else -> N(1.0)
}

private fun numText(v: Double): String = if (abs(v - Math.rint(v)) < 1e-12 && abs(v) < 1e12) Math.rint(v).toLong().toString() else CalcFmt.num(v, 6)

/** p/q when [v] is a simple fraction, else null. */
private fun fracText(v: Double): String? {
    if (abs(v - Math.rint(v)) < 1e-12) return null
    for (q in 2..12) {
        val p = v * q
        if (abs(p - Math.rint(p)) < 1e-9) return numText(Math.rint(p)) + "/" + q
    }
    return null
}

private val supers = "⁰¹²³⁴⁵⁶⁷⁸⁹"

private fun power(base: String, b: E): String {
    if (b is N) {
        val v = b.v
        if (v == Math.rint(v) && v in 2.0..9.0) return base + supers[v.toInt()]
        if (v == 0.5) return "√($base)"
        if (v == -1.0) return "1 ÷ $base"
        if (v == Math.rint(v) && v >= 0) return base + "^" + numText(v)
        return base + "^(" + (fracText(v) ?: numText(v)) + ")"
    }
    val ex = show(b)
    return base + "^" + (if (b === X || b is Fn) ex else "($ex)")
}

private fun show(e: E, parent: Int = 0): String = when (e) {
    is N -> fracText(e.v)?.let { if (parent > 0) "($it)" else it } ?: if (e.v < 0 && parent > 0) "(${numText(e.v)})" else numText(e.v)
    is Add -> {
        val r = show(e.b)
        val s = if (r.startsWith("-")) "${show(e.a)} − ${r.substring(1)}" else "${show(e.a)} + $r"
        if (parent > 0) "($s)" else s
    }
    is Mul -> {
        val a = e.a
        val s = when {
            a is N && a.v == -1.0 -> "-" + show(e.b, 2)
            a is N && abs(a.v) < 1 && abs(1 / a.v - Math.rint(1 / a.v)) < 1e-9 && Math.rint(1 / a.v) in 2.0..12.0 ->
                (if (a.v < 0) "-" else "") + show(e.b, 2) + " ÷ " + numText(Math.rint(1 / abs(a.v)))
            a is N -> (fracText(a.v)?.let { "($it)" } ?: numText(a.v)) + (if (e.b is N) "·" else "") + show(e.b, 2)
            e.b is Pw && e.b.b is N && e.b.b.v < 0 -> show(a, 2) + " ÷ " + show(pw(e.b.a, N(-e.b.b.v)), 3)
            else -> show(a, 2) + "·" + show(e.b, 2)
        }
        if (parent > 2) "($s)" else s
    }
    is Pw -> power(show(e.a, 4), e.b)
    is Fn -> when (e.name) {
        "abs" -> "|${show(e.a)}|"
        "exp" -> "e^" + (if (e.a === X || e.a is N && e.a.v >= 0 && e.a.v == Math.rint(e.a.v)) show(e.a) else "(${show(e.a)})")
        else -> "${e.name}(${show(e.a)})"
    }
    else -> "x"
}

private fun flatten(e: E, out: MutableList<E>) {
    if (e is Add) { flatten(e.a, out); flatten(e.b, out) } else out.add(e)
}

/** Adds up like terms, so 2x² + 3x² becomes 5x². */
private fun collect(e: E): E {
    val terms = ArrayList<E>()
    flatten(e, terms)
    val keys = LinkedHashMap<String, Pair<Double, E>>()
    for (t in terms) {
        val rest = restOf(t)
        val k = show(rest)
        val old = keys[k]
        keys[k] = (coefOf(t) + (old?.first ?: 0.0)) to rest
    }
    val sorted = keys.values.sortedByDescending { (_, r) -> xPower(r) ?: if (isN(r, 1.0)) -1.0 else 0.5 }
    var out: E = N(0.0)
    for ((c, r) in sorted) if (abs(c) > 1e-14) out = add(out, mul(N(c), r))
    return out
}

/** The antiderivative, or null when this method can't find one. */
private fun integrate(e0: E): E? = integrateRaw(e0)?.let { collect(it) }

private fun integrateRaw(e0: E): E? {
    val e = collect(expand(e0))
    return when (e) {
        is N -> mul(e, X)
        is Add -> { val a = integrateRaw(e.a); val b = integrateRaw(e.b); if (a == null || b == null) null else add(a, b) }
        is Mul -> if (e.a is N) integrateRaw(e.b)?.let { mul(e.a, it) } else null
        is Pw -> {
            val k = e.b
            val lin = linear(e.a)
            if (k is N && lin != null) {
                if (k.v == -1.0) mul(N(1 / lin), Fn("ln", Fn("abs", e.a))) else mul(N(1 / ((k.v + 1) * lin)), pw(e.a, N(k.v + 1)))
            } else null
        }
        is Fn -> {
            val lin = linear(e.a)
            if (lin == null) null else when (e.name) {
                "sin" -> mul(N(-1 / lin), Fn("cos", e.a))
                "cos" -> mul(N(1 / lin), Fn("sin", e.a))
                "exp" -> mul(N(1 / lin), e)
                "sinh" -> mul(N(1 / lin), Fn("cosh", e.a))
                "cosh" -> mul(N(1 / lin), Fn("sinh", e.a))
                else -> null
            }
        }
        else -> mul(N(0.5), pw(X, N(2.0)))
    }
}

/** k when [e] is k·x + m, else null. */
private fun linear(e: E): Double? {
    val d = diff(e)
    if (d !is N || d.v == 0.0) return null
    return d.v
}

private fun expand(e: E): E = when (e) {
    is Add -> add(expand(e.a), expand(e.b))
    is Mul -> {
        val a = expand(e.a)
        val b = expand(e.b)
        if (a is Add) add(expand(mul(a.a, b)), expand(mul(a.b, b)))
        else if (b is Add) add(expand(mul(a, b.a)), expand(mul(a, b.b)))
        else mul(a, b)
    }
    is Pw -> {
        val k = e.b
        if (e.a is Add && k is N && k.v == floor(k.v) && k.v in 2.0..8.0) {
            var r: E = e.a
            for (i in 2..k.v.toInt()) r = expand(mul(r, e.a))
            r
        } else e
    }
    else -> e
}

/** Calculus: derivatives, integrals, limits, Taylor series, differential equations, series and recurrences. */
object CalcusTools {
    private fun fmt(d: Double): String = CalcFmt.num(d, 8)

    private fun curveNode(e: E): GNode = GNode { v -> ev(e, v[0]) }

    private fun pointOf(t: String): Double = constValue(t)

    private val derivative: CalcTool = CalcTool(
        "derivative", "Derivative", "Rules applied for you, with the tangent at a point",
        listOf(
            ToolField("f", "Function of x", ToolIn.TEXT, "x^3 sin(x)", "x^3 sin(x)"),
            ToolField("n", "Which derivative (1 to 4)", ToolIn.TEXT, "1", "1"),
            ToolField("p", "At the point x = (optional)", ToolIn.TEXT, "1", "1"),
        ),
    ) { f ->
        val e = parseE(f.t("f"))
        val n = Parse.small(f.t("n").ifEmpty { "1" }, 1, 4, "The order")
        var d = e
        val steps = ArrayList<String>()
        steps.add("f(x) = ${show(e)}")
        for (k in 1..n) {
            d = collect(diff(d))
            steps.add("f${"′".repeat(k).takeIf { k <= 3 } ?: "⁽$k⁾"}(x) = ${show(d)}")
        }
        steps.add("Rules used: power, product, chain, and the standard derivatives of sin, cos, tan, exp, ln.")
        val ans = arrayListOf("Derivative = ${show(d)}")
        var chart: Chart = CurveChart(curveNode(e), -6.0, 6.0)
        if (f.t("p").isNotEmpty()) {
            val x0 = pointOf(f.t("p"))
            val y0 = ev(e, x0)
            val dv = ev(d, x0)
            ans.add("Value at x = ${fmt(x0)}: ${fmt(dv)}")
            if (n == 1 && y0.isFinite() && dv.isFinite()) {
                val m = dv
                ans.add("Tangent line: y = ${fmt(m)}x ${if (y0 - m * x0 < 0) "−" else "+"} ${fmt(abs(y0 - m * x0))}")
                val w = 3.0
                val lo = if (abs(x0) <= 6) -6.0 else x0 - 6
                chart = CurveChart(curveNode(e), lo, lo + 12, listOf(doubleArrayOf(x0, y0, 1.0)), listOf(doubleArrayOf(x0 - w, y0 - m * w, x0 + w, y0 + m * w, 2.0)))
            }
        }
        val out = ToolOut(ans, steps, emptyList(), chart)
        val at = f.t("p").takeIf { it.isNotEmpty() }?.let { pointOf(it) }
        if (at != null && n == 1 && ev(e, at).isFinite()) out.draggable(listOf(Handle(at, ev(e, at), 1))) { _, x, _ -> mapOf("p" to CalcFmt.put(x)) } else out
    }

    private val integral: CalcTool = CalcTool(
        "antiderivative", "Integral", "Antiderivative for common forms, and the area between two limits",
        listOf(
            ToolField("f", "Function of x", ToolIn.TEXT, "3x^2 + 2x + 1", "3x^2 + 2x + 1"),
            ToolField("a", "Lower limit (optional)", ToolIn.TEXT, "0", "0"),
            ToolField("b", "Upper limit (optional)", ToolIn.TEXT, "2", "2"),
        ),
    ) { f ->
        val e = parseE(f.t("f"))
        val anti = integrate(e)
        val ans = ArrayList<String>()
        val steps = ArrayList<String>()
        if (anti != null) {
            ans.add("∫ f dx = ${show(anti)} + C")
            steps.add("Term by term: ∫ xⁿ dx = xⁿ⁺¹ ÷ (n + 1), ∫ sin = −cos, ∫ cos = sin, ∫ eˣ = eˣ, ∫ 1÷x = ln|x|, with a factor 1 ÷ k when the inside is kx + m.")
        } else if (f.t("a").isEmpty() || f.t("b").isEmpty()) throw CalcError("No simple antiderivative found. Give both limits for a numerical answer")
        var chart: Chart = CurveChart(curveNode(e), -6.0, 6.0)
        if (f.t("a").isNotEmpty() && f.t("b").isNotEmpty()) {
            val a = pointOf(f.t("a"))
            val b = pointOf(f.t("b"))
            val n = 4000
            val h = (b - a) / n
            var s = ev(e, a) + ev(e, b)
            for (i in 1 until n) s += ev(e, a + i * h) * (if (i % 2 == 1) 4 else 2)
            val num = s * h / 3
            if (!num.isFinite()) throw CalcError("The function is undefined somewhere between the limits")
            if (anti != null) {
                val exact = ev(anti, b) - ev(anti, a)
                ans.add("Definite integral = ${fmt(if (exact.isFinite()) exact else num)}")
                steps.add("F(b) − F(a) = ${fmt(ev(anti, b))} − ${fmt(ev(anti, a))}")
            } else {
                ans.add("Area (numerical) = ${fmt(num)}")
                steps.add("No simple antiderivative, so Simpson's rule with 4000 slices was used.")
            }
            val q = ArrayList<DoubleArray>()
            val m = 80
            for (i in 0 until m) {
                val x0 = a + (b - a) * i / m
                val x1 = a + (b - a) * (i + 1) / m
                val y = ev(e, (x0 + x1) / 2)
                if (y.isFinite()) q.add(doubleArrayOf(x0, x1, 0.0, y))
            }
            val lo = min(-6.0, min(a, b) - 1)
            chart = CurveChart(curveNode(e), lo, max(lo + 12, max(a, b) + 1), emptyList(), emptyList(), q, true)
            val out = ToolOut(ans, steps, emptyList(), chart)
            val ya = ev(e, a)
            val yb = ev(e, b)
            return@CalcTool if (ya.isFinite() && yb.isFinite()) out.draggable(listOf(Handle(a, ya, 1), Handle(b, yb, 1))) { i, x, _ -> mapOf(if (i == 0) "a" to CalcFmt.put(x) else "b" to CalcFmt.put(x)) } else out
        }
        ToolOut(ans, steps, emptyList(), chart)
    }

    private val limit: CalcTool = CalcTool(
        "limit", "Limit", "What f(x) approaches, from both sides",
        listOf(
            ToolField("f", "Function of x", ToolIn.TEXT, "sin(x)/x", "sin(x)/x"),
            ToolField("a", "x approaches (a number, inf or -inf)", ToolIn.TEXT, "0", "0"),
        ),
    ) { f ->
        val e = parseE(f.t("f"))
        val at = f.t("a").lowercase().replace("∞", "inf")
        val table = ArrayList<String>()
        val ans = ArrayList<String>()
        if (at == "inf" || at == "+inf" || at == "-inf") {
            val sgn = if (at == "-inf") -1.0 else 1.0
            table.add("x               f(x)")
            var last = Double.NaN
            for (k in 1..8) {
                val x = sgn * 10.0.pow(k)
                last = ev(e, x)
                table.add(fmt(x).padEnd(15) + " " + fmt(last))
            }
            val prev = ev(e, sgn * 1e7)
            ans.add(when {
                last.isNaN() -> "Limit = does not exist"
                abs(last) > 1e6 -> "Limit = ${if (last > 0) "∞" else "-∞"}"
                abs(last - prev) < 1e-5 * max(1.0, abs(last)) -> "Limit = ${fmt(last)}"
                else -> "Limit = does not exist (the values keep changing)"
            })
        } else {
            val a = pointOf(at)
            table.add("h               f(a − h)        f(a + h)")
            var l = Double.NaN
            var r = Double.NaN
            for (k in 1..9) {
                val h = 10.0.pow(-k)
                l = ev(e, a - h)
                r = ev(e, a + h)
                table.add(("1e-$k").padEnd(15) + " " + fmt(l).padEnd(15) + " " + fmt(r))
            }
            val direct = ev(e, a)
            ans.add(when {
                l.isNaN() || r.isNaN() -> "Limit = does not exist"
                abs(l) > 1e6 && abs(r) > 1e6 && l * r > 0 -> "Limit = ${if (l > 0) "∞" else "-∞"}"
                abs(l - r) < 1e-4 * max(1.0, abs(l)) -> "Limit = ${fmt((l + r) / 2)}"
                abs(l) > 1e6 && abs(r) > 1e6 -> "Limit = does not exist (${if (l > 0) "∞" else "-∞"} from the left, ${if (r > 0) "∞" else "-∞"} from the right)"
                else -> "Limit = does not exist (left ${fmt(l)}, right ${fmt(r)})"
            })
            ans.add("f(a) itself = ${if (direct.isFinite()) fmt(direct) else "undefined"}")
        }
        ToolOut(ans, listOf("The values are worked out closer and closer to the point, from each side. The limit exists when both sides settle on one number."), table)
    }

    private val taylor: CalcTool = CalcTool(
        "taylor", "Taylor series", "A polynomial that copies f near a point",
        listOf(
            ToolField("f", "Function of x", ToolIn.TEXT, "exp(x)", "exp(x)"),
            ToolField("a", "Centre", ToolIn.TEXT, "0", "0"),
            ToolField("n", "Up to power (1 to 10)", ToolIn.TEXT, "5", "5"),
        ),
    ) { f ->
        val e = parseE(f.t("f"))
        val a = pointOf(f.t("a").ifEmpty { "0" })
        val n = Parse.small(f.t("n").ifEmpty { "5" }, 1, 10, "The power")
        val co = ArrayList<Double>()
        var d = e
        var fact = 1.0
        for (k in 0..n) {
            if (k > 0) { d = diff(d); fact *= k }
            val v = ev(d, a) / fact
            if (!v.isFinite()) throw CalcError("f isn't defined at the centre")
            co.add(v)
        }
        val terms = ArrayList<String>()
        var kf = 1L
        for (k in 0..n) {
            if (k > 0) kf *= k
            if (abs(co[k]) < 1e-12) continue
            val base = if (a == 0.0) "x" else "(x ${if (a < 0) "+" else "−"} ${fmt(abs(a))})"
            val raw = co[k] * kf
            val exact = abs(raw - Math.rint(raw)) < 1e-8 * maxOf(1.0, abs(raw))
            var num = if (exact) Math.rint(raw).toLong() else 0L
            var den = kf
            if (exact) { val g = java.math.BigInteger.valueOf(abs(num)).gcd(java.math.BigInteger.valueOf(den)).toLong(); num /= g; den /= g }
            val power = when (k) { 0 -> ""; 1 -> base; else -> base + CalcFmt.sup(k) }
            val body = if (exact) {
                val top = if (power.isEmpty()) abs(num).toString() else if (abs(num) == 1L) power else abs(num).toString() + power
                if (den == 1L) top else "$top/$den"
            } else {
                val c = fmt(abs(co[k]))
                if (power.isEmpty()) c else (if (abs(co[k]) == 1.0) "" else "$c·") + power
            }
            terms.add((if (terms.isEmpty()) (if (co[k] < 0) "-" else "") else if (co[k] < 0) " − " else " + ") + body)
        }
        val poly = GNode { v -> var s = 0.0; for (k in n downTo 0) s = s * (v[0] - a) + co[k]; s }
        val xlo = if (abs(a) <= 6) -6.0 else a - 6
        val xhi = xlo + 12
        ToolOut(
            listOf("f(x) ≈ ${terms.joinToString("")}"),
            listOf("Coefficient k = f⁽ᵏ⁾(a) ÷ k!", "Coefficients from k = 0: " + co.joinToString(", ") { fmt(it) }),
            emptyList(),
            CurveChart(curveNode(e), xlo, xhi, listOf(doubleArrayOf(a, ev(e, a), 1.0))),
            listOf(CurveChart(poly, xlo, xhi, listOf(doubleArrayOf(a, ev(e, a), 1.0)))),
        ).draggable(listOf(Handle(a, ev(e, a), 1))) { _, x, _ -> mapOf("a" to CalcFmt.put(x)) }
    }

    private val ode: CalcTool = CalcTool(
        "ode", "Differential equation", "dy/dx = f(x, y) from a starting point, by Runge–Kutta",
        listOf(
            ToolField("f", "dy/dx =", ToolIn.TEXT, "x + y", "x + y"),
            ToolField("x0", "Start x", ToolIn.TEXT, "0", "0"),
            ToolField("y0", "Start y", ToolIn.TEXT, "1", "1"),
            ToolField("x1", "End x", ToolIn.TEXT, "2", "2"),
            ToolField("n", "Steps (1 to 400)", ToolIn.TEXT, "20", "20"),
        ),
    ) { f ->
        val p = Graphing.compile("0=(" + f.t("f") + ")")
        val v = DoubleArray(GVar.COUNT)
        for (k in 3 until 7) v[k] = 1.0
        val g = { x: Double, y: Double -> v[GVar.X] = x; v[GVar.Y] = y; -p.a.eval(v) }
        val x0 = pointOf(f.t("x0")); val y0 = pointOf(f.t("y0")); val x1 = pointOf(f.t("x1"))
        val n = Parse.small(f.t("n").ifEmpty { "20" }, 1, 400, "Steps")
        val h = (x1 - x0) / n
        if (h == 0.0) throw CalcError("The end must differ from the start")
        val xs = arrayListOf(x0)
        val rk = arrayListOf(y0)
        var y = y0
        var ye = y0
        var x = x0
        for (i in 0 until n) {
            val k1 = g(x, y)
            val k2 = g(x + h / 2, y + h / 2 * k1)
            val k3 = g(x + h / 2, y + h / 2 * k2)
            val k4 = g(x + h, y + h * k3)
            y += h / 6 * (k1 + 2 * k2 + 2 * k3 + k4)
            ye += h * g(x, ye)
            x += h
            if (!y.isFinite()) throw CalcError("The solution blows up before x = ${fmt(x1)}")
            xs.add(x)
            rk.add(y)
        }
        val table = arrayListOf("x               y (Runge–Kutta)")
        val every = max(1, n / 25)
        for (i in 0..n step every) table.add(fmt(xs[i]).padEnd(15) + " " + fmt(rk[i]))
        ToolOut(
            listOf("y(${fmt(x1)}) ≈ ${fmt(y)}", "Euler's method gives ${fmt(ye)} with the same steps"),
            listOf("Each step uses four slopes: y ← y + h ÷ 6 × (k₁ + 2k₂ + 2k₃ + k₄)", "Step size h = ${fmt(h)}"),
            table,
            LinesChart(xs, rk),
        )
    }

    private val series: CalcTool = CalcTool(
        "series", "Sum of a series", "Add f(k) from k = a, and test if it settles",
        listOf(
            ToolField("f", "Term, using x for k", ToolIn.TEXT, "1/x^2", "1/x^2"),
            ToolField("a", "From k =", ToolIn.TEXT, "1", "1"),
            ToolField("b", "To k = (a number or inf)", ToolIn.TEXT, "inf", "inf"),
        ),
    ) { f ->
        val e = parseE(f.t("f"))
        val a = Parse.small(f.t("a").ifEmpty { "1" }, -1000, 1000000, "From")
        val infinite = f.t("b").lowercase().let { it == "inf" || it == "∞" }
        val ans = ArrayList<String>()
        val steps = ArrayList<String>()
        val ps = ArrayList<Double>()
        val ks = ArrayList<Double>()
        if (!infinite) {
            val b = Parse.small(f.t("b"), a, a + 1000000, "To")
            var s = 0.0
            for (k in a..b) {
                s += ev(e, k.toDouble())
                if (k - a < 60) { ks.add(k.toDouble()); ps.add(s) }
            }
            ans.add("Sum = ${fmt(s)}")
            steps.add("${b - a + 1} terms added")
        } else {
            var s = 0.0
            var k = a
            val total = 2000000
            val marks = ArrayList<Double>()
            for (i in 0 until total) {
                s += ev(e, k.toDouble())
                if (i < 60) { ks.add(k.toDouble()); ps.add(s) }
                if (i == total / 2 - 1 || i == total - 1) marks.add(s)
                k++
            }
            val t1 = ev(e, (a + 1000).toDouble())
            val t2 = ev(e, (a + 2000).toDouble())
            val ratio = abs(ev(e, (a + 1001).toDouble()) / t1)
            val last = marks.last()
            val moved = abs(marks[1] - marks[0])
            when {
                !last.isFinite() -> ans.add("Diverges (the terms are undefined or too large)")
                abs(t2) > 1e-3 -> ans.add("Diverges: the terms don't shrink to 0")
                moved < 1e-5 * max(1.0, abs(last)) -> ans.add("Converges to about ${fmt(last)}")
                else -> ans.add("Diverges, or settles too slowly to tell (partial sum ${fmt(last)})")
            }
            steps.add("Partial sums at 1 million and 2 million terms: ${fmt(marks[0])} and ${fmt(marks[1])}")
            steps.add("Ratio of neighbouring terms near k = ${a + 1000}: ${fmt(ratio)} (below 1 suggests convergence by the ratio test; close to 1 is inconclusive)")
        }
        ToolOut(ans, steps, emptyList(), LinesChart(ks, ps))
    }

    private val recur: CalcTool = CalcTool(
        "recurrence", "Recurrence and Fibonacci", "Each term from the ones before it",
        listOf(
            ToolField("c", "Multipliers c₁, c₂, … in a(n) = c₁a(n−1) + c₂a(n−2) + …", ToolIn.LIST, "1 1", "1 1"),
            ToolField("s", "Starting terms (as many as multipliers)", ToolIn.LIST, "0 1", "0 1"),
            ToolField("n", "Find term number (up to 3000)", ToolIn.TEXT, "50", "50"),
        ),
    ) { f ->
        val c = Parse.fracs(f.t("c"))
        val s = Parse.fracs(f.t("s"))
        if (c.isEmpty() || c.size > 6) throw CalcError("Give 1 to 6 multipliers")
        if (s.size != c.size) throw CalcError("Give ${c.size} starting term${if (c.size > 1) "s" else ""}")
        val n = Parse.small(f.t("n").ifEmpty { "10" }, 1, 3000, "The term number")
        val a = ArrayList<Frac>(s)
        while (a.size < n) {
            var t = Frac.ZERO
            for (j in c.indices) t += c[j] * a[a.size - 1 - j]
            a.add(t)
        }
        val shown = a.take(20).joinToString(", ") { it.plain() }
        val nth = a[n - 1].plain()
        val big = if (nth.length > 60) nth.take(30) + "…" + nth.takeLast(10) + "  (${nth.length} digits)" else nth
        val ratio = if (n >= 3 && a[n - 2].signum != 0) (a[n - 1] / a[n - 2]).dec(10) else "none yet"
        val ans = arrayListOf("Term $n = $big", "Ratio of the last two terms = $ratio")
        val m = min(n, 30)
        ToolOut(ans, listOf("First terms: $shown${if (n > 20) ", …" else ""}"), emptyList(), LinesChart((1..m).map { it.toDouble() }, a.take(m).map { it.toDouble() }))
    }

    val group: ToolGroup = ToolGroup("CALCULUS", "tool_calculus", listOf(derivative, integral, limit, taylor, ode, series, recur))
}
