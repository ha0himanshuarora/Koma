package app.koma.launcher.data

/** Set operations on lists of numbers or words. */
object SetTools {
    private fun norm(t: String): String = try { Frac.parse(t).toString() } catch (e: CalcError) { t }

    private fun num(t: String): Frac? = try { Frac.parse(t) } catch (e: CalcError) { null }

    private val order = Comparator<String> { a, b ->
        val x = num(a)
        val y = num(b)
        when {
            x != null && y != null -> x.compareTo(y)
            x != null -> -1
            y != null -> 1
            else -> a.compareTo(b)
        }
    }

    private fun read(text: String): List<String> = Parse.list(text).map { norm(it) }.distinct().sortedWith(order)

    private fun show(s: Collection<String>): String = if (s.isEmpty()) "∅" else "{" + s.sortedWith(order).joinToString(", ") + "}"

    private val shades = listOf(
        "A ∪ B", "A ∩ B", "A − B", "B − A", "A △ B", "A′", "B′", "(A ∪ B)′", "(A ∩ B)′", "A′ ∩ B′", "A′ ∪ B′",
        "A ∪ B ∪ C", "A ∩ B ∩ C", "A ∩ C", "B ∩ C", "A − C", "C − A", "B − C", "C − B", "C′", "(A ∪ B) − C",
    )

    private fun regionName(m: Int, n: Int): String {
        if (m == 0) return "In none of them"
        val names = (0 until n).filter { m shr it and 1 == 1 }.map { "ABC"[it].toString() }
        return if (names.size == 1) "Only ${names[0]}" else names.joinToString(" and ") + if (names.size == n) "" else " only"
    }

    private val ops: CalcTool = CalcTool(
        "sets", "Union, intersection and more", "Two or three sets of numbers or words, with an optional universal set",
        listOf(
            ToolField("a", "Set A", ToolIn.LIST, "1, 2, 3, 4", "1, 2, 3, 4"),
            ToolField("b", "Set B", ToolIn.LIST, "3, 4, 5, 6", "3, 4, 5, 6"),
            ToolField("c", "Set C (optional)", ToolIn.LIST, "", ""),
            ToolField("u", "Universal set U (optional)", ToolIn.LIST, "", ""),
            ToolField("x", "Test an element (optional)", ToolIn.TEXT, "3", ""),
            ToolField(
                "show", "Shade on the diagram", ToolIn.CHOICE, default = "A ∪ B",
                options = shades.map { it to it }, presets = shades.associateWith { mapOf("expr" to it) },
            ),
            ToolField("expr", "Or type your own, with ∪ ∩ − △ ′ and brackets", ToolIn.TEXT, "(A ∪ B) − C", "A ∪ B"),
        ),
    ) { f ->
        val a = read(f.t("a")).toSet()
        val b = read(f.t("b")).toSet()
        val c = read(f.t("c")).toSet()
        val hasC = f.t("c").isNotBlank()
        val steps = ArrayList<String>()
        val out = ArrayList<String>()
        out.add("A ∪ B = ${show(a + b)}")
        out.add("A ∩ B = ${show(a.intersect(b))}")
        out.add("A − B = ${show(a - b)}")
        out.add("B − A = ${show(b - a)}")
        out.add("A △ B = ${show((a - b) + (b - a))}")
        out.add("|A| = ${a.size}")
        out.add("|B| = ${b.size}")
        out.add("A ⊆ B = ${if (b.containsAll(a)) "yes" else "no"}")
        out.add("B ⊆ A = ${if (a.containsAll(b)) "yes" else "no"}")
        out.add("A ⊂ B (proper) = ${if (b.containsAll(a) && a != b) "yes" else "no"}")
        out.add("B ⊂ A (proper) = ${if (a.containsAll(b) && a != b) "yes" else "no"}")
        out.add("A = B = ${if (a == b) "yes" else "no"}")
        out.add("Disjoint = ${if (a.intersect(b).isEmpty()) "yes" else "no"}")
        steps.add("|A ∪ B| = |A| + |B| − |A ∩ B| = ${a.size} + ${b.size} − ${a.intersect(b).size} = ${(a + b).size}")
        if (hasC) {
            out.add("A ∪ B ∪ C = ${show(a + b + c)}")
            out.add("A ∩ B ∩ C = ${show(a.intersect(b).intersect(c))}")
            out.add("A ∩ C = ${show(a.intersect(c))}")
            out.add("B ∩ C = ${show(b.intersect(c))}")
            out.add("A − C = ${show(a - c)}")
            out.add("C − A = ${show(c - a)}")
            out.add("B − C = ${show(b - c)}")
            out.add("C − B = ${show(c - b)}")
            out.add("|C| = ${c.size}")
            out.add("A ⊆ C = ${if (c.containsAll(a)) "yes" else "no"}")
            out.add("C ⊆ A = ${if (a.containsAll(c)) "yes" else "no"}")
            out.add("B ⊆ C = ${if (c.containsAll(b)) "yes" else "no"}")
            out.add("C ⊆ B = ${if (b.containsAll(c)) "yes" else "no"}")
            val ab = a.intersect(b).size
            val ac = a.intersect(c).size
            val bc = b.intersect(c).size
            val abc = a.intersect(b).intersect(c).size
            steps.add("|A ∪ B ∪ C| = |A| + |B| + |C| − |A ∩ B| − |A ∩ C| − |B ∩ C| + |A ∩ B ∩ C|")
            steps.add("= ${a.size} + ${b.size} + ${c.size} − $ab − $ac − $bc + $abc = ${(a + b + c).size}")
        }
        val all = a + b + c
        val uText = f.t("u")
        val u = if (uText.isBlank()) all else read(uText).toSet()
        if (uText.isNotBlank()) {
            val outside = all - u
            if (outside.isNotEmpty()) throw CalcError("U must contain every element: ${show(outside)} is missing")
        }
        out.add("A′ = ${show(u - a)}")
        out.add("B′ = ${show(u - b)}")
        if (hasC) out.add("C′ = ${show(u - c)}")
        out.add("(A ∪ B)′ = ${show(u - (a + b))}")
        out.add("(A ∩ B)′ = ${show(u - a.intersect(b))}")
        if (hasC) out.add("(A ∪ B ∪ C)′ = ${show(u - (a + b + c))}")
        out.add("|U| = ${u.size}")
        if (f.t("x").isNotBlank()) {
            val e = norm(f.t("x").trim())
            fun yn(s: Set<String>) = if (e in s) "yes" else "no"
            out.add("$e ∈ A = ${yn(a)}")
            out.add("$e ∈ B = ${yn(b)}")
            if (hasC) out.add("$e ∈ C = ${yn(c)}")
            out.add("$e ∈ U = ${yn(u)}")
        }
        if (uText.isBlank()) steps.add("No universal set was given, so U is every element used: ${show(u)}")
        steps.add("De Morgan: (A ∪ B)′ = ${show(u - (a + b))} = A′ ∩ B′")
        steps.add("De Morgan: (A ∩ B)′ = ${show(u - a.intersect(b))} = A′ ∪ B′")
        val sets = if (hasC) listOf(a, b, c) else listOf(a, b)
        val full = (1 shl sets.size) - 1
        val regions = (0..full).map { m -> u.filter { x -> sets.indices.all { (m shr it and 1 == 1) == (x in sets[it]) } }.sortedWith(order) }
        val expr = f.t("expr").ifBlank { "A ∪ B" }
        val shaded = VennExpr(expr, full).parse()
        out.add(0, "$expr = ${show(shaded.sorted().flatMap { regions[it] })}")
        val jac = (a + b).size
        out.add(if (jac == 0) "Jaccard similarity = undefined" else "Jaccard similarity = ${CalcFmt.num(a.intersect(b).size.toDouble() / jac, 6)}")
        if (a.isNotEmpty() && b.isNotEmpty()) out.add("Overlap = ${CalcFmt.num(a.intersect(b).size.toDouble() / minOf(a.size, b.size), 6)}")
        out.add("Pairs in A × B = ${a.size * b.size}")
        val table = ArrayList<String>()
        if (u.isNotEmpty()) {
            val names = (0..full).map { regionName(it, sets.size) }
            val w = names.maxOf { it.length }
            table.add("Region".padEnd(w) + "  Count  Share of U")
            for (m in 0..full) table.add(names[m].padEnd(w) + "  " + regions[m].size.toString().padEnd(5) + "  " + CalcFmt.num(regions[m].size * 100.0 / u.size, 4) + "%")
            steps.add("The table counts every element once, in the one region it belongs to. Share of U is also the chance of picking from that region if every element of U is equally likely.")
        }
        ToolOut(out, steps, table, VennChart(if (hasC) listOf("A", "B", "C") else listOf("A", "B"), regions, shaded))
    }

    private val power: CalcTool = CalcTool(
        "powerset", "Power set and products", "Every subset of A, and the pairs of A × B",
        listOf(
            ToolField("a", "Set A", ToolIn.LIST, "1, 2, 3", "1, 2, 3"),
            ToolField("b", "Set B", ToolIn.LIST, "x, y", "x, y"),
        ),
    ) { f ->
        val a = read(f.t("a"))
        val b = read(f.t("b"))
        if (a.size > 10) throw CalcError("Set A can have up to 10 elements")
        val table = ArrayList<String>()
        val masks = (0 until (1 shl a.size)).sortedWith(compareBy({ Integer.bitCount(it) }, { it }))
        table.add("Subsets of A")
        for (m in masks) table.add(show(a.indices.filter { m shr it and 1 == 1 }.map { a[it] }))
        if (a.size * b.size <= 400) {
            table.add("")
            table.add("A × B")
            for (x in a) for (y in b) table.add("($x, $y)")
        }
        val out = arrayListOf(
            "Subsets of A = ${masks.size}",
            "Proper subsets = ${masks.size - 1}",
            "Pairs in A × B = ${a.size * b.size}",
        )
        ToolOut(out, listOf("A set with n elements has 2ⁿ subsets: each element is either in or out.", "Here n = ${a.size}, so 2^${a.size} = ${masks.size}."), table)
    }

    val group: ToolGroup = ToolGroup("SETS", "tool_sets", listOf(ops, power))
}

/** Reads an expression such as (A ∪ B) − C into the set of Venn regions it covers. Regions are bit masks, with bit 0 for A, bit 1 for B and bit 2 for C. */
private class VennExpr(src: String, private val full: Int) {
    private val toks = ArrayList<String>()
    private var at = 0
    private val universe = (0..full).toSet()
    private val bad = CalcError("Can't read that. Use A, B, C and U with ∪ ∩ − △ ′ and brackets")

    init {
        val words = mapOf("UNION" to "∪", "OR" to "∪", "AND" to "∩", "MINUS" to "−", "XOR" to "△", "NOT" to "~")
        val sym = mapOf('∪' to "∪", '|' to "∪", '+' to "∪", '∩' to "∩", '&' to "∩", '*' to "∩", '−' to "−", '-' to "−", '\\' to "−", '△' to "△", 'Δ' to "△", '^' to "△",
            '′' to "′", '\'' to "′", '’' to "′", '~' to "~", '!' to "~", '¬' to "~", '(' to "(", ')' to ")")
        var p = 0
        while (p < src.length) {
            val ch = src[p]
            when {
                ch.isWhitespace() -> p++
                ch.isLetter() && ch != 'Δ' -> {
                    var q = p
                    while (q < src.length && src[q].isLetter() && src[q] != 'Δ') q++
                    val up = src.substring(p, q).uppercase()
                    toks.add(words[up] ?: if (up.length == 1 && up[0] in "ABCU") up else throw bad)
                    p = q
                }
                else -> { toks.add(sym[ch] ?: throw bad); p++ }
            }
        }
        if (toks.isEmpty()) throw bad
    }

    fun parse(): Set<Int> {
        val r = expr()
        if (at != toks.size) throw bad
        return r
    }

    private fun peek(): String? = toks.getOrNull(at)

    private fun expr(): Set<Int> {
        var l = term()
        while (peek() == "∪" || peek() == "−" || peek() == "△") {
            val op = toks[at++]
            val r = term()
            l = when (op) { "∪" -> l + r; "−" -> l - r; else -> (l - r) + (r - l) }
        }
        return l
    }

    private fun term(): Set<Int> {
        var l = unary()
        while (peek() == "∩") { at++; l = l.intersect(unary()) }
        return l
    }

    private fun unary(): Set<Int> {
        if (peek() == "~") { at++; return universe - unary() }
        var v = atom()
        while (peek() == "′") { at++; v = universe - v }
        return v
    }

    private fun atom(): Set<Int> {
        val t = peek() ?: throw bad
        at++
        return when (t) {
            "(" -> { val v = expr(); if (peek() != ")") throw bad; at++; v }
            "A" -> universe.filter { it and 1 != 0 }.toSet()
            "B" -> universe.filter { it and 2 != 0 }.toSet()
            "C" -> universe.filter { it and 4 != 0 }.toSet()
            "U" -> universe
            else -> throw bad
        }
    }
}

private sealed class BNode {
    abstract fun eval(v: Map<Char, Boolean>): Boolean
}

private class BVar(val c: Char) : BNode() { override fun eval(v: Map<Char, Boolean>) = v[c] ?: false }
private class BConst(val b: Boolean) : BNode() { override fun eval(v: Map<Char, Boolean>) = b }
private class BNot(val x: BNode) : BNode() { override fun eval(v: Map<Char, Boolean>) = !x.eval(v) }
private class BBin(val op: String, val l: BNode, val r: BNode) : BNode() {
    override fun eval(v: Map<Char, Boolean>): Boolean {
        val a = l.eval(v)
        val b = r.eval(v)
        return when (op) {
            "AND" -> a && b
            "OR" -> a || b
            "XOR" -> a != b
            "NAND" -> !(a && b)
            "NOR" -> !(a || b)
            "XNOR" -> a == b
            "IMP" -> !a || b
            else -> a == b
        }
    }
}

private class BoolParser(src: String) {
    private val toks = ArrayList<String>()
    private var i = 0
    val vars = sortedSetOf<Char>()

    init {
        val words = mapOf("AND" to "AND", "OR" to "OR", "NOT" to "NOT", "XOR" to "XOR", "NAND" to "NAND", "NOR" to "NOR", "XNOR" to "XNOR", "TRUE" to "1", "FALSE" to "0")
        var p = 0
        while (p < src.length) {
            val c = src[p]
            when {
                c.isWhitespace() -> p++
                c.isLetter() -> {
                    var e = p
                    while (e < src.length && src[e].isLetter()) e++
                    val run = src.substring(p, e)
                    val w = words[run.uppercase()]
                    if (w != null && (run.length > 1)) toks.add(w)
                    else for (ch in run) { toks.add("v$ch"); vars.add(ch) }
                    p = e
                }
                c == '0' || c == '1' -> { toks.add(c.toString()); p++ }
                c == '<' && src.startsWith("<->", p) -> { toks.add("IFF"); p += 3 }
                c == '<' && src.startsWith("<=>", p) -> { toks.add("IFF"); p += 3 }
                c == '-' && src.startsWith("->", p) -> { toks.add("IMP"); p += 2 }
                c == '=' && src.startsWith("=>", p) -> { toks.add("IMP"); p += 2 }
                c == '↔' -> { toks.add("IFF"); p++ }
                c == '→' -> { toks.add("IMP"); p++ }
                c == '!' || c == '~' || c == '¬' -> { toks.add("NOT"); p++ }
                c == '\'' || c == '′' || c == '’' -> { toks.add("'"); p++ }
                c == '&' || c == '∧' || c == '·' || c == '*' -> { toks.add("AND"); p++ }
                c == '|' || c == '∨' || c == '+' -> { toks.add("OR"); p++ }
                c == '^' || c == '⊕' -> { toks.add("XOR"); p++ }
                c == '(' || c == ')' -> { toks.add(c.toString()); p++ }
                else -> throw CalcError("Unexpected '$c'")
            }
        }
    }

    fun parse(): BNode {
        if (toks.isEmpty()) throw CalcError("Enter an expression")
        val r = iff()
        if (i < toks.size) throw CalcError("Unexpected '${toks[i].removePrefix("v")}'")
        return r
    }

    private fun peek(): String? = toks.getOrNull(i)

    private fun iff(): BNode {
        var l = imp()
        while (peek() == "IFF") { i++; l = BBin("IFF", l, imp()) }
        return l
    }

    private fun imp(): BNode {
        val l = or()
        if (peek() == "IMP") { i++; return BBin("IMP", l, imp()) }
        return l
    }

    private fun or(): BNode {
        var l = xor()
        while (peek() == "OR" || peek() == "NOR" || peek() == "XNOR") { val o = toks[i++]; l = BBin(o, l, xor()) }
        return l
    }

    private fun xor(): BNode {
        var l = and()
        while (peek() == "XOR") { i++; l = BBin("XOR", l, and()) }
        return l
    }

    private fun starts(t: String?): Boolean = t != null && (t.startsWith("v") || t == "0" || t == "1" || t == "(" || t == "NOT")

    private fun and(): BNode {
        var l = unary()
        while (true) {
            val t = peek()
            if (t == "AND" || t == "NAND") { i++; l = BBin(t, l, unary()) }
            else if (starts(t)) l = BBin("AND", l, unary())
            else return l
        }
    }

    private fun unary(): BNode {
        if (peek() == "NOT") { i++; return BNot(unary()) }
        var a = atom()
        while (peek() == "'") { i++; a = BNot(a) }
        return a
    }

    private fun atom(): BNode {
        val t = peek() ?: throw CalcError("The expression ends too soon")
        i++
        return when {
            t == "(" -> {
                val r = iff()
                if (peek() != ")") throw CalcError("A bracket is not closed")
                i++
                r
            }
            t == "0" -> BConst(false)
            t == "1" -> BConst(true)
            t.startsWith("v") && t.length == 2 -> BVar(t[1])
            else -> throw CalcError("Unexpected '$t'")
        }
    }
}

/** Boolean algebra: truth tables, canonical forms and simplification. */
object LogicTools {
    private class Imp(val bits: Int, val mask: Int) {
        fun covers(m: Int): Boolean = (m and mask.inv()) == bits
        override fun equals(other: Any?): Boolean = other is Imp && bits == other.bits && mask == other.mask
        override fun hashCode(): Int = bits * 31 + mask
    }

    private fun term(vars: List<Char>, imp: Imp): String {
        val n = vars.size
        val sb = StringBuilder()
        for (k in 0 until n) {
            val bit = 1 shl (n - 1 - k)
            if (imp.mask and bit != 0) continue
            sb.append(vars[k])
            if (imp.bits and bit == 0) sb.append('\'')
        }
        return if (sb.isEmpty()) "1" else sb.toString()
    }

    private fun primes(n: Int, minterms: List<Int>): List<Imp> {
        var cur = minterms.map { Imp(it, 0) }.toSet()
        val found = LinkedHashSet<Imp>()
        while (cur.isNotEmpty()) {
            val next = LinkedHashSet<Imp>()
            val used = HashSet<Imp>()
            val list = cur.toList()
            for (x in list.indices) for (y in x + 1 until list.size) {
                val p = list[x]
                val q = list[y]
                if (p.mask != q.mask) continue
                val diff = p.bits xor q.bits
                if (diff != 0 && diff and (diff - 1) == 0) {
                    next.add(Imp(p.bits and diff.inv(), p.mask or diff))
                    used.add(p)
                    used.add(q)
                }
            }
            for (p in list) if (p !in used) found.add(p)
            cur = next
        }
        return found.toList()
    }

    private fun cover(primes: List<Imp>, minterms: List<Int>): List<Imp> {
        val chosen = LinkedHashSet<Imp>()
        val left = minterms.toMutableSet()
        for (m in minterms) {
            val c = primes.filter { it.covers(m) }
            if (c.size == 1) chosen.add(c[0])
        }
        for (p in chosen) left.removeAll { p.covers(it) }
        while (left.isNotEmpty()) {
            val best = primes.maxByOrNull { p -> left.count { p.covers(it) } } ?: break
            chosen.add(best)
            left.removeAll { best.covers(it) }
        }
        return chosen.toList()
    }

    private fun table(vars: List<Char>, values: List<Boolean>, label: String): List<String> {
        val out = ArrayList<String>()
        out.add(vars.joinToString(" ") + " | $label")
        for (r in values.indices) {
            val n = vars.size
            out.add(vars.indices.joinToString(" ") { if (r shr (n - 1 - it) and 1 == 1) "1" else "0" } + " | " + if (values[r]) "1" else "0")
        }
        return out
    }

    private val tool: CalcTool = CalcTool(
        "boolean", "Boolean algebra", "Truth table, minterms, simplest form, and a check that two expressions are equal",
        listOf(
            ToolField("e", "Expression", ToolIn.TEXT, "A(B + C) + A'B", "A(B + C) + A'B"),
            ToolField("o", "Compare with (optional)", ToolIn.TEXT, "AB + AC + A'B", ""),
        ),
    ) { f ->
        val p = BoolParser(f.t("e"))
        val tree = p.parse()
        val other = f.t("o")
        val p2 = if (other.isBlank()) null else BoolParser(other)
        val tree2 = p2?.parse()
        val vars = (p.vars + (p2?.vars ?: emptySet<Char>())).toList()
        val n = vars.size
        if (n > 8) throw CalcError("Up to 8 variables")
        val rows = 1 shl n
        fun env(r: Int): Map<Char, Boolean> = vars.indices.associate { vars[it] to (r shr (n - 1 - it) and 1 == 1) }
        val values = List(rows) { tree.eval(env(it)) }
        val minterms = (0 until rows).filter { values[it] }
        val maxterms = (0 until rows).filter { !values[it] }
        val out = ArrayList<String>()
        val steps = ArrayList<String>()
        out.add("Type = " + when {
            minterms.size == rows -> "tautology, always true"
            minterms.isEmpty() -> "contradiction, always false"
            else -> "neither always true nor always false"
        })
        out.add("Variables = " + if (vars.isEmpty()) "none" else vars.joinToString(", "))
        out.add("Minterms = " + if (minterms.isEmpty()) "none" else "Σm(" + minterms.joinToString(", ") + ")")
        out.add("Maxterms = " + if (maxterms.isEmpty()) "none" else "ΠM(" + maxterms.joinToString(", ") + ")")
        val simple = when {
            minterms.isEmpty() -> "0"
            minterms.size == rows -> "1"
            else -> {
                val pr = primes(n, minterms)
                steps.add("Prime implicants (Quine–McCluskey): " + pr.joinToString(", ") { term(vars, it) })
                val ch = cover(pr, minterms)
                steps.add("Chosen to cover every minterm: " + ch.joinToString(", ") { term(vars, it) })
                ch.joinToString(" + ") { term(vars, it) }
            }
        }
        out.add("Simplest SOP = $simple")
        out.add("Canonical SOP = " + if (minterms.isEmpty()) "0" else minterms.joinToString(" + ") { term(vars, Imp(it, 0)) })
        out.add("Canonical POS = " + if (maxterms.isEmpty()) "1" else maxterms.joinToString("") { m ->
            "(" + vars.indices.joinToString(" + ") { k -> val on = m shr (n - 1 - k) and 1 == 1; vars[k].toString() + if (on) "'" else "" } + ")"
        })
        steps.add("A minterm is a row where the result is 1, written as a product of every variable (a variable with ′ when that row has it at 0).")
        steps.add("A maxterm is a row where the result is 0, written as a sum of every variable (a variable with ′ when that row has it at 1).")
        if (tree2 != null) {
            val values2 = List(rows) { tree2.eval(env(it)) }
            val bad = (0 until rows).firstOrNull { values[it] != values2[it] }
            if (bad == null) out.add("Same as the other = yes, every row matches")
            else {
                val e = env(bad)
                out.add("Same as the other = no")
                out.add("Differ when = " + vars.joinToString(", ") { "$it=${if (e[it] == true) 1 else 0}" })
            }
        }
        ToolOut(out, steps, if (n == 0) emptyList() else table(vars, values, "F"))
    }

    val group: ToolGroup = ToolGroup("BOOLEAN ALGEBRA", "tool_logic", listOf(tool))
}
