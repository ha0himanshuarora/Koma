package app.koma.launcher.data

import java.util.UUID

/** One line of a checklist note. The id only keeps rows steady while editing; it is not saved. */
data class Check(val id: Int, val text: String, val done: Boolean)

/** Helpers for notes: checklists stored as text, previews, ordering, the bin. */
object Notes {
    const val BIN_DAYS = 30
    const val BIN_MS = BIN_DAYS * 24L * 60 * 60 * 1000

    fun items(body: String): List<Check> =
        body.lines().filter { it.isNotBlank() }.mapIndexed { i, line ->
            when {
                line.startsWith("[x] ") -> Check(i, line.drop(4), true)
                line.startsWith("[ ] ") -> Check(i, line.drop(4), false)
                else -> Check(i, line.trim(), false)
            }
        }

    fun join(items: List<Check>): String =
        items.filter { it.text.isNotBlank() }.joinToString("\n") { (if (it.done) "[x] " else "[ ] ") + it.text.trim() }

    /** Plain text of a note, for sharing and search. */
    fun plain(n: Note): String =
        if (n.kind == 1) items(n.body).joinToString("\n") { (if (it.done) "x " else "- ") + it.text } else n.body

    /** What to call a note in a list: its title, else the first line of its text. */
    fun heading(n: Note): String =
        n.title.ifBlank { plain(n).lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty() }.ifBlank { "Untitled" }

    fun words(text: String): Int = text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }

    /** Pinned notes first, then by [mode]: "updated", "created" or "title". */
    fun sort(list: List<Note>, mode: String): List<Note> {
        val base = compareByDescending<Note> { it.pinned }
        val order = when (mode) {
            "title" -> base.thenBy { heading(it).lowercase() }
            "created" -> base.thenByDescending { if (it.created > 0) it.created else it.updated }
            else -> base.thenByDescending { it.updated }
        }
        return list.sortedWith(order)
    }

    /** The folders from the top level down to [id] (empty for the top level). */
    fun path(folders: List<NoteFolder>, id: String): List<NoteFolder> {
        val out = ArrayList<NoteFolder>()
        var cur = id
        while (cur.isNotEmpty() && out.size < 32) {
            val f = folders.firstOrNull { it.id == cur } ?: break
            out.add(0, f)
            cur = f.parent
        }
        return out
    }

    /** The folders directly inside [parent]: pinned ones first, then by name. */
    fun children(folders: List<NoteFolder>, parent: String): List<NoteFolder> =
        folders.filter { it.parent == parent }.sortedWith(compareByDescending<NoteFolder> { it.pinned }.thenBy { it.name.lowercase() })

    /** The folder a note shows in: its own, or the top level when that folder is gone. */
    fun home(folders: List<NoteFolder>, n: Note): String = if (folders.any { it.id == n.folder }) n.folder else ""

    /** [id] and every folder inside it, however deep. */
    fun within(folders: List<NoteFolder>, id: String): Set<String> {
        val s = mutableSetOf(id)
        var added = true
        while (added) {
            added = false
            folders.forEach { if (it.parent in s && s.add(it.id)) added = true }
        }
        return s
    }

    /** Older notes carried a label; each label becomes a top-level folder. Null when there is nothing to convert. */
    fun migrateLabels(notes: List<Note>, folders: List<NoteFolder>): Pair<List<Note>, List<NoteFolder>>? {
        if (notes.none { it.label.isNotEmpty() }) return null
        val made = folders.toMutableList()
        val now = System.currentTimeMillis()
        val moved = notes.map { n ->
            when {
                n.label.isEmpty() -> n
                n.label.isBlank() -> n.copy(label = "")
                else -> {
                    val name = n.label.trim()
                    val f = made.firstOrNull { it.parent == "" && it.name.equals(name, true) }
                        ?: NoteFolder(UUID.randomUUID().toString(), name, created = now).also { made.add(it) }
                    n.copy(folder = f.id, label = "")
                }
            }
        }
        return moved to made
    }

    fun live(all: List<Note>): List<Note> = all.filter { it.trashed == 0L && !it.archived }

    fun matches(n: Note, q: String): Boolean =
        q.isBlank() || n.title.contains(q, true) || plain(n).contains(q, true)
}
