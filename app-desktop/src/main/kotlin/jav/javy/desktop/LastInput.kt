package jav.javy.desktop

import java.io.File
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SocketChannel

/**
 * When the owner last used this PC's mouse or keyboard (owner: when several Javs hear the wake word, the device with the
 * latest input wins). KDE on Wayland has no idle-time call (org.freedesktop.ScreenSaver says "not supported") and input
 * devices aren't readable, so this is a tiny Wayland client of its own: ext_idle_notifier_v1 says when input stops
 * ("idled" after [TIMEOUT_MS] without input) and resumes. Null where that isn't available (X11, Windows).
 */
object LastInput {
    private const val TIMEOUT_MS = 2_000
    @Volatile private var idleSince: Long? = null
    @Volatile private var running = false

    /** Epoch ms of the last input: now while in use, else when it stopped; null when not known. */
    fun at(): Long? {
        if (!running) return null
        return idleSince?.let { it - TIMEOUT_MS } ?: System.currentTimeMillis()
    }

    fun start() {
        val display = System.getenv("WAYLAND_DISPLAY") ?: return
        val dir = System.getenv("XDG_RUNTIME_DIR") ?: return
        val path = if (display.startsWith("/")) display else "$dir/$display"
        if (!File(path).exists()) return
        Thread({ runCatching { watch(path) }.onFailure { System.err.println("last input: ${it.message}") }; running = false }, "jav-last-input")
            .apply { isDaemon = true; start() }
    }

    // ---- the Wayland wire protocol: [object id u32][size << 16 | opcode u32][args], little-endian, 4-byte aligned
    private class Out(val ch: SocketChannel) {
        fun send(obj: Int, opcode: Int, vararg args: Any) {
            val body = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
            for (a in args) when (a) {
                is Int -> body.putInt(a)
                is String -> { val b = a.toByteArray() + 0; body.putInt(b.size); body.put(b); repeat((4 - b.size % 4) % 4) { body.put(0) } }
            }
            body.flip()
            val m = ByteBuffer.allocate(8 + body.remaining()).order(ByteOrder.LITTLE_ENDIAN)
            m.putInt(obj); m.putInt(((8 + body.remaining()) shl 16) or opcode); m.put(body); m.flip()
            while (m.hasRemaining()) ch.write(m)
        }
    }

    private fun watch(path: String) {
        val ch = SocketChannel.open(StandardProtocolFamily.UNIX)
        ch.connect(UnixDomainSocketAddress.of(path))
        val out = Out(ch)
        val display = 1; val registry = 2; val sync = 3
        out.send(display, 1, registry)        // wl_display.get_registry
        out.send(display, 0, sync)            // wl_display.sync: "done" once every global was announced
        val globals = HashMap<String, Pair<Int, Int>>()   // interface → (name, version)
        val buf = ByteBuffer.allocate(64 * 1024).order(ByteOrder.LITTLE_ENDIAN)
        var seat = 0; var notifier = 0; var note = 0
        fun string(b: ByteBuffer): String { val n = b.int; val bytes = ByteArray(n); b.get(bytes); repeat((4 - n % 4) % 4) { b.get() }; return String(bytes, 0, maxOf(0, n - 1)) }
        while (true) {
            if (ch.read(buf) < 0) return
            buf.flip()
            while (buf.remaining() >= 8) {
                val start = buf.position()
                val obj = buf.getInt(start); val word = buf.getInt(start + 4)
                val size = word ushr 16; val op = word and 0xffff
                if (size < 8 || buf.remaining() < size) break
                val msg = buf.slice(start + 8, size - 8).order(ByteOrder.LITTLE_ENDIAN)
                buf.position(start + size)
                when {
                    obj == display && op == 0 -> { msg.int; msg.int; throw IllegalStateException("wayland error: " + string(msg)) }
                    obj == registry && op == 0 -> { val name = msg.int; val iface = string(msg); val ver = msg.int; globals[iface] = name to ver }
                    obj == sync && op == 0 && notifier == 0 -> {
                        val (seatName, _) = globals["wl_seat"] ?: throw IllegalStateException("no wl_seat")
                        val (notName, notVer) = globals["ext_idle_notifier_v1"] ?: throw IllegalStateException("the compositor has no ext_idle_notifier_v1")
                        seat = 4; notifier = 5; note = 6
                        out.send(registry, 0, seatName, "wl_seat", 1, seat)                          // wl_registry.bind
                        out.send(registry, 0, notName, "ext_idle_notifier_v1", minOf(notVer, 2), notifier)
                        // v2: input idle (ignores idle inhibitors such as a playing video); v1: plain idle.
                        out.send(notifier, if (notVer >= 2) 1 else 0, note, TIMEOUT_MS, seat)
                        running = true
                    }
                    obj == note && op == 0 -> idleSince = System.currentTimeMillis()   // idled
                    obj == note && op == 1 -> idleSince = null                         // resumed
                }
            }
            buf.compact()
        }
    }
}
