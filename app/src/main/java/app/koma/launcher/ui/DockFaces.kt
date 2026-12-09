package app.koma.launcher.ui

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.koma.launcher.data.Device
import app.koma.launcher.data.Kind
import app.koma.launcher.data.Tile
import kotlinx.coroutines.delay

/** The components a dock button can hold besides an app. Each has a face of its own, drawn for a 56dp button. */
internal val dockKinds = listOf(
    Kind.SEARCH, Kind.WEATHER, Kind.MUSIC, Kind.TOGGLE, Kind.TIMER, Kind.STOPWATCH, Kind.FOCUS, Kind.CALC, Kind.KAPPS, Kind.ALARMS,
)

private fun mmss(ms: Long): String {
    val s = (ms / 1000L).coerceAtLeast(0L)
    return if (s >= 3600) "%d:%02d".format(s / 3600, s % 3600 / 60) else "%d:%02d".format(s / 60, s % 60)
}

/**
 * A dock button for a component: one glyph, lit when the thing is on, with a few characters of live information under it
 * (the stopwatch's time, the timer's time left, the focus minutes left, the temperature). It does its own tap, and hold always
 * changes the button, so no component can ever trap it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DockFace(state: HomeState, ctx: Context, tile: Tile, fill: Color, ink: Color, onChange: () -> Unit) {
    val kind = tile.kind
    val sw = tile.arg.ifEmpty { "torch" }
    val torch = if (kind == Kind.TOGGLE && sw == "torch") rememberTorch(ctx).value else false
    // One slow tick for the parts that show a running time.
    val now by produceState(System.currentTimeMillis(), kind, sw) {
        while (kind == Kind.STOPWATCH || kind == Kind.TIMER || kind == Kind.FOCUS || (kind == Kind.TOGGLE && (sw == "wifi" || sw == "dnd"))) {
            awaitVisible()
            value = System.currentTimeMillis()
            delay(if (kind == Kind.STOPWATCH) 250L else 1000L)
        }
    }
    val wifi = kind == Kind.TOGGLE && sw == "wifi" && now > 0 && Device.wifiOn(ctx)
    val dnd = kind == Kind.TOGGLE && sw == "dnd" && now > 0 && try { Device.dndOn(ctx) } catch (e: Exception) { false }

    var glyph = kindGlyph(kind)
    var lit = false
    var text = ""
    when (kind) {
        Kind.TOGGLE -> when (sw) {
            "wifi" -> { glyph = "wifi"; lit = wifi }
            "bt" -> glyph = "bt"
            "dnd" -> { glyph = "moon"; lit = dnd }
            else -> { glyph = "torch"; lit = torch }
        }
        Kind.STOPWATCH -> {
            glyph = "timer"
            lit = Stopwatch.running.value
            // Reading [now] is what redraws this every tick while it runs.
            val e = if (now >= 0L) Stopwatch.elapsed() else 0L
            if (lit || e > 0L) text = mmss(e)
        }
        Kind.TIMER -> {
            glyph = "hourglass"
            val end = state.prefs.timerEnd
            if (end > now) { lit = true; text = mmss(end - now) } else if (state.prefs.timerLeft > 0L) text = mmss(state.prefs.timerLeft)
        }
        Kind.FOCUS -> {
            glyph = "lock"
            state.focusActive?.let { lit = true; text = "${((it.until - now + 59_999L) / 60_000L).coerceAtLeast(1L)}m" }
        }
        Kind.WEATHER -> text = state.cachedWeather()?.let { "${it.temp}°" } ?: "--°"
        Kind.MUSIC -> {
            val playing = state.media.now?.playing == true
            glyph = if (playing) "pause" else "play"
            lit = playing
        }
        Kind.ALARMS -> glyph = "alarm"
        else -> Unit
    }
    val tap: () -> Unit = {
        when (kind) {
            Kind.STOPWATCH -> Stopwatch.toggle()
            Kind.MUSIC -> if (state.media.hasAccess) state.media.toggle() else onTileClick(state, ctx, tile)
            Kind.TOGGLE -> when (sw) {
                "wifi" -> Device.openSettings(ctx, if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIFI_SETTINGS)
                "bt" -> Device.openSettings(ctx, Settings.ACTION_BLUETOOTH_SETTINGS)
                "dnd" -> Device.setDnd(ctx, !dnd)
                else -> setTorch(ctx, !torch)
            }
            else -> onTileClick(state, ctx, tile)
        }
    }
    val fg = if (lit) fill.opaque() else ink
    Box(
        Modifier.fillMaxSize().combinedClickable(onClick = tap, onLongClick = onChange),
        contentAlignment = Alignment.Center,
    ) {
        if (lit) Box(Modifier.fillMaxSize().padding(5.dp).clip(RoundedCornerShape(16.dp)).background(ink))
        if (kind == Kind.WEATHER) BasicText(text, style = display(21.sp, fg, (-0.03).em, 1f), maxLines = 1)
        else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
            Glyph(glyph, fg, if (text.isEmpty()) 24.dp else 20.dp, 2.2f)
            if (text.isNotEmpty()) BasicText(text, style = label(fg, 9.sp, bold = true).copy(letterSpacing = 0.04.em), maxLines = 1)
        }
    }
}
