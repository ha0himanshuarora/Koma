package app.koma.launcher.data

import android.content.ContentProviderOperation
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.GroupMembership
import android.provider.ContactsContract.CommonDataKinds.Nickname
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Relation
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import android.provider.ContactsContract.CommonDataKinds.StructuredPostal
import android.provider.ContactsContract.CommonDataKinds.Website
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.Groups
import android.provider.ContactsContract.RawContacts

/** Creating, changing and deleting contacts in the phone's own contact database. Everything fails quietly and says whether it worked. */
object ContactStore {
    class Account(val key: String, val label: String)

    /** A contact group such as "Family". [account] is the key of the account that owns it, as in [Account.key]. */
    class GroupInfo(val id: Long, val title: String, val account: String)

    private fun key(type: String?, name: String?) = if (type == null) "" else "$type\n${name ?: ""}"

    /** Where a new contact can be kept: the phone itself first, then each account that already holds contacts (never the SIM). */
    fun accounts(ctx: Context): List<Account> {
        val out = arrayListOf(Account("", "Phone"))
        try {
            val seen = HashSet<String>()
            ctx.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME), "${RawContacts.DELETED}=0", null, null)?.use { c ->
                while (c.moveToNext()) {
                    val type = c.getString(0) ?: continue
                    val name = c.getString(1) ?: ""
                    if (rank(type) >= 5) continue
                    val k = key(type, name)
                    if (seen.add(k)) out += Account(k, if (type.contains("google")) "Google · $name" else name.ifBlank { type.substringAfterLast('.') })
                }
            }
        } catch (e: Exception) {
        }
        return out
    }

    /** How good a place an account is for editing: 0 is the phone or Google, 5 and up are the SIM or apps that own their own contacts. */
    internal fun rank(type: String?): Int {
        val t = type?.lowercase() ?: return 0
        return when {
            t.contains("sim") -> 9
            t.contains("whatsapp") || t.contains("telegram") || t.contains("signal") || t.contains("facebook") || t.contains("twitter") || t.contains("linkedin") || t.contains("viber") -> 5
            t.contains("google") || t.contains("local") || t.contains("samsung") || t.contains("phone") || t.contains("device") -> 0
            else -> 1
        }
    }

    /** The raw contact of [contactId] to edit, and its account type: the phone's or Google's before an app's, never the SIM. */
    internal fun primaryRaw(ctx: Context, contactId: Long): Pair<Long, String?>? = try {
        var best: Pair<Long, String?>? = null
        var bestRank = 9
        ctx.contentResolver.query(
            RawContacts.CONTENT_URI, arrayOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE),
            "${RawContacts.CONTACT_ID}=? AND ${RawContacts.DELETED}=0", arrayOf(contactId.toString()), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val r = rank(c.getString(1))
                if (r < bestRank) { bestRank = r; best = c.getLong(0) to c.getString(1) }
            }
        }
        best
    } catch (e: Exception) {
        null
    }

    private fun accountOfRaw(ctx: Context, raw: Long): String = try {
        ctx.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME), "${RawContacts._ID}=?", arrayOf(raw.toString()), null)?.use {
            if (it.moveToFirst()) key(it.getString(0), it.getString(1)) else ""
        } ?: ""
    } catch (e: Exception) {
        ""
    }

    // ---- groups -------------------------------------------------------------------------------------------

    /** The groups people made themselves (not the built-in "My Contacts" kind), from every account. */
    fun groups(ctx: Context): List<GroupInfo> = try {
        val out = ArrayList<GroupInfo>()
        ctx.contentResolver.query(
            Groups.CONTENT_URI, arrayOf(Groups._ID, Groups.TITLE, Groups.ACCOUNT_TYPE, Groups.ACCOUNT_NAME),
            "${Groups.DELETED}=0 AND ${Groups.SYSTEM_ID} IS NULL", null, Groups.TITLE,
        )?.use { c ->
            while (c.moveToNext()) {
                val title = c.getString(1)?.trim().orEmpty()
                if (title.isNotEmpty()) out += GroupInfo(c.getLong(0), title, key(c.getString(2), c.getString(3)))
            }
        }
        out
    } catch (e: Exception) {
        emptyList()
    }

    /** Which groups each contact is in: contact id to group ids. */
    fun membership(ctx: Context): Map<Long, Set<Long>> = try {
        val out = HashMap<Long, MutableSet<Long>>()
        ctx.contentResolver.query(
            Data.CONTENT_URI, arrayOf(Data.CONTACT_ID, GroupMembership.GROUP_ROW_ID),
            "${Data.MIMETYPE}=?", arrayOf(GroupMembership.CONTENT_ITEM_TYPE), null,
        )?.use { c -> while (c.moveToNext()) out.getOrPut(c.getLong(0)) { HashSet() }.add(c.getLong(1)) }
        out
    } catch (e: Exception) {
        emptyMap()
    }

    /** Makes a group called [title] in [account] and returns it. Groups need an account, so the phone-only kind cannot have them. */
    fun createGroup(ctx: Context, title: String, account: String): GroupInfo? {
        val t = title.trim()
        if (t.isEmpty() || account.isEmpty()) return null
        return try {
            val v = ContentValues().apply {
                put(Groups.TITLE, t)
                put(Groups.ACCOUNT_TYPE, account.substringBefore('\n'))
                put(Groups.ACCOUNT_NAME, account.substringAfter('\n', ""))
                put(Groups.GROUP_VISIBLE, 1)
            }
            val uri = ctx.contentResolver.insert(Groups.CONTENT_URI, v) ?: return null
            GroupInfo(ContentUris.parseId(uri), t, account)
        } catch (e: Exception) {
            null
        }
    }

    /** Deletes the group [id]. The people in it stay in the contacts. */
    fun deleteGroup(ctx: Context, id: Long): Boolean = try {
        ctx.contentResolver.delete(ContentUris.withAppendedId(Groups.CONTENT_URI, id), null, null) > 0
    } catch (e: Exception) {
        false
    }

    // ---- reading ------------------------------------------------------------------------------------------

    private val relationTypes = listOf(
        "Spouse" to Relation.TYPE_SPOUSE, "Partner" to Relation.TYPE_PARTNER, "Child" to Relation.TYPE_CHILD, "Parent" to Relation.TYPE_PARENT,
        "Brother" to Relation.TYPE_BROTHER, "Sister" to Relation.TYPE_SISTER, "Friend" to Relation.TYPE_FRIEND, "Relative" to Relation.TYPE_RELATIVE,
        "Manager" to Relation.TYPE_MANAGER, "Assistant" to Relation.TYPE_ASSISTANT,
    )
    private val dateTypes = listOf("Birthday" to Event.TYPE_BIRTHDAY, "Anniversary" to Event.TYPE_ANNIVERSARY, "Other" to Event.TYPE_OTHER)
    private val addressTypes = listOf("Home" to StructuredPostal.TYPE_HOME, "Work" to StructuredPostal.TYPE_WORK, "Other" to StructuredPostal.TYPE_OTHER)

    private fun typeOf(list: List<Pair<String, Int>>, label: String, fallback: Int) = list.firstOrNull { it.first == label }?.second ?: fallback
    private fun labelOf(list: List<Pair<String, Int>>, type: Int, fallback: String) = list.firstOrNull { it.second == type }?.first ?: fallback

    /**
     * The contact with every detail, for its page or for the editor. For the editor ([forEdit]) only the main raw contact is read,
     * since that is what saving replaces; for the page every raw contact is read so linked contacts show everything.
     */
    fun load(ctx: Context, contactId: Long, forEdit: Boolean = false): ContactDraft? {
        val primary = primaryRaw(ctx, contactId)
        if (forEdit && primary == null) return null
        return try {
            var d = ContactDraft(phones = emptyList())
            val phones = ArrayList<Labeled>(); val emails = ArrayList<Labeled>(); val addresses = ArrayList<Labeled>()
            val dates = ArrayList<Labeled>(); val sites = ArrayList<String>(); val relations = ArrayList<Labeled>(); val groups = HashSet<Long>()
            val sel = if (forEdit) "${Data.RAW_CONTACT_ID}=?" else "${Data.CONTACT_ID}=?"
            val arg = if (forEdit) primary!!.first.toString() else contactId.toString()
            ctx.contentResolver.query(
                Data.CONTENT_URI, arrayOf(Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3, Data.DATA4, Data.DATA5, Data.DATA6, Data.DATA7, Data.DATA8, Data.DATA9),
                sel, arrayOf(arg), null,
            )?.use { c ->
                fun s(i: Int) = c.getString(i) ?: ""
                while (c.moveToNext()) {
                    val v1 = s(1)
                    when (c.getString(0)) {
                        // given name, family name, prefix, middle, suffix, then the phonetic given name in column 7.
                        StructuredName.CONTENT_ITEM_TYPE -> if (d.first.isEmpty() && d.last.isEmpty()) {
                            d = d.copy(first = s(2), last = s(3), prefix = s(4), middle = s(5), suffix = s(6), phonetic = s(7))
                        }
                        Phone.CONTENT_ITEM_TYPE -> if (v1.isNotBlank() && phones.none { PhoneData.tail(it.value) == PhoneData.tail(v1) }) phones += Labeled(PhoneLogic.phoneLabel(c.getInt(2)), v1)
                        Email.CONTENT_ITEM_TYPE -> if (v1.isNotBlank() && emails.none { it.value.equals(v1, true) }) emails += Labeled(PhoneLogic.emailLabel(c.getInt(2)), v1)
                        Organization.CONTENT_ITEM_TYPE -> if (d.company.isEmpty() && d.title.isEmpty()) d = d.copy(company = v1, department = s(5), title = s(4))
                        Note.CONTENT_ITEM_TYPE -> if (d.note.isEmpty()) d = d.copy(note = v1)
                        Nickname.CONTENT_ITEM_TYPE -> if (d.nickname.isEmpty()) d = d.copy(nickname = v1)
                        StructuredPostal.CONTENT_ITEM_TYPE -> if (v1.isNotBlank()) addresses += Labeled(labelOf(addressTypes, c.getInt(2), "Other"), v1)
                        Event.CONTENT_ITEM_TYPE -> if (v1.isNotBlank()) dates += Labeled(labelOf(dateTypes, c.getInt(2), "Other"), v1)
                        Website.CONTENT_ITEM_TYPE -> if (v1.isNotBlank() && v1 !in sites) sites += v1
                        Relation.CONTENT_ITEM_TYPE -> if (v1.isNotBlank()) relations += Labeled(labelOf(relationTypes, c.getInt(2), "Relative"), v1)
                        GroupMembership.CONTENT_ITEM_TYPE -> c.getLong(1).let { if (it > 0) groups += it }
                    }
                }
            }
            d.copy(
                phones = if (forEdit) phones.ifEmpty { listOf(Labeled("Mobile", "")) } else phones,
                emails = emails, addresses = addresses, dates = dates, websites = sites, relations = relations, groups = groups,
                account = if (forEdit) accountOfRaw(ctx, primary!!.first) else "",
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * What each contact can be found by besides their name and numbers: emails, websites, company, job title, nickname, address, note and relatives,
     * all in lower case, keyed by contact id. One query for every contact, so searching never reads the database again.
     */
    @Volatile private var indexStamp = ""
    @Volatile private var indexCache: Map<Long, String> = emptyMap()

    /** Changes whenever a contact is added, removed or edited, so the search index is only rebuilt when it must be. */
    private fun contactsStamp(ctx: Context): String = try {
        ctx.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP), null, null, "${ContactsContract.Contacts.CONTACT_LAST_UPDATED_TIMESTAMP} DESC")?.use {
            "${it.count}:" + if (it.moveToFirst()) it.getLong(0) else 0L
        } ?: ""
    } catch (e: Exception) { "" }

    fun searchIndex(ctx: Context): Map<Long, String> {
        val stamp = contactsStamp(ctx)
        if (stamp.isNotEmpty() && stamp == indexStamp) return indexCache
        val built = buildSearchIndex(ctx)
        indexCache = built
        indexStamp = stamp
        return built
    }

    private fun buildSearchIndex(ctx: Context): Map<Long, String> {
        val out = HashMap<Long, StringBuilder>()
        try {
            val mimes = arrayOf(Email.CONTENT_ITEM_TYPE, Website.CONTENT_ITEM_TYPE, Organization.CONTENT_ITEM_TYPE, Nickname.CONTENT_ITEM_TYPE, Note.CONTENT_ITEM_TYPE, StructuredPostal.CONTENT_ITEM_TYPE, Relation.CONTENT_ITEM_TYPE, StructuredName.CONTENT_ITEM_TYPE)
            ctx.contentResolver.query(
                Data.CONTENT_URI, arrayOf(Data.CONTACT_ID, Data.MIMETYPE, Data.DATA1, Data.DATA4, Data.DATA5, Data.DATA2, Data.DATA3),
                "${Data.MIMETYPE} IN (${mimes.joinToString(",") { "?" }})", mimes, null,
            )?.use { c ->
                while (c.moveToNext()) {
                    val b = out.getOrPut(c.getLong(0)) { StringBuilder() }
                    val mime = c.getString(1)
                    // Only text columns: for most kinds the other columns hold a type number. A name keeps its parts and the organization its title and department.
                    val parts = when (mime) {
                        Organization.CONTENT_ITEM_TYPE -> listOf(c.getString(2), c.getString(3), c.getString(4))
                        StructuredName.CONTENT_ITEM_TYPE -> listOf(c.getString(2), c.getString(5), c.getString(6))
                        else -> listOf(c.getString(2))
                    }
                    parts.forEach { if (!it.isNullOrBlank()) b.append(it.lowercase()).append(' ') }
                }
            }
        } catch (e: Exception) {
        }
        return out.mapValues { it.value.toString() }
    }

    // ---- writing ------------------------------------------------------------------------------------------

    private val kinds = arrayOf(
        StructuredName.CONTENT_ITEM_TYPE, Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE, Organization.CONTENT_ITEM_TYPE, Note.CONTENT_ITEM_TYPE,
        Nickname.CONTENT_ITEM_TYPE, StructuredPostal.CONTENT_ITEM_TYPE, Event.CONTENT_ITEM_TYPE, Website.CONTENT_ITEM_TYPE, Relation.CONTENT_ITEM_TYPE, GroupMembership.CONTENT_ITEM_TYPE,
    )

    private fun dataOps(d: ContactDraft, raw: Long?): List<ContentProviderOperation> {
        val ops = ArrayList<ContentProviderOperation>()
        fun add(mime: String, fill: (ContentProviderOperation.Builder) -> Unit) {
            val b = ContentProviderOperation.newInsert(Data.CONTENT_URI)
            if (raw == null) b.withValueBackReference(Data.RAW_CONTACT_ID, 0) else b.withValue(Data.RAW_CONTACT_ID, raw)
            b.withValue(Data.MIMETYPE, mime)
            fill(b)
            ops += b.build()
        }
        if (listOf(d.first, d.last, d.prefix, d.middle, d.suffix, d.phonetic).any { it.isNotEmpty() }) add(StructuredName.CONTENT_ITEM_TYPE) {
            it.withValue(StructuredName.GIVEN_NAME, d.first).withValue(StructuredName.FAMILY_NAME, d.last).withValue(StructuredName.PREFIX, d.prefix)
                .withValue(StructuredName.MIDDLE_NAME, d.middle).withValue(StructuredName.SUFFIX, d.suffix).withValue(StructuredName.PHONETIC_GIVEN_NAME, d.phonetic)
        }
        if (d.nickname.isNotEmpty()) add(Nickname.CONTENT_ITEM_TYPE) { it.withValue(Nickname.NAME, d.nickname).withValue(Nickname.TYPE, Nickname.TYPE_DEFAULT) }
        d.phones.forEach { p -> add(Phone.CONTENT_ITEM_TYPE) { it.withValue(Phone.NUMBER, p.value).withValue(Phone.TYPE, PhoneLogic.phoneType(p.label)) } }
        d.emails.forEach { e -> add(Email.CONTENT_ITEM_TYPE) { it.withValue(Email.ADDRESS, e.value).withValue(Email.TYPE, PhoneLogic.emailType(e.label)) } }
        if (listOf(d.company, d.title, d.department).any { it.isNotEmpty() }) add(Organization.CONTENT_ITEM_TYPE) {
            it.withValue(Organization.COMPANY, d.company).withValue(Organization.TITLE, d.title).withValue(Organization.DEPARTMENT, d.department)
        }
        d.addresses.forEach { a -> add(StructuredPostal.CONTENT_ITEM_TYPE) { it.withValue(StructuredPostal.FORMATTED_ADDRESS, a.value).withValue(StructuredPostal.TYPE, typeOf(addressTypes, a.label, StructuredPostal.TYPE_OTHER)) } }
        d.dates.forEach { e -> add(Event.CONTENT_ITEM_TYPE) { it.withValue(Event.START_DATE, e.value).withValue(Event.TYPE, typeOf(dateTypes, e.label, Event.TYPE_OTHER)) } }
        d.websites.forEach { w -> add(Website.CONTENT_ITEM_TYPE) { it.withValue(Website.URL, w).withValue(Website.TYPE, Website.TYPE_HOMEPAGE) } }
        d.relations.forEach { r -> add(Relation.CONTENT_ITEM_TYPE) { it.withValue(Relation.NAME, r.value).withValue(Relation.TYPE, typeOf(relationTypes, r.label, Relation.TYPE_RELATIVE)) } }
        d.groups.forEach { g -> add(GroupMembership.CONTENT_ITEM_TYPE) { it.withValue(GroupMembership.GROUP_ROW_ID, g) } }
        if (d.note.isNotEmpty()) add(Note.CONTENT_ITEM_TYPE) { it.withValue(Note.NOTE, d.note) }
        return ops
    }

    /**
     * Saves a new contact. Returns its id, or null if it could not be saved. "Phone" (an empty account) is kept in the phone's own account, which
     * some makers name themselves (Samsung's is "vnd.sec.contact.phone") and refuse a contact without one; each plausible account is tried in turn.
     */
    fun create(ctx: Context, draft: ContactDraft): Long? {
        val d = draft.cleaned()
        if (d.isEmpty) return null
        val wanted = d.account.substringBefore('\n', "").ifEmpty { null }
        val tries = ArrayList<Pair<String?, String?>>()
        if (wanted != null) tries += wanted to d.account.substringAfter('\n', "")
        else {
            tries += localAccounts(ctx)
            tries += null to null
            tries += "vnd.sec.contact.phone" to "vnd.sec.contact.phone"
            tries += "com.android.localphone" to "Phone"
        }
        for ((type, name) in tries.distinct()) insert(ctx, d, type, name)?.let { return it }
        return null
    }

    /** The accounts of the phone itself that already hold contacts: the maker's own, or Android's local one. */
    private fun localAccounts(ctx: Context): List<Pair<String?, String?>> {
        val out = LinkedHashSet<Pair<String?, String?>>()
        try {
            ctx.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME), "${RawContacts.DELETED}=0 AND ${RawContacts.ACCOUNT_TYPE} IS NOT NULL", null, null)?.use { c ->
                while (c.moveToNext()) {
                    val type = c.getString(0) ?: continue
                    val t = type.lowercase()
                    if (!t.contains("sim") && (t.contains("sec.contact") || t.contains("samsung") || t.contains("local") || t.contains("device") || t.contains("phone"))) out += type to (c.getString(1) ?: "")
                }
            }
        } catch (e: Exception) {
        }
        return out.toList()
    }

    private fun insert(ctx: Context, d: ContactDraft, type: String?, name: String?): Long? = try {
        val ops = ArrayList<ContentProviderOperation>()
        ops += ContentProviderOperation.newInsert(RawContacts.CONTENT_URI).withValue(RawContacts.ACCOUNT_TYPE, type).withValue(RawContacts.ACCOUNT_NAME, name).build()
        ops += dataOps(d, null)
        val res = ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(ops))
        val rawId = ContentUris.parseId(res[0].uri ?: throw IllegalStateException("no raw contact"))
        ctx.contentResolver.query(RawContacts.CONTENT_URI, arrayOf(RawContacts.CONTACT_ID), "${RawContacts._ID}=?", arrayOf(rawId.toString()), null)?.use { if (it.moveToFirst()) it.getLong(0) else null }
    } catch (e: Exception) {
        null
    }

    /** Replaces every detail of the contact's main raw contact with [draft]. */
    fun update(ctx: Context, contactId: Long, draft: ContactDraft): Boolean {
        val d = draft.cleaned()
        val raw = primaryRaw(ctx, contactId)?.first ?: return false
        return try {
            val ops = ArrayList<ContentProviderOperation>()
            ops += ContentProviderOperation.newDelete(Data.CONTENT_URI)
                .withSelection("${Data.RAW_CONTACT_ID}=? AND ${Data.MIMETYPE} IN (${kinds.joinToString(",") { "?" }})", arrayOf(raw.toString()) + kinds).build()
            ops += dataOps(d, raw)
            ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ArrayList(ops))
            true
        } catch (e: Exception) {
            false
        }
    }

    fun delete(ctx: Context, contactId: Long): Boolean = try {
        ctx.contentResolver.delete(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId), null, null) > 0
    } catch (e: Exception) {
        false
    }
}
