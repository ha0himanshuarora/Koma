package app.koma.launcher.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * A handle on the screen edge for jumping through a long list: it shows while the list moves, fades when it rests, and dragging
 * it scrolls the list with a bubble naming where you are ([label] is given a list position). [right] picks the edge,
 * [reversed] is for lists that start at the bottom. Put it over the list, in the same box.
 */
@Composable
internal fun FastScroll(
    state: LazyListState, right: Boolean, label: (Int) -> String,
    modifier: Modifier = Modifier, reversed: Boolean = false, top: Dp = 0.dp, bottom: Dp = 0.dp,
) {
    val total by remember(state) { derivedStateOf { state.layoutInfo.totalItemsCount } }
    val seen by remember(state) { derivedStateOf { state.layoutInfo.visibleItemsInfo.size } }
    val first by remember(state) { derivedStateOf { state.firstVisibleItemIndex } }
    FastHandle(total, seen, first, state.isScrollInProgress, right, reversed, top, bottom, label, { state.scrollToItem(it) }, modifier)
}

/** The same handle for a staggered grid. */
@Composable
internal fun FastScroll(
    state: LazyStaggeredGridState, right: Boolean, label: (Int) -> String,
    modifier: Modifier = Modifier, top: Dp = 0.dp, bottom: Dp = 0.dp,
) {
    val total by remember(state) { derivedStateOf { state.layoutInfo.totalItemsCount } }
    val seen by remember(state) { derivedStateOf { state.layoutInfo.visibleItemsInfo.size } }
    val first by remember(state) { derivedStateOf { state.firstVisibleItemIndex } }
    FastHandle(total, seen, first, state.isScrollInProgress, right, false, top, bottom, label, { state.scrollToItem(it) }, modifier)
}

@Composable
private fun FastHandle(
    total: Int, seen: Int, first: Int, moving: Boolean, right: Boolean, reversed: Boolean, top: Dp, bottom: Dp,
    label: (Int) -> String, jump: suspend (Int) -> Unit, modifier: Modifier,
) {
    val pal = LocalPalette.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableFloatStateOf(0f) }
    var dragIndex by remember { mutableIntStateOf(0) }
    var awake by remember { mutableStateOf(false) }
    LaunchedEffect(moving, dragging) {
        if (moving || dragging) awake = true else { delay(1400); awake = false }
    }
    val alpha by animateFloatAsState(if (awake || dragging) 1f else 0f, tween(200), label = "fastAlpha")
    val long = seen > 0 && total >= seen * 3
    val liveTotal by rememberUpdatedState(total)
    val liveAwake by rememberUpdatedState(awake)
    val liveReversed by rememberUpdatedState(reversed)
    if (!long || (!awake && !dragging && alpha < 0.01f)) return

    val handleH = with(density) { 52.dp.toPx() }
    val span = (total - seen).coerceAtLeast(1)
    val resting = (first.toFloat() / span).coerceIn(0f, 1f).let { if (reversed) 1f - it else it }
    val frac = if (dragging) dragFrac else resting
    BoxWithConstraints(modifier.fillMaxSize().padding(top = top, bottom = bottom)) {
        val y = frac * (constraints.maxHeight - handleH).coerceAtLeast(0f)
        val liveY by rememberUpdatedState(y)
        val edge = if (right) Alignment.TopEnd else Alignment.TopStart
        Box(
            Modifier.align(if (right) Alignment.CenterEnd else Alignment.CenterStart).width(34.dp).fillMaxHeight()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // Only a handle that is showing can be grabbed, so rows at the edge keep their taps and swipes.
                        if (!liveAwake || abs(down.position.y - (liveY + handleH / 2f)) > handleH) return@awaitEachGesture
                        down.consume()
                        dragging = true
                        fun move(py: Float) {
                            val f = ((py - handleH / 2f) / (size.height - handleH).coerceAtLeast(1f)).coerceIn(0f, 1f)
                            dragFrac = f
                            val idx = ((if (liveReversed) 1f - f else f) * (liveTotal - 1)).roundToInt().coerceIn(0, (liveTotal - 1).coerceAtLeast(0))
                            dragIndex = idx
                            scope.launch { jump(idx) }
                        }
                        move(down.position.y)
                        drag(down.id) { it.consume(); move(it.position.y) }
                        dragging = false
                    }
                },
        ) {
            Box(
                Modifier.align(edge).offset { IntOffset(0, y.roundToInt()) }.padding(horizontal = 6.dp)
                    .width(8.dp).height(52.dp).graphicsLayer { this.alpha = alpha }
                    .clip(KomaCorner(4.dp)).background(pal.tiles[0]),
            )
        }
        val text = if (dragging) label(dragIndex) else ""
        if (text.isNotBlank()) Box(
            Modifier.align(edge).offset { IntOffset(0, (y + handleH / 2f - with(density) { 18.dp.toPx() }).roundToInt()) }
                .padding(start = 44.dp, end = 44.dp).clip(KomaCorner(14.dp)).background(pal.tiles[0]).padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            BasicText(text, style = monoStyle(pal.ink, 12, bold = true), maxLines = 1, softWrap = false)
        }
    }
}
