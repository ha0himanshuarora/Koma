package app.koma.launcher.ui

import android.Manifest
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.koma.launcher.data.Defaults
import app.koma.launcher.data.Kind
import app.koma.launcher.data.Tile
import app.koma.launcher.data.TimeFmt
import app.koma.launcher.data.WeatherRepo
import kotlinx.coroutines.delay
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * The Today home type. The grid in the middle is the ordinary home grid with its own tiles; what is added here is
 * the part around it: a clock and weather on top, a music strip, and a dock with search and two apps of your choice.
 */

private fun greeting(hour: Int) = when {
    hour in 5..11 -> "GOOD MORNING"
    hour in 12..16 -> "GOOD AFTERNOON"
    hour in 17..20 -> "GOOD EVENING"
    else -> "GOOD NIGHT"
}

private val hourNames = listOf("TWELVE", "ONE", "TWO", "THREE", "FOUR", "FIVE", "SIX", "SEVEN", "EIGHT", "NINE", "TEN", "ELEVEN")

/** The time said in two lines: "QUARTER PAST" over "TWO", or "O'CLOCK" over "TWO". Rounded to the nearest five minutes. */
private fun timeWords(h: Int, m: Int): Pair<String, String> {
    var hh = h
    var mm = ((m + 2) / 5) * 5
    if (mm == 60) { mm = 0; hh += 1 }
    val name = hourNames[(if (mm > 30) hh + 1 else hh) % 12]
    val say = when (mm) {
        0 -> "O'CLOCK"; 5 -> "FIVE PAST"; 10 -> "TEN PAST"; 15 -> "QUARTER PAST"; 20 -> "TWENTY PAST"; 25 -> "TWENTY FIVE PAST"
        30 -> "HALF PAST"; 35 -> "TWENTY FIVE TO"; 40 -> "TWENTY TO"; 45 -> "QUARTER TO"; 50 -> "TEN TO"; else -> "FIVE TO"
    }
    return say to name
}

/** True when the home screen is free for a swipe or tap of its own: no edit mode, no sheet, no focus lock. */
private fun free(state: HomeState) = !state.edit && state.sheetId == null && state.focusActive == null

/** Clock (in the clock font and tone chosen in settings), date line and weather. */
@Composable
internal fun TodayHeader(state: HomeState, ctx: Context) {
    val pal = state.palette
    val ink = pal.onGround
    val seconds = state.prefs.clockSeconds
    val now by rememberTicker(seconds)
    val is24 = TimeFmt.is24()
    val hour = if (is24) now.hour else (now.hour % 12).let { if (it == 0) 12 else it }
    val time = (if (is24) "%02d:%02d" else "%d:%02d").format(hour, now.minute) + (if (seconds) ":%02d".format(now.second) else "")
    val stroke = with(LocalDensity.current) { 3.dp.toPx() }
    val style = tight(Fonts.Clock, ink, -0.04f, 0.9f)

    val granted = state.locationGranted || state.prefs.weatherPlace.isNotEmpty()
    val source = state.prefs.weatherUnit + state.prefs.weatherPlace + state.prefs.weatherPlace2
    val weather by produceState(state.cachedWeather(), granted, source) {
        while (true) {
            awaitVisible()
            if (granted) state.loadWeather()?.let { value = it }
            delay(10 * 60_000L)
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 14.dp, end = 14.dp, bottom = 12.dp)
            .pointerInput(Unit) {
                // The same double tap and hold on empty parts of the home screen as the grid has.
                detectTapGestures(
                    onDoubleTap = { if (free(state)) state.homeGestures()["double"]?.let { runGesture(state, it) } },
                    onLongPress = { if (free(state)) state.homeGestures()["long"]?.let { runGesture(state, it) } },
                )
            }
            .pointerInput(Unit) {
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = { if (total > 56.dp.toPx() && free(state)) state.homeGestures()["down"]?.let { runGesture(state, it) } },
                    onDragCancel = { total = 0f },
                ) { _, d -> total += d }
            },
    ) {
        val prefs = state.prefs
        val centre = prefs.todayAlign == "centre"
        val clockH = when (prefs.todaySize) { "s" -> 64.dp; "l" -> 124.dp; else -> 92.dp }
        val w = weather
        val mode = prefs.todayWeather
        val weatherLine = if (w != null) "${w.temp}° " + WeatherRepo.describe(w.code).first.uppercase() else if (granted) "NO DATA" else "LOCATION"
        // The small line under the clock: date, greeting and, if chosen, the weather, joined by slashes.
        val line = buildList {
            if (prefs.todayDate) add(now.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault())).uppercase())
            if (prefs.todayGreeting) add(greeting(now.hour))
            if (mode == "line") add(weatherLine)
        }.joinToString(" / ")
        val cs = prefs.todayStyle
        val al = if (centre) Alignment.Center else Alignment.CenterStart
        val colAlign = if (centre) Alignment.CenterHorizontally else Alignment.Start
        val tapClock = Modifier.clickable { if (free(state)) state.openClock(0) }
        // M T W T F S S, today lit: fills the space the big clock leaves.
        @Composable
        fun weekStrip() {
            val today = now.dayOfWeek.value - 1
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                "MTWTFSS".forEachIndexed { d, ch ->
                    Box(
                        Modifier.size(22.dp).clip(CircleShape).background(if (d == today) pal.tiles[0] else ink.copy(alpha = 0.1f)),
                        contentAlignment = Alignment.Center,
                    ) { BasicText(ch.toString(), style = label(if (d == today) pal.ink else ink.copy(alpha = 0.6f), 9.sp, bold = true)) }
                }
            }
        }
        // A thin bar for how much of the day has gone.
        @Composable
        fun dayBar(mod: Modifier) {
            val f = (now.hour * 60 + now.minute) / 1440f
            Box(mod.height(5.dp).clip(CircleShape).background(ink.copy(alpha = 0.15f))) { Box(Modifier.fillMaxWidth(f).height(5.dp).clip(CircleShape).background(pal.tiles[0])) }
        }
        @Composable
        fun clockRow() {
            when (cs) {
                // Hours over minutes, tight and big. The minutes take the accent colour and a thin rule runs between them.
                "stack" -> Row(tapClock.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (centre) Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(12.dp)) {
                    Column(horizontalAlignment = Alignment.Start) {
                        FitText("%02d".format(if (is24) now.hour else hour), tight(Fonts.Clock, ink, -0.05f, 0.85f), Modifier.width(clockH * 1.3f).height(clockH * 0.72f), align = Alignment.CenterStart)
                        FitText("%02d".format(now.minute), tight(Fonts.Clock, pal.tiles[0], -0.05f, 0.85f), Modifier.width(clockH * 1.3f).height(clockH * 0.72f), align = Alignment.CenterStart)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.Start) {
                        BasicText(
                            (if (!is24) (if (now.hour < 12) "AM" else "PM") else "") + (if (seconds) (if (!is24) "  " else "") + "%02d".format(now.second) else ""),
                            style = label(pal.tiles[0], 12.sp, bold = true).copy(letterSpacing = 0.14.em), maxLines = 1,
                        )
                        BasicText(now.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault())).uppercase(), style = display(24.sp, ink, (-0.02).em, 1f), maxLines = 1)
                        BasicText(now.format(DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault())).uppercase(), style = label(ink.copy(alpha = 0.6f), 11.sp).copy(letterSpacing = 0.12.em), maxLines = 1)
                        dayBar(Modifier.fillMaxWidth())
                        BasicText("${(now.hour * 60 + now.minute) * 100 / 1440}% OF THE DAY", style = label(ink.copy(alpha = 0.6f), 10.sp, bold = true).copy(letterSpacing = 0.12.em), maxLines = 1)
                    }
                }
                // "Quarter past / two": the time said out loud, the hour huge in the accent colour, the exact time small beside the first line.
                "words" -> {
                    val (top, bottom) = timeWords(now.hour, now.minute)
                    Column(tapClock.fillMaxWidth(), horizontalAlignment = colAlign) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FitText(top, display(20.sp, ink.copy(alpha = 0.85f), (-0.01).em, 1f), Modifier.weight(1f).height(clockH * 0.36f), align = al)
                            if (!centre) BasicText(
                                "%d:%02d".format(hour, now.minute), style = label(ink.copy(alpha = 0.5f), 11.sp, bold = true).copy(letterSpacing = 0.1.em), maxLines = 1,
                            )
                        }
                        FitText(bottom, display(20.sp, pal.tiles[0], (-0.04).em, 1f), Modifier.fillMaxWidth().height(clockH * 0.78f), align = al)
                    }
                }
                // The day of the month, big and in the accent colour, a rule, then time, weekday and month.
                "date" -> Row(
                    tapClock.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (centre) Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(14.dp),
                ) {
                    FitText("${now.dayOfMonth}", tight(Fonts.Clock, pal.tiles[0], -0.05f, 0.85f), Modifier.width(clockH * 1.0f).height(clockH), align = Alignment.CenterStart)
                    Box(Modifier.width(2.dp).height(clockH * 0.7f).clip(CircleShape).background(ink.copy(alpha = 0.25f)))
                    Column(Modifier.weight(1f, fill = !centre), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        BasicText(time, style = display(34.sp, ink, (-0.03).em, 1f), maxLines = 1)
                        BasicText(
                            now.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault())).uppercase() + "  /  " + now.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.getDefault())).uppercase(),
                            style = label(pal.tiles[0], 11.sp, bold = true).copy(letterSpacing = 0.12.em), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Box(Modifier.padding(top = 4.dp)) { weekStrip() }
                    }
                }
                // A ring that fills as the day goes, with a dot at the front of the arc and a tick at 6, 12 and 18; the time sits inside.
                "ring" -> Row(
                    tapClock.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = if (centre) Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(16.dp),
                ) {
                    val frac = (now.hour * 60 + now.minute) / 1440f
                    val track = ink.copy(alpha = 0.16f)
                    val accent = pal.tiles[0]
                    Box(Modifier.size(clockH * 1.15f), contentAlignment = Alignment.Center) {
                        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                            val sw = size.minDimension * 0.07f
                            val box = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw)
                            val tl = androidx.compose.ui.geometry.Offset(sw / 2, sw / 2)
                            val c = androidx.compose.ui.geometry.Offset(size.width / 2, size.height / 2)
                            val r = (size.minDimension - sw) / 2f
                            drawArc(track, 0f, 360f, false, tl, box, style = androidx.compose.ui.graphics.drawscope.Stroke(sw))
                            drawArc(accent, -90f, 360f * frac, false, tl, box, style = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                            // Ticks inside the ring at 6, 12, 18 and midnight.
                            for (k in 0 until 4) {
                                val a = Math.toRadians((k * 90 - 90).toDouble())
                                val d = androidx.compose.ui.geometry.Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat())
                                drawLine(ink.copy(alpha = 0.4f), c + d * (r - sw * 1.5f), c + d * (r - sw * 2.4f), strokeWidth = sw * 0.3f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                            }
                            val a = Math.toRadians((360.0 * frac - 90.0))
                            drawCircle(ink, sw * 0.38f, c + androidx.compose.ui.geometry.Offset(kotlin.math.cos(a).toFloat(), kotlin.math.sin(a).toFloat()) * r)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            BasicText("%d:%02d".format(hour, now.minute), style = display((clockH.value * 0.3f).sp, ink, (-0.03).em, 1f), maxLines = 1)
                            if (!is24) BasicText(if (now.hour < 12) "AM" else "PM", style = label(accent, 9.sp, bold = true), maxLines = 1)
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        BasicText(now.format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault())).uppercase(), style = display(24.sp, ink, (-0.02).em, 1f), maxLines = 1)
                        BasicText(now.format(DateTimeFormatter.ofPattern("d MMMM", Locale.getDefault())).uppercase(), style = label(ink.copy(alpha = 0.6f), 11.sp).copy(letterSpacing = 0.12.em), maxLines = 1)
                        BasicText("${(frac * 100).toInt()}% OF THE DAY", style = label(accent, 10.sp, bold = true).copy(letterSpacing = 0.12.em), maxLines = 1)
                        Box(Modifier.padding(top = 4.dp)) { weekStrip() }
                    }
                }
                else -> Row(
                    // Tapping the clock opens the Clock app, like tapping a clock tile.
                    tapClock,
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = if (centre) Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally) else Arrangement.spacedBy(6.dp),
                ) {
                    ToneFit(time, Fonts.clockTone, ink, pal.ground, stroke, style, Modifier.weight(1f, fill = false).height(clockH))
                    if (!is24) BasicText(if (now.hour < 12) "AM" else "PM", style = label(pal.tiles[0], 12.sp, bold = true), modifier = Modifier.padding(bottom = 8.dp))
                }
            }
        }
        @Composable
        fun lineText() {
            if (line.isNotEmpty()) BasicText(
                line,
                style = label(ink.copy(alpha = 0.6f), 11.sp).copy(letterSpacing = 0.14.em),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        @Composable
        fun chip(mod: Modifier = Modifier) {
            Column(
                mod
                    .clip(RoundedCornerShape(18.dp))
                    .border(1.5.dp, ink.copy(alpha = 0.22f), RoundedCornerShape(18.dp))
                    .clickable { if (!granted) state.request(Manifest.permission.ACCESS_COARSE_LOCATION) else if (free(state)) state.open(Screen.Weather) }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.End,
            ) {
                BasicText(if (w != null) "${w.temp}°" else "--°", style = display(22.sp, ink, (-0.03).em, 1f))
                BasicText(
                    (if (w != null) WeatherRepo.describe(w.code).first else if (granted) "NO DATA" else "LOCATION").uppercase(),
                    style = label(ink.copy(alpha = 0.6f), 10.sp).copy(letterSpacing = 0.12.em),
                    maxLines = 1,
                )
            }
        }
        if (centre) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                clockRow()
                lineText()
                if (mode == "chip") chip(Modifier.padding(top = 10.dp))
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    clockRow()
                    lineText()
                }
                if (mode == "chip") chip(Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** The music strip: what is playing, a thin progress line and a play button. Tap opens the music app, hold chooses it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TodayMusic(state: HomeState, ctx: Context) {
    val tile = remember(state.prefs.todayMusic) { Tile("today-music", Kind.MUSIC, 4, 1, arg = state.prefs.todayMusic) }
    val lk = tileLook(state, tile, 4)
    val now = state.media.now
    LaunchedEffect(now?.pkg) { now?.pkg?.takeIf { it.isNotBlank() }?.let { state.prefs.lastMusic = it } }
    val playing = now?.playing == true
    val title = when {
        now != null -> now.title
        !state.media.hasAccess -> "Open music"
        else -> "Nothing playing"
    }
    val sub = when {
        now != null -> now.artist
        !state.media.hasAccess -> "Play button: allow access"
        else -> "Start a player"
    }
    val progress by produceState(0f, now) {
        while (true) {
            val n = now
            value = if (n != null && n.playing && n.duration > 0L) (n.current().toFloat() / n.duration).coerceIn(0f, 1f) else 0f
            awaitVisible()
            delay(500)
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 6.dp)
            .tileSurface(state, lk, RoundedCornerShape(26.dp), 3)
            .combinedClickable(
                onClick = { openMusic(state, ctx, tile) },
                onLongClick = { state.openDrawer(pickFor = Pick("music", tile.id)) },
            )
            .padding(start = 18.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BasicText(
                (if (playing) "NOW PLAYING" else "PAUSED") + (if (sub.isNotBlank()) " / " + sub.uppercase() else ""),
                style = label(lk.ink.copy(alpha = 0.65f), 10.sp).copy(letterSpacing = 0.14.em),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            BasicText(title, style = display(22.sp, lk.ink, (-0.02).em, 1f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
            Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(lk.ink.copy(alpha = 0.16f))) {
                Box(Modifier.fillMaxWidth(progress).height(4.dp).clip(CircleShape).background(lk.ink))
            }
        }
        Box(
            Modifier
                .size(52.dp)
                .clip(CircleShape)
                .background(lk.ink)
                .clickable {
                    if (!state.media.hasAccess) tryStart(ctx, android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    else state.media.toggle()
                },
            contentAlignment = Alignment.Center,
        ) { Glyph(if (playing) "pause" else "play", lk.fill.opaque(), 22.dp, 2f, filled = true) }
    }
}

/** Search on the left, then two 1x1 components of your choice. Hold a button to change it; swipe up on the dock for search. */
@Composable
internal fun TodayDock(state: HomeState, ctx: Context) {
    val pal = state.palette
    val searchLook = dockLook(state, "dock-search", 5)
    val ink = searchLook?.ink ?: pal.onGround
    val surface = surfaceColor(0.1f)
    val roles = remember(state.apps) { Defaults.resolveRoles(ctx.packageManager, state.apps) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 6.dp, end = 6.dp, top = 4.dp, bottom = 8.dp)
            .pointerInput(Unit) {
                var total = 0f
                detectVerticalDragGestures(
                    onDragStart = { total = 0f },
                    onDragEnd = {
                        if (total < -40.dp.toPx() && free(state)) {
                            (state.homeGestures()["up"] ?: if (state.prefs.homeSearch) "search" else null)?.let { runGesture(state, it) }
                        }
                    },
                    onDragCancel = { total = 0f },
                ) { _, d -> total += d }
            },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .height(56.dp)
                .then(if (searchLook != null) Modifier.tileSurface(state, searchLook, CircleShape, 21) else Modifier.clip(CircleShape).background(surface))
                .clickable { state.openSearch() }
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Glyph("search", ink, 18.dp, 2.2f)
            BasicText(
                if (state.prefs.homeSearch) "SEARCH OR SWIPE UP" else "SEARCH",
                style = label(ink.copy(alpha = 0.6f), 11.sp, bold = true).copy(letterSpacing = 0.1.em),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        DockButton(state, ctx, 0, state.dockTile(0, roles), surface)
        DockButton(state, ctx, 1, state.dockTile(1, roles), surface)
    }
}

/**
 * One dock button, holding a 1x1 component. An app shows its icon, the all apps button a grid; every other component
 * draws itself as it does at 1x1 on the grid. Tap does what the component does, hold changes it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DockButton(state: HomeState, ctx: Context, slot: Int, tile: Tile, surface: Color) {
    val app = state.apps.firstOrNull { it.key == tile.arg }
    val lk = tileLook(state, tile, slot + 2)
    val own = tile.kind != Kind.APP && tile.kind != Kind.ALL
    // An app or the all apps button sits on the dock's own surface, themed like the tiles unless the style is plain solid.
    val face = if (own) lk else dockLook(state, "dock-$slot", slot + 2)
    val ink = if (own) state.palette.onGround else face?.ink ?: state.palette.onGround
    Box(
        Modifier
            .size(56.dp)
            .then(if (face != null) Modifier.tileSurface(state, face, RoundedCornerShape(20.dp), 31 + slot) else Modifier.clip(RoundedCornerShape(20.dp)).background(surface))
            .combinedClickable(
                onClick = { if (tile.kind == Kind.APP && app == null) state.dockPick = slot else onTileClick(state, ctx, tile) },
                onLongClick = { state.dockPick = slot },
            ),
        contentAlignment = Alignment.Center,
    ) {
        when {
            tile.kind == Kind.APP -> if (app != null) InkIcon(state.icons, app, ink, 28.dp) else Glyph(tile.glyph.ifEmpty { "plus" }, ink, 22.dp, 2f)
            tile.kind == Kind.ALL -> Glyph("all", ink, 24.dp, 2f)
            else -> Box(Modifier.fillMaxSize()) { TileBody(state, ctx, tile, null, lk.fill, lk.ink, lk.base) }
        }
    }
}

/** Chooser for a dock button: an app, a quick shortcut, or any component that has a 1x1 size. */
@Composable
internal fun DockSheet(state: HomeState, slot: Int) {
    val pal = state.palette
    val t = pal.tiles
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val roles = remember(state.apps) { Defaults.resolveRoles(ctx.packageManager, state.apps) }
    val cur = state.dockTile(slot, roles)
    val close = { state.dockPick = null }
    val kinds = remember {
        val skip = setOf(Kind.APP, Kind.GROUP, Kind.WIDGET, Kind.PHOTO, Kind.COUNTDOWN, Kind.STACK, Kind.SPACE)
        Kind.entries.filter { it !in skip && (1 to 1) in it.sizes }
    }
    Sheet(onDismiss = close, header = {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                BasicText("DOCK BUTTON ${slot + 1}", style = dispStyle(pal.onGround, 22))
                BasicText("AN APP, OR ANY COMPONENT WITH A 1x1 SIZE", style = monoStyle(pal.onGround.copy(alpha = 0.6f), 9))
            }
            Pill("DONE", t[0], pal.ink, height = 36, onClick = close)
        }
    }) {
        Group("APP") {
            ListRow(
                "Choose an app",
                if (cur.kind == Kind.APP) state.apps.firstOrNull { it.key == cur.arg }?.label ?: "None yet" else "Replaces the current component",
                "all", t[0],
                onClick = {
                    close()
                    state.openDrawer(pickFor = Pick("dock", slot.toString()))
                },
            )
        }
        Group("QUICK SHORTCUTS") {
            Dropdown(Defaults.roleList.map { it.first to it.first }, "", "Common apps", "CHOOSE") { label ->
                val glyph = Defaults.roleList.first { it.first == label }.second
                state.setDock(slot, Tile("dock-$slot", Kind.APP, 1, 1, arg = roles[label] ?: "", label = label, glyph = glyph, color = slot))
                close()
            }
        }
        if (cur.kind == Kind.TOGGLE) Group("SWITCH") {
            ChipRow(listOf("torch" to "TORCH", "wifi" to "WI-FI", "bt" to "BLUETOOTH", "dnd" to "DND"), cur.arg.ifEmpty { "torch" }, title = "Controls") { state.setDock(slot, cur.copy(arg = it)) }
        }
        Group("COMPONENTS") {
            kinds.forEachIndexed { i, k ->
                ListRow(k.title, k.desc, kindGlyph(k), t[i % t.size], onClick = {
                    state.setDock(slot, Tile("dock-$slot", k, 1, 1, color = slot))
                    // A quick switch has its own choices, so its sheet stays open to pick one.
                    if (k != Kind.TOGGLE) close()
                })
            }
        }
    }
}
