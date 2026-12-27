package jav.javy

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jav.brain.Cron
import jav.brain.DeviceInfo
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/**
 * When a workflow runs by itself (owner: "auto run … explained naturally in words … a repeating interval with a cron-like
 * UI", "on jarvis start … on user returns"): Jav-Workflows' `auto {cron, enabled, on}`.
 */
@Serializable
data class AutoInfo(val cron: String = "", val enabled: Boolean = false, val on: String = "") {
    val set get() = cron.isNotBlank() || on.isNotBlank()

    fun json(): JsonObject = buildJsonObject { put("cron", cron); put("enabled", enabled); put("on", on) }

    companion object {
        fun from(e: Any?): AutoInfo? {
            val o = e as? JsonObject ?: return null
            fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull.orEmpty()
            return AutoInfo(s("cron"), s("enabled") == "true", s("on")).takeIf { it.set }
        }
        fun uuids(e: Any?): List<String> = (e as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
    }
}

/** "Every weekday at 08:00", "When Jav starts"… (the brain says the same). */
internal fun autoText(a: AutoInfo?): String = when {
    a == null || !a.set -> tr("Only when asked")
    a.on == "start" -> tr("When Jav starts")
    a.on == "return" -> tr("When you come back")
    else -> Cron.describe(a.cron)
}

/** A round pill, white when on (the Proxy Offload pills' look); [dot] = online / offline. */
@Composable
internal fun Pill(text: String, on: Boolean, dot: Color? = null, onClick: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else Color.White.copy(alpha = 0.08f))
        .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        dot?.let { Box(Modifier.size(8.dp).clip(CircleShape).background(it)); Spacer(Modifier.width(8.dp)) }
        Text(text, color = if (on) Color.Black else Color.White, fontSize = 14.sp, maxLines = 1, softWrap = false)
    }
}

@Composable
internal fun PillRow(content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** The Javs a workflow can run on: this one first, then the proxy's other Javs. */
internal fun workflowJavs(self: DeviceInfo, selfUuid: String?, devices: List<DeviceInfo>): List<Pair<String, String>> =
    listOfNotNull(selfUuid?.let { it to tr("This Jav") }) +
        devices.filter { "ai" in it.capabilities && it.uuid != selfUuid }.map { it.uuid to it.name.removePrefix("Jav on ") }

internal fun javLabel(uuid: String, javs: List<Pair<String, String>>) = javs.firstOrNull { it.first == uuid }?.second ?: tr("Unknown Jav")

/** "Runs on": the Javs, tapped on and off (none = any Jav by hand, none by schedule). */
@Composable
internal fun RunsOn(javs: List<Pair<String, String>>, online: Set<String>, picked: List<String>, onChange: (List<String>) -> Unit) {
    Section("Runs on") {
        if (javs.isEmpty()) Text(tr("No Jav on the proxy"), color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
        PillRow {
            javs.forEach { (id, label) ->
                val on = id in picked
                Pill(label, on, if (id in online) Color(0xFFA3E635) else Color(0xFFEF4444)) { onChange(if (on) picked - id else picked + id) }
            }
            // A Jav that's gone from the proxy but still listed: shown so it can be taken off.
            picked.filter { p -> javs.none { it.first == p } }.forEach { id -> Pill(tr("Unknown Jav"), true) { onChange(picked - id) } }
        }
        Text(if (picked.isEmpty()) tr("None picked: any Jav runs it when asked, none by itself.") else tr("Only these Javs run it, when asked or by itself."),
            color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
    }
}

/**
 * "Runs by itself": Off / At times / When Jav starts / When I come back. At times: the owner's words ("every weekday at
 * 8 am", read like the brain does) or the picker (every N minutes / every N hours / days + times / custom cron), and the
 * result in words.
 */
@Composable
internal fun RunsBy(auto: AutoInfo, hasJavs: Boolean, onChange: (AutoInfo) -> Unit) {
    Section("Runs by itself") {
        val kind = when { !auto.enabled && !auto.set -> "off"; auto.on.isNotEmpty() -> auto.on; else -> "time" }
        Choice(listOf("off" to "Off", "time" to "At times", "start" to "When Jav starts", "return" to "When I come back"), if (!auto.enabled) "off" else kind) { k ->
            onChange(when (k) {
                "off" -> auto.copy(enabled = false)
                "time" -> AutoInfo(auto.cron.ifBlank { "0 8 * * *" }, true, "")
                else -> AutoInfo("", true, k)
            })
        }
        if (auto.enabled && auto.on.isEmpty()) CronEditor(auto.cron) { onChange(auto.copy(cron = it)) }
        if (auto.enabled) {
            Text(autoText(auto), color = Color.White, fontSize = 15.sp)
            if (auto.on == "return") Text(tr("After 30 minutes or more without using this device."), color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
            if (!hasJavs) Text(tr("Pick the Javs it runs on above: with none it never runs by itself."), color = Color(0xFFFFB86C), fontSize = 13.sp)
        }
    }
}

private val DAYS = listOf(1 to "Mon", 2 to "Tue", 3 to "Wed", 4 to "Thu", 5 to "Fri", 6 to "Sat", 0 to "Sun")

/** The picker's view of a cron expression. */
private data class Picked(val mode: String, val every: Int = 15, val minute: Int = 0, val days: Set<Int> = (0..6).toSet(), val times: String = "08:00")

private fun picked(cron: String): Picked {
    val f = cron.trim().split(Regex("\\s+"))
    if (f.size != 5 || f[3] != "*") return Picked("custom")
    val (mi, h, dom, _, dow) = f
    fun step(x: String) = if (x == "*") 1 else Regex("""^\*/(\d+)$""").find(x)?.groupValues?.get(1)?.toIntOrNull()
    if (dom == "*" && dow == "*" && h == "*") step(mi)?.let { return Picked("minutes", every = it) }
    if (dom == "*" && dow == "*" && mi.toIntOrNull() != null) step(h)?.let { return Picked("hours", every = it, minute = mi.toInt()) }
    val m = mi.toIntOrNull()
    val hours = h.split(',').map { it.toIntOrNull() }
    if (dom == "*" && m != null && hours.all { it != null }) {
        val days = Cron.parse("0 0 * * $dow")?.get(4) ?: return Picked("custom")
        return Picked("days", minute = m, days = days, times = hours.joinToString(", ") { "${it.toString().padStart(2, '0')}:${m.toString().padStart(2, '0')}" })
    }
    return Picked("custom")
}

private fun cronOf(p: Picked): String? = when (p.mode) {
    "minutes" -> if (p.every <= 1) "* * * * *" else "*/${p.every.coerceIn(1, 59)} * * * *"
    "hours" -> "${p.minute.coerceIn(0, 59)} ${if (p.every <= 1) "*" else "*/${p.every.coerceIn(1, 23)}"} * * *"
    "days" -> {
        val t = p.times.split(',', ';', ' ').map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { s ->
            Regex("""^(\d{1,2})(?::(\d{2}))?$""").find(s)?.let { it.groupValues[1].toInt() to (it.groupValues[2].toIntOrNull() ?: 0) }
        }.filter { it.first in 0..23 && it.second in 0..59 }
        if (t.isEmpty() || p.days.isEmpty()) null
        else "${t.first().second} ${t.map { it.first }.distinct().sorted().joinToString(",")} * * " +
            (if (p.days.size == 7) "*" else p.days.sorted().joinToString(","))
    }
    else -> null
}

@Composable
private fun CronEditor(cron: String, onChange: (String) -> Unit) {
    // In words first (owner: "explained naturally in words"): what the brain understands when it's said.
    var words by remember { mutableStateOf("") }
    OutlinedTextField(words, { w ->
        words = w
        Cron.fromWords(w)?.let(onChange)
    }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("When, in words")) }, placeholder = { Text(tr("every weekday at 8 am")) },
        supportingText = if (words.isNotBlank() && Cron.fromWords(words) == null) { { Text(tr("Not understood: try \"every 15 minutes\" or \"mondays at 6 pm\"")) } } else null)
    val p = picked(cron)
    var mode by remember(p.mode) { mutableStateOf(p.mode) }
    Choice(listOf("minutes" to "Every N minutes", "hours" to "Every N hours", "days" to "Days and times", "custom" to "Custom"), mode) { m ->
        mode = m
        cronOf(p.copy(mode = m, every = if (m == "hours") p.every.coerceAtMost(23) else p.every))?.let(onChange)
    }
    when (mode) {
        "minutes", "hours" -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberBox(tr("Every"), p.every.takeIf { p.mode == mode } ?: if (mode == "hours") 1 else 15, if (mode == "hours") 1..23 else 1..59) { n ->
                cronOf(p.copy(mode = mode, every = n))?.let(onChange)
            }
            Text(tr(if (mode == "hours") "hours" else "minutes"), color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp)
            if (mode == "hours") {
                Spacer(Modifier.width(8.dp))
                NumberBox(tr("At minute"), p.minute, 0..59) { n -> cronOf(p.copy(mode = "hours", minute = n))?.let(onChange) }
            }
        }
        "days" -> {
            PillRow {
                DAYS.forEach { (d, label) ->
                    val on = d in p.days
                    Pill(tr(label), on) { cronOf(p.copy(mode = "days", days = if (on) p.days - d else p.days + d))?.let(onChange) }
                }
            }
            var times by remember(cron) { mutableStateOf(p.times) }
            OutlinedTextField(times, { t -> times = t; cronOf(p.copy(mode = "days", times = t))?.let(onChange) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(tr("Times")) }, placeholder = { Text("08:00, 18:00") },
                supportingText = { Text(tr("Several times share the first one's minutes.")) })
        }
        else -> {
            var raw by remember(cron) { mutableStateOf(cron) }
            OutlinedTextField(raw, { r -> raw = r; if (Cron.valid(r)) onChange(r.trim()) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(tr("Cron (minute hour day month weekday)")) }, placeholder = { Text("0 8 * * 1-5") },
                isError = raw.isNotBlank() && !Cron.valid(raw))
        }
    }
}

@Composable
private fun NumberBox(label: String, value: Int, range: IntRange, onChange: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(text, { t -> text = t.filter { it.isDigit() }.take(2); text.toIntOrNull()?.takeIf { it in range }?.let(onChange) },
        Modifier.width(110.dp), singleLine = true, label = { Text(label) }, isError = text.toIntOrNull()?.let { it !in range } ?: true)
}
