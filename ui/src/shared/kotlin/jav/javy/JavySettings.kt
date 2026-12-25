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
)

val JavyJson = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

/** The colours the Customize page offers. */
val ThemeColors = listOf(
    0xFF7C5CFF to "Violet", 0xFF3D8BFF to "Blue", 0xFF00B8D9 to "Cyan", 0xFF19C37D to "Green",
    0xFFFFB020 to "Amber", 0xFFFF6B4A to "Coral", 0xFFFF4FA3 to "Pink", 0xFFE8E8F0 to "Silver",
)
