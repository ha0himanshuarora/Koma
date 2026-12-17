package app.koma.launcher.ui

import android.content.Context
import android.net.Uri
import app.koma.launcher.KomaAppActivity
import app.koma.launcher.data.PhoneEdit
import app.koma.launcher.data.PhoneSims

/** Asks the Phone app, once it is open, to show a tab and put a number on the keypad. */
class PhoneRequest(val tab: String, val number: String?, val ask: Boolean = false, val thread: Long = -1L, val body: String? = null)

/** Opening Koma's Phone app, and calling from places that are not in it (tiles, search, other apps). */
object PhoneLaunch {
    private val phone = KomaApp("phone", "Phone", "", "phone") {}

    /** Opens the Phone app on [tab] ("recents", "contacts", "keypad" or "messages"), with [number] typed on the keypad. */
    fun open(ctx: Context, tab: String = "recents", number: String? = null, ask: Boolean = false, thread: Long = -1L, body: String? = null): Boolean = launchKomaApp(ctx, phone) {
        it.putExtra(KomaAppActivity.EXTRA_PTAB, tab)
        if (number != null) it.putExtra(KomaAppActivity.EXTRA_DIAL, number)
        if (ask) it.putExtra(KomaAppActivity.EXTRA_ASK, true)
        if (thread >= 0) it.putExtra(KomaAppActivity.EXTRA_THREAD, thread)
        if (body != null) it.putExtra(KomaAppActivity.EXTRA_BODY, body)
    }

    /** Rings [number] straight away when Koma may place calls; otherwise shows it on Koma's keypad, ready to call. */
    fun dial(ctx: Context, number: String) {
        if (app.koma.launcher.data.CallCenter.backToCallWith(ctx, number)) return
        if (!PhoneEdit.canCall(ctx)) { open(ctx, "keypad", number); return }
        val who = app.koma.launcher.data.PhoneSims.whoKey(app.koma.launcher.data.PhoneData.contacts(ctx).find(number), number)
        val c = PhoneSims.choose(ctx, app.koma.launcher.data.CallPrefs.of(ctx).sim, who = who)
        if (c.ask) open(ctx, "keypad", number, ask = true) else PhoneEdit.call(ctx, number, true, c.sim?.handle)
    }

    /** The number in a tel: link, or null. */
    fun numberOf(uri: Uri?): String? = uri?.takeIf { it.scheme == "tel" }?.schemeSpecificPart?.takeIf { it.isNotBlank() }?.let { Uri.decode(it) }

}
