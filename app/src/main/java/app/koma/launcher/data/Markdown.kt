package app.koma.launcher.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Notes as Markdown files: reading one in, writing one out, and a zip of many. */
object Md {
    private val task = Regex("""^\s*[-*+]\s+\[([ xX])]\s+(.*)$""")
    private val h1 = Regex("""^#\s+(.+?)\s*#*\s*$""")
    private val frontTitle = Regex("""(?m)^title:\s*(.+)$""")
    private val exts = setOf("md", "markdown", "mdown", "txt")
    private val bad = Regex("""[\\/:*?"<>|\n\r]""")

    /** The note as Markdown: its title as a heading, then the text, or a checklist as task items. */
    fun toMarkdown(n: Note): String {
        val body = if (n.kind == 1) Notes.items(n.body).joinToString("\n") { (if (it.done) "- [x] " else "- [ ] ") + it.text } else n.body.trimEnd()
        return (if (n.title.isNotBlank()) "# ${n.title.trim()}\n\n" else "") + body + "\n"
    }

    /** A note from the text of a Markdown file. The title is the first heading, else the file's name. */
    fun fromMarkdown(name: String, raw: String, now: Long = System.currentTimeMillis()): Note {
        var text = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        var title = ""
        if (text.startsWith("---\n")) {
            val end = text.indexOf("\n---", 4)
            if (end > 0) {
                title = frontTitle.find(text.substring(4, end))?.groupValues?.get(1)?.trim()?.trim('"', '\'').orEmpty()
                text = text.substring(end + 4).substringAfter('\n', "")
            }
        }
        val lines = text.lines()
        val first = lines.indexOfFirst { it.isNotBlank() }
        if (title.isEmpty() && first >= 0) {
            val m = h1.find(lines[first])
            if (m != null) {
                title = m.groupValues[1].trim()
                text = lines.drop(first + 1).joinToString("\n")
            }
        }
        val body = text.trim('\n').trimEnd()
        if (title.isEmpty()) title = name.substringBeforeLast('.', name).trim()
        val rows = body.lines().filter { it.isNotBlank() }
        if (rows.isNotEmpty() && rows.all { task.matches(it) }) {
            val checks = rows.mapIndexed { i, l -> task.find(l)!!.let { m -> Check(i, m.groupValues[2].trim(), m.groupValues[1] != " ") } }
            return Note(UUID.randomUUID().toString(), title, Notes.join(checks), now, kind = 1, created = now)
        }
        return Note(UUID.randomUUID().toString(), title, body, now, created = now)
    }

    private fun displayName(ctx: Context, uri: Uri): String = try {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (e: Exception) {
        null
    } ?: uri.lastPathSegment.orEmpty()

    /**
     * The notes in a picked file, each with the folder names it sits in: one text file gives one note at the top level;
     * a zip gives every text file in it, its folders kept. Empty when nothing readable is there.
     */
    fun read(ctx: Context, uri: Uri): List<Pair<List<String>, Note>> = try {
        val name = displayName(ctx, uri)
        val ext = name.substringAfterLast('.', "").lowercase()
        val stream = ctx.contentResolver.openInputStream(uri)
        when {
            stream == null -> emptyList()
            ext == "zip" -> stream.use { readZip(it) }
            ext in exts -> {
                val bytes = stream.use { it.readBytes() }
                if (bytes.size > MAX_FILE) emptyList() else listOf(emptyList<String>() to fromMarkdown(name, String(bytes, Charsets.UTF_8)))
            }
            else -> { stream.close(); emptyList() }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private const val MAX_FILE = 2_000_000

    private fun readZip(input: java.io.InputStream): List<Pair<List<String>, Note>> {
        val out = ArrayList<Pair<List<String>, Note>>()
        ZipInputStream(input).use { z ->
            var e = z.nextEntry
            while (e != null && out.size < 2000) {
                val parts = e.name.split('/').filter { it.isNotBlank() }
                val leaf = parts.lastOrNull().orEmpty()
                if (!e.isDirectory && parts.none { it == "__MACOSX" || it.startsWith("._") } && leaf.substringAfterLast('.', "").lowercase() in exts) {
                    val bytes = z.readBytes()
                    if (bytes.size <= MAX_FILE) out.add(parts.dropLast(1) to fromMarkdown(leaf, String(bytes, Charsets.UTF_8)))
                }
                e = z.nextEntry
            }
        }
        return out
    }

    private fun clean(s: String) = s.replace(bad, " ").trim().take(60).trim()

    /** A file name for the note: its heading with anything a file name cannot hold taken out. */
    fun fileName(n: Note): String = clean(Notes.heading(n)).ifEmpty { "note" } + ".md"

    /** Writes one note as a .md file, or several as a zip whose folders follow the notes' folders. */
    fun write(ctx: Context, uri: Uri, notes: List<Note>, folders: List<NoteFolder>, zip: Boolean): Boolean = try {
        ctx.contentResolver.openOutputStream(uri)?.use { out -> if (zip) zipTo(notes, folders, out) else out.write(toMarkdown(notes.first()).toByteArray()) } != null
    } catch (e: Exception) {
        false
    }

    private fun zipTo(notes: List<Note>, folders: List<NoteFolder>, out: OutputStream) {
        val used = HashSet<String>()
        ZipOutputStream(out).use { z ->
            notes.forEach { n ->
                val dir = Notes.path(folders, Notes.home(folders, n)).joinToString("") { (clean(it.name).ifEmpty { "folder" }) + "/" }
                val base = fileName(n).removeSuffix(".md")
                var name = "$dir$base.md"
                var k = 2
                while (!used.add(name.lowercase())) { name = "$dir$base ($k).md"; k++ }
                z.putNextEntry(ZipEntry(name).also { it.time = n.updated })
                z.write(toMarkdown(n).toByteArray())
                z.closeEntry()
            }
        }
    }
}
