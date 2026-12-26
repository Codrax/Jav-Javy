package jav.javy.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jav.javy.Javy
import jav.javy.Section
import jav.javy.tr

/**
 * Settings → Shortcuts (PC, owner): one to talk, one to type, none by default. Registered with the desktop
 * ([GlobalShortcuts]: KDE's global shortcuts, GNOME's custom ones).
 */
@Composable
internal fun ShortcutsSection(javy: Javy) {
    val s by javy.settings.collectAsState()
    val status by GlobalShortcuts.status.collectAsState()
    var recording by remember { mutableStateOf<String?>(null) }   // "talk" / "type" while waiting for keys
    fun set(which: String, keys: String) {
        javy.updateSettings { if (which == "talk") it.copy(shortcutTalk = keys) else it.copy(shortcutType = keys) }
        val n = javy.settings.value
        Thread { GlobalShortcuts.apply(n.shortcutTalk, n.shortcutType, if (keys.isEmpty()) setOf(which) else emptySet()) }.apply { isDaemon = true }.start()
    }
    Section("Shortcuts") {
        if (GlobalShortcuts.desktop.isEmpty())
            Text(tr("Your desktop isn't KDE or GNOME: set a shortcut there that runs {0}", "javy --wake / javy --type"), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
        for ((which, label, keys) in listOf(Triple("talk", "Talk", s.shortcutTalk), Triple("type", "Type", s.shortcutType))) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr(label), Modifier.width(80.dp), color = Color.White, fontSize = 16.sp)
                Text(keys.ifEmpty { tr("Not set") }, Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = 10.dp, vertical = 6.dp), color = Color.White.copy(alpha = if (keys.isEmpty()) 0.5f else 1f), fontSize = 14.sp)
                Spacer(Modifier.width(8.dp))
                OutlinedButton({ recording = which }) { Text(tr("Set"), color = Color.White) }
                if (keys.isNotEmpty()) TextButton({ set(which, "") }) { Text(tr("Clear"), color = Color(0xFFFF5370)) }
            }
        }
        if (status.isNotEmpty()) Text(tr(status), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
    }
    recording?.let { which ->
        val focus = remember { FocusRequester() }
        var hint by remember { mutableStateOf<String?>(null) }
        AlertDialog({ recording = null }, containerColor = Color(0xFF17171F),
            title = { Text(tr(if (which == "talk") "Shortcut to talk" else "Shortcut to type"), color = Color.White) },
            text = {
                Column(Modifier.focusRequester(focus).focusable().onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
                    val awt = e.nativeKeyEvent as? java.awt.event.KeyEvent ?: return@onPreviewKeyEvent true
                    if (awt.keyCode == java.awt.event.KeyEvent.VK_ESCAPE && !awt.isControlDown && !awt.isAltDown && !awt.isShiftDown && !awt.isMetaDown) { recording = null; return@onPreviewKeyEvent true }
                    GlobalShortcuts.fromAwt(awt)?.let { k -> recording = null; set(which, k) } ?: run {
                        if (awt.keyCode !in setOf(java.awt.event.KeyEvent.VK_SHIFT, java.awt.event.KeyEvent.VK_CONTROL, java.awt.event.KeyEvent.VK_ALT, java.awt.event.KeyEvent.VK_META))
                            hint = tr("Use it with Ctrl, Alt, Shift or Meta (or an F key)")
                    }
                    true
                }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("Press the keys now. Esc cancels."), color = Color.White.copy(alpha = 0.8f))
                    hint?.let { Text(it, color = Color(0xFFFFB443), fontSize = 13.sp) }
                }
                LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
            },
            confirmButton = { TextButton({ recording = null }) { Text(tr("Cancel")) } })
    }
}
