@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
package jav.javy

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.ui.draw.alpha
import jav.vpu.languages
import jav.vpu.modelFile
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBar
import androidx.compose.material.icons.filled.Home
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jav.brain.BrainConfig
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URI

/** Javy's background (the phone's status and navigation bars use it too). */
val JavyBackground = Color(0xFF0B0B10)
private val Bg = JavyBackground
internal val CardBg = Color(0xFF17171F)

enum class Page { HOME, SETTINGS, CUSTOMIZE, MODELS, IMAGE_MODELS, SPEECH_MODELS, WORKFLOWS, LOGS, ABILITIES, ADVANCED, DEVELOPER, WAKE_TRAINING }

/** The dark theme every Javy screen uses. */
@Composable
fun JavyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = CardBg)) { content() }
}

/**
 * The app: the home screen (blob, live text, answer, type box) with Customize and Settings one tap away.
 * [blobTopOverride]: the PC dashboard always puts it on top; the phone follows the setting.
 */
@Composable
/** [settingsOnly]: the PC's settings window: Settings with Customize one tap away, no home screen (the overlay is Jav there). */
fun JavyApp(javy: Javy, modifier: Modifier = Modifier, blobTopOverride: Boolean? = null, page: Page = Page.HOME, onPage: (Page) -> Unit = {},
            settingsOnly: Boolean = false, showCertDialog: Boolean = true, tabs: Boolean = false) {
    var current by remember(page) { mutableStateOf(page) }
    var workflowsBack by remember { mutableStateOf(Page.HOME) }   // Workflows opens from Home or Settings
    fun go(p: Page) { if (p == Page.WORKFLOWS && current != Page.WORKFLOWS) workflowsBack = current; current = p; onPage(p) }
    val settings by javy.settings.collectAsState()
    val showWorkflows by javy.workflowsShown.collectAsState()
    val tabList = TABS.filter { it.first != Page.WORKFLOWS || showWorkflows }
    val toWorkflows: (() -> Unit)? = if (showWorkflows) ({ go(Page.WORKFLOWS) }) else null
    JavyTheme { androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxSize().background(Bg)) {
        // Landscape and tablets (owner): the tabs become a rail on the left, the page beside it.
        val rail = tabs && (maxWidth > maxHeight || maxWidth >= 840.dp)
        @Composable fun Pages(m: Modifier) {
            // Pages pad themselves for the system bars (phone; nothing on the PC): Home draws its gradient under them. With
            // tabs (the phone, owner) the bar at the bottom (or the rail at the left) takes those insets.
            Box(m.then(when {
                rail -> Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(androidx.compose.foundation.layout.WindowInsetsSides.Start))
                tabs -> Modifier.consumeWindowInsets(WindowInsets.navigationBars)
                else -> Modifier
            })) {
                if (current == Page.HOME && !settingsOnly) Home(javy, blobTopOverride ?: (settings.blobPosition == "top"), { go(Page.SETTINGS) }, { go(Page.CUSTOMIZE) }, toWorkflows, icons = !tabs)
                else Box(Modifier.fillMaxSize().safeDrawingPadding()) { when (current) {
                    Page.HOME -> SettingsScreen(javy, null, { p -> go(p) }, { go(Page.CUSTOMIZE) }, toWorkflows, { go(Page.ABILITIES) }) { go(Page.LOGS) }
                    Page.SETTINGS -> when {
                        settingsOnly -> SettingsScreen(javy, null, { p -> go(p) }, { go(Page.CUSTOMIZE) }, toWorkflows, { go(Page.ABILITIES) }) { go(Page.LOGS) }
                        tabs -> SettingsScreen(javy, null, { p -> go(p) }, onAbilities = { go(Page.ABILITIES) }) { go(Page.LOGS) }
                        else -> SettingsScreen(javy, { go(Page.HOME) }, { p -> go(p) }, onAbilities = { go(Page.ABILITIES) }) { go(Page.LOGS) }
                    }
                    // A tapped example runs as typed input; the phone goes home to show it, the PC's popup shows it (owner).
                    Page.ABILITIES -> AbilitiesScreen(javy, { go(Page.SETTINGS) }) { e -> javy.send(e); go(if (settingsOnly) Page.SETTINGS else Page.HOME) }
                    Page.LOGS -> LogsScreen(javy) { go(Page.SETTINGS) }
                    Page.ADVANCED -> AdvancedScreen(javy) { go(Page.SETTINGS) }
                    Page.DEVELOPER -> DeveloperScreen(javy) { go(Page.SETTINGS) }
                    Page.MODELS -> javy.platform.models?.let { ModelsScreen(javy, it, image = false) { go(Page.SETTINGS) } } ?: run { go(Page.SETTINGS) }
                    Page.IMAGE_MODELS -> javy.platform.models?.let { ModelsScreen(javy, it, image = true) { go(Page.SETTINGS) } } ?: run { go(Page.SETTINGS) }
                    Page.SPEECH_MODELS -> SpeechModelsScreen(javy) { go(Page.SETTINGS) }
                    Page.CUSTOMIZE -> CustomizeScreen(javy, if (tabs) null else ({ go(if (settingsOnly) Page.SETTINGS else Page.HOME) })) { go(Page.WAKE_TRAINING) }
                    Page.WAKE_TRAINING -> WakeTrainingScreen(javy) { go(Page.CUSTOMIZE) }
                    // The phone goes home to show the run (owner).
                    Page.WORKFLOWS -> WorkflowsScreen(javy, if (tabs) null else ({ go(workflowsBack.takeIf { it != Page.WORKFLOWS } ?: Page.HOME) })) { if (tabs) go(Page.HOME) }
                } }
            }
        }
        val tab = if (current in setOf(Page.MODELS, Page.IMAGE_MODELS, Page.SPEECH_MODELS, Page.LOGS, Page.ABILITIES, Page.ADVANCED, Page.DEVELOPER)) Page.SETTINGS
            else if (current == Page.WAKE_TRAINING) Page.CUSTOMIZE else current
        if (rail) Row(Modifier.fillMaxSize()) { JavyRail(tabList, tab) { go(it) }; Pages(Modifier.weight(1f).fillMaxHeight()) }
        else Column(Modifier.fillMaxSize()) {
            Pages(Modifier.weight(1f).fillMaxWidth())
            if (tabs) JavyTabs(tabList, tab) { go(it) }
        }
        if (showCertDialog) ProxyCertDialog(javy)
        if (showCertDialog) ActionConfirmDialog()
    } }
}

private val TABS = listOf(Triple(Page.HOME, "Home", Icons.Filled.Home), Triple(Page.WORKFLOWS, "Workflows", Icons.AutoMirrored.Filled.List),
    Triple(Page.CUSTOMIZE, "Customize", Icons.Filled.Face), Triple(Page.SETTINGS, "Settings", Icons.Filled.Settings))

/** The tabs as a rail at the left (landscape, tablets; owner). */
@Composable
private fun JavyRail(tabs: List<Triple<Page, String, androidx.compose.ui.graphics.vector.ImageVector>>, current: Page, go: (Page) -> Unit) {
    androidx.compose.material3.NavigationRail(containerColor = CardBg) {
        Spacer(Modifier.weight(1f))
        tabs.forEach { (p, label, icon) ->
            androidx.compose.material3.NavigationRailItem(current == p, { go(p) }, { Icon(icon, null) }, label = { Text(tr(label)) },
                colors = androidx.compose.material3.NavigationRailItemDefaults.colors(selectedIconColor = Color.Black, selectedTextColor = Color.White,
                    indicatorColor = Color.White, unselectedIconColor = Color.White.copy(alpha = 0.6f), unselectedTextColor = Color.White.copy(alpha = 0.6f)),
                modifier = Modifier.padding(vertical = 4.dp))
        }
        Spacer(Modifier.weight(1f))
    }
}

/** The phone's tabs (owner): Home, Workflows, Customize, Settings. */
@Composable
private fun JavyTabs(tabs: List<Triple<Page, String, androidx.compose.ui.graphics.vector.ImageVector>>, current: Page, go: (Page) -> Unit) {
    NavigationBar(containerColor = CardBg) {
        tabs.forEach { (p, label, icon) ->
            NavigationBarItem(current == p, { go(p) }, { Icon(icon, null) }, label = { Text(tr(label)) },
                colors = NavigationBarItemDefaults.colors(selectedIconColor = Color.Black, selectedTextColor = Color.White,
                    indicatorColor = Color.White, unselectedIconColor = Color.White.copy(alpha = 0.6f), unselectedTextColor = Color.White.copy(alpha = 0.6f)))
        }
    }
}

/** The certificate warning as a dialog over Javy's screens (the PC shows [ProxyCertWarning] in its own window). */
@Composable
fun ProxyCertDialog(javy: Javy) {
    val p by ProxyTrust.prompt.collectAsState()
    p?.let { prompt ->
        androidx.compose.ui.window.Dialog(onDismissRequest = {}, properties = androidx.compose.ui.window.DialogProperties(
            dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
            Box(Modifier.padding(20.dp).widthIn(max = 560.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFF16161D))) {
                ProxyCertWarning(javy, prompt)
            }
        }
    }
}

/** An "ask" action waiting for the owner (the PC shows [ActionConfirmCard] in its own window). */
@Composable
fun ActionConfirmDialog() {
    val osm by OsmConfirm.pending.collectAsState()
    osm?.let { pending ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { OsmConfirm.answer(pending, null) }, properties = androidx.compose.ui.window.DialogProperties(
            dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
            Box(Modifier.padding(16.dp).widthIn(max = 520.dp).heightIn(max = 720.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFF16161D))) {
                OsmDraftCard(pending)
            }
        }
    }
    val p by ActionConfirm.pending.collectAsState()
    p?.let { pending ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { ActionConfirm.answer(pending, false) }, properties = androidx.compose.ui.window.DialogProperties(
            dismissOnClickOutside = false, usePlatformDefaultWidth = false)) {
            Box(Modifier.padding(20.dp).widthIn(max = 480.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xFF16161D))) {
                ActionConfirmCard(pending)
            }
        }
    }
}

/** "Delete these 3 files and folders?" with the list, and Don't allow / Allow. */
@Composable
fun ActionConfirmCard(p: ActionConfirm.Pending, modifier: Modifier = Modifier) {
    val lines = p.request.text.lines()
    val amber = Color(0xFFFFB443)
    // An email or chat message Jav wrote (owner: confirmed here before it's sent): the draft as text, Send / Don't send.
    val send = p.request.action in setOf("email.send", "email.reply", "message.send")
    Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, null, tint = amber, modifier = Modifier.size(32.dp))
            Text(tr(lines.first()), color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp))
        }
        if (lines.size > 1) Column(Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.06f)).verticalScroll(rememberScrollState()).padding(12.dp)) {
            if (send) androidx.compose.foundation.text.selection.SelectionContainer { Text(lines.drop(1).joinToString("\n").trim(), color = Color.White, fontSize = 14.sp) }
            else lines.drop(1).forEach { Text(it, color = Color.White, fontSize = 13.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace) }
        }
        if (!send) Text(tr("Jav wants to do this on {0}.", p.request.device), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
            OutlinedButton({ ActionConfirm.answer(p, false) }) { Text(tr(if (send) "Don't send" else "Don't allow"), color = Color.White) }
            Button({ ActionConfirm.answer(p, true) }, colors = ButtonDefaults.buttonColors(containerColor = amber)) { Text(tr(if (send) "Send" else "Allow"), color = Color.Black) }
        }
    }
}

/** The big warning: what happened, the fingerprint(s), and Trust / Don't trust. */
@Composable
fun ProxyCertWarning(javy: Javy, p: CertPrompt, modifier: Modifier = Modifier) {
    val changed = p.pinned.isNotEmpty()
    val brain by javy.brain.collectAsState()
    val danger = Color(0xFFFF5A5F)
    val amber = Color(0xFFFFB443)
    val accent = if (changed) danger else amber
    Column(modifier.verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, null, tint = accent, modifier = Modifier.size(40.dp))
            Text(if (changed) tr("The proxy's certificate changed") else tr("Unrecognized proxy certificate"),
                color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp))
        }
        val proxy = brain?.config?.capUrl.orEmpty().ifBlank { tr("the proxy") }
        Text(
            if (changed) tr("The certificate of {0} is not the one you trusted before. That happens when the proxy was " +
                "reinstalled or got a new certificate, but it is also exactly what someone intercepting the connection " +
                "would look like. Javy stopped talking to the proxy: nothing was sent, not your password.", proxy)
            else tr("Javy is connecting to {0} for the first time and can't tell yet that it's really your proxy. Nothing " +
                "was sent, not your password.", proxy),
            color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp)
        Text(if (changed) tr("Only trust the new certificate if you changed the proxy yourself and the fingerprint below matches the one it prints when it starts (\"TLS fingerprint …\").")
            else tr("Trust it only if the fingerprint below matches the one your proxy prints when it starts (\"TLS fingerprint …\")."),
            color = accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        @Composable fun Fp(label: String, fp: String, color: Color) = Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.06f)).padding(12.dp)) {
            Text(label, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
            Text(fp, color = color, fontSize = 13.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
        }
        Fp(if (changed) tr("New certificate (SHA-256)") else tr("Certificate (SHA-256)"), p.seen, Color.White)
        if (changed) Fp(tr("The one you trusted"), p.pinned, Color.White.copy(alpha = 0.6f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
            OutlinedButton({ ProxyTrust.reject(p) }) { Text(tr("Don't trust"), color = Color.White) }
            Button({ ProxyTrust.trust(javy, p) }, colors = ButtonDefaults.buttonColors(containerColor = accent)) {
                Text(if (changed) tr("Trust the new certificate") else tr("Trust this certificate"), color = Color.Black)
            }
        }
    }
}

@Composable
private fun Home(javy: Javy, blobTop: Boolean, onSettings: () -> Unit, onCustomize: () -> Unit, onWorkflows: (() -> Unit)?, icons: Boolean = true) {
    val settings by javy.settings.collectAsState()
    val accent = settings.themeColor.asColor()
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
        if (blobTop) listOf(accent.copy(alpha = 0.16f), Bg, Bg) else listOf(Bg, Bg, accent.copy(alpha = 0.16f))))) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val brain by javy.brain.collectAsState()
                Text(brain?.config?.name ?: "Jav", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                ListeningPill(javy)
                if (icons) {   // the phone has tabs instead (owner)
                    IconButton(onCustomize) { Icon(Icons.Filled.Face, tr("Customize"), tint = Color.White.copy(alpha = 0.8f)) }
                    if (onWorkflows != null) IconButton(onWorkflows) { Icon(Icons.AutoMirrored.Filled.List, tr("Workflows"), tint = Color.White.copy(alpha = 0.8f)) }
                    IconButton(onSettings) { Icon(Icons.Filled.Settings, tr("Settings"), tint = Color.White.copy(alpha = 0.8f)) }
                } else Spacer(Modifier.width(12.dp))
            }
            // The phone's home always has the type box (owner: the switch is for the overlay). A short screen (landscape)
            // gets a smaller blob, so the answer and the box still fit.
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val blob = when { maxHeight < 420.dp -> 110.dp; maxHeight < 600.dp -> 160.dp; else -> 240.dp }
                // The phone opened with nothing answered yet (owner): the support card where the answer goes, when it's due.
                val phone = javy.platform.kind == "android"
                JavyPanel(javy, blobTop, Modifier.fillMaxSize().padding(top = if (blobTop) 12.dp else 0.dp), blobSize = blob,
                    showInput = if (phone) true else null,
                    idleCard = if (phone && Support.cardDue(settings)) ({ SupportCard(javy, Modifier.padding(horizontal = 16.dp)) }) else null)
            }
        }
    }
}

/** Time left of a "be quiet" pause as m:ss, ticking every second; null when not paused. */
@Composable
fun quietLeft(javy: Javy): String? {
    val until by javy.quietUntil.collectAsState()
    if (until == 0L) return null
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(until) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(1000 - now % 1000) } }
    return formatLeft(until - now)
}

/** 95 000 ms → "1:35"; an hour or more → "1:02:05". */
fun formatLeft(ms: Long): String {
    val s = ((ms + 999) / 1000).coerceAtLeast(0)
    fun two(n: Long) = n.toString().padStart(2, '0')
    return if (s >= 3600) "${s / 3600}:${two(s / 60 % 60)}:${two(s % 60)}" else "${s / 60}:${two(s % 60)}"
}

/** Stop-listening choices (owner): holding the listening pill, and the PC tray's "Stop listening for". */
val QUIET_CHOICES: List<Pair<String, Long>> = listOf("5 minutes" to 5, "15 minutes" to 15, "30 minutes" to 30, "1 hour" to 60,
    "2 hours" to 120, "5 hours" to 300, "10 hours" to 600, "1 day" to 1440).map { (l, m) -> l to m * 60_000L }

/** On / off for the wake word (the same switch as the Quick Settings tile and the tray icon). */
@Composable
fun ListeningPill(javy: Javy) {
    val s by javy.settings.collectAsState()
    val left = quietLeft(javy)
    val on = s.listening && left == null
    // Hold (owner): a menu of how long to stop listening; a tap is on / off, or ends the timer.
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.clip(RoundedCornerShape(16.dp)).background(if (on) s.themeColor.asColor().copy(alpha = 0.25f) else Color.White.copy(alpha = 0.08f))
            .combinedClickable(onLongClick = { menu = true }) { if (left != null) javy.endQuiet() else javy.setListening(!on) }
            .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (on) Color(0xFF3DDC97) else if (left != null) Color(0xFFFFB443) else Color.Gray))
            Spacer(Modifier.width(8.dp))
            // While quiet: the countdown in place of Listening / Not listening (owner).
            Text(left ?: if (on) tr("Listening") else tr("Not listening"), color = Color.White, fontSize = 13.sp,
                fontWeight = if (left != null) FontWeight.SemiBold else null)
        }
        DropdownMenu(menu, { menu = false }, containerColor = CardBg) {
            Text(tr("Stop listening for"), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            QUIET_CHOICES.forEach { (label, ms) ->
                DropdownMenuItem({ Text(tr(label), color = Color.White) }, { menu = false; javy.quietFor(ms) })
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------- Settings

@Composable
internal fun Screen(title: String, onBack: (() -> Unit)?, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(8.dp).then(if (onBack == null) Modifier.padding(start = 12.dp, top = 8.dp) else Modifier),
            verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back"), tint = Color.White) }
            Text(tr(title), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.fillMaxWidth().widthIn(max = 720.dp)) { Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { content() } }
        }
    }
}

@Composable
fun Section(title: String, trailing: (@Composable () -> Unit)? = null, content: @Composable () -> Unit) = Findable(title) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardBg).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr(title), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            trailing?.invoke()
        }
        content()
    }
}

@Composable
fun SwitchRow(title: String, detail: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Findable(title) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(tr(title), color = if (enabled) Color.White else Color.Gray, fontSize = 16.sp)
            if (detail != null) Text(tr(detail), color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp, lineHeight = 17.sp)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked, onChange, enabled = enabled, colors = SwitchDefaults.colors(checkedTrackColor = Color(0xFF6E56CF)))
    }
}

@Composable
internal fun Choice(options: List<Pair<String, String>>, selected: String, onSelect: (String) -> Unit) {
    // Scrolls sideways when it doesn't fit (the gender choice on a phone).
    Row(Modifier.horizontalScroll(rememberScrollState()).clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.06f)).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEach { (value, label) ->
            val on = value == selected
            Text(tr(label), color = if (on) Color.Black else Color.White, fontSize = 14.sp, maxLines = 1, softWrap = false,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(if (on) Color.White else Color.Transparent)
                    .clickable { onSelect(value) }.padding(horizontal = 14.dp, vertical = 8.dp))
        }
    }
}

@Composable
private fun SettingsScreen(javy: Javy, onBack: (() -> Unit)?, onModels: (Page) -> Unit = {}, onCustomize: (() -> Unit)? = null,
                           onWorkflows: (() -> Unit)? = null, onAbilities: (() -> Unit)? = null, onLogs: () -> Unit = {}) = Screen("Settings", onBack) {
    val s by javy.settings.collectAsState()
    val vaEngine by javy.va.collectAsState()
    val vpuEngine by javy.vpu.collectAsState()
    val brain by javy.brain.collectAsState()
    val dcm by javy.dcm.collectAsState()

    // Search (owner: "a search feature on phone and pc for all these features"): while typing, the results stand in for the page.
    var query by remember { mutableStateOf("") }
    if (SettingsSearch(javy, query, { query = it }) { p -> if (p != Page.SETTINGS) onModels(p) }) return@Screen

    BrandBanner()
    SupportBanner(javy)
    if (onCustomize != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardBg).clickable { onCustomize() }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Blob(0.3f, Phase.IDLE, s.themeColor.asColor(), Modifier.size(44.dp))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(tr("Customize {0}", brain?.config?.name?.ifBlank { null } ?: "Jav"), color = Color.White, fontSize = 16.sp)
            Text(tr("Look, name, wake words, personality"), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
        }
        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.rotate(180f))
    }
    // Workflows (owner: a big button like Customize, right under it).
    if (onWorkflows != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardBg).clickable { onWorkflows() }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(s.themeColor.asColor().copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.List, null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(tr("Workflows"), color = Color.White, fontSize = 16.sp)
            Text(tr("Step-by-step routines Jav runs for you"), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
        }
        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.rotate(180f))
    }
    // What Jav can do (owner: another big button, on the phone too).
    if (onAbilities != null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardBg).clickable { onAbilities() }.padding(16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(s.themeColor.asColor().copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Star, null, tint = Color.White, modifier = Modifier.size(24.dp))
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(tr("What Jav can do"), color = Color.White, fontSize = 16.sp)
            Text(tr("Everything Jav can do here, with things to say"), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
        }
        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.rotate(180f))
    }

    vaEngine?.let { e ->
        val va by e.config.collectAsState()
        Section("Voice") {
            var thr by remember(va) { mutableStateOf(va.thresholdFor("jav")) }
            Findable("Wake word sensitivity") { Text(tr("Wake word sensitivity: {0} %", ((1 - thr) * 100).toInt()), color = Color.White, fontSize = 15.sp) }
            if (va.trainedThresholds.isNotEmpty()) Text(tr("Words trained on your voice keep their own: {0}", va.trainedThresholds.keys.joinToString { wakeWordName(it) }),
                color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
            Slider(1 - thr, { thr = 1 - it }, valueRange = 0.05f..0.7f, onValueChangeFinished = {
                // Every wake word (owner: "I said jay like 10 times and it heard me twice": the slider only moved "jav", the others
                // kept their trained 0.6 / 0.7).
                val labels = e.snapshot.value.wakeLabels + va.wakeThresholds.keys + "jav"
                val c = va.copy(wakeThreshold = thr, wakeThresholds = labels.associateWith { thr })
                e.updateConfig(c); javy.platform.saveVa(c)
            })
            var follow by remember(va) { mutableStateOf(va.continuationWindowMs / 1000f) }
            Findable("Follow-up window") { Text(if (follow.toInt() == 0) tr("Follow-up window: off") else tr("Follow-up window: {0} s", follow.toInt()), color = Color.White, fontSize = 15.sp) }
            // Down to 0 (owner: "if you don't want that"): the conversation ends when you stop talking, unless Jav asks something.
            Slider(follow, { follow = it }, valueRange = 0f..60f, onValueChangeFinished = {
                val c = va.copy(continuationWindowMs = (follow * 1000).toLong()); e.updateConfig(c); javy.platform.saveVa(c)
            })
            // Which microphone (owner: "does it use my earbud's microphone?": it didn't, the phone's own was used).
            if (javy.platform.kind == "android") {
                Findable("Microphone") { Text(tr("Microphone"), color = Color.White, fontSize = 15.sp) }
                Choice(listOf("auto" to "Auto", "headset" to "Earbuds too", "phone" to "Phone"), va.mic) { m ->
                    val c = va.copy(mic = m); e.updateConfig(c); javy.platform.saveVa(c)
                }
                Text(tr(when (va.mic) {
                    "headset" -> "Bluetooth earbuds' microphone when connected: they stay in call mode while Jav listens for its name, so music on them sounds worse"
                    "phone" -> "Always the phone's own microphone"
                    else -> "A wired or USB headset's microphone when plugged in, else the phone's (Bluetooth music stays clear)"
                }), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp)
            }
        }
    }

    vpuEngine?.let { e ->
        val vpu by e.config.collectAsState()
        Section("Speech recognition") {
            // Its own processor, apart from the brain's: speech on the NPU and the brain on the CPU works, or the reverse.
            if (javy.platform.vpuProcessors.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Findable("Speech processor") { Text(tr("Processor"), color = Color.White, fontSize = 16.sp) }
                Dropdown(javy.platform.vpuProcessors, vpu.processor) { p ->
                    if (p != vpu.processor) { val c = vpu.copy(processor = p); javy.platform.saveVpu(c); javy.platform.restartVpu() }
                }
            }
            if (javy.platform.speechModels.size > 1)
                PageRow(tr("Speech models"), speechModelLabel(vpu.modelFile)) { onModels(Page.SPEECH_MODELS) }
            SwitchRow("Faster finals", "Quicker, a bit less accurate", vpu.fastFinals) { on ->
                val c = vpu.copy(fastFinals = on); e.updateConfig(c); javy.platform.saveVpu(c)
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Findable("Spoken languages") { Text(tr("Spoken languages"), color = Color.White, fontSize = 16.sp) }
                SpokenLanguages(vpu.languages) { ls ->
                    val c = vpu.copy(language = ls.joinToString(","))
                    val newModel = c.modelFile != vpu.modelFile
                    e.updateConfig(c); javy.platform.saveVpu(c)
                    if (newModel) javy.platform.restartVpu()   // English alone and the rest use different models
                }
            }
        }
    }

    val tick by javy.configTick.collectAsState()
    // While the brain restarts (Save and reconnect, a new model…) its settings stay where they are, faded and not
    // tappable, with a spinner by Proxy (owner: the whole section vanished and the page jumped).
    var lastBrain by remember { mutableStateOf<jav.brain.Supervisor?>(null) }
    if (brain != null) lastBrain = brain
    val restarting = brain == null
    // …and the spinner stays until the proxy link is back (or 20 s: then the red marks say it didn't connect).
    var reconnecting by remember { mutableStateOf(false) }
    val jLinked by javy.platform.brainLinked.collectAsState()
    LaunchedEffect(restarting) { if (restarting) reconnecting = true else if (reconnecting) { kotlinx.coroutines.delay(20_000); reconnecting = false } }
    LaunchedEffect(jLinked) { if (jLinked == true && !restarting) reconnecting = false }
    val shown = brain ?: lastBrain
    shown?.let { b ->
      val fade by androidx.compose.animation.core.animateFloatAsState(if (restarting) 0.4f else 1f)
      Column(Modifier.fillMaxWidth().graphicsLayer { alpha = fade }.then(if (restarting) Modifier.pointerInput(Unit) {
          awaitPointerEventScope { while (true) awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.forEach { it.consume() } }
      } else Modifier), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val cfg = remember(tick, b) { b.config }
        Section("Brain") {
            var processor by remember(cfg) { mutableStateOf(cfg.model.processor) }
            // Owner: "make it separate pages, the brain models, image models and the whisper models. It's all too crammed".
            javy.platform.models?.let { store ->
                PageRow(tr("Brain models"), if (cfg.model.kind == "none") tr("No model") else b.llm.name) { onModels(Page.MODELS) }
                val images = remember(tick) { store.visionRows() }
                if (images.isNotEmpty()) PageRow(tr("Image models"),
                    images.firstOrNull { it.installed }?.entry?.name ?: tr("None installed")) { onModels(Page.IMAGE_MODELS) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Findable("Brain processor") { Text(tr("Processor"), color = Color.White, fontSize = 16.sp) }
                Dropdown(javy.platform.processors, processor) { processor = it }
            }
            SaveButton(processor != cfg.model.processor, "Save & reload") {
                javy.saveBrain(cfg.copy(model = cfg.model.copy(processor = processor)), restart = true)
            }
        }
        // App language (owner): not here; Android's app info → Language sets it (AppLanguage keeps the setting in step).
        Section("Interrupt") {
            // Talking while Jav thinks or acts (owner): only after the wake word by default.
            Choice(listOf("anytime" to "Anytime", "keyword" to "On keyword", "add" to "Add information", "never" to "Never"), cfg.interrupt) { v ->
                javy.saveBrain(cfg.copy(interrupt = v), restart = false)
            }
            // Talking over the finished answer (owner): on = always; off = the choice above covers it too.
            SwitchRow("Interrupt while speaking", null, cfg.interruptSpeaking) { on ->
                javy.saveBrain(cfg.copy(interruptSpeaking = on), restart = false)
            }
        }
        // Owner: "limited to about 5 sub steps": a ceiling only, Jav answers as soon as it can.
        Section("Maximum steps per request") {
            Choice(listOf("6" to "6", "10" to "10", "15" to "15", "20" to "20", "30" to "30"), cfg.maxSteps.toString()) { v ->
                javy.saveBrain(cfg.copy(maxSteps = v.toInt()), restart = false)
            }
        }
        // Owner: "after a long while the context should be cleared … 10m, 30m, 1h, 2h, 5h, …": nothing said that long → a fresh
        // conversation (remembered facts stay).
        Section("Clear the conversation after") {
            val forget = listOf("0" to "Never", "10" to "10 min", "30" to "30 min", "60" to "1 hour", "120" to "2 hours", "300" to "5 hours", "1440" to "1 day")
            Dropdown(forget.map { it.first }, cfg.forgetAfterMin.toString(), { v -> tr(forget.firstOrNull { it.first == v }?.second ?: "$v min") }) { v ->
                javy.saveBrain(cfg.copy(forgetAfterMin = v.toInt()), restart = false)
            }
        }
        Section("Free memory when idle") {
            // Speech recognition and the brain's model are freed after this long unused; the wake word keeps listening
            // and the next request loads them again (a few seconds). Owner's option, for RAM / battery.
            val minutes = cfg.unloadAfterMin
            Choice(listOf("0" to "Never", "10" to "10 min", "30" to "30 min", "60" to "1 hour"), minutes.toString()) { v ->
                val m = v.toInt()
                javy.saveBrain(cfg.copy(unloadAfterMin = m), restart = false)
                (b.llm as? jav.brain.IdleLlm)?.idleMs = m * 60_000L
                vpuEngine?.let { e ->
                    val c = e.config.value.copy(unloadAfterMin = m); e.updateConfig(c); javy.platform.saveVpu(c)
                    (e.stt as? jav.vpu.IdleSpeechToText)?.idleMs = m * 60_000L
                }
            }
            val scope = androidx.compose.runtime.rememberCoroutineScope()
            var freed by remember { mutableStateOf<String?>(null) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton({ scope.launch { freed = javy.unloadNow() } }) { Text(Strings.t("Unload now"), color = Color.White) }
                freed?.let { Text(Strings.t(it), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp) }
            }
        }
        Section("Web search") {
            var engine by remember(cfg) { mutableStateOf(cfg.searchEngine) }
            var url by remember(cfg) { mutableStateOf(cfg.searchUrl) }
            Choice(listOf("duckduckgo" to "DuckDuckGo", "wikipedia" to "Wikipedia", "searxng" to "SearXNG", "custom" to "Custom", "off" to "Off"), engine) { engine = it }
            if (engine == "searxng" || engine == "custom")
                OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(if (engine == "searxng") tr("Instance address (https://…)") else tr("Search address, %s = the query")) })
            SaveButton(engine != cfg.searchEngine || url != cfg.searchUrl) {
                javy.saveBrain(cfg.copy(searchEngine = engine, searchUrl = url.trim()), restart = false)
            }
        }
        Section("Proxy", trailing = {
            if (restarting || reconnecting) androidx.compose.material3.CircularProgressIndicator(Modifier.size(14.dp), color = Color.White.copy(alpha = 0.8f), strokeWidth = 2.dp)
        }) {
            var url by remember(cfg) { mutableStateOf(cfg.capUrl) }
            var pin by remember(cfg) { mutableStateOf(cfg.capFingerprint) }
            val linked by javy.platform.brainLinked.collectAsState()
            val dcmLink = dcm?.linkState?.collectAsState()?.value
            // Knowledge: the knowledge server is online at the proxy (a device with the "knowledge" capability).
            val devs by b.devices.collectAsState()
            // The brain only refreshes its device list when it works: ask the proxy while this page is open.
            LaunchedEffect(b) { while (true) { runCatching { b.refreshDevices(force = true) }; kotlinx.coroutines.delay(10_000) } }
            val knowledgeOn = devs.any { it.connected && "knowledge" in it.capabilities }
            val workflowsOn = devs.any { it.connected && "workflows" in it.capabilities }
            // Lime check = linked, red ✗ = not (owner).
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                LinkMark("Jav", linked == true)
                LinkMark("Device control", dcmLink?.connected == true)
                LinkMark("Knowledge", knowledgeOn)
                LinkMark("Workflows", workflowsOn)
            }
            OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text(tr("Address (https://host:7720 or https://name)")) }, singleLine = true)
            OutlinedTextField(pin, { pin = it }, Modifier.fillMaxWidth(), label = { Text(tr("Certificate fingerprint (optional)")) }, singleLine = true)
            fun connect() {
                javy.saveBrain(cfg.copy(capUrl = url.trim(), capPassword = "", capFingerprint = pin.trim()), restart = true)
                // Device control links to the same proxy.
                runCatching { URI(url.trim()) }.getOrNull()?.let { u ->
                    dcm?.let { d ->
                        val c = d.config.value.copy(proxyHost = u.host.orEmpty(), proxyPort = jav.brain.proxyPortOf(u))
                        if (c == d.config.value) { d.stop(); d.start() } else d.updateConfig(c)   // unchanged: dial again (retry)
                    }
                }
            }
            // The password is asked once, to pair this Jav and its device control with the proxy, and not stored (owner).
            var asking by remember { mutableStateOf(false) }
            // Also enabled while the link is down (owner): retry.
            SaveButton(url != cfg.capUrl || pin != cfg.capFingerprint || cfg.capPassword.isNotEmpty() ||
                (url.isNotBlank() && !restarting && (linked != true || (dcm != null && dcmLink?.connected != true))), "Save & connect") {
                if (url.isBlank()) connect() else asking = true
            }
            if (asking) PairDialog(onDismiss = { asking = false }) { password -> javy.platform.pairProxy(url.trim(), pin.trim(), password).also { if (it == null) { asking = false; connect() } } }
            // The proxy's clients (owner): view, add, remove; the password is asked when it opens and not kept.
            var managing by remember { mutableStateOf(false) }
            if (cfg.capUrl.isNotBlank()) Findable("Manage clients") { OutlinedButton({ managing = true }) { Text(tr("Manage clients"), color = Color.White) } }
            if (managing) ProxyClientsDialog(cfg.capUrl, cfg.capFingerprint,
                own = listOfNotNull(dcm?.config?.value?.uuid?.let { it.lowercase() to "this device" }).toMap(),
                onDismiss = { managing = false })
        }
          }
    }

    dcm?.let { d ->
        val version by d.capsVersion.collectAsState()
        val cfg by d.config.collectAsState()
        // Permissions are granted in other screens (Shizuku, Android settings): look again every 2 s, re-announce on a change.
        var poll by remember { mutableStateOf(0) }
        LaunchedEffect(d) { while (true) { kotlinx.coroutines.delay(2_000); poll++ } }
        val caps = remember(version, cfg, poll) { d.capabilityInfo() }
        var lastAvailable by remember { mutableStateOf<Set<String>?>(null) }
        LaunchedEffect(caps) {
            val now = caps.filter { it.available }.map { it.id }.toSet()
            if (lastAvailable != null && now != lastAvailable) d.capabilitiesChanged()
            lastAvailable = now
        }
        Section("Allowed on this device") {
            caps.forEach { c ->
                if (c.available) { LevelRow(c, d); javy.platform.CapabilityExtra(c.id) }
                else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(c.title, color = Color.White.copy(alpha = 0.6f), fontSize = 16.sp)
                        Text(c.reason?.replaceFirstChar { it.uppercase() } ?: tr("Unavailable here"), color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp)
                    }
                    if (!c.admin) TextButton({ javy.platform.fixCapability(c.id, c.reason) }) { Text(tr("Allow")) }
                }
            }
        }
    }

    javy.platform.ExtraSettings()

    // Fast simple tasks (owner: "above advanced settings … a switch for each category").
    FastTasksSection(javy)

    // Advanced (owner: signatures, Proxy Offload, OpenStreetMap: "a sub menu … above the logs panel").
    Section("Advanced") {
        PageRow(tr("Advanced settings"), tr("Signatures, Proxy Offload, OpenStreetMap")) { onModels(Page.ADVANCED) }
    }

    // Owner: a button to view the logs.
    Section("Logs") {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onLogs() }.padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(tr("View logs"), color = Color.White, fontSize = 16.sp)
                Text(tr("What Jav heard, decided and did lately"), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            }
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.rotate(180f))
        }
        // The developer page (owner: "a debug menu under logs … after 5 taps on the version").
        if (s.developer) PageRow(tr("Developer"), tr("Support banner, run actions, devices, messages to other Javs")) { onModels(Page.DEVELOPER) }
    }
    // The version (owner: "at the bottom of the settings ui"); 5 taps turn on the developer page.
    Box(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)) { VersionTaps(javy) }
}

private val LEVELS = listOf(jav.dcm.Levels.OFF to "Disable", jav.dcm.Levels.ASK to "Ask", jav.dcm.Levels.ON to "Enable")

/**
 * One capability: Disable / Ask / Enable (owner: "instead of switches use a select"), Ask = a popup before it runs.
 * Its actions open under it, each with its own select (never above the capability's).
 */
@Composable
private fun LevelRow(c: jav.dcm.CapabilityInfo, d: jav.dcm.DcmEngine) {
    var open by remember { mutableStateOf(false) }
    val mixed = c.level != jav.dcm.Levels.OFF && c.actionLevels.values.any { it != c.level }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).clickable(enabled = c.actionLevels.size > 1) { open = !open }) {
                Text(tr(c.title) + if (c.actionLevels.size > 1) (if (open) "  ▴" else "  ▾") else "", color = Color.White, fontSize = 16.sp)
                Text(if (mixed) tr("Some actions differ") else tr(c.description), color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp, lineHeight = 17.sp)
            }
            Spacer(Modifier.width(12.dp))
            LevelSelect(c.level) { d.setLevel(c.id, it) }
        }
        if (open) Column(Modifier.padding(start = 16.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            c.actionLevels.forEach { (action, level) ->
                // Greyed out where this device can't do it (owner: alarms the clock app doesn't take), with why.
                val missing = c.unavailableActions[action]
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(action.substringAfter('.'), color = Color.White.copy(alpha = if (c.level == jav.dcm.Levels.OFF || missing != null) 0.4f else 0.8f),
                            fontSize = 14.sp)
                        if (missing != null) Text(tr("Not possible here: {0}", missing), color = Color.White.copy(alpha = 0.4f), fontSize = 12.sp, lineHeight = 15.sp)
                    }
                    LevelSelect(level, enabled = c.level != jav.dcm.Levels.OFF && missing == null) { d.setLevel(action, it) }
                }
            }
        }
    }
}

/** A small dropdown: Disable / Ask / Enable. */
@Composable
private fun LevelSelect(level: String, enabled: Boolean = true, onSelect: (String) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val color = when (level) { jav.dcm.Levels.OFF -> Color.White.copy(alpha = 0.5f); jav.dcm.Levels.ASK -> Color(0xFFFFB443); else -> Color(0xFFB4F05A) }
    Box {
        Text(tr(LEVELS.first { it.first == level }.second) + "  ▾", color = if (enabled) color else color.copy(alpha = 0.35f), fontSize = 14.sp,
            modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f))
                .clickable(enabled = enabled) { menu = true }.padding(horizontal = 12.dp, vertical = 7.dp))
        androidx.compose.material3.DropdownMenu(menu, { menu = false }, containerColor = CardBg) {
            LEVELS.forEach { (v, label) ->
                androidx.compose.material3.DropdownMenuItem({ Text(tr(label), color = Color.White) }, { menu = false; if (v != level) onSelect(v) })
            }
        }
    }
}

@Composable
internal fun SaveButton(enabled: Boolean, label: String = "Save", onClick: () -> Unit) {
    Button(onClick, enabled = enabled, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) { Text(tr(label)) }
}

/** Material's "cancel": a solid circle with the ✗ cut out (only the core icons are bundled). */
private val CancelCircle = androidx.compose.ui.graphics.vector.ImageVector.Builder("Cancel", 24.dp, 24.dp, 24f, 24f).addPath(
    androidx.compose.ui.graphics.vector.addPathNodes("M12 2C6.47 2 2 6.47 2 12s4.47 10 10 10 10-4.47 10-10S17.53 2 12 2zm5 13.59L15.59 17 12 13.41 8.41 17 7 15.59 10.59 12 7 8.41 8.41 7 12 10.59 15.59 7 17 8.41 13.41 12 17 15.59z"),
    fill = androidx.compose.ui.graphics.SolidColor(Color.Black)).build()

/** Asks for the proxy's password, pairs, shows what went wrong. [pair] returns null when paired. */
@Composable
private fun PairDialog(onDismiss: () -> Unit, pair: suspend (String) -> String?) {
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    fun go() { if (pw.isNotEmpty() && !busy) { busy = true; error = null; scope.launch { error = pair(pw); busy = false } } }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = CardBg, titleContentColor = Color.White, textContentColor = Color.White.copy(alpha = 0.8f),
        title = { Text(tr("Proxy password")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Used once to pair this device. It isn't saved."), fontSize = 14.sp)
                OutlinedTextField(pw, { pw = it; error = null }, Modifier.fillMaxWidth(), label = { Text(tr("Password")) }, singleLine = true,
                    enabled = !busy, visualTransformation = PasswordVisualTransformation(), isError = error != null,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { go() }))
                error?.let { Text(it, color = Color(0xFFFF6B6B), fontSize = 13.sp) }
            }
        },
        confirmButton = {
            Button({ go() }, enabled = pw.isNotEmpty() && !busy, colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) {
                if (busy) androidx.compose.material3.CircularProgressIndicator(Modifier.size(16.dp), color = Color.Black, strokeWidth = 2.dp) else Text(tr("Connect"))
            }
        },
        dismissButton = { androidx.compose.material3.TextButton({ onDismiss() }, enabled = !busy) { Text(tr("Cancel"), color = Color.White) } },
    )
}

@Composable
private fun LinkMark(label: String, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr(label), color = Color.White.copy(alpha = 0.75f), fontSize = 13.sp, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(5.dp))
        Icon(if (ok) Icons.Filled.CheckCircle else CancelCircle, if (ok) "linked" else "not linked",
            tint = if (ok) Color(0xFFA3E635) else Color(0xFFEF4444), modifier = Modifier.size(17.dp))
    }
}

/** Languages Whisper hears well, by the code it takes. */
private val SPOKEN = listOf("en" to "English", "ro" to "Romanian", "es" to "Spanish", "fr" to "French", "de" to "German",
    "it" to "Italian", "pt" to "Portuguese", "nl" to "Dutch", "pl" to "Polish", "hu" to "Hungarian", "uk" to "Ukrainian",
    "ru" to "Russian", "tr" to "Turkish", "el" to "Greek", "ar" to "Arabic", "hi" to "Hindi", "zh" to "Chinese",
    "ja" to "Japanese", "ko" to "Korean")

/** Spoken languages (owner: a menu where you tick the ones Jav listens for). The last one can't be unticked. */
@Composable
private fun SpokenLanguages(selected: List<String>, onChange: (List<String>) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val on = selected.ifEmpty { listOf("en") }
    Box {
        OutlinedButton({ open = true }) {
            Text(on.joinToString(", ") { c -> SPOKEN.firstOrNull { it.first == c }?.second?.let(::tr) ?: c.uppercase() }, color = Color.White, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        DropdownMenu(open, { open = false }) {
            SPOKEN.forEach { (code, name) ->
                val ticked = code in on
                DropdownMenuItem({ Text(tr(name)) }, {
                    // stays open: tick several in a row
                    if (!ticked) onChange(SPOKEN.map { it.first }.filter { it in on || it == code })
                    else if (on.size > 1) onChange(on - code)
                }, leadingIcon = { Icon(Icons.Filled.Check, null, Modifier.size(18.dp).alpha(if (ticked) 1f else 0f)) })
            }
        }
    }
}

@Composable
internal fun Dropdown(options: List<String>, selected: String, label: (String) -> String = { it.uppercase() }, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton({ open = true }) { Text(label(selected), color = Color.White) }
        DropdownMenu(open, { open = false }) {
            options.forEach { o -> DropdownMenuItem({ Text(label(o)) }, { onSelect(o); open = false }) }
        }
    }
}

/** A row that opens another page: title, what's chosen there, an arrow. */
@Composable
internal fun PageRow(title: String, sub: String, onClick: () -> Unit) = Findable(title) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 16.sp)
            if (sub.isNotBlank()) Text(sub, color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
        }
        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.rotate(180f))
    }
}

// ---------------------------------------------------------------------------------------------------- Customize

@Composable
private fun CustomizeScreen(javy: Javy, onBack: (() -> Unit)?, onTrain: () -> Unit) = Screen("Customize", onBack) {
    val s by javy.settings.collectAsState()
    val brain by javy.brain.collectAsState()
    val vaEngine by javy.va.collectAsState()
    val snap by javy.vaSnapshot.collectAsState()

    Section("Colour") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Blob(0.35f, Phase.IDLE, s.themeColor.asColor(), Modifier.size(150.dp))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            ThemeColors.forEach { (c, name) ->
                val on = c == s.themeColor
                Box(Modifier.size(34.dp).clip(CircleShape).background(c.asColor())
                    .border(if (on) 3.dp else 0.dp, Color.White, CircleShape).clickable { javy.updateSettings { it.copy(themeColor = c) } },
                    contentAlignment = Alignment.Center) {
                    if (on) Icon(Icons.Filled.Check, tr(name), tint = Color.Black.copy(alpha = 0.7f), modifier = Modifier.size(18.dp))
                }
            }
        }
    }

    val tick by javy.configTick.collectAsState()
    brain?.let { b ->
        val cfg = remember(tick, b) { b.config }
        Section("Identity") {
            var name by remember(cfg) { mutableStateOf(cfg.name) }
            var gender by remember(cfg) { mutableStateOf(cfg.gender) }
            Findable("Name") { OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(tr("Name")) }, singleLine = true) }
            Findable("Gender") { Text(tr("Gender"), color = Color.White, fontSize = 16.sp) }
            Choice(listOf("" to "Not set", "male" to "Male", "female" to "Female", "neutral" to "Neutral"), gender) { gender = it }
            SaveButton(name.trim() != cfg.name || gender != cfg.gender) {
                javy.saveBrain(cfg.copy(name = name.trim().ifEmpty { "Jav" }, gender = gender), restart = false)
            }
        }
    }

    // Jav's voice (owner: natural, fast, 3 male and 3 female). Picking one plays a short sample in it.
    val out by javy.output.collectAsState()
    out?.let { o ->
        val oc by o.config.collectAsState()
        val voiceScope = rememberCoroutineScope()
        fun set(c: jav.output.OutputConfig) { o.updateConfig(c); javy.platform.saveOutput(c) }
        Section("Voice") {
            SwitchRow("Speak answers", if (oc.enabled) null else "Answers only show on screen", oc.enabled) { set(oc.copy(enabled = it)) }
            for ((g, title) in listOf("female" to "Female", "male" to "Male")) {
                Text(title, color = Color.White, fontSize = 16.sp)
                Choice(jav.output.Voices.all.filter { it.gender == g }.map { it.id to "${it.name} · ${if (it.british) "UK" else "US"}" }, oc.voice) { id ->
                    set(oc.copy(voice = id))
                    voiceScope.launch {
                        o.stop()
                        o.say(tr("Hi, I'm {0}. This is how I sound.", brain?.config?.name?.ifBlank { null } ?: "Jav"), id)
                    }
                }
            }
            var speed by remember(oc.speed) { mutableStateOf(oc.speed) }
            Findable("Voice speed") { Text(tr("Speed: {0} %", (speed * 100).toInt()), color = Color.White, fontSize = 15.sp) }
            Slider(speed, { speed = it }, valueRange = 0.8f..1.3f, onValueChangeFinished = { set(oc.copy(speed = (speed * 20).toInt() / 20f)) })
        }
    }

    // Jav's own voice volume (owner), on top of the system volume. Letting go plays a short line at that volume.
    val outSettings by javy.output.collectAsState()
    outSettings?.let { o ->
        val oc by o.config.collectAsState()
        val volScope = rememberCoroutineScope()
        Section("Volume") {
            // Both up to 150 % (owner); past 100 % the slider turns red-orange.
            var vol by remember(oc.volume) { mutableStateOf(oc.volume) }
            Findable("Voice volume") { Text(tr("Voice: {0} %", (vol * 100).toInt()), color = if (vol > 1.001f) BOOST else Color.White, fontSize = 15.sp) }
            BoostSlider(vol, { vol = it }, {
                val c = oc.copy(volume = Math.round(vol * 20) / 20f); o.updateConfig(c); javy.platform.saveOutput(c)
                if (c.volume > 0f && c.enabled) volScope.launch { o.stop(); o.say(tr("This loud."), c.voice) }
            })
            var chime by remember(s.chimeVolume) { mutableStateOf(s.chimeVolume) }
            Findable("Activation sound") { Text(tr("Activation sound: {0} %", (chime * 100).toInt()), color = if (chime > 1.001f) BOOST else Color.White, fontSize = 15.sp) }
            BoostSlider(chime, { chime = it }, {
                val v = Math.round(chime * 20) / 20f
                javy.updateSettings { it.copy(chimeVolume = v) }
                if (v > 0f) runCatching { javy.platform.playChime(s.wakeSound) }
            })
            // Other sound while Jav talks (owner: "none / lower volume / mute / pause when talking and music on").
            val modes = o.music?.modes ?: listOf("none")
            if (modes.size > 1) {
                Findable("Music while Jav talks") { Text(tr("Music while Jav talks"), color = Color.White, fontSize = 15.sp) }
                val names = mapOf("none" to "Leave it", "lower" to "Lower the volume", "mute" to "Mute", "pause" to "Pause")
                Choice(modes.map { it to (names[it] ?: it) }, oc.music.takeIf { it in modes } ?: "none") { m ->
                    val c = oc.copy(music = m); o.updateConfig(c); javy.platform.saveOutput(c)
                }
            }
        }
    }

    brain?.let { b ->
        val cfg = remember(tick, b) { b.config }
        Section("Location") {
            // Where "what's the weather?" means, when no place is named (weather.get).
            var place by remember(cfg) { mutableStateOf(cfg.location) }
            OutlinedTextField(place, { place = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("City, for the weather")) })
            SaveButton(place.trim() != cfg.location) { javy.saveBrain(cfg.copy(location = place.trim()), restart = false) }
        }
    }
    // Wake chime … Blob position (owner: they belong in Customize, after Colour, Identity and Voice).
    // No Listening switch here (owner: the pill, the tile and the tray have it).
    Section("Javy") {
        SwitchRow("Wake chime", null, s.chime) { on ->
            javy.updateSettings { it.copy(chime = on) }
            if (on) runCatching { javy.platform.playChime(s.wakeSound) }
        }
        if (s.chime) Choice(Chime.sounds, s.wakeSound) { id ->
            javy.updateSettings { it.copy(wakeSound = id) }
            runCatching { javy.platform.playChime(id) }
        }
        SwitchRow("Enable typing box", if (javy.platform.kind == "android") tr("In the overlay") else null, s.typeBoxOn(javy.platform.kind)) { on ->
            javy.updateSettings { it.copy(typeBox = on) }
        }
        if (javy.platform.kind == "android") SwitchRow("Open on wake word", null, s.openOnWake) { on ->
            javy.updateSettings { it.copy(openOnWake = on) }
        }
        // Pills under an answer (owner: in Customize's Javy section): links to what was found, short replies to tap.
        brain?.let { b ->
            val bc = remember(tick, b) { b.config }
            SwitchRow("Suggestion pills", null, bc.suggestions) { on -> javy.saveBrain(bc.copy(suggestions = on), restart = false) }
        }
        if (javy.platform.kind == "android") Row(verticalAlignment = Alignment.CenterVertically) {
            Findable("Blob position", Modifier.weight(1f)) { Text(tr("Blob position"), color = Color.White, fontSize = 16.sp) }
            Choice(listOf("bottom" to "Bottom", "top" to "Top"), s.blobPosition) { p -> javy.updateSettings { it.copy(blobPosition = p) } }
        }
    }

    vaEngine?.let { e ->
        val va by e.config.collectAsState()
        Section("Wake words") {
            snap.wakeLabels.forEach { label ->
                val on = va.wakeWordOn(label)
                val others = snap.wakeLabels.count { va.wakeWordOn(it) && it != label }
                SwitchRow(when (label) {
                    "jav" -> "Jav  (Jav, Javy, Jav jav, Jarvis)"
                    "janette" -> "Janette  (Janette, Jane, Janet)"
                    "youdevice" -> "You Device  (You Device, YouDevy)"
                    "jamey" -> "Jamey  (Jamey, Jamy, Jay)"
                    else -> label.replaceFirstChar { it.uppercase() }
                },
                    if (on && others == 0) tr("The last one stays on") else null, on, enabled = !(on && others == 0)) { want ->
                    val c = va.withWakeWord(label, want)
                    e.updateConfig(c); javy.platform.saveVa(c)
                }
            }
            // Wake word training (owner: "a wizard in which you train it to hear the wake word on your voice, like in bixby").
            PageRow(tr("Train them on your voice"), if (va.trainedThresholds.isEmpty()) tr("Say a wake word 10 times so Jav hears you better")
                else tr("Trained: {0}", va.trainedThresholds.keys.joinToString { wakeWordName(it) }), onTrain)
        }
    }

    brain?.let { b -> KnowledgeEditor(b) }
}

/** Personality and facts, read from and saved to the knowledge server through the proxy. */
@Composable
private fun KnowledgeEditor(b: jav.brain.Supervisor) {
    val devices by b.devices.collectAsState()
    val server = devices.firstOrNull { "knowledge" in it.capabilities && it.connected }
    val scope = rememberCoroutineScope()
    var personality by remember { mutableStateOf<String?>(null) }
    var facts by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf<Pair<String, String>?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    // No proxy (owner): memory and personality live on this device, edited here the same way.
    val local = b.localKnowledge
    LaunchedEffect(server?.uuid, local) {
        if (local != null) {
            val k = runCatching { local.snapshot() }.getOrNull()
            if (k != null) { val f = k.facts.joinToString("\n"); personality = k.personality; facts = f; loaded = k.personality to f }
            return@LaunchedEffect
        }
        if (server == null) return@LaunchedEffect
        val r = b.control(server.uuid, "knowledge.get", JsonObject(emptyMap()))
        val d = r?.data
        if (r?.ok == true && d != null) {
            val p = d["personality"]?.jsonPrimitive?.content.orEmpty()
            val f = (d["facts"] as? JsonArray)?.joinToString("\n") { it.jsonPrimitive.content }.orEmpty()
            personality = p; facts = f; loaded = p to f
        } else status = tr("Couldn't read: {0}", r?.error ?: tr("no answer"))
    }
    Section("Personality") {
        when {
            local != null && personality != null -> {
                Text(tr("Kept on this device (no proxy set)."), color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
                OutlinedTextField(personality!!, { personality = it }, Modifier.fillMaxWidth().height(160.dp))
            }
            server == null -> Text(tr("Knowledge server offline."),
                color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
            personality == null -> Text(status ?: "Loading…", color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp)
            else -> {
                OutlinedTextField(personality!!, { personality = it }, Modifier.fillMaxWidth().height(160.dp))
            }
        }
    }
    if ((server != null || local != null) && facts != null) Section("Facts") {
        Text(tr("One per line"), color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
        OutlinedTextField(facts!!, { facts = it }, Modifier.fillMaxWidth().height(440.dp))   // owner: twice as tall
        Row(verticalAlignment = Alignment.CenterVertically) {
            SaveButton(loaded != (personality to facts)) {
                if (local != null) {
                    status = runCatching { local.set(personality, facts!!.lines().map { it.trim() }.filter { it.isNotEmpty() }); loaded = personality!! to facts!!; tr("Saved") }
                        .getOrElse { tr("Not saved: {0}", it.message ?: "") }
                } else scope.launch {
                    val args = buildJsonObject {
                        put("personality", JsonPrimitive(personality!!))
                        put("facts", JsonArray(facts!!.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { JsonPrimitive(it) }))
                    }
                    val r = b.control(server!!.uuid, "knowledge.set", args)
                    status = if (r?.ok == true) { loaded = personality!! to facts!!; tr("Saved") } else tr("Not saved: {0}", r?.error ?: tr("no answer"))
                }
            }
            status?.let { Spacer(Modifier.width(12.dp)); Text(it, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp) }
        }
    }
}

/** Proxy Offload (owner: in Settings → Advanced now). */
@Composable
internal fun ProxyOffloadSection(javy: Javy, b: jav.brain.Supervisor, cfg: BrainConfig) {
    // Proxy Offload (owner): this Jav's thinking runs on another Jav's model, through the proxy (hearing, actions and
    // the voice stay here). None / Enabled (always; picks among the chosen Javs, any if none is chosen) / If available
    // (only while a chosen Jav is online, else this device's model). The Javs are pills, tapped on and off.
    if (cfg.capUrl.isBlank()) Section("Proxy Offload") {
        Text(tr("Link this Jav to a proxy first (Settings → Proxy)."), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
    }
    if (cfg.capUrl.isNotBlank()) Section("Proxy Offload") {
        val devs by b.devices.collectAsState()
        val javs = devs.filter { "ai" in it.capabilities }
        Choice(listOf("none" to "None", "on" to "Enabled", "available" to "If available"), cfg.model.offload) { m ->
            // Enabled doesn't load this device's model, the others do: a reload when that changes.
            if (m != cfg.model.offload) javy.saveBrain(cfg.copy(model = cfg.model.copy(offload = m)), restart = true)
        }
        if (cfg.model.offload != "none") {
            if (javs.isEmpty()) Text(tr("No other Jav on the proxy"), color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
            else Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                javs.forEach { j ->
                    val on = j.uuid in cfg.model.offloadJavs
                    Row(Modifier.clip(RoundedCornerShape(50)).background(if (on) Color.White else Color.White.copy(alpha = 0.08f))
                        .clickable {
                            val list = if (on) cfg.model.offloadJavs - j.uuid else cfg.model.offloadJavs + j.uuid
                            javy.saveBrain(cfg.copy(model = cfg.model.copy(offloadJavs = list)), restart = false)   // read on every call
                        }.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (j.connected) Color(0xFFA3E635) else Color(0xFFEF4444)))
                        Spacer(Modifier.width(8.dp))
                        Text(j.name.removePrefix("Jav on "), color = if (on) Color.Black else Color.White, fontSize = 14.sp, maxLines = 1)
                    }
                }
            }
            if (cfg.model.offloadJavs.isEmpty() && javs.isNotEmpty()) Text(tr("None picked: any online Jav"), color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
        }
    }
}
