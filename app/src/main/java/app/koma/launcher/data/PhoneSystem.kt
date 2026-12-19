package app.koma.launcher.data

import android.Manifest
import android.app.role.RoleManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.BlockedNumberContract
import android.provider.VoicemailContract
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat

/** Whether Koma is the phone's Phone app, and how to ask to become it. Blocking, the call screen and voicemail all depend on it. */
object PhoneRole {
    fun isDefault(ctx: Context): Boolean = try {
        ctx.getSystemService(TelecomManager::class.java)?.defaultDialerPackage == ctx.packageName
    } catch (e: Exception) {
        false
    }

    fun requestIntent(ctx: Context): Intent? = try {
        val rm = if (Build.VERSION.SDK_INT >= 29) ctx.getSystemService(RoleManager::class.java) else null
        if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)) rm.createRequestRoleIntent(RoleManager.ROLE_DIALER)
        else Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).putExtra(TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME, ctx.packageName)
    } catch (e: Exception) {
        null
    }
}

/** The phone's block list. Only the default Phone app (and the system) may read or change it. */
object Blocking {
    class Blocked(val id: Long, val number: String)

    fun available(ctx: Context): Boolean = try {
        BlockedNumberContract.canCurrentUserBlockNumbers(ctx)
    } catch (e: Exception) {
        false
    }

    fun list(ctx: Context): List<Blocked> = try {
        val out = ArrayList<Blocked>()
        ctx.contentResolver.query(
            BlockedNumberContract.BlockedNumbers.CONTENT_URI,
            arrayOf(BlockedNumberContract.BlockedNumbers.COLUMN_ID, BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER),
            null, null, null,
        )?.use { c -> while (c.moveToNext()) out += Blocked(c.getLong(0), c.getString(1) ?: "") }
        out.reversed()
    } catch (e: Exception) {
        emptyList()
    }

    fun isBlocked(ctx: Context, number: String): Boolean = try {
        BlockedNumberContract.isBlocked(ctx, number)
    } catch (e: Exception) {
        false
    }

    fun block(ctx: Context, number: String): Boolean = try {
        val v = ContentValues().apply { put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, number.trim()) }
        ctx.contentResolver.insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, v) != null
    } catch (e: Exception) {
        false
    }

    fun unblockNumber(ctx: Context, number: String): Boolean = try {
        BlockedNumberContract.unblock(ctx, number) > 0
    } catch (e: Exception) {
        false
    }

    fun unblock(ctx: Context, id: Long): Boolean = try {
        ctx.contentResolver.delete(ContentUris.withAppendedId(BlockedNumberContract.BlockedNumbers.CONTENT_URI, id), null, null) > 0
    } catch (e: Exception) {
        false
    }
}

/** Voicemail: a shortcut that rings the mailbox, and the recorded messages where the carrier delivers them to the phone. */
object Voicemail {
    class Message(val id: Long, val number: String, val date: Long, val seconds: Long, val read: Boolean, val uri: Uri)

    /** Rings the voicemail box. Without the call permission it opens the dialer with the box ready. */
    fun call(ctx: Context) {
        val uri = Uri.fromParts("voicemail", "", null)
        val allowed = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        try {
            ctx.startActivity(Intent(if (allowed) Intent.ACTION_CALL else Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            try { ctx.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e2: Exception) { }
        }
    }

    /** The recorded messages, newest first, or null when this phone does not let Koma read them. */
    fun list(ctx: Context): List<Message>? = try {
        val out = ArrayList<Message>()
        val base = VoicemailContract.Voicemails.CONTENT_URI
        ctx.contentResolver.query(
            base,
            arrayOf(VoicemailContract.Voicemails._ID, VoicemailContract.Voicemails.NUMBER, VoicemailContract.Voicemails.DATE, VoicemailContract.Voicemails.DURATION, VoicemailContract.Voicemails.IS_READ, VoicemailContract.Voicemails.HAS_CONTENT),
            null, null, "${VoicemailContract.Voicemails.DATE} DESC",
        )?.use { c ->
            while (c.moveToNext()) if (c.getInt(5) == 1) out += Message(c.getLong(0), c.getString(1) ?: "", c.getLong(2), c.getLong(3), c.getInt(4) == 1, ContentUris.withAppendedId(base, c.getLong(0)))
        }
        out
    } catch (e: Exception) {
        null
    }

    fun markRead(ctx: Context, m: Message) {
        try {
            ctx.contentResolver.update(m.uri, ContentValues().apply { put(VoicemailContract.Voicemails.IS_READ, 1) }, null, null)
        } catch (e: Exception) {
        }
    }

    fun delete(ctx: Context, m: Message): Boolean = try {
        ctx.contentResolver.delete(m.uri, null, null) > 0
    } catch (e: Exception) {
        false
    }
}

/** The call screen's settings, read straight from Koma's saved settings so the call service can use them without the launcher running. */
class CallPrefs(private val sp: SharedPreferences) {
    val blockPrivate: Boolean get() = sp.getBoolean("call_block_private", false)
    val blockUnknown: Boolean get() = sp.getBoolean("call_block_unknown", false)
    val blockSpam: Boolean get() = sp.getBoolean("call_block_spam", true)
    val pill: Boolean get() = sp.getBoolean("call_pill", true)
    val keyHaptic: String get() = sp.getString("key_haptic", "light") ?: "light"
    val videoVia: String get() = sp.getString("video_via", "auto") ?: "auto"
    val declines: List<String> get() = PhoneLogic.decodeDeclines(sp.getString("call_declines", "") ?: "")
    val layout: String get() = sp.getString("call_layout", "classic") ?: "classic"
    val accent: Int get() = sp.getInt("call_accent", -1)
    val sim: String get() = sp.getString("call_sim", "ask") ?: "ask"
    val infoCard: Boolean get() = sp.getBoolean("call_info_card", true)
    val proximity: Boolean get() = sp.getBoolean("call_proximity", true)

    companion object {
        fun of(ctx: Context) = CallPrefs(ctx.getSharedPreferences("koma", Context.MODE_PRIVATE))
    }
}
