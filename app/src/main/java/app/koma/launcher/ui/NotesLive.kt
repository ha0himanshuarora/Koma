// The text box keeps the cursor on a line of raw markdown while the others show styled, which needs VisualTransformation.
// Its replacement (OutputTransformation with TextFieldState) means a different text box API; Field in Kit.kt is suppressed the same way.
@file:Suppress("DEPRECATION")

package app.koma.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private const val RULE = "────────────────────"

private val headRe = Regex("""^(#{1,6})(\s+)(.*)$""")
private val ruleRe = Regex("""^\s{0,3}([-*_])(\s*\1){2,}\s*$""")
private val quoteRe = Regex("""^(\s*>\s?)(.*)$""")
private val itemRe = Regex("""^(\s*)([-*+]|\d{1,9}[.)])(\s+)(\[([ xX])]\s+)?(.*)$""")
private val fenceRe = Regex("""^\s*(```|~~~)""")
private val sepRe = Regex("""^\s*\|?\s*:?-+:?\s*(\|\s*:?-+:?\s*)*\|?\s*$""")
private val inlineRe = Regex(
    """\\([\\`*_\[\](){}#+.!~>|-])|`([^`\n]+)`|\*\*(.+?)\*\*|__(.+?)__|~~(.+?)~~|\*(?=\S)(.+?)(?<=\S)\*|(?<![\p{L}\p{N}_])_(?=\S)(.+?)(?<=\S)_(?![\p{L}\p{N}_])|!?\[([^\]\n]*)]\(([^)\s]+)(?:\s+"[^"]*")?\)""",
)

private class LiveLook(val ink: Color, val accent: Color) {
    val dim = ink.copy(alpha = 0.45f)
    val code = ink.copy(alpha = 0.14f)
}

/** Builds the shown text from the typed text while keeping track of where each character went, so the cursor stays right when markers are hidden. */
private class LiveOut(val src: String) {
    val sb = AnnotatedString.Builder()
    val o2t = IntArray(src.length + 1)
    val t2o = ArrayList<Int>(src.length + 1)
    var o = 0

    /** The next [len] typed characters, as they are, with [style] on them. */
    fun keep(len: Int, style: SpanStyle? = null) {
        if (len <= 0) return
        val from = o
        repeat(len) { o2t[o] = t2o.size; t2o.add(o); o++ }
        val piece = src.substring(from, from + len)
        if (style != null) sb.withStyle(style) { append(piece) } else sb.append(piece)
    }

    /** The next [len] typed characters, not shown. */
    fun hide(len: Int) {
        repeat(len) { o2t[o] = t2o.size; o++ }
    }

    /** The next [len] typed characters, shown as [shown] instead. */
    fun swap(len: Int, shown: String, style: SpanStyle? = null) {
        val start = o
        val at = t2o.size
        repeat(len) { o2t[o] = at; o++ }
        repeat(shown.length) { t2o.add(start) }
        if (style != null) sb.withStyle(style) { append(shown) } else sb.append(shown)
    }

    fun done(): TransformedText {
        o2t[src.length] = t2o.size
        t2o.add(src.length)
        val back = t2o.toIntArray()
        val fwd = o2t
        val n = src.length
        return TransformedText(sb.toAnnotatedString(), object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = fwd[offset.coerceIn(0, n)]
            override fun transformedToOriginal(offset: Int) = back[offset.coerceIn(0, back.size - 1)]
        })
    }
}

/** Where the text of each cell of a table row is, in the line, with the spaces and the outer pipes left out. */
private fun cellTexts(l: String): List<IntRange> {
    val pipes = l.indices.filter { l[it] == '|' && (it == 0 || l[it - 1] != '\\') }
    val bounds = listOf(-1) + pipes + listOf(l.length)
    val spans = (0 until bounds.size - 1).map { bounds[it] + 1 until bounds[it + 1] }.toMutableList()
    if (spans.isNotEmpty() && l.substring(spans.first()).isBlank()) spans.removeAt(0)
    if (spans.isNotEmpty() && l.substring(spans.last()).isBlank()) spans.removeAt(spans.lastIndex)
    return spans.map { sp ->
        var a = sp.first
        var b = sp.last + 1
        while (a < b && l[a].isWhitespace()) a++
        while (b > a && l[b - 1].isWhitespace()) b--
        a until b
    }
}

private fun SpanStyle?.plus(b: SpanStyle): SpanStyle = this?.merge(b) ?: b

private fun inline(out: LiveOut, s: String, base: SpanStyle?, look: LiveLook) {
    var pos = 0
    while (pos < s.length) {
        val m = inlineRe.find(s, pos)
        if (m == null) { out.keep(s.length - pos, base); break }
        out.keep(m.range.first - pos, base)
        val g = m.groups
        when {
            g[1] != null -> { out.hide(1); out.keep(1, base) }
            g[2] != null -> { out.hide(1); out.keep(g[2]!!.value.length, base.plus(SpanStyle(fontFamily = FontFamily.Monospace, background = look.code))); out.hide(1) }
            g[3] != null || g[4] != null -> { out.hide(2); inline(out, (g[3] ?: g[4])!!.value, base.plus(SpanStyle(fontWeight = FontWeight.Bold)), look); out.hide(2) }
            g[5] != null -> { out.hide(2); inline(out, g[5]!!.value, base.plus(SpanStyle(textDecoration = TextDecoration.LineThrough)), look); out.hide(2) }
            g[6] != null || g[7] != null -> { out.hide(1); inline(out, (g[6] ?: g[7])!!.value, base.plus(SpanStyle(fontStyle = FontStyle.Italic)), look); out.hide(1) }
            else -> {
                val label = g[8]?.value.orEmpty()
                val url = g[9]?.value.orEmpty()
                when {
                    m.value.startsWith("!") -> { out.hide(2); out.keep(label.length, base.plus(SpanStyle(fontStyle = FontStyle.Italic, color = look.dim))); out.hide(m.value.length - 2 - label.length) }
                    url.startsWith("http://") || url.startsWith("https://") || url.startsWith("mailto:") || url.startsWith("tel:") -> {
                        out.hide(1)
                        inline(out, label, base.plus(SpanStyle(color = look.accent, textDecoration = TextDecoration.Underline)), look)
                        out.hide(m.value.length - 1 - label.length)
                    }
                    else -> out.keep(m.value.length, base)
                }
            }
        }
        pos = m.range.last + 1
    }
}

/**
 * Shows markdown as it is written, except on the line (or lines) the cursor is in, which stay as typed so they can be
 * edited. A fenced block counts as one line for this. [lo]..[hi] are the lines the cursor or selection touches.
 */
private class LiveMd(val lo: Int, val hi: Int, val look: LiveLook) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val src = text.text
        val lines = src.split('\n')
        // 0 plain, 1 fence mark, 2 code; group = the line a fenced block starts on.
        val kind = IntArray(lines.size)
        val group = IntArray(lines.size) { it }
        var i = 0
        while (i < lines.size) {
            val fence = fenceRe.find(lines[i])
            if (fence != null) {
                val mark = fence.groupValues[1]
                kind[i] = 1
                var j = i + 1
                while (j < lines.size && !lines[j].trimStart().startsWith(mark)) { kind[j] = 2; group[j] = i; j++ }
                if (j < lines.size) { kind[j] = 1; group[j] = i }
                i = j + 1
                continue
            }
            i++
        }
        val open = HashSet<Int>()
        for (k in lo..hi.coerceAtMost(lines.size - 1)) open += group[k]

        val out = LiveOut(src)
        val mono = SpanStyle(fontFamily = FontFamily.Monospace, fontSize = 14.sp)
        lines.forEachIndexed { n, l ->
            if (group[n] in open) out.keep(l.length)
            else when (kind[n]) {
                1 -> out.keep(l.length, SpanStyle(color = look.dim, fontSize = 11.sp))
                2 -> out.keep(l.length, mono.merge(SpanStyle(background = look.code)))
                else -> plainLine(out, l)
            }
            if (n < lines.size - 1) out.keep(1)
        }
        return out.done()
    }

    private fun plainLine(out: LiveOut, l: String) {
        headRe.find(l)?.let { m ->
            val size = when (m.groupValues[1].length) { 1 -> 28; 2 -> 24; 3 -> 21; 4 -> 19; else -> 17 }
            out.hide(m.groupValues[1].length + m.groupValues[2].length)
            inline(out, m.groupValues[3], SpanStyle(fontFamily = Fonts.Display, fontSize = size.sp), look)
            return
        }
        if (ruleRe.matches(l)) { out.swap(l.length, RULE, SpanStyle(color = look.dim)); return }
        quoteRe.find(l)?.let { m ->
            out.hide(m.groupValues[1].length)
            inline(out, m.groupValues[2], SpanStyle(fontStyle = FontStyle.Italic, background = look.accent.copy(alpha = 0.14f)), look)
            return
        }
        itemRe.find(l)?.let { m ->
            val marker = m.groupValues[2]
            out.keep(m.groupValues[1].length)
            if (marker.first().isDigit()) out.keep(marker.length, SpanStyle(color = look.dim)) else out.swap(marker.length, "•", SpanStyle(color = look.dim))
            out.keep(m.groupValues[3].length)
            val task = m.groups[4]
            var done = false
            if (task != null) {
                done = m.groupValues[5] != " "
                out.swap(task.value.length, if (done) "☑ " else "☐ ", SpanStyle(color = look.accent))
            }
            inline(out, m.groupValues[6], if (done) SpanStyle(color = look.dim, textDecoration = TextDecoration.LineThrough) else null, look)
            return
        }
        inline(out, l, null, look)
    }
}

/** What Enter should do after the line before it: keep a list or quote going, or end it when that line was left empty. */
private fun enterEdit(before: String, after: String): TextFieldValue? {
    val lineStart = before.lastIndexOf('\n') + 1
    val prev = before.substring(lineStart)
    val q = quoteRe.find(prev)
    val item = itemRe.find(prev)
    val marker: String
    val rest: String
    when {
        item != null -> {
            val m = item.groupValues[2]
            val next = if (m.first().isDigit()) ((m.dropLast(1).toIntOrNull() ?: 0) + 1).toString() + m.last() else m
            marker = item.groupValues[1] + next + item.groupValues[3] + (if (item.groups[4] != null) "[ ] " else "")
            rest = item.groupValues[6]
        }
        q != null && prev.trim().startsWith(">") -> { marker = q.groupValues[1]; rest = q.groupValues[2] }
        else -> return null
    }
    val head = before.substring(0, lineStart)
    return if (rest.isBlank()) TextFieldValue(head + after, TextRange(head.length))
    else TextFieldValue(before + "\n" + marker + after, TextRange(before.length + 1 + marker.length))
}

/** The note editor's text box: markdown shows as written text, headings big, lists with bullets, and so on, except on the line being edited. */
@Composable
private fun MarkdownField(text: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, focus: Boolean = false, hint: Boolean = false, onFocus: () -> Unit = {}) {
    val pal = LocalPalette.current
    var tfv by remember { mutableStateOf(TextFieldValue(text, if (focus) TextRange.Zero else TextRange(text.length))) }
    // Text that changed from outside (a table was cut out of it, say) replaces what is typed here.
    LaunchedEffect(text) { if (text != tfv.text) tfv = TextFieldValue(text, TextRange(text.length)) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(focus) { if (focus) fr.requestFocus() }
    val len = tfv.text.length
    val a = minOf(tfv.selection.start, tfv.selection.end).coerceIn(0, len)
    val b = maxOf(tfv.selection.start, tfv.selection.end).coerceIn(0, len)
    val lo = tfv.text.substring(0, a).count { it == '\n' }
    val hi = tfv.text.substring(0, b).count { it == '\n' }
    val look = remember(pal) { LiveLook(pal.onGround, pal.tiles[0]) }
    val vt = remember(lo, hi, look) { LiveMd(lo, hi, look) }
    BasicTextField(
        value = tfv,
        onValueChange = { nv ->
            var v = nv
            val old = tfv
            // Enter at the end of a list or quote line carries it on (or ends it when the line was empty).
            if (nv.selection.collapsed && nv.text.length == old.text.length + 1 && nv.selection.start > 0 && nv.text[nv.selection.start - 1] == '\n' &&
                nv.text.removeRange(nv.selection.start - 1, nv.selection.start) == old.text
            ) {
                enterEdit(nv.text.substring(0, nv.selection.start - 1), nv.text.substring(nv.selection.start))?.let { v = it }
            }
            tfv = v
            if (v.text != old.text) onChange(v.text)
        },
        textStyle = bodyStyle(pal.onGround, 16),
        cursorBrush = SolidColor(pal.tiles[0]),
        visualTransformation = vt,
        modifier = modifier.focusRequester(fr).onFocusChanged { if (it.isFocused) onFocus() },
        decorationBox = { inner ->
            Box {
                if (tfv.text.isEmpty() && hint) BasicText("Write something", style = bodyStyle(pal.onGround.copy(alpha = 0.4f), 16))
                inner()
            }
        },
    )
}

// ---- the editor: text boxes, with each table between them shown as a table ------------------------------

private sealed interface Seg {
    val text: String
    class Text(override val text: String) : Seg
    class Table(override val text: String) : Seg
}

private fun tableAt(lines: List<String>, i: Int) =
    lines[i].contains('|') && i + 1 < lines.size && lines[i + 1].contains('|') && sepRe.matches(lines[i + 1])

/** The note split into text and tables, always starting and ending with text (which may be empty). Tables inside code blocks are left alone. */
private fun segments(body: String): List<Seg> {
    val lines = body.split('\n')
    val out = ArrayList<Seg>()
    val cur = ArrayList<String>()
    var i = 0
    while (i < lines.size) {
        val fence = fenceRe.find(lines[i])
        when {
            fence != null -> {
                val mark = fence.groupValues[1]
                cur += lines[i]
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith(mark)) { cur += lines[i]; i++ }
                if (i < lines.size) { cur += lines[i]; i++ }
            }
            tableAt(lines, i) -> {
                out += Seg.Text(cur.joinToString("\n"))
                cur.clear()
                var j = i + 2
                while (j < lines.size && lines[j].isNotBlank() && lines[j].contains('|')) j++
                out += Seg.Table(lines.subList(i, j).joinToString("\n"))
                i = j
            }
            else -> { cur += lines[i]; i++ }
        }
    }
    out += Seg.Text(cur.joinToString("\n"))
    return out
}

/** The segments back as the note's text. Empty text at either end of the note holds no line. */
private fun joined(segs: List<Seg>): String =
    segs.flatMapIndexed { i, s -> if (s is Seg.Text && s.text.isEmpty() && (i == 0 || i == segs.lastIndex)) emptyList() else s.text.split('\n') }.joinToString("\n")

/** A table as a table: a tinted header row, ruled rows, columns as wide as the page when they fit, otherwise sideways scrolling. */
@Composable
private fun MdTable(text: String, modifier: Modifier) {
    val pal = LocalPalette.current
    val ink = pal.onGround
    val look = remember(pal) { LiveLook(ink, pal.tiles[0]) }
    val lines = text.split('\n')
    fun cellsOf(l: String) = cellTexts(l).map { l.substring(it).replace("\\|", "|") }
    val head = cellsOf(lines.first())
    val align = lines.getOrNull(1)?.let { cellsOf(it) }.orEmpty().map { c ->
        if (c.startsWith(":") && c.endsWith(":")) TextAlign.Center else if (c.endsWith(":")) TextAlign.End else TextAlign.Start
    }
    val rows = lines.drop(2).filter { it.isNotBlank() }.map { cellsOf(it) }
    val cols = head.size.coerceAtLeast(1)
    fun styled(s: String, bold: Boolean): AnnotatedString {
        val o = LiveOut(s)
        inline(o, s, if (bold) SpanStyle(fontWeight = FontWeight.Bold) else null, look)
        return o.done().text
    }
    val body = bodyStyle(ink, 14).copy(lineHeight = 20.sp)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val colW = maxOf(120.dp, maxWidth / cols)
        Column(Modifier.clip(KomaCorner(14.dp)).background(ink.copy(alpha = 0.06f)).horizontalScroll(rememberScrollState())) {
            (listOf(head) + rows).forEachIndexed { r, row ->
                val line = ink.copy(alpha = 0.12f)
                Row(
                    Modifier.background(if (r == 0) pal.tiles[0].copy(alpha = 0.22f) else Color.Transparent)
                        .drawBehind { if (r < rows.size) drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), 1.dp.toPx()) },
                ) {
                    for (c in 0 until cols) {
                        BasicText(
                            styled(row.getOrElse(c) { "" }, r == 0),
                            style = body.copy(fontWeight = if (r == 0) FontWeight.Bold else FontWeight.Normal, textAlign = align.getOrElse(c) { TextAlign.Start }),
                            modifier = Modifier.width(colW).padding(horizontal = 12.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

/** A table being edited: its lines as typed. Leaving it (or pressing Enter at the end) puts it back to a table. */
@Composable
private fun TableText(text: String, onChange: (String) -> Unit, onLeave: (next: Boolean) -> Unit) {
    val pal = LocalPalette.current
    var tfv by remember { mutableStateOf(TextFieldValue(text, TextRange(text.length))) }
    val fr = remember { FocusRequester() }
    var had by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { fr.requestFocus() }
    BasicTextField(
        value = tfv,
        onValueChange = { nv ->
            val old = tfv.text
            tfv = nv
            if (nv.text != old) {
                if (nv.text.endsWith("\n")) { onChange(nv.text.trimEnd('\n')); onLeave(true) } else onChange(nv.text)
            }
        },
        textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = pal.onGround),
        cursorBrush = SolidColor(pal.tiles[0]),
        modifier = Modifier.fillMaxWidth().clip(KomaCorner(14.dp)).background(pal.onGround.copy(alpha = 0.1f)).padding(12.dp)
            .focusRequester(fr).onFocusChanged { if (it.isFocused) had = true else if (had) onLeave(false) },
    )
}

/** The note editor's body: text where markdown shows as written, and each table drawn as a table until it is tapped. */
@Composable
internal fun MarkdownEditor(body: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val segs = remember(body) { segments(body) }
    var editing by remember { mutableStateOf(-1) }
    var focusText by remember { mutableStateOf(-1) }
    // A table that has just come to be (its last line was typed) opens for editing, so typing carries on in it.
    var seen by remember { mutableStateOf(segs.filterIsInstance<Seg.Table>().map { it.text }) }
    val now = segs.filterIsInstance<Seg.Table>().map { it.text }
    LaunchedEffect(now) {
        if (editing < 0) {
            val fresh = segs.indexOfFirst { it is Seg.Table && it.text !in seen }
            if (fresh >= 0) editing = fresh
        }
        seen = now
    }
    fun put(i: Int, seg: Seg) = onChange(joined(segs.toMutableList().also { it[i] = seg }))
    Column(modifier.verticalScroll(rememberScrollState())) {
        segs.forEachIndexed { i, seg ->
            key(i, seg is Seg.Table) {
                when (seg) {
                    is Seg.Text -> MarkdownField(
                        seg.text, { put(i, Seg.Text(it)) },
                        Modifier.fillMaxWidth().then(if (i == segs.lastIndex) Modifier.heightIn(min = 200.dp) else Modifier),
                        focus = focusText == i, hint = segs.size == 1, onFocus = { if (focusText == i) focusText = -1 },
                    )
                    is Seg.Table -> Box(Modifier.padding(vertical = 8.dp)) {
                        if (editing == i) TableText(seg.text, { put(i, Seg.Table(it)) }) { next -> if (editing == i) { editing = -1; if (next) focusText = i + 1 } }
                        else MdTable(seg.text, Modifier.clickable { editing = i })
                    }
                }
            }
        }
    }
}
