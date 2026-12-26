package jav.javy

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * The wake chime, synthesized (no audio files): a glass-like arpeggio, three bell tones (G6, C7, E7) each with a
 * slightly inharmonic overtone, fast attack, long soft decay. ~0.9 s, 16-bit mono. Quiet on purpose (owner: the
 * first one was way too loud): peaks around −20 dBFS.
 */
object Chime {
    const val RATE = 44_100

    val pcm: ShortArray by lazy { render() }

    private fun render(): ShortArray {
        val notes = listOf(1567.98 to 0.00, 2093.00 to 0.07, 2637.02 to 0.14)
        val len = (RATE * 0.95).toInt()
        val out = FloatArray(len)
        for ((f, at) in notes) {
            val start = (at * RATE).toInt()
            for (i in start until len) {
                val t = (i - start).toDouble() / RATE
                val attack = (t / 0.004).coerceAtMost(1.0)
                val env = attack * exp(-t * 5.5)
                // The fundamental, a bright partial at 2.76× (glass/bell) that dies faster, and a faint shimmer.
                val v = sin(2 * PI * f * t) + 0.25 * sin(2 * PI * f * 2.76 * t) * exp(-t * 9) +
                    0.12 * sin(2 * PI * (f * 4.07) * t) * exp(-t * 16)
                out[i] += (v * env * 0.045).toFloat()
            }
        }
        // Fade the tail to silence.
        val fade = (RATE * 0.12).toInt()
        for (i in 0 until fade) out[len - 1 - i] *= i.toFloat() / fade
        return ShortArray(len) { (out[it].coerceIn(-1f, 1f) * 32767).toInt().toShort() }
    }
}
