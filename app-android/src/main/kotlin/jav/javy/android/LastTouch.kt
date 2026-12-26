package jav.javy.android

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager

/**
 * When the owner last touched this phone (owner: when several Javs hear the wake word, the device with the latest input
 * wins). Apps can't see touches: with Shizuku, the power service's lastUserActivityTime (touches, keys); without it,
 * a screen that's on and unlocked counts as used about 20 s ago.
 */
object LastTouch {
    private val AGO = Regex("""lastUserActivityTime=\d+ \((\d+) ms ago\)""")

    suspend fun at(ctx: Context): Long? {
        val now = System.currentTimeMillis()
        if (jav.dcm.android.ShizukuShell.ready()) {
            runCatching { jav.dcm.android.shizuku("dumpsys power", 3_000).text }.getOrNull()
                ?.let { AGO.find(it)?.groupValues?.get(1)?.toLongOrNull() }?.let { return now - it }
        }
        val power = ctx.getSystemService(PowerManager::class.java)
        val locked = ctx.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        return if (power.isInteractive && !locked) now - 20_000 else null
    }
}
