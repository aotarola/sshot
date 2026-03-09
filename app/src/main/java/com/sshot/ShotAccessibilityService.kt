package com.sshot

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Intent
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

class ShotAccessibilityService : AccessibilityService() {

    private var volUpPressed = false
    private var volDownPressed = false
    private var lastVolUpTime = 0L
    private var lastVolDownTime = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceInfo = serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val now = System.currentTimeMillis()

        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    volUpPressed = true
                    lastVolUpTime = now
                } else if (event.action == KeyEvent.ACTION_UP) {
                    volUpPressed = false
                }
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    volDownPressed = true
                    lastVolDownTime = now
                } else if (event.action == KeyEvent.ACTION_UP) {
                    volDownPressed = false
                }
            }
            else -> return super.onKeyEvent(event)
        }

        // Both pressed within 300ms of each other
        if (volUpPressed && volDownPressed &&
            kotlin.math.abs(lastVolUpTime - lastVolDownTime) < 300
        ) {
            volUpPressed = false
            volDownPressed = false
            triggerCapture()
            return true // consume the event
        }

        return super.onKeyEvent(event)
    }

    private fun triggerCapture() {
        val intent = Intent("com.sshot.CAPTURE")
        intent.setClassName(packageName, "com.sshot.CaptureReceiver")
        sendBroadcast(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not used — we only need key event filtering
    }

    override fun onInterrupt() {
        // Required override
    }
}
