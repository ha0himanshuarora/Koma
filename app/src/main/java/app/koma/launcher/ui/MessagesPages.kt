package app.koma.launcher.ui

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.Blocking
import app.koma.launcher.data.SmsLogic
import app.koma.launcher.data.SmsMeta
import app.koma.launcher.data.SmsMsg
import app.koma.launcher.data.SmsRole
import app.koma.launcher.data.SmsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun listStamp(ms: Long) = SmsLogic.listTime(ms)

/** A message found by key, with who it is with. */
private class Found(val m: SmsMsg, val title: String)

@Composable
internal fun StarredPage(state: HomeState, ms: MessagesState) {
    val pal = state.palette
    val ctx = LocalContext.current
    val keys = remember(ms.rev) { SmsMeta.starred(ctx) }
    val list by produceState(emptyList<Found>(), keys) {
        value = withContext(Dispatchers.IO) {
            keys.mapNotNull { k -> SmsStore.find(ctx, k)?.let { Found(it, SmsStore.nameOf(ctx, it.address)) } }.sortedByDescending { it.m.date }
        }
    }
    PageFrame {
        PageBar("Starred", onBack = { ms.page = null })
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (list.isEmpty()) Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) { BasicText("Nothing starred yet", style = bodyStyle(pal.onGround.copy(alpha = 0.55f), 15)) }
            list.forEach { f ->
                Column(Modifier.fillMaxWidth().clip(KomaCorner(18.dp)).background(surfaceColor(0.08f)).clickable { ms.page = null; ms.chat = Chat(f.m.threadId, SmsStore.threadAddresses(ctx, f.m.threadId).ifEmpty { listOf(f.m.address) }, focus = f.m.key) }.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row {
                        BasicText(f.title, style = bodyStyle(pal.onGround, 15, medium = true), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicText(listStamp(f.m.date), style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10))
                    }
                    BasicText(f.m.body.ifEmpty { "Picture message" }, style = bodyStyle(pal.onGround.copy(alpha = 0.75f), 14), maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
internal fun TrashPage(state: HomeState, ms: MessagesState) {
    val pal = state.palette
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val threads = remember(tick, ms.rev) { SmsMeta.trashedThreads(ctx) }
    val keys = remember(tick, ms.rev) { SmsMeta.trashedMessages(ctx) }
    val titles by produceState(emptyMap<Long, String>(), threads) {
        value = withContext(Dispatchers.IO) { threads.keys.associateWith { id -> SmsStore.threadAddresses(ctx, id).joinToString(", ") { SmsStore.nameOf(ctx, it) }.ifEmpty { "Conversation" } } }
    }
    val msgs by produceState(emptyList<Found>(), keys) {
        value = withContext(Dispatchers.IO) {
            val names = HashMap<String, String>()
            SmsStore.findAll(ctx, keys.keys).map { Found(it, names.getOrPut(it.address) { SmsStore.nameOf(ctx, it.address) }) }.sortedByDescending { keys[it.m.key] }
        }
    }
    fun days(at: Long) = (30 - ((System.currentTimeMillis() - at) / 86_400_000L).toInt()).coerceAtLeast(0)
    PageFrame {
        PageBar("Trash", onBack = { ms.page = null }) {
            if (threads.isNotEmpty() || keys.isNotEmpty()) CircleBtn("trash") {
                state.confirm("Delete everything in the trash?", "This can't be undone.", "DELETE FOREVER") {
                    val ids = threads.keys.toList(); val gone = keys.keys.toList()
                    scope.launch {
                        withContext(Dispatchers.IO) { SmsStore.deleteThreads(ctx, ids); SmsStore.deleteMessages(ctx, gone) }
                        SmsMeta.restoreThreads(ctx, ids); SmsMeta.restoreMessages(ctx, gone); tick++; ms.reload()
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (threads.isEmpty() && keys.isEmpty()) Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) { BasicText("Trash is empty", style = bodyStyle(pal.onGround.copy(alpha = 0.55f), 15)) }
            if (threads.isNotEmpty() || msgs.isNotEmpty()) Group {
                threads.forEach { (id, at) ->
                    RestoreRow(
                        title = titles[id] ?: "Conversation", caption = "Conversation · ${days(at)} days left",
                        onRestore = { SmsMeta.restoreThreads(ctx, listOf(id)); tick++; ms.reload() },
                        onDelete = { state.confirm("Delete this conversation for good?", "This can't be undone.") { scope.launch { withContext(Dispatchers.IO) { SmsStore.deleteThreads(ctx, listOf(id)) }; SmsMeta.restoreThreads(ctx, listOf(id)); tick++; ms.reload() } } },
                    )
                }
                msgs.forEach { f ->
                    RestoreRow(
                        title = f.m.body.ifEmpty { "Picture message" }, caption = "${f.title} · ${days(keys[f.m.key] ?: 0L)} days left", maxLines = 2,
                        onRestore = { SmsMeta.restoreMessages(ctx, listOf(f.m.key)); tick++; ms.reload() },
                        onDelete = { state.confirm("Delete this message for good?", "This can't be undone.") { scope.launch { withContext(Dispatchers.IO) { SmsStore.deleteMessage(ctx, f.m.key) }; SmsMeta.restoreMessages(ctx, listOf(f.m.key)); tick++; ms.reload() } } },
                    )
                }
            }
        }
    }
}

@Composable
internal fun ScheduledPage(state: HomeState, ms: MessagesState) {
    val pal = state.palette
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val list = remember(tick) { SmsMeta.scheduled(ctx).sortedBy { it.at } }
    var menu by remember { mutableStateOf<SmsMeta.Scheduled?>(null) }
    PageFrame {
        PageBar("Scheduled", onBack = { ms.page = null })
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (list.isEmpty()) Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) { BasicText("No scheduled messages", style = bodyStyle(pal.onGround.copy(alpha = 0.55f), 15)) }
            list.forEach { s ->
                Row(Modifier.fillMaxWidth().clip(KomaCorner(18.dp)).background(surfaceColor(0.08f)).clickable { menu = s }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        BasicText(s.to.joinToString(", ") { SmsStore.nameOf(ctx, it) }, style = bodyStyle(pal.onGround, 15, medium = true), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        BasicText(s.text, style = bodyStyle(pal.onGround.copy(alpha = 0.75f), 14), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        BasicText((SmsLogic.dayLabel(s.at) + " · " + SmsLogic.clock(s.at)).uppercase(), style = monoStyle(pal.onGround.copy(alpha = 0.55f), 9))
                    }
                }
            }
        }
    }
    menu?.let { m -> ScheduledMenu(state, m, { menu = null }) { tick++ } }
}

/** The Messages half of the Phone settings page: becoming the messaging app, notifications, spam, blocking, categories and permission. */
@Composable
internal fun MessagesSettings(state: HomeState, ms: MessagesState) {
    val pal = state.palette
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var notify by remember { mutableStateOf(SmsMeta.bool(ctx, "notify", true)) }
    var spam by remember { mutableStateOf(SmsMeta.bool(ctx, "spam_filter", true)) }
    var previews by remember { mutableStateOf(SmsMeta.bool(ctx, "link_previews", true)) }
    val isDefault = remember(state.smsRoleTick) { SmsRole.isDefault(ctx) }
    val setUp = rememberRoleRequest("messaging app", SmsRole::requestIntent) { state.smsRoleTick++; state.permissionsChanged() }
    val canBlock = remember(state.smsRoleTick) { Blocking.available(ctx) }
    val blocked = remember(tick, state.smsRoleTick) { if (canBlock) Blocking.list(ctx) else emptyList() }
    val cats = remember(tick) { SmsMeta.categories(ctx) }
    var number by remember { mutableStateOf("") }
    var cat by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (isDefault) Group("MESSAGING APP") { ListRow("Koma is your messaging app", "Texts and pictures arrive here", "check", pal.tiles[0], trailing = { BasicText("ACTIVE", style = monoStyle(pal.onGround, 11, bold = true)) }) }
        else RoleCard(pal, "Koma has to be your messaging app to send and receive texts. RCS chats become plain texts.", onSetUp = { setUp() }, title = "MAKE KOMA YOUR MESSAGING APP")
        Group("MESSAGES") {
            ListRow("Starred messages", "", "star", pal.tiles[2 % pal.tiles.size], onClick = { ms.page = "starred" })
            ListRow("Scheduled", "", "clock", pal.tiles[3 % pal.tiles.size], onClick = { ms.page = "scheduled" })
            ListRow("Trash", "", "trash", pal.tiles[4 % pal.tiles.size], onClick = { ms.page = "trash" })
            ListRow("Mark all as read", "", "all", pal.tiles[1 % pal.tiles.size], onClick = {
                SmsStore.markAllRead(ctx)
                ms.reload()
                android.widget.Toast.makeText(ctx, "All messages marked as read", android.widget.Toast.LENGTH_SHORT).show()
            })
        }
        Group("NOTIFICATIONS") {
            SwitchRow("Message notifications", "Tap one to open the chat", notify) { notify = it; SmsMeta.setBool(ctx, "notify", it) }
            ListRow("Sound and look", "Choose in system settings", onClick = {
                try { ctx.startActivity(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).putExtra(Settings.EXTRA_CHANNEL_ID, "messages").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
            })
        }
        Group("SPAM AND LINKS") {
            SwitchRow("Spam filter", "Unknown senders that look like spam go to Spam", spam) { spam = it; SmsMeta.setBool(ctx, "spam_filter", it) }
            SwitchRow("Link previews", "Shows a title for links from people you know", previews) { previews = it; SmsMeta.setBool(ctx, "link_previews", it) }
        }
        Group("BLOCKED NUMBERS", if (canBlock) null else "Blocking needs Koma to be your Phone app too.") {
            if (canBlock) {
                blocked.forEach { b ->
                    ListRow(b.number, trailing = { Pill("UNBLOCK", surfaceColor(0.14f), pal.onGround, height = 32) { Blocking.unblock(ctx, b.id); tick++ } })
                }
                GroupPad {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { Field(number, { number = it }, "Number to block", keyboard = androidx.compose.ui.text.input.KeyboardType.Phone) }
                        Pill("BLOCK", pal.tiles[0], pal.ink, height = 34) { if (number.isNotBlank() && Blocking.block(ctx, number)) { number = ""; tick++ } else Toast.makeText(ctx, "Could not block this number", Toast.LENGTH_SHORT).show() }
                    }
                }
            }
        }
        Group("CATEGORIES", "Group chats under a chip at the top of Messages.") {
            cats.forEach { c -> ListRow(c, trailing = { TrashButton { SmsMeta.removeCategory(ctx, c); tick++; ms.reload() } }) }
            GroupPad {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { Field(cat, { cat = it }, "New category", words = true) }
                    Pill("ADD", pal.tiles[0], pal.ink, height = 34) { if (cat.isNotBlank()) { SmsMeta.addCategory(ctx, cat); cat = ""; tick++; ms.reload() } }
                }
            }
        }
        Group("PERMISSIONS") {
            ListRow("Texts and contacts", "Read and send messages, show names", "chat", pal.tiles[1 % pal.tiles.size], onClick = if (state.smsGranted) null else ({ state.request(*messagePermissions) }),
                trailing = { if (state.smsGranted) BasicText("ALLOWED", style = monoStyle(pal.onGround, 11, bold = true)) else Pill("ALLOW", pal.tiles[0], pal.ink, height = 32) { state.request(*messagePermissions) } })
        }
    }
}

@Composable
private fun TrashButton(onClick: () -> Unit) {
    val pal = LocalPalette.current
    Box(Modifier.clip(KomaPill).clickable(onClick = onClick).padding(8.dp)) { Glyph("trash", pal.onGround.copy(alpha = 0.7f), 20.dp, 2f) }
}
