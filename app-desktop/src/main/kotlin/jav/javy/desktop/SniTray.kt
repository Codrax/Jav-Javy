@file:Suppress("FunctionName", "unused")   // D-Bus method names are PascalCase by spec

package jav.javy.desktop

import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.Tuple
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import java.awt.image.BufferedImage

/*
 * Javy's tray icon on Linux desktops, the native way: a StatusNotifierItem (KDE, GNOME with AppIndicator, XFCE, …)
 * with its menu over com.canonical.dbusmenu. AWT's tray (Compose's Tray) speaks XEmbed, which KDE only shows
 * through xembedsniproxy: the icon gets a white background and the menu doesn't open.
 */

@DBusInterfaceName("org.kde.StatusNotifierWatcher")
@JvmSuppressWildcards
interface StatusNotifierWatcher : DBusInterface {
    fun RegisterStatusNotifierItem(service: String)
}

@DBusInterfaceName("org.kde.StatusNotifierItem")
@JvmSuppressWildcards
interface StatusNotifierItem : DBusInterface {
    fun Activate(x: Int, y: Int)
    fun SecondaryActivate(x: Int, y: Int)
    fun ContextMenu(x: Int, y: Int)
    fun Scroll(delta: Int, orientation: String)
    class NewIcon(path: String) : DBusSignal(path)
    class NewToolTip(path: String) : DBusSignal(path)
}

@JvmSuppressWildcards
class Pixmap(@field:Position(0) val w: Int, @field:Position(1) val h: Int, @field:Position(2) val data: ByteArray) : Struct()
@JvmSuppressWildcards
class ToolTip(
    @field:Position(0) val iconName: String,
    @field:Position(1) val pixmaps: List<Pixmap>,
    @field:Position(2) val title: String,
    @field:Position(3) val text: String,
) : Struct()

@JvmSuppressWildcards
class MenuLayout(
    @field:Position(0) val id: Int,
    @field:Position(1) val props: Map<String, Variant<*>>,
    @field:Position(2) val children: List<Variant<*>>,
) : Struct()
@JvmSuppressWildcards
class ItemProps(@field:Position(0) val id: Int, @field:Position(1) val props: Map<String, Variant<*>>) : Struct()
@JvmSuppressWildcards
class MenuEvent(
    @field:Position(0) val id: Int,
    @field:Position(1) val eventId: String,
    @field:Position(2) val data: Variant<*>,
    @field:Position(3) val timestamp: UInt32,
) : Struct()
@JvmSuppressWildcards
/** dbus-java reads a multi-value reply's types from its generic parameters, so these replies are generic. */
class Reply2<A, B>(@field:Position(0) val a: A, @field:Position(1) val b: B) : Tuple()

@DBusInterfaceName("com.canonical.dbusmenu")
@JvmSuppressWildcards
interface DbusMenu : DBusInterface {
    fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: List<String>): Reply2<UInt32, MenuLayout>
    fun GetGroupProperties(ids: List<Int>, propertyNames: List<String>): List<ItemProps>
    fun GetProperty(id: Int, name: String): Variant<*>
    fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32)
    fun EventGroup(events: List<MenuEvent>): List<Int>
    fun AboutToShow(id: Int): Boolean
    fun AboutToShowGroup(ids: List<Int>): Reply2<List<Int>, List<Int>>
    class LayoutUpdated(path: String, revision: UInt32, parent: Int) : DBusSignal(path, revision, parent)
}

/** One menu entry; null in the list = a separator. [children]: a submenu (owner: "Stop listening for"). */
class TrayItem(val label: String, val children: List<TrayItem?> = emptyList(), val onClick: () -> Unit = {})

/**
 * Tells single from double clicks: tray hosts only report clicks (SNI Activate, AWT action). A second click within
 * [windowMs] is a double click; a lone one runs [onSingle] once the window has passed.
 */
class TrayClicks(private val onSingle: () -> Unit, private val onDouble: () -> Unit, private val windowMs: Long = 350) {
    private val timer = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "tray-clicks").apply { isDaemon = true } }
    private var pending: java.util.concurrent.ScheduledFuture<*>? = null

    @Synchronized fun click() {
        val p = pending
        if (p != null && p.cancel(false)) { pending = null; onDouble(); return }
        pending = timer.schedule({ synchronized(this) { pending = null }; onSingle() }, windowMs, java.util.concurrent.TimeUnit.MILLISECONDS)
    }
}

class SniTray private constructor(
    private val conn: DBusConnection,
    private val menuItems: List<TrayItem?>,
    private val onActivate: () -> Unit,
) {
    @Volatile private var active = true
    @Volatile private var tip = "Javy"

    private val item = object : StatusNotifierItem, Properties {
        override fun getObjectPath() = ITEM_PATH
        override fun Activate(x: Int, y: Int) = later(onActivate)
        override fun SecondaryActivate(x: Int, y: Int) = later(onActivate)
        override fun ContextMenu(x: Int, y: Int) {}
        override fun Scroll(delta: Int, orientation: String) {}

        private fun props(): Map<String, Variant<*>> = mapOf(
            "Category" to Variant("ApplicationStatus"),
            "Id" to Variant("javy"),
            "Title" to Variant("Javy"),
            "Status" to Variant("Active"),
            "WindowId" to Variant(0),
            "IconName" to Variant(""),
            "IconPixmap" to Variant(icons(active), "a(iiay)"),
            "OverlayIconName" to Variant(""),
            "OverlayIconPixmap" to Variant(emptyList<Pixmap>(), "a(iiay)"),
            "AttentionIconName" to Variant(""),
            "AttentionIconPixmap" to Variant(emptyList<Pixmap>(), "a(iiay)"),
            "AttentionMovieName" to Variant(""),
            "ToolTip" to Variant(ToolTip("", emptyList(), "Javy", tip), "(sa(iiay)ss)"),
            "ItemIsMenu" to Variant(false),
            "Menu" to Variant(DBusPath(MENU_PATH)),
        )
        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String, prop: String): A = props()[prop] as A
        override fun <A : Any?> Set(iface: String, prop: String, value: A) {}
        override fun GetAll(iface: String): Map<String, Variant<*>> = if (iface == SNI_IFACE) props() else emptyMap()
    }

    private val menu = object : DbusMenu, Properties {
        override fun getObjectPath() = MENU_PATH
        /** Every entry with an id (1-based, depth first) and its parent's id (0 = the root). */
        private val nodes: List<Pair<TrayItem?, Int>> = buildList {
            fun add(list: List<TrayItem?>, parent: Int) {
                for (it in list) { add(it to parent); val id = size; if (it != null && it.children.isNotEmpty()) add(it.children, id) }
            }
            add(menuItems, 0)
        }
        private fun entry(id: Int): Map<String, Variant<*>> = nodes.getOrNull(id - 1)?.first?.let {
            buildMap {
                put("label", Variant(it.label)); put("enabled", Variant(true)); put("visible", Variant(true))
                if (it.children.isNotEmpty()) put("children-display", Variant("submenu"))
            }
        } ?: mapOf("type" to Variant("separator"), "visible" to Variant(true))
        private fun layout(id: Int): MenuLayout = MenuLayout(id, if (id == 0) mapOf("children-display" to Variant("submenu")) else entry(id),
            nodes.indices.filter { nodes[it].second == id }.map { Variant(layout(it + 1), "(ia{sv}av)") })

        override fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: List<String>): Reply2<UInt32, MenuLayout> =
            Reply2(UInt32(REVISION), if (parentId == 0 || parentId in 1..nodes.size) layout(parentId) else MenuLayout(parentId, emptyMap(), emptyList()))
        override fun GetGroupProperties(ids: List<Int>, propertyNames: List<String>): List<ItemProps> =
            (ids.ifEmpty { (1..nodes.size).toList() }).filter { it in 1..nodes.size }.map { ItemProps(it, entry(it)) }
        override fun GetProperty(id: Int, name: String): Variant<*> = entry(id)[name] ?: Variant("")
        override fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32) {
            if (eventId == "clicked") nodes.getOrNull(id - 1)?.first?.takeIf { it.children.isEmpty() }?.let { later(it.onClick) }
        }
        override fun EventGroup(events: List<MenuEvent>): List<Int> {
            events.forEach { Event(it.id, it.eventId, it.data, it.timestamp) }
            return emptyList()
        }
        override fun AboutToShow(id: Int) = false
        override fun AboutToShowGroup(ids: List<Int>): Reply2<List<Int>, List<Int>> = Reply2(emptyList(), emptyList())

        private fun props(): Map<String, Variant<*>> = mapOf(
            "Version" to Variant(UInt32(3)), "TextDirection" to Variant("ltr"), "Status" to Variant("normal"),
            "IconThemePath" to Variant(emptyList<String>(), "as"),
        )
        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String, prop: String): A = props()[prop] as A
        override fun <A : Any?> Set(iface: String, prop: String, value: A) {}
        override fun GetAll(iface: String): Map<String, Variant<*>> = props()
    }

    /** Listening on (green-pink blob) or off (dark blob with a red slash), and the hover text. */
    fun update(listening: Boolean, tooltip: String) {
        if (listening == active && tooltip == tip) return
        active = listening; tip = tooltip
        runCatching {
            conn.sendMessage(StatusNotifierItem.NewIcon(ITEM_PATH))
            conn.sendMessage(StatusNotifierItem.NewToolTip(ITEM_PATH))
        }
    }

    fun close() { runCatching { conn.close() } }

    /** D-Bus calls must return quickly: the actions run on their own thread. */
    private fun later(f: () -> Unit) { Thread { runCatching(f).onFailure { it.printStackTrace() } }.apply { isDaemon = true }.start() }

    companion object {
        private const val ITEM_PATH = "/StatusNotifierItem"
        private const val MENU_PATH = "/MenuBar"
        private const val SNI_IFACE = "org.kde.StatusNotifierItem"
        private const val REVISION = 1L
        private val sizes = listOf(16, 22, 24, 32, 48, 64)
        private val cache = HashMap<Boolean, List<Pixmap>>()

        /** ARGB32 in network byte order, as StatusNotifierItem wants it. */
        private fun pixmap(img: BufferedImage): Pixmap {
            val out = ByteArray(img.width * img.height * 4)
            var o = 0
            for (y in 0 until img.height) for (x in 0 until img.width) {
                val p = img.getRGB(x, y)
                out[o++] = (p ushr 24).toByte(); out[o++] = (p ushr 16).toByte(); out[o++] = (p ushr 8).toByte(); out[o++] = p.toByte()
            }
            return Pixmap(img.width, img.height, out)
        }

        @Synchronized private fun icons(active: Boolean) = cache.getOrPut(active) { sizes.map { pixmap(blobImage(active, it)) } }

        /** Null when there's no StatusNotifierWatcher (no SNI tray: Windows, bare X11): use AWT's tray then. */
        fun start(listening: Boolean, tooltip: String, items: List<TrayItem?>, onActivate: () -> Unit): SniTray? = try {
            val conn = DBusConnectionBuilder.forSessionBus().build()
            try {
                val tray = SniTray(conn, items, onActivate).apply { active = listening; tip = tooltip }
                val name = "org.kde.StatusNotifierItem-${ProcessHandle.current().pid()}-1"
                conn.requestBusName(name)
                conn.exportObject(ITEM_PATH, tray.item)
                conn.exportObject(MENU_PATH, tray.menu)
                conn.getRemoteObject("org.kde.StatusNotifierWatcher", "/StatusNotifierWatcher", StatusNotifierWatcher::class.java)
                    .RegisterStatusNotifierItem(name)
                tray
            } catch (e: Exception) { runCatching { conn.close() }; throw e }
        } catch (e: Exception) {
            System.err.println("tray: no StatusNotifierItem host (${e.message}); using the AWT tray")
            if (System.getenv("JAVY_TRAY_DEBUG") != null) e.printStackTrace()
            null
        }
    }
}
