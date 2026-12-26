package jav.javy

import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jav.brain.ActionOutcome
import jav.brain.PlannedAction
import jav.brain.Turn
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val Ink = Color(0xFF15151C)
private val Muted = Color(0xFF6E6E7A)

/**
 * Blob + what you say (live) + Jav's answer card + the type box. [blobTop]: the blob above the text (PC overlay,
 * phone with "top"), else below it (phone default). [onDark]: text colours for a dark background.
 */
@Composable
fun JavyPanel(
    javy: Javy,
    blobTop: Boolean,
    modifier: Modifier = Modifier,
    blobSize: Dp = 220.dp,
    onDark: Boolean = true,
    /** Null = the owner's "Type to Jav" setting. */
    showInput: Boolean? = null,
    /** Only what's happening now (overlay); the home screen also keeps the last answer. */
    onlyRecent: Boolean = false,
    /** Take the whole height (screens) or only what the content needs (the PC overlay). */
    fill: Boolean = true,
    /** A tap on the empty space left or right of the blob (PC overlay: closes it). */
    onBlankTap: (() -> Unit)? = null,
    /**
     * No background behind it (the PC popup, owner): words and hints get a soft shadow so they read on any desktop,
     * the answer and the type box are separate white cards with shadows and smaller corners.
     */
    floating: Boolean = false,
) {
    val settings by javy.settings.collectAsState()
    val legible = if (floating) TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color.Black.copy(alpha = 0.85f), blurRadius = 10f)) else TextStyle()
    val level by javy.level.collectAsState()
    val phase by javy.phase.collectAsState()
    val turns by javy.turns.collectAsState()
    val live by javy.live.collectAsState()
    val va by javy.vaSnapshot.collectAsState()
    val wokeAt by javy.wokeAt.collectAsState()
    // A new wake clears the screen: only turns from after it.
    val turn = turns.shown().firstOrNull()?.takeIf { it.startedAt >= wokeAt }
    // Live words: what the VPU hears right now, until the turn for it exists.
    val liveText = live?.takeIf { it.type == "live" && !it.text.isNullOrBlank() && (turn == null || (it.timestamp > turn.startedAt)) }?.text
    val now = remember(turns, va.now) { va.now.takeIf { it > 0 } ?: 0L }
    val recent = turn != null && (!turn.finished || !onlyRecent || now == 0L || now - turn.startedAt < 45_000)
    val said = liveText ?: turn?.takeIf { recent }?.input
    val textColor = if (onDark) Color.White else Ink

    // While Jav is working, a tap arms a cancel (the blob turns red) and a second tap within 3 s cancels it (owner).
    // Listening counts too: the assistant overlay and the PC window are mostly open while a session listens (owner:
    // the red stop didn't work there).
    val busy = phase == Phase.THINKING || phase == Phase.LISTENING || (turn != null && !turn.finished)
    var armed by remember { mutableStateOf(false) }
    LaunchedEffect(armed) { if (armed) { delay(3_000); armed = false } }
    LaunchedEffect(busy) { if (!busy) armed = false }
    val tint by androidx.compose.animation.animateColorAsState(
        if (armed) androidx.compose.ui.graphics.lerp(settings.themeColor.asColor(), Color(0xFFE5484D), 0.75f) else settings.themeColor.asColor())
    val blobItself = @Composable {
        Box(Modifier.size(blobSize).clickable(remember { MutableInteractionSource() }, null) {
            when {
                !busy -> javy.wake()
                armed -> { armed = false; javy.cancel() }
                else -> armed = true
            }
        }, contentAlignment = Alignment.Center) {
            Blob(level, phase, tint, Modifier.size(blobSize), followUp = va.state == jav.va.VaState.CONTINUATION && liveText == null)
        }
    }
    val blob = @Composable {
        Box(Modifier.fillMaxWidth().then(if (onBlankTap != null) Modifier.clickable(remember { MutableInteractionSource() }, null) { onBlankTap() } else Modifier),
            contentAlignment = Alignment.Center) { blobItself() }
    }
    val heard = @Composable {
        AnimatedVisibility(said != null, enter = fadeIn(), exit = fadeOut()) {
          run {
            Text(said.orEmpty(), color = textColor.copy(alpha = if (liveText != null) 0.75f else 0.95f), fontSize = 19.sp,
                fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, lineHeight = 25.sp, style = legible,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).animateContentSize())
          }
        }
    }
    val card = @Composable {
        AnimatedVisibility(turn != null && recent, enter = fadeIn() + slideInVertically { if (blobTop) -it / 4 else it / 4 },
            exit = fadeOut() + slideOutVertically()) {
            turn?.let { t ->
                val brain by javy.brain.collectAsState()
                AnswerCard(t, Modifier.padding(horizontal = 16.dp), radius = if (floating) 14.dp else 24.dp) { q -> brain?.config?.let { jav.brain.WebSearch.browserUrl(it, q) } }
            }
        }
    }
    val hintText = if (armed) "Tap again to stop" else when (phase) {
            Phase.OFF -> quietLeft(javy)?.let { "Quiet for $it · tap to talk" } ?: "Not listening · tap to talk"
            Phase.IDLE -> if (turn == null) "Say \"Jav\" or tap to talk" else null
            Phase.LISTENING -> if (said == null) "Listening…" else null
            Phase.THINKING -> null
        }
    val hint = @Composable {
        val text = hintText
        // Fades and folds in / out instead of popping (owner: too many layout shifts on the PC).
        var last by remember { mutableStateOf(text.orEmpty()) }
        if (text != null) last = text
        AnimatedVisibility(text != null, enter = fadeIn() + androidx.compose.animation.expandVertically(), exit = fadeOut() + androidx.compose.animation.shrinkVertically()) {
            run {
                androidx.compose.animation.AnimatedContent(last, transitionSpec = { fadeIn() togetherWith fadeOut() }) { t ->
                    Text(t, color = textColor.copy(alpha = if (floating) 0.9f else 0.55f), fontSize = 14.sp, textAlign = TextAlign.Center, style = legible, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }

    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (blobTop) {
            blob()
            if (floating) GlowBehind(said != null || hintText != null, settings.themeColor.asColor()) { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { hint(); heard() } }
            else { hint(); heard() }
            card()
            if (fill) Spacer(Modifier.weight(1f, fill = true))
            if (showInput ?: settings.typeBoxOn(javy.platform.kind)) {
                // The PC popup (owner): the type box only once the answer is done (not while listening or working).
                val ready = !floating || (phase != Phase.LISTENING && phase != Phase.THINKING && (turn == null || turn.finished))
                AnimatedVisibility(ready, enter = fadeIn() + androidx.compose.animation.expandVertically(), exit = fadeOut() + androidx.compose.animation.shrinkVertically()) {
                    InputBar(javy, onDark, floating = floating)
                }
            }
        } else {
            if (fill) Spacer(Modifier.weight(1f, fill = true))
            card(); heard(); hint(); blob()
            if (showInput ?: settings.typeBoxOn(javy.platform.kind)) InputBar(javy, onDark)
        }
    }
}

/**
 * Words over the desktop (the PC popup, owner: "under a glowy moving gradient"): a soft glow in the theme colour and two
 * neighbouring hues, drifting slowly, fading out at its edges, so the white words read on any background.
 */
@Composable
private fun GlowBehind(visible: Boolean, color: Color, content: @Composable () -> Unit) {
    val t by androidx.compose.animation.core.rememberInfiniteTransition().animateFloat(0f, (2 * Math.PI).toFloat(),
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(9_000, easing = androidx.compose.animation.core.LinearEasing)))
    val shown by androidx.compose.animation.core.animateFloatAsState(if (visible) 1f else 0f, androidx.compose.animation.core.tween(350))
    val (h0, s0) = hueSat(color)
    fun hue(shift: Float) = Color.hsv(((h0 + shift) % 360f + 360f) % 360f, (s0 * 0.9f + 0.1f).coerceIn(0f, 1f), 0.6f)
    val a = hue(0f); val b = hue(45f); val c = hue(-45f)
    Box(Modifier.fillMaxWidth().drawBehind {
        if (shown <= 0.01f) return@drawBehind
        val w = size.width; val h = size.height
        // Soft ovals that fade out on their own (no edges), wider than tall, drifting slowly.
        fun spot(col: Color, x: Float, y: Float, alpha: Float, width: Float) {
            val r = h * 0.75f + 18f
            val center = androidx.compose.ui.geometry.Offset(x, y)
            scale(scaleX = (width / r).coerceAtLeast(1f), scaleY = 1f, pivot = center) {
                drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(
                    0f to col.copy(alpha = alpha * shown), 0.5f to col.copy(alpha = alpha * shown * 0.5f), 1f to Color.Transparent,
                    center = center, radius = r), radius = r, center = center)
            }
        }
        spot(Color.Black, w / 2, h / 2, 0.5f, w * 0.55f)   // depth under the colour: bright desktops don't wash the words out
        spot(a, w * (0.5f + 0.12f * kotlin.math.sin(t)), h * (0.5f + 0.15f * kotlin.math.cos(t * 2)), 0.8f, w * 0.4f)
        spot(b, w * (0.32f + 0.1f * kotlin.math.cos(t + 1f)), h * (0.5f + 0.2f * kotlin.math.sin(t * 1.5f)), 0.6f, w * 0.28f)
        spot(c, w * (0.68f + 0.1f * kotlin.math.sin(t + 2f)), h * (0.5f + 0.2f * kotlin.math.cos(t)), 0.6f, w * 0.28f)
    }.padding(vertical = 8.dp), contentAlignment = Alignment.Center) { content() }
}

/** Hue (0..360) and saturation (0..1) of [c]. */
private fun hueSat(c: Color): Pair<Float, Float> {
    val mx = maxOf(c.red, c.green, c.blue); val mn = minOf(c.red, c.green, c.blue); val d = mx - mn
    if (d == 0f) return 0f to 0f
    val h = when (mx) {
        c.red -> 60f * (((c.green - c.blue) / d) % 6f)
        c.green -> 60f * ((c.blue - c.red) / d + 2f)
        else -> 60f * ((c.red - c.green) / d + 4f)
    }
    return ((h + 360f) % 360f) to (d / mx)
}

/** The white popup: progress lines and what Jav did (icons), then the answer, typed out as it arrives. */
@Composable
fun AnswerCard(turn: Turn, modifier: Modifier = Modifier, radius: Dp = 24.dp, searchUrl: (String) -> String? = { null }) {
    Surface(modifier.fillMaxWidth().widthIn(max = 560.dp).shadow(if (radius < 20.dp) 8.dp else 18.dp, RoundedCornerShape(radius), ambientColor = Color.Black.copy(alpha = 0.3f)),
        shape = RoundedCornerShape(radius), color = Color.White) {
        Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()).padding(18.dp).animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val steps = turn.steps
            val answerStep = if (turn.finished) steps.indexOfLast { it.say.isNotBlank() } else -1
            steps.forEachIndexed { i, step ->
                if (step.say.isNotBlank() && i != answerStep)
                    Text(step.say, color = Muted, fontSize = 14.sp, lineHeight = 19.sp)
                val outcomes = step.outcomes.ifEmpty { if (i == steps.lastIndex) turn.outcomes else emptyList() }
                step.actions.forEachIndexed { j, a ->
                    // A web search opens in the browser from its chip (owner).
                    val url = if (a.action == "web.search") a.args.s("query")?.let(searchUrl) else if (a.action == "web.read") a.args.s("url") else null
                    ActionChip(a, outcomes.getOrNull(j), url)
                }
            }
            when {
                turn.finished -> {
                    val answer = turn.answer.ifBlank { if (turn.status == "error") "Sorry, something went wrong${turn.error?.let { ": $it" } ?: "."}" else "" }
                    if (answer.isNotBlank()) TypedText(turn.id, answer)
                    // Pictures the searches found, under the answer (owner).
                    val pics = remember(turn.id, turn.steps.size) {
                        (turn.steps.flatMap { it.outcomes } + turn.outcomes).filter { it.action == "web.search" }
                            .flatMap { o -> (o.data?.get("images") as? kotlinx.serialization.json.JsonArray).orEmpty() }
                            .mapNotNull { runCatching { jav.brain.BrainJson.decodeFromJsonElement(jav.brain.WebSearch.ImageHit.serializer(), it) }.getOrNull() }
                            .distinctBy { it.thumb }
                    }
                    if (pics.isNotEmpty()) PictureRow(pics)
                }
                else -> ThinkingDots()
            }
        }
    }
}

@Composable
private fun TypedText(key: Long, text: String) {
    // Typed out once per turn; already-seen answers show whole.
    var shown by remember(key) { mutableIntStateOf(if (seenAnswers.contains(key)) text.length else 0) }
    LaunchedEffect(key, text) {
        while (shown < text.length) { delay(14); shown = (shown + 2).coerceAtMost(text.length) }
        seenAnswers += key
    }
    Text(text.take(shown), color = Ink, fontSize = 18.sp, lineHeight = 25.sp, fontWeight = FontWeight.Medium)
}

private val seenAnswers = mutableSetOf<Long>()

@Composable
private fun ThinkingDots() {
    val tr = rememberInfiniteTransition()
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(vertical = 6.dp)) {
        repeat(3) { i ->
            val a by tr.animateFloat(0.2f, 1f, infiniteRepeatable(tween(600, delayMillis = i * 160, easing = LinearEasing), RepeatMode.Reverse))
            Box(Modifier.size(8.dp).alpha(a).clip(CircleShape).background(Muted))
        }
    }
}

@Composable
private fun ActionChip(a: PlannedAction, outcome: ActionOutcome?, link: String? = null) {
    val failed = outcome?.ok == false
    val tint = if (failed) Color(0xFFD64545) else Ink
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFFF2F2F6))
            .then(if (link != null) Modifier.clickable { runCatching { uri.openUri(link) } } else Modifier)
            .padding(horizontal = 10.dp, vertical = 7.dp)) {
        Icon(if (failed) Icons.Filled.Warning else iconFor(a.action), null, tint = tint, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(8.dp))
        Text(labelFor(a) + if (failed) " · didn't work" else "", color = tint, fontSize = 13.sp)
        if (outcome == null) { Spacer(Modifier.width(6.dp)); Text("…", color = Muted, fontSize = 13.sp) }
        else if (!failed) { Spacer(Modifier.width(6.dp)); Icon(Icons.Filled.Check, null, tint = Color(0xFF19A66B), modifier = Modifier.size(14.dp)) }
        if (link != null) { Spacer(Modifier.width(10.dp)); Icon(OpenInBrowser, "Open in the browser", tint = Color(0xFF2F80ED), modifier = Modifier.size(16.dp)) }
    }
}

/** Material's "open in new" (only the core icons are bundled). */
private val OpenInBrowser: ImageVector = ImageVector.Builder("OpenInNew", 24.dp, 24.dp, 24f, 24f).addPath(
    androidx.compose.ui.graphics.vector.addPathNodes("M19 19H5V5h7V3H5c-1.11 0-2 .9-2 2v14c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2v-7h-2v7zM14 3v2h3.59l-9.83 9.83 1.41 1.41L19 6.41V10h2V3h-7z"),
    fill = androidx.compose.ui.graphics.SolidColor(Color.Black)).build()

private fun iconFor(action: String): ImageVector = when {
    action.contains("call") -> Icons.Filled.Call
    action.contains("message") || action.contains("sms") -> Icons.Filled.Email
    action.startsWith("media.") -> Icons.Filled.PlayArrow
    action.endsWith(".close") || action.contains("kill") -> Icons.Filled.Close
    action.startsWith("launch.") || action.startsWith("window.") -> Icons.AutoMirrored.Filled.ExitToApp
    action.startsWith("browser.") || action.startsWith("web.") -> Icons.Filled.Search
    action == "screen.look" -> Icons.Filled.Face
    action == "knowledge.remember" -> Icons.Filled.Star
    action == "knowledge.forget" -> Icons.Filled.Delete
    action.startsWith("ai.") -> Icons.Filled.Share
    action == "conversation.reset" -> Icons.Filled.Refresh
    action.startsWith("notify.") -> Icons.Filled.Notifications
    action.contains("info") || action.contains("contacts") -> Icons.Filled.Info
    else -> Icons.Filled.Build
}

private fun JsonObject.s(k: String) = (this[k] as? JsonPrimitive)?.content

/** "Call Alex", "Open Spotify on the PC", "Next track"… */
fun labelFor(a: PlannedAction): String {
    val g = a.args
    val what = when (a.action) {
        "android-call.dial" -> "Call ${g.s("to") ?: g.s("number") ?: ""}"
        "android-message.send" -> "Message ${g.s("to") ?: ""}"
        "android-contacts.search" -> "Looked up ${g.s("query") ?: g.s("name") ?: "contacts"}"
        "launch.app" -> "Open ${g.s("name") ?: g.s("package") ?: "app"}"
        "launch.open", "browser.open" -> "Open ${g.s("url") ?: g.s("path") ?: ""}".trim()
        "web.search" -> "Searched \"${g.s("query") ?: ""}\""
        "web.read" -> "Read ${g.s("url")?.substringAfter("://")?.substringBefore("/") ?: "a page"}"
        "screen.look" -> "Looked at ${g.s("device") ?: "the"} screen"
        "launch.close", "window.close" -> "Close ${g.s("name") ?: g.s("package") ?: g.s("title") ?: ""}".trim()
        "media.key" -> when (g.s("key")) { "next" -> "Next track"; "previous" -> "Previous track"; "play_pause", "playpause" -> "Play / pause"
            "play" -> "Play"; "pause" -> "Pause"; "stop" -> "Stop"; else -> "Media ${g.s("key") ?: ""}" }
        "media.volume" -> "Volume ${g.s("level") ?: g.s("delta") ?: g.s("percent") ?: ""}".trim()
        "media.info" -> "Checked what's playing"
        "info.get" -> "Checked the device"
        "knowledge.remember" -> "Remembered: ${g.s("fact") ?: ""}"
        "knowledge.forget" -> "Forgot: ${g.s("fact") ?: ""}"
        "ai.tell" -> "Told ${a.device}"
        "conversation.reset" -> "Started over"
        "torch.set" -> "Torch ${if (g.s("on") == "false") "off" else "on"}"
        "notify.show" -> "Notification"
        "clipboard.set" -> "Copied to clipboard"
        "clipboard.get" -> "Read the clipboard"
        "lock.screen" -> "Locked the screen"
        else -> a.action.substringAfter('.').replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
    val on = a.device.takeIf { a.action != "ai.tell" && !a.action.startsWith("knowledge.") && a.action != "conversation.reset" && it.isNotBlank() }
    return if (on != null) "$what · $on" else what
}

/** The small text box with a send arrow, for when you'd rather type. */
@Composable
fun InputBar(javy: Javy, onDark: Boolean, modifier: Modifier = Modifier, floating: Boolean = false) {
    var text by rememberSaveable { mutableStateOf("") }
    val bg = if (floating) Color.White else if (onDark) Color.White.copy(alpha = 0.1f) else Color(0xFFF0F0F5)
    val fg = if (onDark && !floating) Color.White else Ink
    val shape = RoundedCornerShape(if (floating) 14.dp else 26.dp)
    fun send() { if (text.isNotBlank()) { javy.send(text); text = "" } }
    Row(modifier.fillMaxWidth().widthIn(max = 560.dp).padding(horizontal = 16.dp)
        .then(if (floating) Modifier.shadow(8.dp, shape, ambientColor = Color.Black.copy(alpha = 0.3f)) else Modifier).clip(shape).background(bg)
        .padding(start = 18.dp, end = 6.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text("Type…", color = fg.copy(alpha = 0.45f), fontSize = 16.sp)
            BasicTextField(text, { text = it }, singleLine = true, textStyle = TextStyle(color = fg, fontSize = 16.sp),
                cursorBrush = SolidColor(fg), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }), modifier = Modifier.fillMaxWidth())
        }
        val accent = javy.settings.collectAsState().value.themeColor.asColor()
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (text.isBlank()) fg.copy(alpha = 0.12f) else accent)
            .clickable(enabled = text.isNotBlank()) { send() }, contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = if (text.isBlank()) fg.copy(alpha = 0.4f) else Color.White, modifier = Modifier.size(20.dp))
        }
    }
}
