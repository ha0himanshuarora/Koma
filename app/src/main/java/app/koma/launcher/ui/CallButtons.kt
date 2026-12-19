package app.koma.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.dp

/*
 * The action buttons of the call screen and of the screen after a call (mute, keypad, speaker, hold, call again, video, ...),
 * drawn in each call style's own way. [CallKey] picks the look from the layout; [keyColumns] says how many go in a row.
 */

/** How many action buttons sit in a row: Split uses two wide blocks, the others three. */
internal fun keyColumns(layout: String): Int = if (layout == "split") 2 else 3

/** How far apart the buttons of a row sit. */
internal fun keyGap(layout: String) = if (layout == "split") 2.dp else 10.dp

/** One action button in the look of [layout]. [on] is a switched-on state (muted, speaker on), shown in the accent colour. */
@Composable
internal fun CallKey(layout: String, glyph: String, label: String, on: Boolean, enabled: Boolean, accent: Color, onAccent: Color, fg: Color, mod: Modifier, onClick: () -> Unit) {
    val ink = if (on) onAccent else fg
    val dim = Modifier.graphicsLayer { alpha = if (enabled) 1f else 0.38f }
    when (layout) {
        // Quiet: soft and borderless, the switched-on one only tinted.
        "quiet" -> {
            val shape = KomaCorner(24.dp)
            val tint = if (on) accent else fg
            Column(
                mod.height(80.dp).then(dim).clip(shape).background(if (on) accent.copy(alpha = 0.2f).compositeOver(cardBg()) else fg.copy(alpha = 0.07f))
                    .clickable(enabled = enabled, onClick = onClick),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Glyph(glyph, tint, 26.dp, 2f)
                Spacer(Modifier.height(8.dp))
                BasicText(label, style = monoStyle(tint.copy(alpha = if (on) 1f else 0.7f), 9, bold = true), maxLines = 1)
            }
        }
        // Tiles: a solid tile with the glyph in one corner and the word in the other.
        "tiles" -> {
            val shape = KomaCorner(26.dp)
            Box(mod.height(84.dp).then(dim).clip(shape).background(if (on) accent else fg.copy(alpha = 0.1f)).clickable(enabled = enabled, onClick = onClick)) {
                Box(Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 14.dp)) { Glyph(glyph, ink, 24.dp, 2f) }
                BasicText(label, style = monoStyle(ink.copy(alpha = 0.8f), 10, bold = true), maxLines = 1, modifier = Modifier.align(Alignment.BottomStart).padding(start = 14.dp, bottom = 12.dp))
            }
        }
        // Split: flat blocks edge to edge like the timer's, a mono line over a big word, flush left.
        "split" -> SplitCell(subFor(label, on), label.lowercase().replaceFirstChar { it.uppercase() }, if (on) accent else fg.copy(alpha = 0.1f), ink, mod.then(dim), enabled, onClick)
        // Orbit: an outline that fills with the accent colour when on.
        "orbit" -> {
            Column(
                mod.height(84.dp).then(dim).clip(KomaPill).then(if (on) Modifier.background(accent) else Modifier.border(1.5.dp, fg.copy(alpha = 0.3f), KomaPill))
                    .clickable(enabled = enabled, onClick = onClick),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
            ) {
                Glyph(glyph, ink, 26.dp, 2f)
                Spacer(Modifier.height(8.dp))
                BasicText(label, style = monoStyle(ink.copy(alpha = 0.8f), 9, bold = true), maxLines = 1)
            }
        }
        else -> CallBtn(glyph, label, on, enabled, KomaCorner(26.dp), accent, onAccent, fg.copy(alpha = 0.14f), fg, mod, onClick)
    }
}

/** One flat block of the Split look: [sub] in mono over [title] in big type, flush left on a solid fill. */
@Composable
internal fun SplitCell(sub: String, title: String, fill: Color, ink: Color, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Column(
        modifier.height(86.dp).background(fill).clickable(enabled = enabled, onClick = onClick).padding(start = 18.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        BasicText(sub, style = monoStyle(ink.copy(alpha = 0.65f), 10, bold = true), maxLines = 1)
        BasicText(title, style = dispStyle(ink, 24), maxLines = 1)
    }
}

/** What each action does, as the small line over its name in the Split look. */
private fun subFor(label: String, on: Boolean): String = if (on && label != "CALL AGAIN") "ON" else when (label) {
    "MUTE", "MUTED" -> "MICROPHONE"
    "KEYPAD" -> "DIAL PAD"
    "SPEAKER", "BLUETOOTH" -> "AUDIO"
    "HOLD", "RESUME" -> "PAUSE THE CALL"
    "ADD CALL" -> "ANOTHER PERSON"
    "MERGE" -> "JOIN THE CALLS"
    "VIDEO", "VIDEO OFF" -> "CAMERA"
    "FLIP" -> "CAMERA"
    "CALL AGAIN" -> "REDIAL"
    "MESSAGE" -> "TEXT THEM"
    "CONTACT" -> "SAVED"
    "ADD" -> "SAVE NUMBER"
    "BLOCK" -> "STOP CALLS"
    "UNBLOCK" -> "ALLOW CALLS"
    "HISTORY" -> "PAST CALLS"
    else -> "TAP"
}

/** Lets a row or column run past the screen's side padding, so the Split blocks reach both edges. */
internal fun Modifier.bleed(h: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    val extra = (h * 2).roundToPx()
    val p = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + extra, maxWidth = constraints.maxWidth + extra))
    layout(constraints.maxWidth, p.height) { p.place(-h.roundToPx(), 0) }
}
