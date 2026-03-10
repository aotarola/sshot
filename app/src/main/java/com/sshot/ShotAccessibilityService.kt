package com.sshot

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.FileProvider
import java.io.File

class ShotAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "ShotAccessibility"
        private const val PREVIEW_DISMISS_DELAY = 5000L
        private const val POLL_INTERVAL = 2000L
    }

    private var overlayView: View? = null
    private var overlayParams: WindowManager.LayoutParams? = null
    private var previewView: View? = null
    private var windowManager: WindowManager? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastCaptureTime = 0L
    private var overlayAdded = false
    private var previewAdded = false
    private var dismissPreviewRunnable: Runnable? = null
    private var polling = false

    private val captureDoneReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == "com.sshot.CAPTURE_DONE") {
                val filePath = intent.getStringExtra("file_path") ?: return
                showPreview(filePath)
            }
        }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            val running = isCaptureServiceRunning()
            Log.d(TAG, "Poll: capture service running=$running, overlayAdded=$overlayAdded")
            if (running && !overlayAdded) {
                showOverlay()
            } else if (!running && overlayAdded) {
                hideOverlay()
            }
            if (polling) {
                handler.postDelayed(this, POLL_INTERVAL)
            }
        }
    }

    private fun isCaptureServiceRunning(): Boolean {
        // Flag file written by ScreenCaptureService — filesDir is shared across processes
        val flag = File(filesDir, ".capture_running")
        return flag.exists()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        Log.d(TAG, "Accessibility service connected")
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createOverlay()

        val filter = IntentFilter().apply {
            addAction("com.sshot.CAPTURE_DONE")
        }
        registerReceiver(captureDoneReceiver, filter, RECEIVER_NOT_EXPORTED)

        startPolling()
    }

    private fun startPolling() {
        if (!polling) {
            polling = true
            handler.post(pollRunnable)
        }
    }

    private fun stopPolling() {
        polling = false
        handler.removeCallbacks(pollRunnable)
    }

    private fun dpToPx(dp: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, dp.toFloat(), resources.displayMetrics
        ).toInt()
    }

    // region Capture Button Overlay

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
        var downTime = 0L
        val longPressThreshold = 1000L

        container.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = overlayParams!!.x
                    initialY = overlayParams!!.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    downTime = System.currentTimeMillis()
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
                    val holdDuration = System.currentTimeMillis() - downTime
                    if (!moved && holdDuration >= longPressThreshold) {
                        // Long press = stop service
                        Log.d(TAG, "Long press detected — stopping service")
                        stopCaptureService()
                    } else if (!moved) {
                        triggerCapture()
                    }
                    true
                }
                else -> false
            }
        }

        overlayView = container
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

    private fun stopCaptureService() {
        // Delete flag so polling detects the change
        File(filesDir, ".capture_running").delete()
        // Send broadcast to stop the service
        val intent = Intent("com.sshot.STOP")
        intent.setClassName(packageName, "com.sshot.CaptureReceiver")
        sendBroadcast(intent)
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

    // endregion

    // region Screenshot Preview

    private fun showPreview(filePath: String) {
        dismissPreview()

        val file = File(filePath)
        if (!file.exists()) return

        val thumbnailSize = dpToPx(80)
        val padding = dpToPx(12)
        val margin = dpToPx(16)
        val cornerRadius = dpToPx(12).toFloat()

        val thumbnail = ImageView(this).apply {
            val bitmapOptions = BitmapFactory.Options().apply { inSampleSize = 4 }
            val bmp = BitmapFactory.decodeFile(filePath, bitmapOptions)
            setImageBitmap(bmp)
            scaleType = ImageView.ScaleType.CENTER_CROP
            val thumbBg = GradientDrawable().apply {
                setCornerRadius(dpToPx(8).toFloat())
            }
            background = thumbBg
            clipToOutline = true
        }

        val shareButton = TextView(this).apply {
            text = "Share"
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(dpToPx(16), dpToPx(10), dpToPx(16), dpToPx(10))
            val shareBg = GradientDrawable().apply {
                setColor(0xFF4285F4.toInt())
                setCornerRadius(dpToPx(20).toFloat())
            }
            background = shareBg
            setOnClickListener {
                shareFile(file)
                dismissPreview()
            }
        }

        val dismissButton = TextView(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            textSize = 16f
            setPadding(dpToPx(12), dpToPx(8), dpToPx(12), dpToPx(8))
            setOnClickListener {
                dismissPreview()
            }
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padding, padding, padding, padding)
            val bg = GradientDrawable().apply {
                setColor(0xEE1E1E1E.toInt())
                setCornerRadius(cornerRadius)
            }
            background = bg

            addView(thumbnail, LinearLayout.LayoutParams(thumbnailSize, thumbnailSize))

            addView(shareButton, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dpToPx(12)
            })

            addView(dismissButton, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dpToPx(8)
            })
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            x = margin
            y = margin
        }

        previewView = container
        windowManager?.addView(container, params)
        previewAdded = true

        dismissPreviewRunnable = Runnable { dismissPreview() }
        handler.postDelayed(dismissPreviewRunnable!!, PREVIEW_DISMISS_DELAY)
    }

    private fun shareFile(file: File) {
        val uri = FileProvider.getUriForFile(this, "com.sshot.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/webp"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        startActivity(Intent.createChooser(shareIntent, "Share screenshot").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    private fun dismissPreview() {
        dismissPreviewRunnable?.let { handler.removeCallbacks(it) }
        dismissPreviewRunnable = null
        if (previewAdded && previewView != null) {
            windowManager?.removeView(previewView)
            previewView = null
            previewAdded = false
        }
    }

    // endregion

    override fun onDestroy() {
        stopPolling()
        dismissPreview()
        hideOverlay()
        try { unregisterReceiver(captureDoneReceiver) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
}
