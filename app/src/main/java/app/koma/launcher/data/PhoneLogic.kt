package app.koma.launcher.data

/** What the log says about one number. */
class CallStats(
    val total: Int,
    val incoming: Int,
    val answered: Int,
    val outgoing: Int,
    val missed: Int,
    val declined: Int,
    val talkSeconds: Long,
    val last: Long,
)

/** One labelled value of a contact: a number or an address, with a name like "Mobile" or "Work". */
data class Labeled(val label: String, val value: String)

/** A contact as the editor shows it. Blank rows are dropped by [cleaned] before anything is saved. */
data class ContactDraft(
    val first: String = "",
    val last: String = "",
    val company: String = "",
    val phones: List<Labeled> = listOf(Labeled("Mobile", "")),
    val emails: List<Labeled> = emptyList(),
    val note: String = "",
    /** Where a new contact is kept: an account key from [ContactStore.accounts], or empty for the phone itself. */
    val account: String = "",
    val prefix: String = "",
    val middle: String = "",
    val suffix: String = "",
    val phonetic: String = "",
    val nickname: String = "",
    val title: String = "",
    val department: String = "",
    val addresses: List<Labeled> = emptyList(),
    /** Dates such as a birthday, stored as yyyy-MM-dd, or --MM-dd when the year is not known. */
    val dates: List<Labeled> = emptyList(),
    val websites: List<String> = emptyList(),
    val relations: List<Labeled> = emptyList(),
    /** The groups the contact is in, as ids from [ContactStore.groups]. */
    val groups: Set<Long> = emptySet(),
) {
    val displayName: String get() = listOf(first, last).filter { it.isNotBlank() }.joinToString(" ").ifBlank { company }

    fun cleaned() = copy(
        first = first.trim(), last = last.trim(), company = company.trim(), note = note.trim(),
        prefix = prefix.trim(), middle = middle.trim(), suffix = suffix.trim(), phonetic = phonetic.trim(), nickname = nickname.trim(),
        title = title.trim(), department = department.trim(),
        phones = phones.map { Labeled(it.label, it.value.trim()) }.filter { it.value.isNotEmpty() },
        emails = emails.map { Labeled(it.label, it.value.trim()) }.filter { it.value.isNotEmpty() },
        addresses = addresses.map { Labeled(it.label, it.value.trim()) }.filter { it.value.isNotEmpty() },
        dates = dates.map { Labeled(it.label, it.value.trim()) }.filter { it.value.isNotEmpty() },
        websites = websites.map { it.trim() }.filter { it.isNotEmpty() },
        relations = relations.map { Labeled(it.label, it.value.trim()) }.filter { it.value.isNotEmpty() },
    )

    /** True when there is nothing worth saving. Groups alone do not count. */
    val isEmpty: Boolean get() = cleaned().copy(groups = emptySet(), account = "") == ContactDraft(phones = emptyList())

    /** The same contact with [number] added: it fills the first empty row, or becomes a new row. */
    fun withNumber(number: String): ContactDraft {
        if (number.isBlank()) return this
        val at = phones.indexOfFirst { it.value.isBlank() }
        val list = if (at >= 0) phones.mapIndexed { i, p -> if (i == at) Labeled(p.label, number) else p } else phones + Labeled("Mobile", number)
        return copy(phones = list)
    }

    /** True when [other] differs from this draft in anything that would be saved. */
    fun differsFrom(other: ContactDraft): Boolean = cleaned() != other.cleaned()
}

/** Phone behaviour that needs no phone: places, statistics, labels and the quick decline messages. */
object PhoneLogic {
    private val countries = mapOf(
        "1" to "United States / Canada", "7" to "Russia / Kazakhstan", "20" to "Egypt", "27" to "South Africa", "30" to "Greece",
        "31" to "Netherlands", "32" to "Belgium", "33" to "France", "34" to "Spain", "36" to "Hungary", "39" to "Italy",
        "40" to "Romania", "41" to "Switzerland", "43" to "Austria", "44" to "United Kingdom", "45" to "Denmark", "46" to "Sweden",
        "47" to "Norway", "48" to "Poland", "49" to "Germany", "51" to "Peru", "52" to "Mexico", "53" to "Cuba", "54" to "Argentina",
        "55" to "Brazil", "56" to "Chile", "57" to "Colombia", "58" to "Venezuela", "60" to "Malaysia", "61" to "Australia",
        "62" to "Indonesia", "63" to "Philippines", "64" to "New Zealand", "65" to "Singapore", "66" to "Thailand", "81" to "Japan",
        "82" to "South Korea", "84" to "Vietnam", "86" to "China", "90" to "Turkey", "91" to "India", "92" to "Pakistan",
        "93" to "Afghanistan", "94" to "Sri Lanka", "95" to "Myanmar", "98" to "Iran", "212" to "Morocco", "213" to "Algeria",
        "216" to "Tunisia", "234" to "Nigeria", "254" to "Kenya", "255" to "Tanzania", "351" to "Portugal", "352" to "Luxembourg",
        "353" to "Ireland", "358" to "Finland", "380" to "Ukraine", "420" to "Czechia", "880" to "Bangladesh", "852" to "Hong Kong",
        "886" to "Taiwan", "960" to "Maldives", "961" to "Lebanon", "962" to "Jordan", "966" to "Saudi Arabia", "971" to "United Arab Emirates",
        "972" to "Israel", "974" to "Qatar", "977" to "Nepal",
    )

    /** The country a number belongs to, from its calling code. Only numbers written with + or 00 can be placed. */
    fun region(number: String): String? {
        val t = number.trim()
        if (!t.startsWith("+") && !t.startsWith("00")) return null
        val d = t.removePrefix("+").removePrefix("00").filter { it.isDigit() }
        for (n in 1..3) countries[d.take(n)]?.let { return it }
        return null
    }

    fun stats(entries: List<CallEntry>): CallStats {
        var incoming = 0; var answered = 0; var outgoing = 0; var missed = 0; var declined = 0; var talk = 0L
        for (e in entries) when (e.type) {
            PhoneData.INCOMING -> { incoming++; if (e.seconds > 0) answered++; talk += e.seconds }
            PhoneData.OUTGOING -> { outgoing++; talk += e.seconds }
            PhoneData.MISSED -> missed++
            PhoneData.REJECTED, PhoneData.BLOCKED -> declined++
        }
        return CallStats(entries.size, incoming, answered, outgoing, missed, declined, talk, entries.maxOfOrNull { it.date } ?: 0L)
    }

    /** A number that is not a contact, has rung at least three times, and was never answered or called back. */
    /** True when a name the network gave a caller says it is spam or a scam ("Spam Alert From Jio", "Scam Likely"). */
    fun carrierSpam(name: String): Boolean = Regex("\\b(spam|scam|fraud)", RegexOption.IGNORE_CASE).containsMatchIn(name)

    fun looksSpammy(s: CallStats, known: Boolean): Boolean = !known && s.missed + s.declined + s.incoming >= 3 && s.answered == 0 && s.outgoing == 0

    private val phoneTypes = listOf("Home" to 1, "Mobile" to 2, "Work" to 3, "Other" to 7)
    private val emailTypes = listOf("Home" to 1, "Work" to 2, "Other" to 3)
    val phoneLabels: List<String> = phoneTypes.map { it.first }
    val emailLabels: List<String> = emailTypes.map { it.first }
    fun phoneType(label: String) = phoneTypes.firstOrNull { it.first == label }?.second ?: 7
    fun phoneLabel(type: Int) = phoneTypes.firstOrNull { it.second == type }?.first ?: "Other"
    fun emailType(label: String) = emailTypes.firstOrNull { it.first == label }?.second ?: 3
    fun emailLabel(type: Int) = emailTypes.firstOrNull { it.second == type }?.first ?: "Other"

    /** Titles that go in the prefix field when a name starts with one. */
    val namePrefixes = setOf("mr", "mrs", "ms", "miss", "mx", "dr", "prof", "sir", "madam", "mister")

    val addressLabels = listOf("Home", "Work", "Other")
    val dateLabels = listOf("Birthday", "Anniversary", "Other")
    val relationLabels = listOf("Spouse", "Partner", "Child", "Parent", "Brother", "Sister", "Friend", "Relative", "Manager", "Assistant")

    private val months = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

    /**
     * A date typed by a person as the form Android stores it: yyyy-MM-dd, or --MM-dd without a year. Understands
     * 2001-04-23, 2001/04/23, 23-04-2001, 23/04/2001, and 23-04 (day then month, no year). Null when it is not a real date.
     */
    fun normalizeDate(raw: String): String? {
        val t = raw.trim().replace('/', '-').replace('.', '-').replace(' ', '-')
        fun ok(y: Int?, m: Int, d: Int): String? {
            if (m !in 1..12 || d !in 1..31) return null
            if (y != null && y !in 1..9999) return null
            val feb = if (y == null || (y % 4 == 0 && (y % 100 != 0 || y % 400 == 0))) 29 else 28
            val max = when (m) { 2 -> feb; 4, 6, 9, 11 -> 30; else -> 31 }
            if (d > max) return null
            return (if (y == null) "-" else "%04d".format(y)) + "-%02d-%02d".format(m, d)
        }
        Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})$""").matchEntire(t)?.let { return ok(it.groupValues[1].toInt(), it.groupValues[2].toInt(), it.groupValues[3].toInt()) }
        Regex("""^(\d{1,2})-(\d{1,2})-(\d{4})$""").matchEntire(t)?.let { return ok(it.groupValues[3].toInt(), it.groupValues[2].toInt(), it.groupValues[1].toInt()) }
        Regex("""^--(\d{1,2})-(\d{1,2})$""").matchEntire(t)?.let { return ok(null, it.groupValues[1].toInt(), it.groupValues[2].toInt()) }
        Regex("""^(\d{1,2})-(\d{1,2})$""").matchEntire(t)?.let { return ok(null, it.groupValues[2].toInt(), it.groupValues[1].toInt()) }
        return null
    }

    /** A stored date as it reads on a contact's page: "23 Apr 2001", or "23 Apr" without a year. */
    fun friendlyDate(stored: String): String {
        val m = Regex("""^(\d{4}|-)-(\d{2})-(\d{2})$""").matchEntire(stored.trim()) ?: return stored
        val mo = m.groupValues[2].toInt()
        if (mo !in 1..12) return stored
        val day = m.groupValues[3].toInt()
        return "$day ${months[mo - 1]}" + if (m.groupValues[1] == "-") "" else " ${m.groupValues[1].toInt()}"
    }

    val defaultDeclines = listOf(
        "Can't talk right now. What's up?",
        "I'll call you back later.",
        "I'm driving, will call you soon.",
        "In a meeting, will get back to you.",
    )

    fun encodeDeclines(list: List<String>): String = list.map { it.replace("\n", " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")

    /** The saved messages, or the built-in ones when none are saved. */
    fun decodeDeclines(raw: String): List<String> = raw.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { defaultDeclines }
}
