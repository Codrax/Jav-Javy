package jav.javy.android

import jav.javy.tr
import androidx.compose.ui.graphics.asImageBitmap
import android.app.Activity
import android.content.Intent
import android.content.ComponentName
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.service.quicksettings.TileService
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jav.brain.BrainConfig
import jav.brain.android.BrainHolder
import jav.dcm.android.DcmHolder
import jav.dcm.android.SpecialAccess
import jav.javy.Chime
import jav.javy.Javy
import jav.javy.JavyJson
import jav.javy.JavyPlatform
import jav.javy.JavySettings
import jav.javy.Section
import jav.javy.SwitchRow
import jav.va.VaConfig
import jav.vpu.VpuConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import jav.va.android.EngineHolder as VaHolder
import jav.vpu.android.EngineHolder as VpuHolder

/** One Javy per process: the UI's view of the bundled modules (their holders own the engines). */
object JavyRuntime {
    @Volatile private var javy: Javy? = null

    @Synchronized
    fun get(context: Context): Javy {
        javy?.let { return it }
        val ctx = context.applicationContext
        // Javy's own device-control capabilities, before the engine is made (MainActivity can get here before the service).
        DcmHolder.extraCapabilities = { listOf(jav.javy.VoiceCapability()) }
        // Search pictures: decoded with BitmapFactory, opened from the cache folder in the image viewer (FileProvider).
        jav.javy.Pictures.decode = { b -> android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap() }
        jav.javy.Pictures.dir = java.io.File(ctx.cacheDir, "pictures").also { it.mkdirs() }
        jav.javy.Pictures.clean()
        jav.javy.Pictures.open = { f ->
            val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".pictures", f)
            val type = "image/" + f.extension.replace("jpg", "jpeg")
            val i = android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, type)
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { (Visible.activity?.get() ?: ctx).startActivity(i) }
        }
        val prefs = ctx.getSharedPreferences("javy", Context.MODE_PRIVATE)
        val saved = prefs.getString("settings", null)?.let { runCatching { JavyJson.decodeFromString(JavySettings.serializer(), it) }.getOrNull() } ?: JavySettings()
        // Android's per-app language (app info → Language) wins over what Javy saved; the first time, Javy's own pick
        // goes to Android instead (it was only kept by Javy before).
        if (!prefs.getBoolean("languageToAndroid", false)) {
            if (saved.uiLanguage.isNotBlank()) AppLanguage.set(ctx, saved.uiLanguage)
            prefs.edit().putBoolean("languageToAndroid", true).apply()
        }
        val settings = AppLanguage.get(ctx)?.let { saved.copy(uiLanguage = it) } ?: saved
        return Javy(settings, AndroidPlatform(ctx), VaHolder.engine, VpuHolder.engine, BrainHolder.brain, MutableStateFlow(DcmHolder.engine(ctx)),
            jav.output.android.OutputHolder.engine)
            .also { javy = it }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private class AndroidPlatform(private val ctx: Context) : JavyPlatform {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    override val kind = "android"
    override fun saveOutput(c: jav.output.OutputConfig) = jav.output.android.OutputHolder.saveConfig(ctx, c)
    override val processors = listOf("auto", "npu", "cpu")
    override val brainLinked: StateFlow<Boolean?> = BrainHolder.linkFlow
        .flatMapLatest { l -> l?.engine?.linkState?.map { it.connected } ?: flowOf(null) }
        .stateIn(scope, SharingStarted.Eagerly, null)
    override suspend fun pairProxy(url: String, fingerprint: String, password: String): String? =
        jav.brain.ProxyPairing.pair(url, fingerprint, password,
            listOf(jav.brain.ProxyPairing.linkIdentity(java.io.File(ctx.filesDir, "link"), BrainHolder.brain.value?.config?.deviceId ?: android.os.Build.MODEL),
                DcmHolder.engine(ctx).config.value),
            BrainHolder.askTrust)

    override fun saveSettings(s: JavySettings) {
        ctx.getSharedPreferences("javy", Context.MODE_PRIVATE).edit().putString("settings", JavyJson.encodeToString(JavySettings.serializer(), s)).apply()
        JavyService.refresh(ctx)
        runCatching { TileService.requestListeningState(ctx, ComponentName(ctx, ListenTileService::class.java)) }
    }

    // Voice notes (owner): Recordings/Voice Notes on the phone; other audio (m4a, mp3, ogg…) decoded with MediaCodec.
    override val home: java.io.File get() = android.os.Environment.getExternalStorageDirectory()
    override val voiceNotesDir: java.io.File get() = java.io.File(home, "Recordings/Voice Notes")
    override fun decodeAudio(f: java.io.File): FloatArray? = AudioDecode.decode(f)
    override fun encodeAudio(wav: java.io.File): java.io.File? = AudioEncode.m4a(wav)
    override val voiceNotices: jav.javy.VoiceNoteNotices by lazy { VoiceNoteNotifications(ctx) }

    override fun saveVa(c: VaConfig) = VaHolder.saveConfig(ctx, c)
    override fun saveVpu(c: VpuConfig) = VpuHolder.saveConfig(ctx, c)
    override val models by lazy {
        val npu = java.io.File(ctx.applicationInfo.nativeLibraryDir, "libggml-htp-v73.so").isFile
        jav.brain.ModelStore(jav.brain.android.BrainHolder.modelDir(ctx), if (npu) "android-npu" else "android")
    }
    override val vpuProcessors by lazy { VpuHolder.processors(ctx) }
    override val speechModels get() = VpuHolder.speechModels(ctx)
    override fun setAppLanguage(code: String) = AppLanguage.set(ctx, code)
    override fun restartVpu() { Thread { VpuHolder.restart(ctx) }.start() }

    override fun saveBrain(c: BrainConfig, restart: Boolean) {
        BrainHolder.saveConfig(ctx, c)
        if (restart) Thread { BrainHolder.restart(ctx) }.start() else BrainHolder.brain.value?.config = c
    }

    override suspend fun pickTextFile(): String? = (Visible.activity?.get() as? MainActivity)?.pickText()
    override val version: String get() = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty()
    override suspend fun pickAttachment(kind: String) = PickActivity.get(ctx, kind)
    override val hasCamera: Boolean get() = ctx.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_CAMERA_ANY)
    override suspend fun takePhoto() = PickActivity.get(ctx, "camera")
    // "Navigate to …" (owner: the default map app): geo: with the place's name as the pin.
    override fun navigate(lat: Double, lon: Double, name: String) {
        val uri = android.net.Uri.parse("geo:$lat,$lon?q=$lat,$lon(" + android.net.Uri.encode(name) + ")")
        runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { openUrl("https://www.openstreetmap.org/directions?route=%3B$lat%2C$lon") }
    }
    override fun toast(text: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            lastToast?.cancel()
            lastToast = android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_SHORT).also { it.show() }
        }
    }
    private var lastToast: android.widget.Toast? = null
    override fun openUrl(url: String) {
        runCatching { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
    // Android's save picker, from whichever Javy screen is in front (the overlay too).
    override suspend fun saveTextFile(name: String, text: String): Boolean {
        val a = Visible.activity?.get() as? androidx.activity.ComponentActivity ?: return false
        val d = kotlinx.coroutines.CompletableDeferred<android.net.Uri?>()
        Visible.picking++
        val launcher = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            a.activityResultRegistry.register("jav-save-${System.nanoTime()}",
                androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/plain")) { d.complete(it) }
                .also { it.launch(name) }
        }
        val uri = try { d.await() } finally { Visible.picking--; kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { launcher.unregister() } } ?: return false
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { a.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } != null }.getOrDefault(false)
        }
    }

    override fun openSettings() {
        ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).putExtra(EXTRA_PAGE, "settings")
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    override fun onWake() {
        if (!JavyRuntime.get(ctx).settings.value.openOnWake) return
        if (Visible.any || Visible.home) { android.util.Log.d("Javy", "wake: already on screen"); return }
        fun direct(why: String) {
            // Android only lets this through with "display over other apps" (or while Javy is in front).
            val r = runCatching {
                ctx.startActivity(android.content.Intent(ctx, AssistActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(AssistActivity.EXTRA_FROM_WAKE, true))
            }
            android.util.Log.i("Javy", "wake: opening the overlay directly ($why): ${r.exceptionOrNull()?.message ?: "ok"}")
        }
        if (!JavyInteractionService.showFromWake()) { direct("not bound as the assistant"); return }
        android.util.Log.d("Javy", "wake: asked Android to show the assistant")
        // showSession reports success even when nothing shows (owner: sometimes no overlay on a voice wake, e.g. while
        // Android reconnects to the assistant after an update): if it isn't on screen soon, open it directly.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (!Visible.any && System.currentTimeMillis() - JavyRuntime.get(ctx).wokeAt.value < 10_000) direct("the assistant session didn't show it")
        }, 1_500)
    }

    override fun quit() {
        Thread {
            Thread.sleep(2500)
            ctx.stopService(android.content.Intent(ctx, JavyService::class.java))
            android.os.Process.killProcess(android.os.Process.myPid())
        }.start()
    }

    override fun playChime(id: String) {
        Thread {
            runCatching {
                val pcm = Chime.scaled(id)
                val track = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(Chime.RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(pcm.size * 2).build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(pcm.size * 1000L / Chime.RATE + 150)
                track.release()
            }
        }.start()
    }

    override fun fixCapability(id: String, reason: String?): Boolean {
        val a = Visible.activity?.get() ?: return false
        val r = reason.orEmpty()
        when {
            // Files: Android's own "All files access" page for Javy (no Shizuku needed).
            id == "filesystem" && android.os.Build.VERSION.SDK_INT >= 30 && !android.os.Environment.isExternalStorageManager() ->
                runCatching { a.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, android.net.Uri.parse("package:${a.packageName}"))) }
                    .onFailure { a.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
            "turn it on" in r -> DcmHolder.setShizukuEnabled(a, true)
            "isn't running" in r -> a.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let { a.startActivity(it) }
                ?: return false
            "hasn't allowed" in r -> jav.dcm.android.ShizukuShell.requestPermission()
            // Its own permissions (owner: "Allow" didn't open the prompt); app info when Android won't ask again.
            SpecialAccess.requestFor(a, id) -> {}
            "notification access" in r -> SpecialAccess.openNotificationAccess(a)
            "notifications are blocked" in r -> a.startActivity(Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, a.packageName))
            else -> SpecialAccess.requestForEnabled(a)
        }
        return true
    }

    /** Tasks.org (capability "android"): the list new tasks go to (owner: "next to the Tasks.org permission"). */
    @Composable
    override fun CapabilityExtra(id: String) {
        if (id == "calendar") { CalendarPicker(); return }
        if (id == "contacts") { ContactsPicker(); return }
        if (id != "android") return
        var lists by remember { mutableStateOf(emptyList<jav.dcm.android.TasksOrg.TaskList>()) }
        var chosen by remember { mutableStateOf(jav.dcm.android.TasksOrg.defaultList(ctx)) }
        var open by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { lists = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { jav.dcm.android.TasksOrg.writableLists(ctx) } }
        if (lists.isEmpty()) return
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(start = 12.dp)) {
            Text(tr("New tasks go to"), color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            androidx.compose.foundation.layout.Box {
                androidx.compose.material3.TextButton({ open = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
                    Text(lists.firstOrNull { it.id == chosen }?.title ?: tr("The list I use most") + "  ▾", color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                androidx.compose.material3.DropdownMenu(open, { open = false }) {
                    androidx.compose.material3.DropdownMenuItem({ Text(tr("The list I use most")) }, { chosen = 0L; jav.dcm.android.TasksOrg.setDefaultList(ctx, 0L); open = false })
                    for (l in lists) androidx.compose.material3.DropdownMenuItem({ Text(l.title) }, { chosen = l.id; jav.dcm.android.TasksOrg.setDefaultList(ctx, l.id); open = false })
                }
            }
        }
    }

    /** The calendar new events go to (owner: a default, unless another one is named). */
    @Composable
    private fun CalendarPicker() {
        var cals by remember { mutableStateOf(emptyList<jav.dcm.android.PhoneCalendar.Cal>()) }
        var chosen by remember { mutableStateOf(jav.dcm.android.PhoneCalendar.defaultCalendar(ctx)) }
        var open by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { cals = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { jav.dcm.android.PhoneCalendar.writableCalendars(ctx) } }
        if (cals.isEmpty()) return
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(start = 12.dp)) {
            Text(tr("New events go to"), color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            androidx.compose.foundation.layout.Box {
                androidx.compose.material3.TextButton({ open = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
                    Text(cals.firstOrNull { it.id == chosen }?.name ?: tr("The main calendar") + "  ▾", color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                androidx.compose.material3.DropdownMenu(open, { open = false }) {
                    androidx.compose.material3.DropdownMenuItem({ Text(tr("The main calendar")) }, { chosen = 0L; jav.dcm.android.PhoneCalendar.setDefaultCalendar(ctx, 0L); open = false })
                    for (c in cals) androidx.compose.material3.DropdownMenuItem({ Text(if (c.account.isNotBlank() && c.account != c.name) "${c.name}  ·  ${c.account}" else c.name) },
                        { chosen = c.id; jav.dcm.android.PhoneCalendar.setDefaultCalendar(ctx, c.id); open = false })
                }
            }
        }
    }

    /** The contacts list new contacts go to (owner: like the calendar's). */
    @Composable
    private fun ContactsPicker() {
        var lists by remember { mutableStateOf(emptyList<jav.dcm.android.PhoneContacts.Book>()) }
        var chosen by remember { mutableStateOf(jav.dcm.android.PhoneContacts.defaultList(ctx)) }
        var open by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { lists = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { jav.dcm.android.PhoneContacts.lists(ctx).map { it.first } }.getOrDefault(emptyList()) } }
        if (lists.isEmpty()) return
        androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(start = 12.dp)) {
            Text(tr("New contacts go to"), color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            androidx.compose.foundation.layout.Box {
                androidx.compose.material3.TextButton({ open = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp, vertical = 4.dp)) {
                    Text(lists.firstOrNull { it.key == chosen }?.label ?: tr("The list I use most") + "  ▾", color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
                androidx.compose.material3.DropdownMenu(open, { open = false }) {
                    androidx.compose.material3.DropdownMenuItem({ Text(tr("The list I use most")) }, { chosen = ""; jav.dcm.android.PhoneContacts.setDefaultList(ctx, ""); open = false })
                    for (l in lists) androidx.compose.material3.DropdownMenuItem({ Text(l.label) }, { chosen = l.key; jav.dcm.android.PhoneContacts.setDefaultList(ctx, l.key); open = false })
                }
            }
        }
    }

    @Composable
    override fun ExtraSettings() {
        val a = LocalContext.current as Activity
        var tick by remember { mutableStateOf(0) }
        Section("This phone") {
            val held = remember(tick) { AssistantRole.held(a) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    jav.javy.Findable("Default assistant") { Text(tr("Default assistant"), color = Color.White, fontSize = 16.sp) }
                    Text(if (held) tr("Javy opens when you hold the power button or use the assist gesture.") else tr("Not set: another assistant opens."),
                        color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
                }
                if (!held) OutlinedButton({ AssistantRole.request(a); tick++ }) { Text(tr("Set")) }
            }
            // On only when it really works: enabled here, the Shizuku app running, and it allowed Javy (owner: the switch
            // showed on while Shizuku hadn't allowed Javy, and everything needing it was greyed out).
            var poll by remember { mutableStateOf(0) }
            LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1_500); poll++ } }
            val enabled = remember(poll, tick) { DcmHolder.shizukuEnabled(a) }
            val problem = remember(poll, tick) { jav.dcm.android.ShizukuShell.problem(enabled) }
            SwitchRow("Shizuku", if (enabled && problem != null) problem.replaceFirstChar { it.uppercase() } else tr("Screenshots, input, locking, closing apps"),
                enabled && problem == null) { on ->
                if (on && enabled && problem != null && "isn't running" in problem)
                    a.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let { a.startActivity(it) }
                DcmHolder.setShizukuEnabled(a, on); tick++
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ SpecialAccess.requestForEnabled(a) }) { Text(tr("Permissions")) }
                OutlinedButton({ SpecialAccess.openNotificationAccess(a) }) {
                    Text(if (SpecialAccess.notificationAccessGranted(a)) tr("What's playing ✓") else tr("What's playing"))
                }
            }
        }
    }
}

/** Which Javy screens are showing (a wake doesn't open the overlay over Javy itself). */
object Visible {
    /** The Javy screen in front (Settings' "Allow" buttons open other screens from it). */
    @Volatile var activity: java.lang.ref.WeakReference<Activity>? = null
    @Volatile var main = false
    @Volatile var assist = false
    /** Javy's home screen is on screen (started, on its Home page): a wake there stays there, no overlay (owner). */
    @Volatile var homeShown = false
    @Volatile var homePage = true
    val home get() = homeShown && homePage
    /** Javy's own picker or save screen is open over the overlay (it isn't left then). */
    @Volatile var picking = 0
    val any get() = main || assist
}
