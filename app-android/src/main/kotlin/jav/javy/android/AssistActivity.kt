package jav.javy.android

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import jav.javy.JavyPanel
import jav.javy.JavyTheme
import jav.javy.Phase
import jav.javy.asColor
import jav.javy.finished
import jav.javy.shown
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * The assistant overlay (power-button hold, assist gesture, the wake word): see-through, the blob at the bottom (or
 * top), Jav listening right away. It opens with a bloom: the scrim fades in, a glow of the theme colour rises from
 * the edge, the panel springs up from it (slight overshoot); closing plays it backwards. Tap outside or Back closes;
 * it closes by itself a while after the conversation ends.
 */
class AssistActivity : ComponentActivity() {
    private var closeRequest: (() -> Unit)? = null
    /** Put away (closed, cancelled or swiped): leaving the screen after that changes nothing more. */
    @Volatile private var closing = false

    companion object {
        const val EXTRA_FROM_WAKE = "fromWake"
        @Volatile var current: java.lang.ref.WeakReference<AssistActivity>? = null

        /** Screenshots leave the assistant panel out (owner): it turns invisible for the moment of the shot. */
        fun hideForScreenshots() {
            jav.dcm.OwnWindows.hide = hide@{
                val a = current?.get()?.takeIf { !it.isFinishing } ?: return@hide {}
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { a.window.decorView.alpha = 0f }
                kotlinx.coroutines.delay(250)
                val restore: suspend () -> Unit = { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { a.window.decorView.alpha = 1f } }
                restore
            }
        }
    }

    private var openedAt = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        openedAt = android.os.SystemClock.uptimeMillis()
        AppLanguage.sync(this)   // app info → Language may have changed
        current = java.lang.ref.WeakReference(this)
        enableEdgeToEdge()
        // Over the lock screen too (owner), and a voice wake with the screen off turns it on. The phone stays locked:
        // anything that needs it unlocked (Javy's settings, other apps) asks for the unlock as usual.
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(fromWake(intent)) }
        JavyService.start(this)
        val javy = JavyRuntime.get(this)
        if (!fromWake(intent)) wake()
        setContent {
            val s by javy.settings.collectAsState()
            val phase by javy.phase.collectAsState()
            val turns by javy.turns.collectAsState()
            val top = s.blobPosition == "top"
            val open = remember { Animatable(0f) }     // 0 = closed, 1 = open (springs a bit past it)
            val scrim = remember { Animatable(0f) }
            val scope = rememberCoroutineScope()
            // byOwner: tap outside / Back: the request is cancelled too (owner's call). The idle auto-close isn't.
            fun close(byOwner: Boolean = true, why: String = "") {
                if (closing) return
                // A Back or tap in the first moment isn't the owner's (owner: "Listening" but deaf: a close 0.4 s after a
                // wake word opened it cancelled the session, no touch logged).
                if (byOwner && android.os.SystemClock.uptimeMillis() - openedAt < 1_200) { android.util.Log.d("Javy", "overlay: early $why ignored"); return }
                closing = true
                android.util.Log.d("Javy", "overlay closed: ${if (byOwner) why else "idle"}")
                if (byOwner) javy.cancel()
                scope.launch {
                    launch { scrim.animateTo(0f, tween(260)) }
                    open.animateTo(0f, tween(240))
                    finish()
                    @Suppress("DEPRECATION") overridePendingTransition(0, 0)
                }
            }
            // The orbs swiped back to their edge (owner): the overlay goes, Jav finishes talking but doesn't listen on.
            fun swipeAway() {
                if (closing) return
                closing = true
                android.util.Log.d("Javy", "overlay swiped away: Jav finishes talking")
                javy.detach(speak = true)
                scope.launch {
                    launch { scrim.animateTo(0f, tween(220)) }
                    open.animateTo(0f, tween(200))
                    finish()
                    @Suppress("DEPRECATION") overridePendingTransition(0, 0)
                }
            }
            closeRequest = { close() }
            LaunchedEffect(Unit) {
                launch { scrim.animateTo(1f, tween(320)) }
                open.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMediumLow))
            }
            // Close ~8 s after Jav is done and no longer listening; never while you type or have unsent text (owner).
            val typing by javy.typing.collectAsState()
            val draft by javy.draft.collectAsState()
            val lastTyped by javy.lastTyped.collectAsState()
            LaunchedEffect(phase, turns, typing, draft.isNotBlank(), lastTyped) {   // each key starts the 8 s again
                val busy = phase == Phase.LISTENING || phase == Phase.THINKING || turns.shown().firstOrNull()?.finished == false ||
                    typing || draft.isNotBlank()
                if (!busy) { delay(8_000); close(byOwner = false) }
            }
            BackHandler { close(why = "back") }
            val rise = with(LocalDensity.current) { 140.dp.toPx() }
            val glow = s.themeColor.asColor()
            JavyTheme {
                Box(Modifier.fillMaxSize()
                    .graphicsLayer { alpha = scrim.value }
                    .background(Brush.verticalGradient(if (top) listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)
                        else listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))))
                    // The theme colour glowing from the edge the blob comes from.
                    .drawBehind {
                        val r = size.width * (0.55f + 0.35f * open.value.coerceIn(0f, 1.2f))
                        val c = Offset(size.width / 2, if (top) 0f else size.height)
                        drawCircle(Brush.radialGradient(listOf(glow.copy(alpha = 0.38f * open.value.coerceIn(0f, 1f)), Color.Transparent), c, r), r, c)
                    }
                    .clickable(remember { MutableInteractionSource() }, null) { close(why = "tap outside") }) {
                    Box(Modifier.fillMaxSize().graphicsLayer {
                        val p = open.value
                        alpha = p.coerceIn(0f, 1f)
                        translationY = (1f - p) * rise * (if (top) -1f else 1f)
                        val sc = 0.82f + 0.18f * p
                        scaleX = sc; scaleY = sc
                        transformOrigin = TransformOrigin(0.5f, if (top) 0f else 1f)
                    }) {
                        JavyPanel(javy, top, Modifier.fillMaxSize().safeDrawingPadding(), blobSize = 190.dp, onDark = true, onlyRecent = true,
                            onSwipeAway = { swipeAway() },
                            // The support ask, while it's due, until the answer's card shows (owner).
                            idleCard = if (jav.javy.Support.cardDue(s)) ({ jav.javy.SupportCard(javy, Modifier.padding(horizontal = 16.dp)) }) else null)
                    }
                    jav.javy.ProxyCertDialog(javy)
                    jav.javy.ActionConfirmDialog()
                }
            }
        }
    }

    override fun onResume() { super.onResume(); Visible.assist = true }
    override fun onPause() { Visible.assist = false; super.onPause() }

    /**
     * Off the screen without the owner closing it (Home, another app, an app Jav opened, the screen going off): that
     * closes it too, and the conversation stops (owner: it went on listening behind the music it opened and later
     * started talking). What the request is doing still finishes, silently; only the home screen keeps talking when
     * it's left. Javy's own pickers (the + button, saving a file) don't count.
     */
    override fun onStop() {
        super.onStop()
        if (closing || isChangingConfigurations || isFinishing || Visible.picking > 0) return
        closing = true
        android.util.Log.d("Javy", "overlay left the screen: closed, Jav stops listening and talking")
        JavyRuntime.get(this).detach(speak = false)
        finish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent); setIntent(intent)
        openedAt = android.os.SystemClock.uptimeMillis()
        if (Build.VERSION.SDK_INT >= 27) setTurnScreenOn(fromWake(intent))
        if (!fromWake(intent)) wake()
    }

    /** Opened by the wake word: the session is already open, don't start another. */
    private fun fromWake(i: Intent?) = i?.getBooleanExtra(EXTRA_FROM_WAKE, false) == true

    private fun wake() {
        val javy = JavyRuntime.get(this)
        lifecycleScope.launch { javy.va.first { it != null }; javy.wake() }
    }
}
