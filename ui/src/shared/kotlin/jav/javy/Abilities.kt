package jav.javy

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Add
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * One thing Jav can do (owner: "a page showing all local capabilities of javy … an icon, a title of the feature and a
 * description … a minimized panel … example prompts … when you click one it goes to the home screen and runs it").
 * [needs]: actions (or "capability." prefixes) of which one has to be on some device or on Jav itself; empty = always.
 * The examples stay in English: that's what Jav's speech recognition and brain are set up for.
 */
class Ability(val icon: ImageVector, val title: String, val description: String, val examples: List<String>, val needs: List<String> = emptyList())

val ABILITIES = listOf(
    Ability(Icons.Filled.Face, "Questions and conversation", "Ask anything, think out loud, follow up: Jav remembers the conversation",
        listOf("Explain how a heat pump works", "What's a good name for a grey cat?", "Write a short birthday message for my sister")),
    Ability(Icons.Filled.Search, "Web search and pages", "Looks things up, reads web pages and finds pictures",
        listOf("Look up the latest CachyOS release", "Search Wikipedia for black holes", "Show me pictures of red pandas"), listOf("web.search", "web.read")),
    Ability(Icons.Filled.Star, "Weather", "Today, tomorrow or the week ahead, here or anywhere, with a picture of the sky now",
        listOf("What's the weather tomorrow?", "Will it rain in London today?"), listOf("weather.get")),
    Ability(Icons.Filled.LocationOn, "Places and maps", "Finds places nearby or by name on OpenStreetMap: a map, opening hours, open now, phone, directions",
        listOf("What are pizza places nearby?", "Which pharmacies are open near me?", "Is La Pronto Pizza open?",
            "Find me the address of the Polytechnic University of Timisoara"), listOf("places.search")),
    Ability(Icons.Filled.Edit, "Adding places to the map", "Adds a place you describe (a photo of its hours helps) to OpenStreetMap; you check it in a popup first",
        listOf("Add this bakery to OpenStreetMap: Brutăria Bună, Strada Mărășești 5, Timișoara"), listOf("osm.add")),
    Ability(Icons.Filled.Add, "Sending Jav files", "The + by the type box: files, photos and videos, the camera, a screenshot, audio, your location",
        listOf("What's in this picture?", "Summarize this PDF", "Transcribe this recording"), emptyList()),
    Ability(Icons.Filled.Build, "Math, units and money", "Calculations, unit conversions and exchange rates",
        listOf("What's 17 percent of 2340?", "Convert 5 miles to kilometers", "How much is 100 euros in dollars?"), listOf("math.calc", "units.convert", "exchange.convert")),
    Ability(Icons.Filled.Notifications, "Alarms, timers and stopwatch", "Alarms and timers in the phone's clock app (the PC has its own timers), a stopwatch on any device",
        listOf("Wake me up at 7 tomorrow", "Set a timer for 10 minutes", "Start the stopwatch", "What alarms do I have?"),
        listOf("alarm.createalarm", "timer.settimer", "stopwatch.start")),
    Ability(Icons.Filled.Place, "World clock", "The time anywhere in the world and how far ahead or behind you it is",
        listOf("What time is it in Tokyo?", "What's the time difference with New York?"), listOf("time.in")),
    Ability(Icons.Filled.Lock, "Passwords and random picks", "Passwords, PINs, names, numbers, coin flips and dice",
        listOf("Make me a 16 character password", "Flip a coin", "Give me 10 random names"), listOf("random.generate")),
    Ability(Icons.Filled.Favorite, "Memory", "Remembers what you tell it about yourself, and forgets on request",
        listOf("Remember that I like my coffee black", "What do you know about me?"), listOf("knowledge.remember")),
    Ability(Icons.Filled.PlayArrow, "Voice notes", "Records voice notes, transcribes them or any audio file with timestamps, and plays them",
        listOf("Start recording a voice note", "Stop recording", "Transcribe the last voice note", "Play the voice note"), listOf("voice.record")),
    Ability(Icons.Filled.Refresh, "Downloads", "Downloads files in the background with a progress bar, and says when they're done",
        listOf("Download the latest Firefox for Linux", "How's the download going?"), listOf("download.start")),
    Ability(Icons.AutoMirrored.Filled.List, "Files and folders", "Finds, opens, creates and reads files, PDFs included",
        listOf("Find my CV in Documents", "Open my Downloads folder", "Create a text file called ideas.txt"), listOf("filesystem.search", "launch.open")),
    Ability(Icons.Filled.Home, "Apps and windows", "Opens and closes apps, moves between windows and desktops",
        listOf("Open Firefox", "Close all my windows", "Switch to desktop 2"), listOf("launch.app", "window.list")),
    Ability(Icons.Filled.Notifications, "Music and media", "Plays, pauses and skips, says what's playing, changes the volume",
        listOf("Pause the music", "What's playing?", "Turn the volume up"), listOf("media.key", "media.info")),
    Ability(Icons.Filled.Info, "Screen and pictures", "Takes screenshots and describes what's on the screen or in a picture",
        listOf("Take a screenshot", "What's on my screen?", "Describe the last picture I downloaded"), listOf("screenshot.save", "screen.look", "picture.look")),
    Ability(Icons.Filled.Share, "Clipboard", "Sends what you copied from one device to the others",
        listOf("Send my clipboard to the other devices"), listOf("clipboard.share")),
    Ability(Icons.Filled.Settings, "Device status", "Memory, CPU, temperatures, battery and what's using them",
        listOf("How much memory is free?", "What's using my CPU?"), listOf("usage.get", "info.get")),
    Ability(Icons.Filled.Call, "Calls and texts", "Calls and texts your contacts, reads your recent SMS and the codes in them",
        listOf("Call mom", "Text Alex that I'm running late", "Read me the 2FA code I just got"), listOf("android-call.dial", "android-message.send", "android-message.list")),
    Ability(Icons.Filled.Person, "Contacts", "Numbers, emails, birthdays, addresses and how people are related to you",
        listOf("What's Ana's phone number?", "When is my mom's birthday?"), listOf("contacts.viewcontacts")),
    Ability(Icons.Filled.DateRange, "Calendar", "Your events: what's coming, new ones, changes and reminders",
        listOf("What's on my calendar tomorrow?", "Add a dentist appointment on Friday at 10"), listOf("calendar.viewevents")),
    Ability(Icons.Filled.CheckCircle, "Tasks", "Your to-do lists: add, change, finish and read tasks",
        listOf("Add buy milk to my tasks", "What are my tasks for today?"), listOf("android.viewtasks", "tasks.viewtasks")),
    Ability(Icons.Filled.Email, "Email", "Checks, reads, archives, deletes and sends mail, attachments included",
        listOf("Check my email", "Read my latest email", "Save the attachments of that email", "Delete that email"), listOf("email.viewemails")),
    Ability(Icons.Filled.MailOutline, "Chats", "Your Matrix chats: reads them, sends and deletes your messages, saves the files people sent",
        listOf("Check my chats", "Read my chat with Alex", "Save the file Alex sent", "Delete my last message to Alex"), listOf("message.viewchats")),
    Ability(Icons.Filled.ThumbUp, "Notifications and recaps", "What came in while you were away, summed up",
        listOf("What did I miss?", "Check my notifications"), listOf("notifications.check")),
    Ability(Icons.AutoMirrored.Filled.List, "Workflows", "Your step-by-step routines: run, create and schedule them by voice",
        listOf("Run my morning workflow", "Create a workflow called Movie night"), listOf("workflows.run")),
    Ability(Icons.AutoMirrored.Filled.Send, "Other Javs", "Talks to Jav on your other devices: messages, questions, silencing them",
        listOf("Tell the phone to check my calendar", "Silence the other Javs for 30 minutes"), listOf("ai.tell")),
    Ability(Icons.Filled.AccountCircle, "Jav itself", "Quiet for a while, mute, open its settings, start over",
        listOf("Be quiet for 10 minutes", "Open your settings", "Start over")),
    Ability(Icons.Filled.Warning, "Power", "Puts the computer to sleep, restarts or shuts down devices (asks first)",
        listOf("Put the computer to sleep", "Restart the phone"), listOf("sleep.now", "reboot.now", "poweroff.now")),
)

/** Every action on the devices Jav reaches right now, its own included. */
@Composable
private fun reachableActions(javy: Javy): Set<String> {
    val brain by javy.brain.collectAsState()
    val devices = brain?.devices?.collectAsState()?.value.orEmpty()
    val dcm by javy.dcm.collectAsState()
    return remember(brain, devices, dcm) {
        (devices.filter { it.connected }.flatMap { it.actions } + (brain?.selfDevice()?.actions.orEmpty()) +
            dcm?.capabilityInfo().orEmpty().filter { it.enabled && it.available }.flatMap { c -> c.actions.map { "${c.id}.$it" } }).toSet()
    }
}

/** "What Jav can do": a card per feature (icon, title, what it does); open one for example prompts, a tap runs it at home. */
@Composable
fun AbilitiesScreen(javy: Javy, onBack: (() -> Unit)?, onRun: (String) -> Unit) = Screen("What Jav can do", onBack) {
    val actions = reachableActions(javy)
    val s by javy.settings.collectAsState()
    val accent = s.themeColor.asColor()
    Text(tr("Tap a feature for things to say. Tap one to try it."), color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp,
        modifier = Modifier.padding(horizontal = 4.dp))
    val (on, off) = ABILITIES.partition { a -> a.needs.isEmpty() || a.needs.any { n -> n in actions } }
    for (a in on) AbilityCard(a, true, accent, onRun)
    if (off.isNotEmpty()) {
        Text(tr("Not set up here"), color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 4.dp, top = 12.dp))
        for (a in off) AbilityCard(a, false, accent, onRun)
    }
}

@Composable
private fun AbilityCard(a: Ability, available: Boolean, accent: Color, onRun: (String) -> Unit) {
    var open by rememberSaveable(a.title) { mutableStateOf(false) }
    // Opened by a search result (Find.kt).
    val target by Find.target.collectAsState()
    androidx.compose.runtime.LaunchedEffect(target) { if (target == a.title) open = true }
    val dim = if (available) 1f else 0.5f
    Findable(a.title) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardBg).animateContentSize(SafeTween())) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(accent.copy(alpha = 0.25f * dim)), contentAlignment = Alignment.Center) {
                Icon(a.icon, null, tint = Color.White.copy(alpha = dim), modifier = Modifier.size(24.dp))
            }
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(tr(a.title), color = Color.White.copy(alpha = dim), fontSize = 16.sp)
                Text(tr(a.description), color = Color.White.copy(alpha = 0.6f * dim), fontSize = 13.sp)
            }
            Icon(Icons.Filled.KeyboardArrowDown, null, tint = Color.White.copy(alpha = 0.6f), modifier = Modifier.rotate(if (open) 180f else 0f))
        }
        if (open) Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!available) Text(tr("Switch it on in Settings → Allowed on this device, or link the device or server that has it."),
                color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
            for (e in a.examples) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.07f))
                .clickable { onRun(e) }.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("“$e”", color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Icon(Icons.AutoMirrored.Filled.Send, tr("Try it"), tint = accent, modifier = Modifier.size(18.dp))
            }
        }
    }
    Spacer(Modifier.height(0.dp))
    }
}
