package jav.javy

import androidx.compose.runtime.Composable
import jav.brain.BrainConfig
import jav.brain.BrainEvent
import jav.brain.Supervisor
import jav.brain.Turn
import jav.dcm.DcmEngine
import jav.va.EngineSnapshot
import jav.va.VaConfig
import jav.va.VaState
import jav.va.VoiceActivationEngine
import jav.vpu.VpuConfig
import jav.vpu.VpuEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What differs between the phone and the PC. */
interface JavyPlatform {
    /** "android" | "desktop" */
    val kind: String
    /** A slow device (owner: fast simple tasks on by default there, as on phones). */
    val lowEnd: Boolean get() = Runtime.getRuntime().availableProcessors() <= 4
    /** The brain's processor choices (Settings dropdown). */
    val processors: List<String>
    fun saveSettings(s: JavySettings)
    fun saveVa(c: VaConfig)
    fun saveVpu(c: VpuConfig)
    fun saveOutput(c: jav.output.OutputConfig) {}
    /** The speech models on this device (VpuConfig.model values); empty = no choice. */
    val speechModels: List<String> get() = emptyList()
    /** Where speech recognition may run ("auto", "npu", "cpu"); empty = no choice (the PC). */
    val vpuProcessors: List<String> get() = emptyList()
    /** The app's language changed in Settings (Android: also Android's own per-app language). "" = the system's. */
    fun setAppLanguage(code: String) {}
    /** Reloads speech recognition with its saved config (the processor changed). */
    fun restartVpu() {}
    /** Persists the brain's config. [restart]: the model or the proxy changed, so the brain is reloaded. */
    fun saveBrain(c: BrainConfig, restart: Boolean)
    /** Tries to make an unavailable capability available (asks for its permission, Shizuku, …). False = nothing to do. */
    fun fixCapability(id: String, reason: String?): Boolean = false
    /** The brain's model folder (Models page: download, delete, pick). Null = no local models here. */
    val models: jav.brain.ModelStore? get() = null
    /** Plays one of [Chime.sounds]. */
    fun playChime(id: String)
    /** Is this Jav linked to the proxy as a device ("ai")? Null = no proxy. */
    val brainLinked: StateFlow<Boolean?>
    /**
     * Pairs this Jav and this device's device control with the proxy at [url], using [password] once (owner: it isn't
     * stored). Null = done, else what went wrong.
     */
    suspend fun pairProxy(url: String, fingerprint: String, password: String): String? = "not supported here"
    /** Platform rows at the end of Settings (phone: default assistant, Shizuku). */
    @Composable fun ExtraSettings() {}
    /** More for one capability, under its row in "Allowed on this device" (phone: Tasks.org's default list). */
    @Composable fun CapabilityExtra(id: String) {}
    /** A file the owner picks (PC: a file dialog, phone: Android's picker), its text; null = cancelled / not here. */
    suspend fun pickTextFile(): String? = null
    /** A save-as dialog for [text] (the Save as file pill, owner); false when cancelled or not possible. */
    suspend fun saveTextFile(name: String, text: String): Boolean = false
    /** "Jav, open settings" (the brain's app.settings): the PC opens its settings window, the phone the Settings page. */
    fun openSettings() {}
    /** "Jav, close yourself" (the brain's app.quit): Javy shuts down after a moment (so the answer shows). */
    fun quit() {}
    /** Jav woke up (wake word, button, tap). The phone opens its assistant overlay ([JavySettings.openOnWake]). */
    fun onWake() {}
    /** Voice notes (owner): the home folder paths are inside, and the default folder (PC ~/Documents/Voice Notes, phone Recordings/Voice Notes). */
    val home: java.io.File get() = java.io.File(System.getProperty("user.home"))
    val voiceNotesDir: java.io.File get() = java.io.File(home, "Documents/Voice Notes")
    /** Audio that isn't plain WAV (mp3, m4a, ogg…) → 16 kHz mono; null = can't on this device. */
    fun decodeAudio(f: java.io.File): FloatArray? = null
    /** A finished voice note (16 kHz mono WAV) → a smaller file beside it (owner: "m4a or at least mp3"); null = keep the WAV. */
    fun encodeAudio(wav: java.io.File): java.io.File? = null
    /** The recording / transcription notifications. */
    val voiceNotices: VoiceNoteNotices? get() = null
    /** This app's version (shown at the bottom of Settings, owner). */
    val version: String get() = ""
    /** A file for the + button (owner): [kind] = "file" | "media" (photos and videos) | "audio"; null = cancelled. The
     *  phone copies it into Javy's own folder (the brain reads it there). */
    suspend fun pickAttachment(kind: String): jav.brain.Attachment? = null
    /** A photo taken now (owner: "a camera option, so you take a photo"): phone = the camera app, PC = the webcam. */
    suspend fun takePhoto(): jav.brain.Attachment? = null
    /** Whether [takePhoto] can work here (the PC: a webcam and ffmpeg). */
    val hasCamera: Boolean get() = false
    /** "Navigate to …" (owner: "in your default map app"): phone geo:, PC OpenStreetMap's directions in the browser. */
    fun navigate(lat: Double, lon: Double, name: String) {}
    /** Opens a web page (OpenStreetMap's sign-in). */
    fun openUrl(url: String) {}
    /** A short system hint (Android's toast); none on the PC. */
    fun toast(text: String) {}
}

/** The blob's mood. */
enum class Phase { OFF, IDLE, LISTENING, THINKING }

/**
 * The bundled modules seen as one assistant: voice activation (mic, wake word), the VPU (speech to text), the brain
 * and device control. They still talk to each other over their localhost sockets, exactly as the separate apps do;
 * this class only reads their state for the UI and sends what the owner types or toggles.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class Javy(
    initial: JavySettings,
    val platform: JavyPlatform,
    val va: StateFlow<VoiceActivationEngine?>,
    val vpu: StateFlow<VpuEngine?>,
    val brain: StateFlow<Supervisor?>,
    val dcm: StateFlow<DcmEngine?>,
    /** Jav's voice (Jav-Output). */
    val output: StateFlow<jav.output.OutputEngine?> = kotlinx.coroutines.flow.MutableStateFlow(null),
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _settings = MutableStateFlow(initial).also { Chime.gain = initial.chimeVolume }
    val settings: StateFlow<JavySettings> = _settings.asStateFlow()

    val vaSnapshot: StateFlow<EngineSnapshot> = va.flatMapLatest { it?.snapshot ?: flowOf(EngineSnapshot()) }
        .stateIn(scope, SharingStarted.Eagerly, EngineSnapshot())
    val turns: StateFlow<List<Turn>> = brain.flatMapLatest { it?.turns ?: flowOf(emptyList()) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())
    /** Downloads and other background jobs Jav started (their progress bars). */
    val jobs: StateFlow<List<jav.brain.BackgroundJob>> = brain.flatMapLatest { it?.jobs ?: flowOf(emptyList()) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())
    /** A workflows server is linked to the proxy right now. */
    val workflowsOnline: StateFlow<Boolean> = brain.flatMapLatest { it?.devices ?: flowOf(emptyList()) }
        .map { l -> l.any { "workflows" in it.capabilities && it.connected } }.stateIn(scope, SharingStarted.Eagerly, false)
    /** The Workflows tab / row shows (owner: hidden when the server isn't there AND nothing is cached). */
    val workflowsShown: StateFlow<Boolean> = combine(workflowsOnline, settings) { on, s -> on || s.workflowCache.isNotEmpty() }
        .stateIn(scope, SharingStarted.Eagerly, initial.workflowCache.isNotEmpty())
    private val _reactivated = MutableStateFlow(0L)
    /** A background job ended and Jav spoke up on its own (owner: "Jav will re-activate"): the PC popup shows again. */
    val reactivated: StateFlow<Long> = _reactivated.asStateFlow()
    val live: StateFlow<BrainEvent?> = brain.flatMapLatest { it?.live ?: flowOf(null) }
        .stateIn(scope, SharingStarted.Eagerly, null)
    private val brainState: StateFlow<String> = brain.flatMapLatest { it?.state ?: flowOf("starting") }
        .stateIn(scope, SharingStarted.Eagerly, "starting")

    /** Mic level 0..1 (≈ −60 dB → 0, −10 dB → 1). */
    val level: StateFlow<Float> = vaSnapshot.map { ((it.levelDb + 60f) / 50f).coerceIn(0f, 1f) }
        .stateIn(scope, SharingStarted.Eagerly, 0f)

    private val _quietUntil = MutableStateFlow(0L)
    /** "Be quiet for 2 minutes": listening is paused until then (epoch ms), 0 = not paused. The setting stays on. */
    val quietUntil: StateFlow<Long> = _quietUntil.asStateFlow()
    private var quietJob: kotlinx.coroutines.Job? = null
    /** Listening by wake word right now: the setting is on and not paused. */
    private val listensNow get() = settings.value.listening && _quietUntil.value == 0L

    val phase: StateFlow<Phase> = combine(vaSnapshot, brainState, settings, _quietUntil) { s, b, set, quiet ->
        when {
            b == "thinking" || b == "acting" || b == "waiting" -> Phase.THINKING
            s.state != VaState.LISTENING -> Phase.LISTENING
            !set.listening || quiet > 0 || !s.running -> Phase.OFF
            else -> Phase.IDLE
        }
    }.stateIn(scope, SharingStarted.Eagerly, Phase.IDLE)

    private val _wokeAt = MutableStateFlow(0L)
    /** When Jav last woke up: what was said and answered before that isn't shown any more (owner's call). */
    val wokeAt: StateFlow<Long> = _wokeAt.asStateFlow()

    /** The assistant button / a tap on the blob opened a session while "listening" is off: stop again after it. */
    @Volatile private var listenOnce = false

    /** Voice notes and transcriptions (owner), reached by the brain through this device's `voice` capability. */
    val voiceNotes = VoiceNotes(platform.home, { platform.voiceNotesDir }, { va.value }, { vpu.value }, platform::decodeAudio, platform::encodeAudio)
        .also { it.notices = platform.voiceNotices; VoiceNotesHub.notes = it }
        .also { scope.launch { kotlinx.coroutines.delay(500); runCatching { dcm.value?.capabilitiesChanged() } } }   // voice notes are ready: announced

    init {
        Support.start(this)
        // The app's words: the phone's pick, the PC's system language; English where there's no translation.
        Strings.use(if (platform.kind == "android") initial.uiLanguage else "")
        scope.launch { settings.collect { Strings.use(if (platform.kind == "android") it.uiLanguage else "") } }
        // Every wake (wake word or the assistant button): the chime, and the last request leaves the screen.
        scope.launch {
            var seen = -1
            vaSnapshot.collect { s ->
                if (seen >= 0 && s.wakeCount > seen) { _wokeAt.value = System.currentTimeMillis(); runCatching { platform.onWake() } }
                if (seen >= 0 && s.wakeCount > seen && settings.value.chime) runCatching { platform.playChime(settings.value.wakeSound) }
                seen = s.wakeCount
            }
        }
        // Music while Jav talks (owner: "it does not pause media and it does not lower media volume"; "it's hearing me a lot harder
        // when I have music"): held from the wake through listening, thinking and the answer, not only while the voice plays.
        scope.launch {
            combine(vaSnapshot.map { it.state != jav.va.VaState.LISTENING }, brainState, output) { open, b, o ->
                Triple(open, b == "thinking" || b == "acting" || b == "waiting", o)
            }.distinctUntilChanged().collectLatest { (open, busy, o) ->
                if (open || busy) o?.hold(true)
                else { kotlinx.coroutines.delay(1_500); o?.hold(false) }   // a pause between listening and the answer isn't a gap
            }
        }
        // The device list is only refreshed while the brain works: look now and then (the Workflows tab follows the server).
        scope.launch { while (true) { runCatching { brain.value?.refreshDevices(force = false) }; kotlinx.coroutines.delay(30_000) } }
        // A background job's own turn (a download finished): Jav comes back on screen, as on a wake (no chime, no listening).
        scope.launch {
            var seen = -1L
            turns.collect { l ->
                val newest = l.maxOfOrNull { it.id } ?: 0L
                if (seen >= 0) l.filter { it.id > seen && (it.source == "job" || it.source == "schedule" || it.source == "recap") }.maxByOrNull { it.id }?.let {
                    _reactivated.value = System.currentTimeMillis(); runCatching { platform.onWake() }
                }
                seen = maxOf(seen, newest)
            }
        }
        // The brain can open this app's settings ("Jav, open your settings").
        // Email / chat sends: a Send / Don't send popup with the whole draft (owner: always confirmed on the client side).
        // Attachments are read here (the phone keeps them in Javy's own folder, which device control can't reach), and
        // adding a place to OpenStreetMap waits for the owner's edits (OsmConfirm).
        scope.launch { brain.collect { b -> b?.readLocal = { path -> java.io.File(path).takeIf { it.isFile && it.length() < 25_000_000 }?.readBytes() }
            b?.confirmOsm = { draft -> OsmConfirm.ask(draft) }
            // Fast simple tasks (owner): on by default on phones and low-end devices, off elsewhere.
            b?.fastDefault = platform.kind == "android" || platform.lowEnd; b?.fastEverywhere = true } }
        // OpenStreetMap sign-in finished (in the browser, back through the brain's /osm): keep the token.
        scope.launch { brain.collectLatest { b -> b?.osm?.signedIn?.collect { t -> saveBrain(b.config.copy(osmToken = t), restart = false) } } }
        scope.launch { brain.collect { b -> b?.confirmSend = { action, text ->
            ActionConfirm.ask(jav.dcm.ConfirmRequest(action, kotlinx.serialization.json.JsonObject(emptyMap()), text, "Jav", timeoutMs = 120_000))
        } } }
        scope.launch { brain.collect { it?.appActions = mapOf(
            "app.settings" to { _ -> platform.openSettings() },
            "app.quit" to { _ -> platform.quit() },
            // "Mute yourself" (owner): listening off, the same as the pill / tray / tile; no timer.
            "app.mute" to { _ -> setListening(false) },
            // "Be quiet for 5 minutes" (owner): no wake word for that long. Up to a day, 2 minutes if not said.
            "app.quiet" to { args ->
                val min = args["minutes"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull() } ?: 2.0
                quietFor((min.coerceIn(0.25, 1440.0) * 60_000).toLong())
            },
            // The quiet timer ended early (owner: "you should be able to unmute" the Javs silenced from another one).
            "app.unquiet" to { _ -> if (_quietUntil.value == 0L) throw IllegalStateException("it wasn't silenced"); endQuiet() },
        ) } }
        // "Listening" off: stop the engine as soon as it exists (the mic is released).
        scope.launch { va.collect { e -> if (e != null && !listensNow) e.stop() } }
        // A one-off session ended: back to not listening.
        scope.launch {
            var sawSession = false
            vaSnapshot.collect { s ->
                // Safety net: idle, not a one-off, listening off → no mic, whatever started it.
                if (!listenOnce) { sawSession = false; if (s.running && s.state == VaState.LISTENING && !listensNow) va.value?.stop(); return@collect }
                if (s.state != VaState.LISTENING) sawSession = true
                else if (sawSession) {
                    listenOnce = false; sawSession = false
                    if (!listensNow) va.value?.stop()
                }
            }
        }
    }

    /** What's typed in the type box and not sent yet: kept when the box closes. */
    val draft = MutableStateFlow("")
    /** The type box has the keyboard: Jav's screens don't close by themselves meanwhile (owner). */
    val typing = MutableStateFlow(false)
    /** When a key was last typed in the type box (owner: the overlay went away while typing in it). */
    val lastTyped = MutableStateFlow(0L)

    /** Jav is listening, thinking, answering or speaking: what a second press of the Talk shortcut cancels. */
    val busy: Boolean get() = phase.value == Phase.LISTENING || phase.value == Phase.THINKING ||
        turns.value.shown().firstOrNull()?.let { !it.finished } == true || output.value?.speaking?.value == true

    /** The owner closed Jav: stop listening, and stop the request being worked on (owner's call). */
    fun cancel() {
        brain.value?.cancel()
        listenOnce = false
        // Opened while not listening (assistant gesture, a tap) and closed by hand: the mic stops again (owner: "Not
        // listening" and still woke on the wake word; this left the engine running).
        scope.launch { va.value?.end(); if (!listensNow) va.value?.stop() }
        scope.launch { output.value?.stop() }
    }

    /**
     * The overlay went away without a cancel (owner): Jav stops listening for this conversation (it doesn't continue
     * unless woken again by the wake word or a tap), and the request being worked on finishes its actions. [speak] = the
     * orbs were swiped away to let Jav finish talking; otherwise (the overlay left the screen) it says nothing more.
     */
    /** "Done talking" (a tap on the orbs while the owner talks): what was heard so far is the request, sent now. */
    fun doneTalking() { scope.launch { va.value?.doneTalking() } }

    fun detach(speak: Boolean) {
        brain.value?.detach(speak)
        listenOnce = false
        scope.launch { va.value?.end(); if (!listensNow) va.value?.stop() }
        if (!speak) scope.launch { output.value?.stop() }
    }

    /**
     * Frees the brain's model and speech recognition now (owner: "unload now", Settings and the PC tray); the wake word
     * keeps listening and the next request loads them again. What was freed, or why not.
     */
    suspend fun unloadNow(): String {
        val llm = (brain.value?.llm as? jav.brain.IdleLlm)
        val stt = (vpu.value?.stt as? jav.vpu.IdleSpeechToText)
        val a = llm?.unloadNow(); val b = stt?.unloadNow()
        return when {
            a == false || b == false -> "Busy right now: try again when Jav is done"
            a == null && b == null -> "Nothing to free"
            else -> "Freed: the next request loads it again"
        }
    }

    fun updateSettings(f: (JavySettings) -> JavySettings) {
        _settings.update(f)
        Chime.gain = _settings.value.chimeVolume
        platform.saveSettings(_settings.value)
    }

    private val _configTick = MutableStateFlow(0)
    /** Bumped when the brain's config was saved (it's a plain field on the brain, not a flow). */
    val configTick: StateFlow<Int> = _configTick.asStateFlow()

    fun saveBrain(c: BrainConfig, restart: Boolean) {
        platform.saveBrain(c, restart)
        _configTick.update { it + 1 }
    }

    /** Stops listening for [ms], then listens again (if the setting is still on). */
    fun quietFor(ms: Long) {
        quietJob?.cancel()
        _quietUntil.value = System.currentTimeMillis() + ms
        listenOnce = false
        scope.launch { va.value?.stop() }
        quietJob = scope.launch { kotlinx.coroutines.delay(ms); endQuiet() }
    }

    /** Ends a quiet pause early (or on time). */
    fun endQuiet() {
        quietJob?.cancel(); quietJob = null
        if (_quietUntil.value == 0L) return
        _quietUntil.value = 0L
        if (settings.value.listening) va.value?.let { e -> scope.launch { if (!e.isRunning) e.start() } }
    }

    /** The tray / tile / notification switch: ends a quiet pause, else flips listening. */
    fun toggleListening() { if (_quietUntil.value != 0L) endQuiet() else setListening(!settings.value.listening) }

    fun setListening(on: Boolean) {
        if (_quietUntil.value != 0L) { quietJob?.cancel(); quietJob = null; _quietUntil.value = 0L }
        updateSettings { it.copy(listening = on) }
        val e = va.value ?: return
        if (on) e.start() else scope.launch { e.stop() }
    }

    /** Opens a session (assistant button, tap on the blob): Jav listens now, no wake word needed. */
    fun wake() {
        val e = va.value ?: return
        // Tapped to talk while Jav still speaks (owner): its voice stops, the owner talks.
        brain.value?.stopSpeaking()
        scope.launch { output.value?.stop() }
        scope.launch {
            if (!e.isRunning) { listenOnce = true; e.start() }
            e.manualWake()
        }
    }

    /** Typed input: the same as saying it to Jav. What the + button attached goes with it. */
    fun send(text: String) {
        val t = text.trim()
        val att = attachments.value
        if (t.isEmpty() && att.isEmpty()) return
        attachments.value = emptyList()
        typeBoxTemp.value = false
        brain.value?.input(t, att)
    }

    /** Attached with the + button, sent with the next typed words (owner). */
    val attachments = MutableStateFlow<List<jav.brain.Attachment>>(emptyList())
    /** The + button's "Text" with the type box switched off: it shows until something is sent (owner). */
    val typeBoxTemp = MutableStateFlow(false)
    /** The + menu is open (shared: the PC's typing window has a + too, its choices show in the popup). */
    val attachOpen = MutableStateFlow(false)
    /** The + button's choices that are possible on this device right now. */
    fun canAttach(kind: String): Boolean = when (kind) {
        "camera" -> platform.hasCamera
        "screenshot" -> dcm.value?.capabilityInfo()?.any { it.id == "screenshot" && it.available } == true
        "location" -> dcm.value?.capabilityInfo()?.any { it.id == "location" && it.available } == true
        else -> true
    }

    /** The + button (owner: files, photos and videos, camera, screenshot, audio, location). Null = nothing attached. */
    suspend fun attach(kind: String): jav.brain.Attachment? {
        val here = brain.value?.config?.deviceId.orEmpty()
        val a = runCatching { when (kind) {
            "camera" -> platform.takePhoto()
            "screenshot" -> dcm.value?.run("screenshot.save", kotlinx.serialization.json.JsonObject(emptyMap()))?.let { r ->
                val path = (r["path"] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@let null
                jav.brain.Attachment(path.substringAfterLast('/'), path, "screenshot") }
            "location" -> dcm.value?.run("location.get", kotlinx.serialization.json.JsonObject(emptyMap()))?.let { r ->
                fun d(k: String) = (r[k] as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
                val lat = d("lat") ?: return@let null; val lon = d("lon") ?: return@let null
                jav.brain.Attachment(tr("My location"), kind = "location", lat = lat, lon = lon) }
            else -> platform.pickAttachment(kind)
        } }.getOrNull() ?: return null
        val withDevice = a.copy(device = a.device.ifBlank { here })
        attachments.value = attachments.value + withDevice
        return withDevice
    }

    /**
     * A suggestion pill tapped (owner): a reply is sent as if typed; an "action" one (open a found file or folder) runs on
     * its device through the brain. Links open in the UI (the browser).
     */
    fun useSuggestion(s: jav.brain.Suggestion) {
        when (s.kind) {
            "reply" -> send(s.text)
            "navigate" -> {
                fun d(k: String) = (s.args?.get(k) as? kotlinx.serialization.json.JsonPrimitive)?.content?.toDoubleOrNull()
                val lat = d("lat"); val lon = d("lon")
                if (lat != null && lon != null) platform.navigate(lat, lon, (s.args?.get("name") as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty())
            }
            "action" -> scope.launch { runCatching { brain.value?.runSuggestion(s) } }
            "save" -> scope.launch {
                val text = (s.args?.get("text") as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@launch
                val name = (s.args?.get("name") as? kotlinx.serialization.json.JsonPrimitive)?.content ?: "jav.txt"
                runCatching { platform.saveTextFile(name, text) }
            }
        }
    }

    fun close() { scope.coroutineContext[kotlinx.coroutines.Job]?.cancel() }
}

/** The turns worth showing (the ones Jav answered or is working on). */
fun List<Turn>.shown(): List<Turn> = filter { it.status != "not for me" && !it.status.startsWith("dropped") }

val Turn.finished: Boolean get() = status == "done" || status == "error" || status == "not for me" || status.startsWith("dropped")

/** What Jav said last in this turn (its answer when finished). */
val Turn.answer: String get() = steps.lastOrNull { it.say.isNotBlank() }?.say ?: decision?.say.orEmpty()
