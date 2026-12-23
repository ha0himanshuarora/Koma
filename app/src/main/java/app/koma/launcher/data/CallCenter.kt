package app.koma.launcher.data

import app.koma.launcher.R

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.Connection
import android.telecom.InCallService
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import app.koma.launcher.KomaAppActivity
import app.koma.launcher.ui.komaAppIntent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** The state of a call (ringing, dialling, active, holding…). The system moved it to the call's details on newer phones. */
val Call.callState: Int
    @Suppress("DEPRECATION")
    get() = if (Build.VERSION.SDK_INT >= 31) details.state else state

/** What Koma knows about the other end of a call. [stats] and [spam] come from the call log and only exist for numbers that are not contacts. */
data class CallMeta(
    val number: String,
    val hidden: Boolean,
    val name: String,
    val photo: String?,
    val photoFull: String?,
    val known: Boolean,
    val region: String?,
    val stats: CallStats?,
    val spam: Boolean,
) {
    val title: String get() = name.ifBlank { if (hidden) "Private number" else number }
}

/** The call that has just finished, shown for a moment before the call screen closes. */
class Ended(val title: String, val seconds: Long, val at: Long, val number: String = "", val known: Boolean = false, val photo: String? = null, val photoFull: String? = null)

/**
 * The calls in progress, as the call screen and the notifications see them. The phone's call service feeds it; everything
 * that is read from a composable is Compose state, so the screen follows each change.
 */
object CallCenter {
    val calls = mutableStateListOf<Call>()
    val meta = mutableStateMapOf<Call, CallMeta>()
    /** Goes up whenever any call changes, so a screen that reads it redraws. */
    val rev = mutableIntStateOf(0)
    val audio = mutableStateOf<CallAudioState?>(null)
    val ended = mutableStateOf<Ended?>(null)
    /** The person left the call screen to dial another number; it comes back with the next call or from the bar over the keypad. */
    val adding = mutableStateOf(false)
    /** The other side asked to turn this call into a video call. */
    val upgrade = mutableStateOf<Pair<Call, VideoProfile>?>(null)
    /** The size of the other side's video, once known. */
    val peerSize = mutableStateOf(0 to 0)

    @Volatile var service: KomaInCallService? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    internal val main = Handler(Looper.getMainLooper())

    /** When a video call was asked for (the time), so that a call that comes up as voice only can say so. */
    @Volatile var videoAsked = 0L

    /** When the video call that was asked for connected (the time), or 0 while it is still ringing. */
    @Volatile var videoLive = 0L
    /** The number the video call was asked for, so only the call to that number is ever checked: other calls, voice ones included, are left alone. */
    @Volatile var videoNumber = ""
    /** Whether a video call that comes up as voice moves to Google Meet (false for "Carrier only", which only says what happened). */
    @Volatile var videoMeet = true

    /**
     * A video call that comes up as voice only (the SIM or network cannot do video, or the phone drops it) is not kept as a
     * quiet voice call: the voice call is ended and the same person is called on Google Meet video instead. If Meet is not
     * there the voice call stays and a message says why. While it rings, the call still shows the video that was asked for,
     * not what the network gives, so it is checked again once it connects and for a little while after, when the network drops video.
     */
    private fun checkVideoAsked(call: Call) {
        if (videoAsked == 0L) return
        if (!SmsLogic.same(call.details.handle?.schemeSpecificPart.orEmpty(), videoNumber)) return
        val now = System.currentTimeMillis()
        val state = call.callState
        // Ringing out can take a while, so the time after connecting is what counts once it has connected.
        if (state == Call.STATE_DISCONNECTED || (videoLive != 0L && now - videoLive > 20_000L) || (videoLive == 0L && now - videoAsked > 120_000L)) {
            videoAsked = 0L; videoLive = 0L
            return
        }
        if (state != Call.STATE_DIALING && state != Call.STATE_CONNECTING && state != Call.STATE_ACTIVE) return
        if (VideoProfile.isVideo(videoStateOf(call))) {
            if (state == Call.STATE_ACTIVE && videoLive == 0L) videoLive = now
            return
        }
        videoAsked = 0L
        videoLive = 0L
        val ctx = service?.applicationContext ?: return
        val number = call.details.handle?.schemeSpecificPart.orEmpty()
        if (!videoMeet) {
            toast(ctx, "Connected as a voice call. Carrier video needs both phones on the same network with video calling on")
            return
        }
        main.post {
            if (number.isNotBlank() && PhoneEdit.meetVideo(ctx, number)) {
                toast(ctx, "This SIM cannot do video here, so Meet is calling instead")
                call.disconnect()
            } else toast(ctx, "This SIM cannot do video here, and Google Meet is not installed")
        }
    }

    private fun bump() { main.post { rev.intValue++ } }

    /** A line for the phone's log (tag KomaVideo), so a video call that misbehaves can be traced afterwards. */
    internal fun vlog(msg: String) { android.util.Log.d("KomaVideo", msg) }

    /** Video state the phone reported after a switch, used until the call's own details catch up (some phones leave them stale). */
    private val lastVideo = HashMap<Call, Int>()
    private val videoOverride = mutableStateMapOf<Call, Pair<Int, Int>>()

    /** The video state to show: what the network last agreed to, otherwise what the call reports. */
    fun videoStateOf(call: Call): Int = videoOverride[call]?.first ?: call.details.videoState

    /** Asks the other side to switch to [state] (video, or voice only). The screen follows at once; phones that never update the call's own state still show the right one. */
    fun requestVideo(call: Call, state: Int) {
        vlog("request video $state (details ${call.details.videoState}, state ${call.callState})")
        val vc = call.videoCall
        if (vc == null) {
            vlog("no video call object yet")
            service?.let { toast(it.applicationContext, "Video isn't ready on this call yet. Try again in a moment") }
            return
        }
        vc.sendSessionModifyRequest(VideoProfile(state))
        videoOverride[call] = state to call.details.videoState
        bump()
    }

    /** How many times a failed switch to video has been asked again, per call. */
    private val retries = HashMap<Call, Int>()

    /** Answers the other side's request to switch, and shows what was agreed. */
    fun answerVideo(call: Call, profile: VideoProfile) {
        call.videoCall?.sendSessionModifyResponse(profile) ?: return
        videoOverride[call] = profile.videoState to call.details.videoState
        bump()
    }


    /** The call the screen is about: one that is ringing, else the one in use, else one on hold. */
    fun primary(): Call? {
        rev.intValue
        val shown = calls.filter { it.parent == null }
        return shown.firstOrNull { it.callState == Call.STATE_RINGING }
            ?: shown.firstOrNull { it.callState != Call.STATE_HOLDING && it.callState != Call.STATE_DISCONNECTED }
            ?: shown.firstOrNull()
    }

    /** True when the screen is off or the phone is locked: the moment for a full-screen call. While the phone is in use a notification is enough. */
    fun deviceIdle(ctx: Context): Boolean {
        val pm = ctx.getSystemService(android.os.PowerManager::class.java)
        val km = ctx.getSystemService(android.app.KeyguardManager::class.java)
        return pm?.isInteractive != true || km?.isKeyguardLocked == true
    }

    /**
     * Dialling the number of a call that is already up (from Recents, say, while in a call) would put that call on hold and ring the same
     * person again. Instead the call screen comes back. True when it did, so the caller stops there.
     */
    fun backToCallWith(ctx: Context, number: String): Boolean {
        val live = calls.firstOrNull { c ->
            c.parent == null && c.callState != Call.STATE_DISCONNECTED && c.callState != Call.STATE_DISCONNECTING &&
                SmsLogic.same(c.details.handle?.schemeSpecificPart.orEmpty(), number)
        } ?: return false
        showScreen(ctx)
        return true
    }

    /** The calls to list: people inside a conference are shown under the conference, not on their own. */
    fun visible(): List<Call> { rev.intValue; return calls.filter { it.parent == null } }

    private fun toast(ctx: Context, text: String) = main.post { android.widget.Toast.makeText(ctx, text, android.widget.Toast.LENGTH_SHORT).show() }

    /** Makes [target] the call in use. A call that is in use is put on hold first; if it cannot be held, it has to be ended instead. */
    fun switchTo(ctx: Context, target: Call) {
        val busy = visible().filter { it !== target && (it.callState == Call.STATE_ACTIVE || it.callState == Call.STATE_DIALING || it.callState == Call.STATE_CONNECTING) }
        for (b in busy) {
            if ((b.details.callCapabilities and Call.Details.CAPABILITY_HOLD) != 0) b.hold()
            else { toast(ctx, "The other call cannot be held yet. End it or wait."); return }
        }
        if (target.callState == Call.STATE_HOLDING) {
            if (busy.isEmpty()) target.unhold() else main.postDelayed({ target.unhold() }, 500)
        }
    }

    /**
     * Joins calls into a conference: the two calls in use, or a call and a conference already running (so a third and fourth person can be added in turn).
     * The network decides when this is possible, so a refusal is explained rather than ignored.
     */
    fun merge(ctx: Context, call: Call) {
        val all = visible()
        // A call that offers to merge does it itself (usually the one that is in use).
        val merger = (listOf(call) + all.filter { it !== call }).firstOrNull { (it.details.callCapabilities and Call.Details.CAPABILITY_MERGE_CONFERENCE) != 0 }
        if (merger != null) { merger.mergeConference(); return }
        // Otherwise any call that can be conferenced with another one.
        for (a in listOf(call) + all.filter { it !== call }) {
            val partner = a.conferenceableCalls.firstOrNull() ?: continue
            a.conference(partner)
            return
        }
        toast(ctx, "Both calls must be connected, one on hold. Your network may not allow conference calls.")
    }

    private val callback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) { if (state == Call.STATE_RINGING) rang.add(call); checkVideoAsked(call); bump(); service?.let { refreshNotes(it.applicationContext) } }
        override fun onDetailsChanged(call: Call, details: Call.Details) { if (details.videoState != lastVideo[call]) { vlog("details videoState ${lastVideo[call]} -> ${details.videoState} state=${call.callState}"); lastVideo[call] = details.videoState }; videoOverride[call]?.let { if (it.second != details.videoState) videoOverride.remove(call) }; checkVideoAsked(call); carrierNamed(call); bump() }
        override fun onVideoCallChanged(call: Call, videoCall: InCallService.VideoCall?) { videoCall?.let { watchVideo(call, it) }; bump() }
        override fun onConferenceableCallsChanged(call: Call, conferenceableCalls: MutableList<Call>) { bump() }
        override fun onChildrenChanged(call: Call, children: MutableList<Call>) { bump() }
    }

    /** The name the network gave a call from a number that is not a contact, if any. */
    private fun carrierName(call: Call): String {
        val d = call.details
        if (d.callerDisplayNamePresentation != TelecomManager.PRESENTATION_ALLOWED) return ""
        val n = d.callerDisplayName?.trim().orEmpty()
        return if (n.any { it.isLetter() }) n else ""
    }

    /** Saves a network-given name and shows it on the call when the number is not a contact. */
    private fun carrierNamed(call: Call) {
        val m = meta[call] ?: return
        if (m.known || m.hidden) return
        val n = carrierName(call)
        if (n.isEmpty() || n == m.name) return
        val ctx = service?.applicationContext ?: return
        CarrierNames.save(ctx, m.number, n)
        if (call.callState == Call.STATE_RINGING && CallPrefs.of(ctx).blockSpam && PhoneLogic.carrierSpam(n)) {
            call.reject(false, null)
            return
        }
        meta[call] = m.copy(name = n)
        refreshNotes(ctx)
    }

    private class VideoWatcher(val call: Call) : InCallService.VideoCall.Callback() {
        override fun onSessionModifyRequestReceived(videoProfile: VideoProfile) { vlog("request received ${videoProfile.videoState}"); main.post { upgrade.value = call to videoProfile } }
        override fun onSessionModifyResponseReceived(status: Int, requestedProfile: VideoProfile?, responseProfile: VideoProfile?) {
            // What the other side agreed to is what counts (it can be less than was asked, such as only sending); the status alone is unreliable on some phones.
            vlog("response status=$status asked=${requestedProfile?.videoState} got=${responseProfile?.videoState} details=${call.details.videoState}")
            val agreed = responseProfile?.videoState
            if (status == Connection.VideoProvider.SESSION_MODIFY_REQUEST_SUCCESS) {
                retries.remove(call)
                if (agreed != null) videoOverride[call] = agreed to call.details.videoState
            } else {
                // The switch did not happen, so the screen goes back to what the call really is rather than showing video that is not there.
                videoOverride.remove(call)
                val asked = requestedProfile?.videoState
                val tries = retries[call] ?: 0
                if (asked != null && tries < 2 && (status == Connection.VideoProvider.SESSION_MODIFY_REQUEST_FAIL || status == Connection.VideoProvider.SESSION_MODIFY_REQUEST_TIMED_OUT) && call.callState == Call.STATE_ACTIVE) {
                    retries[call] = tries + 1
                    main.postDelayed({ if (call.callState == Call.STATE_ACTIVE) requestVideo(call, asked) }, 1000L)
                } else {
                    retries.remove(call)
                    service?.let { toast(it.applicationContext, if (status == Connection.VideoProvider.SESSION_MODIFY_REQUEST_REJECTED_BY_REMOTE) "They did not accept video" else "Video did not start. Try again") }
                }
            }
            bump()
        }
        override fun onCallSessionEvent(event: Int) {}
        override fun onPeerDimensionsChanged(width: Int, height: Int) { vlog("peer size ${width}x$height"); main.post { peerSize.value = width to height } }
        override fun onCallDataUsageChanged(dataUsage: Long) {}
        override fun onVideoQualityChanged(videoQuality: Int) {}
        override fun onCameraCapabilitiesChanged(cameraCapabilities: VideoProfile.CameraCapabilities?) {}
    }

    private fun watchVideo(call: Call, vc: InCallService.VideoCall) {
        try { vc.registerCallback(VideoWatcher(call)) } catch (e: Exception) { }
    }

    fun added(svc: KomaInCallService, call: Call) {
        val ctx = svc.applicationContext
        val prefs = CallPrefs.of(ctx)
        val number = call.details.handle?.schemeSpecificPart.orEmpty()
        val hidden = number.isBlank()
        val ringing = call.callState == Call.STATE_RINGING
        vlog("added state=${call.callState} video=${call.details.videoState} hasVideo=${call.videoCall != null}")
        if (ringing && hidden && prefs.blockPrivate) {
            call.reject(false, null)
            return
        }
        @Suppress("DEPRECATION")
        audio.value = svc.callAudioState
        call.registerCallback(callback)
        checkVideoAsked(call)
        call.videoCall?.let { watchVideo(call, it) }
        ended.value = null
        adding.value = false
        if (calls.isEmpty()) screenShown = false
        meta[call] = CallMeta(number, hidden, "", null, null, false, PhoneLogic.region(number), null, false)
        if (ringing) rang.add(call)
        calls.add(call)
        bump()
        if (!ringing) showScreen(ctx)
        scope.launch {
            val found = lookup(ctx, number)
            main.post {
                if (call !in calls) return@post
                if (ringing && call.callState == Call.STATE_RINGING && !found.known && !hidden && prefs.blockUnknown) {
                    call.reject(false, null)
                    return@post
                }
                meta[call] = found
                carrierNamed(call)
                refreshNotes(ctx)
                if (ringing && deviceIdle(ctx)) showScreen(ctx)
                bump()
            }
            if (!found.known && !found.hidden) {
                val full = withStats(ctx, found)
                main.post {
                    if (call in calls) { meta[call] = full.copy(name = meta[call]?.name.orEmpty().ifEmpty { full.name }); bump() }
                }
            }
        }
        if (!ringing) refreshNotes(ctx)
    }

    fun removed(svc: KomaInCallService, call: Call) {
        val ctx = svc.applicationContext
        if (call !in calls) return
        val m = meta[call]
        val connected = call.details.connectTimeMillis
        val secs = if (connected > 0) (System.currentTimeMillis() - connected) / 1000 else 0L
        call.unregisterCallback(callback)
        calls.remove(call)
        meta.remove(call)
        videoOverride.remove(call)
        retries.remove(call)
        lastVideo.remove(call)
        vlog("removed cause=${call.details.disconnectCause} video=${call.details.videoState}")
        // A call that rang and was never picked up (missed, declined, dropped by the caller) just ends: no page to say so.
        val incoming = rang.remove(call) || (Build.VERSION.SDK_INT >= 29 && call.details.callDirection == Call.Details.DIRECTION_INCOMING)
        val missed = incoming && connected <= 0
        if (calls.isEmpty()) { CallRecorder.stop(); CallPill.hide(); adding.value = false }
        if (calls.isEmpty() && screenShown && !missed) {
            ended.value = Ended(m?.title.orEmpty(), secs, System.currentTimeMillis(), m?.number.orEmpty(), m?.known == true, m?.photo, m?.photoFull)
        }
        bump()
        refreshNotes(ctx)
    }

    /** Opens the call screen over whatever is on the phone, or over the lock screen. */
    fun showScreen(ctx: Context, answer: Boolean = false) {
        CallPill.hide()
        try {
            ctx.startActivity(CallNotes.screenIntent(ctx).also { if (answer) it.putExtra(KomaAppActivity.EXTRA_ANSWER, true) })
        } catch (e: Exception) {
        }
    }

    // ---- actions the screen and the notifications share ----------------------------------------------------

    fun answer(call: Call, audioOnly: Boolean = false) {
        val v = if (audioOnly) VideoProfile.STATE_AUDIO_ONLY else call.details.videoState
        call.answer(v)
    }

    fun reject(call: Call, message: String? = null) = call.reject(message != null, message)

    @Suppress("DEPRECATION")
    fun setMuted(on: Boolean) { service?.setMuted(on) }

    @Suppress("DEPRECATION")
    fun setRoute(route: Int) { service?.setAudioRoute(route) }

    /** The sound output the call would move to next: phone, Bluetooth, headset, then speaker, going round; null when nothing else is available. */
    @Suppress("DEPRECATION")
    fun nextRoute(): Int? {
        val a = audio.value ?: return null
        val order = listOf(CallAudioState.ROUTE_EARPIECE, CallAudioState.ROUTE_BLUETOOTH, CallAudioState.ROUTE_WIRED_HEADSET, CallAudioState.ROUTE_SPEAKER)
            .filter { (a.supportedRouteMask and it) != 0 }
        if (order.size < 2) return null
        val i = order.indexOf(a.route)
        return order[(i + 1) % order.size]
    }

    @Suppress("DEPRECATION")
    fun routeName(route: Int): String = when (route) {
        CallAudioState.ROUTE_BLUETOOTH -> "Bluetooth"
        CallAudioState.ROUTE_WIRED_HEADSET -> "Headset"
        CallAudioState.ROUTE_SPEAKER -> "Speaker"
        else -> "Phone"
    }

    // ---- who is calling ------------------------------------------------------------------------------------

    private fun lookup(ctx: Context, number: String): CallMeta {
        val region = PhoneLogic.region(number)
        if (number.isBlank()) return CallMeta("", true, "", null, null, false, null, null, false)
        var name = ""
        var photo: String? = null
        var full: String? = null
        var key: String? = null
        try {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            ctx.contentResolver.query(
                uri,
                arrayOf(ContactsContract.Contacts.DISPLAY_NAME, ContactsContract.Contacts.PHOTO_THUMBNAIL_URI, ContactsContract.Contacts.PHOTO_URI, ContactsContract.Contacts.LOOKUP_KEY),
                null, null, null,
            )?.use { c ->
                if (c.moveToFirst()) { name = c.getString(0) ?: ""; photo = c.getString(1); full = c.getString(2); key = c.getString(3) }
            }
        } catch (e: Exception) {
        }
        key?.let { k -> PhoneEdit.localUri(ctx, k)?.let { photo = it; full = it } }
        return CallMeta(number, false, name, photo, full, name.isNotBlank(), region, null, false)
    }

    private fun withStats(ctx: Context, m: CallMeta): CallMeta = try {
        val tail = PhoneData.tail(m.number)
        val s = PhoneLogic.stats(PhoneData.recents(ctx, 400).filter { PhoneData.tail(it.number) == tail })
        m.copy(stats = s, spam = PhoneLogic.looksSpammy(s, false))
    } catch (e: Exception) {
        m
    }

    // ---- notifications ----------------------------------------------------------------------------------

    /** True while the full call screen is up over a locked or sleeping phone: it already has Answer and Decline, so the notification stays away. */
    @Volatile var coverShown = false

    /** True once the call screen has actually been up for the current call. A call that only ever rang as a notification ends quietly instead of opening the screen to say so. */
    @Volatile var screenShown = false
    private val rang = mutableSetOf<Call>()

    fun refreshNotes(ctx: Context) {
        val ringing = calls.firstOrNull { it.parent == null && it.callState == Call.STATE_RINGING }
        if (ringing != null && !coverShown) CallNotes.incoming(ctx, ringing, meta[ringing]) else CallNotes.cancel(ctx, CallNotes.ID_IN)
        val live = calls.firstOrNull { it.parent == null && it.callState != Call.STATE_RINGING && it.callState != Call.STATE_DISCONNECTED }
        if (live != null) CallNotes.ongoing(ctx, live, meta[live])
        else {
            try { service?.stopForeground(android.app.Service.STOP_FOREGROUND_REMOVE) } catch (e: Exception) { }
            CallNotes.cancel(ctx, CallNotes.ID_ON)
        }
    }
}

/** The phone's call service: the system hands every call to it once Koma is the Phone app. The system plays the ringtone itself. */
class KomaInCallService : InCallService() {
    override fun onCreate() {
        super.onCreate()
        CallCenter.service = this
    }

    override fun onDestroy() {
        if (CallCenter.service === this) CallCenter.service = null
        super.onDestroy()
    }

    override fun onCallAdded(call: Call) = CallCenter.added(this, call)
    override fun onCallRemoved(call: Call) = CallCenter.removed(this, call)

    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun onCallAudioStateChanged(audioState: CallAudioState) {
        CallCenter.audio.value = audioState
        // Mute and the speaker button in the call notification show the current state.
        CallCenter.refreshNotes(applicationContext)
    }

    override fun onBringToForeground(showDialpad: Boolean) {
        // A ringing call while the phone is in use stays a notification; the screen opens when it is answered.
        if (CallCenter.calls.isEmpty()) return
        if (CallCenter.primary()?.callState == Call.STATE_RINGING && !CallCenter.deviceIdle(this)) return
        CallCenter.showScreen(this)
    }
}

/** Declining and hanging up from a notification. */
class CallActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            DECLINE -> CallCenter.calls.firstOrNull { it.callState == Call.STATE_RINGING }?.reject(false, null)
            HANGUP -> CallCenter.primary()?.disconnect()
            MUTE -> CallCenter.setMuted(CallCenter.audio.value?.isMuted != true)
            ROUTE -> CallCenter.nextRoute()?.let { CallCenter.setRoute(it) }
            UNHOLD -> CallCenter.primary()?.unhold()
        }
    }

    companion object {
        const val DECLINE = "app.koma.launcher.call.DECLINE"
        const val HANGUP = "app.koma.launcher.call.HANGUP"
        const val MUTE = "app.koma.launcher.call.MUTE"
        const val ROUTE = "app.koma.launcher.call.ROUTE"
        const val UNHOLD = "app.koma.launcher.call.UNHOLD"
    }
}

object CallNotes {
    const val CH_IN = "koma_call_incoming"
    const val CH_ON = "koma_call_ongoing"
    const val ID_IN = 7101
    const val ID_ON = 7102
    private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

    fun screenIntent(ctx: Context): Intent =
        komaAppIntent(ctx, "phone").putExtra(KomaAppActivity.EXTRA_CALL, true)

    private fun manager(ctx: Context): NotificationManager = ctx.getSystemService(NotificationManager::class.java)

    private fun channels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = manager(ctx)
        // The system rings by itself, so this channel only shows the call.
        nm.createNotificationChannel(NotificationChannel(CH_IN, "Incoming calls", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        })
        nm.createNotificationChannel(NotificationChannel(CH_ON, "Ongoing call", NotificationManager.IMPORTANCE_LOW).apply {
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        })
    }

    private fun send(ctx: Context, id: Int, n: android.app.Notification) {
        try { manager(ctx).notify(id, n) } catch (e: Exception) { }
    }

    fun cancel(ctx: Context, id: Int) {
        try { manager(ctx).cancel(id) } catch (e: Exception) { }
    }

    fun incoming(ctx: Context, call: Call, m: CallMeta?) {
        channels(ctx)
        val title = m?.title ?: "Incoming call"
        val person = Person.Builder().setName(title).setImportant(true).build()
        val open = PendingIntent.getActivity(ctx, 1, screenIntent(ctx), FLAGS)
        val answer = PendingIntent.getActivity(ctx, 2, Intent(ctx, app.koma.launcher.CallAnswerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION), FLAGS)
        val decline = PendingIntent.getBroadcast(ctx, 3, Intent(ctx, CallActionReceiver::class.java).setAction(CallActionReceiver.DECLINE), FLAGS)
        val video = VideoProfile.isVideo(call.details.videoState)
        fun build(styled: Boolean) = NotificationCompat.Builder(ctx, CH_IN)
            .setSmallIcon(R.drawable.ic_stat_phone)
            .setContentTitle(title)
            .setContentText(if (video) "Incoming video call" else "Incoming call")
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setFullScreenIntent(open, true)
            .addPerson(person)
            .also { if (styled) it.setStyle(NotificationCompat.CallStyle.forIncomingCall(person, decline, answer)) else it.addAction(0, "Decline", decline).addAction(0, "Answer", answer) }
            .build()
        try { send(ctx, ID_IN, build(true)) } catch (e: Exception) { send(ctx, ID_IN, build(false)) }
    }

    fun ongoing(ctx: Context, call: Call, m: CallMeta?) {
        channels(ctx)
        val title = m?.title ?: "Call"
        val person = Person.Builder().setName(title).build()
        val open = PendingIntent.getActivity(ctx, 4, screenIntent(ctx), FLAGS)
        val hangUp = PendingIntent.getBroadcast(ctx, 5, Intent(ctx, CallActionReceiver::class.java).setAction(CallActionReceiver.HANGUP), FLAGS)
        val connected = call.details.connectTimeMillis
        fun build(styled: Boolean, promoted: Boolean): android.app.Notification {
            val b = NotificationCompat.Builder(ctx, CH_ON)
                .setSmallIcon(R.drawable.ic_stat_phone)
                .setContentTitle(title)
                .setContentText(when (call.callState) {
                    Call.STATE_DIALING, Call.STATE_CONNECTING -> "Calling…"
                    Call.STATE_HOLDING -> "On hold"
                    else -> "Ongoing call"
                })
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(open)
                .addPerson(person)
            // Android 16 shows a call like this as a live notification: a chip in the status bar with the running time.
            if (promoted) b.addExtras(android.os.Bundle().apply { putBoolean("android.requestPromotedOngoing", true) })
            // The buttons a phone app shows: where the sound goes (Speaker, Bluetooth, Phone) and Mute, or Resume while on hold. Android allows
            // three buttons on a call notification, and Hang up is one of them.
            fun act(code: Int, action: String) = PendingIntent.getBroadcast(ctx, code, Intent(ctx, CallActionReceiver::class.java).setAction(action), FLAGS)
            val onHold = call.callState == Call.STATE_HOLDING
            val muted = CallCenter.audio.value?.isMuted == true
            if (styled) b.setStyle(NotificationCompat.CallStyle.forOngoingCall(person, hangUp)) else b.addAction(0, "Hang up", hangUp)
            CallCenter.nextRoute()?.let { b.addAction(0, CallCenter.routeName(it), act(6, CallActionReceiver.ROUTE)) }
            if (onHold) b.addAction(0, "Resume", act(8, CallActionReceiver.UNHOLD)) else b.addAction(0, if (muted) "Unmute" else "Mute", act(7, CallActionReceiver.MUTE))
            if (connected > 0 && call.callState == Call.STATE_ACTIVE) b.setUsesChronometer(true).setWhen(connected)
            return b.build()
        }
        // The richest version first; if the system refuses it (or it never shows), the next simpler one, down to the plain notification.
        val tries = listOf(true to true, true to false, false to false)
        fun attempt(i: Int) {
            val (styled, promoted) = tries[i]
            try {
                val n = build(styled, promoted)
                // A call-style notification is only shown in full (and as a status-bar chip) when it belongs to a foreground service, so the
                // call service holds it while a call is up.
                val svc = CallCenter.service
                var held = false
                if (svc != null && Build.VERSION.SDK_INT >= 29) {
                    try {
                        svc.startForeground(ID_ON, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_PHONE_CALL)
                        held = true
                    } catch (e: Exception) {
                        android.util.Log.w("KomaCall", "could not hold the call notification as a foreground service", e)
                    }
                }
                if (!held) manager(ctx).notify(ID_ON, n)
            } catch (e: Exception) {
                android.util.Log.w("KomaCall", "ongoing notification refused (styled=$styled promoted=$promoted)", e)
                if (i + 1 < tries.size) attempt(i + 1)
                return
            }
            // Some versions are accepted and then never shown: check a moment later, and only while the call is still going.
            if (i + 1 < tries.size) CallCenter.main.postDelayed({
                val shown = try { manager(ctx).activeNotifications.any { it.id == ID_ON } } catch (e: Exception) { true }
                if (!shown && call in CallCenter.calls && call.callState != Call.STATE_DISCONNECTED) attempt(i + 1)
            }, 600L)
        }
        attempt(0)
    }
}
