package jav.javy.android

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import jav.javy.Recording
import jav.javy.Transcription
import jav.javy.VoiceNoteNotices
import jav.javy.tr

/**
 * Voice notes on the phone (owner: "the android one has a button to stop recording"): an ongoing notification with the
 * time running (chronometer) and Stop while recording, "Voice note saved" after; a progress one per transcription.
 */
class VoiceNoteNotifications(private val ctx: Context) : VoiceNoteNotices {
    private val nm = ctx.getSystemService(NotificationManager::class.java)
    private val lastAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun channel(): String {
        if (nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, tr("Voice notes"), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) })
        return CHANNEL
    }

    private fun open() = PendingIntent.getActivity(ctx, 6, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    override fun recording(r: Recording?, saved: String?) {
        if (r == null) {
            if (saved == null) { nm.cancel(REC); return }
            nm.notify(REC, NotificationCompat.Builder(ctx, channel()).setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(tr("Voice note saved")).setContentText(saved.substringAfterLast('/'))
                .setTimeoutAfter(8_000).setAutoCancel(true).setContentIntent(open()).build())
            return
        }
        val stop = PendingIntent.getService(ctx, 8, Intent(ctx, JavyService::class.java).setAction(JavyService.ACTION_STOP_RECORDING),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(REC, NotificationCompat.Builder(ctx, channel()).setSmallIcon(android.R.drawable.presence_audio_online)
            .setContentTitle(tr("Recording a voice note")).setContentText(r.name)
            .setWhen(r.startedAt).setShowWhen(true).setUsesChronometer(true)
            .setColor(0xFFE53935.toInt()).setColorized(false)
            .setOngoing(true).setSilent(true).setContentIntent(open())
            .addAction(0, tr("Stop recording"), stop).build())
    }

    override fun transcription(t: Transcription) {
        val now = System.currentTimeMillis()
        if (t.state == "running" && now - (lastAt[t.id] ?: 0) < 1_000) return
        lastAt[t.id] = now
        val id = TR + (t.id.filter(Char::isDigit).toIntOrNull() ?: 0) % 1000
        val b = NotificationCompat.Builder(ctx, channel()).setSmallIcon(android.R.drawable.ic_menu_edit).setSilent(true).setContentIntent(open())
        when (t.state) {
            "running" -> b.setContentTitle(tr("Transcribing {0}", t.name)).setContentText("${t.percent} %").setProgress(100, t.percent, false).setOngoing(true)
            "done" -> b.setContentTitle(tr("Transcription finished")).setContentText(t.out.substringAfterLast('/')).setAutoCancel(true)
            "cancelled" -> b.setContentTitle(tr("Transcription cancelled")).setContentText(t.name).setTimeoutAfter(8_000).setAutoCancel(true)
            else -> b.setContentTitle(tr("Transcription failed")).setContentText("${t.name}: ${t.error}").setAutoCancel(true)
        }
        nm.notify(id, b.build())
        if (t.state != "running") lastAt.remove(t.id)
    }

    private companion object {
        const val CHANNEL = "javy-voice-notes"
        const val REC = 7794
        const val TR = 7800
    }
}

/** Audio files Android can play (m4a, mp3, ogg, opus, flac, amr…) → 16 kHz mono float, with MediaExtractor + MediaCodec. */
object AudioDecode {
    fun decode(f: java.io.File): FloatArray? = runCatching {
        val ex = android.media.MediaExtractor()
        try {
            ex.setDataSource(f.path)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(android.media.MediaFormat.KEY_MIME)?.startsWith("audio/") == true } ?: return null
            ex.selectTrack(track)
            val fmt = ex.getTrackFormat(track)
            val codec = android.media.MediaCodec.createDecoderByType(fmt.getString(android.media.MediaFormat.KEY_MIME)!!)
            codec.configure(fmt, null, null, 0); codec.start()
            var rate = fmt.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
            var ch = fmt.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
            val out = java.io.ByteArrayOutputStream()
            val mono = ArrayList<FloatArray>()
            val info = android.media.MediaCodec.BufferInfo()
            var inDone = false
            while (true) {
                if (!inDone) {
                    val i = codec.dequeueInputBuffer(10_000)
                    if (i >= 0) {
                        val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                        if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM); inDone = true }
                        else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                    }
                }
                val o = codec.dequeueOutputBuffer(info, 10_000)
                if (o == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    codec.outputFormat.let { rate = it.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE); ch = it.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT) }
                } else if (o >= 0) {
                    val buf = codec.getOutputBuffer(o)!!.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                    buf.position(info.offset); buf.limit(info.offset + info.size)
                    val s = buf.asShortBuffer()
                    val frames = s.remaining() / ch
                    mono += FloatArray(frames) { k -> var sum = 0f; for (c in 0 until ch) sum += s.get(k * ch + c); sum / ch / 32768f }
                    codec.releaseOutputBuffer(o, false)
                    if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
                }
            }
            codec.stop(); codec.release(); out.close()
            val all = FloatArray(mono.sumOf { it.size }); var at = 0
            for (m in mono) { m.copyInto(all, at); at += m.size }
            jav.javy.Wav.resample(all, rate)
        } finally { ex.release() }
    }.getOrNull()
}

/** A voice note's WAV (16 kHz mono 16-bit) → AAC in an .m4a beside it (owner: "m4a or at least mp3"); null = keep the WAV. */
object AudioEncode {
    fun m4a(wav: java.io.File): java.io.File? {
        val out = java.io.File(wav.parentFile, wav.nameWithoutExtension + ".m4a").takeUnless { it.exists() } ?: return null
        var codec: android.media.MediaCodec? = null
        var muxer: android.media.MediaMuxer? = null
        val made = try {
            val rate = 16_000
            val fmt = android.media.MediaFormat.createAudioFormat(android.media.MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
                setInteger(android.media.MediaFormat.KEY_AAC_PROFILE, android.media.MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(android.media.MediaFormat.KEY_BIT_RATE, 48_000)
                setInteger(android.media.MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
            }
            val c = android.media.MediaCodec.createEncoderByType(android.media.MediaFormat.MIMETYPE_AUDIO_AAC).also { codec = it }
            c.configure(fmt, null, null, android.media.MediaCodec.CONFIGURE_FLAG_ENCODE); c.start()
            val m = android.media.MediaMuxer(out.path, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4).also { muxer = it }
            var track = -1
            val input = java.io.BufferedInputStream(java.io.FileInputStream(wav))
            input.use { ins ->
                var skip = 44L; while (skip > 0) { val k = ins.skip(skip); if (k <= 0) break; skip -= k }
                val info = android.media.MediaCodec.BufferInfo()
                var samples = 0L
                var inputDone = false
                var done = false
                val chunk = ByteArray(8192)
                while (!done) {
                    if (!inputDone) {
                        val i = c.dequeueInputBuffer(10_000)
                        if (i >= 0) {
                            val buf = c.getInputBuffer(i)!!; buf.clear()
                            val n = ins.read(chunk, 0, minOf(chunk.size, buf.remaining()))
                            val t = samples * 1_000_000L / rate
                            if (n <= 0) { c.queueInputBuffer(i, 0, 0, t, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM); inputDone = true }
                            else { buf.put(chunk, 0, n); c.queueInputBuffer(i, 0, n, t, 0); samples += n / 2 }
                        }
                    }
                    when (val o = c.dequeueOutputBuffer(info, 10_000)) {
                        android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> { track = m.addTrack(c.outputFormat); m.start() }
                        android.media.MediaCodec.INFO_TRY_AGAIN_LATER -> {}
                        else -> if (o >= 0) {
                            val buf = c.getOutputBuffer(o)!!
                            if (info.flags and android.media.MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                            if (info.size > 0 && track >= 0) { buf.position(info.offset); buf.limit(info.offset + info.size); m.writeSampleData(track, buf, info) }
                            c.releaseOutputBuffer(o, false)
                            if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) done = true
                        }
                    }
                }
            }
            if (track < 0) null else out
        } catch (e: Exception) {
            android.util.Log.w("Javy", "voice note m4a: ${e.message}"); null
        } finally {
            runCatching { codec?.stop() }; runCatching { codec?.release() }
            runCatching { muxer?.stop() }; runCatching { muxer?.release() }
        }
        if (made == null) out.delete()
        return made
    }
}
