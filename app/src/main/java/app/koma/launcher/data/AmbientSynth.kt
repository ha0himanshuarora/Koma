package app.koma.launcher.data

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Makes the background sounds. Each one is built from noise and tones on the phone, in stereo (the two ears get different noise,
 * different birds, different waves, so it sounds wide and not like one speaker), as a long loop that joins up with no click.
 * Every sound is brought to the same loudness, so changing sound never means changing volume.
 */
internal object AmbientSynth {
    const val RATE = 22050
    private const val TAU = 2.0 * PI

    fun seconds(kind: Int) = when (kind) {
        0 -> 24; 1 -> 36; 2 -> 12; 3 -> 8; 4 -> 32; 5 -> 30; 6 -> 32; 7 -> 20; else -> 24
    }

    /** Interleaved left, right, left, right ... as 16 bit numbers. */
    fun render(kind: Int): ShortArray {
        val n = RATE * seconds(kind)
        val l = channel(kind, 0, n)
        val r = channel(kind, 1, n)
        var sum = 0.0
        for (i in 0 until n) sum += (l[i] * l[i] + r[i] * r[i]).toDouble()
        val rms = sqrt(sum / (2.0 * n)).toFloat()
        val scale = if (rms > 0f) 0.18f / rms else 1f
        val out = ShortArray(n * 2)
        for (i in 0 until n) {
            // tanh gently rounds off the rare loud peak instead of cutting it.
            out[2 * i] = (tanh(l[i] * scale * 1.5f) * 0.9f * Short.MAX_VALUE).toInt().toShort()
            out[2 * i + 1] = (tanh(r[i] * scale * 1.5f) * 0.9f * Short.MAX_VALUE).toInt().toShort()
        }
        return out
    }

    private fun channel(kind: Int, side: Int, n: Int): FloatArray {
        val secs = n / RATE
        val rnd = Random(kind * 7919 + 13 + side * 104729)
        val out = FloatArray(n)
        when (kind) {
            0 -> rain(out, rnd, secs)
            1 -> waves(out, rnd, side)
            2 -> pink(out, rnd)
            3 -> city(out, rnd)
            4 -> space(out, rnd, secs, side)
            5 -> forest(out, rnd, secs)
            6 -> bowls(out, secs, side)
            7 -> fire(out, rnd, secs)
            else -> night(out, rnd, secs)
        }
        return out
    }

    // ---- building blocks ----

    private fun white(n: Int, rnd: Random) = FloatArray(n) { rnd.nextFloat() * 2f - 1f }

    /** Low-pass over a looping array, run twice round and keeping the second time, so the end joins the start. */
    private fun lpLoop(w: FloatArray, a: Float): FloatArray {
        val o = FloatArray(w.size)
        var x = 0f
        for (pass in 0..1) for (i in w.indices) {
            x += a * (w[i] - x)
            if (pass == 1) o[i] = x
        }
        return o
    }

    private fun brownLoop(w: FloatArray, k: Float): FloatArray {
        val o = FloatArray(w.size)
        var x = 0f
        for (pass in 0..1) for (i in w.indices) {
            x = (x + k * w[i]) / (1f + k)
            if (pass == 1) o[i] = x
        }
        return o
    }

    /** A short tone that glides from [f1] to [f2] with a soft attack and release. */
    private fun note(out: FloatArray, start: Int, len: Int, f1: Double, f2: Double, amp: Float, vibrato: Double = 0.0) {
        val n = out.size
        var ph = 0.0
        for (k in 0 until len) {
            val x = k.toDouble() / len
            ph += TAU * (f1 + (f2 - f1) * x + vibrato * sin(TAU * 26 * x)) / RATE
            out[(start + k) % n] += (sin(ph) * sin(PI * x).pow(2) * amp).toFloat()
        }
    }

    // ---- the sounds ----

    /** A steady hiss like rain on leaves, with thousands of separate drops and a low rumble of a roof. */
    private fun rain(out: FloatArray, rnd: Random, secs: Int) {
        val n = out.size
        val w = white(n, rnd)
        val a = lpLoop(w, 0.45f)
        val b = lpLoop(w, 0.05f)
        val rumble = lpLoop(w, 0.004f)
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            val gust = (0.75 + 0.25 * sin(TAU * 2 * t / secs + 0.7)).toFloat()
            out[i] = ((a[i] - b[i]) * 0.9f + rumble[i] * 6f) * gust
        }
        repeat(secs * 260) {
            val start = rnd.nextInt(n)
            val len = 140 + rnd.nextInt(260)
            val amp = 0.05f + rnd.nextFloat().pow(3) * 0.35f
            val tone = 0.2f + rnd.nextFloat() * 0.6f
            var x = 0f
            var prev = 0f
            for (k in 0 until len) {
                x += tone * ((rnd.nextFloat() * 2f - 1f) - x)
                val hp = x - prev
                prev = x
                out[(start + k) % n] += hp * amp * exp(-k / (len * 0.28f)) * 3f
            }
        }
    }

    /** Three long waves a loop: each builds, breaks into foam and slides back. The two ears hear them a moment apart. */
    private fun waves(out: FloatArray, rnd: Random, side: Int) {
        val n = out.size
        val w = white(n, rnd)
        val base = lpLoop(w, 0.03f)
        val foam = lpLoop(w, 0.3f)
        val offs = intArrayOf(0, (n * 0.34).toInt(), (n * 0.69).toInt()).map { it + side * (RATE / 3) }
        val amps = floatArrayOf(1.0f, 0.75f, 0.9f)
        val rise = 3.4f
        val fall = 2.6f
        for (i in 0 until n) {
            var e = 0f
            for (j in 0..2) {
                val d = ((i - offs[j]) % n + n) % n
                val s = d / RATE.toFloat()
                e += amps[j] * if (s < rise) (s / rise).pow(2.2f) else exp(-(s - rise) / fall)
            }
            val bright = e.coerceIn(0f, 1.2f)
            out[i] = base[i] * 3.5f * (0.25f + 0.75f * e) + (foam[i] - base[i]) * 0.9f * bright * bright
        }
    }

    /** Pink noise: softer than white, with the harsh top taken down. */
    private fun pink(out: FloatArray, rnd: Random) {
        val w = white(out.size, rnd)
        var b0 = 0f; var b1 = 0f; var b2 = 0f; var b3 = 0f; var b4 = 0f; var b5 = 0f; var b6 = 0f
        for (pass in 0..1) for (i in w.indices) {
            val x = w[i]
            b0 = 0.99886f * b0 + x * 0.0555179f
            b1 = 0.99332f * b1 + x * 0.0750759f
            b2 = 0.96900f * b2 + x * 0.1538520f
            b3 = 0.86650f * b3 + x * 0.3104856f
            b4 = 0.55000f * b4 + x * 0.5329522f
            b5 = -0.7616f * b5 - x * 0.0168980f
            val p = b0 + b1 + b2 + b3 + b4 + b5 + b6 + x * 0.5362f
            b6 = x * 0.115926f
            if (pass == 1) out[i] = p * 0.11f
        }
    }

    /** Low traffic rumble, a hum and a few cars going by. */
    private fun city(out: FloatArray, rnd: Random) {
        val n = out.size
        var brown = 0f
        var lp = 0f
        for (i in 0 until n) {
            val w = rnd.nextFloat() * 2f - 1f
            brown = (brown + 0.02f * w) / 1.02f
            lp += 0.08f * (w - lp)
            val slow = 0.8f + 0.2f * sin(TAU * i / n).toFloat()
            out[i] = brown * 4.0f * slow + sin(TAU * 118.0 * i / RATE).toFloat() * 0.05f + lp * 0.1f
        }
        for (p in listOf(0.12, 0.45, 0.78)) {
            val centre = (p * n).toInt()
            var l = 0f
            for (k in -RATE until RATE) {
                val idx = ((centre + k) % n + n) % n
                val env = exp(-(k.toDouble() * k) / (RATE.toDouble() * RATE * 0.25)).toFloat()
                l += 0.12f * ((rnd.nextFloat() * 2f - 1f) - l)
                out[idx] += l * env * 1.2f
            }
        }
    }

    /** A low drone of slowly beating pairs that breathe, a rumble far under it, and a faint ping now and then. */
    private fun space(out: FloatArray, rnd: Random, secs: Int, side: Int) {
        val n = out.size
        val w = white(n, rnd)
        val brown = brownLoop(w, 0.02f)
        val lp = lpLoop(w, 0.02f)
        // Every tone fits a whole number of cycles into the loop, so it joins up exactly.
        val base = listOf(55.0, 82.5, 110.0, 165.0, 220.5, 330.0)
        val beat = 1.0 / secs
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            var v = 0.0
            for ((k, f) in base.withIndex()) {
                val breathe = 0.5 + 0.5 * sin(TAU * (k + 1) * t / secs + k * 1.7)
                val amp = 0.55 / (k + 1) + 0.06
                val phase = side * 0.9 * (k + 1)
                v += (sin(TAU * f * t + k + phase) + sin(TAU * (f + beat * (1 + k % 2)) * t + phase)) * 0.5 * breathe * amp
            }
            out[i] = (v * 0.6 + brown[i] * 2.6f + lp[i] * 0.45f).toFloat()
        }
        val pings = listOf(880.0, 1318.5, 1760.0, 1975.5)
        repeat(secs / 4) {
            val start = rnd.nextInt(n)
            val f = pings[rnd.nextInt(pings.size)]
            for (k in 0 until RATE * 5) {
                val env = exp(-k / (RATE * 1.4)) * minOf(1.0, k / (RATE * 0.3))
                out[(start + k) % n] += (sin(TAU * f * k / RATE) * env * 0.02).toFloat()
            }
        }
    }

    /** Wind in leaves, with three kinds of bird: a trill, a falling whistle and a low two-note call. */
    private fun forest(out: FloatArray, rnd: Random, secs: Int) {
        val n = out.size
        val w = white(n, rnd)
        val low = lpLoop(w, 0.015f)
        val mid = lpLoop(w, 0.18f)
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            val gust = (0.5 + 0.5 * sin(TAU * 2 * t / secs + 1.0)).toFloat()
            val flutter = (0.5 + 0.5 * sin(TAU * 5 * t / secs)).toFloat()
            out[i] = low[i] * 4.0f * gust + (w[i] - mid[i]) * 0.09f * (0.3f + 0.7f * flutter)
        }
        repeat((secs / 2.5).toInt()) {
            val start = rnd.nextInt(n - RATE * 2)
            val amp = 0.04f + rnd.nextFloat() * 0.08f
            when (rnd.nextInt(3)) {
                0 -> { // trill: a run of quick rising chirps
                    val f0 = 3000.0 + rnd.nextDouble() * 1500.0
                    repeat(10 + rnd.nextInt(10)) { j -> note(out, start + j * (RATE * 0.045).toInt(), (RATE * 0.035).toInt(), f0, f0 * 1.25, amp) }
                }
                1 -> { // whistle: two clear notes, each sliding down
                    val f0 = 2600.0 + rnd.nextDouble() * 1400.0
                    note(out, start, (RATE * 0.26).toInt(), f0, f0 * 0.8, amp * 1.3f, 40.0)
                    note(out, start + (RATE * 0.34).toInt(), (RATE * 0.3).toInt(), f0 * 0.9, f0 * 0.7, amp * 1.3f, 40.0)
                }
                else -> { // a low call, like a dove
                    val f0 = 650.0 + rnd.nextDouble() * 150.0
                    note(out, start, (RATE * 0.2).toInt(), f0, f0 * 0.9, amp * 2f)
                    note(out, start + (RATE * 0.32).toInt(), (RATE * 0.35).toInt(), f0 * 0.95, f0 * 0.8, amp * 2f)
                }
            }
        }
    }

    /** A warm slow pad and a singing bowl struck now and then, each strike sitting somewhere between the ears. */
    private fun bowls(out: FloatArray, secs: Int, side: Int) {
        val n = out.size
        val pad = listOf(73.4375, 110.0, 146.875, 220.0, 293.75)
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            var v = 0.0
            for ((k, f) in pad.withIndex()) {
                v += sin(TAU * f * t + k * 1.3 + side * 0.7 * (k + 1)) * (0.6 + 0.4 * sin(TAU * (k + 1) * t / secs + k)) * 0.06
            }
            out[i] = v.toFloat()
        }
        val pans = Random(99)
        val strikes = listOf(0.00 to 293.66, 0.17 to 440.0, 0.33 to 349.23, 0.50 to 329.63, 0.66 to 392.0, 0.83 to 246.94)
        val partials = listOf(Triple(1.0, 1.0, 6.0), Triple(2.76, 0.35, 4.0), Triple(5.4, 0.12, 2.0), Triple(8.93, 0.05, 1.2))
        for ((at, hz) in strikes) {
            val pan = pans.nextDouble() * PI / 2
            val g = if (side == 0) cos(pan) else sin(pan)
            val start = (at * n).toInt()
            for ((ratio, level, decay) in partials) {
                val len = (RATE * decay * 3.5).toInt()
                for (k in 0 until len) {
                    val env = exp(-k / (RATE * decay)) * minOf(1.0, k / (RATE * 0.012))
                    out[(start + k) % n] += (sin(TAU * hz * ratio * k / RATE) * env * level * 0.2 * (0.35 + 0.65 * g)).toFloat()
                }
            }
        }
    }

    /** A low roar that flickers, with crackles: little pops that come in bunches, and the odd loud snap. */
    private fun fire(out: FloatArray, rnd: Random, secs: Int) {
        val n = out.size
        val w = white(n, rnd)
        val roar = brownLoop(w, 0.03f)
        val mid = lpLoop(w, 0.2f)
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            val flick = (0.65 + 0.35 * sin(TAU * 3 * t / secs + 0.5)).toFloat()
            out[i] = roar[i] * 3.2f * flick + (w[i] - mid[i]) * 0.03f
        }
        repeat(secs * 9) {
            var pos = rnd.nextInt(n)
            repeat(1 + rnd.nextInt(4)) {
                val len = 40 + rnd.nextInt(160)
                val amp = 0.1f + rnd.nextFloat().pow(4) * 0.9f
                var x = 0f
                var prev = 0f
                for (k in 0 until len) {
                    x += 0.5f * ((rnd.nextFloat() * 2f - 1f) - x)
                    val hp = x - prev
                    prev = x
                    out[(pos + k) % n] += hp * amp * exp(-k / (len * 0.2f)) * 1.6f
                }
                pos += 100 + rnd.nextInt(800)
            }
        }
    }

    /** Crickets in the dark: several of them, each chirping in groups of four, with a soft breeze. */
    private fun night(out: FloatArray, rnd: Random, secs: Int) {
        val n = out.size
        val w = white(n, rnd)
        val breeze = lpLoop(w, 0.01f)
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            out[i] = breeze[i] * 2.5f * (0.5f + 0.5f * sin(TAU * 2 * t / secs).toFloat())
        }
        repeat(5) {
            val f = 4100.0 + rnd.nextDouble() * 1100.0
            val groups = 40 + rnd.nextInt(30)
            val period = n / groups
            val phase = rnd.nextInt(period)
            val g = 0.025f + rnd.nextFloat() * 0.05f
            for (gi in 0 until groups) {
                for (j in 0 until 4) {
                    val ps = phase + gi * period + j * (RATE * 0.036).toInt()
                    val len = (RATE * 0.026).toInt()
                    for (k in 0 until len) {
                        val x = k.toDouble() / len
                        out[(ps + k) % n] += (sin(TAU * f * k / RATE) * sin(PI * x).pow(2) * g).toFloat()
                    }
                }
            }
        }
    }
}
