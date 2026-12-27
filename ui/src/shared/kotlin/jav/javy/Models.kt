package jav.javy

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import jav.brain.ModelDownload
import jav.brain.ModelEntry
import jav.brain.ModelRow
import jav.brain.ModelStore
import jav.vpu.modelFile

/** Material's "download" (only the core icons are bundled). */
private val DownloadIcon = materialIcon("Download") {
    materialPath {
        moveTo(5f, 20f); horizontalLineToRelative(14f); verticalLineToRelative(-2f); horizontalLineTo(5f); close()
        moveTo(19f, 9f); horizontalLineToRelative(-4f); verticalLineTo(3f); horizontalLineTo(9f); verticalLineToRelative(6f)
        horizontalLineTo(5f); lineToRelative(7f, 7f); close()
    }
}

/** " · 12.3 MB/s · 2 min left" */
private fun speed(bps: Long, left: Long): String {
    if (bps <= 0) return ""
    val rate = if (bps >= 1_000_000) "%.1f MB/s".format(bps / 1e6) else "${bps / 1000} kB/s"
    val sec = left / bps
    val eta = when { sec < 60 -> "${sec}s left"; sec < 3600 -> "${sec / 60} min left"; else -> "%.1f h left".format(sec / 3600.0) }
    return " · $rate · $eta"
}

private fun gb(bytes: Long) = if (bytes <= 0) "" else "%.1f GB".format(bytes / 1e9)

/**
 * The brain's models (owner): the recommended one for this device on top, then alternatives, then models downloaded
 * from a URL ("Custom"). Download / delete icons on the right; tapping an installed one makes it the active model.
 */
@Composable
internal fun ModelsScreen(javy: Javy, store: ModelStore, image: Boolean, onBack: () -> Unit) =
    Screen(if (image) "Image models" else "Brain models", onBack) {
    val brain by javy.brain.collectAsState()
    val tick by javy.configTick.collectAsState()
    val storeTick by store.tick.collectAsState()
    val downloads by store.downloads.collectAsState()
    // The file actually loaded (the phone swaps the generic default for its NPU file), else the configured one.
    val loaded = brain?.llm?.name?.substringAfterLast(' ')
    val active = remember(tick, brain, loaded) {
        store.rows().firstOrNull { loaded != null && it.entry.file.substringAfterLast('/') == loaded }?.entry?.file ?: brain?.config?.model?.path
    }
    // Recomputed when the folder changes or a download finishes.
    val rows = remember(storeTick, downloads.keys) { store.rows() }
    var deleting by remember { mutableStateOf<ModelEntry?>(null) }
    val kind = remember(tick, brain) { brain?.config?.model?.kind ?: "local" }

    fun select(e: ModelEntry) {
        val b = brain ?: return
        if (b.config.model.path == e.file && b.config.model.kind == "local") return
        javy.saveBrain(b.config.copy(model = b.config.model.copy(path = e.file, kind = "local")), restart = true)
    }

    @Composable
    fun list(items: List<ModelRow>) = items.forEach { r ->
        ModelItem(r, !r.vision && r.entry.file == active && kind == "local", downloads[r.entry.id],
            onSelect = { select(r.entry) }, onDownload = { store.download(r.entry) },
            onCancel = { store.cancel(r.entry) }, onDelete = { deleting = r.entry })
    }

    // Image models (owner: their own page): what lets Jav look at pictures, beside the brain model.
    if (image) {
        val vision = remember(storeTick, downloads.keys) { store.visionRows() }
        Text(tr("Lets Jav look at pictures and the screen. Used with the brain model it was made for."),
            color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
        Section("Image models") { list(vision) }
        deleting?.let { e -> DeleteDialog(e, false, store) { deleting = null } }
        return@Screen
    }

    val built = rows.filter { !it.entry.custom }
    // No model (owner): Jav loads nothing and answers "No model selected".
    Section("None") {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(if (kind == "none") Color.White.copy(alpha = 0.08f) else Color.Transparent)
            .clickable { brain?.let { b -> if (b.config.model.kind != "none") javy.saveBrain(b.config.copy(model = b.config.model.copy(kind = "none")), restart = true) } }
            .padding(start = 10.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Check, null, tint = if (kind == "none") Color(0xFF8E7CF0) else Color.Transparent, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(tr("No model"), color = Color.White, fontSize = 15.sp)
        }
    }
    Section("Recommended") { list(built.take(1)) }
    if (built.size > 1) Section("Alternatives") { list(built.drop(1)) }
    val custom = rows.filter { it.entry.custom }
    Section("Custom") {
        list(custom)
        var adding by remember { mutableStateOf(false) }
        var url by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        if (!adding) TextButton({ adding = true }) { Text(tr("Download from URL"), fontSize = 13.sp) }
        else {
            OutlinedTextField(url, { url = it; error = null }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(tr("GGUF file URL")) }, isError = error != null, supportingText = error?.let { { Text(it) } })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton({ adding = false; url = ""; error = null }) { Text(tr("Cancel")) }
                TextButton({
                    runCatching { store.addCustom(url) }.onSuccess { adding = false; url = "" }.onFailure { error = it.message }
                }, enabled = url.isNotBlank()) { Text(tr("Download")) }
            }
        }
    }

    deleting?.let { e -> DeleteDialog(e, e.file == active, store) { deleting = null } }
}

@Composable
private fun DeleteDialog(e: ModelEntry, inUse: Boolean, store: ModelStore, close: () -> Unit) =
    AlertDialog(onDismissRequest = close,
        title = { Text(tr("Delete {0}?", e.name)) },
        text = { Text(if (inUse) tr("This is the model in use: Jav can't think until you pick another one.") else tr("Frees {0}.", gb(store.file(e).length()).ifBlank { tr("its space") })) },
        confirmButton = { TextButton({ store.delete(e); close() }) { Text(tr("Delete")) } },
        dismissButton = { TextButton(close) { Text(tr("Cancel")) } })

/** "large-v3-turbo", "base (English only)" */
internal fun speechModelLabel(path: String) = jav.vpu.speechModelName(path).replace("(English only)", tr("(English only)"))

/**
 * Speech models (owner: "select which model to use in the settings", on a page of its own): the Whisper models on this
 * device, smallest first. Tapping one makes it the model; the next sentence loads it.
 */
@Composable
internal fun SpeechModelsScreen(javy: Javy, onBack: () -> Unit) = Screen("Speech models", onBack) {
    val e = javy.vpu.collectAsState().value ?: return@Screen
    val vpu by e.config.collectAsState()
    val models = remember { javy.platform.speechModels }
    val current = vpu.modelFile.takeIf { it in models } ?: vpu.model
    Text(tr("Bigger models hear better but take longer. English-only ones can't hear other languages."),
        color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
    Section("Speech models") {
        models.forEach { m ->
            val active = m == current
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(if (active) Color.White.copy(alpha = 0.08f) else Color.Transparent)
                .clickable {
                    if (!active) { val c = vpu.copy(model = m); e.updateConfig(c); javy.platform.saveVpu(c); javy.platform.restartVpu() }
                }
                .padding(start = 10.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Check, null, tint = if (active) Color(0xFF8E7CF0) else Color.Transparent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                Text(speechModelLabel(m), color = Color.White, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun ModelItem(r: ModelRow, active: Boolean, dl: ModelDownload?, onSelect: () -> Unit, onDownload: () -> Unit,
                      onCancel: () -> Unit, onDelete: () -> Unit) {
    val e = r.entry
    val running = dl != null && dl.error == null
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(if (active) Color.White.copy(alpha = 0.08f) else Color.Transparent)
        .then(if (r.installed && !running && !r.vision) Modifier.clickable(onClick = onSelect) else Modifier)
        .padding(start = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Check, null, tint = if (active) Color(0xFF8E7CF0) else Color.Transparent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(e.name, color = if (r.installed || running) Color.White else Color.White.copy(alpha = 0.75f), fontSize = 15.sp)
            val sub = when {
                running -> tr("Downloading · {0} of {1}", gb(dl!!.done), gb(dl.total)) + speed(dl.bytesPerSec, dl.total - dl.done)
                dl?.error != null -> tr("Failed: {0}", dl.error)
                else -> listOf(e.note, gb(e.size)).filter { it.isNotBlank() }.joinToString(" · ")
            }
            if (sub.isNotBlank()) Text(sub, color = if (dl?.error != null) Color(0xFFFF8A80) else Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
            if (running) LinearProgressIndicator(progress = { dl!!.fraction }, Modifier.fillMaxWidth().padding(top = 4.dp),
                color = Color(0xFF8E7CF0), trackColor = Color.White.copy(alpha = 0.1f))
        }
        when {
            running -> IconButton(onCancel) { Icon(Icons.Filled.Close, "Cancel", tint = Color.White.copy(alpha = 0.7f)) }
            r.installed -> IconButton(onDelete) { Icon(Icons.Filled.Delete, "Delete", tint = Color.White.copy(alpha = 0.6f)) }
            else -> IconButton(onDownload) { Icon(DownloadIcon, "Download", tint = Color.White.copy(alpha = 0.85f)) }
        }
    }
}
