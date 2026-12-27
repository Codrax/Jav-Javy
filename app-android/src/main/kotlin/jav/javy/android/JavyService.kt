package jav.javy.android

import jav.javy.tr
import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import jav.brain.android.BrainHolder
import jav.dcm.android.DcmHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import jav.va.android.EngineHolder as VaHolder
import jav.vpu.android.EngineHolder as VpuHolder

/**
 * Runs every bundled module: voice activation (mic), the VPU, the brain and device control. One foreground service,
 * one notification, which is also the "Jav is listening" sign (with an on / off action).
 */
class JavyService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        DcmHolder.extraCapabilities = { listOf(jav.javy.VoiceCapability()) }   // before anything makes the device control engine
        AssistActivity.hideForScreenshots()
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val types = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or (if (mic) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0)
        ServiceCompat.startForeground(this, ID, notification(this), types)
        running = true
        VpuHolder.start(this)
        // An unknown / changed proxy certificate: refused, and the owner asked (a big warning in Javy + a notification).
        BrainHolder.askTrust = jav.javy.ProxyTrust::ask
        jav.javy.ProxyTrust.onPrompt = { p -> certNotification(this, p.pinned.isNotEmpty()) }
        jav.output.android.OutputHolder.start(this)   // the voice first: the brain connects to it
        BrainHolder.localDevice = { DcmHolder.engine(applicationContext) }   // offline: this phone as a device
        BrainHolder.lastInput = { LastTouch.at(applicationContext) }   // the wake referee prefers the device in use
        BrainHolder.recapNotify = { t, x -> recapNotification(applicationContext, t, x) }   // back after a while: one summary notification
        BrainHolder.start(this)
        if (mic) VaHolder.start(this)
        DcmHolder.onAction = { refresh(it) }
        DcmHolder.engine(applicationContext).confirm = jav.javy.ActionConfirm::ask   // "ask" actions: a popup in Javy (before linking)
        DcmHolder.startLinked(this)
        jav.javy.ActionConfirm.onPrompt = { r -> confirmNotification(this, r.text.lines().first()) }
        jav.javy.ActionConfirm.onDone = { getSystemService(NotificationManager::class.java).cancel(7792) }
        val javy = JavyRuntime.get(this)
        scope.launch { javy.settings.collect { refresh(this@JavyService) } }
        scope.launch { javy.quietUntil.collect { refresh(this@JavyService) } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> JavyRuntime.get(this).toggleListening()
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_STOP_RECORDING -> runCatching { JavyRuntime.get(this).voiceNotes.stop() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        VaHolder.stop()
        VpuHolder.stop()
        BrainHolder.stop()
        DcmHolder.stopLinked(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val ID = 7700
        private const val CHANNEL = "javy"
        const val ACTION_TOGGLE = "jav.javy.TOGGLE"
        const val ACTION_STOP = "jav.javy.STOP"
        const val ACTION_STOP_RECORDING = "jav.javy.STOP_RECORDING"
        @Volatile var running = false
            private set

        fun start(ctx: Context) = ContextCompat.startForegroundService(ctx, Intent(ctx, JavyService::class.java))

        fun refresh(ctx: Context) {
            if (running) ctx.getSystemService(NotificationManager::class.java).notify(ID, notification(ctx))
        }

        private const val ALERTS = "javy-alerts"

        /** "Check the proxy's certificate": opens Javy, where the warning is waiting. */
        /** An "ask" action: tap opens Javy, where the popup waits (Javy's overlay shows it too). */
        fun confirmNotification(ctx: Context, what: String) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(ALERTS) == null)
                nm.createNotificationChannel(NotificationChannel(ALERTS, tr("Javy warnings"), NotificationManager.IMPORTANCE_HIGH))
            val open = android.app.PendingIntent.getActivity(ctx, 4, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            nm.notify(7792, NotificationCompat.Builder(ctx, ALERTS)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(tr("Jav is waiting for your OK"))
                .setContentText(tr(what) + " " + tr("Tap to review."))
                .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).setContentIntent(open).build())
        }

        /** What came in while the owner was away (owner: "on the phone let's do it in a summary notification"). Tap = Javy. */
        fun recapNotification(ctx: Context, title: String, text: String) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(RECAP) == null)
                nm.createNotificationChannel(NotificationChannel(RECAP, tr("While you were away"), NotificationManager.IMPORTANCE_DEFAULT))
            val open = android.app.PendingIntent.getActivity(ctx, 5, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            nm.notify(7793, NotificationCompat.Builder(ctx, RECAP)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle(title).setContentText(text.lineSequence().firstOrNull().orEmpty())
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true).setContentIntent(open).build())
        }
        private const val RECAP = "javy-recap"

        fun certNotification(ctx: Context, changed: Boolean) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(ALERTS) == null)
                nm.createNotificationChannel(NotificationChannel(ALERTS, tr("Javy warnings"), NotificationManager.IMPORTANCE_HIGH))
            val open = android.app.PendingIntent.getActivity(ctx, 3, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT)
            nm.notify(7791, NotificationCompat.Builder(ctx, ALERTS)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentTitle(if (changed) tr("The proxy's certificate changed") else tr("Unrecognized proxy certificate"))
                .setContentText(tr("Javy isn't talking to the proxy until you check it. Tap to review."))
                .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).setContentIntent(open).build())
        }

        private fun notification(ctx: Context): Notification {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            // Its own category (owner): tr("Foreground running notification"), apart from the warnings, so it can be hidden
            // on its own. Creating it again only renames an existing one (users' choices for it stay).
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Foreground running notification", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false); description = tr("Shown while Jav runs in the background (Android needs it)")
            })
            val quiet = JavyRuntime.get(ctx).quietUntil.value
            val listening = JavyRuntime.get(ctx).settings.value.listening && quiet == 0L
            val last = DcmHolder.engine(ctx).actions.value.firstOrNull()
            val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val toggle = PendingIntent.getService(ctx, 1, Intent(ctx, JavyService::class.java).setAction(ACTION_TOGGLE), PendingIntent.FLAG_IMMUTABLE)
            val b = NotificationCompat.Builder(ctx, CHANNEL)
            // "Be quiet for 2 minutes": a countdown in the notification.
            if (quiet > 0) b.setWhen(quiet).setShowWhen(true).setUsesChronometer(true).setChronometerCountDown(true)
            return b
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle(if (quiet > 0) tr("Jav is quiet for a while") else if (listening) tr("Jav is listening") else tr("Jav isn't listening"))
                .setContentText(last?.let { tr("Last done here: {0}", it.action) + if (it.ok) "" else tr(" (failed)") } ?: tr("Say my name or open the app"))
                .setOngoing(true).setSilent(true).setContentIntent(open)
                .addAction(0, if (quiet > 0) tr("Listen now") else if (listening) tr("Stop listening") else tr("Listen"), toggle)
                .build()
        }
    }
}
