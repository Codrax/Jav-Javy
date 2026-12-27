package jav.javy

import jav.dcm.ActionException
import jav.dcm.Capability
import jav.dcm.act
import jav.dcm.result
import jav.dcm.strOrNull
import jav.dcm.toJson
import jav.va.VoiceActivationEngine
import jav.vpu.VpuEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** The voice note being recorded (owner: one at a time). [startedAt] = epoch ms. */
data class Recording(val path: String, val name: String, val startedAt: Long)

/** One file being transcribed (owner: "a background process with a progress bar, kinda like downloads"). */
data class Transcription(
    val id: String, val source: String, val out: String, val name: String,
    /** running | done | failed | cancelled */
    val state: String, val percent: Int, val error: String? = null, val startedAt: Long = System.currentTimeMillis(),
)

/** The host's notifications (Android: ongoing, with a Stop button; Linux: notify-send). */
interface VoiceNoteNotices {
    /** Recording started ([r] set) or ended ([r] null; [saved] = the file, or null when discarded). */
    fun recording(r: Recording?, saved: String?)
    fun transcription(t: Transcription)
}

/**
 * Voice notes (owner: "tell it to start recording … saved in Documents/Voice Notes on the PC and Recordings/Voice Notes on
 * Android, you can specify another folder too … stop recording at any point … not multiple recordings at once … discard").
 * Recorded from the voice activation's own mic stream ([VoiceActivationEngine.audioTap]), so the wake word keeps working
 * ("Jav, stop recording"), as 16 kHz mono WAV. An exception to "nothing is recorded to disk": the owner asks for it.
 *
 * Transcribing (owner: "transcribing an audio file … any file or the note after you stop recording, with timestamps"):
 * in the background, 30 s at a time through the VPU's recognizer (live speech still goes in between); "[mm:ss] text" lines
 * in a .txt beside the audio with the same name (owner), or in the folder given.
 */
private val AUDIO = setOf("wav", "m4a", "mp3", "ogg", "opus", "aac", "flac", "webm", "3gp", "amr")

class VoiceNotes(
    private val home: File,
    private val defaultDir: () -> File,
    private val mic: () -> VoiceActivationEngine?,
    private val vpu: () -> VpuEngine?,
    /** Audio files that aren't plain WAV (mp3, m4a, ogg…) → 16 kHz mono; null = can't. */
    private val decodeOther: (File) -> FloatArray? = { null },
    /** The WAV → m4a / mp3 beside it (deleted after); null = the WAV stays. */
    private val encode: (File) -> File? = { null },
) {
    @Volatile var notices: VoiceNoteNotices? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val files = jav.dcm.FilesystemCapability(home)

    private val _recording = MutableStateFlow<Recording?>(null)
    val recording: StateFlow<Recording?> = _recording.asStateFlow()
    /** The last note saved (for "discard it", "transcribe it", "play it"). */
    @Volatile private var lastSaved: String? = null
    /** The last note saved this run, else the newest audio file in the voice notes folder (owner: "transcribe my latest voice
     *  note" after a restart said there were none). */
    var lastNote: String?
        get() = lastSaved?.takeIf { File(it).isFile } ?: newestInFolder()?.path
        private set(v) { lastSaved = v }
    private fun newestInFolder(): File? = runCatching {
        defaultDir().listFiles()?.filter { it.isFile && it.extension.lowercase() in AUDIO && _recording.value?.path != it.path }?.maxByOrNull { it.lastModified() }
    }.getOrNull()

    private var out: RandomAccessFile? = null
    private var frames: Channel<ShortArray>? = null
    private var writer: Job? = null
    private var watcher: Job? = null
    private var tapped: VoiceActivationEngine? = null
    @Volatile private var bytes = 0L

    fun folder(p: String?): File = p?.trim()?.takeIf { it.isNotEmpty() && it.lowercase() !in setOf("default", "none") }
        ?.let { files.resolveInHome(it) } ?: defaultDir()

    @Synchronized
    fun start(folder: String?): Recording {
        _recording.value?.let { throw ActionException("already recording ${it.name} (for ${spoken(seconds())}): stop it first") }
        val engine = mic()?.takeIf { it.snapshot.value.running }
            ?: throw ActionException("the microphone is off (listening is switched off or quiet): turn listening on to record")
        val dir = folder(folder)
        if (!dir.isDirectory && !dir.mkdirs()) throw ActionException("can't make the folder ${dir.path}")
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm"))
        var f = File(dir, "Voice note $stamp.wav"); var n = 2
        fun taken(w: File) = listOf("wav", "m4a", "mp3").any { File(dir, w.nameWithoutExtension + "." + it).exists() }
        while (taken(f)) f = File(dir, "Voice note $stamp (${n++}).wav")
        val raf = try { RandomAccessFile(f, "rw").also { it.setLength(0); it.write(ByteArray(44)) } }
            catch (e: Exception) { throw ActionException("can't write ${f.path}: ${e.message}") }
        out = raf; bytes = 0
        val ch = Channel<ShortArray>(Channel.UNLIMITED); frames = ch
        writer = scope.launch {
            val buf = java.nio.ByteBuffer.allocate(4096).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            for (frame in ch) {
                if (buf.capacity() < frame.size * 2) continue
                buf.clear(); frame.forEach { buf.putShort(it) }
                runCatching { raf.write(buf.array(), 0, frame.size * 2); bytes += frame.size * 2 }
            }
        }
        tap(engine)
        val r = Recording(f.path, f.name, System.currentTimeMillis())
        _recording.value = r
        // The mic can go away (listening off, a new engine): follow a new engine; nothing for 3 s → saved and stopped.
        watcher = scope.launch {
            var quietSince = 0L
            while (isActive && _recording.value === r) {
                delay(500)
                val e = mic()
                if (e != null && e !== tapped) tap(e)
                if (e?.snapshot?.value?.running == true) quietSince = 0
                else if (quietSince == 0L) quietSince = System.currentTimeMillis()
                else if (System.currentTimeMillis() - quietSince > 3_000) { runCatching { stop() }; break }
            }
        }
        runCatching { notices?.recording(r, null) }
        return r
    }

    private fun tap(e: VoiceActivationEngine) {
        tapped?.audioTap = null
        val ch = frames ?: return
        e.audioTap = { ch.trySend(it) }
        tapped = e
    }

    /** Seconds recorded so far. */
    fun seconds(): Double = bytes / 32_000.0

    /** Stops and saves it: (file, seconds). */
    @Synchronized
    fun stop(): Pair<String, Double> {
        val r = _recording.value ?: throw ActionException("not recording")
        finish()
        val secs = seconds()
        // Recorded as WAV (no encoder while the mic runs), kept as m4a (or mp3) when this device can (owner).
        val wav = File(r.path)
        val kept = runCatching { encode(wav) }.getOrNull()?.takeIf { it.isFile && it.length() > 0 }
            ?.also { wav.delete() }?.path ?: r.path
        lastNote = kept
        _recording.value = null
        runCatching { notices?.recording(null, kept) }
        return kept to secs
    }

    private fun finish() {
        tapped?.audioTap = null; tapped = null
        watcher?.cancel(); watcher = null
        frames?.close(); frames = null
        runBlocking { writer?.join() }; writer = null
        out?.let { raf -> runCatching { raf.seek(0); raf.write(wavHeader(bytes)) }; runCatching { raf.close() } }
        out = null
    }

    /** Discards the note being recorded, else the last one saved (owner: ".voicediscard"): the file is deleted. */
    @Synchronized
    fun discard(): String {
        val r = _recording.value
        if (r != null) {
            finish(); _recording.value = null
            File(r.path).delete()
            runCatching { notices?.recording(null, null) }
            return r.name
        }
        // Deleting: only the note saved this run, or one from the last 30 min (repeated discards never eat older notes).
        val last = (lastSaved?.let(::File) ?: newestInFolder()?.takeIf { System.currentTimeMillis() - it.lastModified() < 30 * 60_000 })
            ?.takeIf { it.isFile } ?: throw ActionException("no recent voice note to discard")
        if (!last.delete()) throw ActionException("couldn't delete ${last.path}")
        lastNote = null
        return last.name
    }

    // ---- transcribing ----

    private val jobs = ConcurrentHashMap<String, Transcription>()
    private val running = ConcurrentHashMap<String, Job>()
    private val ids = AtomicInteger(0)
    val transcriptions: Map<String, Transcription> get() = jobs

    private fun put(t: Transcription) { jobs[t.id] = t; runCatching { notices?.transcription(t) } }

    /** Starts transcribing [path] (empty = the last voice note) into a .txt beside it (or in [to]); runs in the background. */
    fun transcribe(path: String?, to: String?): Transcription {
        val src = path?.trim()?.takeIf { it.isNotEmpty() && it.lowercase() !in setOf("it", "that", "the note", "last", "the voice note", "the recording") }
            ?.let { files.resolveInHome(it) } ?: lastNote?.let(::File) ?: throw ActionException("which file? no voice note was recorded yet")
        if (!src.isFile) throw ActionException("no file ${src.path}")
        if (_recording.value?.path == src.path) throw ActionException("that note is still recording: stop it first")
        val engine = vpu() ?: throw ActionException("speech recognition isn't running on this device")
        val dir = to?.trim()?.takeIf { it.isNotEmpty() && it.lowercase() != "default" }?.let { files.resolveInHome(it) } ?: src.parentFile
        if (!dir.isDirectory && !dir.mkdirs()) throw ActionException("can't make the folder ${dir.path}")
        var out = File(dir, src.nameWithoutExtension + ".txt"); var n = 2
        while (out.exists()) out = File(dir, src.nameWithoutExtension + " (${n++}).txt")
        val t = Transcription("t${ids.incrementAndGet()}", src.path, out.path, src.name, "running", 0)
        put(t)
        running[t.id] = scope.launch {
            try {
                val pcm = decode(src) ?: throw ActionException("can't read ${src.name}: only WAV here" + if (src.extension.lowercase() == "wav") "" else " (and ${src.extension} isn't readable on this device)")
                val piece = 16_000 * 30
                val pieces = maxOf(1, (pcm.size + piece - 1) / piece)
                val lines = StringBuilder()
                for (i in 0 until pieces) {
                    val from = i * piece
                    val chunk = pcm.copyOfRange(from, minOf(pcm.size, from + piece))
                    val r = engine.transcribePiece(chunk)
                    r.error?.let { throw ActionException(it) }
                    for (s in r.segments) {
                        val text = s.text.trim()
                        if (text.isEmpty() || s.noSpeech > 0.8f) continue
                        lines.append('[').append(stamp(from / 16 + s.startMs, pcm.size / 16_000 >= 3600)).append("] ").append(text).append('\n')
                    }
                    put(jobs[t.id]!!.copy(percent = (i + 1) * 100 / pieces))
                }
                out.writeText(if (lines.isEmpty()) "(no speech)\n" else lines.toString())
                put(jobs[t.id]!!.copy(state = "done", percent = 100))
            } catch (e: kotlinx.coroutines.CancellationException) {
                put(jobs[t.id]!!.copy(state = "cancelled")); throw e
            } catch (e: Exception) {
                put(jobs[t.id]!!.copy(state = "failed", error = e.message ?: e::class.simpleName))
            } finally { running.remove(t.id) }
        }
        return t
    }

    fun cancel(id: String?): Transcription {
        val t = (id?.takeIf { it.isNotBlank() }?.let { jobs[it] } ?: jobs.values.filter { it.state == "running" }.maxByOrNull { it.startedAt })
            ?: throw ActionException("nothing is being transcribed")
        running[t.id]?.cancel()
        return t
    }

    private fun decode(f: File): FloatArray? = if (f.extension.lowercase() == "wav") Wav.read(f) ?: decodeOther(f) else decodeOther(f)

    companion object {
        fun wavHeader(dataBytes: Long, rate: Int = 16_000): ByteArray {
            val b = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt((36 + dataBytes).toInt()).put("WAVE".toByteArray())
            b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            b.put("data".toByteArray()).putInt(dataBytes.toInt())
            return b.array()
        }
        /** ms → "mm:ss" or "h:mm:ss". */
        fun stamp(ms: Long, hours: Boolean): String {
            val s = ms / 1000
            return if (hours) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
        }
        fun spoken(secs: Double): String {
            val s = secs.toLong()
            return when { s < 60 -> "$s seconds"; s < 3600 -> "${s / 60} min ${s % 60} s"; else -> "${s / 3600} h ${s / 60 % 60} min" }
        }
    }
}

/** WAV files (PCM 8 / 16 / 24 / 32-bit or float, any rate and channels) → 16 kHz mono float. */
object Wav {
    fun read(f: File): FloatArray? = runCatching { parse(f.readBytes()) }.getOrNull()

    fun parse(d: ByteArray): FloatArray? {
        val b = java.nio.ByteBuffer.wrap(d).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        if (d.size < 12 || String(d, 0, 4) != "RIFF" || String(d, 8, 4) != "WAVE") return null
        var pos = 12; var fmt = 0; var ch = 1; var rate = 16_000; var bits = 16; var dataAt = -1; var dataLen = 0
        while (pos + 8 <= d.size) {
            val id = String(d, pos, 4); val len = b.getInt(pos + 4)
            when (id) {
                "fmt " -> { fmt = b.getShort(pos + 8).toInt() and 0xFFFF; ch = b.getShort(pos + 10).toInt(); rate = b.getInt(pos + 12); bits = b.getShort(pos + 22).toInt()
                    if (fmt == 0xFFFE && len >= 26) fmt = b.getShort(pos + 32).toInt() and 0xFFFF }
                "data" -> { dataAt = pos + 8; dataLen = if (len <= 0 || dataAt + len > d.size) d.size - dataAt else len; break }
            }
            pos += 8 + len + (len and 1)
        }
        if (dataAt < 0 || ch < 1 || rate <= 0 || (fmt != 1 && fmt != 3)) return null
        val step = bits / 8 * ch
        val n = dataLen / step
        val mono = FloatArray(n)
        for (i in 0 until n) {
            var sum = 0f
            for (c in 0 until ch) {
                val at = dataAt + i * step + c * bits / 8
                sum += when {
                    fmt == 3 && bits == 32 -> b.getFloat(at)
                    bits == 16 -> b.getShort(at) / 32768f
                    bits == 8 -> ((d[at].toInt() and 0xFF) - 128) / 128f
                    bits == 24 -> ((d[at].toInt() and 0xFF) or ((d[at + 1].toInt() and 0xFF) shl 8) or (d[at + 2].toInt() shl 16)) / 8_388_608f
                    bits == 32 -> b.getInt(at) / 2_147_483_648f
                    else -> 0f
                }
            }
            mono[i] = sum / ch
        }
        return resample(mono, rate)
    }

    /** Linear resampling to 16 kHz (enough for speech recognition). */
    fun resample(x: FloatArray, rate: Int): FloatArray {
        if (rate == 16_000) return x
        val n = (x.size.toLong() * 16_000 / rate).toInt()
        val r = rate / 16_000.0
        return FloatArray(n) { i ->
            val p = i * r; val j = p.toInt(); val f = (p - j).toFloat()
            val a = x[minOf(j, x.size - 1)]; val c = x[minOf(j + 1, x.size - 1)]
            a + (c - a) * f
        }
    }
}

/** Where the brain reaches [VoiceNotes] on this device (another Jav too, through the proxy). */
object VoiceNotesHub { @Volatile var notes: VoiceNotes? = null }

/**
 * `voice` on this device's device control: record {folder?}, stop, discard, status, transcribe {path?, to?},
 * transcribestatus {id?}, transcribecancel {id?}. The brain watches recordings and transcriptions as background jobs
 * (Javy's widgets: a blinking red dot with the time / a progress bar).
 */
class VoiceCapability : Capability("voice", "Voice notes", "Record voice notes and transcribe audio files") {
    private fun obj(m: Map<String, Any?>) = m.toJson() as kotlinx.serialization.json.JsonObject
    private fun n() = VoiceNotesHub.notes ?: throw ActionException("voice notes aren't ready yet")
    override fun unavailableReason(): String? = if (VoiceNotesHub.notes == null) "Javy isn't running" else null

    private fun status(n: VoiceNotes) = buildMap<String, Any?> {
        val r = n.recording.value
        put("recording", r != null)
        if (r != null) { put("name", r.name); put("path", r.path); put("seconds", n.seconds().toLong()); put("for", VoiceNotes.spoken(n.seconds())); put("started_at", r.startedAt) }
        n.lastNote?.let { put("last_note", it) }
    }

    private fun map(t: Transcription) = buildMap<String, Any?> {
        put("id", t.id); put("file", t.source); put("transcript", t.out); put("name", t.name); put("state", t.state); put("percent", t.percent)
        t.error?.let { put("error", it) }
    }

    override val actions = mapOf(
        "record" to act { a ->
            val r = n().start(a.strOrNull("folder"))
            result("recording" to true, "name" to r.name, "path" to r.path, "folder" to File(r.path).parent, "started_at" to r.startedAt)
        },
        "stop" to act { _ ->
            val (path, secs) = n().stop()
            result("saved" to path, "path" to path, "seconds" to secs.toLong(), "length" to VoiceNotes.spoken(secs))
        },
        "discard" to act { _ -> result("discarded" to n().discard()) },
        "status" to act { _ -> val n = n(); obj(status(n) + ("transcriptions" to n.transcriptions.values.sortedBy { it.startedAt }.takeLast(5).map(::map))) },
        "transcribe" to act { a ->
            val n = n()
            val t = n.transcribe(a.strOrNull("path"), a.strOrNull("to"))
            // Short files are done within a few seconds: wait for them (like download.start).
            var cur = t
            for (i in 0 until 25) { delay(200); cur = n.transcriptions[t.id] ?: t; if (cur.state != "running") break }
            obj(map(cur))
        },
        "transcribestatus" to act { a ->
            val n = n(); val id = a.strOrNull("id")?.takeIf { it.isNotBlank() }
            val list = n.transcriptions.values.filter { id == null || it.id == id }.sortedBy { it.startedAt }.takeLast(5)
            result("transcriptions" to list.map(::map))
        },
        "transcribecancel" to act { a -> obj(map(n().cancel(a.strOrNull("id")))) },
    )
}
