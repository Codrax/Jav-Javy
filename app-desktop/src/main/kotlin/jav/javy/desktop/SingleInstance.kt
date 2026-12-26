package jav.javy.desktop

import java.io.IOException
import java.net.StandardProtocolFamily
import java.net.UnixDomainSocketAddress
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.ServerSocketChannel
import java.nio.channels.SocketChannel
import java.nio.file.Files
import java.nio.file.Path

/**
 * One Javy per user (owner's call): a second start hands its arguments to the running one and exits. The running
 * one listens on a Unix socket in the user's runtime dir (private to the user; works on Windows 10+ too).
 */
object SingleInstance {
    private val path: Path = Path.of(
        System.getenv("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() } ?: System.getProperty("java.io.tmpdir"),
        "javy-${System.getProperty("user.name")}.sock",
    )

    /** True when a running Javy took [args] (this process should exit). */
    fun forward(args: Array<String>): Boolean = try {
        SocketChannel.open(UnixDomainSocketAddress.of(path)).use { ch ->
            ch.write(ByteBuffer.wrap(args.joinToString("\u0000").toByteArray()))
            ch.shutdownOutput()
            ch.read(ByteBuffer.allocate(8)) > 0
        }
    } catch (_: IOException) {
        false   // nobody there (or a stale socket from a crash: [serve] replaces it)
    }

    /** Become the running Javy: [onArgs] gets every later start's arguments. */
    fun serve(onArgs: (Array<String>) -> Unit) {
        Files.deleteIfExists(path)
        val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX).apply { bind(UnixDomainSocketAddress.of(path)) }
        path.toFile().deleteOnExit()
        Thread({
            while (true) {
                val ch = try { server.accept() } catch (_: IOException) { break }
                runCatching {
                    ch.use { c ->
                        val text = Channels.newInputStream(c).readBytes().toString(Charsets.UTF_8)
                        c.write(ByteBuffer.wrap("ok".toByteArray()))
                        onArgs(if (text.isEmpty()) emptyArray() else text.split('\u0000').toTypedArray())
                    }
                }
            }
        }, "javy-instance").apply { isDaemon = true }.start()
    }
}
