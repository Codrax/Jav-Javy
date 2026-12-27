package jav.javy.android

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The + button's pickers and the camera (owner: files, photos and videos, audio, "a camera option, so you take a photo"),
 * from any Javy screen (home or the assistant overlay): an invisible activity that opens Android's picker / camera app and
 * hands back what came. Picked files are copied into Javy's own folder (cache/attachments), where the brain reads them.
 */
class PickActivity : ComponentActivity() {
    private val pick = registerForActivityResult(ActivityResultContracts.OpenDocument()) { done(it) }
    private val photo = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok -> done(if (ok) shot else null) }
    private var shot: Uri? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return   // came back after a rotation: the launcher's result still arrives
        when (val kind = intent.getStringExtra(KIND)) {
            "camera" -> {
                val f = File(cacheDir, "pictures/Photo ${System.currentTimeMillis()}.jpg").apply { parentFile?.mkdirs() }
                shot = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.pictures", f)
                photoFile = f
                runCatching { photo.launch(shot!!) }.onFailure { done(null) }
            }
            else -> runCatching { pick.launch(when (kind) { "media" -> arrayOf("image/*", "video/*"); "audio" -> arrayOf("audio/*"); else -> arrayOf("*/*") }) }
                .onFailure { done(null) }
        }
    }

    private fun done(uri: Uri?) { result?.complete(uri); result = null; finish() }

    companion object {
        private const val KIND = "kind"
        @Volatile private var result: CompletableDeferred<Uri?>? = null
        @Volatile private var photoFile: File? = null

        /** What the owner picked ([kind]: file | media | audio | camera), as a file of Javy's own; null = cancelled. */
        suspend fun get(ctx: Context, kind: String): jav.brain.Attachment? {
            val d = CompletableDeferred<Uri?>()
            result?.complete(null); result = d
            Visible.picking++
            val uri = try {
                ctx.startActivity(Intent(ctx, PickActivity::class.java).putExtra(KIND, kind).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                d.await()
            } finally { Visible.picking-- } ?: return null
            return withContext(Dispatchers.IO) {
                if (kind == "camera") return@withContext photoFile?.takeIf { it.length() > 0 }?.let { jav.brain.Attachment(it.name, it.absolutePath, "photo") }
                val name = runCatching {
                    ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null }
                }.getOrNull() ?: "attachment"
                val dir = File(ctx.cacheDir, "attachments").apply { mkdirs() }
                val f = generateSequence(0) { it + 1 }.map { i -> File(dir, if (i == 0) name else "${name.substringBeforeLast('.')} ($i)" +
                    (name.substringAfterLast('.', "").takeIf { it.isNotEmpty() }?.let { ".$it" } ?: "")) }.first { !it.exists() }
                ctx.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } } ?: return@withContext null
                val type = ctx.contentResolver.getType(uri).orEmpty()
                jav.brain.Attachment(f.name, f.absolutePath, when {
                    type.startsWith("image/") -> "picture"; type.startsWith("video/") -> "video"; type.startsWith("audio/") -> "audio"; else -> "file" })
            }
        }
    }
}
