package app.koma.launcher.data

import android.os.Handler
import android.os.Looper
import java.lang.ref.WeakReference

/** Something on screen that keeps its own copy of data that notifications and alarms can change. */
interface Syncable {
    fun syncFromBackground()
}

/**
 * Notification buttons, alarms and timers change things while Koma's windows are open, and each window (the home screen, the Clock
 * app, ...) holds its own copy. [changed] makes every open window read the latest, so nothing shows a stale state.
 */
object Sync {
    private val owners = ArrayList<WeakReference<Syncable>>()
    private val main = Handler(Looper.getMainLooper())

    fun add(owner: Syncable) {
        synchronized(owners) { owners.add(WeakReference(owner)) }
    }

    fun changed() {
        main.post {
            Pref.reloadAll()
            ClockModel.refreshAll()
            val open = synchronized(owners) { owners.removeAll { it.get() == null }; owners.toList() }
            open.forEach { try { it.get()?.syncFromBackground() } catch (e: Exception) { } }
        }
    }
}
