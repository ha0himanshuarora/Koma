package app.koma.launcher.data

import android.app.PendingIntent
import android.content.Context
import app.koma.launcher.KomaAppActivity
import app.koma.launcher.ui.komaAppIntent

/** Where a tap on a notification goes: the page of the Koma app it came from. */
internal object Dest {
    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    /** The Clock app on [tab] (0 alarms, 1 world, 2 stopwatch, 3 timer, 4 focus, 5 sleep); [focusTab] picks the page inside Focus (0 session, 1 bags, 2 routines, 3 stats). */
    fun clock(ctx: Context, tab: Int, focusTab: Int = -1): PendingIntent {
        val i = komaAppIntent(ctx, "clock").putExtra(KomaAppActivity.EXTRA_TAB, tab)
        if (focusTab >= 0) i.putExtra(KomaAppActivity.EXTRA_FOCUS, focusTab)
        return PendingIntent.getActivity(ctx, 8100 + tab * 10 + focusTab + 1, i, FLAGS)
    }

    /** Reminders, with the task [id] open. */
    fun task(ctx: Context, id: String): PendingIntent =
        PendingIntent.getActivity(ctx, 8200 + Math.abs(id.hashCode() % 500), komaAppIntent(ctx, "reminders").putExtra(KomaAppActivity.EXTRA_TASK, id), FLAGS)
}
