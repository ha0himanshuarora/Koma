package app.koma.launcher.ui

import android.Manifest
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.Duplicates
import app.koma.launcher.data.PhoneEdit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Contacts that look like the same person. Same name: merge them into one with every number. Same number, different names: pick the name to keep. Any group can be ignored. */
@Composable
internal fun DuplicatesPage(state: HomeState, onChanged: () -> Unit, onBack: () -> Unit) {
    val pal = state.palette
    val ctx = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    val sets by produceState<List<Duplicates.Dup>?>(null, tick) { value = withContext(Dispatchers.IO) { Duplicates.scan(ctx) } }

    fun merge(set: Duplicates.Dup, keep: Duplicates.Member) {
        if (!PhoneEdit.canWrite(ctx)) { Toast.makeText(ctx, "Allow editing contacts, then try again", Toast.LENGTH_SHORT).show(); state.request(Manifest.permission.WRITE_CONTACTS); return }
        val others = set.members.filter { it.id != keep.id }
        state.confirm("Merge ${set.members.size} contacts into ${keep.name.ifBlank { "one" }}?", "Their numbers and details are combined into one contact. The other ${others.size} ${if (others.size == 1) "copy is" else "copies are"} deleted for good.", "MERGE") {
            scope.launch {
                val ok = withContext(Dispatchers.IO) { Duplicates.merge(ctx, keep.id, others) }
                Toast.makeText(ctx, if (ok) "Merged into one contact" else "Could not merge these contacts", Toast.LENGTH_SHORT).show()
                if (ok) { tick++; onChanged() }
            }
        }
    }

    AppPage(title = "Duplicates", sub = "", onBack = onBack) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val list = sets
            if (list == null || list.isEmpty()) Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                BasicText(if (list == null) "CHECKING YOUR CONTACTS" else "NO DUPLICATES FOUND", style = monoStyle(pal.onGround.copy(alpha = 0.5f), 11, bold = true))
            }
            list?.forEach { set ->
                val byName = set.kind == Duplicates.Kind.NAME
                Group(if (byName) "SAME NAME" else "SAME NUMBER · ${set.title}") {
                    set.members.forEach { m ->
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(m.name, m.photo, 40.dp)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                BasicText(m.name.ifBlank { "No name" }, style = bodyStyle(pal.onGround, 15, medium = true), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                BasicText(m.numbers.joinToString("  ·  ").ifBlank { "No number" }, style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10), maxLines = 2)
                            }
                            if (!byName) Pill("KEEP", pal.tiles[0], pal.ink, height = 32) { merge(set, m) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (byName) Pill("MERGE", pal.tiles[0], pal.ink, Modifier.weight(1f), height = 44) { merge(set, set.members.first()) }
                    else BasicText("TAP KEEP ON THE NAME TO USE", style = monoStyle(pal.onGround.copy(alpha = 0.5f), 10, bold = true), modifier = Modifier.weight(1f).padding(start = 6.dp).align(Alignment.CenterVertically))
                    Pill("IGNORE", surfaceColor(0.12f), pal.onGround, if (byName) Modifier.weight(1f) else Modifier, height = 44) { Duplicates.ignore(ctx, set); tick++ }
                }
            }
        }
    }
}
