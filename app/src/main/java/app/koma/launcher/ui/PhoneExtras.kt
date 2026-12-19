package app.koma.launcher.ui

import android.media.MediaPlayer
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.Blocking
import app.koma.launcher.data.CallEntry
import app.koma.launcher.data.Contact
import app.koma.launcher.data.PhoneBook
import app.koma.launcher.data.PhoneData
import app.koma.launcher.data.PhoneLogic
import app.koma.launcher.data.PhoneRole
import app.koma.launcher.data.TimeFmt
import app.koma.launcher.data.Voicemail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val Red = Color(0xFFE5484D)

internal fun stamp(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM  ·  " + TimeFmt.pattern()))

/** Asks the system to make Koma the Phone app (or another role, through [intent]); [onDone] runs when the question is answered, either way. */
@Composable
fun rememberRoleRequest(what: String = "Phone app", intent: (android.content.Context) -> android.content.Intent? = PhoneRole::requestIntent, onDone: () -> Unit): () -> Unit {
    val ctx = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { onDone() }
    return {
        val i = intent(ctx)
        val fail = { Toast.makeText(ctx, "This phone cannot change its $what from here", Toast.LENGTH_SHORT).show() }
        if (i == null) fail() else try { launcher.launch(i) } catch (e: Exception) { fail() }
    }
}

/** A card asking to make Koma the Phone app, shown wherever a feature needs it. */
@Composable
fun RoleCard(pal: Palette, text: String, onSetUp: () -> Unit, onClose: (() -> Unit)? = null, title: String = "MAKE KOMA YOUR PHONE APP") {
    Row(
        Modifier.fillMaxWidth().clip(KomaCorner(20.dp)).background(pal.tiles[0]).padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(title, style = monoStyle(pal.ink, 10, bold = true))
            BasicText(text, style = bodyStyle(pal.ink.copy(alpha = 0.8f), 13))
        }
        Spacer(Modifier.width(8.dp))
        Pill("SET UP", pal.ink, pal.tiles[0], height = 34) { onSetUp() }
        if (onClose != null) Box(Modifier.clip(KomaPill).clickable { onClose() }.padding(8.dp)) { Glyph("close", pal.ink.copy(alpha = 0.7f), 18.dp, 2f) }
    }
}

@Composable
private fun StatRow(label: String, value: String, pal: Palette) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        BasicText(label, style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true), modifier = Modifier.weight(1f))
        BasicText(value, style = bodyStyle(pal.onGround, 14, medium = true))
    }
}

/** What Koma knows about a number: where it is from, how often it called, and what to do about it. */
@Composable
fun CallerSheet(state: HomeState, number: String, entries: List<CallEntry>, onDismiss: () -> Unit, onCall: () -> Unit, onText: () -> Unit, onAdd: () -> Unit, onBlockChanged: () -> Unit = {}) {
    val pal = state.palette
    val ctx = LocalContext.current
    val s = remember(entries) { PhoneLogic.stats(entries) }
    val region = remember(number) { PhoneLogic.region(number) }
    val spam = PhoneLogic.looksSpammy(s, known = false)
    val canBlock = remember { Blocking.available(ctx) }
    var blocked by remember(number) { mutableStateOf(canBlock && Blocking.isBlocked(ctx, number)) }
    Sheet(onDismiss) {
        BasicText(number, style = dispStyle(pal.onGround, 28), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            BasicText((region ?: "UNKNOWN PLACE").uppercase(), style = monoStyle(pal.onGround.copy(alpha = 0.6f), 10, bold = true))
            if (spam) Box(Modifier.clip(KomaCorner(8.dp)).background(Red).padding(horizontal = 8.dp, vertical = 4.dp)) { BasicText("LIKELY SPAM", style = monoStyle(Color.White, 9, bold = true)) }
        }
        Column(Modifier.fillMaxWidth().clip(KomaCorner(16.dp)).background(surfaceColor(0.08f)).padding(horizontal = 14.dp, vertical = 10.dp)) {
            if (s.total == 0) BasicText("No calls with this number yet", style = bodyStyle(pal.onGround.copy(alpha = 0.7f), 14))
            else {
                StatRow("CALLS", s.total.toString(), pal)
                StatRow("ANSWERED", (s.answered + s.outgoing).toString(), pal)
                StatRow("MISSED", s.missed.toString(), pal)
                if (s.declined > 0) StatRow("DECLINED", s.declined.toString(), pal)
                if (s.talkSeconds > 0) StatRow("TALK TIME", PhoneData.duration(s.talkSeconds), pal)
                StatRow("LAST CALL", stamp(s.last), pal)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("CALL", pal.tiles[0], pal.ink, Modifier.weight(1f), height = 46) { onCall() }
            Pill("TEXT", surfaceColor(0.14f), pal.onGround, Modifier.weight(1f), height = 46) { onText() }
            Pill("ADD", surfaceColor(0.14f), pal.onGround, Modifier.weight(1f), height = 46) { onAdd() }
        }
        if (canBlock) Pill(if (blocked) "UNBLOCK THIS NUMBER" else "BLOCK THIS NUMBER", if (blocked) surfaceColor(0.14f) else Red, if (blocked) pal.onGround else Color.White, Modifier.fillMaxWidth(), height = 46) {
            val ok = if (blocked) Blocking.unblockNumber(ctx, number) else Blocking.block(ctx, number)
            if (ok) { blocked = !blocked; onBlockChanged() } else Toast.makeText(ctx, "Could not change the block list", Toast.LENGTH_SHORT).show()
        }
        else BasicText("Make Koma your Phone app to block numbers.", style = bodyStyle(pal.onGround.copy(alpha = 0.6f), 13))
    }
}

/** The calls with one contact: how many, how long, and the latest few. */
@Composable
fun CallHistory(entries: List<CallEntry>, pal: Palette, onClear: (() -> Unit)? = null) {
    if (entries.isEmpty()) return
    val s = remember(entries) { PhoneLogic.stats(entries) }
    Group("CALL HISTORY") {
        ListRow(
            "${s.total} call${if (s.total == 1) "" else "s"}",
            buildString {
                if (s.talkSeconds > 0) append("${PhoneData.duration(s.talkSeconds)} talking")
                if (s.missed > 0) { if (isNotEmpty()) append(" · "); append("${s.missed} missed") }
                if (isEmpty()) append("Last ${stamp(s.last)}")
            },
            "clock", pal.tiles[3 % pal.tiles.size],
        )
        entries.take(8).forEach { e ->
            ListRow(
                PhoneData.typeLabel(e.type, e.video, e.seconds),
                stamp(e.date) + if (e.seconds > 0 && (e.type == PhoneData.INCOMING || e.type == PhoneData.OUTGOING)) "  ·  ${PhoneData.duration(e.seconds)}" else "",
                leading = { CallTypeTile(e.type, e.video, e.seconds, pal.tiles[(e.type) % pal.tiles.size], pal.ink) },
            )
        }
        if (onClear != null) ListRow("Delete call history", "Also removes these calls from the phone's log", "trash", pal.tiles[4 % pal.tiles.size], onClick = onClear)
    }
}

/** Numbers that cannot reach this phone, and the automatic rules for calls that hide or are not in the contacts. */
@Composable
fun BlockedPage(state: HomeState, onBack: () -> Unit) {
    val pal = state.palette
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var number by remember { mutableStateOf("") }
    val available = remember(tick) { Blocking.available(ctx) }
    val list by produceState(emptyList<Blocking.Blocked>(), tick) { value = withContext(Dispatchers.IO) { Blocking.list(ctx) } }
    val request = rememberRoleRequest { tick++ }
    AppPage(title = "Blocked numbers", sub = "", onBack = onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!available) RoleCard(pal, "Blocking works only for the phone's Phone app.", request)
            Group("BLOCK A NUMBER") {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Field(number, { number = it }, "Phone number", Modifier.weight(1f), keyboard = KeyboardType.Phone)
                    Spacer(Modifier.width(8.dp))
                    Pill("BLOCK", Red, Color.White, height = 34) {
                        if (number.isBlank()) return@Pill
                        if (!available) Toast.makeText(ctx, "Make Koma your Phone app first", Toast.LENGTH_SHORT).show()
                        else if (Blocking.block(ctx, number)) { number = ""; tick++ } else Toast.makeText(ctx, "Could not block that number", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            Group("AUTOMATIC") {
                SwitchRow("Hidden numbers", "Decline calls that hide their number", state.prefs.callBlockPrivate) { state.prefs.callBlockPrivate = it }
                SwitchRow("Spam calls", "Decline calls your network marks as spam, such as \"Spam Alert\"", state.prefs.callBlockSpam) { state.prefs.callBlockSpam = it }
                SwitchRow("Numbers not in contacts", "Decline calls from anyone you have not saved", state.prefs.callBlockUnknown) { state.prefs.callBlockUnknown = it }
            }
            Group("BLOCKED") {
                if (list.isEmpty()) BasicText("Nothing blocked", style = bodyStyle(pal.onGround.copy(alpha = 0.6f), 14), modifier = Modifier.padding(14.dp))
                list.forEach { b ->
                    ListRow(b.number, PhoneLogic.region(b.number).orEmpty(), "lock", pal.tiles[1 % pal.tiles.size],
                        trailing = { Pill("UNBLOCK", surfaceColor(0.14f), pal.onGround, height = 32) { if (Blocking.unblock(ctx, b.id)) tick++ } })
                }
            }
        }
    }
}

/** Voicemail: a button that rings the mailbox, and the recorded messages where the carrier sends them to the phone. */
@Composable
fun VoicemailPage(state: HomeState, book: PhoneBook?, onBack: () -> Unit) {
    val pal = state.palette
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val msgs by produceState<List<Voicemail.Message>?>(emptyList(), tick) { value = withContext(Dispatchers.IO) { Voicemail.list(ctx) } }
    var playing by remember { mutableStateOf<Long?>(null) }
    val player = remember { arrayOfNulls<MediaPlayer>(1) }
    fun stop() { try { player[0]?.release() } catch (e: Exception) { }; player[0] = null; playing = null }
    DisposableEffect(Unit) { onDispose { try { player[0]?.release() } catch (e: Exception) { } } }
    AppPage(title = "Voicemail", sub = "", onBack = { stop(); onBack() }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Group { ListRow("Call voicemail", "Ring your mailbox", "phone", pal.tiles[0], onClick = { Voicemail.call(ctx) }) }
            val list = msgs
            if (list == null) BasicText("Recorded messages are not available on this phone or network. Use Call voicemail to listen.", style = bodyStyle(pal.onGround.copy(alpha = 0.6f), 13), modifier = Modifier.padding(horizontal = 6.dp))
            else if (list.isEmpty()) BasicText("NO RECORDED MESSAGES", style = monoStyle(pal.onGround.copy(alpha = 0.5f), 10, bold = true), modifier = Modifier.padding(start = 6.dp, top = 8.dp))
            else Group("MESSAGES") {
                list.forEach { m ->
                    val who = book?.find(m.number)?.name ?: m.number.ifBlank { "Unknown caller" }
                    ListRow(who, stamp(m.date) + if (m.seconds > 0) "  ·  ${PhoneData.duration(m.seconds)}" else "", "mic", pal.tiles[2 % pal.tiles.size],
                        trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Pill(if (playing == m.id) "STOP" else "PLAY", pal.tiles[0], pal.ink, height = 32) {
                                    if (playing == m.id) stop()
                                    else {
                                        stop()
                                        try {
                                            val mp = MediaPlayer()
                                            mp.setDataSource(ctx, m.uri)
                                            mp.setOnPreparedListener { it.start() }
                                            mp.setOnCompletionListener { stop() }
                                            mp.prepareAsync()
                                            player[0] = mp
                                            playing = m.id
                                            Voicemail.markRead(ctx, m)
                                        } catch (e: Exception) {
                                            Toast.makeText(ctx, "Could not play this message", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                                Pill("DELETE", surfaceColor(0.14f), pal.onGround, height = 32) { state.confirm("Delete this voicemail?", "It is removed from this phone and cannot be brought back.") { if (playing == m.id) stop(); if (Voicemail.delete(ctx, m)) tick++ } }
                            }
                        })
                }
            }
        }
    }
}

/** Picks a contact to add a number to. */
@Composable
fun ContactPicker(state: HomeState, book: PhoneBook, onDismiss: () -> Unit, onPick: (Contact) -> Unit) {
    val pal = state.palette
    var q by remember { mutableStateOf("") }
    val shown = remember(book, q) { book.contacts.filter { q.isBlank() || it.name.contains(q.trim(), ignoreCase = true) }.take(40) }
    Sheet(onDismiss) {
        Row(Modifier.fillMaxWidth().clip(KomaPill).background(surfaceColor(0.1f)).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph("search", pal.onGround.copy(alpha = 0.55f), 20.dp, 1.8f)
            Spacer(Modifier.width(10.dp))
            Field(q, { q = it }, "Search contacts", Modifier.weight(1f))
        }
        shown.forEach { c ->
            Row(Modifier.fillMaxWidth().clip(KomaCorner(16.dp)).clickable { onPick(c) }.padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(c.name, c.photo, 40.dp, c.photoFull)
                Spacer(Modifier.width(12.dp))
                BasicText(c.name, style = bodyStyle(pal.onGround, 16, medium = true), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (shown.isEmpty()) BasicText("No contact matches", style = bodyStyle(pal.onGround.copy(alpha = 0.6f), 14))
    }
}
