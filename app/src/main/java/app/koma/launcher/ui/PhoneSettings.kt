package app.koma.launcher.ui

import androidx.compose.foundation.horizontalScroll
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.CallLog
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.koma.launcher.data.ContactStore
import app.koma.launcher.data.ContactTrash
import app.koma.launcher.data.PhoneBook
import app.koma.launcher.data.PhoneEdit
import app.koma.launcher.data.PhoneLogic
import app.koma.launcher.data.PhoneSims
import app.koma.launcher.data.PhoneRole
import androidx.core.content.ContextCompat

/** What the Phone app can be set to: where it opens, how the call screen looks, blocking, quick replies and permissions. */
@Composable
internal fun PhoneSettings(state: HomeState, book: PhoneBook?, msgs: MessagesState, startOn: Int, onChanged: () -> Unit, onBack: () -> Unit) {
    var seg by remember { mutableIntStateOf(startOn) }
    val pal = state.palette
    val ctx = LocalContext.current
    val t = pal.tiles
    val prefs = state.prefs
    var page by remember { mutableStateOf("") }
    var roleTick by remember { mutableIntStateOf(0) }
    var clearAsk by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    BackHandler(enabled = page != "") { page = "" }
    when (page) {
        "blocked" -> { BlockedPage(state) { page = "" }; return }
        "voicemail" -> { VoicemailPage(state, book) { page = "" }; return }
        "declines" -> { DeclinesPage(state) { page = "" }; return }
        "trash" -> { ContactTrashPage(state, onChanged) { page = "" }; return }
        "recordings" -> { RecordingsPage(state) { page = "" }; return }
        "groups" -> { ContactGroupsPage(state, onChanged) { page = "" }; return }
        "dupes" -> { DuplicatesPage(state, onChanged) { page = "" }; return }
    }
    // Reading these makes the page redraw when a permission is answered.
    val contacts = state.contactsGranted
    val calls = state.callsGranted
    val canCall = PhoneEdit.canCall(ctx)
    val canWrite = PhoneEdit.canWrite(ctx)
    val isDefault = remember(roleTick, contacts, calls, canCall) { PhoneRole.isDefault(ctx) }
    val request = rememberRoleRequest { roleTick++ }
    fun has(p: String) = ContextCompat.checkSelfPermission(ctx, p) == android.content.pm.PackageManager.PERMISSION_GRANTED
    @Composable fun perm(title: String, sub: String, glyph: String, i: Int, on: Boolean, p: String) =
        ListRow(title, sub, glyph, t[i % t.size], onClick = if (on) null else ({ state.request(p) }),
            trailing = { if (on) BasicText("ALLOWED", style = monoStyle(pal.onGround, 11, bold = true)) else Pill("ALLOW", t[0], pal.ink, height = 32) { state.request(p) } })
    AppPage(title = "Settings", sub = "", onBack = onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SegmentSwitch(listOf("PHONE", "MESSAGES"), seg) { seg = it }
            if (seg == 1) { MessagesSettings(state, msgs); return@Column }
            Group("PHONE APP", "Answering, declining and blocking calls in Koma's own call screen needs Koma to be the phone's Phone app.") {
                ListRow(
                    if (isDefault) "Koma is your Phone app" else "Make Koma your Phone app",
                    if (isDefault) "Calls open in Koma's call screen" else "Calls use another app until you do",
                    "phone", t[0], onClick = if (isDefault) null else request,
                    trailing = { if (isDefault) BasicText("ACTIVE", style = monoStyle(pal.onGround, 11, bold = true)) else Pill("SET UP", t[0], pal.ink, height = 32) { request() } },
                )
            }
            Group("GENERAL") {
                Dropdown(listOf("recents" to "RECENTS", "contacts" to "CONTACTS", "keypad" to "KEYPAD", "messages" to "MESSAGES"), prefs.phoneTab.let { if (it == "favs") "contacts" else it }, "Open on") { prefs.phoneTab = it }
                Dropdown(listOf("first" to "FIRST NAME", "last" to "LAST NAME"), prefs.phoneSort, "Sort contacts by") { prefs.phoneSort = it }
                Dropdown(listOf("right" to "RIGHT", "left" to "LEFT"), prefs.sliderSide, "Scroll handle side") { prefs.sliderSide = it }
                Dropdown(listOf("off" to "OFF", "light" to "LIGHT", "strong" to "STRONG"), prefs.keyHaptic, "Key vibration") { prefs.keyHaptic = it }
                Dropdown(listOf("auto" to "AUTO", "carrier" to "CARRIER ONLY", "meet" to "GOOGLE MEET"), prefs.videoVia, "Video calls") { prefs.videoVia = it }
                SwitchRow("Group repeated calls", "One line for the same number in a day", prefs.phoneGroup) { prefs.phoneGroup = it }
            }
            if (android.os.Build.VERSION.SDK_INT >= 36) {
                // Android 16 and Samsung's One UI 8 show an ongoing call in the status bar and the Now Bar only if the person allows it for the app.
                val live = remember(roleTick, page) { try { ctx.getSystemService(android.app.NotificationManager::class.java).canPostPromotedNotifications() } catch (e: Exception) { false } }
                Group("ONGOING CALL") {
                    ListRow(
                        "Show call in status bar", if (live) "The running call shows in the status bar and Now Bar" else "Allow Live notifications for Koma to show it",
                        "phone", t[1 % t.size],
                        onClick = { try { ctx.startActivity(Intent("android.settings.MANAGE_APP_PROMOTED_NOTIFICATIONS").putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)) } catch (e: Exception) { Toast.makeText(ctx, "Open Koma's notification settings and turn on Live notifications", Toast.LENGTH_LONG).show() } },
                        trailing = { if (live) BasicText("ALLOWED", style = monoStyle(pal.onGround, 11, bold = true)) else Pill("ALLOW", t[0], pal.ink, height = 32) { try { ctx.startActivity(Intent("android.settings.MANAGE_APP_PROMOTED_NOTIFICATIONS").putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)) } catch (e: Exception) { } } },
                    )
                }
            }
            Group("ANSWERING OVER AN APP", "Answering from the notification while you use another app shows a small pill with the name, the time and an end button, not the full call screen. Tap the pill to open the call screen.") {
                SwitchRow("Small call pill", "Instead of the full screen when the phone is on and unlocked", prefs.callPill) { prefs.callPill = it }
                if (prefs.callPill) {
                    val over = state.overlayGranted
                    ListRow(
                        "Show over other apps", if (over) "Koma may show the pill over an app" else "Allow it in the phone's settings, or the full screen is used",
                        "phone", t[2 % t.size],
                        onClick = { if (!over) try { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))) } catch (e: Exception) { Toast.makeText(ctx, "Open Koma's app settings and allow display over other apps", Toast.LENGTH_LONG).show() } },
                        trailing = { if (over) BasicText("ALLOWED", style = monoStyle(pal.onGround, 11, bold = true)) else Pill("ALLOW", t[0], pal.ink, height = 32) { try { ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))) } catch (e: Exception) { } } },
                    )
                }
            }
            Group("CALL SCREEN") {
                Dropdown(
                    listOf("classic" to "CLASSIC", "quiet" to "QUIET", "tiles" to "TILES", "split" to "SPLIT", "orbit" to "ORBIT"),
                    prefs.callLayout, "Layout",
                ) { prefs.callLayout = it }
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BasicText("ACCENT", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true))
                    Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        pal.all.forEachIndexed { i, c ->
                            val on = (if (prefs.callAccent in pal.all.indices) prefs.callAccent else 0) == i
                            Box(Modifier.size(36.dp).clip(KomaCorner(12.dp)).background(c).then(if (on) Modifier.border(3.dp, pal.onGround, KomaCorner(12.dp)) else Modifier).clickable { prefs.callAccent = i })
                        }
                    }
                }
                SwitchRow("Caller info", "Show what Koma knows about a number that is not a contact", prefs.callInfoCard) { prefs.callInfoCard = it }
                SwitchRow("Turn off screen at the ear", "Uses the proximity sensor during a call", prefs.callProximity) { prefs.callProximity = it }
            }
            val sims = remember { PhoneSims.list(ctx) }
            if (sims.isNotEmpty()) Group("SIM CARDS", hint = "Each SIM shows whether it supports video calls.") {
                if (sims.size > 1) Dropdown(
                    listOf("ask" to "ASK EVERY TIME", "system" to "LET THE PHONE CHOOSE") + sims.map { it.key to ("ALWAYS " + it.title.uppercase()) },
                    prefs.callSim, "Call with",
                ) { prefs.callSim = it }
                sims.forEach { sim -> ListRow(sim.title, sim.videoText, "vcam", t[1 % t.size]) }
            } else if (!PhoneSims.canRead(ctx)) Group("SIM CARDS") {
                ListRow("Allow phone access", "Needed to choose which SIM makes a call", "phone", t[2 % t.size], onClick = { state.request(android.Manifest.permission.READ_PHONE_STATE) })
            }
            Group("BLOCKING AND REPLIES") {
                ListRow("Blocked numbers", "Block, unblock and automatic rules", "lock", t[1 % t.size], onClick = { page = "blocked" })
                ListRow("Quick decline messages", "Texts you can send when declining", "bubble", t[2 % t.size], onClick = { page = "declines" })
                ListRow("Voicemail", "Call your mailbox or play messages", "mic", t[3 % t.size], onClick = { page = "voicemail" })
            }
            Group("YOUR DATA") {
                ListRow("Call recordings", "Calls recorded in Koma", "mic", t[2 % t.size], onClick = { page = "recordings" })
                ListRow("Duplicate contacts", "Find, merge and ignore repeats", "personadd", t[0], onClick = { page = "dupes" })
                ListRow("Contact groups", "Delete groups you made", "users", t[1 % t.size], onClick = { page = "groups" })
                ListRow("Deleted contacts", "Kept for 30 days, then gone for good", "trash", t[3 % t.size], onClick = { page = "trash" })
                ListRow("Clear call history", "Remove every call from Recents", "clock", t[4 % t.size], onClick = { clearAsk = true })
            }
            Group("PERMISSIONS", "Each one is asked for only when a feature needs it. You can take any of them back in the phone's app settings.") {
                perm("Contacts", "Names and photos", "users", 1, contacts, Manifest.permission.READ_CONTACTS)
                perm("Call history", "Recents", "clock", 2, calls, Manifest.permission.READ_CALL_LOG)
                perm("Making calls", "Call without the dialer step", "phone", 3, canCall, Manifest.permission.CALL_PHONE)
                perm("Editing contacts", "Create, change, favourites and photos", "star", 4, canWrite, Manifest.permission.WRITE_CONTACTS)
                perm("Camera", "Video calls", "cam", 5, has(Manifest.permission.CAMERA), Manifest.permission.CAMERA)
                if (Build.VERSION.SDK_INT >= 33) perm("Notifications", "Incoming and ongoing call alerts", "bolt", 1, has(Manifest.permission.POST_NOTIFICATIONS), Manifest.permission.POST_NOTIFICATIONS)
                ListRow("App settings", "Change or remove permissions", "settings", t[5 % t.size], onClick = {
                    try {
                        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (e: Exception) {
                    }
                })
            }
        }
    }
    if (clearAsk) Sheet(onDismiss = { clearAsk = false }) {
        BasicText("CLEAR THE WHOLE CALL HISTORY?", style = monoStyle(pal.onGround.copy(alpha = 0.7f), 11, bold = true))
        BasicText("This removes every call from this phone's log. It cannot be undone.", style = bodyStyle(pal.onGround.copy(alpha = 0.7f), 14))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("CANCEL", surfaceColor(0.14f), pal.onGround, Modifier.weight(1f), height = 48) { clearAsk = false }
            Pill("CLEAR", Color(0xFFE5484D), Color.White, Modifier.weight(1f), height = 48) {
                clearAsk = false
                // The phone's call log can be slow to answer, so it is cleared off the screen thread and Recents is refreshed the moment it is done.
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { try { ctx.contentResolver.delete(CallLog.Calls.CONTENT_URI, null, null); true } catch (e: Exception) { false } }
                    Toast.makeText(ctx, if (ok) "Call history cleared" else "Allow Koma to change the call log first", Toast.LENGTH_SHORT).show()
                    if (ok) onChanged() else state.request(Manifest.permission.WRITE_CALL_LOG)
                }
            }
        }
    }
}

/** The texts offered when declining a call: edit, add, remove, or go back to the built-in ones. */
@Composable
private fun DeclinesPage(state: HomeState, onBack: () -> Unit) {
    val pal = state.palette
    val list = remember { mutableStateListOf<String>().apply { addAll(PhoneLogic.decodeDeclines(state.prefs.callDeclines)) } }
    fun save() { state.prefs.callDeclines = PhoneLogic.encodeDeclines(list.toList()) }
    AppPage(title = "Quick decline", sub = "", onBack = onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Group("MESSAGES", "Shown on the call screen under Message when a call rings.") {
                list.forEachIndexed { i, msg ->
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Field(msg, { list[i] = it; save() }, "Message", Modifier.weight(1f))
                        Box(Modifier.clip(KomaPill).clickable { list.removeAt(i); save() }.padding(6.dp)) { Glyph("close", pal.onGround.copy(alpha = 0.55f), 18.dp, 2f) }
                    }
                }
                ListRow("Add message", "", "plus", pal.tiles[1 % pal.tiles.size], onClick = { list.add("") })
            }
            Pill("RESET TO BUILT-IN", surfaceColor(0.14f), pal.onGround, Modifier.fillMaxWidth(), height = 46) {
                list.clear(); list.addAll(PhoneLogic.defaultDeclines); state.prefs.callDeclines = ""
            }
        }
    }
}

/** Deleted contacts: put one back, or delete it for good. */
/** The contact groups people made: how many each holds, and a button to delete one. The people in a deleted group stay in the contacts. */
@Composable
private fun ContactGroupsPage(state: HomeState, onChanged: () -> Unit, onBack: () -> Unit) {
    val pal = state.palette
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val groups = remember(tick) { ContactStore.groups(ctx) }
    val members = remember(tick) { ContactStore.membership(ctx) }
    AppPage(title = "Groups", sub = "", onBack = onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (groups.isEmpty()) Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                BasicText("NO GROUPS YET", style = monoStyle(pal.onGround.copy(alpha = 0.5f), 11, bold = true))
            }
            groups.forEach { g ->
                val count = members.values.count { g.id in it }
                val account = g.account.substringAfter('\n', "")
                Row(Modifier.fillMaxWidth().clip(KomaCorner(20.dp)).background(surfaceColor()).padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BasicText(g.title, style = bodyStyle(pal.onGround, 15, medium = true), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        BasicText("$count ${if (count == 1) "PERSON" else "PEOPLE"}" + if (account.isNotEmpty()) " · $account" else "", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 9), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    }
                    Box(
                        Modifier.clip(KomaPill).clickable {
                            if (!PhoneEdit.canWrite(ctx)) { Toast.makeText(ctx, "Allow editing contacts, then try again", Toast.LENGTH_SHORT).show(); state.request(Manifest.permission.WRITE_CONTACTS) }
                            else state.confirm("Delete the group ${g.title}?", "The $count ${if (count == 1) "person" else "people"} in it stay in your contacts.") {
                                val ok = ContactStore.deleteGroup(ctx, g.id)
                                Toast.makeText(ctx, if (ok) "Group deleted" else "Could not delete this group", Toast.LENGTH_SHORT).show()
                                if (ok) { tick++; onChanged() }
                            }
                        }.padding(10.dp),
                    ) { Glyph("trash", pal.onGround.copy(alpha = 0.7f), 20.dp, 2f) }
                }
            }
        }
    }
}

@Composable
private fun ContactTrashPage(state: HomeState, onChanged: () -> Unit, onBack: () -> Unit) {
    val pal = state.palette
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val items = remember(tick) { ContactTrash.list(ctx) }
    AppPage(title = "Trash", sub = "", onBack = onBack, actions = {
        if (items.isNotEmpty()) Pill("EMPTY", pal.tiles[0], pal.ink, height = 36) { state.confirm("Empty the trash?", "Every contact in it is deleted for good and cannot be brought back.") { ContactTrash.empty(ctx); tick++ } }
    }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (items.isEmpty()) Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                BasicText("TRASH IS EMPTY", style = monoStyle(pal.onGround.copy(alpha = 0.5f), 11, bold = true))
            }
            if (items.isNotEmpty()) Group {
                items.forEach { item ->
                    RestoreRow(
                        title = item.name, caption = ContactTrash.daysLeft(item).toString() + " days left",
                        lead = { Avatar(item.name, item.photo?.let { Uri.fromFile(it).toString() }, 40.dp) },
                        onRestore = {
                            if (!PhoneEdit.canWrite(ctx)) { Toast.makeText(ctx, "Allow editing contacts, then try again", Toast.LENGTH_SHORT).show(); state.request(Manifest.permission.WRITE_CONTACTS) }
                            else scope.launch {
                                val ok = withContext(Dispatchers.IO) { ContactTrash.restore(ctx, item) }
                                Toast.makeText(ctx, if (ok) "Contact restored" else "Could not restore this contact", Toast.LENGTH_SHORT).show()
                                if (ok) { tick++; onChanged() }
                            }
                        },
                        onDelete = { state.confirm("Delete ${item.name} for good?", "It cannot be brought back.") { ContactTrash.remove(ctx, item.id); tick++ } },
                    )
                }
            }
        }
    }
}
