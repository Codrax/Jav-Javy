package jav.javy

import jav.dcm.ConfirmRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * "Ask" actions (owner: Disable / Ask / Enable per action; "when deleting x files/folders, open a popup asking me to
 * confirm"): device control waits here for the owner's Allow / Don't allow, one popup at a time. No answer within the
 * request's timeout counts as no (DcmEngine).
 */
object ActionConfirm {
    class Pending(val request: ConfirmRequest, internal val answer: CompletableDeferred<Boolean>)

    private val _pending = MutableStateFlow<Pending?>(null)
    val pending: StateFlow<Pending?> = _pending.asStateFlow()
    private val one = Mutex()
    /** Called when a popup appears (the phone posts a notification that opens Javy). */
    @Volatile var onPrompt: (ConfirmRequest) -> Unit = {}
    /** Called when it's answered or gone (the phone removes that notification). */
    @Volatile var onDone: () -> Unit = {}

    suspend fun ask(r: ConfirmRequest): Boolean = one.withLock {
        val p = Pending(r, CompletableDeferred())
        _pending.value = p
        runCatching { onPrompt(r) }
        try { p.answer.await() } finally {
            if (_pending.value === p) _pending.value = null
            runCatching { onDone() }
        }
    }

    fun answer(p: Pending, allow: Boolean) {
        if (_pending.value === p) _pending.value = null
        p.answer.complete(allow)
    }
}
