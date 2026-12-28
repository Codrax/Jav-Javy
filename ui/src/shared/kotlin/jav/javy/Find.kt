package jav.javy

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Settings search (owner, 2026-12-28: "a search feature on phone and pc for all these features, when you click a search result, it
 * takes you to the page, scrolls and highlights the item"). [target] is the English title of the item to show; the page's
 * [Findable] with that key scrolls itself into view and glows for a moment.
 */
object Find {
    val target = MutableStateFlow<String?>(null)
    /** The theme colour, for the glow. */
    var accent = Color(0xFF7C5CFF)
}

/** Marks [content] as a search result's place: [key] is its English title (or the translated one, as PageRow gets it). */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Findable(key: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val t by Find.target.collectAsState()
    val hit = t != null && (t == key || tr(t!!) == key)
    val req = remember { BringIntoViewRequester() }
    val glow = remember { Animatable(0f) }
    LaunchedEffect(hit) {
        if (!hit) return@LaunchedEffect
        delay(350)   // the page lays itself out first
        runCatching { req.bringIntoView() }
        glow.snapTo(1f)
        delay(700)
        glow.animateTo(0f, tween(2200))
        if (Find.target.value == t) Find.target.value = null
    }
    val color = Find.accent
    Box(modifier.bringIntoViewRequester(req).drawWithContent {
        drawContent()
        val g = glow.value
        if (g > 0f) {
            val r = CornerRadius(14.dp.toPx())
            drawRoundRect(color.copy(alpha = 0.22f * g), cornerRadius = r)
            drawRoundRect(color.copy(alpha = g), cornerRadius = r, style = Stroke(2.dp.toPx()))
        }
    }) { content() }
}

/** One place the search can take you to. [only]: "android" / "desktop" when it exists on one of them. */
class FindEntry(val key: String, val page: Page, val section: String? = null, val words: String = "", val only: String? = null)

private val S = Page.SETTINGS
private val C = Page.CUSTOMIZE

/** Everything in the pages, by its English title (what [Findable] / Section / SwitchRow / PageRow are keyed by). */
private val ENTRIES = listOf(
    // Settings
    FindEntry("Voice", S, null, "wake listening hearing"),
    FindEntry("Wake word sensitivity", S, "Voice", "hear detect trigger threshold wake word sensitive"),
    FindEntry("Follow-up window", S, "Voice", "continue conversation keep listening seconds"),
    FindEntry("Microphone", S, "Voice", "mic earbuds headset bluetooth headphones wired usb", only = "android"),
    FindEntry("Speech recognition", S, null, "whisper transcription stt hearing"),
    FindEntry("Speech processor", S, "Speech recognition", "npu cpu gpu whisper", only = "android"),
    FindEntry("Speech models", S, "Speech recognition", "whisper model base"),
    FindEntry("Faster finals", S, "Speech recognition", "quick speed accuracy"),
    FindEntry("Spoken languages", S, "Speech recognition", "language english romanian multilingual"),
    FindEntry("Brain", S, null, "ai model llm"),
    FindEntry("Brain models", S, "Brain", "ai model llm qwen download gguf"),
    FindEntry("Image models", S, "Brain", "vision picture look mmproj"),
    FindEntry("Brain processor", S, "Brain", "npu cpu gpu vulkan"),
    FindEntry("Interrupt", S, null, "barge stop talking cut off keyword anytime"),
    FindEntry("Interrupt while speaking", S, "Interrupt", "talk over stop voice"),
    FindEntry("Maximum steps per request", S, null, "steps limit agent"),
    FindEntry("Clear the conversation after", S, null, "forget history memory reset chat"),
    FindEntry("Free memory when idle", S, null, "unload ram battery idle"),
    FindEntry("Web search", S, null, "internet google duckduckgo wikipedia searxng search engine"),
    FindEntry("Proxy", S, null, "server connect cap pairing certificate"),
    FindEntry("Manage clients", S, "Proxy", "devices remove add pairing"),
    FindEntry("Allowed on this device", S, null, "permissions capabilities device control ask enable disable"),
    FindEntry("This phone", S, null, "android phone", only = "android"),
    FindEntry("Default assistant", S, "This phone", "assistant role power button gesture", only = "android"),
    FindEntry("Shizuku", S, "This phone", "root adb screenshots input lock", only = "android"),
    FindEntry("Shortcuts", S, null, "keyboard hotkey global shortcut keys", only = "desktop"),
    FindEntry("Fast simple tasks (English)", S, null, "quick commands without model fast"),
    FindEntry("Advanced settings", S, "Advanced", "signatures proxy offload openstreetmap"),
    FindEntry("Logs", S, null, "view logs debug what jav heard"),
    // Customize
    FindEntry("Colour", C, null, "color theme blob accent"),
    FindEntry("Identity", C, null, "name gender"),
    FindEntry("Name", C, "Identity", "call jav rename"),
    FindEntry("Gender", C, "Identity", "male female neutral"),
    FindEntry("Speak answers", C, "Voice", "voice talk aloud mute silent"),
    FindEntry("Voice speed", C, "Voice", "speed fast slow talking pace"),
    FindEntry("Volume", C, null, "loud quiet sound"),
    FindEntry("Voice volume", C, "Volume", "loud quiet sound 150"),
    FindEntry("Activation sound", C, "Volume", "chime wake sound beep loud volume"),
    FindEntry("Music while Jav talks", C, "Volume", "duck pause lower mute media music"),
    FindEntry("Location", C, null, "city weather place"),
    FindEntry("Wake chime", C, "Javy", "sound beep chime bells kalimba"),
    FindEntry("Enable typing box", C, "Javy", "type keyboard text box"),
    FindEntry("Open on wake word", C, "Javy", "overlay lock screen", only = "android"),
    FindEntry("Blob position", C, "Javy", "top bottom orb", only = "android"),
    FindEntry("Suggestion pills", C, "Javy", "replies links suggestions"),
    FindEntry("Wake words", C, null, "jav jay you device janette jamey wake word"),
    FindEntry("Train them on your voice", C, "Wake words", "train calibrate wizard wake word voice hear"),
    FindEntry("Personality", C, null, "character behaviour knowledge"),
    FindEntry("Facts", C, null, "memory remember knowledge about me"),
    // Other pages
    FindEntry("Signatures", Page.ADVANCED, null, "sent by jav footer"),
    FindEntry("Text messages (SMS)", Page.ADVANCED, "Signatures", "sms signature"),
    FindEntry("Chat messages", Page.ADVANCED, "Signatures", "matrix signature"),
    FindEntry("Emails", Page.ADVANCED, "Signatures", "email footer signature"),
    FindEntry("Proxy Offload", Page.ADVANCED, null, "offload other jav model remote"),
    FindEntry("OpenStreetMap", Page.ADVANCED, null, "osm map sign in edit"),
    FindEntry("Show debug lines", Page.LOGS, null, "debug logs"),
    FindEntry("Workflows", Page.WORKFLOWS, null, "routines automation steps schedule"),
    FindEntry("What Jav can do", Page.ABILITIES, null, "abilities features examples"),
    FindEntry("Train the wake word", Page.WAKE_TRAINING, null, "train calibrate wizard"),
)

/** The page a result opens on, said the way its tab / title says it. */
private fun pageName(p: Page) = when (p) {
    Page.SETTINGS -> "Settings"; Page.CUSTOMIZE -> "Customize"; Page.ADVANCED -> "Advanced"; Page.LOGS -> "Logs"
    Page.WORKFLOWS -> "Workflows"; Page.ABILITIES -> "What Jav can do"; Page.WAKE_TRAINING -> "Train the wake word"; else -> p.name
}

/** Lowercase, no accents or symbols: "Activare" finds "activáre". */
private fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

/** Every entry, with the fast-task categories and the What Jav can do cards. */
private fun entries(kind: String): List<FindEntry> = (ENTRIES +
    jav.brain.FastTasks.CATEGORIES.map { FindEntry(it.title, S, "Fast simple tasks (English)", it.examples.joinToString(" ")) } +
    ABILITIES.map { FindEntry(it.title, Page.ABILITIES, null, it.description + " " + it.examples.joinToString(" ")) })
    .filter { it.only == null || it.only == kind }

/** Matches for [query]: every word somewhere (title, its translation, section, page, search words); titles first. */
internal fun findSettings(query: String, kind: String): List<FindEntry> {
    val words = norm(query).split(' ').filter { it.isNotBlank() }
    if (words.isEmpty()) return emptyList()
    return entries(kind).mapNotNull { e ->
        val title = norm(e.key + " " + tr(e.key))
        val all = title + " " + norm((e.section?.let { it + " " + tr(it) } ?: "") + " " + pageName(e.page) + " " + tr(pageName(e.page)) + " " + e.words)
        if (!words.all { it in all }) return@mapNotNull null
        val score = words.count { w -> title.split(' ').any { it.startsWith(w) } } * 10 + words.count { it in title } * 3 - (e.section?.let { 1 } ?: 0)
        e to score
    }.sortedByDescending { it.second }.map { it.first }.distinctBy { it.key + it.page }.take(30)
}

/**
 * The search box at the top of Settings. While something is typed it shows the results instead of the page (returns true);
 * a tap opens the page there and points [Find.target] at the item.
 */
@Composable
internal fun SettingsSearch(javy: Javy, query: String, onQuery: (String) -> Unit, onGo: (Page) -> Unit): Boolean {
    val s by javy.settings.collectAsState()
    Find.accent = s.themeColor.asColor()
    OutlinedTextField(query, onQuery, Modifier.fillMaxWidth(), singleLine = true,
        placeholder = { Text(tr("Search settings and features")) },
        leadingIcon = { Icon(Icons.Filled.Search, null, tint = Color.White.copy(alpha = 0.6f)) },
        trailingIcon = { if (query.isNotEmpty()) IconButton({ onQuery("") }) { Icon(Icons.Filled.Close, tr("Clear"), tint = Color.White.copy(alpha = 0.6f)) } },
        shape = RoundedCornerShape(16.dp))
    if (query.isBlank()) return false
    val hits = remember(query) { findSettings(query, javy.platform.kind) }
    if (hits.isEmpty()) Text(tr("Nothing found for \"{0}\"", query), color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp, modifier = Modifier.padding(4.dp))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        for (h in hits) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
            Find.target.value = h.key; onQuery(""); onGo(h.page)
        }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr(h.key), color = Color.White, fontSize = 16.sp)
                Text(listOfNotNull(tr(pageName(h.page)), h.section?.let { tr(it) }).joinToString(" › "), color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
            }
        }
    }
    return true
}
