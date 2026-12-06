# AppForge

**Build small Android apps on your phone by describing them in plain English.**

AppForge is an Android app (Kotlin / Jetpack Compose). You sign in with your own ChatGPT account (or OpenRouter as a fallback), describe an app, and AppForge asks the model for Java source, checks it, compiles it **on the phone** (ECJ -> D8 -> packaged and signed APK), and hands it to Android's installer, which always asks you to confirm. There is no AppForge server, no cloud compiler and no AppForge account.

**Current version: 0.1.10 (`versionCode` 11)** on branch `feat/v0.1.10`; `main` / tag `v0.1.9` is 0.1.9.
For what works today, what has been tested and what hasn't, read **[docs/STATUS.md](docs/STATUS.md)**.

## What it does

| Feature | Status |
|---------|--------|
| Sign in with ChatGPT (device OAuth, your own plan) | Works; tested live on the emulator |
| OpenRouter (OAuth or API key) | Implemented; not tested live |
| Prompt -> app -> install (user confirms) | Works; tested live |
| Change this app (partial edits, version history, restore) | Works; tested live |
| Big changes split into planned steps, resume / discard | Works; tested live (chess acceptance prompt) |
| Model choice by complexity, screenshot references | Works |
| Background generation with notifications and a step log | Works |
| Generated-app permissions (allowlist) and extra activities | Works |
| Your own app name and icon | Works |
| Share an app's APK (share sheet, Save to Downloads) | New in 0.1.10; tested on the emulator |
| Password-protected signing-key backup and restore | New in 0.1.10; tested on the emulator |
| XML layouts / resources (AAPT2) | Not supported |
| Kotlin in generated apps | Not supported |

## Build locally

Needs JDK 17 (Android Studio's bundled JBR is fine) and the Android SDK with platform 34.

```bash
# once: copy android.jar (gitignored, ~26 MB) into assets
./scripts/setup-android-jar.sh        # or copy $ANDROID_HOME/platforms/android-34/android.jar
                                      #  to android/app/src/main/assets/android.jar
./gradlew :android:app:assembleDebug :android:app:testDebugUnitTest
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

Use `adb install -r` (never uninstall) so your projects, sign-in and **signing keys** are kept. See [docs/STATUS.md](docs/STATUS.md#how-to-build) for Windows commands and on-device tests.

## Quick start

1. Install AppForge on an Android 8.0+ (API 26+) phone and allow it to install apps when Android asks.
2. Connect an AI account (Settings -> AI accounts): ChatGPT, or OpenRouter.
3. On Home, describe the app you want and tap Build. You can leave the app; a notification tells you when it's ready.
4. Confirm Android's install prompt. Open your app.
5. To change it, open it in the Apps tab and use **Change this app**. To give it to someone, use **Share this app**.
6. Once you have apps you care about, export a **signing keys backup** (Settings -> Signing keys backup). Without it, uninstalling AppForge means those apps can never be updated again.

## How it works

```
prompt -> ChatGPT / OpenRouter -> JSON with Java files -> validate -> ECJ -> D8 -> package -> sign -> Android installer
```

- **ECJ** compiles Java 8 against a bundled `android.jar`; **D8** makes DEX; AppForge writes a binary manifest and a minimal `resources.arsc` for the icon; **apksig** signs (v1-v3).
- Each generated app has its own package (`com.appforge.generated.*`) and its own signing key, so changes install as updates and keep the app's data.
- Installs always go through Android's installer with your confirmation. No silent installs.

## Project structure

```
android/app/src/main/java/com/appforge/app/
  ai/          providers (ChatGPT, OpenRouter), generation contract, prompts, model choice
  build/       ECJ, D8, packager, manifest / arsc encoders, icon renderer, APK signer
  keys/        signing keys, encrypted key store, password-protected backup format
  share/       APK sharing and Save to Downloads
  generation/  foreground service for background runs
  ui/          Compose screens
android/compiler/java-stubs/   javax.* stubs ECJ needs on Android
docs/                          status, generation contract, limitations, legal drafts
```

## Documentation

| Document | Description |
|----------|-------------|
| [Status](docs/STATUS.md) | What works, what was tested, known issues, version history |
| [Generation](docs/generation.md) | The JSON contract between AppForge and the model |
| [Known limitations](docs/known-limitations.md) | What generated apps can't do yet, and plans |
| [Feasibility report](docs/research/feasibility-report.md) | Background on on-device compilation |
| [Test results](docs/testing/test-results.md) | Older toolchain test evidence (27 Nov 2026) |

## Security

- **Installs**: always through Android's installer with user confirmation; AppForge never installs silently, on this phone or on a phone you share an app with.
- **AI sign-in**: OAuth tokens and API keys in EncryptedSharedPreferences (Android Keystore). Tokens, keys and prompt bodies are never logged.
- **Signing keys**: per-app keys. Since 0.1.10 they are stored encrypted with an Android Keystore key and can be exported to a backup file encrypted with your password (PBKDF2-HMAC-SHA256 + AES-256-GCM). The password is never stored or logged. Keys created before 0.1.10 stay in the Android Keystore and can't be exported.
- **Generated code**: validated before compiling (allowed imports, paths, size limits, permission allowlist).

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for build setup, the contribution
license grant, and how to open a pull request. In short:

1. Fork the repository and create a branch.
2. Run `./gradlew :android:app:testDebugUnitTest` (and the on-device tests if you touch the build pipeline).
3. Update `docs/STATUS.md` with what changed and how you tested it.
4. Open a pull request. Sign off your commits with `git commit -s`.

## License

AppForge is licensed under the [Business Source License 1.1](LICENSE). In plain words:

- You may use, modify and share AppForge for free if the use is not commercial. Personal, educational, research and evaluation use is allowed, including production use that is not for a commercial purpose.
- If you use AppForge to make money (for example in a product or service that is sold, licensed for a fee, funded by advertising or in-app payments, or otherwise used to generate revenue), you need a paid commercial license. Contact Srihaas Gorantla via https://github.com/Srihaas007.
- On 6 December 2030, this version becomes available under the Apache License, Version 2.0.
- Apps you generate with AppForge belong to you and are not covered by this license.

Third-party components keep their own licenses; see [NOTICE](NOTICE).
