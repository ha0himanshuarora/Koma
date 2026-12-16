package app.koma.launcher

import android.app.Activity
import android.os.Bundle
import android.provider.CallLog
import app.koma.launcher.ui.PhoneLaunch

/**
 * Where "dial this number", "view calls" and the phone button of other apps arrive once Koma is the Phone app.
 * It only passes them on to Koma's Phone app and closes.
 */
class DialerActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val i = intent
        val number = PhoneLaunch.numberOf(i?.data)
        val calls = i?.type == CallLog.Calls.CONTENT_TYPE
        PhoneLaunch.open(this, tab = if (calls) "recents" else "keypad", number = number)
        finish()
    }
}
