package app.koma.launcher.data

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext

/** An exact fraction, always in lowest terms with a positive denominator. */
class Frac private constructor(val n: BigInteger, val d: BigInteger) : Comparable<Frac> {
    companion object {
        val ZERO = Frac(BigInteger.ZERO, BigInteger.ONE)
        val ONE = Frac(BigInteger.ONE, BigInteger.ONE)

        fun of(n: BigInteger, d: BigInteger = BigInteger.ONE): Frac {
            if (d.signum() == 0) throw CalcError("Division by zero")
            if (n.signum() == 0) return ZERO
            val g = n.gcd(d)
            val nn = n.divide(g)
            val dd = d.divide(g)
            return if (dd.signum() < 0) Frac(nn.negate(), dd.negate()) else Frac(nn, dd)
        }

        fun of(v: Long): Frac = of(BigInteger.valueOf(v))

        /** A whole number, a decimal or a fraction such as 3/4 (either part may be a decimal). */
        fun parse(text: String): Frac {
            val t = text.trim().replace(" ", "").replace("−", "-")
            if (t.isEmpty()) throw CalcError("Enter a number")
            val slash = t.indexOf('/')
            if (slash > 0) return parse(t.substring(0, slash)) / parse(t.substring(slash + 1))
            return try {
                val b = BigDecimal(t)
                if (b.scale() > 0) of(b.unscaledValue(), BigInteger.TEN.pow(b.scale())) else of(b.toBigIntegerExact())
            } catch (e: NumberFormatException) {
                throw CalcError("Not a number: $text")
            } catch (e: ArithmeticException) {
                throw CalcError("Not a number: $text")
            }
        }
    }

    val isInt: Boolean get() = d == BigInteger.ONE
    val signum: Int get() = n.signum()

    operator fun plus(o: Frac): Frac = of(n * o.d + o.n * d, d * o.d)
    operator fun minus(o: Frac): Frac = of(n * o.d - o.n * d, d * o.d)
    operator fun times(o: Frac): Frac = of(n * o.n, d * o.d)
    operator fun div(o: Frac): Frac {
        if (o.n.signum() == 0) throw CalcError("Division by zero")
        return of(n * o.d, d * o.n)
    }
    operator fun unaryMinus(): Frac = Frac(n.negate(), d)
    fun abs(): Frac = if (n.signum() < 0) -this else this
    fun pow(e: Int): Frac = if (e >= 0) of(n.pow(e), d.pow(e)) else of(d.pow(-e), n.pow(-e))

    override fun compareTo(other: Frac): Int = (n * other.d).compareTo(other.n * d)
    override fun equals(other: Any?): Boolean = other is Frac && n == other.n && d == other.d
    override fun hashCode(): Int = n.hashCode() * 31 + d.hashCode()
    override fun toString(): String = if (isInt) n.toString() else "$n/$d"

    fun toDouble(): Double = BigDecimal(n).divide(BigDecimal(d), MathContext.DECIMAL64).toDouble()

    /** The value as a decimal with up to [sig] significant digits. */
    fun dec(sig: Int = 10): String = BigDecimal(n).divide(BigDecimal(d), MathContext(sig)).stripTrailingZeros().toPlainString()

    /** A whole number as it is, otherwise its decimal. For results that are read, not worked on. */
    fun plain(): String = if (isInt) n.toString() else dec()

    private fun terminates(): Boolean {
        var x = d
        val two = BigInteger.valueOf(2)
        val five = BigInteger.valueOf(5)
        while (x.mod(two).signum() == 0) x = x.divide(two)
        while (x.mod(five).signum() == 0) x = x.divide(five)
        return x == BigInteger.ONE
    }

    /** "5", "3/4 = 0.75" or "1/3 ≈ 0.3333333333". */
    fun full(): String = when {
        isInt -> n.toString()
        terminates() -> "$n/$d = ${dec(30)}"
        else -> "$n/$d ≈ ${dec()}"
    }
}

/** Number formatting for the calculator tools. */
object CalcFmt {
    fun num(x: Double, sig: Int = 10): String {
        if (x.isNaN()) return "undefined"
        if (x.isInfinite()) return if (x > 0) "∞" else "-∞"
        if (x == 0.0) return "0"
        val b = BigDecimal(x).round(MathContext(sig)).stripTrailingZeros()
        val a = Math.abs(x)
        return if (a >= 1e-6 && a < 1e15) b.toPlainString() else b.toString()
    }

    /** A complex number from its parts, such as "3 + 4i" or "-1.5 - 0.5i". */
    fun cx(re: Double, im: Double): String {
        val r = if (Math.abs(re) < 1e-10 * (1 + Math.abs(im))) 0.0 else re
        val i = if (Math.abs(im) < 1e-10 * (1 + Math.abs(re))) 0.0 else im
        if (i == 0.0) return num(r)
        val imag = (if (Math.abs(i) == 1.0) "" else num(Math.abs(i))) + "i"
        if (r == 0.0) return (if (i < 0) "-" else "") + imag
        return num(r) + (if (i < 0) " - " else " + ") + imag
    }

    /** A value as typed back into an input box. */
    fun put(x: Double): String = num(x, 5)

    fun sup(n: Int): String = n.toString().map { "⁰¹²³⁴⁵⁶⁷⁸⁹"[it - '0'] }.joinToString("")
    fun sub(n: Int): String = n.toString().map { "₀₁₂₃₄₅₆₇₈₉"[it - '0'] }.joinToString("")
}

/** What a field on a tool screen holds. MATRIX is a grid (or typed rows), LIST numbers or words in a line, CHOICE one of [ToolField.options]. */
enum class ToolIn { TEXT, LIST, MATRIX, CHOICE, LINES }

class ToolField(
    val key: String,
    val label: String,
    val kind: ToolIn = ToolIn.TEXT,
    val hint: String = "",
    val default: String = "",
    val options: List<Pair<String, String>> = emptyList(),
    /** For a CHOICE: when an option is picked, these other fields are set to the values listed for it. */
    val presets: Map<String, Map<String, String>> = emptyMap(),
    /** The key of a CHOICE field and, for each of its options, the label this field wears. */
    val labels: Pair<String, Map<String, String>>? = null,
)

/**
 * What a tool works out. [answer] lines read "Label = value" (a line with no " = " is shown whole), [table] is drawn in
 * a fixed-width font (matrices, truth tables) and [steps] is the working.
 */
/** A grab point on a chart. [move] is 1 to slide sideways only, 2 for up and down only, 3 for both. */
class Handle(val x: Double, val y: Double, val move: Int = 3)

class ToolOut(val answer: List<String>, steps: List<String> = emptyList(), val table: List<String> = emptyList(), val chart: Chart? = null, val more: List<Chart> = emptyList()) {
    /** Grab points on [chart]. Dragging one calls [drag] with its index and the new x and y, and it returns the input boxes to rewrite. */
    var handles: List<Handle> = emptyList()
    var drag: ((Int, Double, Double) -> Map<String, String>)? = null
    val steps: List<String> = if (steps.size > 200) steps.take(200) + "…and ${steps.size - 200} more lines" else steps
    fun text(): String = (answer + table).joinToString("\n")
}

internal fun ToolOut.draggable(handles: List<Handle>, drag: (Int, Double, Double) -> Map<String, String>): ToolOut {
    this.handles = handles
    this.drag = drag
    return this
}

class CalcTool(val id: String, val name: String, val sub: String, val fields: List<ToolField>, val run: (Map<String, String>) -> ToolOut)

class ToolGroup(val name: String, val glyph: String, val tools: List<CalcTool>)

object CalcTools {
    val groups: List<ToolGroup> by lazy {
        fun merge(name: String, glyph: String, vararg parts: ToolGroup) = ToolGroup(name, glyph, parts.flatMap { it.tools })
        listOf(
            merge("NUMBERS", "tool_number", NumberTools.group, BaseTools.group), EquationTools.group, StatsTools.group, MatrixTools.group, ComplexTools.group,
            CalcusTools.group, merge("PROBABILITY AND TESTS", "tool_prob", ProbTools.group, InferTools.group),
            merge("SETS AND LOGIC", "tool_logic", SetTools.group, LogicTools.group), GeoTools.group, FinanceTools.group,
            ChartTools.group, merge("GRAPHS", "tool_network", NetTools.group, AlgoTools.group), ClusterTools.group, MethodTools.group,
            OptimTools.group, SignalTools.group,
        )
    }
}

/** Reading what was typed into the tool fields. */
object Parse {
    fun list(text: String): List<String> = text.replace("{", " ").replace("}", " ").split(Regex("[,;\\s]+")).filter { it.isNotBlank() }
    fun fracs(text: String): List<Frac> = list(text).map { Frac.parse(it) }

    fun int(text: String): BigInteger {
        val f = Frac.parse(text)
        if (!f.isInt) throw CalcError("Use whole numbers")
        return f.n
    }

    fun ints(text: String): List<BigInteger> = list(text).map { int(it) }

    /** A whole number from [min] to [max], as an Int. */
    fun small(text: String, min: Int, max: Int, what: String): Int {
        val v = int(text)
        if (v < BigInteger.valueOf(min.toLong()) || v > BigInteger.valueOf(max.toLong())) throw CalcError("$what must be from $min to $max")
        return v.toInt()
    }
}

internal fun Map<String, String>.t(key: String): String = (this[key] ?: "").trim()
