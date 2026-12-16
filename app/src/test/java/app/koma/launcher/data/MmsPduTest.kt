package app.koma.launcher.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream

class MmsPduTest {
    private fun ByteArrayOutputStream.text(s: String) { write(s.toByteArray()); write(0) }

    @Test fun readsAPushNotice() {
        val o = ByteArrayOutputStream()
        o.write(0x8C); o.write(0x82)
        o.write(0x98); o.text("tx42")
        o.write(0x8D); o.write(0x90)
        o.write(0x89); o.write(25); o.write(0x80); o.text("+919876543210/TYPE=PLMN")
        o.write(0x8A); o.write(0x80)
        o.write(0x8E); o.write(2); o.write(0x03); o.write(0xE8)
        o.write(0x88); o.write(0x05); o.write(0x81); o.write(0x03); o.write(0x02); o.write(0xA3); o.write(0x00)
        o.write(0x83); o.text("http://mms.example.net/get?id=7")
        val n = MmsPdu.parseNotice(o.toByteArray())
        assertNotNull(n)
        assertEquals("http://mms.example.net/get?id=7", n!!.location)
        assertEquals("tx42", n.transactionId)
        assertEquals(1000L, n.size)
    }

    @Test fun anythingElseIsNotANotice() {
        assertNull(MmsPdu.parseNotice(byteArrayOf(0x8C.toByte(), 0x84.toByte())))
        assertNull(MmsPdu.parseNotice(ByteArray(0)))
    }

    @Test fun aSentMessageReadsBackWithItsParts() {
        val jpg = ByteArray(300) { (it % 251).toByte() }
        val bytes = MmsPdu.encodeSend(listOf("+919876543210"), listOf(MmsBody("image/jpeg", jpg, "a.jpg"), MmsBody("text/plain", "hello ☺".toByteArray(), "t.txt")), null, "tx", 1_800_000_000L)
        val m = MmsPdu.parseMessage(bytes)
        assertNotNull(m)
        assertEquals(listOf("+919876543210"), m!!.to)
        // A slide description goes first when there are pictures; the real content follows it.
        assertEquals("application/smil", m.parts[0].type)
        val parts = m.parts.filter { !it.type.contains("smil") }
        assertEquals(2, parts.size)
        assertEquals("image/jpeg", parts[0].type)
        assertArrayEquals(jpg, parts[0].data)
        assertEquals("a.jpg", parts[0].name)
        assertEquals("text/plain", parts[1].type)
        assertEquals("hello ☺", String(parts[1].data))
    }

    @Test fun readsAMessageWithWellKnownTypes() {
        val o = ByteArrayOutputStream()
        o.write(0x8C); o.write(0x84)
        o.write(0x98); o.text("t")
        o.write(0x8D); o.write(0x90)
        o.write(0x89); o.write(12); o.write(0x80); o.text("+911234567")
        o.write(0x84); o.write(0xB3)
        o.write(2)
        // part 1: image/png (well known 0x20)
        o.write(1); o.write(3); o.write(0xA0); o.write(1); o.write(2); o.write(3)
        // part 2: text/plain (well known 0x03)
        o.write(1); o.write(2); o.write(0x83); o.write('h'.code); o.write('i'.code)
        val m = MmsPdu.parseMessage(o.toByteArray())
        assertNotNull(m)
        assertEquals("+911234567", m!!.from)
        assertEquals(listOf("image/png", "text/plain"), m.parts.map { it.type })
        assertEquals("hi", String(m.parts[1].data))
    }
}
