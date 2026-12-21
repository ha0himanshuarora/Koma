package app.koma.launcher.data

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.pow

/** Loans, savings, tax, percentages and dates. */
object FinanceTools {
    private fun d(t: String): Double = Frac.parse(t).toDouble()

    /** ₹12,34,567.89 with lakh and crore grouping. */
    private fun inr(x: Double): String {
        val neg = x < 0
        val cents = Math.round(abs(x) * 100)
        val whole = (cents / 100).toString()
        val frac = (cents % 100).toString().padStart(2, '0')
        val grouped = if (whole.length <= 3) whole else {
            val head = whole.dropLast(3)
            val parts = ArrayList<String>()
            var h = head
            while (h.length > 2) { parts.add(0, h.takeLast(2)); h = h.dropLast(2) }
            if (h.isNotEmpty()) parts.add(0, h)
            parts.joinToString(",") + "," + whole.takeLast(3)
        }
        return (if (neg) "-" else "") + "₹" + grouped + "." + frac
    }

    private fun years(t: String): Double {
        val v = d(t)
        if (v <= 0 || v > 60) throw CalcError("Years must be above 0 and up to 60")
        return v
    }

    private val loan: CalcTool = CalcTool(
        "emi", "Loan EMI", "Monthly payment, total interest and the balance over time",
        listOf(
            ToolField("p", "Loan amount (₹)", ToolIn.TEXT, "1000000", "1000000"),
            ToolField("r", "Interest per year (%)", ToolIn.TEXT, "9", "9"),
            ToolField("y", "Years", ToolIn.TEXT, "5", "5"),
        ),
    ) { f ->
        val p = d(f.t("p"))
        val rate = d(f.t("r"))
        val y = years(f.t("y"))
        if (p <= 0) throw CalcError("The loan amount must be above 0")
        if (rate < 0 || rate > 100) throw CalcError("Interest must be from 0 to 100")
        val n = Math.round(y * 12).toInt()
        val i = rate / 1200
        val emi = if (i == 0.0) p / n else p * i * (1 + i).pow(n) / ((1 + i).pow(n) - 1)
        val total = emi * n
        val table = ArrayList<String>()
        table.add("Year  Interest paid    Principal paid   Balance")
        var bal = p
        var yi = 0.0
        var yp = 0.0
        val mons = ArrayList<Double>()
        val bals = ArrayList<Double>()
        mons.add(0.0); bals.add(p)
        for (m in 1..n) {
            val interest = bal * i
            val princ = emi - interest
            bal = maxOf(0.0, bal - princ)
            yi += interest; yp += princ
            if (m % 12 == 0 || m == n) {
                table.add(((m + 11) / 12).toString().padEnd(5) + " " + inr(yi).padEnd(16) + " " + inr(yp).padEnd(16) + " " + inr(bal))
                yi = 0.0; yp = 0.0
            }
            if (n <= 120 || m % 6 == 0 || m == n) { mons.add(m / 12.0); bals.add(bal) }
        }
        ToolOut(
            listOf("EMI = ${inr(emi)} a month", "Total interest = ${inr(total - p)}", "Total paid = ${inr(total)}"),
            listOf("EMI = P × r × (1 + r)ⁿ ÷ ((1 + r)ⁿ − 1)", "r = ${CalcFmt.num(i, 6)} a month, n = $n months"),
            table,
            PieChart(listOf("Principal", "Interest"), listOf(p, total - p)),
            listOf(LinesChart(mons, bals)),
        )
    }

    private val sip: CalcTool = CalcTool(
        "sip", "SIP and lump sum", "What regular or one-time investing grows to",
        listOf(
            ToolField("k", "Type", ToolIn.CHOICE, default = "sip", options = listOf("sip" to "MONTHLY SIP", "lump" to "LUMP SUM")),
            ToolField("a", "Amount (₹), each month for a SIP", ToolIn.TEXT, "5000", "5000"),
            ToolField("r", "Return per year (%)", ToolIn.TEXT, "12", "12"),
            ToolField("y", "Years", ToolIn.TEXT, "10", "10"),
        ),
    ) { f ->
        val a = d(f.t("a"))
        val r = d(f.t("r"))
        val y = years(f.t("y"))
        if (a <= 0) throw CalcError("The amount must be above 0")
        val sip = f.t("k") == "sip"
        val n = Math.round(y * 12).toInt()
        val i = r / 1200
        val xs = ArrayList<Double>()
        val vs = ArrayList<Double>()
        var invested = 0.0
        var value = 0.0
        if (!sip) { invested = a; value = a }
        xs.add(0.0); vs.add(if (sip) 0.0 else a)
        for (m in 1..n) {
            if (sip) { invested += a; value = (value + a) * (1 + i) } else value *= (1 + i)
            if (m % 12 == 0 || m == n) { xs.add(m / 12.0); vs.add(value) }
        }
        ToolOut(
            listOf("Final value = ${inr(value)}", "Invested = ${inr(invested)}", "Gain = ${inr(value - invested)}"),
            listOf(if (sip) "Each month: value = (value + SIP) × (1 + r), with r = ${CalcFmt.num(i, 6)}" else "Value = P × (1 + r ÷ 12)^months, compounded monthly", "Returns are assumed steady. Real markets move up and down."),
            emptyList(),
            PieChart(listOf("Invested", "Gain"), listOf(invested, maxOf(0.0, value - invested))),
            listOf(LinesChart(xs, vs)),
        )
    }

    private val compound: CalcTool = CalcTool(
        "compound", "Compound and simple interest", "How a sum grows, and how long it takes to double",
        listOf(
            ToolField("p", "Amount (₹)", ToolIn.TEXT, "100000", "100000"),
            ToolField("r", "Interest per year (%)", ToolIn.TEXT, "7", "7"),
            ToolField("y", "Years", ToolIn.TEXT, "10", "10"),
            ToolField("n", "Compounded", ToolIn.CHOICE, default = "1", options = listOf("1" to "YEARLY", "2" to "HALF-YEARLY", "4" to "QUARTERLY", "12" to "MONTHLY", "365" to "DAILY")),
        ),
    ) { f ->
        val p = d(f.t("p"))
        val r = d(f.t("r")) / 100
        val y = years(f.t("y"))
        val n = f.t("n").toInt()
        if (p <= 0 || r <= 0) throw CalcError("Amount and interest must be above 0")
        val ci = p * (1 + r / n).pow(n * y)
        val si = p * (1 + r * y)
        val table = arrayListOf("Year  Compound         Simple")
        val xs = ArrayList<Double>()
        val c = ArrayList<Double>()
        val s = ArrayList<Double>()
        val steps = maxOf(1, Math.ceil(y).toInt())
        for (k in 0..steps) {
            val t = minOf(k.toDouble(), y)
            xs.add(t); c.add(p * (1 + r / n).pow(n * t)); s.add(p * (1 + r * t))
            if (steps <= 30 || k % 5 == 0) table.add(CalcFmt.num(t, 4).padEnd(5) + " " + inr(c.last()).padEnd(16) + " " + inr(s.last()))
        }
        val double = ln(2.0) / (n * ln(1 + r / n))
        ToolOut(
            listOf("Compound amount = ${inr(ci)}", "Compound interest = ${inr(ci - p)}", "Simple interest amount = ${inr(si)}", "Doubles in about ${CalcFmt.num(double, 4)} years"),
            listOf("Compound: A = P × (1 + r ÷ n)^(n × t)", "Simple: A = P × (1 + r × t)"),
            table,
            LinesChart(xs, c),
            listOf(LinesChart(xs, s)),
        )
    }

    private val gst: CalcTool = CalcTool(
        "gst", "GST and discount", "Add or remove tax, or take a discount",
        listOf(
            ToolField(
                "k", "Do", ToolIn.CHOICE, default = "add", options = listOf("add" to "ADD GST", "remove" to "REMOVE GST", "disc" to "DISCOUNT", "markup" to "PROFIT"),
                presets = mapOf(
                    "add" to mapOf("a" to "1000", "r" to "18"), "remove" to mapOf("a" to "1180", "r" to "18"),
                    "disc" to mapOf("a" to "1000", "r" to "20"), "markup" to mapOf("a" to "800", "r" to "1000"),
                ),
            ),
            ToolField("a", "Amount (₹)", ToolIn.TEXT, "1000", "1000", labels = "k" to mapOf("add" to "Amount without GST (₹)", "remove" to "Amount with GST (₹)", "disc" to "Price (₹)", "markup" to "Cost (₹)")),
            ToolField("r", "Rate (%)", ToolIn.TEXT, "18", "18", labels = "k" to mapOf("add" to "GST rate (%)", "remove" to "GST rate (%)", "disc" to "Discount (%)", "markup" to "Selling price (₹)")),
        ),
    ) { f ->
        val a = Frac.parse(f.t("a"))
        val r = Frac.parse(f.t("r"))
        val hundred = Frac.of(100)
        val ans = ArrayList<String>()
        val steps = ArrayList<String>()
        fun m(x: Frac) = inr(x.toDouble())
        when (f.t("k")) {
            "add" -> {
                val tax = a * r / hundred
                ans.add("Total = ${m(a + tax)}"); ans.add("GST = ${m(tax)}")
                ans.add("CGST ${(r / Frac.of(2)).plain()}% = ${m(tax / Frac.of(2))}"); ans.add("SGST ${(r / Frac.of(2)).plain()}% = ${m(tax / Frac.of(2))}")
                steps.add("GST = amount × rate ÷ 100")
            }
            "remove" -> {
                val base = a * hundred / (hundred + r)
                val tax = a - base
                ans.add("Price before GST = ${m(base)}"); ans.add("GST = ${m(tax)}")
                ans.add("CGST = ${m(tax / Frac.of(2))}"); ans.add("SGST = ${m(tax / Frac.of(2))}")
                steps.add("Price before GST = amount × 100 ÷ (100 + rate)")
            }
            "disc" -> {
                val off = a * r / hundred
                ans.add("You pay = ${m(a - off)}"); ans.add("You save = ${m(off)}")
                steps.add("Discount = amount × rate ÷ 100")
            }
            else -> {
                val diff = r - a
                if (a.signum <= 0) throw CalcError("The cost must be above 0")
                ans.add(if (diff.signum >= 0) "Profit = ${m(diff)}" else "Loss = ${m(-diff)}")
                ans.add("${if (diff.signum >= 0) "Profit" else "Loss"} percent = ${(diff.abs() * hundred / a).dec(6)}%")
                ans.add("Margin on selling price = ${(diff * hundred / r).dec(6)}%")
                steps.add("Profit percent = (selling price − cost) ÷ cost × 100")
            }
        }
        ToolOut(ans, steps)
    }

    private val percent: CalcTool = CalcTool(
        "percent", "Percentages", "Share of a number, what percent, and change",
        listOf(
            ToolField("k", "Find", ToolIn.CHOICE, default = "of", options = listOf("of" to "X% OF Y", "what" to "X IS WHAT % OF Y", "change" to "CHANGE X TO Y")),
            ToolField("x", "X", ToolIn.TEXT, "15", "15"),
            ToolField("y", "Y", ToolIn.TEXT, "240", "240"),
        ),
    ) { f ->
        val x = Frac.parse(f.t("x"))
        val y = Frac.parse(f.t("y"))
        val h = Frac.of(100)
        when (f.t("k")) {
            "of" -> ToolOut(listOf("${x.plain()}% of ${y.plain()} = ${(x * y / h).full()}"), listOf("X ÷ 100 × Y"))
            "what" -> {
                if (y.signum == 0) throw CalcError("Y can't be 0")
                ToolOut(listOf("${x.plain()} is ${(x * h / y).full()}% of ${y.plain()}"), listOf("X ÷ Y × 100"))
            }
            else -> {
                if (x.signum == 0) throw CalcError("X can't be 0")
                val c = (y - x) * h / x
                ToolOut(listOf("${if (c.signum >= 0) "Increase" else "Decrease"} of ${c.abs().full()}%"), listOf("(Y − X) ÷ X × 100"))
            }
        }
    }

    // ---- dates -----------------------------------------------------------------------------

    private val patterns = listOf("d/M/yyyy", "d-M-yyyy", "yyyy-M-d", "d.M.yyyy", "d MMM yyyy", "d MMMM yyyy")

    private fun date(t: String): LocalDate {
        if (t.isBlank()) return LocalDate.now()
        for (p in patterns) try { return LocalDate.parse(t.trim(), DateTimeFormatter.ofPattern(p, java.util.Locale.ENGLISH)) } catch (e: DateTimeParseException) { continue }
        throw CalcError("Write the date as 25/12/2026")
    }

    private fun show(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy", java.util.Locale.ENGLISH))

    private val diff: CalcTool = CalcTool(
        "datediff", "Days between dates", "Years, months, days, weeks and working days",
        listOf(
            ToolField("a", "From (blank for today)", ToolIn.TEXT, "25/12/2026", ""),
            ToolField("b", "To (blank for today)", ToolIn.TEXT, "31/03/2027", "31/03/2027"),
        ),
    ) { f ->
        var a = date(f.t("a"))
        var b = date(f.t("b"))
        if (b.isBefore(a)) { val t = a; a = b; b = t }
        val p = java.time.Period.between(a, b)
        val days = ChronoUnit.DAYS.between(a, b)
        var work = 0L
        var x = a
        while (x.isBefore(b)) { if (x.dayOfWeek != DayOfWeek.SATURDAY && x.dayOfWeek != DayOfWeek.SUNDAY) work++; x = x.plusDays(1) }
        ToolOut(
            listOf("${p.years} years, ${p.months} months, ${p.days} days", "Total days = $days", "Weeks = ${days / 7} and ${days % 7} days", "Working days (Mon to Fri) = $work"),
            listOf("${show(a)} to ${show(b)}", "The end day is not counted, the start day is."),
        )
    }

    private val addDate: CalcTool = CalcTool(
        "dateadd", "Add to a date", "Days, weeks, months or years after or before a date",
        listOf(
            ToolField("a", "Date (blank for today)", ToolIn.TEXT, "25/12/2026", ""),
            ToolField("n", "How many (negative goes back)", ToolIn.TEXT, "90", "90"),
            ToolField("u", "Unit", ToolIn.CHOICE, default = "days", options = listOf("days" to "DAYS", "weeks" to "WEEKS", "months" to "MONTHS", "years" to "YEARS")),
        ),
    ) { f ->
        val a = date(f.t("a"))
        val n = Parse.small(f.t("n"), -100000, 100000, "The number").toLong()
        val r = when (f.t("u")) { "weeks" -> a.plusWeeks(n); "months" -> a.plusMonths(n); "years" -> a.plusYears(n); else -> a.plusDays(n) }
        ToolOut(listOf("Result = ${show(r)}", "Day of the year = ${r.dayOfYear}"), listOf("From ${show(a)}"))
    }

    private val age: CalcTool = CalcTool(
        "age", "Age", "Age today, next birthday and the weekday you were born",
        listOf(
            ToolField("a", "Date of birth", ToolIn.TEXT, "15/08/1995", "15/08/1995"),
            ToolField("b", "As on (blank for today)", ToolIn.TEXT, "", ""),
        ),
    ) { f ->
        val born = date(f.t("a"))
        val on = date(f.t("b"))
        if (born.isAfter(on)) throw CalcError("The birth date is after the other date")
        val p = java.time.Period.between(born, on)
        var next = born.withYear(on.year)
        if (!next.isAfter(on)) next = next.plusYears(1)
        ToolOut(
            listOf("Age = ${p.years} years, ${p.months} months, ${p.days} days", "Next birthday in ${ChronoUnit.DAYS.between(on, next)} days, on ${show(next)}", "Born on a ${born.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)}", "Days lived = ${ChronoUnit.DAYS.between(born, on)}"),
        )
    }

    val group: ToolGroup = ToolGroup("FINANCE AND DATES", "tool_finance", listOf(loan, sip, compound, gst, percent, diff, addDate, age))
}
