# SShot — Optimized Screenshot App for AI Agents

## Purpose

Android utility app (Kotlin) that captures screenshots optimized for upload to AI agents. Targets Pixel 6 Pro (API 31+). Prioritizes minimal file size while keeping text readable for vision models.

## Architecture

Single-activity app with a foreground service.

- **MainActivity** — Requests MediaProjection consent, starts the capture service, then can be closed.
- **ScreenCaptureService** — Foreground service holding the MediaProjection session. Listens for capture triggers via broadcast.
- **ShotTileService** — Quick Settings tile that sends the capture broadcast.
- **CaptureReceiver** — BroadcastReceiver for `adb shell am broadcast -a com.sshot.CAPTURE`.

## Capture & Optimization Pipeline

1. `ImageReader` on `VirtualDisplay` grabs current frame (RGBA buffer)
2. Convert `Image` to `Bitmap`
3. Downscale to 720px width, maintaining aspect ratio (1440x3120 → 720x1560)
4. Encode as WebP lossy, quality 65: `Bitmap.compress(WebP.LOSSY, 65, outputStream)`
5. Query `UsageStatsManager` for foreground app package name
6. Save to `/sdcard/SShot/` as `sshot_<package>_<timestamp>.webp`
7. Toast confirmation

Expected output size: ~50-150KB (down from 3-5MB PNG).

## Triggers

### ADB Broadcast (primary — dev workflow)

```bash
adb shell am broadcast -a com.sshot.CAPTURE -n com.sshot/.CaptureReceiver
adb pull /sdcard/SShot/ ./screenshots/
```

### Quick Settings Tile (secondary — on-device)

- Label: "SShot"
- Tap sends same broadcast; ~400ms delay so notification shade closes before capture
- Tile state reflects service status (active/inactive)

## Service Lifecycle

- **Start:** Launch app → grant consent → service starts → app can be closed
- **Running:** Foreground notification "SShot ready" with Stop action
- **Stop:** Tap Stop in notification

## Permissions

- `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_MEDIA_PROJECTION`
- `PACKAGE_USAGE_STATS` (one-time Settings toggle for foreground app detection)
- `POST_NOTIFICATIONS` (Android 13+)
- Storage via `MediaStore` or app-specific directory (no `MANAGE_EXTERNAL_STORAGE`)

## Share

After saving, optionally fire a share intent with the file URI via `FileProvider`.

## Tech Stack

- Kotlin
- Min SDK 31 (Android 12)
- Target SDK 35 (Android 15)
- No external dependencies — all Android platform APIs
