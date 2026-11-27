#!/bin/bash
# Downloads android.jar for ECJ compilation classpath
# This file is required for on-device Java compilation

set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
TARGET_DIR="$PROJECT_ROOT/android/app/src/main/assets"
TARGET_FILE="$TARGET_DIR/android.jar"

# Check if ANDROID_HOME is set
if [ -z "$ANDROID_HOME" ]; then
    if [ -d "$HOME/android-sdk" ]; then
        ANDROID_HOME="$HOME/android-sdk"
    elif [ -d "$HOME/Library/Android/sdk" ]; then
        ANDROID_HOME="$HOME/Library/Android/sdk"
    elif [ -d "/usr/local/android-sdk" ]; then
        ANDROID_HOME="/usr/local/android-sdk"
    else
        echo "ERROR: ANDROID_HOME not set and SDK not found in common locations"
        echo "Please set ANDROID_HOME to your Android SDK path"
        exit 1
    fi
fi

SOURCE_FILE="$ANDROID_HOME/platforms/android-34/android.jar"

if [ ! -f "$SOURCE_FILE" ]; then
    echo "ERROR: android.jar not found at: $SOURCE_FILE"
    echo ""
    echo "Please install the Android SDK platform:"
    echo "  sdkmanager 'platforms;android-34'"
    exit 1
fi

mkdir -p "$TARGET_DIR"
echo "Copying android.jar..."
cp "$SOURCE_FILE" "$TARGET_FILE"

SIZE=$(du -h "$TARGET_FILE" | cut -f1)
echo "Done! android.jar copied ($SIZE)"
echo "Location: $TARGET_FILE"
