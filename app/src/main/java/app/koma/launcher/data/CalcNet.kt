package app.koma.launcher.data


class NetEdge(val a: Int, val b: Int, val directed: Boolean, val weight: Double?)

/** A graph of dots and lines. [markedEdges] and [markedNodes] are drawn highlighted. */
/**
 * A graph of dots and lines. [markedEdges] and [markedNodes] are drawn highlighted, [activeEdges] are the ones being looked at.
 * [nodeState] is 0 plain, 1 being worked on, 2 finished, 3 waiting. [nodeColors] colours nodes (-1 for none), [nodeNotes] writes
 * a small note under each, and [fixed] gives x, y for every node when the layout should follow them. Charts with the same [key]
 * share node positions, so a player keeps the graph still.
 */
class NetChart(
    val nodes: List<String>, val edges: List<NetEdge>, val markedEdges: Set<Int>, val markedNodes: Set<Int>,
    val key: Any = Any(), val nodeNotes: List<String> = emptyList(), val nodeState: List<Int> = emptyList(),
    val activeEdges: Set<Int> = emptySet(), val nodeColors: List<Int> = emptyList(), val fixed: List<DoubleArray>? = null,
) : Chart()

internal class ParsedNet(val names: List<String>, val index: Map<String, Int>, val edges: List<NetEdge>, val fixed: List<DoubleArray>?)

private val weightRx = Regex("^(.*?\\S)\\s+(-?\\d+(?:\\.\\d+)?)$")
private val edgeRx = Regex("^(.+?)\\s*(--|->|-|>)\\s*(.+?)$")
private val posRx = Regex("^(.+?)\\s*@\\s*(-?\\d+(?:\\.\\d+)?)[,\\s]+(-?\\d+(?:\\.\\d+)?)$")

/** Reads edges such as "A-B 4", "B>C", a lone node "D", and positions such as "A @ 0 0". */
internal fun parseNet(text: String): ParsedNet {
    val index = LinkedHashMap<String, Int>()
    val edges = ArrayList<NetEdge>()
    val coords = HashMap<String, DoubleArray>()
    fun node(name: String): Int = index.getOrPut(name) { index.size }
    for (raw in text.lines().map { it.trim() }.filter { it.isNotEmpty() }) {
        val pm = posRx.find(raw)
        if (pm != null) {
            val name = pm.groupValues[1].trim()
            node(name)
            coords[name] = doubleArrayOf(pm.groupValues[2].toDouble(), pm.groupValues[3].toDouble())
            continue
        }
        var body = raw
        var weight: Double? = null
        val wm = weightRx.find(raw)
        if (wm != null && edgeRx.matches(wm.groupValues[1])) { body = wm.groupValues[1]; weight = wm.groupValues[2].toDouble() }
        val m = edgeRx.find(body)
        if (m == null) {
            node(body)
        } else {
            val op = m.groupValues[2]
            edges.add(NetEdge(node(m.groupValues[1].trim()), node(m.groupValues[3].trim()), op == "->" || op == ">", weight))
        }
    }
    val n = index.size
    if (n == 0) throw CalcError("Type at least one edge, such as A-B")
    if (n > 40) throw CalcError("Up to 40 nodes")
    if (edges.size > 200) throw CalcError("Up to 200 edges")
    val names = index.keys.toList()
    val fixed = if (coords.size == n) names.map { coords.getValue(it) } else null
    return ParsedNet(names, index, edges, fixed)
}

/** Graph theory: properties, searches, shortest path and spanning tree of a graph typed as a list of edges. */
object NetTools {
    private class Arc(val to: Int, val w: Double, val edge: Int)

    private fun fmt(d: Double): String = CalcFmt.num(d, 6)

    private val tool: CalcTool = CalcTool(
        "network", "Graphs and networks", "Type the edges. Properties, searches, shortest path and spanning tree",
        listOf(
            ToolField("edges", "Edges, one per line. A-B is a line, A>B an arrow, add a number for weight", ToolIn.LINES, "A-B 4\nB>C", "A-B 4\nA-C 2\nB-C 1\nB-D 5\nC-D 8\nD-E 3"),
            ToolField("from", "Start node", ToolIn.TEXT, "A", "A"),
            ToolField("to", "End node (for the shortest path)", ToolIn.TEXT, "E", "E"),
            ToolField("show", "Highlight", ToolIn.CHOICE, default = "path", options = listOf("none" to "NOTHING", "path" to "SHORTEST PATH", "mst" to "SPANNING TREE")),
        ),
    ) { f ->
        val pn = parseNet(f.t("edges"))
        val index = pn.index
        val edges = pn.edges
        val n = pn.names.size
        val m = edges.size
        val names = pn.names

        val adj = List(n) { ArrayList<Arc>() }
        val radj = List(n) { ArrayList<Arc>() }
        val uadj = List(n) { ArrayList<Int>() }
        for ((i, e) in edges.withIndex()) {
            val w = e.weight ?: 1.0
            adj[e.a].add(Arc(e.b, w, i)); radj[e.b].add(Arc(e.a, w, i))
            if (!e.directed && e.a != e.b) { adj[e.b].add(Arc(e.a, w, i)); radj[e.a].add(Arc(e.b, w, i)) }
            uadj[e.a].add(e.b)
            if (e.a != e.b) uadj[e.b].add(e.a)
        }
        for (l in adj) l.sortBy { it.to }
        for (l in uadj) l.sort()

        val out = ArrayList<String>()
        val steps = ArrayList<String>()
        val loops = edges.count { it.a == it.b }
        val seen = HashSet<String>()
        var parallel = 0
        for (e in edges) if (!seen.add(if (e.directed) "${e.a}>${e.b}" else "${minOf(e.a, e.b)}-${maxOf(e.a, e.b)}")) parallel++
        val anyDirected = edges.any { it.directed }
        val allDirected = m > 0 && edges.all { it.directed }
        val weighted = edges.any { it.weight != null }
        out.add("Nodes = $n")
        out.add("Edges = $m")
        out.add("Type = " + if (loops > 0) "pseudograph (has loops)" else if (parallel > 0) "multigraph (has repeated edges)" else "simple graph")
        out.add("Direction = " + if (allDirected) "directed" else if (anyDirected) "some directed, some not" else "undirected")
        out.add("Weighted = " + if (weighted) "yes" else "no")
        if (m == 0) out.add("Null graph = yes, there are no edges")

        // components, ignoring direction
        val comp = IntArray(n) { -1 }
        var comps = 0
        for (s in 0 until n) {
            if (comp[s] >= 0) continue
            val st = ArrayDeque<Int>()
            st.add(s); comp[s] = comps
            while (st.isNotEmpty()) { val u = st.removeLast(); for (v in uadj[u]) if (comp[v] < 0) { comp[v] = comps; st.add(v) } }
            comps++
        }
        out.add("Connected = " + if (comps == 1) "yes" else "no, $comps separate parts")
        if (anyDirected) {
            fun reach(g: List<ArrayList<Arc>>): Int {
                val vis = BooleanArray(n)
                val st = ArrayDeque<Int>()
                st.add(0); vis[0] = true
                while (st.isNotEmpty()) { val u = st.removeLast(); for (a in g[u]) if (!vis[a.to]) { vis[a.to] = true; st.add(a.to) } }
                return vis.count { it }
            }
            out.add("Strongly connected = " + if (reach(adj) == n && reach(radj) == n) "yes" else "no")
        }

        val deg = IntArray(n)
        val din = IntArray(n)
        val dout = IntArray(n)
        for (e in edges) {
            deg[e.a]++; deg[e.b]++
            if (e.directed) { dout[e.a]++; din[e.b]++ } else { dout[e.a]++; din[e.b]++; dout[e.b]++; din[e.a]++ }
        }
        val possible = if (allDirected) n * (n - 1) else n * (n - 1) / 2
        if (loops == 0 && parallel == 0 && possible > 0 && m == possible) out.add("Complete = yes (K${CalcFmt.sub(n)})") else out.add("Complete = no")
        out.add("Regular = " + if (deg.distinct().size == 1) "yes, every node has degree ${deg[0]}" else "no")
        if (allDirected) out.add("Degrees = " + names.indices.joinToString(", ") { "${names[it]} in ${din[it]} out ${dout[it]}" })
        else out.add("Degrees = " + names.indices.joinToString(", ") { "${names[it]} ${deg[it]}" })

        // bipartite
        val color = IntArray(n) { -1 }
        var bip = loops == 0
        if (bip) for (s in 0 until n) {
            if (color[s] >= 0) continue
            val q = ArrayDeque<Int>()
            q.add(s); color[s] = 0
            while (q.isNotEmpty() && bip) { val u = q.removeFirst(); for (v in uadj[u]) { if (color[v] < 0) { color[v] = 1 - color[u]; q.add(v) } else if (color[v] == color[u]) bip = false } }
            if (!bip) break
        }
        out.add("Bipartite = " + if (bip) "yes, {" + names.indices.filter { color[it] == 0 }.joinToString(", ") { names[it] } + "} and {" + names.indices.filter { color[it] == 1 }.joinToString(", ") { names[it] } + "}" else "no")

        // cycles
        val cyclic: Boolean = if (!anyDirected) m > n - comps else {
            val indeg = IntArray(n)
            for (u in 0 until n) for (a in adj[u]) indeg[a.to]++
            val q = ArrayDeque<Int>()
            for (u in 0 until n) if (indeg[u] == 0) q.add(u)
            var done = 0
            while (q.isNotEmpty()) { val u = q.removeFirst(); done++; for (a in adj[u]) if (--indeg[a.to] == 0) q.add(a.to) }
            done < n
        }
        out.add("Cycles = " + if (cyclic) "yes" else "none")
        if (!cyclic) out.add("Shape = " + if (anyDirected) "directed acyclic graph" else if (comps == 1) "tree" else "forest of $comps trees")
        val density = if (possible > 0) m.toDouble() / possible else 0.0
        out.add("Density = ${CalcFmt.num(density, 3)}, " + if (density > 0.5) "dense" else "sparse")

        // searches
        val startName = f.t("from")
        val start = if (startName.isEmpty()) 0 else index[startName] ?: 0
        val bfs = ArrayList<Int>()
        run {
            val vis = BooleanArray(n)
            val q = ArrayDeque<Int>()
            q.add(start); vis[start] = true
            while (q.isNotEmpty()) { val u = q.removeFirst(); bfs.add(u); for (a in adj[u]) if (!vis[a.to]) { vis[a.to] = true; q.add(a.to) } }
        }
        val dfs = ArrayList<Int>()
        run {
            val vis = BooleanArray(n)
            val st = ArrayDeque<Int>()
            st.add(start)
            while (st.isNotEmpty()) {
                val u = st.removeLast()
                if (vis[u]) continue
                vis[u] = true; dfs.add(u)
                for (a in adj[u].reversed()) if (!vis[a.to]) st.add(a.to)
            }
        }
        out.add("Breadth-first from ${names[start]} = " + bfs.joinToString(", ") { names[it] })
        out.add("Depth-first from ${names[start]} = " + dfs.joinToString(", ") { names[it] })
        steps.add("Breadth-first visits every neighbour before going deeper. Depth-first follows one path as far as it goes, then backs up. Neighbours are taken in the order the nodes first appeared. Nodes that can't be reached are left out.")

        // shortest path
        val markedEdges = HashSet<Int>()
        val markedNodes = HashSet<Int>()
        val endName = f.t("to")
        val show = f.t("show")
        if (endName.isNotEmpty() && index[endName] != null && edges.none { (it.weight ?: 0.0) < 0 }) {
            val end = index[endName]!!
            val dist = DoubleArray(n) { Double.POSITIVE_INFINITY }
            val prev = IntArray(n) { -1 }
            val prevEdge = IntArray(n) { -1 }
            val done = BooleanArray(n)
            dist[start] = 0.0
            repeat(n) {
                var u = -1
                for (v in 0 until n) if (!done[v] && dist[v].isFinite() && (u < 0 || dist[v] < dist[u])) u = v
                if (u < 0) return@repeat
                done[u] = true
                for (a in adj[u]) if (dist[u] + a.w < dist[a.to]) { dist[a.to] = dist[u] + a.w; prev[a.to] = u; prevEdge[a.to] = a.edge }
            }
            if (!dist[end].isFinite()) {
                out.add("Shortest path = none, ${names[end]} can't be reached from ${names[start]}")
            } else {
                val path = ArrayList<Int>()
                var c = end
                while (c >= 0) { path.add(c); if (prevEdge[c] >= 0) markedEdges.add(prevEdge[c]); c = prev[c] }
                path.reverse()
                markedNodes.addAll(path)
                out.add("Shortest path = " + path.joinToString(" → ") { names[it] })
                out.add("Distance = ${fmt(dist[end])}")
            }
            steps.add("Dijkstra's method: start at ${names[start]} with distance 0, and always settle the nearest unsettled node, updating its neighbours. Distances: " + names.indices.joinToString(", ") { names[it] + " " + if (dist[it].isFinite()) fmt(dist[it]) else "∞" })
            if (!weighted) steps.add("No weights were given, so every edge counts as 1.")
            if (show != "path") { markedEdges.clear(); markedNodes.clear() }
        }

        // spanning tree
        if (anyDirected) {
            out.add("Spanning tree = needs an undirected graph")
        } else {
            val parent = IntArray(n) { it }
            fun find(x: Int): Int { var r = x; while (parent[r] != r) r = parent[r]; var c = x; while (parent[c] != r) { val nx = parent[c]; parent[c] = r; c = nx }; return r }
            var total = 0.0
            val chosen = ArrayList<Int>()
            for (i in edges.indices.sortedBy { edges[it].weight ?: 1.0 }) {
                val e = edges[i]
                val ra = find(e.a)
                val rb = find(e.b)
                if (ra == rb) continue
                parent[ra] = rb
                chosen.add(i)
                total += e.weight ?: 1.0
            }
            out.add((if (comps > 1) "Spanning forest" else "Spanning tree") + " weight = ${fmt(total)}")
            steps.add("Kruskal's method: take the cheapest edges first and skip any that would close a loop. Chosen: " + chosen.joinToString(", ") { names[edges[it].a] + "-" + names[edges[it].b] })
            if (show == "mst") { markedEdges.clear(); markedNodes.clear(); markedEdges.addAll(chosen); markedNodes.addAll(chosen.flatMap { listOf(edges[it].a, edges[it].b) }) }
        }

        // adjacency matrix
        val table = ArrayList<String>()
        if (n <= 20) {
            val cnt = Array(n) { DoubleArray(n) }
            val has = Array(n) { BooleanArray(n) }
            for (e in edges) {
                val v = if (weighted) e.weight ?: 1.0 else 1.0
                fun put(a: Int, b: Int) { cnt[a][b] = if (weighted && has[a][b]) minOf(cnt[a][b], v) else cnt[a][b] + v; has[a][b] = true }
                put(e.a, e.b)
                if (!e.directed && e.a != e.b) put(e.b, e.a)
            }
            val w = maxOf(names.maxOf { it.length }, 2)
            table.add("Adjacency matrix")
            table.add("".padEnd(w) + " " + names.joinToString(" ") { it.padStart(w) })
            for (i in 0 until n) table.add(names[i].padEnd(w) + " " + (0 until n).joinToString(" ") { j -> (if (has[i][j]) fmt(cnt[i][j]) else "0").padStart(w) })
            steps.add("In the adjacency matrix, row A and column B holds the number of edges from A to B" + if (weighted) " (the weight, when edges have one)." else ".")
        }
        ToolOut(out, steps, table, NetChart(names, edges, markedEdges, markedNodes, fixed = pn.fixed))
    }

    val group: ToolGroup = ToolGroup("GRAPH THEORY", "tool_network", listOf(tool))
}
