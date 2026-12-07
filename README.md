# AppForge

[![License: BSL 1.1](https://img.shields.io/badge/license-BSL%201.1-blue)](LICENSE)
[![Platform](https://img.shields.io/badge/platform-Android%208.0%2B-3DDC84)](https://www.android.com/)
[![Kotlin](https://img.shields.io/badge/Kotlin-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org/)

**Build real Android apps on your phone by describing them in plain language.** AppForge compiles, signs and installs them on the device — you confirm each install.

AppForge is a source-available Android app (Kotlin / Jetpack Compose). You sign in with your own ChatGPT account (or an OpenRouter key as a fallback), describe an app, and AppForge asks the model for Java source, checks it, compiles it **on the phone** (ECJ → D8 → packaged and signed APK), and hands it to Android's installer. There is no AppForge server, no cloud compiler, no AppForge account, and no API keys bundled in the app.

**Current version: 0.1.10** (`versionCode` 11) on `main` and tag [`v0.1.10`](https://github.com/Srihaas007/appforge/releases/tag/v0.1.10).

For what works today, what has been tested and what has not, read **[docs/STATUS.md](docs/STATUS.md)**.

## What it does

- Describe an app in plain language and get a real, installable Android APK — compiled, signed and packed on your phone.
- Confirm every install in Android's own installer. AppForge never installs silently.
- Change an existing app, browse version history, and restore an earlier build. Large changes are split into planned steps you can resume or discard.
- Share an app's APK through the Android share sheet, or save it to `Download/AppForge/`.
- Export and restore per-app signing keys in a password-protected backup, so you can keep updating apps after reinstalling AppForge or moving to a new phone.
- Leave the app while it works: generation continues in the background, with notifications and a step-by-step log.

| Feature | Status |
|---------|--------|
| Sign in with ChatGPT (device OAuth, your own plan) | Works; tested live on the emulator |
| OpenRouter (OAuth or API key) | Implemented; **not tested live** |
| Prompt → app → install (user confirms) | Works; tested live |
| Change this app (partial edits, version history, restore) | Works; tested live |
| Big changes split into planned steps, resume / discard | Works; tested live |
| Model choice by complexity, screenshot references | Works |
| Background generation with notifications and a step log | Works |
| Generated-app permissions (allowlist) and extra activities | Works |
| Your own app name and icon | Works |
| Share an app's APK (share sheet, Save to Downloads) | Works in 0.1.10; share sheet tested on the emulator. Sending an APK to a second phone and installing it there has not been verified by us |
| Password-protected signing-key backup and restore | Works in 0.1.10; tested on the emulator (restore simulated by deleting the key file, not a full uninstall) |
| XML layouts / resources (AAPT2) | Not supported |
| Kotlin in generated apps | Not supported |

Srihaas has also reported that 0.1.10 works as expected on a physical phone (generate and install, background generation, Change this app, and the 0.1.9 / 0.1.10 features). Details and remaining gaps are in [docs/STATUS.md](docs/STATUS.md#verified-vs-not-verified).

## Try it

Download the latest APK from **[GitHub Releases](https://github.com/Srihaas007/appforge/releases/latest)** (currently [AppForge 0.1.10](https://github.com/Srihaas007/appforge/releases/tag/v0.1.10)) and install it on an Android 8.0+ (API 26+) phone or emulator. The published 0.1.10 APK is a **debug-signed** build from the same laptop debug key used in development, so it should upgrade over an existing debug install from that key.

You can also [build from source](#build-from-source).

Once installed:

1. Allow AppForge to install apps when Android asks.
2. Connect an AI account (Settings → AI accounts). **Sign in with ChatGPT** is the primary option. OpenRouter (OAuth or a pasted API key) is a fallback and has not been tested in a live "build me an app" run.
3. On Home, describe the app you want and tap Build. You can leave the app; a notification tells you when it is ready.
4. Confirm Android's install prompt. Open your app.
5. To change it, open it in the Apps tab and use **Change this app**. To give it to someone, use **Share this app**.
6. Once you have apps you care about, export a **signing keys backup** (Settings → Signing keys backup). Without it, uninstalling AppForge means those apps can never be updated in place again.

## How it works

```
prompt → ChatGPT / OpenRouter → JSON with Java files → validate → ECJ → D8 → APK packager → per-app signing → PackageInstaller (user confirms)
```

- **ECJ** compiles Java 8 against a bundled `android.jar` (API 34).
- **D8** turns the class files into DEX.
- A built-in **APK packager** writes a binary manifest and a minimal `resources.arsc` for the launcher icon. There is no AAPT2, so XML layouts and a general `R` class are not compiled.
- Each generated app gets its own package (`com.appforge.generated.*`) and its own **signing key**, so later changes install as updates and keep the app's data.
- Installs always go through Android's **PackageInstaller** with your confirmation. No silent installs.

There is no AppForge backend. OAuth tokens and API keys stay on the device in EncryptedSharedPreferences (Android Keystore). Tokens, keys and prompt bodies are never logged.

## Sign-in and AI

- **Sign in with ChatGPT** is the primary path: device OAuth with your own ChatGPT plan. Live prompt-to-app generation has been verified with ChatGPT on the emulator.
- **OpenRouter** is a fallback (loopback OAuth, or a pasted API key under Settings → Advanced). The integration is implemented and the helpers are unit-tested, but **live generation with OpenRouter has not been verified**.
- No API keys or secrets are bundled in the app or this repository. You bring your own account.

The ChatGPT plan we tested cannot generate images. Sprites, pieces and sounds in generated games are drawn or synthesized in code. You can attach screenshots as references and pick your own app icon.

## Build from source

You need **JDK 17** (Android Studio's bundled JBR is fine) and the Android SDK with **platform 34**.

Once: copy `android.jar` (gitignored, about 26 MB) into assets:

```bash
# from the repo root; needs ANDROID_HOME (or a usual SDK path)
./scripts/setup-android-jar.sh
# or copy $ANDROID_HOME/platforms/android-34/android.jar
#    to android/app/src/main/assets/android.jar
```

On Windows, if you are not using Git Bash, copy the same file yourself:

```text
%ANDROID_HOME%\platforms\android-34\android.jar
  →  android\app\src\main\assets\android.jar
```

Then build, unit-test and install (from the repo root):

```bash
# Linux / macOS
./gradlew :android:app:assembleDebug :android:app:testDebugUnitTest
adb install -r android/app/build/outputs/apk/debug/app-debug.apk
```

```bat
REM Windows (PowerShell or cmd), with JDK 17 on JAVA_HOME
gradlew.bat :android:app:assembleDebug :android:app:testDebugUnitTest
adb install -r android\app\build\outputs\apk\debug\app-debug.apk
```

Use `adb install -r` (never uninstall) so your projects, sign-in and **signing keys** are kept. Windows commands, on-device tests and debug deep links are in [docs/STATUS.md](docs/STATUS.md#how-to-build).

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

## Known limitations and roadmap

Generated apps are small Java 8 apps against the Android platform API only:

- No XML layouts or a general `R` class (no AAPT2 yet). UI is built in Java with `UiKit` / `GameKit`.
- No Kotlin in generated apps.
- No AndroidX, Jetpack Compose or third-party libraries in generated apps.
- Permissions come from a fixed allowlist: `INTERNET`, `ACCESS_NETWORK_STATE`, `VIBRATE`, `CAMERA`, `RECORD_AUDIO`. Up to six extra activities; no services, receivers or content providers.
- Size caps: 12 `.java` files (plus AppForge's `UiKit.java`), 64 KB each, 256 KB in total.
- Art and sound are drawn or synthesized in code; importing sprite or sound files is not supported yet.

Also be aware:

- Uninstalling AppForge deletes signing keys unless you exported a backup. Keys created before 0.1.10 cannot be exported.
- A shared APK is installed by the other phone's own installer; that person must allow "Install unknown apps" for the app the file came through.
- Legal documents in the app are still marked as drafts.
- There is no Play Store listing. The [GitHub Release](https://github.com/Srihaas007/appforge/releases/latest) APK is a debug-signed build, not a Play Store or release-keystore package.

Likely next work (not started here): image and sprite import for game art, XML layouts and resources, a live OpenRouter generation test, and an in-app terms re-accept after the Business Source License change.

The full list, with status and plans, is in [docs/known-limitations.md](docs/known-limitations.md) and [docs/STATUS.md](docs/STATUS.md#known-issues-and-gaps).

## Contributing

Forks and pull requests are welcome. See [CONTRIBUTING.md](CONTRIBUTING.md) for build setup, the contribution license grant, and how to open a pull request. In short:

1. Fork the repository and create a branch.
2. Run `./gradlew :android:app:testDebugUnitTest` (and the on-device tests if you touch the build pipeline).
3. Update `docs/STATUS.md` with what changed and how you tested it.
4. Open a pull request. Sign off your commits with `git commit -s` ([Developer Certificate of Origin](https://developercertificate.org/)).

By submitting a contribution you grant Srihaas Gorantla a license to use and relicense it, including under commercial licenses — details are in [CONTRIBUTING.md](CONTRIBUTING.md).

Good first contributions (feel free to open an issue first):

- Fix the "ready" notification that still says "install" when the APK is an update.
- Bump `versionCode` when **Rebuild** is used from the app detail screen.
- Clear the Generation screen's "Installing — confirm the install" state after Android reports the app installed.
- Documentation and typography nits (history rows can truncate long change prompts).
- Help verify OpenRouter live generation, or install a shared APK on a second phone, and record the result in `docs/STATUS.md`.

## Documentation

| Document | Description |
|----------|-------------|
| [Status](docs/STATUS.md) | What works, what was tested, known issues, version history |
| [Generation](docs/generation.md) | The JSON contract between AppForge and the model |
| [Known limitations](docs/known-limitations.md) | What generated apps cannot do yet, and plans |
| [Feasibility report](docs/research/feasibility-report.md) | Background on on-device compilation |
| [Test results](docs/testing/test-results.md) | Older toolchain test evidence (27 Nov 2026) |

## Security

- **Installs**: always through Android's installer with user confirmation; AppForge never installs silently, on this phone or on a phone you share an app with.
- **AI sign-in**: OAuth tokens and API keys in EncryptedSharedPreferences (Android Keystore). Tokens, keys and prompt bodies are never logged.
- **Signing keys**: per-app keys. Since 0.1.10 they are stored encrypted with an Android Keystore key and can be exported to a backup file encrypted with your password (PBKDF2-HMAC-SHA256 + AES-256-GCM). The password is never stored or logged. Keys created before 0.1.10 stay in the Android Keystore and cannot be exported.
- **Generated code**: validated before compiling (allowed imports, paths, size limits, permission allowlist).

## License

AppForge is **source-available** under the [Business Source License 1.1](LICENSE). This is **not** an OSI-approved open-source license.

In plain words:

- You may use, modify, fork and share AppForge for free if the use is not commercial. Personal, educational, research and evaluation use is allowed, including production use that is not for a commercial purpose.
- If you use AppForge to make money (for example in a product or service that is sold, licensed for a fee, funded by advertising or in-app payments, or otherwise used to generate revenue), you need a paid commercial license. Contact Srihaas Gorantla via https://github.com/Srihaas007.
- On 6 December 2030, this version becomes available under the Apache License, Version 2.0.
- Apps you generate with AppForge belong to you and are not covered by this license.

Third-party components keep their own licenses; see [NOTICE](NOTICE). This is not legal advice.
