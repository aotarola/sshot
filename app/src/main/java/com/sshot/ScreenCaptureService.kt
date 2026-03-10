package com.sshot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.core.content.FileProvider

class ScreenCaptureService : Service() {

    private var resultCode: Int = 0
    private var resultData: Intent? = null
    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val handler = Handler(Looper.getMainLooper())
    private var screenWidth = 0
    private var screenHeight = 0
    private var screenDensity = 0

    companion object {
        const val CHANNEL_ID = "sshot_channel"
        const val NOTIFICATION_ID = 1
        const val ACTION_STOP = "com.sshot.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, ScreenCaptureService::class.java).apply {
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_RESULT_DATA, data)
            }
            context.startForegroundService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "com.sshot.DO_CAPTURE") {
            captureScreen()
            return START_STICKY
        }
        if (intent?.action == "com.sshot.DO_CAPTURE_AND_SHARE") {
            captureScreen(share = true)
            return START_STICKY
        }
        if (intent?.action == ACTION_STOP) {
            Log.d("ScreenCapture", "ACTION_STOP received, clearing flag and stopping")
            setRunningFlag(false)
            sendBroadcast(Intent("com.sshot.SERVICE_STOPPED").setPackage(packageName))
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.hasExtra(EXTRA_RESULT_CODE) == true) {
            resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
            resultData = intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
            // On SDK 34+, must startForeground with mediaProjection type first,
            // then obtain the MediaProjection
            startForeground(
                NOTIFICATION_ID,
                buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
            val projectionManager = getSystemService(MediaProjectionManager::class.java)
            mediaProjection = projectionManager.getMediaProjection(resultCode, resultData!!)
            setupVirtualDisplay()
            setRunningFlag(true)
            sendBroadcast(Intent("com.sshot.SERVICE_STARTED").setPackage(packageName))
        }
        return START_STICKY
    }

    private val binder = LocalBinder()

    inner class LocalBinder : android.os.Binder() {
        fun getService(): ScreenCaptureService = this@ScreenCaptureService
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        Log.d("ScreenCapture", "onDestroy called, clearing flag")
        setRunningFlag(false)
        sendBroadcast(Intent("com.sshot.SERVICE_STOPPED").setPackage(packageName))
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
        super.onDestroy()
    }

    private fun setRunningFlag(running: Boolean) {
        val flag = File(filesDir, ".capture_running")
        Log.d("ScreenCapture", "setRunningFlag($running) path=${flag.absolutePath}")
        if (running) {
            flag.createNewFile()
        } else {
            val deleted = flag.delete()
            Log.d("ScreenCapture", "Flag delete result: $deleted, exists after: ${flag.exists()}")
        }
    }

    private fun setupVirtualDisplay() {
        // Android 14+ requires registering a callback before creating VirtualDisplay
        mediaProjection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                virtualDisplay?.release()
                imageReader?.close()
            }
        }, handler)

        val windowManager = getSystemService(WindowManager::class.java)
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        screenWidth = metrics.widthPixels
        screenHeight = metrics.heightPixels
        screenDensity = metrics.densityDpi

        imageReader = ImageReader.newInstance(
            screenWidth, screenHeight,
            PixelFormat.RGBA_8888, 2
        )

        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "sshot",
            screenWidth, screenHeight, screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader!!.surface, null, handler
        )
    }

    fun captureScreen(share: Boolean = false) {
        handler.postDelayed({
            val image = imageReader?.acquireLatestImage() ?: run {
                Toast.makeText(this, "No image available", Toast.LENGTH_SHORT).show()
                return@postDelayed
            }

            val bitmap = imageToBitmap(image)
            image.close()

            val scaled = scaleBitmap(bitmap, 720)
            bitmap.recycle()

            val foregroundApp = getForegroundApp()
            val filename = buildFilename(foregroundApp)
            val file = saveWebP(scaled, filename)
            scaled.recycle()

            showCaptureNotification(file.name)

            // Broadcast file path so overlay can show preview
            sendBroadcast(Intent("com.sshot.CAPTURE_DONE").apply {
                setPackage(packageName)
                putExtra("file_path", file.absolutePath)
            })

            if (share) {
                shareFile(file)
            }
        }, 100)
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

    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * screenWidth

        val bitmap = Bitmap.createBitmap(
            screenWidth + rowPadding / pixelStride,
            screenHeight,
            Bitmap.Config.ARGB_8888
        )
        bitmap.copyPixelsFromBuffer(buffer)

        return if (rowPadding > 0) {
            val cropped = Bitmap.createBitmap(bitmap, 0, 0, screenWidth, screenHeight)
            bitmap.recycle()
            cropped
        } else {
            bitmap
        }
    }

    private fun scaleBitmap(bitmap: Bitmap, targetWidth: Int): Bitmap {
        val ratio = targetWidth.toFloat() / bitmap.width
        val targetHeight = (bitmap.height * ratio).toInt()
        return Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
    }

    private fun buildFilename(packageName: String): String {
        val timestamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        return "sshot_${packageName}_$timestamp.webp"
    }

    private fun saveWebP(bitmap: Bitmap, filename: String): File {
        val dir = File(getExternalFilesDir(null), "SShot")
        dir.mkdirs()
        val file = File(dir, filename)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 65, out)
        }
        return file
    }

    private fun getForegroundApp(): String {
        val usageStatsManager = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val now = System.currentTimeMillis()
        val stats = usageStatsManager.queryUsageStats(
            UsageStatsManager.INTERVAL_BEST, now - 5000, now
        )
        return stats
            ?.maxByOrNull { it.lastTimeUsed }
            ?.packageName
            ?: "unknown"
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "SShot Capture",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Screenshot capture service"
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    private fun showCaptureNotification(filename: String) {
        val manager = getSystemService(NotificationManager::class.java)
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Screenshot captured")
            .setContentText(filename)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setTimeoutAfter(3000)
            .build()
        manager.notify(NOTIFICATION_ID + 1, notification)
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, CaptureReceiver::class.java).apply {
            action = "com.sshot.STOP"
        }
        val stopPendingIntent = PendingIntent.getBroadcast(
            this, 99, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("SShot ready")
            .setContentText("Waiting for capture trigger")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .addAction(
                Notification.Action.Builder(
                    null, "Stop", stopPendingIntent
                ).build()
            )
            .setOngoing(true)
            .build()
    }
}
