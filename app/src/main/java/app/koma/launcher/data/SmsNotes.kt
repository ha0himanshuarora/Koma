package app.koma.launcher.data

import app.koma.launcher.R

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Telephony
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import app.koma.launcher.KomaAppActivity
import app.koma.launcher.ui.Visibility
import app.koma.launcher.ui.komaAppIntent

/** The notification for a conversation with new messages. Tapping it opens that conversation in the Phone app. */
object SmsNotes {
    private const val CHANNEL = "messages"
    private const val GROUP = "koma_messages"

    private fun channel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Messages", NotificationManager.IMPORTANCE_HIGH).apply { enableLights(true); enableVibration(true) })
        }
    }

    private fun id(thread: Long) = 0x5300000 + (thread and 0xFFFFF).toInt()

    /** The intent that opens the Phone app on the Messages tab, in conversation [thread]. */
    fun open(ctx: Context, thread: Long, number: String? = null): Intent =
        komaAppIntent(ctx, "phone")
            .putExtra(KomaAppActivity.EXTRA_PTAB, "messages")
            .putExtra(KomaAppActivity.EXTRA_THREAD, thread)
            .also { if (number != null) it.putExtra(KomaAppActivity.EXTRA_DIAL, number) }

    private fun pi(ctx: Context, thread: Long, action: String, mutable: Boolean = false, extra: (Intent) -> Unit = {}): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, id(thread) + action.hashCode().and(0xFF), Intent(action).setClass(ctx, SmsActionReceiver::class.java).putExtra("thread", thread).also(extra),
            PendingIntent.FLAG_UPDATE_CURRENT or (if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE),
        )

    /** Shows (or updates) the notification for [thread]; [sent] is a reply to add to it. */
    fun show(ctx: Context, thread: Long, sent: String? = null, alert: Boolean = true) {
        if (ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        if (!SmsMeta.bool(ctx, "notify", true)) return
        if (thread == SmsStore.openThread && Visibility.shown.value) return
        if (thread in SmsMeta.spam(ctx) || thread in SmsMeta.trashedThreads(ctx)) return
        channel(ctx)
        val msgs = SmsStore.messages(ctx, thread)
        val unread = msgs.filter { !it.read && !it.mine }.takeLast(6)
        if (unread.isEmpty() && sent == null) { cancel(ctx, thread); return }
        val last = unread.lastOrNull() ?: msgs.lastOrNull() ?: return
        val addresses = SmsStore.threadAddresses(ctx, thread).ifEmpty { listOf(last.address) }
        val group = addresses.size > 1
        val title = addresses.joinToString(", ") { SmsStore.nameOf(ctx, it) }
        val me = Person.Builder().setName("Me").build()
        val style = NotificationCompat.MessagingStyle(me)
        if (group) style.setConversationTitle(title).setGroupConversation(true)
        for (m in unread) {
            val who = Person.Builder().setName(SmsStore.nameOf(ctx, m.address)).build()
            style.addMessage(m.body.ifEmpty { if (m.parts.isNotEmpty()) "Picture message" else "" }, m.date, who)
        }
        if (sent != null) style.addMessage(sent, System.currentTimeMillis(), me)

        val b = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_messages)
            .setStyle(style)
            .setContentTitle(title)
            .setContentText(last.body.ifEmpty { "Picture message" })
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setOnlyAlertOnce(sent != null || !alert)
            .setWhen(last.date)
            .setShowWhen(true)
            .setGroup(GROUP)
            .setContentIntent(PendingIntent.getActivity(ctx, id(thread), open(ctx, thread), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        // Company senders and short codes take no replies, so they get no reply button and no suggested replies.
        if (addresses.any { SmsLogic.canReach(it) }) {
            val reply = androidx.core.app.RemoteInput.Builder(SmsActions.KEY_REPLY).setLabel("Reply").build()
            b.addAction(
                NotificationCompat.Action.Builder(0, "Reply", pi(ctx, thread, SmsActions.REPLY, mutable = true) { it.putStringArrayListExtra("to", ArrayList(addresses)) })
                    .addRemoteInput(reply).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY).setShowsUserInterface(false).build(),
            )
        }
        b.addAction(NotificationCompat.Action.Builder(0, "Mark as read", pi(ctx, thread, SmsActions.READ)).setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ).build())
        val code = if (sent == null) SmsLogic.otp(last.body) else null
        if (code != null) b.addAction(NotificationCompat.Action.Builder(0, "Copy $code", pi(ctx, thread, SmsActions.COPY) { it.putExtra("code", code) }).build())
        // A long-lived shortcut makes it a conversation: it moves to the conversation section of the shade and can be a bubble.
        try {
            val shortcut = androidx.core.content.pm.ShortcutInfoCompat.Builder(ctx, "thread$thread")
                .setShortLabel(title).setLongLived(true).setIntent(open(ctx, thread).setAction(Intent.ACTION_VIEW))
                .setLocusId(androidx.core.content.LocusIdCompat("thread$thread")).setIsConversation()
                .setPerson(Person.Builder().setName(title).build()).build()
            androidx.core.content.pm.ShortcutManagerCompat.pushDynamicShortcut(ctx, shortcut)
            b.setShortcutId("thread$thread").setLocusId(androidx.core.content.LocusIdCompat("thread$thread"))
        } catch (e: Exception) {
        }
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.notify(id(thread), b.build())
        nm.notify(0x5300000 - 1, NotificationCompat.Builder(ctx, CHANNEL).setSmallIcon(R.drawable.ic_stat_messages).setGroup(GROUP).setGroupSummary(true).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(ctx, 7611, komaAppIntent(ctx, "phone").putExtra(KomaAppActivity.EXTRA_PTAB, "messages"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)).build())
    }

    fun cancel(ctx: Context, thread: Long) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.cancel(id(thread))
        // The summary goes when no conversation is left.
        if (nm.activeNotifications.none { it.id != 0x5300000 - 1 && it.id in 0x5300000..0x53FFFFF }) nm.cancel(0x5300000 - 1)
    }
}

/** Handles everything the messaging code sends itself: send results, scheduled sends and the notification buttons. */
class SmsActionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val action = intent.action ?: return
        val result = resultCode
        when (action) {
            SmsActions.SENT -> intent.data?.lastPathSegment?.toLongOrNull()?.let { SmsStore.setBox(ctx, it, if (result == android.app.Activity.RESULT_OK) Telephony.Sms.MESSAGE_TYPE_SENT else Telephony.Sms.MESSAGE_TYPE_FAILED) }
            SmsActions.DELIVERED -> intent.data?.lastPathSegment?.toLongOrNull()?.let { SmsStore.setDelivered(ctx, it) }
            SmsActions.MMS_SENT -> {
                val id = intent.getLongExtra("mms", -1)
                if (id >= 0) MmsProvider.setBox(ctx, id, if (result == android.app.Activity.RESULT_OK) 2 else 5)
                if (result != android.app.Activity.RESULT_OK) {
                    val why = when (result) {
                        android.telephony.SmsManager.MMS_ERROR_NO_DATA_NETWORK -> "mobile data is off or unavailable"
                        android.telephony.SmsManager.MMS_ERROR_INVALID_APN, android.telephony.SmsManager.MMS_ERROR_CONFIGURATION_ERROR -> "the phone has no picture message (MMS) settings for this SIM"
                        android.telephony.SmsManager.MMS_ERROR_UNABLE_CONNECT_MMS -> "it could not connect to the carrier's picture message server"
                        android.telephony.SmsManager.MMS_ERROR_HTTP_FAILURE -> "the carrier refused it (HTTP ${intent.getIntExtra(android.telephony.SmsManager.EXTRA_MMS_HTTP_STATUS, 0)})"
                        android.telephony.SmsManager.MMS_ERROR_IO_ERROR -> "the message file could not be read or the network dropped"
                        android.telephony.SmsManager.MMS_ERROR_MMS_DISABLED_BY_CARRIER -> "this SIM's carrier has picture messages (MMS) turned off"
                        android.telephony.SmsManager.MMS_ERROR_DATA_DISABLED -> "mobile data is off for this SIM"
                        android.telephony.SmsManager.MMS_ERROR_INACTIVE_SUBSCRIPTION, android.telephony.SmsManager.MMS_ERROR_INVALID_SUBSCRIPTION_ID -> "that SIM is not active"
                        else -> "error $result"
                    }
                    android.widget.Toast.makeText(ctx, "Picture message not sent: $why", android.widget.Toast.LENGTH_LONG).show()
                }
                intent.getStringExtra("file")?.let { MmsFiles.file(ctx, it).delete() }
            }
            SmsActions.MMS_DOWNLOADED -> {
                val pending = goAsync()
                Thread {
                    try { downloaded(ctx, intent, result) } finally { pending.finish() }
                }.start()
            }
            SmsActions.SCHEDULE, Intent.ACTION_BOOT_COMPLETED, "android.intent.action.MY_PACKAGE_REPLACED" -> {
                if (action == SmsActions.SCHEDULE) SmsStore.sendDue(ctx) else SmsStore.setAlarm(ctx)
                MmsFiles.tidy(ctx)
            }
            SmsActions.REPLY -> {
                val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(SmsActions.KEY_REPLY)?.toString()?.trim().orEmpty()
                val thread = intent.getLongExtra("thread", -1)
                val to = intent.getStringArrayListExtra("to").orEmpty()
                if (text.isNotEmpty() && to.isNotEmpty()) {
                    SmsStore.sendText(ctx, to, text)
                    SmsStore.markRead(ctx, thread)
                    SmsNotes.show(ctx, thread, sent = text)
                } else SmsNotes.cancel(ctx, thread)
            }
            SmsActions.READ -> {
                val thread = intent.getLongExtra("thread", -1)
                SmsStore.markRead(ctx, thread)
                SmsNotes.cancel(ctx, thread)
            }
            SmsActions.COPY -> {
                val code = intent.getStringExtra("code").orEmpty()
                ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Code", code))
                Toast.makeText(ctx, "Copied $code", Toast.LENGTH_SHORT).show()
                val thread = intent.getLongExtra("thread", -1)
                SmsStore.markRead(ctx, thread)
                SmsNotes.cancel(ctx, thread)
            }
        }
    }

    private fun downloaded(ctx: Context, intent: Intent, result: Int) {
        val name = intent.getStringExtra("file") ?: return
        val from = intent.getStringExtra("from").orEmpty()
        val sub = intent.getIntExtra("sub", -1)
        val f = MmsFiles.file(ctx, name)
        try {
            val msg = if (result == android.app.Activity.RESULT_OK && f.length() > 0) MmsPdu.parseMessage(f.readBytes()) else null
            if (msg == null) {
                MmsProvider.insertNote(ctx, from, "A picture message could not be downloaded.", sub)
                return
            }
            val thread = MmsProvider.insertIncoming(ctx, msg, from, sub, System.currentTimeMillis())
            if (thread >= 0) Incoming.after(ctx, thread, msg.from.ifEmpty { from }, msg.parts.firstOrNull { it.type == "text/plain" }?.let { String(it.data, Charsets.UTF_8) }.orEmpty())
        } finally {
            f.delete()
        }
    }
}

/** What happens once a message has landed in the message store. */
object Incoming {
    fun after(ctx: Context, thread: Long, address: String, body: String) {
        val saved = SmsStore.isSaved(ctx, address)
        val blocked = Blocking.isBlocked(ctx, address)
        val spam = blocked || (SmsMeta.bool(ctx, "spam_filter", true) && SmsLogic.looksLikeSpam(body, saved))
        if (spam) {
            SmsMeta.setSpam(ctx, listOf(thread), true)
            SmsStore.markRead(ctx, thread)
            return
        }
        // A new message brings a conversation back from the trash.
        if (thread in SmsMeta.trashedThreads(ctx)) SmsMeta.restoreThreads(ctx, listOf(thread))
        SmsNotes.show(ctx, thread)
    }
}

/** Receives text messages while Koma is the messaging app. */
class SmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (parts.isEmpty()) return
        val sub = intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", intent.getIntExtra("subscription", -1))
        val address = parts[0].displayOriginatingAddress ?: parts[0].originatingAddress ?: "Unknown"
        val body = parts.joinToString("") { it.displayMessageBody ?: "" }
        val thread = SmsStore.threadFor(ctx, listOf(address))
        val v = android.content.ContentValues().apply {
            put("address", address); put("body", body); put("date", System.currentTimeMillis()); put("date_sent", parts[0].timestampMillis)
            put("read", 0); put("seen", 0); put("type", Telephony.Sms.MESSAGE_TYPE_INBOX); put("thread_id", thread)
            if (sub >= 0) put("sub_id", sub)
        }
        val row = try { ctx.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, v) } catch (e: Exception) { null }
        if (row != null) Incoming.after(ctx, thread, address, body)
    }
}

/** Receives the notice that a multimedia message is waiting, and fetches it. */
class MmsPushReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val data = intent.getByteArrayExtra("data") ?: return
        val notice = MmsPdu.parseNotice(data) ?: return
        val sub = intent.getIntExtra("subscription", intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", -1))
        SmsStore.download(ctx, notice, sub)
    }
}

/** Quick replies from the phone app and the lock screen ("can't talk now"). */
class RespondViaMessageService : android.app.Service() {
    override fun onBind(i: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val number = intent?.data?.schemeSpecificPart?.let { Uri.decode(it) }?.substringBefore('?')
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)
        if (!number.isNullOrEmpty() && !text.isNullOrEmpty()) SmsStore.sendText(this, SmsLogic.recipients(number.replace(';', ',')), text)
        stopSelf()
        return START_NOT_STICKY
    }
}

/** Where "send a text to this number" from other apps (sms: and smsto: links, the share sheet) arrives. */
class SmsComposeActivity : android.app.Activity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        val i = intent
        val number = i?.data?.schemeSpecificPart?.let { Uri.decode(it) }?.substringBefore('?')?.takeIf { it.isNotBlank() }
        val body = i?.getStringExtra("sms_body") ?: i?.getStringExtra(Intent.EXTRA_TEXT)
        app.koma.launcher.ui.PhoneLaunch.open(this, "messages", number, body = body)
        finish()
    }
}
