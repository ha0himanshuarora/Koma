package app.koma.launcher.data

import android.content.Context
import android.provider.ContactsContract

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

    private fun nameKey(name: String): String = name.lowercase().trim().replace(Regex("\\s+"), " ")

    /** Every group of likely duplicates, apart from those the user chose to ignore. */
    fun scan(ctx: Context): List<Dup> {
        val people = LinkedHashMap<Long, Member>()
        val numbers = HashMap<Long, MutableList<String>>()
        try {
            ctx.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(ContactsContract.CommonDataKinds.Phone.CONTACT_ID, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val n = c.getString(1)?.trim().orEmpty()
                    if (n.isEmpty()) continue
                    val list = numbers.getOrPut(c.getLong(0)) { ArrayList() }
                    if (list.none { PhoneData.tail(it) == PhoneData.tail(n) }) list += n
                }
            }
            ctx.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts._ID, ContactsContract.Contacts.DISPLAY_NAME, ContactsContract.Contacts.PHOTO_THUMBNAIL_URI), null, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    people[id] = Member(id, c.getString(1).orEmpty(), numbers[id].orEmpty(), c.getString(2))
                }
            }
        } catch (e: Exception) {
            return emptyList()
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
     * Folds [others] into [keep]: their numbers, emails and other details are added to it (never twice), and they go to the contact trash,
     * where they stay for 30 days. Returns false if the contact to keep cannot be edited.
     */
    fun merge(ctx: Context, keep: Long, others: List<Member>): Boolean {
        var d = ContactStore.load(ctx, keep, forEdit = true) ?: return false
        val phones = d.phones.filter { it.value.isNotBlank() }.toMutableList()
        val emails = d.emails.toMutableList(); val addresses = d.addresses.toMutableList(); val dates = d.dates.toMutableList()
        val sites = d.websites.toMutableList(); val relations = d.relations.toMutableList(); val groups = d.groups.toMutableSet()
        for (o in others) {
            val od = ContactStore.load(ctx, o.id) ?: continue
            od.phones.forEach { p -> if (p.value.isNotBlank() && phones.none { PhoneData.tail(it.value) == PhoneData.tail(p.value) }) phones += p }
            od.emails.forEach { e -> if (emails.none { it.value.equals(e.value, true) }) emails += e }
            od.addresses.forEach { a -> if (addresses.none { it.value == a.value }) addresses += a }
            od.dates.forEach { e -> if (dates.none { it.value == e.value }) dates += e }
            od.websites.forEach { w -> if (w !in sites) sites += w }
            od.relations.forEach { r -> if (relations.none { it.value == r.value }) relations += r }
            groups += od.groups
            if (d.note.isBlank()) d = d.copy(note = od.note) else if (od.note.isNotBlank() && !d.note.contains(od.note)) d = d.copy(note = d.note + "\n" + od.note)
            if (d.company.isBlank()) d = d.copy(company = od.company, title = od.title, department = od.department)
            if (d.nickname.isBlank()) d = d.copy(nickname = od.nickname)
        }
        if (!ContactStore.update(ctx, keep, d.copy(phones = phones, emails = emails, addresses = addresses, dates = dates, websites = sites, relations = relations, groups = groups))) return false
        others.forEach { ContactTrash.add(ctx, it.id, it.name); ContactStore.delete(ctx, it.id) }
        return true
    }
}
