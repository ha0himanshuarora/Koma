package app.koma.launcher.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.telephony.SubscriptionManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.MmsFiles
import app.koma.launcher.data.SmsLogic
import app.koma.launcher.data.SmsMeta
import app.koma.launcher.data.SmsMsg
import app.koma.launcher.data.SmsNotes
import app.koma.launcher.data.SmsRole
import app.koma.launcher.data.SmsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun copy(ctx: Context, text: String, label: String = "Copied") {
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Message", text))
    Toast.makeText(ctx, label, Toast.LENGTH_SHORT).show()
}

// ---------------------------------------------------------------------------------------------
// The conversation
// ---------------------------------------------------------------------------------------------

@Composable
fun ChatPage(state: HomeState, ms: MessagesState, open: Chat) {
    val pal = state.palette
    val ctx = LocalContext.current
    val to = remember(open) { open.to }
    // A chat with someone new has no thread until its first message goes out, so look again when messages change.
    val thread by produceState(open.thread, open.thread, ms.rev) {
        value = if (open.thread >= 0) open.thread else withContext(Dispatchers.IO) { SmsStore.threadOf(ctx, to) }
    }
    DisposableEffect(thread) {
        SmsStore.openThread = thread
        onDispose { SmsStore.openThread = -1L }
    }
    WatchMessages { ms.reload() }
    val title = remember(to) { to.joinToString(", ") { SmsStore.nameOf(ctx, it) }.ifEmpty { "Message" } }
    val msgs by produceState(emptyList<SmsMsg>(), thread, ms.rev) {
        value = if (thread < 0) emptyList() else withContext(Dispatchers.IO) { SmsStore.messages(ctx, thread) }
    }
    val hidden = remember(ms.rev, msgs) { SmsMeta.trashedMessages(ctx).keys }
    val starred = remember(ms.rev, msgs) { SmsMeta.starred(ctx) }
    val shown = remember(msgs, hidden) { msgs.filter { it.key !in hidden } }
    // Messages waiting to be sent to this chat show at the bottom of it.
    val pending = remember(ms.rev, thread, to) {
        SmsMeta.scheduled(ctx).filter { s -> s.to.size == to.size && s.to.all { a -> to.any { SmsLogic.same(it, a) } } }.sortedByDescending { it.at }
    }
    var schedMenu by remember { mutableStateOf<SmsMeta.Scheduled?>(null) }
    LaunchedEffect(msgs) {
        if (thread >= 0 && msgs.any { !it.read && !it.mine }) withContext(Dispatchers.IO) { SmsStore.markRead(ctx, thread); SmsNotes.cancel(ctx, thread) }
    }
    var menu by remember { mutableStateOf<SmsMsg?>(null) }
    var spot by remember(thread) { mutableStateOf(open.focus) }
    var viewing by remember { mutableStateOf<String?>(null) }
    var draft by remember(thread) { mutableStateOf(open.draft) }
    val group = to.size > 1
    val attach = remember { AttachHost() }
    var barH by remember { mutableStateOf(0.dp) }
    val density = androidx.compose.ui.platform.LocalDensity.current
    // A company or short-code sender only broadcasts: no reply box, no call button.
    val reachable = group || to.isEmpty() || to.any { SmsLogic.canReach(it) }
    val previews = SmsMeta.bool(ctx, "link_previews", true) && thread !in SmsMeta.spam(ctx)
    // Messages picked by a long press; while any are picked, taps pick more and the bottom bar offers what can be done with them.
    val picked = remember(thread) { mutableStateListOf<String>() }
    BackHandler(enabled = picked.isNotEmpty()) { picked.clear() }
    val chosen = shown.filter { it.key in picked }

    Box(Modifier.fillMaxSize()) {
        PageFrame {
            PageBar(if (picked.isNotEmpty()) "${picked.size} selected" else title, if (picked.isNotEmpty()) "" else if (!group && to.isNotEmpty() && SmsStore.isSaved(ctx, to[0])) to[0] else "", onBack = { if (picked.isNotEmpty()) picked.clear() else ms.chat = null }) {
                if (picked.isNotEmpty()) {
                    val all = shown.isNotEmpty() && picked.size >= shown.size
                    CircleBtn("check", accent = all) { picked.clear(); if (!all) picked.addAll(shown.map { it.key }) }
                    CircleBtn("close") { picked.clear() }
                    return@PageBar
                }
                if (!group && to.isNotEmpty() && reachable) CircleBtn("phone") { PhoneLaunch.dial(ctx, to[0]) }
                if (thread >= 0) CircleBtn("trash") {
                    state.confirm("Delete this conversation?", "Kept in trash for 30 days.") {
                        SmsMeta.trashThreads(ctx, listOf(thread)); Toast.makeText(ctx, "Moved to trash for 30 days", Toast.LENGTH_SHORT).show(); ms.chat = null; ms.reload()
                    }
                }
            }
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            // Opened from Starred: scroll to that message and outline it for a moment.
            LaunchedEffect(shown.size) {
                val key = spot ?: return@LaunchedEffect
                val at = shown.asReversed().indexOfFirst { it.key == key }
                if (at < 0) return@LaunchedEffect
                listState.scrollToItem(at)
                kotlinx.coroutines.delay(2200)
                spot = null
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(Modifier.fillMaxSize(), state = listState, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)) {
                val rev = shown.asReversed()
                items(pending, key = { "s" + it.id }) { sc -> ScheduledBubble(state, sc) { schedMenu = sc } }
                itemsIndexed(rev, key = { _, m -> m.key }) { i, m ->
                    val older = rev.getOrNull(i + 1)
                    val firstOfDay = older == null || SmsLogic.newDay(older.date, m.date)
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (firstOfDay) Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                            BasicText(SmsLogic.dayLabel(m.date).uppercase(), style = monoStyle(pal.onGround.copy(alpha = 0.5f), 10, bold = true))
                        }
                        Bubble(
                            state, m, group, m.key in starred, previews, m.key in picked || m.key == spot,
                            onLong = { if (m.key !in picked) picked.add(m.key) },
                            onTap = { if (picked.isNotEmpty()) { if (m.key in picked) picked.remove(m.key) else picked.add(m.key) } else if (m.failed) menu = m },
                            onImage = { viewing = it },
                        )
                    }
                }
                if (shown.isEmpty() && pending.isEmpty()) item("empty") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) { BasicText("No messages yet", style = bodyStyle(pal.onGround.copy(alpha = 0.5f), 14)) }
                }
            }
            FastScroll(listState, state.prefs.sliderSide == "right", reversed = true, top = 8.dp, bottom = 8.dp, label = { idx -> shown.asReversed().getOrNull((idx - pending.size).coerceAtLeast(0))?.let { SmsLogic.dayLabel(it.date).uppercase() }.orEmpty() })
            }
            Box(Modifier.onSizeChanged { barH = with(density) { it.height.toDp() } }) {
                if (picked.isNotEmpty()) {
                    val keys = picked.toList()
                    val allStarred = chosen.isNotEmpty() && chosen.all { it.key in starred }
                    val text = chosen.sortedBy { it.date }.map { it.body }.filter { it.isNotBlank() }.joinToString("\n")
                    ActionPill(listOf(
                        Triple("copy", "Copy") { if (text.isNotBlank()) copy(ctx, text) else Toast.makeText(ctx, "Nothing to copy", Toast.LENGTH_SHORT).show(); picked.clear() },
                        Triple("star", if (allStarred) "Remove star" else "Star") { keys.forEach { SmsMeta.star(ctx, it, !allStarred) }; picked.clear(); ms.reload() },
                        Triple("share", "Share") {
                            val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
                            try { ctx.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
                            picked.clear()
                        },
                        Triple("trash", "Delete") {
                            state.confirm(if (keys.size == 1) "Delete this message?" else "Delete ${keys.size} messages?", "Kept in trash for 30 days.") { SmsMeta.trashMessages(ctx, keys); picked.clear(); ms.reload() }
                        },
                    ))
                } else if (!reachable) Box(Modifier.fillMaxWidth().padding(vertical = 10.dp).clip(KomaCorner(20.dp)).background(surfaceColor(0.1f)).padding(horizontal = 16.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
                    BasicText("This sender does not accept replies", style = monoStyle(pal.onGround.copy(alpha = 0.6f), 11, bold = true))
                }
                else if (!SmsRole.isDefault(ctx)) SetUpBar(state)
                else ComposeBar(state, attach, draft, { draft = it }, enabled = to.isNotEmpty(), to = { to }, onSent = { ms.reload() }, onScheduled = { ms.reload() })
            }
        }
        ReportPill(barH, nav = false)
        if (attach.open) AttachSheet(state, attach)
        viewing?.let { u ->
            BackHandler { viewing = null }
            Box(Modifier.fillMaxSize().background(Color.Black).clickable { viewing = null }, contentAlignment = Alignment.Center) {
                val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, u) { value = withContext(Dispatchers.IO) { decode(ctx, u, 2000)?.asImageBitmap() } }
                bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
        }
    }

    schedMenu?.let { sc -> ScheduledMenu(state, sc, { schedMenu = null }) { ms.reload() } }
    menu?.let { m ->
        Sheet({ menu = null }) {
            if (m.body.isNotEmpty()) BasicText(m.body, style = bodyStyle(pal.onGround.copy(alpha = 0.7f), 14), maxLines = 3, overflow = TextOverflow.Ellipsis)
            Group {
                ListRow("Try again", glyph = "refresh", tint = pal.tiles[0], onClick = {
                    menu = null
                    SmsStore.deleteMessage(ctx, m.key)
                    if (m.mms) Toast.makeText(ctx, "Pick the picture again to resend", Toast.LENGTH_SHORT).show() else SmsStore.sendText(ctx, to, m.body)
                    ms.reload()
                })
                DeleteRow("Delete", onClick = {
                    menu = null
                    state.confirm("Delete this message?", "Kept in trash for 30 days.") { SmsMeta.trashMessages(ctx, listOf(m.key)); ms.reload() }
                })
            }
        }
    }
}

internal fun decode(ctx: Context, uri: String, max: Int): android.graphics.Bitmap? = try {
    val u = Uri.parse(uri)
    val b = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, b) }
    var s = 1
    while (b.outWidth / (s * 2) >= max || b.outHeight / (s * 2) >= max) s *= 2
    ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
} catch (e: Exception) {
    null
}

@Composable
private fun Bubble(state: HomeState, m: SmsMsg, group: Boolean, starred: Boolean, previews: Boolean, selected: Boolean, onLong: () -> Unit, onTap: () -> Unit, onImage: (String) -> Unit) {
    val pal = state.palette
    val ctx = LocalContext.current
    val mine = m.mine
    val bg = if (m.failed) Color(0xFFB3261E) else if (mine) pal.tiles[0] else surfaceColor(0.12f)
    val fg = if (m.failed) Color.White else if (mine) pal.ink else pal.onGround
    val code = remember(m.body) { if (mine) null else SmsLogic.otp(m.body) }
    val link = remember(m.body) { SmsLogic.links(m.body).firstOrNull() }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        if (group && !mine) BasicText(remember(m.address) { SmsStore.nameOf(ctx, m.address) }, style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true), modifier = Modifier.padding(start = 6.dp))
        Column(
            Modifier.widthIn(max = 300.dp).clip(KomaCorner(22.dp)).background(bg)
                .then(if (selected) Modifier.border(3.dp, pal.onGround, KomaCorner(22.dp)) else Modifier)
                .combinedClickable(onClick = onTap, onLongClick = onLong).padding(horizontal = 6.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (p in m.parts) when {
                p.type.startsWith("image/") -> MmsImage(p.uri, Modifier.clip(KomaCorner(16.dp)).clickable { onImage(p.uri) })
                else -> Box(Modifier.clip(KomaCorner(14.dp)).background(Color.Black.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 10.dp)) {
                    BasicText(p.type.substringBefore('/').uppercase() + " ATTACHMENT", style = monoStyle(fg, 10, bold = true))
                }
            }
            if (m.body.isNotEmpty()) {
                val text = remember(m.body, fg) {
                    buildAnnotatedString {
                        for ((piece, isLink) in SmsLogic.pieces(m.body)) {
                            if (isLink) withLink(LinkAnnotation.Url(SmsLogic.openable(piece), TextLinkStyles(SpanStyle(textDecoration = TextDecoration.Underline)))) { append(piece) } else append(piece)
                        }
                    }
                }
                BasicText(text, style = bodyStyle(fg, 16), modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp))
            }
            Row(Modifier.padding(horizontal = 10.dp).align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                if (starred) { Glyph("star", fg.copy(alpha = 0.7f), 11.dp, 2f, filled = true); Spacer(Modifier.width(4.dp)) }
                val status = when {
                    m.failed -> "NOT SENT · TAP"
                    m.sending -> "SENDING"
                    mine && m.delivered -> "DELIVERED · " + SmsLogic.clock(m.date).uppercase()
                    else -> SmsLogic.clock(m.date).uppercase()
                }
                BasicText(status, style = monoStyle(fg.copy(alpha = 0.65f), 9))
            }
        }
        if (code != null) Pill("COPY $code", pal.tiles[1 % pal.tiles.size], pal.ink, height = 32) { copy(ctx, code, "Copied $code") }
        if (link != null && previews) LinkCard(state, SmsLogic.openable(link))
    }
}

@Composable
private fun MmsImage(uri: String, modifier: Modifier) {
    val ctx = LocalContext.current
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, uri) { value = withContext(Dispatchers.IO) { decode(ctx, uri, 900)?.asImageBitmap() } }
    val b = bmp
    if (b == null) Box(modifier.size(width = 220.dp, height = 160.dp).background(Color.Black.copy(alpha = 0.1f)))
    else Image(b, null, modifier.width(230.dp).aspectRatio((b.width.toFloat() / b.height).coerceIn(0.6f, 1.7f)), contentScale = ContentScale.Crop)
}

private object LinkPreviews {
    class Info(val title: String, val domain: String)
    private val cache = HashMap<String, Info?>()
    private val title = Regex("""(?is)<meta[^>]+property=["']og:title["'][^>]+content=["']([^"']+)["']|<meta[^>]+content=["']([^"']+)["'][^>]+property=["']og:title["']""")
    private val plain = Regex("""(?is)<title[^>]*>(.*?)</title>""")

    fun get(url: String): Info? {
        synchronized(cache) { if (cache.containsKey(url)) return cache[url] }
        val info = try {
            val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            c.connectTimeout = 4000; c.readTimeout = 4000; c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) KomaMessages")
            val head = c.inputStream.use { s -> val b = ByteArray(80 * 1024); val n = s.read(b).coerceAtLeast(0); String(b, 0, n, Charsets.UTF_8) }
            val t = title.find(head)?.let { it.groupValues[1].ifEmpty { it.groupValues[2] } } ?: plain.find(head)?.groupValues?.get(1)
            val host = java.net.URL(c.url.toString()).host.removePrefix("www.")
            t?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() }?.let { Info(android.text.Html.fromHtml(it, android.text.Html.FROM_HTML_MODE_LEGACY).toString(), host) }
        } catch (e: Exception) {
            null
        }
        synchronized(cache) { cache[url] = info }
        return info
    }
}

@Composable
private fun LinkCard(state: HomeState, url: String) {
    val pal = state.palette
    val uri = LocalUriHandler.current
    val info by produceState<LinkPreviews.Info?>(null, url) { value = withContext(Dispatchers.IO) { LinkPreviews.get(url) } }
    val i = info ?: return
    Column(Modifier.widthIn(max = 300.dp).clip(KomaCorner(16.dp)).background(surfaceColor(0.08f)).clickable { try { uri.openUri(url) } catch (e: Exception) { } }.padding(horizontal = 12.dp, vertical = 8.dp)) {
        BasicText(i.domain.uppercase(), style = monoStyle(pal.onGround.copy(alpha = 0.5f), 9, bold = true), maxLines = 1)
        BasicText(i.title, style = bodyStyle(pal.onGround, 14, medium = true), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------------------------------------
// The message box
// ---------------------------------------------------------------------------------------------

/** The box where a message is written, with the buttons for pictures, voice typing, SIM and scheduling. */
@Composable
internal fun ComposeBar(state: HomeState, host: AttachHost, text: String, onText: (String) -> Unit, enabled: Boolean, to: () -> List<String>, onSent: (List<String>) -> Unit, onScheduled: () -> Unit = {}) {
    val pal = state.palette
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val attached = remember { mutableStateListOf<SmsStore.Attachment>() }
    var sub by remember { mutableIntStateOf(-1) }
    val subs = remember { SmsStore.subscriptions(ctx) }
    val current = if (sub >= 0) sub else SubscriptionManager.getDefaultSmsSubscriptionId()
    val label = subs.firstOrNull { it.first == current }?.second ?: "SIM"

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(6)) { list -> list.forEach { attached += SmsStore.Attachment(it, ctx.contentResolver.getType(it) ?: "image/jpeg") } }
    var shot by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> val u = shot; if (ok && u != null) attached += SmsStore.Attachment(u, "image/jpeg") }
    val cameraPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) { val f = MmsFiles.create(ctx, "photo" + System.currentTimeMillis() + ".jpg", ByteArray(0)); val u = MmsFiles.uri(f.name); SmsStore.grant(ctx, u); shot = u; camera.launch(u) }
        else Toast.makeText(ctx, "Camera access is needed to take a picture", Toast.LENGTH_SHORT).show()
    }
    fun launchCamera() {
        if (ctx.checkSelfPermission(Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            val f = MmsFiles.create(ctx, "photo" + System.currentTimeMillis() + ".jpg", ByteArray(0)); val u = MmsFiles.uri(f.name); SmsStore.grant(ctx, u); shot = u; camera.launch(u)
        } else cameraPerm.launch(Manifest.permission.CAMERA)
    }

    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val said = r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (r.resultCode == android.app.Activity.RESULT_OK && !said.isNullOrBlank()) onText(if (text.isBlank()) said else text.trimEnd() + " " + said)
    }
    fun speak() {
        val i = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        try { voice.launch(i) } catch (e: Exception) { Toast.makeText(ctx, "Voice typing is not available on this phone", Toast.LENGTH_SHORT).show() }
    }

    fun send() {
        val list = to()
        if (list.isEmpty() || (text.isBlank() && attached.isEmpty())) return
        val body = text.trim()
        val files = attached.toList()
        onText(""); attached.clear()
        scope.launch {
            val ok = withContext(Dispatchers.IO) { if (files.isEmpty()) SmsStore.sendText(ctx, list, body, sub) else SmsStore.sendMms(ctx, list, body, files, sub) }
            if (!ok) Toast.makeText(ctx, SmsStore.lastError.ifBlank { "Could not send the message" }, Toast.LENGTH_LONG).show()
            onSent(list)
        }
    }

    // What the attach sheet (drawn by the page, above this box) does when a row is chosen.
    host.pick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }
    host.camera = { launchCamera() }
    host.hasText = { text.isNotBlank() && to().isNotEmpty() }
    host.schedule = { at ->
        SmsStore.schedule(ctx, to(), text.trim(), at, sub)
        onText("")
        onScheduled()
        Toast.makeText(ctx, "Scheduled for " + SmsLogic.dayLabel(at) + ", " + SmsLogic.clock(at), Toast.LENGTH_LONG).show()
    }

    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp, top = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (attached.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            attached.toList().forEach { a ->
                Box {
                    if (a.type.startsWith("image/")) MmsThumb(a.uri) else Box(Modifier.size(64.dp).clip(KomaCorner(14.dp)).background(surfaceColor(0.12f)), contentAlignment = Alignment.Center) { BasicText(a.type.substringBefore('/').uppercase(), style = monoStyle(pal.onGround, 9, bold = true)) }
                    Box(Modifier.align(Alignment.TopEnd).size(22.dp).clip(KomaCorner(8.dp)).background(Color.Black.copy(alpha = 0.6f)).clickable { attached.remove(a) }, contentAlignment = Alignment.Center) { Glyph("close", Color.White, 12.dp, 2.6f) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(48.dp).clip(KomaPill).background(surfaceColor(0.1f)).clickable { host.mode = 1 }, contentAlignment = Alignment.Center) { Glyph("plus", pal.onGround, 22.dp, 2.4f) }
            Row(Modifier.weight(1f).clip(KomaCorner(24.dp)).background(surfaceColor(0.1f)).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).padding(vertical = 6.dp)) { Field(text, onText, "Message", singleLine = false) }
                if (subs.size > 1) Pill(label, surfaceColor(0.14f), pal.onGround, height = 30) { val i = subs.indexOfFirst { it.first == current }; sub = subs[(i + 1) % subs.size].first }
                Box(Modifier.size(36.dp).clip(KomaPill).clickable { speak() }, contentAlignment = Alignment.Center) { Glyph("mic", pal.onGround.copy(alpha = 0.8f), 20.dp, 2f) }
            }
            val ready = enabled && (text.isNotBlank() || attached.isNotEmpty())
            Box(Modifier.size(48.dp).clip(KomaPill).background(if (ready) pal.tiles[0] else surfaceColor(0.1f)).clickable(enabled = ready) { send() }, contentAlignment = Alignment.Center) {
                Glyph("arrow", if (ready) pal.ink else pal.onGround.copy(alpha = 0.4f), 22.dp, 2.6f)
            }
        }
    }
}

/** What the plus button opens. It lives on the page, not inside [ComposeBar], so it can float over the page and above the message box. */
internal class AttachHost {
    /** 0 closed, 1 the list of things to attach, 2 the schedule picker. */
    var mode by mutableIntStateOf(0)
    val open get() = mode != 0
    var pick: () -> Unit = {}
    var camera: () -> Unit = {}
    var hasText: () -> Boolean = { false }
    var schedule: (Long) -> Unit = {}
}

@Composable
internal fun AttachSheet(state: HomeState, host: AttachHost) {
    val pal = state.palette
    val ctx = LocalContext.current
    if (host.mode == 1) Sheet({ host.mode = 0 }) {
        Group {
            ListRow("Pictures and videos", glyph = "pics", tint = pal.tiles[0], onClick = { host.mode = 0; host.pick() })
            ListRow("Camera", glyph = "cam", tint = pal.tiles[1 % pal.tiles.size], onClick = { host.mode = 0; host.camera() })
            ListRow("Schedule send", glyph = "clock", tint = pal.tiles[2 % pal.tiles.size], onClick = {
                if (host.hasText()) host.mode = 2 else { host.mode = 0; Toast.makeText(ctx, "Write the message first", Toast.LENGTH_SHORT).show() }
            })
        }
    }
    if (host.mode == 2) SchedulePicker(state, null, "SCHEDULE", { host.mode = 0 }) { host.mode = 0; host.schedule(it) }
}

/** Day and time pickers for a message that is sent later. [initial] is the time to start on, or null for an hour from now. */
@Composable
internal fun SchedulePicker(state: HomeState, initial: Long?, action: String, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val pal = state.palette
    val ctx = LocalContext.current
    val today = remember { java.time.LocalDate.now() }
    val start = remember { initial?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()) } }
    var day by remember { mutableIntStateOf(start?.let { java.time.temporal.ChronoUnit.DAYS.between(today, it.toLocalDate()).toInt().coerceIn(0, 13) } ?: 0) }
    var minute by remember { mutableIntStateOf(start?.let { it.hour * 60 + it.minute } ?: java.time.LocalTime.now().plusHours(1).let { it.hour * 60 + it.minute }) }
    fun at(): Long = today.plusDays(day.toLong()).atTime(minute / 60, minute % 60).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    Sheet(onDismiss) {
        BasicText("SCHEDULE SEND", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (i in 0 until 14) {
                val d = today.plusDays(i.toLong())
                val label = when (i) { 0 -> "TODAY"; 1 -> "TOMORROW"; else -> d.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.getDefault())).uppercase() }
                Pill(label, if (day == i) pal.tiles[0] else surfaceColor(0.12f), if (day == i) pal.ink else pal.onGround, height = 36) { day = i }
            }
        }
        TimeWheels(minute, app.koma.launcher.data.TimeFmt.is24()) { minute = it }
        Pill(action, pal.tiles[0], pal.ink, Modifier.fillMaxWidth(), height = 48) {
            val t = at()
            if (t <= System.currentTimeMillis()) Toast.makeText(ctx, "Pick a time in the future", Toast.LENGTH_SHORT).show() else onPick(t)
        }
    }
}

/** A message waiting to be sent, drawn at the bottom of its chat with its time under it. Tapping it opens [ScheduledMenu]. */
@Composable
private fun ScheduledBubble(state: HomeState, s: SmsMeta.Scheduled, onOpen: () -> Unit) {
    val pal = state.palette
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Column(
            Modifier.widthIn(max = 300.dp).clip(KomaCorner(22.dp)).background(pal.tiles[0].copy(alpha = 0.25f))
                .border(2.dp, pal.tiles[0].copy(alpha = 0.6f), KomaCorner(22.dp))
                .combinedClickable(onClick = onOpen, onLongClick = onOpen).padding(horizontal = 16.dp, vertical = 10.dp),
        ) { BasicText(s.text, style = bodyStyle(pal.onGround, 16)) }
        Row(Modifier.padding(end = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Glyph("clock", pal.onGround.copy(alpha = 0.55f), 12.dp, 2f)
            BasicText(("Scheduled / " + SmsLogic.dayLabel(s.at) + " " + SmsLogic.clock(s.at)).uppercase(), style = monoStyle(pal.onGround.copy(alpha = 0.55f), 9, bold = true))
        }
    }
}

/** What can be done with a waiting message: change its text or time, send it now, or cancel it. [onChanged] runs after any of them. */
@Composable
internal fun ScheduledMenu(state: HomeState, s: SmsMeta.Scheduled, onDismiss: () -> Unit, onChanged: () -> Unit) {
    val pal = state.palette
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var step by remember { mutableIntStateOf(0) }
    var text by remember { mutableStateOf(s.text) }
    when (step) {
        1 -> Sheet(onDismiss) {
            BasicText("EDIT MESSAGE", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true))
            Box(Modifier.fillMaxWidth().clip(KomaCorner(16.dp)).background(pal.onGround.copy(alpha = 0.08f)).padding(14.dp)) { Field(text, { text = it }, "Message", singleLine = false) }
            Pill("SAVE", pal.tiles[0], pal.ink, Modifier.fillMaxWidth(), height = 48) {
                if (text.isNotBlank()) { SmsStore.editScheduled(ctx, s.id, text.trim(), s.at); onChanged(); onDismiss() }
            }
        }
        2 -> SchedulePicker(state, s.at, "SAVE", onDismiss) { at -> SmsStore.editScheduled(ctx, s.id, s.text, at); onChanged(); onDismiss() }
        else -> Sheet(onDismiss) {
            BasicText(s.text, style = bodyStyle(pal.onGround.copy(alpha = 0.7f), 14), maxLines = 3, overflow = TextOverflow.Ellipsis)
            BasicText(("Sends " + SmsLogic.dayLabel(s.at) + ", " + SmsLogic.clock(s.at)).uppercase(), style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true))
            Group {
                ListRow("Edit message", glyph = "edit", tint = pal.tiles[0], onClick = { step = 1 })
                ListRow("Change time", glyph = "clock", tint = pal.tiles[1 % pal.tiles.size], onClick = { step = 2 })
                ListRow("Send now", glyph = "arrow", tint = pal.tiles[2 % pal.tiles.size], onClick = {
                    onDismiss()
                    scope.launch {
                        withContext(Dispatchers.IO) { SmsStore.takeScheduled(ctx, s.id)?.let { SmsStore.sendText(ctx, it.to, it.text, it.sub) } }
                        onChanged()
                    }
                })
                DeleteRow("Cancel schedule", "The message is discarded") { SmsStore.cancelScheduled(ctx, s.id); onChanged(); onDismiss() }
            }
        }
    }
}

@Composable
private fun MmsThumb(uri: Uri) {
    val ctx = LocalContext.current
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, uri) { value = withContext(Dispatchers.IO) { decode(ctx, uri.toString(), 200)?.asImageBitmap() } }
    val b = bmp
    if (b == null) Box(Modifier.size(64.dp).clip(KomaCorner(14.dp)).background(surfaceColor(0.12f)))
    else Image(b, null, Modifier.size(64.dp).clip(KomaCorner(14.dp)), contentScale = ContentScale.Crop)
}
