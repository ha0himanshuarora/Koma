package app.koma.launcher.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.koma.launcher.data.CalcError
import app.koma.launcher.data.CalcTool
import app.koma.launcher.data.CalcTools
import app.koma.launcher.data.Mx
import app.koma.launcher.data.ToolField
import app.koma.launcher.data.ToolIn
import app.koma.launcher.data.ToolOut

/** Which tool of the Calculator's TOOLS tab is open, if any. */
internal class ToolsNav {
    var tool by mutableStateOf<CalcTool?>(null)
    val graph = GraphState()
    var open by mutableStateOf<String?>(null)
}

@Composable
internal fun ToolsPage(nav: ToolsNav) {
    val t = nav.tool
    when {
        t == null -> ToolList(nav)
        t.id == "graph" -> GraphScreen(nav.graph)
        else -> androidx.compose.runtime.key(t.id) { ToolScreen(t) }
    }
}

@Composable
private fun ToolList(nav: ToolsNav) {
    val pal = LocalPalette.current
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CalcTools.groups.forEachIndexed { gi, g ->
            val open = nav.open == g.name
            Column(Modifier.fillMaxWidth().clip(KomaCorner(20.dp)).background(surfaceColor()).animateContentSize()) {
                Row(
                    Modifier.fillMaxWidth().clickable { nav.open = if (open) null else g.name }.padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(42.dp).clip(KomaCorner(14.dp)).background(pal.tiles[gi % pal.tiles.size]), contentAlignment = Alignment.Center) {
                        Glyph(g.glyph, pal.ink, 22.dp, 2.2f)
                    }
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        BasicText(g.name.lowercase().replaceFirstChar { it.uppercase() }, style = bodyStyle(pal.onGround, 17, medium = true))
                        BasicText("${g.tools.size} " + if (g.tools.size == 1) "TOOL" else "TOOLS", style = monoStyle(pal.onGround.copy(alpha = 0.5f), 9))
                    }
                    BasicText(if (open) "−" else "+", style = bodyStyle(pal.onGround.copy(alpha = 0.6f), 24))
                }
                if (open) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalFlat provides true) {
                        for (tool in g.tools) {
                            Box(Modifier.fillMaxWidth().padding(start = 70.dp, end = 14.dp).height(1.dp).background(pal.onGround.copy(alpha = 0.08f)))
                            ListRow(tool.name, tool.sub, onClick = { nav.tool = tool })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolScreen(tool: CalcTool) {
    val ctx = LocalContext.current
    val values: SnapshotStateMap<String, String> = remember {
        mutableStateMapOf<String, String>().also { m -> tool.fields.forEach { m[it.key] = if (it.kind == ToolIn.MATRIX) it.default.replace(";", "\n") else it.default } }
    }
    val input = tool.fields.associate { it.key to (values[it.key] ?: "") }
    val result = remember(input) {
        try {
            tool.run(input) to ""
        } catch (e: CalcError) {
            null to (e.message ?: "Check the input")
        } catch (e: Exception) {
            null to "Check the input"
        }
    }
    val pal = LocalPalette.current
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BasicText(tool.sub, style = bodyStyle(pal.onGround.copy(alpha = 0.6f), 14), modifier = Modifier.padding(horizontal = 4.dp))
        for (f in tool.fields) {
            val label = f.labels?.let { (key, names) -> names[values[key] ?: ""] } ?: f.label
            ToolInput(f, label, values[f.key] ?: "") { v ->
                values[f.key] = v
                f.presets[v]?.forEach { (k, x) -> values[k] = x }
            }
        }
        val out = result.first
        if (out == null) {
            Box(Modifier.fillMaxWidth().clip(KomaCorner(18.dp)).background(Decline.copy(alpha = 0.14f)).padding(14.dp)) {
                BasicText(result.second, style = bodyStyle(Decline, 15, medium = true))
            }
        } else {
            val onDrag: ((Int, Double, Double) -> Unit)? = out.drag?.let { d -> { i: Int, x: Double, y: Double -> d(i, x, y).forEach { (k, v) -> values[k] = v } } }
            ToolResult(out, onDrag) { copyText(ctx, out.text()) }
        }
    }
}

/** One input: a rounded card with its small label inside at the top. */
@Composable
private fun InputCard(label: String, side: String = "", content: @Composable () -> Unit) {
    val pal = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().clip(KomaCorner(18.dp)).background(surfaceColor()).padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth()) {
            BasicText(label.uppercase(), style = monoStyle(pal.onGround.copy(alpha = 0.55f), 9, bold = true), modifier = Modifier.weight(1f))
            if (side.isNotEmpty()) BasicText(side, style = monoStyle(pal.onGround.copy(alpha = 0.55f), 9))
        }
        content()
    }
}

@Composable
private fun ToolInput(f: ToolField, label: String, value: String, onChange: (String) -> Unit) {
    val pal = LocalPalette.current
    when (f.kind) {
        ToolIn.CHOICE -> InputCard(label) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for ((key, name) in f.options) {
                    val on = key == value
                    Box(
                        Modifier.height(34.dp).clip(KomaCorner(12.dp)).background(if (on) pal.tiles[0] else surfaceColor(0.12f)).clickable { onChange(key) }.padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) { BasicText(name, style = monoStyle(if (on) pal.ink else pal.onGround.copy(alpha = 0.7f), 10, bold = on), maxLines = 1) }
                }
            }
        }
        ToolIn.MATRIX -> MatrixCard(label, value, onChange)
        ToolIn.LINES -> InputCard(label) { Field(value, onChange, f.hint, Modifier.fillMaxWidth().heightIn(min = 96.dp), singleLine = false) }
        else -> InputCard(label) { Field(value, onChange, f.hint, Modifier.fillMaxWidth()) }
    }
}

/** A matrix typed one row per line, with the matrix drawn neatly underneath as it is read. */
@Composable
private fun MatrixCard(label: String, value: String, onChange: (String) -> Unit) {
    val pal = LocalPalette.current
    val mono = bodyStyle(pal.onGround, 16).copy(fontFamily = FontFamily.Monospace)
    val read = remember(value) {
        try { Mx.parse(value) to "" } catch (e: CalcError) { null to (e.message ?: "") }
    }
    val m = read.first
    InputCard(label, if (m != null) "${m.size} × ${m[0].size}" else "") {
        Field(value, onChange, "1 2\n3 4", Modifier.fillMaxWidth(), singleLine = false, style = mono)
        if (m != null) {
            Box(Modifier.fillMaxWidth().heightIn(max = 160.dp).clip(KomaCorner(12.dp)).background(deepBg()).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp)) {
                Column { for (row in Mx.show(m)) BasicText(row, style = mono.copy(fontSize = 14.sp), softWrap = false) }
            }
        } else if (read.second.isNotEmpty() && value.isNotBlank()) {
            BasicText(read.second, style = bodyStyle(Decline, 13))
        }
        BasicText("One row per line. Separate entries with spaces or commas.", style = monoStyle(pal.onGround.copy(alpha = 0.4f), 9))
    }
}

@Composable
private fun ToolResult(out: ToolOut, onDrag: ((Int, Double, Double) -> Unit)?, onCopy: () -> Unit) {
    val pal = LocalPalette.current
    val ink = pal.ink
    val mono = bodyStyle(ink, 13).copy(fontFamily = FontFamily.Monospace)
    var open by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        out.chart?.let { ChartCard(it, out.handles, onDrag) }
        if (onDrag != null && out.handles.isNotEmpty()) BasicText("DRAG THE MARKERS ON THE GRAPH TO CHANGE THE INPUTS", style = monoStyle(pal.onGround.copy(alpha = 0.45f), 9), modifier = Modifier.padding(horizontal = 4.dp))
        for (extra in out.more) ChartCard(extra)
        Column(Modifier.fillMaxWidth().clip(KomaCorner(22.dp)).background(pal.tiles[0]).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                BasicText("RESULT", style = monoStyle(ink.copy(alpha = 0.6f), 10, bold = true), modifier = Modifier.weight(1f))
                Box(Modifier.clip(KomaCorner(10.dp)).background(ink.copy(alpha = 0.1f)).clickable(onClick = onCopy).padding(horizontal = 12.dp, vertical = 6.dp)) {
                    BasicText("COPY", style = monoStyle(ink, 10, bold = true))
                }
            }
            for (line in out.answer) {
                val at = line.indexOf(" = ")
                if (at < 0) {
                    BasicText(line, style = dispStyle(ink, 24))
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        BasicText(line.substring(0, at).uppercase(), style = monoStyle(ink.copy(alpha = 0.6f), 9))
                        BasicText(line.substring(at + 3), style = dispStyle(ink, 26))
                    }
                }
            }
            if (out.table.isNotEmpty()) {
                Box(Modifier.fillMaxWidth().heightIn(max = 380.dp).clip(KomaCorner(14.dp)).background(ink.copy(alpha = 0.08f)).verticalScroll(rememberScrollState()).horizontalScroll(rememberScrollState()).padding(12.dp)) {
                    Column { for (row in out.table) BasicText(row.ifEmpty { " " }, style = mono, softWrap = false) }
                }
            }
        }
        if (out.steps.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().clip(KomaCorner(18.dp)).background(surfaceColor()).animateContentSize()) {
                Row(
                    Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText("WORKING", style = monoStyle(pal.onGround, 11, bold = true), modifier = Modifier.weight(1f))
                    BasicText(if (open) "HIDE" else "SHOW", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10))
                }
                if (open) {
                    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val stepMono = bodyStyle(pal.onGround, 13).copy(fontFamily = FontFamily.Monospace)
                        for (s in out.steps) {
                            if (s.startsWith("[")) {
                                Box(Modifier.horizontalScroll(rememberScrollState())) { BasicText(s, style = stepMono, softWrap = false) }
                            } else {
                                BasicText(s, style = bodyStyle(pal.onGround.copy(alpha = 0.85f), 15))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun copyText(ctx: Context, text: String) {
    try {
        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Koma", text))
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
    }
}
