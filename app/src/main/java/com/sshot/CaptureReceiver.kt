package com.sshot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class CaptureReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == "com.sshot.CAPTURE" || intent?.action == "com.sshot.CAPTURE_AND_SHARE") {
            val serviceIntent = Intent(context, ScreenCaptureService::class.java).apply {
                action = if (intent.action == "com.sshot.CAPTURE_AND_SHARE")
                    "com.sshot.DO_CAPTURE_AND_SHARE"
                else
                    "com.sshot.DO_CAPTURE"
            }
            context.startService(serviceIntent)
        }
    }
}
