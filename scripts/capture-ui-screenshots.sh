#!/usr/bin/env bash
# Capture emulator screenshots of the new AppForge screens.
# Requires a booted emulator/device with AppForge installed.
set -euo pipefail

OUT_DIR="${1:-docs/testing/evidence}"
PKG="com.appforge.app"
ADB="${ADB:-adb}"

mkdir -p "$OUT_DIR"

echo "Installing debug APK..."
$ADB install -r android/app/build/outputs/apk/debug/app-debug.apk

# Clear app data so onboarding appears
$ADB shell pm clear "$PKG" >/dev/null

capture() {
  local name="$1"
  sleep 1
  $ADB exec-out screencap -p > "$OUT_DIR/$name.png"
  echo "Wrote $OUT_DIR/$name.png"
}

echo "Launching AppForge (onboarding)..."
$ADB shell am start -n "$PKG/.MainActivity"
sleep 2
capture "01-onboarding-welcome"

# Tap Get started (approximate center-bottom); adjust if needed via uiautomator
$ADB shell input tap 540 1600
sleep 1
capture "02-onboarding-profile"

$ADB shell input tap 540 1700
sleep 1
capture "03-onboarding-legal"

# Complete onboarding via prefs (for remaining screens)
$ADB shell am force-stop "$PKG"
$ADB shell "run-as $PKG sh -c 'mkdir -p shared_prefs; cat > shared_prefs/local_profile.xml <<EOF
<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?>
<map>
  <boolean name=\"onboarding_complete\" value=\"true\" />
  <string name=\"display_name\">Ada</string>
</map>
EOF'"
$ADB shell "run-as $PKG sh -c 'cat > shared_prefs/user_consent.xml <<EOF
<?xml version=\"1.0\" encoding=\"utf-8\" standalone=\"yes\" ?>
<map>
  <boolean name=\"privacy_accepted\" value=\"true\" />
  <string name=\"privacy_version\">1.0</string>
  <boolean name=\"terms_accepted\" value=\"true\" />
  <string name=\"terms_version\">1.0</string>
  <boolean name=\"age_verified\" value=\"true\" />
</map>
EOF'"

$ADB shell am start -n "$PKG/.MainActivity"
sleep 2
capture "04-home-projects"

$ADB shell input tap 800 2200
sleep 1
capture "05-settings"

echo "Done. Review PNGs under $OUT_DIR"
