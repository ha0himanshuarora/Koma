package app.koma.launcher.data

import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext

/** Number bases, Roman numerals, scientific notation and numbers in words. */
object BaseTools {
    private const val DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"

    private fun digitOf(c: Char, base: Int): Int {
        val v = DIGITS.indexOf(c.uppercaseChar())
        if (v < 0 || v >= base) throw CalcError("'$c' is not a base $base digit")
        return v
    }

    private fun baseOf(t: String): Int = Parse.small(t.ifEmpty { "10" }, 2, 36, "The base")

    private val convert: CalcTool = CalcTool(
        "base", "Base conversion", "Binary, octal, decimal, hex and any base to 36, with the working",
        listOf(
            ToolField("n", "Number (fractions allowed)", ToolIn.TEXT, "255.75", "255.75"),
            ToolField("from", "From base", ToolIn.TEXT, "10", "10"),
            ToolField("to", "To base", ToolIn.TEXT, "2", "2"),
        ),
    ) { f ->
        val from = baseOf(f.t("from"))
        val to = baseOf(f.t("to"))
        var text = f.t("n").uppercase()
        val negative = text.startsWith("-")
        text = text.removePrefix("-").removePrefix("+")
        if (text.isEmpty()) throw CalcError("Enter a number")
        if (text.count { it == '.' } > 1) throw CalcError("Only one point is allowed")
        val ip = text.substringBefore('.')
        val fp = if (text.contains('.')) text.substringAfter('.') else ""
        if (ip.length + fp.length > 200) throw CalcError("Too many digits")
        var whole = BigInteger.ZERO
        val bf = BigInteger.valueOf(from.toLong())
        for (c in ip) whole = whole * bf + BigInteger.valueOf(digitOf(c, from).toLong())
        var frac = Frac.ZERO
        var unit = Frac.ONE
        for (c in fp) { unit = unit / Frac.of(from.toLong()); frac += unit * Frac.of(digitOf(c, from).toLong()) }
        val steps = ArrayList<String>()
        if (from != 10) steps.add("To decimal: ${text} in base $from = ${(Frac.of(whole) + frac).dec(30)}")
        val bt = BigInteger.valueOf(to.toLong())
        val out = StringBuilder()
        if (whole.signum() == 0) out.append('0')
        var q = whole
        val rems = ArrayList<String>()
        while (q.signum() > 0) {
            val qr = q.divideAndRemainder(bt)
            if (rems.size < 14) rems.add("$q ÷ $to = ${qr[0]} remainder ${DIGITS[qr[1].toInt()]}")
            out.append(DIGITS[qr[1].toInt()])
            q = qr[0]
        }
        val wholeText = out.toString().reversed()
        if (to != 10 && whole.signum() > 0) { steps.add("Divide the whole part by $to and read the remainders from the bottom up:"); steps.addAll(rems); if (rems.size == 14) steps.add("…") }
        var fracText = ""
        if (frac.signum != 0) {
            val sb = StringBuilder()
            var cur = frac
            val ms = ArrayList<String>()
            var exact = true
            for (i in 0 until 16) {
                if (cur.signum == 0) break
                val prod = cur * Frac.of(to.toLong())
                val d = prod.n.divide(prod.d).toInt()
                if (ms.size < 8) ms.add("${cur.plain()} × $to = ${prod.plain()}, digit ${DIGITS[d]}")
                sb.append(DIGITS[d])
                cur = prod - Frac.of(d.toLong())
                if (i == 15 && cur.signum != 0) exact = false
            }
            fracText = "." + sb + if (exact) "" else "…"
            if (to != 10) { steps.add("Multiply the fraction by $to and take the whole digit each time:"); steps.addAll(ms) }
        }
        val sign = if (negative) "-" else ""
        val ans = arrayListOf("Result = $sign$wholeText$fracText (base $to)")
        if (frac.signum == 0) {
            for (b in listOf(2, 8, 10, 16)) if (b != to && b != from) ans.add("Base $b = $sign${whole.toString(b).uppercase()}")
        }
        ToolOut(ans, steps)
    }

    private val romanTable = listOf(1000 to "M", 900 to "CM", 500 to "D", 400 to "CD", 100 to "C", 90 to "XC", 50 to "L", 40 to "XL", 10 to "X", 9 to "IX", 5 to "V", 4 to "IV", 1 to "I")

    private val roman: CalcTool = CalcTool(
        "roman", "Roman numerals", "A number to Roman, or Roman to a number",
        listOf(ToolField("n", "Number (1 to 3999) or Roman numeral", ToolIn.TEXT, "1994", "1994")),
    ) { f ->
        val t = f.t("n").uppercase()
        if (t.all { it.isDigit() }) {
            var n = Parse.small(t, 1, 3999, "The number")
            val sb = StringBuilder()
            val steps = ArrayList<String>()
            for ((v, s) in romanTable) while (n >= v) { n -= v; sb.append(s); steps.add("$s = $v") }
            ToolOut(listOf("Roman = $sb"), steps)
        } else {
            if (!Regex("M{0,3}(CM|CD|D?C{0,3})(XC|XL|L?X{0,3})(IX|IV|V?I{0,3})").matches(t) || t.isEmpty()) throw CalcError("That is not a valid Roman numeral")
            var n = 0
            var rest = t
            for ((v, s) in romanTable) while (rest.startsWith(s)) { n += v; rest = rest.removePrefix(s) }
            ToolOut(listOf("Number = $n"))
        }
    }

    private val sci: CalcTool = CalcTool(
        "sci", "Scientific notation", "Plain number to a × 10ⁿ and back",
        listOf(
            ToolField("n", "Number, or a × 10^n written as 3.2e5", ToolIn.TEXT, "0.000325", "0.000325"),
            ToolField("sig", "Significant figures (blank for all)", ToolIn.TEXT, "", ""),
        ),
    ) { f ->
        val t = f.t("n").replace(" ", "").replace("×10^", "e").replace("x10^", "e")
        var b = try { BigDecimal(t) } catch (e: NumberFormatException) { throw CalcError("Not a number: $t") }
        if (f.t("sig").isNotEmpty()) b = b.round(MathContext(Parse.small(f.t("sig"), 1, 30, "Figures")))
        if (b.signum() == 0) throw CalcError("Zero has no scientific form")
        val exp = b.precision() - b.scale() - 1
        val mant = b.movePointLeft(exp).stripTrailingZeros()
        val engExp = Math.floorDiv(exp, 3) * 3
        val eng = b.movePointLeft(engExp).stripTrailingZeros()
        ToolOut(
            listOf("Scientific = ${mant.toPlainString()} × 10${CalcFmt.sup(Math.abs(exp)).let { if (exp < 0) "⁻$it" else it }}", "Engineering = ${eng.toPlainString()} × 10${CalcFmt.sup(Math.abs(engExp)).let { if (engExp < 0) "⁻$it" else it }}", "Plain = ${b.toPlainString()}"),
            listOf("Move the point so one non-zero digit sits before it, and count the places moved."),
        )
    }

    private val ones = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
    private val tens = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

    private fun below1000(n: Int): String {
        val parts = ArrayList<String>()
        if (n >= 100) parts.add(ones[n / 100] + " hundred")
        val r = n % 100
        if (r > 0) parts.add(if (r < 20) ones[r] else tens[r / 10] + if (r % 10 > 0) "-" + ones[r % 10] else "")
        return parts.joinToString(" ")
    }

    private fun words(n0: BigInteger, indian: Boolean): String {
        if (n0.signum() == 0) return "zero"
        val groups = ArrayList<Pair<String, Int>>()
        var n = n0
        if (indian) {
            val names = listOf("", "thousand", "lakh", "crore", "arab", "kharab", "neel", "padma", "shankh")
            var level = 0
            while (n.signum() > 0) {
                val div = if (level == 0) 1000 else 100
                val qr = n.divideAndRemainder(BigInteger.valueOf(div.toLong()))
                groups.add(names[minOf(level, names.size - 1)] to qr[1].toInt())
                n = qr[0]
                level++
            }
        } else {
            val names = listOf("", "thousand", "million", "billion", "trillion", "quadrillion", "quintillion", "sextillion")
            var level = 0
            while (n.signum() > 0) {
                val qr = n.divideAndRemainder(BigInteger.valueOf(1000))
                groups.add(names[minOf(level, names.size - 1)] to qr[1].toInt())
                n = qr[0]
                level++
            }
        }
        return groups.reversed().filter { it.second != 0 }.joinToString(" ") { (name, v) -> below1000(v) + if (name.isEmpty()) "" else " $name" }
    }

    private val inWords: CalcTool = CalcTool(
        "words", "Number in words", "Indian (lakh, crore) and international",
        listOf(ToolField("n", "Whole number", ToolIn.TEXT, "12345678", "12345678")),
    ) { f ->
        val t = f.t("n").replace(",", "")
        val neg = t.startsWith("-")
        val n = try { BigInteger(t.removePrefix("-")) } catch (e: NumberFormatException) { throw CalcError("Enter a whole number") }
        if (n.toString().length > 30) throw CalcError("Up to 30 digits")
        val s = n.toString()
        val indian = if (s.length <= 3) s else {
            val parts = ArrayList<String>()
            var h = s.dropLast(3)
            while (h.length > 2) { parts.add(0, h.takeLast(2)); h = h.dropLast(2) }
            if (h.isNotEmpty()) parts.add(0, h)
            parts.joinToString(",") + "," + s.takeLast(3)
        }
        ToolOut(listOf("Indian = ${if (neg) "minus " else ""}${words(n, true)}", "International = ${if (neg) "minus " else ""}${words(n, false)}", "Indian grouping = $indian"))
    }

    val group: ToolGroup = ToolGroup("NUMBER SYSTEMS", "tool_number", listOf(convert, roman, sci, inWords))
}
