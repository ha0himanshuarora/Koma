package app.koma.launcher.data

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import java.io.File

/**
 * Records a call through the microphone. Android keeps the other person's voice from ordinary apps, so what is recorded is what the
 * microphone hears: the person using the phone, and the other side when the call is on speaker. Clips stay on the phone, in Koma.
 */
object CallRecorder {
    /** True while a recording runs; the call screen shows an indicator. */
    val recording = mutableStateOf(false)
    /** When the running recording began. */
    val since = mutableLongStateOf(0L)

    private var rec: MediaRecorder? = null
    private var file: File? = null

    /** One saved recording: who it was with, and when it began. */
    class Clip(val file: File, val label: String, val date: Long)

    fun dir(ctx: Context): File = File(ctx.filesDir, "recordings").also { it.mkdirs() }

    /** Starts recording the call with [label]. False when the phone would not let the microphone be used. */
    fun start(ctx: Context, label: String): Boolean {
        if (rec != null) return true
        val name = label.replace(Regex("[\\\\/:*?\"<>|_]"), "-").trim().take(40).ifBlank { "Call" }
        val f = File(dir(ctx), "${System.currentTimeMillis()}_$name.m4a")
        return try {
            @Suppress("DEPRECATION")
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(ctx) else MediaRecorder()
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioEncodingBitRate(96_000)
            r.setAudioSamplingRate(44_100)
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            rec = r
            file = f
            since.longValue = System.currentTimeMillis()
            recording.value = true
            true
        } catch (e: Exception) {
            f.delete()
            false
        }
    }

    /** Ends the recording and keeps it, unless nothing was captured. */
    fun stop() {
        val r = rec ?: return
        val f = file
        rec = null
        file = null
        recording.value = false
        try { r.stop() } catch (e: Exception) { f?.delete() }
        try { r.release() } catch (e: Exception) { }
        if (f != null && f.exists() && f.length() < 2_000L) f.delete()
    }

    /** Saved recordings, newest first. */
    fun list(ctx: Context): List<Clip> =
        dir(ctx).listFiles { f -> f.extension == "m4a" }.orEmpty().mapNotNull { f ->
            val date = f.nameWithoutExtension.substringBefore('_').toLongOrNull() ?: return@mapNotNull null
            Clip(f, f.nameWithoutExtension.substringAfter('_', "Call"), date)
        }.sortedByDescending { it.date }
}
