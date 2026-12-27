package jav.javy

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jav.brain.ActionHints
import jav.brain.DeviceInfo
import jav.brain.Supervisor
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** One step while it's being edited (Jav-Workflows/PROTOCOL.md: text, action or if). */
private data class EditStep(
    val type: String = "text",
    val text: String = "",
    val action: String = "",
    val device: String = "",
    val args: List<Pair<String, String>> = emptyList(),
    val condition: String = "",
    val then: String = "",
) {
    fun json(): JsonElement = when (type) {
        "action" -> buildJsonObject {
            put("type", "action"); put("action", action.trim()); put("device", device)
            put("args", JsonObject(args.filter { it.first.isNotBlank() && it.second.isNotBlank() }.associate { it.first.trim() to JsonPrimitive(it.second) }))
        }
        "if" -> buildJsonObject { put("type", "if"); put("if", condition.trim()); put("then", then.trim()) }
        else -> buildJsonObject { put("type", "text"); put("text", text.trim()) }
    }
    val complete get() = when (type) {
        "action" -> Regex("""[a-z0-9-]+\.[a-z0-9_-]+""").matches(action.trim())
        "if" -> condition.isNotBlank() && then.isNotBlank()
        else -> text.isNotBlank()
    }

    companion object {
        fun from(e: JsonElement): EditStep {
            val o = e as? JsonObject ?: return EditStep(text = (e as? JsonPrimitive)?.contentOrNull.orEmpty())
            fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val type = s("type").ifEmpty { if (s("action").isNotEmpty()) "action" else if (s("if").isNotEmpty()) "if" else "text" }
            val args = (o["args"] as? JsonObject)?.map { (k, v) -> k to ((v as? JsonPrimitive)?.contentOrNull ?: v.toString()) }.orEmpty()
            return EditStep(type, s("text"), s("action"), s("device"), args, s("if"), s("then"))
        }
    }
}

/** The parameters an action takes, for one labelled box each: the brain's hints (its grammar keys, else the hint text). */
internal fun actionParams(action: String): List<String> {
    ActionHints.stringArgs[action]?.let { return it }
    ActionHints.enums[action]?.let { return listOf(it.first) }
    val hint = ActionHints.args[action] ?: return emptyList()
    val head = hint.substringBefore("->").substringBefore(". For").substringBefore("For:")
    return head.split(',').mapNotNull { Regex("""^\s*\(?([a-z_]+)\??\s*(:|$)""").find(it)?.groupValues?.get(1) }
        .filter { it !in setOf("one", "only", "path or paths") }.distinct()
}

/**
 * Workflows (owner): PC under Customize, phone next to the Customize icon. A list (run, rename, duplicate, export, delete)
 * and an editor: steps in order (up / down), "+" adds one in words, a device action or IF … THEN. Saved on the workflows
 * server (Jav-Workflows) through the proxy with workflows.set.
 */
@Composable
internal fun WorkflowsScreen(javy: Javy, onBack: (() -> Unit)?, onRun: () -> Unit = {}) = Screen("Workflows", onBack) {
    val brain by javy.brain.collectAsState()
    val b = brain ?: run { Text(tr("Jav isn't running."), color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp); return@Screen }
    val devices by b.devices.collectAsState()
    // The brain's device list is only refreshed while it works: ask the proxy now and every 10 s while this is open
    // (owner: it said offline while the server was linked).
    var checked by remember(b) { mutableStateOf(false) }
    LaunchedEffect(b) { while (true) { runCatching { b.refreshDevices(force = true) }; checked = true; kotlinx.coroutines.delay(10_000) } }
    val server = devices.firstOrNull { "workflows" in it.capabilities && it.connected }
    if (server == null) {
        val settings by javy.settings.collectAsState()
        Section("Workflows") {
            if (!checked) Loading(tr("Checking…"))
            else {
                Text(tr("Workflows server offline."), color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
                // What was there last time (owner: the tab stays while something is cached), not editable until it's back.
                settings.workflowCache.forEach { w ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp, horizontal = 4.dp)) {
                        Text(w.name, color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp)
                        Text((if (w.steps == 1) tr("1 step") else tr("{0} steps", w.steps)) + (w.auto?.takeIf { it.enabled }?.let { " · " + autoText(it) } ?: ""),
                            color = Color.White.copy(alpha = 0.4f), fontSize = 13.sp)
                    }
                }
            }
        }
        return@Screen
    }
    var editing by remember { mutableStateOf<String?>(null) }   // null = the list, "" = a new one
    if (editing == null) WorkflowList(javy, b, server.uuid, onRun) { editing = it }
    // Any device that offers something (owner: not only device control: other Javs, the servers) and this Jav itself
    // (its own actions: calculate, weather, wait…).
    else WorkflowEditor(b, server.uuid, editing!!, listOf(b.selfDevice()) + devices.filter { it.connected && it.capabilities.isNotEmpty() }) { editing = null }
}

@Composable
private fun WorkflowList(javy: Javy, b: Supervisor, server: String, onRun: () -> Unit, open: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    // The cached list at once, a spinner until the server answers (owner: "they just appear after a bit").
    var list by remember { mutableStateOf<List<CachedWorkflow>?>(javy.settings.value.workflowCache.ifEmpty { null }) }
    var query by remember { mutableStateOf("") }
    var stateFilter by remember { mutableStateOf("") }   // "", "enabled" (runs by itself), "disabled"
    var javFilter by remember { mutableStateOf("") }     // a Jav's uuid
    val devices by b.devices.collectAsState()
    val javs = workflowJavs(b.selfDevice(), b.ownUuid(), devices)
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableStateOf(0) }
    var renaming by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(tick) {
        // all: the switched-off ones too (the brains don't see those).
        val r = b.control(server, "workflows.list", buildJsonObject { put("all", "true") })
        list = if (r?.ok == true) (r.data?.get("workflows") as? JsonArray)?.mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            CachedWorkflow((o["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null, (o["steps"] as? JsonPrimitive)?.intOrNull ?: 0,
                AutoInfo.uuids(o["devices"]), AutoInfo.from(o["auto"]), off = (o["disabled"] as? JsonPrimitive)?.contentOrNull == "true")
        }.orEmpty() else { status = tr("Couldn't read: {0}", r?.error ?: tr("no answer")); list ?: emptyList() }
        loading = false
        if (r?.ok == true) list?.let { fresh ->
            if (fresh != javy.settings.value.workflowCache) javy.updateSettings { it.copy(workflowCache = fresh) }
        }
    }
    fun call(action: String, args: JsonObject, done: (JsonObject?) -> String) = scope.launch {
        val r = b.control(server, action, args)
        status = if (r?.ok == true) done(r.data) else tr("Failed: {0}", r?.error ?: tr("no answer"))
        // Gone from the list at once (owner: a deleted one stayed until later).
        if (r?.ok == true && action == "workflows.delete") (args["name"] as? JsonPrimitive)?.contentOrNull?.let { n -> list = list?.filter { it.name != n } }
        tick++
    }
    // Changes Jav makes by voice show up too: a reload when a request finishes, and every 5 s while open.
    LaunchedEffect(Unit) { javy.turns.collect { t -> if (t.firstOrNull()?.finished == true) tick++ } }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(5_000); tick++ } }

    Section("Workflows") {
        Text(tr("Say \"Jav, run workflow …\", or ask Jav to make, change, rename or delete one."), color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
        // Search and filters (owner: pills for Enabled, Disabled and one per device, and a search box).
        if (!list.isNullOrEmpty()) {
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Search")) },
                leadingIcon = { Icon(Icons.Filled.Search, null, tint = Color.White.copy(alpha = 0.7f)) })
            PillRow {
                Pill(tr("Enabled"), stateFilter == "enabled") { stateFilter = if (stateFilter == "enabled") "" else "enabled" }
                Pill(tr("Disabled"), stateFilter == "disabled") { stateFilter = if (stateFilter == "disabled") "" else "disabled" }
                Pill(tr("Switched off"), stateFilter == "off") { stateFilter = if (stateFilter == "off") "" else "off" }
                javs.forEach { (id, label) -> Pill(label, javFilter == id) { javFilter = if (javFilter == id) "" else id } }
            }
        }
        val shown = list.orEmpty().filter { w ->
            val q = query.trim()
            (q.isEmpty() || w.name.contains(q, true)) &&
                (stateFilter.isEmpty() || if (stateFilter == "off") w.off else (w.auto?.enabled == true) == (stateFilter == "enabled")) &&
                (javFilter.isEmpty() || javFilter in w.devices)
        }
        when {
            list == null -> Loading(tr("Loading…"))
            list!!.isEmpty() -> Text(tr("No workflows yet."), color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
            shown.isEmpty() -> Text(tr("No workflow matches."), color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
            loading -> Loading(tr("Updating…"))
        }
        shown.forEach { w ->
            val name = w.name; val steps = w.steps
            var menu by remember(name) { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { open(name) }.padding(vertical = 4.dp, horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(name, color = Color.White.copy(alpha = if (w.off) 0.45f else 1f), fontSize = 16.sp)
                    val bits = listOfNotNull(if (steps == 1) tr("1 step") else tr("{0} steps", steps),
                        w.auto?.takeIf { it.set }?.let { a -> autoText(a) + if (a.enabled) "" else " (" + tr("off") + ")" },
                        w.devices.takeIf { it.isNotEmpty() }?.joinToString(", ") { javLabel(it, javs) })
                    Text(bits.joinToString(" · "), color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                }
                // On / off (owner: "if I do they are invisible to jav and they won't auto run").
                Switch(!w.off, { on ->
                    list = list?.map { if (it.name == name) it.copy(off = !on) else it }
                    call("workflows.enable", buildJsonObject { put("name", name); put("enabled", on.toString()) }) { if (on) tr("{0} is on", name) else tr("{0} is off: Jav won't see or run it", name) }
                }, colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF6E56CF)))
                // Run: the same as saying it (the brain does the steps).
                IconButton({ javy.send("Run workflow $name"); status = tr("Running {0}", name); onRun() }, enabled = !w.off) {
                    Icon(Icons.Filled.PlayArrow, tr("Run"), tint = Color.White.copy(alpha = if (w.off) 0.3f else 1f)) }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Filled.MoreVert, tr("More"), tint = Color.White.copy(alpha = 0.8f)) }
                    DropdownMenu(menu, { menu = false }, containerColor = CardBg) {
                        DropdownMenuItem({ Text(tr("Edit"), color = Color.White) }, { menu = false; open(name) })
                        DropdownMenuItem({ Text(tr("Rename"), color = Color.White) }, { menu = false; renaming = name })
                        DropdownMenuItem({ Text(tr("Duplicate"), color = Color.White) }, {
                            menu = false
                            call("workflows.duplicate", buildJsonObject { put("name", name) }) { d -> tr("Made {0}", (d?.get("name") as? JsonPrimitive)?.contentOrNull.orEmpty()) }
                        })
                        DropdownMenuItem({ Text(tr("Export to a file"), color = Color.White) }, {
                            menu = false
                            scope.launch { status = exportWorkflow(javy, b, server, name) }
                        })
                        DropdownMenuItem({ Text(tr("Delete"), color = Color(0xFFFF5370)) }, { menu = false; deleting = name })
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Button({ open("") }, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) {
                Icon(Icons.Filled.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text(tr("New workflow"))
            }
            Spacer(Modifier.width(8.dp))
            OutlinedButton({ scope.launch {
                val text = runCatching { javy.platform.pickTextFile() }.getOrElse { status = tr("Failed: {0}", it.message ?: ""); null } ?: return@launch
                call("workflows.import", buildJsonObject { put("text", text) }) { d -> tr("Imported {0}", (d?.get("name") as? JsonPrimitive)?.contentOrNull ?: "") }
            } }) { Text(tr("Import"), color = Color.White) }
            status?.let { Spacer(Modifier.width(12.dp)); Text(it, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp) }
        }
    }

    renaming?.let { old ->
        var to by remember(old) { mutableStateOf(old) }
        AlertDialog({ renaming = null }, containerColor = CardBg,
            title = { Text(tr("Rename"), color = Color.White) },
            text = { OutlinedTextField(to, { to = it }, singleLine = true, label = { Text(tr("Name")) }) },
            confirmButton = { TextButton({
                renaming = null
                call("workflows.rename", buildJsonObject { put("name", old); put("to", to.trim()) }) { tr("Renamed to {0}", to.trim()) }
            }, enabled = to.isNotBlank() && to.trim() != old) { Text(tr("Rename")) } },
            dismissButton = { TextButton({ renaming = null }) { Text(tr("Cancel")) } })
    }
    deleting?.let { name ->
        AlertDialog({ deleting = null }, containerColor = CardBg,
            title = { Text(tr("Delete {0}?", name), color = Color.White) },
            text = { Text(tr("Its steps are gone for good."), color = Color.White.copy(alpha = 0.8f)) },
            confirmButton = { TextButton({
                deleting = null
                call("workflows.delete", buildJsonObject { put("name", name) }) { tr("Deleted {0}", name) }
            }) { Text(tr("Delete"), color = Color(0xFFFF5370)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(tr("Cancel")) } })
    }
}

/** Export: the server gives the file's text, this device's own device control writes it to Downloads. */
private suspend fun exportWorkflow(javy: Javy, b: Supervisor, server: String, name: String): String {
    val r = b.control(server, "workflows.export", buildJsonObject { put("name", name) })
    if (r?.ok != true) return tr("Failed: {0}", r?.error ?: tr("no answer"))
    val text = (r.data?.get("text") as? JsonPrimitive)?.contentOrNull.orEmpty()
    val file = (r.data?.get("file") as? JsonPrimitive)?.contentOrNull ?: "workflow.json"
    val engine = javy.dcm.value ?: return tr("Failed: {0}", tr("no device control on this device"))
    return try {
        val res = engine.run("filesystem.create", buildJsonObject { put("path", "~/Downloads/$file"); put("text", text) })
        tr("Saved to {0}", (res["path"] as? JsonPrimitive)?.contentOrNull ?: "~/Downloads/$file")
    } catch (e: Exception) { tr("Failed: {0}", e.message ?: "") }
}

@Composable
private fun WorkflowEditor(b: Supervisor, server: String, original: String, devices: List<DeviceInfo>, close: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember(original) { mutableStateOf(original) }
    val steps = remember(original) { mutableStateListOf<EditStep>() }
    var runsOn by remember(original) { mutableStateOf(emptyList<String>()) }
    var auto by remember(original) { mutableStateOf(AutoInfo()) }
    val all by b.devices.collectAsState()
    val javs = workflowJavs(b.selfDevice(), b.ownUuid(), all)
    val online = all.filter { it.connected }.map { it.uuid }.toSet() + listOfNotNull(b.ownUuid())
    var loaded by remember(original) { mutableStateOf(original.isEmpty()) }
    var status by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(original) {
        if (original.isEmpty()) return@LaunchedEffect
        val r = b.control(server, "workflows.get", buildJsonObject { put("name", original); put("all", "true") })
        if (r?.ok == true) {
            steps.clear(); (r.data?.get("steps") as? JsonArray)?.forEach { steps += EditStep.from(it) }
            runsOn = AutoInfo.uuids(r.data?.get("devices")); auto = AutoInfo.from(r.data?.get("auto")) ?: AutoInfo()
            loaded = true
        }
        else status = tr("Couldn't read: {0}", r?.error ?: tr("no answer"))
    }
    // Every action a linked device offers (the brain's hidden ones and the servers' own left out).
    val actions = remember(devices) {
        devices.flatMap { it.actions }.filter { it !in ActionHints.hidden && it != "workflows.set" }.distinct().sorted()
    }

    Section(if (original.isEmpty()) "New workflow" else "Edit workflow") {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Name")) })
        if (!loaded) Text(status ?: tr("Loading…"), color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
    }
    if (!loaded) return
    steps.forEachIndexed { i, step ->
        StepCard(i, step, steps.size, actions, devices,
            onChange = { steps[i] = it },
            onMove = { to -> if (to in steps.indices) { val s = steps.removeAt(i); steps.add(to, s) } },
            onRemove = { steps.removeAt(i) })
    }
    var adding by remember { mutableStateOf(false) }
    val addBox: @Composable () -> Unit = { Box {
        OutlinedButton({ adding = true }) { Icon(Icons.Filled.Add, null, Modifier.size(18.dp), tint = Color.White); Spacer(Modifier.width(6.dp)); Text(tr("Add step"), color = Color.White) }
        DropdownMenu(adding, { adding = false }, containerColor = CardBg) {
            DropdownMenuItem({ Column { Text(tr("In words"), color = Color.White); Text(tr("Say what to do, like \"Turn the volume down\""), color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp) } },
                { adding = false; steps += EditStep("text") })
            DropdownMenuItem({ Column { Text(tr("Device action"), color = Color.White); Text(tr("One exact action: play, pause, run a command…"), color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp) } },
                { adding = false; steps += EditStep("action") })
            DropdownMenuItem({ Column { Text(tr("IF … THEN"), color = Color.White); Text(tr("Do something only when a condition holds"), color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp) } },
                { adding = false; steps += EditStep("if") })
        }
    } }
    addBox()
    // Where and when it runs (owner: pick the Javs; a time, on start or on return).
    RunsOn(javs, online, runsOn) { runsOn = it }
    RunsBy(auto, runsOn.isNotEmpty()) { auto = it }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(close) { Text(tr("Back"), color = Color.White) }
        Spacer(Modifier.width(8.dp))
        val ok = name.isNotBlank() && steps.all { it.complete }
        Button({
            scope.launch {
                val n = name.trim()
                // A new name for an existing one: rename first (keeps one file), then save the steps.
                if (original.isNotEmpty() && !n.equals(original, true)) {
                    val r = b.control(server, "workflows.rename", buildJsonObject { put("name", original); put("to", n) })
                    if (r?.ok != true) { status = tr("Not saved: {0}", r?.error ?: tr("no answer")); return@launch }
                } else if (original.isEmpty()) {
                    val r = b.control(server, "workflows.create", buildJsonObject { put("name", n); put("steps", JsonArray(emptyList())) })
                    if (r?.ok != true) { status = tr("Not saved: {0}", r?.error ?: tr("no answer")); return@launch }
                }
                val r = b.control(server, "workflows.set", buildJsonObject {
                    put("name", n); put("steps", JsonArray(steps.map { it.json() }))
                    put("devices", JsonArray(runsOn.map { JsonPrimitive(it) }))
                    // Off with nothing set = no schedule at all.
                    put("auto", if (!auto.enabled && !auto.set) AutoInfo().json() else auto.json())
                })
                if (r?.ok == true) close() else status = tr("Not saved: {0}", r?.error ?: tr("no answer"))
            }
        }, enabled = ok, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) { Text(tr("Save")) }
        status?.let { Spacer(Modifier.width(12.dp)); Text(it, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp) }
        if (!steps.all { it.complete }) { Spacer(Modifier.width(12.dp)); Text(tr("Fill in every step"), color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp) }
    }
}

@Composable
private fun StepCard(i: Int, step: EditStep, count: Int, actions: List<String>, devices: List<DeviceInfo>,
                     onChange: (EditStep) -> Unit, onMove: (Int) -> Unit, onRemove: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardBg).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${i + 1}", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(10.dp))
            Text(tr(when (step.type) { "action" -> "Device action"; "if" -> "IF … THEN"; else -> "In words" }), Modifier.weight(1f),
                color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            IconButton({ onMove(i - 1) }, enabled = i > 0) { Icon(Icons.Filled.KeyboardArrowUp, tr("Move up"), tint = Color.White.copy(alpha = if (i > 0) 0.9f else 0.3f)) }
            IconButton({ onMove(i + 1) }, enabled = i < count - 1) { Icon(Icons.Filled.KeyboardArrowDown, tr("Move down"), tint = Color.White.copy(alpha = if (i < count - 1) 0.9f else 0.3f)) }
            IconButton(onRemove) { Icon(Icons.Filled.Delete, tr("Remove"), tint = Color(0xFFFF5370)) }
        }
        Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (step.type) {
                "action" -> ActionStep(step, actions, devices, onChange)
                "if" -> {
                    OutlinedTextField(step.condition, { onChange(step.copy(condition = it)) }, Modifier.fillMaxWidth(), label = { Text(tr("IF")) },
                        placeholder = { Text(tr("the PC is locked")) })
                    OutlinedTextField(step.then, { onChange(step.copy(then = it)) }, Modifier.fillMaxWidth(), label = { Text(tr("THEN")) },
                        placeholder = { Text(tr("skip the next step")) })
                }
                else -> OutlinedTextField(step.text, { onChange(step.copy(text = it)) }, Modifier.fillMaxWidth(), label = { Text(tr("What to do")) })
            }
        }
    }
}

@Composable
private fun ActionStep(step: EditStep, actions: List<String>, devices: List<DeviceInfo>, onChange: (EditStep) -> Unit) {
    // The action: typed, or picked from what the devices offer.
    var pick by remember { mutableStateOf(false) }
    Box {
        OutlinedTextField(step.action, { a ->
            val known = actionParams(a.trim())
            onChange(step.copy(action = a, args = known.map { k -> k to (step.args.firstOrNull { it.first == k }?.second ?: "") } +
                step.args.filter { it.first !in known && it.second.isNotBlank() }))
        }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Action")) }, placeholder = { Text("media.key") },
            trailingIcon = { IconButton({ pick = true }) { Icon(Icons.Filled.ArrowDropDown, tr("Pick"), tint = Color.White) } })
        DropdownMenu(pick, { pick = false }, containerColor = CardBg) {
            if (actions.isEmpty()) DropdownMenuItem({ Text(tr("No devices online"), color = Color.White.copy(alpha = 0.6f)) }, { pick = false })
            actions.forEach { a ->
                DropdownMenuItem({ Text(a, color = Color.White) }, {
                    pick = false
                    onChange(step.copy(action = a, args = actionParams(a).map { k -> k to (step.args.firstOrNull { it.first == k }?.second ?: "") }))
                })
            }
        }
    }
    // The device: the one the owner asks on first (owner), then the devices that have this action.
    var devMenu by remember { mutableStateOf(false) }
    val caller = tr("The device I ask on")
    Box {
        OutlinedButton({ devMenu = true }) { Text(step.device.ifEmpty { caller }, color = Color.White); Icon(Icons.Filled.ArrowDropDown, null, tint = Color.White) }
        DropdownMenu(devMenu, { devMenu = false }, containerColor = CardBg) {
            DropdownMenuItem({ Text(caller, color = Color.White) }, { devMenu = false; onChange(step.copy(device = "")) })
            devices.filter { step.action.isBlank() || step.action.trim() in it.actions }.forEach { d ->
                DropdownMenuItem({ Text(d.name, color = Color.White) }, { devMenu = false; onChange(step.copy(device = d.name)) })
            }
        }
    }
    // One labelled box per parameter.
    val params = (actionParams(step.action.trim()) + step.args.map { it.first }).distinct()
    params.forEach { k ->
        val v = step.args.firstOrNull { it.first == k }?.second.orEmpty()
        val choices = ActionHints.enums[step.action.trim()]?.takeIf { it.first == k }?.second
        OutlinedTextField(v, { nv -> onChange(step.copy(args = step.args.filter { it.first != k } + (k to nv))) }, Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(k) }, placeholder = choices?.let { { Text(it.joinToString(" · ")) } })
    }
}


/** A small spinner with a word (owner: the Workflows page needed a loader). */
@Composable
internal fun Loading(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        androidx.compose.material3.CircularProgressIndicator(Modifier.size(18.dp), color = Color.White.copy(alpha = 0.8f), strokeWidth = 2.dp)
        Text(text, color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
    }
}
