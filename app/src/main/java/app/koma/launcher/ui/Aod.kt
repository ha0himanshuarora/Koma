package app.koma.launcher.ui

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

internal tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/**
 * Always-on display for the dim Focus and Bedtime pages. When the screen is switched off while one of them is open, the screen
 * wakes by itself, shows that dim page at the lowest brightness for [SHOW_MS], then lets go so it goes off as normal.
 * Off by default (Clock settings), because it uses the display while the phone looks asleep.
 */
internal object Aod {
    const val SHOW_MS = 10_000L

    /** When the screen was last woken by this (epoch ms). The dim pages treat any touch before it as "nobody is looking". */
    var wokeAt by mutableLongStateOf(0L)
        private set

    @Volatile private var showing = false
    private val handler = Handler(Looper.getMainLooper())

    /** A touch ends the show, so the next time the screen goes off it can start again. */
    fun touched() {
        showing = false
    }

    @Suppress("DEPRECATION")
    internal fun wake(act: Activity) {
        if (showing) {
            // This switch-off is the display timing out after the show, not a button press: let it go.
            showing = false
            return
        }
        showing = true
        wokeAt = System.currentTimeMillis()
        handler.postDelayed({
            try {
                act.setShowWhenLocked(true)
                act.setTurnScreenOn(true)
                val lp = act.window.attributes
                lp.screenBrightness = 0.01f
                act.window.attributes = lp
                val pm = act.getSystemService(PowerManager::class.java)
                pm.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "koma:aod").acquire(SHOW_MS)
            } catch (e: Exception) {
                showing = false
            }
        }, 300L)
        // Once the show is over the page must not stay reachable over the lock screen.
        handler.postDelayed({
            try {
                act.setShowWhenLocked(false)
                act.setTurnScreenOn(false)
            } catch (e: Exception) {
            }
        }, 300L + SHOW_MS + 1000L)
    }
}

/** Arms the always-on display for as long as this is in the composition and [enabled] is true. */
@Composable
internal fun AodEffect(enabled: Boolean) {
    val ctx = LocalContext.current
    DisposableEffect(enabled) {
        val act = ctx.activity()
        if (!enabled || act == null) return@DisposableEffect onDispose { }
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                Aod.wake(act)
            }
        }
        val old = act.window.attributes.screenBrightness
        act.registerReceiver(r, IntentFilter(Intent.ACTION_SCREEN_OFF))
        onDispose {
            try {
                act.unregisterReceiver(r)
            } catch (e: Exception) {
            }
            Aod.touched()
            try {
                act.setShowWhenLocked(false)
                act.setTurnScreenOn(false)
                val lp = act.window.attributes
                lp.screenBrightness = old
                act.window.attributes = lp
            } catch (e: Exception) {
            }
        }
    }
}
