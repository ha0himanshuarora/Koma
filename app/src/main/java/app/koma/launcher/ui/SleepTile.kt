package app.koma.launcher.ui

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.koma.launcher.data.Ambient
import app.koma.launcher.data.ClockMath
import app.koma.launcher.data.Sleep
import app.koma.launcher.data.TimeFmt
import kotlinx.coroutines.delay
import java.time.ZonedDateTime

/** Text that shrinks to fit the width it is given, with a smaller [small] part after it (AM or PM). */
@Composable
private fun SlpFit(text: String, color: Color, maxSp: Int, modifier: Modifier = Modifier, small: String = "") {
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
        val eff = text.length.coerceAtLeast(1) + if (small.isEmpty()) 0f else (small.length + 1) * 0.45f
        val sp = minOf(maxSp.toFloat(), maxWidth.value / (eff * 0.7f)).coerceAtLeast(9f)
        val shown = if (small.isEmpty()) AnnotatedString(text) else buildAnnotatedString {
            append(text)
            withStyle(SpanStyle(fontSize = (sp * 0.4f).sp)) { append(" $small") }
        }
        BasicText(shown, style = display(sp.sp, color, (-0.03).em, 1f), maxLines = 1, softWrap = false, overflow = TextOverflow.Clip)
    }
}

@Composable
private fun SlpBtn(glyph: String, fg: Color, onFg: Color, size: Dp, filled: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.size(size).clip(KomaCorner(size * 0.34f)).background(fg).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Glyph(glyph, onFg.opaque(), size * 0.46f, 2f, filled = filled)
    }
}

@Composable
private fun SlpPill(text: String, fg: Color, onFg: Color, solid: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.clip(KomaCorner(12.dp)).background(if (solid) fg else fg.copy(alpha = 0.16f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { BasicText(text, style = label(if (solid) onFg.opaque() else fg, 10.sp, bold = true), maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp), softWrap = false, overflow = TextOverflow.Ellipsis) }
}

/**
 * Sleep on the home screen: when bedtime and wake-up are, what the next bedtime is, a sleep sound at one tap and the
 * button that starts bedtime mode. Tapping anywhere else opens the Sleep tab of the Clock.
 */
@Composable
fun SleepTile(state: HomeState, w: Int, h: Int, bg: Color, ink: Color) {
    val ctx = LocalContext.current
    val is24 = TimeFmt.is24()
    val now by produceState(ZonedDateTime.now()) {
        while (true) {
            value = ZonedDateTime.now()
            awaitVisible()
            delay(20_000L)
        }
    }
    val night = Sleep.bedtimeOn
    val fill = if (night) ink else bg
    val fg = if (night) bg else ink
    val playing = Ambient.playing >= 0
    val kind = if (playing) Ambient.playing else Sleep.sound
    val (bt, bs) = ClockMath.parts(Sleep.bed / 60, Sleep.bed % 60, is24)
    val (wt, ws) = ClockMath.parts(Sleep.wake / 60, Sleep.wake % 60, is24)
    val status = when {
        night -> "BEDTIME MODE"
        Sleep.on -> Sleep.nextBed(now)?.let { "BED IN " + ClockMath.until(now, it).uppercase() } ?: "PICK A DAY"
        else -> "SCHEDULE OFF"
    }
    fun start() {
        if (!Sleep.bedtimeOn) Sleep.startBedtime(ctx)
        state.openClock(5)
    }

    @Composable
    fun TimeBlock(caption: String, t: String, s: String, which: Int, modifier: Modifier) {
        Column(
            modifier.fillMaxHeight().clip(KomaCorner(14.dp)).background(fg.copy(alpha = 0.10f)).clickable { Sleep.editing = which }.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            BasicText(caption, style = label(fg.copy(alpha = 0.7f), 9.sp, bold = true), maxLines = 1, softWrap = false)
            SlpFit(t, fg, if (h >= 3) 44 else 28, Modifier.fillMaxWidth(), small = s)
        }
    }

    Box(Modifier.fillMaxSize().clip(TileShape).background(fill).padding(14.dp)) {
        when {
            w == 1 -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                Glyph("moon", fg, 18.dp, 2f)
                Column(Modifier.clickable { Sleep.editing = 2 }) {
                    SlpFit(wt, fg, 22, Modifier.fillMaxWidth())
                    if (ws.isNotEmpty()) BasicText(ws, style = label(fg.copy(alpha = 0.7f), 9.sp, bold = true))
                }
            }
            h == 1 && w >= 4 -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                // A full-width strip: bedtime and wake-up side by side, then the buttons.
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText(status, style = label(fg, 10.sp, bold = true), maxLines = 1, softWrap = false)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        SlpFit(bt, fg, 26, Modifier.weight(1f).clickable { Sleep.editing = 1 }, small = bs)
                        BasicText("TO", style = label(fg.copy(alpha = 0.6f), 9.sp, bold = true))
                        SlpFit(wt, fg, 26, Modifier.weight(1f).clickable { Sleep.editing = 2 }, small = ws)
                    }
                }
                SlpPill(if (night) "OPEN" else "START", fg, fill, true, Modifier.size(width = 78.dp, height = 34.dp)) { start() }
                SlpBtn(if (playing) "pause" else soundGlyph(kind), fg, fill, 34.dp) { toggleSound(kind) }
            }
            h == 1 -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).clickable { Sleep.editing = 2 }, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    BasicText(if (w >= 4) "$status / WAKE UP" else status, style = label(fg, 10.sp, bold = true), maxLines = 1, softWrap = false)
                    SlpFit(wt, fg, 30, Modifier.fillMaxWidth(), small = ws)
                }
                if (w >= 4) SlpPill(if (night) "OPEN" else "START", fg, fill, true, Modifier.height(34.dp).size(width = 78.dp, height = 34.dp)) { start() }
                SlpBtn(if (playing) "pause" else soundGlyph(kind), fg, fill, 34.dp) { toggleSound(kind) }
            }
            else -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    BasicText("SLEEP", style = label(fg, 10.sp, bold = true))
                    Box(Modifier.clip(KomaCorner(8.dp)).background(fg.copy(alpha = 0.14f)).padding(horizontal = 8.dp, vertical = 4.dp)) {
                        BasicText(status, style = label(fg, 9.sp, bold = true), maxLines = 1, softWrap = false)
                    }
                }
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TimeBlock("BEDTIME", bt, bs, 1, Modifier.weight(1f))
                    TimeBlock("WAKE UP", wt, ws, 2, Modifier.weight(1f))
                }
                if (h >= 3) {
                    val len = Sleep.sleepMinutes()
                    BasicText("${len / 60}H ${len % 60}M OF SLEEP", style = label(fg.copy(alpha = 0.7f), 10.sp, bold = true), maxLines = 1, softWrap = false)
                    Row(Modifier.fillMaxWidth().height(if (h >= 4) 44.dp else 34.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Ambient.sleepKinds.forEach { k ->
                            val on = Ambient.playing == k
                            Box(
                                Modifier.weight(1f).fillMaxHeight().clip(KomaCorner(12.dp)).background(if (on) fg else fg.copy(alpha = 0.14f)).clickable { toggleSound(k) },
                                contentAlignment = Alignment.Center,
                            ) { Glyph(soundGlyph(k), if (on) fill.opaque() else fg, 16.dp, 2f) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().height(34.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (h < 3) SlpPill(if (playing) "STOP ${Ambient.names[kind]}" else Ambient.names[kind], fg, fill, false, Modifier.weight(1f).fillMaxHeight()) { toggleSound(kind) }
                    SlpPill(if (night) "OPEN BEDTIME MODE" else "START BEDTIME", fg, fill, true, Modifier.weight(1f).fillMaxHeight()) { start() }
                }
            }
        }
    }
}
