package app.koma.launcher.data

import android.content.Context

/**
 * Finds contacts that look like the same person, and merges them.
 * Two contacts with the same name are merged into one holding every number. Two contacts with the same number but different names need a choice of which name to keep.
 */
object Duplicates {
    enum class Kind { NAME, NUMBER }

    class Member(val id: Long, val name: String, val numbers: List<String>, val photo: String?)

    /** A run of contacts that may be one person. [title] is the shared name or number. */
    class Dup(val kind: Kind, val title: String, val members: List<Member>) {
        val signature: String get() = kind.name + ":" + members.map { it.id }.sorted().joinToString(",")
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences("koma_dup_ignored", Context.MODE_PRIVATE)

    /** A name reduced to what makes it the same: no capitals, accents or punctuation, and the words in alphabetical order, so "Smith, John" and "john  smith" match. */
    private fun nameKey(name: String): String =
        java.text.Normalizer.normalize(name.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().split(' ').filter { it.isNotEmpty() }.sorted().joinToString(" ")

    /** True when two names are the same apart from capitals and spacing, and are real names rather than a number shown in place of one. */
    fun sameName(a: String, b: String): Boolean = nameKey(a).let { it.any { ch -> ch.isLetter() } && it == nameKey(b) }

    private fun member(c: Contact) = Member(c.id, c.name, c.numbers, c.photo)

    /** The saved contacts that [d] would duplicate: the same name, or a number it shares. [selfId] is the contact being edited, which never counts. */
    fun matchesFor(ctx: Context, d: ContactDraft, selfId: Long?): List<Member> {
        val tails = d.phones.map { PhoneData.tail(it.value) }.filter { it.length >= 3 }.toSet()
        return PhoneData.contacts(ctx).contacts.filter { c ->
            c.id != selfId && (sameName(c.name, d.displayName) || c.numbers.any { PhoneData.tail(it) in tails })
        }.map { member(it) }
    }

    /** Every group of likely duplicates, apart from those the user chose to ignore. Read from the same list the Phone app shows. */
    fun scan(ctx: Context): List<Dup> {
        val people = LinkedHashMap<Long, Member>()
        PhoneData.contacts(ctx).contacts.forEach { people[it.id] = member(it) }
        // Contacts with no number are left out of that list, but can still repeat a name.
        try {
            ctx.contentResolver.query(android.provider.ContactsContract.Contacts.CONTENT_URI, arrayOf(android.provider.ContactsContract.Contacts._ID, android.provider.ContactsContract.Contacts.DISPLAY_NAME, android.provider.ContactsContract.Contacts.PHOTO_THUMBNAIL_URI), null, null, null)?.use { c ->
                while (c.moveToNext()) { val id = c.getLong(0); if (id !in people) people[id] = Member(id, c.getString(1).orEmpty(), emptyList(), c.getString(2)) }
            }
        } catch (e: Exception) {
        }
        val out = ArrayList<Dup>()
        val seen = HashSet<String>()
        // Same name: only real names, not a number shown in place of one.
        people.values.filter { nameKey(it.name).any { ch -> ch.isLetter() } }.groupBy { nameKey(it.name) }.values.forEach { g ->
            if (g.size > 1) out += Dup(Kind.NAME, g.first().name, g.sortedByDescending { it.numbers.size })
        }
        // Same number under different names.
        val byNumber = HashMap<String, MutableList<Member>>()
        people.values.forEach { m -> m.numbers.forEach { n -> val t = n.filter { it.isDigit() }; if (t.length >= 3) byNumber.getOrPut(PhoneData.tail(n)) { ArrayList() } += m } }
        byNumber.forEach { (tail, list) ->
            val g = list.distinctBy { it.id }
            if (g.size > 1 && g.map { nameKey(it.name) }.distinct().size > 1) {
                val s = Dup(Kind.NUMBER, g.first().numbers.first { PhoneData.tail(it) == tail }, g)
                if (seen.add(s.signature)) out += s
            }
        }
        val ignored = sp(ctx).getStringSet("sigs", emptySet()).orEmpty()
        return out.filter { it.signature !in ignored }.sortedBy { it.title.lowercase() }
    }

    /** Stops [set] being offered again, until the contacts in it change. */
    fun ignore(ctx: Context, set: Dup) {
        sp(ctx).edit().putStringSet("sigs", sp(ctx).getStringSet("sigs", emptySet()).orEmpty() + set.signature).apply()
    }

    /**
     * Folds [others] into the contact [keep]: their numbers, emails and other details (and those of [extra], a contact still being typed) are added to it,
     * never twice, and then the other contacts are deleted for good. With [useExtraName] the name of [extra] replaces the kept contact's name.
     * Only the raw contacts the others had *before* the merge are deleted, since the phone joins contacts with the same name behind the scenes and
     * deleting a joined contact would take the kept one with it. Returns false, deleting nothing, if the contact to keep cannot be edited.
     */
    fun merge(ctx: Context, keep: Long, others: List<Member>, extra: ContactDraft? = null, useExtraName: Boolean = false): Boolean {
        val doomed = others.filter { it.id != keep }
        // What to delete is worked out first, while each contact is still its own.
        val raws = ArrayList<Long>()
        for (o in doomed) try {
            ctx.contentResolver.query(android.provider.ContactsContract.RawContacts.CONTENT_URI, arrayOf(android.provider.ContactsContract.RawContacts._ID), "${android.provider.ContactsContract.RawContacts.CONTACT_ID}=?", arrayOf(o.id.toString()), null)?.use { while (it.moveToNext()) raws += it.getLong(0) }
        } catch (e: Exception) {
        }
        var d = ContactStore.load(ctx, keep, forEdit = true) ?: return false
        val phones = d.phones.filter { it.value.isNotBlank() }.toMutableList()
        val emails = d.emails.toMutableList(); val addresses = d.addresses.toMutableList(); val dates = d.dates.toMutableList()
        val sites = d.websites.toMutableList(); val relations = d.relations.toMutableList(); val groups = d.groups.toMutableSet()
        val sources = doomed.mapNotNull { ContactStore.load(ctx, it.id) } + listOfNotNull(extra)
        for (od in sources) {
            od.phones.forEach { p -> if (p.value.isNotBlank() && phones.none { PhoneData.tail(it.value) == PhoneData.tail(p.value) }) phones += p }
            od.emails.forEach { e -> if (e.value.isNotBlank() && emails.none { it.value.equals(e.value, true) }) emails += e }
            od.addresses.forEach { a -> if (addresses.none { it.value == a.value }) addresses += a }
            od.dates.forEach { e -> if (dates.none { it.value == e.value }) dates += e }
            od.websites.forEach { w -> if (w !in sites) sites += w }
            od.relations.forEach { r -> if (relations.none { it.value == r.value }) relations += r }
            groups += od.groups
            if (d.note.isBlank()) d = d.copy(note = od.note) else if (od.note.isNotBlank() && !d.note.contains(od.note)) d = d.copy(note = d.note + "\n" + od.note)
            if (d.company.isBlank()) d = d.copy(company = od.company, title = od.title, department = od.department)
            if (d.nickname.isBlank()) d = d.copy(nickname = od.nickname)
        }
        if (useExtraName && extra != null) d = d.copy(first = extra.first, last = extra.last, prefix = extra.prefix, middle = extra.middle, suffix = extra.suffix, phonetic = extra.phonetic)
        if (!ContactStore.update(ctx, keep, d.copy(phones = phones, emails = emails, addresses = addresses, dates = dates, websites = sites, relations = relations, groups = groups))) return false
        raws.chunked(100).forEach { part ->
            try { ctx.contentResolver.delete(android.provider.ContactsContract.RawContacts.CONTENT_URI, "${android.provider.ContactsContract.RawContacts._ID} IN (" + part.joinToString(",") + ")", null) } catch (e: Exception) { }
        }
        return true
    }
}
