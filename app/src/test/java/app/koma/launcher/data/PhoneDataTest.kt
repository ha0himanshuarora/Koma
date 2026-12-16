package app.koma.launcher.data

import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneDataTest {
    private val zone = ZoneId.of("UTC")
    private fun at(day: LocalDate, hour: Int) = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()
    private fun call(id: Long, number: String, type: Int, date: Long) = CallEntry(id, number, "", type, date, 0, false)

    @Test fun tailIgnoresFormattingAndCountryCode() {
        assertEquals(PhoneData.tail("+1 (415) 555-0123"), PhoneData.tail("4155550123"))
        assertEquals("", PhoneData.tail("+"))
    }

    @Test fun bookFindsByNumberAcrossFormats() {
        val book = PhoneBook(listOf(Contact(1, "k", "Asha", listOf("+91 98765 43210"), true, null)))
        assertNotNull(book.find("098765-43210"))
        assertNull(book.find("12345"))
        assertEquals(1, book.favourites.size)
    }

    @Test fun groupFoldsSameNumberSameDayAndType() {
        val d = LocalDate.of(2026, 12, 16)
        val list = listOf(
            call(1, "100", PhoneData.MISSED, at(d, 12)),
            call(2, "100", PhoneData.MISSED, at(d, 10)),
            call(3, "200", PhoneData.INCOMING, at(d, 9)),
            call(4, "100", PhoneData.MISSED, at(d.minusDays(1), 20)),
        )
        val g = PhoneData.group(list, zone)
        assertEquals(listOf(2, 1, 1), g.map { it.count })
        assertEquals(1L, g[0].first.id)
        assertEquals(emptyList<CallGroup>(), PhoneData.group(emptyList(), zone))
    }

    @Test fun dayLabels() {
        val today = LocalDate.of(2026, 12, 16)
        assertEquals("Today", PhoneData.dayLabel(at(today, 8), today, zone))
        assertEquals("Yesterday", PhoneData.dayLabel(at(today.minusDays(1), 8), today, zone))
        assertEquals("Monday", PhoneData.dayLabel(at(LocalDate.of(2026, 12, 14), 8), today, zone))
        assertEquals("1 Dec", PhoneData.dayLabel(at(LocalDate.of(2026, 12, 1), 8), today, zone))
        assertEquals("1 Dec 2025", PhoneData.dayLabel(at(LocalDate.of(2025, 12, 1), 8), today, zone))
    }

    @Test fun durationsAndInitials() {
        assertEquals("42s", PhoneData.duration(42))
        assertEquals("3m 05s", PhoneData.duration(185))
        assertEquals("1h 02m", PhoneData.duration(3720))
        assertEquals("AS", PhoneData.initials("Asha Rao Sharma"))
        assertEquals("AS", PhoneData.initials("Asha Sharma"))
        assertEquals("A", PhoneData.initials("asha"))
        assertEquals("", PhoneData.initials("+91 98765"))
    }

    @Test fun keypadSpelling() {
        assertEquals("2742", PhoneData.t9("Asha"))
        assertEquals("2742", PhoneData.t9("ASHA"))
        assertEquals("98765", PhoneData.t9("+9 8-7 6 5"))
    }

    @Test fun suggestMatchesNamesAndNumbers() {
        val book = PhoneBook(listOf(
            Contact(1, "a", "Asha Rao", listOf("+91 98765 43210"), false, null),
            Contact(2, "b", "Bob", listOf("555 2742"), false, null),
        ))
        assertEquals(listOf(1L, 2L), PhoneData.suggest(book, "27").map { it.id })
        assertEquals(listOf(1L, 2L), PhoneData.suggest(book, "2742").map { it.id }.sorted())
        assertEquals(listOf(2L), PhoneData.suggest(book, "262").map { it.id })
        assertEquals(emptyList<Contact>(), PhoneData.suggest(book, ""))
        assertEquals(emptyList<Contact>(), PhoneData.suggest(book, "000"))
    }

    @Test fun groupCanBeSwitchedOff() {
        val d = LocalDate.of(2026, 12, 16)
        val list = listOf(call(1, "100", PhoneData.MISSED, at(d, 12)), call(2, "100", PhoneData.MISSED, at(d, 10)))
        assertEquals(listOf(1, 1), PhoneData.group(list, zone, fold = false).map { it.count })
    }
}
