package app.koma.launcher.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.ByteArrayOutputStream
import java.io.File

/** Short-lived files the system reads and writes while it sends or fetches a multimedia message. */
class MmsFiles : ContentProvider() {
    override fun onCreate() = true
    override fun query(u: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun getType(u: Uri): String? = null
    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun delete(u: Uri, s: String?, a: Array<out String>?) = 0
    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<out String>?) = 0

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val name = uri.lastPathSegment ?: return null
        val f = file(context ?: return null, name)
        val m = when {
            mode.contains("w") && mode.contains("r") -> ParcelFileDescriptor.MODE_READ_WRITE
            mode.contains("w") -> ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE
            else -> ParcelFileDescriptor.MODE_READ_ONLY
        }
        return try { ParcelFileDescriptor.open(f, m) } catch (e: Exception) { null }
    }

    companion object {
        const val AUTHORITY = "app.koma.launcher.mmsfiles"

        private fun dir(ctx: Context): File = File(ctx.cacheDir, "mms").also { it.mkdirs() }
        fun file(ctx: Context, name: String): File = File(dir(ctx), File(name).name)
        fun uri(name: String): Uri = Uri.parse("content://$AUTHORITY/" + Uri.encode(File(name).name))
        fun create(ctx: Context, name: String, bytes: ByteArray): File = file(ctx, name).also { it.writeBytes(bytes) }

        /** Removes files older than a day. */
        fun tidy(ctx: Context) {
            val old = System.currentTimeMillis() - 24 * 3600 * 1000
            dir(ctx).listFiles()?.forEach { if (it.lastModified() < old) it.delete() }
        }
    }
}

/** Shrinks pictures so a multimedia message fits what the network allows. */
object MmsMedia {
    /** [uri] as a JPEG of at most [limit] bytes, or null when it cannot be read. */
    fun squeeze(ctx: Context, uri: Uri, limit: Int): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // Reading only the size returns no picture by design, so the stream, not the result, says whether the file opened.
        val opened = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds); true } ?: return null
        if (!opened || bounds.outWidth <= 0) return null
        var side = 1600
        while (side >= 200) {
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= side || bounds.outHeight / (sample * 2) >= side) sample *= 2
            val opt = BitmapFactory.Options().apply { inSampleSize = sample }
            val raw = ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opt) } ?: return null
            val scale = minOf(1f, side.toFloat() / maxOf(raw.width, raw.height))
            val bmp = if (scale < 1f) Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(1), (raw.height * scale).toInt().coerceAtLeast(1), true) else raw
            for (q in intArrayOf(90, 80, 70, 60, 50, 40)) {
                val o = ByteArrayOutputStream()
                bmp.compress(Bitmap.CompressFormat.JPEG, q, o)
                if (o.size() <= limit) return o.toByteArray()
            }
            side = (side * 0.75f).toInt()
        }
        return null
    }
}

/** Writes multimedia messages into the phone's message store (Koma must be the messaging app). */
object MmsProvider {
    private fun addr(ctx: Context, mmsId: Long, address: String, type: Int) {
        val v = ContentValues().apply { put("msg_id", mmsId); put("address", address); put("type", type); put("charset", 106) }
        try { ctx.contentResolver.insert(Uri.parse("content://mms/$mmsId/addr"), v) } catch (e: Exception) { }
    }

    private fun part(ctx: Context, mmsId: Long, p: MmsBody, index: Int) {
        val v = ContentValues().apply {
            put("mid", mmsId); put("ct", p.type); put("cid", "<part$index>"); put("cl", p.name); put("name", p.name)
            if (p.type == "text/plain") { put("chset", 106); put("text", String(p.data, Charsets.UTF_8)) }
        }
        val row = try { ctx.contentResolver.insert(Uri.parse("content://mms/$mmsId/part"), v) } catch (e: Exception) { null } ?: return
        if (p.type != "text/plain") {
            try { ctx.contentResolver.openOutputStream(row)?.use { it.write(p.data) } } catch (e: Exception) { }
        }
    }

    /** Stores a message about to be sent, in the outbox, and returns its id. */
    fun insertOutgoing(ctx: Context, thread: Long, to: List<String>, parts: List<MmsBody>, sub: Int, nowMs: Long): Long {
        val v = ContentValues().apply {
            put("thread_id", thread); put("date", nowMs / 1000); put("msg_box", 4); put("read", 1); put("seen", 1)
            put("m_type", 128); put("v", 18); put("ct_t", "application/vnd.wap.multipart.mixed"); put("sub_id", sub)
            put("pri", 129); put("rr", 129); put("d_rpt", 129); put("m_cls", "personal")
        }
        val uri = ctx.contentResolver.insert(Uri.parse("content://mms"), v) ?: return -1
        val id = uri.lastPathSegment!!.toLong()
        addr(ctx, id, "insert-address-token", 137)
        to.forEach { addr(ctx, id, it, 151) }
        parts.forEachIndexed { i, p -> part(ctx, id, p, i) }
        return id
    }

    fun setBox(ctx: Context, mmsId: Long, box: Int) {
        try { ctx.contentResolver.update(Uri.parse("content://mms/$mmsId"), ContentValues().apply { put("msg_box", box) }, null, null) } catch (e: Exception) { }
    }

    /** Stores a received message and returns its thread id, or -1. */
    fun insertIncoming(ctx: Context, m: MmsDecoded, fallbackFrom: String, sub: Int, nowMs: Long): Long {
        val from = m.from.ifEmpty { fallbackFrom }
        val everyone = (listOf(from) + m.to.filter { !SmsLogic.same(it, from) }).filter { it.isNotEmpty() }
        // A group message goes to the group's conversation: the sender and the others, minus this phone's own number.
        val thread = SmsStore.threadFor(ctx, if (everyone.size > 1) everyone.filter { !isMine(ctx, it) }.ifEmpty { listOf(from) } else listOf(from))
        val v = ContentValues().apply {
            put("thread_id", thread); put("date", nowMs / 1000); put("msg_box", 1); put("read", 0); put("seen", 0)
            put("m_type", 132); put("v", 18); put("ct_t", "application/vnd.wap.multipart.related"); put("sub_id", sub)
            if (!m.subject.isNullOrEmpty()) put("sub", m.subject)
        }
        val uri = ctx.contentResolver.insert(Uri.parse("content://mms"), v) ?: return -1
        val id = uri.lastPathSegment!!.toLong()
        addr(ctx, id, from, 137)
        m.to.forEach { addr(ctx, id, it, 151) }
        m.parts.forEachIndexed { i, p -> if (!p.type.contains("smil")) part(ctx, id, p, i) }
        return thread
    }

    private fun isMine(ctx: Context, number: String): Boolean = try {
        val tm = ctx.getSystemService(android.telephony.TelephonyManager::class.java)
        @Suppress("DEPRECATION", "MissingPermission")
        val own = tm.line1Number
        !own.isNullOrEmpty() && SmsLogic.same(own, number)
    } catch (e: Exception) {
        false
    }

    /** A one-line note in the inbox, for something that could not be fetched. */
    fun insertNote(ctx: Context, from: String, text: String, sub: Int) {
        val v = ContentValues().apply {
            put("address", from.ifEmpty { "Unknown" }); put("body", text); put("date", System.currentTimeMillis()); put("read", 0); put("type", 1)
            put("thread_id", SmsStore.threadFor(ctx, listOf(from.ifEmpty { "Unknown" }))); if (sub >= 0) put("sub_id", sub)
        }
        try { ctx.contentResolver.insert(android.provider.Telephony.Sms.Inbox.CONTENT_URI, v) } catch (e: Exception) { }
    }
}
