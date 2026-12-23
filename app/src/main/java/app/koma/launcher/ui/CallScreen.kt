package app.koma.launcher.ui

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Image
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.VideoProfile
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.koma.launcher.data.CallCenter
import app.koma.launcher.data.callState
import app.koma.launcher.data.PhoneSims
import app.koma.launcher.data.CallMeta
import app.koma.launcher.data.CallPrefs
import app.koma.launcher.data.CallRecorder
import kotlinx.coroutines.delay

internal val Decline = Color(0xFFE5484D)
private val Accept = Color(0xFF2FBF85)

/**
 * Koma's call screen as a layer over the Phone app's own window: shown while a call is ringing, dialling or in progress, and for
 * a little while after one ends, then gone. It draws with the live [palette] of the window, so it follows the phone going light or dark at once. [onDone] is told when it goes (true when the person left for another page of the Phone app).
 */
@Composable
internal fun CallLayer(activity: androidx.activity.ComponentActivity, palette: Palette, onDone: (leaving: Boolean) -> Unit) {
    CallCenter.rev.intValue
    val live = CallCenter.calls.isNotEmpty()
    val active = live || CallCenter.ended.value != null
    // While a call is up the window shows over the lock screen and keeps the screen on.
    LaunchedEffect(active) {
        if (active) {
            if (Build.VERSION.SDK_INT >= 27) { activity.setShowWhenLocked(true); activity.setTurnScreenOn(true) }
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            // The window stays allowed over the lock screen until it is closed or put away: taking that away while it is still on top makes the phone unlock.
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    // When the call is over and there is nothing to show, the window goes away and leaves the person where they were.
    var wasActive by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (active) wasActive = true else if (wasActive) { wasActive = false; onDone(false) }
    }
    if (!active) return
    val ctx = LocalContext.current
    // Over a locked or sleeping phone the screen is the whole call prompt; a heads-up on top of it would show the same buttons twice.
    if (live) CallCenter.screenShown = true
    val ringingNow = CallCenter.primary()?.callState == android.telecom.Call.STATE_RINGING
    // Only a window that is really on screen counts: one waiting in the background must not take the notification away.
    var resumed by remember { mutableStateOf(activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) }
    DisposableEffect(activity) {
        val watch = androidx.lifecycle.LifecycleEventObserver { _, _ -> resumed = activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) }
        activity.lifecycle.addObserver(watch)
        onDispose { activity.lifecycle.removeObserver(watch) }
    }
    // The full screen and the small pill never show together: the pill goes only when this window is really in front, not while it waits behind another app.
    LaunchedEffect(resumed, live) { if (resumed && live) app.koma.launcher.data.CallPill.hide() }
    DisposableEffect(ringingNow, resumed) {
        if (ringingNow && resumed && CallCenter.deviceIdle(ctx)) { CallCenter.coverShown = true; CallCenter.refreshNotes(ctx) }
        onDispose { if (CallCenter.coverShown) { CallCenter.coverShown = false; CallCenter.refreshNotes(ctx) } }
    }
    androidx.activity.compose.BackHandler {
        // During a call Back puts the window away and the call goes on; after it, Back closes the screen.
        if (live) activity.moveTaskToBack(true) else { CallCenter.ended.value = null; onDone(false) }
    }
    // While another number is being dialled the Phone app shows instead; Back returns to the call.
    val adding = CallCenter.adding.value && live
    androidx.activity.compose.BackHandler(enabled = adding) { CallCenter.adding.value = false }
    // The colours follow the window's live palette; they are also kept for the small call pill and the ring screens, and the status and navigation icons are made to suit them.
    androidx.compose.runtime.SideEffect { savePalette(ctx, palette) }
    LaunchedEffect(palette.isDark) {
        val c = androidx.core.view.WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        c.isAppearanceLightStatusBars = !palette.isDark
        c.isAppearanceLightNavigationBars = !palette.isDark
    }
    CompositionLocalProvider(LocalPalette provides palette, androidx.compose.foundation.LocalIndication provides NoIndication) {
        if (adding) {
            // A floating way back to the call, over the keypad.
            Box(Modifier.fillMaxSize().statusBarsPadding().padding(top = 8.dp), contentAlignment = Alignment.TopCenter) {
                Pill("BACK TO CALL", palette.tiles[0], palette.ink, Modifier, height = 40) { CallCenter.adding.value = false }
            }
        } else Box(Modifier.fillMaxSize()) {
            CallScreen(onClose = { CallCenter.ended.value = null; onDone(false) }, onLeave = { CallCenter.ended.value = null; onDone(true) })
        }
    }
}

internal fun callClock(sec: Long): String {
    val h = sec / 3600
    val m = sec % 3600 / 60
    val s = sec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

@Composable
private fun CallScreen(onClose: () -> Unit, onLeave: () -> Unit) {
    val pal = LocalPalette.current
    CallCenter.rev.intValue
    val call = CallCenter.primary()
    val ended = CallCenter.ended.value
    // The finished call stays up for a while so it can be called back, texted or saved.
    LaunchedEffect(call == null, ended) {
        if (call == null) {
            delay(if (ended != null) 5_000 else 0)
            onClose()
        }
    }
    if (call == null) {
        CallEndedScreen(CallPrefs.of(LocalContext.current).layout, ended, onClose, onLeave)
        return
    }
    ActiveCall(call, onClose, onLeave)
}

/** True when the two calls are already one: one is in the conference of the other, or both are in the same conference. */
private fun joined(a: Call, b: Call): Boolean =
    a.parent === b || b.parent === a || (a.parent != null && a.parent === b.parent) || a in b.children || b in a.children

@Composable
private fun ActiveCall(call: Call, onClose: () -> Unit, onLeave: () -> Unit) {
    val pal = LocalPalette.current
    val ctx = LocalContext.current
    val cp = CallPrefs.of(ctx)
    // A call keeps its own state, which Compose cannot see. Reading the counter here redraws this screen whenever any call changes.
    CallCenter.rev.intValue
    val conf = call.details.hasProperty(Call.Details.PROPERTY_CONFERENCE)
    val m = if (conf) CallMeta("", false, "Conference · ${call.children.size}", null, null, true, null, null, false) else CallCenter.meta[call]
    // Calls already joined to this one (in the same conference) are part of it, not other calls to swap with or merge.
    val others = CallCenter.visible().filter { it !== call && !joined(call, it) }
    val audio = CallCenter.audio.value
    val state = call.callState
    val ringing = state == Call.STATE_RINGING
    val video = VideoProfile.isVideo(CallCenter.videoStateOf(call))
    val route = audio?.route ?: CallAudioState.ROUTE_EARPIECE
    val speaker = route == CallAudioState.ROUTE_SPEAKER
    val muted = audio?.isMuted == true
    val land = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }

    val accent = pal.all.getOrNull(cp.accent) ?: pal.tiles[0]
    val onAccent = pal.ink
    val layout = cp.layout.takeIf { it in setOf("quiet", "tiles", "split", "orbit") } ?: "classic"
    // Tiles and Split use the contact's photo, blurred, as their colour; without a photo they keep the plain look.
    val blur = if (layout == "tiles" || layout == "split") rememberBlurredPhoto(m?.photoFull ?: m?.photo) else null
    // A video call shows the video layer from the moment it is dialled, so the camera and the picture are ready the instant the other side answers.
    val wasVideo = remember(call) { booleanArrayOf(false) }
    val videoLive = video && (state == Call.STATE_ACTIVE || state == Call.STATE_DIALING || state == Call.STATE_CONNECTING)
    if (videoLive) wasVideo[0] = true
    // While a video call is hanging up the phone already reports it as voice only; keeping the video look avoids a flash of the voice screen before the call-ended one.
    val videoUp = videoLive || (wasVideo[0] && (state == Call.STATE_DISCONNECTING || state == Call.STATE_DISCONNECTED))

    var keys by remember { mutableStateOf(false) }
    // The picture is either in the screen's own spot (a tile, a block, a framed square), or behind everything: always so in Quiet and when sideways,
    // while the keypad is open, and when it has been tapped open to the whole screen.
    var fullVideo by remember { mutableStateOf(false) }
    LaunchedEffect(videoUp) { if (!videoUp) fullVideo = false }
    val showFull = videoUp && fullVideo && !keys
    val rootFeed = videoUp && (land || layout == "quiet" || fullVideo || keys)
    val fg = if (rootFeed || (layout == "split" && blur != null)) Color.White else pal.onGround

    var typed by remember { mutableStateOf("") }
    var routes by remember { mutableStateOf(false) }
    var declines by remember { mutableStateOf(false) }
    var front by remember { mutableStateOf(true) }

    // The screen goes dark against the ear, as with any phone call.
    val wantProximity = cp.proximity && !ringing && !video && !speaker && route != CallAudioState.ROUTE_BLUETOOTH && route != CallAudioState.ROUTE_WIRED_HEADSET &&
        (state == Call.STATE_ACTIVE || state == Call.STATE_DIALING || state == Call.STATE_CONNECTING)
    DisposableEffect(wantProximity) {
        val pm = ctx.getSystemService(PowerManager::class.java)
        val lock = if (wantProximity && pm != null && pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK)) pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "koma:call") else null
        try { lock?.acquire() } catch (e: Exception) { }
        onDispose { try { if (lock?.isHeld == true) lock.release() } catch (e: Exception) { } }
    }

    val seconds by produceState(0L, call) {
        while (true) {
            val t = call.details.connectTimeMillis
            value = if (t > 0) (System.currentTimeMillis() - t) / 1000 else 0L
            delay(500)
        }
    }

    val cameraOk = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    var cameraGranted by remember { mutableStateOf(cameraOk) }
    var afterCamera by remember { mutableStateOf<(() -> Unit)?>(null) }
    val cameraAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        cameraGranted = ok
        val a = afterCamera
        afterCamera = null
        if (ok) a?.invoke()
    }
    fun withCamera(go: () -> Unit) { if (cameraGranted) go() else { afterCamera = go; cameraAsk.launch(Manifest.permission.CAMERA) } }
    LaunchedEffect(video, state, cameraGranted) { if (videoUp && !cameraGranted) cameraAsk.launch(Manifest.permission.CAMERA) }

    // Recording goes through the microphone, so it asks for that once.
    var micGranted by remember { mutableStateOf(androidx.core.content.ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) }
    fun startRec() {
        if (!CallRecorder.start(ctx, m?.title ?: "Call")) android.widget.Toast.makeText(ctx, "Could not start recording", android.widget.Toast.LENGTH_SHORT).show()
        else if (!speaker) android.widget.Toast.makeText(ctx, "Turn on Speaker so the other person is recorded too", android.widget.Toast.LENGTH_LONG).show()
    }
    val micAsk = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> micGranted = ok; if (ok) startRec() }
    val recOn = CallRecorder.recording.value
    val recSecs by produceState(0L, recOn) {
        while (recOn) { value = (System.currentTimeMillis() - CallRecorder.since.longValue) / 1000L; delay(1000L) }
    }

    val canMerge = others.isNotEmpty()
    val simTitle = remember(call) { PhoneSims.titleOf(ctx, call.details.accountHandle) }
    val stateText = when (state) {
        Call.STATE_RINGING -> if (video) "INCOMING VIDEO CALL" else "INCOMING CALL"
        Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_PULLING_CALL -> "CALLING…"
        Call.STATE_HOLDING -> "ON HOLD"
        Call.STATE_ACTIVE -> if (seconds > 0) callClock(seconds) else "CONNECTING…"
        else -> "ENDING…"
    }.let { t -> simTitle?.let { "$t · ${it.uppercase()}" } ?: t }

    Box(
        Modifier.fillMaxSize().background(pal.ground).then(
            if (layout != "quiet" || rootFeed) Modifier else Modifier.drawBehind {
                drawRect(
                    Brush.radialGradient(
                        listOf(accent.copy(alpha = 0.22f), (pal.tiles.getOrNull(1) ?: accent).copy(alpha = 0.08f), Color.Transparent),
                        center = androidx.compose.ui.geometry.Offset(size.width * 0.3f, size.height * 0.3f), radius = size.width * 1.05f,
                    ),
                )
            },
        ),
    ) {
        if (layout == "split" && blur != null && !rootFeed) {
            Image(blur, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)))
        }
        // One picture that is moved between its places, so the video keeps playing while it goes full screen.
        val feed = remember(call) { movableContentOf { md: Modifier, st: FeedStyle, fr: Boolean, gr: Boolean -> VideoFeed(call, md, st, fr, gr) } }
        if (rootFeed) feed(Modifier.fillMaxSize().tap { fullVideo = !fullVideo && !keys }, FeedFull, front, cameraGranted)
        androidx.activity.compose.BackHandler(showFull) { fullVideo = false }
        val panel = videoUp && !rootFeed

        val identity: @Composable (Modifier) -> Unit = { mod ->
            val inVideo = videoUp
            if (panel) VideoPanel(
                layout, if (layout == "split") mod.bleed(18.dp) else mod, m, stateText, fg, accent, onAccent,
                if (state == Call.STATE_ACTIVE || state == Call.STATE_HOLDING) (seconds % 60).toInt() else null, { fullVideo = true },
            ) { md, st -> feed(md, st, front, cameraGranted) } else {
            val pulse = state == Call.STATE_RINGING || state == Call.STATE_DIALING || state == Call.STATE_CONNECTING
            when (layout) {
                "quiet" -> IdentityQuiet(mod, m, stateText, fg, accent, cp.infoCard, compact = inVideo)
                "tiles" -> IdentityTiles(mod, m, stateText, fg, accent, onAccent, cp.infoCard, showAvatar = !inVideo, compact = inVideo, blur = blur)
                "split" -> IdentitySplit(mod, m, stateText, fg, accent, cp.infoCard, compact = inVideo)
                "orbit" -> {
                    val running = state == Call.STATE_ACTIVE || state == Call.STATE_HOLDING
                    IdentityOrbit(
                        mod, m, stateText, if (running) callClock(seconds) else null, if (state == Call.STATE_HOLDING) "ON HOLD" else simTitle?.uppercase() ?: "IN CALL",
                        fg, accent, cp.infoCard, compact = inVideo || keys, size = if (land) 220.dp else 290.dp, tick = if (running) (seconds % 60).toInt() else null,
                    )
                }
                else -> Identity(mod, m, stateText, fg, accent, cp.infoCard, showAvatar = !inVideo, compact = inVideo, pulse = pulse)
            }
            }
        }
        // Split on a tall screen is built like the alarm and timer ones: the type on top, the actions as blocks edge to edge at the bottom.
        val splitFull = layout == "split" && !land
        // The recording chip, the other calls and the extra answer buttons: the same in every look; [showMessage] says whether the look has its own Message button.
        val extras: @Composable ColumnScope.(Boolean) -> Unit = { showMessage ->
                if (recOn) Row(
                    Modifier.align(Alignment.CenterHorizontally).clip(KomaCorner(12.dp)).background(Decline.copy(alpha = 0.18f)).padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(KomaCorner(3.dp)).background(Decline))
                    BasicText("RECORDING  " + callClock(recSecs), style = monoStyle(fg, 11, bold = true))
                }
                if (others.isNotEmpty()) others.forEach { o ->
                    val om = CallCenter.meta[o]
                    Row(
                        Modifier.fillMaxWidth().clip(KomaCorner(18.dp)).background(fg.copy(alpha = 0.12f)).padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            BasicText(if (o.callState == Call.STATE_RINGING) "WAITING" else if (o.callState == Call.STATE_HOLDING) "ON HOLD" else "IN CALL", style = monoStyle(fg.copy(alpha = 0.6f), 9, bold = true))
                            BasicText(om?.title ?: "Call", style = bodyStyle(fg, 15, medium = true), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        // Two connected calls, one of them on hold, can be joined into one conference; each new call can be joined to it in turn.
                        if ((o.callState == Call.STATE_HOLDING || o.callState == Call.STATE_ACTIVE) && (state == Call.STATE_HOLDING || state == Call.STATE_ACTIVE)) Pill("MERGE", fg.copy(alpha = 0.14f), fg, Modifier.padding(end = 6.dp), height = 34) {
                            CallCenter.merge(ctx, call)
                        }
                        if (o.callState == Call.STATE_HOLDING || o.callState == Call.STATE_ACTIVE) Pill("SWAP", accent, onAccent, height = 34) {
                            CallCenter.switchTo(ctx, o)
                        }
                    }
                }
                if (ringing) {
                    if (others.any { it.callState == Call.STATE_ACTIVE }) Pill("END CURRENT AND ANSWER", fg.copy(alpha = 0.14f), fg, Modifier.fillMaxWidth(), height = 44) {
                        others.firstOrNull { it.callState == Call.STATE_ACTIVE }?.disconnect()
                        CallCenter.answer(call)
                    }
                    if (showMessage || video) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (showMessage) Pill("MESSAGE", fg.copy(alpha = 0.14f), fg, Modifier.weight(1f), height = 44) { declines = true }
                        if (video) Pill("ANSWER WITHOUT VIDEO", fg.copy(alpha = 0.14f), fg, Modifier.weight(2f), height = 44) { CallCenter.answer(call, audioOnly = true) }
                    }
                }
        }
        val controls: @Composable (Modifier) -> Unit = { mod ->
            Column(mod, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                extras(true)
                if (ringing) {
                    when (layout) {
                        "tiles" -> AnswerBlocks(video, false, accent, onAccent, { CallCenter.answer(call) }) { CallCenter.reject(call) }
                        "split" -> if (land) AnswerBlocks(video, true, accent, onAccent, { CallCenter.answer(call) }) { CallCenter.reject(call) }
                        else -> AnswerSlide(video, onAnswer = { CallCenter.answer(call) }, onDecline = { CallCenter.reject(call) })
                    }
                } else if (keys) {
                    // The number typed so far, and the button that hides the keys again, in the look of the layout.
                    val shown = typed.takeLast(18)
                    when (layout) {
                        "quiet" -> BasicText(shown.ifEmpty { "KEYPAD" }, style = if (typed.isEmpty()) monoStyle(fg.copy(alpha = 0.4f), 11, bold = true) else dispStyle(fg, 40, -0.03f).copy(textAlign = TextAlign.Start), maxLines = 1, modifier = Modifier.fillMaxWidth().height(52.dp).padding(top = 6.dp))
                        "tiles" -> Box(Modifier.fillMaxWidth().height(64.dp).clip(KomaCorner(26.dp)).background(accent).padding(horizontal = 18.dp), contentAlignment = Alignment.CenterStart) {
                            BasicText(shown.ifEmpty { "KEYPAD" }, style = if (typed.isEmpty()) monoStyle(onAccent.copy(alpha = 0.6f), 11, bold = true) else dispStyle(onAccent, 30), maxLines = 1)
                        }
                        "split" -> SplitCell(if (typed.isEmpty()) "TAP THE KEYS" else "KEYPAD", shown.ifEmpty { "Keypad" }, fg.copy(alpha = 0.1f), fg, Modifier.fillMaxWidth().bleed(20.dp)) { }
                        "orbit" -> Box(Modifier.fillMaxWidth().height(56.dp).clip(KomaPill).border(1.5.dp, fg.copy(alpha = 0.3f), KomaPill).padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
                            BasicText(shown.ifEmpty { "KEYPAD" }, style = if (typed.isEmpty()) monoStyle(fg.copy(alpha = 0.4f), 11, bold = true) else dispStyle(fg, 26), maxLines = 1)
                        }
                        else -> Box(Modifier.fillMaxWidth().height(52.dp).clip(KomaCorner(20.dp)).background(fg.copy(alpha = 0.08f)).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                            BasicText(shown.ifEmpty { "KEYPAD" }, style = if (typed.isEmpty()) monoStyle(fg.copy(alpha = 0.4f), 11, bold = true) else dispStyle(fg, 28), maxLines = 1)
                        }
                    }
                    KeyPad(
                        keyHeight = if (land) 44.dp else 62.dp, ink = fg, tile = fg.copy(alpha = 0.1f), accent = accent, showLetters = !land, style = layout,
                        modifier = if (splitFull) Modifier.bleed(20.dp) else Modifier,
                        onDown = { call.playDtmfTone(it) }, onUp = { call.stopDtmfTone() },
                    ) { typed += it }
                    when (layout) {
                        "quiet" -> Pill("HIDE KEYPAD", Color.Transparent, fg.copy(alpha = 0.7f), Modifier.fillMaxWidth(), height = 44) { keys = false }
                        "tiles" -> OutlineAction("Hide keypad", KomaCorner(26.dp), 60.dp, 20, fg) { keys = false }
                        "split" -> SplitCell("BACK TO THE CALL", "Hide keypad", fg.copy(alpha = 0.1f), fg, Modifier.fillMaxWidth().then(if (splitFull) Modifier.bleed(20.dp) else Modifier)) { keys = false }
                        "orbit" -> OutlineAction("Hide keypad", KomaPill, 56.dp, 18, fg) { keys = false }
                        else -> Pill("HIDE KEYPAD", fg.copy(alpha = 0.14f), fg, Modifier.fillMaxWidth(), height = 46) { keys = false }
                    }
                    if (!splitFull) EndControl(layout, fg) { call.disconnect() }
                } else {
                    if (call.children.isNotEmpty()) call.children.forEach { c ->
                        val cm = CallCenter.meta[c]
                        Row(
                            Modifier.fillMaxWidth().clip(KomaCorner(18.dp)).background(fg.copy(alpha = 0.08f)).padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BasicText(cm?.title ?: "Call", style = bodyStyle(fg, 15, medium = true), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if ((c.details.callCapabilities and Call.Details.CAPABILITY_SEPARATE_FROM_CONFERENCE) != 0) Pill("SPLIT", fg.copy(alpha = 0.14f), fg, height = 32) { c.splitFromConference() }
                            Pill("DROP", Decline, Color.White, height = 32) { c.disconnect() }
                        }
                    }
                    val tone = fg.copy(alpha = 0.14f)
                    val videoOn = video && state == Call.STATE_ACTIVE
                    val btns = buildList<@Composable (Modifier) -> Unit> {
                        add { CallKey(layout, "mic", if (muted) "MUTED" else "MUTE", muted, true, accent, onAccent, fg, it) { CallCenter.setMuted(!muted) } }
                        add { CallKey(layout, "keypad", "KEYPAD", false, state == Call.STATE_ACTIVE || state == Call.STATE_DIALING || state == Call.STATE_CONNECTING || state == Call.STATE_HOLDING, accent, onAccent, fg, it) { keys = true } }
                        add {
                            val multi = audio != null && (audio.supportedRouteMask and (CallAudioState.ROUTE_BLUETOOTH or CallAudioState.ROUTE_WIRED_HEADSET)) != 0
                            CallKey(layout, if (route == CallAudioState.ROUTE_BLUETOOTH) "bt" else "volume", if (route == CallAudioState.ROUTE_BLUETOOTH) "BLUETOOTH" else "SPEAKER", speaker || route == CallAudioState.ROUTE_BLUETOOTH, true, accent, onAccent, fg, it) {
                                if (multi) routes = true else CallCenter.setRoute(if (speaker) CallAudioState.ROUTE_EARPIECE else CallAudioState.ROUTE_SPEAKER)
                            }
                        }
                        add {
                            val holdable = state == Call.STATE_HOLDING || (call.details.callCapabilities and Call.Details.CAPABILITY_HOLD) != 0
                            CallKey(layout, "pause", if (state == Call.STATE_HOLDING) "RESUME" else "HOLD", state == Call.STATE_HOLDING, holdable, accent, onAccent, fg, it) { if (state == Call.STATE_HOLDING) CallCenter.switchTo(ctx, call) else call.hold() }
                        }
                        add { CallKey(layout, "plus", "ADD CALL", false, true, accent, onAccent, fg, it) { CallCenter.adding.value = true; onLeave(); PhoneLaunch.open(ctx, "keypad", "") } }
                        if (canMerge) add {
                            CallKey(layout, "users", "MERGE", false, true, accent, onAccent, fg, it) {
                                CallCenter.merge(ctx, call)
                            }
                        } else add {
                            val can = call.videoCall != null && state == Call.STATE_ACTIVE
                            CallKey(layout, if (videoOn) "cam" else "vcam", if (videoOn) "VIDEO OFF" else "VIDEO", videoOn, can, accent, onAccent, fg, it) {
                                if (videoOn) CallCenter.requestVideo(call, VideoProfile.STATE_AUDIO_ONLY)
                                else withCamera { CallCenter.requestVideo(call, VideoProfile.STATE_BIDIRECTIONAL) }
                            }
                        }
                        if (videoOn) add { CallKey(layout, "refresh", "FLIP", false, true, accent, onAccent, fg, it) { front = !front } }
                    }
                    Column(Modifier.then(if (splitFull) Modifier.bleed(20.dp) else Modifier), verticalArrangement = Arrangement.spacedBy(if (splitFull) 2.dp else 12.dp)) {
                        btns.chunked(keyColumns(layout)).forEach { rowBtns ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(keyGap(layout))) {
                                rowBtns.forEach { b -> b(Modifier.weight(1f)) }
                                repeat(keyColumns(layout) - rowBtns.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                        // Recording sits under the grid as one slim bar, so the six buttons keep their even 3 by 2 shape.
                        if (state == Call.STATE_ACTIVE || state == Call.STATE_HOLDING) {
                            val toggleRec = { if (recOn) CallRecorder.stop() else if (micGranted) startRec() else micAsk.launch(Manifest.permission.RECORD_AUDIO) }
                            if (splitFull) SplitCell(if (recOn) "RECORDING" else "RECORD", if (recOn) "Stop recording" else "Record call", if (recOn) Decline else fg.copy(alpha = 0.1f), if (recOn) Color.White else fg, Modifier.fillMaxWidth(), true) { toggleRec() }
                            else Pill(
                                if (recOn) "STOP RECORDING" else "RECORD CALL", if (recOn) Decline else tone, if (recOn) Color.White else fg, Modifier.fillMaxWidth(), height = 46,
                            ) { toggleRec() }
                        }
                    }
                    if (!splitFull) EndControl(layout, fg) { call.disconnect() }
                }
            }
        }
        if (showFull) {
            VideoFullControls(layout, accent, onAccent, { front = !front }, { call.disconnect() }, Modifier.align(Alignment.BottomCenter))
        } else if (land) {
            Row(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(20.dp), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) {
                identity(Modifier.weight(1f))
                controls(Modifier.weight(1f))
            }
        } else if (ringing && layout in listOf("quiet", "tiles", "orbit")) {
            val reply = { declines = true }
            val no = { CallCenter.reject(call) }
            val yes = { CallCenter.answer(call) }
            when (layout) {
                "quiet" -> IncomingQuiet(m, stateText, video, accent, cp.infoCard, extras, reply, no, yes)
                "tiles" -> IncomingTiles(m, stateText, video, accent, blur, extras, no, yes)
                else -> IncomingOrbit(m, stateText, video, accent, cp.infoCard, extras, no, yes)
            }
        } else if (splitFull) {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 24.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    BasicText(if (video) "VIDEO CALL" else "CALL", style = monoStyle(fg, 12, bold = true))
                    Spacer(Modifier.weight(1f))
                    BasicText(android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date()).uppercase(), style = monoStyle(fg.copy(alpha = 0.6f), 11, bold = true))
                }
                identity(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 18.dp))
                controls(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 14.dp))
                if (ringing) {
                    SplitBlock(if (video) "VIDEO CALL · TAP TO REJECT" else "TAP TO REJECT", "Decline", Decline, pal.ink, 150.dp, false) { CallCenter.reject(call) }
                    SplitBlock(if (video) "VIDEO CALL · TAP TO PICK UP" else "TAP TO PICK UP", "Answer", accent, pal.ink, 150.dp, true) { CallCenter.answer(call) }
                } else SplitBlock("TAP TO HANG UP", "End call", Decline, pal.ink, 96.dp, true, 36) { call.disconnect() }
            }
        } else {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                identity(Modifier.weight(1f).fillMaxWidth())
                controls(Modifier.fillMaxWidth())
            }
        }

        if (routes) Sheet(onDismiss = { routes = false }) {
            val mask = audio?.supportedRouteMask ?: 0
            BasicText("AUDIO OUTPUT", style = monoStyle(pal.onGround.copy(alpha = 0.6f), 10, bold = true))
            listOf(
                CallAudioState.ROUTE_EARPIECE to "Phone", CallAudioState.ROUTE_WIRED_HEADSET to "Headset",
                CallAudioState.ROUTE_BLUETOOTH to "Bluetooth", CallAudioState.ROUTE_SPEAKER to "Speaker",
            ).filter { mask and it.first != 0 }.forEach { (r, label) ->
                Row(
                    Modifier.fillMaxWidth().clip(KomaCorner(16.dp)).background(if (r == route) accent else surfaceColor(0.1f)).clickable { CallCenter.setRoute(r); routes = false }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BasicText(label, style = bodyStyle(if (r == route) onAccent else pal.onGround, 16, medium = true), modifier = Modifier.weight(1f))
                    if (r == route) Glyph("check", onAccent, 20.dp, 2.4f)
                }
            }
        }
        if (declines) Sheet(onDismiss = { declines = false }) {
            BasicText("DECLINE WITH A MESSAGE", style = monoStyle(pal.onGround.copy(alpha = 0.6f), 10, bold = true))
            cp.declines.forEach { msg ->
                Box(
                    Modifier.fillMaxWidth().clip(KomaCorner(16.dp)).background(surfaceColor(0.1f)).clickable { declines = false; CallCenter.reject(call, msg) }.padding(horizontal = 16.dp, vertical = 14.dp),
                ) { BasicText(msg, style = bodyStyle(pal.onGround, 15)) }
            }
            Pill("DECLINE WITHOUT MESSAGE", Decline, Color.White, Modifier.fillMaxWidth(), height = 46) { declines = false; CallCenter.reject(call) }
        }
        val up = CallCenter.upgrade.value
        if (up != null && up.first === call) Sheet(onDismiss = { }) {
            BasicText("${m?.title ?: "They"} WANT TO SWITCH TO VIDEO".uppercase(), style = monoStyle(pal.onGround, 11, bold = true))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("NOT NOW", surfaceColor(0.14f), pal.onGround, Modifier.weight(1f), height = 48) {
                    CallCenter.answerVideo(call, VideoProfile(VideoProfile.STATE_AUDIO_ONLY))
                    CallCenter.upgrade.value = null
                }
                Pill("ACCEPT", accent, onAccent, Modifier.weight(1f), height = 48) {
                    withCamera { CallCenter.answerVideo(call, up.second); CallCenter.upgrade.value = null }
                }
            }
        }
    }
}

@Composable
private fun Identity(mod: Modifier, m: CallMeta?, stateText: String, fg: Color, accent: Color, infoCard: Boolean, showAvatar: Boolean, compact: Boolean, pulse: Boolean) {
    Column(mod, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = if (compact) Arrangement.Top else Arrangement.Center) {
        Row(
            Modifier.clip(KomaPill).background(fg.copy(alpha = 0.1f)).padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
            BasicText(stateText, style = monoStyle(fg.copy(alpha = 0.85f), 12, bold = true))
        }
        if (showAvatar) {
            Spacer(Modifier.height(18.dp))
            CallAvatar(m?.title ?: "", m?.photo, m?.photoFull, 128.dp, accent, pulse)
        }
        Spacer(Modifier.height(14.dp))
        BasicText(m?.title ?: "…", style = dispStyle(fg, if (compact) 26 else 38).copy(textAlign = TextAlign.Center), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (m != null && m.name.isNotBlank() && m.number.isNotBlank()) BasicText(m.number, style = bodyStyle(fg.copy(alpha = 0.7f), 16), modifier = Modifier.padding(top = 6.dp))
        if (m != null && m.region != null) BasicText(m.region.uppercase(), style = monoStyle(fg.copy(alpha = 0.5f), 10, bold = true), modifier = Modifier.padding(top = 8.dp))
        if (infoCard && m != null && !m.known && !m.hidden && !compact) InfoCard(m, fg)
    }
}

/** The contact's picture in a soft frame that follows the squircle, with rings spreading out while a call is ringing. */
@Composable
internal fun CallAvatar(name: String, photo: String?, full: String?, size: Dp, accent: Color, pulse: Boolean) {
    val t = rememberInfiniteTransition(label = "pulse")
    val k by t.animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Restart), label = "k")
    // Ringing shakes the tile in bursts, the way the alarm and timer ring screens do: a second of shaking, a second still.
    val ms by t.animateFloat(0f, 2000f, infiniteRepeatable(tween(2000, easing = LinearEasing), RepeatMode.Restart), label = "shake")
    val shake = if (pulse && ms < 1000f) kotlin.math.sin(ms / 55f) * 9f else 0f
    val frame = size + 12.dp
    val room = frame + 64.dp
    Box(Modifier.size(room), contentAlignment = Alignment.Center) {
        if (pulse) repeat(2) { i ->
            val f = (k + i * 0.5f) % 1f
            val s = frame + 64.dp * f
            Box(Modifier.size(s).border(2.dp, accent.copy(alpha = (1f - f) * 0.45f), KomaCorner(s * 0.34f)))
        }
        Box(
            Modifier.size(frame).graphicsLayer { rotationZ = shake }.clip(KomaCorner(frame * 0.34f)).background(accent.copy(alpha = 0.22f)).border(1.5.dp, accent.copy(alpha = 0.55f), KomaCorner(frame * 0.34f)),
            contentAlignment = Alignment.Center,
        ) { Avatar(name, photo, size, full) }
    }
}

/** One slider for a ringing call, built like the alarm's: drag the knob right to answer, left to decline. */
@Composable
private fun AnswerSlide(video: Boolean, onAnswer: () -> Unit, onDecline: () -> Unit) {
    val pal = LocalPalette.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var w by remember { mutableIntStateOf(0) }
    val off = remember { Animatable(0f) }
    val knob = 64.dp
    val half = ((w - with(density) { (knob + 12.dp).toPx() }) / 2f).coerceAtLeast(1f)
    val yes by rememberUpdatedState(onAnswer)
    val no by rememberUpdatedState(onDecline)
    val p = (off.value / half).coerceIn(-1f, 1f)
    val a = abs(p)
    val armed = a >= 0.88f
    val tint = if (p >= 0) Accept else Decline
    val base = cardBg()
    val track = androidx.compose.ui.graphics.lerp(base, tint.copy(alpha = 0.45f).compositeOver(base), a)
    // A tick when the knob reaches the point where letting go answers or declines.
    androidx.compose.runtime.LaunchedEffect(armed) { if (armed) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) }
    val grow by androidx.compose.animation.core.animateFloatAsState(if (armed) 1.14f else 1f, androidx.compose.animation.core.spring(dampingRatio = 0.5f, stiffness = 500f), label = "knobGrow")
    // While nobody is touching it the knob nudges left and right, and arrows run towards each side, so it is clear it can be slid either way.
    val idle = rememberInfiniteTransition(label = "slideHint")
    val nudge by idle.animateFloat(-1f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1300, easing = androidx.compose.animation.core.FastOutSlowInEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "nudge")
    val run by idle.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1200, easing = androidx.compose.animation.core.LinearEasing)), label = "run")
    val hintPx = with(density) { 7.dp.toPx() }
    @Composable
    fun Arrows(char: String, reverse: Boolean) {
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(2) { i ->
                val f = ((if (reverse) run else 1f - run) + i / 2f) % 1f
                BasicText(char, style = monoStyle(pal.onGround, 18, bold = true), modifier = Modifier.graphicsLayer { alpha = (0.15f + 0.75f * f) * (1f - a) })
            }
        }
    }
    Box(
        Modifier.fillMaxWidth().height(76.dp).clip(Mid).background(track).onSizeChanged { w = it.width },
        contentAlignment = Alignment.Center,
    ) {
        Row(Modifier.align(Alignment.CenterStart).padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Arrows("\u2039", true)
            BasicText("DECLINE", style = monoStyle(pal.onGround, 12, bold = true), modifier = Modifier.graphicsLayer { alpha = 1f - a })
        }
        Row(Modifier.align(Alignment.CenterEnd).padding(end = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BasicText(if (video) "ANSWER VIDEO" else "ANSWER", style = monoStyle(pal.onGround, 12, bold = true), modifier = Modifier.graphicsLayer { alpha = 1f - a })
            Arrows("\u203a", false)
        }
        Box(
            Modifier.offset { IntOffset((off.value + if (a < 0.01f && !off.isRunning) nudge * hintPx else 0f).roundToInt(), 0) }
                .graphicsLayer { scaleX = grow; scaleY = grow }.size(knob).clip(KomaCorner(22.dp))
                .background(androidx.compose.ui.graphics.lerp(pal.onGround, tint, a))
                .dragAlong(off, -half, half, scope) { v ->
                    when {
                        v > half * 0.88f -> { yes(); true }
                        v < -half * 0.88f -> { no(); true }
                        else -> false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.graphicsLayer { rotationZ = if (p < 0) 135f * a else 0f }) {
                Glyph(if (video && p >= 0) "vcam" else "phone", androidx.compose.ui.graphics.lerp(pal.ground, Color.White, a), 28.dp, 2.4f, filled = !(video && p >= 0))
            }
        }
    }
}

@Composable
internal fun CallBtn(glyph: String, label: String, on: Boolean, enabled: Boolean, shape: Shape, accent: Color, onAccent: Color, tone: Color, fg: Color, mod: Modifier, onClick: () -> Unit) {
    val ink = if (on) onAccent else fg
    Column(
        mod.height(84.dp).graphicsLayer { alpha = if (enabled) 1f else 0.38f }.clip(shape).background(if (on) accent else tone)
            .border(1.dp, if (on) accent else fg.copy(alpha = 0.1f), shape).clickable(enabled = enabled, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        Glyph(glyph, ink, 28.dp, 2f)
        Spacer(Modifier.height(8.dp))
        BasicText(label, style = monoStyle(ink.copy(alpha = if (on) 0.9f else 0.7f), 9, bold = true), maxLines = 1)
    }
}

/** The other side's video fills the screen; your own camera sits small in a corner. */
/** What Koma knows about a number that is not a contact. */
@Composable
internal fun InfoCard(m: CallMeta, fg: Color) {
    val s = m.stats
    Column(
        Modifier.padding(top = 18.dp).clip(KomaCorner(20.dp)).background(fg.copy(alpha = 0.08f)).border(1.dp, fg.copy(alpha = 0.1f), KomaCorner(20.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicText("NOT IN YOUR CONTACTS", style = monoStyle(fg.copy(alpha = 0.65f), 10, bold = true))
        if (s == null) BasicText("Checking your call history…", style = bodyStyle(fg.copy(alpha = 0.6f), 13))
        else if (s.total == 0) BasicText("No earlier calls from this number", style = bodyStyle(fg.copy(alpha = 0.8f), 14))
        else BasicText(
            "${s.total} earlier call${if (s.total == 1) "" else "s"}" + if (s.missed + s.declined > 0) " · ${s.missed + s.declined} not answered" else "",
            style = bodyStyle(fg.copy(alpha = 0.8f), 14),
        )
        if (m.spam) Box(Modifier.padding(top = 4.dp).clip(KomaCorner(8.dp)).background(Decline).padding(horizontal = 8.dp, vertical = 4.dp)) {
            BasicText("LIKELY SPAM", style = monoStyle(Color.White, 9, bold = true))
        }
    }
}

// ---- Layouts: the call screen in the clock's ring styles -----------------------------------------

internal fun numberLine(m: CallMeta?) = if (m != null && m.name.isNotBlank() && m.number.isNotBlank()) m.number else null

/** Quiet: left-aligned, the name as the one big thing. */
@Composable
private fun IdentityQuiet(mod: Modifier, m: CallMeta?, stateText: String, fg: Color, accent: Color, infoCard: Boolean, compact: Boolean) {
    Column(mod, horizontalAlignment = Alignment.Start, verticalArrangement = if (compact) Arrangement.Top else Arrangement.Center) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(8.dp).clip(KomaPill).background(accent))
            BasicText(stateText, style = monoStyle(fg.copy(alpha = 0.7f), 12, bold = true))
        }
        Spacer(Modifier.height(18.dp))
        BasicText(m?.title ?: "…", style = dispStyle(fg, if (compact) 30 else 54, -0.04f).copy(textAlign = TextAlign.Start), maxLines = 3, overflow = TextOverflow.Ellipsis)
        numberLine(m)?.let { BasicText(it, style = bodyStyle(fg.copy(alpha = 0.7f), 16), modifier = Modifier.padding(top = 8.dp)) }
        if (m?.region != null) BasicText(m.region.uppercase(), style = monoStyle(fg.copy(alpha = 0.5f), 10, bold = true), modifier = Modifier.padding(top = 8.dp))
        if (infoCard && m != null && !m.known && !m.hidden && !compact) InfoCard(m, fg)
    }
}

/** Tiles: one big tile, filled with the contact's blurred photo when there is one and the accent colour when not, with the picture and name on it. */
@Composable
private fun IdentityTiles(mod: Modifier, m: CallMeta?, stateText: String, fg: Color, accent: Color, onAccent: Color, infoCard: Boolean, showAvatar: Boolean, compact: Boolean, blur: ImageBitmap?) {
    val ink = if (blur != null) Color.White else onAccent
    Column(mod, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().weight(1f).clip(KomaCorner(28.dp)).background(accent)) {
            if (blur != null) {
                Image(blur, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = androidx.compose.ui.graphics.FilterQuality.High)
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.3f)))
            }
            if (showAvatar) Box(Modifier.padding(20.dp).size(80.dp).clip(KomaCorner(26.dp)), contentAlignment = Alignment.Center) { Avatar(m?.title ?: "", m?.photo, 80.dp, m?.photoFull) }
            Column(Modifier.align(Alignment.BottomStart).padding(start = 22.dp, end = 22.dp, bottom = 24.dp)) {
                BasicText(stateText, style = monoStyle(ink.copy(alpha = 0.8f), 12, bold = true))
                Spacer(Modifier.height(8.dp))
                BasicText(m?.title ?: "…", style = dispStyle(ink, if (compact) 28 else 46, -0.04f).copy(textAlign = TextAlign.Start), maxLines = 2, overflow = TextOverflow.Ellipsis)
                numberLine(m)?.let { BasicText(it, style = bodyStyle(ink.copy(alpha = 0.8f), 15), modifier = Modifier.padding(top = 4.dp)) }
                if (m?.region != null) BasicText(m.region.uppercase(), style = monoStyle(ink.copy(alpha = 0.65f), 10, bold = true), modifier = Modifier.padding(top = 6.dp))
            }
        }
        if (infoCard && m != null && !m.known && !m.hidden && !compact) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { InfoCard(m, fg) }
    }
}

/** Split: centred, big type, the colour left to the blocks below. */
@Composable
private fun IdentitySplit(mod: Modifier, m: CallMeta?, stateText: String, fg: Color, accent: Color, infoCard: Boolean, compact: Boolean) {
    Column(mod, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = if (compact) Arrangement.Top else Arrangement.Center) {
        BasicText(stateText, style = monoStyle(accent, 13, bold = true))
        Spacer(Modifier.height(18.dp))
        // A long number has no spaces to break at, so the type gets smaller with it instead of wrapping in the middle.
        val title = m?.title ?: "…"
        val size = if (compact) 30 else if (' ' in title) 52 else (52 - (title.length - 8).coerceAtLeast(0) * 3).coerceIn(32, 52)
        BasicText(title, style = dispStyle(fg, size, -0.04f).copy(textAlign = TextAlign.Center), maxLines = 3, softWrap = ' ' in title, overflow = TextOverflow.Ellipsis)
        numberLine(m)?.let { BasicText(it, style = bodyStyle(fg.copy(alpha = 0.7f), 16), modifier = Modifier.padding(top = 8.dp)) }
        if (m?.region != null) BasicText(m.region.uppercase(), style = monoStyle(fg.copy(alpha = 0.5f), 10, bold = true), modifier = Modifier.padding(top = 8.dp))
        if (infoCard && m != null && !m.known && !m.hidden && !compact) InfoCard(m, fg)
    }
}

/**
 * Orbit for a call: like the alarm's, the time sits inside a ring of sixty ticks, one more lit each second. Here the time is how long the
 * call has run; while it rings the ring sweeps round and says what is happening. The contact is below, picture and name together.
 */
@Composable
private fun IdentityOrbit(mod: Modifier, m: CallMeta?, stateText: String, timer: String?, tag: String, fg: Color, accent: Color, infoCard: Boolean, compact: Boolean, size: Dp, tick: Int?) {
    val sweep by rememberInfiniteTransition(label = "orbit").animateFloat(0f, 60f, infiniteRepeatable(tween(3000, easing = LinearEasing)), label = "sweep")
    val lit = tick ?: sweep.toInt()
    Column(mod, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = if (compact) Arrangement.Top else Arrangement.Center) {
        if (!compact) Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            OrbitTicks(lit + 1, accent, fg.copy(alpha = 0.16f), Modifier.fillMaxSize(), 18.dp, 12.dp)
            Column(Modifier.padding(horizontal = size * 0.16f), horizontalAlignment = Alignment.CenterHorizontally) {
                if (timer != null) {
                    BasicText(timer, style = dispStyle(fg, if (timer.length <= 5) 60 else 44, -0.05f), maxLines = 1, softWrap = false)
                    BasicText(tag, style = monoStyle(accent, 11, bold = true), modifier = Modifier.padding(top = 8.dp), maxLines = 1)
                } else BasicText(stateText, style = monoStyle(accent, 13, bold = true).copy(textAlign = TextAlign.Center), maxLines = 3)
            }
        }
        Spacer(Modifier.height(if (compact) 0.dp else 20.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!compact) Avatar(m?.title ?: "", m?.photo, 60.dp, m?.photoFull)
            Column {
                BasicText(m?.title ?: "…", style = dispStyle(fg, if (compact) 26 else 30).copy(textAlign = TextAlign.Start), maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (compact) BasicText(stateText, style = monoStyle(accent, 12, bold = true), modifier = Modifier.padding(top = 4.dp))
                numberLine(m)?.let { BasicText(it, style = bodyStyle(fg.copy(alpha = 0.7f), 15), modifier = Modifier.padding(top = 2.dp)) }
            }
        }
        if (infoCard && m != null && !m.known && !m.hidden && !compact) InfoCard(m, fg)
    }
}

/** A full-width block at the bottom of the Split call screen, built like the alarm's: a mono line over a big word, flush left. */
@Composable
private fun SplitBlock(sub: String, title: String, fill: Color, ink: Color, height: Dp, navPad: Boolean, titleSize: Int = 52, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(fill).clickable(onClick = onClick).then(if (navPad) Modifier.navigationBarsPadding() else Modifier).height(height).padding(start = 28.dp, bottom = if (height < 120.dp) 18.dp else 24.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        BasicText(sub, style = monoStyle(ink.copy(alpha = 0.65f), 11, bold = true))
        BasicText(title, style = dispStyle(ink, titleSize), maxLines = 1)
    }
}

/** Answering a ringing call with two blocks: side by side (tiles) or one above the other (split). */
@Composable
private fun AnswerBlocks(video: Boolean, stacked: Boolean, accent: Color, onAccent: Color, onAnswer: () -> Unit, onDecline: () -> Unit) {
    val answer = if (video) "ANSWER VIDEO" else "ANSWER"
    if (stacked) Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        CallAction(answer, "TAP TO PICK UP", if (video) "vcam" else "phone", false, true, accent, onAccent, Modifier.fillMaxWidth().height(88.dp), onAnswer)
        CallAction("DECLINE", "TAP TO REJECT", "phone", true, true, Decline, Color.White, Modifier.fillMaxWidth().height(88.dp), onDecline)
    } else Row(Modifier.fillMaxWidth().height(108.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CallAction("DECLINE", "", "phone", true, false, Decline, Color.White, Modifier.weight(1f).fillMaxSize(), onDecline)
        CallAction(answer, "", if (video) "vcam" else "phone", false, false, accent, onAccent, Modifier.weight(1.3f).fillMaxSize(), onAnswer)
    }
}

/** An answer or decline block: a small squircle chip with the phone on it beside (or above) the label, and a gentle press. */
@Composable
private fun CallAction(title: String, sub: String, glyph: String, hangUp: Boolean, row: Boolean, fill: Color, ink: Color, modifier: Modifier, onClick: () -> Unit) {
    val press = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(if (down) 0.97f else 1f, androidx.compose.animation.core.tween(120), label = "callAction")
    val chip: @Composable () -> Unit = {
        Box(Modifier.size(44.dp).clip(KomaCorner(16.dp)).background(ink.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Box(Modifier.graphicsLayer { rotationZ = if (hangUp) 135f else 0f }) { Glyph(glyph, ink, 24.dp, 2.2f, filled = glyph == "phone") }
        }
    }
    val label: @Composable (Alignment.Horizontal) -> Unit = { h ->
        Column(horizontalAlignment = h) {
            BasicText(title, style = dispStyle(ink, 22), maxLines = 1)
            if (sub.isNotEmpty()) BasicText(sub, style = monoStyle(ink.copy(alpha = 0.65f), 9, bold = true), modifier = Modifier.padding(top = 2.dp))
        }
    }
    Box(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale }.clip(KomaCorner(28.dp)).background(fill)
            .clickable(interactionSource = press, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (row) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) { chip(); label(Alignment.Start) }
        else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) { chip(); label(Alignment.CenterHorizontally) }
    }
}

/** Ending a call, in the layout's own style: the slider for classic and quiet, a tap for the rest. */
@Composable
private fun EndControl(layout: String, fg: Color, onEnd: () -> Unit) {
    val pal = LocalPalette.current
    when (layout) {
        "tiles" -> OutlineAction("END CALL", Mid, 84.dp, 28, fg, Decline, "close")  { onEnd() }
        "split" -> CallAction("END CALL", "TAP TO HANG UP", "phone", true, true, Decline, Color.White, Modifier.fillMaxWidth().height(88.dp), onEnd)
        "orbit" -> OutlineAction("END CALL", KomaPill, 64.dp, 20, fg) { onEnd() }
        else -> SlideTrack("SLIDE TO END CALL", "close", reverse = false, knobBg = pal.onGround, knobInk = pal.ground, onDone = onEnd)
    }
}
