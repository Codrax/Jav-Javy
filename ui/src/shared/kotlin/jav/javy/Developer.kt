package jav.javy

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/**
 * The developer page (owner: "a debug menu under logs … enabled after 5 taps on the version"): the support banner on
 * demand, any action run by hand, the proxy's devices and clients, one-tap messages to the other Javs, the modules' state.
 */
@Composable
internal fun DeveloperScreen(javy: Javy, onBack: () -> Unit) = Screen("Developer", onBack) {
    val s by javy.settings.collectAsState()
    val brain by javy.brain.collectAsState()
    val scope = rememberCoroutineScope()
    @Suppress("DEPRECATION") val clip = androidx.compose.ui.platform.LocalClipboardManager.current
    val dim = Color.White.copy(alpha = 0.6f)
    fun date(ms: Long) = if (ms <= 0) "—" else java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
        .toLocalDateTime().withNano(0).toString().replace('T', ' ')

    // ---- the support banner
    Section("Support banner") {
        Text(tr("First used: {0}", date(s.firstUsedAt)), color = dim, fontSize = 13.sp)
        Text(tr("Next shown: {0}", if (Support.due(s)) tr("now") else date(maxOf(s.supportNextAt, s.firstUsedAt + 3 * 24 * 3600_000L))), color = dim, fontSize = 13.sp)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({
                // Due from now on: the next app open shows it (the phone's home card too), Settings at once.
                javy.updateSettings { it.copy(firstUsedAt = System.currentTimeMillis() - 4 * 24 * 3600_000L, supportNextAt = 0, supportCardNextAt = 0) }
            }) { Text(tr("Show it on the next open"), color = Color.White) }
            OutlinedButton({ javy.updateSettings { it.copy(firstUsedAt = System.currentTimeMillis(), supportNextAt = 0, supportCardNextAt = 0) } }) {
                Text(tr("Reset the 3 days"), color = Color.White)
            }
        }
    }

    val b = brain
    if (b == null) {
        Text(tr("The brain isn't running."), color = dim, fontSize = 14.sp)
    } else {
        val devices by b.devices.collectAsState()
        LaunchedEffect(b) { b.refreshDevices(force = true) }
        val all = remember(devices) { b.devicesWithSelf() }

        // ---- run an action by hand
        Section("Run an action") {
            var device by remember(all) { mutableStateOf(all.firstOrNull()?.name.orEmpty()) }
            val dev = all.firstOrNull { it.name == device }
            val actions = dev?.actions.orEmpty().sorted()
            var action by remember(device) { mutableStateOf(actions.firstOrNull().orEmpty()) }
            var args by remember(action) {
                mutableStateOf(jav.brain.ActionHints.stringArgs[action].orEmpty()
                    .joinToString(",\n  ", "{", "}", transform = { "\"$it\": \"\"" }).let { if (it == "{}") "{}" else it.replace("{", "{\n  ").replace("}", "\n}") })
            }
            var result by remember { mutableStateOf("") }
            var running by remember { mutableStateOf(false) }
            if (all.isEmpty()) Text(tr("No devices yet."), color = dim, fontSize = 14.sp)
            else {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dropdown(all.map { it.name }, device, label = { it }) { device = it }
                    if (actions.isNotEmpty()) Dropdown(actions, action, label = { it }) { action = it }
                }
                jav.brain.ActionHints.args[action]?.let { Text(it, color = dim, fontSize = 12.sp, lineHeight = 16.sp) }
                OutlinedTextField(args, { args = it }, Modifier.fillMaxWidth(), label = { Text(tr("Arguments (JSON)")) },
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, color = Color.White))
                OutlinedButton({
                    running = true; result = ""
                    scope.launch {
                        result = try {
                            val json = kotlinx.serialization.json.Json.parseToJsonElement(args.ifBlank { "{}" }) as kotlinx.serialization.json.JsonObject
                            val r = b.runByHand(jav.brain.PlannedAction(device, action, json))
                            (if (r.ok) "OK" else "FAILED: ${r.error}") + (r.data?.let { "\n" + DevJson.encodeToString(kotlinx.serialization.json.JsonObject.serializer(), it) } ?: "")
                        } catch (e: Exception) { "Error: ${e.message}" }
                        running = false
                    }
                }, enabled = !running && action.isNotBlank()) { Text(if (running) tr("Running…") else tr("Run"), color = Color.White) }
                if (result.isNotBlank()) Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.35f))
                    .clickable { clip.setText(androidx.compose.ui.text.AnnotatedString(result)) }.padding(12.dp)) {
                    Text(result.take(6000), color = Color.White.copy(alpha = 0.85f), fontSize = 12.sp, fontFamily = FontFamily.Monospace, lineHeight = 16.sp)
                }
            }
        }

        // ---- the other Javs
        val javs = devices.filter { it.kind == "Jav" && it.connected && "ai.tell" in it.actions }
        Section("Message the other Javs") {
            var msg by remember { mutableStateOf("Hello from the developer page") }
            var sent by remember { mutableStateOf("") }
            if (javs.isEmpty()) Text(tr("No other Jav is online."), color = dim, fontSize = 14.sp)
            else {
                OutlinedTextField(msg, { msg = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Message")) })
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (j in javs) Text(j.name, color = Color.White, fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(CardBg).clickable {
                            scope.launch {
                                val r = b.runByHand(jav.brain.PlannedAction(j.name, "ai.tell",
                                    kotlinx.serialization.json.buildJsonObject { put("text", kotlinx.serialization.json.JsonPrimitive(msg)) }))
                                sent = if (r.ok) tr("Sent to {0}", j.name) else "${j.name}: ${r.error}"
                            }
                        }.padding(horizontal = 14.dp, vertical = 8.dp))
                }
                if (sent.isNotBlank()) Text(sent, color = dim, fontSize = 13.sp)
            }
        }

        // ---- devices and clients of the proxy
        Section("Devices and clients", trailing = {
            Text(tr("Refresh"), color = Color.White, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(50)).background(CardBg)
                .clickable { scope.launch { b.refreshDevices(force = true) } }.padding(horizontal = 12.dp, vertical = 6.dp))
        }) {
            if (devices.isEmpty()) Text(tr("None: no proxy, or it isn't reachable."), color = dim, fontSize = 14.sp)
            for (d in devices.sortedWith(compareByDescending<jav.brain.DeviceInfo> { it.connected }.thenBy { it.name })) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(if (d.connected) Color(0xFF5AD27A) else Color.White.copy(alpha = 0.25f)))
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(d.name, color = Color.White, fontSize = 15.sp)
                        Text(listOfNotNull(d.platform, d.model, tr("{0} actions", d.actions.size), if (d.connected) null else tr("offline")).joinToString(" · "),
                            color = dim, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    // ---- the modules
    val va by javy.vaSnapshot.collectAsState()
    val phase by javy.phase.collectAsState()
    Section("Modules") {
        val lines = listOf(
            "Javy ${javy.platform.version.ifBlank { "dev" }} (${javy.platform.kind})",
            "Voice activation: ${if (va.running) "running" else "stopped"}, ${va.state}${va.sessionId?.let { ", session $it" } ?: ""}",
            "Phase: $phase",
            "Brain: ${brain?.let { it.config.model.let { m -> m.toString().take(160) } } ?: "not running"}",
        )
        for (l in lines) Text(l, color = dim, fontSize = 12.sp, fontFamily = FontFamily.Monospace, lineHeight = 16.sp)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ javy.wake() }) { Text(tr("Wake"), color = Color.White) }
            OutlinedButton({ javy.cancel() }) { Text(tr("Cancel"), color = Color.White) }
            OutlinedButton({ clip.setText(androidx.compose.ui.text.AnnotatedString(lines.joinToString("\n"))) }) { Text(tr("Copy"), color = Color.White) }
        }
    }

    OutlinedButton({ javy.updateSettings { it.copy(developer = false) }; onBack() }) { Text(tr("Turn off the developer page"), color = Color.White) }
}

private val DevJson = kotlinx.serialization.json.Json { prettyPrint = true }

/**
 * The version line at the bottom of Settings: 5 taps turn on the developer page (owner: like Android's, "3 more taps…",
 * "2…", "1…", "You're a developer").
 */
@Composable
internal fun VersionTaps(javy: Javy) {
    val s by javy.settings.collectAsState()
    var taps by remember { mutableStateOf(0) }
    LaunchedEffect(taps) { if (taps > 0) { kotlinx.coroutines.delay(3_000); taps = 0 } }
    // The countdown is a system hint (owner: Android's toast, like its developer options; nothing on the PC).
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text("Javy " + javy.platform.version.ifBlank { "dev" }, color = Color.White.copy(alpha = 0.4f), fontSize = 12.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, null) {
                if (s.developer) { javy.platform.toast(tr("You're already a developer")); return@clickable }
                taps++
                val left = 5 - taps
                when {
                    left <= 0 -> { taps = 0; javy.updateSettings { it.copy(developer = true) }; javy.platform.toast(tr("You're a developer")) }
                    left == 3 -> javy.platform.toast(tr("3 more taps to turn on the developer page"))
                    left < 3 -> javy.platform.toast("$left…")
                }
            }.padding(horizontal = 12.dp, vertical = 4.dp))
    }
}
