package jav.javy

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The gradient blob: a few soft colour lobes drifting around a centre, swelling with the mic level.
 * Idle: small, slow, dim. Listening: follows your voice. Thinking: swirls faster and pulses. Off: a faint ember.
 */
@Composable
fun Blob(level: Float, phase: Phase, color: Color, modifier: Modifier = Modifier,
         /** The follow-up window after an answer: still open, but smaller and calmer than while you're heard (owner). */
         followUp: Boolean = false) {
    var t by remember { mutableFloatStateOf(0f) }
    val speed by animateFloatAsState(when (phase) { Phase.THINKING -> 2.6f; Phase.LISTENING -> 1.4f; Phase.IDLE -> 0.6f; Phase.OFF -> 0.25f }, SafeTween())
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) withFrameNanos { now ->
            if (last != 0L && now > last) t += (now - last) / 1e9f * speed
            last = now
        }
    }
    val lvl by animateFloatAsState(if (phase == Phase.LISTENING) level * (if (followUp) 0.6f else 1f) else 0f, androidx.compose.animation.core.tween(110))
    val size by animateFloatAsState(when (phase) { Phase.OFF -> 0.45f; Phase.IDLE -> 0.7f; Phase.LISTENING -> if (followUp) 0.74f else 0.84f; Phase.THINKING -> 0.78f },
        androidx.compose.animation.core.tween(450, easing = androidx.compose.animation.core.FastOutSlowInEasing))   // no springs: see SafeTween
    val glow by animateFloatAsState(when (phase) { Phase.OFF -> 0.4f; Phase.IDLE -> 0.9f; else -> 1f }, SafeTween())
    val palette = remember(color) { paletteOf(color) }

    Canvas(modifier) {
        val c = Offset(this.size.width / 2, this.size.height / 2)
        val r0 = min(this.size.width, this.size.height) / 2 * size
        val pulse = if (phase == Phase.THINKING) 0.06f * sin(t * 3.1f) else 0f
        // The halo behind everything.
        drawCircle(Brush.radialGradient(listOf(palette[0].copy(alpha = 0.45f * glow), Color.Transparent), c, r0 * 1.7f), r0 * 1.7f, c)
        palette.forEachIndexed { i, col ->
            val ph = i * (2 * PI.toFloat() / palette.size)
            val wander = r0 * (0.26f + 0.18f * lvl)
            val p = Offset(
                c.x + wander * sin(t * (0.9f + i * 0.23f) + ph),
                c.y + wander * cos(t * (1.1f + i * 0.17f) + ph * 1.3f),
            )
            val r = r0 * (0.62f + 0.42f * lvl + pulse + 0.07f * sin(t * (1.7f + i * 0.31f) + ph))
            drawCircle(Brush.radialGradient(listOf(col.copy(alpha = glow), col.copy(alpha = 0.5f * glow), Color.Transparent), p, max(r, 1f)), max(r, 1f), p)
        }
        // A bright core that breathes with the voice.
        val core = r0 * (0.32f + 0.25f * lvl)
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.55f * glow), Color.Transparent), c, core), core, c)
    }
}

/** Four colours around the theme colour: itself, two hue neighbours, a lighter one. */
fun paletteOf(c: Color): List<Color> {
    val (h, s, v) = hsv(c)
    val sat = max(s, 0.35f)   // a grey theme still gets a little colour
    return listOf(
        hsvColor(h, sat, v),
        hsvColor((h + 32f) % 360f, sat, min(1f, v * 1.05f)),
        hsvColor((h + 328f) % 360f, min(1f, sat * 1.1f), v * 0.9f),
        hsvColor((h + 12f) % 360f, sat * 0.45f, 1f),
    )
}

private fun hsv(c: Color): Triple<Float, Float, Float> {
    val r = c.red; val g = c.green; val b = c.blue
    val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val d = mx - mn
    val h = when {
        d == 0f -> 0f
        mx == r -> 60f * (((g - b) / d) % 6f)
        mx == g -> 60f * ((b - r) / d + 2f)
        else -> 60f * ((r - g) / d + 4f)
    }.let { if (it < 0) it + 360f else it }
    return Triple(h, if (mx == 0f) 0f else d / mx, mx)
}

private fun hsvColor(h: Float, s: Float, v: Float): Color = Color.hsv(h.coerceIn(0f, 359.9f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))

fun Long.asColor() = Color(this.toInt())
fun Color.asLong() = toArgb().toLong() and 0xFFFFFFFFL
