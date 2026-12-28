package jav.javy

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jav.brain.OsmEdit
import jav.brain.Places
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

private val InkC = Color(0xFF15151C)
private val MutedC = Color(0xFF6E6E7A)
private val Amber = Color(0xFFFFB443)

// ---------------------------------------------------------------------------------------------------- OpenStreetMap edit popup

/**
 * A new OpenStreetMap point waiting for the owner (owner: "a popup … with all the typed data so I can edit it one more time
 * before pressing send"). One at a time; Don't send / closing = not sent.
 */
object OsmConfirm {
    class Pending(val draft: OsmEdit.Draft, internal val answer: CompletableDeferred<OsmEdit.Draft?>)
    private val _pending = MutableStateFlow<Pending?>(null)
    val pending: StateFlow<Pending?> = _pending.asStateFlow()
    private val one = Mutex()
    @Volatile var onPrompt: () -> Unit = {}

    suspend fun ask(d: OsmEdit.Draft): OsmEdit.Draft? = one.withLock {
        val p = Pending(d, CompletableDeferred())
        _pending.value = p
        runCatching { onPrompt() }
        try { p.answer.await() } finally { if (_pending.value === p) _pending.value = null }
    }

    fun answer(p: Pending, d: OsmEdit.Draft?) {
        if (_pending.value === p) _pending.value = null
        p.answer.complete(d)
    }
}

@Composable
fun OsmDraftCard(p: OsmConfirm.Pending, modifier: Modifier = Modifier) {
    var d by remember(p) { mutableStateOf(p.draft) }
    var lat by remember(p) { mutableStateOf(p.draft.lat?.toString().orEmpty()) }
    var lon by remember(p) { mutableStateOf(p.draft.lon?.toString().orEmpty()) }
    Column(modifier.verticalScroll(rememberScrollState()).padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.LocationOn, null, tint = Amber, modifier = Modifier.size(30.dp))
            Text(tr("Add to OpenStreetMap?"), color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
        }
        Text(tr("Check every field: this is published on the public map."), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
        @Composable fun field(label: String, value: String, single: Boolean = true, set: (String) -> Unit) =
            OutlinedTextField(value, set, Modifier.fillMaxWidth(), singleLine = single, label = { Text(tr(label)) })
        field("Name", d.name) { d = d.copy(name = it) }
        field("Kind (OpenStreetMap tag, e.g. amenity=restaurant)", d.kind) { d = d.copy(kind = it) }
        field("Cuisine", d.cuisine) { d = d.copy(cuisine = it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(d.street, { d = d.copy(street = it) }, Modifier.weight(1f), singleLine = true, label = { Text(tr("Street")) })
            OutlinedTextField(d.housenumber, { d = d.copy(housenumber = it) }, Modifier.width(96.dp), singleLine = true, label = { Text(tr("Number")) })
        }
        field("City", d.city) { d = d.copy(city = it) }
        field("Opening hours (e.g. Mo-Fr 09:00-18:00; Sa 10:00-14:00)", d.hours, single = false) { d = d.copy(hours = it) }
        field("Phone", d.phone) { d = d.copy(phone = it) }
        field("Website", d.website) { d = d.copy(website = it) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(lat, { lat = it }, Modifier.weight(1f), singleLine = true, label = { Text(tr("Latitude")) })
            OutlinedTextField(lon, { lon = it }, Modifier.weight(1f), singleLine = true, label = { Text(tr("Longitude")) })
        }
        field("Note for the change", d.comment) { d = d.copy(comment = it) }
        val ok = d.name.isNotBlank() && '=' in d.kind && lat.toDoubleOrNull() != null && lon.toDoubleOrNull() != null
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
            OutlinedButton({ OsmConfirm.answer(p, null) }) { Text(tr("Don't send"), color = Color.White) }
            Button({ OsmConfirm.answer(p, d.copy(lat = lat.toDoubleOrNull(), lon = lon.toDoubleOrNull())) }, enabled = ok,
                colors = ButtonDefaults.buttonColors(containerColor = Amber)) { Text(tr("Send"), color = Color.Black) }
        }
    }
}

// ---------------------------------------------------------------------------------------------------- waiting for the owner

/** Material's "shield" (only the core icons are bundled). */
internal val ShieldIcon: ImageVector = ImageVector.Builder("Shield", 24.dp, 24.dp, 24f, 24f).addPath(
    addPathNodes("M12 1L3 5v6c0 5.55 3.84 10.74 9 12 5.16-1.26 9-6.45 9-12V5l-9-4zm0 10.99h7c-.53 4.12-3.28 7.79-7 8.94V12H5V6.3l7-3.11v8.8z"),
    fill = SolidColor(Color.Black)).build()

/**
 * While a popup asks the owner (an Ask action, a send, an OpenStreetMap point): a panel in Jav's window (owner: "a temporary
 * panel with a shield icon … colored text, saying something like Waiting for user authorization").
 */
@Composable
fun AuthorizationBanner(floating: Boolean, modifier: Modifier = Modifier) {
    val a by ActionConfirm.pending.collectAsState()
    val o by OsmConfirm.pending.collectAsState()
    val cert by ProxyTrust.prompt.collectAsState()
    AnimatedVisibility(a != null || o != null || cert != null, modifier, enter = fadeIn(SafeTween()) + expandVertically(SafeTween()),
        exit = fadeOut(SafeTween()) + shrinkVertically(SafeTween())) {
        Row(Modifier.padding(horizontal = 16.dp).widthIn(max = 560.dp).fillMaxWidth().clip(RoundedCornerShape(if (floating) 14.dp else 20.dp))
            .background(if (floating) Color.White else Color(0xFF2A2212)).border(1.dp, Amber.copy(alpha = 0.7f), RoundedCornerShape(if (floating) 14.dp else 20.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(ShieldIcon, null, tint = Color(0xFFE59400), modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(tr("Waiting for your authorization"), color = Color(0xFFE59400), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(tr("Answer the popup to go on"), color = if (floating) MutedC else Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------- weather icon

/** The weather right now, drawn (owner: "an image in the response with an icon representing the current weather"). */
@Composable
fun WeatherBadge(w: jav.brain.Online.WeatherNow, modifier: Modifier = Modifier) {
    Row(modifier.clip(RoundedCornerShape(16.dp)).background(if (w.day) Color(0xFFEAF3FF) else Color(0xFF1E2440))
        .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        WeatherIcon(w.code, w.day, Modifier.size(58.dp))
        Spacer(Modifier.width(10.dp))
        Column {
            w.temp?.let { Text("$it °C", color = if (w.day) InkC else Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
            Text(w.sky.replaceFirstChar { it.uppercase() }, color = if (w.day) MutedC else Color.White.copy(alpha = 0.75f), fontSize = 13.sp)
            Text(w.place, color = if (w.day) MutedC else Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** WMO codes: 0–1 clear, 2 partly cloudy, 3 overcast, 45/48 fog, 51–67 drizzle / rain, 71–77 snow, 80–82 showers, 85–86 snow showers, 95–99 thunder. */
@Composable
fun WeatherIcon(code: Int, day: Boolean, modifier: Modifier = Modifier) = Canvas(modifier) {
    val s = size.minDimension
    val sun = Color(0xFFFFB300); val moon = Color(0xFFE8E6D9)
    val cloud = if (day) Color(0xFFB8C4D6) else Color(0xFF8A93AD); val dark = Color(0xFF6D778C)
    val rain = Color(0xFF3B82F6); val snow = Color(0xFF9EC5FF); val bolt = Color(0xFFFFC107)
    fun sunAt(c: Offset, r: Float) {
        if (day) {
            for (i in 0 until 8) {
                val a = i * PI / 4
                drawLine(sun, Offset(c.x + (r * 1.35f) * cos(a).toFloat(), c.y + (r * 1.35f) * sin(a).toFloat()),
                    Offset(c.x + (r * 1.75f) * cos(a).toFloat(), c.y + (r * 1.75f) * sin(a).toFloat()), strokeWidth = s * 0.05f, cap = StrokeCap.Round)
            }
            drawCircle(sun, r, c)
        } else {
            drawCircle(moon, r, c)
            drawCircle(Color(0xFF1E2440), r * 0.85f, Offset(c.x + r * 0.45f, c.y - r * 0.3f))
        }
    }
    fun cloudAt(cx: Float, cy: Float, w: Float, color: Color) {
        val h = w * 0.42f
        drawCircle(color, h * 0.55f, Offset(cx - w * 0.22f, cy))
        drawCircle(color, h * 0.75f, Offset(cx + w * 0.05f, cy - h * 0.25f))
        drawCircle(color, h * 0.5f, Offset(cx + w * 0.3f, cy + h * 0.05f))
        drawRoundRect(color, Offset(cx - w * 0.45f, cy), Size(w * 0.92f, h * 0.55f), androidx.compose.ui.geometry.CornerRadius(h * 0.27f))
    }
    fun drops(color: Color, flakes: Boolean) {
        for (i in 0 until 3) {
            val x = s * (0.32f + i * 0.18f); val y = s * 0.78f
            if (flakes) drawCircle(color, s * 0.045f, Offset(x, y + (i % 2) * s * 0.06f))
            else drawLine(color, Offset(x, y), Offset(x - s * 0.05f, y + s * 0.13f), strokeWidth = s * 0.05f, cap = StrokeCap.Round)
        }
    }
    when (code) {
        0, 1 -> sunAt(Offset(s / 2, s / 2), s * 0.22f)
        2 -> { sunAt(Offset(s * 0.38f, s * 0.36f), s * 0.17f); cloudAt(s * 0.56f, s * 0.6f, s * 0.62f, cloud) }
        3 -> { cloudAt(s * 0.42f, s * 0.42f, s * 0.5f, dark); cloudAt(s * 0.56f, s * 0.58f, s * 0.66f, cloud) }
        45, 48 -> { cloudAt(s * 0.5f, s * 0.38f, s * 0.6f, cloud)
            for (i in 0 until 3) drawLine(dark, Offset(s * 0.18f, s * (0.64f + i * 0.11f)), Offset(s * 0.82f, s * (0.64f + i * 0.11f)), strokeWidth = s * 0.05f, cap = StrokeCap.Round) }
        in 51..67, in 80..82 -> { if (code >= 80) sunAt(Offset(s * 0.36f, s * 0.3f), s * 0.14f); cloudAt(s * 0.52f, s * 0.48f, s * 0.68f, cloud); drops(rain, false) }
        in 71..77, 85, 86 -> { cloudAt(s * 0.52f, s * 0.46f, s * 0.68f, cloud); drops(snow, true) }
        in 95..99 -> { cloudAt(s * 0.52f, s * 0.42f, s * 0.7f, dark)
            val p = Path().apply { moveTo(s * 0.54f, s * 0.56f); lineTo(s * 0.42f, s * 0.76f); lineTo(s * 0.52f, s * 0.76f); lineTo(s * 0.46f, s * 0.95f)
                lineTo(s * 0.64f, s * 0.7f); lineTo(s * 0.54f, s * 0.7f); close() }
            drawPath(p, bolt) }
        else -> cloudAt(s * 0.5f, s * 0.5f, s * 0.7f, cloud)
    }
}

// ---------------------------------------------------------------------------------------------------- places: the map and the pills

/** OpenStreetMap tiles, kept in memory (the tile policy asks for a client that names itself and for the attribution). */
private object Tiles {
    private val cache = object : LinkedHashMap<String, ImageBitmap>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 160
    }
    suspend fun get(z: Int, x: Int, y: Int): ImageBitmap? {
        val n = 1 shl z
        val key = "$z/${((x % n) + n) % n}/$y"
        if (y < 0 || y >= n) return null
        synchronized(cache) { cache[key] }?.let { return it }
        return withContext(Dispatchers.IO) {
            runCatching {
                val c = java.net.URI("https://tile.openstreetmap.org/$key.png").toURL().openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 6_000; c.readTimeout = 10_000
                c.setRequestProperty("User-Agent", "Javy/0.2 (Jav local voice assistant)")
                Pictures.decode(c.inputStream.use { it.readBytes() })
            }.getOrNull()?.also { synchronized(cache) { cache[key] = it } }
        }
    }
}

private fun worldX(lon: Double, z: Int) = (lon + 180) / 360 * 256 * 2.0.pow(z)
private fun worldY(lat: Double, z: Int): Double {
    val r = lat.coerceIn(-85.0, 85.0) * PI / 180
    return (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2 * 256 * 2.0.pow(z)
}

/**
 * The places found (owner: "a map widget with the locations searched and a scroll left to right of rounded square pills
 * with location names … when you click them it asks Jav to tell you more about that location").
 */
@Composable
fun PlacesView(found: Places.Found, onPlace: (Places.Place) -> Unit, modifier: Modifier = Modifier) {
    val pts = found.places
    if (pts.isEmpty()) return
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PlacesMap(found, onPlace)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            pts.forEachIndexed { i, p ->
                Column(Modifier.width(170.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFFF2F3F8)).clickable { onPlace(p) }
                    .padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(18.dp).clip(CircleShape).background(Color(0xFF2F80ED)), contentAlignment = Alignment.Center) {
                            Text("${i + 1}", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(6.dp))
                        Text(p.name, color = InkC, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    val sub = listOfNotNull(p.kind.ifBlank { null }, Places.distanceText(p.distanceM).ifBlank { null }).joinToString(" · ")
                    if (sub.isNotBlank()) Text(sub, color = MutedC, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (p.address.isNotBlank()) Text(p.address, color = MutedC, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(p.openText.ifBlank { tr("Hours unknown") }.replaceFirstChar { it.uppercase() },
                        color = when (p.open) { true -> Color(0xFF138A4F); false -> Color(0xFFC23B3B); null -> MutedC }, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun PlacesMap(found: Places.Found, onPlace: (Places.Place) -> Unit) {
    val density = LocalDensity.current.density
    val tile = 256f * maxOf(1f, density / 2f)   // px a tile is drawn at (crisp on the phone)
    BoxWithConstraints(Modifier.fillMaxWidth().height(210.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFFE6E8EE))) {
        val wPx = constraints.maxWidth.toFloat(); val hPx = constraints.maxHeight.toFloat()
        val lats = found.places.map { it.lat } + listOfNotNull(found.lat); val lons = found.places.map { it.lon } + listOfNotNull(found.lon)
        // The highest zoom that fits every point with some room.
        val scale = tile / 256f
        val z = (17 downTo 2).firstOrNull { zz ->
            val dx = (worldX(lons.max(), zz) - worldX(lons.min(), zz)) * scale
            val dy = (worldY(lats.min(), zz) - worldY(lats.max(), zz)) * scale
            dx < wPx * 0.8 && dy < hPx * 0.75
        } ?: 2
        val cx = (worldX(lons.max(), z) + worldX(lons.min(), z)) / 2 * scale
        val cy = (worldY(lats.min(), z) + worldY(lats.max(), z)) / 2 * scale
        val left = cx - wPx / 2; val top = cy - hPx / 2
        val tx0 = floor(left / tile).toInt(); val tx1 = floor((left + wPx) / tile).toInt()
        val ty0 = floor(top / tile).toInt(); val ty1 = floor((top + hPx) / tile).toInt()
        for (tx in tx0..tx1) for (ty in ty0..ty1) {
            val img by produceState<ImageBitmap?>(null, z, tx, ty) { value = Tiles.get(z, tx, ty) }
            img?.let {
                Image(it, null, Modifier.offset { androidx.compose.ui.unit.IntOffset((tx * tile - left).toInt(), (ty * tile - top).toInt()) }
                    .size((tile / density).dp), contentScale = ContentScale.FillBounds)
            }
        }
        // Where the owner is (a blue dot), then the places, numbered like their pills.
        if (found.lat != null && found.lon != null && found.near.startsWith("you")) {
            val x = worldX(found.lon!!, z) * scale - left; val y = worldY(found.lat!!, z) * scale - top
            Box(Modifier.offset { androidx.compose.ui.unit.IntOffset((x - 8 * density).toInt(), (y - 8 * density).toInt()) }.size(16.dp)
                .clip(CircleShape).background(Color.White).padding(3.dp).clip(CircleShape).background(Color(0xFF1A73E8)))
        }
        found.places.forEachIndexed { i, p ->
            val x = worldX(p.lon, z) * scale - left; val y = worldY(p.lat, z) * scale - top
            Box(Modifier.offset { androidx.compose.ui.unit.IntOffset((x - 12 * density).toInt(), (y - 12 * density).toInt()) }.size(24.dp)
                .clip(CircleShape).background(Color.White).padding(2.dp).clip(CircleShape)
                .background(if (p.open == false) Color(0xFF8E8E99) else Color(0xFF2F80ED)).clickable { onPlace(p) }, contentAlignment = Alignment.Center) {
                Text("${i + 1}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text("© OpenStreetMap", color = InkC.copy(alpha = 0.75f), fontSize = 10.sp, modifier = Modifier.align(Alignment.BottomEnd)
            .background(Color.White.copy(alpha = 0.75f)).padding(horizontal = 4.dp, vertical = 1.dp))
    }
}

// ---------------------------------------------------------------------------------------------------- the + button

/** Material's "image", "photo camera", "mic", "screenshot" and "attach file" (only the core icons are bundled). */
private fun icon(name: String, path: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).addPath(addPathNodes(path), fill = SolidColor(Color.Black)).build()
private val ImageIcon = icon("Image", "M21 19V5c0-1.1-.9-2-2-2H5c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h14c1.1 0 2-.9 2-2zM8.5 13.5l2.5 3.01L14.5 12l4.5 6H5l3.5-4.5z")
private val CameraIcon = icon("Camera", "M12 15.2a3.2 3.2 0 1 0 0-6.4 3.2 3.2 0 0 0 0 6.4zM9 2 7.17 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V6c0-1.1-.9-2-2-2h-3.17L15 2H9zm3 15c-2.76 0-5-2.24-5-5s2.24-5 5-5 5 2.24 5 5-2.24 5-5 5z")
private val MicIcon2 = icon("Mic", "M12 14c1.66 0 2.99-1.34 2.99-3L15 5c0-1.66-1.34-3-3-3S9 3.34 9 5v6c0 1.66 1.34 3 3 3zm5.3-3c0 3-2.54 5.1-5.3 5.1S6.7 14 6.7 11H5c0 3.41 2.72 6.23 6 6.72V21h2v-3.28c3.28-.48 6-3.3 6-6.72h-1.7z")
private val ShotIcon = icon("Screenshot", "M17 1.01 7 1c-1.1 0-2 .9-2 2v18c0 1.1.9 2 2 2h10c1.1 0 2-.9 2-2V3c0-1.1-.9-1.99-2-1.99zM17 19H7V5h10v14zm-8-3h2v-4H9v4zm4 0h2V8h-2v8z")
private val FileIcon = icon("AttachFile", "M16.5 6v11.5c0 2.21-1.79 4-4 4s-4-1.79-4-4V5c0-1.38 1.12-2.5 2.5-2.5s2.5 1.12 2.5 2.5v10.5c0 .55-.45 1-1 1s-1-.45-1-1V6H10v9.5c0 1.38 1.12 2.5 2.5 2.5s2.5-1.12 2.5-2.5V5c0-2.21-1.79-4-4-4S7 2.79 7 5v12.5c0 3.04 2.46 5.5 5.5 5.5s5.5-2.46 5.5-5.5V6h-1.5z")

/** The choices under the + (owner): Files, Photos & videos, Camera, Screenshot, Text (only with the type box off), Audio, Location. */
private fun attachChoices(javy: Javy, typeBox: Boolean): List<Triple<String, String, ImageVector>> = listOfNotNull(
    Triple("file", "Files", FileIcon), Triple("media", "Photos & videos", ImageIcon),
    Triple("camera", "Camera", CameraIcon).takeIf { javy.canAttach("camera") },
    Triple("screenshot", "Screenshot", ShotIcon).takeIf { javy.canAttach("screenshot") },
    Triple("text", "Text", Icons.Filled.Edit).takeIf { !typeBox },
    Triple("audio", "Audio", MicIcon2),
    Triple("location", "Location", Icons.Filled.LocationOn).takeIf { javy.canAttach("location") })

/**
 * The round + and, when open, its choices in a row (inline, not a dropdown: the PC popup's window is only as tall as its
 * content). [sendNow]: the type box is off, so a picked file is sent at once.
 */
@Composable
fun AttachButton(javy: Javy, open: Boolean, onOpen: (Boolean) -> Unit, onDark: Boolean, floating: Boolean, size: Dp = 40.dp) {
    val fg = if (onDark && !floating) Color.White else InkC
    Box(Modifier.size(size).clip(CircleShape).background(if (open) fg.copy(alpha = 0.22f) else fg.copy(alpha = 0.1f))
        .clickable { onOpen(!open) }, contentAlignment = Alignment.Center) {
        Icon(if (open) Icons.Filled.Close else Icons.Filled.Add, tr("Attach"), tint = fg, modifier = Modifier.size(22.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AttachChoices(javy: Javy, open: Boolean, typeBox: Boolean, onDark: Boolean, floating: Boolean, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    val fg = if (onDark && !floating) Color.White else InkC
    val bg = if (floating) Color.White else if (onDark) Color.White.copy(alpha = 0.1f) else Color(0xFFF0F0F5)
    AnimatedVisibility(open, enter = fadeIn(SafeTween()) + expandVertically(SafeTween()), exit = fadeOut(SafeTween()) + shrinkVertically(SafeTween())) {
        FlowRow(Modifier.fillMaxWidth().widthIn(max = 560.dp).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((kind, label, ic) in remember(typeBox) { attachChoices(javy, typeBox) }) {
                Row(Modifier.clip(RoundedCornerShape(50)).background(bg).clickable(enabled = busy == null) {
                    if (kind == "text") { javy.typeBoxTemp.value = true; onDone(); return@clickable }
                    busy = kind
                    scope.launch {
                        val got = javy.attach(kind)
                        busy = null
                        onDone()
                        if (got != null && !typeBox && !javy.typeBoxTemp.value) javy.send("")   // no type box: send it now
                    }
                }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(ic, null, tint = fg.copy(alpha = if (busy == kind) 0.4f else 1f), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr(label), color = fg, fontSize = 14.sp)
                }
            }
        }
    }
}

/** What's attached and waiting for the words (a chip each, × removes it). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AttachmentChips(javy: Javy, onDark: Boolean, floating: Boolean) {
    val list by javy.attachments.collectAsState()
    if (list.isEmpty()) return
    val fg = if (onDark && !floating) Color.White else InkC
    val bg = if (floating) Color.White else if (onDark) Color.White.copy(alpha = 0.12f) else Color(0xFFF0F0F5)
    FlowRow(Modifier.fillMaxWidth().widthIn(max = 560.dp).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (a in list) AttachedChip(a, fg, bg) { javy.attachments.value = javy.attachments.value - a }
    }
}

@Composable
fun AttachedChip(a: jav.brain.Attachment, fg: Color, bg: Color, onRemove: (() -> Unit)? = null) {
    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(bg).padding(start = 10.dp, end = if (onRemove != null) 4.dp else 10.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(when (a.kind) { "picture", "photo", "video" -> ImageIcon; "screenshot" -> ShotIcon; "audio" -> MicIcon2; "location" -> Icons.Filled.LocationOn; else -> FileIcon },
            null, tint = fg, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(6.dp))
        Text(if (a.kind == "location") tr("My location") else a.name, color = fg, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 200.dp))
        if (onRemove != null) Box(Modifier.size(22.dp).clip(CircleShape).clickable { onRemove() }, contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Close, tr("Remove"), tint = fg.copy(alpha = 0.6f), modifier = Modifier.size(14.dp))
        }
    }
}

// ---------------------------------------------------------------------------------------------------- Advanced settings

/** Settings → Advanced (owner: signatures, Proxy Offload, OpenStreetMap; "hide this in a sub menu … above the logs panel"). */
/**
 * Fast simple tasks (owner: "a dataset of case-insensitive questions in english … a switch for each category … they work
 * without a model loaded"): the brain's FastTasks categories, each with what you may say. Default: on on phones and slow
 * devices, off elsewhere (`Supervisor.fastDefault`); a switch saves the brain's `fastTasks`.
 */
@Composable
internal fun FastTasksSection(javy: Javy) {
    val brain by javy.brain.collectAsState()
    val tick by javy.configTick.collectAsState()
    val b = brain ?: return
    val cfg = remember(tick, b) { b.config }
    var open by remember { mutableStateOf(false) }
    // A search result for one of the categories opens the list (Find.kt).
    val target by Find.target.collectAsState()
    androidx.compose.runtime.LaunchedEffect(target) { if (jav.brain.FastTasks.CATEGORIES.any { it.title == target }) open = true }
    Section("Fast simple tasks (English)") {
        val cats = jav.brain.FastTasks.CATEGORIES
        val on = cats.count { b.fastOn(it.id) }
        Text(tr("Known English questions answered at once, without the model (it doesn't even need to be loaded). Everything else goes to the model."),
            color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("{0} of {1} on", on, cats.size), color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
            TextButton({ javy.saveBrain(cfg.copy(fastTasks = cats.associate { it.id to true }), restart = false) }) { Text(tr("All on")) }
            TextButton({ javy.saveBrain(cfg.copy(fastTasks = cats.associate { it.id to false }), restart = false) }) { Text(tr("All off")) }
        }
        TextButton({ open = !open }) { Text(if (open) tr("Hide the list") else tr("Show the list")) }
        if (open) for (c in cats) {
            SwitchRow(c.title, c.examples.joinToString(" · ") { "\"$it\"" }, b.fastOn(c.id)) { v ->
                javy.saveBrain(b.config.copy(fastTasks = b.config.fastTasks + (c.id to v)), restart = false)
            }
        }
    }
}

@Composable
internal fun AdvancedScreen(javy: Javy, onBack: () -> Unit) = Screen("Advanced", onBack) {
    val brain by javy.brain.collectAsState()
    val tick by javy.configTick.collectAsState()
    val b = brain ?: return@Screen
    val cfg = remember(tick, b) { b.config }
    // Signatures (owner: on by default, the words fixed).
    Section("Signatures") {
        SwitchRow("Text messages (SMS)", "\"(sent by Jav Assistant)\"", cfg.signSms) { javy.saveBrain(cfg.copy(signSms = it), restart = false) }
        SwitchRow("Chat messages", "\"(sent by Jav Assistant)\"", cfg.signMessages) { javy.saveBrain(cfg.copy(signMessages = it), restart = false) }
        SwitchRow("Emails", tr("\"Email sent by {0}, Get your own Jav Assistant from https://go.codrutsoft.com/jav\"", cfg.name.ifBlank { "Jav" }), cfg.signEmail) {
            javy.saveBrain(cfg.copy(signEmail = it), restart = false) }
    }
    ProxyOffloadSection(javy, b, cfg)
    // OpenStreetMap (owner: "add open street map login features, so I can add POIs").
    Section("OpenStreetMap") {
        val scope = rememberCoroutineScope()
        var user by remember(cfg.osmToken) { mutableStateOf<String?>(null) }
        var status by remember { mutableStateOf("") }
        LaunchedEffect(cfg.osmToken) { user = if (cfg.osmToken.isBlank()) null else runCatching { b.osm.userName() }.getOrNull() }
        if (cfg.osmToken.isNotBlank()) {
            Text(user?.let { tr("Signed in as {0}", it) } ?: tr("Signed in"), color = Color.White, fontSize = 16.sp)
            Text(tr("Jav can add places you describe; a popup shows everything before it's sent."), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            OutlinedButton({ javy.saveBrain(cfg.copy(osmToken = ""), restart = false) }) { Text(tr("Sign out"), color = Color.White) }
        } else {
            Text(tr("Sign in to add the places you describe to the map."), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
            var code by remember { mutableStateOf("") }
            var opened by remember { mutableStateOf(false) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button({
                    scope.launch {
                        runCatching { b.osm.signInUrl() }.onSuccess { javy.platform.openUrl(it); opened = true; status = "" }.onFailure { status = it.message.orEmpty() }
                    }
                }) { Text(tr("Sign in")) }
            }
            if (opened) {
                Text(tr("Allow Jav on the OpenStreetMap page; it comes back here by itself."), color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp)
                OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Or paste the code from the page's address")) })
                Button({ scope.launch {
                    runCatching { b.osm.finishSignIn(code) }.onSuccess { t -> javy.saveBrain(b.config.copy(osmToken = t), restart = false); code = ""; opened = false; status = "" }
                        .onFailure { status = it.message.orEmpty() }
                } }, enabled = code.isNotBlank()) { Text(tr("Finish signing in")) }
            }
            if (status.isNotBlank()) Text(status, color = Color(0xFFFF8A80), fontSize = 13.sp)
        }
    }
}
