package jav.javy.android

import android.app.Activity
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionService
import android.speech.SpeechRecognizer

/** Javy as the phone's assistant (Android's "digital assistant" role). */
object AssistantRole {
    const val REQUEST = 7790

    fun held(ctx: Context): Boolean = runCatching {
        val rm = ctx.getSystemService(RoleManager::class.java)
        rm.isRoleAvailable(RoleManager.ROLE_ASSISTANT) && rm.isRoleHeld(RoleManager.ROLE_ASSISTANT)
    }.getOrDefault(false)

    /** Android's own prompt where the system allows it; otherwise its "Digital assistant app" settings. */
    fun request(a: Activity) {
        val rm = a.getSystemService(RoleManager::class.java)
        val ok = runCatching { a.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_ASSISTANT), REQUEST) }.isSuccess
        if (!ok) openSettings(a)
    }

    fun openSettings(a: Activity) {
        for (action in listOf(Settings.ACTION_VOICE_INPUT_SETTINGS, Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, Settings.ACTION_SETTINGS))
            if (runCatching { a.startActivity(Intent(action)) }.isSuccess) return
    }
}

/** Only needed so Android offers Javy as the default assistant; the work happens in AssistActivity. */
class JavyInteractionService : VoiceInteractionService() {
    override fun onReady() { super.onReady(); current = this }
    override fun onShutdown() { current = null; super.onShutdown() }

    companion object {
        @Volatile private var current: JavyInteractionService? = null

        /**
         * The wake word was heard: bring up the overlay over any app. Only the default assistant may open a screen
         * from the background like this (showSession); false = Javy isn't the assistant (or not bound yet).
         */
        fun showFromWake(): Boolean = current?.let { s ->
            runCatching { s.showSession(Bundle().apply { putBoolean(AssistActivity.EXTRA_FROM_WAKE, true) }, 0) }.isSuccess
        } ?: false
    }
}

class JavySessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = JavySession(this)
}

/** Power-button hold / assist gesture: open the overlay over whatever is on screen. */
class JavySession(ctx: Context) : VoiceInteractionSession(ctx) {
    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        val fromWake = args?.getBoolean(AssistActivity.EXTRA_FROM_WAKE) == true
        // On Javy's home screen (owner): Jav listens right there, no overlay over it.
        if (Visible.home) {
            android.util.Log.d("Javy", "assist on the home screen: no overlay")
            if (!fromWake) JavyRuntime.get(context).wake()
            hide()
            return
        }
        val i = Intent(context, AssistActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(AssistActivity.EXTRA_FROM_WAKE, fromWake)
        runCatching { startAssistantActivity(i) }.onFailure { runCatching { context.startActivity(i) } }
        hide()
    }
}

/** Javy doesn't offer speech recognition to other apps (its speech stays inside Jav); a voice interaction service must name one. */
class JavyRecognitionService : RecognitionService() {
    override fun onStartListening(intent: Intent?, cb: Callback) { runCatching { cb.error(SpeechRecognizer.ERROR_CLIENT) } }
    override fun onCancel(cb: Callback) {}
    override fun onStopListening(cb: Callback) {}
}
