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
  --config-dir <dir>   Javy's settings (default: ~/.config/javy; device identities stay in ~/.config/jav-dcm, jav-brain)
  --mic <name>         capture device (substring)
  --settings           open the settings window (otherwise: only the tray icon and the overlay)
  --wake               start listening (as if the wake word was heard)
  --say <text>         type something to Jav
  --quit               close the running Javy

Only one Javy runs: starting it again hands these options to the running one (no option = open its settings).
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
    if ("render-png" !in opts && SingleInstance.forward(args)) { println("Javy is already running: passed it on."); return }
    if ("quit" in opts) { println("Javy isn't running."); return }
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
    var vpuCfg = load(vpuFile, VpuConfig.serializer(), VpuJson, File(root, "Jav-VPU/vpu-config.json"))?.upgraded() ?: VpuConfig()
    if (vpuCfg.deviceId.isBlank()) vpuCfg = vpuCfg.copy(deviceId = host)
    val whisper = File(vpuCfg.model).let { if (it.isAbsolute) it else File(root, "Jav-VPU/models/${vpuCfg.model}") }
        .let { f -> if (!f.isFile && vpuCfg.model == jav.vpu.DEFAULT_MODEL) File(root, "Jav-VPU/models/${jav.vpu.OLD_DEFAULT_MODEL}").takeIf { it.isFile } ?: f else f }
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
        // An unknown / changed proxy certificate: refused, and the owner asked (the warning window below).
        return BrainRuntime.start(c, llm, conf, linkDir, startup, askTrust = jav.javy.ProxyTrust::ask)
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
    // The settings window: --settings, the tray's "Settings", or "Jav, open your settings" (the brain's app.settings).
    val settingsOpen = MutableStateFlow("settings" in opts)
    val settingsAsked = MutableStateFlow(0)
    val aboutOpen = MutableStateFlow(false)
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
        override fun playChime(id: String) = playPcm(Chime.pcm(id), Chime.RATE)
        override fun openSettings() { settingsOpen.value = true; settingsAsked.value++ }
        override fun quit() { Thread { Thread.sleep(2500); exitProcess(0) }.start() }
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
        javax.imageio.ImageIO.write(blobImage(true, 128), "png", File(out.replace(".png", "-icon-on.png")))
        javax.imageio.ImageIO.write(blobImage(false, 128), "png", File(out.replace(".png", "-icon-off.png")))
        println("Rendered $out")
        exitProcess(0)
    }

    // Later starts of Javy hand their options to this one.
    SingleInstance.serve { a ->
        val o = parseArgs(a)
        when {
            "quit" in o -> exitProcess(0)
            "say" in o -> javy.send(o.getValue("say"))
            "wake" in o -> javy.wake()
            else -> platform.openSettings()
        }
    }

    // The tray: native StatusNotifierItem where there's a host for it (KDE, …), else AWT's (Windows).
    fun tip(on: Boolean, quietUntil: Long = 0L) = "Javy · " + when {
        quietUntil > 0 -> "quiet until " + java.time.LocalTime.ofInstant(java.time.Instant.ofEpochMilli(quietUntil), java.time.ZoneId.systemDefault()).withNano(0)
        on -> "listening"
        else -> "not listening"
    }
    val trayItems = listOf(TrayItem("Talk") { javy.wake() }, null, TrayItem("Settings") { platform.openSettings() }, TrayItem("About") { aboutOpen.value = true }, null,
        TrayItem("Quit") { exitProcess(0) })
    val toggle = { javy.toggleListening() }
    // Tray clicks (owner): one click = talk (like the wake word), double click = listening on / off.
    val clicks = TrayClicks(onSingle = { javy.wake() }, onDouble = toggle)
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
            menu = { trayItems.forEach { if (it == null) Separator() else Item(it.label, onClick = it.onClick) } },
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
            Text("Javy", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Text("Jav, your local-first voice assistant", color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            Text("Voice activation · speech recognition · brain · device control, all on this PC. Audio never leaves it.",
                color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, textAlign = TextAlign.Center)
            Text("Model: " + (brain?.let { it.config.model.path.substringAfterLast('/').removeSuffix(".gguf") } ?: "starting…"),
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
    val visible = now - lastActive < 9_000 || focused || hovered

    val widthDp = 420
    val margin = 16
    val bounds = remember { GraphicsEnvironment.getLocalGraphicsEnvironment().maximumWindowBounds }
    Window(
        visible = visible,
        onKeyEvent = { e -> if (e.key == Key.Escape) { lastActive = 0; focused = false; true } else false },
        create = {
            ComposeWindow().apply {
                type = java.awt.Window.Type.POPUP   // X11: override-redirect
                isUndecorated = true
                isTransparent = true
                isAlwaysOnTop = true
                isAutoRequestFocus = false
                title = "Javy"
                setSize(widthDp, 220)
                setLocation(bounds.x + bounds.width - widthDp - margin, bounds.y + margin)
            }
        },
        dispose = { it.dispose() },
    ) {
        focused = LocalWindowInfo.current.isWindowFocused
        val density = LocalDensity.current.density
        Box(Modifier.fillMaxWidth().wrapContentHeight(Alignment.Top, unbounded = true)
            .onSizeChanged { sz -> val h = kotlin.math.ceil(sz.height / density).toInt().coerceAtLeast(40); if (window.height != h) window.setSize(widthDp, h) }
            .hoverable(hover).padding(8.dp)) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Color(0xF00E0E14)).padding(vertical = 14.dp)) {
                JavyPanel(javy, blobTop = true, modifier = Modifier.fillMaxWidth(), blobSize = 120.dp, onDark = true, onlyRecent = true, fill = false)
            }
        }
    }
}

/**
 * Javy's icon, a little blob like the overlay's (owner's design): green-pink while listening; dark with a red slash
 * across it when listening is off. Drawn in code (no image files), used for the tray and the settings window.
 */
private fun blobIcon(active: Boolean, size: Int = 64): BitmapPainter = BitmapPainter(blobImage(active, size).toComposeImageBitmap())

/**
 * `--icons <app-android/src/main/res>`: Javy's launcher icon from the same blob (owner: the app icon is the blob).
 * Adaptive icon: dark background + the blob as foreground (inside the 66/108 safe zone) + a monochrome silhouette
 * for themed icons; plain round PNGs for older launchers.
 */
private fun writeAndroidIcons(res: File) {
    val densities = listOf("mdpi" to 1f, "hdpi" to 1.5f, "xhdpi" to 2f, "xxhdpi" to 3f, "xxxhdpi" to 4f)
    fun canvas(px: Int, blobPx: Int, mono: Boolean): BufferedImage {
        val out = BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB)
        val blob = blobImage(true, blobPx)
        if (mono) for (y in 0 until blobPx) for (x in 0 until blobPx) {
            val a = blob.getRGB(x, y) ushr 24
            blob.setRGB(x, y, (a shl 24) or 0xFFFFFF)
        }
        val g = out.createGraphics()
        g.drawImage(blob, (px - blobPx) / 2, (px - blobPx) / 2, null)
        g.dispose()
        return out
    }
    for ((d, f) in densities) {
        val dir = File(res, "mipmap-$d").apply { mkdirs() }
        val fg = (108 * f).toInt()
        val blob = (78 * f).toInt()   // the blob's body is 56/64 of the image: ~68 dp across, inside the safe zone
        javax.imageio.ImageIO.write(canvas(fg, blob, false), "png", File(dir, "ic_launcher_foreground.png"))
        javax.imageio.ImageIO.write(canvas(fg, blob, true), "png", File(dir, "ic_launcher_monochrome.png"))
        javax.imageio.ImageIO.write(blobImage(true, (48 * f).toInt()), "png", File(dir, "ic_launcher.png"))
    }
    File(res, "mipmap-anydpi-v26").mkdirs()
    val adaptive = """<?xml version="1.0" encoding="utf-8"?>
<!-- Generated by app-desktop with the icons option: the same blob as the PC tray. -->
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/javy_icon_background"/>
    <foreground android:drawable="@mipmap/ic_launcher_foreground"/>
    <monochrome android:drawable="@mipmap/ic_launcher_monochrome"/>
</adaptive-icon>
"""
    File(res, "mipmap-anydpi-v26/ic_launcher.xml").writeText(adaptive)
    File(res, "values/icon_colors.xml").writeText("""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="javy_icon_background">#FF120F1C</color>
</resources>
""")
    println("Icons written to $res")
}

internal fun blobImage(active: Boolean, size: Int): BufferedImage {
    val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
    g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
    val f = size / 64f
    fun c(rgb: Int, a: Int) = java.awt.Color((rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF, a)
    fun lobe(cx: Float, cy: Float, r: Float, rgb: Int, a: Int) {
        g.paint = java.awt.RadialGradientPaint(cx * f, cy * f, r * f, floatArrayOf(0f, 0.6f, 1f), arrayOf(c(rgb, a), c(rgb, a * 2 / 3), c(rgb, 0)))
        g.fill(java.awt.geom.Ellipse2D.Float((cx - r) * f, (cy - r) * f, 2 * r * f, 2 * r * f))
    }
    val body = java.awt.geom.Ellipse2D.Float(4 * f, 4 * f, 56 * f, 56 * f)
    if (active) {
        g.clip = body
        g.paint = java.awt.RadialGradientPaint(32 * f, 32 * f, 30 * f, floatArrayOf(0f, 1f), arrayOf(c(0x1E1A2E, 255), c(0x120F1C, 255)))
        g.fill(body)
        lobe(22f, 24f, 30f, 0x2EE59D, 255)   // green
        lobe(44f, 42f, 30f, 0xFF4FA3, 255)   // pink
        lobe(40f, 18f, 18f, 0x9B7BFF, 170)   // a touch of violet where they meet
        lobe(26f, 22f, 12f, 0xFFFFFF, 150)   // highlight
        g.clip = null
    } else {
        g.paint = java.awt.RadialGradientPaint(26 * f, 24 * f, 34 * f, floatArrayOf(0f, 1f), arrayOf(c(0x4A4A57, 255), c(0x1C1C24, 255)))
        g.fill(body)
        g.paint = c(0x000000, 90); g.stroke = java.awt.BasicStroke(1.5f * f); g.draw(body)
        // The slash: a dark edge under the red so it reads on light and dark panels.
        val slash = java.awt.geom.Line2D.Float(12 * f, 52 * f, 52 * f, 12 * f)
        g.paint = c(0x1C1C24, 255); g.stroke = java.awt.BasicStroke(11 * f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND); g.draw(slash)
        g.paint = c(0xF2414B, 255); g.stroke = java.awt.BasicStroke(6.5f * f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND); g.draw(slash)
    }
    g.dispose()
    return img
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
    val flags = setOf("settings", "wake", "quit", "background", "no-dcm", "help")
    var i = 0
    while (i < args.size) {
        val k = args[i].removePrefix("--")
        if (k in flags) { out[k] = "true"; i++ } else { out[k] = args.getOrElse(i + 1) { "" }; i += 2 }
    }
    return out
}
