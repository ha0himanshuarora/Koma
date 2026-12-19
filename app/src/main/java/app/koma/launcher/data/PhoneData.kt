package app.koma.launcher.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.CallLog
import android.provider.CallLog.Calls
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.util.LruCache
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** One person in the phone's contacts, with every number they have. [photo] is the system's thumbnail address, if any. */
class Contact(
    val id: Long,
    val lookup: String,
    val name: String,
    val numbers: List<String>,
    val starred: Boolean,
    val photo: String?,
    /** The full-size photo, for large pictures; the thumbnail is too small to look sharp there. */
    val photoFull: String? = null,
)

/** One line of the call log. [name] is empty for a number that is not in the contacts. */
class CallEntry(
    val id: Long,
    val number: String,
    val name: String,
    val type: Int,
    val date: Long,
    val seconds: Long,
    val unread: Boolean,
    val video: Boolean = false,
)

/** Consecutive calls with the same number on the same day, shown as one line. [first] is the newest. */
class CallGroup(val first: CallEntry, val ids: List<Long>) {
    val count: Int get() = ids.size
}

/** The contacts, with a way to find the person behind a number. */
class PhoneBook(val contacts: List<Contact>) {
    private val byTail = HashMap<String, Contact>()

    init {
        for (c in contacts) for (n in c.numbers) {
            val k = PhoneData.tail(n)
            if (k.isNotEmpty()) byTail.putIfAbsent(k, c)
        }
    }

    /** The contact whose number matches [number], ignoring spaces, dashes and the country code. */
    fun find(number: String): Contact? = byTail[PhoneData.tail(number)]

    val favourites: List<Contact> get() = contacts.filter { it.starred }
}

/** Contacts and the call log, read from the phone's own databases (phone, Google and SIM accounts alike). Both fail quietly without permission. */
object PhoneData {
    const val INCOMING = CallLog.Calls.INCOMING_TYPE
    const val OUTGOING = CallLog.Calls.OUTGOING_TYPE
    const val MISSED = CallLog.Calls.MISSED_TYPE
    const val VOICEMAIL = CallLog.Calls.VOICEMAIL_TYPE
    const val REJECTED = CallLog.Calls.REJECTED_TYPE
    const val BLOCKED = CallLog.Calls.BLOCKED_TYPE
    const val ANSWERED_ELSEWHERE = CallLog.Calls.ANSWERED_EXTERNALLY_TYPE

    /** The last nine digits: enough to tell numbers apart, and the same whether or not a country code was typed. */
    fun tail(number: String): String = number.filter { it.isDigit() }.takeLast(9)

    fun contacts(ctx: Context, byLastName: Boolean = false): PhoneBook {
        val rows = LinkedHashMap<Long, Contact>()
        try {
            val cols = arrayOf(Phone.CONTACT_ID, Phone.LOOKUP_KEY, Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER, Phone.STARRED, ContactsContract.Contacts.PHOTO_THUMBNAIL_URI, ContactsContract.Contacts.PHOTO_URI)
            ctx.contentResolver.query(Phone.CONTENT_URI, cols, null, null, "${if (byLastName) Phone.SORT_KEY_ALTERNATIVE else Phone.SORT_KEY_PRIMARY} ASC")?.use { c ->
                val numbers = HashMap<Long, MutableList<String>>()
                val seen = HashMap<Long, MutableSet<String>>()
                val head = LinkedHashMap<Long, Array<String?>>()
                val star = HashMap<Long, Boolean>()
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val num = c.getString(3)?.trim().orEmpty()
                    if (num.isEmpty()) continue
                    if (id !in head) {
                        head[id] = arrayOf(c.getString(1), c.getString(2), c.getString(5), c.getString(6))
                        star[id] = c.getInt(4) == 1
                    }
                    if (seen.getOrPut(id) { HashSet() }.add(tail(num))) numbers.getOrPut(id) { ArrayList() }.add(num)
                }
                for ((id, h) in head) {
                    val name = h[1]?.takeIf { it.isNotBlank() } ?: numbers[id]?.firstOrNull() ?: continue
                    rows[id] = Contact(id, h[0] ?: "", name, numbers[id].orEmpty(), star[id] == true, PhoneEdit.localUri(ctx, h[0].orEmpty()) ?: h[2], PhoneEdit.localUri(ctx, h[0].orEmpty()) ?: h[3] ?: h[2])
                }
            }
        } catch (e: SecurityException) {
        } catch (e: Exception) {
        }
        return PhoneBook(rows.values.toList())
    }

    fun recents(ctx: Context, limit: Int = 400): List<CallEntry> {
        val out = ArrayList<CallEntry>()
        try {
            val cols = arrayOf(Calls._ID, Calls.NUMBER, Calls.CACHED_NAME, Calls.TYPE, Calls.DATE, Calls.DURATION, Calls.IS_READ, Calls.FEATURES)
            ctx.contentResolver.query(Calls.CONTENT_URI, cols, null, null, "${Calls.DATE} DESC")?.use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val number = c.getString(1).orEmpty()
                    out += CallEntry(
                        c.getLong(0), number, c.getString(2).orEmpty().ifEmpty { CarrierNames.get(ctx, number) },
                        c.getInt(3), c.getLong(4), c.getLong(5), c.getInt(6) == 0 && c.getInt(3) == MISSED,
                        (c.getInt(7) and Calls.FEATURES_VIDEO) != 0,
                    )
                }
            }
        } catch (e: SecurityException) {
        } catch (e: Exception) {
        }
        return out
    }

    /** Folds runs of calls with the same number on the same day into one line each. [entries] must be newest first. */
    fun group(entries: List<CallEntry>, zone: ZoneId = ZoneId.systemDefault(), fold: Boolean = true): List<CallGroup> {
        if (!fold) return entries.map { CallGroup(it, listOf(it.id)) }
        val out = ArrayList<CallGroup>()
        var first: CallEntry? = null
        var ids = ArrayList<Long>()
        var day: LocalDate? = null
        for (e in entries) {
            val d = Instant.ofEpochMilli(e.date).atZone(zone).toLocalDate()
            val f = first
            if (f != null && tail(f.number) == tail(e.number) && f.type == e.type && f.video == e.video && d == day) {
                ids += e.id
            } else {
                if (f != null) out += CallGroup(f, ids)
                first = e
                ids = arrayListOf(e.id)
                day = d
            }
        }
        first?.let { out += CallGroup(it, ids) }
        return out
    }

    /** "Today", "Yesterday", the weekday for the past week, otherwise the date. */
    fun dayLabel(millis: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        val d = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
        val ago = today.toEpochDay() - d.toEpochDay()
        return when {
            ago == 0L -> "Today"
            ago == 1L -> "Yesterday"
            ago in 2..6 -> d.format(DateTimeFormatter.ofPattern("EEEE"))
            d.year == today.year -> d.format(DateTimeFormatter.ofPattern("d MMM"))
            else -> d.format(DateTimeFormatter.ofPattern("d MMM yyyy"))
        }
    }

    /** The digits a phone's keypad would give for [s]: letters become 2-9, so "Asha" is 2742. */
    fun t9(s: String): String = buildString {
        for (ch in s.lowercase()) {
            when (ch) {
                in 'a'..'c' -> append('2')
                in 'd'..'f' -> append('3')
                in 'g'..'i' -> append('4')
                in 'j'..'l' -> append('5')
                in 'm'..'o' -> append('6')
                in 'p'..'s' -> append('7')
                in 't'..'v' -> append('8')
                in 'w'..'z' -> append('9')
                in '0'..'9' -> append(ch)
            }
        }
    }

    /** Contacts that fit the digits typed so far: by number, or by name spelled on the keypad. Names that start with it come first. */
    fun suggest(book: PhoneBook, typed: String, limit: Int = 3): List<Contact> {
        // *123# and the like are codes for the network, not part of anyone's number.
        if (typed.any { it == '*' || it == '#' }) return emptyList()
        val d = typed.filter { it.isDigit() }
        if (d.isEmpty()) return emptyList()
        val hits = book.contacts.mapNotNull { c ->
            val byName = c.name.split(' ').any { t9(it).startsWith(d) }
            val byNumber = c.numbers.any { n -> n.filter { it.isDigit() }.contains(d) }
            if (byName) 0 to c else if (byNumber) 1 to c else null
        }
        return hits.sortedBy { it.first }.map { it.second }.take(limit)
    }

    /** A call length: "42s", "3m 05s", "1h 02m". */
    fun duration(seconds: Long): String = when {
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m ${"%02d".format(seconds % 60)}s"
        else -> "${seconds / 3600}h ${"%02d".format(seconds % 3600 / 60)}m"
    }

    fun typeLabel(type: Int, video: Boolean = false, seconds: Long = 1L): String {
        val base = when (type) {
            INCOMING -> "Incoming"
            OUTGOING -> if (seconds <= 0) "Not answered" else "Outgoing"
            MISSED -> "Missed"
            VOICEMAIL -> return "Voicemail"
            REJECTED -> "Declined"
            BLOCKED -> "Blocked"
            ANSWERED_ELSEWHERE -> "Answered elsewhere"
            else -> "Call"
        }
        return if (video) "$base video" else base
    }

    /** The first letters of a name, for a contact with no photo. A number gives nothing. */
    fun initials(name: String): String {
        val words = name.trim().split(Regex("\\s+")).filter { w -> w.any { it.isLetter() } }
        return when (words.size) {
            0 -> ""
            1 -> words[0].first { it.isLetter() }.uppercase()
            else -> (words.first().first { it.isLetter() }.toString() + words.last().first { it.isLetter() }).uppercase()
        }
    }
}

/** Contact photos, decoded once at the size they are shown and kept while there is room. */
object ContactPhotos {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    /** The picture at [uri], decoded no smaller than [px] pixels on its short side (so it stays sharp) and no bigger than needed. */
    fun load(ctx: Context, uri: String, px: Int = 256): Bitmap? {
        val key = "$uri@$px"
        cache.get(key)?.let { return it }
        return try {
            val u = Uri.parse(uri)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= px) sample *= 2
            ctx.contentResolver.openInputStream(u)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }?.also { cache.put(key, it) }
        } catch (e: Exception) {
            null
        }
    }

    /** Counts up each time photos are forgotten, so pictures on screen know to load again. */
    val version = androidx.compose.runtime.mutableIntStateOf(0)

    /** Forget every decoded photo, after one was changed. */
    fun clear() {
        cache.evictAll()
        version.intValue++
    }
}
