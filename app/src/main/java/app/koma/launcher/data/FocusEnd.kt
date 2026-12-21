package app.koma.launcher.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Ends a Focus session on time even when the screen is off and nothing of Koma is showing. */
object FocusEnd {
    private fun pending(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 7110, Intent(ctx, FocusEndReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun schedule(ctx: Context, until: Long) {
        try { armExact(ctx, until, pending(ctx)) } catch (e: Exception) { }
    }

    fun cancel(ctx: Context) {
        try { ctx.getSystemService(AlarmManager::class.java).cancel(pending(ctx)) } catch (e: Exception) { }
    }
}

class FocusEndReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent?) {
        FocusEngine.init(ctx)
        FocusEngine.tick(ctx)
        // Still running (the session was extended): the next alarm is set when the page refreshes.
        val a = FocusEngine.active()
        if (a != null) { FocusEnd.schedule(ctx, a.until); return }
        Ambient.stopIfOwner("focus")
        ClockNotif.focus(ctx, null, 0L, 0L, false)
        try {
            val v = if (android.os.Build.VERSION.SDK_INT >= 31) ctx.getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
            else @Suppress("DEPRECATION") ctx.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator
            v?.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 220, 140, 220, 140, 440), -1))
        } catch (e: Exception) { }
    }
}
