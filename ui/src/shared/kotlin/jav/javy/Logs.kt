package jav.javy

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.flowOf

/** One line of any module's log, for the Logs page. */
private data class Line(val time: Long, val module: String, val level: String, val message: String)

private val MODULES = listOf("all" to "All", "va" to "Voice activation", "vpu" to "Speech", "brain" to "Brain", "dcm" to "Device control")

/**
 * Settings → View logs (owner): what voice activation, speech recognition, the brain and device control logged lately
 * (their in-memory logs; nothing is written to disk), newest first. Selectable, and "Copy" copies what's shown.
 */
@Composable
internal fun LogsScreen(javy: Javy, onBack: () -> Unit) = Screen("Logs", onBack) {
    val va by javy.va.collectAsState(); val vpu by javy.vpu.collectAsState()
    val brain by javy.brain.collectAsState(); val dcm by javy.dcm.collectAsState()
    val vaLog by remember(va) { va?.log ?: flowOf(emptyList()) }.collectAsState(emptyList())
    val vpuLog by remember(vpu) { vpu?.log ?: flowOf(emptyList()) }.collectAsState(emptyList())
    val brainLog by remember(brain) { brain?.log ?: flowOf(emptyList()) }.collectAsState(emptyList())
    val dcmLog by remember(dcm) { dcm?.log ?: flowOf(emptyList()) }.collectAsState(emptyList())
    var module by remember { mutableStateOf("all") }
    var debug by remember { mutableStateOf(false) }
    @Suppress("DEPRECATION") val clip = androidx.compose.ui.platform.LocalClipboardManager.current

    val lines = remember(vaLog, vpuLog, brainLog, dcmLog, module, debug) {
        (vaLog.map { Line(it.time, "va", it.level.name, it.message) } + vpuLog.map { Line(it.time, "vpu", it.level.name, it.message) } +
            brainLog.map { Line(it.time, "brain", it.level.name, it.message) } + dcmLog.map { Line(it.time, "dcm", it.level.name, it.message) })
            .filter { (module == "all" || it.module == module) && (debug || it.level != "DEBUG") }
            .sortedByDescending { it.time }.take(400)
    }
    fun text(l: Line): String {
        val t = java.time.Instant.ofEpochMilli(l.time).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
        return "%02d:%02d:%02d %-5s %-5s %s".format(t.hour, t.minute, t.second, l.level, l.module, l.message)
    }

    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((id, label) in MODULES) {
            val on = module == id
            Text(tr(label), color = if (on) Color.Black else Color.White, fontSize = 14.sp,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else CardBg).clickable { module = id }
                    .padding(horizontal = 14.dp, vertical = 8.dp))
        }
    }
    SwitchRow("Show debug lines", null, debug) { debug = it }
    OutlinedButton({ clip.setText(AnnotatedString(lines.joinToString("\n") { text(it) })) }) { Text(tr("Copy"), color = Color.White) }
    if (lines.isEmpty()) Text(tr("Nothing logged yet."), color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
    else SelectionContainer {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(CardBg).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (l in lines) Text(text(l), fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp,
                color = when (l.level) { "ERROR" -> Color(0xFFFF8A80); "WARN" -> Color(0xFFFFD180); "DEBUG" -> Color.White.copy(alpha = 0.5f); else -> Color.White })
        }
    }
}
