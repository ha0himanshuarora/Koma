package app.koma.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneLogicTest {
    private fun entry(type: Int, seconds: Long = 0, date: Long = 1000) = CallEntry(1, "+15551234", "", type, date, seconds, false)

    @Test fun regionComesFromCallingCode() {
        assertEquals("India", PhoneLogic.region("+91 98765 43210"))
        assertEquals("United Kingdom", PhoneLogic.region("0044 20 7946 0000"))
        assertEquals("United States / Canada", PhoneLogic.region("+1 555 123 4567"))
        assertEquals("United Arab Emirates", PhoneLogic.region("+971 50 123 4567"))
    }

    @Test fun regionNeedsAnInternationalPrefix() {
        assertNull(PhoneLogic.region("98765 43210"))
        assertNull(PhoneLogic.region(""))
        assertNull(PhoneLogic.region("+999 123"))
    }

    @Test fun statsCountEachKind() {
        val s = PhoneLogic.stats(listOf(entry(PhoneData.INCOMING, 60, 10), entry(PhoneData.INCOMING, 0, 20), entry(PhoneData.OUTGOING, 30, 30), entry(PhoneData.MISSED, 0, 40), entry(PhoneData.REJECTED, 0, 50)))
        assertEquals(5, s.total)
        assertEquals(2, s.incoming)
        assertEquals(1, s.answered)
        assertEquals(1, s.outgoing)
        assertEquals(1, s.missed)
        assertEquals(1, s.declined)
        assertEquals(90L, s.talkSeconds)
        assertEquals(50L, s.last)
    }

    @Test fun statsOfNothing() {
        val s = PhoneLogic.stats(emptyList())
        assertEquals(0, s.total)
        assertEquals(0L, s.last)
    }

    @Test fun spamNeedsRepeatedUnansweredCallsFromAStranger() {
        val ring = PhoneLogic.stats(List(3) { entry(PhoneData.MISSED) })
        assertTrue(PhoneLogic.looksSpammy(ring, known = false))
        assertFalse(PhoneLogic.looksSpammy(ring, known = true))
        assertFalse(PhoneLogic.looksSpammy(PhoneLogic.stats(List(2) { entry(PhoneData.MISSED) }), known = false))
        assertFalse(PhoneLogic.looksSpammy(PhoneLogic.stats(List(3) { entry(PhoneData.MISSED) } + entry(PhoneData.OUTGOING, 20)), known = false))
        assertFalse(PhoneLogic.looksSpammy(PhoneLogic.stats(List(3) { entry(PhoneData.MISSED) } + entry(PhoneData.INCOMING, 20)), known = false))
    }

    @Test fun declineMessagesRoundTrip() {
        val raw = PhoneLogic.encodeDeclines(listOf(" One ", "", "Two\nlines"))
        assertEquals(listOf("One", "Two lines"), PhoneLogic.decodeDeclines(raw))
    }

    @Test fun noSavedDeclineMessagesMeansTheBuiltInOnes() {
        assertEquals(PhoneLogic.defaultDeclines, PhoneLogic.decodeDeclines(""))
        assertEquals(PhoneLogic.defaultDeclines, PhoneLogic.decodeDeclines(PhoneLogic.encodeDeclines(listOf("  ", ""))))
    }

    @Test fun labelsMapBothWays() {
        PhoneLogic.phoneLabels.forEach { assertEquals(it, PhoneLogic.phoneLabel(PhoneLogic.phoneType(it))) }
        PhoneLogic.emailLabels.forEach { assertEquals(it, PhoneLogic.emailLabel(PhoneLogic.emailType(it))) }
        assertEquals("Other", PhoneLogic.phoneLabel(99))
        assertEquals(7, PhoneLogic.phoneType("Pager"))
    }

    @Test fun draftDropsBlankRows() {
        val d = ContactDraft(" Ann ", "", " ", listOf(Labeled("Mobile", " 555 "), Labeled("Work", "  ")), listOf(Labeled("Home", "")), "  ").cleaned()
        assertEquals("Ann", d.first)
        assertEquals(1, d.phones.size)
        assertEquals("555", d.phones[0].value)
        assertTrue(d.emails.isEmpty())
        assertEquals("", d.note)
    }

    @Test fun emptyDraftIsEmpty() {
        assertTrue(ContactDraft().isEmpty)
        assertFalse(ContactDraft(first = "A").isEmpty)
        assertFalse(ContactDraft().withNumber("123").isEmpty)
    }

    @Test fun displayNameFallsBackToCompany() {
        assertEquals("Ann Lee", ContactDraft(first = "Ann", last = "Lee").displayName)
        assertEquals("Acme", ContactDraft(company = "Acme").displayName)
    }

    @Test fun withNumberFillsTheFirstEmptyRow() {
        assertEquals("555", ContactDraft().withNumber("555").phones[0].value)
        val two = ContactDraft(phones = listOf(Labeled("Home", "111"))).withNumber("222")
        assertEquals(listOf("111", "222"), two.phones.map { it.value })
        assertEquals("Mobile", two.phones[1].label)
        assertEquals(1, ContactDraft().withNumber("").phones.size)
    }

    @Test fun differsIgnoresBlankRowsAndSpaces() {
        val a = ContactDraft(first = "Ann", phones = listOf(Labeled("Mobile", "555")))
        val b = ContactDraft(first = " Ann ", phones = listOf(Labeled("Mobile", "555"), Labeled("Home", "")))
        assertFalse(a.differsFrom(b))
        assertTrue(a.differsFrom(ContactDraft(first = "Ann", phones = listOf(Labeled("Work", "555")))))
        assertTrue(a.differsFrom(ContactDraft(first = "Ann", phones = listOf(Labeled("Mobile", "556")))))
    }

    @Test fun phoneAccountsRankBelowAppAccounts() {
        assertTrue(ContactStore.rank(null) < ContactStore.rank("com.whatsapp"))
        assertTrue(ContactStore.rank("com.google") < ContactStore.rank("com.whatsapp"))
        assertTrue(ContactStore.rank("com.android.sim") >= 5)
        assertTrue(ContactStore.rank("com.whatsapp") < ContactStore.rank("com.android.sim"))
    }

    @Test fun datesAreNormalised() {
        assertEquals("2001-04-23", PhoneLogic.normalizeDate("2001-04-23"))
        assertEquals("2001-04-23", PhoneLogic.normalizeDate("23/04/2001"))
        assertEquals("--04-23", PhoneLogic.normalizeDate("23-04"))
        assertEquals("2000-02-29", PhoneLogic.normalizeDate("2000-02-29"))
        assertNull(PhoneLogic.normalizeDate("2001-02-29"))
        assertNull(PhoneLogic.normalizeDate("2001-13-01"))
        assertNull(PhoneLogic.normalizeDate("hello"))
    }

    @Test fun datesReadFriendly() {
        assertEquals("23 Apr 2001", PhoneLogic.friendlyDate("2001-04-23"))
        assertEquals("23 Apr", PhoneLogic.friendlyDate("--04-23"))
    }

    @Test fun extraFieldsCountAsContent() {
        assertTrue(ContactDraft(phones = emptyList()).isEmpty)
        assertFalse(ContactDraft(nickname = "Bud", phones = emptyList()).isEmpty)
        assertFalse(ContactDraft(websites = listOf("a.com"), phones = emptyList()).isEmpty)
        assertTrue(ContactDraft(websites = listOf(" "), groups = setOf(3L), phones = emptyList()).isEmpty)
        val c = ContactDraft(relations = listOf(Labeled("Spouse", " Sam ")), dates = listOf(Labeled("Birthday", " "))).cleaned()
        assertEquals(listOf(Labeled("Spouse", "Sam")), c.relations)
        assertTrue(c.dates.isEmpty())
        assertTrue(ContactDraft(groups = setOf(1L)).differsFrom(ContactDraft()))
    }
}
