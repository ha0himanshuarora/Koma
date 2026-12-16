package app.koma.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class SmsLogicTest {
    @Test fun findsTheCodeInCommonMessages() {
        assertEquals("482913", SmsLogic.otp("482913 is your OTP for login. Do not share it."))
        assertEquals("1234", SmsLogic.otp("Your verification code is 1234"))
        assertEquals("123456", SmsLogic.otp("Use code 123-456 to verify your account"))
        assertEquals("5678", SmsLogic.otp("Your OTP is 5678. Valid till 2026."))
    }

    @Test fun ignoresMessagesThatAreNotCodes() {
        assertNull(SmsLogic.otp("Meet me at 5 pm near gate 12"))
        assertNull(SmsLogic.otp("Your order 123456 has shipped"))
    }

    @Test fun findsLinksAndSplitsText() {
        assertEquals(listOf("https://example.com/a?b=1", "www.test.in"), SmsLogic.links("See https://example.com/a?b=1, or www.test.in."))
        assertEquals(listOf("see " to false, "https://x.io" to true, " now" to false), SmsLogic.pieces("see https://x.io now"))
        assertEquals("https://www.a.com", SmsLogic.openable("www.a.com"))
    }

    @Test fun spamNeedsAnUnknownSender() {
        assertTrue(SmsLogic.looksLikeSpam("Congratulations! You have won a prize. Click here", saved = false))
        assertFalse(SmsLogic.looksLikeSpam("Congratulations! You have won a prize. Click here", saved = true))
        assertFalse(SmsLogic.looksLikeSpam("See you at dinner", saved = false))
    }

    @Test fun comparesNumbersByTheirLastDigits() {
        assertTrue(SmsLogic.same("+91 98765 43210", "09876543210"))
        assertFalse(SmsLogic.same("+91 98765 43210", "+91 98765 43211"))
        assertTrue(SmsLogic.same("AX-HDFCBK", "ax-hdfcbk"))
        assertTrue(SmsLogic.isSenderId("JD-AMAZON"))
        assertFalse(SmsLogic.isSenderId("+919876543210"))
        assertEquals(listOf("98765", "12345"), SmsLogic.recipients("98765, 12345"))
    }

    @Test fun labelsDays() {
        val now = Calendar.getInstance().apply { set(2026, Calendar.DECEMBER, 16, 12, 0, 0) }.timeInMillis
        val today = now - 3_600_000L
        val yesterday = now - 24 * 3_600_000L
        assertEquals("Today", SmsLogic.dayLabel(today, now, Locale.ENGLISH))
        assertEquals("Yesterday", SmsLogic.dayLabel(yesterday, now, Locale.ENGLISH))
        assertTrue(SmsLogic.newDay(today, yesterday))
        assertFalse(SmsLogic.newDay(today, now))
    }

    @Test
    fun brandsAndShortCodesCannotBeReplied() {
        assertFalse(SmsLogic.canReach("AX-HDFCBK"))
        assertFalse(SmsLogic.canReach("56161"))
        assertFalse(SmsLogic.canReach("+911409876543"))
        assertFalse(SmsLogic.canReach("18001234567"))
        assertTrue(SmsLogic.canReach("+919872216261"))
        assertTrue(SmsLogic.canReach("9872216261"))
    }
}
