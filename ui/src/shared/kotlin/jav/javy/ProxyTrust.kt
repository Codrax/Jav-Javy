package jav.javy

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A proxy certificate Javy hasn't seen ([pinned] empty) or one that changed ([pinned] = the trusted one). */
data class CertPrompt(val seen: String, val pinned: String)

/**
 * The owner's OK for the proxy's certificate (owner's call): the brain refuses an unknown or changed certificate
 * (CapClient.askTrust) and Javy shows a large warning; trusting it pins the fingerprint. One per process: the brain
 * can start before the UI exists.
 */
object ProxyTrust {
    private val _prompt = MutableStateFlow<CertPrompt?>(null)
    val prompt: StateFlow<CertPrompt?> = _prompt.asStateFlow()
    private val declined = mutableSetOf<String>()
    /** Called when a prompt appears (the phone posts a notification when Javy isn't on screen). */
    @Volatile var onPrompt: (CertPrompt) -> Unit = {}

    /** CapClient's askTrust: every refused connection lands here; the owner is asked once per certificate. */
    fun ask(seen: String, pinned: String) {
        synchronized(this) {
            if (seen in declined || _prompt.value?.seen == seen) return
            _prompt.value = CertPrompt(seen, pinned)
        }
        runCatching { onPrompt(CertPrompt(seen, pinned)) }
    }

    fun trust(javy: Javy, p: CertPrompt) {
        _prompt.value = null
        javy.brain.value?.config?.let { javy.saveBrain(it.copy(capFingerprint = p.seen), restart = true) }
    }

    /** Not trusted: Javy stays off the proxy until restarted or the fingerprint is pinned in Settings. */
    fun reject(p: CertPrompt) {
        synchronized(this) { declined += p.seen; _prompt.value = null }
    }
}
