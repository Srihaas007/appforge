# AppForge

**On-device Android app generation without cloud compilation.**

AppForge is an Android app that enables users to create, compile, and install Android apps entirely on-device using natural language (future feature) or templates. No remote servers, no mandatory accounts, no cloud compilation.

## Status

| Feature | Status |
|---------|--------|
| Java Compilation (ECJ) | ✅ Tested |
| DEX Conversion (D8) | ✅ Tested |
| APK Packaging | ✅ Tested |
| APK Signing (Keystore) | ✅ Tested |
| App Installation | ✅ Tested |
| AI Code Generation | 🚧 Planned |
| Kotlin Support | ⬜ Future |
| Resource Compilation | ⬜ Future |

## Quick Start

### Prerequisites
- Android Studio or Android SDK (API 34)
- JDK 17+

### Setup
```bash
# Download android.jar for ECJ compilation
./scripts/setup-android-jar.sh
```

### Build
```bash
cd android
./gradlew assembleDebug
```

### Install
```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```

### Test on Physical Device
```bash
./scripts/device-validate.sh
```

## How It Works

AppForge bundles a complete compilation toolchain that runs on Android:

1. **ECJ (Eclipse Compiler for Java)** - Compiles Java source to .class files
2. **D8** - Converts .class files to Android DEX format
3. **apksig** - Signs APKs using Android Keystore
4. **PackageInstaller** - User-approved app installation

All compilation happens on-device. Generated apps run independently of AppForge.

## Project Structure

```
android/
├── app/                    # Main AppForge application
│   └── src/main/
│       ├── assets/
│       │   ├── android.jar           # SDK classes for ECJ (26MB)
│       │   └── template_manifest.bin  # Binary manifest template
│       └── java/com/appforge/app/
│           ├── ui/                    # Jetpack Compose UI
│           └── build/                 # Compilation engine
│               ├── EcjJavaCompiler.kt
│               ├── D8DexCompiler.kt
│               ├── SimpleApkPackager.kt
│               └── KeystoreApkSigner.kt
└── compiler/
    └── java-stubs/        # javax.* stubs for ECJ
```

## Documentation

- [Feasibility Report](docs/research/feasibility-report.md) - Technical analysis of on-device compilation
- [Test Results](docs/testing/test-results.md) - End-to-end test evidence
- [Known Limitations](docs/known-limitations.md) - Current constraints and planned fixes

## Security

- **Signing Keys**: Stored in Android Keystore (hardware-backed when available), never exported
- **Installation**: Via PackageInstaller with user approval, no silent installs
- **API Keys**: Stored in EncryptedSharedPreferences (future)
- **Generated Code**: User reviews before compilation

## Requirements

- Android 8.0 (API 26) or higher
- ~100MB storage for toolchain
- No internet required for compilation

## License

MIT License - See [LICENSE](LICENSE) for details.
