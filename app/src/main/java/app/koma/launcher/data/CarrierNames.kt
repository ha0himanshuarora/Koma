package app.koma.launcher.data

import android.content.Context

/**
 * Names the network sends with a call from a number that is not a contact ("Spam Alert From Jio", a business's registered name). The call log
 * does not keep them, so they are saved here when the call is seen and used for that number afterwards.
 */
object CarrierNames {
    private const val FILE = "koma_carrier_names"
    private const val MAX = 500
    private var cache: MutableMap<String, String>? = null

    private fun map(ctx: Context): MutableMap<String, String> = cache ?: synchronized(this) {
        cache ?: ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).all
            .mapNotNullTo(ArrayList()) { (k, v) -> (v as? String)?.let { k to it } }
            .toMap(HashMap()).also { cache = it }
    }

    fun get(ctx: Context, number: String): String {
        val k = PhoneData.tail(number)
        return if (k.isEmpty()) "" else map(ctx)[k].orEmpty()
    }

    fun save(ctx: Context, number: String, name: String) {
        val k = PhoneData.tail(number)
        if (k.isEmpty() || name.isBlank()) return
        val m = map(ctx)
        if (m[k] == name) return
        synchronized(this) {
            m[k] = name
            while (m.size > MAX) m.remove(m.keys.first())
            ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().clear().apply { m.forEach { (a, b) -> putString(a, b) } }.apply()
        }
    }
}
