package jav.javy.android

import android.app.Activity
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
        val prefs = ctx.getSharedPreferences("javy", Context.MODE_PRIVATE)
        val settings = prefs.getString("settings", null)?.let { runCatching { JavyJson.decodeFromString(JavySettings.serializer(), it) }.getOrNull() } ?: JavySettings()
        return Javy(settings, AndroidPlatform(ctx), VaHolder.engine, VpuHolder.engine, BrainHolder.brain, MutableStateFlow(DcmHolder.engine(ctx)))
            .also { javy = it }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private class AndroidPlatform(private val ctx: Context) : JavyPlatform {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    override val kind = "android"
    override val processors = listOf("auto", "npu", "cpu")
    override val brainLinked: StateFlow<Boolean?> = BrainHolder.linkFlow
        .flatMapLatest { l -> l?.engine?.linkState?.map { it.connected } ?: flowOf(null) }
        .stateIn(scope, SharingStarted.Eagerly, null)

    override fun saveSettings(s: JavySettings) {
        ctx.getSharedPreferences("javy", Context.MODE_PRIVATE).edit().putString("settings", JavyJson.encodeToString(JavySettings.serializer(), s)).apply()
        JavyService.refresh(ctx)
        runCatching { TileService.requestListeningState(ctx, ComponentName(ctx, ListenTileService::class.java)) }
    }

    override fun saveVa(c: VaConfig) = VaHolder.saveConfig(ctx, c)
    override fun saveVpu(c: VpuConfig) = VpuHolder.saveConfig(ctx, c)
    override val models by lazy {
        val npu = java.io.File(ctx.applicationInfo.nativeLibraryDir, "libggml-htp-v73.so").isFile
        jav.brain.ModelStore(jav.brain.android.BrainHolder.modelDir(ctx), if (npu) "android-npu" else "android")
    }
    override val vpuProcessors by lazy { VpuHolder.processors(ctx) }
    override fun restartVpu() { Thread { VpuHolder.restart(ctx) }.start() }

    override fun saveBrain(c: BrainConfig, restart: Boolean) {
        BrainHolder.saveConfig(ctx, c)
        if (restart) Thread { BrainHolder.restart(ctx) }.start() else BrainHolder.brain.value?.config = c
    }

    override fun openSettings() {
        ctx.startActivity(android.content.Intent(ctx, MainActivity::class.java).putExtra(EXTRA_PAGE, "settings")
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    override fun onWake() {
        if (!JavyRuntime.get(ctx).settings.value.openOnWake || Visible.any) return
        if (JavyInteractionService.showFromWake()) return
        // Not the default assistant: Android only lets this through with "display over other apps".
        runCatching {
            ctx.startActivity(android.content.Intent(ctx, AssistActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(AssistActivity.EXTRA_FROM_WAKE, true))
        }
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
                val pcm = Chime.pcm(id)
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

    @Composable
    override fun ExtraSettings() {
        val a = LocalContext.current as Activity
        var tick by remember { mutableStateOf(0) }
        Section("This phone") {
            val held = remember(tick) { AssistantRole.held(a) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Default assistant", color = Color.White, fontSize = 16.sp)
                    Text(if (held) "Javy opens when you hold the power button or use the assist gesture." else "Not set: another assistant opens.",
                        color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
                }
                if (!held) OutlinedButton({ AssistantRole.request(a); tick++ }) { Text("Set") }
            }
            var shizuku by remember { mutableStateOf(DcmHolder.shizukuEnabled(a)) }
            SwitchRow("Shizuku", "Shell-level actions (screenshots, input, closing apps). Needs the Shizuku app.", shizuku) {
                DcmHolder.setShizukuEnabled(a, it); shizuku = it
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ SpecialAccess.requestForEnabled(a) }) { Text("Permissions") }
                OutlinedButton({ SpecialAccess.openNotificationAccess(a) }) {
                    Text(if (SpecialAccess.notificationAccessGranted(a)) "What's playing ✓" else "What's playing")
                }
            }
        }
    }
}

/** Which Javy screens are showing (a wake doesn't open the overlay over Javy itself). */
object Visible {
    @Volatile var main = false
    @Volatile var assist = false
    val any get() = main || assist
}
