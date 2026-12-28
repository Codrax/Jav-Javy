package jav.javy.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import jav.brain.BrainConfig
import jav.brain.loadsLocally
import jav.brain.BrainJson
import jav.brain.BrainRuntime
import jav.brain.LocalLlm
import jav.brain.OpenAiLlm
import jav.brain.Supervisor
import jav.brain.upgraded
import jav.brain.withContext
import jav.dcm.DcmConfigFile
import jav.dcm.DcmEngine
import jav.dcm.desktop.desktopCapabilities
import jav.dcm.desktop.isElevated
import jav.dcm.desktop.isWindows
import jav.javy.Chime
import jav.javy.Javy
import jav.javy.JavyApp
import jav.javy.JavyJson
import jav.javy.JavyPanel
import jav.javy.InputBar
import jav.javy.JavyPlatform
import jav.javy.JavySettings
import jav.javy.Phase
import jav.javy.finished
import jav.javy.shown
import jav.link.TlsIdentity
import jav.va.ModelLoader
import jav.va.VaConfig
import jav.va.VaJson
import jav.va.VoiceActivationEngine
import jav.va.desktop.JavaSoundAudioSource
import jav.va.upgraded
import jav.vpu.MissingSpeechToText
import jav.vpu.VpuConfig
import jav.vpu.modelFile
import jav.javy.tr
import jav.vpu.VpuEngine
import jav.vpu.VpuJson
import jav.vpu.VpuServer
import jav.vpu.upgraded
import jav.vpu.WhisperSpeechToText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import java.awt.GraphicsEnvironment
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import java.net.InetAddress
import java.time.LocalTime
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlin.system.exitProcess

private const val USAGE = """
Javy: Jav's voice activation, speech recognition, brain and device control in one app.

  --jav <dir>          the folder with the module repos (models are read from there; default: ..)
  --config-dir <dir>   Javy's settings (default: ~/.config/javy; device control in its dcm/ folder; the brain's link identity in ~/.config/jav-brain)
  --mic <name>         capture device (substring)
  --settings           open the settings window (otherwise: only the tray icon and the overlay)
  --wake               start listening (as if the wake word was heard)
  --type               open the type box
  --say <text>         type something to Jav
  --quit               close the running Javy

Only one Javy runs: starting it again hands these options to the running one (no option = start listening, as --wake).
  --no-dcm             don't run device control here (e.g. the standalone one is running)
"""

private val pretty = Json { prettyPrint = true; encodeDefaults = true; ignoreUnknownKeys = true }

/** Loads [file], or the first [seeds] that exists (the standalone module's config, on first start), or null. */
private fun <T> load(file: File, ser: KSerializer<T>, json: Json, vararg seeds: File): T? =
    (listOf(file) + seeds).firstOrNull { it.isFile }?.let { f -> runCatching { json.decodeFromString(ser, f.readText()) }.getOrNull() }

private fun <T> save(file: File, ser: KSerializer<T>, value: T) { file.parentFile.mkdirs(); file.writeText(pretty.encodeToString(ser, value)) }

private fun log(module: String, level: String, msg: String) = println("${LocalTime.now().toString().take(12)} ${level.padEnd(5)} [$module] $msg")

fun main(args: Array<String>) {
    val opts = parseArgs(args)
    if ("help" in opts) { println(USAGE.trimIndent()); return }
    opts["icons"]?.let { writeAndroidIcons(File(it)); return }
    opts["icon"]?.let { javax.imageio.ImageIO.write(blobImage(true, 512), "png", File(it)); return }   // the desktop entry's icon
    if ("render-png" !in opts && !SingleInstance.claim(args)) { println("Javy is already running: passed it on."); return }
    if ("render-png" !in opts) LastInput.start()   // for the wake referee: the device in use wins
    if ("quit" in opts) { println("Javy isn't running."); return }
    // Installed (owner: ~/.local/share/javy/app, scripts/install-linux.sh): <install>/data holds Jav-*/models like the repos
    // do, beside the app (<install>/lib/app/resources = the resources folder), so updating the app keeps the models.
    // `run` also gets a resources folder, without a data folder next to it: then the repos are used.
    val installed = System.getProperty("compose.application.resources.dir")?.let { File(it, "../../../data").canonicalFile }
        ?.takeIf { File(it, "Jav-VPU/models").isDirectory }
    val root = (opts["jav"]?.let(::File) ?: installed ?: File("..")).canonicalFile
    val xdg = File(System.getenv("XDG_CONFIG_HOME")?.ifBlank { null } ?: (System.getProperty("user.home") + "/.config"))
    val conf = File(opts["config-dir"] ?: File(xdg, "javy").path).apply { mkdirs() }
    val host = runCatching { InetAddress.getLocalHost().hostName }.getOrDefault("desktop")
    val scope = CoroutineScope(Dispatchers.Default)

    // ---- voice activation: the mic and the wake word
    val vaFile = File(conf, "va.json")
    var vaCfg = (load(vaFile, VaConfig.serializer(), VaJson, File(root, "Jav-VPU-VoiceActivation/va-config.json")) ?: VaConfig()).upgraded()
    if (vaCfg.deviceId.isBlank()) vaCfg = vaCfg.copy(deviceId = host)
    val vaModels = File(root, "Jav-VPU-VoiceActivation/models")
    val vaStartup = mutableListOf<String>()
    val loader = ModelLoader(read = { File(vaModels, it).takeIf(File::isFile)?.readBytes() }, list = { File(vaModels, it).list()?.toList() ?: emptyList() }, log = { vaStartup += it })
    val va = VoiceActivationEngine(vaCfg, JavaSoundAudioSource(opts["mic"]), loader.wakeWordDetector(), loader.vad(), Dispatchers.IO, System::currentTimeMillis)
    vaStartup.forEach { va.log(jav.va.LogLevel.WARN, it) }
    scope.launch { va.logEvents.collect { log("va", it.level.name, it.message) } }

    // ---- VPU: speech to text
    val vpuFile = File(conf, "vpu.json")
    var vpuCfg = load(vpuFile, VpuConfig.serializer(), VpuJson, File(root, "Jav-VPU/vpu-config.json"))?.upgraded() ?: VpuConfig()
    if (vpuCfg.deviceId.isBlank()) vpuCfg = vpuCfg.copy(deviceId = host)
    // The model follows the spoken languages (English alone: base.en; anything else: the multilingual one).
    fun whisperFile(c: VpuConfig) = File(c.modelFile).let { if (it.isAbsolute) it else File(root, "Jav-VPU/models/${c.modelFile}") }
        .let { f -> if (!f.isFile && c.modelFile == jav.vpu.DEFAULT_MODEL) File(root, "Jav-VPU/models/${jav.vpu.OLD_DEFAULT_MODEL}").takeIf { it.isFile } ?: f else f }
    var sttConfig = vpuCfg
    val sttLog = mutableListOf<String>()
    val stt = jav.vpu.IdleSpeechToText({
        val whisper = whisperFile(sttConfig)
        // The GPU (Vulkan build) unless the processor is set to "cpu" (owner: large-v3-turbo on the GPU).
        if (whisper.isFile) WhisperSpeechToText.open(whisper.absolutePath, accelerator = sttConfig.processor != "cpu") { sttLog += it } else MissingSpeechToText("model not found: $whisper")
    }, vpuCfg.unloadAfterMin * 60_000L, System::currentTimeMillis).also { it.load() }
    val vpu = VpuEngine(vpuCfg, stt, (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 8), System::currentTimeMillis)
    scope.launch { vpu.logEvents.collect { log("vpu", it.level.name, it.message) } }
    val vpuServer = VpuServer(vpu).also { runCatching { it.start(vpuCfg.listenHost, vpuCfg.listenPort) }.onFailure { e -> log("vpu", "ERROR", "port ${vpuCfg.listenPort}: ${e.message}") } }

    // ---- voice (Jav-Output): before the brain, which connects to it. Loads in the background (~1 s).
    val outputFile = File(conf, "output.json")
    val outputCfg = load(outputFile, jav.output.OutputConfig.serializer(), jav.output.OutputJson, File(root, "Jav-Output/output-config.json")) ?: jav.output.OutputConfig()
    val output = jav.output.OutputEngine(outputCfg, jav.output.MissingTts("loading"), jav.output.JavaSoundSink()) { log("voice", "INFO", it) }
    output.music = jav.output.DesktopMusic { log("voice", "INFO", it) }
    runCatching { jav.output.OutputServer(output) { log("voice", "INFO", it) }.start(outputCfg.listenHost, outputCfg.listenPort) }
        .onFailure { e -> log("voice", "ERROR", "port ${outputCfg.listenPort}: ${e.message}") }
    scope.launch(Dispatchers.IO) {
        val tts = jav.output.SherpaTts.open(File(root, "Jav-Output/models/kokoro-int8-multi-lang-v1_0"), if (outputCfg.threads > 0) outputCfg.threads else 4) { log("voice", "INFO", it) }
        runCatching { (tts as? jav.output.KokoroTts<*>)?.warm(jav.output.Voices.byId(outputCfg.voice)) }.onFailure { log("voice", "ERROR", "${it.message}") }
        output.tts = tts
    }

    // ---- brain
    val brainFile = File(conf, "brain.json")
    val brainModels = File(root, "Jav-Brain/models")
    var brainCfg = (load(brainFile, BrainConfig.serializer(), BrainJson, File(root, "Jav-Brain/brain-config.json")) ?: BrainConfig()).upgraded().withContext(16_384)
    if (brainCfg.deviceId.isBlank()) brainCfg = brainCfg.copy(deviceId = host)
    val pc4b = "llm/Qwen3.5-4B-Q4_K_M.gguf"
    if (!brainFile.isFile && File(brainModels, pc4b).isFile && !File(brainModels, brainCfg.model.path).isFile) brainCfg = brainCfg.copy(model = brainCfg.model.copy(path = pc4b))
    val linkDir = File(xdg, "jav-brain")
    val localDcm = java.util.concurrent.atomic.AtomicReference<DcmEngine?>()   // offline: this PC as a device (set below)
    fun startBrain(c: BrainConfig): BrainRuntime {
        val startup = mutableListOf<String>()
        val llm = if (c.model.kind == "openai") OpenAiLlm(c.model, System::currentTimeMillis)
        else if (!c.model.loadsLocally) jav.brain.MissingLlm(c.model.kind)   // no model / Proxy Offload: BrainRuntime decides
        else {
            val f = File(c.model.path).let { if (it.isAbsolute) it else File(brainModels, c.model.path) }
            jav.brain.IdleLlm({ LocalLlm.open(f.absolutePath, c.model.contextSize, c.model.threads, { startup += it }, if (c.model.processor == "cpu") 0 else c.model.gpuLayers) },
                c.unloadAfterMin * 60_000L, System::currentTimeMillis).also { kotlinx.coroutines.runBlocking { it.load() } }
        }
        // An unknown / changed proxy certificate: refused, and the owner asked (the warning window below).
        // Hard pages through the bundled headless Chromium (owner).
        jav.brain.WebSearch.renderer = jav.brain.HeadlessBrowser.renderer(jav.brain.HeadlessBrowser.bundled(root))
        return BrainRuntime.start(c, llm, conf, linkDir, startup, askTrust = jav.javy.ProxyTrust::ask, localDevice = { localDcm.get() },
            lastInput = { LastInput.at() })
    }
    var run = startBrain(brainCfg)
    val brainFlow = MutableStateFlow<Supervisor?>(run.brain)
    val runFlow = MutableStateFlow(run)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    scope.launch { brainFlow.flatMapLatest { it?.logEvents ?: flowOf() }.collect { log("brain", it.level.name, it.message) } }

    // ---- device control: Javy's own, in ~/.config/javy/dcm (owner: ~/.config/jav-dcm belongs to the standalone Jav-DCM
    // CLI, for devices without Javy; Javy never reads or writes it). Its own identity: Save & connect registers it with the
    // proxy. It dials the brain's proxy.
    val dcm: DcmEngine? = if ("no-dcm" in opts) null else {
        val dir = File(conf, "dcm").apply { mkdirs() }
        val confFile = File(dir, "dcm.conf")
        val caps = desktopCapabilities() + jav.javy.VoiceCapability()
        val (loaded, created) = DcmConfigFile.load(confFile, host)
        var cfg = loaded
        var changed = created
        runCatching { java.net.URI(brainCfg.capUrl.trim()) }.getOrNull()?.takeIf { brainCfg.capUrl.isNotBlank() && !it.host.isNullOrBlank() }?.let { u ->
            val port = jav.brain.proxyPortOf(u)
            if (cfg.proxyHost != u.host || cfg.proxyPort != port) { cfg = cfg.copy(proxyHost = u.host, proxyPort = port); changed = true }
        }
        if (changed) DcmConfigFile.save(confFile, cfg, caps)
        val identity = TlsIdentity.loadOrCreate(File(dir, "dcm-tls.p12"), "jav-dcm ${cfg.uuid}")
        val audit = File(dir, "dcm-actions.log")
        DcmEngine(cfg, identity, if (isWindows) "windows" else "linux", caps,
            saveConfig = { DcmConfigFile.save(confFile, it, caps) }, elevated = { isElevated },
            onAction = { r -> runCatching { audit.appendText("${java.time.Instant.ofEpochMilli(r.time)}\t${if (r.ok) "ok" else "ERR"}\t${r.action}\t${r.args}\t${r.error ?: ""}\n") } },
        ).also { e ->
            if (created) log("dcm", "INFO", "new device identity: add to cap.conf\n" + cfg.proxyEntry())
            scope.launch { e.logEvents.collect { log("dcm", it.level.name, it.message) } }
        }
    }
    localDcm.set(dcm)
    dcm?.confirm = jav.javy.ActionConfirm::ask   // "ask" actions: a popup on this PC

    // ---- Javy
    val settingsFile = File(conf, "javy.json")
    val settings = load(settingsFile, JavySettings.serializer(), JavyJson) ?: JavySettings()
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val linked: StateFlow<Boolean?> = runFlow.flatMapLatest { r -> r.link?.engine?.linkState?.map { it.connected } ?: flowOf(null) }
        .stateIn(scope, SharingStarted.Eagerly, null)
    // The settings window: --settings, the tray's "Settings", or "Jav, open your settings" (the brain's app.settings).
    val settingsOpen = MutableStateFlow("settings" in opts)
    val settingsAsked = MutableStateFlow(0)
    val aboutOpen = MutableStateFlow(false)
    var javyRef: Javy? = null
    val platform = object : JavyPlatform {
        override val kind = "desktop"
        // Voice notes (owner): ~/Documents/Voice Notes; other audio through ffmpeg when it's there; notify-send notifications.
        override val voiceNotices by lazy { VoiceNoteNotes { runCatching { javyRef?.voiceNotes?.stop() } } }
        override fun decodeAudio(f: File): FloatArray? = runCatching {
            val p = ProcessBuilder("ffmpeg", "-v", "quiet", "-i", f.path, "-f", "s16le", "-ac", "1", "-ar", "16000", "-").redirectError(ProcessBuilder.Redirect.DISCARD).start()
            val b = p.inputStream.readBytes()
            if (p.waitFor() != 0 || b.size < 2) null
            else { val bb = java.nio.ByteBuffer.wrap(b).order(java.nio.ByteOrder.LITTLE_ENDIAN); FloatArray(b.size / 2) { bb.getShort(it * 2) / 32768f } }
        }.getOrNull()
        // m4a (AAC) through ffmpeg, else mp3; no ffmpeg = the WAV stays.
        override fun encodeAudio(wav: File): File? {
            for ((ext, codec) in listOf("m4a" to listOf("-c:a", "aac", "-b:a", "64k"), "mp3" to listOf("-c:a", "libmp3lame", "-b:a", "64k"))) {
                val out = File(wav.parentFile, wav.nameWithoutExtension + "." + ext).takeUnless { it.exists() } ?: continue
                val ok = runCatching {
                    val p = ProcessBuilder(listOf("ffmpeg", "-v", "quiet", "-nostdin", "-i", wav.path) + codec + out.path)
                        .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                    p.waitFor(120, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0
                }.getOrDefault(false)
                if (ok && out.length() > 0) return out
                out.delete()
            }
            return null
        }
        @androidx.compose.runtime.Composable override fun ExtraSettings() { javyRef?.let { ShortcutsSection(it) } }
        override val processors = listOf("auto", "gpu", "cpu")
        override val models = jav.brain.ModelStore(brainModels, "desktop")
        override val brainLinked = linked
        override suspend fun pairProxy(url: String, fingerprint: String, password: String): String? =
            jav.brain.ProxyPairing.pair(url, fingerprint, password,
                listOfNotNull(jav.brain.ProxyPairing.linkIdentity(linkDir, runFlow.value.brain.config.deviceId), dcm?.config?.value),
                jav.javy.ProxyTrust::ask)
        override fun saveSettings(s: JavySettings) = save(settingsFile, JavySettings.serializer(), s)
        override fun saveVa(c: VaConfig) = save(vaFile, VaConfig.serializer(), c)
        override val speechModels get() = jav.vpu.speechModels(File(root, "Jav-VPU/models/whisper").list()?.toList().orEmpty())
        override fun saveVpu(c: VpuConfig) {
            save(vpuFile, VpuConfig.serializer(), c)
            // Other languages need the other model: the next transcription loads it.
            if (c.modelFile != sttConfig.modelFile) { sttConfig = c; stt.close() }
        }
        override fun saveOutput(c: jav.output.OutputConfig) = save(outputFile, jav.output.OutputConfig.serializer(), c)
        override fun saveBrain(c: BrainConfig, restart: Boolean) {
            save(brainFile, BrainConfig.serializer(), c)
            if (!restart) { run.brain.config = c; return }
            brainFlow.value = null
            scope.launch {
                run.close()
                run = startBrain(c); runFlow.value = run; brainFlow.value = run.brain
            }
        }
        override fun playChime(id: String) = playPcm(Chime.scaled(id), Chime.RATE)
        override fun openSettings() { settingsOpen.value = true; settingsAsked.value++ }
        override val version: String get() = System.getProperty("jpackage.app-version").orEmpty()
        // Low-end (owner: fast simple tasks on by default): under 8 GB of memory or 4 cores and fewer.
        override val lowEnd: Boolean get() = Runtime.getRuntime().availableProcessors() <= 4 ||
            ((java.lang.management.ManagementFactory.getOperatingSystemMXBean() as? com.sun.management.OperatingSystemMXBean)?.totalMemorySize ?: Long.MAX_VALUE) < 8L * 1024 * 1024 * 1024
        // The + button (owner): a file dialog; files stay where they are (device control reads them there).
        override suspend fun pickAttachment(kind: String): jav.brain.Attachment? = kotlinx.coroutines.withContext(Dispatchers.IO) {
            var picked: File? = null
            javax.swing.SwingUtilities.invokeAndWait {
                val d = java.awt.FileDialog(null as java.awt.Frame?, when (kind) { "media" -> "Photos and videos"; "audio" -> "Audio"; else -> "Attach a file" }, java.awt.FileDialog.LOAD)
                val home = File(System.getProperty("user.home"))
                d.directory = File(home, when (kind) { "media" -> "Pictures"; "audio" -> "Music"; else -> "Downloads" }).takeIf { it.isDirectory }?.path ?: home.path
                val exts = when (kind) { "media" -> MEDIA_EXT; "audio" -> AUDIO_EXT; else -> null }
                if (exts != null) d.setFilenameFilter { _, n -> n.substringAfterLast('.', "").lowercase() in exts }
                d.isVisible = true
                if (d.file != null) picked = File(d.directory, d.file)
            }
            picked?.takeIf { it.isFile }?.let { f -> jav.brain.Attachment(f.name, f.absolutePath, attachmentKind(f.name)) }
        }
        // Camera (owner: "take a photo"): one frame from the webcam with ffmpeg, into ~/Pictures/Javy.
        override val hasCamera: Boolean get() = File("/dev/video0").exists() && hasTool("ffmpeg")
        override suspend fun takePhoto(): jav.brain.Attachment? = kotlinx.coroutines.withContext(Dispatchers.IO) {
            val dir = File(System.getProperty("user.home"), "Pictures/Javy").apply { mkdirs() }
            val f = File(dir, "Photo " + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH.mm.ss")) + ".jpg")
            // A second of frames first: webcams start dark and adjust.
            val p = ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-f", "v4l2", "-i", "/dev/video0", "-ss", "1.2", "-frames:v", "1", f.absolutePath)
                .redirectErrorStream(true).start()
            if (!p.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); null }
            else f.takeIf { it.isFile && it.length() > 0 }?.let { jav.brain.Attachment(it.name, it.absolutePath, "photo") }
        }
        override fun navigate(lat: Double, lon: Double, name: String) =
            openUrl("https://www.openstreetmap.org/directions?route=%3B$lat%2C$lon#map=17/$lat/$lon")
        override fun openUrl(url: String) { runCatching { ProcessBuilder("xdg-open", url).start() } }
        override suspend fun pickTextFile(): String? = kotlinx.coroutines.withContext(Dispatchers.IO) {
            var picked: File? = null
            javax.swing.SwingUtilities.invokeAndWait {
                val d = java.awt.FileDialog(null as java.awt.Frame?, "Import a workflow", java.awt.FileDialog.LOAD)
                d.directory = File(System.getProperty("user.home"), "Downloads").takeIf { it.isDirectory }?.path
                d.file = "*.json"
                d.isVisible = true
                if (d.file != null) picked = File(d.directory, d.file)
            }
            picked?.takeIf { it.isFile }?.readText()
        }
        override suspend fun saveTextFile(name: String, text: String): Boolean = kotlinx.coroutines.withContext(Dispatchers.IO) {
            var target: File? = null
            javax.swing.SwingUtilities.invokeAndWait {
                val d = java.awt.FileDialog(null as java.awt.Frame?, "Save as", java.awt.FileDialog.SAVE)
                d.directory = File(System.getProperty("user.home"), "Downloads").takeIf { it.isDirectory }?.path
                d.file = name
                d.isVisible = true
                if (d.file != null) target = File(d.directory, d.file)
            }
            target?.let { runCatching { it.writeText(text) }.isSuccess } ?: false
        }
        override fun quit() { Thread { Thread.sleep(2500); exitProcess(0) }.start() }
    }
    val javy = Javy(settings, platform, MutableStateFlow(va), MutableStateFlow(vpu), brainFlow, MutableStateFlow(dcm), MutableStateFlow(output))
    javyRef = javy
    // Global shortcuts (owner): talk = like the wake word, type = the type box.
    // Talk toggles (owner): while Jav listens, works or speaks, it cancels, like closing the overlay yourself.
    GlobalShortcuts.onTalk = { if (javy.busy) javy.cancel() else javy.wake() }
    GlobalShortcuts.onType = { typeRequests.value = System.currentTimeMillis() }
    if ("type" in opts) typeRequests.value = System.currentTimeMillis()
    // KDE: always (both actions listed in its settings, presses of keys set there reach Javy); elsewhere only when set.
    javy.settings.value.let { if (GlobalShortcuts.desktop == "kde" || it.shortcutTalk.isNotBlank() || it.shortcutType.isNotBlank())
        Thread { Thread.sleep(3000); GlobalShortcuts.apply(it.shortcutTalk, it.shortcutType) }.apply { isDaemon = true }.start() }
    va.start()
    dcm?.start()
    Runtime.getRuntime().addShutdownHook(Thread {
        runBlocking { va.close() }
        vpuServer.stop(); vpu.close(); run.close(); dcm?.close()
    })

    // --render-png out.png [--say "…"]: types a request, waits for the answer, renders the dashboard, the overlay,
    // Settings and Customize offscreen (out.png, out-overlay.png, out-settings.png, out-customize.png), exits.
    opts["render-png"]?.let { out ->
        runBlocking {
            delay(6_000)
            opts["say"]?.let { javy.send(it) }
            kotlinx.coroutines.withTimeoutOrNull(90_000) { while (javy.turns.value.firstOrNull()?.finished != true) delay(200) }
            delay(1_500)
        }
        fun shot(file: String, w: Int, h: Int, content: @androidx.compose.runtime.Composable () -> Unit) {
            val scene = androidx.compose.ui.ImageComposeScene(w, h, androidx.compose.ui.unit.Density(1f), content = content)
            scene.render(0); val img = scene.render(3_000_000_000)
            File(file).writeBytes(img.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)!!.bytes); scene.close()
        }
        shot(out, 520, 860) { JavyApp(javy) }
        shot(out.replace(".png", "-overlay.png"), 440, 640) {
            Box(Modifier.width(440.dp).background(Color(0xFF5A6B7A)).padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 14.dp)) {
                Column(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                    JavyPanel(javy, blobTop = true, modifier = Modifier.fillMaxWidth(), blobSize = 120.dp, onDark = true, fill = false, floating = true, showInput = true)
                }
            }
        }
        shot(out.replace(".png", "-settings.png"), 520, 1800) { JavyApp(javy, page = jav.javy.Page.SETTINGS) }
        shot(out.replace(".png", "-customize.png"), 520, 1700) { JavyApp(javy, page = jav.javy.Page.CUSTOMIZE) }
        javax.imageio.ImageIO.write(blobImage(true, 128), "png", File(out.replace(".png", "-icon-on.png")))
        javax.imageio.ImageIO.write(blobImage(false, 128), "png", File(out.replace(".png", "-icon-off.png")))
        println("Rendered $out")
        exitProcess(0)
    }

    hideForScreenshots()
    pictures()

    // Later starts of Javy hand their options to this one.
    SingleInstance.ready { a ->
        val o = parseArgs(a)
        when {
            "quit" in o -> exitProcess(0)
            "say" in o -> javy.send(o.getValue("say"))
            "wake" in o -> javy.wake()
            "type" in o -> typeRequests.value = System.currentTimeMillis()
            "settings" in o -> platform.openSettings()
            // Opened again (owner: the menu entry, `javy` with no option): Jav starts listening, as --wake.
            else -> javy.wake()
        }
    }

    // The tray: native StatusNotifierItem where there's a host for it (KDE, …), else AWT's (Windows).
    fun tip(on: Boolean, quietUntil: Long = 0L) = "Javy · " + when {
        quietUntil > 0 -> "quiet until " + (if (quietUntil - System.currentTimeMillis() > 20 * 3_600_000L) "tomorrow " else "") + java.time.LocalTime.ofInstant(java.time.Instant.ofEpochMilli(quietUntil), java.time.ZoneId.systemDefault()).withNano(0)
        on -> "listening"
        else -> "not listening"
    }
    // "Stop listening for" (owner: the same choices as holding the listening pill).
    val quietMenu = jav.javy.QUIET_CHOICES.map { (label, ms) -> TrayItem(jav.javy.tr(label)) { javy.quietFor(ms) } }
    val trayItems = listOf(TrayItem(jav.javy.tr("Talk")) { javy.wake() }, TrayItem(jav.javy.tr("Stop listening for"), quietMenu), null,
        TrayItem(jav.javy.tr("Settings")) { platform.openSettings() },
        TrayItem(jav.javy.tr("Unload now")) { javy.scope.launch { log("javy", "INFO", "unload now: " + javy.unloadNow()) } }, TrayItem(jav.javy.tr("About")) { aboutOpen.value = true }, null,
        TrayItem(jav.javy.tr("Quit")) { exitProcess(0) })
    val toggle = { javy.toggleListening() }
    // Tray clicks (owner): one click = talk (like the wake word), double click = listening on / off. While a quiet timer
    // runs, one click ends it and listening is back on (owner).
    val clicks = TrayClicks(onSingle = { if (javy.quietUntil.value != 0L) javy.endQuiet() else javy.wake() }, onDouble = toggle)
    val sni = if (isWindows) null else SniTray.start(javy.settings.value.listening, tip(javy.settings.value.listening), trayItems, clicks::click)
    sni?.let { t -> scope.launch { kotlinx.coroutines.flow.combine(javy.settings, javy.quietUntil) { s, q -> s.listening to q }
        .collect { (on, q) -> t.update(on && q == 0L, tip(on, q)) } } }

    application {
        val showSettings by settingsOpen.collectAsState()
        val asked by settingsAsked.collectAsState()
        val about by aboutOpen.collectAsState()
        val s by javy.settings.collectAsState()

        // Click: talk; double click: listening on/off (the icon is a dark slashed blob when off). Right click: the menu.
        if (sni == null) Tray(
            icon = remember(s.listening) { blobIcon(s.listening) },
            tooltip = tip(s.listening),
            onAction = clicks::click,
            menu = {
                trayItems.forEach { t ->
                    when {
                        t == null -> Separator()
                        t.children.isNotEmpty() -> Menu(t.label) { t.children.forEach { c -> if (c == null) Separator() else Item(c.label, onClick = c.onClick) } }
                        else -> Item(t.label, onClick = t.onClick)
                    }
                }
            },
        )

        // A dialog-type window: window managers (and tiling scripts) float it instead of tiling it.
        if (showSettings) DialogWindow(onCloseRequest = { settingsOpen.value = false }, title = "Javy settings",
            icon = remember { blobIcon(true, 256) },
            state = rememberDialogState(size = DpSize(560.dp, 860.dp), position = WindowPosition(Alignment.Center))) {
            LaunchedEffect(asked) { window.toFront(); window.requestFocus() }
            JavyApp(javy, page = jav.javy.Page.SETTINGS, settingsOnly = true, showCertDialog = false)
        }

        if (about) DialogWindow(onCloseRequest = { aboutOpen.value = false }, title = "About Javy", resizable = false,
            state = rememberDialogState(size = DpSize(380.dp, 300.dp), position = WindowPosition(Alignment.Center))) {
            About(javy)
        }

        // The proxy certificate warning: its own window, on top, can't be missed.
        val cert by jav.javy.ProxyTrust.prompt.collectAsState()
        cert?.let { p ->
            DialogWindow(onCloseRequest = { jav.javy.ProxyTrust.reject(p) }, title = "Javy: check the proxy's certificate",
                alwaysOnTop = true, resizable = false, icon = remember { blobIcon(true, 256) },
                state = rememberDialogState(size = DpSize(620.dp, 560.dp), position = WindowPosition(Alignment.Center))) {
                jav.javy.JavyTheme { Box(Modifier.fillMaxSize().background(Color(0xFF16161D))) { jav.javy.ProxyCertWarning(javy, p) } }
            }
        }

        // A new OpenStreetMap point (owner: edit everything before Send): its own always-on-top window.
        val osm by jav.javy.OsmConfirm.pending.collectAsState()
        osm?.let { p ->
            DialogWindow(onCloseRequest = { jav.javy.OsmConfirm.answer(p, null) }, title = "Javy: add to OpenStreetMap?",
                alwaysOnTop = true, resizable = true, icon = remember { blobIcon(true, 256) },
                state = rememberDialogState(size = DpSize(520.dp, 820.dp), position = WindowPosition(Alignment.Center))) {
                LaunchedEffect(p) { onTop(window) }
                jav.javy.JavyTheme { Box(Modifier.fillMaxSize().background(Color(0xFF16161D))) { jav.javy.OsmDraftCard(p) } }
            }
        }

        // An "ask" action (delete, kill, write…): its own always-on-top window, focused, Esc = no.
        val confirm by jav.javy.ActionConfirm.pending.collectAsState()
        confirm?.let { p ->
            DialogWindow(onCloseRequest = { jav.javy.ActionConfirm.answer(p, false) }, title = "Javy: allow this?",
                alwaysOnTop = true, resizable = false, icon = remember { blobIcon(true, 256) },
                onKeyEvent = { if (it.key == androidx.compose.ui.input.key.Key.Escape) { jav.javy.ActionConfirm.answer(p, false); true } else false },
                state = rememberDialogState(size = DpSize(480.dp, if ('\n' in p.request.text) 420.dp else 230.dp), position = WindowPosition(Alignment.Center))) {
                LaunchedEffect(p) { onTop(window) }
                jav.javy.JavyTheme { Box(Modifier.fillMaxSize().background(Color(0xFF16161D))) { jav.javy.ActionConfirmCard(p) } }
            }
        }

        Overlay(javy)
    }
}

@androidx.compose.runtime.Composable
private fun About(javy: Javy) {
    val s by javy.settings.collectAsState()
    val brain by javy.brain.collectAsState()
    jav.javy.JavyTheme {
        Column(Modifier.fillMaxSize().background(Color(0xFF0B0B10)).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            jav.javy.Blob(0.3f, Phase.IDLE, Color(s.themeColor.toInt()), Modifier.size(90.dp))
            Text(tr("Javy"), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(tr("Jav, your local-first voice assistant"), color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            Text(tr("Voice activation · speech recognition · brain · device control, all on this PC. Audio never leaves it."),
                color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, textAlign = TextAlign.Center)
            Text(tr("Model: ") + (brain?.let { it.config.model.path.substringAfterLast('/').removeSuffix(".gguf") } ?: "starting…"),
                color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, textAlign = TextAlign.Center)
        }
    }
}

/**
 * The PC's Siri-style overlay: the blob, your words and the answer at the top right, over everything. Not a window:
 * an override-redirect surface (AWT's POPUP type on X11/XWayland): no frame, no taskbar or Alt+Tab entry, the window
 * manager doesn't move, stack or focus it. It never takes focus by itself (a wake word doesn't steal your typing);
 * clicking into its type box does. It's exactly as tall as what it shows, so it blocks no clicks around it.
 */
private const val OVERLAY_TITLE = "Javy overlay"

/**
 * Sets the overlay's X11 window type to NOTIFICATION and skip-taskbar/pager with xprop (AWT has no API for it), so
 * window managers and tiling scripts leave it alone. Wayland-native windows aren't affected (no X11 ids there).
 */
private fun markAsOverlay() = Thread {
    runCatching {
        Thread.sleep(150)
        val tree = ProcessBuilder("xwininfo", "-root", "-tree").redirectErrorStream(true).start().inputStream.bufferedReader().readText()
        val ids = tree.lines().filter { "\"$OVERLAY_TITLE\"" in it }.mapNotNull { Regex("""^\s*(0x[0-9a-f]+)""").find(it)?.groupValues?.get(1) }
        for (id in ids) {
            ProcessBuilder("xprop", "-id", id, "-f", "_NET_WM_WINDOW_TYPE", "32a", "-set", "_NET_WM_WINDOW_TYPE", "_NET_WM_WINDOW_TYPE_NOTIFICATION").start().waitFor()
            ProcessBuilder("xprop", "-id", id, "-f", "_NET_WM_STATE", "32a", "-set", "_NET_WM_STATE", "_NET_WM_STATE_SKIP_TASKBAR,_NET_WM_STATE_SKIP_PAGER,_NET_WM_STATE_ABOVE").start().waitFor()
        }
    }
}.apply { isDaemon = true }.start()

/** True while a screenshot is taken: the overlay steps aside (owner: screenshots leave Jav out). */
private val hiddenForShot = kotlinx.coroutines.flow.MutableStateFlow(false)

/** Search pictures: decoded by Skia, opened with the desktop's image viewer (xdg-open; Desktop.open elsewhere). */
private fun pictures() {
    jav.javy.Pictures.decode = { b -> runCatching { org.jetbrains.skia.Image.makeFromEncoded(b).toComposeImageBitmap() }.getOrNull() }
    jav.javy.Pictures.clean()
    jav.javy.Pictures.open = { f ->
        Thread {
            runCatching { ProcessBuilder("xdg-open", f.absolutePath).redirectErrorStream(true).start() }
                .onFailure { runCatching { java.awt.Desktop.getDesktop().open(f) } }
        }.start()
    }
}

private fun hideForScreenshots() {
    jav.dcm.OwnWindows.hide = {
        hiddenForShot.value = true
        delay(300)   // the compositor needs a frame or two to take it off the screen
        val restore: suspend () -> Unit = { hiddenForShot.value = false }
        restore
    }
}

/** Asks the overlay to open the typing box (the Type shortcut, --type). */
private val typeRequests = MutableStateFlow(0L)

@androidx.compose.runtime.Composable
private fun Overlay(javy: Javy) {
    val phase by javy.phase.collectAsState()
    val turns by javy.turns.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var lastActive by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { delay(300); now = System.currentTimeMillis() } }
    val working = turns.shown().firstOrNull()?.let { !it.finished } == true
    if (phase == Phase.LISTENING || phase == Phase.THINKING || working) lastActive = now
    var focused by remember { mutableStateOf(false) }
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    val hidden by hiddenForShot.collectAsState()
    // Tapping the empty space beside the blob closes it (owner) until Jav is woken again or starts a new answer.
    var dismissed by remember { mutableStateOf(false) }
    val wokeAt by javy.wokeAt.collectAsState()
    val newest = turns.shown().firstOrNull()?.id
    LaunchedEffect(wokeAt, newest) { dismissed = false }
    // A background job ended (a download): Jav is back on screen on its own (owner).
    val reactivated by javy.reactivated.collectAsState()
    LaunchedEffect(reactivated) { if (reactivated > 0) { lastActive = System.currentTimeMillis(); dismissed = false } }
    // Where the typing window sits (screen, AWT units), while it's open: the popup can't take the keyboard itself.
    var typeAt by remember { mutableStateOf<java.awt.Rectangle?>(null) }
    var overlayRef by remember { mutableStateOf<java.awt.Window?>(null) }
    var contentH by remember { mutableStateOf(0) }
    // The Type shortcut / --type (owner): shows the popup and opens the typing box just under it.
    val typeReq by typeRequests.collectAsState()
    LaunchedEffect(typeReq) {
        if (typeReq == 0L) return@LaunchedEffect
        lastActive = System.currentTimeMillis(); dismissed = false
        var w = overlayRef
        var tries = 0
        while ((w == null || !w.isShowing) && tries++ < 20) { delay(50); w = overlayRef }
        val b = GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds
        typeAt = if (w != null && w.isShowing) java.awt.Rectangle(w.x + 24, w.y + w.height - 4, 392, 56)
            else java.awt.Rectangle(b.x + b.width - 440 - 16 + 24, b.y + 16 + 24, 392, 56)
    }
    // Unsent text in the type box keeps it up (owner); Esc / a blank tap still close it.
    val draft by javy.draft.collectAsState()
    // Typing in it keeps it up (owner: "still animates away even if I have the text input box focused").
    val typing by javy.typing.collectAsState()
    val lastTyped by javy.lastTyped.collectAsState()
    val visible = (now - lastActive < 9_000 || focused || hovered || typeAt != null || typing || now - lastTyped < 20_000 || draft.isNotBlank()) && !hidden && !dismissed
    // Slides and fades in / out (owner: it just appeared); the window stays up until the exit animation is done.
    val shown by androidx.compose.animation.core.animateFloatAsState(if (visible) 1f else 0f,
        if (visible) androidx.compose.animation.core.tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing) else androidx.compose.animation.core.tween(180))

    // Esc or a blank tap: like closing the phone's overlay yourself: what's still running is stopped, and an open
    // conversation stops listening (owner: closed = the talk is cancelled).
    fun putAway() {
        if (working || phase == Phase.THINKING) javy.cancel() else if (javy.vaSnapshot.value.state != jav.va.VaState.LISTENING) javy.detach(speak = false)
        lastActive = 0; focused = false; dismissed = true
    }
    val widthDp = 440   // 392 dp of content + room for the shadow
    var overlayWindow by remember { mutableStateOf<java.awt.Window?>(null) }
    val margin = 16
    val bounds = remember { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }
    Window(
        visible = (visible || shown > 0.01f) && !hidden,
        onKeyEvent = { e -> if (e.key == Key.Escape) { putAway(); true } else false },
        create = {
            ComposeWindow().apply {
                type = java.awt.Window.Type.POPUP   // X11: override-redirect
                isUndecorated = true
                isTransparent = true
                isAlwaysOnTop = true
                isAutoRequestFocus = false
                title = OVERLAY_TITLE
                setSize(widthDp, 220)
                // AWT marks the POPUP override-redirect but still types it NORMAL, and tiling scripts tile NORMAL windows
                // (owner: the float window affected the tiler). Retyped as a notification once it exists on X11.
                addWindowListener(object : java.awt.event.WindowAdapter() {
                    override fun windowOpened(e: java.awt.event.WindowEvent?) { markAsOverlay() }
                })
                addComponentListener(object : java.awt.event.ComponentAdapter() {
                    override fun componentShown(e: java.awt.event.ComponentEvent?) { markAsOverlay() }
                })
                setLocation(bounds.x + bounds.width - widthDp - margin, bounds.y + margin)
            }
        },
        dispose = { it.dispose() },
    ) {
        focused = LocalWindowInfo.current.isWindowFocused
        overlayWindow = window
        overlayRef = window
        val density = LocalDensity.current.density
        // While the typing window is open the popup ends above it: even undrawn, its box took the clicks (owner: the
        // send button did nothing).
        LaunchedEffect(contentH, typeAt) {
            val h = typeAt?.let { minOf(contentH, (it.y - window.y).coerceAtLeast(40)) } ?: contentH
            if (h > 0 && window.height != h) window.setSize(widthDp, h)
        }
        Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true)
            .onSizeChanged { sz -> contentH = kotlin.math.ceil(sz.height / density).toInt().coerceAtLeast(40) }
            .hoverable(hover).padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 14.dp)) {   // room for the shadows
            Column(Modifier.fillMaxWidth()
                .graphicsLayer {
                    alpha = shown
                    translationY = (1f - shown) * -28f * density
                    val sc = 0.94f + 0.06f * shown; scaleX = sc; scaleY = sc
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                }
                // No background (owner: fully transparent; the answer and the type box are their own white cards).
                // Grows and shrinks smoothly when what it shows changes (owner: too many layout shifts); the window follows.
                // Tweens only in the popup: it resizes its own window mid-frame, Compose Desktop then hands animations an
                // earlier frame time and a spring turns that into NaN ("AnimationVector cannot contain a NaN", the popup
                // died); a tween clamps the time.
                .animateContentSize(androidx.compose.animation.core.tween(280, easing = androidx.compose.animation.core.FastOutSlowInEasing))
                .padding(vertical = 14.dp)) {
                JavyPanel(javy, blobTop = true, modifier = Modifier.fillMaxWidth(), blobSize = 120.dp, onDark = true, onlyRecent = true, fill = false, floating = true,
                    typingElsewhere = typeAt != null,
                    typeElsewhere = { r ->
                        val d = density
                        typeAt = java.awt.Rectangle(window.x + (r.left / d).toInt(), window.y + (r.top / d).toInt(), (r.width / d).toInt(), (r.height / d).toInt())
                    },
                    onBlankTap = { putAway() },
                    // The orbs dragged up (owner): the popup goes, Jav finishes talking but doesn't listen on.
                    onSwipeAway = { javy.detach(speak = true); lastActive = 0; focused = false; dismissed = true })
            }
        }
    }
    typeAt?.let { at -> TypingWindow(javy, at, overlayWindow) { typeAt = null; lastActive = System.currentTimeMillis() } }
}

/**
 * The PC popup's type box, for real (owner: "can't type"): KWin never gives the keyboard to the popup (override-redirect,
 * so a wake word never steals your typing), so a click on its type box opens this small ordinary window right over it,
 * which KWin focuses. Enter sends, Esc or clicking elsewhere closes it.
 */
@androidx.compose.runtime.Composable
private fun TypingWindow(javy: Javy, at: java.awt.Rectangle, owner: java.awt.Window?, close: () -> Unit) {
    // A dialog owned by the popup: KWin marks it transient, and tilers leave transient windows alone (owner: Polonium
    // tiled the free-standing one); it still gets the keyboard (tested on KWin 6.8, XWayland).
    androidx.compose.ui.window.DialogWindow(
        visible = true,
        onPreviewKeyEvent = { false },
        onKeyEvent = { e -> if (e.key == Key.Escape) { close(); true } else false },
        create = {
            androidx.compose.ui.awt.ComposeDialog(owner, java.awt.Dialog.ModalityType.MODELESS).apply {
                type = java.awt.Window.Type.UTILITY
                isUndecorated = true
                isTransparent = true
                isAlwaysOnTop = true
                title = "Javy typing"
                setBounds(at)
                addWindowFocusListener(object : java.awt.event.WindowAdapter() {
                    override fun windowLostFocus(e: java.awt.event.WindowEvent?) { close() }
                })
            }
        },
        dispose = { it.dispose() },
    ) {
        LaunchedEffect(Unit) { window.toFront(); window.requestFocus() }
        // The same white box as the popup's, laid out the same way (the window has the popup box's bounds).
        val open by javy.attachOpen.collectAsState()
        InputBar(javy, onDark = true, floating = true, autoFocus = true, onSent = close,
            plus = { jav.javy.AttachButton(javy, open, { javy.attachOpen.value = it }, onDark = true, floating = true) })
    }
}

/**
 * Javy's icon (MicIcon: a mic filled with colour waves on white); grey with a red slash when listening is off.
 * Used for the tray and the PC windows.
 */
private fun blobIcon(active: Boolean, size: Int = 64): BitmapPainter = BitmapPainter(blobImage(active, size).toComposeImageBitmap())

/**
 * `--icons <app-android/src/main/res>`: Javy's launcher icon, the same mic as the tray. Adaptive icon: white
 * background + the mic as foreground (inside the 66/108 safe zone) + a monochrome silhouette for themed icons;
 * plain PNGs (rounded square, round) for older launchers.
 */
private fun writeAndroidIcons(res: File) {
    val densities = listOf("mdpi" to 1f, "hdpi" to 1.5f, "xhdpi" to 2f, "xxhdpi" to 3f, "xxxhdpi" to 4f)
    /** The mic alone, centred on a 108 dp canvas inside the 66 dp safe zone (the launcher draws the white shape). */
    fun fg(px: Int, mono: Boolean): BufferedImage {
        val out = BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB)
        val micPx = (px * 72 / 108)
        val g = out.createGraphics()
        g.drawImage(MicIcon.image(true, micPx, MicIcon.Base.NONE, mono), (px - micPx) / 2, (px - micPx) / 2, null)
        g.dispose()
        return out
    }
    for ((d, f) in densities) {
        val dir = File(res, "mipmap-$d").apply { mkdirs() }
        val px = (108 * f).toInt()
        javax.imageio.ImageIO.write(fg(px, false), "png", File(dir, "ic_launcher_foreground.png"))
        javax.imageio.ImageIO.write(fg(px, true), "png", File(dir, "ic_launcher_monochrome.png"))
        javax.imageio.ImageIO.write(MicIcon.image(true, (48 * f).toInt(), MicIcon.Base.SQUARE), "png", File(dir, "ic_launcher.png"))
        javax.imageio.ImageIO.write(MicIcon.image(true, (48 * f).toInt(), MicIcon.Base.CIRCLE), "png", File(dir, "ic_launcher_round.png"))
    }
    File(res, "mipmap-anydpi-v26").mkdirs()
    val adaptive = """<?xml version="1.0" encoding="utf-8"?>
<!-- Generated by app-desktop with the icons option: the same mic as the PC tray (MicIcon.kt). -->
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/javy_icon_background"/>
    <foreground android:drawable="@mipmap/ic_launcher_foreground"/>
    <monochrome android:drawable="@mipmap/ic_launcher_monochrome"/>
</adaptive-icon>
"""
    File(res, "mipmap-anydpi-v26/ic_launcher.xml").writeText(adaptive)
    File(res, "mipmap-anydpi-v26/ic_launcher_round.xml").writeText(adaptive)
    File(res, "values/icon_colors.xml").writeText("""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="javy_icon_background">#FFFFFFFF</color>
</resources>
""")
    println("Icons written to $res")
}

/** The tray / window icon: [MicIcon] on its white circle. */
internal fun blobImage(active: Boolean, size: Int): BufferedImage = MicIcon.image(active, size)

private fun playPcm(pcm: ShortArray, rate: Int) {
    Thread {
        runCatching {
            val bytes = ByteArray(pcm.size * 2)
            for (i in pcm.indices) { bytes[2 * i] = (pcm[i].toInt() and 0xFF).toByte(); bytes[2 * i + 1] = (pcm[i].toInt() shr 8).toByte() }
            val fmt = AudioFormat(rate.toFloat(), 16, 1, true, false)
            AudioSystem.getSourceDataLine(fmt).apply { open(fmt); start(); write(bytes, 0, bytes.size); drain(); close() }
        }
    }.apply { isDaemon = true }.start()
}

private fun parseArgs(args: Array<String>): Map<String, String> {
    val out = mutableMapOf<String, String>()
    val flags = setOf("settings", "wake", "type", "quit", "background", "no-dcm", "help")
    var i = 0
    while (i < args.size) {
        val k = args[i].removePrefix("--")
        if (k in flags) { out[k] = "true"; i++ } else { out[k] = args.getOrElse(i + 1) { "" }; i += 2 }
    }
    return out
}

/**
 * A popup that must stay above every other window (owner: the "allow this?" popup "should have a stay on top attribute"):
 * always-on-top asked again once it's really shown (a window manager can drop the first request made before it's mapped),
 * raised and focused, and raised again for a few seconds in case another window was opened over it right then.
 */
private suspend fun onTop(w: java.awt.Window) {
    repeat(6) { i ->
        javax.swing.SwingUtilities.invokeLater {
            w.isAlwaysOnTop = false; w.isAlwaysOnTop = true
            w.toFront(); if (i == 0) w.requestFocus()
        }
        kotlinx.coroutines.delay(if (i == 0) 150 else 500)
    }
}

private val MEDIA_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "mp4", "mkv", "webm", "mov", "avi")
private val AUDIO_EXT = setOf("mp3", "m4a", "wav", "ogg", "opus", "flac", "aac")
internal fun attachmentKind(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
    "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic" -> "picture"
    "mp4", "mkv", "webm", "mov", "avi" -> "video"
    in AUDIO_EXT -> "audio"
    else -> "file"
}
private fun hasTool(t: String) = System.getenv("PATH").orEmpty().split(':').any { File(it, t).canExecute() }
