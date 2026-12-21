package app.koma.launcher.ui

import android.content.Intent
import android.widget.Toast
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.items as staggeredItems
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.Check
import app.koma.launcher.data.Note
import app.koma.launcher.data.NoteFolder
import app.koma.launcher.data.Notes
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private fun freshNote(folder: String = ""): Note {
    val now = System.currentTimeMillis()
    return Note(UUID.randomUUID().toString(), "", "", now, created = now, folder = folder)
}

private val folderIcons = listOf("folder", "note", "tasks", "star", "bag", "bolt", "moon", "music", "globe")

/** Notes: a grid or list with search, folders, archive and a bin; text or checklist notes. */
@Composable
fun NotesScreen(state: HomeState) {
    // A home tile can ask to open one note (or a new one) straight away.
    var editing by remember {
        mutableStateOf(state.noteOpenId?.let { id -> if (id == "new") freshNote() else state.notes.firstOrNull { it.id == id } })
    }
    var direct by remember { mutableStateOf(editing != null) }
    LaunchedEffect(Unit) { state.noteOpenId = null }
    val e = editing
    if (e != null) {
        NoteEditor(state, e) {
            editing = null
            if (direct) {
                direct = false
                state.goHome()
            }
        }
    } else {
        NoteList(state) { editing = it }
    }
}

@Composable
private fun NoteList(state: HomeState, onOpen: (Note) -> Unit) {
    val pal = state.palette
    val prefs = state.prefs
    var query by remember { mutableStateOf("") }
    var view by remember { mutableStateOf("all") }
    // The folder being looked at ("" = top level), the folder sheet being filled in, and whether the move sheet is open.
    var folder by remember { mutableStateOf("") }
    var folderEdit by remember { mutableStateOf<NoteFolder?>(null) }
    var moveAsk by remember { mutableStateOf(false) }
    var binNote by remember { mutableStateOf<Note?>(null) }
    val ctx = LocalContext.current
    // Notes picked by a long press; while any are picked, taps pick more and the bottom pill offers what can be done with them.
    val picked = remember { mutableStateListOf<String>() }
    var colorAsk by remember { mutableStateOf(false) }
    var moreOpen by remember { mutableStateOf(false) }
    val importMd = rememberMarkdownImport(state)
    val exportMd = rememberMarkdownExport(state)

    val folders = state.noteFolders
    val v = view
    val here = if (folders.any { it.id == folder }) folder else ""
    val crumbs = Notes.path(folders, here)
    val flat = v != "all" || query.isNotBlank()
    val sub = if (flat) emptyList() else Notes.children(folders, here)
    val pool = when (v) {
        "archive" -> state.notes.filter { it.archived && it.trashed == 0L }
        "bin" -> state.notes.filter { it.trashed > 0L }.sortedByDescending { it.trashed }
        else -> Notes.live(state.notes)
    }
    val matching = pool.filter {
        Notes.matches(it, query) && when {
            v == "pinned" -> it.pinned
            v == "lists" -> it.kind == 1
            v == "all" && query.isBlank() -> Notes.home(folders, it) == here
            else -> true
        }
    }
    val shown = if (v == "bin") matching else Notes.sort(matching, prefs.notesSort)
    val placeOf: (Note) -> String = { n -> if (!flat || v == "bin") "" else Notes.path(folders, Notes.home(folders, n)).joinToString(" / ") { it.name } }
    val liveNotes = Notes.live(state.notes)
    val countIn: (String) -> Int = { id -> Notes.within(folders, id).let { ids -> liveNotes.count { Notes.home(folders, it) in ids } } }
    val grid = prefs.notesGrid
    val open: (Note) -> Unit = { if (picked.isNotEmpty()) { if (it.id in picked) picked.remove(it.id) else picked.add(it.id) } else if (v == "bin") binNote = it else onOpen(it) }
    val pick: (Note) -> Unit = { if (it.id !in picked) picked.add(it.id) }
    androidx.activity.compose.BackHandler(enabled = picked.isNotEmpty()) { picked.clear() }
    val up = { folder = crumbs.dropLast(1).lastOrNull()?.id ?: "" }
    androidx.activity.compose.BackHandler(enabled = picked.isEmpty() && here.isNotEmpty() && v == "all") { up() }
    val chosen = state.notes.filter { it.id in picked }
    val total = Notes.live(state.notes).size

    Box(Modifier.fillMaxSize()) {
        val navIds = listOf("all", "pinned", "lists", "archive", "bin")
        AppPage(
            "Notes",
            if (picked.isNotEmpty()) "${picked.size} selected" else "",
            onBack = { if (picked.isNotEmpty()) picked.clear() else if (here.isNotEmpty() && v == "all") up() else state.exitApp() },
            actions = {
                if (picked.isNotEmpty()) {
                    val all = shown.isNotEmpty() && picked.size >= shown.size
                    CircleBtn("check", accent = all) { picked.clear(); if (!all) picked.addAll(shown.map { it.id }) }
                    CircleBtn("close") { picked.clear() }
                } else if (v == "bin") {
                    if (pool.isNotEmpty()) CircleBtn("trash") {
                        state.confirm("Empty the bin?", "This can't be undone.", "DELETE FOREVER") { state.emptyBin() }
                    }
                } else {
                    CircleBtn(if (grid) "list" else "all") { prefs.notesGrid = !grid }
                    CircleBtn("more") { moreOpen = true }
                    CircleBtn("plus", accent = true) { onOpen(freshNote(here)) }
                }
            },
            nav = if (picked.isNotEmpty()) ({
                val ids = picked.toList()
                val allPinned = chosen.isNotEmpty() && chosen.all { it.pinned }
                val done = { picked.clear() }
                val items = if (v == "bin") listOf<Triple<String, String, () -> Unit>>(
                    Triple("refresh", "Restore") { state.editNotes(ids) { it.copy(trashed = 0L) }; done() },
                    Triple("trash", "Delete forever") {
                        state.confirm(
                            "Delete ${ids.size} note${if (ids.size == 1) "" else "s"} for good?", "This can't be undone.", "DELETE FOREVER",
                        ) { state.deleteNotes(ids); picked.clear() }
                    },
                ) else listOf<Triple<String, String, () -> Unit>>(
                    Triple(if (allPinned) "unpin" else "pin", if (allPinned) "Unpin" else "Pin") { state.editNotes(ids) { it.copy(pinned = !allPinned) }; done() },
                    Triple("palette", "Colour") { colorAsk = true },
                    Triple("folder", "Move") { moveAsk = true },
                    Triple("archive", if (v == "archive") "Unarchive" else "Archive") { state.editNotes(ids) { it.copy(archived = v != "archive", pinned = false) }; done() },
                    Triple("share", "Share") {
                        val text = chosen.joinToString("\n\n") { (if (it.title.isNotBlank()) it.title + "\n" else "") + Notes.plain(it) }
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                        try { ctx.startActivity(Intent.createChooser(send, "Share notes").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { }
                        done()
                    },
                    Triple("upload", "Export") { exportMd(chosen.toList()); done() },
                    Triple("trash", "Move to bin") {
                        state.editNotes(ids) { it.copy(trashed = System.currentTimeMillis(), pinned = false) }
                        Toast.makeText(ctx, "Moved to bin for ${Notes.BIN_DAYS} days", Toast.LENGTH_SHORT).show()
                        done()
                    },
                )
                ActionPill(items)
            }) else ({
                PillNav(
                    listOf("note" to "ALL", "pin" to "PINNED", "tasks" to "LISTS", "archive" to "ARCHIVE", "trash" to "BIN"),
                    navIds.indexOf(v).coerceAtLeast(0),
                ) { view = navIds[it] }
            }),
            floating = true,
        ) {
            // The search box, the folders and the notes are one list, so they all scroll up behind the buttons.
            val searchBox: @Composable () -> Unit = {
                Row(
                    Modifier.fillMaxWidth().clip(KomaCorner(50)).background(surfaceColor()).padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Glyph("search", pal.onGround.copy(alpha = 0.6f), 20.dp, 2f)
                    Spacer(Modifier.width(10.dp))
                    Field(query, { query = it }, "Search notes", Modifier.weight(1f))
                }
            }
            val showCrumbs = here.isNotEmpty() && !flat
            val crumbRow: @Composable () -> Unit = {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf<NoteFolder?>(null).plus(crumbs).forEach { c ->
                        val on = c?.id == here || (c == null && here.isEmpty())
                        Box(
                            Modifier.height(40.dp).clip(KomaCorner(50)).background(if (on) pal.tiles[0] else surfaceColor())
                                .clickable { folder = c?.id ?: "" }.padding(horizontal = 18.dp),
                            contentAlignment = Alignment.Center,
                        ) { BasicText(c?.name ?: "Notes", style = bodyStyle(if (on) pal.ink else pal.onGround, 15, medium = true), maxLines = 1) }
                    }
                }
            }
            val emptyIcon: @Composable () -> Unit = {
                Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                    Glyph(
                        when {
                            query.isNotBlank() -> "search"
                            v == "archive" -> "archive"
                            v == "bin" -> "trash"
                            v == "pinned" -> "pin"
                            v == "lists" -> "tasks"
                            here.isNotEmpty() -> "folder"
                            else -> "note"
                        },
                        pal.onGround.copy(alpha = 0.3f), 64.dp, 1.6f,
                    )
                }
            }
            val topRoom = androidx.compose.foundation.layout.PaddingValues(top = LocalHeaderInset.current, bottom = LocalFooterInset.current)
            val right = state.prefs.sliderSide == "right"
            // Rows ahead of the notes (search, breadcrumbs, folders, empty icon), to turn a list position back into a note.
            val empty = shown.isEmpty() && sub.isEmpty()
            val lead = 1 + (if (showCrumbs) 1 else 0) + sub.size + (if (empty) 1 else 0)
            val sortMode = prefs.notesSort
            val noteLabel: (Int) -> String = { idx ->
                shown.getOrNull((idx - lead).coerceAtLeast(0))?.let {
                    when {
                        it.pinned -> "PINNED"
                        sortMode == "title" -> Notes.heading(it).take(1).uppercase()
                        sortMode == "created" -> app.koma.launcher.data.SmsLogic.dayLabel(if (it.created > 0) it.created else it.updated).uppercase()
                        else -> app.koma.launcher.data.SmsLogic.dayLabel(it.updated).uppercase()
                    }
                }.orEmpty()
            }
            Box(Modifier.weight(1f)) {
            if (grid) {
                val gridState = androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState()
                LazyVerticalStaggeredGrid(
                    StaggeredGridCells.Fixed(2), Modifier.fillMaxSize(), state = gridState, contentPadding = topRoom,
                    verticalItemSpacing = 10.dp, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "search", span = androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan.FullLine) { searchBox() }
                    if (showCrumbs) item(key = "crumbs", span = androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan.FullLine) { crumbRow() }
                    staggeredItems(sub, key = { "f" + it.id }) { f -> FolderTile(state, f, countIn(f.id), { folderEdit = f }) { folder = f.id } }
                    if (empty) item(key = "none", span = androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan.FullLine) { emptyIcon() }
                    staggeredItems(shown, key = { it.id }) { NoteCard(state, it, true, placeOf(it), it.id in picked, { pick(it) }) { open(it) } }
                }
                FastScroll(gridState, right, noteLabel, top = LocalHeaderInset.current, bottom = LocalFooterInset.current)
            } else {
                val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = topRoom, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item(key = "search") { searchBox() }
                    if (showCrumbs) item(key = "crumbs") { crumbRow() }
                    items(sub, key = { "f" + it.id }) { f -> FolderTile(state, f, countIn(f.id), { folderEdit = f }) { folder = f.id } }
                    if (empty) item(key = "none") { emptyIcon() }
                    items(shown, key = { it.id }) { NoteCard(state, it, false, placeOf(it), it.id in picked, { pick(it) }) { open(it) } }
                }
                FastScroll(listState, right, noteLabel, top = LocalHeaderInset.current, bottom = LocalFooterInset.current)
            }
            }
        }

        if (moreOpen) Sheet(onDismiss = { moreOpen = false }) {
            Group {
                ListRow("New folder", if (here.isEmpty()) "At the top level" else "Inside ${crumbs.last().name}", "folder", onClick = {
                    moreOpen = false
                    view = "all"
                    folderEdit = NoteFolder(UUID.randomUUID().toString(), "", here, created = System.currentTimeMillis())
                })
                ChipRow(
                    listOf("updated" to "LAST EDITED", "created" to "DATE CREATED", "title" to "TITLE"), prefs.notesSort, title = "Sort notes",
                ) { prefs.notesSort = it }
            }
            Group {
                ListRow("Import Markdown", "Add .md, .txt or a zip of them", "download", onClick = { moreOpen = false; importMd() })
                ListRow("Export all notes", "One .md file per note, in a zip", "upload", onClick = {
                    moreOpen = false
                    exportMd(state.notes.filter { it.trashed == 0L }.sortedByDescending { it.updated })
                })
            }
        }
        if (colorAsk) Sheet(onDismiss = { colorAsk = false }) {
            BasicText("COLOUR", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                (listOf(-1) + pal.tiles.indices).forEach { c ->
                    val on = chosen.isNotEmpty() && chosen.all { it.color == c }
                    Box(
                        Modifier.size(44.dp).clip(KomaCorner(14.dp)).background(if (c < 0) surfaceColor(0.16f) else pal.tiles[c])
                            .then(if (on) Modifier.border(3.dp, pal.onGround, KomaCorner(14.dp)) else Modifier)
                            .clickable { val ids = picked.toList(); state.editNotes(ids) { it.copy(color = c) }; colorAsk = false; picked.clear() },
                        contentAlignment = Alignment.Center,
                    ) { if (c < 0) Glyph("close", pal.onGround.copy(alpha = 0.7f), 18.dp, 2.2f) }
                }
            }
        }
        if (moveAsk) MoveSheet(state, { moveAsk = false }) { to ->
            val ids = picked.toList()
            state.editNotes(ids) { it.copy(folder = to) }
            Toast.makeText(ctx, "Moved to " + (Notes.path(folders, to).lastOrNull()?.name ?: "Notes"), Toast.LENGTH_SHORT).show()
            moveAsk = false
            picked.clear()
        }
        folderEdit?.let { f ->
            FolderSheet(state, f, { folderEdit = null }) { out ->
                val ids = Notes.within(folders, out.id)
                exportMd(liveNotes.filter { Notes.home(folders, it) in ids })
            }
        }

        val b = binNote
        if (b != null) {
            Sheet(onDismiss = { binNote = null }, header = {
                BasicText(b.title.ifBlank { "Untitled" }, style = dispStyle(pal.onGround, 22), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }) {
                Group {
                    ListRow("Restore", "", "refresh", onClick = {
                        state.restoreNote(b.id)
                        binNote = null
                    })
                    DeleteRow("Delete forever") {
                        binNote = null
                        state.confirm("Delete this note for good?", "This can't be undone.", "DELETE FOREVER") { state.deleteNote(b.id) }
                    }
                }
            }
        }
    }
}

private fun tagDate(ms: Long): String {
    val d = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
    val today = java.time.LocalDate.now()
    val days = java.time.temporal.ChronoUnit.DAYS.between(d, today)
    return when {
        days == 0L -> "TODAY"
        days in 1..6 -> d.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault())).uppercase()
        else -> d.format(DateTimeFormatter.ofPattern("MMM d", Locale.getDefault())).uppercase()
    }
}

/** A note's colour: the one picked for it, else [plain]. */
internal fun noteTone(tiles: List<Color>, n: Note, plain: Color): Color = if (n.color >= 0) tiles[n.color % tiles.size] else plain

/** One note as a rounded card, plain or in the colour picked for it: a small mono tag, a heavy title and a preview. */
@Composable
private fun NoteCard(state: HomeState, n: Note, grid: Boolean, place: String, selected: Boolean, onLong: () -> Unit, onClick: () -> Unit) {
    val pal = state.palette
    val tone = if (n.color >= 0) pal.tiles[n.color % pal.tiles.size] else null
    val fill = tone ?: cardBg()
    val fg = if (tone != null) pal.ink else pal.onGround
    val items = if (n.kind == 1) Notes.items(n.body) else emptyList()
    val tagLeft = when {
        n.trashed > 0L -> {
            val left = (Notes.BIN_DAYS - (System.currentTimeMillis() - n.trashed) / 86_400_000L).coerceAtLeast(0)
            "DELETES IN $left D"
        }
        n.pinned -> "PINNED"
        n.kind == 1 -> "LIST / ${items.count { it.done }} OF ${items.size}"
        else -> tagDate(n.updated)
    }
    val tagRight = if (n.pinned && n.trashed == 0L) tagDate(n.updated) else ""
    Box {
    Column(
        Modifier.fillMaxWidth().clip(KomaCorner(28.dp)).background(fill).combinedClickable(onClick = onClick, onLongClick = onLong)
            .then(if (selected) Modifier.border(3.dp, pal.onGround, KomaCorner(28.dp)) else Modifier).padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            BasicText(tagLeft, style = monoStyle(fg.copy(alpha = 0.75f), 10, bold = true), maxLines = 1)
            if (tagRight.isNotEmpty()) BasicText(tagRight, style = monoStyle(fg.copy(alpha = 0.75f), 10, bold = true), maxLines = 1)
        }
        if (n.title.isNotBlank()) {
            BasicText(n.title, style = dispStyle(fg, if (grid) 24 else 28), maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (n.kind == 1) {
            val ordered = items.filter { !it.done } + items.filter { it.done }
            if (ordered.isNotEmpty()) {
                BasicText(ordered.joinToString(", ") { it.text }, style = bodyStyle(fg.copy(alpha = 0.85f), 15), maxLines = if (grid) 5 else 3, overflow = TextOverflow.Ellipsis)
            }
        } else if (n.body.isNotBlank()) {
            BasicText(n.body, style = bodyStyle(fg.copy(alpha = 0.85f), 15), maxLines = if (grid) 8 else 3, overflow = TextOverflow.Ellipsis)
        }
        if (n.title.isBlank() && n.body.isBlank()) Glyph("note", fg.copy(alpha = 0.4f), 22.dp, 1.8f)
        if (place.isNotEmpty()) {
            BasicText(
                place.uppercase(), style = monoStyle(fg.copy(alpha = 0.85f), 9, bold = true), maxLines = 1,
                modifier = Modifier.clip(KomaCorner(50)).background(fg.copy(alpha = 0.12f)).padding(horizontal = 9.dp, vertical = 3.dp),
            )
        }
    }
    if (selected) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(26.dp).clip(KomaCorner(9.dp)).background(pal.onGround), contentAlignment = Alignment.Center) { Glyph("check", pal.ground, 16.dp, 3f) }
    }
}

/** A folder as a small card: its icon in its colour, its name and how many notes are in it. */
@Composable
private fun FolderTile(state: HomeState, f: NoteFolder, count: Int, onLong: () -> Unit, onClick: () -> Unit) {
    val pal = state.palette
    val tone = if (f.color >= 0) pal.tiles[f.color % pal.tiles.size] else null
    Row(
        Modifier.fillMaxWidth().clip(KomaCorner(24.dp)).background(cardBg()).combinedClickable(onClick = onClick, onLongClick = onLong).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(42.dp).clip(KomaCorner(14.dp)).background(tone ?: surfaceColor(0.16f)), contentAlignment = Alignment.Center) {
            Glyph(f.icon, if (tone != null) pal.ink else pal.onGround, 22.dp, 2f)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(f.name, style = dispStyle(pal.onGround, 18), maxLines = 1, overflow = TextOverflow.Ellipsis)
            BasicText(
                (if (count == 1) "1 NOTE" else "$count NOTES") + if (f.pinned) " / PINNED" else "",
                style = monoStyle(pal.onGround.copy(alpha = 0.6f), 9, bold = true), maxLines = 1,
            )
        }
    }
}

/** Makes or changes a folder: name, colour, icon, pinned; for an existing one also export and delete. */
@Composable
private fun FolderSheet(state: HomeState, init: NoteFolder, onDismiss: () -> Unit, onExport: (NoteFolder) -> Unit) {
    val pal = state.palette
    val isNew = state.noteFolders.none { it.id == init.id }
    var name by remember { mutableStateOf(init.name) }
    var color by remember { mutableIntStateOf(init.color) }
    var icon by remember { mutableStateOf(init.icon) }
    var pinned by remember { mutableStateOf(init.pinned) }
    fun save() {
        if (name.isBlank()) return
        state.saveNoteFolder(init.copy(name = name.trim(), color = color, icon = icon, pinned = pinned))
        onDismiss()
    }
    Sheet(onDismiss = onDismiss) {
        BasicText(if (isNew) "NEW FOLDER" else "FOLDER", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true))
        Field(
            name, { name = it.take(40) }, "Folder name",
            Modifier.fillMaxWidth().clip(KomaCorner(12.dp)).background(pal.onGround.copy(alpha = 0.08f)).padding(12.dp),
            onDone = { save() },
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            (listOf(-1) + pal.tiles.indices).forEach { c ->
                Box(
                    Modifier.size(44.dp).clip(KomaCorner(14.dp)).background(if (c < 0) surfaceColor(0.16f) else pal.tiles[c])
                        .then(if (color == c) Modifier.border(3.dp, pal.onGround, KomaCorner(14.dp)) else Modifier)
                        .clickable { color = c },
                    contentAlignment = Alignment.Center,
                ) { if (c < 0) Glyph("close", pal.onGround.copy(alpha = 0.7f), 18.dp, 2.2f) }
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            folderIcons.forEach { g ->
                val tone = if (color >= 0) pal.tiles[color % pal.tiles.size] else surfaceColor(0.16f)
                Box(
                    Modifier.size(44.dp).clip(KomaCorner(14.dp)).background(if (icon == g) tone else surfaceColor(0.06f))
                        .then(if (icon == g) Modifier.border(3.dp, pal.onGround, KomaCorner(14.dp)) else Modifier)
                        .clickable { icon = g },
                    contentAlignment = Alignment.Center,
                ) { Glyph(g, if (icon == g && color >= 0) pal.ink else pal.onGround, 22.dp, 2f) }
            }
        }
        Group { SwitchRow("Pin to top", "", pinned) { pinned = it } }
        Pill(if (isNew) "CREATE" else "SAVE", pal.tiles[0], pal.ink, Modifier.fillMaxWidth(), height = 48) { save() }
        if (!isNew) Group {
            ListRow("Export folder", "Its notes in a zip", "upload", onClick = { onExport(init); onDismiss() })
            DeleteRow("Delete folder") {
                onDismiss()
                state.confirm("Delete ${init.name}?", "Notes and folders inside move up a level.") { state.deleteNoteFolder(init.id) }
            }
        }
    }
}

/** Pick a folder (or the top level) to put notes in. */
@Composable
private fun MoveSheet(state: HomeState, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val pal = state.palette
    val folders = state.noteFolders
    val rows = ArrayList<NoteFolder>()
    fun walk(parent: String, depth: Int) {
        Notes.children(folders, parent).forEach { rows.add(it); if (depth < 12) walk(it.id, depth + 1) }
    }
    walk("", 0)
    Sheet(onDismiss = onDismiss) {
        BasicText("MOVE TO", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true))
        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
            Group {
                ListRow("Notes", "Top level", "note", onClick = { onPick("") })
                rows.forEach { f ->
                    val trail = Notes.path(folders, f.id).dropLast(1).joinToString(" / ") { it.name }
                    ListRow(f.name, trail, f.icon, onClick = { onPick(f.id) })
                }
            }
        }
    }
}

@Composable
private fun SmallX(onClick: () -> Unit) {
    val pal = LocalPalette.current
    Box(Modifier.size(32.dp).clip(KomaPill).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Glyph("close", pal.onGround.copy(alpha = 0.6f), 18.dp, 2.2f)
    }
}

@Composable
private fun NoteEditor(state: HomeState, note: Note, onClose: () -> Unit) {
    val pal = state.palette
    val ctx = LocalContext.current
    var title by remember(note.id) { mutableStateOf(note.title) }
    var body by remember(note.id) { mutableStateOf(if (note.kind == 1) "" else note.body) }
    var items by remember(note.id) { mutableStateOf(if (note.kind == 1) Notes.items(note.body) else emptyList()) }
    var kind by remember(note.id) { mutableIntStateOf(note.kind) }
    var pinned by remember(note.id) { mutableStateOf(note.pinned) }
    var color by remember(note.id) { mutableIntStateOf(note.color) }
    var folder by remember(note.id) { mutableStateOf(note.folder) }
    var showMove by remember(note.id) { mutableStateOf(false) }
    var archived by remember(note.id) { mutableStateOf(note.archived) }
    var newItem by remember(note.id) { mutableStateOf("") }
    var showOptions by remember(note.id) { mutableStateOf(false) }
    var gone by remember(note.id) { mutableStateOf(false) }
    val exportMd = rememberMarkdownExport(state)

    fun current(): Note = note.copy(
        title = title, body = if (kind == 1) Notes.join(items) else body, kind = kind,
        pinned = pinned, color = color, folder = folder, archived = archived,
    )

    fun persist(final: Boolean) {
        if (gone) return
        val c = current()
        val blank = c.title.isBlank() && c.body.isBlank()
        val saved = state.notes.any { it.id == note.id }
        when {
            blank && !saved -> Unit
            blank && final -> state.deleteNote(note.id)
            else -> state.saveNote(c)
        }
    }
    LaunchedEffect(title, body, items, kind, pinned, color, folder, archived) {
        delay(400)
        persist(false)
    }
    DisposableEffect(note.id) { onDispose { persist(true) } }

    fun addItem() {
        if (newItem.isBlank()) return
        items = items + Check((items.maxOfOrNull { it.id } ?: -1) + 1, newItem.trim(), false)
        newItem = ""
    }

    fun setKind(k: Int) {
        if (k == kind) return
        if (k == 1) {
            items = Notes.items(body)
            body = ""
        } else {
            body = items.joinToString("\n") { it.text }
            items = emptyList()
        }
        kind = k
    }

    fun share() {
        try {
            val c = current()
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, c.title)
                putExtra(Intent.EXTRA_TEXT, (if (c.title.isNotBlank()) c.title + "\n\n" else "") + Notes.plain(c))
            }
            ctx.startActivity(Intent.createChooser(send, "Share note"))
        } catch (e: Exception) {
            // nothing can take text
        }
    }

    Box(Modifier.fillMaxSize()) {
        Page(
            "Note",
            if (archived) "ARCHIVED" else Notes.path(state.noteFolders, folder).joinToString(" / ") { it.name }.uppercase().ifEmpty { "BUILT-IN / NOTES" },
            onBack = {
                persist(true)
                onClose()
            },
            scroll = false,
            actions = {
                Box(
                    Modifier.size(40.dp).clip(KomaPill).background(pal.onGround.copy(alpha = 0.14f)).clickable { pinned = !pinned },
                    contentAlignment = Alignment.Center,
                ) { Glyph(if (pinned) "unpin" else "pin", pal.onGround, 20.dp, 2f) }
                Spacer(Modifier.width(6.dp))
                Box(
                    Modifier.size(40.dp).clip(KomaPill).background(pal.onGround).clickable { showOptions = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        repeat(3) { Box(Modifier.size(4.dp).clip(KomaPill).background(pal.ground)) }
                    }
                }
            },
        ) {
            if (color >= 0) {
                Box(Modifier.width(48.dp).height(8.dp).clip(KomaCorner(50)).background(pal.tiles[color % pal.tiles.size]))
            }
            Field(title, { title = it }, "Title", Modifier.fillMaxWidth(), style = dispStyle(pal.onGround, 26))
            if (kind == 1) {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val open = items.filter { !it.done }
                    val done = items.filter { it.done }
                    @Composable
                    fun row(c: Check) {
                        key(c.id) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                CheckBox(c.done, pal.tiles[0], pal.ink) {
                                    items = items.map { if (it.id == c.id) it.copy(done = !it.done) else it }
                                }
                                Field(
                                    c.text, { t -> items = items.map { if (it.id == c.id) it.copy(text = t) else it } }, "Item", Modifier.weight(1f),
                                    style = bodyStyle(pal.onGround.copy(alpha = if (c.done) 0.5f else 1f), 16).copy(
                                        textDecoration = if (c.done) TextDecoration.LineThrough else TextDecoration.None,
                                    ),
                                )
                                SmallX { items = items.filterNot { it.id == c.id } }
                            }
                        }
                    }
                    open.forEach { row(it) }
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) { Glyph("plus", pal.onGround.copy(alpha = 0.6f), 20.dp, 2.2f) }
                        Field(newItem, { newItem = it }, "Add item", Modifier.weight(1f), style = bodyStyle(pal.onGround, 16), onDone = { addItem() }, keepKeyboard = true)
                    }
                    if (done.isNotEmpty()) {
                        SectionLabel("COMPLETED ${done.size}")
                        done.forEach { row(it) }
                    }
                }
            } else {
                MarkdownEditor(body, { body = it }, Modifier.fillMaxWidth().weight(1f))
            }
        }

        if (showMove) MoveSheet(state, { showMove = false }) { folder = it; showMove = false }

        if (showOptions) {
            Sheet(onDismiss = { showOptions = false }) {
                Group {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { Glyph("palette", pal.onGround, 22.dp, 2f) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            (listOf(-1) + pal.tiles.indices.toList()).forEach { c ->
                                Box(
                                    Modifier.size(26.dp).clip(KomaPill).background(if (c < 0) pal.onGround.copy(alpha = 0.2f) else pal.tiles[c])
                                        .then(if (color == c) Modifier.border(2.5.dp, pal.onGround, KomaPill) else Modifier)
                                        .clickable { color = c },
                                    contentAlignment = Alignment.Center,
                                ) { if (c < 0) Glyph("close", pal.onGround.copy(alpha = 0.8f), 14.dp, 2.4f) }
                            }
                        }
                    }
                }
                Group {
                    SwitchRow("Checklist", "", kind == 1) { setKind(if (it) 1 else 0) }
                    ListRow(
                        "Folder", Notes.path(state.noteFolders, folder).joinToString(" / ") { it.name }.ifEmpty { "Top level" }, "folder",
                        onClick = { showOptions = false; showMove = true },
                    )
                }
                Group {
                    ListRow("Share", "", "share", onClick = { share() })
                    ListRow("Export as Markdown", "", "upload", onClick = { exportMd(listOf(current())); showOptions = false })
                    ListRow(if (archived) "Move back to notes" else "Archive", "", "archive", onClick = {
                        archived = !archived
                        if (archived) pinned = false
                        showOptions = false
                    })
                    ListRow("Move to bin", "", "trash", onClick = {
                        val c = current()
                        if (c.title.isNotBlank() || c.body.isNotBlank()) {
                            state.saveNote(c)
                            state.trashNote(note.id)
                        }
                        gone = true
                        showOptions = false
                        onClose()
                    })
                }
            }
        }
    }
}
