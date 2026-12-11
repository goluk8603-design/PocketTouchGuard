package com.shubham.pockettouchguard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager

class CallStateReceiver : BroadcastReceiver() {

    companion object {
        @Volatile
        var isCallActive: Boolean = false
    }

    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.action == TelephonyManager.ACTION_PHONE_STATE_CHANGED) {
            val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE)
            isCallActive = state == TelephonyManager.EXTRA_STATE_RINGING ||
                state == TelephonyManager.EXTRA_STATE_OFFHOOK
        }
    }
}
