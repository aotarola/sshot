package com.sshot

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.ImageView

class ShotAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "ShotAccessibility"
    }

    private var overlayView: View? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var windowManager: WindowManager? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastCaptureTime = 0L
    private var overlayAdded = false

    private val serviceStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                "com.sshot.SERVICE_STARTED" -> showOverlay()
                "com.sshot.SERVICE_STOPPED" -> hideOverlay()
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "Service connected")
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createOverlay()

        val filter = IntentFilter().apply {
            addAction("com.sshot.SERVICE_STARTED")
            addAction("com.sshot.SERVICE_STOPPED")
        }
        registerReceiver(serviceStateReceiver, filter, RECEIVER_NOT_EXPORTED)
    }

    private fun createOverlay() {
        val button = ImageView(this).apply {
            setImageResource(android.R.drawable.ic_menu_camera)
            setPadding(16, 16, 16, 16)
            setBackgroundColor(0xDD333333.toInt())
        }

        val container = FrameLayout(this).apply {
            addView(button, FrameLayout.LayoutParams(120, 120))
        }

        overlayParams = WindowManager.LayoutParams(
            120,
            120,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = overlayParams!!.x
                    initialY = overlayParams!!.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (initialTouchX - event.rawX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (Math.abs(dx) > 10 || Math.abs(dy) > 10) moved = true
                    overlayParams!!.x = initialX + dx
                    overlayParams!!.y = initialY + dy
                    windowManager?.updateViewLayout(container, overlayParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        triggerCapture()
                    }
                    true
                }
                else -> false
            }
        }

        overlayView = container
        // Start hidden — will show when capture service starts
    }

    private fun showOverlay() {
        if (!overlayAdded && overlayView != null) {
            Log.d(TAG, "Showing overlay")
            windowManager?.addView(overlayView, overlayParams)
            overlayAdded = true
        }
    }

    private fun hideOverlay() {
        if (overlayAdded && overlayView != null) {
            Log.d(TAG, "Hiding overlay")
            windowManager?.removeView(overlayView)
            overlayAdded = false
        }
    }

    private fun triggerCapture() {
        val now = System.currentTimeMillis()
        if (now - lastCaptureTime < 1000) return
        lastCaptureTime = now

        Log.d(TAG, "Overlay button tapped — hiding and capturing")

        overlayView?.visibility = View.INVISIBLE

        handler.postDelayed({
            val intent = Intent("com.sshot.CAPTURE")
            intent.setClassName(packageName, "com.sshot.CaptureReceiver")
            sendBroadcast(intent)

            handler.postDelayed({
                overlayView?.visibility = View.VISIBLE
            }, 300)
        }, 100)
    }

    override fun onDestroy() {
        hideOverlay()
        try { unregisterReceiver(serviceStateReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}
