package com.sshot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.io.File

class CaptureReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        Log.d("CaptureReceiver", "onReceive action=${intent?.action}")
        when (intent?.action) {
            "com.sshot.CAPTURE", "com.sshot.CAPTURE_AND_SHARE" -> {
                val serviceIntent = Intent(context, ScreenCaptureService::class.java).apply {
                    action = if (intent.action == "com.sshot.CAPTURE_AND_SHARE")
                        "com.sshot.DO_CAPTURE_AND_SHARE"
                    else
                        "com.sshot.DO_CAPTURE"
                }
                context.startService(serviceIntent)
            }
            "com.sshot.STOP" -> {
                // Delete flag file first so accessibility service hides overlay immediately
                File(context.filesDir, ".capture_running").delete()
                // Stop the foreground service
                context.stopService(Intent(context, ScreenCaptureService::class.java))
            }
        }
    }
}
