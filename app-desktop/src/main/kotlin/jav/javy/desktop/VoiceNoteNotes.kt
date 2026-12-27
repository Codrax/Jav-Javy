package jav.javy.desktop

import jav.javy.Recording
import jav.javy.Transcription
import jav.javy.VoiceNoteNotices
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Linux notifications for voice notes (owner: "notification too, for android and linux"): one while recording, with a
 * Stop button (notify-send --wait: the button's name comes back on its output), replaced by "Voice note saved"; and a
 * progress one per transcription (replaced in place, the `value` hint draws a bar on KDE). No notify-send = none.
 */
class VoiceNoteNotes(private val stop: () -> Unit) : VoiceNoteNotices {
    private val has by lazy { System.getenv("PATH").orEmpty().split(':').any { File(it, "notify-send").canExecute() } }
    @Volatile private var recId: String? = null
    @Volatile private var recProc: Process? = null
    private val ids = ConcurrentHashMap<String, String>()
    private val lastAt = ConcurrentHashMap<String, Long>()

    private fun send(vararg cmd: String): String? = runCatching {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText().trim()
        if (!p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS)) { p.destroyForcibly(); null } else out
    }.getOrNull()?.lines()?.lastOrNull()?.trim()?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }

    override fun recording(r: Recording?, saved: String?) {
        if (!has) return
        if (r != null) {
            Thread {
                runCatching {
                    val p = ProcessBuilder("notify-send", "-p", "-w", "-a", "Javy", "-i", "media-record", "-u", "critical",
                        "-h", "boolean:resident:true", "-A", "stop=" + jav.javy.tr("Stop recording"),
                        jav.javy.tr("Recording a voice note"), r.name).redirectErrorStream(true).start()
                    recProc = p
                    p.inputStream.bufferedReader().forEachLine { line ->
                        val l = line.trim()
                        if (l.all(Char::isDigit) && l.isNotEmpty() && recId == null) recId = l
                        else if (l == "stop") runCatching { stop() }
                    }
                }
            }.apply { isDaemon = true; name = "voice-note-notice" }.start()
            return
        }
        recProc?.destroy(); recProc = null
        val id = recId; recId = null
        val cmd = mutableListOf("notify-send", "-p", "-a", "Javy", "-i", if (saved != null) "audio-x-generic" else "user-trash", "-t", "6000")
        id?.let { cmd += listOf("-r", it) }
        cmd += if (saved != null) listOf(jav.javy.tr("Voice note saved"), saved) else listOf(jav.javy.tr("Voice note discarded"), "")
        send(*cmd.toTypedArray())
    }

    override fun transcription(t: Transcription) {
        if (!has) return
        val now = System.currentTimeMillis()
        if (t.state == "running" && now - (lastAt[t.id] ?: 0) < 1_000) return
        lastAt[t.id] = now
        val (title, body) = when (t.state) {
            "running" -> jav.javy.tr("Transcribing {0}", t.name) to "${t.percent} %"
            "done" -> jav.javy.tr("Transcription finished") to t.out
            "cancelled" -> jav.javy.tr("Transcription cancelled") to t.name
            else -> jav.javy.tr("Transcription failed") to "${t.name}: ${t.error}"
        }
        val cmd = mutableListOf("notify-send", "-p", "-a", "Javy", "-i", if (t.state == "failed") "dialog-error" else "document-edit",
            "-c", if (t.state == "running") "transfer" else "transfer.complete")
        ids[t.id]?.let { cmd += listOf("-r", it) }
        if (t.state == "running") cmd += listOf("-h", "int:value:${t.percent}", "-u", "low", "-h", "boolean:transient:true")
        cmd += listOf(title, body)
        send(*cmd.toTypedArray())?.let { ids[t.id] = it }
        if (t.state != "running") { ids.remove(t.id); lastAt.remove(t.id) }
    }
}
