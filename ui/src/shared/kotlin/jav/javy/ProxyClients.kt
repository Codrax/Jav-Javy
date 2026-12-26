package jav.javy

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import jav.brain.ProxyAdmin
import jav.brain.ProxyClient
import kotlinx.coroutines.launch

private val Lime = Color(0xFFA3E635)
private val Bad = Color(0xFFEF4444)
private val Err = Color(0xFFFF6B6B)

/**
 * Settings → Proxy → Clients (owner): the devices in the proxy's cap.conf, online or not; remove one, or add one from
 * its pairing block (what the DCM prints on first start). Needs the proxy's password, held only while this is open.
 * [own] = this device's uuids (marked, and removing them says what happens).
 */
@Composable
internal fun ProxyClientsDialog(url: String, fingerprint: String, own: Map<String, String>, onDismiss: () -> Unit) {
    var admin by remember { mutableStateOf<ProxyAdmin?>(null) }
    var clients by remember { mutableStateOf<List<ProxyClient>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var removing by remember { mutableStateOf<ProxyClient?>(null) }
    var adding by remember { mutableStateOf(false) }
    var block by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { admin?.close() } }

    fun run(work: suspend (ProxyAdmin) -> Unit) {
        val a = admin ?: return
        if (busy) return
        busy = true; error = null; note = null
        scope.launch {
            try { work(a); clients = a.list() } catch (e: Exception) { error = ProxyAdmin.message(e) }
            busy = false
        }
    }
    fun login() {
        if (pw.isEmpty() || busy) return
        busy = true; error = null
        scope.launch {
            val a = ProxyAdmin(url, fingerprint, pw)
            try { clients = a.list(); admin = a; pw = "" } catch (e: Exception) { a.close(); error = ProxyAdmin.message(e) }
            busy = false
        }
    }

    Dialog(onDismissRequest = { if (!busy) onDismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(16.dp).widthIn(max = 520.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(CardBg)
            .padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Proxy clients"), color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
                else if (admin != null) IconButton({ run { } }) { Icon(Icons.Filled.Refresh, tr("Refresh"), tint = Color.White) }
            }
            if (admin == null) {
                Text(tr("The proxy's password. It isn't saved."), color = Color.White.copy(alpha = 0.8f), fontSize = 14.sp)
                OutlinedTextField(pw, { pw = it; error = null }, Modifier.fillMaxWidth(), label = { Text(tr("Password")) }, singleLine = true,
                    enabled = !busy, visualTransformation = PasswordVisualTransformation(), isError = error != null,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { login() }))
            } else {
                val list = clients.orEmpty().sortedWith(compareBy({ !it.connected }, { it.name.lowercase() }))
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (list.isEmpty()) Text(tr("No clients yet"), color = Color.White.copy(alpha = 0.5f), fontSize = 14.sp)
                    list.forEach { c -> ClientRow(c, own[c.uuid], enabled = !busy) { removing = c } }
                }
                if (adding) {
                    OutlinedTextField(block, { block = it; error = null }, Modifier.fillMaxWidth().heightIn(min = 110.dp),
                        label = { Text(tr("The device's pairing block ([uuid], name=, key=)")) }, enabled = !busy)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button({
                            val parsed = ProxyAdmin.parseBlock(block)
                            if (parsed == null) error = tr("No uuid and key in it")
                            else run { a ->
                                val r = a.add(parsed.first, parsed.second, parsed.third)
                                note = tr(when (r) { "added" -> "Added"; "updated" -> "Updated"; else -> "Already there" })
                                block = ""; adding = false
                            }
                        }, enabled = block.isNotBlank() && !busy, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) { Text(tr("Add")) }
                        TextButton({ adding = false; block = "" }, enabled = !busy) { Text(tr("Cancel"), color = Color.White) }
                    }
                } else TextButton({ adding = true; note = null }, enabled = !busy) { Text("+ " + tr("Add a client"), color = Color.White) }
            }
            error?.let { Text(it, color = Err, fontSize = 13.sp) }
            note?.let { Text(it, color = Lime, fontSize = 13.sp) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton({ onDismiss() }, enabled = !busy) { Text(tr(if (admin == null) "Cancel" else "Close"), color = Color.White) }
                if (admin == null) {
                    Spacer(Modifier.width(8.dp))
                    Button({ login() }, enabled = pw.isNotEmpty() && !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) { Text(tr("Log in")) }
                }
            }
        }
    }

    removing?.let { c ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { removing = null },
            containerColor = CardBg, titleContentColor = Color.White, textContentColor = Color.White.copy(alpha = 0.8f),
            title = { Text(tr("Remove {0}?", c.name)) },
            text = {
                Text(if (own[c.uuid] != null) tr("This is {0}. It stops working through the proxy until you pair it again (Save & connect).", tr(own[c.uuid]!!))
                    else tr("It can't use the proxy any more until it's added again."), fontSize = 14.sp)
            },
            confirmButton = {
                Button({ removing = null; run { a -> a.remove(c.uuid); note = tr("Removed {0}", c.name) } },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF8E1018), contentColor = Color.White)) { Text(tr("Remove")) }
            },
            dismissButton = { TextButton({ removing = null }) { Text(tr("Cancel"), color = Color.White) } },
        )
    }
}

@Composable
private fun ClientRow(c: ProxyClient, own: String?, enabled: Boolean, onRemove: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.06f))
        .padding(start = 14.dp, top = 8.dp, bottom = 8.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).clip(CircleShape).background(if (c.connected) Lime else Bad))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(c.name, color = Color.White, fontSize = 15.sp, maxLines = 1)
            val sub = listOfNotNull(
                own?.let { tr(it) },
                c.platform,
                c.deviceName?.takeIf { it != c.name },
                if (c.connected) tr("online") else tr("offline"),
                c.uuid.take(8),
            ).joinToString(" · ")
            Text(sub, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, maxLines = 1)
            // What it offers (owner): the capabilities it announced; the proxy only knows them while it's online.
            Text(if (c.capabilities.isNotEmpty()) c.capabilities.sorted().joinToString(", ")
                 else tr(if (c.connected) "No capabilities" else "Capabilities show when it's online"),
                color = Color.White.copy(alpha = if (c.capabilities.isNotEmpty()) 0.75f else 0.4f), fontSize = 12.sp, lineHeight = 16.sp)
        }
        IconButton(onRemove, enabled = enabled) { Icon(Icons.Filled.Delete, tr("Remove"), tint = Color.White.copy(alpha = if (enabled) 0.8f else 0.3f)) }
    }
}
