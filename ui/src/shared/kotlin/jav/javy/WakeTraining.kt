package jav.javy

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jav.va.VaConfig
import jav.va.WakeCalibration
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** How the owner says each wake word (the jamey model is the one that hears "Jay"). */
internal fun wakeWordName(label: String) = when (label) {
    "jav" -> "Jav"; "youdevice" -> "You Device"; "jamey" -> "Jay"; "janette" -> "Janette"
    else -> label.replaceFirstChar { it.uppercase() }
}

/** Ten ways of saying it (owner: "you have to say like 10 phrases"): how (small, translated) and what (big, as Jav hears it). */
private val PROMPTS = listOf(
    "The way you normally would" to "{0}",
    "A little quieter" to "{0}",
    "Normally" to "Hey {0}",
    "With a request after it" to "{0}, what time is it?",
    "From arm's length" to "{0}",
    "Quickly" to "{0}",
    "Slowly" to "{0}",
    "Turned away from the microphone" to "{0}",
    "A little louder" to "{0}",
    "One last time, normally" to "{0}",
)

/**
 * Wake word training (owner: "a wizard in which you train it to hear the wake word on your voice, like in bixby"): the word is
 * said 10 ways while waking is paused; each try's highest score is kept and [WakeCalibration] turns them into that word's own
 * threshold (`VaConfig.trainedThresholds`), saved only on Save.
 */
@Composable
internal fun WakeTrainingScreen(javy: Javy, onBack: () -> Unit) = Screen("Train the wake word", onBack) {
    val engine by javy.va.collectAsState()
    val e = engine ?: run { Text(tr("Voice activation isn't running."), color = Color.White); return@Screen }
    val snap by e.snapshot.collectAsState()
    val va by e.config.collectAsState()
    val labels = snap.wakeLabels.filter { va.wakeWordOn(it) }.ifEmpty { snap.wakeLabels }
    var label by remember { mutableStateOf(labels.firstOrNull { it == "jamey" } ?: labels.firstOrNull() ?: "jav") }
    var running by remember { mutableStateOf(false) }
    var index by remember { mutableIntStateOf(0) }
    val peaks = remember { mutableStateListOf<Float>() }
    var live by remember { mutableFloatStateOf(0f) }
    var listening by remember { mutableStateOf(false) }
    // The config before training (waking paused meanwhile); put back when leaving unless Save already did.
    var original by remember { mutableStateOf<VaConfig?>(null) }
    DisposableEffect(Unit) { onDispose { original?.let { e.updateConfig(it) } } }
    fun pause() { if (original == null) { val o = e.config.value; original = o; e.updateConfig(o.copy(disabledWakeWords = o.disabledWakeWords + snap.wakeLabels, enabledWakeWords = emptySet())) } }
    fun resume() { original?.let { e.updateConfig(it) }; original = null }
    val before = (original ?: va).thresholdFor(label)
    val name = wakeWordName(label)

    if (!snap.running) {
        Section("Wake word") { Text(tr("Turn listening on first (the pill on the home screen, the tile or the tray)."), color = Color.White, fontSize = 15.sp) }
        return@Screen
    }

    Section("How it works") {
        Text(tr("Say the wake word 10 times, in different ways. Jav keeps how clearly it heard each one and sets its own line for your voice and this microphone. Waking is paused meanwhile."),
            color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp, lineHeight = 19.sp)
        if (!running && peaks.isEmpty()) {
            Choice(labels.map { it to wakeWordName(it) }, label) { label = it }
            val trained = (original ?: va).trainedThresholds[label]
            Text(if (trained != null) tr("Trained: {0} (built in: {1})", trained.fmt(), VaConfig().thresholdFor(label).fmt()) else tr("Not trained yet: {0}", before.fmt()),
                color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button({ peaks.clear(); index = 0; pause(); running = true }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6E56CF))) { Text(tr("Start")) }
                if (trained != null) OutlinedButton({
                    val c = e.config.value.copy(trainedThresholds = e.config.value.trainedThresholds - label); e.updateConfig(c); javy.platform.saveVa(c)
                }) { Text(tr("Forget the training"), color = Color.White) }
            }
        }
    }

    if (running) {
        // One try: wait a moment (the last words' tail), then until they spoke and went quiet, at most 7 s; the peak counts.
        // A weak try (barely heard, or far under the others) is said again, up to twice; the best of them counts (owner:
        // "training still leaves a few failures, make it better").
        var again by remember { mutableStateOf(0) }
        var best by remember { mutableStateOf(0f) }
        LaunchedEffect(index, again) {
            live = 0f; listening = false
            delay(600)
            listening = true
            var peak = 0f; var spoke = false; var lastSpeech = 0L
            withTimeoutOrNull(7_000) {
                e.snapshot.first { s ->
                    val v = s.wakeScores[label] ?: 0f
                    live = v; if (v > peak) peak = v
                    if (s.vadProb >= 0.5f) { spoke = true; lastSpeech = s.now }
                    spoke && s.now - lastSpeech > 900
                }
            }
            listening = false
            best = maxOf(best, peak)
            if (again < 2 && WakeCalibration.weak(best, peaks.toList())) { again++; return@LaunchedEffect }
            peaks += best; best = 0f; again = 0
            if (index + 1 >= PROMPTS.size) { running = false; resume() } else index++
        }
        Section("Try {0} of {1}".let { tr(it, index + 1, PROMPTS.size) }) {
            // How to say it (small) above what to say (big, bold; owner: "so it's a bit clearer").
            val (how, what) = PROMPTS[index]
            Text(tr(how), color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp)
            Text("\u201C" + what.replace("{0}", name) + "\u201D", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold, lineHeight = 40.sp)
            if (again > 0) Text(tr("Didn't quite catch that: say it once more"), color = Color(0xFFFFB74D), fontSize = 14.sp)
            Text(tr(if (listening) "Listening…" else "Get ready…"), color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp)
            LinearProgressIndicator(progress = { live.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = if (live >= before) Color(0xFF4CAF50) else Color(0xFF6E56CF), trackColor = Color.White.copy(alpha = 0.1f))
            Tries(peaks, PROMPTS.size, before)
            TextButton({ running = false; peaks.clear(); resume() }) { Text(tr("Cancel")) }
        }
    }

    if (!running && peaks.size == PROMPTS.size) {
        val r = remember(peaks.toList(), before) { WakeCalibration.result(peaks.toList(), before) }
        Section("Result") {
            Tries(peaks, PROMPTS.size, r?.threshold ?: before)
            if (r == null) Text(tr("Jav barely heard \"{0}\" ({1} of {2}). Move closer to the microphone or check Settings → Voice → Microphone, then try again.",
                name, peaks.count { it >= WakeCalibration.HEARD }, peaks.size), color = Color.White, fontSize = 15.sp, lineHeight = 20.sp)
            else {
                Text(tr("With your own line ({0}) Jav would have woken {1} of {2} times; before ({3}) {4} of {2}.", r.threshold.fmt(), r.wouldWake, r.total, before.fmt(), r.wouldWakeBefore),
                    color = Color.White, fontSize = 15.sp, lineHeight = 20.sp)
                if (r.threshold <= WakeCalibration.FLOOR) Text(tr("That's as low as it goes: lower would wake it on other talk. Saying it a bit clearer or closer helps."),
                    color = Color.White.copy(alpha = 0.6f), fontSize = 13.sp, lineHeight = 17.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (r != null) Button({
                    val c = e.config.value.copy(trainedThresholds = e.config.value.trainedThresholds + (label to r.threshold))
                    e.updateConfig(c); javy.platform.saveVa(c); peaks.clear(); onBack()
                }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF6E56CF))) { Text(tr("Save")) }
                OutlinedButton({ peaks.clear(); index = 0; pause(); running = true }) { Text(tr("Try again"), color = Color.White) }
            }
        }
    }
}

/** A dot per try: green = it would wake at [line], amber = heard but under it, grey = not heard (or still to come). */
@Composable
private fun Tries(peaks: List<Float>, total: Int, line: Float) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        for (i in 0 until total) {
            val p = peaks.getOrNull(i)
            val c = when {
                p == null -> Color.White.copy(alpha = 0.12f)
                p >= line -> Color(0xFF4CAF50)
                p >= WakeCalibration.HEARD -> Color(0xFFFFB300)
                else -> Color.White.copy(alpha = 0.35f)
            }
            Box(Modifier.size(14.dp).clip(CircleShape).background(c))
        }
    }
}

private fun Float.fmt() = ((this * 100).toInt()).let { "0.${it.toString().padStart(2, '0')}" }.let { if (this >= 1f) "1.00" else it }
