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
 * one holds a lock file and listens on a Unix socket in the user's runtime dir (private to the user).
 *
 * The lock is taken first thing, before the models load (tens of seconds): two Javys started in the same second
 * both found no socket yet and both ran, two voice activations feeding one VPU, every request handled twice
 * (the owner's brother got called four times).
 */
object SingleInstance {
    private val dir = System.getenv("XDG_RUNTIME_DIR")?.takeIf { it.isNotBlank() } ?: System.getProperty("java.io.tmpdir")
    private val path: Path = Path.of(dir, "javy-${System.getProperty("user.name")}.sock")
    private val lockPath: Path = Path.of(dir, "javy-${System.getProperty("user.name")}.lock")
    @Volatile private var lock: java.nio.channels.FileLock? = null
    @Volatile private var handler: ((Array<String>) -> Unit)? = null
    private val early = java.util.concurrent.ConcurrentLinkedQueue<Array<String>>()

    /**
     * True: this process is THE Javy (the lock is held, later starts' arguments are queued until [ready]).
     * False: another Javy runs and took [args] (this process should exit).
     */
    fun claim(args: Array<String>): Boolean {
        val ch = java.nio.channels.FileChannel.open(lockPath, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.WRITE)
        val l = try { ch.tryLock() } catch (_: java.nio.channels.OverlappingFileLockException) { null }
        if (l != null) { lock = l; serve(); return true }
        ch.close()
        // Another Javy holds the lock; it may still be starting: wait for its socket (up to a minute).
        val until = System.currentTimeMillis() + 60_000
        while (System.currentTimeMillis() < until) {
            if (forward(args)) return false
            Thread.sleep(250)
        }
        System.err.println("Another Javy holds $lockPath but doesn't answer: not starting a second one.")
        return false
    }

    /** Javy is up: [onArgs] gets every later start's arguments (the ones that came while loading, first). */
    fun ready(onArgs: (Array<String>) -> Unit) {
        handler = onArgs
        while (true) onArgs(early.poll() ?: break)
    }

    private fun forward(args: Array<String>): Boolean = try {
        SocketChannel.open(UnixDomainSocketAddress.of(path)).use { ch ->
            ch.write(ByteBuffer.wrap(args.joinToString("\u0000").toByteArray()))
            ch.shutdownOutput()
            ch.read(ByteBuffer.allocate(8)) > 0
        }
    } catch (_: IOException) {
        false
    }

    private fun serve() {
        Files.deleteIfExists(path)   // a stale socket from a crash: the lock says it's ours now
        val server = ServerSocketChannel.open(StandardProtocolFamily.UNIX).apply { bind(UnixDomainSocketAddress.of(path)) }
        path.toFile().deleteOnExit()
        Thread({
            while (true) {
                val ch = try { server.accept() } catch (_: IOException) { break }
                runCatching {
                    ch.use { c ->
                        val text = Channels.newInputStream(c).readBytes().toString(Charsets.UTF_8)
                        c.write(ByteBuffer.wrap("ok".toByteArray()))
                        val a = if (text.isEmpty()) emptyArray() else text.split('\u0000').toTypedArray()
                        handler?.invoke(a) ?: early.add(a)
                    }
                }
            }
        }, "javy-instance").apply { isDaemon = true }.start()
    }
}
