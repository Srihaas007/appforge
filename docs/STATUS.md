# AppForge status

**As of 28 November 2026 (Europe/London), `main` / tag `v0.1.7` at commit `ba68ffd`.**  
Repo: [https://github.com/Srihaas007/appforge](https://github.com/Srihaas007/appforge)

This is a snapshot of what the app actually does today, written for Srihaas and anyone joining the project. It is grounded in the code at that commit and in the tests we ran. Where something is only partially true, or we have not checked it, that is called out.

---

## What AppForge is

AppForge is an Android app that turns a short English prompt into a small, installable Android app **on the phone itself**. You sign in with your own ChatGPT or OpenRouter account; AppForge asks the model for Java source, checks it, compiles it on-device (Eclipse ECJ → D8 → a packed, signed APK), and hands the APK to Android’s system installer, which always asks you to confirm. There is no AppForge cloud compiler and no AppForge account. Generated apps are ordinary APKs with their own package name and signing key, and they keep running if you uninstall AppForge (you just cannot update them in place after that — see [Known issues](#known-issues-and-gaps)).

---

## What works today

### Host app (AppForge itself)

- **Onboarding, profile, consent.** First launch walks through a welcome, an optional display name, and required tick-boxes for Terms, Privacy Policy, and “I am 18 or over”. Consents are stored with timestamps (`ConsentManager`). Settings → Local profile can change the name and turn on an optional **app lock** (biometric or device credential). We have not re-tested the lock in the recent live runs.
- **Legal screens.** Settings → Legal shows Terms of Use, Privacy Policy, and Acceptable Use. The in-app label and the documents themselves still say they are **drafts**, not legally reviewed.
- **AppForge permissions.** Settings → AppForge permissions explains why the host asks for install, notifications, and so on, and re-reads the live grant state (including when you return to the app).
- **Theme.** Settings → Appearance: system, light, or dark. The UI is a custom Material 3 look (rounded cards, typography, spacing) from the Lovable redesign.

### AI accounts

- **Sign in with ChatGPT** (Settings or Accounts tab). Device OAuth with a `127.0.0.1` loopback server, then an `appforge://chatgpt/callback` return into the app before the token is exchanged. Tokens live in encrypted prefs; they are not logged. Inference uses the user’s ChatGPT plan via `GET /v1/models` then streaming `POST /v1/responses`.
- **OpenRouter** can be connected the same way (loopback OAuth) or by pasting an API key under “Advanced: API keys”. Generation then uses `POST https://openrouter.ai/api/v1/chat/completions`.
- Home will not start a generation until one of those accounts is connected. A 401 is surfaced as “sign in again”; network failures offer Retry. **Live generation has been verified with ChatGPT on the emulator, not with OpenRouter** (see [Verified vs not verified](#verified-vs-not-verified)).

### Prompt to a new app

From Home, you describe an app (there are suggestion chips) and tap Build.

1. The connected model is given a strict system prompt and must reply with one JSON object: an app name, an optional icon spec, and a list of `.java` files.
2. AppForge parses and validates the reply, derives a package `com.appforge.generated.<slug>`, rewrites the `package` line, and writes the files plus its own `UiKit.java`.
3. The on-device toolchain compiles, packs, and signs an APK.
4. Android’s installer asks you to confirm. There is no silent install.

If validation or the compile fails, the Generation screen shows the errors. **Fix with AI** sends the errors and the current files back to the model. You get the first attempt plus up to two fixes (**3 model calls** in total per run).

### Background generation, notifications, and the log

Generation does not die if you leave the screen or press Home. A process-wide `GenerationRunner` owns the pipeline, and a `dataSync` **foreground service** (`GenerationService`) keeps the process and its network up, with an ongoing notification of the current stage and attempt, and a short-lived wake lock. When the APK is ready in the background you get **“Ready to install — tap”** (the system installer still asks you to confirm). Failures post a notification too. Android 13+ is asked for notification permission when a run starts.

Settings → **Generation log** shows a step-by-step, timed log (`AppForge-Gen` in logcat as well), with Copy and Clear. Tokens, keys, and prompt/reply bodies are not logged — only lengths — and every line is redacted.

Timeouts: 30 s connect; 30 s read for the model list and token refresh; 120 s of silence while streaming; **6 minutes** cap per model call. The chosen ChatGPT model slug is cached for 6 hours so most runs skip the large model catalog.

### Change this app, history, and restore

On a generated app’s detail screen (Apps tab → the app) there is a **Change this app** box. The change request goes to the model together with the original prompt, earlier changes (up to 10), the current icon, and the current source (except `UiKit.java`, which AppForge always supplies). The model must return the **full** updated file set, not a diff.

The rebuild uses the **same package name** and the **same per-project signing key** (`appforge_<projectId>` in the Android Keystore), and bumps `versionCode` (version name `1.<n-1>`). Android then treats it as an **update**, and the generated app’s data is kept.

Each successful build is recorded in a version history (prompt, time, kind, icon, and a snapshot of the model-written files; the newest 20 snapshots are kept). **Restore** on an older version rebuilds that code as a *new*, higher version — it does not rewrite history. Apps made before 0.1.7 get their current code recorded as version 1 the first time they are changed.

### Design of generated apps, and their icons

Every generated app includes a **UiKit** helper (AppForge writes `UiKit.java`; the model is told not to). It gives an edge-to-edge layout (transparent system bars, insets as padding, keyboard-aware), a light/dark palette with a saved toggle, a full-screen scaffold (header, scrolling content, optional bottom bar), rounded cards, typography, 56 dp ripple buttons, inputs, chips, switches, list rows, stats, and empty states. The system prompt tells the model to fill the screen, use the palette, and keep touch targets at least 48 dp. The generated manifest uses `Theme.Material.Light.NoActionBar`.

The model also returns a simple **icon spec** (background colours, a glyph or letter, foreground colour). AppForge draws PNG layers on the device and packs them as an adaptive icon (`resources.arsc` + `mipmap-anydpi-v26/ic_launcher.xml`) plus legacy density icons. The icon shows in the launcher. An update keeps it unless the model sends a new one.

### On-device toolchain

- **ECJ** compiles Java 8 against a bundled `android.jar` (API 34). A small `lambda-stubs.jar` is on the compile classpath only, so lambdas and method references compile; D8 desugars them, and the stub is not shipped in the generated APK.
- **D8** turns `.class` files into DEX.
- **SimpleApkPackager** + **BinaryXmlEncoder** write a binary manifest (and, since 0.1.7, a minimal `resources.arsc` for the icon). There is no AAPT2, so XML layouts and a general `R` class are not compiled.
- **KeystoreApkSigner** (apksig, v1–v3) signs with the project’s Android Keystore key.
- **PackageInstaller** / an install intent via FileProvider always requires the user to confirm.

You can also **Rebuild** an existing project from its detail screen without calling the model (same sources, same key).

---

## How it works

### Architecture (short)

The host app is Kotlin / Jetpack Compose. Generated apps are plain Java 8 against `android.jar` only — no AndroidX, no Compose, no third-party libraries.

| Area | Main types |
| --- | --- |
| UI and navigation | `AppNavigation`, Home / Apps / Accounts / Settings screens, `GenerationScreen`, `AppDetailScreen` |
| Pipeline owner | `GenerationRunner` (process-wide, not a ViewModel) |
| AI | `CodeGenModel`; `ChatGptProvider`, `OpenRouterProvider`; prompts in `GenerationPrompts` |
| Contract | `GenerationContract` (parse / validate), `SafeSourceWriter`, `IconSpec`, `UiKitTemplate` |
| Projects | `ProjectManager`, `ProjectHistory` |
| Build | `OnDeviceBuildEngine` → `EcjJavaCompiler`, `D8DexCompiler`, `SimpleApkPackager`, `ArscEncoder`, `IconRenderer`, `KeystoreApkSigner` |
| Background | `GenerationService`, `BuildNotifier`, `GenLog` |

### Pipeline

```mermaid
flowchart TD
  A[Home or Change this app] --> B{AI account connected?}
  B -->|no| C[AI accounts screen]
  B -->|yes| D[GenerationRunner.start / startChange]
  D --> E[GenerationService: notification + wake lock]
  E --> F[ChatGPT /v1/responses or OpenRouter chat/completions]
  F --> G[GenerationContract.parse + validate]
  G -->|invalid| H{attempts left?}
  H -->|yes: Fix with AI| F
  H -->|no| I[Failed + notification]
  G -->|ok| J[SafeSourceWriter + UiKit.java + icon PNGs]
  J --> K[ECJ then D8 then package then sign]
  K -->|compile error| H
  K -->|ok| L[Record version history]
  L --> M{App in foreground?}
  M -->|yes| N[Open system installer]
  M -->|no| O[Ready to install notification]
  O --> N
  N --> P[User confirms in Android]
```

---

## Limits of generated apps

These are enforced by the validator and by what the packager actually puts in the APK:

- **Java 8 only.** No Kotlin. Lambdas are allowed (with the stub described above).
- **Classpath is `android.jar` only:** `android.*`, `java.*`, `javax.*`, `org.json.*` (plus `org.w3c.dom.*` / `org.xml.sax.*` in the allow-list). No AndroidX, no Jetpack Compose, no Material Components, no other libraries.
- **No XML resources and no `R` class**, except the launcher icon AppForge packs itself. The UI must be built in Java. `android.R.*` is allowed.
- **One activity:** `public class MainActivity extends android.app.Activity`. Other activities, services, receivers, or providers would not be in the manifest.
- **No permissions** in the generated manifest. No network, camera, location, contacts, storage, or notifications in the generated app. Persist with `SharedPreferences` or files in `getFilesDir()`.
- **Size caps:** at most **8** `.java` files (plus AppForge’s `UiKit.java`), **64 KB** each, **192 KB** total; app name at most 30 characters.
- **minSdk 26**, target 34. Newer APIs must be guarded with `Build.VERSION.SDK_INT`.
- **No R8 / shrinking.** Generated APKs are a little larger and are not obfuscated.
- Package names are always under `com.appforge.generated.*`.

`docs/known-limitations.md` is older than this and is **partly stale** — for example it says generated apps can use Jetpack Compose, and that `resources.arsc` is unsupported. Prefer this file and `docs/generation.md` for current behaviour.

---

## Verified vs not verified

### Verified (code + tests we actually ran)

**Unit tests (host, JVM), at 0.1.7:** `./gradlew :android:app:testDebugUnitTest` — **139 tests, 0 failures**. That includes the contract, prompts, path safety, log redaction, the lambda stub, icon / `resources.arsc` / manifest encoding, version-history bumps, and compiling UiKit with ECJ against `android.jar`.

**On-device instrumentation, emulator-5554, at 0.1.7:** `am instrument` for `GenerationOnDeviceTest` — **5 / 5 passed** (canned tip-calculator sample; a broken sample that fails with a readable compiler error; a lambda app; a UiKit app that rebuilds as an update with the **same package and signing certificate** and a rising `versionCode`, with the adaptive icon readable from the APK; icon PNGs at every density). Sign-in on the emulator was preserved (`adb install -r`, no uninstall).

**Live ChatGPT on emulator-5554:**

| Version | What we ran | Result |
| --- | --- | --- |
| 0.1.5 | Prompt-to-app on the emulator | Worked far enough to expose the lambda compile failure (`LambdaMetafactory`), which 0.1.6 fixed. |
| 0.1.6 | Generation plus Home mid-run | Foreground service and “Ready to install” notification worked; build completed in the background. |
| 0.1.7 | New app: “a habit tracker with daily check-offs and streaks” | The model named it **Daymark** (`com.appforge.generated.daymark`), green ✓ icon, modern full-screen UI with dark-mode toggle. Generation was sent to the background. Model reply ~20 k characters in **~115 s**; on-device build ~4 s. Install confirmed in the system dialog. A habit could be added, checked off, and survived dark-mode toggle. |
| 0.1.7 | **Change this app:** purple accent, matching icon, stats card | Android showed **“Do you want to update this app?”** Same package, same signing cert, `versionCode` 1 → 2, **first-install time unchanged**. The habit, the check-off, the 1-day streak, and dark mode were still there. Model call ~111 s. |
| 0.1.7 | **Restore** of v1 | Built as v3 in ~4 s, key reused, installed as an update. UI and icon went back to green; data kept. After the minSdk fix in the same release, the installed app reports `minSdk=26`. |

In that 0.1.7 live run the cached ChatGPT model slug was `gpt-6.2-sol` (whatever `/v1/models` had listed as visible). That slug can change; it is not hard-coded.

The debug host APK for 0.1.7 is about **51 MB** (it bundles `android.jar`, ~26 MB).

### Not verified, or only partly checked

- **Srihaas’s physical phone, 0.1.6 and 0.1.7:** we did not run a full generate → install (or a Change this app) on the phone after the background-service work. Earlier on the phone, leaving the app during a ChatGPT call could drop the connection — that is why 0.1.6 added the foreground service. Until that is re-run on the phone, treat phone behaviour as unconfirmed.
- **OpenRouter live generation** (OAuth or a pasted key): implemented, unit-tested around URL/OAuth helpers, **not** exercised as a live “build me an app” run in the 0.1.5–0.1.7 sessions we recorded.
- **Real 401 and timeout** while talking to the provider: the UI and logging handle them, but we did not stage a live 401 or a forced 6-minute timeout.
- **Landscape**, foldables, and IME / keyboard behaviour on a physical device.
- **App lock** (biometric) in recent live runs.
- **Release / non-debuggable** builds of AppForge (the canned `appforge://debug/sample-generate` hook is debug-only by design).
- **Emoji icons** on launchers other than the emulator we used.
- **Cursor Origin** (`srihaas-gorantla/appforge`): not updated; GitHub is the copy that is current.

Older toolchain notes in `docs/testing/test-results.md` (27 November 2026) cover pre-generation install/update tests of template APKs. They are not a substitute for the 0.1.5–0.1.7 figures above.

---

## Known issues and gaps

- **Uninstalling AppForge deletes the per-project signing keys.** After that, a previously installed generated app cannot be updated in place (Android will reject a different signature). Updating AppForge with `adb install -r` (or a store-style update) keeps the keys.
- The “ready” notification still says **install** even when the APK is an **update**. The system installer dialog itself is correct (“Do you want to update this app?”).
- **Rebuild** from the detail screen does not bump `versionCode`; only Change this app and Restore do. If that version is already installed, Android may treat the rebuild as a no-op or refuse it depending on the existing version.
- Each ChatGPT call in the live 0.1.7 run took on the order of **110 seconds**. That is a model/network cost, not the on-device compile (a few seconds).
- **`README.md` is stale:** it still says “Current debug build: versionCode 6 / versionName 0.1.5”, and it points at `docs/design/design-system.md`, which is not in the repo.
- **`docs/known-limitations.md` is stale** (see [Limits](#limits-of-generated-apps)).
- **Permission review on a generated app’s detail screen is a stub.** It always reviews a hard-coded sample manifest (Internet + Camera), not the app’s real manifest — which, today, declares **no** permissions. The same placeholder is used by the debug deep link `appforge://debug/permissions`.
- An **old demo / build-progress screen** is still reachable in debug builds: `appforge://debug/build` shows canned progress text; `appforge://debug/app` can create a “Demo Notes” template project. `BuildProgressScreen` is also used for a real Rebuild. Easy to confuse with the Generation screen.
- Generated-app **minSdk was wrong (reported as 1)** until a manifest-attribute fix in 0.1.7. Apps built with 0.1.7 after that fix report 26. Anything installed from an earlier 0.1.7 build may still show minSdk 1 until it is rebuilt.
- History rows can **truncate long change prompts**. A small typography nit showed up in the live Daymark update (a stats label that just said “day”).
- Host APK size is dominated by `android.jar`. There is no on-demand download of the jar yet.
- Legal documents are still marked **draft**.
- GitHub is up to date at `ba68ffd`; **Cursor Origin is not synced**.

---

## Version history

There is **no `v0.1.3` tag** (and no `0.1.3` `versionName`) in this GitHub repo. The last release-like point on `main` before 0.1.4 was still labelled **0.1.0** (`versionCode` 1) at `dfa47dc`. The numbered 0.1.4–0.1.7 line starts there.

| Version | Tag / commit | Host `versionCode` | What landed |
| --- | --- | ---: | --- |
| 0.1.0 | `dfa47dc` (older `main`, not a tag) | 1 | On-device toolchain (ECJ, D8, packager, Keystore signing, PackageInstaller), legal / profile / permission screens, early AI-provider scaffolding, UI screen tests. |
| 0.1.4 | [`v0.1.4`](https://github.com/Srihaas007/appforge/releases/tag/v0.1.4) (`c765651`; Origin sync is `c00f3b7`) | 5 | ChatGPT and OpenRouter device OAuth, Lovable-style Material 3 UI, A-monogram launcher icon. |
| 0.1.5 | [`v0.1.5`](https://github.com/Srihaas007/appforge/releases/tag/v0.1.5) (`fdcc313`) | 6 | Prompt-to-app loop, JSON contract and validation, Fix with AI, generation screen. |
| 0.1.6 | [`v0.1.6`](https://github.com/Srihaas007/appforge/releases/tag/v0.1.6) (`391cb8b`) | 7 | Background generation (foreground service + runner), step logging, timeouts, model cache, lambda stub. |
| 0.1.7 | [`v0.1.7`](https://github.com/Srihaas007/appforge/releases/tag/v0.1.7) (`ba68ffd`, current `main`) | 8 | Change this app, version history and restore, UiKit, generated adaptive icons, minSdk attribute fix, list-row trailing fix. |

Tags and `main` live at **[https://github.com/Srihaas007/appforge](https://github.com/Srihaas007/appforge)**. Compare 0.1.0 → 0.1.7: [dfa47dc…ba68ffd](https://github.com/Srihaas007/appforge/compare/dfa47dc...ba68ffd).

---

## How to build

**Requirements**

- **JDK 17** (the host is compiled with `sourceCompatibility` / `jvmTarget` 17). On the laptop we used Android Studio’s bundled JBR, for example `JAVA_HOME=C:\Program Files\Android\Android Studio\jbr`.
- Android SDK with **platform 34** (for `android.jar` and for building the host).
- A device or emulator on **API 26+**. The recent live work used `emulator-5554`.

**Once: put `android.jar` in assets** (it is gitignored, ~26 MB). The repo script is Bash:

```bash
# from the repo root; needs ANDROID_HOME (or a usual SDK path)
./scripts/setup-android-jar.sh
```

That copies `$ANDROID_HOME/platforms/android-34/android.jar` to `android/app/src/main/assets/android.jar`. On Windows, if you are not using Git Bash, copy the same file yourself:

```text
%ANDROID_HOME%\platforms\android-34\android.jar
  →  android\app\src\main\assets\android.jar
```

**Build, unit-test, and install** (from the repo root):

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

Use `adb install -r` so an existing install (and a ChatGPT sign-in) is kept. To run the on-device generation tests without wiping the app:

```bash
./gradlew :android:app:assembleDebugAndroidTest
adb install -r android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w -e class com.appforge.app.ai.generation.GenerationOnDeviceTest \
  com.appforge.app.test/androidx.test.runner.AndroidJUnitRunner
```

If more than one device is plugged in (for example a phone on wireless debugging), pass `-s emulator-5554` to every `adb` command and do not target the phone unless you mean to.

Debug-only, no AI:  
`adb shell am start -a android.intent.action.VIEW -d "appforge://debug/sample-generate"`  
runs the real pipeline from canned assets. Add `?broken=1` to exercise Fix with AI.
