package jav.javy.desktop

import androidx.compose.foundation.background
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
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import jav.brain.BrainConfig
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
import jav.vpu.VpuEngine
import jav.vpu.VpuJson
import jav.vpu.VpuServer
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
  --config-dir <dir>   Javy's settings (default: ~/.config/javy; device identities stay in ~/.config/jav-dcm, jav-brain)
  --mic <name>         capture device (substring)
  --background         start in the tray (no dashboard window)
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
    val root = File(opts["jav"] ?: "..").canonicalFile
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
    var vpuCfg = load(vpuFile, VpuConfig.serializer(), VpuJson, File(root, "Jav-VPU/vpu-config.json")) ?: VpuConfig()
    if (vpuCfg.deviceId.isBlank()) vpuCfg = vpuCfg.copy(deviceId = host)
    val whisper = File(vpuCfg.model).let { if (it.isAbsolute) it else File(root, "Jav-VPU/models/${vpuCfg.model}") }
    val sttLog = mutableListOf<String>()
    val stt = if (whisper.isFile) WhisperSpeechToText.open(whisper.absolutePath) { sttLog += it } else MissingSpeechToText("model not found: $whisper")
    val vpu = VpuEngine(vpuCfg, stt, (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 8), System::currentTimeMillis)
    scope.launch { vpu.logEvents.collect { log("vpu", it.level.name, it.message) } }
    val vpuServer = VpuServer(vpu).also { runCatching { it.start(vpuCfg.listenHost, vpuCfg.listenPort) }.onFailure { e -> log("vpu", "ERROR", "port ${vpuCfg.listenPort}: ${e.message}") } }

    // ---- brain
    val brainFile = File(conf, "brain.json")
    val brainModels = File(root, "Jav-Brain/models")
    var brainCfg = (load(brainFile, BrainConfig.serializer(), BrainJson, File(root, "Jav-Brain/brain-config.json")) ?: BrainConfig()).upgraded().withContext(16_384)
    if (brainCfg.deviceId.isBlank()) brainCfg = brainCfg.copy(deviceId = host)
    val pc4b = "llm/Qwen3.5-4B-Q4_K_M.gguf"
    if (!brainFile.isFile && File(brainModels, pc4b).isFile && !File(brainModels, brainCfg.model.path).isFile) brainCfg = brainCfg.copy(model = brainCfg.model.copy(path = pc4b))
    val linkDir = File(xdg, "jav-brain")
    fun startBrain(c: BrainConfig): BrainRuntime {
        val startup = mutableListOf<String>()
        val llm = if (c.model.kind == "openai") OpenAiLlm(c.model, System::currentTimeMillis) else {
            val f = File(c.model.path).let { if (it.isAbsolute) it else File(brainModels, c.model.path) }
            LocalLlm.open(f.absolutePath, c.model.contextSize, c.model.threads, { startup += it }, if (c.model.processor == "cpu") 0 else c.model.gpuLayers)
        }
        return BrainRuntime.start(c, llm, conf, linkDir, startup)
    }
    var run = startBrain(brainCfg)
    val brainFlow = MutableStateFlow<Supervisor?>(run.brain)
    val runFlow = MutableStateFlow(run)
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    scope.launch { brainFlow.flatMapLatest { it?.logEvents ?: flowOf() }.collect { log("brain", it.level.name, it.message) } }

    // ---- device control (same identity as the standalone one: ~/.config/jav-dcm)
    val dcm: DcmEngine? = if ("no-dcm" in opts) null else {
        val dir = File(xdg, "jav-dcm").apply { mkdirs() }
        val confFile = File(dir, "dcm.conf")
        val caps = desktopCapabilities()
        val (cfg, created) = DcmConfigFile.load(confFile, host)
        if (created) DcmConfigFile.save(confFile, cfg, caps)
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

    // ---- Javy
    val settingsFile = File(conf, "javy.json")
    val settings = load(settingsFile, JavySettings.serializer(), JavyJson) ?: JavySettings()
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val linked: StateFlow<Boolean?> = runFlow.flatMapLatest { r -> r.link?.engine?.linkState?.map { it.connected } ?: flowOf(null) }
        .stateIn(scope, SharingStarted.Eagerly, null)
    val platform = object : JavyPlatform {
        override val kind = "desktop"
        override val processors = listOf("auto", "gpu", "cpu")
        override val brainLinked = linked
        override fun saveSettings(s: JavySettings) = save(settingsFile, JavySettings.serializer(), s)
        override fun saveVa(c: VaConfig) = save(vaFile, VaConfig.serializer(), c)
        override fun saveVpu(c: VpuConfig) = save(vpuFile, VpuConfig.serializer(), c)
        override fun saveBrain(c: BrainConfig, restart: Boolean) {
            save(brainFile, BrainConfig.serializer(), c)
            if (!restart) { run.brain.config = c; return }
            brainFlow.value = null
            scope.launch {
                run.close()
                run = startBrain(c); runFlow.value = run; brainFlow.value = run.brain
            }
        }
        override fun playChime() = playPcm(Chime.pcm, Chime.RATE)
    }
    val javy = Javy(settings, platform, MutableStateFlow(va), MutableStateFlow(vpu), brainFlow, MutableStateFlow(dcm))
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
        shot(out.replace(".png", "-overlay.png"), 420, 640) {
            Box(Modifier.width(420.dp).background(Color(0xFF5A6B7A)).padding(8.dp)) {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xF00E0E14)).padding(vertical = 14.dp)) {
                    JavyPanel(javy, blobTop = true, modifier = Modifier.fillMaxWidth(), blobSize = 120.dp, onDark = true, fill = false)
                }
            }
        }
        shot(out.replace(".png", "-settings.png"), 520, 1800) { JavyApp(javy, page = jav.javy.Page.SETTINGS) }
        shot(out.replace(".png", "-customize.png"), 520, 1700) { JavyApp(javy, page = jav.javy.Page.CUSTOMIZE) }
        println("Rendered $out")
        exitProcess(0)
    }

    application {
        var dashboard by remember { mutableStateOf("background" !in opts) }
        var dashboardFocused by remember { mutableStateOf(false) }
        val s by javy.settings.collectAsState()
        val quit = { exitApplication(); exitProcess(0) }

        Tray(
            icon = remember(s.listening, s.themeColor) { trayIcon(if (s.listening) Color(s.themeColor.toInt()) else Color.Gray) },
            tooltip = "Javy" + if (s.listening) " · listening" else " · not listening",
            onAction = { dashboard = true },
            menu = {
                Item("Open Javy", onClick = { dashboard = true })
                CheckboxItem("Listening", checked = s.listening, onCheckedChange = { javy.setListening(it) })
                Separator()
                Item("Quit", onClick = { quit() })
            },
        )

        if (dashboard) Window(onCloseRequest = { dashboard = false }, title = "Javy", state = rememberWindowState(width = 520.dp, height = 860.dp)) {
            dashboardFocused = LocalWindowInfo.current.isWindowFocused
            JavyApp(javy)
        }

        Overlay(javy, hidden = dashboard && dashboardFocused)
    }
}

/** The PC's Siri-style overlay: a transparent window at the top right with the blob, your words and the answer. */
@androidx.compose.runtime.Composable
private fun Overlay(javy: Javy, hidden: Boolean) {
    val phase by javy.phase.collectAsState()
    val turns by javy.turns.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var lastActive by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { delay(300); now = System.currentTimeMillis() } }
    val working = turns.shown().firstOrNull()?.let { !it.finished } == true
    if (phase == Phase.LISTENING || phase == Phase.THINKING || working) lastActive = now
    var focused by remember { mutableStateOf(false) }
    val visible = !hidden && (now - lastActive < 9_000 || focused)

    val width = 420.dp
    val bounds = remember { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }
    val state = rememberWindowState(size = DpSize(width, Dp.Unspecified),
        position = WindowPosition((bounds.x + bounds.width).dp - width - 16.dp, (bounds.y + 16).dp))
    Window(onCloseRequest = {}, visible = visible, title = "Javy overlay", state = state, undecorated = true, transparent = true,
        alwaysOnTop = true, resizable = false) {
        focused = LocalWindowInfo.current.isWindowFocused
        Box(Modifier.width(width).padding(8.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xF00E0E14)).padding(vertical = 14.dp)) {
                JavyPanel(javy, blobTop = true, modifier = Modifier.fillMaxWidth(), blobSize = 120.dp, onDark = true, onlyRecent = true, fill = false)
            }
        }
    }
}

private fun trayIcon(c: Color): BitmapPainter {
    val img = BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    val awt = java.awt.Color(c.red, c.green, c.blue)
    g.paint = java.awt.RadialGradientPaint(32f, 32f, 30f, floatArrayOf(0f, 0.55f, 1f),
        arrayOf(java.awt.Color(255, 255, 255, 230), awt, java.awt.Color(awt.red, awt.green, awt.blue, 0)))
    g.fillOval(2, 2, 60, 60)
    g.dispose()
    return BitmapPainter(img.toComposeImageBitmap())
}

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
    val flags = setOf("background", "no-dcm", "help")
    var i = 0
    while (i < args.size) {
        val k = args[i].removePrefix("--")
        if (k in flags) { out[k] = "true"; i++ } else { out[k] = args.getOrElse(i + 1) { "" }; i += 2 }
    }
    return out
}
