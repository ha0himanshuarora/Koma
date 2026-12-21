package app.koma.launcher.data

import kotlin.math.hypot

/** Collects the pictures of a graph algorithm, one for each step. */
private class NetPlayer(val net: ParsedNet) {
    private val key = Any()
    private val frames = ArrayList<Chart>()
    private val notes = ArrayList<String>()

    fun add(note: String, state: IntArray, text: List<String> = emptyList(), marked: Set<Int> = emptySet(), active: Set<Int> = emptySet(), colors: List<Int> = emptyList()) {
        if (frames.size >= 250) return
        frames.add(NetChart(net.names, net.edges, marked, emptySet(), key, text, state.toList(), active, colors, net.fixed))
        notes.add(note)
    }

    fun chart(): Chart = FramesChart(frames, notes)
}

/** Graph algorithms played step by step on the drawn graph. */
object AlgoTools {
    private class Arc(val to: Int, val w: Double, val edge: Int)

    private fun fmt(d: Double): String = if (d.isFinite()) CalcFmt.num(d, 6) else "∞"

    private fun arcs(net: ParsedNet): List<List<Arc>> {
        val adj = List(net.names.size) { ArrayList<Arc>() }
        for ((i, e) in net.edges.withIndex()) {
            val w = e.weight ?: 1.0
            adj[e.a].add(Arc(e.b, w, i))
            if (!e.directed && e.a != e.b) adj[e.b].add(Arc(e.a, w, i))
        }
        for (l in adj) l.sortBy { it.to }
        return adj
    }

    private fun path(prev: IntArray, prevEdge: IntArray, end: Int): Pair<List<Int>, Set<Int>> {
        val nodes = ArrayList<Int>()
        val es = HashSet<Int>()
        var c = end
        while (c >= 0) { nodes.add(c); if (prevEdge[c] >= 0) es.add(prevEdge[c]); c = prev[c] }
        nodes.reverse()
        return nodes to es
    }

    private val tool: CalcTool = CalcTool(
        "algorithms", "Graph algorithms", "Watch an algorithm work on the graph, step by step",
        listOf(
            ToolField("edges", "Edges, one per line. A-B 4 is a weighted line, A>B an arrow, A @ 0 0 places a node", ToolIn.LINES, "A-B 4\nB>C", "A @ 0 0\nB @ 2 1\nC @ 2 0\nD @ 5 1\nE @ 7 1\nA-B 4\nA-C 2\nB-C 1\nB-D 5\nC-D 8\nD-E 3"),
            ToolField(
                "algo", "Algorithm", ToolIn.CHOICE, default = "dijkstra",
                options = listOf(
                    "dijkstra" to "DIJKSTRA", "astar" to "A*", "bellman" to "BELLMAN-FORD", "bfs" to "BREADTH-FIRST", "dfs" to "DEPTH-FIRST",
                    "prim" to "PRIM", "kruskal" to "KRUSKAL", "topo" to "TOPOLOGICAL SORT", "bipartite" to "BIPARTITE CHECK", "colour" to "COLOURING",
                ),
            ),
            ToolField("from", "Start node", ToolIn.TEXT, "A", "A"),
            ToolField("to", "End node (for Dijkstra, A* and Bellman-Ford)", ToolIn.TEXT, "E", "E"),
        ),
    ) { f ->
        val net = parseNet(f.t("edges"))
        val n = net.names.size
        val edges = net.edges
        val adj = arcs(net)
        val sName = f.t("from")
        val which = f.t("algo")
        val start = if (sName.isEmpty()) 0 else net.index[sName] ?: if (which in listOf("dijkstra", "astar", "bellman", "bfs", "dfs", "prim")) throw CalcError("No node named $sName") else 0
        val eName = f.t("to")
        val end = if (eName.isEmpty()) -1 else net.index[eName] ?: if (which in listOf("dijkstra", "astar", "bellman")) throw CalcError("No node named $eName") else -1
        val pl = NetPlayer(net)
        val out = ArrayList<String>()
        val steps = ArrayList<String>()
        val table = ArrayList<String>()
        val algo = f.t("algo")
        val names = net.names
        fun distText(d: DoubleArray) = d.map { fmt(it) }

        when (algo) {
            "dijkstra", "astar" -> {
                if (edges.any { (it.weight ?: 0.0) < 0 }) throw CalcError("Negative weights need Bellman-Ford")
                val star = algo == "astar"
                if (star) {
                    if (net.fixed == null) throw CalcError("A* needs a position for every node. Add lines like A @ 0 0")
                    if (end < 0) throw CalcError("A* needs an end node")
                }
                fun h(u: Int): Double = if (star) hypot(net.fixed!![u][0] - net.fixed[end][0], net.fixed[u][1] - net.fixed[end][1]) else 0.0
                val dist = DoubleArray(n) { Double.POSITIVE_INFINITY }
                val prev = IntArray(n) { -1 }
                val prevEdge = IntArray(n) { -1 }
                val done = BooleanArray(n)
                val state = IntArray(n)
                dist[start] = 0.0
                state[start] = 3
                fun notesNow() = names.indices.map { if (star && dist[it].isFinite()) "${fmt(dist[it])}+${fmt(h(it))}" else fmt(dist[it]) }
                fun tree() = (0 until n).mapNotNull { if (prevEdge[it] >= 0) prevEdge[it] else null }.toSet()
                pl.add(if (star) "Start at ${names[start]}. Each node shows distance so far + straight-line distance to ${names[end]}." else "Start at ${names[start]} with distance 0. Every other node is ∞ for now.", state, notesNow())
                var expanded = 0
                while (true) {
                    var u = -1
                    for (v in 0 until n) if (!done[v] && dist[v].isFinite() && (u < 0 || dist[v] + h(v) < dist[u] + h(u))) u = v
                    if (u < 0) break
                    state[u] = 1
                    pl.add("Take ${names[u]}, the most promising open node (distance ${fmt(dist[u])}).", state, notesNow(), tree())
                    done[u] = true
                    expanded++
                    if (u == end) { state[u] = 2; break }
                    val active = HashSet<Int>()
                    for (a in adj[u]) if (!done[a.to] && dist[u] + a.w < dist[a.to]) {
                        dist[a.to] = dist[u] + a.w; prev[a.to] = u; prevEdge[a.to] = a.edge
                        active.add(a.edge); state[a.to] = 3
                    }
                    state[u] = 2
                    pl.add(if (active.isEmpty()) "No neighbour of ${names[u]} gets a shorter route." else "Update the neighbours of ${names[u]} that now have a shorter route.", state, notesNow(), tree(), active)
                }
                if (end >= 0 && dist[end].isFinite()) {
                    val (p, es) = path(prev, prevEdge, end)
                    for (x in p) state[x] = 2
                    pl.add("Shortest path: " + p.joinToString(" → ") { names[it] } + ", distance ${fmt(dist[end])}.", state, notesNow(), es)
                    out.add("Shortest path = " + p.joinToString(" → ") { names[it] })
                    out.add("Distance = ${fmt(dist[end])}")
                } else if (end >= 0) out.add("Shortest path = none, ${names[end]} can't be reached")
                if (star) out.add("Nodes expanded = $expanded")
                steps.add(if (star) "A* picks the open node with the smallest (distance so far + straight-line distance to the goal). Its answer is the shortest path only when each edge is at least as long as the straight line between its nodes." else "Dijkstra settles the nearest unsettled node each time, then checks whether its neighbours can be reached more cheaply through it.")
                table.add("Node  Distance  Via")
                for (i in 0 until n) table.add(names[i].padEnd(4) + "  " + fmt(dist[i]).padEnd(8) + "  " + if (prev[i] >= 0) names[prev[i]] else "-")
            }
            "bellman" -> {
                val list = ArrayList<Triple<Int, Int, Int>>()
                for ((i, e) in edges.withIndex()) { list.add(Triple(e.a, e.b, i)); if (!e.directed && e.a != e.b) list.add(Triple(e.b, e.a, i)) }
                val dist = DoubleArray(n) { Double.POSITIVE_INFINITY }
                val prev = IntArray(n) { -1 }
                val prevEdge = IntArray(n) { -1 }
                val state = IntArray(n)
                dist[start] = 0.0
                state[start] = 3
                fun tree() = (0 until n).mapNotNull { if (prevEdge[it] >= 0) prevEdge[it] else null }.toSet()
                pl.add("Start at ${names[start]} with distance 0.", state, distText(dist))
                var negative = false
                for (round in 1..n) {
                    val active = HashSet<Int>()
                    for ((a, b, i) in list) {
                        val w = edges[i].weight ?: 1.0
                        if (dist[a].isFinite() && dist[a] + w < dist[b] - 1e-12) { dist[b] = dist[a] + w; prev[b] = a; prevEdge[b] = i; active.add(i); state[b] = 3 }
                    }
                    if (active.isEmpty()) { pl.add("Round $round changes nothing, so the distances are final.", state, distText(dist), tree()); break }
                    if (round == n) { negative = true; pl.add("Round $n still changes distances, so there is a negative cycle.", state, distText(dist), emptySet(), active); break }
                    pl.add("Round $round: check every edge, ${active.size} gave a shorter route.", state, distText(dist), tree(), active)
                }
                out.add("Negative cycle = " + if (negative) "yes" else "no")
                if (!negative) {
                    if (end >= 0) {
                        if (dist[end].isFinite()) {
                            val (p, es) = path(prev, prevEdge, end)
                            pl.add("Shortest path: " + p.joinToString(" → ") { names[it] } + ", distance ${fmt(dist[end])}.", IntArray(n) { if (it in p) 2 else 0 }, distText(dist), es)
                            out.add("Shortest path = " + p.joinToString(" → ") { names[it] })
                            out.add("Distance = ${fmt(dist[end])}")
                        } else out.add("Shortest path = none, ${names[end]} can't be reached")
                    }
                    table.add("Node  Distance  Via")
                    for (i in 0 until n) table.add(names[i].padEnd(4) + "  " + fmt(dist[i]).padEnd(8) + "  " + if (prev[i] >= 0) names[prev[i]] else "-")
                }
                steps.add("Bellman-Ford checks every edge again and again, up to n - 1 rounds. It handles negative weights, and a change in round n means a negative cycle. An undirected edge with a negative weight counts as a negative cycle.")
            }
            "bfs" -> {
                val state = IntArray(n)
                val level = IntArray(n) { -1 }
                val tree = HashSet<Int>()
                val q = ArrayDeque<Int>()
                val order = ArrayList<Int>()
                q.add(start); level[start] = 0; state[start] = 3
                fun lv() = level.map { if (it >= 0) it.toString() else "" }
                pl.add("Start at ${names[start]}. Level 0.", state, lv())
                while (q.isNotEmpty()) {
                    val u = q.removeFirst()
                    order.add(u); state[u] = 1
                    val active = HashSet<Int>()
                    for (a in adj[u]) if (level[a.to] < 0) { level[a.to] = level[u] + 1; state[a.to] = 3; q.add(a.to); tree.add(a.edge); active.add(a.edge) }
                    pl.add("Visit ${names[u]} and queue its new neighbours.", state, lv(), tree, active)
                    state[u] = 2
                }
                pl.add("Done. Order: " + order.joinToString(", ") { names[it] }, state, lv(), tree)
                out.add("Order = " + order.joinToString(", ") { names[it] })
                steps.add("Breadth-first search visits the nearest nodes first, using a queue. The number under a node is its number of steps from ${names[start]}.")
            }
            "dfs" -> {
                val state = IntArray(n)
                val seen = IntArray(n)
                val tree = HashSet<Int>()
                val order = ArrayList<Int>()
                fun nt() = seen.map { if (it > 0) it.toString() else "" }
                fun visit(u: Int) {
                    order.add(u); seen[u] = order.size; state[u] = 1
                    pl.add("Go to ${names[u]} (number ${order.size}).", state, nt(), tree)
                    for (a in adj[u]) if (seen[a.to] == 0) { tree.add(a.edge); visit(a.to) }
                    state[u] = 2
                }
                visit(start)
                pl.add("Done. Order: " + order.joinToString(", ") { names[it] }, state, nt(), tree)
                out.add("Order = " + order.joinToString(", ") { names[it] })
                steps.add("Depth-first search follows one path as far as it can, then backs up to the last node with an unvisited neighbour. The number under a node is the order it was reached.")
            }
            "prim" -> {
                if (edges.any { it.directed }) throw CalcError("Prim needs an undirected graph")
                val inTree = BooleanArray(n)
                val state = IntArray(n)
                val chosen = HashSet<Int>()
                var total = 0.0
                inTree[start] = true; state[start] = 2
                pl.add("Start the tree at ${names[start]}.", state)
                while (true) {
                    var best = -1
                    val cand = HashSet<Int>()
                    for ((i, e) in edges.withIndex()) {
                        if (inTree[e.a] == inTree[e.b]) continue
                        cand.add(i)
                        if (best < 0 || (e.weight ?: 1.0) < (edges[best].weight ?: 1.0)) best = i
                    }
                    if (best < 0) break
                    pl.add("Edges leaving the tree. The cheapest is ${names[edges[best].a]}-${names[edges[best].b]} (${fmt(edges[best].weight ?: 1.0)}).", state, emptyList(), chosen, cand)
                    val e = edges[best]
                    inTree[e.a] = true; inTree[e.b] = true; state[e.a] = 2; state[e.b] = 2
                    chosen.add(best); total += e.weight ?: 1.0
                    pl.add("Add ${names[e.a]}-${names[e.b]} to the tree.", state, emptyList(), chosen)
                }
                if (inTree.any { !it }) pl.add("The rest of the graph is not connected to ${names[start]}.", state, emptyList(), chosen)
                out.add("Tree weight = ${fmt(total)}")
                out.add("Edges = " + chosen.sorted().joinToString(", ") { names[edges[it].a] + "-" + names[edges[it].b] })
                steps.add("Prim grows one tree from the start node, always adding the cheapest edge that reaches a new node.")
            }
            "kruskal" -> {
                if (edges.any { it.directed }) throw CalcError("Kruskal needs an undirected graph")
                val parent = IntArray(n) { it }
                fun find(x: Int): Int { var r = x; while (parent[r] != r) r = parent[r]; return r }
                val state = IntArray(n)
                val chosen = HashSet<Int>()
                var total = 0.0
                pl.add("Sort the edges from cheapest to dearest, then take them in turn.", state)
                for (i in edges.indices.sortedBy { edges[it].weight ?: 1.0 }) {
                    val e = edges[i]
                    val ra = find(e.a)
                    val rb = find(e.b)
                    val label = names[e.a] + "-" + names[e.b] + " (" + fmt(e.weight ?: 1.0) + ")"
                    if (ra == rb) {
                        pl.add("Skip $label, it would close a loop.", state, emptyList(), chosen, setOf(i))
                    } else {
                        parent[ra] = rb; chosen.add(i); total += e.weight ?: 1.0
                        state[e.a] = 2; state[e.b] = 2
                        pl.add("Take $label.", state, emptyList(), chosen)
                    }
                }
                out.add("Tree weight = ${fmt(total)}")
                out.add("Edges = " + chosen.sorted().joinToString(", ") { names[edges[it].a] + "-" + names[edges[it].b] })
                steps.add("Kruskal takes the cheapest edge that does not close a loop, until every node is joined.")
            }
            "topo" -> {
                val indeg = IntArray(n)
                for (u in 0 until n) for (a in adj[u]) indeg[a.to]++
                val state = IntArray(n)
                val q = ArrayDeque<Int>()
                for (u in 0 until n) if (indeg[u] == 0) { q.add(u); state[u] = 3 }
                val order = ArrayList<Int>()
                fun nt() = indeg.map { it.toString() }
                pl.add("The number under each node is how many edges still point to it. Start with the nodes at 0.", state, nt())
                while (q.isNotEmpty()) {
                    val u = q.removeFirst()
                    order.add(u); state[u] = 1
                    val active = HashSet<Int>()
                    for (a in adj[u]) { indeg[a.to]--; active.add(a.edge); if (indeg[a.to] == 0) { q.add(a.to); state[a.to] = 3 } }
                    pl.add("Take ${names[u]} and remove its edges.", state, nt(), emptySet(), active)
                    state[u] = 2
                }
                if (order.size == n) {
                    pl.add("Order: " + order.joinToString(" → ") { names[it] }, state, nt())
                    out.add("Order = " + order.joinToString(" → ") { names[it] })
                } else {
                    pl.add("Stuck: the nodes left are in a cycle.", state, nt())
                    out.add("Order = none, the graph has a cycle")
                }
                steps.add("Kahn's method: repeatedly take a node with no edges pointing to it. An undirected edge counts as pointing both ways, so it makes a cycle.")
            }
            "bipartite" -> {
                val colour = IntArray(n) { -1 }
                val state = IntArray(n)
                var ok = true
                for (s in listOf(start) + (0 until n)) {
                    if (colour[s] >= 0 || !ok) continue
                    val q = ArrayDeque<Int>()
                    q.add(s); colour[s] = 0
                    pl.add("Colour ${names[s]} with the first colour.", state, emptyList(), emptySet(), emptySet(), colour.toList())
                    while (q.isNotEmpty() && ok) {
                        val u = q.removeFirst()
                        val adjacent = ArrayList<Int>()
                        for (e in edges.indices) if (edges[e].a == u || edges[e].b == u) adjacent.add(e)
                        for (ei in adjacent) {
                            val v = if (edges[ei].a == u) edges[ei].b else edges[ei].a
                            if (colour[v] < 0) { colour[v] = 1 - colour[u]; q.add(v); pl.add("${names[v]} gets the other colour, as it touches ${names[u]}.", state, emptyList(), emptySet(), setOf(ei), colour.toList()) }
                            else if (colour[v] == colour[u]) { ok = false; pl.add("${names[u]} and ${names[v]} touch and have the same colour. It can't be two-coloured.", state, emptyList(), emptySet(), setOf(ei), colour.toList()); break }
                        }
                    }
                }
                out.add("Bipartite = " + if (ok) "yes" else "no")
                if (ok) {
                    pl.add("Done. Every edge joins the two colours.", state, emptyList(), emptySet(), emptySet(), colour.toList())
                    out.add("Sides = {" + names.indices.filter { colour[it] == 0 }.joinToString(", ") { names[it] } + "} and {" + names.indices.filter { colour[it] == 1 }.joinToString(", ") { names[it] } + "}")
                }
                steps.add("Colour a node, give every neighbour the other colour, and repeat. A clash means an odd cycle, so the graph is not bipartite.")
            }
            else -> {
                val degree = IntArray(n)
                for (e in edges) { degree[e.a]++; degree[e.b]++ }
                val order = (0 until n).sortedWith(compareByDescending<Int> { degree[it] }.thenBy { it })
                val colour = IntArray(n) { -1 }
                val state = IntArray(n)
                pl.add("Order the nodes by number of edges, most first: " + order.joinToString(", ") { names[it] }, state, degree.map { it.toString() })
                var c = 0
                while (colour.any { it < 0 }) {
                    for (u in order) {
                        if (colour[u] >= 0) continue
                        val clash = edges.any { (it.a == u && colour[it.b] == c) || (it.b == u && colour[it.a] == c) }
                        if (!clash) { colour[u] = c; pl.add("${names[u]} gets colour ${c + 1}.", state, colour.map { if (it >= 0) (it + 1).toString() else "" }, emptySet(), emptySet(), colour.toList()) }
                    }
                    c++
                }
                out.add("Colours used = $c")
                steps.add("Welsh-Powell: take the nodes by number of edges, and give each the first colour that none of its neighbours has. It gives an upper limit on the fewest colours needed, and the true minimum can be lower.")
            }
        }
        ToolOut(out, steps, table, pl.chart())
    }

    val group: ToolGroup = ToolGroup("GRAPH ALGORITHMS", "tool_route", listOf(tool))
}
