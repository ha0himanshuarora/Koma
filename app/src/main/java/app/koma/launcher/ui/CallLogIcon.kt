package app.koma.launcher.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.koma.launcher.data.PhoneData

/*
 * The small icon that says what happened to a call in the log: a direction or status mark next to a phone (voice) or a camera (video).
 * Incoming and outgoing have an arrow, a missed call a crossed arrow, an unanswered call a struck one, a declined or blocked call its own mark.
 */

private val LogRed = Color(0xFFE5484D)
private val LogAmber = Color(0xFFE59A47)

/** The colour of a call's mark: red when it was missed, amber when declined or blocked, [base] otherwise (dimmer if nobody answered). */
internal fun callTypeInk(type: Int, seconds: Long, base: Color): Color = when (type) {
    PhoneData.MISSED -> LogRed
    PhoneData.REJECTED, PhoneData.BLOCKED -> LogAmber
    PhoneData.OUTGOING -> if (seconds <= 0) base.copy(alpha = base.alpha * 0.6f) else base
    else -> base
}

/** The glyph that stands for the status, before the phone or camera. Null when the status has no mark of its own. */
private fun statusGlyph(type: Int, seconds: Long): String? = when (type) {
    PhoneData.INCOMING, PhoneData.ANSWERED_ELSEWHERE -> "cl_in"
    PhoneData.OUTGOING -> if (seconds <= 0) "cl_noanswer" else "cl_out"
    PhoneData.MISSED -> "cl_missed"
    PhoneData.REJECTED -> "cl_declined"
    PhoneData.BLOCKED -> "cl_blocked"
    else -> null
}

/** The status mark followed by a phone, or a camera for a video call; voicemail is one mark on its own. */
@Composable
internal fun CallTypeIcon(type: Int, video: Boolean, seconds: Long, base: Color, size: Dp = 14.dp) {
    val ink = callTypeInk(type, seconds, base)
    if (type == PhoneData.VOICEMAIL) { Glyph("voicemail", ink, size + 2.dp, 1.8f); return }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        statusGlyph(type, seconds)?.let { Glyph(it, ink, size, 2.2f) }
        Glyph(if (video) "vcam" else "phone", ink, size, 1.8f)
    }
}

/** [CallTypeIcon] on a square tile, for the list of calls with one person. */
@Composable
internal fun CallTypeTile(type: Int, video: Boolean, seconds: Long, tile: Color, ink: Color) {
    Box(Modifier.size(34.dp).clip(KomaCorner(11.dp)).background(tile), contentAlignment = Alignment.Center) {
        CallTypeIcon(type, video, seconds, ink, 13.dp)
    }
}
