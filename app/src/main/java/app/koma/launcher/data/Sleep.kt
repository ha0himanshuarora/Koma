package app.koma.launcher.data

import app.koma.launcher.KomaAppActivity
import app.koma.launcher.R
import app.koma.launcher.ui.komaAppIntent

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Bedtime: when to go to sleep and wake up, a reminder before bedtime, a wake-up alarm that lives in the Alarms tab,
 * sleep sounds (see [Ambient]) and a bedtime mode that dims the phone, keeps it on and can silence it.
 * Everything is kept in the same preferences file as the rest of the clock.
 */
object Sleep {
    const val ACTION_PRE = "app.koma.launcher.SLEEP_PRE"
    const val ACTION_END = "app.koma.launcher.SLEEP_END"
    const val ACTION_START = "app.koma.launcher.SLEEP_START"
    const val ACTION_SKIP = "app.koma.launcher.SLEEP_SKIP"
    /** The id of the wake-up alarm in the Alarms tab. */
    const val ALARM_ID = "sleep_wake"
    private const val CH = "koma_bedtime"
    private const val PRE_CODE = 7610
    private const val OPEN_CODE = 7611
    private const val NOTE_ID = 7612
    private const val STARTED_ID = 7616
    private const val END_CODE = 7613
    private const val START_CODE = 7614
    private const val SKIP_CODE = 7615

    private fun sp(ctx: Context) = ctx.getSharedPreferences("koma", Context.MODE_PRIVATE)

    // ---- settings (compose state, loaded once) ----
    /** Minutes after midnight. */
    var bed by mutableIntStateOf(23 * 60)
    var wake by mutableIntStateOf(7 * 60)
    /** Wake-up days, Monday = 1 ... Sunday = 64. */
    var days by mutableIntStateOf(127)
    var on by mutableStateOf(false)
    /** Minutes of warning before bedtime, 0 for none. */
    var lead by mutableIntStateOf(30)
    var wakeAlarm by mutableStateOf(true)

    /** The bedtime (epoch ms) that was skipped for one night, or 0. The schedule stays on and carries on the next day. */
    var skipBed by mutableLongStateOf(0L)

    /** What the wake-up alarm is called, shown when it rings. */
    var label by mutableStateOf("Wake up")
    var dnd by mutableStateOf(false)
    /** The sound the page starts with (an [Ambient] number). */
    var sound by mutableIntStateOf(4)
    /** Minutes until the sound fades out; -1 means until the wake-up time, 0 never. */
    var timer by mutableIntStateOf(30)

    /** 0 nothing, 1 choosing the bedtime, 2 choosing the wake-up time. */
    var editing by mutableIntStateOf(0)

    // ---- bedtime mode ----
    var bedtimeOn by mutableStateOf(false)
        private set
    var bedtimeStart by mutableLongStateOf(0L)
        private set
    var bedtimeWakeAt by mutableLongStateOf(0L)
        private set
    private var loaded = false
    private var app: Context? = null

    fun init(ctx: Context) {
        if (loaded) return
        loaded = true
        app = ctx.applicationContext
        val p = sp(ctx)
        bed = p.getInt("sleep_bed", 23 * 60)
        wake = p.getInt("sleep_wake", 7 * 60)
        days = p.getInt("sleep_days", 127)
        on = p.getBoolean("sleep_on", false)
        lead = p.getInt("sleep_lead", 30)
        wakeAlarm = p.getBoolean("sleep_alarm", true)
        label = p.getString("sleep_label", "Wake up") ?: "Wake up"
        dnd = p.getBoolean("sleep_dnd", false)
        skipBed = p.getLong("sleep_skip", 0L)
        sound = p.getInt("sleep_sound", 4)
        timer = p.getInt("sleep_timer", 30)
        bedtimeStart = p.getLong("sleep_mode_start", 0L)
        bedtimeWakeAt = p.getLong("sleep_mode_wake", 0L)
        bedtimeOn = bedtimeStart > 0L && bedtimeWakeAt > System.currentTimeMillis()
        // Bedtime mode was left open and the wake-up time has passed since: close it now, so the phone's sound settings come back.
        if (bedtimeStart > 0L && !bedtimeOn) {
            bedtimeOn = true
            endBedtime(ctx, bedtimeWakeAt)
        }
    }

    private fun endIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, END_CODE, Intent(ctx, AlarmReceiver::class.java).setAction(ACTION_END),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** The wake-up time has passed: if bedtime mode is still open, close it. */
    fun expire(ctx: Context) {
        init(ctx)
        if (bedtimeOn) endBedtime(ctx, bedtimeWakeAt)
    }

    /** Saves without needing a context, for the places (the tile, the sound buttons) that change one thing. */
    fun save() {
        app?.let { save(it) }
    }

    /**
     * The wake-up alarm lives in the Alarms tab too, and can be changed there: a new time, other days, switched off or
     * deleted. This follows those changes, so the Sleep tab and the tile always show what the alarm will really do.
     * Returns true when something changed.
     */
    fun followAlarm(ctx: Context, alarms: List<Alarm>): Boolean {
        init(ctx)
        if (!on) return false
        val a = alarms.firstOrNull { it.id == ALARM_ID }
        var changed = false
        if (a == null) {
            if (wakeAlarm) {
                wakeAlarm = false
                changed = true
            }
        } else {
            val min = a.hour * 60 + a.minute
            if (min != wake) {
                wake = min
                changed = true
            }
            if (a.days != 0 && a.days != days) {
                days = a.days
                changed = true
            }
            if (a.label.isNotBlank() && a.label != label) {
                label = a.label
                changed = true
            }
            if (a.on != wakeAlarm) {
                wakeAlarm = a.on
                changed = true
            }
        }
        if (changed) {
            save(ctx)
            schedule(ctx)
        }
        return changed
    }

    fun save(ctx: Context) {
        sp(ctx).edit()
            .putInt("sleep_bed", bed).putInt("sleep_wake", wake).putInt("sleep_days", days).putBoolean("sleep_on", on)
            .putInt("sleep_lead", lead).putBoolean("sleep_alarm", wakeAlarm).putString("sleep_label", label).putBoolean("sleep_dnd", dnd).putLong("sleep_skip", skipBed)
            .putInt("sleep_sound", sound).putInt("sleep_timer", timer)
            .apply()
    }

    /** Minutes between going to bed and waking up. */
    fun sleepMinutes(): Int = ((wake - bed + 1440) % 1440).let { if (it == 0) 1440 else it }

    /** The wake-up moments in the next eight days on the chosen days, soonest first. */
    private fun wakeTimes(from: ZonedDateTime): List<ZonedDateTime> {
        val out = ArrayList<ZonedDateTime>()
        for (d in 0..8) {
            val day = from.toLocalDate().plusDays(d.toLong())
            if ((days and (1 shl (day.dayOfWeek.value - 1))) == 0) continue
            val at = day.atTime(wake / 60, wake % 60).atZone(from.zone)
            if (at.isAfter(from)) out += at
        }
        return out
    }

    /** The next wake-up time on a chosen day. */
    fun nextWake(from: ZonedDateTime = ZonedDateTime.now()): ZonedDateTime? = wakeTimes(from).firstOrNull()

    /** The next bedtime that has not passed yet, leaving out a night that was skipped unless [ignoreSkip]. */
    fun nextBed(from: ZonedDateTime = ZonedDateTime.now(), ignoreSkip: Boolean = false): ZonedDateTime? =
        wakeTimes(from.minusMinutes(sleepMinutes().toLong())).map { it.minusMinutes(sleepMinutes().toLong()) }
            .filter { it.isAfter(from) }.firstOrNull { ignoreSkip || it.toInstant().toEpochMilli() != skipBed }

    /** True while the coming night is skipped. */
    val skipped: Boolean get() = skipBed > System.currentTimeMillis() && nextBed(ignoreSkip = true)?.toInstant()?.toEpochMilli() == skipBed

    /** The wake-up alarm for the Alarms tab, or null when it should not exist. */
    fun alarm(): Alarm? =
        if (on && wakeAlarm && days != 0) Alarm(
            ALARM_ID, wake / 60, wake % 60, days, label.trim().ifEmpty { "Wake up" }, true,
            skip = if (skipped) skipBed + sleepMinutes() * 60_000L else 0L,
        ) else null

    // ---- the reminder and the start ----
    private fun pre(ctx: Context, bed: Long = 0L): PendingIntent = PendingIntent.getBroadcast(
        ctx, PRE_CODE, Intent(ctx, AlarmReceiver::class.java).setAction(ACTION_PRE).putExtra("bed", bed),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun start(ctx: Context, bed: Long = 0L): PendingIntent = PendingIntent.getBroadcast(
        ctx, START_CODE, Intent(ctx, AlarmReceiver::class.java).setAction(ACTION_START).putExtra("bed", bed),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Arms the reminder and the start of bedtime mode for the next bedtime, or clears them. Call after anything about the schedule changes. */
    fun schedule(ctx: Context) {
        try {
            init(ctx)
            val am = ctx.getSystemService(AlarmManager::class.java)
            am.cancel(pre(ctx))
            am.cancel(start(ctx))
            if (!on || days == 0) {
                ClockNotif.clearCountdown(ctx, NOTE_ID)
                return
            }
            val now = ZonedDateTime.now()
            val bed = nextBed(now) ?: return
            val bedMs = bed.toInstant().toEpochMilli()
            val noticeAt = bed.minusMinutes(lead.toLong())
            if (lead > 0 && noticeAt.isAfter(now.plusSeconds(2))) {
                // Not time for the notice yet. If one is showing for an older time, it goes.
                ClockNotif.clearCountdown(ctx, NOTE_ID)
                armExact(ctx, noticeAt.toInstant().toEpochMilli(), pre(ctx, bedMs))
            } else if (lead > 0) {
                // Inside the reminder window: show the notice, or bring a showing one up to date with the new times.
                // A notice that was swiped away stays away.
                val showing = try {
                    ctx.getSystemService(NotificationManager::class.java).activeNotifications.any { it.id == NOTE_ID }
                } catch (e: Exception) {
                    false
                }
                if (showing || sp(ctx).getLong("sleep_noted", 0L) != bedMs) {
                    post(ctx, bedMs)
                    sp(ctx).edit().putLong("sleep_noted", bedMs).apply()
                }
            } else {
                ClockNotif.clearCountdown(ctx, NOTE_ID)
            }
            armExact(ctx, bedMs, start(ctx, bedMs))
        } catch (e: Exception) {
            android.util.Log.e("KomaSleep", "schedule failed", e)
        }
    }

    /** Posts the "bedtime soon" notice (with Skip tonight), then arms the next one. */
    fun fire(ctx: Context, bed: Long) {
        try {
            init(ctx)
            if (on && lead > 0 && bed != skipBed) {
                post(ctx, bed)
                sp(ctx).edit().putLong("sleep_noted", bed).apply()
            }
        } catch (e: Exception) {
            android.util.Log.e("KomaSleep", "fire failed", e)
        }
    }

    /** It is bedtime: starts bedtime mode by itself (unless the night was skipped), tells the person, and arms the next night. */
    fun autoStart(ctx: Context, bed: Long) {
        try {
            init(ctx)
            if (on && !bedtimeOn && bed != skipBed) {
                ClockNotif.clearCountdown(ctx, NOTE_ID)
                startBedtime(ctx)
                postStarted(ctx)
                try {
                    ctx.startActivity(openIntent(ctx))
                } catch (e: Exception) {
                    // Android may not let a background app open itself; the notification does the same on a tap.
                }
            }
        } catch (e: Exception) {
            android.util.Log.e("KomaSleep", "start failed", e)
        }
        schedule(ctx)
    }

    /** "Skip tonight": no reminder, no bedtime mode and no wake-up alarm for this one night; the schedule stays on. */
    fun skip(ctx: Context, bed: Long) {
        init(ctx)
        skipBed = bed
        save(ctx)
        setAlarmSkip(ctx, bed + sleepMinutes() * 60_000L)
        ClockNotif.clearCountdown(ctx, NOTE_ID)
        schedule(ctx)
    }

    /** "Turn off" on the wake-up alarm's notice: skips this night's bedtime and alarm (or just the alarm if bedtime mode is already on). */
    fun skipTonight(ctx: Context) {
        init(ctx)
        if (bedtimeOn) {
            setAlarmSkip(ctx, bedtimeWakeAt)
            return
        }
        nextBed(ignoreSkip = true)?.let { skip(ctx, it.toInstant().toEpochMilli()) }
    }

    /** Takes the skip back. */
    fun unskip(ctx: Context) {
        init(ctx)
        skipBed = 0L
        save(ctx)
        setAlarmSkip(ctx, 0L)
        schedule(ctx)
    }

    private fun setAlarmSkip(ctx: Context, until: Long) {
        try {
            val list = ClockStore.alarms(ctx)
            val a = list.firstOrNull { it.id == ALARM_ID } ?: return
            val n = a.copy(skip = until)
            ClockStore.saveAlarms(ctx, list.map { if (it.id == ALARM_ID) n else it })
            AlarmCtl.schedule(ctx, n)
            ClockModel.refreshAll()
        } catch (e: Exception) {
            android.util.Log.e("KomaSleep", "skip alarm failed", e)
        }
    }

    private fun openIntent(ctx: Context) = komaAppIntent(ctx, "clock").putExtra(KomaAppActivity.EXTRA_TAB, 5)
        .putExtra("koma_app", "clock").putExtra("koma_tab", 5).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun openPending(ctx: Context) =
        PendingIntent.getActivity(ctx, OPEN_CODE, openIntent(ctx), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun channel(ctx: Context): NotificationManager {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Bedtime", NotificationManager.IMPORTANCE_HIGH))
        return nm
    }

    private fun post(ctx: Context, bed: Long) {
        channel(ctx)
        val fmt = DateTimeFormatter.ofPattern(if (TimeFmt.is24Saved(ctx)) "HH:mm" else "h:mm a", Locale.getDefault())
        val zone = ZoneId.systemDefault()
        val bedText = Instant.ofEpochMilli(bed).atZone(zone).format(fmt).uppercase()
        val wakeText = Instant.ofEpochMilli(bed + sleepMinutes() * 60_000L).atZone(zone).format(fmt).uppercase()
        val skipIntent = PendingIntent.getBroadcast(
            ctx, SKIP_CODE, Intent(ctx, AlarmReceiver::class.java).setAction(ACTION_SKIP).putExtra("bed", bed),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        ClockNotif.postCountdown(
            ctx, NOTE_ID, "Bedtime", "$bedText, wake-up $wakeText",
            bed, lead * 60_000L, openPending(ctx),
            listOf(Notification.Action.Builder(null, "Skip tonight", skipIntent).build()),
        )
    }

    private fun postStarted(ctx: Context) {
        val nm = channel(ctx)
        val n = Notification.Builder(ctx, CH)
            .setSmallIcon(R.drawable.ic_stat_clock)
            .setContentTitle("Bedtime mode is on")
            .setContentText("Tap to open. It ends at your wake-up time.")
            .setContentIntent(openPending(ctx))
            .setAutoCancel(true).setTimeoutAfter(10 * 60_000L)
            .build()
        nm.notify(STARTED_ID, n)
    }

    // ---- bedtime mode ----
    private fun canSilence(ctx: Context) = ctx.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted

    fun policyGranted(ctx: Context) = canSilence(ctx)

    /** Starts bedtime mode: remembers when, silences the phone if asked (and allowed). */
    fun startBedtime(ctx: Context) {
        init(ctx)
        val now = System.currentTimeMillis()
        bedtimeStart = now
        bedtimeWakeAt = nextWake()?.toInstant()?.toEpochMilli() ?: (now + sleepMinutes() * 60_000L)
        bedtimeOn = true
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val edit = sp(ctx).edit().putLong("sleep_mode_start", bedtimeStart).putLong("sleep_mode_wake", bedtimeWakeAt)
        if (dnd && canSilence(ctx)) {
            edit.putInt("sleep_prev_filter", nm.currentInterruptionFilter)
            try {
                nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
            } catch (e: Exception) {
            }
        }
        edit.apply()
        // One minute after the wake-up time bedtime mode closes by itself, even if the launcher is not open.
        try {
            armExact(ctx, bedtimeWakeAt + 60_000L, endIntent(ctx))
        } catch (e: Exception) {
        }
    }

    /** Ends bedtime mode: puts the phone's sound settings back, stops the sleep sound and writes the night down. */
    fun endBedtime(ctx: Context, endAt: Long = System.currentTimeMillis()) {
        init(ctx)
        if (!bedtimeOn) return
        val end = endAt
        try {
            ctx.getSystemService(AlarmManager::class.java).cancel(endIntent(ctx))
        } catch (e: Exception) {
        }
        val p = sp(ctx)
        val prev = p.getInt("sleep_prev_filter", 0)
        if (prev > 0 && canSilence(ctx)) {
            try {
                ctx.getSystemService(NotificationManager::class.java).setInterruptionFilter(prev)
            } catch (e: Exception) {
            }
        }
        p.edit().remove("sleep_prev_filter").remove("sleep_mode_start").remove("sleep_mode_wake").apply()
        if (end - bedtimeStart >= 10 * 60_000L) addNight(ctx, bedtimeStart, end)
        bedtimeOn = false
        bedtimeStart = 0L
        Ambient.stopIfOwner("sleep")
    }

    // ---- the nights ----
    /** Nights spent in bedtime mode, newest first: start and end, epoch ms. */
    fun nights(ctx: Context): List<Pair<Long, Long>> = try {
        val a = JSONArray(sp(ctx).getString("sleep_log", "[]"))
        (0 until a.length()).map { val o = a.getJSONObject(it); o.getLong("s") to o.getLong("e") }
    } catch (e: Exception) {
        emptyList()
    }

    private fun addNight(ctx: Context, start: Long, end: Long) {
        val list = (listOf(start to end) + nights(ctx)).take(30)
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("s", it.first).put("e", it.second)) }
        sp(ctx).edit().putString("sleep_log", a.toString()).apply()
    }

    /** Hours slept for each of the last [days] days, oldest first; a night counts for the day it ended on. */
    fun lastNights(ctx: Context, days: Int = 7): List<Pair<java.time.LocalDate, Float>> {
        val zone = ZoneId.systemDefault()
        val today = java.time.LocalDate.now(zone)
        val log = nights(ctx).map { Instant.ofEpochMilli(it.second).atZone(zone).toLocalDate() to (it.second - it.first) / 3_600_000f }
        return (days - 1 downTo 0).map { back ->
            val d = today.minusDays(back.toLong())
            d to log.filter { it.first == d }.sumOf { it.second.toDouble() }.toFloat()
        }
    }
}
