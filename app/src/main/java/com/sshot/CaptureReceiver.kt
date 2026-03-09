package com.sshot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class CaptureReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == "com.sshot.CAPTURE") {
            val serviceIntent = Intent(context, ScreenCaptureService::class.java).apply {
                action = "com.sshot.DO_CAPTURE"
            }
            context.startService(serviceIntent)
        }
    }
}
