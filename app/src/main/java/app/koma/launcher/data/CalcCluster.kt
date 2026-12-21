package app.koma.launcher.data

import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Clustering of points typed as "x, y" on each line. */
object ClusterTools {
    private const val SAMPLE = "1, 1\n1.5, 2\n2, 1.5\n1, 2\n8, 8\n9, 8.5\n8.5, 9\n9, 9.5\n1, 8\n2, 9\n1.5, 8.5\n2, 8"

    private fun fmt(d: Double): String = CalcFmt.num(d, 5)

    private class Pts(val xs: List<Double>, val ys: List<Double>) {
        val n: Int get() = xs.size
        fun d(i: Int, j: Int): Double = hypot(xs[i] - xs[j], ys[i] - ys[j])
    }

    private fun read(text: String, max: Int): Pts {
        val (xs, ys) = ChartTools.xyPoints(text, max)
        return Pts(xs, ys)
    }

    /** k-means++ choice of starting points. */
    private fun seeds(p: Pts, k: Int, seed: Long): List<Int> {
        val r = Random(seed)
        val out = arrayListOf(r.nextInt(p.n))
        while (out.size < k) {
            val w = DoubleArray(p.n) { i -> out.minOf { p.d(i, it).pow(2) } }
            val total = w.sum()
            if (total <= 0) { out.add((0 until p.n).first { it !in out }); continue }
            var t = r.nextDouble() * total
            var pick = p.n - 1
            for (i in 0 until p.n) { t -= w[i]; if (t <= 0) { pick = i; break } }
            if (pick in out) pick = (0 until p.n).first { it !in out }
            out.add(pick)
        }
        return out
    }

    private class KRes(val labels: IntArray, val cx: DoubleArray, val cy: DoubleArray, val inertia: Double, val iterations: Int)

    private fun kmeans(p: Pts, k: Int, seed: Long, frame: ((IntArray, DoubleArray, DoubleArray, String) -> Unit)?): KRes {
        val s = seeds(p, k, seed)
        val cx = DoubleArray(k) { p.xs[s[it]] }
        val cy = DoubleArray(k) { p.ys[s[it]] }
        val labels = IntArray(p.n) { -1 }
        frame?.invoke(labels.copyOf(), cx.copyOf(), cy.copyOf(), "Start with $k centres picked from the points, spread apart.")
        var iters = 0
        for (round in 1..50) {
            iters = round
            var changed = false
            for (i in 0 until p.n) {
                var best = 0
                for (c in 1 until k) if (hypot(p.xs[i] - cx[c], p.ys[i] - cy[c]) < hypot(p.xs[i] - cx[best], p.ys[i] - cy[best])) best = c
                if (labels[i] != best) { labels[i] = best; changed = true }
            }
            frame?.invoke(labels.copyOf(), cx.copyOf(), cy.copyOf(), "Round $round: give each point to its nearest centre.")
            if (!changed) { frame?.invoke(labels.copyOf(), cx.copyOf(), cy.copyOf(), "No point changed cluster, so it has settled."); break }
            for (c in 0 until k) {
                val m = (0 until p.n).filter { labels[it] == c }
                if (m.isEmpty()) continue
                cx[c] = m.sumOf { p.xs[it] } / m.size
                cy[c] = m.sumOf { p.ys[it] } / m.size
            }
            frame?.invoke(labels.copyOf(), cx.copyOf(), cy.copyOf(), "Round $round: move each centre to the middle of its points.")
        }
        val inertia = (0 until p.n).sumOf { hypot(p.xs[it] - cx[labels[it]], p.ys[it] - cy[labels[it]]).pow(2) }
        return KRes(labels, cx, cy, inertia, iters)
    }

    private class Player {
        val frames = ArrayList<Chart>()
        val notes = ArrayList<String>()
        fun add(c: Chart, note: String) { if (frames.size < 120) { frames.add(c); notes.add(note) } }
        fun chart(): Chart = FramesChart(frames, notes)
    }

    private fun kInput(f: Map<String, String>, n: Int): Int = Parse.small(f.t("k"), 1, min(10, n), "k")

    private val centres: CalcTool = CalcTool(
        "centres", "K-means, K-medoids, C-means", "Group points around centres and watch the centres settle",
        listOf(
            ToolField("pts", "x and y, one pair per line", ToolIn.LINES, "1, 1\n2, 2", SAMPLE),
            ToolField("algo", "Method", ToolIn.CHOICE, default = "kmeans", options = listOf("kmeans" to "K-MEANS", "kmedoids" to "K-MEDOIDS", "cmeans" to "FUZZY C-MEANS")),
            ToolField("k", "Clusters (k)", ToolIn.TEXT, "3", "3"),
        ),
    ) { f ->
        val p = read(f.t("pts"), 300)
        val k = kInput(f, p.n)
        val pl = Player()
        val out = ArrayList<String>()
        val steps = ArrayList<String>()
        val table = ArrayList<String>()
        fun chart(l: IntArray, cx: DoubleArray, cy: DoubleArray, a: List<Float> = emptyList()) = ClusterChart(p.xs, p.ys, l.toList(), cx.toList(), cy.toList(), a)
        when (f.t("algo")) {
            "kmedoids" -> {
                val med = seeds(p, k, 7).toIntArray()
                val labels = IntArray(p.n) { -1 }
                fun cxs() = DoubleArray(k) { p.xs[med[it]] }
                fun cys() = DoubleArray(k) { p.ys[med[it]] }
                pl.add(chart(labels, cxs(), cys()), "Start with $k of the points as medoids. A medoid is the centre that must be one of the real points.")
                var iters = 0
                for (round in 1..40) {
                    iters = round
                    for (i in 0 until p.n) labels[i] = (0 until k).minByOrNull { p.d(i, med[it]) }!!
                    pl.add(chart(labels, cxs(), cys()), "Round $round: give each point to its nearest medoid.")
                    var moved = false
                    for (c in 0 until k) {
                        val m = (0 until p.n).filter { labels[it] == c }
                        if (m.isEmpty()) continue
                        val best = m.minByOrNull { cand -> m.sumOf { p.d(cand, it) } }!!
                        if (best != med[c]) { med[c] = best; moved = true }
                    }
                    if (!moved) { pl.add(chart(labels, cxs(), cys()), "No medoid moved, so it has settled."); break }
                    pl.add(chart(labels, cxs(), cys()), "Round $round: in each group, the point with the smallest total distance to the others becomes the medoid.")
                }
                val cost = (0 until p.n).sumOf { p.d(it, med[labels[it]]) }
                out.add("Clusters = $k")
                out.add("Rounds = $iters")
                out.add("Total distance to medoids = ${fmt(cost)}")
                for (c in 0 until k) out.add("Cluster ${c + 1} = ${labels.count { it == c }} points, medoid (${fmt(p.xs[med[c]])}, ${fmt(p.ys[med[c]])})")
                steps.add("K-medoids is like k-means but each centre is an actual point, so it copes better with outliers. It minimises total distance, not squared distance.")
            }
            "cmeans" -> {
                val s = seeds(p, k, 11)
                val vx = DoubleArray(k) { p.xs[s[it]] }
                val vy = DoubleArray(k) { p.ys[s[it]] }
                val u = Array(p.n) { DoubleArray(k) }
                fun labelsOf() = IntArray(p.n) { i -> (0 until k).maxByOrNull { u[i][it] }!! }
                fun alphas() = (0 until p.n).map { i -> val mx = u[i].max(); if (k == 1) 1f else (0.3 + 0.7 * (mx - 1.0 / k) / (1 - 1.0 / k)).toFloat() }
                var iters = 0
                for (round in 1..80) {
                    iters = round
                    for (i in 0 until p.n) {
                        val d = DoubleArray(k) { hypot(p.xs[i] - vx[it], p.ys[i] - vy[it]) }
                        val zero = d.indexOfFirst { it < 1e-12 }
                        if (zero >= 0) { for (c in 0 until k) u[i][c] = if (c == zero) 1.0 else 0.0 }
                        else for (c in 0 until k) u[i][c] = 1.0 / (0 until k).sumOf { (d[c] / d[it]).pow(2.0) }
                    }
                    var shift = 0.0
                    for (c in 0 until k) {
                        val w = DoubleArray(p.n) { u[it][c] * u[it][c] }
                        val tw = w.sum()
                        val nx = (0 until p.n).sumOf { w[it] * p.xs[it] } / tw
                        val ny = (0 until p.n).sumOf { w[it] * p.ys[it] } / tw
                        shift = max(shift, hypot(nx - vx[c], ny - vy[c]))
                        vx[c] = nx; vy[c] = ny
                    }
                    if (round <= 12 || round % 4 == 0 || shift < 1e-5) pl.add(chart(labelsOf(), vx, vy, alphas()), "Round $round: every point belongs a little to every cluster. Pale points are shared, strong ones belong clearly.")
                    if (shift < 1e-5) break
                }
                val lab = labelsOf()
                out.add("Clusters = $k")
                out.add("Rounds = $iters")
                for (c in 0 until k) out.add("Centre ${c + 1} = (${fmt(vx[c])}, ${fmt(vy[c])}), ${lab.count { it == c }} points")
                table.add("Point  " + (1..k).joinToString("  ") { "C$it".padEnd(5) })
                for (i in 0 until min(p.n, 30)) table.add((i + 1).toString().padEnd(5) + "  " + (0 until k).joinToString("  ") { CalcFmt.num(u[i][it], 2).padEnd(5) })
                steps.add("Fuzzy c-means gives each point a membership between 0 and 1 for every cluster (they add up to 1). Centres are averages weighted by the squared memberships. The table shows memberships.")
            }
            else -> {
                val r = kmeans(p, k, 42) { l, cx, cy, note -> pl.add(chart(l, cx, cy), note) }
                out.add("Clusters = $k")
                out.add("Rounds = ${r.iterations}")
                out.add("Inertia = ${fmt(r.inertia)}")
                for (c in 0 until k) out.add("Cluster ${c + 1} = ${r.labels.count { it == c }} points, centre (${fmt(r.cx[c])}, ${fmt(r.cy[c])})")
                steps.add("K-means repeats two steps until nothing changes: give each point to its nearest centre, then move each centre to the mean of its points. Inertia is the sum of squared distances to the centres. The result depends on the starting centres.")
            }
        }
        ChartTools.pointGrips(ToolOut(out, steps, table, pl.chart()), "pts", f.t("pts"), p.xs, p.ys)
    }

    private val choosing: CalcTool = CalcTool(
        "elbow", "Choosing k", "Inertia and silhouette for k = 1, 2, 3 ...",
        listOf(ToolField("pts", "x and y, one pair per line", ToolIn.LINES, "1, 1\n2, 2", SAMPLE)),
    ) { f ->
        val p = read(f.t("pts"), 300)
        val top = min(10, p.n - 1)
        if (top < 2) throw CalcError("Enter at least three points")
        val ks = (1..top).toList()
        val inertia = ArrayList<Double>()
        val sil = ArrayList<Double>()
        for (k in ks) {
            var best: KRes? = null
            for (seed in 1L..6L) { val r = kmeans(p, k, seed * 17, null); if (best == null || r.inertia < best.inertia) best = r }
            val r = best!!
            inertia.add(r.inertia)
            if (k < 2) { sil.add(Double.NaN); continue }
            var total = 0.0
            for (i in 0 until p.n) {
                val own = (0 until p.n).filter { r.labels[it] == r.labels[i] && it != i }
                if (own.isEmpty()) continue
                val a = own.sumOf { p.d(i, it) } / own.size
                var b = Double.POSITIVE_INFINITY
                for (c in 0 until k) if (c != r.labels[i]) {
                    val m = (0 until p.n).filter { r.labels[it] == c }
                    if (m.isNotEmpty()) b = min(b, m.sumOf { p.d(i, it) } / m.size)
                }
                total += (b - a) / max(a, b).coerceAtLeast(1e-12)
            }
            sil.add(total / p.n)
        }
        val bestK = ks.filter { it >= 2 }.maxByOrNull { sil[it - 1] }!!
        val table = arrayListOf("k   Inertia      Silhouette")
        for (k in ks) table.add(k.toString().padEnd(2) + "  " + fmt(inertia[k - 1]).padEnd(11) + "  " + if (k < 2) "-" else CalcFmt.num(sil[k - 1], 3))
        ToolOut(
            listOf("Suggested k = $bestK", "Best silhouette = ${CalcFmt.num(sil[bestK - 1], 3)}"),
            listOf(
                "Inertia always falls as k grows. Look for the elbow, where adding clusters stops helping much.",
                "Silhouette runs from -1 to 1 and says how well points fit their own cluster against the next nearest. Higher is better, and the suggestion is the k with the highest.",
            ),
            table, LinesChart(ks.map { it.toDouble() }, inertia, ks.map { it.toString() }),
        )
    }

    // ---- hierarchical ----------------------------------------------------------------------

    private class Group(val members: List<Int>, val node: DNode)

    private fun leaves(n: DNode): List<Int> = if (n.left == null) listOf(n.leaf) else leaves(n.left) + leaves(n.right!!)

    private fun assign(n: DNode, cut: Double, out: IntArray, next: IntArray) {
        if (n.left == null || n.height <= cut) { val c = next[0]++; for (i in leaves(n)) out[i] = c; return }
        assign(n.left, cut, out, next)
        assign(n.right!!, cut, out, next)
    }

    private fun setText(m: List<Int>): String = "{" + m.sorted().joinToString(",") { (it + 1).toString() } + "}"

    private val hierarchical: CalcTool = CalcTool(
        "hierarchical", "Hierarchical clustering", "Agglomerative (joining) and DIANA (splitting), as a dendrogram",
        listOf(
            ToolField("pts", "x and y, one pair per line", ToolIn.LINES, "1, 1\n2, 2", SAMPLE),
            ToolField(
                "m", "Method", ToolIn.CHOICE, default = "average",
                options = listOf("single" to "SINGLE LINK", "complete" to "COMPLETE LINK", "average" to "AVERAGE LINK", "ward" to "WARD", "diana" to "DIANA (SPLITTING)"),
            ),
            ToolField("k", "Clusters to cut at", ToolIn.TEXT, "3", "3"),
        ),
    ) { f ->
        val p = read(f.t("pts"), 60)
        val k = Parse.small(f.t("k"), 1, p.n, "Clusters")
        val method = f.t("m")
        val table = ArrayList<String>()
        val root: DNode
        if (method == "diana") {
            fun split(m: List<Int>): DNode {
                if (m.size == 1) return DNode(m[0], 0.0, null, null)
                var diam = 0.0
                for (i in m) for (j in m) diam = max(diam, p.d(i, j))
                val a = arrayListOf(m.maxByOrNull { i -> m.filter { it != i }.sumOf { p.d(i, it) } / (m.size - 1) }!!)
                val b = ArrayList(m.filter { it != a[0] })
                while (b.size > 1) {
                    var bestGain = 0.0
                    var pick = -1
                    for (i in b) {
                        val gain = b.filter { it != i }.sumOf { p.d(i, it) } / (b.size - 1) - a.sumOf { p.d(i, it) } / a.size
                        if (gain > bestGain) { bestGain = gain; pick = i }
                    }
                    if (pick < 0) break
                    b.remove(pick); a.add(pick)
                }
                table.add("Split ${setText(m)} into ${setText(a)} and ${setText(b)} (width ${fmt(diam)})")
                return DNode(-1, diam, split(a), split(b))
            }
            root = split((0 until p.n).toList())
        } else {
            val groups = ArrayList<Group>((0 until p.n).map { Group(listOf(it), DNode(it, 0.0, null, null)) })
            fun link(a: Group, b: Group): Double = when (method) {
                "single" -> a.members.minOf { i -> b.members.minOf { p.d(i, it) } }
                "complete" -> a.members.maxOf { i -> b.members.maxOf { p.d(i, it) } }
                "ward" -> {
                    val ax = a.members.sumOf { p.xs[it] } / a.members.size
                    val ay = a.members.sumOf { p.ys[it] } / a.members.size
                    val bx = b.members.sumOf { p.xs[it] } / b.members.size
                    val by = b.members.sumOf { p.ys[it] } / b.members.size
                    sqrt(2.0 * a.members.size * b.members.size / (a.members.size + b.members.size)) * hypot(ax - bx, ay - by)
                }
                else -> a.members.sumOf { i -> b.members.sumOf { p.d(i, it) } } / (a.members.size * b.members.size)
            }
            var step = 0
            while (groups.size > 1) {
                var bi = 0
                var bj = 1
                var bd = Double.POSITIVE_INFINITY
                for (i in groups.indices) for (j in i + 1 until groups.size) { val d = link(groups[i], groups[j]); if (d < bd) { bd = d; bi = i; bj = j } }
                val a = groups[bi]
                val b = groups[bj]
                table.add("Join ${setText(a.members)} and ${setText(b.members)} at ${fmt(bd)}")
                step++
                val merged = Group(a.members + b.members, DNode(-1, bd, a.node, b.node))
                groups.removeAt(bj); groups.removeAt(bi); groups.add(merged)
            }
            root = groups[0].node
        }
        val heights = ArrayList<Double>()
        fun collect(n: DNode) { if (n.left != null) { heights.add(n.height); collect(n.left); collect(n.right!!) } }
        collect(root)
        heights.sortDescending()
        val cut = if (k <= 1) heights.first() + 1 else if (k >= p.n) -1.0 else (heights[k - 2] + heights[k - 1]) / 2
        val labels = IntArray(p.n)
        assign(root, cut, labels, intArrayOf(0))
        val out = arrayListOf("Points = ${p.n}", "Clusters at the cut = ${labels.max() + 1}")
        for (c in 0..labels.max()) out.add("Cluster ${c + 1} = " + setText(labels.indices.filter { labels[it] == c }))
        ToolOut(
            out,
            listOf(
                when (method) {
                    "single" -> "Single link: the distance between two clusters is the gap between their closest points. It can chain clusters together."
                    "complete" -> "Complete link: the distance is between the furthest points, which gives compact clusters."
                    "ward" -> "Ward: join the pair whose merge increases the spread inside clusters the least."
                    "diana" -> "DIANA works from the top: the widest cluster is split by moving out the point furthest from the rest, and the points closer to it, until nothing else is closer to the new group."
                    else -> "Average link: the distance is the average over all pairs of points, one from each cluster."
                },
                "The height of a join is the distance at which the clusters merged. Cutting the tree at the dashed line gives $k clusters. Points are numbered in the order you typed them.",
            ),
            table, DendroChart(root, if (k >= p.n) null else cut, p.n),
            listOf(ClusterChart(p.xs, p.ys, labels.toList())),
        )
    }

    // ---- density and mixtures --------------------------------------------------------------

    private val dbscan: CalcTool = CalcTool(
        "dbscan", "DBSCAN", "Clusters by density, with noise points left out",
        listOf(
            ToolField("pts", "x and y, one pair per line", ToolIn.LINES, "1, 1\n2, 2", SAMPLE + "\n5, 5"),
            ToolField("eps", "Radius (eps)", ToolIn.TEXT, "1.5", "1.5"),
            ToolField("min", "Neighbours needed (min points)", ToolIn.TEXT, "3", "3"),
        ),
    ) { f ->
        val p = read(f.t("pts"), 400)
        val eps = Frac.parse(f.t("eps")).toDouble()
        if (!(eps > 0)) throw CalcError("The radius must be above 0")
        val minPts = Parse.small(f.t("min"), 1, 50, "Min points")
        val labels = IntArray(p.n) { -2 }
        val pl = Player()
        fun shown() = labels.map { if (it < 0) -1 else it }
        fun region(i: Int) = (0 until p.n).filter { p.d(i, it) <= eps }
        pl.add(ClusterChart(p.xs, p.ys, shown()), "Every point starts unvisited. A point is a core point when at least $minPts points, itself included, lie within $eps of it.")
        var cluster = 0
        for (i in 0 until p.n) {
            if (labels[i] != -2) continue
            val nb = region(i)
            if (nb.size < minPts) { labels[i] = -1; continue }
            labels[i] = cluster
            val queue = ArrayDeque(nb)
            while (queue.isNotEmpty()) {
                val q = queue.removeFirst()
                if (labels[q] == -1) labels[q] = cluster
                if (labels[q] != -2) continue
                labels[q] = cluster
                val nb2 = region(q)
                if (nb2.size >= minPts) queue.addAll(nb2)
            }
            pl.add(ClusterChart(p.xs, p.ys, shown()), "Cluster ${cluster + 1} grows from point ${i + 1} and now has ${labels.count { it == cluster }} points.")
            cluster++
        }
        val noise = labels.count { it < 0 }
        val core = (0 until p.n).count { region(it).size >= minPts }
        pl.add(ClusterChart(p.xs, p.ys, shown()), "Done. Grey points belong to no cluster, they are noise.")
        val out = arrayListOf("Clusters = $cluster", "Noise points = $noise", "Core points = $core")
        for (c in 0 until cluster) out.add("Cluster ${c + 1} = ${labels.count { it == c }} points")
        ChartTools.pointGrips(ToolOut(out, listOf("DBSCAN joins core points that are within the radius of each other, and the points near them. Points near no core point are noise. It finds clusters of any shape and needs no k, but depends on the radius and min points."), emptyList(), pl.chart()), "pts", f.t("pts"), p.xs, p.ys)
    }

    private val mixture: CalcTool = CalcTool(
        "gmm", "Gaussian mixture", "Soft clusters, each an oval, fitted by expectation-maximisation",
        listOf(
            ToolField("pts", "x and y, one pair per line", ToolIn.LINES, "1, 1\n2, 2", SAMPLE),
            ToolField("k", "Components (k)", ToolIn.TEXT, "3", "3"),
        ),
    ) { f ->
        val p = read(f.t("pts"), 400)
        val k = kInput(f, p.n)
        val n = p.n
        val mx = p.xs.average()
        val my = p.ys.average()
        val vx = p.xs.sumOf { (it - mx).pow(2) } / n + 1e-6
        val vy = p.ys.sumOf { (it - my).pow(2) } / n + 1e-6
        val s = seeds(p, k, 5)
        val w = DoubleArray(k) { 1.0 / k }
        val mux = DoubleArray(k) { p.xs[s[it]] }
        val muy = DoubleArray(k) { p.ys[s[it]] }
        val sxx = DoubleArray(k) { vx / k.toDouble().pow(0.5) }
        val sxy = DoubleArray(k)
        val syy = DoubleArray(k) { vy / k.toDouble().pow(0.5) }
        val r = Array(n) { DoubleArray(k) }
        val pl = Player()
        fun ellipses() = (0 until k).map { c ->
            val a = sxx[c]; val b = sxy[c]; val d = syy[c]
            val mid = (a + d) / 2
            val rad = sqrt(((a - d) / 2).pow(2) + b * b)
            doubleArrayOf(mux[c], muy[c], 2 * sqrt(mid + rad), 2 * sqrt(max(mid - rad, 1e-12)), 0.5 * atan2(2 * b, a - d))
        }
        fun frame(note: String) {
            val lab = IntArray(n) { i -> (0 until k).maxByOrNull { r[i][it] }!! }
            val al = (0 until n).map { i -> val m = r[i].max(); if (k == 1) 1f else (0.3 + 0.7 * (m - 1.0 / k) / (1 - 1.0 / k)).toFloat() }
            pl.add(ClusterChart(p.xs, p.ys, lab.toList(), mux.toList(), muy.toList(), al, ellipses()), note)
        }
        var ll = Double.NEGATIVE_INFINITY
        var iters = 0
        for (round in 0..100) {
            iters = round
            var total = 0.0
            for (i in 0 until n) {
                var sum = 0.0
                for (c in 0 until k) {
                    val det = max(sxx[c] * syy[c] - sxy[c] * sxy[c], 1e-18)
                    val dx = p.xs[i] - mux[c]
                    val dy = p.ys[i] - muy[c]
                    val q = (syy[c] * dx * dx - 2 * sxy[c] * dx * dy + sxx[c] * dy * dy) / det
                    r[i][c] = w[c] * exp(-q / 2) / (2 * PI * sqrt(det))
                    sum += r[i][c]
                }
                if (sum < 1e-300) { for (c in 0 until k) r[i][c] = 1.0 / k; total += -690.0 } else { for (c in 0 until k) r[i][c] /= sum; total += ln(sum) }
            }
            if (round in setOf(0, 1, 2, 3, 5, 8, 12, 20, 30, 50)) frame(if (round == 0) "Start: $k ovals, one on each starting point, each point shared out between them." else "After $round rounds. Each point is shared between ovals by how likely each is to have made it.")
            if (abs(total - ll) < 1e-7 && round > 0) { ll = total; break }
            ll = total
            for (c in 0 until k) {
                val nk = (0 until n).sumOf { r[it][c] }.coerceAtLeast(1e-9)
                w[c] = nk / n
                mux[c] = (0 until n).sumOf { r[it][c] * p.xs[it] } / nk
                muy[c] = (0 until n).sumOf { r[it][c] * p.ys[it] } / nk
                sxx[c] = (0 until n).sumOf { r[it][c] * (p.xs[it] - mux[c]).pow(2) } / nk + 1e-3 * vx
                syy[c] = (0 until n).sumOf { r[it][c] * (p.ys[it] - muy[c]).pow(2) } / nk + 1e-3 * vy
                sxy[c] = (0 until n).sumOf { r[it][c] * (p.xs[it] - mux[c]) * (p.ys[it] - muy[c]) } / nk
            }
        }
        frame("Settled after $iters rounds. The ovals are 2 standard deviations wide.")
        val params = 6 * k - 1
        val out = arrayListOf("Components = $k", "Rounds = $iters", "Log-likelihood = ${CalcFmt.num(ll, 6)}", "BIC = ${CalcFmt.num(-2 * ll + params * ln(n.toDouble()), 6)}")
        val table = arrayListOf("Part  Weight  Centre")
        for (c in 0 until k) table.add((c + 1).toString().padEnd(4) + "  " + CalcFmt.num(w[c], 3).padEnd(6) + "  (${fmt(mux[c])}, ${fmt(muy[c])})")
        ChartTools.pointGrips(ToolOut(
            out,
            listOf(
                "Expectation-maximisation repeats two steps: work out how likely each oval is to have made each point, then refit each oval to the points it is responsible for.",
                "BIC rewards a good fit and charges for every extra parameter. Try several k and pick the lowest.",
            ),
            table, pl.chart(),
        ), "pts", f.t("pts"), p.xs, p.ys)
    }

    val group: ToolGroup = ToolGroup("CLUSTERING", "tool_cluster", listOf(centres, choosing, hierarchical, dbscan, mixture))
}
