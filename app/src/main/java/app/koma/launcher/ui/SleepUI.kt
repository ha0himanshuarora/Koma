package app.koma.launcher.ui

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.Ambient
import app.koma.launcher.data.Alarm
import app.koma.launcher.data.ClockMath
import app.koma.launcher.data.Sleep
import app.koma.launcher.data.TimeFmt
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.ZonedDateTime

private val dayLetters = listOf("M", "T", "W", "T", "F", "S", "S")

internal fun soundGlyph(kind: Int) = when (kind) {
    4 -> "s_space"; 5 -> "s_forest"; 1 -> "s_waves"; 0 -> "rain"; 6 -> "s_lotus"; 2 -> "s_noise"; 7 -> "s_fire"; 8 -> "s_night"; else -> "s_city"
}

private val timerOptions = listOf(
    "15" to "15 MINUTES", "30" to "30 MINUTES", "45" to "45 MINUTES", "60" to "1 HOUR", "120" to "2 HOURS", "-1" to "UNTIL WAKE-UP", "0" to "NEVER",
)
private val leadOptions = listOf("0" to "OFF", "15" to "15 MIN BEFORE", "30" to "30 MIN BEFORE", "45" to "45 MIN BEFORE", "60" to "1 HOUR BEFORE")


/** Saves the schedule, and keeps the wake-up alarm in the Alarms tab and the bedtime reminder in step with it. */
private fun commit(state: HomeState, ctx: Context) {
    Sleep.save(ctx)
    val a: Alarm? = Sleep.alarm()
    if (a != null) state.clock.save(a)
    else if (state.clock.alarms.any { it.id == Sleep.ALARM_ID }) state.clock.delete(Sleep.ALARM_ID)
    Sleep.schedule(ctx)
}

/** Fades the sound out after the chosen time. */
private fun applyTimer() {
    val minutes = when (Sleep.timer) {
        -1 -> Sleep.nextWake()?.let { (Duration.between(ZonedDateTime.now(), it).toMinutes() + 1).toInt() } ?: 0
        else -> Sleep.timer
    }
    Ambient.stopIn(minutes)
}

internal fun toggleSound(kind: Int) {
    if (Ambient.playing == kind) {
        Ambient.stop()
    } else {
        Sleep.sound = kind
        Sleep.save()
        Ambient.play(kind, "sleep")
        applyTimer()
    }
}

// ---- the tab -----------------------------------------------------------------------------------

@Composable
fun SleepPage(state: HomeState) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val is24 = TimeFmt.is24()
    val now by produceState(ZonedDateTime.now()) {
        while (true) {
            value = ZonedDateTime.now()
            awaitVisible()
            delay(20_000L)
        }
    }
    val minutes = Sleep.sleepMinutes()
    val nextBed = if (Sleep.on) Sleep.nextBed(now) else null
    val nights = remember(Sleep.bedtimeOn) { Sleep.lastNights(ctx) }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = LocalHeaderInset.current, bottom = LocalFooterInset.current),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "plan") {
            Column(Modifier.fillMaxWidth().clip(Big).background(cardBg()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        BasicText("BEDTIME SCHEDULE", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10), maxLines = 1)
                        BasicText(
                            if (Sleep.on) nextBed?.let { (if (Sleep.skipped) "Tonight skipped, next in " else "Bedtime in ") + ClockMath.until(now, it) } ?: "Pick a day below" else "Schedule is off",
                            style = dispStyle(pal.onGround, 22), maxLines = 1,
                        )
                    }
                    KToggle(Sleep.on) { v ->
                        Sleep.on = v
                        if (v) needNotifications(state, ctx)
                        commit(state, ctx)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TimeBlock("BEDTIME", "moon", Sleep.bed, is24, Modifier.weight(1f)) { Sleep.editing = 1 }
                    TimeBlock("WAKE UP", "sun", Sleep.wake, is24, Modifier.weight(1f)) { Sleep.editing = 2 }
                }
                BasicText("${minutes / 60}H ${minutes % 60}M OF SLEEP", style = monoStyle(pal.onGround.copy(alpha = 0.6f), 10, bold = true), maxLines = 1)
            }
        }
        item(key = "days") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in 0..6) {
                    val bit = 1 shl i
                    val lit = (Sleep.days and bit) != 0
                    Box(
                        Modifier.weight(1f).height(46.dp).clip(KomaCorner(16.dp)).background(if (lit) pal.tiles[0] else cardBg())
                            .clickable {
                                val next = Sleep.days xor bit
                                if (next != 0) {
                                    Sleep.days = next
                                    commit(state, ctx)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) { BasicText(dayLetters[i], style = monoStyle(if (lit) pal.ink else pal.onGround.copy(alpha = 0.6f), 12, bold = true)) }
                }
            }
        }
        item(key = "alarm") {
            WakeAlarmCard(state, Modifier.fillMaxWidth())
        }
        item(key = "options") {
            Group(title = "BEDTIME") {
                Dropdown(leadOptions, Sleep.lead.toString(), "Reminder") { v ->
                    Sleep.lead = v.toInt()
                    if (Sleep.lead > 0) needNotifications(state, ctx)
                    commit(state, ctx)
                }
                if (Sleep.on) {
                    SwitchRow("Skip tonight", "No reminder, bedtime mode or alarm tonight. Tomorrow carries on", Sleep.skipped) { v ->
                        if (v) Sleep.nextBed(ignoreSkip = true)?.let { Sleep.skip(ctx, it.toInstant().toEpochMilli()) } else Sleep.unskip(ctx)
                    }
                }
                SwitchRow("Do not disturb", "Only alarms get through", Sleep.dnd) { v ->
                    Sleep.dnd = v
                    if (v && !Sleep.policyGranted(ctx)) {
                        // The phone asks for this access in its own settings page.
                        try {
                            ctx.startActivity(Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (e: Exception) {
                        }
                    }
                    Sleep.save(ctx)
                }
            }
        }
        item(key = "soundsLabel") { SectionLabel("SLEEP SOUNDS") }
        items(Ambient.sleepKinds.chunked(2), key = { "sounds${it.first()}" }) { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { SoundTile(it, Modifier.weight(1f)) { k -> toggleSound(k) } }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        item(key = "sound") {
            Column(Modifier.fillMaxWidth().clip(Big).background(cardBg()).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NowPlaying()
                VolumeBar(Modifier.fillMaxWidth())
                Dropdown(timerOptions, Sleep.timer.toString(), "Sound timer") { v ->
                    Sleep.timer = v.toInt()
                    Sleep.save(ctx)
                    if (Ambient.playing >= 0 && Ambient.owner == "sleep") applyTimer()
                }
            }
        }
        item(key = "start") {
            Row(
                Modifier.fillMaxWidth().height(68.dp).clip(Big).background(pal.tiles[0]).clickable { Sleep.startBedtime(ctx) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
            ) {
                Glyph("moon", pal.ink, 22.dp, 2.4f)
                Spacer(Modifier.width(12.dp))
                BasicText("START BEDTIME", style = monoStyle(pal.ink, 13, bold = true))
            }
        }
        item(key = "nights") {
            Column(Modifier.fillMaxWidth().clip(Big).background(cardBg()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val slept = nights.filter { it.second > 0f }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BasicText("LAST 7 NIGHTS", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10), modifier = Modifier.weight(1f))
                    BasicText(
                        if (slept.isEmpty()) "NOTHING YET" else slept.map { it.second }.average().let { "AVERAGE ${it.toInt()}H ${((it - it.toInt()) * 60).toInt()}M" },
                        style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10), maxLines = 1,
                    )
                }
                Row(Modifier.fillMaxWidth().height(96.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                    nights.forEach { (d, h) ->
                        Column(Modifier.weight(1f).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                            Box(
                                Modifier.fillMaxWidth().height((70f * (h / 12f).coerceIn(0.04f, 1f)).dp).clip(KomaCorner(8.dp))
                                    .background(if (h > 0f) pal.tiles[0] else pal.onGround.copy(alpha = 0.12f)),
                            )
                            BasicText(
                                dayLetters[d.dayOfWeek.value - 1],
                                style = monoStyle(pal.onGround.copy(alpha = 0.5f), 9, bold = true), modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
                if (slept.isEmpty()) BasicText("Start bedtime mode at night and each night shows up here.", style = bodyStyle(pal.onGround.copy(alpha = 0.55f), 13))
            }
        }
    }
}

@Composable
private fun TimeBlock(label: String, glyph: String, min: Int, is24: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val pal = LocalPalette.current
    val (t, suffix) = ClockMath.parts(min / 60, min % 60, is24)
    Column(modifier.clip(Mid).background(deepBg()).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BasicText(label, style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10), modifier = Modifier.weight(1f), maxLines = 1)
            Glyph(glyph, pal.onGround.copy(alpha = 0.55f), 16.dp, 2.2f)
        }
        Row(verticalAlignment = Alignment.Bottom) {
            BasicText(t, style = dispStyle(pal.onGround, 36), maxLines = 1, softWrap = false)
            if (suffix.isNotEmpty()) BasicText(suffix, style = monoStyle(pal.onGround.copy(alpha = 0.6f), 11, bold = true), modifier = Modifier.padding(start = 6.dp, bottom = 6.dp))
        }
    }
}

@Composable
private fun SoundTile(kind: Int, modifier: Modifier, onTap: (Int) -> Unit) {
    val pal = LocalPalette.current
    val on = Ambient.playing == kind
    val fg = if (on) pal.ink else pal.onGround
    Box(modifier.height(88.dp).clip(Mid).background(if (on) pal.tiles[0] else cardBg()).clickable { onTap(kind) }) {
        Box(
            Modifier.align(Alignment.TopEnd).padding(10.dp).size(30.dp).clip(KomaPill).background(if (on) pal.ink else surfaceColor(0.14f)),
            contentAlignment = Alignment.Center,
        ) { Glyph(if (on) "pause" else soundGlyph(kind), if (on) pal.tiles[0] else pal.onGround.copy(alpha = 0.8f), 14.dp, 2.4f) }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 16.dp, bottom = 12.dp)) {
            BasicText(if (on) "PLAYING" else "TAP TO PLAY", style = monoStyle(fg.copy(alpha = 0.6f), 9, bold = true), maxLines = 1)
            BasicText(Ambient.names[kind], style = bodyStyle(fg, 14, medium = true), maxLines = 1, softWrap = false, modifier = Modifier.padding(top = 2.dp))
        }
    }
}

/** What is playing, how long until it fades out, and a button to stop it. */
@Composable
private fun NowPlaying() {
    val pal = LocalPalette.current
    val tick by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            awaitVisible()
            delay(1000L)
        }
    }
    val playing = Ambient.playing
    val left = if (Ambient.endsAt > 0L) ((Ambient.endsAt - tick) / 1000L).coerceAtLeast(0L) else -1L
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            BasicText(if (playing >= 0) "NOW PLAYING" else "SOUND OFF", style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10), maxLines = 1)
            BasicText(if (playing >= 0) Ambient.names[playing] else Ambient.names[Sleep.sound], style = dispStyle(pal.onGround, 22), maxLines = 1)
            if (playing >= 0 && left >= 0L) {
                BasicText("FADES OUT IN %d:%02d".format(left / 60, left % 60), style = monoStyle(pal.onGround.copy(alpha = 0.55f), 10, bold = true), maxLines = 1)
            }
        }
        Box(
            Modifier.size(48.dp).clip(KomaPill).background(if (playing >= 0) pal.tiles[0] else surfaceColor(0.1f)).clickable { toggleSound(if (playing >= 0) playing else Sleep.sound) },
            contentAlignment = Alignment.Center,
        ) { Glyph(if (playing >= 0) "pause" else "play", if (playing >= 0) pal.ink else pal.onGround, 20.dp, 2.4f, filled = playing < 0) }
    }
}

/** The alarm that rings when bedtime ends: on or off, and what it is called. */
@Composable
private fun WakeAlarmCard(state: HomeState, modifier: Modifier = Modifier) {
    val pal = state.palette
    val ctx = LocalContext.current
    val ink = pal.onGround
    var text by remember { mutableStateOf(Sleep.label) }
    // The label can also change from the Alarms tab, so follow it.
    LaunchedEffect(Sleep.label) { if (Sleep.label != text.trim()) text = Sleep.label }
    Column(
        modifier.clip(Big).background(cardBg()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                BasicText("Wake-up alarm", style = bodyStyle(ink, 15, medium = true))
                BasicText(
                    if (!Sleep.on) "TURN THE SCHEDULE ON TO USE IT" else if (Sleep.wakeAlarm) "RINGS WHEN BEDTIME ENDS" else "OFF / BEDTIME ENDS QUIETLY",
                    style = monoStyle(ink.copy(alpha = 0.55f), 9), maxLines = 1,
                )
            }
            KToggle(Sleep.wakeAlarm && Sleep.on) { v ->
                if (!Sleep.on) return@KToggle
                Sleep.wakeAlarm = v
                if (v) needNotifications(state, ctx)
                commit(state, ctx)
            }
        }
        if (Sleep.wakeAlarm && Sleep.on) {
            Field(
                value = text,
                onChange = { v ->
                    text = v.take(30)
                    Sleep.label = text
                    Sleep.save(ctx)
                },
                hint = "Label, like Wake up",
                modifier = Modifier.fillMaxWidth(),
                onDone = { commit(state, ctx) },
            )
        }
    }
}

/** The level of the sleep sound. It sits on top of the phone's media volume, so both decide how loud it is. */
@Composable
private fun VolumeBar(modifier: Modifier = Modifier, quiet: Boolean = false) {
    val pal = LocalPalette.current
    // On the dim bedtime page everything is grey, like the Focus dim page.
    val ink = if (quiet) Color.White.copy(alpha = 0.34f) else pal.onGround
    val sub = if (quiet) Color.White.copy(alpha = 0.22f) else pal.onGround.copy(alpha = 0.55f)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                BasicText("Sound level", style = bodyStyle(ink, 15, medium = true))
                BasicText("WITH THE PHONE'S MEDIA VOLUME", style = monoStyle(sub, 9), maxLines = 1)
            }
            BasicText("${(Ambient.volume * 10).toInt().coerceIn(1, 10)} / 10", style = monoStyle(ink, 12, bold = true))
        }
        SegBar((Ambient.volume * 10).toInt().coerceIn(1, 10), 10, { Ambient.changeVolume(it / 10f) }, { }, Modifier.fillMaxWidth(),
            on = if (quiet) Color.White.copy(alpha = 0.34f) else null, off = if (quiet) Color.White.copy(alpha = 0.08f) else null)
    }
}

// ---- windows over the app ----------------------------------------------------------------------

/** The time sheet and bedtime mode: both sit over the whole Clock app, so they are placed there. */
@Composable
fun SleepOverlays(state: HomeState) {
    SleepTimeSheet(state)
    if (Sleep.bedtimeOn) BedtimeScreen(state)
}

/** The sheet for setting the bedtime or the wake-up time. The Sleep page and the home tile both open it. */
@Composable
fun SleepTimeSheet(state: HomeState) {
    val pal = state.palette
    val ctx = LocalContext.current
    if (Sleep.editing != 0) {
        val bed = Sleep.editing == 1
        val close = {
            Sleep.editing = 0
            commit(state, ctx)
        }
        Sheet(onDismiss = close) {
            BasicText(if (bed) "Bedtime" else "Wake up", style = dispStyle(pal.onGround, 26))
            TimeWheels(if (bed) Sleep.bed else Sleep.wake, TimeFmt.is24()) { if (bed) Sleep.bed = it else Sleep.wake = it }
            Pill("DONE", pal.tiles[0], pal.ink, Modifier.fillMaxWidth(), 52) { close() }
        }
        BackHandler { close() }
    }
}

private fun awakeNow(lastTouch: Long) = System.currentTimeMillis() - lastTouch <= 30_000L && lastTouch >= Aod.wokeAt

@Composable
private fun BedtimeScreen(state: HomeState) {
    val ctx = LocalContext.current
    val view = LocalView.current
    val is24 = TimeFmt.is24()
    var lastTouch by remember { mutableStateOf(System.currentTimeMillis()) }
    // Once a minute is enough while the screen is dark; the time only changes that often.
    val now by produceState(ZonedDateTime.now()) {
        while (true) {
            value = ZonedDateTime.now()
            awaitVisible()
            delay(if (System.currentTimeMillis() - lastTouch > 30_000L) 20_000L else 5_000L)
        }
    }
    // The screen stays on and as dim as it goes while bedtime mode is open.
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        val act = ctx.activity()
        val old = act?.window?.attributes?.screenBrightness ?: -1f
        if (act != null) act.window.attributes = act.window.attributes.also { it.screenBrightness = 0.04f }
        onDispose {
            view.keepScreenOn = false
            if (act != null) act.window.attributes = act.window.attributes.also { it.screenBrightness = old }
        }
    }
    AodEffect(state.prefs.aod)
    LaunchedEffect(now) { if (System.currentTimeMillis() >= Sleep.bedtimeWakeAt) Sleep.endBedtime(ctx) }
    BackHandler { Sleep.endBedtime(ctx) }

    // Same look as the Focus dim page: black, outlined cards, block digits, drifting a little every minute (OLED).
    val line = Color.White.copy(alpha = 0.18f)
    val digit = Color.White.copy(alpha = 0.34f)
    val faint = Color.White.copy(alpha = 0.22f)
    val awake = awakeNow(lastTouch)
    val (t, suffix) = ClockMath.parts(now.hour, now.minute, is24)
    val wakeAt = ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(Sleep.bedtimeWakeAt), now.zone)
    val (wt, ws) = ClockMath.parts(wakeAt.hour, wakeAt.minute, is24)
    val span = (Sleep.bedtimeWakeAt - Sleep.bedtimeStart).coerceAtLeast(1L)
    val frac = ((now.toInstant().toEpochMilli() - Sleep.bedtimeStart).toFloat() / span).coerceIn(0f, 1f)
    val drift = (now.minute % 5) - 2
    val playing = Ambient.playing
    Column(
        Modifier.fillMaxSize().background(Color.Black)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                        lastTouch = System.currentTimeMillis()
                        Aod.touched()
                    }
                }
            }
            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.weight(1f))
        Column(Modifier.fillMaxWidth().offset(x = drift.dp, y = drift.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().height(200.dp).clip(Big).border(1.5.dp, line, Big)) {
                BasicText("BEDTIME", style = monoStyle(faint, 10), modifier = Modifier.align(Alignment.TopStart).padding(start = 24.dp, top = 20.dp))
                if (suffix.isNotEmpty()) BasicText(suffix, style = monoStyle(faint, 12, bold = true), modifier = Modifier.align(Alignment.TopEnd).padding(end = 24.dp, top = 20.dp))
                BlockText(t, digit, Modifier.fillMaxSize().padding(start = 30.dp, end = 30.dp, top = 52.dp, bottom = 44.dp), colon = digit.copy(alpha = 0.6f))
                Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp).height(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    for (i in 0 until 40) Box(Modifier.weight(1f).fillMaxHeight().background(if (i < (frac * 40).toInt()) digit else faint.copy(alpha = 0.12f)))
                }
            }
            Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f).fillMaxHeight().clip(Big).border(1.5.dp, line, Big), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    BasicText("WAKE UP", style = monoStyle(faint, 10))
                    BasicText("$wt${if (ws.isEmpty()) "" else " $ws"}", style = bodyStyle(digit, 24, medium = true), maxLines = 1, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
                    BasicText("IN ${ClockMath.until(now, wakeAt).uppercase()}", style = monoStyle(faint, 10), maxLines = 1)
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(Big).border(1.5.dp, line, Big).clickable(enabled = awake) { toggleSound(if (playing >= 0) playing else Sleep.sound) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    BasicText("SOUND", style = monoStyle(faint, 10))
                    BasicText(if (playing >= 0) Ambient.names[playing] else "OFF", style = monoStyle(digit, 12, bold = true), maxLines = 1, modifier = Modifier.padding(top = 8.dp))
                    if (playing >= 0 && Ambient.endsAt > 0L) {
                        val left = ((Ambient.endsAt - now.toInstant().toEpochMilli()) / 1000L).coerceAtLeast(0L)
                        BasicText("%d:%02d LEFT".format(left / 60, left % 60), style = monoStyle(faint, 10), modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            if (awake) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Ambient.sleepKinds.forEach { k ->
                        val on = playing == k
                        Box(
                            Modifier.weight(1f).height(44.dp).clip(KomaCorner(14.dp)).border(1.5.dp, if (on) digit else line, KomaCorner(14.dp)).clickable { toggleSound(k) },
                            contentAlignment = Alignment.Center,
                        ) { Glyph(soundGlyph(k), if (on) digit else faint, 18.dp, 2.2f) }
                    }
                }
                VolumeBar(Modifier.fillMaxWidth().clip(Big).border(1.5.dp, line, Big).padding(14.dp), quiet = true)
                Box(
                    Modifier.fillMaxWidth().height(64.dp).clip(KomaPill).border(1.5.dp, line, KomaPill).clickable { Sleep.endBedtime(ctx) },
                    contentAlignment = Alignment.Center,
                ) { BasicText("END BEDTIME", style = monoStyle(digit, 13, bold = true)) }
            }
        }
        Spacer(Modifier.weight(1f))
        if (!awake) BasicText("TOUCH TO WAKE", style = monoStyle(faint.copy(alpha = 0.12f), 10), modifier = Modifier.padding(bottom = 24.dp))
    }
}
