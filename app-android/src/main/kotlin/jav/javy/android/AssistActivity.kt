package jav.javy.android

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import jav.javy.JavyPanel
import jav.javy.JavyTheme
import jav.javy.Phase
import jav.javy.finished
import jav.javy.shown
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The assistant overlay (power-button hold, assist gesture): see-through, the blob at the bottom (or top), Jav
 * listening right away. Tap outside to close; it closes by itself a while after the conversation ends.
 */
class AssistActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        JavyService.start(this)
        val javy = JavyRuntime.get(this)
        wake()
        setContent {
            val s by javy.settings.collectAsState()
            val phase by javy.phase.collectAsState()
            val turns by javy.turns.collectAsState()
            val top = s.blobPosition == "top"
            // Close ~8 s after Jav is done and no longer listening.
            LaunchedEffect(phase, turns) {
                val busy = phase == Phase.LISTENING || phase == Phase.THINKING || turns.shown().firstOrNull()?.finished == false
                if (!busy) { delay(8_000); finish() }
            }
            JavyTheme {
                Box(Modifier.fillMaxSize()
                    .background(Brush.verticalGradient(if (top) listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)
                        else listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                    .clickable(remember { MutableInteractionSource() }, null) { finish() }) {
                    JavyPanel(javy, top, Modifier.fillMaxSize().safeDrawingPadding(), blobSize = 190.dp, onDark = true, onlyRecent = true)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); wake() }

    private fun wake() {
        val javy = JavyRuntime.get(this)
        lifecycleScope.launch { javy.va.first { it != null }; javy.wake() }
    }
}

