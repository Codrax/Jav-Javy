package jav.javy.android

import jav.javy.tr
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile: Jav listening on / off (the same switch as the app's and the notification's). */
class ListenTileService : TileService() {
    override fun onStartListening() { update() }

    override fun onClick() {
        val javy = JavyRuntime.get(this)
        val quiet = javy.quietUntil.value != 0L
        val on = quiet || !javy.settings.value.listening
        javy.toggleListening()
        update()
        // Nothing running yet (the app was closed): open it, which starts Jav.
        if (on && !JavyService.running) {
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
            else @Suppress("DEPRECATION") startActivityAndCollapse(i)
        }
    }

    private fun update() {
        val t = qsTile ?: return
        val on = JavyRuntime.get(this).settings.value.listening
        t.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Jav"
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (on) tr("Listening") else tr("Not listening")
        t.updateTile()
    }
}
