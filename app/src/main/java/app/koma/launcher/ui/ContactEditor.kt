package app.koma.launcher.ui

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.ContactDraft
import app.koma.launcher.data.ContactStore
import app.koma.launcher.data.Labeled
import app.koma.launcher.data.PhoneLogic

/** A list of labels to pick from in a sheet: the current one, and what to do with the choice. */
private class Chooser(val options: List<String>, val current: String, val pick: (String) -> Unit)

/**
 * Creating a contact or changing one, laid out like the phone's own editor: picture, name (with the extra name parts one tap away),
 * numbers, work, email, address, important dates, website, relationships, groups and a note. Saving hands the finished
 * [ContactDraft] to [onSave]; the caller does the writing (and asks for the permission it needs).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ContactEditor(
    state: HomeState,
    title: String,
    initial: ContactDraft,
    accounts: List<ContactStore.Account>,
    groups: List<ContactStore.GroupInfo>,
    photoName: String,
    photoUri: String?,
    pendingPhoto: Bitmap?,
    onPickPhoto: () -> Unit,
    onNewGroup: (String, String) -> ContactStore.GroupInfo?,
    onClose: () -> Unit,
    onSave: (ContactDraft) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val pal = state.palette
    val ctx = LocalContext.current
    val startName = remember { listOf(initial.first, initial.middle, initial.last).filter { it.isNotBlank() }.joinToString(" ") }
    var full by remember { mutableStateOf(startName) }
    var prefix by remember { mutableStateOf(initial.prefix) }
    var suffix by remember { mutableStateOf(initial.suffix) }
    var phonetic by remember { mutableStateOf(initial.phonetic) }
    var nickname by remember { mutableStateOf(initial.nickname) }
    var more by remember { mutableStateOf(false) }
    var company by remember { mutableStateOf(initial.company) }
    var jobTitle by remember { mutableStateOf(initial.title) }
    var department by remember { mutableStateOf(initial.department) }
    var note by remember { mutableStateOf(initial.note) }
    var account by remember { mutableStateOf(initial.account) }
    val phones = remember { mutableStateListOf<Labeled>().apply { addAll(initial.phones.ifEmpty { listOf(Labeled("Mobile", "")) }) } }
    val emails = remember { mutableStateListOf<Labeled>().apply { addAll(initial.emails) } }
    val addresses = remember { mutableStateListOf<Labeled>().apply { addAll(initial.addresses) } }
    val dates = remember { mutableStateListOf<Labeled>().apply { addAll(initial.dates.map { Labeled(it.label, it.value) }) } }
    val sites = remember { mutableStateListOf<String>().apply { addAll(initial.websites) } }
    val relations = remember { mutableStateListOf<Labeled>().apply { addAll(initial.relations) } }
    val picked = remember { mutableStateListOf<Long>().apply { addAll(initial.groups) } }
    val allGroups = remember { mutableStateListOf<ContactStore.GroupInfo>().apply { addAll(groups) } }
    var newGroup by remember { mutableStateOf<String?>(null) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var chooser by remember { mutableStateOf<Chooser?>(null) }

    // One name box: the words are split into first, middle and last as you type (unchanged names keep their original parts).
    val unchanged = full.trim() == startName
    val comma = full.indexOf(',')
    val tail = if (comma >= 0) full.substring(comma + 1).trim() else ""
    val parts = (if (comma >= 0) full.substring(0, comma) else full).trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    val titleWord = parts.size > 1 && parts.first().trimEnd('.').lowercase() in PhoneLogic.namePrefixes
    val words = if (titleWord) parts.drop(1) else parts
    val first = if (unchanged) initial.first else words.firstOrNull().orEmpty()
    val last = if (unchanged) initial.last else if (words.size > 1) words.last() else ""
    val middle = if (unchanged) initial.middle else if (words.size > 2) words.subList(1, words.size - 1).joinToString(" ") else ""
    // A title in front ("Dr. Ann Lee") becomes the prefix and whatever follows a comma ("Ann Lee, Jr.") the suffix; otherwise the extra fields are used.
    val prefixOut = if (titleWord && !unchanged) parts.first() else prefix
    val suffixOut = if (tail.isNotEmpty() && !unchanged) tail else suffix

    fun draft(strict: Boolean = false): ContactDraft? {
        val ds = ArrayList<Labeled>()
        for (d in dates) {
            if (d.value.isBlank()) continue
            val n = PhoneLogic.normalizeDate(d.value)
            if (n == null) { if (strict) return null else ds += d } else ds += Labeled(d.label, n)
        }
        return ContactDraft(
            first, last, company, phones.toList(), emails.toList(), note, account,
            prefixOut, middle, suffixOut, phonetic, nickname, jobTitle, department, addresses.toList(), ds, sites.toList(), relations.toList(), picked.toSet(),
        )
    }
    fun back() { if (pendingPhoto != null || draft()!!.differsFrom(initial)) confirmDiscard = true else onClose() }
    fun save() {
        val d = draft(strict = true)
        if (d == null) Toast.makeText(ctx, "A date should look like 2001-04-23, or 23-04 with no year", Toast.LENGTH_LONG).show()
        else if (d.isEmpty && pendingPhoto == null) Toast.makeText(ctx, "Add a name or a number first", Toast.LENGTH_SHORT).show()
        else onSave(d)
    }
    BackHandler { back() }


    @Composable
    fun Line(content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) { content() }
    }
    @Composable
    fun Remove(onClick: () -> Unit) {
        Box(Modifier.clip(KomaPill).clickable { onClick() }.padding(6.dp)) { Glyph("close", pal.onGround.copy(alpha = 0.55f), 18.dp, 2f) }
    }

    AppPage(title = title, sub = "Contact", onBack = { back() }, actions = { CircleBtn("check", accent = true) { save() } }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(104.dp).clickable { onPickPhoto() }, contentAlignment = Alignment.Center) {
                    if (pendingPhoto != null) Image(
                        pendingPhoto.asImageBitmap(), null,
                        Modifier.fillMaxSize().graphicsLayer { shape = KomaCorner(35.dp); clip = true },
                        contentScale = ContentScale.Crop, filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                    )
                    else Avatar(listOf(first, last).filter { it.isNotBlank() }.joinToString(" ").ifBlank { photoName }, photoUri, 104.dp, photoUri)
                }
                Pill(if (pendingPhoto != null || photoUri != null) "CHANGE PICTURE" else "ADD PICTURE", surfaceColor(0.14f), pal.onGround, height = 36) { onPickPhoto() }
                if (onDelete == null && accounts.size > 1) BasicText(
                    "SAVING TO " + (accounts.firstOrNull { it.key == account }?.label ?: "PHONE").uppercase(),
                    style = monoStyle(pal.onGround.copy(alpha = 0.5f), 10, bold = true),
                )
            }
            Column(
                Modifier.fillMaxWidth().clip(KomaCorner(24.dp)).background(surfaceColor()).padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                BasicText("NAME", style = monoStyle(pal.onGround.copy(alpha = 0.5f), 10, bold = true))
                Field(
                    full, { v -> full = v.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercaseChar() } } }, "Full name",
                    Modifier.fillMaxWidth(), style = dispStyle(pal.onGround, 28), words = true,
                )
                if (words.size > 1 || titleWord || tail.isNotEmpty()) Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("PREFIX" to prefixOut.takeIf { titleWord }.orEmpty(), "FIRST" to first, "MIDDLE" to middle, "LAST" to last, "SUFFIX" to suffixOut.takeIf { tail.isNotEmpty() }.orEmpty()).filter { it.second.isNotBlank() }.forEach { (k, v) ->
                        Row(Modifier.clip(KomaPill).background(surfaceColor(0.12f)).padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                            BasicText(k, style = monoStyle(pal.onGround.copy(alpha = 0.5f), 9, bold = true))
                            Spacer(Modifier.width(6.dp))
                            BasicText(v, style = bodyStyle(pal.onGround, 13), maxLines = 1)
                        }
                    }
                }
            }
            Group("NUMBERS") {
                phones.forEachIndexed { i, p ->
                    Line {
                        Pill(p.label.uppercase(), surfaceColor(0.14f), pal.onGround, height = 32) { chooser = Chooser(PhoneLogic.phoneLabels, p.label) { v -> phones[i] = Labeled(v, p.value) } }
                        Spacer(Modifier.width(10.dp))
                        Field(p.value, { phones[i] = Labeled(p.label, it) }, "Phone number", Modifier.weight(1f), keyboard = KeyboardType.Phone)
                        if (phones.size > 1 || p.value.isNotEmpty()) Remove { if (phones.size > 1) phones.removeAt(i) else phones[i] = Labeled(p.label, "") }
                    }
                }
                ListRow("Add number", "", "plus", pal.tiles[1 % pal.tiles.size], onClick = { phones.add(Labeled("Mobile", "")) })
            }
            if (more) {
            Group("MORE NAME FIELDS") {
                Line { Field(prefix, { prefix = it }, "Name prefix", Modifier.weight(1f), words = true) }
                Line { Field(suffix, { suffix = it }, "Name suffix", Modifier.weight(1f), words = true) }
                Line { Field(phonetic, { phonetic = it }, "Phonetic name", Modifier.weight(1f)) }
                Line { Field(nickname, { nickname = it }, "Nickname", Modifier.weight(1f), words = true) }
            }
            Group("WORK") {
                Line { Field(company, { company = it }, "Company", Modifier.weight(1f)) }
                Line { Field(jobTitle, { jobTitle = it }, "Job title", Modifier.weight(1f)) }
                Line { Field(department, { department = it }, "Department", Modifier.weight(1f)) }
            }
            Group("EMAIL") {
                emails.forEachIndexed { i, e ->
                    Line {
                        Pill(e.label.uppercase(), surfaceColor(0.14f), pal.onGround, height = 32) { chooser = Chooser(PhoneLogic.emailLabels, e.label) { v -> emails[i] = Labeled(v, e.value) } }
                        Spacer(Modifier.width(10.dp))
                        Field(e.value, { emails[i] = Labeled(e.label, it) }, "Email address", Modifier.weight(1f), keyboard = KeyboardType.Email)
                        Remove { emails.removeAt(i) }
                    }
                }
                ListRow("Add email", "", "plus", pal.tiles[2 % pal.tiles.size], onClick = { emails.add(Labeled("Home", "")) })
            }
            Group("ADDRESS") {
                addresses.forEachIndexed { i, a ->
                    Line {
                        Pill(a.label.uppercase(), surfaceColor(0.14f), pal.onGround, height = 32) { chooser = Chooser(PhoneLogic.addressLabels, a.label) { v -> addresses[i] = Labeled(v, a.value) } }
                        Spacer(Modifier.width(10.dp))
                        Field(a.value, { addresses[i] = Labeled(a.label, it) }, "Address", Modifier.weight(1f), singleLine = false)
                        Remove { addresses.removeAt(i) }
                    }
                }
                ListRow("Add address", "", "plus", pal.tiles[3 % pal.tiles.size], onClick = { addresses.add(Labeled("Home", "")) })
            }
            Group("IMPORTANT DATES") {
                dates.forEachIndexed { i, d ->
                    Line {
                        Pill(d.label.uppercase(), surfaceColor(0.14f), pal.onGround, height = 32) { chooser = Chooser(PhoneLogic.dateLabels, d.label) { v -> dates[i] = Labeled(v, d.value) } }
                        Spacer(Modifier.width(10.dp))
                        Field(d.value, { dates[i] = Labeled(d.label, it) }, "yyyy-mm-dd", Modifier.weight(1f), keyboard = KeyboardType.Number)
                        Remove { dates.removeAt(i) }
                    }
                }
                ListRow("Add date", "", "plus", pal.tiles[0], onClick = { dates.add(Labeled(if (dates.none { it.label == "Birthday" }) "Birthday" else "Anniversary", "")) })
            }
            Group("WEBSITE") {
                sites.forEachIndexed { i, w ->
                    Line {
                        Field(w, { sites[i] = it }, "Website", Modifier.weight(1f), keyboard = KeyboardType.Uri)
                        Remove { sites.removeAt(i) }
                    }
                }
                ListRow("Add website", "", "plus", pal.tiles[1 % pal.tiles.size], onClick = { sites.add("") })
            }
            Group("RELATIONSHIPS") {
                relations.forEachIndexed { i, r ->
                    Line {
                        Pill(r.label.uppercase(), surfaceColor(0.14f), pal.onGround, height = 32) { chooser = Chooser(PhoneLogic.relationLabels, r.label) { v -> relations[i] = Labeled(v, r.value) } }
                        Spacer(Modifier.width(10.dp))
                        Field(r.value, { relations[i] = Labeled(r.label, it) }, "Name", Modifier.weight(1f))
                        Remove { relations.removeAt(i) }
                    }
                }
                ListRow("Add relationship", "", "plus", pal.tiles[2 % pal.tiles.size], onClick = { relations.add(Labeled("Spouse", "")) })
            }
            val mine = allGroups.filter { it.account == account || it.id in picked }
            Group("GROUPS") {
                if (mine.isNotEmpty()) Box(Modifier.fillMaxWidth().padding(14.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        mine.forEach { g ->
                            val on = g.id in picked
                            Pill(g.title.uppercase(), if (on) pal.tiles[0] else surfaceColor(0.14f), if (on) pal.ink else pal.onGround, height = 34) {
                                if (on) picked.remove(g.id) else picked.add(g.id)
                            }
                        }
                    }
                }
                ListRow("New group", if (account.isEmpty()) "Pick an account to make groups" else "", "plus", pal.tiles[3 % pal.tiles.size], onClick = {
                    if (account.isEmpty()) Toast.makeText(ctx, "Groups need an account, such as Google. Choose one under Save to.", Toast.LENGTH_LONG).show() else newGroup = ""
                })
            }
            if (newGroup != null) Group("NEW GROUP") {
                Line {
                    Field(newGroup.orEmpty(), { newGroup = it }, "Group name", Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Pill("ADD", pal.tiles[0], pal.ink, height = 32) {
                        val g = onNewGroup(newGroup.orEmpty(), account)
                        if (g == null) Toast.makeText(ctx, "Could not make that group", Toast.LENGTH_SHORT).show()
                        else { allGroups += g; picked += g.id; newGroup = null }
                    }
                }
            }
            Group("NOTE") {
                Line { Field(note, { note = it }, "Note", Modifier.weight(1f), singleLine = false) }
            }
            }
            Pill(if (more) "SHOW LESS" else "SHOW MORE", surfaceColor(0.12f), pal.onGround, Modifier.fillMaxWidth(), height = 48) { more = !more }
            if (onDelete == null && accounts.size > 1) Group("SAVE TO") {
                Dropdown(accounts.map { it.key to it.label }, account, "Account") { account = it; picked.clear() }
            }
            if (onDelete != null) Pill("DELETE CONTACT", Color(0xFFE5484D), Color.White, Modifier.fillMaxWidth(), height = 48) { confirmDelete = true }
        }
    }
    chooser?.let { c ->
        Sheet(onDismiss = { chooser = null }) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                c.options.forEach { o ->
                    val on = o == c.current
                    Row(
                        Modifier.fillMaxWidth().clip(KomaCorner(14.dp)).background(if (on) pal.tiles[0].copy(alpha = 0.16f) else Color.Transparent)
                            .clickable { c.pick(o); chooser = null }.padding(horizontal = 14.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicText(o.uppercase(), style = monoStyle(if (on) pal.onGround else pal.onGround.copy(alpha = 0.75f), 12, bold = on), modifier = Modifier.weight(1f))
                        if (on) Glyph("check", pal.tiles[0], 18.dp, 3f)
                    }
                }
            }
        }
    }
    if (confirmDiscard) Sheet(onDismiss = { confirmDiscard = false }) {
        BasicText("DISCARD YOUR CHANGES?", style = monoStyle(pal.onGround.copy(alpha = 0.7f), 11, bold = true))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("KEEP EDITING", surfaceColor(0.14f), pal.onGround, Modifier.weight(1f), height = 48) { confirmDiscard = false }
            Pill("DISCARD", Color(0xFFE5484D), Color.White, Modifier.weight(1f), height = 48) { confirmDiscard = false; onClose() }
        }
    }
    if (confirmDelete && onDelete != null) Sheet(onDismiss = { confirmDelete = false }) {
        BasicText("DELETE ${initial.cleaned().let { c -> listOf(c.first, c.last).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "THIS CONTACT" } }.uppercase()}?", style = monoStyle(pal.onGround.copy(alpha = 0.7f), 11, bold = true))
        BasicText("It is removed from this phone and from the account it syncs with.", style = bodyStyle(pal.onGround.copy(alpha = 0.7f), 14))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("CANCEL", surfaceColor(0.14f), pal.onGround, Modifier.weight(1f), height = 48) { confirmDelete = false }
            Pill("DELETE", Color(0xFFE5484D), Color.White, Modifier.weight(1f), height = 48) { confirmDelete = false; onDelete() }
        }
    }
}
