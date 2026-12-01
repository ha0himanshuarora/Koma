package app.koma.launcher.data

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * A heads-up before a focus routine starts. How long before is a setting ([lead], in minutes, 0 is off). One alarm is
 * kept for the next notice and moves on once it has fired.
 */
object RoutineAlerts {
    const val ACTION_PRE = "app.koma.launcher.ROUTINE_PRE"
    const val ACTION_SKIP = "app.koma.launcher.ROUTINE_SKIP"
    private const val CH = "koma_routine_soon"
    private const val PRE_CODE = 7600
    private const val SKIP_CODE = 7601
    private const val NOTE_ID = 7602

    private fun sp(ctx: Context) = ctx.getSharedPreferences("koma", Context.MODE_PRIVATE)

    /** Minutes of warning the user chose. */
    fun lead(ctx: Context) = sp(ctx).getInt("routine_lead", 15)

    private fun pre(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, PRE_CODE, Intent(ctx, AlarmReceiver::class.java).setAction(ACTION_PRE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Every start of every routine in the next eight days, soonest first. */
    private fun starts(now: Long): List<Pair<FocusPlan, Long>> {
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val out = ArrayList<Pair<FocusPlan, Long>>()
        for (p in FocusEngine.plans) {
            if (!p.enabled) continue
            if (p.kind == 0) {
                if (p.onceAt > now) out += p to p.onceAt
                continue
            }
            for (d in 0..7) {
                val day = today.plusDays(d.toLong())
                if (p.kind == 2 && (p.days and (1 shl (day.dayOfWeek.value - 1))) == 0) continue
                val at = day.atTime(p.startMin / 60, p.startMin % 60).atZone(zone).toInstant().toEpochMilli()
                if (at > now) out += p to at
            }
        }
        return out.sortedBy { it.second }
    }

    private fun key(p: FocusPlan, at: Long) = "${p.id}@$at"

    /** Arms the alarm for the next notice, or clears it. Call after a routine or the setting changes. */
    fun schedule(ctx: Context) {
        try {
            FocusEngine.init(ctx)
            val am = ctx.getSystemService(AlarmManager::class.java)
            val p = pre(ctx)
            am.cancel(p)
            val lead = lead(ctx)
            if (lead <= 0) {
                ctx.getSystemService(NotificationManager::class.java).cancel(NOTE_ID)
                return
            }
            val now = System.currentTimeMillis()
            val last = sp(ctx).getString("routine_noted", "") ?: ""
            val upcoming = starts(now)
            // The routine was turned off, moved or skipped since its notice went up: take the notice down.
            if (last.isNotEmpty() && upcoming.none { key(it.first, it.second) == last && !FocusEngine.isSkipped(it.first, it.second) }) {
                ctx.getSystemService(NotificationManager::class.java).cancel(NOTE_ID)
            }
            val next = upcoming.firstOrNull { key(it.first, it.second) != last && !FocusEngine.isSkipped(it.first, it.second) } ?: return
            if (next.second - lead * 60_000L <= now) {
                // Already inside the warning time (the routine was just made, or the phone was off): say so now.
                sp(ctx).edit().putString("routine_noted", key(next.first, next.second)).apply()
                post(ctx, next.first, next.second)
                schedule(ctx)
                return
            }
            armExact(ctx, next.second - lead * 60_000L, p)
        } catch (e: Exception) {
            android.util.Log.e("KomaRoutine", "schedule failed", e)
        }
    }

    /** Posts a sample notice, so the notification channel and permission can be checked. */
    fun test(ctx: Context) {
        try {
            val soon = FocusPlan("test", "Test routine", emptyList(), 0, 0, 0, 30, 0L, true, false)
            post(ctx, soon, System.currentTimeMillis() + maxOf(lead(ctx), 1) * 60_000L)
        } catch (e: Exception) {
            android.util.Log.e("KomaRoutine", "test failed", e)
        }
    }

    /** Posts the notice for a routine that is about to start, then arms the next one. */
    fun fire(ctx: Context) {
        try {
            FocusEngine.init(ctx)
            val now = System.currentTimeMillis()
            val lead = lead(ctx)
            if (lead > 0) {
                val last = sp(ctx).getString("routine_noted", "") ?: ""
                val due = starts(now).firstOrNull {
                    it.second - lead * 60_000L <= now + 1500L && key(it.first, it.second) != last && !FocusEngine.isSkipped(it.first, it.second)
                }
                if (due != null) {
                    sp(ctx).edit().putString("routine_noted", key(due.first, due.second)).apply()
                    post(ctx, due.first, due.second)
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("KomaRoutine", "fire failed", e)
        }
        schedule(ctx)
    }

    private fun post(ctx: Context, p: FocusPlan, at: Long) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Focus routines", NotificationManager.IMPORTANCE_DEFAULT))
        val fmt = DateTimeFormatter.ofPattern(if (TimeFmt.is24Saved(ctx)) "HH:mm" else "h:mm a", Locale.getDefault())
        val time = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(fmt).uppercase()
        val mins = ((at - System.currentTimeMillis() + 30_000L) / 60_000L).coerceAtLeast(1L)
        val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)?.let {
            PendingIntent.getActivity(ctx, 7603, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val skip = PendingIntent.getBroadcast(
            ctx, SKIP_CODE, Intent(ctx, AlarmReceiver::class.java).setAction(ACTION_SKIP).putExtra("id", p.id).putExtra("start", at),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(ctx, CH)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("${p.name} starts in $mins min")
            .setContentText("Focus begins at $time" + if (p.strict) " (strict)" else "")
            .setContentIntent(open).setAutoCancel(true)
            .setTimeoutAfter((at - System.currentTimeMillis()).coerceAtLeast(60_000L))
            .addAction(Notification.Action.Builder(null, "Skip this time", skip).build())
            .build()
        nm.notify(NOTE_ID, n)
    }

    /** "Skip this time": the routine does not start at [at], and the notice goes. */
    fun skip(ctx: Context, id: String, at: Long) {
        try {
            FocusEngine.init(ctx)
            FocusEngine.plans.firstOrNull { it.id == id }?.let { FocusEngine.skip(ctx, it, at) }
            ctx.getSystemService(NotificationManager::class.java).cancel(NOTE_ID)
        } catch (e: Exception) {
        }
        schedule(ctx)
    }
}
