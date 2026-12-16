package app.koma.launcher.data

import java.io.ByteArrayOutputStream

/** One piece of a multimedia message: [type] is a media type, [data] its bytes, [name] a file name. */
class MmsBody(val type: String, val data: ByteArray, val name: String)

/** What a multimedia message holds, decoded. [from] is the sender, [date] is in seconds. */
class MmsDecoded(val from: String, val to: List<String>, val subject: String?, val date: Long, val parts: List<MmsBody>)

/** The "you have a picture message" notice a carrier pushes: where to fetch the message and how big it is. */
class MmsNotice(val location: String, val from: String, val transactionId: String, val size: Long)

/**
 * Just enough of the WAP / MMS binary format (OMA MMS 1.2 encapsulation) to send a message with text and
 * pictures, to read the push notice that announces an incoming one, and to read the message once fetched.
 */
object MmsPdu {
    private val wellKnown = arrayOf(
        "*/*", "text/*", "text/html", "text/plain", "text/x-hdml", "text/x-ttml", "text/x-vCalendar", "text/x-vCard",
        "text/vnd.wap.wml", "text/vnd.wap.wmlscript", "text/vnd.wap.wta-event", "multipart/*", "multipart/mixed",
        "multipart/form-data", "multipart/byteranges", "multipart/alternative", "application/*", "application/java-vm",
        "application/x-www-form-urlencoded", "application/x-hdmlc", "application/vnd.wap.wmlc", "application/vnd.wap.wmlscriptc",
        "application/vnd.wap.wta-eventc", "application/vnd.wap.uaprof", "application/vnd.wap.wtls-ca-certificate",
        "application/vnd.wap.wtls-user-certificate", "application/x-x509-ca-cert", "application/x-x509-user-cert",
        "image/*", "image/gif", "image/jpeg", "image/tiff", "image/png", "image/vnd.wap.wbmp",
    )

    // ---- Writing ----

    private fun ByteArrayOutputStream.text(s: String) { write(s.toByteArray(Charsets.UTF_8)); write(0) }

    private fun ByteArrayOutputStream.uintvar(v: Int) {
        var x = v
        val tmp = ArrayList<Int>()
        tmp += x and 0x7F
        x = x ushr 7
        while (x > 0) { tmp += (x and 0x7F) or 0x80; x = x ushr 7 }
        for (i in tmp.indices.reversed()) write(tmp[i])
    }

    private fun ByteArrayOutputStream.longInt(v: Long) {
        var n = 8
        while (n > 1 && ((v shr ((n - 1) * 8)) and 0xFF) == 0L) n--
        write(n)
        for (i in n - 1 downTo 0) write(((v shr (i * 8)) and 0xFF).toInt())
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** The slide description carriers and other phones expect to find first in a message with pictures: one slide per piece. */
    private fun smil(parts: List<MmsBody>): ByteArray {
        val body = parts.joinToString("") { p ->
            val tag = when {
                p.type.startsWith("image/") -> "<img src=\"${esc(p.name)}\" region=\"Image\"/>"
                p.type.startsWith("video/") -> "<video src=\"${esc(p.name)}\" region=\"Image\"/>"
                p.type.startsWith("audio/") -> "<audio src=\"${esc(p.name)}\"/>"
                else -> "<text src=\"${esc(p.name)}\" region=\"Text\"/>"
            }
            "<par dur=\"5000ms\">$tag</par>"
        }
        return ("<smil><head><layout><root-layout/><region id=\"Image\" fit=\"meet\" top=\"0\" left=\"0\" height=\"80%\" width=\"100%\"/>" +
            "<region id=\"Text\" fit=\"meet\" top=\"80%\" left=\"0\" height=\"20%\" width=\"100%\"/></layout></head><body>$body</body></smil>").toByteArray(Charsets.UTF_8)
    }

    /** Builds a send request (m-send-req) to [to] with [parts]; [txId] is any unique text. A message with pictures gets a slide description first. */
    fun encodeSend(to: List<String>, content: List<MmsBody>, subject: String?, txId: String, nowSeconds: Long): ByteArray {
        val withSmil = content.any { !it.type.startsWith("text/") }
        val parts = if (withSmil) listOf(MmsBody("application/smil", smil(content), "smil.xml")) + content else content
        val o = ByteArrayOutputStream()
        o.write(0x8C); o.write(0x80)                 // message type: m-send-req
        o.write(0x98); o.text(txId)                  // transaction id
        o.write(0x8D); o.write(0x90)                 // version 1.0
        o.write(0x85); o.longInt(nowSeconds)         // date
        o.write(0x89); o.write(1); o.write(0x81)     // from: insert address (the network fills it in)
        for (t in to) { o.write(0x97); o.text(if (t.contains("@")) "$t/TYPE=EMAIL" else "$t/TYPE=PLMN") }
        if (!subject.isNullOrEmpty()) { o.write(0x96); o.write(0xEA); o.text(subject) }
        o.write(0x8A); o.write(0x80)                 // class: personal
        o.write(0x8F); o.write(0x81)                 // priority: normal
        o.write(0x90); o.write(0x81)                 // read report: no
        o.write(0x91); o.write(0x81)                 // delivery report: no
        o.write(0x84)                                // content type
        if (withSmil) {
            // application/vnd.wap.multipart.related, starting at the slide description
            val ct = ByteArrayOutputStream()
            ct.write(0xB3); ct.write(0x99); ct.text("<smil>"); ct.write(0x89); ct.text("application/smil")
            o.write(ct.size()); o.write(ct.toByteArray())
        } else o.write(0xA3)                         // application/vnd.wap.multipart.mixed
        o.uintvar(parts.size)
        for ((i, p) in parts.withIndex()) {
            val h = ByteArrayOutputStream()
            if (p.type.startsWith("text/")) {
                val ct = ByteArrayOutputStream()
                ct.text(p.type); ct.write(0x81); ct.write(0xEA)   // charset=utf-8
                h.write(ct.size()); h.write(ct.toByteArray())
            } else {
                h.text(p.type)
            }
            h.write(0x8E); h.text(p.name)            // content location
            h.write(0xC0); h.write(0x22); h.text(if (withSmil && i == 0) "<smil>" else "<part${if (withSmil) i - 1 else i}>")   // content id, in quotes
            o.uintvar(h.size()); o.uintvar(p.data.size)
            o.write(h.toByteArray()); o.write(p.data)
        }
        return o.toByteArray()
    }

    // ---- Reading ----

    private class Reader(val b: ByteArray, var p: Int = 0) {
        val more get() = p < b.size
        fun peek() = b[p].toInt() and 0xFF
        fun u8(): Int = b[p++].toInt() and 0xFF
        fun uintvar(): Int {
            var v = 0
            while (more) {
                val x = u8()
                v = (v shl 7) or (x and 0x7F)
                if (x and 0x80 == 0) break
            }
            return v
        }
        fun text(): String {
            var e = p
            while (e < b.size && b[e].toInt() != 0) e++
            var s = p
            if (s < e && (b[s].toInt() and 0xFF) == 0x7F) s++      // a quote mark before text that starts with a high character
            val out = String(b, s, (e - s).coerceAtLeast(0), Charsets.UTF_8)
            p = (e + 1).coerceAtMost(b.size)
            return out
        }
        fun longInt(): Long {
            val n = u8()
            var v = 0L
            repeat(n) { v = (v shl 8) or u8().toLong() }
            return v
        }
        /** A length that tells how many bytes of value follow: a byte up to 30, or 31 then a uintvar. */
        fun valueLength(): Int = if (peek() == 31) { u8(); uintvar() } else u8()
        /** Skips one header value, whatever its shape. */
        fun skipValue() {
            if (!more) return
            val x = peek()
            when {
                x >= 0x80 -> p++
                x <= 31 -> { val n = valueLength(); p = (p + n).coerceAtMost(b.size) }
                else -> text()
            }
        }
        /** An address: a length-quoted token then text, or plain text. */
        fun address(): String {
            val x = peek()
            if (x >= 0x80) { p++; return "" }
            if (x < 32) {
                val n = valueLength()
                val end = (p + n).coerceAtMost(b.size)
                var s = ""
                if (p < end) {
                    val token = u8()
                    if (token == 0x80 && p < end) s = text()
                }
                p = end
                return clean(s)
            }
            return clean(text())
        }
        fun encoded(): String {
            val x = peek()
            if (x < 32) {
                val n = valueLength()
                val end = (p + n).coerceAtMost(b.size)
                if (p < end) u8()                               // character set
                val s = if (p < end) text() else ""
                p = end
                return s
            }
            return text()
        }
    }

    private fun clean(a: String): String = a.substringBefore("/TYPE=")

    private fun contentTypeName(r: Reader): String {
        val x = r.peek()
        if (x >= 0x80) { r.p++; return wellKnown.getOrNull(x and 0x7F) ?: "application/octet-stream" }
        if (x < 32) {
            val n = r.valueLength()
            val end = (r.p + n).coerceAtMost(r.b.size)
            val name = if (r.p < end && r.peek() >= 0x80) { val k = r.u8(); wellKnown.getOrNull(k and 0x7F) ?: "application/octet-stream" }
            else if (r.p < end) r.text() else ""
            r.p = end
            return name
        }
        return r.text()
    }

    /** Reads a push notice (m-notification-ind) from the bytes the system hands to a WAP push receiver; null if it is not one. */
    fun parseNotice(bytes: ByteArray): MmsNotice? {
        try {
            val r = Reader(bytes)
            var type = 0
            var loc = ""
            var from = ""
            var tx = ""
            var size = 0L
            while (r.more) {
                val h = r.u8()
                if (h < 0x80) { r.p--; r.text(); r.skipValue(); continue }
                when (h and 0x7F) {
                    0x0C -> type = r.u8() and 0x7F
                    0x18 -> tx = r.text()
                    0x09 -> from = r.address()
                    0x0E -> size = r.longInt()
                    0x03 -> loc = r.text()
                    else -> r.skipValue()
                }
            }
            if (type != 0x02 || loc.isEmpty()) return null
            return MmsNotice(loc, from, tx, size)
        } catch (e: Exception) {
            return null
        }
    }

    /** Reads a fetched message (m-retrieve-conf) or a message the system gave back; null when it is not readable. */
    fun parseMessage(bytes: ByteArray): MmsDecoded? {
        try {
            val r = Reader(bytes)
            var from = ""
            val to = ArrayList<String>()
            var subject: String? = null
            var date = 0L
            var body = false
            while (r.more && !body) {
                val h = r.u8()
                if (h < 0x80) { r.p--; r.text(); r.skipValue(); continue }
                when (h and 0x7F) {
                    0x09 -> from = r.address()
                    0x17 -> to += r.address()
                    0x16 -> subject = r.encoded()
                    0x05 -> date = r.longInt()
                    0x04 -> { contentTypeName(r); body = true }
                    else -> r.skipValue()
                }
            }
            if (!body) return null
            val parts = ArrayList<MmsBody>()
            val count = r.uintvar()
            repeat(count) {
                val hl = r.uintvar()
                val dl = r.uintvar()
                val hEnd = (r.p + hl).coerceAtMost(bytes.size)
                val type = if (r.p < hEnd) contentTypeName(r) else "application/octet-stream"
                var name = ""
                var cid = ""
                while (r.p < hEnd) {
                    val k = r.u8()
                    when (k) {
                        0x8E -> name = r.text()
                        0xC0 -> cid = r.text()
                        0xAE, 0xC5 -> r.skipValue()
                        else -> if (k >= 0x80) r.skipValue() else { r.p--; r.text(); r.skipValue() }
                    }
                }
                r.p = hEnd
                val end = (r.p + dl).coerceAtMost(bytes.size)
                val data = bytes.copyOfRange(r.p, end)
                r.p = end
                parts += MmsBody(type.substringBefore(';').trim().lowercase(), data, name.ifEmpty { cid.trim('<', '>') })
            }
            return MmsDecoded(from, to, subject, date, parts)
        } catch (e: Exception) {
            return null
        }
    }
}
