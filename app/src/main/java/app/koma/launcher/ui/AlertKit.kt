package app.koma.launcher.ui

import app.koma.launcher.data.ContactPhotos
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlinx.coroutines.launch

/*
 * Pieces shared by every full-screen alert and its controls: the alarm and timer ring screens, the call screen, and Focus.
 * Anything that two of them draw the same way lives here, so a fix is made once.
 */

// ---- look: pixel blocks ------------------------------------------------------------------------

internal val Big = KomaCorner(36.dp)
internal val Mid = KomaCorner(26.dp)

@Composable
internal fun cardBg() = surfaceColor(0.075f)

@Composable
internal fun deepBg() = surfaceColor(0.035f)

private val digitBits = mapOf(
    '0' to "111101101101111", '1' to "010010010010010", '2' to "111001111100111", '3' to "111001111001111",
    '4' to "101101111001001", '5' to "111100111001111", '6' to "111100111101111", '7' to "111001001001001",
    '8' to "111101111101111", '9' to "111101111001111",
    'D' to "110101101101110", 'O' to "111101101101111", 'N' to "101111111101101", 'E' to "111100111100111",
)

/** Digits drawn from square blocks on a 3 x 5 grid, like the Blockit clock. */
@Composable
internal fun BlockText(text: String, color: Color, modifier: Modifier = Modifier, colon: Color = color.copy(alpha = 0.5f)) {
    Canvas(modifier) {
        var cells = 0
        for (ch in text) cells += if (ch == ':') 1 else 3
        cells += (text.length - 1).coerceAtLeast(0)
        val c = minOf(size.width / cells, size.height / 5f)
        var x = (size.width - cells * c) / 2f
        val y0 = (size.height - 5 * c) / 2f
        val sq = Size(c + 0.6f, c + 0.6f)
        for (ch in text) {
            if (ch == ':') {
                drawRect(colon, Offset(x, y0 + c), sq)
                drawRect(colon, Offset(x, y0 + 3 * c), sq)
                x += 2 * c
            } else {
                val bits = digitBits[ch] ?: "000000000000000"
                for (r in 0 until 5) for (k in 0 until 3) {
                    if (bits[r * 3 + k] == '1') drawRect(color, Offset(x + k * c, y0 + r * c), sq)
                }
                x += 4 * c
            }
        }
    }
}

/**
 * Dragging a knob along a track: it follows the finger between [lo] and [hi], and springs back to the middle of its travel
 * unless [onRelease] takes the place it was let go at (returns true), in which case it jumps back at once. Shared by every slider.
 */
internal fun Modifier.dragAlong(
    offset: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>, lo: Float, hi: Float,
    scope: kotlinx.coroutines.CoroutineScope, enabled: Boolean = true, flip: Boolean = false, onRelease: (Float) -> Boolean,
): Modifier = pointerInput(lo, hi, enabled) {
    if (!enabled) return@pointerInput
    detectHorizontalDragGestures(
        onDragEnd = {
            if (onRelease(offset.value)) scope.launch { offset.snapTo(0f) }
            else scope.launch { offset.animateTo(0f, spring(dampingRatio = 0.7f, stiffness = 400f)) }
        },
        onDragCancel = { scope.launch { offset.animateTo(0f, spring()) } },
    ) { change, drag ->
        change.consume()
        scope.launch { offset.snapTo((offset.value + if (flip) -drag else drag).coerceIn(lo, hi)) }
    }
}

/** A track with a knob. Drag the knob across to confirm. [reverse] puts the knob on the right, dragging left. */
@Composable
internal fun SlideTrack(label: String, glyph: String, reverse: Boolean, enabled: Boolean = true, knobBg: Color, knobInk: Color, onDone: () -> Unit) {
    val pal = LocalPalette.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var trackW by remember { mutableIntStateOf(0) }
    val offset = remember { Animatable(0f) }
    val knob = 60.dp
    val maxX = (trackW - with(density) { (knob + 12.dp).toPx() }).coerceAtLeast(1f)
    val done by rememberUpdatedState(onDone)
    // The further it is dragged, the more the knob (and a little of the track) takes on the accent colour.
    val p = if (enabled) (offset.value / maxX).coerceIn(0f, 1f) else 0f
    val trackBase = cardBg()
    val trackColor = androidx.compose.ui.graphics.lerp(trackBase, pal.tiles[0].copy(alpha = 0.32f).compositeOver(trackBase), p)
    val knobColor = androidx.compose.ui.graphics.lerp(knobBg, pal.tiles[0], p)
    val knobGlyph = androidx.compose.ui.graphics.lerp(knobInk, pal.ink, p)
    Box(
        Modifier.fillMaxWidth().height(72.dp).clip(Mid).background(trackColor).onSizeChanged { trackW = it.width },
        contentAlignment = if (reverse) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        BasicText(
            label,
            style = monoStyle(pal.onGround, 12, bold = false),
            modifier = Modifier.align(if (reverse) Alignment.CenterStart else Alignment.CenterEnd).padding(horizontal = 36.dp)
                .graphicsLayer { alpha = (1f - offset.value / maxX).coerceIn(0f, 1f) },
        )
        Box(
            Modifier
                .padding(6.dp)
                .offset { IntOffset(((if (reverse) -offset.value else offset.value)).roundToInt(), 0) }
                .size(knob)
                .clip(KomaCorner(22.dp))
                .background(knobColor)
                .dragAlong(offset, 0f, maxX, scope, enabled, flip = reverse) { v -> (v > maxX * 0.88f).also { if (it) done() } },
            contentAlignment = Alignment.Center,
        ) { Glyph(glyph, knobGlyph, 26.dp, 2.4f, filled = glyph == "play") }
    }
}

/** A superellipse: rounder than a rounded square, squarer than a circle. Starts at the top and runs clockwise. */
internal fun squirclePath(cx: Float, cy: Float, r: Float, n: Float = 4.6f): Path {
    val p = Path()
    val steps = 96
    val e = 2f / n
    for (i in 0..steps) {
        val t = -Math.PI / 2 + 2 * Math.PI * i / steps
        val c = cos(t).toFloat()
        val s = sin(t).toFloat()
        val x = cx + r * sign(c) * abs(c).pow(e)
        val y = cy + r * sign(s) * abs(s).pow(e)
        if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
    }
    p.close()
    return p
}

internal val SquircleShape = object : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Generic(squirclePath(size.width / 2f, size.height / 2f, size.width / 2f))
}

/** A big button in the page's own colours: a word, and optionally a small line under it. */
@Composable
internal fun ActionCard(title: String, sub: String, fill: Color, fg: Color, modifier: Modifier, size: Int = 36, onClick: () -> Unit) {
    Column(
        modifier.clip(Mid).background(fill).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        BasicText(title, style = dispStyle(fg, size), maxLines = 1)
        if (sub.isNotEmpty()) BasicText(sub, style = monoStyle(fg.copy(alpha = 0.65f), 10))
    }
}

/** Sixty ticks round a circle, the first [lit] of them in [on] and the rest in [off]. The Orbit look. */
@Composable
internal fun OrbitTicks(lit: Int, on: Color, off: Color, modifier: Modifier = Modifier, big: Dp = 20.dp, small: Dp = 13.dp) {
    Canvas(modifier) {
        val c = center
        val outer = size.minDimension / 2f
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0 - 90.0)
            val len = (if (i % 5 == 0) big else small).toPx()
            val dx = cos(a).toFloat()
            val dy = sin(a).toFloat()
            drawLine(
                if (i < lit) on else off,
                Offset(c.x + dx * (outer - len), c.y + dy * (outer - len)),
                Offset(c.x + dx * outer, c.y + dy * outer),
                strokeWidth = 3.5.dp.toPx(), cap = StrokeCap.Round,
            )
        }
    }
}

/** A button drawn as an outline in the page's text colour, with an optional round knob on the right: the Tiles and Orbit way to stop or end. */
@Composable
internal fun OutlineAction(title: String, shape: Shape, height: Dp, size: Int, fg: Color, knobBg: Color? = null, knobGlyph: String = "check", knobInk: Color = Color.White, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().height(height).clip(shape).border(2.dp, fg, shape).clickable(onClick = onClick).padding(horizontal = 26.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = if (knobBg == null) Arrangement.Center else Arrangement.Start,
    ) {
        BasicText(title, style = dispStyle(fg, size), maxLines = 1)
        if (knobBg != null) {
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(height - 28.dp).clip(KomaPill).background(knobBg), contentAlignment = Alignment.Center) { Glyph(knobGlyph, knobInk, 26.dp, 2.4f) }
        }
    }
}


/**
 * A contact's photo blurred into a soft colour wash, for backgrounds. Made from a small copy of the picture, so it is quick, and drawn
 * scaled up so the blur stays smooth. Null while it loads, and when there is no photo, in which case the plain look is used.
 */
@Composable
internal fun rememberBlurredPhoto(uri: String?, amount: Int = 60): ImageBitmap? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val img by androidx.compose.runtime.produceState<ImageBitmap?>(null, uri, ContactPhotos.version.intValue) {
        value = if (uri == null) null else kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            ContactPhotos.load(ctx, uri, 96)?.let { src ->
                val f = 96f / maxOf(src.width, src.height)
                val small = if (f < 1f) android.graphics.Bitmap.createScaledBitmap(src, (src.width * f).toInt().coerceAtLeast(1), (src.height * f).toInt().coerceAtLeast(1), true) else src
                blurred(small, amount).asImageBitmap()
            }
        }
    }
    return img
}
