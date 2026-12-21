package app.koma.launcher.data

import android.Manifest
import android.app.PendingIntent
import android.app.role.RoleManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import org.json.JSONArray
import org.json.JSONObject

/** Whether Koma is the phone's messaging app, and how to ask for that. */
object SmsRole {
    fun isDefault(ctx: Context): Boolean = try {
        if (Build.VERSION.SDK_INT >= 29) ctx.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_SMS)
        else Telephony.Sms.getDefaultSmsPackage(ctx) == ctx.packageName
    } catch (e: Exception) {
        false
    }

    fun requestIntent(ctx: Context): Intent? = try {
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = ctx.getSystemService(RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_SMS)) rm.createRequestRoleIntent(RoleManager.ROLE_SMS) else null
        } else {
            Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, ctx.packageName)
        }
    } catch (e: Exception) {
        null
    }

    fun canRead(ctx: Context): Boolean = ctx.checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED
}

/** What the app keeps about messages that the phone's message store has no place for. */
object SmsMeta {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("messages", Context.MODE_PRIVATE)

    private fun set(ctx: Context, key: String): MutableSet<String> = (sp(ctx).getStringSet(key, emptySet()) ?: emptySet()).toMutableSet()
    private fun put(ctx: Context, key: String, v: Set<String>) { sp(ctx).edit().putStringSet(key, v).apply() }

    fun pinned(ctx: Context): List<Long> = (sp(ctx).getString("pin_order", "") ?: "").split(',').mapNotNull { it.toLongOrNull() }
    fun setPinned(ctx: Context, ids: List<Long>) { sp(ctx).edit().putString("pin_order", ids.joinToString(",")).apply() }
    fun pin(ctx: Context, ids: Collection<Long>, on: Boolean) {
        val cur = pinned(ctx).toMutableList()
        for (id in ids) { cur.remove(id); if (on) cur.add(0, id) }
        setPinned(ctx, cur)
    }

    fun starred(ctx: Context): Set<String> = set(ctx, "starred")
    fun star(ctx: Context, key: String, on: Boolean) { val s = starred(ctx).toMutableSet(); if (on) s += key else s -= key; put(ctx, "starred", s) }

    /** Spam and blocked conversations are kept apart from the inbox. */
    fun spam(ctx: Context): Set<Long> = set(ctx, "spam").mapNotNull { it.toLongOrNull() }.toSet()
    fun setSpam(ctx: Context, ids: Collection<Long>, on: Boolean) {
        val s = set(ctx, "spam"); for (i in ids) if (on) s += i.toString() else s -= i.toString(); put(ctx, "spam", s)
    }

    /** Names of the user's categories, in order. */
    fun categories(ctx: Context): List<String> = (sp(ctx).getString("cats", "") ?: "").split('\n').filter { it.isNotBlank() }
    fun setCategories(ctx: Context, names: List<String>) { sp(ctx).edit().putString("cats", names.joinToString("\n")).apply() }
    fun categoryOf(ctx: Context): Map<Long, String> {
        val out = HashMap<Long, String>()
        try {
            val o = JSONObject(sp(ctx).getString("cat_of", "{}") ?: "{}")
            for (k in o.keys()) k.toLongOrNull()?.let { out[it] = o.getString(k) }
        } catch (e: Exception) {
        }
        return out
    }
    fun setCategory(ctx: Context, ids: Collection<Long>, name: String?) {
        val m = categoryOf(ctx).toMutableMap()
        for (i in ids) if (name == null) m.remove(i) else m[i] = name
        sp(ctx).edit().putString("cat_of", JSONObject(m.mapKeys { it.key.toString() }).toString()).apply()
    }
    fun addCategory(ctx: Context, name: String) { val c = categories(ctx); if (name.isNotBlank() && name !in c) setCategories(ctx, c + name.trim()) }
    fun removeCategory(ctx: Context, name: String) {
        setCategories(ctx, categories(ctx) - name)
        val m = categoryOf(ctx).filterValues { it != name }
        sp(ctx).edit().putString("cat_of", JSONObject(m.mapKeys { it.key.toString() }).toString()).apply()
    }

    /** Conversations and single messages in the trash: id (or message key) to when it was deleted. */
    fun trashedThreads(ctx: Context): Map<Long, Long> = timed(ctx, "trash_t").mapNotNull { (k, v) -> k.toLongOrNull()?.let { it to v } }.toMap()
    fun trashedMessages(ctx: Context): Map<String, Long> = timed(ctx, "trash_m")
    fun trashThreads(ctx: Context, ids: Collection<Long>) { val m = timed(ctx, "trash_t").toMutableMap(); ids.forEach { m[it.toString()] = System.currentTimeMillis() }; saveTimed(ctx, "trash_t", m); pin(ctx, ids, false) }
    fun trashMessages(ctx: Context, keys: Collection<String>) { val m = timed(ctx, "trash_m").toMutableMap(); keys.forEach { m[it] = System.currentTimeMillis() }; saveTimed(ctx, "trash_m", m) }
    fun restoreThreads(ctx: Context, ids: Collection<Long>) { val m = timed(ctx, "trash_t").toMutableMap(); ids.forEach { m.remove(it.toString()) }; saveTimed(ctx, "trash_t", m) }
    fun restoreMessages(ctx: Context, keys: Collection<String>) { val m = timed(ctx, "trash_m").toMutableMap(); keys.forEach { m.remove(it) }; saveTimed(ctx, "trash_m", m) }

    private fun timed(ctx: Context, key: String): Map<String, Long> {
        val out = HashMap<String, Long>()
        try {
            val o = JSONObject(sp(ctx).getString(key, "{}") ?: "{}")
            for (k in o.keys()) out[k] = o.getLong(k)
        } catch (e: Exception) {
        }
        return out
    }
    private fun saveTimed(ctx: Context, key: String, m: Map<String, Long>) { sp(ctx).edit().putString(key, JSONObject(m as Map<*, *>).toString()).apply() }

    /** Messages waiting to be sent later. */
    class Scheduled(val id: Long, val to: List<String>, val text: String, val at: Long, val sub: Int)

    fun scheduled(ctx: Context): List<Scheduled> {
        val out = ArrayList<Scheduled>()
        try {
            val a = JSONArray(sp(ctx).getString("scheduled", "[]") ?: "[]")
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                val to = o.getJSONArray("to"); val list = (0 until to.length()).map { to.getString(it) }
                out += Scheduled(o.getLong("id"), list, o.getString("text"), o.getLong("at"), o.optInt("sub", -1))
            }
        } catch (e: Exception) {
        }
        return out
    }
    fun saveScheduled(ctx: Context, list: List<Scheduled>) {
        val a = JSONArray()
        for (s in list) a.put(JSONObject().put("id", s.id).put("to", JSONArray(s.to)).put("text", s.text).put("at", s.at).put("sub", s.sub))
        sp(ctx).edit().putString("scheduled", a.toString()).apply()
    }

    fun bool(ctx: Context, key: String, default: Boolean): Boolean = sp(ctx).getBoolean(key, default)
    fun setBool(ctx: Context, key: String, v: Boolean) { sp(ctx).edit().putBoolean(key, v).apply() }
}

/** Reading and writing messages in the phone's message store. Needs READ_SMS, and to be the messaging app for writes. */
object SmsStore {
    /** The conversation that is open on screen: its messages do not make a notification. */
    @Volatile var openThread: Long = -1L

    private val names = HashMap<String, String>()
    private val photos = HashMap<String, String?>()

    private val smsCols = arrayOf("_id", "thread_id", "address", "body", "date", "type", "read", "status")

    // ---- Names ----

    /** The contact name for [address], or the address itself for people who are not saved. */
    fun nameOf(ctx: Context, address: String): String = lookup(ctx, address).first ?: address

    fun photoOf(ctx: Context, address: String): String? = lookup(ctx, address).second

    fun isSaved(ctx: Context, address: String): Boolean = lookup(ctx, address).first != null

    private fun lookup(ctx: Context, address: String): Pair<String?, String?> {
        synchronized(names) {
            if (names.containsKey(address)) return names[address].takeIf { it != "" } to photos[address]
        }
        var name: String? = null
        var photo: String? = null
        if (!SmsLogic.isSenderId(address) && ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
            try {
                val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address))
                ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI), null, null, null)?.use { c ->
                    if (c.moveToFirst()) { name = c.getString(0); photo = c.getString(1) }
                }
            } catch (e: Exception) {
            }
        }
        synchronized(names) { names[address] = name ?: ""; photos[address] = photo }
        return name to photo
    }

    // ---- Threads ----

    private fun recipients(ctx: Context): Map<Long, String> {
        val out = HashMap<Long, String>()
        try {
            ctx.contentResolver.query(Uri.parse("content://mms-sms/canonical-addresses"), arrayOf("_id", "address"), null, null, null)?.use { c ->
                while (c.moveToNext()) out[c.getLong(0)] = c.getString(1) ?: ""
            }
        } catch (e: Exception) {
        }
        return out
    }

    private fun unreadCounts(ctx: Context): Map<Long, Int> {
        val out = HashMap<Long, Int>()
        for (u in listOf("content://sms/inbox", "content://mms/inbox")) {
            try {
                ctx.contentResolver.query(Uri.parse(u), arrayOf("thread_id"), "read=0", null, null)?.use { c ->
                    while (c.moveToNext()) out[c.getLong(0)] = (out[c.getLong(0)] ?: 0) + 1
                }
            } catch (e: Exception) {
            }
        }
        return out
    }

    /** Every conversation, newest first. */
    fun threads(ctx: Context): List<SmsThread> {
        if (!SmsRole.canRead(ctx)) return emptyList()
        val rec = recipients(ctx)
        val unread = unreadCounts(ctx)
        val out = ArrayList<SmsThread>()
        // Some phones leave has_attachment out of the short conversation list, so try again without it.
        for (cols in listOf(arrayOf("_id", "date", "recipient_ids", "snippet", "has_attachment"), arrayOf("_id", "date", "recipient_ids", "snippet"))) {
            if (out.isNotEmpty()) break
            try {
                ctx.contentResolver.query(Uri.parse("content://mms-sms/conversations?simple=true"), cols, null, null, "date DESC")?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val addrs = (c.getString(2) ?: "").split(' ').mapNotNull { it.toLongOrNull() }.mapNotNull { rec[it] }.filter { it.isNotEmpty() }
                        val media = cols.size > 4 && c.getInt(4) != 0
                        val snip = (c.getString(3) ?: "").ifEmpty { if (media) "Picture message" else "" }
                        out += SmsThread(id, addrs, snip, c.getLong(1), unread[id] ?: 0)
                    }
                }
            } catch (e: Exception) {
            }
        }
        return if (out.isNotEmpty()) out else threadsFromMessages(ctx, unread)
    }

    /** For phones whose message store does not offer the conversation list: build it from the messages. */
    private fun threadsFromMessages(ctx: Context, unread: Map<Long, Int>): List<SmsThread> {
        val seen = LinkedHashMap<Long, SmsThread>()
        try {
            ctx.contentResolver.query(Telephony.Sms.CONTENT_URI, smsCols, null, null, "date DESC LIMIT 3000")?.use { c ->
                while (c.moveToNext()) {
                    val t = c.getLong(1)
                    if (t !in seen) seen[t] = SmsThread(t, listOf(c.getString(2) ?: ""), c.getString(3) ?: "", c.getLong(4), unread[t] ?: 0)
                }
            }
        } catch (e: Exception) {
        }
        return seen.values.toList()
    }

    fun threadAddresses(ctx: Context, threadId: Long): List<String> = threads(ctx).firstOrNull { it.id == threadId }?.addresses.orEmpty()

    // ---- Messages ----

    /** The messages of one conversation, oldest first. */
    fun messages(ctx: Context, threadId: Long): List<SmsMsg> {
        val out = ArrayList<SmsMsg>()
        try {
            ctx.contentResolver.query(Telephony.Sms.CONTENT_URI, smsCols, "thread_id=?", arrayOf(threadId.toString()), "date ASC")?.use { c ->
                while (c.moveToNext()) {
                    out += SmsMsg(c.getLong(0), false, threadId, c.getString(2) ?: "", c.getString(3) ?: "", c.getLong(4), c.getInt(5), c.getInt(6) != 0, delivered = c.getInt(7) == 0)
                }
            }
        } catch (e: Exception) {
        }
        try {
            ctx.contentResolver.query(Uri.parse("content://mms"), arrayOf("_id", "date", "msg_box", "read"), "thread_id=?", arrayOf(threadId.toString()), "date ASC")?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val box = c.getInt(2)
                    val p = mmsParts(ctx, id)
                    val text = p.mapNotNull { it.text }.joinToString("\n").trim()
                    out += SmsMsg(id, true, threadId, mmsAddress(ctx, id, box == 1), text, c.getLong(1) * 1000, box, c.getInt(3) != 0, p.filter { it.text == null })
                }
            }
        } catch (e: Exception) {
        }
        return out.sortedBy { it.date }
    }

    private fun mmsAddress(ctx: Context, id: Long, incoming: Boolean): String {
        var from = ""
        var to = ""
        try {
            ctx.contentResolver.query(Uri.parse("content://mms/$id/addr"), arrayOf("address", "type"), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val a = c.getString(0) ?: continue
                    if (a.startsWith("insert-address")) continue
                    if (c.getInt(1) == 137 && from.isEmpty()) from = a
                    if (c.getInt(1) == 151 && to.isEmpty()) to = a
                }
            }
        } catch (e: Exception) {
        }
        return if (incoming) from else to.ifEmpty { from }
    }

    private fun mmsParts(ctx: Context, id: Long): List<MmsPart> {
        val out = ArrayList<MmsPart>()
        try {
            ctx.contentResolver.query(Uri.parse("content://mms/part"), arrayOf("_id", "ct", "text", "_data"), "mid=?", arrayOf(id.toString()), "_id ASC")?.use { c ->
                while (c.moveToNext()) {
                    val ct = c.getString(1) ?: continue
                    if (ct == "application/smil") continue
                    val uri = "content://mms/part/" + c.getLong(0)
                    if (ct == "text/plain") {
                        var t = c.getString(2)
                        if (t == null && c.getString(3) != null) {
                            t = try { ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { String(it.readBytes(), Charsets.UTF_8) } } catch (e: Exception) { null }
                        }
                        out += MmsPart(c.getLong(0), ct, uri, t ?: "")
                    } else out += MmsPart(c.getLong(0), ct, uri, null)
                }
            }
        } catch (e: Exception) {
        }
        return out
    }

    /** One message by its [SmsMsg.key], or null if it is gone. */
    fun find(ctx: Context, key: String): SmsMsg? {
        val id = key.drop(1).toLongOrNull() ?: return null
        var thread = -1L
        try {
            ctx.contentResolver.query(Uri.parse(if (key[0] == 'm') "content://mms/$id" else "content://sms/$id"), arrayOf("thread_id"), null, null, null)?.use { if (it.moveToFirst()) thread = it.getLong(0) }
        } catch (e: Exception) {
        }
        return if (thread < 0) null else messages(ctx, thread).firstOrNull { it.key == key }
    }

    fun markRead(ctx: Context, threadId: Long) {
        val v = ContentValues().apply { put("read", 1); put("seen", 1) }
        for (u in listOf("content://sms", "content://mms")) {
            try { ctx.contentResolver.update(Uri.parse(u), v, "thread_id=? AND read=0", arrayOf(threadId.toString())) } catch (e: Exception) { }
        }
    }

    fun markAllRead(ctx: Context) {
        val v = ContentValues().apply { put("read", 1); put("seen", 1) }
        for (u in listOf("content://sms", "content://mms")) {
            try { ctx.contentResolver.update(Uri.parse(u), v, "read=0", null) } catch (e: Exception) { }
        }
    }

    fun markUnread(ctx: Context, threadId: Long) {
        val v = ContentValues().apply { put("read", 0) }
        try { ctx.contentResolver.update(Uri.parse("content://sms/inbox"), v, "thread_id=?", arrayOf(threadId.toString())) } catch (e: Exception) { }
    }

    /** Removes conversations for good. */
    fun deleteThreads(ctx: Context, ids: Collection<Long>) {
        for (id in ids) try { ctx.contentResolver.delete(Uri.parse("content://mms-sms/conversations/$id"), null, null) } catch (e: Exception) { }
    }

    fun deleteMessage(ctx: Context, key: String) {
        try {
            val id = key.substring(1).toLong()
            if (key[0] == 'm') ctx.contentResolver.delete(Uri.parse("content://mms/$id"), null, null)
            else ctx.contentResolver.delete(Uri.parse("content://sms/$id"), null, null)
        } catch (e: Exception) {
        }
    }

    /** Deletes many messages at once, a hundred to a query, so a big trash does not mean hundreds of separate database calls. */
    fun deleteMessages(ctx: Context, keys: Collection<String>) {
        for (kind in listOf('s', 'm')) {
            val ids = keys.filter { it.isNotEmpty() && it[0] == kind }.mapNotNull { it.drop(1).toLongOrNull() }
            val uri = Uri.parse(if (kind == 'm') "content://mms" else "content://sms")
            ids.chunked(100).forEach { part -> try { ctx.contentResolver.delete(uri, "_id IN (" + part.joinToString(",") + ")", null) } catch (e: Exception) { } }
        }
    }

    /** The messages behind [keys], each conversation read once instead of once per message. */
    fun findAll(ctx: Context, keys: Collection<String>): List<SmsMsg> {
        val wanted = keys.toHashSet()
        val threads = HashSet<Long>()
        for (kind in listOf('s', 'm')) {
            val ids = keys.filter { it.isNotEmpty() && it[0] == kind }.mapNotNull { it.drop(1).toLongOrNull() }
            val uri = Uri.parse(if (kind == 'm') "content://mms" else "content://sms")
            ids.chunked(100).forEach { part ->
                try { ctx.contentResolver.query(uri, arrayOf("thread_id"), "_id IN (" + part.joinToString(",") + ")", null, null)?.use { while (it.moveToNext()) threads += it.getLong(0) } } catch (e: Exception) { }
            }
        }
        return threads.flatMap { t -> messages(ctx, t).filter { it.key in wanted } }
    }

    /** Deletes what has been in the trash for 30 days. */
    fun purgeTrash(ctx: Context) {
        val limit = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
        val t = SmsMeta.trashedThreads(ctx).filterValues { it < limit }.keys
        if (t.isNotEmpty()) { deleteThreads(ctx, t); SmsMeta.restoreThreads(ctx, t) }
        val m = SmsMeta.trashedMessages(ctx).filterValues { it < limit }.keys
        if (m.isNotEmpty()) { deleteMessages(ctx, m); SmsMeta.restoreMessages(ctx, m) }
    }

    /** The conversation for [numbers], made if it does not exist yet. Needs to be the messaging app. */
    fun threadFor(ctx: Context, numbers: List<String>): Long = try {
        Telephony.Threads.getOrCreateThreadId(ctx, numbers.toSet())
    } catch (e: Exception) {
        -1L
    }

    // ---- Sending ----

    /** The SIM subscription ids on this phone, or an empty list. */
    fun subscriptions(ctx: Context): List<Pair<Int, String>> = try {
        val sm = ctx.getSystemService(android.telephony.SubscriptionManager::class.java)
        if (ctx.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED)
            sm.activeSubscriptionInfoList.orEmpty().map { it.subscriptionId to ("SIM " + (it.simSlotIndex + 1)) } else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    private fun manager(ctx: Context, sub: Int): SmsManager {
        if (Build.VERSION.SDK_INT >= 31) {
            val m = ctx.getSystemService(SmsManager::class.java)
            return if (sub >= 0) m.createForSubscriptionId(sub) else m
        }
        @Suppress("DEPRECATION")
        return if (sub >= 0) SmsManager.getSmsManagerForSubscriptionId(sub) else SmsManager.getDefault()
    }

    private fun pending(ctx: Context, action: String, code: Int, uri: Uri, extra: (Intent) -> Unit = {}): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, code, Intent(action).setClass(ctx, SmsActionReceiver::class.java).setData(uri).also(extra),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )

    /** Sends a text message to each of [to] (a group of recipients goes as a multimedia message). */
    fun sendText(ctx: Context, to: List<String>, text: String, sub: Int = -1): Boolean {
        if (to.isEmpty() || text.isBlank()) return false
        if (to.size > 1) return sendMms(ctx, to, text, emptyList(), sub)
        val address = to[0]
        val thread = threadFor(ctx, to)
        val v = ContentValues().apply {
            put("address", address); put("body", text); put("date", System.currentTimeMillis())
            put("read", 1); put("seen", 1); put("type", Telephony.Sms.MESSAGE_TYPE_OUTBOX); put("thread_id", thread)
            if (sub >= 0) put("sub_id", sub)
        }
        val row = try { ctx.contentResolver.insert(Telephony.Sms.CONTENT_URI, v) } catch (e: Exception) { null }
        val id = row?.lastPathSegment?.toLongOrNull() ?: -1L
        return try {
            val mgr = manager(ctx, sub)
            val parts = mgr.divideMessage(text)
            val sentI = ArrayList<PendingIntent>()
            val delI = ArrayList<PendingIntent>()
            for (i in parts.indices) {
                sentI += pending(ctx, SmsActions.SENT, (id * 100 + i).toInt(), Uri.parse("koma-sms://sent/$id"))
                delI += pending(ctx, SmsActions.DELIVERED, (id * 100 + i + 50).toInt(), Uri.parse("koma-sms://delivered/$id"))
            }
            if (parts.size > 1) mgr.sendMultipartTextMessage(address, null, parts, sentI, delI)
            else mgr.sendTextMessage(address, null, text, sentI[0], delI[0])
            true
        } catch (e: Exception) {
            if (id >= 0) setBox(ctx, id, Telephony.Sms.MESSAGE_TYPE_FAILED)
            false
        }
    }

    fun setBox(ctx: Context, smsId: Long, box: Int) {
        try { ctx.contentResolver.update(Uri.parse("content://sms/$smsId"), ContentValues().apply { put("type", box) }, null, null) } catch (e: Exception) { }
    }

    fun setDelivered(ctx: Context, smsId: Long) {
        try { ctx.contentResolver.update(Uri.parse("content://sms/$smsId"), ContentValues().apply { put("status", 0) }, null, null) } catch (e: Exception) { }
    }

    /** A picture (or other media) to send: [uri] to read from, [type] its media type. */
    class Attachment(val uri: Uri, val type: String)

    /** The size a multimedia message may be on this phone's network, in bytes. */
    private fun mmsLimit(ctx: Context, sub: Int): Int = try {
        val b = manager(ctx, sub).carrierConfigValues
        val v = b.getInt("maxMessageSize", 300 * 1024)
        (if (v <= 0) 300 * 1024 else v).coerceAtMost(1024 * 1024)
    } catch (e: Exception) {
        300 * 1024
    }

    /** Why the last [sendMms] gave up, in words for the person; empty when it did not. */
    @Volatile var lastError: String = ""

    /** The size of what [uri] points at, or -1. */
    private fun sizeOf(ctx: Context, uri: Uri): Long = try { ctx.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L } catch (e: Exception) { -1L }

    /** Sends [text] and [media] as a multimedia message to [to]. */
    fun sendMms(ctx: Context, to: List<String>, text: String, media: List<Attachment>, sub: Int = -1): Boolean {
        lastError = ""
        // Some carriers (Jio among them) switch picture messages off altogether; the phone would refuse the message later with an error, so say it now.
        val enabled = try { manager(ctx, sub).carrierConfigValues.getBoolean("enabledMMS", true) } catch (e: Exception) { true }
        if (!enabled) { lastError = "This SIM has MMS turned off, so pictures cannot be sent on it. Try the other SIM."; return false }
        return try {
            val limit = mmsLimit(ctx, sub) - 8 * 1024
            val parts = ArrayList<MmsBody>()
            var used = text.toByteArray().size
            val photos = media.filter { it.type.startsWith("image/") }
            for ((i, m) in media.withIndex()) {
                if (m.type.startsWith("image/")) {
                    val share = ((limit - used).coerceAtLeast(40 * 1024)) / photos.size.coerceAtLeast(1)
                    val jpg = MmsMedia.squeeze(ctx, m.uri, share) ?: run { lastError = "That picture could not be read"; return false }
                    used += jpg.size
                    parts += MmsBody("image/jpeg", jpg, "image$i.jpg")
                } else {
                    val size = sizeOf(ctx, m.uri)
                    if (size > limit - used) { lastError = "Too big for a picture message (limit about ${limit / 1024} KB)"; return false }
                    val bytes = ctx.contentResolver.openInputStream(m.uri)?.use { it.readBytes() } ?: run { lastError = "That file could not be read"; return false }
                    used += bytes.size
                    parts += MmsBody(m.type, bytes, "file$i")
                }
            }
            if (used > limit + 8 * 1024) { lastError = "Too big for a picture message (limit about ${limit / 1024} KB)"; return false }
            if (text.isNotBlank()) parts += MmsBody("text/plain", text.toByteArray(Charsets.UTF_8), "text.txt")
            if (parts.isEmpty()) return false

            val thread = threadFor(ctx, to)
            val now = System.currentTimeMillis()
            val id = MmsProvider.insertOutgoing(ctx, thread, to, parts, sub, now)
            val pdu = MmsPdu.encodeSend(to, parts, null, "koma" + now, now / 1000)
            val file = MmsFiles.create(ctx, "send$now.dat", pdu)
            val uri = MmsFiles.uri(file.name)
            grant(ctx, uri)
            manager(ctx, sub).sendMultimediaMessage(ctx, uri, null, null, pending(ctx, SmsActions.MMS_SENT, id.toInt(), Uri.parse("koma-sms://mms/$id")) { it.putExtra("file", file.name).putExtra("mms", id) })
            true
        } catch (e: Exception) {
            lastError = "Could not send: " + (e.message ?: e.javaClass.simpleName)
            false
        }
    }

    internal fun grant(ctx: Context, uri: Uri) {
        for (p in listOf("com.android.phone", "com.android.mms.service", "com.android.providers.telephony")) {
            try { ctx.grantUriPermission(p, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (e: Exception) { }
        }
    }

    /** Asks the network for the message a push notice announced. The result arrives at [SmsActions.MMS_DOWNLOADED]. */
    fun download(ctx: Context, notice: MmsNotice, sub: Int) {
        try {
            val name = "get" + System.currentTimeMillis() + ".dat"
            MmsFiles.create(ctx, name, ByteArray(0))
            val uri = MmsFiles.uri(name)
            grant(ctx, uri)
            val done = pending(ctx, SmsActions.MMS_DOWNLOADED, (System.currentTimeMillis() and 0xFFFFFF).toInt(), Uri.parse("koma-sms://down/$name")) {
                it.putExtra("file", name).putExtra("from", notice.from).putExtra("sub", sub)
            }
            manager(ctx, sub).downloadMultimediaMessage(ctx, notice.location, uri, null, done)
        } catch (e: Exception) {
            MmsProvider.insertNote(ctx, notice.from, "A picture message could not be downloaded.", sub)
        }
    }

    // ---- Scheduled ----

    fun schedule(ctx: Context, to: List<String>, text: String, at: Long, sub: Int) {
        val list = SmsMeta.scheduled(ctx) + SmsMeta.Scheduled(at xor (text.hashCode().toLong() shl 20), to, text, at, sub)
        SmsMeta.saveScheduled(ctx, list)
        setAlarm(ctx)
    }

    fun cancelScheduled(ctx: Context, id: Long) {
        SmsMeta.saveScheduled(ctx, SmsMeta.scheduled(ctx).filter { it.id != id })
        setAlarm(ctx)
    }

    /** Changes a waiting message's text and time. */
    fun editScheduled(ctx: Context, id: Long, text: String, at: Long) {
        SmsMeta.saveScheduled(ctx, SmsMeta.scheduled(ctx).map { if (it.id == id) SmsMeta.Scheduled(it.id, it.to, text, at, it.sub) else it })
        setAlarm(ctx)
    }

    /** Takes a waiting message out of the schedule and returns it, so the caller can send it now. */
    fun takeScheduled(ctx: Context, id: Long): SmsMeta.Scheduled? {
        val all = SmsMeta.scheduled(ctx)
        val s = all.firstOrNull { it.id == id } ?: return null
        SmsMeta.saveScheduled(ctx, all.filter { it.id != id })
        setAlarm(ctx)
        return s
    }

    /** Sets one alarm for the next message that is due. */
    fun setAlarm(ctx: Context) {
        val am = ctx.getSystemService(android.app.AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, 7701, Intent(SmsActions.SCHEDULE).setClass(ctx, SmsActionReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val next = SmsMeta.scheduled(ctx).minOfOrNull { it.at }
        if (next == null) { am.cancel(pi); return }
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, next, pi)
            else am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, next, pi)
        } catch (e: Exception) {
        }
    }

    /** Sends every scheduled message that is due, and sets the alarm for the next. */
    fun sendDue(ctx: Context) {
        val now = System.currentTimeMillis()
        val all = SmsMeta.scheduled(ctx)
        val due = all.filter { it.at <= now + 1000 }
        SmsMeta.saveScheduled(ctx, all - due.toSet())
        for (s in due) sendText(ctx, s.to, s.text, s.sub)
        setAlarm(ctx)
    }

    /** The thread already holding a conversation with exactly these people, or -1 when there is none yet. */
    fun threadOf(ctx: Context, to: List<String>): Long =
        threads(ctx).firstOrNull { t -> t.addresses.size == to.size && t.addresses.all { a -> to.any { SmsLogic.same(it, a) } } }?.id ?: -1L

    /** A thread id from the address, for deep links like sms:+91... */
    fun threadIdForNumber(ctx: Context, number: String): Long {
        val t = threads(ctx).firstOrNull { it.addresses.size == 1 && SmsLogic.same(it.addresses[0], number) }
        return t?.id ?: -1L
    }
}

/** Actions of the broadcasts the messaging code sends to itself. */
object SmsActions {
    const val SENT = "app.koma.launcher.SMS_SENT"
    const val DELIVERED = "app.koma.launcher.SMS_DELIVERED"
    const val MMS_SENT = "app.koma.launcher.MMS_SENT"
    const val MMS_DOWNLOADED = "app.koma.launcher.MMS_DOWNLOADED"
    const val SCHEDULE = "app.koma.launcher.SMS_SCHEDULE"
    const val REPLY = "app.koma.launcher.SMS_REPLY"
    const val READ = "app.koma.launcher.SMS_READ"
    const val COPY = "app.koma.launcher.SMS_COPY"
    const val KEY_REPLY = "reply"
}
