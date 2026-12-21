package app.koma.launcher.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import app.koma.launcher.data.Md
import app.koma.launcher.data.Note

// ---- reading and writing Markdown files -------------------------------------------------------------

/** Returns a function that asks for Markdown, text or zip files and adds each note in them, folders included. */
@Composable
internal fun rememberMarkdownImport(state: HomeState): () -> Unit {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        var added = 0
        var skipped = 0
        uris.forEach { u ->
            val found = Md.read(ctx, u)
            if (found.isEmpty()) skipped++ else found.forEach { (path, note) -> state.importNote(path, note); added++ }
        }
        Toast.makeText(
            ctx,
            when {
                added == 0 -> "No Markdown, text or zip files found"
                skipped > 0 -> "Added $added, skipped $skipped"
                else -> "Added $added note${if (added == 1) "" else "s"}"
            },
            Toast.LENGTH_SHORT,
        ).show()
    }
    return { pick.launch(arrayOf("*/*")) }
}

/** Returns a function that saves the notes: one as a .md file, several as a zip of them with their folders. */
@Composable
internal fun rememberMarkdownExport(state: HomeState): (List<Note>) -> Unit {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<List<Note>>(emptyList()) }
    fun done(ok: Boolean) = Toast.makeText(ctx, if (ok) "Saved" else "Could not save the file", Toast.LENGTH_SHORT).show()
    val one = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/markdown")) { uri ->
        if (uri != null && pending.isNotEmpty()) done(Md.write(ctx, uri, pending, state.noteFolders, zip = false))
    }
    val zip = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null && pending.isNotEmpty()) done(Md.write(ctx, uri, pending, state.noteFolders, zip = true))
    }
    return { notes ->
        if (notes.isEmpty()) Toast.makeText(ctx, "No notes to export", Toast.LENGTH_SHORT).show()
        else {
            pending = notes
            if (notes.size == 1) one.launch(Md.fileName(notes[0])) else zip.launch("koma-notes.zip")
        }
    }
}
