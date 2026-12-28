package jav.javy

import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.draw.drawBehind
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.material.icons.filled.LocationOn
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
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
    /**
     * The PC popup can't take the keyboard (KWin never focuses an override-redirect window): a click on its type box calls
     * this with the box's bounds in the window (px) and the platform opens a small window there that can.
     */
    typeElsewhere: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null,
    /** That window is open: the box keeps its place but isn't drawn (the popup is stacked above it and hid the typing). */
    typingElsewhere: Boolean = false,
    /**
     * The overlay (owner): the orbs dragged back to the edge they came from (up when at the top, down at the bottom)
     * put the overlay away and let Jav finish talking, without listening any more. Null = no such drag.
     */
    onSwipeAway: (() -> Unit)? = null,
    /** Shown where the answer goes while there's none (the phone's home: the support card). */
    idleCard: (@Composable () -> Unit)? = null,
) {
    val settings by javy.settings.collectAsState()
    val legible = TextStyle()   // the PC popup: the shared shadow behind the blob and the words, none of their own (owner)
    val level by javy.level.collectAsState()
    val phase by javy.phase.collectAsState()
    val turns by javy.turns.collectAsState()
    val live by javy.live.collectAsState()
    val va by javy.vaSnapshot.collectAsState()
    val wokeAt by javy.wokeAt.collectAsState()
    val shownSince = remember { javy.wokeAt.value }   // the wake this screen opened after (the idle card's)
    // A new wake clears the screen, except for the request still going on (Interrupt "Add information": the owner adds
    // to it, its steps stay).
    val brainNow by javy.brain.collectAsState()
    val active by (brainNow?.activeTurn ?: remember { kotlinx.coroutines.flow.MutableStateFlow<Long?>(null) }).collectAsState()
    val turn = turns.shown().firstOrNull()?.takeIf { it.startedAt >= wokeAt || it.id == active }
    // Live words: what the VPU hears right now, until the turn for it exists.
    val liveText = live?.takeIf { it.type == "live" && !it.text.isNullOrBlank() && (turn == null || (it.timestamp > turn.startedAt)) }?.text
    val now = remember(turns, va.now) { va.now.takeIf { it > 0 } ?: 0L }
    val recent = turn != null && (!turn.finished || !onlyRecent || now == 0L || now - turn.startedAt < 45_000)
    val said = liveText ?: turn?.takeIf { recent }?.input
    val textColor = if (onDark) Color.White else Ink

    // While Jav is working, a tap stops it listening (it finishes the request without taking more words; the blob
    // turns red) and a second tap cancels it (owner).
    // Listening counts too: the assistant overlay and the PC window are mostly open while a session listens (owner:
    // the red stop didn't work there).
    val busy = phase == Phase.THINKING || phase == Phase.LISTENING || (turn != null && !turn.finished)
    var armed by remember { mutableStateOf(false) }
    var pendingTap by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    LaunchedEffect(busy) { if (!busy) armed = false }
    val tint by androidx.compose.animation.animateColorAsState(
        if (armed) androidx.compose.ui.graphics.lerp(settings.themeColor.asColor(), Color(0xFF8E1018), 0.92f) else settings.themeColor.asColor(), SafeTween())
    val blobItself = @Composable {
        val pull = remember { androidx.compose.animation.core.Animatable(0f) }   // px the orbs follow the finger
        val dragScope = androidx.compose.runtime.rememberCoroutineScope()
        val away = with(androidx.compose.ui.platform.LocalDensity.current) { 72.dp.toPx() }
        val swipe = if (onSwipeAway == null) Modifier else Modifier
            .graphicsLayer { translationY = pull.value; alpha = 1f - (kotlin.math.abs(pull.value) / (away * 3)).coerceIn(0f, 0.6f) }
            .pointerInput(blobTop) {
                val toward = if (blobTop) -1f else 1f   // only toward the edge it came from
                var acc = 0f
                detectVerticalDragGestures(
                    onDragStart = { acc = 0f },
                    onDragEnd = {
                        val done = acc * toward >= away
                        dragScope.launch { if (done) onSwipeAway() else pull.animateTo(0f, SafeTween()) }
                    },
                    onDragCancel = { dragScope.launch { pull.animateTo(0f, SafeTween()) } },
                ) { change, dy ->
                    change.consume()
                    acc += dy
                    // Toward the edge it follows the finger; the other way only a little (a hint it goes back).
                    val shown = if (acc * toward >= 0) acc else acc / 4
                    dragScope.launch { pull.snapTo(shown) }
                }
            }
        Box(Modifier.size(blobSize).then(swipe).clickable(remember { MutableInteractionSource() }, null) {
            // While busy a tap waits 0.5 s first (owner: it may be a double tap). One tap: words being said and heard
            // = "done talking" (they go now, no waiting for the silence); otherwise Jav stops listening till it's done
            // (red). A double tap, or a tap once red, stops the request.
            when {
                !busy -> javy.wake()
                armed -> { armed = false; javy.cancel() }
                pendingTap != null -> { pendingTap?.cancel(); pendingTap = null; javy.cancel() }
                else -> pendingTap = dragScope.launch {
                    delay(500)
                    pendingTap = null
                    val talking = va.state == jav.va.VaState.ACTIVE && !liveText.isNullOrBlank()
                    if (talking) javy.doneTalking() else { armed = true; javy.detach(speak = true) }
                }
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
        AnimatedVisibility(said != null, enter = fadeIn(SafeTween()), exit = fadeOut(SafeTween())) {
          run {
            Text(said.orEmpty(), color = textColor.copy(alpha = if (liveText != null) 0.75f else 0.95f), fontSize = 19.sp,
                fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, lineHeight = 25.sp, style = legible,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).then(if (floating) Modifier else Modifier.animateContentSize()))   // it clips: the text shadow showed as a box
          }
        }
    }
    val card = @Composable {
        // Home: gone for good once Jav wakes (a tap, the wake word, the power button) or hears anything (owner). The overlay
        // (owner: "before the white box appears, like when you talk to it"): there while you talk, until the answer's card shows.
        val idleNow = if (onlyRecent) !(turn != null && recent)
            else wokeAt == shownSince && phase != Phase.LISTENING && phase != Phase.THINKING && !(turn != null && recent) && said == null
        if (idleCard != null && idleNow) idleCard()
        // Tweens, not the default springs (the PC popup died: "AnimationVector cannot contain a NaN", the card sliding out).
        AnimatedVisibility(turn != null && recent, enter = fadeIn(SafeTween()) + slideInVertically(SafeTween()) { if (blobTop) -it / 4 else it / 4 },
            exit = fadeOut(SafeTween()) + slideOutVertically(SafeTween())) {
            turn?.let { t ->
                val brain by javy.brain.collectAsState()
                val jobs by javy.jobs.collectAsState()
                AnswerCard(t, Modifier.padding(horizontal = 16.dp), radius = if (floating) 14.dp else 24.dp, jobs = jobs.filter { it.key in t.jobs },
                    searchUrl = { q -> brain?.config?.let { jav.brain.WebSearch.browserUrl(it, q) } }, onSuggestion = javy::useSuggestion,
                    onPlace = { pl -> javy.send("Tell me more about ${pl.name}") },
                    // The home screen (owner: "so much space till the chat & pills"): as tall as the room left, then it scrolls.
                    maxHeight = if (fill && !onlyRecent) Dp.Infinity else 380.dp)
            }
        }
    }
    val hintText = if (armed) tr("Not listening until I'm done · tap again to stop") else when (phase) {
            Phase.OFF -> quietLeft(javy)?.let { tr("Quiet for {0} · tap to talk", it) } ?: tr("Not listening · tap to talk")
            Phase.IDLE -> if (turn == null) tr("Say my name or tap to talk") else null
            Phase.LISTENING -> if (said == null) "Listening…" else null
            Phase.THINKING -> null
        }
    val hint = @Composable {
        val text = hintText
        // Fades and folds in / out instead of popping (owner: too many layout shifts on the PC).
        var last by remember { mutableStateOf(text.orEmpty()) }
        if (text != null) last = text
        AnimatedVisibility(text != null, enter = fadeIn(SafeTween()) + androidx.compose.animation.expandVertically(SafeTween()), exit = fadeOut(SafeTween()) + androidx.compose.animation.shrinkVertically(SafeTween())) {
            run {
                androidx.compose.animation.AnimatedContent(last, transitionSpec = { fadeIn(SafeTween()) togetherWith fadeOut(SafeTween()) }) { t ->
                    Text(t, color = textColor.copy(alpha = if (floating) 0.9f else 0.55f), fontSize = 14.sp, textAlign = TextAlign.Center, style = legible, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }

    val temp by javy.typeBoxTemp.collectAsState()
    val typeBox = (showInput ?: settings.typeBoxOn(javy.platform.kind)) || temp
    val attachOpen by javy.attachOpen.collectAsState()
    // The + and its choices, what's attached, then the type box (owner: "if the text window is hidden, only show the
    // circle plus button").
    val input = @Composable {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            AttachChoices(javy, attachOpen, typeBox, onDark, floating) { javy.attachOpen.value = false }
            AttachmentChips(javy, onDark, floating)
            if (typeBox) Box(Modifier.alpha(if (typingElsewhere) 0f else 1f)) {
                InputBar(javy, onDark, floating = floating, typeElsewhere = typeElsewhere, autoFocus = temp,
                    plus = { AttachButton(javy, attachOpen, { javy.attachOpen.value = it }, onDark, floating) })
            } else AttachButton(javy, attachOpen, { javy.attachOpen.value = it }, onDark, floating, size = 44.dp)
        }
    }
    // The answer gives way when the screen is full (owner: the type box got squished on the phone by a long answer).
    // The answer is as tall as it needs, up to all the room down to the type box (owner: "it should size to content, but
    // it can size UP TO that value"); longer, it scrolls inside.
    val cardSlot: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit = {
        if (fill) Box(Modifier.weight(1f, fill = false)) { card() } else card()
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // The answer gets all the room left (owner: it shared it half and half with an empty spacer, so it stayed small and
        // the support card's pills were cut off): the part above the type box is a column of its own, top- or
        // bottom-aligned, where the card is the only thing that grows.
        @Composable fun Upper(bottom: Boolean, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) =
            if (fill) Column(Modifier.weight(1f).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp, if (bottom) Alignment.Bottom else Alignment.Top), content = content)
            else content()
        if (blobTop) {
            Upper(bottom = false) {
                if (floating) ShadowBehind { Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) { blob(); hint(); heard() } }
                else { blob(); hint(); heard() }
                cardSlot()
                AuthorizationBanner(floating)
            }
            // The PC popup (owner): the type box only once the answer is done (not while listening or working).
            val ready = !floating || (phase != Phase.LISTENING && phase != Phase.THINKING && (turn == null || turn.finished))
            AnimatedVisibility(ready, enter = fadeIn(SafeTween()) + androidx.compose.animation.expandVertically(SafeTween()), exit = fadeOut(SafeTween()) + androidx.compose.animation.shrinkVertically(SafeTween())) {
                input()
            }
        } else {
            Upper(bottom = true) { cardSlot(); AuthorizationBanner(floating); heard(); hint(); blob() }
            input()
        }
    }
}

/** Animations that survive the PC popup resizing its window mid-frame (springs went NaN there and killed it). */
internal fun <T> SafeTween() = androidx.compose.animation.core.tween<T>(240, easing = androidx.compose.animation.core.FastOutSlowInEasing)

/**
 * The PC popup's top over the desktop (owner: "under a black moving gradient, like a shadow under the entire thing,
 * moving slowly"): soft black ovals that fade out on their own and drift, so the blob and the white words read on any
 * background without a box around them.
 */
@Composable
private fun ShadowBehind(content: @Composable () -> Unit) {
    val t by androidx.compose.animation.core.rememberInfiniteTransition().animateFloat(0f, (2 * Math.PI).toFloat(),
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(14_000, easing = androidx.compose.animation.core.LinearEasing)))
    Box(Modifier.fillMaxWidth().drawBehind {
        val w = size.width; val h = size.height
        fun spot(x: Float, y: Float, rx: Float, ry: Float, alpha: Float) {
            val center = androidx.compose.ui.geometry.Offset(x, y)
            scale(scaleX = rx / ry, scaleY = 1f, pivot = center) {
                drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(
                    0f to Color.Black.copy(alpha = alpha), 0.5f to Color.Black.copy(alpha = alpha * 0.55f),
                    0.8f to Color.Black.copy(alpha = alpha * 0.15f), 1f to Color.Transparent,
                    center = center, radius = ry), radius = ry, center = center)
            }
        }
        // As big as the popup allows (owner: big enough for the orb and all the text): it fades out just inside the
        // window's edge (the popup leaves 24 dp at the sides, 38 dp at the top), never cut off there (owner: it was).
        spot(w / 2, h / 2, w / 2 + 20.dp.toPx(), h / 2 + 24.dp.toPx(), 0.62f)
        spot(w * (0.5f + 0.08f * kotlin.math.sin(t)), h * (0.42f + 0.06f * kotlin.math.cos(t)), w * 0.38f, h * 0.4f, 0.28f)
        spot(w * (0.5f + 0.1f * kotlin.math.cos(t * 0.7f + 1f)), h * (0.68f + 0.05f * kotlin.math.sin(t * 1.3f)), w * 0.42f, h * 0.34f, 0.32f)
    }.padding(vertical = 10.dp), contentAlignment = Alignment.Center) { content() }
}

/** The white popup: progress lines and what Jav did (icons), then the answer, typed out as it arrives. */
@Composable
fun AnswerCard(turn: Turn, modifier: Modifier = Modifier, radius: Dp = 24.dp, jobs: List<jav.brain.BackgroundJob> = emptyList(), searchUrl: (String) -> String? = { null },
               onSuggestion: (jav.brain.Suggestion) -> Unit = {}, onPlace: (jav.brain.Places.Place) -> Unit = {},
               /** How tall it gets before it scrolls; the home screen gives it all the room it has (owner). */
               maxHeight: Dp = 380.dp) {
    Surface(modifier.fillMaxWidth().widthIn(max = 560.dp).shadow(if (radius < 20.dp) 8.dp else 18.dp, RoundedCornerShape(radius), ambientColor = Color.Black.copy(alpha = 0.3f)),
        shape = RoundedCornerShape(radius), color = Color.White) {
        // The pills are the last thing in the scrolling part (owner: outside it, they got squashed on the phone when the
        // answer scrolled).
        val pills = turn.status == "done" && turn.suggestions.isNotEmpty()
        // Owner: "if I was scrolled at the bottom already, auto scroll to the next bottom" as steps come in. Scrolled up
        // to read = left where it is; back at the bottom = it follows again.
        val scroll = rememberScrollState()
        var stick by remember { mutableStateOf(true) }
        var lastMax by remember { mutableStateOf(0) }
        LaunchedEffect(scroll) {
            androidx.compose.runtime.snapshotFlow { scroll.value to scroll.maxValue }.collect { (v, max) ->
                if (max == Int.MAX_VALUE) return@collect   // not measured yet
                if (max != lastMax) { lastMax = max; if (stick && v < max) scroll.scrollTo(max) }
                else stick = v >= max - 24
            }
        }
        Column(Modifier.animateContentSize(SafeTween())) {
        Column(Modifier.heightIn(max = maxHeight).verticalScroll(scroll).padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Sent by another Jav (owner: a label only; the brain just gets the request).
            if (turn.from.isNotBlank()) Text(tr("From {0}", turn.from), color = Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFFF0F0F5)).padding(horizontal = 8.dp, vertical = 3.dp))
            // What the owner attached (owner: the + button).
            if (turn.attachments.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (a in turn.attachments) AttachedChip(a, Ink, Color(0xFFF0F0F5))
            }
            val steps = turn.steps
            val answerStep = if (turn.finished) steps.indexOfLast { it.say.isNotBlank() } else -1
            steps.forEachIndexed { i, step ->
                // A workflow's steps, numbered (owner: "1. …, 2. …" for every step it runs).
                if (step.label.isNotBlank()) androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(step.label, color = Color.Black, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold) }
                if (step.say.isNotBlank() && i != answerStep) androidx.compose.foundation.text.selection.SelectionContainer {
                    Text(step.say, color = Muted, fontSize = 14.sp, lineHeight = 19.sp) }
                val outcomes = step.outcomes.ifEmpty { if (i == steps.lastIndex) turn.outcomes else emptyList() }
                step.actions.forEachIndexed { j, a ->
                    // A web search opens in the browser from its chip (owner).
                    val url = if (a.action == "web.search") a.args.s("query")?.let(searchUrl) else if (a.action == "web.read") a.args.s("url") else null
                    ActionChip(a, outcomes.getOrNull(j), url)
                }
            }
            when {
                turn.finished -> {
                    val answer = turn.answer.ifBlank { if (turn.status == "error") tr("Sorry, something went wrong") + "${turn.error?.let { ": $it" } ?: "."}" else "" }
                    val all = remember(turn.id, turn.steps.size) { turn.steps.flatMap { it.outcomes } + turn.outcomes }
                    // The weather right now, drawn (owner).
                    val weather = remember(all) { all.lastOrNull { it.ok && it.action == "weather.get" }?.data?.get("weather")
                        ?.let { runCatching { jav.brain.BrainJson.decodeFromJsonElement(jav.brain.Online.WeatherNow.serializer(), it) }.getOrNull() } }
                    if (weather != null) WeatherBadge(weather)
                    // Selectable (owner: "select text from replies, on phone and on pc").
                    if (answer.isNotBlank()) androidx.compose.foundation.text.selection.SelectionContainer { TypedText(turn.id, answer) }
                    // Places on a map, with their pills (owner).
                    val found = remember(all) { all.lastOrNull { it.ok && (it.action == "places.search" || it.action == "places.info") }?.data?.get("places")
                        ?.let { runCatching { jav.brain.BrainJson.decodeFromJsonElement(jav.brain.Places.Found.serializer(), it) }.getOrNull() } }
                    if (found != null && found.places.isNotEmpty()) PlacesView(found, onPlace)
                    // Pictures the searches found, under the answer (owner).
                    val pics = remember(turn.id, turn.steps.size) {
                        (turn.steps.flatMap { it.outcomes } + turn.outcomes).filter { it.action == "web.search" }
                            .flatMap { o -> (o.data?.get("images") as? kotlinx.serialization.json.JsonArray).orEmpty() }
                            .mapNotNull { runCatching { jav.brain.BrainJson.decodeFromJsonElement(jav.brain.WebSearch.ImageHit.serializer(), it) }.getOrNull() }
                            .distinctBy { it.thumb }
                    }
                    if (pics.isNotEmpty()) PictureRow(pics)
                    // Background jobs (owner: a progress bar; shown again when asked about).
                    for (j in jobs) JobBar(j)
                    // What a generator made, shown as is (owner: "they should be in the output as well").
                    val made = remember(turn.id, turn.steps.size) {
                        (turn.steps.flatMap { it.outcomes } + turn.outcomes).filter { it.ok && it.action == "random.generate" }
                            .mapNotNull { (it.data?.get("copy") as? kotlinx.serialization.json.JsonPrimitive)?.content?.takeIf { t -> t.isNotBlank() } }
                            .distinct()
                    }
                    for (m in made) androidx.compose.foundation.text.selection.SelectionContainer {
                        val lines = m.lines()
                        Text(lines.take(50).joinToString("\n") + if (lines.size > 50) "\n… (${lines.size})" else "", color = Ink, fontSize = 14.sp, lineHeight = 20.sp,
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFF3F4F8)).padding(horizontal = 12.dp, vertical = 9.dp))
                    }
                }
                else -> ThinkingDots()
            }
            if (pills) SuggestionPills(turn.suggestions, onSuggestion, Modifier.padding(top = 2.dp))
        }
        }
    }
}

/** One background job: its name, a progress bar, how far (owner: "it will have a progress bar"). */
@Composable
private fun JobBar(j: jav.brain.BackgroundJob) {
    if (j.kind == "recording") { RecordingBar(j); return }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFF3F4F8)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(j.title, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(when (j.state) { "running" -> if (j.percent >= 0) "${j.percent} %" else tr(if (j.kind == "transcribe") "Transcribing" else "Downloading"); "done" -> tr("Done"); "cancelled" -> tr("Cancelled"); else -> tr("Failed") },
                color = if (j.state == "failed") Color(0xFFC62828) else Muted, fontSize = 13.sp)
        }
        val bar = Color(0xFF5B6CF0)
        if (j.state == "running" && j.percent < 0) androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)), color = bar, trackColor = Color(0xFFE1E3EC))
        else {
            val p by androidx.compose.animation.core.animateFloatAsState(if (j.state == "done") 1f else j.percent.coerceAtLeast(0) / 100f, SafeTween())
            androidx.compose.material3.LinearProgressIndicator({ p }, Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = if (j.state == "failed") Color(0xFFC62828) else bar, trackColor = Color(0xFFE1E3EC), drawStopIndicator = {})
        }
        val line = when (j.state) { "running" -> if (j.kind == "transcribe") tr("Transcribing") + " · " + j.device else j.detail
            "failed" -> j.error.orEmpty(); "done" -> j.path.orEmpty(); else -> "" }
        if (line.isNotBlank()) Text(line, color = Muted, fontSize = 12.sp, maxLines = 2)
    }
}

/** A voice note being recorded (owner: "a small voice record widget with a blinking red icon and a timestamp"). */
@Composable
private fun RecordingBar(j: jav.brain.BackgroundJob) {
    val live = j.state == "running"
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(live) { while (live) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(250) } }
    val secs = (((if (live) now else j.endedAt.takeIf { it > 0 } ?: now) - j.startedAt) / 1000).coerceAtLeast(0)
    val blink = androidx.compose.animation.core.rememberInfiniteTransition("rec")
    val alpha by blink.animateFloat(1f, 0.15f, androidx.compose.animation.core.infiniteRepeatable(
        androidx.compose.animation.core.tween(700), androidx.compose.animation.core.RepeatMode.Reverse), "recDot")
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFFF3F4F8)).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(12.dp).clip(androidx.compose.foundation.shape.CircleShape)
            .background(if (live) Color(0xFFE53935).copy(alpha = alpha) else Color(0xFFB0B3BE)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(j.title, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(when (j.state) { "running" -> tr("Recording") + " · " + j.device; "done" -> tr("Saved"); "cancelled" -> tr("Discarded"); else -> j.error ?: tr("Failed") },
                color = if (j.state == "failed") Color(0xFFC62828) else Muted, fontSize = 12.sp, maxLines = 1)
        }
        Text(VoiceNotes.stamp(secs * 1000, secs >= 3600), color = if (live) Color(0xFFC62828) else Muted, fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
    }
}

/** Pills under a finished answer (owner): links (found files and folders, sites) with a link icon, then short replies. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SuggestionPills(items: List<jav.brain.Suggestion>, onTap: (jav.brain.Suggestion) -> Unit, modifier: Modifier = Modifier) {
    val uri = androidx.compose.ui.platform.LocalUriHandler.current
    @Suppress("DEPRECATION") val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember(items) { mutableStateOf(false) }
    androidx.compose.foundation.layout.FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (s in items) {
            val link = s.kind != "reply"
            // Copy / Save as file (owner): what a generator made; the label is the app's (translated).
            val own = s.kind == "copy" || s.kind == "save"
            Row(Modifier.clip(RoundedCornerShape(50)).background(if (link) Color(0xFFEAF2FD) else Color(0xFFF0F1F5))
                .clickable { when (s.kind) {
                    "link" -> s.url?.let { u -> runCatching { uri.openUri(u) } }
                    "copy" -> (s.args?.get("text") as? kotlinx.serialization.json.JsonPrimitive)?.content?.let {
                        clip.setText(androidx.compose.ui.text.AnnotatedString(it)); copied = true }
                    else -> onTap(s)
                } }
                .padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                if (link) { Icon(when (s.kind) { "copy" -> CopyIcon; "save" -> SaveIcon; "navigate" -> Icons.Filled.LocationOn; else -> OpenInBrowser }, null, tint = Color(0xFF2F80ED),
                    modifier = Modifier.size(15.dp)); Spacer(Modifier.width(6.dp)) }
                Text(if (s.kind == "copy" && copied) tr("Copied") else if (own) tr(s.text) else s.text, color = if (link) Color(0xFF1F5FBF) else Ink, fontSize = 14.sp, maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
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
        if (outcome == null) { Spacer(Modifier.width(6.dp)); Text(tr("…"), color = Muted, fontSize = 13.sp) }
        else if (!failed) { Spacer(Modifier.width(6.dp)); Icon(Icons.Filled.Check, null, tint = Color(0xFF19A66B), modifier = Modifier.size(14.dp)) }
        if (link != null) { Spacer(Modifier.width(10.dp)); Icon(OpenInBrowser, tr("Open in the browser"), tint = Color(0xFF2F80ED), modifier = Modifier.size(16.dp)) }
    }
}

/** Material's "content copy" and "save" (only the core icons are bundled). */
private val CopyIcon: ImageVector = ImageVector.Builder("ContentCopy", 24.dp, 24.dp, 24f, 24f).addPath(
    androidx.compose.ui.graphics.vector.addPathNodes("M16 1H4c-1.1 0-2 .9-2 2v14h2V3h12V1zm3 4H8c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h11c1.1 0 2-.9 2-2V7c0-1.1-.9-2-2-2zm0 16H8V7h11v14z"),
    fill = androidx.compose.ui.graphics.SolidColor(Color.Black)).build()
private val SaveIcon: ImageVector = ImageVector.Builder("Save", 24.dp, 24.dp, 24f, 24f).addPath(
    androidx.compose.ui.graphics.vector.addPathNodes("M17 3H5c-1.11 0-2 .9-2 2v14c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2V7l-4-4zm-5 16c-1.66 0-3-1.34-3-3s1.34-3 3-3 3 1.34 3 3-1.34 3-3 3zm3-10H5V5h10v4z"),
    fill = androidx.compose.ui.graphics.SolidColor(Color.Black)).build()

/** Material's "open in new" (only the core icons are bundled). */
internal val OpenInBrowser: ImageVector = ImageVector.Builder("OpenInNew", 24.dp, 24.dp, 24f, 24f).addPath(
    androidx.compose.ui.graphics.vector.addPathNodes("M19 19H5V5h7V3H5c-1.11 0-2 .9-2 2v14c0 1.1.89 2 2 2h14c1.1 0 2-.9 2-2v-7h-2v7zM14 3v2h3.59l-9.83 9.83 1.41 1.41L19 6.41V10h2V3h-7z"),
    fill = androidx.compose.ui.graphics.SolidColor(Color.Black)).build()

private fun iconFor(action: String): ImageVector = when {
    action.contains("call") -> Icons.Filled.Call
    action.contains("message") || action.contains("sms") || action.startsWith("email.") -> Icons.Filled.Email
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
        "android-call.dial" -> tr("Call {0}", g.s("to") ?: g.s("number") ?: "")
        "android-message.send" -> tr("Message {0}", g.s("to") ?: "")
        "contacts.viewcontacts" -> tr("Looked up {0}", g.s("search")?.takeIf { it.isNotBlank() } ?: tr("contacts"))
        "contacts.createcontact" -> tr("Added contact {0}", g.s("name") ?: "")
        "contacts.editcontact" -> tr("Changed contact {0}", g.s("contact") ?: "")
        "contacts.deletecontact" -> tr("Deleted contact {0}", g.s("contact") ?: "")
        "email.viewemails" -> tr("Checked email")
        "email.read" -> tr("Read an email")
        "email.send" -> tr("Email to {0}", g.s("to") ?: "")
        "email.reply" -> tr("Replied to an email")
        "email.markallasread" -> tr("Marked emails read")
        "email.archive" -> tr("Archived an email")
        "message.viewchats" -> tr("Checked chats")
        "message.readchat" -> tr("Read {0}", g.s("chat") ?: tr("a chat"))
        "message.send" -> tr("Message {0}", g.s("chat") ?: "")
        "message.markallasread" -> tr("Marked chats read")
        "launch.app" -> tr("Open {0}", g.s("name") ?: g.s("package") ?: tr("app"))
        "launch.open", "browser.open" -> tr("Open {0}", g.s("url") ?: g.s("path") ?: "").trim()
        "web.search" -> tr("Searched \"{0}\"", g.s("query") ?: "")
        "web.read" -> tr("Read {0}", g.s("url")?.substringAfter("://")?.substringBefore("/") ?: tr("a page"))
        "screen.look" -> tr("Looked at the screen") + (g.s("device")?.let { " · $it" } ?: "")
        "launch.close", "window.close" -> tr("Close {0}", g.s("name") ?: g.s("package") ?: g.s("title") ?: "").trim()
        "media.key" -> when (g.s("key")) { "next" -> tr("Next track"); "previous" -> tr("Previous track"); "play_pause", "playpause" -> tr("Play / pause")
            "play" -> tr("Play"); "pause" -> tr("Pause"); "stop" -> tr("Stop"); else -> tr("Media {0}", g.s("key") ?: "") }
        "media.volume" -> tr("Volume {0}", g.s("level") ?: g.s("delta") ?: g.s("percent") ?: "").trim()
        "media.info" -> tr("Checked what's playing")
        "info.get" -> tr("Checked the device")
        "knowledge.remember" -> tr("Remembered: {0}", g.s("fact") ?: "")
        "knowledge.forget" -> tr("Forgot: {0}", g.s("fact") ?: "")
        "ai.tell" -> tr("Told {0}", a.device)
        "conversation.reset" -> tr("Started over")
        "torch.set" -> if (g.s("on") == "false") tr("Torch off") else tr("Torch on")
        "notify.show" -> tr("Notification")
        "clipboard.set" -> tr("Copied to clipboard")
        "clipboard.get" -> tr("Read the clipboard")
        "lock.screen" -> tr("Locked the screen")
        else -> a.action.substringAfter('.').replace('_', ' ').replaceFirstChar { it.uppercase() }
    }
    val on = a.device.takeIf { a.action != "ai.tell" && !a.action.startsWith("knowledge.") && a.action != "conversation.reset" && it.isNotBlank() }
    return if (on != null) "$what · $on" else what
}

/** The small text box with a send arrow, for when you'd rather type. */
@Composable
fun InputBar(javy: Javy, onDark: Boolean, modifier: Modifier = Modifier, floating: Boolean = false,
             typeElsewhere: ((androidx.compose.ui.geometry.Rect) -> Unit)? = null, autoFocus: Boolean = false, onSent: () -> Unit = {},
             plus: (@Composable () -> Unit)? = null) {
    // Kept in Javy (owner: closing the PC's typing box lost what was typed); cleared once sent.
    val text by javy.draft.collectAsState()
    val bg = if (floating) Color.White else if (onDark) Color.White.copy(alpha = 0.1f) else Color(0xFFF0F0F5)
    val fg = if (onDark && !floating) Color.White else Ink
    val shape = RoundedCornerShape(if (floating) 14.dp else 26.dp)
    val attached by javy.attachments.collectAsState()
    val canSend = text.isNotBlank() || attached.isNotEmpty()
    fun send() { if (canSend) { javy.send(text); javy.draft.value = ""; onSent() } }
    var bounds by remember { mutableStateOf(androidx.compose.ui.geometry.Rect.Zero) }
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    if (autoFocus) LaunchedEffect(Unit) { delay(60); runCatching { focus.requestFocus() } }
    Row(modifier.onGloballyPositioned { bounds = it.boundsInWindow() }
        .fillMaxWidth().widthIn(max = 560.dp).padding(horizontal = 16.dp)
        .then(if (floating) Modifier.shadow(8.dp, shape, ambientColor = Color.Black.copy(alpha = 0.3f)) else Modifier).clip(shape).background(bg)
        // Only the box itself, and no button flash (owner).
        .then(if (typeElsewhere != null) Modifier.clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) { typeElsewhere(bounds) } else Modifier)
        .padding(start = if (plus != null) 6.dp else 18.dp, end = 6.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        if (plus != null) { plus(); Spacer(Modifier.width(8.dp)) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text(tr("Type…"), color = fg.copy(alpha = 0.45f), fontSize = 16.sp)
            else if (typeElsewhere != null) Text(text, color = fg, fontSize = 16.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (typeElsewhere == null) DisposableEffect(Unit) { onDispose { javy.typing.value = false } }
            if (typeElsewhere == null) BasicTextField(text, { javy.draft.value = it; javy.lastTyped.value = System.currentTimeMillis() }, singleLine = true, textStyle = TextStyle(color = fg, fontSize = 16.sp),
                cursorBrush = SolidColor(fg), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { send() }), modifier = Modifier.fillMaxWidth().focusRequester(focus)
                    .onFocusChanged { javy.typing.value = it.isFocused })
        }
        val accent = javy.settings.collectAsState().value.themeColor.asColor()
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (!canSend) fg.copy(alpha = 0.12f) else accent)
            .clickable(enabled = canSend) { send() }, contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.Send, "Send", tint = if (!canSend) fg.copy(alpha = 0.4f) else Color.White, modifier = Modifier.size(20.dp))
        }
    }
}
