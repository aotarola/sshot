# SShot Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Build an Android app that captures optimized screenshots (WebP, 720p, ~100KB) for AI agent consumption, triggered via ADB broadcast or Quick Settings tile.

**Architecture:** Single-activity app with a foreground service holding a MediaProjection session. Capture is triggered by broadcast receiver (ADB or QS tile). Pipeline: capture frame → downscale → WebP encode → save with foreground app name in filename.

**Tech Stack:** Kotlin, Android SDK 31-35, Gradle with Kotlin DSL, no external dependencies.

---

### Task 1: Scaffold Android Project

**Files:**
- Create: `build.gradle.kts` (root)
- Create: `settings.gradle.kts`
- Create: `gradle.properties`
- Create: `app/build.gradle.kts`
- Create: `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/java/com/sshot/MainActivity.kt` (empty placeholder)

**Step 1: Generate Gradle wrapper**

Run:
```bash
cd /Users/aotarola/dev/sshot
# Download gradle wrapper jar and scripts
gradle wrapper --gradle-version 8.11.1
```

If `gradle` is not installed globally, manually create the wrapper files (see step 1b).

**Step 1b: Create wrapper files manually if needed**

Download from a known Android project or use sdkmanager. Alternatively, create the project structure and wrapper files directly.

**Step 2: Create root `settings.gradle.kts`**

```kotlin
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "sshot"
include(":app")
```

**Step 3: Create root `build.gradle.kts`**

```kotlin
plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.1.0" apply false
}
```

**Step 4: Create `gradle.properties`**

```properties
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
android.useAndroidX=true
android.nonTransitiveRClass=true
```

**Step 5: Create `app/build.gradle.kts`**

```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.sshot"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sshot"
        minSdk = 31
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
}
```

**Step 6: Create `app/src/main/AndroidManifest.xml`**

```xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">

    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS"
        tools:ignore="ProtectedPermissions" />

    <application
        android:allowBackup="false"
        android:label="SShot"
        android:supportsRtl="true"
        android:theme="@style/Theme.AppCompat.Light.NoActionBar"
        xmlns:tools="http://schemas.android.com/tools">

        <activity
            android:name=".MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>

    </application>

</manifest>
```

**Step 7: Create placeholder `MainActivity.kt`**

```kotlin
package com.sshot

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }
}
```

**Step 8: Verify build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL

**Step 9: Commit**

```bash
git add -A
git commit -m "feat: scaffold Android project with Gradle and manifest"
```

---

### Task 2: ScreenCaptureService — Foreground Service Shell

**Files:**
- Create: `app/src/main/java/com/sshot/ScreenCaptureService.kt`
- Modify: `app/src/main/AndroidManifest.xml`

**Step 1: Create `ScreenCaptureService.kt`**

```kotlin
package com.sshot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder

class ScreenCaptureService : Service() {

    companion object {
        const val CHANNEL_ID = "sshot_channel"
        const val NOTIFICATION_ID = 1
        const val ACTION_STOP = "com.sshot.STOP"

        fun start(context: Context) {
            val intent = Intent(context, ScreenCaptureService::class.java)
            context.startForegroundService(intent)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        super.onDestroy()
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

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, ScreenCaptureService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this, 0, stopIntent,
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
```

**Step 2: Register service in manifest**

Add inside `<application>`, after the activity:

```xml
<service
    android:name=".ScreenCaptureService"
    android:foregroundServiceType="mediaProjection"
    android:exported="false" />
```

**Step 3: Verify build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL

**Step 4: Commit**

```bash
git add app/src/main/java/com/sshot/ScreenCaptureService.kt app/src/main/AndroidManifest.xml
git commit -m "feat: add foreground service shell with notification"
```

---

### Task 3: MainActivity — MediaProjection Consent Flow

**Files:**
- Modify: `app/src/main/java/com/sshot/MainActivity.kt`
- Modify: `app/src/main/java/com/sshot/ScreenCaptureService.kt`
- Create: `app/src/main/res/layout/activity_main.xml`

**Step 1: Create layout**

```xml
<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:gravity="center"
    android:orientation="vertical"
    android:padding="32dp">

    <TextView
        android:id="@+id/statusText"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="SShot"
        android:textSize="24sp"
        android:layout_marginBottom="24dp" />

    <Button
        android:id="@+id/startButton"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="Start Capture Service" />

</LinearLayout>
```

**Step 2: Implement `MainActivity.kt` with MediaProjection consent**

```kotlin
package com.sshot

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var projectionManager: MediaProjectionManager

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            ScreenCaptureService.start(this, result.resultCode, result.data!!)
            findViewById<TextView>(R.id.statusText).text = "Service running"
            Toast.makeText(this, "SShot service started", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Permission denied", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        projectionManager = getSystemService(MediaProjectionManager::class.java)

        findViewById<Button>(R.id.startButton).setOnClickListener {
            projectionLauncher.launch(projectionManager.createScreenCaptureIntent())
        }
    }
}
```

**Step 3: Update `ScreenCaptureService.start()` to accept MediaProjection result**

Update the companion object and `onStartCommand` in `ScreenCaptureService.kt`:

```kotlin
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
```

And in `onStartCommand`, extract and store the projection data:

```kotlin
private var resultCode: Int = 0
private var resultData: Intent? = null

override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
        stopSelf()
        return START_NOT_STICKY
    }
    if (intent?.hasExtra(EXTRA_RESULT_CODE) == true) {
        resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        resultData = intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
    }
    return START_STICKY
}
```

**Step 4: Verify build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL

**Step 5: Commit**

```bash
git add app/src/main/java/com/sshot/MainActivity.kt app/src/main/java/com/sshot/ScreenCaptureService.kt app/src/main/res/layout/activity_main.xml
git commit -m "feat: add MediaProjection consent flow in MainActivity"
```

---

### Task 4: Capture Pipeline — Screenshot to Optimized WebP

**Files:**
- Modify: `app/src/main/java/com/sshot/ScreenCaptureService.kt`

**Step 1: Add capture pipeline to `ScreenCaptureService`**

Add these imports and fields:

```kotlin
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
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
```

Add fields:

```kotlin
private var mediaProjection: MediaProjection? = null
private var virtualDisplay: VirtualDisplay? = null
private var imageReader: ImageReader? = null
private val handler = Handler(Looper.getMainLooper())

private var screenWidth = 0
private var screenHeight = 0
private var screenDensity = 0
```

**Step 2: Set up VirtualDisplay after receiving projection data**

Add method and call it from `onStartCommand` after storing resultCode/resultData:

```kotlin
private fun setupProjection() {
    val projectionManager = getSystemService(MediaProjectionManager::class.java)
    mediaProjection = projectionManager.getMediaProjection(resultCode, resultData!!)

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
```

**Step 3: Add capture method**

```kotlin
fun captureScreen() {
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

        Toast.makeText(this, "Saved: ${file.name}", Toast.LENGTH_SHORT).show()
    }, 100)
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

    // Crop out padding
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
    val dir = File(Environment.getExternalStorageDirectory(), "SShot")
    dir.mkdirs()
    val file = File(dir, filename)
    FileOutputStream(file).use { out ->
        bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 65, out)
    }
    return file
}
```

**Step 4: Add foreground app detection**

```kotlin
import android.app.usage.UsageStatsManager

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
```

**Step 5: Wire up — call `setupProjection()` from `onStartCommand`**

In `onStartCommand`, after storing resultCode/resultData, add:

```kotlin
setupProjection()
```

**Step 6: Clean up in `onDestroy`**

```kotlin
override fun onDestroy() {
    virtualDisplay?.release()
    imageReader?.close()
    mediaProjection?.stop()
    super.onDestroy()
}
```

**Step 7: Verify build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL

**Step 8: Commit**

```bash
git add app/src/main/java/com/sshot/ScreenCaptureService.kt
git commit -m "feat: add capture pipeline — screenshot to optimized WebP"
```

---

### Task 5: CaptureReceiver — ADB Broadcast Trigger

**Files:**
- Create: `app/src/main/java/com/sshot/CaptureReceiver.kt`
- Modify: `app/src/main/AndroidManifest.xml`

**Step 1: Create `CaptureReceiver.kt`**

```kotlin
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
```

**Step 2: Register receiver in manifest**

Add inside `<application>`:

```xml
<receiver
    android:name=".CaptureReceiver"
    android:exported="true">
    <intent-filter>
        <action android:name="com.sshot.CAPTURE" />
    </intent-filter>
</receiver>
```

**Step 3: Handle `DO_CAPTURE` action in `ScreenCaptureService.onStartCommand`**

Add to the top of `onStartCommand`:

```kotlin
if (intent?.action == "com.sshot.DO_CAPTURE") {
    captureScreen()
    return START_STICKY
}
```

**Step 4: Verify build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL

**Step 5: Commit**

```bash
git add app/src/main/java/com/sshot/CaptureReceiver.kt app/src/main/AndroidManifest.xml
git commit -m "feat: add ADB broadcast trigger for capture"
```

---

### Task 6: ShotTileService — Quick Settings Tile

**Files:**
- Create: `app/src/main/java/com/sshot/ShotTileService.kt`
- Modify: `app/src/main/AndroidManifest.xml`

**Step 1: Create `ShotTileService.kt`**

```kotlin
package com.sshot

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

class ShotTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            label = "SShot"
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()

        // Collapse the notification shade first
        @Suppress("DEPRECATION")
        collapseStatusBar()

        // Delay to let shade close, then trigger capture
        Handler(Looper.getMainLooper()).postDelayed({
            val intent = Intent("com.sshot.CAPTURE")
            intent.setClassName(packageName, "com.sshot.CaptureReceiver")
            sendBroadcast(intent)
        }, 400)
    }

    @Suppress("DEPRECATION")
    private fun collapseStatusBar() {
        try {
            val statusBarService = getSystemService("statusbar")
            val statusBarManager = Class.forName("android.app.StatusBarManager")
            val collapse = statusBarManager.getMethod("collapsePanels")
            collapse.invoke(statusBarService)
        } catch (_: Exception) {
            // Best-effort collapse
        }
    }
}
```

**Step 2: Register tile service in manifest**

Add inside `<application>`:

```xml
<service
    android:name=".ShotTileService"
    android:label="SShot"
    android:icon="@android:drawable/ic_menu_camera"
    android:permission="android.permission.BIND_QUICK_SETTINGS_TILE"
    android:exported="true">
    <intent-filter>
        <action android:name="android.service.quicksettings.action.QS_TILE" />
    </intent-filter>
</service>
```

**Step 3: Verify build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL

**Step 4: Commit**

```bash
git add app/src/main/java/com/sshot/ShotTileService.kt app/src/main/AndroidManifest.xml
git commit -m "feat: add Quick Settings tile trigger"
```

---

### Task 7: Share Intent Support

**Files:**
- Modify: `app/src/main/java/com/sshot/ScreenCaptureService.kt`
- Create: `app/src/main/res/xml/file_paths.xml`
- Modify: `app/src/main/AndroidManifest.xml`

**Step 1: Create `file_paths.xml`**

```xml
<?xml version="1.0" encoding="utf-8"?>
<paths>
    <external-path name="sshot" path="SShot/" />
</paths>
```

**Step 2: Register FileProvider in manifest**

Add inside `<application>`:

```xml
<provider
    android:name="androidx.core.content.FileProvider"
    android:authorities="com.sshot.fileprovider"
    android:exported="false"
    android:grantUriPermissions="true">
    <meta-data
        android:name="android.support.FILE_PROVIDER_PATHS"
        android:resource="@xml/file_paths" />
</provider>
```

**Step 3: Add share method to `ScreenCaptureService`**

```kotlin
import androidx.core.content.FileProvider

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
```

**Step 4: Add share trigger**

Support a `com.sshot.CAPTURE_AND_SHARE` action. In `CaptureReceiver`, add handling:

```kotlin
if (intent?.action == "com.sshot.CAPTURE" || intent?.action == "com.sshot.CAPTURE_AND_SHARE") {
    val serviceIntent = Intent(context, ScreenCaptureService::class.java).apply {
        action = if (intent.action == "com.sshot.CAPTURE_AND_SHARE")
            "com.sshot.DO_CAPTURE_AND_SHARE"
        else
            "com.sshot.DO_CAPTURE"
    }
    context.startService(serviceIntent)
}
```

Register the additional action in manifest for the receiver:

```xml
<receiver
    android:name=".CaptureReceiver"
    android:exported="true">
    <intent-filter>
        <action android:name="com.sshot.CAPTURE" />
        <action android:name="com.sshot.CAPTURE_AND_SHARE" />
    </intent-filter>
</receiver>
```

In `ScreenCaptureService.onStartCommand`, handle the share variant:

```kotlin
if (intent?.action == "com.sshot.DO_CAPTURE_AND_SHARE") {
    captureScreen(share = true)
    return START_STICKY
}
```

Update `captureScreen` to accept a `share` parameter:

```kotlin
fun captureScreen(share: Boolean = false) {
    // ... same pipeline ...
    // After saving:
    if (share) {
        shareFile(file)
    }
}
```

**Step 5: Verify build**

Run: `./gradlew assembleDebug`
Expected: BUILD SUCCESSFUL

**Step 6: Commit**

```bash
git add app/src/main/java/com/sshot/ScreenCaptureService.kt app/src/main/java/com/sshot/CaptureReceiver.kt app/src/main/res/xml/file_paths.xml app/src/main/AndroidManifest.xml
git commit -m "feat: add share intent support with FileProvider"
```

---

### Task 8: End-to-End Device Test

**Files:** None (manual testing)

**Step 1: Install on device**

```bash
./gradlew installDebug
```

**Step 2: Grant usage stats permission**

```bash
adb shell appops set com.sshot android:get_usage_stats allow
```

**Step 3: Launch app and grant MediaProjection consent**

Open SShot on device, tap "Start Capture Service", approve the consent dialog.

**Step 4: Test ADB capture**

```bash
adb shell am broadcast -a com.sshot.CAPTURE -n com.sshot/.CaptureReceiver
```

Expected: Toast "Saved: sshot_..." on device.

**Step 5: Pull and verify screenshot**

```bash
adb pull /sdcard/SShot/ ./screenshots/
ls -la ./screenshots/
```

Expected: WebP file, ~50-150KB, 720px wide.

**Step 6: Test share**

```bash
adb shell am broadcast -a com.sshot.CAPTURE_AND_SHARE -n com.sshot/.CaptureReceiver
```

Expected: Share sheet opens on device.

**Step 7: Test QS tile**

Add "SShot" tile to Quick Settings, tap it. Expected: screenshot captured after shade closes.

**Step 8: Commit any fixes**

```bash
git add -A
git commit -m "fix: adjustments from device testing"
```

---

## ADB Cheat Sheet

```bash
# Capture screenshot
adb shell am broadcast -a com.sshot.CAPTURE -n com.sshot/.CaptureReceiver

# Capture and share
adb shell am broadcast -a com.sshot.CAPTURE_AND_SHARE -n com.sshot/.CaptureReceiver

# Pull screenshots
adb pull /sdcard/SShot/ ./screenshots/

# Grant usage stats
adb shell appops set com.sshot android:get_usage_stats allow

# Install
./gradlew installDebug
```
