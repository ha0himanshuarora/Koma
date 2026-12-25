package app.koma.launcher.ui

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

// ---- text styles -------------------------------------------------------------------------------

fun monoStyle(color: Color, size: Int = 11, bold: Boolean = false) = TextStyle(
    fontFamily = Fonts.Label,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
    fontSize = size.sp,
    letterSpacing = 0.12.em,
    color = color,
)

fun dispStyle(color: Color, size: Int, tracking: Float = -0.02f) = TextStyle(
    fontFamily = Fonts.Display,
    fontWeight = FontWeight.Normal,
    fontSynthesis = FontSynthesis.None,
    fontSize = size.sp,
    letterSpacing = tracking.em,
    color = color,
)

fun bodyStyle(color: Color, size: Int = 16, medium: Boolean = false) = TextStyle(
    fontFamily = Fonts.Body,
    fontWeight = if (medium) FontWeight.Medium else FontWeight.Normal,
    fontSize = size.sp,
    color = color,
)

/** The same colour with no transparency. Used where a tile's own colour is reused as text or glyph colour. */
fun Color.opaque(): Color = copy(alpha = 1f)

/** A surface a little lighter (or darker) than the ground, for cards and sheets. */
@Composable
fun surfaceColor(amount: Float = 0.08f): Color {
    val pal = LocalPalette.current
    return lerp(pal.ground, pal.onGround, amount)
}

// ---- controls ----------------------------------------------------------------------------------

@Composable
fun Pill(text: String, bg: Color, fg: Color, modifier: Modifier = Modifier, height: Int = 38, onClick: () -> Unit) {
    Box(
        modifier
            .height(height.dp)
            .clip(KomaCorner(50))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = monoStyle(fg, 11, bold = true), maxLines = 1)
    }
}

@Composable
fun KToggle(on: Boolean, onChange: (Boolean) -> Unit) {
    val pal = LocalPalette.current
    // The same squared switch the Alarms tile uses.
    Box(
        Modifier
            .size(width = 46.dp, height = 28.dp)
            .clip(KomaCorner(10.dp))
            .background(if (on) pal.tiles[0] else pal.onGround.copy(alpha = 0.18f))
            .clickable { onChange(!on) }
            .padding(4.dp),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(20.dp).clip(KomaCorner(7.dp)).background(if (on) pal.ink else pal.onGround.copy(alpha = 0.8f)))
    }
}

/** A checkbox: an empty outline, or a filled square with a tick. */
@Composable
fun KCheck(on: Boolean) {
    val pal = LocalPalette.current
    val shape = KomaCorner(7.dp)
    Box(
        Modifier.size(24.dp).clip(shape)
            .background(if (on) pal.tiles[0] else Color.Transparent)
            .then(if (on) Modifier else Modifier.border(2.dp, pal.onGround.copy(alpha = 0.5f), shape)),
        contentAlignment = Alignment.Center,
    ) { if (on) Glyph("check", pal.ink, 16.dp, 3.2f) }
}

@Composable
fun SectionLabel(text: String) {
    val pal = LocalPalette.current
    BasicText(text, style = monoStyle(pal.onGround.copy(alpha = 0.6f), 10), modifier = Modifier.padding(top = 10.dp, start = 2.dp))
}

/** A card row: optional coloured glyph square, title, subtitle, and a trailing control. */
@Composable
fun ListRow(
    title: String,
    sub: String = "",
    glyph: String? = null,
    tint: Color? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    titleColor: Color? = null,
) {
    val pal = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .card()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(12.dp))
        } else if (glyph != null) {
            GlyphIcon(glyph, 34.dp, tint ?: pal.tiles[0], pal.ink, pal.onGround)
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            BasicText(title, style = bodyStyle(titleColor ?: pal.onGround, 16, medium = true))
            // Long explanations are left out; short ones are values (a count, the current choice).
            if (sub.isNotEmpty() && sub.length <= 32) BasicText(sub, style = bodyStyle(pal.onGround.copy(alpha = 0.6f), 13), modifier = Modifier.padding(top = 2.dp))
        }
        if (trailing != null) {
            Spacer(Modifier.width(10.dp))
            trailing()
        } else if (onClick != null) {
            Glyph("chev", pal.onGround.copy(alpha = 0.4f), 20.dp, 2f)
        }
    }
}

@Composable
fun SwitchRow(title: String, sub: String = "", on: Boolean, onChange: (Boolean) -> Unit) {
    ListRow(title, sub, onClick = { onChange(!on) }, trailing = { KToggle(on, onChange) })
}

/** True inside a [Group]: rows drop their own card and sit flat in the group's card. */
val LocalFlat = androidx.compose.runtime.compositionLocalOf { false }

/** The standalone card look for a row. Inside a [Group] it does nothing, because the group is the card. */
@Composable
fun Modifier.card(radius: androidx.compose.ui.unit.Dp = 18.dp): Modifier =
    if (LocalFlat.current) this else this.clip(KomaCorner(radius)).background(surfaceColor())

/**
 * One card holding several rows with a hairline between them, under an optional small title and above an optional hint.
 * ListRow, SwitchRow and Dropdown go flat inside it; anything else should bring its own padding.
 */
@Composable
fun Group(title: String? = null, hint: String? = null, content: @Composable () -> Unit) {
    val pal = LocalPalette.current
    val line = pal.onGround.copy(alpha = 0.1f)
    val ys = remember { ArrayList<Float>() }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (title != null) BasicText(title, style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true), modifier = Modifier.padding(start = 6.dp, top = 10.dp))
        androidx.compose.runtime.CompositionLocalProvider(LocalFlat provides true) {
            androidx.compose.ui.layout.Layout(
                content = content,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(KomaCorner(20.dp))
                    .background(surfaceColor())
                    .androidx_drawLines(ys, line),
            ) { measurables, c ->
                val placeables = measurables.map { it.measure(c.copy(minHeight = 0)) }
                ys.clear()
                var y = 0
                placeables.forEachIndexed { i, p ->
                    if (i > 0) ys.add(y.toFloat())
                    y += p.height
                }
                layout(c.maxWidth, y) {
                    var at = 0
                    placeables.forEach {
                        it.placeRelative(0, at)
                        at += it.height
                    }
                }
            }
        }
    }
}

private fun Modifier.androidx_drawLines(ys: List<Float>, color: Color): Modifier = this.drawBehind {
    val inset = 14.dp.toPx()
    ys.forEach { y -> drawLine(color, androidx.compose.ui.geometry.Offset(inset, y), androidx.compose.ui.geometry.Offset(size.width - inset, y), 1.dp.toPx()) }
}

/** Padding for loose content (text, buttons, previews) placed inside a [Group]. */
@Composable
fun GroupPad(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

/**
 * A choice shown as one row: the current value and a chevron. Tapping opens the options right below it;
 * picking one closes it again. Replaces rows of chips.
 */
@Composable
fun Dropdown(options: List<Pair<String, String>>, selected: String, title: String? = null, placeholder: String = "", glyph: String? = null, onSelect: (String) -> Unit) {
    val pal = LocalPalette.current
    var open by remember { androidx.compose.runtime.mutableStateOf(false) }
    val current = options.firstOrNull { it.first == selected }?.second ?: placeholder
    Column(Modifier.fillMaxWidth().card().animateContentSize()) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (glyph != null) {
                GlyphIcon(glyph, 34.dp, pal.tiles[0], pal.ink, pal.onGround)
                Spacer(Modifier.width(12.dp))
            }
            if (title != null) {
                BasicText(title, style = bodyStyle(pal.onGround, 16, medium = true), modifier = Modifier.weight(1f))
                BasicText(current, style = monoStyle(pal.onGround.copy(alpha = 0.7f), 11, bold = true), maxLines = 1)
            } else {
                BasicText(current, style = monoStyle(pal.onGround, 12, bold = true), modifier = Modifier.weight(1f), maxLines = 1)
            }
            Spacer(Modifier.width(8.dp))
            Box(Modifier.graphicsLayer { rotationZ = if (open) -90f else 90f }) { Glyph("chev", pal.onGround.copy(alpha = 0.55f), 20.dp, 2f) }
        }
        if (open) {
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                options.forEach { (id, label) ->
                    val on = id == selected
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp).clip(KomaCorner(14.dp))
                            .background(if (on) pal.tiles[0].copy(alpha = 0.16f) else Color.Transparent)
                            .clickable {
                                onSelect(id)
                                open = false
                            }.padding(horizontal = 12.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(label, style = monoStyle(if (on) pal.onGround else pal.onGround.copy(alpha = 0.75f), 11, bold = on), modifier = Modifier.weight(1f))
                        if (on) Glyph("check", pal.tiles[0], 18.dp, 3f)
                    }
                }
            }
        }
    }
}

/** Kept for the many call sites that used chips: now a dropdown. */
@Composable
fun ChipRow(options: List<Pair<String, String>>, selected: String, title: String? = null, onSelect: (String) -> Unit) {
    Dropdown(options, selected, title, onSelect = onSelect)
}

@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    style: TextStyle? = null,
    onDone: (() -> Unit)? = null,
    keepKeyboard: Boolean = false,
    keyboard: androidx.compose.ui.text.input.KeyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
    words: Boolean = false,
    focus: androidx.compose.ui.focus.FocusRequester? = null,
) {
    val pal = LocalPalette.current
    val st = style ?: bodyStyle(pal.onGround, 16)
    @Suppress("DEPRECATION")
    BasicTextField(
        value = value,
        onValueChange = onChange,
        singleLine = singleLine,
        textStyle = st,
        cursorBrush = SolidColor(pal.tiles[0]),
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = keyboard,
            capitalization = if (words) androidx.compose.ui.text.input.KeyboardCapitalization.Words else androidx.compose.ui.text.input.KeyboardCapitalization.None,
            imeAction = when {
                onDone == null -> androidx.compose.ui.text.input.ImeAction.Default
                keepKeyboard -> androidx.compose.ui.text.input.ImeAction.Next
                else -> androidx.compose.ui.text.input.ImeAction.Done
            },
        ),
        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { onDone?.invoke() }, onNext = { onDone?.invoke() }),
        modifier = if (focus != null) modifier.focusRequester(focus) else modifier,
        decorationBox = { inner ->
            Box {
                if (value.isEmpty()) BasicText(hint, style = st.copy(color = pal.onGround.copy(alpha = 0.4f)))
                inner()
            }
        },
    )
}

// ---- page and sheet ----------------------------------------------------------------------------

/**
 * The buttons of a page (back, settings, plus) float over its content, which scrolls up behind them. The title beside
 * them slides away and fades as the content scrolls, and is back when it is at the top again.
 *
 * Put [connection] on the page with nestedScroll and [collapsible] on the title; whatever scrolls inside drives it. A
 * scrolling list that runs behind the buttons leaves [LocalHeaderInset] free at its top.
 */
class HeaderCollapse {
    internal var height = 0f
    private var pos by androidx.compose.runtime.mutableFloatStateOf(0f)
    internal val offset: Float get() = -pos.coerceAtMost(height)
    /** True while the content is being scrolled down: the floating bottom pill slides away, and returns on any scroll up. */
    var navHidden by androidx.compose.runtime.mutableStateOf(false)
        private set
    fun reset() { pos = 0f; navHidden = false }
    val connection = object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
        // How far the content has scrolled, counted from what it really used. Anything left over at the top means it is back there.
        override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
            pos = if (available.y > 0f) 0f else (pos - consumed.y).coerceAtLeast(0f)
            if (consumed.y < -1f && pos > 0f) navHidden = true
            else if (consumed.y > 1f || available.y > 0f || pos <= 0f) navHidden = false
            return androidx.compose.ui.geometry.Offset.Zero
        }
    }
}

@Composable
fun rememberHeaderCollapse(): HeaderCollapse = remember { HeaderCollapse() }

/** The page's scroll tracker, for the bottom pill (and anything sitting on it) to hide with. Null where nothing scrolls. */
val LocalNavCollapse = androidx.compose.runtime.compositionLocalOf<HeaderCollapse?> { null }

/** 0 when the bottom pill is showing, 1 when scrolling has tucked it away. Eased, so everything that uses it moves together. */
@Composable
fun navHideFraction(hc: HeaderCollapse? = LocalNavCollapse.current): Float {
    val hidden = hc?.navHidden == true
    val f by androidx.compose.animation.core.animateFloatAsState(if (hidden) 1f else 0f, androidx.compose.animation.core.tween(220), label = "navHide")
    return f
}

/** The room the floating buttons take at the top of a page. A scrolling list starts its first item below it. */
val LocalHeaderInset = androidx.compose.runtime.compositionLocalOf { 0.dp }

/** The room the floating bottom bar takes. A scroller that runs behind it leaves this much free at its end. */
val LocalFooterInset = androidx.compose.runtime.compositionLocalOf { 0.dp }

/** The title slides up and fades with the content's scroll. It does not change the layout. */
fun Modifier.collapsible(s: HeaderCollapse): Modifier = this
    .onSizeChanged { s.height = it.height.toFloat() }
    .graphicsLayer {
        translationY = s.offset
        // Gone well before it reaches the status bar, so no half-hidden title is left behind.
        alpha = if (s.height > 0f) (1f + s.offset / (s.height * 0.4f)).coerceIn(0f, 1f) else 1f
    }

/**
 * Where the floating buttons or bar cover scrolling content, the content fades into the page colour instead of being
 * cut off. Put it above the content and below the buttons.
 */
@Composable
fun BoxScope.EdgeFades(top: Dp, bottom: Dp, bleedTop: Dp = 0.dp, bleedBottom: Dp = 0.dp) {
    // The page's own colour at a low strength, easing out slowly (a smoothstep) so there is no visible end to the shade.
    val g = LocalPalette.current.ground
    val soft = 30.dp
    val steps = 8
    fun stops(strong: Float, reverse: Boolean): Array<Pair<Float, androidx.compose.ui.graphics.Color>> = Array(steps + 1) { i ->
        val t = i / steps.toFloat()
        val ease = 1f - t * t * (3f - 2f * t)
        val pos = if (reverse) 1f - t else t
        pos to g.copy(alpha = strong * ease)
    }.let { arr -> if (reverse) arr.reversedArray() else arr }
    if (top > 0.dp) Box(
        Modifier.align(Alignment.TopCenter).offset(y = -bleedTop).fillMaxWidth().height(top + soft + bleedTop)
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(*stops(0.55f, false))),
    )
    if (bottom > 0.dp) Box(
        Modifier.align(Alignment.BottomCenter).offset(y = bleedBottom).fillMaxWidth().height(bottom + soft + bleedBottom)
            .background(androidx.compose.ui.graphics.Brush.verticalGradient(*stops(0.55f, true))),
    )
}

/** The first thing in a scroller that fills the whole page (a floating AppPage, or a Clock list): keeps its first item clear of the floating buttons until it scrolls. */
@Composable
fun HeaderSpace() { Spacer(Modifier.height(LocalHeaderInset.current)) }

/** A full-screen page on the ground colour with a back arrow and title. */
@Composable
fun Page(
    title: String,
    kicker: String = "",
    onBack: (() -> Unit)? = null,
    scroll: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val pal = LocalPalette.current
    val hc = rememberHeaderCollapse()
    val density = androidx.compose.ui.platform.LocalDensity.current
    var inset by remember { mutableStateOf(66.dp) }
    Box(
        Modifier
            .fillMaxSize()
            .background(pal.ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .nestedScroll(hc.connection)
    ) {
        androidx.compose.runtime.CompositionLocalProvider(LocalHeaderInset provides inset) {
            if (scroll) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Spacer(Modifier.height(inset))
                    content()
                }
            } else {
                Column(
                    Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, top = inset + 8.dp, bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    content = content,
                )
            }
        }
        EdgeFades(inset, 0.dp)
        Row(
            Modifier.align(Alignment.TopStart).onSizeChanged { inset = with(density) { it.height.toDp() } }.fillMaxWidth().padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) CircleBtn("back", onClick = onBack)
            Column(Modifier.weight(1f).collapsible(hc).padding(start = if (onBack != null) 14.dp else 4.dp)) {
                BasicText(title, style = dispStyle(pal.onGround, 30), maxLines = 1)
                if (kicker.isNotEmpty()) BasicText(kicker.uppercase(), style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10), maxLines = 1)
            }
            actions()
        }
    }
}

/** A tile-coloured card with two soft shapes in the theme's other colours. The header card of Settings pages. */
@Composable
fun HeroBox(colour: Color = LocalPalette.current.tiles[0], content: @Composable ColumnScope.() -> Unit) {
    val pal = LocalPalette.current
    val others = pal.tiles.filter { it != colour }.ifEmpty { pal.tiles }
    Box(Modifier.fillMaxWidth().clip(TileShape).background(colour)) {
        Box(Modifier.align(Alignment.TopEnd).offset(x = 46.dp, y = (-56).dp).size(170.dp).clip(KomaPill).background(others[0].copy(alpha = 0.55f)))
        Box(Modifier.align(Alignment.TopEnd).offset(x = (-30).dp, y = 74.dp).size(54.dp).clip(KomaPill).background(others[1 % others.size].copy(alpha = 0.6f)))
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

/**
 * The card at the top of a page: a small caption, a big line, an optional note and optional chips. [leading] puts a
 * small picture on the left, with the text beside it.
 */
@Composable
fun PageHero(
    caption: String,
    title: String,
    note: String = "",
    colour: Color = LocalPalette.current.tiles[0],
    chips: List<String> = emptyList(),
    leading: (@Composable () -> Unit)? = null,
) {
    val pal = LocalPalette.current
    val text: @Composable ColumnScope.() -> Unit = {
        if (caption.isNotEmpty()) BasicText(caption.uppercase(), style = monoStyle(pal.ink.copy(alpha = 0.7f), 10, bold = true), maxLines = 1)
        BasicText(title, style = dispStyle(pal.ink, 30), maxLines = 2)
        if (note.isNotEmpty()) BasicText(note, style = bodyStyle(pal.ink.copy(alpha = 0.75f), 13))
        if (chips.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            chips.forEach { c ->
                Box(Modifier.clip(KomaCorner(8.dp)).background(pal.ink.copy(alpha = 0.14f)).padding(horizontal = 9.dp, vertical = 5.dp)) {
                    BasicText(c.uppercase(), style = monoStyle(pal.ink, 9, bold = true), maxLines = 1)
                }
            }
        }
    }
    HeroBox(colour) {
        if (leading == null) text() else Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            leading()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp), content = text)
        }
    }
}

/** One row: the word "Colour" and the wallpaper colours as swatches. [selected] is a palette index, or -1 for automatic (A). */
@Composable
fun ColourRow(selected: Int, label: String = "Colour", onPick: (Int) -> Unit) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(label, style = bodyStyle(pal.onGround, 16, medium = true), modifier = Modifier.weight(1f).padding(end = 8.dp))
        Row(Modifier.weight(2f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalAlignment = Alignment.CenterVertically) {
            (listOf(-1) + pal.all.indices.toList()).forEach { c ->
                Box(
                    Modifier.size(26.dp).clip(KomaPill).background(if (c < 0) pal.onGround.copy(alpha = 0.2f) else pal.all[c])
                        .then(if (selected == c) Modifier.border(2.5.dp, pal.onGround, KomaPill) else Modifier)
                        .clickable { onPick(c) },
                    contentAlignment = Alignment.Center,
                ) { if (c < 0) BasicText("A", style = monoStyle(pal.onGround, 10, bold = true)) }
            }
        }
    }
}

/** The app-wide indication: nothing. Taps never draw a ripple or a grey box; only [softPress] animates. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
object NoIndication : androidx.compose.foundation.IndicationNodeFactory {
    override fun create(interactionSource: androidx.compose.foundation.interaction.InteractionSource): androidx.compose.ui.node.DelegatableNode =
        object : androidx.compose.ui.Modifier.Node() {}
    override fun hashCode(): Int = -1
    override fun equals(other: Any?): Boolean = other === this
}

/** A tap target with no ripple: it dips a little and washes with [tint] (at [strength]) while held, fading in and out. */
@Composable
fun Modifier.softPress(tint: Color, shape: Shape = KomaCorner(12.dp), strength: Float = 0.08f, onClick: () -> Unit): Modifier {
    val src = remember { MutableInteractionSource() }
    val down by src.collectIsPressedAsState()
    val k by animateFloatAsState(if (down) 0.98f else 1f, label = "press")
    val wash by animateColorAsState(tint.copy(alpha = if (down) strength else 0f), label = "wash")
    return graphicsLayer { scaleX = k; scaleY = k }
        .clip(shape).background(wash)
        .clickable(interactionSource = src, indication = null, onClick = onClick)
}

/** A round 48dp button for page headers. [accent] fills it with the main tile colour. */
@Composable
fun CircleBtn(glyph: String, accent: Boolean = false, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Box(
        Modifier.size(48.dp).clip(KomaPill).background(if (accent) pal.tiles[0] else surfaceColor(0.1f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Glyph(glyph, if (accent) pal.ink else pal.onGround, 22.dp, if (accent) 2.6f else 2.2f) }
}

/** The pill of tabs along the bottom, as in Clock: icons only, with the chosen one opened out to show its name. The highlight slides from tab to tab. Sideways it becomes a rail down the left edge. */
@Composable
fun PillNav(items: List<Pair<String, String>>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val pal = LocalPalette.current
    val land = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val n = items.size
    val pos by androidx.compose.animation.core.animateFloatAsState(selected.toFloat(), androidx.compose.animation.core.tween(280, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "pillnav")
    /** How much tab [i] is "the chosen one" right now, from 0 to 1, following the sliding highlight. */
    fun near(i: Int) = (1f - kotlin.math.abs(pos - i)).coerceIn(0f, 1f)
    val dim = pal.onGround.copy(alpha = 0.55f)
    // Outline styles draw plain lines, Outline Chroma draws them in the theme colours, and every other style uses Koma's own: a small tile behind each icon.
    val style = LocalIconCfg.current.style
    val mode = when (style) { "outline", "sticker", "dots", "watercolor" -> 0; "chroma" -> 1; else -> 2 }
    val navIcon: @Composable (String, Int, Float) -> Unit = { glyph, i, c ->
        when (mode) {
            0 -> Glyph(glyph, androidx.compose.ui.graphics.lerp(dim, pal.ink, c), 22.dp, 1.8f)
            1 -> Glyph(glyph, androidx.compose.ui.graphics.lerp(pal.tiles[i % pal.tiles.size], pal.ink, c), 22.dp, 2f)
            else -> Box(Modifier.size(36.dp).clip(KomaCorner(12.dp)).background(pal.tiles[i % pal.tiles.size].copy(alpha = 1f - c)), contentAlignment = Alignment.Center) {
                Glyph(glyph, pal.ink, 20.dp, 2.2f)
            }
        }
    }
    if (land) {
        Box(
            modifier.pillAway().padding(vertical = 8.dp).width(64.dp).fillMaxHeight().clip(KomaCorner(32.dp)).background(surfaceColor(0.1f)).padding(6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box {
                Box(Modifier.offset(y = 52.dp * pos).size(48.dp).clip(KomaPill).background(pal.tiles[0]))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    items.forEachIndexed { i, (glyph, name) ->
                        PillTip(name, Modifier.size(48.dp), rail = true, onClick = { onSelect(i) }) {
                            navIcon(glyph, i, near(i))
                        }
                    }
                }
            }
        }
        return
    }
    val hide = navHideFraction()
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier.pillAway().graphicsLayer {
            translationY = hide * (size.height + 24.dp.toPx())
            alpha = 1f - hide
        }.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp).clip(KomaPill).background(surfaceColor(0.1f)).padding(6.dp),
    ) {
        val gap = 4.dp
        val unit = (maxWidth - gap * (n - 1)) / (n - 1 + 2.3f)
        fun w(i: Int) = 1f + 1.3f * near(i)
        fun x(i: Int): androidx.compose.ui.unit.Dp { var s = 0.dp; for (j in 0 until i) s += unit * w(j) + gap; return s }
        val i0 = kotlin.math.floor(pos).toInt().coerceIn(0, n - 1)
        val i1 = (i0 + 1).coerceAtMost(n - 1)
        val f = (pos - i0).coerceIn(0f, 1f)
        Box(
            Modifier.offset(x = androidx.compose.ui.unit.lerp(x(i0), x(i1), f)).width(unit * (w(i0) + (w(i1) - w(i0)) * f)).height(52.dp)
                .clip(KomaPill).background(pal.tiles[0]),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            items.forEachIndexed { i, (glyph, name) ->
                val c = near(i)
                PillTip(name, Modifier.width(unit * w(i)).height(52.dp), onClick = { if (hide < 0.5f) onSelect(i) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        navIcon(glyph, i, c)
                        if (c > 0.3f) {
                            Spacer(Modifier.width(7.dp))
                            BasicText(name, style = monoStyle(pal.ink, 9, bold = true), maxLines = 1, modifier = Modifier.graphicsLayer { alpha = c })
                        }
                    }
                }
            }
        }
    }
}

/** Two or three named choices in one pill, the chosen one filled; for switching between halves of a page. */
@Composable
fun SegmentSwitch(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val pal = LocalPalette.current
    Row(modifier.fillMaxWidth().clip(KomaPill).background(surfaceColor(0.1f)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { i, name ->
            val on = i == selected
            Box(
                Modifier.weight(1f).height(40.dp).clip(KomaPill).background(if (on) pal.tiles[0] else Color.Transparent).clickable { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) { BasicText(name, style = monoStyle(if (on) pal.ink else pal.onGround.copy(alpha = 0.6f), 10, bold = true), maxLines = 1) }
        }
    }
}

/** A tab or action inside a pill: a long press shows its [label] in a tiny tooltip (above it, or beside it for a [rail]). */
@Composable
internal fun PillTip(label: String, modifier: Modifier = Modifier, rail: Boolean = false, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    val pal = LocalPalette.current
    var tip by remember { mutableStateOf(false) }
    val click by androidx.compose.runtime.rememberUpdatedState(onClick)
    Box(
        modifier.clip(KomaPill).pointerInput(Unit) {
            detectTapGestures(
                onPress = { tryAwaitRelease(); tip = false },
                onLongPress = { tip = true },
                onTap = { click() },
            )
        },
        contentAlignment = Alignment.Center,
    ) {
        content()
        if (tip) {
            val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.roundToPx() }
            androidx.compose.ui.window.Popup(object : androidx.compose.ui.window.PopupPositionProvider {
                override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect, windowSize: androidx.compose.ui.unit.IntSize, layoutDirection: androidx.compose.ui.unit.LayoutDirection, popupContentSize: androidx.compose.ui.unit.IntSize): androidx.compose.ui.unit.IntOffset {
                    val x = if (rail) anchorBounds.right + gap else (anchorBounds.center.x - popupContentSize.width / 2).coerceIn(gap, (windowSize.width - popupContentSize.width - gap).coerceAtLeast(gap))
                    val y = if (rail) anchorBounds.center.y - popupContentSize.height / 2 else anchorBounds.top - popupContentSize.height - gap
                    return androidx.compose.ui.unit.IntOffset(x, y)
                }
            }) {
                Box(Modifier.clip(KomaCorner(10.dp)).background(pal.onGround).padding(horizontal = 10.dp, vertical = 6.dp)) {
                    BasicText(label, style = monoStyle(pal.ground, 10, bold = true), maxLines = 1)
                }
            }
        }
    }
}

/** A row of actions in the same pill as [PillNav], for the bottom of a screen while things are selected, drawn in the icon style chosen in settings (tiles, outlines, theme-coloured outlines). Items are (glyph, name, onClick). */
@Composable
fun ActionPill(items: List<Triple<String, String, () -> Unit>>, modifier: Modifier = Modifier) {
    val pal = LocalPalette.current
    // Tells sheets how much room the pill takes, so a confirmation floats above it instead of covering it.
    val hold = remember { PillHold() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.DisposableEffect(Unit) { Pills.stack.add(hold); onDispose { Pills.stack.remove(hold) } }
    Row(
        modifier.fillMaxWidth().pillAway().onSizeChanged { hold.height = with(density) { it.height.toDp() } }.padding(top = 8.dp, bottom = 12.dp).clip(KomaPill).background(surfaceColor(0.1f)).padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        items.forEachIndexed { i, (glyph, name, onClick) ->
            PillTip(name, Modifier.weight(1f).height(52.dp), onClick = onClick) {
                GlyphIcon(glyph, 42.dp, pal.tiles[i % pal.tiles.size], pal.ink, pal.onGround)
            }
        }
    }
}

/** The bottom pill of one [AppPage]: how much room it takes while it is showing, so a [Sheet] can float above it instead of covering it. */
internal class PillHold(val nav: Boolean = true) { var height by mutableStateOf(0.dp) }

/** The pages on screen that have a bottom pill, oldest first; the last one is the page a sheet belongs to. */
internal object Pills {
    val stack = androidx.compose.runtime.mutableStateListOf<PillHold>()
    val top: androidx.compose.ui.unit.Dp get() = stack.lastOrNull()?.height ?: 0.dp
    /** How far a sheet sits above the bottom: nothing for a nav pill (it steps away while a sheet is open), the bar's height for anything else, like a message box. */
    val offset: androidx.compose.ui.unit.Dp get() = stack.lastOrNull()?.let { if (it.nav) 0.dp else it.height } ?: 0.dp
    /** How many sheets are open; while there is one, nav pills slide away. */
    var covers by androidx.compose.runtime.mutableIntStateOf(0)
}

/** Slides a nav pill down and fades it out while a sheet is open, and brings it back when the sheet closes. */
@Composable
internal fun Modifier.pillAway(): Modifier {
    val a by androidx.compose.animation.core.animateFloatAsState(if (Pills.covers > 0) 0f else 1f, androidx.compose.animation.core.tween(180), label = "pillaway")
    return graphicsLayer { alpha = a; translationY = (1f - a) * size.height * 0.6f }
}

/** For a screen that draws its own bottom bar instead of using [AppPage]: tells sheets how much room it takes ([height], 0 while it is away). A [nav] pill steps away when a sheet opens; another bar, like a message box, stays and the sheet floats above it. */
@Composable
fun ReportPill(height: androidx.compose.ui.unit.Dp, nav: Boolean = true) {
    val hold = remember { PillHold(nav) }
    androidx.compose.runtime.DisposableEffect(Unit) { Pills.stack.add(hold); onDispose { Pills.stack.remove(hold) } }
    androidx.compose.runtime.SideEffect { hold.height = height }
}

/** A screen laid out like Clock: round back button, a title with a small caption, buttons on the right, and an optional nav (a bottom pill, or a rail on the left when sideways). */
@Composable
fun AppPage(
    title: String,
    sub: String,
    onBack: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
    nav: (@Composable () -> Unit)? = null,
    floating: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val pal = LocalPalette.current
    val land = androidx.compose.ui.platform.LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val hc = rememberHeaderCollapse()
    val density = androidx.compose.ui.platform.LocalDensity.current
    var inset by remember { mutableStateOf(66.dp) }
    var footer by remember { mutableStateOf(80.dp) }
    val bottomBar = !land && nav != null
    // The room under the content follows the pill: it shrinks as the pill tucks away and grows back with it.
    val footerNow = footer * (1f - navHideFraction(hc))
    val hold = remember { PillHold() }
    androidx.compose.runtime.DisposableEffect(Unit) { Pills.stack.add(hold); onDispose { Pills.stack.remove(hold) } }
    androidx.compose.runtime.SideEffect { hold.height = if (bottomBar) footerNow else 0.dp }
    androidx.compose.runtime.CompositionLocalProvider(LocalNavCollapse provides hc) {
    Row(Modifier.fillMaxSize().background(pal.ground).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 12.dp).nestedScroll(hc.connection)) {
        if (land && nav != null) {
            nav()
            Spacer(Modifier.width(12.dp))
        }
        Box(Modifier.weight(1f).fillMaxHeight()) {
            androidx.compose.runtime.CompositionLocalProvider(LocalHeaderInset provides inset, LocalFooterInset provides (if (bottomBar) footerNow else 0.dp)) {
                Column(Modifier.fillMaxSize().padding(top = if (floating) 0.dp else inset, bottom = if (bottomBar && !floating) footerNow else 0.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
            }
            EdgeFades(inset, if (bottomBar) footerNow else 0.dp)
            Row(Modifier.align(Alignment.TopStart).onSizeChanged { inset = with(density) { it.height.toDp() } }.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleBtn("back", onClick = onBack)
                Column(Modifier.weight(1f).collapsible(hc).padding(start = 14.dp)) {
                    BasicText(title, style = dispStyle(pal.onGround, 30), maxLines = 1)
                    if (sub.isNotBlank()) BasicText(sub.uppercase(), style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10), maxLines = 1)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
            }
            if (bottomBar) Box(Modifier.align(Alignment.BottomCenter).pillAway().onSizeChanged { footer = with(density) { it.height.toDp() } }) { nav() }
        }
    }
    }
}

/** A screen with a large title in capitals, a back button and room for something on the right. The body does not scroll by itself. */
@Composable
fun BigPage(
    title: String,
    onBack: () -> Unit,
    trailing: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val pal = LocalPalette.current
    Column(
        Modifier
            .fillMaxSize()
            .background(pal.ground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 18.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // A big touch area (56dp), set in from the screen edge where the system's back gesture can swallow taps.
            Box(Modifier.size(56.dp).clip(KomaPill).clickable(onClick = onBack), contentAlignment = Alignment.Center) {
                Glyph("back", pal.onGround, 24.dp, 2.2f)
            }
            BasicText(title.uppercase(), style = dispStyle(pal.onGround, 34), maxLines = 1, modifier = Modifier.weight(1f).padding(start = 6.dp))
            trailing()
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content,
        )
    }
}

/** One row of a trash list, meant to sit inside a [Group]: an optional leading picture, the [title] and a small [caption], and two square buttons, restore and delete for good. */
@Composable
fun RestoreRow(title: String, caption: String, onRestore: () -> Unit, onDelete: () -> Unit, lead: (@Composable () -> Unit)? = null, maxLines: Int = 1) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (lead != null) { lead(); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            BasicText(title, style = bodyStyle(pal.onGround, 15, medium = true), maxLines = maxLines, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            BasicText(caption.uppercase(), style = monoStyle(pal.onGround.copy(alpha = 0.55f), 9), maxLines = 1)
        }
        Box(Modifier.padding(start = 8.dp).size(40.dp).clip(KomaCorner(14.dp)).background(pal.tiles[0]).clickable(onClick = onRestore), contentAlignment = Alignment.Center) { Glyph("refresh", pal.ink, 20.dp, 2f) }
        Box(Modifier.padding(start = 6.dp).size(40.dp).clip(KomaCorner(14.dp)).clickable(onClick = onDelete), contentAlignment = Alignment.Center) { Glyph("trash", pal.onGround.copy(alpha = 0.7f), 20.dp, 2f) }
    }
}

/**
 * A bottom sheet. It floats as a card above the bottom of the screen (above the nav pill when there is one) like every Koma popup; pass float = false only for a sheet that must sit on the bottom edge. Tapping outside closes it.
 * [header] stays fixed at the top and [footer] fixed at the bottom while the content between them scrolls.
 */
@Composable
fun Sheet(onDismiss: () -> Unit, float: Boolean = true, header: (@Composable ColumnScope.() -> Unit)? = null, footer: (@Composable ColumnScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val pal = LocalPalette.current
    val none = remember { MutableInteractionSource() }
    // With a bottom pill on screen the sheet floats just above it, as a card, and barely dims the page; without one it sits on the bottom edge.
    val pill = Pills.top
    val floating = float || pill > 0.dp
    // The sheet takes over the bottom of the screen: nav pills step away and Back closes it first.
    androidx.compose.runtime.DisposableEffect(Unit) { Pills.covers++; onDispose { Pills.covers-- } }
    androidx.activity.compose.BackHandler(onBack = onDismiss)
    val shape = if (floating) KomaCorner(26.dp) else KomaCorner(topStart = 26.dp, topEnd = 26.dp)
    val dim = if (float) 0.32f else if (floating) 0.18f else 0.5f
    ScrimTrack(dim)
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = dim)).clickable(interactionSource = none, indication = null, onClick = onDismiss),
    ) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .then(if (floating) Modifier.padding(horizontal = 12.dp).padding(bottom = Pills.offset + 6.dp).imePadding().navigationBarsPadding() else Modifier)
                .fillMaxWidth()
                .clip(shape)
                .background(surfaceColor(0.1f))
                .border(1.dp, pal.onGround.copy(alpha = 0.12f), shape)
                .clickable(interactionSource = none, indication = null, onClick = {})
                .heightIn(max = 640.dp)
                .then(if (floating) Modifier else Modifier.imePadding().navigationBarsPadding()),
        ) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(top = 10.dp).size(width = 36.dp, height = 4.dp).clip(KomaPill).background(pal.onGround.copy(alpha = 0.25f)))
            if (header != null) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = header)
            }
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = if (header != null) 6.dp else 16.dp, bottom = if (footer != null) 8.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
            if (footer != null) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = footer)
            }
        }
    }
}

/**
 * Asked before something is deleted for good: [title] says what, [text] what happens to it, [action] labels the red button. It always floats
 * as a card above the bottom of the screen, like the sheets over a bottom pill. Like [Sheet], it belongs at the page root.
 */
@Composable
fun ConfirmSheet(title: String, text: String, action: String, onDismiss: () -> Unit, glyph: String = "trash", onConfirm: () -> Unit) {
    val pal = LocalPalette.current
    Sheet(onDismiss = onDismiss, float = true, header = { Glyph(glyph, pal.onGround, 28.dp, 2f) }) {
        BasicText(title, style = dispStyle(pal.onGround, 20))
        if (text.isNotBlank()) BasicText(text, style = bodyStyle(pal.onGround.copy(alpha = 0.7f), 14))
        Group {
            DeleteRow(action.lowercase().replaceFirstChar { it.uppercase() }, glyph = glyph) { onDismiss(); onConfirm() }
            ListRow("Cancel", "", "close", onClick = onDismiss)
        }
    }
}

/** A row that deletes something: red text and a red bin. Meant for a list of choices, and for the yes of a confirmation. */
@Composable
fun DeleteRow(title: String, sub: String = "", glyph: String = "trash", onClick: () -> Unit) {
    val red = Color(0xFFE5484D)
    ListRow(title, sub, leading = { Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) { Glyph(glyph, red, 22.dp, 2.2f) } }, titleColor = red, onClick = onClick)
}

/**
 * A page that has just replaced another eases in: it slides a little from the right (or from the left when [fromRight] is false, for coming
 * back) while fading in. With [animate] false it shows at once, as the first page of a screen does.
 */
@Composable
fun PageEnter(animate: Boolean = true, fromRight: Boolean = true, content: @Composable () -> Unit) {
    val p = remember { androidx.compose.animation.core.Animatable(if (animate) 0f else 1f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { if (p.value < 1f) p.animateTo(1f, androidx.compose.animation.core.tween(300, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
    Box(Modifier.fillMaxSize().graphicsLayer { translationX = (1f - p.value) * size.width * 0.14f * (if (fromRight) 1f else -1f); alpha = p.value }) { content() }
}
