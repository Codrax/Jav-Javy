package jav.javy

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Past 100 % (owner: "make the bar and dot red-orange, and make that part of the slider red-orange"). */
val BOOST = Color(0xFFFF5A2B)

/**
 * A 0..[max] loudness slider where 1 = 100 %: the part above 100 % is drawn red-orange (faint until reached), and the bar
 * and the thumb turn red-orange once the value is past it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoostSlider(value: Float, onChange: (Float) -> Unit, onFinished: () -> Unit, max: Float = 1.5f) {
    val primary = MaterialTheme.colorScheme.primary
    val inactive = MaterialTheme.colorScheme.surfaceVariant
    val loud = value > 1.001f
    val source = remember { MutableInteractionSource() }
    val colors = SliderDefaults.colors(thumbColor = if (loud) BOOST else primary)
    val state = remember(max) { SliderState(value, 0, 0f..max) }
    androidx.compose.runtime.SideEffect { if (state.value != value) state.value = value }
    Slider(
        state = state, interactionSource = source, colors = colors,
        onValueChange = { state.value = it; onChange(it) }, onValueChangeFinished = onFinished,
        thumb = { _ -> SliderDefaults.Thumb(interactionSource = source, colors = colors) },
        track = { st ->
            Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                val w = size.width; val h = size.height; val r = CornerRadius(h / 2, h / 2)
                val at = { v: Float -> (v / max).coerceIn(0f, 1f) * w }
                val one = at(1f); val v = at(st.value)
                val past = st.value > 1.001f
                drawRoundRect(inactive, Offset.Zero, Size(one, h), r)
                drawRoundRect(BOOST.copy(alpha = 0.35f), Offset(one, 0f), Size(w - one, h), r)
                drawRoundRect(if (past) BOOST else primary, Offset.Zero, Size(minOf(v, one), h), r)
                if (past) drawRoundRect(BOOST, Offset(one, 0f), Size(v - one, h), r)
            }
        },
    )
}
