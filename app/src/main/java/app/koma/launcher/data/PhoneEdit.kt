package app.koma.launcher.data

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import android.telecom.TelecomManager
import android.telecom.VideoProfile
import android.provider.ContactsContract.RawContacts
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.io.File

/** Placing calls and changing contacts: favourites and photos. Everything fails quietly and says whether it worked. */
object PhoneEdit {
    fun canCall(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
    fun canWrite(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Rings [number]. Without the call permission it opens the dialer with the number filled in instead. */
    fun call(ctx: Context, number: String, allowed: Boolean = canCall(ctx), sim: android.telecom.PhoneAccountHandle? = null) {
        if (CallCenter.backToCallWith(ctx, number)) return
        val uri = Uri.parse("tel:" + Uri.encode(number))
        if (allowed && sim != null) {
            try {
                val extras = android.os.Bundle().apply { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, sim) }
                ctx.getSystemService(TelecomManager::class.java).placeCall(uri, extras)
                return
            } catch (e: Exception) {
            }
        }
        try {
            ctx.startActivity(Intent(if (allowed) Intent.ACTION_CALL else Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: SecurityException) {
            ctx.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Google Meet's video call to [number]: what the phone falls back on when the carrier makes a video call a voice call. */
    fun meetVideo(ctx: Context, number: String): Boolean = try {
        ctx.startActivity(
            Intent("com.google.android.apps.tachyon.action.CALL", Uri.parse("tel:" + Uri.encode(number)))
                .setPackage("com.google.android.apps.tachyon").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    } catch (e: Exception) {
        false
    }

    /**
     * Starts a video call to [number] on the carrier's network, the same way the phone's own dialer does; the call shows in Koma's call screen.
     */
    fun video(ctx: Context, number: String, allowed: Boolean = canCall(ctx), sim: android.telecom.PhoneAccountHandle? = null) {
        if (CallCenter.backToCallWith(ctx, number)) return
        val uri = Uri.parse("tel:" + Uri.encode(number))
        // The SIM's video flag is only a hint (phones such as Samsung's work out video late, and their own dialer ignores it), so the call is
        // always asked for as video, on the SIM chosen or else one that says it can. If the network still makes it a voice call, the call screen says so.
        val sims = PhoneSims.list(ctx)
        val target = sims.firstOrNull { it.video > 0 && (sim == null || it.handle == sim) } ?: sims.firstOrNull { it.handle == sim } ?: sims.firstOrNull()
        // A SIM that says it has no video goes straight to Google Meet video, which is what the phone's own dialer does here,
        // so there is no voice call first. Otherwise the call is asked for as video on the carrier, and falls back to Meet if it comes up as voice.
        // The "Video calls" setting: Google Meet always, the carrier only, or (the default) the carrier with Meet when it cannot do video.
        val via = CallPrefs.of(ctx).videoVia
        if (via == "meet" && meetVideo(ctx, number)) return
        if (via == "auto" && target != null && target.video == 0 && meetVideo(ctx, number)) return
        CallCenter.videoLive = 0L
        CallCenter.videoNumber = number
        CallCenter.videoMeet = via != "carrier"
        CallCenter.videoAsked = System.currentTimeMillis()
        try {
            if (allowed) {
                val extras = android.os.Bundle().apply { putInt(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_BIDIRECTIONAL); (target?.handle ?: sim)?.let { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) } }
                ctx.getSystemService(TelecomManager::class.java).placeCall(uri, extras)
            } else {
                ctx.startActivity(
                    Intent(Intent.ACTION_DIAL, uri).putExtra(TelecomManager.EXTRA_START_CALL_WITH_VIDEO_STATE, VideoProfile.STATE_BIDIRECTIONAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        } catch (e: Exception) {
            ctx.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun message(ctx: Context, number: String) {
        try {
            app.koma.launcher.ui.PhoneLaunch.open(ctx, "messages", number)
        } catch (e: Exception) {
        }
    }

    /** True when Koma may remove calls from the call log. */
    fun canEditCalls(ctx: Context): Boolean = ctx.checkSelfPermission(Manifest.permission.WRITE_CALL_LOG) == PackageManager.PERMISSION_GRANTED

    /** Removes the calls with these ids from the call log. */
    fun deleteCalls(ctx: Context, ids: Collection<Long>): Boolean = try {
        ids.isEmpty() || ctx.contentResolver.delete(CallLog.Calls.CONTENT_URI, "_id IN (" + ids.joinToString(",") + ")", null) > 0
    } catch (e: Exception) {
        false
    }

    fun openCard(ctx: Context, c: Contact) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.getLookupUri(c.id, c.lookup)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
        }
    }

    fun setStarred(ctx: Context, id: Long, on: Boolean): Boolean = try {
        val v = ContentValues().apply { put(ContactsContract.Contacts.STARRED, if (on) 1 else 0) }
        ctx.contentResolver.update(ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id), v, null, null) > 0
    } catch (e: Exception) {
        false
    }

    // ---- photos ---------------------------------------------------------------------------------

    private fun localFile(ctx: Context, lookup: String) =
        File(File(ctx.filesDir, "contact_photos"), lookup.filter { it.isLetterOrDigit() }.ifEmpty { "x" } + ".jpg")

    /** The photo kept inside Koma for this contact, if there is one: used for contacts the phone cannot hold a photo for. */
    fun localUri(ctx: Context, lookup: String): String? =
        localFile(ctx, lookup).takeIf { it.exists() }?.let { Uri.fromFile(it).toString() }

    /** Reads the picture at [src], shrunk so its longer side is at most [max] pixels. */
    fun decode(ctx: Context, src: Uri, max: Int = 720): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(src)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= max) sample *= 2
        val bmp = ctx.contentResolver.openInputStream(src)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        if (bmp != null && maxOf(bmp.width, bmp.height) > max) {
            val f = max.toFloat() / maxOf(bmp.width, bmp.height)
            Bitmap.createScaledBitmap(bmp, (bmp.width * f).toInt().coerceAtLeast(1), (bmp.height * f).toInt().coerceAtLeast(1), true)
        } else bmp
    } catch (e: Exception) {
        null
    }

    /**
     * Gives [c] the photo [bmp]: in the phone's own contacts when it can be written there, otherwise (a SIM contact, or no
     * permission) inside Koma only. Returns true if it went to the phone's contacts.
     */
    fun setPhoto(ctx: Context, c: Contact, bmp: Bitmap): Boolean {
        val bytes = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        val system = writeDisplayPhoto(ctx, c.id, bytes)
        val file = localFile(ctx, c.lookup)
        if (system) {
            file.delete()
        } else {
            file.parentFile?.mkdirs()
            file.writeBytes(bytes)
        }
        ContactPhotos.clear()
        return system
    }

    /** The lookup key of [contactId], which ties a Koma-only photo to a contact. */
    fun lookupKey(ctx: Context, contactId: Long): String = try {
        ctx.contentResolver.query(
            android.provider.ContactsContract.Contacts.CONTENT_URI, arrayOf(android.provider.ContactsContract.Contacts.LOOKUP_KEY),
            "${android.provider.ContactsContract.Contacts._ID}=?", arrayOf(contactId.toString()), null,
        )?.use { if (it.moveToFirst()) it.getString(0) ?: "" else "" } ?: ""
    } catch (e: Exception) {
        ""
    }

    /** Writes [jpeg] as the photo of the contact itself, in the phone's contact database. False without permission or when it is refused. */
    fun writeDisplayPhoto(ctx: Context, contactId: Long, jpeg: ByteArray): Boolean {
        val raw = if (canWrite(ctx)) rawContactId(ctx, contactId) else null
        return raw != null && try {
            val uri = Uri.withAppendedPath(ContentUris.withAppendedId(RawContacts.CONTENT_URI, raw), RawContacts.DisplayPhoto.CONTENT_DIRECTORY)
            ctx.contentResolver.openAssetFileDescriptor(uri, "rw")?.use { afd -> afd.createOutputStream().use { it.write(jpeg) } } != null
        } catch (e: Exception) {
            false
        }
    }

    /** The raw contact of [contactId] that can hold a photo: never the SIM. */
    private fun rawContactId(ctx: Context, contactId: Long): Long? = ContactStore.primaryRaw(ctx, contactId)?.first
}
