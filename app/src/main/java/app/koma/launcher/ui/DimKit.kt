package app.koma.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp

/*
 * The dim page: pure black, thin outlines, block digits, nudged a little every minute so no pixel stays lit on an OLED screen.
 * Focus and Bedtime mode both show it, so what they share lives here and only their cards differ.
 */

/** The three greys everything on a dim page is drawn in. */
internal object DimInk {
    val line = Color.White.copy(alpha = 0.18f)
    val digit = Color.White.copy(alpha = 0.34f)
    val faint = Color.White.copy(alpha = 0.22f)

    /** An outlined card. */
    fun Modifier.card() = this.clip(Big).border(1.5.dp, line, Big)
}

/** True while someone has touched the dim page in the last half minute, and the always-on display has not woken it since. */
internal fun awakeNow(lastTouch: Long) = System.currentTimeMillis() - lastTouch <= 30_000L && lastTouch >= Aod.wokeAt

/**
 * The page itself. It fills the whole window, behind the camera cutout too, drops the screen to its dimmest, and reports every touch
 * to [onTouch] without taking it. [keepOn] stops the screen switching itself off (bedtime mode); [awake] hides the "touch to wake" line.
 */
@Composable
internal fun DimPage(drift: Int, awake: Boolean, keepOn: Boolean, onTouch: () -> Unit, centered: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val ctx = LocalContext.current
    val view = LocalView.current
    DisposableEffect(keepOn) {
        val act = ctx.activity()
        val old = act?.window?.attributes?.screenBrightness ?: -1f
        if (keepOn) view.keepScreenOn = true
        if (act != null) act.window.attributes = act.window.attributes.also { it.screenBrightness = 0.04f }
        onDispose {
            if (keepOn) view.keepScreenOn = false
            if (act != null) act.window.attributes = act.window.attributes.also { it.screenBrightness = old }
        }
    }
    Column(
        Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(PointerEventPass.Initial)
                        onTouch()
                    }
                }
            }
            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (centered) Spacer(Modifier.weight(1f))
        Column(Modifier.fillMaxWidth().offset(x = drift.dp, y = drift.dp).padding(top = if (centered) 0.dp else 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        Spacer(Modifier.weight(1f))
        if (!awake) BasicText("TOUCH TO WAKE", style = monoStyle(DimInk.faint.copy(alpha = 0.12f), 10), modifier = Modifier.padding(bottom = 24.dp))
    }
}

/** The big card at the top: a caption, the time as block digits, and forty segments for how far along it is. */
@Composable
internal fun DimClockCard(caption: String, suffix: String, time: String, frac: Float) {
    with(DimInk) {
        Box(Modifier.fillMaxWidth().height(200.dp).card()) {
            BasicText(caption, style = monoStyle(faint, 10), modifier = Modifier.align(Alignment.TopStart).padding(start = 24.dp, top = 20.dp))
            if (suffix.isNotEmpty()) BasicText(suffix, style = monoStyle(faint, 12, bold = true), modifier = Modifier.align(Alignment.TopEnd).padding(end = 24.dp, top = 20.dp))
            BlockText(time, digit, Modifier.fillMaxSize().padding(start = 30.dp, end = 30.dp, top = 52.dp, bottom = 44.dp), colon = digit.copy(alpha = 0.6f))
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp).height(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                for (i in 0 until 40) Box(Modifier.weight(1f).fillMaxHeight().background(if (i < (frac * 40).toInt()) digit else faint.copy(alpha = 0.12f)))
            }
        }
    }
}
