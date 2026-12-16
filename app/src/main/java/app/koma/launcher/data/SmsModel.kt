package app.koma.launcher.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** One conversation in the messages list. */
class SmsThread(
    val id: Long,
    val addresses: List<String>,
    val snippet: String,
    val date: Long,
    val unread: Int,
)

/** A picture, video, audio clip or text part of a multimedia message. [uri] is a content: uri the app can read. */
class MmsPart(val id: Long, val type: String, val uri: String, val text: String?)

/** One text or multimedia message. [box] is android.provider.Telephony.TextBasedSmsColumns (1 inbox, 2 sent, 4 outbox, 5 failed...). */
class SmsMsg(
    val id: Long,
    val mms: Boolean,
    val threadId: Long,
    val address: String,
    val body: String,
    val date: Long,
    val box: Int,
    val read: Boolean,
    val parts: List<MmsPart> = emptyList(),
    val delivered: Boolean = false,
) {
    val mine: Boolean get() = box != 1
    val failed: Boolean get() = box == 5
    val sending: Boolean get() = box == 4 || box == 6
    /** A stable key that tells an sms from an mms with the same row id. */
    val key: String get() = (if (mms) "m" else "s") + id
}

/** Pure helpers for messages: no Android needed, so they can be tested. */
object SmsLogic {
    private val otpWords = Regex("""(?i)\b(otp|one[- ]?time|code|passcode|password|pin|verification|verify|security|authenticat\w*|login|log-in)\b""")
    private val digits = Regex("""(?<![\d.])(\d{4,8})(?![\d.]*\d)""")
    private val dashed = Regex("""(?<!\d)(\d{3})[- ](\d{3})(?!\d)""")
    private val url = Regex("""(?i)\b((?:https?://|www\.)[^\s<>"']+[^\s<>"'.,;:!?)\]])""")

    /** The one-time code in [body], or null when it does not look like a code message. */
    fun otp(body: String): String? {
        if (!otpWords.containsMatchIn(body)) return null
        dashed.find(body)?.let { return it.groupValues[1] + it.groupValues[2] }
        val found = digits.findAll(body).map { it.groupValues[1] }.toList()
        if (found.isEmpty()) return null
        // A year or a long amount near "Rs" is not a code; prefer the number right after a code word.
        val near = Regex("""(?i)(?:otp|code|pin|password|passcode)\D{0,24}(\d{4,8})""").find(body)?.groupValues?.get(1)
        return near ?: found.firstOrNull { !(it.length == 4 && it.toInt() in 1990..2100) } ?: found.first()
    }

    /** Web addresses in [text], in order. */
    fun links(text: String): List<String> = url.findAll(text).map { it.groupValues[1] }.toList()

    /** Splits [text] into plain and link pieces: each pair is (piece, isLink). */
    fun pieces(text: String): List<Pair<String, Boolean>> {
        val out = ArrayList<Pair<String, Boolean>>()
        var at = 0
        for (m in url.findAll(text)) {
            if (m.range.first > at) out += text.substring(at, m.range.first) to false
            out += m.value to true
            at = m.range.last + 1
        }
        if (at < text.length) out += text.substring(at) to false
        return out
    }

    /** A link that can be opened: adds https:// when it starts with www. */
    fun openable(link: String): String = if (link.startsWith("www.", true)) "https://$link" else link

    /** Words that make a message from an unsaved sender look like spam. */
    private val spamWords = Regex("""(?i)(congratulations|you have won|you've won|lottery|claim your|click here|limited offer|act now|free gift|loan approved|pre-approved|kyc|account (?:will be )?(?:blocked|suspended)|verify your account|bit\.ly|tinyurl|crypto|bitcoin|earn \$|work from home)""")

    /** True when a message from a sender that is not a saved contact looks like spam. */
    fun looksLikeSpam(body: String, saved: Boolean): Boolean {
        if (saved) return false
        return spamWords.containsMatchIn(body)
    }

    /** True for senders like "AX-HDFCBK" or "JD-AMAZON": a company, not a person. */
    fun isSenderId(address: String): Boolean = address.any { it.isLetter() }

    /**
     * True when a person could be reached at [address]. Company senders ("AX-HDFCBK"), short codes (5 or 6 digits, like 56161) and
     * India's promotional and toll-free series (140..., 1800..., 1860...) only broadcast: they take no replies and cannot be called.
     */
    fun canReach(address: String): Boolean {
        if (isSenderId(address)) return false
        val digits = address.filter { it.isDigit() }
        if (digits.length < 7) return false
        val local = if (digits.length > 10 && digits.startsWith("91")) digits.drop(2) else digits
        return !(local.startsWith("140") || local.startsWith("1800") || local.startsWith("1860"))
    }

    /** The digits that matter when comparing two numbers (the last ten). */
    fun tail(number: String): String = number.filter { it.isDigit() }.let { if (it.length > 10) it.takeLast(10) else it }

    /** True when [a] and [b] are the same number or sender. */
    fun same(a: String, b: String): Boolean {
        if (isSenderId(a) || isSenderId(b)) return a.equals(b, true)
        val x = tail(a); val y = tail(b)
        return x.isNotEmpty() && x == y
    }

    /** Splits what a person typed in the recipient field into numbers. */
    fun recipients(typed: String): List<String> = typed.split(',', ';', ' ').map { it.trim() }.filter { it.isNotEmpty() }

    /** "Today", "Yesterday", or a date, for the divider between messages of different days. */
    fun dayLabel(ms: Long, now: Long = System.currentTimeMillis(), locale: Locale = Locale.getDefault()): String {
        val a = Calendar.getInstance().apply { timeInMillis = ms }
        val b = Calendar.getInstance().apply { timeInMillis = now }
        val days = dayNumber(b) - dayNumber(a)
        return when {
            days == 0L -> "Today"
            days == 1L -> "Yesterday"
            a.get(Calendar.YEAR) == b.get(Calendar.YEAR) -> SimpleDateFormat("EEE, d MMM", locale).format(Date(ms))
            else -> SimpleDateFormat("d MMM yyyy", locale).format(Date(ms))
        }
    }

    private fun dayNumber(c: Calendar): Long = java.time.LocalDate.of(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)).toEpochDay()

    /** True when the two times fall on different days. */
    fun newDay(a: Long, b: Long): Boolean {
        val x = Calendar.getInstance().apply { timeInMillis = a }
        val y = Calendar.getInstance().apply { timeInMillis = b }
        return dayNumber(x) != dayNumber(y)
    }

    /** The time shown in a bubble, or in the list for today's messages. */
    fun clock(ms: Long, locale: Locale = Locale.getDefault()): String = SimpleDateFormat("h:mm a", locale).format(Date(ms))

    /** The short time shown in the list: clock for today, "Yesterday", weekday, or the date. */
    fun listTime(ms: Long, now: Long = System.currentTimeMillis()): String {
        val a = Calendar.getInstance().apply { timeInMillis = ms }
        val b = Calendar.getInstance().apply { timeInMillis = now }
        val days = dayNumber(b) - dayNumber(a)
        return when {
            days == 0L -> clock(ms)
            days == 1L -> "Yesterday"
            days in 2L..6L -> SimpleDateFormat("EEE", Locale.getDefault()).format(Date(ms))
            a.get(Calendar.YEAR) == b.get(Calendar.YEAR) -> SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(ms))
            else -> SimpleDateFormat("d/M/yy", Locale.getDefault()).format(Date(ms))
        }
    }
}
