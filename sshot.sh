#!/bin/bash
# Take an optimized screenshot via ADB matching the app's output:
# - 720px width, WebP lossy quality 65
# - Filename includes foreground app package name
# Saves to ./screenshots/ on this machine

set -e

DIR="$(cd "$(dirname "$0")" && pwd)/screenshots"
mkdir -p "$DIR"

# Get foreground app package name from recent tasks
PKG=$(adb shell dumpsys activity recents | grep 'Recent #0' | sed 's/.*A=[0-9]*:\([^ }]*\).*/\1/')
[ -z "$PKG" ] && PKG="unknown"

TIMESTAMP=$(date +%Y-%m-%d_%H-%M-%S)
FILENAME="sshot_${PKG}_${TIMESTAMP}.webp"
REMOTE="/sdcard/sshot_tmp.png"
TMP="/tmp/sshot_raw.png"
RESIZED="/tmp/sshot_resized.png"

# Capture screenshot on device, then pull (avoids pipe encoding issues)
adb shell screencap -p "$REMOTE"
adb pull "$REMOTE" "$TMP" >/dev/null 2>&1
adb shell rm "$REMOTE"

# Resize to 720px width (maintains aspect ratio)
sips --resampleWidth 720 "$TMP" --out "$RESIZED" >/dev/null 2>&1

# Convert to WebP lossy quality 65
cwebp -q 65 "$RESIZED" -o "$DIR/$FILENAME" >/dev/null 2>&1

SIZE=$(stat -f%z "$DIR/$FILENAME")
echo "$DIR/$FILENAME (${SIZE} bytes)"

rm -f "$TMP" "$RESIZED"
