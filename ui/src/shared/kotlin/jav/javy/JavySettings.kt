package jav.javy

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Javy's own settings (the modules keep theirs). */
@Serializable
data class JavySettings(
    /** The wake word opens a session; off = the mic is free (typing still works). Quick Settings tile / tray / app. */
    val listening: Boolean = true,
    /** A soft crystal chime when Jav wakes up. */
    val chime: Boolean = true,
    /** Where the blob sits on the phone: "bottom" or "top". (The PC's overlay is always top right.) */
    val blobPosition: String = "bottom",
    /** The blob's colour (ARGB). Its gradient is built around it. */
    val themeColor: Long = 0xFF7C5CFF,
    /** The "Type to Jav" box under the answer. Null = the default: off on the phone, on on the PC (owner's call). */
    val typeBox: Boolean? = null,
    /** Phone: the wake word brings up the assistant overlay over whatever is on screen (owner's call: on by default). */
    val openOnWake: Boolean = true,
    /** Which wake sound (Chime.sounds). */
    val wakeSound: String = "bells",
    /** The wake sound's loudness, 0..1.5 (owner: a slider beside the voice's, up to 150 %). */
    val chimeVolume: Float = 1f,
    /** The app's language (Strings.languages; "" = the system's). Picked in Settings on the phone; the PC follows the
     *  system's (owner's call). */
    val uiLanguage: String = "",
    /** PC global shortcuts (owner: none by default), KDE's way ("Meta+Shift+J"): open Jav to talk / to type. */
    val shortcutTalk: String = "",
    val shortcutType: String = "",
    /** The workflows list as last read from the server (owner: shown at once, and the tab stays while the server is away). */
    val workflowCache: List<CachedWorkflow> = emptyList(),
    /** When Javy first ran (epoch ms; 0 = not yet): the support banners wait 3 days from here (Support). */
    val firstUsedAt: Long = 0,
    /** The support banners stay away until then (an X or the support pill pushed it on). */
    val supportNextAt: Long = 0,
    /** The same for the card on the phone's home screen and overlay: its own "Not now" (owner: it mustn't hide Settings' banner). */
    val supportCardNextAt: Long = 0,
    /** The developer page is on (5 taps on the version at the bottom of Settings). */
    val developer: Boolean = false,
)

@Serializable
data class CachedWorkflow(val name: String, val steps: Int, val devices: List<String> = emptyList(), val auto: AutoInfo? = null,
                          /** Switched off (owner): invisible to Jav, never runs. */ val off: Boolean = false)

fun JavySettings.typeBoxOn(platformKind: String) = typeBox ?: (platformKind != "android")

val JavyJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

/** The colours the Customize page offers. */
val ThemeColors = listOf(
    0xFF7C5CFF to "Violet", 0xFF3D8BFF to "Blue", 0xFF00B8D9 to "Cyan", 0xFF19C37D to "Green",
    0xFFFFB020 to "Amber", 0xFFFF6B4A to "Coral", 0xFFFF4FA3 to "Pink", 0xFFE8E8F0 to "Silver",
)
