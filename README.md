# AppForge

**On-device Android app generation without cloud compilation.**

AppForge is an Android app that enables users to create, compile, sign, and install Android apps entirely on-device. No remote servers, no mandatory accounts, no cloud compilation.

## Status

| Feature | Status |
|---------|--------|
| Java Compilation (ECJ) | ✅ Tested |
| DEX Conversion (D8) | ✅ Tested |
| APK Packaging | ✅ Tested |
| Binary Manifest (AXML) | ✅ Tested |
| APK Signing (Keystore) | ✅ Tested |
| In-App Installation | ✅ Tested |
| ChatGPT / OpenRouter sign-in | ✅ Implemented (device OAuth still user-verified) |
| Home AI connection gate | ✅ Implemented |
| Host permission re-read on resume | ✅ Implemented |
| Build / permission notifications | ✅ Implemented |
| XML Resource Compilation (AAPT2) | 🚧 Partial |
| Kotlin Support | ⬜ Future |

Current debug build: **versionCode 6 / versionName 0.1.5**  
UI: Material 3 AppForge theme (`AfColors` / `AfTypography` / `AfSpacing` / `AfShapes`) with dark, light, and system modes — see `docs/design/design-system.md`.  
OAuth: ChatGPT + OpenRouter use `127.0.0.1` loopback, then `appforge://…/callback-done` to return to the foreground before token exchange (Samsung MARs-safe).

## Download / build locally

```bash
# From repo root
./scripts/setup-android-jar.sh   # once — android.jar for ECJ
./gradlew :android:app:assembleDebug
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

## Quick Start

1. **Install AppForge** on your Android device (API 26+)
2. **Connect an AI account** (Settings → AI accounts: ChatGPT or OpenRouter)
3. **Create a project** — tap +, enter a name
4. **Build** — tap Build to compile on-device
5. **Install** — tap Install to install the generated app
6. **Launch** — open your newly created app!

## Requirements

- **Android 8.0+** (API 26)
- **~100MB storage** for toolchain
- **No internet** required for compilation

## How It Works

AppForge bundles a complete compilation toolchain that runs on Android:

```
Java Source → ECJ → .class files → D8 → DEX → APK → Signed APK
```

1. **ECJ (Eclipse Compiler for Java)** - Compiles Java source to .class files
2. **D8** - Converts .class files to Android DEX format
3. **apksig** - Signs APKs using Android Keystore
4. **PackageInstaller** - User-approved app installation

All compilation happens on-device. Generated apps run independently of AppForge.

## Physical Device Testing

To validate on your ARM64 phone:

```bash
./scripts/device-validate.sh
```

This script:
1. Verifies device requirements (API 26+)
2. Installs AppForge
3. Guides you through the test flow
4. Collects and validates build logs

## Project Structure

```
android/
├── app/                    # Main AppForge application
│   └── src/main/
│       ├── assets/
│       │   └── android.jar  # SDK classes for ECJ (26MB)
│       └── java/com/appforge/app/
│           ├── ui/          # Jetpack Compose UI
│           └── build/       # Compilation engine
│               ├── EcjJavaCompiler.kt     # Java → .class
│               ├── D8DexCompiler.kt       # .class → DEX
│               ├── BinaryXmlEncoder.kt    # Manifest AXML
│               ├── SimpleApkPackager.kt   # APK creation
│               └── KeystoreApkSigner.kt   # APK signing
└── compiler/
    └── java-stubs/        # javax.* stubs for ECJ
```

## Documentation

| Document | Description |
|----------|-------------|
| [Feasibility Report](docs/research/feasibility-report.md) | Technical analysis of on-device compilation |
| [Test Results](docs/testing/test-results.md) | End-to-end test evidence |
| [Known Limitations](docs/known-limitations.md) | Current constraints and plans |

## Security

- **Signing Keys**: Stored in Android Keystore (hardware-backed when available)
- **Installation**: Via PackageInstaller with user approval, no silent installs
- **API Keys / OAuth**: EncryptedSharedPreferences + Android Keystore; PKCE verifiers persist across process death
- **Generated Code**: User reviews before compilation

## Known Limitations

| Limitation | Status | Notes |
|------------|--------|-------|
| Java only | Current | Kotlin planned for future |
| No XML layouts | Current | Programmatic UI only; AAPT2 integration planned |
| ARM64 untested | Pending | Emulator tested; run device-validate.sh |

## Contributing

1. Fork the repository
2. Create a feature branch
3. Run tests: `./gradlew test`
4. Submit a pull request

## License

Apache License 2.0 — see [LICENSE](LICENSE) and [NOTICE](NOTICE).
