package app.koma.launcher

import android.app.ActivityManager
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import app.koma.launcher.data.CallCenter
import app.koma.launcher.data.callState
import app.koma.launcher.ui.CallLayer
import app.koma.launcher.ui.HomeScreen
import app.koma.launcher.ui.HomeState
import app.koma.launcher.ui.Visibility
import app.koma.launcher.ui.komaApps

/**
 * A Koma app (Clock, Notes, Reminders, Calculator) in a window of its own, with its own entry in the phone's recent
 * apps. Which one is in the [EXTRA_APP] extra, named as in the list of Koma apps. Going home or back from the app's
 * first page closes the window and returns to wherever you were.
 *
 * The window keeps its own copy of the app's data, read again each time it comes back on screen, because notes,
 * reminders and alarms are saved in files that every window shares.
 */
class KomaAppActivity : ComponentActivity() {
    private lateinit var state: HomeState
    private var started = false

    /** True when this window was opened only to show a call, so it goes away with the call instead of staying as the Phone app. */
    private var forCall by androidx.compose.runtime.mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        state = HomeState(applicationContext)
        // Opened from the phone's own launcher: the app is named by the entry used, and no extras are trusted.
        val outside = fromLauncher(intent)
        val id = if (outside) intent.component?.className?.substringAfterLast(".Koma")?.removeSuffix("Launch")?.lowercase() else intent.getStringExtra(EXTRA_APP)
        val target = komaApps(state).firstOrNull { it.id == id }
        if (target == null) {
            finish()
            return
        }
        state.standaloneExit = { finish() }
        if (Build.VERSION.SDK_INT >= 28) setTaskDescription(ActivityManager.TaskDescription.Builder().setLabel(target.name).build())
        else @Suppress("DEPRECATION") setTaskDescription(ActivityManager.TaskDescription(target.name))
        target.open()
        if (!outside) applyExtras(intent)
        if (target.id == "phone") {
            forCall = !outside && intent.getBooleanExtra(EXTRA_CALL, false)
            // A call that rings over the lock screen needs the window to be allowed there from the start.
            if (forCall && Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) }
            if (!outside) answerIfAsked(intent)
        }
        setContent {
            Box(Modifier.fillMaxSize()) {
                // A window opened only for a call shows nothing of the Phone app behind the call screen, so nothing flashes when the call goes.
                if (!forCall) HomeScreen(state, 0, false)
                // The call screen is part of the Phone app: a layer over it while a call is up and just after it ends.
                if (target.id == "phone") CallLayer(this@KomaAppActivity, state.palette) { leaving ->
                    if (forCall && !leaving) finishAndRemoveTask()
                    else {
                        // The window stays over the lock screen only while a call needs it.
                        forCall = false
                        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(false); setTurnScreenOn(false) }
                    }
                }
            }
        }
    }

    private fun fromLauncher(i: Intent) = i.component?.className?.endsWith("Launch") == true

    private fun answerIfAsked(i: Intent) {
        if (i.getBooleanExtra(EXTRA_ANSWER, false)) {
            CallCenter.calls.firstOrNull { it.callState == android.telecom.Call.STATE_RINGING }?.let { CallCenter.answer(it) }
            i.removeExtra(EXTRA_ANSWER)
        }
    }

    /** A tile can ask for a particular clock tab, note or timer length when it opens the window. */
    private fun applyExtras(i: Intent) {
        if (i.hasExtra(EXTRA_TAB)) state.clockTab = i.getIntExtra(EXTRA_TAB, 0)
        if (i.hasExtra(EXTRA_FOCUS)) state.focusTabReq = i.getIntExtra(EXTRA_FOCUS, 0)
        i.getStringExtra(EXTRA_TASK)?.let { state.taskEditId = it }
        if (i.hasExtra(EXTRA_TIMER)) state.timerSec = i.getIntExtra(EXTRA_TIMER, 0)
        i.getStringExtra(EXTRA_NOTE)?.let { state.noteOpenId = it }
        i.getStringExtra(EXTRA_PAGE)?.let { state.settingsPage = it }
        if (i.hasExtra(EXTRA_PTAB) || i.hasExtra(EXTRA_DIAL)) state.phoneRequest = app.koma.launcher.ui.PhoneRequest(i.getStringExtra(EXTRA_PTAB) ?: "keypad", i.getStringExtra(EXTRA_DIAL), i.getBooleanExtra(EXTRA_ASK, false), i.getLongExtra(EXTRA_THREAD, -1L), i.getStringExtra(EXTRA_BODY))
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (fromLauncher(intent)) return
        setIntent(intent)
        answerIfAsked(intent)
        if (intent.hasExtra(EXTRA_TAB) || intent.hasExtra(EXTRA_TASK) || intent.hasExtra(EXTRA_NOTE) || intent.hasExtra(EXTRA_PAGE) || intent.hasExtra(EXTRA_PTAB) || intent.hasExtra(EXTRA_DIAL)) {
            komaApps(state).firstOrNull { it.id == intent.getStringExtra(EXTRA_APP) }?.open?.invoke()
            applyExtras(intent)
        }
    }

    // The phone switched between light and dark. The manifest keeps the window open for this, so it has to follow by itself.
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        state.systemChanged(newConfig.uiMode)
    }

    override fun onStart() {
        super.onStart()
        // It may have changed while this window was in the background.
        state.systemChanged(resources.configuration.uiMode)
        Visibility.enter()
        if (started) state.reloadData()
        started = true
        state.permissionsChanged()
    }

    override fun onStop() {
        Visibility.leave()
        super.onStop()
    }

    companion object {
        const val EXTRA_APP = "koma_app"
        const val EXTRA_TAB = "koma_tab"
        /** Which page of Focus to show: 0 session, 1 bags, 2 routines, 3 stats. */
        const val EXTRA_FOCUS = "koma_focus_tab"
        /** Open this reminder in the editor. */
        const val EXTRA_TASK = "koma_task"
        const val EXTRA_NOTE = "koma_note"
        const val EXTRA_TIMER = "koma_timer"
        const val EXTRA_PAGE = "koma_page"
        const val EXTRA_PTAB = "koma_phone_tab"
        const val EXTRA_DIAL = "koma_dial"
        const val EXTRA_ASK = "koma_ask_sim"
        /** Open this conversation in the Messages tab of the Phone app. */
        const val EXTRA_THREAD = "koma_thread"
        /** Text to put in the message box of a new message. */
        const val EXTRA_BODY = "koma_body"
        /** The window is opened to show a call, over the lock screen if need be. */
        const val EXTRA_CALL = "koma_call"
        /** Answer the ringing call as the window opens. */
        const val EXTRA_ANSWER = "koma_answer"
    }
}
