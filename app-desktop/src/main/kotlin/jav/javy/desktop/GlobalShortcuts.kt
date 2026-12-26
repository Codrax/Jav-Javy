package jav.javy.desktop

import kotlinx.coroutines.flow.MutableStateFlow
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32

@DBusInterfaceName("org.kde.KGlobalAccel")
@JvmSuppressWildcards
interface KGlobalAccel : DBusInterface {
    fun doRegister(actionId: List<String>)
    fun setShortcut(actionId: List<String>, keys: List<Int>, flags: UInt32): List<Int>
    fun unRegister(actionId: List<String>)
    fun getComponent(componentUnique: String): DBusPath
}

@DBusInterfaceName("org.kde.kglobalaccel.Component")
interface KGlobalAccelComponent : DBusInterface {
    class globalShortcutPressed(path: String, val componentUnique: String, val actionUnique: String, val timestamp: Long) :
        DBusSignal(path, componentUnique, actionUnique, timestamp)
}

/**
 * Javy's global shortcuts on the PC (owner: one to talk, one to type, none by default), registered with the desktop:
 * - KDE: KGlobalAccel over D-Bus, component "javy" (System Settings → Shortcuts lists it); presses come back as signals.
 * - GNOME: custom keyboard shortcuts (gsettings) that run `javy --wake` / `javy --type` (handed to the running Javy).
 *   Untested: no GNOME here.
 * Shortcuts are written KDE's way, "Meta+Shift+J".
 */
object GlobalShortcuts {
    /** What happened with the last apply, for Settings ("" = nothing set). */
    val status = MutableStateFlow("")
    @Volatile var onTalk: () -> Unit = {}
    @Volatile var onType: () -> Unit = {}

    val desktop: String = (System.getenv("XDG_CURRENT_DESKTOP") ?: "").lowercase().let {
        when { "kde" in it -> "kde"; "gnome" in it || "unity" in it || "ubuntu" in it -> "gnome"; else -> "" }
    }

    private var conn: DBusConnection? = null
    private var listening = false

    /** Registers [talk] and [type] (empty = none set in Javy; on KDE then whatever KDE's settings give it, unless it's in
     *  [cleared]: the owner pressed Clear); returns what to show. */
    @Synchronized fun apply(talk: String, type: String, cleared: Set<String> = emptySet()): String {
        val r = runCatching {
            when (desktop) {
                "kde" -> kde(talk, type, cleared)
                "gnome" -> gnome(talk, type)
                else -> if (talk.isBlank() && type.isBlank()) "" else "Shortcuts work on KDE and GNOME; set one in your desktop's settings to run: ${launcher()} --wake"
            }
        }.getOrElse { "Couldn't register: ${it.message}" }
        status.value = r
        return r
    }

    // ---- KDE

    // Its own connection (withShared(false)): the shared one, built at the same moment by the tray, left the tray
    // with "this.dbus is null" and Javy fell back to the AWT tray.
    private fun kde(talk: String, type: String, cleared: Set<String>): String {
        val c = conn ?: DBusConnectionBuilder.forSessionBus().withShared(false).build().also { conn = it }
        val ga = c.getRemoteObject("org.kde.kglobalaccel", "/kglobalaccel", KGlobalAccel::class.java)
        val out = mutableListOf<String>()
        for ((id, friendly, keys) in listOf(Triple("talk", "Talk to Jav", talk), Triple("type", "Type to Jav", type))) {
            val actionId = listOf("javy", id, "Javy", friendly)
            // Both always registered (owner: KDE's settings only listed Talk), so either can be set there too.
            ga.doRegister(actionId)
            if (keys.isBlank()) {
                // SetPresent alone keeps the key KDE has saved for it (set in KDE's settings); Clear forces none.
                ga.setShortcut(actionId, emptyList(), UInt32(if (id in cleared) 6 else 2))
                continue
            }
            val code = qtKey(keys) ?: run { out += "\"$keys\" isn't a key KDE knows"; null } ?: continue
            // SetPresent (2) | NoAutoloading (4): this is the shortcut, and Javy is here to handle it.
            val got = ga.setShortcut(actionId, listOf(code), UInt32(6))
            if (got.firstOrNull() != code) out += "$keys is taken by another shortcut"
        }
        if (!listening) {
            val path = ga.getComponent("javy").path
            c.addSigHandler(KGlobalAccelComponent.globalShortcutPressed::class.java) { s ->
                if (s.path != path) return@addSigHandler
                Thread { runCatching { if (s.actionUnique == "talk") onTalk() else if (s.actionUnique == "type") onType() } }.apply { isDaemon = true }.start()
            }
            listening = true
        }
        return out.joinToString("; ").ifEmpty { if (talk.isBlank() && type.isBlank()) "" else "Registered with KDE" }
    }

    /** "Meta+Shift+J" → Qt's key code (modifiers | key). */
    fun qtKey(s: String): Int? {
        var mods = 0
        var key: Int? = null
        for (p in s.split('+').map { it.trim() }.filter { it.isNotEmpty() }) {
            when (p.lowercase()) {
                "meta", "super", "win" -> mods = mods or 0x10000000
                "ctrl", "control" -> mods = mods or 0x04000000
                "alt" -> mods = mods or 0x08000000
                "shift" -> mods = mods or 0x02000000
                else -> key = keyCode(p) ?: return null
            }
        }
        return key?.let { mods or it }
    }

    private val named = mapOf(
        "space" to 0x20, "esc" to 0x01000000, "escape" to 0x01000000, "tab" to 0x01000001, "backspace" to 0x01000003,
        "return" to 0x01000004, "enter" to 0x01000004, "ins" to 0x01000006, "insert" to 0x01000006, "del" to 0x01000007, "delete" to 0x01000007,
        "pause" to 0x01000008, "print" to 0x01000009, "home" to 0x01000010, "end" to 0x01000011, "left" to 0x01000012, "up" to 0x01000013,
        "right" to 0x01000014, "down" to 0x01000015, "pgup" to 0x01000016, "pageup" to 0x01000016, "pgdown" to 0x01000017, "pagedown" to 0x01000017,
    )

    private fun keyCode(p: String): Int? {
        named[p.lowercase()]?.let { return it }
        Regex("""[Ff](\d{1,2})""").matchEntire(p)?.let { m -> m.groupValues[1].toInt().takeIf { it in 1..35 }?.let { return 0x01000030 + it - 1 } }
        if (p.length == 1) return p.uppercase()[0].code   // letters, digits, punctuation: their ASCII code
        return null
    }

    // ---- GNOME

    private const val GN = "org.gnome.settings-daemon.plugins.media-keys"
    private fun gsettings(vararg a: String): String {
        val p = ProcessBuilder(listOf("gsettings") + a).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText().trim()
        if (p.waitFor() != 0) throw IllegalStateException(out.ifEmpty { "gsettings failed" })
        return out
    }

    private fun gnome(talk: String, type: String): String {
        val base = "/org/gnome/settings-daemon/plugins/media-keys/custom-keybindings/"
        val current = Regex("'([^']+)'").findAll(gsettings("get", GN, "custom-keybindings")).map { it.groupValues[1] }.toMutableList()
        for ((id, name, keys, flag) in listOf(listOf("javy-talk", "Talk to Jav", talk, "--wake"), listOf("javy-type", "Type to Jav", type, "--type"))) {
            val path = "$base$id/"
            if (keys.isBlank()) { current.remove(path); continue }
            val schema = "$GN.custom-keybinding:$path"
            gsettings("set", schema, "name", name)
            gsettings("set", schema, "command", "${launcher()} $flag")
            gsettings("set", schema, "binding", gnomeBinding(keys))
            if (path !in current) current += path
        }
        gsettings("set", GN, "custom-keybindings", current.joinToString(", ", "[", "]") { "'$it'" })
        return if (talk.isBlank() && type.isBlank()) "" else "Added to GNOME's keyboard shortcuts"
    }

    /** "Meta+Shift+J" → "<Super><Shift>j". */
    private fun gnomeBinding(s: String) = s.split('+').joinToString("") { p ->
        when (p.trim().lowercase()) { "meta", "super", "win" -> "<Super>"; "ctrl", "control" -> "<Control>"; "alt" -> "<Alt>"; "shift" -> "<Shift>"; else -> p.trim().lowercase() }
    }

    /** The installed app's launcher (jpackage), else "javy". */
    private fun launcher() = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() } ?: "javy"

    /** A key press as KDE writes it, from AWT ("Meta+Shift+J"); null for a bare modifier, or a plain key without one. */
    fun fromAwt(e: java.awt.event.KeyEvent): String? {
        val code = e.keyCode
        if (code in setOf(java.awt.event.KeyEvent.VK_SHIFT, java.awt.event.KeyEvent.VK_CONTROL, java.awt.event.KeyEvent.VK_ALT,
                java.awt.event.KeyEvent.VK_META, java.awt.event.KeyEvent.VK_WINDOWS, java.awt.event.KeyEvent.VK_ALT_GRAPH)) return null
        val key = when (code) {
            in java.awt.event.KeyEvent.VK_A..java.awt.event.KeyEvent.VK_Z, in java.awt.event.KeyEvent.VK_0..java.awt.event.KeyEvent.VK_9 -> code.toChar().toString()
            in java.awt.event.KeyEvent.VK_F1..java.awt.event.KeyEvent.VK_F12 -> "F${code - java.awt.event.KeyEvent.VK_F1 + 1}"
            in java.awt.event.KeyEvent.VK_F13..java.awt.event.KeyEvent.VK_F24 -> "F${code - java.awt.event.KeyEvent.VK_F13 + 13}"
            java.awt.event.KeyEvent.VK_SPACE -> "Space"; java.awt.event.KeyEvent.VK_ENTER -> "Return"; java.awt.event.KeyEvent.VK_TAB -> "Tab"
            java.awt.event.KeyEvent.VK_BACK_SPACE -> "Backspace"; java.awt.event.KeyEvent.VK_INSERT -> "Ins"; java.awt.event.KeyEvent.VK_DELETE -> "Del"
            java.awt.event.KeyEvent.VK_HOME -> "Home"; java.awt.event.KeyEvent.VK_END -> "End"; java.awt.event.KeyEvent.VK_PAGE_UP -> "PgUp"
            java.awt.event.KeyEvent.VK_PAGE_DOWN -> "PgDown"; java.awt.event.KeyEvent.VK_LEFT -> "Left"; java.awt.event.KeyEvent.VK_RIGHT -> "Right"
            java.awt.event.KeyEvent.VK_UP -> "Up"; java.awt.event.KeyEvent.VK_DOWN -> "Down"; java.awt.event.KeyEvent.VK_PAUSE -> "Pause"
            java.awt.event.KeyEvent.VK_PRINTSCREEN -> "Print"
            else -> e.keyChar.takeIf { it.code in 33..126 }?.uppercaseChar()?.toString() ?: return null
        }
        val mods = buildList {
            if (e.isMetaDown || (e.modifiersEx and java.awt.event.InputEvent.META_DOWN_MASK) != 0) add("Meta")
            if (e.isControlDown) add("Ctrl")
            if (e.isAltDown) add("Alt")
            if (e.isShiftDown) add("Shift")
        }
        // A plain letter would fire while typing anywhere: only F-keys and the like may go without a modifier.
        if (mods.isEmpty() && !key.startsWith("F") && key !in setOf("Pause", "Print")) return null
        return (mods + key).joinToString("+")
    }
}
