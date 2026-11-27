#!/bin/bash
# AppForge Device Validation Script
# Tests the full on-device compilation flow on a physical Android device
#
# Prerequisites:
# - ADB installed and in PATH
# - Physical device connected via USB with debugging enabled
# - AppForge APK: either download from CI artifacts or build locally
#
# Usage: 
#   ./scripts/device-validate.sh [device-serial]
#
# Download AppForge APK:
#   1. Go to GitHub Actions > Build and Release workflow
#   2. Download "appforge-debug" artifact
#   3. Extract and install: adb install app-debug.apk

set -e

# Colors for output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(dirname "$SCRIPT_DIR")"
APK_PATH="$PROJECT_ROOT/android/app/build/outputs/apk/debug/app-debug.apk"

DEVICE_SERIAL="${1:-}"
ADB_CMD="adb"

if [ -n "$DEVICE_SERIAL" ]; then
    ADB_CMD="adb -s $DEVICE_SERIAL"
fi

echo "=========================================="
echo "   AppForge Device Validation"
echo "=========================================="
echo ""

# Check prerequisites
echo "Checking prerequisites..."

if ! command -v adb &> /dev/null; then
    echo -e "${RED}ERROR: adb not found in PATH${NC}"
    echo "Install Android SDK Platform Tools:"
    echo "  brew install android-platform-tools  # macOS"
    echo "  apt install adb                       # Linux"
    exit 1
fi

# Check device connection
echo -n "Checking device connection... "
DEVICES=$($ADB_CMD devices 2>/dev/null | grep -v "List" | grep -v "^$" | wc -l)
if [ "$DEVICES" -eq 0 ]; then
    echo -e "${RED}FAILED${NC}"
    echo ""
    echo "No devices connected. To connect your device:"
    echo "  1. Enable Developer Options on your phone"
    echo "  2. Enable USB Debugging"
    echo "  3. Connect via USB and authorize this computer"
    echo ""
    echo "For wireless debugging (Android 11+):"
    echo "  1. Enable Wireless Debugging"
    echo "  2. adb pair <ip>:<pairing-port>"
    echo "  3. adb connect <ip>:<port>"
    exit 1
fi
echo -e "${GREEN}OK${NC}"

# Get device info
echo ""
echo -e "${BLUE}Device Information:${NC}"
echo "-------------------"
DEVICE_MODEL=$($ADB_CMD shell getprop ro.product.model 2>/dev/null | tr -d '\r')
DEVICE_SDK=$($ADB_CMD shell getprop ro.build.version.sdk 2>/dev/null | tr -d '\r')
DEVICE_ABI=$($ADB_CMD shell getprop ro.product.cpu.abi 2>/dev/null | tr -d '\r')
DEVICE_BRAND=$($ADB_CMD shell getprop ro.product.brand 2>/dev/null | tr -d '\r')
DEVICE_ANDROID=$($ADB_CMD shell getprop ro.build.version.release 2>/dev/null | tr -d '\r')

echo "  Model: $DEVICE_MODEL"
echo "  Brand: $DEVICE_BRAND"
echo "  Android: $DEVICE_ANDROID (API $DEVICE_SDK)"
echo "  CPU ABI: $DEVICE_ABI"

if [ "$DEVICE_SDK" -lt 26 ]; then
    echo -e "${RED}ERROR: Device API level $DEVICE_SDK is below minimum (26)${NC}"
    echo "AppForge requires Android 8.0 (API 26) or higher"
    exit 1
fi

# Check if this is ARM64
if [[ "$DEVICE_ABI" == *"arm64"* ]]; then
    echo -e "  ${GREEN}✓ ARM64 device confirmed${NC}"
else
    echo -e "  ${YELLOW}Note: Device is $DEVICE_ABI (not ARM64)${NC}"
fi

# Check if APK exists
echo ""
echo -n "Checking AppForge APK... "
if [ ! -f "$APK_PATH" ]; then
    echo -e "${YELLOW}NOT FOUND locally${NC}"
    echo ""
    echo "AppForge APK not found at: $APK_PATH"
    echo ""
    echo "Options:"
    echo "  1. Download from GitHub Actions:"
    echo "     - Go to: https://github.com/<org>/<repo>/actions"
    echo "     - Find latest 'Build and Release' workflow run"
    echo "     - Download 'appforge-debug' artifact"
    echo "     - Extract and install: adb install app-debug.apk"
    echo ""
    echo "  2. Build locally:"
    echo "     cd $PROJECT_ROOT/android"
    echo "     ./gradlew assembleDebug"
    echo ""
    exit 1
fi
APK_SIZE=$(du -h "$APK_PATH" | cut -f1)
echo -e "${GREEN}OK${NC} ($APK_SIZE)"

# Install AppForge
echo ""
echo -e "${BLUE}Installing AppForge...${NC}"
$ADB_CMD uninstall com.appforge.app 2>/dev/null || true
INSTALL_OUTPUT=$($ADB_CMD install "$APK_PATH" 2>&1)
if echo "$INSTALL_OUTPUT" | grep -q "Success"; then
    echo -e "  ${GREEN}✓ AppForge installed${NC}"
else
    echo -e "  ${RED}✗ Installation failed${NC}"
    echo "$INSTALL_OUTPUT"
    exit 1
fi

# Clear logcat
$ADB_CMD logcat -c

# Launch AppForge
echo ""
echo -e "${BLUE}Launching AppForge...${NC}"
$ADB_CMD shell am start -n com.appforge.app/.MainActivity > /dev/null 2>&1
sleep 3
echo -e "  ${GREEN}✓ AppForge launched${NC}"

echo ""
echo "=========================================="
echo -e "${YELLOW}  MANUAL TESTING REQUIRED${NC}"
echo "=========================================="
echo ""
echo "Please perform these steps on your device:"
echo ""
echo "  1. Tap the + button to create a new project"
echo "  2. Enter a project name (e.g., 'TestApp')"
echo "  3. Tap 'Create Project'"
echo "  4. Tap 'Build' to compile the app"
echo "  5. When complete, tap 'Install'"
echo "  6. Approve the installation in the system dialog"
echo "     (You may need to allow installation from unknown sources)"
echo "  7. Launch the generated app to verify it works"
echo ""
echo "Press ENTER when you have completed these steps..."
echo "(or Ctrl+C to cancel)"
read -r

# Collect logs
echo ""
echo -e "${BLUE}Collecting build logs...${NC}"

BUILD_LOG="/tmp/appforge-device-validate-$(date +%Y%m%d-%H%M%S).log"
$ADB_CMD logcat -d | grep -E "EcjJavaCompiler|D8DexCompiler|SimpleApkPackager|KeystoreApkSigner|OnDeviceBuildEngine|BinaryXmlEncoder" > "$BUILD_LOG" 2>/dev/null || true

# Check for key milestones
echo ""
echo -e "${BLUE}Validation Results:${NC}"
echo "-------------------"

FAILURES=0

check_log() {
    local pattern="$1"
    local description="$2"
    if grep -q "$pattern" "$BUILD_LOG" 2>/dev/null; then
        echo -e "  ${GREEN}✓${NC} $description"
        return 0
    else
        echo -e "  ${RED}✗${NC} $description"
        return 1
    fi
}

check_log "ECJ output:" "ECJ Java compilation" || ((FAILURES++))
check_log "D8 produced.*DEX file" "D8 DEX conversion" || ((FAILURES++))
check_log "APK created:" "APK packaging" || ((FAILURES++))
check_log "APK signed successfully" "APK signing" || ((FAILURES++))

echo ""

# Check if any generated app was installed
echo -n "  Generated app installed: "
GENERATED_PKGS=$($ADB_CMD shell pm list packages 2>/dev/null | grep "com.example" | wc -l)
if [ "$GENERATED_PKGS" -gt 0 ]; then
    GENERATED_PKG=$($ADB_CMD shell pm list packages | grep "com.example" | head -1 | cut -d: -f2 | tr -d '\r')
    echo -e "${GREEN}✓${NC} ($GENERATED_PKG)"
else
    echo -e "${YELLOW}? Manual verification needed${NC}"
    echo "    Check if the app appears in your launcher"
fi

echo ""
echo "Build log saved to: $BUILD_LOG"

# Summary
echo ""
if [ $FAILURES -eq 0 ]; then
    echo -e "${GREEN}=========================================="
    echo "  VALIDATION PASSED"
    echo "==========================================${NC}"
    echo ""
    echo "The on-device compilation pipeline is working!"
    echo ""
    echo "Device tested:"
    echo "  - Model: $DEVICE_MODEL"
    echo "  - Android: $DEVICE_ANDROID (API $DEVICE_SDK)"
    echo "  - CPU: $DEVICE_ABI"
    echo ""
    echo "Please report this result to confirm ARM64 compatibility."
else
    echo -e "${RED}=========================================="
    echo "  VALIDATION INCOMPLETE ($FAILURES check(s) missing)"
    echo "==========================================${NC}"
    echo ""
    echo "Some build stages were not found in the logs."
    echo "This may indicate:"
    echo "  - The build was not attempted"
    echo "  - The build failed early"
    echo "  - Log buffer overflow (try with fewer apps running)"
    echo ""
    echo "Check the build log for details:"
    echo "  cat $BUILD_LOG"
fi
