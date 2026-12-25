package app.koma.launcher.ui

import android.Manifest
import android.graphics.Bitmap
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.roundToInt
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import app.koma.launcher.data.PhoneEdit
import kotlinx.coroutines.launch
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.CallCenter
import app.koma.launcher.data.CallGroup
import app.koma.launcher.data.CallEntry
import app.koma.launcher.data.Blocking
import app.koma.launcher.data.ContactTrash
import app.koma.launcher.data.ContactDraft
import app.koma.launcher.data.PhoneLogic
import app.koma.launcher.data.PhoneSims
import app.koma.launcher.data.Sim
import app.koma.launcher.data.ContactStore
import app.koma.launcher.data.Duplicates
import app.koma.launcher.data.PhoneRole
import androidx.compose.runtime.LaunchedEffect
import app.koma.launcher.data.Contact
import app.koma.launcher.data.ContactPhotos
import app.koma.launcher.data.PhoneBook
import app.koma.launcher.data.PhoneData
import app.koma.launcher.data.TimeFmt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/** What the Phone app reads from the phone: the contacts, and the call log folded into lines. */
private class PhoneSnapshot(
    val book: PhoneBook, val calls: List<CallGroup>, val all: List<CallEntry>,
    val groups: List<ContactStore.GroupInfo> = emptyList(), val members: Map<Long, Set<Long>> = emptyMap(),
    /** Lower-case emails, websites, company and the like, by contact id, for searching. */
    val extra: Map<Long, String> = emptyMap(),
)

/** A contact being created or changed in the editor. */
/** A contact being saved that looks like one already saved: what was typed, and the saved contacts it matches. */
private class DupAsk(val e: EditorState, val d: ContactDraft, val matches: List<Duplicates.Member>, val sameName: Boolean)
private class EditorState(val contactId: Long?, val draft: ContactDraft, val title: String, val name: String = "", val photoUri: String? = null)

private sealed interface PhoneItem
private class Head(val text: String) : PhoneItem
/** A run of rows that share one card, with a hairline between them. */
private class Section(val rows: List<Entry>) : PhoneItem

private sealed interface Entry { val key: String }
private class CallEntryRow(val group: CallGroup, val contact: Contact?) : Entry { override val key = "c${group.first.id}" }
private class PersonEntry(val contact: Contact, val fav: Boolean) : Entry { override val key = (if (fav) "f" else "p") + contact.id }

/** The numbers a row stands for: the one called from, or all of a contact's. */
private fun Entry.numbers(): List<String> = when (this) {
    is CallEntryRow -> listOfNotNull(group.first.number.ifBlank { null })
    is PersonEntry -> contact.numbers.filter { it.isNotBlank() }
}
private fun Entry.contactOrNull(): Contact? = when (this) { is CallEntryRow -> contact; is PersonEntry -> contact }

/** Koma's Phone app: recents, favourites, contacts and the keypad. */
/** The pill shows History, Keypad, Contacts, Messages; the tabs keep their own numbers (0 history, 1 contacts, 2 keypad, 3 messages). */
private val NAV_ORDER = listOf(0, 2, 1, 3)

@Composable
fun PhoneApp(state: HomeState) {
    val pal = state.palette
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val granted = state.contactsGranted && state.callsGranted
    var tab by remember { mutableIntStateOf(listOf("recents", "contacts", "keypad", "messages").indexOf(state.prefs.phoneTab.let { if (it == "favs") "contacts" else it }).coerceAtLeast(0)) }
    // Kept here, above the pages that replace the list, so coming back from a contact lands where the list was left.
    val recentsList = androidx.compose.foundation.lazy.rememberLazyListState()
    val contactsList = androidx.compose.foundation.lazy.rememberLazyListState()
    var settings by remember { mutableStateOf(false) }
    var settingsSeg by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf<String?>(null) }
    var groupTitle by remember { mutableStateOf<String?>(null) }
    var editorPhoto by remember { mutableStateOf<Bitmap?>(null) }
    var cropBmp by remember { mutableStateOf<Bitmap?>(null) }
    var query by remember { mutableStateOf("") }
    var typed by remember { mutableStateOf("") }
    var openId by remember { mutableStateOf<Long?>(null) }
    var reload by remember { mutableIntStateOf(0) }
    var editor by remember { mutableStateOf<EditorState?>(null) }
    var dupAsk by remember { mutableStateOf<DupAsk?>(null) }
    var callerFor by remember { mutableStateOf<String?>(null) }
    var addMenu by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<String?>(null) }
    // The search box in Recents and Contacts opens from the button in the header.
    var searching by remember { mutableStateOf(false) }
    val msgs = remember { MessagesState() }
    // A page asked for from Messages settings (starred, scheduled, trash) shows on the Messages tab, so settings closes.
    androidx.compose.runtime.LaunchedEffect(msgs.page) { if (msgs.page != null) { settings = false; if (tab != 3) tab = 3 } }
    // Calls picked in Recents by a long press; while any are picked the list is in selection mode.
    val picked = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    var roleTick by remember { mutableIntStateOf(0) }
    val setUpRole = rememberRoleRequest { roleTick++ }
    val isDefault = remember(roleTick) { PhoneRole.isDefault(ctx) }
    // Recents follows the phone's call log, so a call made or received (or cleared) shows up at once.
    androidx.compose.runtime.DisposableEffect(granted) {
        val obs = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reload++ }
        }
        if (granted) try { ctx.contentResolver.registerContentObserver(android.provider.CallLog.Calls.CONTENT_URI, true, obs) } catch (e: Exception) { }
        // Contacts, groups and their details too, so the lists need no timer to stay current.
        if (granted) try { ctx.contentResolver.registerContentObserver(android.provider.ContactsContract.AUTHORITY_URI, true, obs) } catch (e: Exception) { }
        onDispose { ctx.contentResolver.unregisterContentObserver(obs) }
    }
    // Something outside the app (a tile, a tel: link, "add call") asked for a tab or a number.
    val req = state.phoneRequest
    var askFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(req) {
        if (req != null) {
            tab = when (req.tab) { "contacts", "favs" -> 1; "keypad" -> 2; "messages" -> 3; else -> 0 }
            if (req.tab == "messages") msgs.handle(req, ctx)
            if (req.number != null) typed = req.number
            if (req.ask) askFor = req.number
            openId = null; settings = false; editor = null; callerFor = null; addMenu = null; picking = null; expanded = null
            state.phoneRequest = null
        }
    }
    val byLast = state.prefs.phoneSort == "last"
    val fold = state.prefs.phoneGroup
    val data by produceState<PhoneSnapshot?>(null, granted, reload, byLast, fold) {
        if (!granted) {
            value = PhoneSnapshot(PhoneBook(emptyList()), emptyList(), emptyList())
            return@produceState
        }
        while (true) {
            awaitVisible()
            value = withContext(Dispatchers.IO) {
                val book = PhoneData.contacts(ctx, byLast)
                val rec = PhoneData.recents(ctx)
                PhoneSnapshot(book, PhoneData.group(rec, fold = fold), rec, ContactStore.groups(ctx), ContactStore.membership(ctx), ContactStore.searchIndex(ctx))
            }
            // Changes arrive through the observers above; this is only a safety net, so the phone is not woken every half minute for it.
            sleepOrResume(10 * 60_000L)
        }
    }

    // Calling and changing contacts each need a permission of their own, asked for only when first used.
    var pendingCall by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var simAsk by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    fun bookNow() = data?.book ?: PhoneBook(emptyList())
    fun whoOf(n: String) = PhoneSims.whoKey(bookNow().find(n), n)
    fun ring(n: String, video: Boolean, sim: android.telecom.PhoneAccountHandle?) { if (video) PhoneEdit.video(ctx, n, true, sim) else PhoneEdit.call(ctx, n, true, sim) }
    fun placeChecked(n: String, video: Boolean) {
        val c = PhoneSims.choose(ctx, state.prefs.callSim, video, whoOf(n))
        if (c.ask) simAsk = n to video else ring(n, video, c.sim?.handle)
    }
    val callPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        val n = pendingCall
        pendingCall = null
        val ok = res[Manifest.permission.CALL_PHONE] == true || PhoneEdit.canCall(ctx)
        if (n != null) { if (ok) placeChecked(n.first, n.second) else if (n.second) PhoneEdit.video(ctx, n.first, false) else PhoneEdit.call(ctx, n.first, false) }
    }
    fun place(n: String, video: Boolean = false) {
        if (n.isBlank()) return
        if (CallCenter.backToCallWith(ctx, n)) return
        if (PhoneEdit.canCall(ctx)) placeChecked(n, video)
        else { pendingCall = n to video; callPerm.launch(arrayOf(Manifest.permission.CALL_PHONE, Manifest.permission.READ_PHONE_STATE)) }
    }
    LaunchedEffect(askFor) { askFor?.let { askFor = null; place(it) } }
    var afterWrite by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val writePerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val a = afterWrite
        afterWrite = null
        a?.invoke(ok)
    }
    var afterCallEdit by remember { mutableStateOf<(() -> Unit)?>(null) }
    val callEditPerm = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val a = afterCallEdit
        afterCallEdit = null
        if (ok) a?.invoke() else Toast.makeText(ctx, "Allow call history changes to delete calls", Toast.LENGTH_SHORT).show()
    }
    fun deleteCallIds(ids: List<Long>) {
        val go: () -> Unit = {
            if (PhoneEdit.deleteCalls(ctx, ids)) { picked.clear(); reload++ }
            else Toast.makeText(ctx, "Could not delete these calls", Toast.LENGTH_SHORT).show()
        }
        if (PhoneEdit.canEditCalls(ctx)) go() else { afterCallEdit = go; callEditPerm.launch(Manifest.permission.WRITE_CALL_LOG) }
    }
    fun deleteCalls(calls: List<CallEntryRow>) = deleteCallIds(calls.flatMap { it.group.ids })
    fun blockNumbers(numbers: List<String>) {
        if (!Blocking.available(ctx)) { Toast.makeText(ctx, "Make Koma your Phone app to block numbers", Toast.LENGTH_SHORT).show(); return }
        val n = numbers.distinct().count { Blocking.block(ctx, it) }
        Toast.makeText(ctx, if (n > 0) "Blocked" else "Could not block", Toast.LENGTH_SHORT).show()
        picked.clear()
    }
    fun needWrite(action: (Boolean) -> Unit) {
        if (PhoneEdit.canWrite(ctx)) action(true) else { afterWrite = action; writePerm.launch(Manifest.permission.WRITE_CONTACTS) }
    }
    fun startNew(number: String? = null) = needWrite { ok ->
        if (ok) { editorPhoto = null; editor = EditorState(null, ContactDraft().let { if (number != null) it.withNumber(number) else it }, "New contact") }
    }
    fun startEdit(c: Contact, add: String? = null) = needWrite { ok ->
        if (ok) scope.launch {
            val d = withContext(Dispatchers.IO) { ContactStore.load(ctx, c.id, forEdit = true) }
            if (d == null) Toast.makeText(ctx, "This contact cannot be edited here", Toast.LENGTH_SHORT).show()
            else { editorPhoto = null; editor = EditorState(c.id, if (add != null) d.withNumber(add) else d, if (add != null) "Add number" else "Edit contact", c.name, c.photoFull ?: c.photo) }
        }
    }
    /** Saves the editor. Unless [checked], a contact that looks like one already saved is first put to the person: merge or keep apart. */
    fun saveEditor(e: EditorState, d: ContactDraft, checked: Boolean = false, mergeWith: List<Duplicates.Member> = emptyList(), keepNewName: Boolean = false) {
        scope.launch {
            if (!checked) {
                val found = withContext(Dispatchers.IO) {
                    // An edit only asks about matches it has just created, not about duplicates that were already there.
                    val before = if (e.contactId != null) Duplicates.matchesFor(ctx, e.draft, e.contactId).map { it.id }.toSet() else emptySet()
                    Duplicates.matchesFor(ctx, d, e.contactId).filter { it.id !in before }
                }
                if (found.isNotEmpty()) { dupAsk = DupAsk(e, d, found, Duplicates.sameName(found.first().name, d.displayName)); return@launch }
            }
            val photo = editorPhoto
            val ok = withContext(Dispatchers.IO) {
                var id: Long? = null
                if (mergeWith.isEmpty()) id = if (e.contactId == null) ContactStore.create(ctx, d) else if (ContactStore.update(ctx, e.contactId, d)) e.contactId else null
                else if (e.contactId == null) {
                    // Nothing new is made: what was typed is folded into the saved contact, and any other copies of it are removed.
                    val target = mergeWith.first()
                    if (Duplicates.merge(ctx, target.id, mergeWith.drop(1), extra = d, useExtraName = keepNewName)) id = target.id
                } else if (ContactStore.update(ctx, e.contactId, d)) {
                    val me = Duplicates.Member(e.contactId, d.displayName, d.phones.map { it.value }, null)
                    // Keeping this contact's name keeps this contact; keeping the saved name keeps the first saved one.
                    if (keepNewName) { if (Duplicates.merge(ctx, e.contactId, mergeWith)) id = e.contactId }
                    else if (Duplicates.merge(ctx, mergeWith.first().id, mergeWith.drop(1) + me)) id = mergeWith.first().id
                }
                if (id != null && photo != null) {
                    val toPhone = PhoneEdit.setPhoto(ctx, Contact(id, PhoneEdit.lookupKey(ctx, id), "", emptyList(), false, null), photo)
                    if (!toPhone) withContext(Dispatchers.Main) { Toast.makeText(ctx, "Photo kept in Koma only", Toast.LENGTH_SHORT).show() }
                }
                id != null
            }
            if (ok) { editor = null; editorPhoto = null; reload++; Toast.makeText(ctx, "Saved", Toast.LENGTH_SHORT).show() }
            else Toast.makeText(ctx, "Could not save this contact", Toast.LENGTH_SHORT).show()
        }
    }
    fun deleteContacts(people: List<Contact>) {
        needWrite { ok ->
            if (!ok) { Toast.makeText(ctx, "Allow contact changes to delete", Toast.LENGTH_SHORT).show(); return@needWrite }
            scope.launch {
                val done = withContext(Dispatchers.IO) { people.distinctBy { it.id }.count { c -> ContactTrash.add(ctx, c.id, c.name); ContactStore.delete(ctx, c.id) } }
                picked.clear(); reload++
                Toast.makeText(ctx, if (done > 0) "Moved to trash for 30 days" else "Could not delete", Toast.LENGTH_SHORT).show()
            }
        }
    }
    fun deleteContact(id: Long) {
        scope.launch {
            val name = bookNow().contacts.firstOrNull { it.id == id }?.name.orEmpty()
            // A copy goes to the trash first, so the contact can be put back from Phone settings.
            val ok = withContext(Dispatchers.IO) { ContactTrash.add(ctx, id, name); ContactStore.delete(ctx, id) }
            if (ok) { editor = null; openId = null; reload++; Toast.makeText(ctx, "Moved to trash for 30 days", Toast.LENGTH_SHORT).show() } else Toast.makeText(ctx, "Could not delete this contact", Toast.LENGTH_SHORT).show()
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        // Some pickers also report "nothing chosen" when their pop-up is closed after a pick: that must not undo the crop screen.
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { PhoneEdit.decode(ctx, uri, 1600) }
            if (bmp == null) Toast.makeText(ctx, "That picture could not be read", Toast.LENGTH_SHORT).show() else cropBmp = bmp
        }
    }

    val snap = data
    val shown = openId?.let { id -> snap?.book?.contacts?.firstOrNull { it.id == id } }
    BackHandler(enabled = openId != null) { openId = null }
    BackHandler(enabled = settings) { settings = false }
    val toCrop = cropBmp
    val ed = editor
    // Once any page has been opened over the list, coming back to it eases in too.
    var visited by remember { mutableStateOf(false) }
    val onSubpage = ed != null || shown != null || settings || msgs.overlay
    LaunchedEffect(onSubpage) { if (onSubpage) visited = true }
    if (ed != null) {
        val accounts = remember(ed) { ContactStore.accounts(ctx) }
        val allGroups = remember(ed) { ContactStore.groups(ctx) }
        PageEnter { Box(Modifier.fillMaxSize()) {
            ContactEditor(
                state, ed.title, ed.draft, accounts, allGroups, ed.name, ed.photoUri, editorPhoto,
                onPickPhoto = { picker.launch("image/*") },
                onNewGroup = { t, acc -> ContactStore.createGroup(ctx, t, acc) },
                onClose = { editor = null; editorPhoto = null },
                onSave = { saveEditor(ed, it) },
                onDelete = ed.contactId?.let { id -> { state.confirm("Delete ${ed.name.ifBlank { "this contact" }}?", "Kept in trash for 30 days.") { deleteContact(id) } } },
            )
            dupAsk?.let { q ->
                val first = q.matches.first()
                val mine = q.d.displayName.ifBlank { "this contact" }
                Sheet(onDismiss = { dupAsk = null }, float = true) {
                    BasicText(if (q.sameName) "Already in your contacts" else "This number is already saved", style = dispStyle(pal.onGround, 22))
                    BasicText(
                        if (q.sameName) "A contact called ${first.name} exists. Merge to keep every number in one contact, or keep them apart."
                        else "It belongs to ${first.name}. Merge and pick a name to keep, or keep them apart.",
                        style = bodyStyle(pal.onGround.copy(alpha = 0.7f), 14),
                    )
                    Group {
                        q.matches.forEach { m ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(m.name, m.photo, 40.dp)
                                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                                    BasicText(m.name, style = bodyStyle(pal.onGround, 15, medium = true), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    BasicText(m.numbers.joinToString("  ·  "), style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10), maxLines = 2)
                                }
                            }
                        }
                    }
                    fun go(keepNew: Boolean?) { dupAsk = null; if (keepNew == null) saveEditor(q.e, q.d, checked = true) else saveEditor(q.e, q.d, checked = true, mergeWith = q.matches, keepNewName = keepNew) }
                    if (q.sameName) Pill("MERGE INTO ${first.name.uppercase()}", pal.tiles[0], pal.ink, Modifier.fillMaxWidth(), height = 48) { go(false) }
                    else {
                        Pill("MERGE · KEEP ${first.name.uppercase()}", pal.tiles[0], pal.ink, Modifier.fillMaxWidth(), height = 48) { go(false) }
                        Pill("MERGE · KEEP ${mine.uppercase()}", pal.tiles[0], pal.ink, Modifier.fillMaxWidth(), height = 48) { go(true) }
                    }
                    Pill("KEEP SEPARATE", surfaceColor(0.12f), pal.onGround, Modifier.fillMaxWidth(), height = 48) { go(null) }
                }
            }
            if (toCrop != null) PhotoCrop(toCrop, pal, onCancel = { cropBmp = null }) { square ->
                cropBmp = null
                editorPhoto = square
            }
        } }
        return
    }
    if (msgs.overlay) {
        MessagesOverlay(state, msgs, snap?.book)
        return
    }
    if (settings) {
        PageEnter { PhoneSettings(state, snap?.book, msgs, settingsSeg, onChanged = { reload++ }) { settings = false } }
        return
    }
    if (shown != null) {
        val tails = remember(shown) { shown.numbers.map { PhoneData.tail(it) }.toSet() }
        val entries = remember(snap, shown) { snap?.all?.filter { PhoneData.tail(it.number) in tails }.orEmpty() }
        PageEnter { Box(Modifier.fillMaxSize()) {
        ContactDetail(
            state, shown, entries,
            onBack = { openId = null },
            onCall = { place(it) },
            onVideo = { place(it, true) },
            onClearCalls = { ids -> state.confirm("Delete call history with ${shown.name}?", "${ids.size} call${if (ids.size == 1) "" else "s"} will be removed from the phone's call log too.") { deleteCallIds(ids) } },
            onEdit = { startEdit(shown) },
            onBlock = if (Blocking.available(ctx)) ({
                val n = shown.numbers.count { Blocking.block(ctx, it) }
                Toast.makeText(ctx, if (n > 0) "Blocked" else "Could not block", Toast.LENGTH_SHORT).show()
            }) else null,
            onStar = { on -> needWrite { ok -> if (ok) { if (PhoneEdit.setStarred(ctx, shown.id, on)) reload++ else Toast.makeText(ctx, "Could not change this contact", Toast.LENGTH_SHORT).show() } } },
        )
        simAsk?.let { (num, video) ->
            SimSheet(state, num, whoOf(num), bookNow().find(num)?.name, video, onDismiss = { simAsk = null }) { sim -> simAsk = null; ring(num, video, sim?.handle) }
        }
        } }
        return
    }

    PageEnter(animate = visited, fromRight = false) {
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    AppPage(
        title = "Phone",
        sub = if (tab == 3) (if (msgs.selecting) "${msgs.selected.size} selected" else "") else if (picked.isNotEmpty()) "${picked.size} selected" else "",
        onBack = { if (picked.isNotEmpty()) picked.clear() else if (!(tab == 3 && msgs.back())) state.exitApp() },
        actions = {
            if ((tab == 0 || tab == 1) && picked.isEmpty()) CircleBtn("search", accent = searching || query.isNotEmpty()) { if (searching || query.isNotEmpty()) { searching = false; query = "" } else searching = true }
            if (tab == 1 && picked.isEmpty()) CircleBtn("plus") { startNew() }
            if (tab == 3) MessagesActions(msgs) { settingsSeg = 1; settings = true }
            else if (picked.isNotEmpty()) {
                val allCalls = snap?.let { buildItems(it, tab, query.trim(), groupTitle) }.orEmpty().filterIsInstance<Section>().flatMap { it.rows }.map { it.key }
                val all = allCalls.isNotEmpty() && picked.size >= allCalls.size
                CircleBtn("check", accent = all) { picked.clear(); if (!all) picked.addAll(allCalls) }
                CircleBtn("close") { picked.clear() }
            }
            else CircleBtn("settings") { settingsSeg = if (tab == 3) 1 else 0; settings = true }
        },
        nav = if ((msgs.selecting && tab == 3) || picked.isNotEmpty()) null else ({ PillNav(listOf("recents" to "RECENTS", "keypad" to "KEYPAD", "contacts" to "CONTACTS", "bubble" to "MESSAGES"), NAV_ORDER.indexOf(tab)) { tab = NAV_ORDER[it]; query = ""; searching = false; expanded = null; msgs.clearSelection() } }),
        floating = true,
    ) {
        if (tab == 3) {
            MessagesTab(state, msgs, data?.book) { place(it) }
            return@AppPage
        }
        if (!granted) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = LocalHeaderInset.current, bottom = LocalFooterInset.current), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PageHero("BUILT IN", "Koma Phone", "Recents, favourites and contacts.", pal.tiles[0])
                ListRow("Contacts", "To show names and photos", "users", pal.tiles[1 % pal.tiles.size], onClick = { state.request(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG) },
                    trailing = { Pill(if (state.contactsGranted) "ALLOWED" else "ALLOW", pal.tiles[0], pal.ink, height = 32) { state.request(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG) } })
                ListRow("Call history", "To show recent calls", "clock", pal.tiles[2 % pal.tiles.size], onClick = { state.request(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG) },
                    trailing = { Pill(if (state.callsGranted) "ALLOWED" else "ALLOW", pal.tiles[0], pal.ink, height = 32) { state.request(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG) } })
            }
            return@AppPage
        }
        if (snap == null) return@AppPage
        if (tab == 2) {
            Dialer(snap.book, typed, { typed = it }, pal, rightHand = state.prefs.sliderSide == "right", onCall = { place(it) }, onVideo = { place(it, true) }, onAdd = { addMenu = it })
            return@AppPage
        }
        // A group that was deleted no longer filters the list.
        LaunchedEffect(snap.groups) { if (groupTitle != null && snap.groups.none { it.title == groupTitle }) groupTitle = null }
        val q = query.trim()
        val rows: List<PhoneItem> = remember(snap, tab, q, groupTitle) { buildItems(snap, tab, q, groupTitle) }
        val entries = remember(rows) { rows.filterIsInstance<Section>().flatMap { it.rows } }
        val pickedRows = entries.filter { it.key in picked }
        BackHandler(enabled = picked.isNotEmpty()) { picked.clear() }
        val listState = if (tab == 0) recentsList else contactsList
        // The rows before the first day or letter, so a position in the list can be turned back into its heading.
        val lead = (if (tab == 0 && !isDefault && !state.prefs.phoneRoleHide) 1 else 0) + (if (searching || query.isNotEmpty()) 1 else 0) +
            (if (tab == 0 && q.isNotEmpty()) 1 else 0) + (if (tab == 1 && snap.groups.isNotEmpty()) 1 else 0) + (if (rows.isEmpty()) 1 else 0)
        Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize(), state = listState,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(top = LocalHeaderInset.current, bottom = LocalFooterInset.current + 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (tab == 0 && !isDefault && !state.prefs.phoneRoleHide) item {
                RoleCard(pal, "Use Koma's call screen, block numbers and decline with a message.", setUpRole, onClose = { state.prefs.phoneRoleHide = true })
            }
            if (searching || query.isNotEmpty()) item { SearchField(query, { query = it }, if (tab == 0) "Search calls" else "Search contacts", autoFocus = query.isEmpty()) }
            if (tab == 0 && q.isNotEmpty()) item {
                BasicText(if (entries.isEmpty()) "NO MATCHES" else "${entries.size} ${if (entries.size == 1) "CALL" else "CALLS"} MATCH", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true), modifier = Modifier.padding(start = 6.dp))
            }
            if (tab == 1 && snap.groups.isNotEmpty()) item {
                val titles = snap.groups.map { it.title }.distinct()
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("ALL", if (groupTitle == null) pal.tiles[0] else surfaceColor(0.12f), if (groupTitle == null) pal.ink else pal.onGround, height = 34) { groupTitle = null }
                    titles.forEach { t ->
                        val on = groupTitle == t
                        Pill(t.uppercase(), if (on) pal.tiles[0] else surfaceColor(0.12f), if (on) pal.ink else pal.onGround, height = 34) { groupTitle = if (on) null else t }
                    }
                }
            }
            if (rows.isEmpty()) item {
                val msg = when {
                    tab == 0 -> if (q.isNotEmpty()) "No calls match" else "No calls yet"
                    q.isNotEmpty() -> "No contact matches"
                    else -> "No contacts"
                }
                Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                    BasicText(msg.uppercase(), style = monoStyle(pal.onGround.copy(alpha = 0.5f), 11, bold = true))
                }
            }
            items(rows) { item ->
                when (item) {
                    is Head -> BasicText(item.text.uppercase(), style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true), modifier = Modifier.padding(start = 6.dp, top = 12.dp))
                    is Section -> SectionCard(
                        item.rows, expanded, picked, pal,
                        onToggle = { k -> expanded = if (expanded == k) null else k },
                        onPick = { k -> expanded = null; if (k in picked) picked.remove(k) else picked.add(k) },
                        onCall = { place(it) }, onVideo = { place(it, true) },
                        onMessage = { PhoneEdit.message(ctx, it) }, onInfo = { id, n -> if (id != null) openId = id else callerFor = n },
                    )
                }
            }
        }
        FastScroll(
            listState, state.prefs.sliderSide == "right", top = LocalHeaderInset.current, bottom = LocalFooterInset.current,
            label = { idx ->
                var i = (idx - lead).coerceIn(0, (rows.size - 1).coerceAtLeast(0))
                while (i > 0 && rows[i] !is Head) i--
                (rows.getOrNull(i) as? Head)?.text?.let { if (tab == 1) it.take(1).uppercase().let { l -> if (it == "Favourites") "★" else l } else it.uppercase() }.orEmpty()
            },
        )
        if (picked.isNotEmpty()) {
            val one = pickedRows.singleOrNull()?.takeIf { it.numbers().isNotEmpty() }
            val acts = mutableListOf<Triple<String, String, () -> Unit>>()
            if (one != null) {
                val n = one.numbers().first()
                acts += Triple("phone", "Call") { picked.clear(); place(n) }
                acts += Triple("bubble", "Text") { picked.clear(); PhoneEdit.message(ctx, n) }
                if (one is CallEntryRow && one.contact == null) acts += Triple("personadd", "Add contact") { picked.clear(); addMenu = n }
            }
            acts += Triple("share", "Share") {
                val text = pickedRows.map { r -> (listOfNotNull(r.contactOrNull()?.name) + r.numbers()).joinToString("\n") }.distinct().joinToString("\n\n")
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
                try { ctx.startActivity(android.content.Intent.createChooser(send, null).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
                picked.clear()
            }
            acts += Triple("copy", "Copy") {
                val text = pickedRows.flatMap { it.numbers() }.distinct().joinToString("\n")
                ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Numbers", text))
                Toast.makeText(ctx, "Copied", Toast.LENGTH_SHORT).show()
                picked.clear()
            }
            if (tab == 0) acts += Triple("block", "Block") { blockNumbers(pickedRows.flatMap { it.numbers() }) }
            else {
                // The contact card has Block already; here a long press offers the favourite star instead.
                val people = pickedRows.filterIsInstance<PersonEntry>().map { it.contact }
                val allFav = people.isNotEmpty() && people.all { it.starred }
                acts += Triple(if (allFav) "starslash" else "star", if (allFav) "Unfavourite" else "Favourite") {
                    needWrite { ok ->
                        if (!ok) { Toast.makeText(ctx, "Allow contact changes first", Toast.LENGTH_SHORT).show(); return@needWrite }
                        val done = people.count { PhoneEdit.setStarred(ctx, it.id, !allFav) }
                        picked.clear(); reload++
                        Toast.makeText(ctx, if (done > 0) (if (allFav) "Removed from favourites" else "Added to favourites") else "Could not change this", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            acts += Triple("trash", "Delete") {
                if (tab == 0) {
                    val calls = pickedRows.filterIsInstance<CallEntryRow>()
                    val n = calls.sumOf { it.group.ids.size }
                    state.confirm(if (n == 1) "Delete this call?" else "Delete $n calls?", "This can't be undone.") { deleteCalls(calls) }
                } else {
                    val people = pickedRows.filterIsInstance<PersonEntry>().map { it.contact }
                    state.confirm(
                        if (people.size == 1) "Delete ${people[0].name}?" else "Delete ${people.size} contacts?",
                        "Kept in trash for 30 days.",
                    ) { deleteContacts(people) }
                }
            }
            ActionPill(acts, Modifier.align(Alignment.BottomCenter))
        }
        }
    }
    }
    callerFor?.let { num ->
        val tail = PhoneData.tail(num)
        val entries = remember(snap, num) { snap?.all?.filter { PhoneData.tail(it.number) == tail }.orEmpty() }
        CallerSheet(
            state, num, entries, onDismiss = { callerFor = null },
            onCall = { callerFor = null; place(num) }, onText = { PhoneEdit.message(ctx, num) }, onAdd = { callerFor = null; addMenu = num },
        )
    }
    addMenu?.let { num ->
        Sheet(onDismiss = { addMenu = null }) {
            BasicText(num, style = dispStyle(pal.onGround, 26), maxLines = 1)
            Pill("CREATE NEW CONTACT", pal.tiles[0], pal.ink, Modifier.fillMaxWidth(), height = 48) { addMenu = null; startNew(num) }
            Pill("ADD TO EXISTING CONTACT", surfaceColor(0.14f), pal.onGround, Modifier.fillMaxWidth(), height = 48) { addMenu = null; picking = num }
        }
    }
    picking?.let { num ->
        ContactPicker(state, snap?.book ?: PhoneBook(emptyList()), onDismiss = { picking = null }) { c -> picking = null; startEdit(c, num) }
    }
    simAsk?.let { (num, video) ->
        SimSheet(state, num, whoOf(num), bookNow().find(num)?.name, video, onDismiss = { simAsk = null }) { sim -> simAsk = null; ring(num, video, sim?.handle) }
    }
    }
}

/** Which SIM to call on: one row for each, and a switch to remember the choice as the setting. */
@Composable
private fun SimSheet(state: HomeState, number: String, who: String, name: String?, video: Boolean, onDismiss: () -> Unit, onPick: (Sim?) -> Unit) {
    val pal = state.palette
    val ctx = LocalContext.current
    val sims = remember { PhoneSims.usable(ctx, video) }
    var keep by remember { mutableStateOf(false) }
    Sheet(onDismiss = onDismiss) {
        BasicText(if (video) "VIDEO CALL WITH" else "CALL WITH", style = monoStyle(pal.onGround.copy(alpha = 0.6f), 11, bold = true))
        BasicText(number, style = dispStyle(pal.onGround, 24), maxLines = 1)
        Group {
            sims.forEachIndexed { i, sim ->
                ListRow(sim.title, listOfNotNull(sim.number, if (video) sim.videoText else null).joinToString("  ·  "), if (video) "vcam" else "phone", pal.tiles[i % pal.tiles.size], onClick = {
                    if (keep) PhoneSims.setForWho(ctx, who, sim.key)
                    onPick(sim)
                })
            }
        }
        SwitchRow(if (name != null) "Remember for $name" else "Remember for this number", "Change it later on the contact's page", keep) { keep = it }
    }
}

/** True when [q] fits the contact: every word of it appears in the name, email, website, company, nickname, address or note, or its digits are part of a number. */
private fun contactMatches(c: Contact, snap: PhoneSnapshot, q: String): Boolean {
    val digits = q.filter { it.isDigit() }
    val numeric = digits.isNotEmpty() && q.all { it.isDigit() || it.isWhitespace() || it == '+' || it == '-' || it == '(' || it == ')' }
    // Something that looks like a phone number is looked for in the numbers; anything else in the name and the other details.
    if (numeric) return c.numbers.any { n -> n.filter { it.isDigit() }.contains(digits) }
    val hay = c.name.lowercase() + " " + snap.extra[c.id].orEmpty()
    return q.lowercase().split(' ').filter { it.isNotEmpty() }.all { it in hay }
}

private fun buildItems(snap: PhoneSnapshot, tab: Int, q: String, group: String? = null): List<PhoneItem> {
    val out = ArrayList<PhoneItem>()
    if (tab == 0) {
        var day = ""
        var run = ArrayList<Entry>()
        fun flush() { if (run.isNotEmpty()) { out += Section(run); run = ArrayList() } }
        val digitsQ = q.filter { it.isDigit() }
        for (g in snap.calls) {
            if (q.isNotEmpty()) {
                val person = snap.book.find(g.first.number)
                val n = g.first.number
                if (!(person?.let { contactMatches(it, snap, q) } ?: false) && !g.first.name.contains(q, ignoreCase = true) && !n.contains(q) && !(digitsQ.isNotEmpty() && n.filter { it.isDigit() }.contains(digitsQ))) continue
            }
            val d = PhoneData.dayLabel(g.first.date)
            if (d != day) { flush(); out += Head(d); day = d }
            run += CallEntryRow(g, snap.book.find(g.first.number))
        }
        flush()
        return out
    }
    // Contacts: favourites first, then one card for each letter.
    val digits = q.filter { it.isDigit() }
    val favs = snap.book.favourites
    val inGroup: Set<Long>? = group?.let { t -> snap.groups.filter { it.title == t }.map { it.id }.toSet() }
    if (q.isEmpty() && group == null && favs.isNotEmpty()) {
        out += Head("Favourites")
        out += Section(favs.map { PersonEntry(it, true) })
    }
    var letter = ' '
    var run = ArrayList<Entry>()
    for (c in snap.book.contacts) {
        if (q.isNotEmpty() && !contactMatches(c, snap, q)) continue
        if (inGroup != null && snap.members[c.id].orEmpty().none { it in inGroup }) continue
        val l = c.name.firstOrNull { it.isLetter() }?.uppercaseChar() ?: '#'
        if (l != letter) {
            if (run.isNotEmpty()) out += Section(run)
            run = ArrayList()
            out += Head(l.toString())
            letter = l
        }
        run += PersonEntry(c, false)
    }
    if (run.isNotEmpty()) out += Section(run)
    return out
}

/**
 * A picture of a contact: their photo (the full-size one for large pictures, decoded at the size shown so it stays sharp),
 * or their initials on a colour picked from their name. Edges are cut by the layer, which smooths them.
 */
@Composable
fun Avatar(name: String, photo: String?, size: Dp, photoFull: String? = null) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val density = LocalDensity.current.density
    val uri = if (size >= 56.dp) photoFull ?: photo else photo
    val px = (size.value * density).toInt().coerceIn(64, 1024)
    val ver = ContactPhotos.version.intValue
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, uri, px, ver) {
        value = if (uri == null) null else withContext(Dispatchers.IO) { ContactPhotos.load(ctx, uri, px)?.asImageBitmap() }
    }
    val tint = pal.tiles[abs(name.hashCode()) % pal.tiles.size]
    val shape = KomaCorner(size * 0.34f)
    Box(Modifier.size(size).graphicsLayer { this.shape = shape; clip = true }.background(tint), contentAlignment = Alignment.Center) {
        val img = bmp
        if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.High)
        else {
            val ini = PhoneData.initials(name)
            if (ini.isEmpty()) Glyph("phone", pal.ink, size * 0.44f, 2f)
            else BasicText(ini, style = dispStyle(pal.ink, (size.value * 0.38f).toInt()))
        }
    }
}

/** Missed calls are named in red, as on any phone. */
private val MissedRed = Color(0xFFE5484D)

private class EntryInfo(val name: String, val number: String, val sub: String, val time: String?, val missed: Boolean, val numbers: List<String>, val contact: Contact?, val entry: CallEntry? = null)

private fun entryInfo(e: Entry): EntryInfo = when (e) {
    is CallEntryRow -> {
        val g = e.group.first
        val time = Instant.ofEpochMilli(g.date).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(TimeFmt.pattern()))
        val sub = buildString {
            append(PhoneData.typeLabel(g.type, g.video, g.seconds))
            if (e.group.count > 1) append(" ×${e.group.count}")
            if (g.seconds > 0 && (g.type == PhoneData.INCOMING || g.type == PhoneData.OUTGOING)) append(" · ${PhoneData.duration(g.seconds)}")
        }
        EntryInfo(
            e.contact?.name ?: g.name.ifEmpty { g.number.ifEmpty { "Private number" } }, g.number, sub, time,
            g.type == PhoneData.MISSED,
            e.contact?.numbers ?: listOfNotNull(g.number.ifBlank { null }), e.contact, g,
        )
    }
    is PersonEntry -> EntryInfo(e.contact.name, e.contact.numbers.firstOrNull().orEmpty(), e.contact.numbers.firstOrNull().orEmpty() + if (e.contact.numbers.size > 1) " · +${e.contact.numbers.size - 1}" else "", null, false, e.contact.numbers, e.contact)
}

/** One card holding a run of rows. Tapping a row opens it out to show what can be done: call, message, video, details. */
@Composable
private fun SectionCard(
    rows: List<Entry>, expanded: String?, picked: List<String>, pal: Palette,
    onToggle: (String) -> Unit, onPick: (String) -> Unit, onCall: (String) -> Unit, onVideo: (String) -> Unit, onMessage: (String) -> Unit, onInfo: (Long?, String) -> Unit,
) {
    Column(Modifier.fillMaxWidth().clip(KomaCorner(20.dp)).background(surfaceColor())) {
        rows.forEachIndexed { i, e ->
            val open = expanded == e.key
            val chosen = e.key in picked
            val divider = i > 0 && !open && !(chosen && rows[i - 1].key in picked) && expanded != rows[i - 1].key
            val info = remember(e) { entryInfo(e) }
            val tint by animateFloatAsState(if (open) 0.11f else 0f, tween(260, easing = FastOutSlowInEasing), label = "rowTint")
            val inset by animateDpAsState(if (open) 6.dp else 0.dp, tween(260, easing = FastOutSlowInEasing), label = "rowInset")
            Column(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = inset / 2).clip(if (open || inset > 0.dp) KomaCorner(18.dp) else androidx.compose.ui.graphics.RectangleShape).background(pal.tiles[0].copy(alpha = if (chosen) 0.16f else tint))) {
                SwipeActions(e is CallEntryRow && info.number.isNotBlank() && !open && picked.isEmpty(), pal, "phone", "CALL", "bubble", "TEXT", { onCall(info.number) }, { onMessage(info.number) }) {
                Column {
                // The hairline moves with the row, so a pull panel behind it fills the whole row, edge to edge.
                if (divider) Box(Modifier.fillMaxWidth().padding(start = 62.dp).height(1.dp).background(pal.onGround.copy(alpha = 0.08f)))
                Row(
                    Modifier.fillMaxWidth()
                        .combinedClickable(onClick = { if (picked.isNotEmpty()) onPick(e.key) else onToggle(e.key) }, onLongClick = { onPick(e.key) })
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        if (chosen) Box(Modifier.size(38.dp).clip(KomaCorner(13.dp)).background(pal.tiles[0]), contentAlignment = Alignment.Center) { Glyph("check", pal.ink, 20.dp, 2.6f) }
                        else Avatar(info.name, info.contact?.photo, 38.dp, info.contact?.photoFull)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            BasicText(info.name, style = bodyStyle(if (info.missed) MissedRed else pal.onGround, 15, medium = true), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            info.entry?.let { CallTypeIcon(it.type, it.video, it.seconds, pal.onGround.copy(alpha = 0.6f), 13.dp); Spacer(Modifier.width(5.dp)) }
                            BasicText(info.sub, style = bodyStyle(pal.onGround.copy(alpha = 0.6f), 12), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (e is CallEntryRow && info.number.isNotBlank()) AnimatedVisibility(open, enter = expandVertically(tween(260, easing = FastOutSlowInEasing)) + fadeIn(tween(200, 60)), exit = shrinkVertically(tween(200, easing = FastOutSlowInEasing)) + fadeOut(tween(100))) {
                            BasicText(info.number, style = bodyStyle(pal.onGround.copy(alpha = 0.6f), 12), maxLines = 1)
                        }
                    }
                    if (info.time != null) BasicText(info.time, style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10), maxLines = 1)
                }
                }
                }
                AnimatedVisibility(
                    open && info.number.isNotBlank(),
                    enter = expandVertically(tween(300, easing = FastOutSlowInEasing)) + fadeIn(tween(240, 80)),
                    exit = shrinkVertically(tween(220, easing = FastOutSlowInEasing)) + fadeOut(tween(120)),
                ) {
                    Column(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 2.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            EntryAction("phone", "CALL", pal, primary = true) { onCall(info.number) }
                            EntryAction("bubble", "TEXT", pal) { onMessage(info.number) }
                            EntryAction("vcam", "VIDEO", pal) { onVideo(info.number) }
                            EntryAction("person", "INFO", pal) { onInfo(info.contact?.id, info.number) }
                        }
                        if (info.numbers.size > 1) Column(Modifier.fillMaxWidth().clip(KomaCorner(14.dp)).background(pal.onGround.copy(alpha = 0.06f))) {
                            info.numbers.forEachIndexed { ni, n ->
                                if (ni > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).height(1.dp).background(pal.onGround.copy(alpha = 0.08f)))
                                Row(Modifier.fillMaxWidth().clickable { onCall(n) }.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                                    BasicText(n, style = bodyStyle(pal.onGround.copy(alpha = 0.85f), 14), modifier = Modifier.weight(1f))
                                    Glyph("phone", pal.onGround.copy(alpha = 0.45f), 16.dp, 1.8f)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * A row that can be pulled sideways: right runs [onStart], left runs [onEnd]. As it moves, a panel opens behind it with
 * the action's icon and name; past the trigger distance the panel fills with colour, the icon pops and the phone ticks, which
 * says "let go now". The row follows the finger with growing resistance and springs back. With [enabled] false it is just [content].
 */
@Composable
internal fun SwipeActions(
    enabled: Boolean, pal: Palette, startGlyph: String, startLabel: String, endGlyph: String, endLabel: String,
    onStart: () -> Unit, onEnd: () -> Unit, content: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    // Everything is sized from the card's own width: the action triggers a third of the way across, and the row can be pulled
    // up to half way, so the panel always has the same proportions whatever the screen.
    var width by remember { mutableIntStateOf(0) }
    val limit = (width / 3f).coerceAtLeast(1f)
    // The finger moves a plain number, so the row follows it without delay; the spring only plays after letting go.
    var drag by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    var released by remember { mutableStateOf(false) }
    val back = remember { androidx.compose.animation.core.Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val latestStart by androidx.compose.runtime.rememberUpdatedState(onStart)
    val latestEnd by androidx.compose.runtime.rememberUpdatedState(onEnd)
    val pull = if (released) back.value else drag
    val right = pull > 0f
    val reach = (abs(pull) / limit).coerceIn(0f, 1f)
    val armed = abs(pull) >= limit
    LaunchedEffect(armed) { if (armed) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove) }
    val pop by animateFloatAsState(if (armed) 1.15f else 0.9f + 0.1f * reach, androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 500f), label = "swipePop")
    Box(Modifier.fillMaxWidth().clipToBounds().onSizeChanged { width = it.width }) {
        if (pull != 0f) Box(Modifier.matchParentSize()) {
            val fill = if (right) pal.tiles[0] else pal.tiles.getOrElse(2) { pal.tiles[0] }
            // The panel is the space the row has moved out of: the full height of the row and as wide as the pull. The icon and name
            // sit in the middle of the trigger distance, at the edge it opened from.
            Box(
                Modifier.align(if (right) Alignment.CenterStart else Alignment.CenterEnd)
                    .width(with(density) { abs(pull).toDp() }).fillMaxHeight()
                    .background(fill),
                contentAlignment = if (right) Alignment.CenterStart else Alignment.CenterEnd,
            ) {
                Column(
                    Modifier.width(with(density) { limit.toDp() }).graphicsLayer { alpha = ((reach - 0.2f) / 0.4f).coerceIn(0f, 1f) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.graphicsLayer { scaleX = pop; scaleY = pop }) { Glyph(if (right) startGlyph else endGlyph, pal.ink, 28.dp, 2f) }
                    Spacer(Modifier.height(5.dp))
                    BasicText(if (right) startLabel else endLabel, style = monoStyle(pal.ink, 11, bold = true), maxLines = 1, softWrap = false)
                }
            }
        }
        Box(
            Modifier.offset { IntOffset(pull.roundToInt(), 0) }.pointerInput(enabled, limit) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { released = false },
                    onDragEnd = {
                        val v = drag
                        scope.launch {
                            back.snapTo(v)
                            released = true
                            drag = 0f
                            back.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.75f, stiffness = 450f))
                        }
                        if (v >= limit) latestStart() else if (v <= -limit) latestEnd()
                    },
                    onDragCancel = { drag = 0f },
                ) { _, d ->
                    // Past the trigger distance the row gets heavier, so it feels held by the panel.
                    val step = if (abs(drag) > limit && drag * d > 0f) d * 0.4f else d
                    drag = (drag + step).coerceIn(-limit * 1.5f, limit * 1.5f)
                }
            },
        ) { content() }
    }
}

/** One round-cornered icon button of a contact's page; [lit] fills it with the accent colour. */
@Composable
private fun RowScope.IconAction(glyph: String, lit: Boolean, pal: Palette, onClick: () -> Unit) {
    Box(
        Modifier.weight(1f).height(56.dp).clip(KomaCorner(18.dp)).background(if (lit) pal.tiles[0] else surfaceColor(0.12f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Glyph(glyph, if (lit) pal.ink else pal.onGround, 24.dp, 2f, filled = lit && glyph == "star") }
}

@Composable
private fun RowScope.EntryAction(glyph: String, label: String, pal: Palette, primary: Boolean = false, onClick: () -> Unit) {
    val fg = if (primary) pal.ink else pal.onGround
    Column(
        Modifier.weight(1f).height(58.dp).clip(KomaCorner(18.dp)).background(if (primary) pal.tiles[0] else pal.onGround.copy(alpha = 0.09f)).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Glyph(glyph, fg, 22.dp, 1.8f)
        Spacer(Modifier.height(4.dp))
        BasicText(label, style = monoStyle(fg.copy(alpha = if (primary) 0.9f else 0.7f), 9, bold = true), maxLines = 1)
    }
}


/** The number in the dialer. Tap it to copy; hold it to paste a number from the clipboard in its place. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun NumberDisplay(typed: String, size: Int, pal: Palette, onTyped: (String) -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Box(
        modifier.clip(KomaCorner(14.dp)).combinedClickable(
            onClick = {
                if (typed.isNotEmpty()) {
                    ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("Number", typed))
                    android.widget.Toast.makeText(ctx, "Number copied", android.widget.Toast.LENGTH_SHORT).show()
                }
            },
            onLongClick = {
                val clip = ctx.getSystemService(android.content.ClipboardManager::class.java).primaryClip
                val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
                val number = text.filter { it.isDigit() || it == '+' || it == '*' || it == '#' }.take(24)
                if (number.isEmpty()) android.widget.Toast.makeText(ctx, "No number to paste", android.widget.Toast.LENGTH_SHORT).show() else onTyped(number)
            },
        ).padding(horizontal = 14.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (typed.isEmpty()) BasicText("ENTER A NUMBER", style = monoStyle(pal.onGround.copy(alpha = 0.4f), 11, bold = true))
        else BasicText(typed, style = dispStyle(pal.onGround, size), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * The keypad: the number so far, contacts that fit it, twelve keys, and the call button. The first press of call fills in the best match's
 * number when it differs from what was typed; the next one rings. Swiping up on the suggestions stretches them over the keys' place, with a
 * button on the [rightHand] or left side to bring the keys back.
 */
@Composable
private fun Dialer(book: PhoneBook, typed: String, onTyped: (String) -> Unit, pal: Palette, rightHand: Boolean, onCall: (String) -> Unit, onVideo: (String) -> Unit, onAdd: (String) -> Unit) {
    val land = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    val keyH = 66.dp
    val all = remember(book, typed) { PhoneData.suggest(book, typed, 60) }
    var full by remember { mutableStateOf(false) }
    LaunchedEffect(all.isEmpty()) { if (all.isEmpty()) full = false }
    val top = all.firstOrNull()
    val topNumber = top?.let { matchedNumber(it, typed) }.orEmpty()
    // The best match is filled in first; once the display already shows its number (or nothing fits), call rings.
    // A number that is already in the contacts needs no "add" button.
    val saved = remember(book, typed) { typed.any { it.isDigit() } && book.find(typed) != null }
    val fill = top != null && topNumber.isNotEmpty() && topNumber.filter { it.isDigit() } != typed.filter { it.isDigit() }
    fun go(video: Boolean) { if (fill) onTyped(topNumber) else if (video) onVideo(typed) else onCall(typed) }
    BackHandler(enabled = full) { full = false }
    if (land) {
        // Sideways there is no room above the keys: the matches and the number sit on the left, the keys fill the right.
        Row(Modifier.fillMaxSize().padding(top = LocalHeaderInset.current, bottom = LocalFooterInset.current), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                if (all.isNotEmpty()) Box(Modifier.fillMaxWidth().weight(1f, fill = false).clip(KomaCorner(22.dp)).background(surfaceColor())) {
                    LazyColumn(Modifier.fillMaxWidth()) {
                        itemsIndexed(all, key = { _, c -> c.id }) { i, c ->
                            val number = remember(c, typed) { matchedNumber(c, typed) }
                            SuggestRow(c, number, typed, pal, divider = i > 0, onPick = { onTyped(number) }, onCall = { onCall(number) })
                        }
                    }
                }
                if (typed.isEmpty()) NumberDisplay("", 0, pal, onTyped, Modifier.padding(vertical = 4.dp))
                else {
                    NumberDisplay(typed, if (typed.length > 13) 24 else 32, pal, onTyped, Modifier.padding(top = 4.dp))
                    if (!fill && !saved) Pill("ADD TO CONTACTS", surfaceColor(0.12f), pal.onGround, height = 30) { onAdd(typed) }
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(2f).height(52.dp).clip(KomaPill).background(surfaceColor(0.12f)).clickable { go(true) }, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Glyph("vcam", pal.onGround, 22.dp, 1.8f)
                        Spacer(Modifier.width(8.dp))
                        BasicText("VIDEO", style = monoStyle(pal.onGround, 12, bold = true))
                    }
                    Row(Modifier.weight(2f).height(52.dp).clip(KomaPill).background(pal.tiles[0]).clickable { go(false) }, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        Glyph("phone", pal.ink, 20.dp, 2f)
                        Spacer(Modifier.width(8.dp))
                        BasicText("CALL", style = monoStyle(pal.ink, 12, bold = true))
                    }
                    // Backspace only takes room once there is something to delete; until then Video and Call share the full width.
                    if (typed.isNotEmpty()) Box(Modifier.weight(1f).height(52.dp).clip(KomaPill).pointerInput(typed) { detectTapGestures(onTap = { onTyped(typed.dropLast(1)) }, onLongPress = { onTyped("") }) }, contentAlignment = Alignment.Center) {
                        Glyph("backspace", pal.onGround.copy(alpha = 0.7f), 24.dp, 1.8f)
                    }
                }
            }
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val kh = ((maxHeight - 24.dp) / 4).coerceIn(36.dp, 72.dp)
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    KeyPad(keyHeight = kh, ink = pal.onGround, tile = surfaceColor(0.08f), accent = pal.tiles[0], showLetters = false, onLongZero = { onTyped("$typed+") }) { onTyped(typed + it) }
                }
            }
        }
        return
    }
    val spec = tween<Float>(280, easing = FastOutSlowInEasing)
    val listPad by animateDpAsState(if (full) 76.dp else 0.dp, tween(280, easing = FastOutSlowInEasing), label = "dialListPad")
    Box(Modifier.fillMaxSize().padding(top = LocalHeaderInset.current, bottom = LocalFooterInset.current)) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.weight(1f).fillMaxWidth().padding(bottom = 8.dp), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
                AnimatedVisibility(full, enter = fadeIn(spec) + expandVertically(tween(280, easing = FastOutSlowInEasing)), exit = fadeOut(spec) + shrinkVertically(tween(280, easing = FastOutSlowInEasing))) {
                    BasicText("${all.size} ${if (all.size == 1) "MATCH" else "MATCHES"} FOR $typed", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true), modifier = Modifier.fillMaxWidth().padding(start = 6.dp, top = 4.dp, bottom = 8.dp))
                }
                // The same rows in both states; the card only grows, and the rest of the list is there once it has.
                if (all.isNotEmpty()) {
                    val shown = if (full) all else all.take(3)
                    Box(
                        Modifier.fillMaxWidth().then(if (full) Modifier.weight(1f) else Modifier).animateContentSize(tween(280, easing = FastOutSlowInEasing))
                            .clip(KomaCorner(22.dp)).background(surfaceColor())
                            .pointerInput(full) {
                                if (full) return@pointerInput
                                var dy = 0f
                                detectVerticalDragGestures(onDragStart = { dy = 0f }, onDragEnd = { if (dy < -50f) full = true }, onVerticalDrag = { _, d -> dy += d })
                            },
                    ) {
                        LazyColumn(Modifier.fillMaxWidth(), userScrollEnabled = full, contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = listPad)) {
                            itemsIndexed(shown, key = { _, c -> c.id }) { i, c ->
                                val number = remember(c, typed) { matchedNumber(c, typed) }
                                SuggestRow(c, number, typed, pal, divider = i > 0, onPick = { onTyped(number); full = false }, onCall = { onCall(number) })
                            }
                        }
                    }
                }
                AnimatedVisibility(!full, enter = fadeIn(spec) + expandVertically(tween(280, easing = FastOutSlowInEasing)), exit = fadeOut(spec) + shrinkVertically(tween(280, easing = FastOutSlowInEasing))) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 10.dp)) {
                        if (typed.isEmpty()) NumberDisplay("", 0, pal, onTyped, Modifier.padding(bottom = 2.dp))
                        else {
                            NumberDisplay(typed, if (typed.length > 13) 26 else 36, pal, onTyped, Modifier.padding(bottom = 4.dp))
                            if (!fill && !saved) Pill("ADD TO CONTACTS", surfaceColor(0.12f), pal.onGround, height = 32) { onAdd(typed) }
                        }
                    }
                }
            }
            AnimatedVisibility(!full, enter = fadeIn(spec) + expandVertically(tween(280, easing = FastOutSlowInEasing), expandFrom = Alignment.Top), exit = fadeOut(spec) + shrinkVertically(tween(280, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Top)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    KeyPad(keyHeight = keyH, ink = pal.onGround, tile = surfaceColor(0.08f), accent = pal.tiles[0], showLetters = true, onLongZero = { onTyped("$typed+") }) { onTyped(typed + it) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            Modifier.weight(2f).height(keyH).clip(KomaPill).background(surfaceColor(0.12f)).clickable { go(true) },
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Glyph("vcam", pal.onGround, 22.dp, 1.8f)
                            Spacer(Modifier.width(8.dp))
                            BasicText("VIDEO", style = monoStyle(pal.onGround, 12, bold = true))
                        }
                        Row(
                            Modifier.weight(2f).height(keyH).clip(KomaPill).background(pal.tiles[0]).clickable { go(false) },
                            horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Glyph("phone", pal.ink, 22.dp, 2f)
                            Spacer(Modifier.width(8.dp))
                            BasicText("CALL", style = monoStyle(pal.ink, 12, bold = true))
                        }
                        if (typed.isNotEmpty()) Box(
                            Modifier.weight(1f).height(keyH).clip(KomaPill)
                                .pointerInput(typed) { detectTapGestures(onTap = { onTyped(typed.dropLast(1)) }, onLongPress = { onTyped("") }) },
                            contentAlignment = Alignment.Center,
                        ) { Glyph("backspace", pal.onGround.copy(alpha = 0.7f), 26.dp, 1.8f) }
                    }
                }
            }
        }
        AnimatedVisibility(
            full, modifier = Modifier.align(if (rightHand) Alignment.BottomEnd else Alignment.BottomStart).padding(bottom = 8.dp),
            enter = fadeIn(spec) + scaleIn(tween(280, easing = FastOutSlowInEasing), initialScale = 0.6f), exit = fadeOut(spec) + scaleOut(tween(200), targetScale = 0.6f),
        ) {
            Box(Modifier.size(60.dp).clip(KomaCorner(20.dp)).background(pal.tiles[0]).clickable { full = false }, contentAlignment = Alignment.Center) { Glyph("keypad", pal.ink, 26.dp, 2f) }
        }
    }
}

/** One contact that fits the digits typed: picture, name, the number with the matching digits lit, and a button that rings it. */
@Composable
private fun SuggestRow(c: Contact, number: String, typed: String, pal: Palette, divider: Boolean, onPick: () -> Unit, onCall: () -> Unit) {
    if (divider) Box(Modifier.fillMaxWidth().padding(start = 64.dp).height(1.dp).background(pal.onGround.copy(alpha = 0.08f)))
    Row(Modifier.fillMaxWidth().clickable(onClick = onPick).padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(c.name, c.photo, 36.dp, c.photoFull)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            BasicText(c.name, style = bodyStyle(pal.onGround, 15, medium = true), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(remember(number, typed) { highlightDigits(number, typed, pal.tiles[0]) }, style = bodyStyle(pal.onGround.copy(alpha = 0.6f), 12), maxLines = 1)
        }
        Box(Modifier.size(48.dp).clickable(onClick = onCall), contentAlignment = Alignment.Center) { Glyph("phone", pal.onGround.copy(alpha = 0.4f), 18.dp, 1.8f) }
    }
}

/** The number of [c] that the typed digits match, or its first number. */
private fun matchedNumber(c: Contact, typed: String): String {
    val d = typed.filter { it.isDigit() }
    return c.numbers.firstOrNull { d.isNotEmpty() && it.filter { ch -> ch.isDigit() }.contains(d) } ?: c.numbers.firstOrNull().orEmpty()
}

/** [number] with the part that the typed digits match drawn in [color]. */
private fun highlightDigits(number: String, typed: String, color: Color): androidx.compose.ui.text.AnnotatedString {
    val d = typed.filter { it.isDigit() }
    val digits = number.filter { it.isDigit() }
    val at = if (d.isEmpty()) -1 else digits.indexOf(d)
    return androidx.compose.ui.text.buildAnnotatedString {
        var seen = 0
        for (ch in number) {
            val on = ch.isDigit() && at >= 0 && seen in at until at + d.length
            if (on) pushStyle(androidx.compose.ui.text.SpanStyle(color = color, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold))
            append(ch)
            if (on) pop()
            if (ch.isDigit()) seen++
        }
    }
}

/** One contact: photo, call, message, video, favourite, edit, each number, and the calls with them. */
@Composable
private fun ContactDetail(
    state: HomeState, c: Contact, entries: List<CallEntry>,
    onBack: () -> Unit, onCall: (String) -> Unit, onVideo: (String) -> Unit, onStar: (Boolean) -> Unit, onEdit: () -> Unit, onBlock: (() -> Unit)?, onClearCalls: (List<Long>) -> Unit,
) {
    val pal = state.palette
    val ctx = LocalContext.current
    val first = c.numbers.firstOrNull()
    val ver = ContactPhotos.version.intValue
    val info by produceState<ContactDraft?>(null, c.id, ver) { value = withContext(Dispatchers.IO) { ContactStore.load(ctx, c.id) } }
    fun open(intent: android.content.Intent) {
        try { ctx.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { Toast.makeText(ctx, "Nothing can open this", Toast.LENGTH_SHORT).show() }
    }
    AppPage(title = c.name, sub = "", onBack = onBack, floating = true) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = LocalHeaderInset.current, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Avatar(c.name, c.photo, 112.dp, c.photoFull)
                BasicText(c.name, style = dispStyle(pal.onGround, 28).copy(textAlign = androidx.compose.ui.text.style.TextAlign.Center), maxLines = 2)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                IconAction("phone", true, pal) { first?.let(onCall) }
                IconAction("bubble", false, pal) { first?.let { PhoneEdit.message(ctx, it) } }
                IconAction("vcam", false, pal) { first?.let(onVideo) }
                IconAction("star", c.starred, pal) { onStar(!c.starred) }
                IconAction("edit", false, pal) { onEdit() }
            }
            val sims = remember { PhoneSims.list(ctx) }
            if (sims.size > 1) {
                val who = PhoneSims.whoKey(c, "")
                var chosen by remember(c.id) { mutableStateOf(PhoneSims.forWho(ctx, who).orEmpty()) }
                Group("CALL WITH") {
                    Dropdown(
                        listOf("" to "ASK / USE THE SETTING") + sims.map { it.key to it.title.uppercase() },
                        chosen, "Always call this contact with",
                    ) { chosen = it; PhoneSims.setForWho(ctx, who, it.ifEmpty { null }) }
                }
            }
            Group("NUMBERS") {
                c.numbers.forEachIndexed { i, n ->
                    val label = info?.phones?.firstOrNull { PhoneData.tail(it.value) == PhoneData.tail(n) }?.label
                    ListRow(n, label ?: "Tap to call", "phone", pal.tiles[(i + 1) % pal.tiles.size], onClick = { onCall(n) },
                        trailing = { Box(Modifier.clip(KomaPill).clickable { PhoneEdit.message(ctx, n) }.padding(8.dp)) { Glyph("chat", pal.onGround.copy(alpha = 0.7f), 22.dp, 1.8f) } })
                }
            }
            val d = info
            if (d != null) {
                val who = listOf(d.prefix, d.first, d.middle, d.last, d.suffix).filter { it.isNotBlank() }.joinToString(" ")
                val work = listOf(d.title, d.department, d.company).filter { it.isNotBlank() }.joinToString(" · ")
                if (d.nickname.isNotBlank() || work.isNotBlank() || d.phonetic.isNotBlank() || (who.isNotBlank() && who != c.name)) Group("ABOUT") {
                    if (who.isNotBlank() && who != c.name) ListRow(who, "Full name", "person", pal.tiles[0])
                    if (d.phonetic.isNotBlank()) ListRow(d.phonetic, "Phonetic name", "person", pal.tiles[1 % pal.tiles.size])
                    if (d.nickname.isNotBlank()) ListRow(d.nickname, "Nickname", "person", pal.tiles[2 % pal.tiles.size])
                    if (work.isNotBlank()) ListRow(work, "Work", "bag", pal.tiles[3 % pal.tiles.size])
                }
                if (d.emails.isNotEmpty()) Group("EMAIL") {
                    d.emails.forEach { e -> ListRow(e.value, e.label, "mail", pal.tiles[2 % pal.tiles.size], onClick = { open(android.content.Intent(android.content.Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:" + e.value))) }) }
                }
                if (d.addresses.isNotEmpty()) Group("ADDRESS") {
                    d.addresses.forEach { a -> ListRow(a.value, a.label, "globe", pal.tiles[3 % pal.tiles.size], onClick = { open(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("geo:0,0?q=" + android.net.Uri.encode(a.value)))) }) }
                }
                if (d.dates.isNotEmpty()) Group("IMPORTANT DATES") {
                    d.dates.forEach { e -> ListRow(PhoneLogic.friendlyDate(e.value), e.label, "cal", pal.tiles[4 % pal.tiles.size]) }
                }
                if (d.websites.isNotEmpty()) Group("WEBSITE") {
                    d.websites.forEach { w -> ListRow(w, "", "globe", pal.tiles[1 % pal.tiles.size], onClick = { open(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(if (w.contains("://")) w else "https://$w"))) }) }
                }
                if (d.relations.isNotEmpty()) Group("RELATIONSHIPS") {
                    d.relations.forEach { r -> ListRow(r.value, r.label, "users", pal.tiles[0]) }
                }
                if (d.note.isNotBlank()) Group("NOTE") { ListRow(d.note, "", "note", pal.tiles[2 % pal.tiles.size]) }
            }
            CallHistory(entries, pal, onClear = { onClearCalls(entries.map { it.id }) })
            Group {
                ListRow("Open in Contacts", "Accounts, groups, linked contacts", "users", pal.tiles[2 % pal.tiles.size], onClick = { PhoneEdit.openCard(ctx, c) })
                if (onBlock != null) ListRow("Block this contact", "Stop calls from their numbers", "lock", pal.tiles[4 % pal.tiles.size], onClick = onBlock)
            }
        }
    }
}

/** Pick which part of a photo to keep: drag to move, pinch to zoom, and the square shows what the contact will get. */
@Composable
private fun PhotoCrop(bmp: Bitmap, pal: Palette, onCancel: () -> Unit, onDone: (Bitmap) -> Unit) {
    val img = remember(bmp) { bmp.asImageBitmap() }
    var zoom by remember { mutableFloatStateOf(1f) }
    var off by remember { mutableStateOf(Offset.Zero) }
    var view by remember { mutableIntStateOf(0) }
    BackHandler(onBack = onCancel)
    val short = minOf(bmp.width, bmp.height)
    fun clamp(o: Offset, z: Float): Offset {
        if (view == 0) return Offset.Zero
        val s = view.toFloat() / short * z
        val mx = ((bmp.width * s - view) / 2f).coerceAtLeast(0f)
        val my = ((bmp.height * s - view) / 2f).coerceAtLeast(0f)
        return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
    }
    Column(Modifier.fillMaxSize().background(pal.ground).statusBarsPadding().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        BasicText("MOVE AND ZOOM", style = monoStyle(pal.onGround.copy(alpha = 0.6f), 11, bold = true), modifier = Modifier.padding(start = 4.dp, top = 4.dp))
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(KomaCorner(36.dp)).background(surfaceColor()).onSizeChanged { view = it.width }
                    .pointerInput(bmp) { detectTransformGestures { _, pan, gz, _ -> val z = (zoom * gz).coerceIn(1f, 6f); zoom = z; off = clamp(off + pan, z) } },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val s = size.width / short * zoom
                    val dw = bmp.width * s
                    val dh = bmp.height * s
                    drawImage(
                        img, srcOffset = IntOffset.Zero, srcSize = IntSize(bmp.width, bmp.height),
                        dstOffset = IntOffset((size.width / 2f + off.x - dw / 2f).roundToInt(), (size.height / 2f + off.y - dh / 2f).roundToInt()),
                        dstSize = IntSize(dw.roundToInt(), dh.roundToInt()), filterQuality = FilterQuality.High,
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill("CANCEL", surfaceColor(0.12f), pal.onGround, Modifier.weight(1f), height = 52) { onCancel() }
            Pill("SAVE", pal.tiles[0], pal.ink, Modifier.weight(1f), height = 52) {
                val s = view.toFloat() / short * zoom
                val side = (view / s).roundToInt().coerceIn(1, short)
                val x = ((bmp.width * s / 2f - off.x - view / 2f) / s).roundToInt().coerceIn(0, bmp.width - side)
                val y = ((bmp.height * s / 2f - off.y - view / 2f) / s).roundToInt().coerceIn(0, bmp.height - side)
                val crop = Bitmap.createBitmap(bmp, x, y, side, side)
                onDone(if (side > 720) Bitmap.createScaledBitmap(crop, 720, 720, true) else crop)
            }
        }
    }
}
