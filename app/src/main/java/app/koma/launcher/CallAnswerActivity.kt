package app.koma.launcher

import android.app.Activity
import android.app.KeyguardManager
import android.os.Bundle
import android.os.PowerManager
import android.telecom.Call
import android.telecom.VideoProfile
import app.koma.launcher.data.CallCenter
import app.koma.launcher.data.CallPill
import app.koma.launcher.data.CallPrefs
import app.koma.launcher.data.callState

/**
 * Where "Answer" on a call notification lands. It has no window to speak of: it answers the call and goes. With the screen on and the phone unlocked
 * the call then shows as a small pill over whatever app is open; otherwise (screen off, locked, a video call, no permission) the full call screen opens.
 */
class CallAnswerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ctx = applicationContext
        val ringing = CallCenter.calls.firstOrNull { it.callState == Call.STATE_RINGING }
        val video = ringing != null && VideoProfile.isVideo(ringing.details.videoState)
        ringing?.let { CallCenter.answer(it) }
        val inUse = getSystemService(PowerManager::class.java).isInteractive && !getSystemService(KeyguardManager::class.java).isKeyguardLocked
        val wantsPill = ringing != null && inUse && !video && CallPrefs.of(ctx).pill
        if (!(wantsPill && CallPill.show(ctx))) {
            // Wanted but not allowed: say so once, since the full screen otherwise looks like the pill does not work.
            val sp = ctx.getSharedPreferences("koma", MODE_PRIVATE)
            if (wantsPill && !CallPill.allowed(ctx) && !sp.getBoolean("pill_hint", false)) {
                sp.edit().putBoolean("pill_hint", true).apply()
                android.widget.Toast.makeText(ctx, "To get the small call pill, allow Koma to show over other apps in Phone settings", android.widget.Toast.LENGTH_LONG).show()
            }
            CallCenter.showScreen(ctx)
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
