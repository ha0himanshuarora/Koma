package app.koma.launcher.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.CallMeta

/*
 * The incoming-call screen in the look of each style's alarm and timer ring screen: Quiet, Tiles and Orbit (Split is built the same way in
 * [CallScreen]; Classic keeps its own). Everything the screens share (waiting-call rows, answer without video, recording) comes in as [extras].
 */

private val Reject = Color(0xFFE5484D)

/** The caller's name, number and region as the screen's lines. */
private fun callerNote(m: CallMeta?): String = when {
    m == null -> ""
    m.known -> "In your contacts"
    m.hidden -> "Hidden number"
    m.stats == null -> "Checking history…"
    m.stats.total == 0 -> "Not in contacts"
    else -> "Not in contacts · ${m.stats.total} earlier" + if (m.stats.missed + m.stats.declined > 0) " · ${m.stats.missed + m.stats.declined} missed" else ""
}

@Composable
private fun timeNow(): String = android.text.format.DateFormat.getTimeFormat(LocalContext.current).format(java.util.Date()).uppercase()

/** Quiet: left-aligned name over a soft glow; Decline and a quick message as two blocks, then a slider to answer. */
@Composable
internal fun IncomingQuiet(
    m: CallMeta?, stateText: String, video: Boolean, accent: Color, infoCard: Boolean,
    extras: @Composable ColumnScope.(Boolean) -> Unit, onMessage: () -> Unit, onDecline: () -> Unit, onAnswer: () -> Unit,
) {
    val pal = LocalPalette.current
    val dim = pal.onGround.copy(alpha = 0.6f)
    val shape = KomaCorner(22.dp)
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 26.dp, vertical = 18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(8.dp).clip(KomaPill).background(accent))
            BasicText(stateText, style = monoStyle(dim, 12, bold = true))
        }
        Column(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.Center) {
            val title = m?.title ?: "…"
            val size = if (' ' in title) 54 else (54 - (title.length - 8).coerceAtLeast(0) * 3).coerceIn(32, 54)
            BasicText(title, style = dispStyle(pal.onGround, size, -0.04f).copy(textAlign = TextAlign.Start), maxLines = 3, softWrap = ' ' in title, overflow = TextOverflow.Ellipsis)
            numberLine(m)?.let { BasicText(it, style = bodyStyle(dim, 16), modifier = Modifier.padding(top = 8.dp)) }
            if (m?.region != null) BasicText(m.region.uppercase(), style = monoStyle(dim, 10, bold = true), modifier = Modifier.padding(top = 8.dp))
            if (infoCard && m != null && !m.known && !m.hidden) InfoCard(m, pal.onGround)
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { extras(false) }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().height(88.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(
                Modifier.weight(1.25f).fillMaxSize().clip(shape).background(Reject).clickable(onClick = onDecline).padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                BasicText("NOT NOW", style = monoStyle(pal.ink.copy(alpha = 0.65f), 10, bold = true))
                BasicText("Decline", style = dispStyle(pal.ink, 28), maxLines = 1)
            }
            Column(
                Modifier.weight(1f).fillMaxSize().clip(shape).background(cardBg()).clickable(onClick = onMessage).padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                BasicText("QUICK REPLY", style = monoStyle(dim, 10, bold = true), maxLines = 1)
                BasicText("Message", style = dispStyle(pal.onGround, 24, -0.03f), maxLines = 1)
            }
        }
        Spacer(Modifier.height(12.dp))
        SlideTrack(if (video) "SLIDE TO ANSWER VIDEO" else "SLIDE TO ANSWER", if (video) "vcam" else "phone", reverse = false, knobBg = pal.onGround, knobInk = pal.ground, onDone = onAnswer)
    }
}

/** Tiles: a header, one big tile in the accent colour with the caller on it, two tiles beneath, and an outlined Answer. */
@Composable
internal fun IncomingTiles(
    m: CallMeta?, stateText: String, video: Boolean, accent: Color, blur: ImageBitmap?,
    extras: @Composable ColumnScope.(Boolean) -> Unit, onDecline: () -> Unit, onAnswer: () -> Unit,
) {
    val pal = LocalPalette.current
    val dim = pal.onGround.copy(alpha = 0.6f)
    val big = KomaCorner(26.dp)
    val ink = if (blur != null) Color.White else pal.ink
    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText(stateText, style = monoStyle(pal.onGround, 12, bold = true))
            Spacer(Modifier.weight(1f))
            BasicText(timeNow(), style = monoStyle(dim, 11, bold = true))
        }
        Box(Modifier.fillMaxWidth().weight(1f).clip(big).background(accent)) {
            if (blur != null) {
                Image(blur, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)))
            }
            Box(Modifier.padding(22.dp)) { Glyph(if (video) "vcam" else "phone", ink, 38.dp, 2.2f) }
            Column(Modifier.align(Alignment.BottomStart).padding(start = 22.dp, end = 22.dp, bottom = 26.dp)) {
                val title = m?.title ?: "…"
                val size = if (' ' in title) 46 else (46 - (title.length - 8).coerceAtLeast(0) * 3).coerceIn(30, 46)
                BasicText(title, style = dispStyle(ink, size, -0.04f).copy(textAlign = TextAlign.Start), maxLines = 2, softWrap = ' ' in title, overflow = TextOverflow.Ellipsis)
                numberLine(m)?.let { BasicText(it, style = bodyStyle(ink.copy(alpha = 0.8f), 15), modifier = Modifier.padding(top = 4.dp)) }
                if (m?.region != null) BasicText(m.region.uppercase(), style = monoStyle(ink.copy(alpha = 0.65f), 10, bold = true), modifier = Modifier.padding(top = 6.dp))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { extras(true) }
        Row(Modifier.fillMaxWidth().height(120.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f).fillMaxSize().clip(big).background(pal.onGround).padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                BasicText("CALLER", style = monoStyle(pal.ground.copy(alpha = 0.65f), 11, bold = true))
                BasicText(callerNote(m), style = bodyStyle(pal.ground, 16, medium = true), maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Column(Modifier.weight(1f).fillMaxSize().clip(big).background(Reject).clickable(onClick = onDecline).padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                BasicText("TAP TO REJECT", style = monoStyle(pal.ink.copy(alpha = 0.65f), 11, bold = true), maxLines = 2)
                BasicText("Decline", style = dispStyle(pal.ink, 26), maxLines = 1)
            }
        }
        OutlineAction(if (video) "Answer video" else "Answer", big, 84.dp, 28, pal.onGround, pal.onGround, if (video) "vcam" else "phone", pal.ground) { onAnswer() }
    }
}

/** Orbit: a ring of sixty ticks sweeping round the caller's picture, the name beneath it, and Decline and Answer as two pills. */
@Composable
internal fun IncomingOrbit(
    m: CallMeta?, stateText: String, video: Boolean, accent: Color, infoCard: Boolean,
    extras: @Composable ColumnScope.(Boolean) -> Unit, onDecline: () -> Unit, onAnswer: () -> Unit,
) {
    val pal = LocalPalette.current
    val dim = pal.onGround.copy(alpha = 0.6f)
    val sweep by rememberInfiniteTransition(label = "incoming").animateFloat(0f, 60f, infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "sweep")
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BasicText(stateText, style = monoStyle(accent, 12, bold = true))
            Spacer(Modifier.weight(1f))
            BasicText(timeNow(), style = monoStyle(dim, 11, bold = true))
        }
        Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(250.dp), contentAlignment = Alignment.Center) {
                OrbitTicks(sweep.toInt() + 1, accent, pal.onGround.copy(alpha = 0.16f), Modifier.fillMaxSize(), 18.dp, 12.dp)
                Avatar(m?.title ?: "", m?.photo, 104.dp, m?.photoFull)
            }
            Spacer(Modifier.height(22.dp))
            val title = m?.title ?: "…"
            val size = if (' ' in title) 30 else (30 - (title.length - 12).coerceAtLeast(0)).coerceIn(22, 30)
            BasicText(title, style = dispStyle(pal.onGround, size).copy(textAlign = TextAlign.Center), maxLines = 2, softWrap = ' ' in title, overflow = TextOverflow.Ellipsis)
            numberLine(m)?.let { BasicText(it, style = bodyStyle(dim, 15), modifier = Modifier.padding(top = 4.dp)) }
            if (infoCard && m != null && !m.known && !m.hidden) InfoCard(m, pal.onGround)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { extras(true) }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().height(68.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlineAction("Decline", KomaPill, 68.dp, 20, Reject, modifier = Modifier.weight(1f)) { onDecline() }
            Column(
                Modifier.weight(1f).fillMaxSize().clip(KomaPill).background(accent).clickable(onClick = onAnswer),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                BasicText("Answer", style = dispStyle(pal.ink, 20), maxLines = 1)
                BasicText(if (video) "VIDEO" else "PICK UP", style = monoStyle(pal.ink.copy(alpha = 0.65f), 10, bold = true), maxLines = 1)
            }
        }
    }
}
