package app.koma.launcher.data

import android.content.ContentUris
import android.content.Context
import android.provider.ContactsContract
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Deleted contacts, kept for 30 days so they can be put back. Only the main raw contact is kept (what the editor shows),
 * with its photo. A restored contact is a new contact in the phone with the same details.
 */
object ContactTrash {
    class Item(val id: String, val name: String, val at: Long, val draft: ContactDraft, val starred: Boolean, val photo: File?)

    private const val DAYS = 30L

    private fun sp(ctx: Context) = ctx.getSharedPreferences("contact_trash", Context.MODE_PRIVATE)
    private fun dir(ctx: Context) = File(ctx.filesDir, "contact_trash").also { it.mkdirs() }
    private fun photoFile(ctx: Context, id: String) = File(dir(ctx), "$id.jpg")

    private fun labeled(l: List<Labeled>) = JSONArray().also { a -> l.forEach { a.put(JSONObject().put("l", it.label).put("v", it.value)) } }
    private fun labeled(a: JSONArray?): List<Labeled> = if (a == null) emptyList() else (0 until a.length()).map { a.getJSONObject(it).let { o -> Labeled(o.getString("l"), o.getString("v")) } }

    private fun toJson(d: ContactDraft) = JSONObject()
        .put("first", d.first).put("last", d.last).put("company", d.company).put("note", d.note).put("prefix", d.prefix).put("middle", d.middle)
        .put("suffix", d.suffix).put("phonetic", d.phonetic).put("nickname", d.nickname).put("title", d.title).put("department", d.department)
        .put("phones", labeled(d.phones)).put("emails", labeled(d.emails)).put("addresses", labeled(d.addresses)).put("dates", labeled(d.dates))
        .put("relations", labeled(d.relations)).put("websites", JSONArray(d.websites)).put("groups", JSONArray(d.groups.toList())).put("account", d.account)

    private fun fromJson(o: JSONObject) = ContactDraft(
        first = o.optString("first"), last = o.optString("last"), company = o.optString("company"), note = o.optString("note"),
        prefix = o.optString("prefix"), middle = o.optString("middle"), suffix = o.optString("suffix"), phonetic = o.optString("phonetic"),
        nickname = o.optString("nickname"), title = o.optString("title"), department = o.optString("department"),
        phones = labeled(o.optJSONArray("phones")), emails = labeled(o.optJSONArray("emails")), addresses = labeled(o.optJSONArray("addresses")),
        dates = labeled(o.optJSONArray("dates")), relations = labeled(o.optJSONArray("relations")),
        websites = o.optJSONArray("websites")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
        groups = o.optJSONArray("groups")?.let { a -> (0 until a.length()).map { a.getLong(it) }.toSet() } ?: emptySet(),
        account = o.optString("account"),
    )

    private fun read(ctx: Context): List<Item> = try {
        val a = JSONArray(sp(ctx).getString("items", "[]") ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            val id = o.getString("id")
            Item(id, o.getString("name"), o.getLong("at"), fromJson(o.getJSONObject("draft")), o.optBoolean("starred"), photoFile(ctx, id).takeIf { it.exists() })
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun write(ctx: Context, items: List<Item>) {
        val a = JSONArray()
        items.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("at", it.at).put("draft", toJson(it.draft)).put("starred", it.starred)) }
        sp(ctx).edit().putString("items", a.toString()).apply()
    }

    /** What is in the trash, newest first. Whatever has been there 30 days is gone for good. */
    fun list(ctx: Context): List<Item> {
        val limit = System.currentTimeMillis() - DAYS * 24 * 3600 * 1000
        val all = read(ctx)
        val old = all.filter { it.at < limit }
        if (old.isNotEmpty()) { old.forEach { photoFile(ctx, it.id).delete() }; write(ctx, all - old.toSet()) }
        return (all - old.toSet()).sortedByDescending { it.at }
    }

    fun daysLeft(item: Item): Int = (DAYS - (System.currentTimeMillis() - item.at) / 86_400_000L).toInt().coerceAtLeast(0)

    /** Keeps a copy of contact [contactId]. False when it could not be read, so the caller can decide whether to delete anyway. */
    fun add(ctx: Context, contactId: Long, name: String): Boolean {
        val draft = ContactStore.load(ctx, contactId, forEdit = true) ?: return false
        val id = System.currentTimeMillis().toString() + "_" + contactId
        val uri = ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, contactId)
        try {
            ContactsContract.Contacts.openContactPhotoInputStream(ctx.contentResolver, uri, true)?.use { s -> photoFile(ctx, id).writeBytes(s.readBytes()) }
        } catch (e: Exception) {
        }
        val starred = try {
            ctx.contentResolver.query(uri, arrayOf(ContactsContract.Contacts.STARRED), null, null, null)?.use { it.moveToFirst() && it.getInt(0) == 1 } ?: false
        } catch (e: Exception) {
            false
        }
        write(ctx, read(ctx) + Item(id, name.ifBlank { draft.displayName }.ifBlank { "No name" }, System.currentTimeMillis(), draft, starred, null))
        return true
    }

    /** Puts the contact back in the phone and takes it out of the trash. */
    fun restore(ctx: Context, item: Item): Boolean {
        val id = ContactStore.create(ctx, item.draft) ?: return false
        item.photo?.let { PhoneEdit.writeDisplayPhoto(ctx, id, it.readBytes()) }
        if (item.starred) PhoneEdit.setStarred(ctx, id, true)
        remove(ctx, item.id)
        return true
    }

    /** Deletes the copy for good. */
    fun remove(ctx: Context, id: String) {
        photoFile(ctx, id).delete()
        write(ctx, read(ctx).filter { it.id != id })
    }

    fun empty(ctx: Context) {
        read(ctx).forEach { photoFile(ctx, it.id).delete() }
        write(ctx, emptyList())
    }
}
