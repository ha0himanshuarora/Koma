package app.koma.launcher.data

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf

/**
 * Built-in background sounds, shared by Focus and Sleep: rain, waves, noise, city, deep space, forest, contemplation, fire and
 * night. They are made on the phone by [AmbientSynth] (no audio files in the app), in stereo, as a long loop that repeats seamlessly.
 * New sounds go at the end of [names], so the numbers saved for the older ones keep their meaning.
 */
object Ambient {
    val names = listOf("RAIN", "WAVES", "NOISE", "CITY", "DEEP SPACE", "FOREST", "CONTEMPLATION", "FIRE", "NIGHT")

    /** The sounds Sleep offers, in the order it shows them. */
    val sleepKinds = listOf(4, 5, 1, 0, 6, 7, 8, 2)

    /** Index of the sound that is playing, or -1. Compose state, so the UI follows it. */
    var playing by mutableIntStateOf(-1)
        private set

    /** Who started the sound ("focus" or "sleep"), so leaving one screen does not cut the other's sound. */
    var owner by mutableStateOf("")
        private set

    /** 0..1. Applies to what is playing and to the next sound. */
    var volume by mutableFloatStateOf(0.8f)
        private set

    /** When the sound will have faded out and stopped (epoch ms), or 0 for no timer. */
    var endsAt by mutableLongStateOf(0L)
        private set

    private const val RATE = AmbientSynth.RATE
    private const val FADE_MS = 20_000L
    private const val FADE_IN_MS = 2500L
    @Volatile private var startedAt = 0L
    private var track: AudioTrack? = null
    private var token = 0
    private val cache = HashMap<Int, ShortArray>()
    private val handler = Handler(Looper.getMainLooper())

    private val tick = object : Runnable {
        override fun run() {
            val end = endsAt
            if (end <= 0L || playing < 0) return
            val left = end - System.currentTimeMillis()
            if (left <= 0L) {
                stop()
                return
            }
            applyVolume()
            // The volume only changes during the last fade, so sleep until then instead of waking every second for hours.
            handler.postDelayed(this, if (left <= FADE_MS) 400L else (left - FADE_MS).coerceAtLeast(1000L))
        }
    }

    private fun gain(): Float {
        val now = System.currentTimeMillis()
        var g = volume
        val end = endsAt
        if (end > 0L) {
            val left = end - now
            if (left < FADE_MS) g *= left.coerceAtLeast(0L).toFloat() / FADE_MS
        }
        // A new sound rises from silence over a couple of seconds, so it never starts with a jolt.
        val age = now - startedAt
        if (age < FADE_IN_MS) g *= (age.toFloat() / FADE_IN_MS).coerceIn(0f, 1f)
        return g
    }

    private val ramp = object : Runnable {
        override fun run() {
            applyVolume()
            if (System.currentTimeMillis() - startedAt < FADE_IN_MS + 100L && playing >= 0) handler.postDelayed(this, 100L)
        }
    }

    private fun applyVolume() {
        synchronized(this) {
            try {
                track?.setVolume(gain())
            } catch (e: Exception) {
            }
        }
    }

    fun changeVolume(v: Float) {
        volume = v.coerceIn(0.05f, 1f)
        applyVolume()
    }

    /** Stops the sound after [minutes] (fading out over the last twenty seconds), or never when it is 0 or less. */
    fun stopIn(minutes: Int) {
        handler.removeCallbacks(tick)
        endsAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        applyVolume()
        if (endsAt > 0L && playing >= 0) handler.postDelayed(tick, 1000L)
    }

    fun play(kind: Int, by: String = "focus") {
        val mine = ++token
        release()
        playing = kind
        // A timer set for one screen's sound does not carry over to the other's.
        if (owner != by) {
            handler.removeCallbacks(tick)
            endsAt = 0L
        }
        owner = by
        Thread {
            // Only the sound in use is kept in memory (a few MB each); another one is made again when picked.
            val pcm = synchronized(cache) {
                cache.keys.retainAll(setOf(kind))
                cache.getOrPut(kind) { AmbientSynth.render(kind) }
            }
            if (mine != token) return@Thread
            var t: AudioTrack? = null
            try {
                val min = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
                t = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
                    )
                    .setBufferSizeInBytes(maxOf(min, 16384) * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                synchronized(this) {
                    if (mine != token) {
                        t.release()
                        return@Thread
                    }
                    track = t
                }
                startedAt = System.currentTimeMillis()
                t.setVolume(gain())
                t.play()
                handler.post(ramp)
                // Feeds the same sound round and round until it is stopped or another one starts, so it never runs out.
                var pos = 0
                val chunk = 4096
                while (mine == token) {
                    val n = minOf(chunk, pcm.size - pos)
                    val wrote = t.write(pcm, pos, n)
                    if (wrote < 0) break
                    pos += wrote
                    if (pos >= pcm.size) pos = 0
                }
            } catch (e: Exception) {
                android.util.Log.e("KomaAmbient", "playback stopped", e)
            }
        }.start()
    }

    fun stop() {
        token++
        handler.removeCallbacks(tick)
        endsAt = 0L
        release()
        playing = -1
        owner = ""
    }

    /** Stops the sound only if [by] started it. */
    fun stopIfOwner(by: String) {
        if (owner == by) stop()
    }

    private fun release() {
        synchronized(this) {
            track?.let {
                try {
                    it.stop()
                } catch (e: Exception) {
                }
                it.release()
            }
            track = null
        }
    }
}
