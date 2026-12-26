package jav.javy

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import jav.brain.WebSearch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URI

/**
 * Pictures from a web search (owner): a row of circles under the answer, left to right; a tap downloads the full
 * picture into a temp folder and opens it in the device's image viewer. Thumbnails stay in RAM only.
 * Each platform sets [decode] (Skia on the PC, BitmapFactory on Android) and [open] (xdg-open / an ACTION_VIEW intent).
 */
object Pictures {
    @Volatile var decode: (ByteArray) -> ImageBitmap? = { null }
    @Volatile var open: (File) -> Unit = {}
    /** Where tapped pictures go (deleted on the next start). The platform may point it at its cache folder. */
    @Volatile var dir: File = File(System.getProperty("java.io.tmpdir"), "jav-pictures")

    private val thumbs = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 48
    }

    fun fetch(url: String, max: Int = 25_000_000): ByteArray {
        val c = URI(url).toURL().openConnection() as HttpURLConnection
        c.connectTimeout = 6_000; c.readTimeout = 12_000
        // Wikimedia wants a client that names itself.
        c.setRequestProperty("User-Agent", if ("wiki" in url) "Jav/0.1 (local voice assistant)" else "Mozilla/5.0 (X11; Linux x86_64; rv:140.0) Gecko/20100101 Firefox/140.0")
        c.inputStream.use { s ->
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            while (true) { val n = s.read(buf); if (n < 0) break; out.write(buf, 0, n); if (out.size() > max) error("too big") }
            return out.toByteArray()
        }
    }

    suspend fun thumb(url: String): ImageBitmap? {
        synchronized(thumbs) { thumbs[url] }?.let { return it }
        return withContext(Dispatchers.IO) { runCatching { decode(fetch(url, 4_000_000)) }.getOrNull() }
            ?.also { synchronized(thumbs) { thumbs[url] = it } }
    }

    suspend fun openFull(hit: WebSearch.ImageHit) = withContext(Dispatchers.IO) {
        val bytes = runCatching { fetch(hit.full) }.getOrElse { fetch(hit.thumb) }
        dir.mkdirs()
        val ext = when {
            bytes.size > 3 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() -> "png"
            bytes.size > 3 && bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() -> "gif"
            bytes.size > 11 && String(bytes, 8, 4, Charsets.ISO_8859_1) == "WEBP" -> "webp"
            else -> "jpg"
        }
        val name = hit.title.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().take(40).ifBlank { "picture" }
        val f = File(dir, "$name.$ext")
        f.writeBytes(bytes)
        withContext(Dispatchers.Main) { open(f) }
    }

    /** Clears the pictures of the last run. */
    fun clean() { runCatching { dir.listFiles()?.forEach { it.delete() } } }
}

@Composable
fun PictureRow(images: List<WebSearch.ImageHit>) {
    val scope = rememberCoroutineScope()
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (hit in images) {
            var bmp by remember(hit.thumb) { mutableStateOf<ImageBitmap?>(null) }
            LaunchedEffect(hit.thumb) { bmp = Pictures.thumb(hit.thumb) }
            Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0xFFEDEEF2))
                .clickable { scope.launch { runCatching { Pictures.openFull(hit) } } }) {
                bmp?.let { Image(it, hit.title, Modifier.size(64.dp), contentScale = ContentScale.Crop) }
            }
        }
    }
}
