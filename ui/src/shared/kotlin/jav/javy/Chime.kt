package jav.javy

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * The wake sounds, synthesized (no audio files), 16-bit mono. All quiet on purpose (owner: "way too loud",
 * then "still too loud, more muffled"): peaks around −24 dBFS, low-passed, soft attacks. Picked in Settings.
 */
object Chime {
    const val RATE = 44_100

    /** id to name, in picker order. */
    val sounds = listOf(
        "crystal" to "Crystal",
        "bells" to "Bells",
        "kalimba" to "Kalimba",
        "bloom" to "Bloom",
        "drop" to "Drop",
    )

    private val cache = HashMap<String, ShortArray>()

    /** Loudness for [scaled] (JavySettings.chimeVolume), 0..1.5. */
    @Volatile var gain = 1f

    /** [pcm] at [gain] (clipped). */
    fun scaled(id: String): ShortArray {
        val p = pcm(id); val g = gain
        if (g == 1f) return p
        return ShortArray(p.size) { (p[it] * g).toInt().coerceIn(-32768, 32767).toShort() }
    }

    /** The default sound (the first one Javy had). */
    val pcm: ShortArray get() = pcm("crystal")

    @Synchronized
    fun pcm(id: String): ShortArray = cache.getOrPut(id) {
        when (id) {
            "bells" -> bells()
            "kalimba" -> kalimba()
            "bloom" -> bloom()
            "drop" -> drop()
            else -> crystal()
        }
    }

    // ---- the sounds

    /** The original: a glass-like arpeggio (G6, C7, E7), bright partial at 2.76×. Now quieter. */
    private fun crystal(): ShortArray {
        val out = FloatArray((RATE * 0.95).toInt())
        for ((f, at) in listOf(1567.98 to 0.00, 2093.00 to 0.07, 2637.02 to 0.14))
            tone(out, at) { t ->
                val env = attack(t, 0.004) * exp(-t * 5.5)
                (sin(2 * PI * f * t) + 0.25 * sin(2 * PI * f * 2.76 * t) * exp(-t * 9) +
                    0.12 * sin(2 * PI * f * 4.07 * t) * exp(-t * 16)) * env * 0.03
            }
        return finish(out, lowpassHz = 6000.0)
    }

    /** Two soft, muffled bells a fifth apart (E5, B5): round inharmonic partials, long gentle fade. */
    private fun bells(): ShortArray {
        val out = FloatArray((RATE * 1.4).toInt())
        for ((f, at) in listOf(659.25 to 0.0, 987.77 to 0.11))
            tone(out, at) { t ->
                val env = attack(t, 0.012) * exp(-t * 3.2)
                (sin(2 * PI * f * t) + 0.45 * sin(2 * PI * f * 2.0 * t) * exp(-t * 2) +
                    0.22 * sin(2 * PI * f * 2.76 * t) * exp(-t * 5) + 0.08 * sin(2 * PI * f * 5.4 * t) * exp(-t * 9)) * env * 0.05
            }
        return finish(out, lowpassHz = 2200.0)
    }

    /** A wooden pluck, two notes up (A5, D6): warm, short. */
    private fun kalimba(): ShortArray {
        val out = FloatArray((RATE * 0.8).toInt())
        for ((f, at) in listOf(880.0 to 0.0, 1174.66 to 0.09))
            tone(out, at) { t ->
                val env = attack(t, 0.003) * exp(-t * 7.5)
                (sin(2 * PI * f * t) + 0.3 * sin(2 * PI * f * 3.9 * t) * exp(-t * 30) +
                    0.15 * sin(2 * PI * f * 2.0 * t) * exp(-t * 12)) * env * 0.055
            }
        return finish(out, lowpassHz = 2600.0)
    }

    /** A soft swell (C5 + G5, a hint of vibrato) that fades: no attack at all. */
    private fun bloom(): ShortArray {
        val len = (RATE * 0.9).toInt()
        val out = FloatArray(len)
        tone(out, 0.0) { t ->
            val rise = (t / 0.18).coerceAtMost(1.0)
            val env = rise * rise * exp(-((t - 0.18).coerceAtLeast(0.0)) * 4.5)
            val vib = 1 + 0.004 * sin(2 * PI * 5.5 * t)
            (sin(2 * PI * 523.25 * vib * t) + 0.7 * sin(2 * PI * 783.99 * vib * t) + 0.2 * sin(2 * PI * 1046.5 * t)) * env * 0.032
        }
        return finish(out, lowpassHz = 1800.0)
    }

    /** A water drop: a short rising glide, then a tiny echo. */
    private fun drop(): ShortArray {
        val out = FloatArray((RATE * 0.6).toInt())
        for ((at, gain) in listOf(0.0 to 1.0, 0.16 to 0.35)) {
            var phase = 0.0
            tone(out, at) { t ->
                val f = 700.0 + 900.0 * (1 - exp(-t * 28))
                phase += 2 * PI * f / RATE
                sin(phase) * attack(t, 0.002) * exp(-t * 14) * 0.07 * gain
            }
        }
        return finish(out, lowpassHz = 3000.0)
    }

    // ---- helpers

    private fun attack(t: Double, s: Double) = (t / s).coerceAtMost(1.0)

    /** Adds f(t) from [startS] to the end of [out]. */
    private inline fun tone(out: FloatArray, startS: Double, f: (Double) -> Double) {
        val start = (startS * RATE).toInt()
        for (i in start until out.size) out[i] += f((i - start).toDouble() / RATE).toFloat()
    }

    /** Muffles (one-pole low-pass, twice), fades the tail out, converts to 16-bit. */
    private fun finish(out: FloatArray, lowpassHz: Double): ShortArray {
        val a = (1 - exp(-2 * PI * lowpassHz / RATE)).toFloat()
        repeat(2) { var y = 0f; for (i in out.indices) { y += a * (out[i] - y); out[i] = y } }
        val fade = (RATE * 0.12).toInt().coerceAtMost(out.size)
        for (i in 0 until fade) out[out.size - 1 - i] *= i.toFloat() / fade
        return ShortArray(out.size) { (out[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
    }
}
