package app.koma.launcher.ui

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import app.koma.launcher.data.CallRecorder
import app.koma.launcher.data.PhoneData
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Calls recorded in Koma: play, share or delete each one. */
@Composable
fun RecordingsPage(state: HomeState, onBack: () -> Unit) {
    val pal = state.palette
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    val clips by produceState(emptyList<CallRecorder.Clip>(), tick) { value = withContext(Dispatchers.IO) { CallRecorder.list(ctx) } }
    var playing by remember { mutableStateOf<String?>(null) }
    val player = remember { arrayOfNulls<MediaPlayer>(1) }
    fun stop() { try { player[0]?.release() } catch (e: Exception) { }; player[0] = null; playing = null }
    DisposableEffect(Unit) { onDispose { try { player[0]?.release() } catch (e: Exception) { } } }
    AppPage(title = "Recordings", sub = "", onBack = { stop(); onBack() }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (clips.isEmpty()) BasicText("NO RECORDINGS YET", style = monoStyle(pal.onGround.copy(alpha = 0.5f), 10, bold = true), modifier = Modifier.padding(start = 6.dp, top = 8.dp))
            else Group("RECORDINGS", "Recorded through the microphone, so the other person is heard when the call is on speaker.") {
                clips.forEach { c ->
                    val length by produceState(0, c.file) {
                        value = withContext(Dispatchers.IO) {
                            try {
                                val r = MediaMetadataRetriever()
                                r.setDataSource(c.file.absolutePath)
                                val ms = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                                r.release()
                                (ms / 1000L).toInt()
                            } catch (e: Exception) { 0 }
                        }
                    }
                    val key = c.file.name
                    ListRow(c.label, stamp(c.date) + if (length > 0) "  ·  ${PhoneData.duration(length.toLong())}" else "", "mic", pal.tiles[2 % pal.tiles.size], trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Pill(if (playing == key) "STOP" else "PLAY", pal.tiles[0], pal.ink, height = 32) {
                                if (playing == key) stop()
                                else {
                                    stop()
                                    try {
                                        val mp = MediaPlayer()
                                        mp.setDataSource(c.file.absolutePath)
                                        mp.setOnPreparedListener { it.start() }
                                        mp.setOnCompletionListener { stop() }
                                        mp.prepareAsync()
                                        player[0] = mp
                                        playing = key
                                    } catch (e: Exception) {
                                        Toast.makeText(ctx, "Could not play this recording", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            Pill("SHARE", surfaceColor(0.14f), pal.onGround, height = 32) {
                                try {
                                    val uri = FileProvider.getUriForFile(ctx, "app.koma.launcher.recordings", c.file)
                                    val send = Intent(Intent.ACTION_SEND).setType("audio/mp4").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                } catch (e: Exception) {
                                    Toast.makeText(ctx, "Could not share this recording", Toast.LENGTH_SHORT).show()
                                }
                            }
                            Pill("DELETE", surfaceColor(0.14f), pal.onGround, height = 32) { state.confirm("Delete this recording?", "It is removed from this phone and cannot be brought back.") { if (playing == key) stop(); c.file.delete(); tick++ } }
                        }
                    })
                }
            }
        }
    }
}
