package app.koma.launcher.ui

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.Blocking
import app.koma.launcher.data.CallPrefs
import app.koma.launcher.data.Ended
import app.koma.launcher.data.PhoneEdit

/*
 * The screen after a call has ended. It is the same layout in every call style (picture and name, then the six actions and Close);
 * each style only adds a touch of its own look to it. What it can do lives in one place, [EndedActions]. [CallScreen] calls
 * [CallEndedScreen] with the layout the person picked.
 */

/** The state and the actions behind every look of the ended-call screen. */
private class EndedActions(val ctx: Context, val ended: Ended?, val onLeave: () -> Unit) {
    val number = ended?.number.orEmpty()
    val has = number.isNotBlank()
    val canBlock = Blocking.available(ctx)
    var blocked by mutableStateOf(has && canBlock && Blocking.isBlocked(ctx, number))
    val known get() = ended?.known == true
    val title get() = ended?.title ?: ""
    /** The number under the name, unless the name already is the number. */
    val numberLine: String? get() = if (has && title != number) number else null
    val talked get() = (ended?.seconds ?: 0L) > 0L
    val status get() = if (talked) "TALKED FOR ${callClock(ended!!.seconds)}" else "NOT CONNECTED"

    fun callAgain() = PhoneLaunch.dial(ctx, number)
    fun more(): List<EndedAction> = listOf(
        EndedAction("vcam", "VIDEO", false, true) { PhoneEdit.video(ctx, number) },
        EndedAction("bubble", "MESSAGE", false, true) { PhoneEdit.message(ctx, number) },
        EndedAction("person", if (known) "CONTACT" else "ADD", false, true) {
            PhoneLaunch.open(ctx, if (known) "contacts" else "keypad", if (known) null else number)
            onLeave()
        },
        EndedAction("lock", if (blocked) "UNBLOCK" else "BLOCK", blocked, canBlock) {
            val ok = if (blocked) Blocking.unblockNumber(ctx, number) else Blocking.block(ctx, number)
            if (ok) blocked = !blocked
        },
        EndedAction("clock", "HISTORY", false, true) { PhoneLaunch.open(ctx, "recents"); onLeave() },
    )
}

private class EndedAction(val glyph: String, val label: String, val on: Boolean, val enabled: Boolean, val run: () -> Unit)

/** The colours every look draws with. */
private class EndedLook(val fg: Color, val accent: Color, val onAccent: Color)

/** The screen shown for a few seconds after a call, in the call screen's own [layout]. */
@Composable
internal fun CallEndedScreen(layout: String, ended: Ended?, onClose: () -> Unit, onLeave: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val cp = CallPrefs.of(ctx)
    val accent = pal.all.getOrNull(cp.accent) ?: pal.tiles[0]
    val fg = pal.onGround
    val act = remember(ended) { EndedActions(ctx, ended, onLeave) }
    Column(
        Modifier.fillMaxSize().background(pal.ground).then(
            // Quiet has the same soft glow in the corner as its call screen.
            if (layout != "quiet") Modifier else Modifier.drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(accent.copy(alpha = 0.22f), (pal.tiles.getOrNull(1) ?: accent).copy(alpha = 0.08f), Color.Transparent),
                        center = androidx.compose.ui.geometry.Offset(size.width * 0.3f, size.height * 0.3f), radius = size.width * 1.05f,
                    ),
                )
            },
        ).statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            if (ended != null) when (layout) {
                // Tiles: the contact sits on one soft tile.
                "tiles" -> Column(
                    Modifier.fillMaxWidth().clip(KomaCorner(28.dp)).background(fg.copy(alpha = 0.07f)).padding(vertical = 22.dp, horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { Who(act, fg, accent, 96, 32, chip = true) }
                // Orbit: a ring of ticks round the picture.
                "orbit" -> {
                    Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
                        OrbitTicks(60, accent.copy(alpha = 0.5f), fg.copy(alpha = 0.16f), Modifier.fillMaxSize(), 14.dp, 9.dp)
                        Avatar(act.title, act.ended?.photo, 84.dp, act.ended?.photoFull)
                    }
                    Spacer(Modifier.height(16.dp))
                    Who(act, fg, accent, 0, 32, chip = true)
                }
                // Quiet: a dot and the words, no chip. Split: bigger type and the colour on the status.
                "quiet" -> Who(act, fg, accent, 112, 34, chip = false)
                "split" -> Who(act, fg, accent, 112, 40, chip = false, accentStatus = true)
                else -> Who(act, fg, accent, 112, 34, chip = true)
            }
        }
        if (act.has) {
            val all = listOf(EndedAction("phone", "CALL AGAIN", true, true) { act.callAgain() }) + act.more()
            Column(Modifier.then(if (layout == "split") Modifier.bleed(20.dp) else Modifier), verticalArrangement = Arrangement.spacedBy(if (layout == "split") 2.dp else 10.dp)) {
                all.chunked(keyColumns(layout)).forEach { r ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(keyGap(layout))) {
                        r.forEach { a -> CallKey(layout, a.glyph, a.label, a.on, a.enabled, accent, pal.ink, fg, Modifier.weight(1f)) { a.run() } }
                        repeat(keyColumns(layout) - r.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
        if (layout == "split") SplitCell("DONE", "Close", fg.copy(alpha = 0.1f), fg, Modifier.fillMaxWidth().bleed(20.dp)) { onClose() }
        else Pill("CLOSE", fg.copy(alpha = 0.14f), fg, Modifier.fillMaxWidth(), height = 52) { onClose() }
    }
}

/** Who the call was with: status, picture (unless [pic] is 0), name, number and how long it lasted. */
@Composable
private fun Who(act: EndedActions, fg: Color, accent: Color, pic: Int, nameSize: Int, chip: Boolean, accentStatus: Boolean = false) {
    if (chip) Row(Modifier.clip(KomaPill).background(fg.copy(alpha = 0.1f)).padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(7.dp).clip(KomaCorner(3.dp)).background(fg.copy(alpha = 0.5f)))
        BasicText("CALL ENDED", style = monoStyle(fg.copy(alpha = 0.85f), 12, bold = true))
    } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(8.dp).clip(KomaCorner(3.dp)).background(if (accentStatus) accent else fg.copy(alpha = 0.5f)))
        BasicText("CALL ENDED", style = monoStyle(if (accentStatus) accent else fg.copy(alpha = 0.7f), 12, bold = true))
    }
    if (pic > 0) {
        Spacer(Modifier.height(18.dp))
        CallAvatar(act.title, act.ended?.photo, act.ended?.photoFull, pic.dp, accent, false)
    } else Spacer(Modifier.height(12.dp))
    BasicText(act.title, style = dispStyle(fg, nameSize).copy(textAlign = TextAlign.Center), maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
    act.numberLine?.let { BasicText(it, style = bodyStyle(fg.copy(alpha = 0.7f), 16), modifier = Modifier.padding(top = 6.dp)) }
    BasicText(act.status, style = monoStyle(fg.copy(alpha = 0.55f), 11, bold = true), modifier = Modifier.padding(top = 10.dp))
}
