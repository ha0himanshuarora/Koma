package app.koma.launcher.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat

/** One SIM that can place calls. [key] names it in settings; [slot] is 1 or 2 when the phone says, otherwise its place in the list. */
class Sim(val handle: PhoneAccountHandle, val key: String, val slot: Int, val name: String, val number: String?, val video: Int = 0) {
    /** What the SIM says about video calls: ready now, possible on a good network, or not at all. */
    val videoText: String get() = when (video) { 2 -> "VIDEO READY"; 1 -> "VIDEO WHEN THE NETWORK ALLOWS"; else -> "NO VIDEO" }

    /** "SIM 2 · Airtel" */
    val title: String get() = if (name.startsWith("SIM", ignoreCase = true)) name else "SIM $slot · $name"
}

/** The phone's SIMs, for choosing which one a call goes out on. Without the phone-state permission the list is empty and the system chooses. */
object PhoneSims {
    fun canRead(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED

    fun keyOf(h: PhoneAccountHandle) = h.componentName.flattenToString() + "|" + h.id

    fun list(ctx: Context): List<Sim> {
        if (!canRead(ctx)) return emptyList()
        return try {
            val tm = ctx.getSystemService(TelecomManager::class.java)
            val subs = try { ctx.getSystemService(SubscriptionManager::class.java).activeSubscriptionInfoList.orEmpty() } catch (e: Exception) { emptyList() }
            val out = ArrayList<Sim>()
            tm.callCapablePhoneAccounts.forEach { h ->
                val acc = tm.getPhoneAccount(h) ?: return@forEach
                if ((acc.capabilities and PhoneAccount.CAPABILITY_SIM_SUBSCRIPTION) == 0) return@forEach
                val sub = subs.firstOrNull { it.subscriptionId.toString() == h.id || (it.iccId != null && it.iccId == h.id) }
                val name = acc.label?.toString()?.takeIf { it.isNotBlank() } ?: sub?.carrierName?.toString().orEmpty().ifBlank { "SIM" }
                val num = acc.address?.schemeSpecificPart?.takeIf { it.isNotBlank() }
                val vid = when {
                    (acc.capabilities and PhoneAccount.CAPABILITY_VIDEO_CALLING) != 0 -> 2
                    (acc.capabilities and PhoneAccount.CAPABILITY_SUPPORTS_VIDEO_CALLING) != 0 -> 1
                    else -> 0
                }
                out += Sim(h, keyOf(h), (sub?.simSlotIndex ?: -1) + 1, name, num, vid)
            }
            // Where the phone did not say which slot a SIM is in, number them by their place.
            out.sortedBy { if (it.slot > 0) it.slot else 99 }.mapIndexed { i, s -> if (s.slot > 0) s else Sim(s.handle, s.key, i + 1, s.name, s.number, s.video) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** What to do for a new call: ring on [sim], let the system choose (null), or ask which SIM ([ask]). */
    class Choice(val sim: Sim?, val ask: Boolean)

    /** The SIMs a call can go out on: for a video call only those that can do video, if any can. */
    fun usable(ctx: Context, video: Boolean): List<Sim> {
        val all = list(ctx)
        return if (video) all.filter { it.video > 0 }.ifEmpty { all } else all
    }

    private fun saved(ctx: Context) = ctx.getSharedPreferences("contact_sims", Context.MODE_PRIVATE)

    /** Names who a SIM choice is for: the contact when the number belongs to one, otherwise the number itself. */
    fun whoKey(contact: Contact?, number: String): String = if (contact != null) "c:" + contact.lookup else "n:" + PhoneData.tail(number)

    /** The key of the SIM chosen for [who], or null when none was. */
    fun forWho(ctx: Context, who: String): String? = saved(ctx).getString(who, null)

    /** Remember [simKey] for [who]; null forgets it, so the general setting applies again. */
    fun setForWho(ctx: Context, who: String, simKey: String?) {
        saved(ctx).edit().apply { if (simKey == null) remove(who) else putString(who, simKey) }.apply()
    }

    /** [pref] is the setting: "ask", "system" or a SIM's key. A SIM chosen for [who] wins over it. A video call goes on the only SIM that can do video without asking. */
    fun choose(ctx: Context, pref: String, video: Boolean = false, who: String? = null): Choice {
        val all = list(ctx)
        if (all.size < 2) return Choice(null, false)
        val sims = usable(ctx, video)
        who?.let { w -> forWho(ctx, w)?.let { k -> sims.firstOrNull { it.key == k }?.let { return Choice(it, false) } } }
        if (video && sims.size == 1 && sims[0].video > 0) return Choice(sims[0], false)
        if (pref == "system") return Choice(null, false)
        sims.firstOrNull { it.key == pref }?.let { return Choice(it, false) }
        return Choice(null, true)
    }

    /** The SIM a call is on, as text for the call screen, or null when there is only one SIM or it is not known. */
    fun titleOf(ctx: Context, h: PhoneAccountHandle?): String? {
        if (h == null) return null
        val sims = list(ctx)
        if (sims.size < 2) return null
        return sims.firstOrNull { it.handle == h }?.title
    }
}
