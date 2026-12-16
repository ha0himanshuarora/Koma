package app.koma.launcher.ui

import android.Manifest
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.Blocking
import app.koma.launcher.data.PhoneBook
import app.koma.launcher.data.SmsLogic
import app.koma.launcher.data.SmsMeta
import app.koma.launcher.data.SmsRole
import app.koma.launcher.data.SmsStore
import app.koma.launcher.data.SmsThread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A conversation that is open: [to] are the people in it, [draft] is text waiting in the message box. */
class Chat(val thread: Long, val to: List<String>, val draft: String = "")

/** What the Messages tab is showing, kept by the Phone app so the tab and its pages share it. */
class MessagesState {
    var chat by mutableStateOf<Chat?>(null)
    /** "new", "trash", "starred", "scheduled" or null. */
    var page by mutableStateOf<String?>(null)
    /** Set by the menu to ask the Phone app to open its settings on the Messages side. */
    var settingsAsked by mutableStateOf(false)
    var newDraft by mutableStateOf("")
    var newTo by mutableStateOf<List<String>>(emptyList())
    val selected = mutableStateListOf<Long>()
    /** Ids of the threads currently listed, so a header button can select them all. */
    var visible: List<Long> = emptyList()
    var selecting by mutableStateOf(false)
    var filter by mutableStateOf("inbox")
    var unreadOnly by mutableStateOf(false)
    var query by mutableStateOf("")
    var rev by mutableIntStateOf(0)
    var menu by mutableStateOf(false)

    /** A page that covers the tab is showing. */
    val overlay: Boolean get() = chat != null || page != null

    fun reload() { rev++ }

    fun clearSelection() { selected.clear(); selecting = false }

    /** The back button: closes the top page. Returns false when there is nothing to close. */
    fun back(): Boolean {
        when {
            chat != null -> chat = null
            page != null -> page = null
            selecting -> clearSelection()
            else -> return false
        }
        return true
    }

    /** The Phone app was asked to show a conversation or start a new message. */
    fun handle(req: PhoneRequest, ctx: Context) {
        chat = null; page = null; clearSelection()
        if (req.thread >= 0) {
            val to = SmsStore.threadAddresses(ctx, req.thread).ifEmpty { listOfNotNull(req.number) }
            chat = Chat(req.thread, to)
        } else if (!req.number.isNullOrBlank()) {
            val to = SmsLogic.recipients(req.number)
            val id = SmsStore.threadIdForNumber(ctx, to[0]).takeIf { to.size == 1 } ?: -1L
            if (id >= 0) chat = Chat(id, to, req.body.orEmpty())
            else { newTo = to; newDraft = req.body.orEmpty(); page = "new" }
        }
    }
}

/** Reloads when the phone's messages change. */
@Composable
internal fun WatchMessages(onChange: () -> Unit) {
    val ctx = LocalContext.current
    DisposableEffect(Unit) {
        val h = Handler(Looper.getMainLooper())
        val obs = object : ContentObserver(h) { override fun onChange(selfChange: Boolean) { onChange() } }
        try { ctx.contentResolver.registerContentObserver(Uri.parse("content://mms-sms/"), true, obs) } catch (e: Exception) { }
        onDispose { ctx.contentResolver.unregisterContentObserver(obs) }
    }
}

internal val messagePermissions = arrayOf(
    Manifest.permission.READ_SMS, Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS,
    Manifest.permission.READ_CONTACTS, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.READ_PHONE_STATE,
)

private class ThreadRow(val t: SmsThread, val title: String, val photo: String?, val group: Boolean)

/** The pages that cover the Messages tab: a conversation, a new message, trash, starred, scheduled. */
@Composable
fun MessagesOverlay(state: HomeState, ms: MessagesState, book: PhoneBook?) {
    BackHandler { ms.back() }
    val open = ms.chat
    when {
        open != null -> ChatPage(state, ms, open)
        ms.page == "new" -> NewMessagePage(state, ms, book)
        ms.page == "trash" -> TrashPage(state, ms)
        ms.page == "starred" -> StarredPage(state, ms)
        ms.page == "scheduled" -> ScheduledPage(state, ms)
    }
}

/** The title bar of a page that covers the tab: a back button, a title and buttons. */
@Composable
internal fun PageBar(title: String, sub: String = "", onBack: () -> Unit, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        CircleBtn("back", onClick = onBack)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            BasicText(title, style = dispStyle(pal.onGround, 26), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotBlank()) BasicText(sub.uppercase(), style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

@Composable
internal fun PageFrame(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val pal = LocalPalette.current
    Column(Modifier.fillMaxSize().background(pal.ground).statusBarsPadding().navigationBarsPadding().imePadding().padding(horizontal = 12.dp), content = content)
}

// ---------------------------------------------------------------------------------------------
// The tab
// ---------------------------------------------------------------------------------------------

/** The buttons in the title bar while the Messages tab shows. The menu they open is drawn by [MessagesTab]. */
@Composable
fun MessagesActions(ms: MessagesState) {
    if (ms.selecting) {
        val all = ms.visible.isNotEmpty() && ms.selected.size >= ms.visible.size
        CircleBtn("check", accent = all) { ms.selected.clear(); if (!all) ms.selected.addAll(ms.visible) }
        CircleBtn("close") { ms.clearSelection() }
        return
    }
    CircleBtn("plus", accent = true) { ms.newTo = emptyList(); ms.newDraft = ""; ms.page = "new" }
    CircleBtn("more") { ms.menu = true }
}

/** The title-bar menu: a card floating just above the bottom pill, with the list still visible behind it. */
@Composable
private fun MessagesMenu(state: HomeState, ms: MessagesState) {
    val pal = state.palette
    val ctx = LocalContext.current
    val none = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val shape = KomaCorner(26.dp)
    Box(Modifier.fillMaxSize().clickable(interactionSource = none, indication = null) { ms.menu = false }) {
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = LocalFooterInset.current + 6.dp)
                .clip(shape).background(pal.ground).background(surfaceColor(0.1f)).border(1.dp, pal.onGround.copy(alpha = 0.12f), shape)
                .clickable(interactionSource = none, indication = null) { }.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MenuRow("check", "Select", pal.tiles[0]) { ms.menu = false; ms.selecting = true }
            MenuRow("all", "Mark all as read", pal.tiles[1 % pal.tiles.size]) { ms.menu = false; SmsStore.markAllRead(ctx); ms.reload() }
            MenuRow("star", "Starred messages", pal.tiles[2 % pal.tiles.size]) { ms.menu = false; ms.page = "starred" }
            MenuRow("clock", "Scheduled", pal.tiles[3 % pal.tiles.size]) { ms.menu = false; ms.page = "scheduled" }
            MenuRow("trash", "Trash", pal.tiles[4 % pal.tiles.size]) { ms.menu = false; ms.page = "trash" }
            MenuRow("settings", "Settings", pal.tiles[0]) { ms.menu = false; ms.settingsAsked = true }
        }
    }
}

@Composable
private fun MenuRow(glyph: String, title: String, tint: Color, onClick: () -> Unit) {
    val pal = LocalPalette.current
    Row(Modifier.fillMaxWidth().clip(KomaCorner(18.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(KomaCorner(12.dp)).background(tint), contentAlignment = Alignment.Center) { Glyph(glyph, pal.ink, 20.dp, 2f) }
        Spacer(Modifier.width(12.dp))
        BasicText(title, style = bodyStyle(pal.onGround, 16, medium = true))
    }
}

/** The conversation list. Fills the Phone app's content area; the Phone app supplies the bottom navigation. */
@Composable
fun MessagesTab(state: HomeState, ms: MessagesState, book: PhoneBook?, onCall: (String) -> Unit) {
    val pal = state.palette
    val ctx = LocalContext.current
    val granted = state.smsGranted
    val isDefault = remember(state.smsRoleTick) { SmsRole.isDefault(ctx) }
    val setUp = rememberRoleRequest("messaging app", SmsRole::requestIntent) { state.smsRoleTick++; state.permissionsChanged(); ms.reload() }
    WatchMessages { ms.reload() }
    if (!granted) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = LocalHeaderInset.current, bottom = LocalFooterInset.current), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PageHero("BUILT IN", "Koma Messages", "Texts and picture messages, with notifications that open the conversation. Nothing leaves your phone.", pal.tiles[0])
            ListRow("Allow messages", "To read and send texts", "chat", pal.tiles[1 % pal.tiles.size], onClick = { state.request(*messagePermissions) },
                trailing = { Pill("ALLOW", pal.tiles[0], pal.ink, height = 32) { state.request(*messagePermissions) } })
            if (SmsRole.requestIntent(ctx) != null) ListRow("Make Koma your messaging app", "To send and receive here", "check", pal.tiles[2 % pal.tiles.size], onClick = setUp,
                trailing = { Pill("SET UP", pal.tiles[0], pal.ink, height = 32) { setUp() } })
        }
        return
    }

    val data by produceState<List<ThreadRow>?>(null, ms.rev, granted) {
        value = withContext(Dispatchers.IO) {
            SmsStore.purgeTrash(ctx)
            SmsStore.threads(ctx).map { t ->
                val names = t.addresses.map { SmsStore.nameOf(ctx, it) }
                ThreadRow(t, names.joinToString(", ").ifEmpty { "Unknown" }, if (t.addresses.size == 1) SmsStore.photoOf(ctx, t.addresses[0]) else null, t.addresses.size > 1)
            }
        }
    }
    val trashed = remember(ms.rev, data) { SmsMeta.trashedThreads(ctx).keys }
    val spam = remember(ms.rev, data) { SmsMeta.spam(ctx) }
    val pinned = remember(ms.rev, data) { SmsMeta.pinned(ctx) }
    val catOf = remember(ms.rev, data) { SmsMeta.categoryOf(ctx) }
    val cats = remember(ms.rev, data) { SmsMeta.categories(ctx) }
    val hits by produceState<Set<Long>>(emptySet(), ms.query) {
        value = if (ms.query.length < 2) emptySet() else withContext(Dispatchers.IO) { SmsSearch.threads(ctx, ms.query) }
    }
    var addCat by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var catPick by remember { mutableStateOf(false) }

    val rows = data ?: return
    ms.visible = rows.map { it.t.id }
    val visible = rows.filter { it.t.id !in trashed }
    val inbox = visible.filter { it.t.id !in spam }
    val spamRows = visible.filter { it.t.id in spam }
    var list = when (ms.filter) { "inbox" -> inbox; "spam" -> spamRows; else -> inbox.filter { catOf[it.t.id] == ms.filter } }
    if (ms.unreadOnly) list = list.filter { it.t.unread > 0 }
    val q = ms.query.trim()
    if (q.isNotEmpty()) list = visible.filter { it.title.contains(q, true) || it.t.snippet.contains(q, true) || it.t.id in hits }
    val unreadTotal = inbox.sumOf { it.t.unread }
    val pins = list.filter { it.t.id in pinned && q.isEmpty() }.sortedBy { pinned.indexOf(it.t.id) }
    val rest = list.filter { it.t.id !in pins.map { p -> p.t.id }.toSet() }

    BackHandler(enabled = ms.selecting || ms.query.isNotEmpty()) { if (ms.selecting) ms.clearSelection() else ms.query = "" }

    fun toggle(id: Long) { if (id in ms.selected) ms.selected.remove(id) else ms.selected.add(id); if (ms.selected.isEmpty()) ms.selecting = false }
    fun openRow(r: ThreadRow) { if (ms.selecting) toggle(r.t.id) else ms.chat = Chat(r.t.id, r.t.addresses) }
    fun toggleRead(r: ThreadRow) { if (r.t.unread > 0) SmsStore.markRead(ctx, r.t.id) else SmsStore.markUnread(ctx, r.t.id); ms.reload() }
    val row: @Composable (List<ThreadRow>, Int) -> Unit = { list, i ->
        val r = list[i]
        ThreadItem(state, ms, r, list, i, r.t.id in pinned, onClick = { openRow(r) }, onLong = { ms.selecting = true; if (r.t.id !in ms.selected) ms.selected.add(r.t.id) }, onCall = onCall, onRead = { toggleRead(r) }, q = q)
    }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = LocalHeaderInset.current, bottom = LocalFooterInset.current + (if (ms.selecting) 84.dp else 0.dp)), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            if (!isDefault) item("role") {
                Box(Modifier.padding(bottom = 8.dp)) { RoleCard(pal, "Koma reads your texts, but it needs to be your messaging app to send and receive them.", onSetUp = { setUp() }, title = "MAKE KOMA YOUR MESSAGING APP") }
            }
            item("search") {
                var focused by remember { mutableStateOf(false) }
                val line by animateColorAsState(if (focused) pal.tiles[0] else Color.Transparent, label = "searchLine")
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(KomaCorner(20.dp)).background(surfaceColor(0.1f))
                        .border(2.dp, line, KomaCorner(20.dp)).padding(start = 8.dp, end = 8.dp).height(52.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(36.dp).clip(KomaCorner(12.dp)).background(if (focused || q.isNotEmpty()) pal.tiles[0] else surfaceColor(0.1f)), contentAlignment = Alignment.Center) {
                        Glyph("search", if (focused || q.isNotEmpty()) pal.ink else pal.onGround.copy(alpha = 0.7f), 20.dp, 2f)
                    }
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (ms.query.isEmpty()) BasicText("Search messages", style = bodyStyle(pal.onGround.copy(alpha = 0.45f), 16), maxLines = 1)
                        Field(ms.query, { ms.query = it }, "", Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused })
                    }
                    if (ms.query.isNotEmpty()) Box(Modifier.size(36.dp).clip(KomaCorner(12.dp)).clickable { ms.query = "" }, contentAlignment = Alignment.Center) {
                        Glyph("close", pal.onGround.copy(alpha = 0.7f), 18.dp, 2f)
                    }
                }
            }
            if (q.isNotEmpty()) item("found") { ListHead(if (list.isEmpty()) "NO MATCHES" else "${list.size} ${if (list.size == 1) "CONVERSATION" else "CONVERSATIONS"} MATCH") }
            if (q.isEmpty()) item("chips") {
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val names = listOf("inbox" to "Inbox") + cats.map { it to it } + (if (spamRows.isNotEmpty()) listOf("spam" to "Spam") else emptyList())
                    for ((k, label) in names) {
                        val on = ms.filter == k
                        Pill(label, if (on) pal.tiles[0] else surfaceColor(0.1f), if (on) pal.ink else pal.onGround, height = 36) { ms.filter = k; ms.unreadOnly = false }
                        if (k == "inbox" && unreadTotal > 0) {
                            val u = ms.unreadOnly && ms.filter == "inbox"
                            Pill("Unread $unreadTotal", if (u) pal.tiles[0] else surfaceColor(0.1f), if (u) pal.ink else pal.onGround, height = 36) { ms.filter = "inbox"; ms.unreadOnly = !u }
                        }
                    }
                    Pill("+", surfaceColor(0.1f), pal.onGround, height = 36) { addCat = true }
                }
            }
            if (pins.isNotEmpty()) item("pinsHead") { ListHead("PINNED") }
            itemsIndexed(pins, key = { _, r -> r.t.id }) { i, _ -> row(pins, i) }
            if (pins.isNotEmpty() && rest.isNotEmpty()) item("restHead") { ListHead("ALL MESSAGES") }
            itemsIndexed(rest, key = { _, r -> r.t.id }) { i, _ -> row(rest, i) }
            if (list.isEmpty()) item("empty") {
                Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                    BasicText(if (q.isNotEmpty()) "No messages found" else if (ms.unreadOnly) "No unread messages" else "No messages yet", style = bodyStyle(pal.onGround.copy(alpha = 0.55f), 15))
                }
            }
        }
        if (ms.menu) MessagesMenu(state, ms)
        if (ms.selecting) SelectionBar(state, ms, rows, pinned, onCall = onCall, onMore = { more = true }, modifier = Modifier.align(Alignment.BottomCenter))
        if (addCat) NameDialog(state, "New category", "Category name", onDismiss = { addCat = false }) { name -> SmsMeta.addCategory(ctx, name); ms.filter = name.trim(); addCat = false; ms.reload() }
        if (more) Sheet({ more = false }) {
            val ids = ms.selected.toList()
            val allSpam = ids.isNotEmpty() && ids.all { it in spam }
            ListRow("Add to category", glyph = "tasks", tint = pal.tiles[0], onClick = { more = false; catPick = true })
            ListRow("Mark as unread", glyph = "bubble", tint = pal.tiles[1 % pal.tiles.size], onClick = { ids.forEach { SmsStore.markUnread(ctx, it) }; more = false; ms.clearSelection(); ms.reload() })
            ListRow(if (allSpam) "Not spam" else "Move to spam", glyph = "flag", tint = pal.tiles[2 % pal.tiles.size], onClick = { SmsMeta.setSpam(ctx, ids, !allSpam); more = false; ms.clearSelection(); ms.reload() })
            ListRow("Block", glyph = "block", tint = pal.tiles[3 % pal.tiles.size], onClick = {
                var n = 0
                for (id in ids) rows.firstOrNull { it.t.id == id }?.t?.addresses?.forEach { if (Blocking.block(ctx, it)) n++ }
                SmsMeta.setSpam(ctx, ids, true)
                Toast.makeText(ctx, if (n > 0) "Blocked" else "Moved to spam. Make Koma your Phone app to block numbers", Toast.LENGTH_SHORT).show()
                more = false; ms.clearSelection(); ms.reload()
            })
        }
        if (catPick) Sheet({ catPick = false }) {
            val ids = ms.selected.toList()
            if (cats.isEmpty()) BasicText("Make a category with the + chip first.", style = bodyStyle(pal.onGround.copy(alpha = 0.7f), 14))
            cats.forEach { c -> ListRow(c, glyph = "tasks", tint = pal.tiles[0], onClick = { SmsMeta.setCategory(ctx, ids, c); catPick = false; ms.clearSelection(); ms.reload() }) }
            if (ids.any { it in catOf }) ListRow("Remove from category", glyph = "close", tint = pal.tiles[1 % pal.tiles.size], onClick = { SmsMeta.setCategory(ctx, ids, null); catPick = false; ms.clearSelection(); ms.reload() })
        }
    }
}

/** The text with every match of the search shown in the accent colour and bold. */
private fun marked(text: String, q: String, accent: Color): androidx.compose.ui.text.AnnotatedString = androidx.compose.ui.text.buildAnnotatedString {
    append(text)
    if (q.isEmpty()) return@buildAnnotatedString
    var i = text.indexOf(q, 0, ignoreCase = true)
    while (i >= 0) {
        addStyle(androidx.compose.ui.text.SpanStyle(color = accent, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), i, i + q.length)
        i = text.indexOf(q, i + q.length, ignoreCase = true)
    }
}

@Composable
private fun ListHead(text: String) {
    val pal = LocalPalette.current
    BasicText(text, style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true), modifier = Modifier.padding(start = 6.dp, top = 6.dp, bottom = 8.dp))
}

/** One conversation in a card of conversations: rounded where the card starts and ends, a hairline between rows, a continuous tint while picked. Pull right to call, pull left to mark read or unread. */
@Composable
private fun ThreadItem(
    state: HomeState, ms: MessagesState, r: ThreadRow, list: List<ThreadRow>, i: Int, pinned: Boolean,
    onClick: () -> Unit, onLong: () -> Unit, onCall: (String) -> Unit, onRead: () -> Unit, q: String,
) {
    val pal = state.palette
    val unread = r.t.unread > 0
    val selected = r.t.id in ms.selected
    val prevSelected = i > 0 && list[i - 1].t.id in ms.selected
    val r20 = 20.dp
    val shape = KomaCorner(topStart = if (i == 0) r20 else 0.dp, topEnd = if (i == 0) r20 else 0.dp, bottomStart = if (i == list.lastIndex) r20 else 0.dp, bottomEnd = if (i == list.lastIndex) r20 else 0.dp)
    val number = r.t.addresses.singleOrNull()?.takeIf { SmsLogic.canReach(it) }
    Column(Modifier.fillMaxWidth().clip(shape).background(surfaceColor())) {
        val readGlyph = if (unread) "check" to "READ" else "bubble" to "UNREAD"
        val ctx = LocalContext.current
        // Pull right: call the person, or pin the chat when it is a brand that cannot be called. Pull left: read or unread.
        val rightGlyph = if (number != null) "phone" to "CALL" else "pin" to (if (pinned) "UNPIN" else "PIN")
        SwipeActions(
            !ms.selecting, pal,
            rightGlyph.first, rightGlyph.second, readGlyph.first, readGlyph.second,
            { if (number != null) onCall(number) else { SmsMeta.pin(ctx, listOf(r.t.id), !pinned); ms.reload() } }, onRead,
        ) {
            Column {
            if (i > 0 && !(selected && prevSelected)) Box(Modifier.fillMaxWidth().padding(start = 66.dp).height(1.dp).background(pal.onGround.copy(alpha = 0.08f)))
            Row(
                Modifier.fillMaxWidth().background(if (selected) pal.tiles[0].copy(alpha = 0.16f) else Color.Transparent)
                    .combinedClickable(onClick = onClick, onLongClick = onLong).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (selected) Box(Modifier.size(42.dp).clip(KomaCorner(14.dp)).background(pal.tiles[0]), contentAlignment = Alignment.Center) { Glyph("check", pal.ink, 22.dp, 2.6f) }
                else if (r.group) Box(Modifier.size(42.dp).clip(KomaCorner(14.dp)).background(pal.tiles[1 % pal.tiles.size]), contentAlignment = Alignment.Center) { Glyph("users", pal.ink, 22.dp, 2f) }
                else Avatar(r.title, r.photo, 42.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BasicText(marked(r.title, q, pal.tiles[0]), style = bodyStyle(pal.onGround, 15, medium = true), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (pinned) { Spacer(Modifier.width(6.dp)); Glyph("pin", pal.onGround.copy(alpha = 0.5f), 13.dp, 2f) }
                    }
                    BasicText(marked(r.t.snippet.replace('\n', ' '), q, pal.tiles[0]), style = bodyStyle(pal.onGround.copy(alpha = if (unread) 0.9f else 0.55f), 13, medium = unread), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    BasicText(SmsLogic.listTime(r.t.date), style = monoStyle(pal.onGround.copy(alpha = if (unread) 0.9f else 0.55f), 10))
                    if (unread) Box(Modifier.defaultMinSize(minWidth = 22.dp, minHeight = 22.dp).clip(KomaCorner(8.dp)).background(pal.tiles[0]).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) { BasicText(r.t.unread.toString(), style = monoStyle(pal.ink, 10, bold = true)) }
                    else Spacer(Modifier.height(22.dp))
                }
            }
            }
        }
    }
}

@Composable
private fun SelectionBar(state: HomeState, ms: MessagesState, rows: List<ThreadRow>, pinned: List<Long>, onCall: (String) -> Unit, onMore: () -> Unit, modifier: Modifier) {
    val pal = state.palette
    val ctx = LocalContext.current
    val ids = ms.selected.toList()
    val allPinned = ids.isNotEmpty() && ids.all { it in pinned }
    val number = ids.singleOrNull()?.let { id -> rows.firstOrNull { it.t.id == id }?.t?.addresses?.singleOrNull() }?.takeIf { SmsLogic.canReach(it) }
    ActionPill(listOfNotNull<Triple<String, String, () -> Unit>>(
        number?.let { n -> Triple("phone", "Call") { ms.clearSelection(); onCall(n) } },
        Triple("check", "Mark read") { ids.forEach { SmsStore.markRead(ctx, it) }; ms.clearSelection(); ms.reload() },
        Triple("pin", if (allPinned) "Unpin" else "Pin") { SmsMeta.pin(ctx, ids, !allPinned); ms.clearSelection(); ms.reload() },
        Triple("trash", "Delete") { SmsMeta.trashThreads(ctx, ids); Toast.makeText(ctx, "Moved to trash for 30 days", Toast.LENGTH_SHORT).show(); ms.clearSelection(); ms.reload() },
        Triple("more", "More", onMore),
    ), modifier)
}

/** A small dialog-like sheet with one text box. */
@Composable
internal fun NameDialog(state: HomeState, title: String, hint: String, initial: String = "", onDismiss: () -> Unit, onDone: (String) -> Unit) {
    val pal = state.palette
    var text by remember { mutableStateOf(initial) }
    Sheet(onDismiss) {
        BasicText(title, style = dispStyle(pal.onGround, 24))
        Box(Modifier.fillMaxWidth().clip(KomaCorner(16.dp)).background(surfaceColor(0.1f)).padding(horizontal = 16.dp, vertical = 14.dp)) { Field(text, { text = it }, hint, onDone = { if (text.isNotBlank()) onDone(text) }, words = true) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("CANCEL", surfaceColor(0.12f), pal.onGround, Modifier.weight(1f), height = 46) { onDismiss() }
            Pill("SAVE", pal.tiles[0], pal.ink, Modifier.weight(1f), height = 46) { if (text.isNotBlank()) onDone(text) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Search
// ---------------------------------------------------------------------------------------------

internal object SmsSearch {
    /** Ids of the conversations that have a message containing [q]. */
    fun threads(ctx: Context, q: String): Set<Long> {
        val out = HashSet<Long>()
        try {
            ctx.contentResolver.query(Uri.parse("content://sms"), arrayOf("thread_id"), "body LIKE ?", arrayOf("%$q%"), "date DESC LIMIT 300")?.use { c -> while (c.moveToNext()) out += c.getLong(0) }
        } catch (e: Exception) {
        }
        try {
            ctx.contentResolver.query(Uri.parse("content://mms/part"), arrayOf("mid"), "ct='text/plain' AND text LIKE ?", arrayOf("%$q%"), null)?.use { c ->
                val ids = ArrayList<Long>()
                while (c.moveToNext() && ids.size < 100) ids += c.getLong(0)
                for (id in ids) ctx.contentResolver.query(Uri.parse("content://mms"), arrayOf("thread_id"), "_id=?", arrayOf(id.toString()), null)?.use { m -> if (m.moveToFirst()) out += m.getLong(0) }
            }
        } catch (e: Exception) {
        }
        return out
    }
}

// ---------------------------------------------------------------------------------------------
// New message
// ---------------------------------------------------------------------------------------------

@Composable
private fun NewMessagePage(state: HomeState, ms: MessagesState, book: PhoneBook?) {
    val pal = state.palette
    val ctx = LocalContext.current
    var typed by remember { mutableStateOf("") }
    val attach = remember { AttachHost() }
    var barH by remember { mutableStateOf(0.dp) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val matches = remember(typed, book) {
        val q = typed.trim()
        if (q.isEmpty() || book == null) emptyList()
        else book.contacts.filter { c -> c.name.contains(q, true) || c.numbers.any { SmsLogic.tail(it).contains(SmsLogic.tail(q).ifEmpty { "\u0000" }) } }.take(8)
    }
    fun add(n: String) { val v = n.trim(); if (v.isNotEmpty() && ms.newTo.none { SmsLogic.same(it, v) }) ms.newTo = ms.newTo + v; typed = "" }
    Box(Modifier.fillMaxSize()) {
    PageFrame {
        PageBar("New message", "To start a conversation", onBack = { ms.page = null })
        Row(Modifier.fillMaxWidth().clip(KomaCorner(20.dp)).background(surfaceColor(0.1f)).padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (ms.newTo.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ms.newTo.forEach { n ->
                        Row(Modifier.clip(KomaPill).background(pal.tiles[0]).clickable { ms.newTo = ms.newTo - n }.padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            BasicText(remember(n) { SmsStore.nameOf(ctx, n) }, style = bodyStyle(pal.ink, 14, medium = true), maxLines = 1)
                            Spacer(Modifier.width(4.dp))
                            Glyph("close", pal.ink, 14.dp, 2.4f)
                        }
                    }
                }
                Field(typed, { typed = it; if (it.endsWith(",") || it.endsWith(";")) add(it.dropLast(1)) }, if (ms.newTo.isEmpty()) "Enter a name or number" else "Add another", keyboard = androidx.compose.ui.text.input.KeyboardType.Text, onDone = { add(typed) })
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (typed.any { it.isDigit() } && matches.isEmpty()) item("raw") {
                ListRow("Send to $typed", glyph = "person", tint = pal.tiles[0], onClick = { add(typed) })
            }
            items(matches, key = { it.id }) { c ->
                Column(Modifier.fillMaxWidth().clip(KomaCorner(18.dp)).background(surfaceColor(0.06f))) {
                    c.numbers.forEach { n ->
                        Row(Modifier.fillMaxWidth().clickable { add(n) }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(c.name, c.photo, 40.dp)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                BasicText(c.name, style = bodyStyle(pal.onGround, 15, medium = true), maxLines = 1)
                                BasicText(n, style = bodyStyle(pal.onGround.copy(alpha = 0.55f), 13), maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
        if (!SmsRole.isDefault(ctx)) SetUpBar(state)
        else Box(Modifier.onSizeChanged { barH = with(density) { it.height.toDp() } }) { ComposeBar(
            state, attach, ms.newDraft, { ms.newDraft = it }, enabled = ms.newTo.isNotEmpty() || typed.isNotBlank(), to = { if (typed.isNotBlank()) add(typed); ms.newTo },
            onSent = { to ->
                val id = SmsStore.threadFor(ctx, to)
                ms.newDraft = ""; ms.newTo = emptyList(); ms.page = null
                ms.chat = Chat(id, to)
            },
        ) }
    }
    ReportPill(barH)
    if (attach.open) AttachSheet(state, attach)
    }
}

/** Shown where a message box would be, when Koma is not yet the messaging app. */
@Composable
internal fun SetUpBar(state: HomeState) {
    val ctx = LocalContext.current
    val setUp = rememberRoleRequest("messaging app", SmsRole::requestIntent) { state.smsRoleTick++; state.permissionsChanged() }
    Box(Modifier.padding(vertical = 8.dp)) { RoleCard(state.palette, "To send and receive texts here, Koma has to be your messaging app.", onSetUp = { setUp() }, title = "MAKE KOMA YOUR MESSAGING APP") }
}
