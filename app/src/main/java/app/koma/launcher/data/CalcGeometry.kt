package app.koma.launcher.data

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Areas, volumes, triangles, coordinates and trigonometry. */
object GeoTools {
    private fun fmt(d: Double): String = CalcFmt.num(d, 8)

    private fun vals(t: String, n: Int, what: String): List<Double> {
        val v = Parse.fracs(t).map { it.toDouble() }
        if (v.size < n) throw CalcError("Enter $what")
        if (v.take(n).any { it <= 0 }) throw CalcError("Lengths must be above 0")
        return v
    }

    /** "k√m" for a whole number n, or its decimal. */
    private fun root(n: Double): String {
        val r = Math.rint(n)
        if (abs(n - r) > 1e-9 || r < 0 || r > 1e12) return fmt(sqrt(n))
        var k = 1L
        var m = r.toLong()
        var i = 2L
        while (i * i <= m) { while (m % (i * i) == 0L) { m /= i * i; k *= i }; i++ }
        return when {
            m == 1L -> return k.toString()
            k == 1L -> "√$m"
            else -> "$k√$m"
        } + " ≈ " + fmt(sqrt(n))
    }

    private val shape: CalcTool = CalcTool(
        "shape", "Area and perimeter", "Flat shapes, with the formula used",
        listOf(
            ToolField(
                "k", "Shape", ToolIn.CHOICE, default = "circle",
                options = listOf("circle" to "CIRCLE", "rect" to "RECTANGLE", "tri" to "TRIANGLE", "heron" to "TRIANGLE, 3 SIDES", "trap" to "TRAPEZIUM", "para" to "PARALLELOGRAM", "rhombus" to "RHOMBUS", "poly" to "REGULAR POLYGON", "sector" to "SECTOR", "ellipse" to "ELLIPSE"),
                presets = mapOf(
                    "circle" to mapOf("v" to "5"), "rect" to mapOf("v" to "6 4"), "tri" to mapOf("v" to "6 4"), "heron" to mapOf("v" to "3 4 5"), "trap" to mapOf("v" to "4 6 3 3.5"),
                    "para" to mapOf("v" to "5 3 4"), "rhombus" to mapOf("v" to "6 8"), "poly" to mapOf("v" to "6 2"), "sector" to mapOf("v" to "6 90"), "ellipse" to mapOf("v" to "5 3"),
                ),
            ),
            ToolField(
                "v", "Values", ToolIn.LIST, "5", "5",
                labels = "k" to mapOf(
                    "circle" to "Radius", "rect" to "Length and width", "tri" to "Base and height", "heron" to "The three sides", "trap" to "Parallel sides a and b, height, slant side (optional)",
                    "para" to "Base, height, slanted side (optional)", "rhombus" to "Both diagonals", "poly" to "Number of sides and side length", "sector" to "Radius and angle in degrees", "ellipse" to "The two semi-axes",
                ),
            ),
        ),
    ) { f ->
        val k = f.t("k")
        val t = f.t("v")
        val ans = ArrayList<String>()
        val steps = ArrayList<String>()
        when (k) {
            "circle" -> {
                val r = vals(t, 1, "the radius")[0]
                ans.add("Area = ${fmt(PI * r * r)}"); ans.add("Circumference = ${fmt(2 * PI * r)}"); ans.add("Diameter = ${fmt(2 * r)}")
                steps.add("Area = πr², circumference = 2πr")
            }
            "rect" -> {
                val v = vals(t, 2, "length and width")
                ans.add("Area = ${fmt(v[0] * v[1])}"); ans.add("Perimeter = ${fmt(2 * (v[0] + v[1]))}"); ans.add("Diagonal = ${fmt(sqrt(v[0] * v[0] + v[1] * v[1]))}")
                steps.add("Area = l × w, perimeter = 2(l + w), diagonal = √(l² + w²)")
            }
            "tri" -> {
                val v = vals(t, 2, "base and height")
                ans.add("Area = ${fmt(v[0] * v[1] / 2)}"); steps.add("Area = ½ × base × height")
            }
            "heron" -> {
                val v = vals(t, 3, "the three sides")
                val s = (v[0] + v[1] + v[2]) / 2
                val q = s * (s - v[0]) * (s - v[1]) * (s - v[2])
                if (q <= 0) throw CalcError("These three sides can't make a triangle")
                ans.add("Area = ${fmt(sqrt(q))}"); ans.add("Perimeter = ${fmt(2 * s)}")
                steps.add("Heron: s = (a + b + c) ÷ 2 = ${fmt(s)}, area = √(s(s − a)(s − b)(s − c))")
            }
            "trap" -> {
                val v = vals(t, 3, "the parallel sides a, b and the height")
                ans.add("Area = ${fmt((v[0] + v[1]) / 2 * v[2])}")
                if (v.size >= 4) ans.add("Perimeter = ${fmt(v[0] + v[1] + 2 * v[3])}")
                steps.add("Area = ½ × (a + b) × h. For the perimeter give the slant side (both slants taken equal).")
            }
            "para" -> {
                val v = vals(t, 2, "base and height")
                ans.add("Area = ${fmt(v[0] * v[1])}")
                if (v.size >= 3) ans.add("Perimeter = ${fmt(2 * (v[0] + v[2]))}")
                steps.add("Area = base × height")
            }
            "rhombus" -> {
                val v = vals(t, 2, "both diagonals")
                val side = sqrt(v[0] * v[0] + v[1] * v[1]) / 2
                ans.add("Area = ${fmt(v[0] * v[1] / 2)}"); ans.add("Side = ${fmt(side)}"); ans.add("Perimeter = ${fmt(4 * side)}")
                steps.add("Area = ½ × d₁ × d₂, side = ½√(d₁² + d₂²)")
            }
            "poly" -> {
                val v = vals(t, 2, "the number of sides and the side length")
                val n = v[0].toInt()
                if (n < 3 || n > 1000) throw CalcError("A polygon has 3 to 1000 sides")
                val a = v[1]
                ans.add("Area = ${fmt(n * a * a / (4 * tan(PI / n)))}"); ans.add("Perimeter = ${fmt(n * a)}")
                ans.add("Each angle = ${fmt((n - 2) * 180.0 / n)}°"); ans.add("Angles add up to ${(n - 2) * 180}°")
                steps.add("Area = n × a² ÷ (4 tan(π ÷ n))")
            }
            "sector" -> {
                val v = vals(t, 2, "radius and angle in degrees")
                val ang = v[1]
                if (ang > 360) throw CalcError("The angle is up to 360°")
                ans.add("Area = ${fmt(PI * v[0] * v[0] * ang / 360)}"); ans.add("Arc length = ${fmt(2 * PI * v[0] * ang / 360)}")
                ans.add("Perimeter = ${fmt(2 * PI * v[0] * ang / 360 + 2 * v[0])}")
                steps.add("Area = (θ ÷ 360) × πr², arc = (θ ÷ 360) × 2πr")
            }
            else -> {
                val v = vals(t, 2, "both semi-axes")
                val h = (v[0] - v[1]) * (v[0] - v[1]) / ((v[0] + v[1]) * (v[0] + v[1]))
                ans.add("Area = ${fmt(PI * v[0] * v[1])}")
                ans.add("Perimeter = ${fmt(PI * (v[0] + v[1]) * (1 + 3 * h / (10 + sqrt(4 - 3 * h))))}")
                steps.add("Area = πab. The perimeter has no simple formula; Ramanujan's approximation is used, so the perimeter is very close but not exact.")
            }
        }
        val sk = Draw.flat(k, Parse.fracs(t).map { it.toDouble() }, Draw.info(ans, mapOf("Area" to "A", "Perimeter" to "P", "Circumference" to "C")))
        sk.attach(ToolOut(ans, steps, emptyList(), sk.chart()))
    }

    private val solid: CalcTool = CalcTool(
        "solid", "Volume and surface area", "Cubes, spheres, cylinders and more",
        listOf(
            ToolField(
                "k", "Solid", ToolIn.CHOICE, default = "sphere",
                options = listOf("cube" to "CUBE", "cuboid" to "CUBOID", "sphere" to "SPHERE", "hemi" to "HEMISPHERE", "cyl" to "CYLINDER", "cone" to "CONE", "pyr" to "SQUARE PYRAMID", "prism" to "TRIANGULAR PRISM"),
                presets = mapOf(
                    "cube" to mapOf("v" to "4"), "cuboid" to mapOf("v" to "2 3 4"), "sphere" to mapOf("v" to "5"), "hemi" to mapOf("v" to "5"),
                    "cyl" to mapOf("v" to "3 8"), "cone" to mapOf("v" to "3 4"), "pyr" to mapOf("v" to "4 3"), "prism" to mapOf("v" to "3 4 5"),
                ),
            ),
            ToolField(
                "v", "Values", ToolIn.LIST, "5", "5",
                labels = "k" to mapOf(
                    "cube" to "Edge", "cuboid" to "Length, width and height", "sphere" to "Radius", "hemi" to "Radius", "cyl" to "Radius and height",
                    "cone" to "Radius and height", "pyr" to "Base edge and height", "prism" to "Triangle base, triangle height and length",
                ),
            ),
        ),
    ) { f ->
        val t = f.t("v")
        val ans = ArrayList<String>()
        val steps = ArrayList<String>()
        when (f.t("k")) {
            "cube" -> { val a = vals(t, 1, "the edge")[0]; ans.add("Volume = ${fmt(a * a * a)}"); ans.add("Surface area = ${fmt(6 * a * a)}"); ans.add("Diagonal = ${fmt(a * sqrt(3.0))}"); steps.add("V = a³, surface = 6a²") }
            "cuboid" -> {
                val v = vals(t, 3, "length, width and height")
                ans.add("Volume = ${fmt(v[0] * v[1] * v[2])}"); ans.add("Surface area = ${fmt(2 * (v[0] * v[1] + v[1] * v[2] + v[0] * v[2]))}")
                ans.add("Diagonal = ${fmt(sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]))}"); steps.add("V = lwh, surface = 2(lw + wh + lh)")
            }
            "sphere" -> { val r = vals(t, 1, "the radius")[0]; ans.add("Volume = ${fmt(4.0 / 3 * PI * r * r * r)}"); ans.add("Surface area = ${fmt(4 * PI * r * r)}"); steps.add("V = ⁴⁄₃πr³, surface = 4πr²") }
            "hemi" -> { val r = vals(t, 1, "the radius")[0]; ans.add("Volume = ${fmt(2.0 / 3 * PI * r * r * r)}"); ans.add("Curved surface = ${fmt(2 * PI * r * r)}"); ans.add("Total surface = ${fmt(3 * PI * r * r)}"); steps.add("V = ²⁄₃πr³, curved = 2πr², total = 3πr²") }
            "cyl" -> {
                val v = vals(t, 2, "radius and height")
                ans.add("Volume = ${fmt(PI * v[0] * v[0] * v[1])}"); ans.add("Curved surface = ${fmt(2 * PI * v[0] * v[1])}"); ans.add("Total surface = ${fmt(2 * PI * v[0] * (v[0] + v[1]))}")
                steps.add("V = πr²h, curved = 2πrh, total = 2πr(r + h)")
            }
            "cone" -> {
                val v = vals(t, 2, "radius and height")
                val l = sqrt(v[0] * v[0] + v[1] * v[1])
                ans.add("Volume = ${fmt(PI * v[0] * v[0] * v[1] / 3)}"); ans.add("Slant height = ${fmt(l)}"); ans.add("Curved surface = ${fmt(PI * v[0] * l)}"); ans.add("Total surface = ${fmt(PI * v[0] * (v[0] + l))}")
                steps.add("V = ⅓πr²h, slant l = √(r² + h²), curved = πrl")
            }
            "pyr" -> {
                val v = vals(t, 2, "base edge and height")
                val sl = sqrt(v[1] * v[1] + v[0] * v[0] / 4)
                ans.add("Volume = ${fmt(v[0] * v[0] * v[1] / 3)}"); ans.add("Slant height = ${fmt(sl)}"); ans.add("Total surface = ${fmt(v[0] * v[0] + 2 * v[0] * sl)}")
                steps.add("V = ⅓a²h, surface = a² + 2a × slant")
            }
            else -> {
                val v = vals(t, 3, "base, height and length")
                ans.add("Volume = ${fmt(v[0] * v[1] / 2 * v[2])}"); steps.add("V = ½ × base × height × length")
            }
        }
        val sk = Draw.solid(f.t("k"), Parse.fracs(t).map { it.toDouble() }, Draw.info(ans, mapOf("Volume" to "V", "Surface area" to "S", "Total surface" to "S")))
        sk.attach(ToolOut(ans, steps, emptyList(), sk.chart()))
    }

    private val tri: CalcTool = CalcTool(
        "triangle", "Triangle solver", "Give any three that fix it, with at least one side",
        listOf(
            ToolField("a", "Side a", ToolIn.TEXT, "7", "7"), ToolField("b", "Side b", ToolIn.TEXT, "9", "9"), ToolField("c", "Side c", ToolIn.TEXT, "", ""),
            ToolField("A", "Angle A, opposite a (degrees)", ToolIn.TEXT, "", ""), ToolField("B", "Angle B (degrees)", ToolIn.TEXT, "", ""), ToolField("C", "Angle C (degrees)", ToolIn.TEXT, "60", "60"),
        ),
    ) { f ->
        fun opt(k: String): Double? = f.t(k).takeIf { it.isNotEmpty() }?.let { Frac.parse(it).toDouble() }
        val s = arrayOfNulls<Double>(3)
        val an = arrayOfNulls<Double>(3)
        for ((i, k) in listOf("a", "b", "c").withIndex()) s[i] = opt(k)
        for ((i, k) in listOf("A", "B", "C").withIndex()) an[i] = opt(k)?.let { Math.toRadians(it) }
        if ((s.toList() + an.toList()).filterNotNull().any { it <= 0 }) throw CalcError("Sides and angles must be above 0")
        if (an.filterNotNull().any { it >= PI - 1e-12 }) throw CalcError("Angles must be under 180°")
        val nSides = s.count { it != null }
        val nAng = an.count { it != null }
        if (nSides + nAng != 3 || nSides == 0) throw CalcError("Enter exactly three values, at least one a side")
        val steps = ArrayList<String>()
        val extra = ArrayList<String>()
        val names = listOf("a", "b", "c")
        if (nAng == 2) {
            val m = an.indexOfFirst { it == null }
            an[m] = PI - an.filterNotNull().sum()
            if (an[m]!! <= 1e-12) throw CalcError("Those two angles are too large")
            steps.add("The angles add up to 180°")
        }
        fun anglesFromSides() {
            val a = s[0]!!; val b = s[1]!!; val c = s[2]!!
            if (a + b <= c || a + c <= b || b + c <= a) throw CalcError("These sides can't make a triangle")
            an[0] = acos((b * b + c * c - a * a) / (2 * b * c))
            an[1] = acos((a * a + c * c - b * b) / (2 * a * c))
            an[2] = PI - an[0]!! - an[1]!!
        }
        if (nSides == 3) {
            anglesFromSides()
            steps.add("Law of cosines: cos A = (b² + c² − a²) ÷ 2bc")
        } else if (nSides == 2) {
            val m = s.indexOfFirst { it == null }
            val i = (m + 1) % 3
            val j = (m + 2) % 3
            val k = an.indexOfFirst { it != null }
            if (k == m) {
                s[m] = sqrt(s[i]!! * s[i]!! + s[j]!! * s[j]!! - 2 * s[i]!! * s[j]!! * cos(an[m]!!))
                steps.add("The angle sits between the two known sides, so the law of cosines gives side ${names[m]}")
                anglesFromSides()
            } else {
                val other = if (k == i) j else i
                val sinO = s[other]!! * sin(an[k]!!) / s[k]!!
                if (sinO > 1 + 1e-12) throw CalcError("No triangle fits these values")
                val o1 = asin(minOf(1.0, sinO))
                val third = PI - an[k]!! - o1
                if (third <= 1e-12) throw CalcError("No triangle fits these values")
                an[other] = o1
                an[m] = third
                s[m] = s[k]!! * sin(third) / sin(an[k]!!)
                steps.add("Law of sines: sin ${"ABC"[other]} = ${names[other]} × sin ${"ABC"[k]} ÷ ${names[k]}")
                val o2 = PI - o1
                val third2 = PI - an[k]!! - o2
                if (abs(o1 - o2) > 1e-9 && third2 > 1e-9) {
                    val s2 = s[k]!! * sin(third2) / sin(an[k]!!)
                    extra.add("A second triangle also fits: angle ${"ABC"[other]} = ${fmt(Math.toDegrees(o2))}°, angle ${"ABC"[m]} = ${fmt(Math.toDegrees(third2))}° and side ${names[m]} = ${fmt(s2)}")
                }
            }
        } else {
            val k = s.indexOfFirst { it != null }
            val ratio = s[k]!! / sin(an[k]!!)
            for (q in 0..2) if (s[q] == null) s[q] = ratio * sin(an[q]!!)
            steps.add("Law of sines: a ÷ sin A = b ÷ sin B = c ÷ sin C")
        }
        val aa = s[0]!!; val bb = s[1]!!; val cc = s[2]!!
        val aA = an[0]!!; val bB = an[1]!!; val cC = an[2]!!
        val area = 0.5 * bb * cc * sin(aA)
        fun deg(r: Double) = fmt(Math.toDegrees(r)) + "°"
        val kind = when {
            abs(aa - bb) < 1e-9 && abs(bb - cc) < 1e-9 -> "equilateral"
            listOf(aA, bB, cC).any { abs(it - PI / 2) < 1e-9 } -> "right-angled"
            listOf(aA, bB, cC).any { it > PI / 2 } -> "obtuse"
            abs(aa - bb) < 1e-9 || abs(bb - cc) < 1e-9 || abs(aa - cc) < 1e-9 -> "isosceles"
            else -> "acute"
        }
        val sk = Draw.triangle(aa, bb, cc, aA, bB, cC, "A = ${CalcFmt.num(area, 5)}\nP = ${CalcFmt.num(aa + bb + cc, 5)}")
        sk.attach(
            ToolOut(
                listOf("a = ${fmt(aa)}, b = ${fmt(bb)}, c = ${fmt(cc)}", "A = ${deg(aA)}, B = ${deg(bB)}, C = ${deg(cC)}", "Area = ${fmt(area)}", "Perimeter = ${fmt(aa + bb + cc)}", "It is $kind") + extra,
                steps,
                emptyList(),
                sk.chart(),
            ),
        )
    }

    private val coord: CalcTool = CalcTool(
        "coords", "Coordinate geometry", "Distance, midpoint and line through two points, and a third for a triangle or circle",
        listOf(
            ToolField("p", "Point 1 (x y)", ToolIn.LIST, "1 2", "1 2"),
            ToolField("q", "Point 2 (x y)", ToolIn.LIST, "4 6", "4 6"),
            ToolField("r", "Point 3 (x y, optional)", ToolIn.LIST, "", ""),
        ),
    ) { f ->
        fun pt(k: String): List<Frac>? = f.t(k).takeIf { it.isNotEmpty() }?.let { Parse.fracs(it) }?.also { if (it.size != 2) throw CalcError("A point needs two numbers") }
        val p = pt("p") ?: throw CalcError("Enter point 1")
        val q = pt("q") ?: throw CalcError("Enter point 2")
        val r = pt("r")
        val dx = q[0] - p[0]
        val dy = q[1] - p[1]
        val d2 = dx * dx + dy * dy
        if (d2.signum == 0) throw CalcError("The two points are the same")
        val ans = arrayListOf("Distance = ${root(d2.toDouble())}", "Midpoint = (${((p[0] + q[0]) / Frac.of(2)).plain()}, ${((p[1] + q[1]) / Frac.of(2)).plain()})")
        val steps = arrayListOf("Distance = √((x₂ − x₁)² + (y₂ − y₁)²) = √${d2.plain()}")
        if (dx.signum == 0) {
            ans.add("Slope = undefined (vertical line)"); ans.add("Line: x = ${p[0].plain()}")
        } else {
            val m = dy / dx
            val c = p[1] - m * p[0]
            ans.add("Slope = ${m.full()}")
            val mt = when { m == Frac.ONE -> "x"; m == -Frac.ONE -> "-x"; else -> (if (m.isInt) "$m" else "($m)") + "x" }
            ans.add("Line: y = $mt" + if (c.signum == 0) "" else " ${if (c.signum < 0) "−" else "+"} ${c.abs()}")
            ans.add("Angle with the x-axis = ${fmt(Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())))}°")
            steps.add("Slope = (y₂ − y₁) ÷ (x₂ − x₁), then c = y₁ − m x₁")
        }
        val pts = arrayListOf(p[0].toDouble() to p[1].toDouble(), q[0].toDouble() to q[1].toDouble())
        var ring: Triple<Double, Double, Double>? = null
        var cen: Pair<Double, Double>? = null
        if (r != null) {
            val area2 = (q[0] - p[0]) * (r[1] - p[1]) - (r[0] - p[0]) * (q[1] - p[1])
            if (area2.signum == 0) ans.add("The three points are in one line")
            else {
                ans.add("Triangle area = ${(area2.abs() / Frac.of(2)).full()}")
                val ax = p[0].toDouble(); val ay = p[1].toDouble(); val bx = q[0].toDouble(); val by = q[1].toDouble(); val cx = r[0].toDouble(); val cy = r[1].toDouble()
                val dd = 2 * (ax * (by - cy) + bx * (cy - ay) + cx * (ay - by))
                val ux = ((ax * ax + ay * ay) * (by - cy) + (bx * bx + by * by) * (cy - ay) + (cx * cx + cy * cy) * (ay - by)) / dd
                val uy = ((ax * ax + ay * ay) * (cx - bx) + (bx * bx + by * by) * (ax - cx) + (cx * cx + cy * cy) * (bx - ax)) / dd
                ring = Triple(ux, uy, sqrt((ax - ux) * (ax - ux) + (ay - uy) * (ay - uy)))
                cen = (ax + bx + cx) / 3 to (ay + by + cy) / 3
                pts.add(cx to cy)
                ans.add("Circle through all three: centre (${fmt(ux)}, ${fmt(uy)}), radius ${fmt(sqrt((ax - ux) * (ax - ux) + (ay - uy) * (ay - uy)))}")
                ans.add("Centroid = (${fmt((ax + bx + cx) / 3)}, ${fmt((ay + by + cy) / 3)})")
                steps.add("Area = ½ |x₁(y₂ − y₃) + x₂(y₃ − y₁) + x₃(y₁ − y₂)|")
            }
        }
        val sk = Draw.coords(pts, ring, cen)
        sk.attach(ToolOut(ans, steps, emptyList(), sk.chart()))
    }

    private val exactSin = mapOf(0 to "0", 30 to "1/2", 45 to "√2/2", 60 to "√3/2", 90 to "1")

    private val trig: CalcTool = CalcTool(
        "trig", "Trigonometry", "sin, cos, tan and the rest, exact for the common angles",
        listOf(
            ToolField("a", "Angle", ToolIn.TEXT, "150", "150", labels = "u" to mapOf("deg" to "Angle in degrees", "rad" to "Angle in radians (pi allowed, such as pi/6)")),
            ToolField(
                "u", "Unit", ToolIn.CHOICE, default = "deg", options = listOf("deg" to "DEGREES", "rad" to "RADIANS"),
                presets = mapOf("deg" to mapOf("a" to "150"), "rad" to mapOf("a" to "pi/6")),
            ),
        ),
    ) { f ->
        val raw = f.t("a").lowercase().replace("π", "pi")
        val rad = f.t("u") == "rad"
        val x: Double = if (rad) constValue(raw) else Math.toRadians(constValue(raw))
        val degs = Math.toDegrees(x)
        val ans = ArrayList<String>()
        fun v(g: Double) = if (abs(g) > 1e12 || g.isNaN()) "undefined" else fmt(if (abs(g) < 1e-12) 0.0 else g)
        val s = sin(x); val c = cos(x)
        ans.add("sin = ${v(s)}"); ans.add("cos = ${v(c)}"); ans.add("tan = ${if (abs(c) < 1e-12) "undefined" else v(s / c)}")
        ans.add("csc = ${if (abs(s) < 1e-12) "undefined" else v(1 / s)}"); ans.add("sec = ${if (abs(c) < 1e-12) "undefined" else v(1 / c)}"); ans.add("cot = ${if (abs(s) < 1e-12) "undefined" else v(c / s)}")
        val steps = ArrayList<String>()
        steps.add("${fmt(degs)}° = ${fmt(x)} radians")
        val dr = Math.rint(degs)
        if (abs(degs - dr) < 1e-9) {
            val dd = ((dr.toLong() % 360 + 360) % 360).toInt()
            val ref = when { dd <= 90 -> dd; dd <= 180 -> 180 - dd; dd <= 270 -> dd - 180; else -> 360 - dd }
            if (ref in exactSin) {
                val sv = exactSin[ref]!!
                val cv = exactSin[90 - ref]!!
                val sneg = dd > 180
                val cneg = dd in 91..269
                steps.add("Exact: sin = ${if (sneg && sv != "0") "−" else ""}$sv, cos = ${if (cneg && cv != "0") "−" else ""}$cv (reference angle $ref°)")
            }
        }
        val lo = x - 2 * PI
        val hi = x + 2 * PI
        ToolOut(
            ans, steps, emptyList(),
            CurveChart(GNode { w -> sin(w[0]) }, lo, hi, listOf(doubleArrayOf(x, s, 1.0))),
            listOf(CurveChart(GNode { w -> cos(w[0]) }, lo, hi, listOf(doubleArrayOf(x, c, 1.0)))),
        )
    }

    val group: ToolGroup = ToolGroup("GEOMETRY AND TRIGONOMETRY", "tool_geometry", listOf(shape, solid, tri, coord, trig))
}
