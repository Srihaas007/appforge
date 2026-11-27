#!/bin/bash
# AppForge Device Validation Script
# Tests the full on-device compilation flow on a physical Android device
#
# Prerequisites:
# - ADB installed and in PATH
# - Physical device connected via USB with debugging enabled
# - AppForge APK built (android/app/build/outputs/apk/debug/app-debug.apk)
#
# Usage: ./scripts/device-validate.sh [device-serial]

set -e

# Colors for output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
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
echo "AppForge Device Validation"
echo "=========================================="
echo ""

# Check prerequisites
echo "Checking prerequisites..."

if ! command -v adb &> /dev/null; then
    echo -e "${RED}ERROR: adb not found in PATH${NC}"
    exit 1
fi

# Check device connection
echo -n "Checking device connection... "
DEVICES=$($ADB_CMD devices 2>/dev/null | grep -v "List" | grep -v "^$" | wc -l)
if [ "$DEVICES" -eq 0 ]; then
    echo -e "${RED}FAILED${NC}"
    echo "No devices connected. Enable USB debugging and connect your device."
    exit 1
fi
echo -e "${GREEN}OK${NC}"

# Get device info
echo ""
echo "Device Information:"
echo "-------------------"
DEVICE_MODEL=$($ADB_CMD shell getprop ro.product.model 2>/dev/null | tr -d '\r')
DEVICE_SDK=$($ADB_CMD shell getprop ro.build.version.sdk 2>/dev/null | tr -d '\r')
DEVICE_ABI=$($ADB_CMD shell getprop ro.product.cpu.abi 2>/dev/null | tr -d '\r')
DEVICE_BRAND=$($ADB_CMD shell getprop ro.product.brand 2>/dev/null | tr -d '\r')

echo "  Model: $DEVICE_MODEL"
echo "  Brand: $DEVICE_BRAND"
echo "  API Level: $DEVICE_SDK"
echo "  CPU ABI: $DEVICE_ABI"

if [ "$DEVICE_SDK" -lt 26 ]; then
    echo -e "${RED}ERROR: Device API level $DEVICE_SDK is below minimum (26)${NC}"
    exit 1
fi

# Check if APK exists
echo ""
echo -n "Checking AppForge APK... "
if [ ! -f "$APK_PATH" ]; then
    echo -e "${RED}FAILED${NC}"
    echo "APK not found at: $APK_PATH"
    echo "Build the app first: cd android && ./gradlew assembleDebug"
    exit 1
fi
APK_SIZE=$(du -h "$APK_PATH" | cut -f1)
echo -e "${GREEN}OK${NC} ($APK_SIZE)"

# Uninstall previous versions
echo ""
echo -n "Uninstalling previous AppForge... "
$ADB_CMD uninstall com.appforge.app 2>/dev/null || true
echo -e "${GREEN}OK${NC}"

# Install AppForge
echo -n "Installing AppForge... "
INSTALL_OUTPUT=$($ADB_CMD install "$APK_PATH" 2>&1)
if echo "$INSTALL_OUTPUT" | grep -q "Success"; then
    echo -e "${GREEN}OK${NC}"
else
    echo -e "${RED}FAILED${NC}"
    echo "$INSTALL_OUTPUT"
    exit 1
fi

# Launch AppForge
echo ""
echo "Starting AppForge validation..."
echo "---------------------------------"

# Clear logcat
$ADB_CMD logcat -c

# Launch app
echo -n "Launching AppForge... "
$ADB_CMD shell am start -n com.appforge.app/.MainActivity > /dev/null 2>&1
sleep 3
echo -e "${GREEN}OK${NC}"

echo ""
echo -e "${YELLOW}MANUAL STEPS REQUIRED:${NC}"
echo ""
echo "1. On your device, tap the + button to create a new project"
echo "2. Enter a project name (e.g., 'TestApp')"
echo "3. Tap 'Create Project'"
echo "4. Tap 'Build' to compile the app"
echo "5. When prompted, tap 'Install' to install the generated app"
echo "6. Approve the installation in the system dialog"
echo "7. Launch the generated app to verify it works"
echo ""
echo "Press ENTER when you have completed these steps (or Ctrl+C to cancel)..."
read -r

# Collect logs
echo ""
echo "Collecting build logs..."
echo "------------------------"

BUILD_LOG="/tmp/appforge-device-validate.log"
$ADB_CMD logcat -d | grep -E "EcjJavaCompiler|D8DexCompiler|SimpleApkPackager|KeystoreApkSigner|OnDeviceBuildEngine" > "$BUILD_LOG"

# Check for key milestones
echo ""
echo "Validation Results:"
echo "-------------------"

check_log() {
    local pattern="$1"
    local description="$2"
    if grep -q "$pattern" "$BUILD_LOG" 2>/dev/null; then
        echo -e "  $description: ${GREEN}PASS${NC}"
        return 0
    else
        echo -e "  $description: ${RED}FAIL${NC}"
        return 1
    fi
}

FAILURES=0

check_log "ECJ output:" "ECJ Java compilation" || ((FAILURES++))
check_log "D8 produced.*DEX file" "D8 DEX conversion" || ((FAILURES++))
check_log "APK created:" "APK packaging" || ((FAILURES++))
check_log "APK signed successfully" "APK signing" || ((FAILURES++))

echo ""

# Check if generated app was installed
echo -n "  Generated app installed: "
if $ADB_CMD shell pm list packages | grep -q "com.example"; then
    GENERATED_PKG=$($ADB_CMD shell pm list packages | grep "com.example" | head -1 | cut -d: -f2 | tr -d '\r')
    echo -e "${GREEN}PASS${NC} ($GENERATED_PKG)"
else
    echo -e "${YELLOW}MANUAL CHECK NEEDED${NC}"
    echo "    Could not auto-detect generated app package."
    echo "    Check if app appears in your device's app drawer."
fi

echo ""
echo "Build log saved to: $BUILD_LOG"

if [ $FAILURES -eq 0 ]; then
    echo ""
    echo -e "${GREEN}=========================================="
    echo "VALIDATION PASSED"
    echo "==========================================${NC}"
    echo ""
    echo "The on-device compilation pipeline is working on this device."
    echo ""
    echo "Device tested:"
    echo "  - Model: $DEVICE_MODEL"
    echo "  - ABI: $DEVICE_ABI"
    echo "  - API: $DEVICE_SDK"
else
    echo ""
    echo -e "${RED}=========================================="
    echo "VALIDATION FAILED ($FAILURES failures)"
    echo "==========================================${NC}"
    echo ""
    echo "Check the build log for details:"
    echo "  cat $BUILD_LOG"
    exit 1
fi
