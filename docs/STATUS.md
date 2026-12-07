# AppForge status

**As of 7 December 2026 (Europe/London): version 0.1.10 (`versionCode` 11) on `main` and tag `v0.1.10`. Licensed under the Business Source License 1.1. The repository was made public on 6 December 2026 (Europe/London) with the BSL 1.1 commit (`944fcda`) on `main`. Phone and emulator testing of 0.1.10 was already recorded on 28 November 2026 (Europe/London). The public README was rewritten on 7 December 2026. A debug-signed GitHub Release APK (`AppForge-0.1.10.apk`) was published on the existing `v0.1.10` tag the same day: [https://github.com/Srihaas007/appforge/releases/tag/v0.1.10](https://github.com/Srihaas007/appforge/releases/tag/v0.1.10).**  
Repo: [https://github.com/Srihaas007/appforge](https://github.com/Srihaas007/appforge) (public)

This is a snapshot of what the app actually does today, written for Srihaas and anyone joining the project. It is grounded in the code at that commit and in the tests we ran. Where something is only partially true, or we have not checked it, that is called out.

---

## License

AppForge was relicensed from Apache License 2.0 to the **Business Source License 1.1** on 6 December 2026 (Europe/London). Srihaas Gorantla is the sole author and copyright holder. The parameters are in [LICENSE](../LICENSE):

- Free for personal, educational, research and evaluation use, including non-commercial production use.
- Commercial use (a product or service that is sold, licensed for a fee, supported by advertising or in-app payments, or otherwise used to generate revenue) needs a paid license from Srihaas Gorantla (via https://github.com/Srihaas007).
- Change Date: **2030-12-06**. Change License: **Apache License, Version 2.0**.
- Apps generated with AppForge belong to the people who generate them and are not covered by this license.

Third-party components (ECJ, D8/R8, apksig, AndroidX, Kotlin, and others) keep their own licenses; see [NOTICE](../NOTICE). The BSL 1.1 relicense was pushed to `main` as `944fcda` and the GitHub repository was made public on 6 December 2026 (Europe/London). The public-facing [README](../README.md) was rewritten on 7 December 2026 so newcomers can find the project, try it, and fork it. On the same day a GitHub Release was published for tag `v0.1.10` with the debug APK `AppForge-0.1.10.apk` (SHA-256 `1201256be778d1de0c68301f1e10b91ff1adf7ec1b2258d0e6206fac9d9e4c61`), taken from the 28 November 2026 laptop debug build whose `versionName` / `versionCode` already matched the tag; later `main` commits were not rebuilt into that APK. This is not legal advice; a lawyer should review it.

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

On a generated app’s detail screen (Apps tab → the app) there is a **Change this app** box. The change request goes to the model together with the original prompt, earlier changes (up to 10), the current icon, and the current source (except `UiKit.java`, which AppForge always supplies). Since 0.1.8 the model may send **only what changes**: whole files, exact find/replace edits, or deletes, which AppForge merges into the current files and then validates the whole app as before. A change always starts from the last version that **built**; if a change fails, the project is rolled back to that version (sources, `versionCode`, icon).

The rebuild uses the **same package name** and the **same per-project signing key** (see [Signing keys and backup](#signing-keys-and-backup-0110)), and bumps `versionCode` (version name `1.<n-1>`). Android then treats it as an **update**, and the generated app’s data is kept.

Each successful build is recorded in a version history (prompt, time, kind, icon, and a snapshot of the model-written files; the newest 20 snapshots are kept). **Restore** on an older version rebuilds that code as a *new*, higher version — it does not rewrite history. Apps made before 0.1.7 get their current code recorded as version 1 the first time they are changed.

### Design of generated apps, and their icons

Every generated app includes a **UiKit** helper (AppForge writes `UiKit.java`; the model is told not to). It gives an edge-to-edge layout (transparent system bars, insets as padding, keyboard-aware), a light/dark palette with a saved toggle, a full-screen scaffold (header, scrolling content, optional bottom bar), rounded cards, typography, 56 dp ripple buttons, inputs, chips, switches, list rows, stats, and empty states. The system prompt tells the model to fill the screen, use the palette, and keep touch targets at least 48 dp. The generated manifest uses `Theme.Material.Light.NoActionBar`.

The model also returns a simple **icon spec** (background colours, a glyph or letter, foreground colour). AppForge draws PNG layers on the device and packs them as an adaptive icon (`resources.arsc` + `mipmap-anydpi-v26/ic_launcher.xml`) plus legacy density icons. The icon shows in the launcher. An update keeps it unless the model sends a new one.

### Bigger changes in steps, and timeouts (0.1.9)

A large change request (for example the chess acceptance prompt: 3D-look pieces, new sounds, an evaluation bar, a bot delay) is first turned into a short **plan of steps**. Each step is generated, compiled and checkpointed on its own (with Fix with AI per step). The UI and the notification show "Step n of m: title". If a run stops part-way, the app's detail screen shows an **Unfinished change** card with Resume or Discard; the finished steps are kept. A single-shot change that times out is re-planned automatically, and timeout errors say where and after how long. The per-call cap is **10 minutes** (since 0.1.8); 120 s of stream silence still fails.

### Model choice and screenshot references (0.1.9)

AppForge reads your ChatGPT account's model list (`/v1/models`, cached) and picks a tier from the request: **fast** (low reasoning effort) for simple apps, **strong** for complex ones, and strong again from the second Fix attempt. The choice and the reason are logged. Settings -> **AI model** lets you stay on Auto or pin one model. You can attach up to **3 screenshots** as references for a new app or a change; they are downscaled to 1280 px JPEG and sent as images (only counts and sizes are logged). Image *generation* is not available on the ChatGPT plan we tested, so game art is drawn in code.

### What generated apps can use, and your own name and icon (0.1.9)

The model can ask for permissions from a fixed allowlist (`INTERNET`, `ACCESS_NETWORK_STATE`, `VIBRATE`, `CAMERA`, `RECORD_AUDIO`) and up to 6 extra activities; both are validated and written into the manifest, and the app's detail screen shows the real list. `UiKit` gained runtime-permission, simple HTTP GET and camera helpers; `GameKit` adds code-drawn sprites and synthesized sounds. On the detail screen, **Name & icon** lets you set your own app name and pick an image as the icon; they survive AI changes, and **Back to auto** returns to the AI's name and drawn icon.

### Sharing an app (0.1.10)

A built app's detail screen has a **Share this app** card:

- **Share** copies the signed APK to a share folder under a readable name (for example `Tip-Calculator-v1.apk`) and opens the Android share sheet through a `FileProvider` `content://` link (`application/vnd.android.package-archive`). On the emulator the sheet offered Nearby Share, Drive and Gmail; on a phone it also lists Quick Share, Bluetooth and messaging apps. Some apps (Gmail, for example) refuse APK attachments.
- **Save to Downloads** (Android 10+) writes the same file to `Download/AppForge/` with MediaStore, so no storage permission is needed.
- Nothing is installed by AppForge on the other phone. The person there opens the file, allows **Install unknown apps** for the app it came through (Files, Messages, Drive...), and confirms Android's own install prompt. The card says this.

### Signing keys and backup (0.1.10)

Every generated app is signed with its own key, alias `appforge_<projectId>`. Android only installs an update if it is signed with the **same** key, so losing the key means the app can never be updated in place again.

- **Keys made by 0.1.10 and later** are RSA-2048 keys created in software, with a self-signed 30-year certificate (`CN=AppForge`). Each key is stored in `files/signing-keys/<alias>.key`, encrypted with AES-256-GCM under a non-exportable Android Keystore key. They can be backed up.
- **Keys made before 0.1.10** live only inside the Android Keystore and **cannot be exported**. They keep working for updates on this phone. In the backup screen each such app has a **New key** button that gives it a backup-able key, with a warning: the next build cannot install over the copy that's there now, so that copy must be uninstalled first and its data is lost.
- Settings -> **Signing keys backup** explains the risk, lists every app's key (exportable with its SHA-256 fingerprint, or locked), and offers:
  - **Export backup...**: you type a password (at least 8 characters, typed twice) and choose where to save with the system file picker (`ACTION_CREATE_DOCUMENT`). The file (`appforge-keys-<date>.afkeys`) is JSON holding a random salt, an IV, and the keys encrypted with **AES-256-GCM**, using a key derived with **PBKDF2-HMAC-SHA256 (310,000 iterations)**. The header is bound to the ciphertext, so any changed byte is rejected. Even the app names and package names are inside the encrypted part. The password is kept only in the screen's memory, is wiped after use, and is never logged or saved.
  - **Restore from a backup**: type the password, pick the file. Keys are checked (the private key must match its certificate) and added. A key already on the phone is never overwritten; a different key for the same app is reported as "skipped". If a project with the same package name is later rebuilt after reinstalling AppForge (new project id), the restored key for that package is used.
- Exporting took about 15-20 s on the emulator (the PBKDF2 step); expect a few seconds on a phone.


### On-device toolchain

- **ECJ** compiles Java 8 against a bundled `android.jar` (API 34). A small `lambda-stubs.jar` is on the compile classpath only, so lambdas and method references compile; D8 desugars them, and the stub is not shipped in the generated APK.
- **D8** turns `.class` files into DEX.
- **SimpleApkPackager** + **BinaryXmlEncoder** write a binary manifest (and, since 0.1.7, a minimal `resources.arsc` for the icon). There is no AAPT2, so XML layouts and a general `R` class are not compiled.
- **KeystoreApkSigner** (apksig, v1-v3) signs with the project’s key: since 0.1.10 an exportable key from `SigningKeyVault`, or the older Android Keystore key for apps first built before 0.1.10 (see `com.appforge.app.keys.SigningKeys`).
- **PackageInstaller** / an install intent via FileProvider always requires the user to confirm.

You can also **Rebuild** an existing project from its detail screen without calling the model (same sources, same key, same `versionCode`).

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
| Keys and sharing | `SigningKeys`, `SigningKeyVault`, `KeyBackupCodec`, `KeyBackupScreen`, `ApkSharer` |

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
- **Activities:** `public class MainActivity extends android.app.Activity` is required; since 0.1.9 up to **6** extra activities can be declared in the reply and are added to the manifest. Services, receivers and providers are not supported.
- **Permissions** only from the allowlist `INTERNET`, `ACCESS_NETWORK_STATE`, `VIBRATE`, `CAMERA`, `RECORD_AUDIO` (since 0.1.9). No location, contacts, storage or notifications. Persist with `SharedPreferences` or files in `getFilesDir()`.
- **Size caps:** at most **12** `.java` files (plus AppForge’s `UiKit.java`), **64 KB** each, **256 KB** total, at most 60 find/replace edits per reply; app name at most 30 characters.
- **minSdk 26**, target 34. Newer APIs must be guarded with `Build.VERSION.SDK_INT`.
- **No R8 / shrinking.** Generated APKs are a little larger and are not obfuscated.
- Package names are always under `com.appforge.generated.*`.

`docs/known-limitations.md` lists the same limits with their status and plans (updated for 0.1.10).

---

## Verified vs not verified

### Verified (code + tests we actually ran)

**Unit tests (host, JVM), at 0.1.7:** `./gradlew :android:app:testDebugUnitTest` — **139 tests, 0 failures**. That includes the contract, prompts, path safety, log redaction, the lambda stub, icon / `resources.arsc` / manifest encoding, version-history bumps, and compiling UiKit with ECJ against `android.jar`.

**On-device instrumentation, emulator-5554, at 0.1.7:** `am instrument` for `GenerationOnDeviceTest` — **5 / 5 passed** (canned tip-calculator sample; a broken sample that fails with a readable compiler error; a lambda app; a UiKit app that rebuilds as an update with the **same package and signing certificate** and a rising `versionCode`, with the adaptive icon readable from the APK; icon PNGs at every density). Sign-in on the emulator was preserved (`adb install -r`, no uninstall).

**Unit tests at 0.1.9:** 173 tests, 0 failures. **At 0.1.10:** `./gradlew :android:app:testDebugUnitTest` - **185 tests, 0 failures**. The 12 new ones (`KeyBackupTest`) cover the generated certificate, backup round trip, wrong password, a flipped ciphertext bit, a changed salt, a too-low iteration count, a truncated file, a non-backup file, the import rules (added / already here / conflict / mismatched key), and an APK signed before and after a backup round trip carrying the identical signer certificate (verified with apksig).

**On-device instrumentation at 0.1.10, emulator-5554:** the whole androidTest suite via `am instrument` - **26 / 26 passed** (including the new `KeyVaultOnDeviceTest`, which round-trips a key through the real Android Keystore wrapper and the backup format, and a new Compose test for the backup screen). One older UI test (`legalHubShowsDraftBanner`) had been failing because the hub shows "Draft" several times; it was fixed in 0.1.10.

**On Srihaas's physical phone, 0.1.10 (28 Nov 2026):** Srihaas installed 0.1.10 on his own phone and reports that everything built so far works as expected there: generate -> install, background generation, Change this app (including big change requests split into steps), and the 0.1.9 and 0.1.10 features. This is his own report; we have no phone logs or screenshots from that run.

**Live ChatGPT on emulator-5554:**

| Version | What we ran | Result |
| --- | --- | --- |
| 0.1.5 | Prompt-to-app on the emulator | Worked far enough to expose the lambda compile failure (`LambdaMetafactory`), which 0.1.6 fixed. |
| 0.1.6 | Generation plus Home mid-run | Foreground service and “Ready to install” notification worked; build completed in the background. |
| 0.1.7 | New app: “a habit tracker with daily check-offs and streaks” | The model named it **Daymark** (`com.appforge.generated.daymark`), green ✓ icon, modern full-screen UI with dark-mode toggle. Generation was sent to the background. Model reply ~20 k characters in **~115 s**; on-device build ~4 s. Install confirmed in the system dialog. A habit could be added, checked off, and survived dark-mode toggle. |
| 0.1.7 | **Change this app:** purple accent, matching icon, stats card | Android showed **“Do you want to update this app?”** Same package, same signing cert, `versionCode` 1 → 2, **first-install time unchanged**. The habit, the check-off, the 1-day streak, and dark mode were still there. Model call ~111 s. |
| 0.1.7 | **Restore** of v1 | Built as v3 in ~4 s, key reused, installed as an update. UI and icon went back to green; data kept. After the minSdk fix in the same release, the installed app reports `minSdk=26`. |
| 0.1.9 | Chess acceptance change (3D-look pieces, sounds, eval bar, 1-3 s bot delay) as a planned change | 5 steps, about 270 s in total, v5 installed as an update. The pieces and sounds are code-drawn (no image generation). |
| 0.1.10 | Share and Save to Downloads on a canned (no AI) Tip Calculator | The share sheet opened with `Tip-Calculator-v1.apk` (Nearby Share, Drive, Gmail). Save to Downloads wrote `Download/AppForge/Tip-Calculator-v1.apk`, byte-identical (SHA-256) to the built APK. |
| 0.1.10 | Key backup end to end | Export with a password to `Download/appforge-keys-2026-11-28.afkeys` via the system picker (4,049 bytes; no package names or key material in clear). The key file was then removed from the app (simulating a reinstall). Import with a wrong password was refused; import with the right password restored 1 key with the same fingerprint (`FE:CA:68:65:...`). A Rebuild signed with the restored key and Android installed it as an **update**: `firstInstallTime` unchanged, `lastUpdateTime` new, and `apksigner` shows the same certificate SHA-256. |

In that 0.1.7 live run the cached ChatGPT model slug was `gpt-6.2-sol` (whatever `/v1/models` had listed as visible). That slug can change; it is not hard-coded.

The debug host APK for 0.1.7 is about **51 MB** (it bundles `android.jar`, ~26 MB).

### Not verified, or only partly checked

- **OpenRouter live generation** (OAuth or a pasted key): implemented, unit-tested around URL/OAuth helpers, **not** exercised as a live “build me an app” run in the 0.1.5–0.1.7 sessions we recorded.
- **Real 401 and timeout** while talking to the provider: the UI and logging handle them, but we did not stage a live 401 or a forced 6-minute timeout.
- **Landscape**, foldables, and IME / keyboard behaviour on a physical device.
- **App lock** (biometric) in recent live runs.
- **Release / non-debuggable** builds of AppForge (the canned `appforge://debug/sample-generate` hook is debug-only by design).
- **Emoji icons** on launchers other than the emulator we used.
- **Cursor Origin** (`srihaas-gorantla/appforge`): not updated; GitHub is the copy that is current.
- **Share to a second real phone**: the share sheet and the file were checked on the emulator only; we did not send an APK to another device and install it there.
- **A real AppForge uninstall + reinstall** followed by Restore: simulated by deleting the key file inside the app (an uninstall would also delete the projects and the ChatGPT sign-in on the test emulator). The package-name fallback for a new project after a reinstall is covered by unit tests, not an on-device run.

Older toolchain notes in `docs/testing/test-results.md` (27 November 2026) cover pre-generation install/update tests of template APKs. They are not a substitute for the 0.1.5–0.1.7 figures above.

---

## Known issues and gaps

- **Uninstalling AppForge deletes the signing keys unless you exported a backup** (Settings -> Signing keys backup, 0.1.10). Keys created before 0.1.10 are locked in the Android Keystore and cannot be backed up; switching such an app to a new key means uninstalling the installed copy once (its data is lost).
- The “ready” notification still says **install** even when the APK is an **update**. The system installer dialog itself is correct (“Do you want to update this app?”).
- **Rebuild** from the detail screen does not bump `versionCode`; only Change this app and Restore do. On the emulator Android still offered it as an update of the same version, and it installed.
- After you confirm the installer for a Rebuild or a new app, the Generation screen can stay on "Installing - confirm the install" even though Android reports the app installed (seen twice on the emulator in the 0.1.10 run). Tap Done.
- The debug deep link `appforge://debug/permissions` still reviews a hard-coded sample manifest; the app detail screen uses the app’s real permissions (since 0.1.9).
- Each ChatGPT call in the live 0.1.7 run took on the order of **110 seconds**. That is a model/network cost, not the on-device compile (a few seconds).
- An **old demo / build-progress screen** is still reachable in debug builds: `appforge://debug/build` shows canned progress text; `appforge://debug/app` can create a “Demo Notes” template project. `BuildProgressScreen` is also used for a real Rebuild. Easy to confuse with the Generation screen.
- Generated-app **minSdk was wrong (reported as 1)** until a manifest-attribute fix in 0.1.7. Apps built with 0.1.7 after that fix report 26. Anything installed from an earlier 0.1.7 build may still show minSdk 1 until it is rebuilt.
- History rows can **truncate long change prompts**. A small typography nit showed up in the live Daymark update (a stats label that just said “day”).
- Host APK size is dominated by `android.jar`. There is no on-demand download of the jar yet.
- Legal documents are still marked **draft**.
- GitHub `main` is at `944fcda` (tag `v0.1.10` is `d3ef01a`; the BSL 1.1 docs commit and this README rewrite followed). The repository is public. **Cursor Origin is not synced**.

---

## Version history

There is **no `v0.1.3` tag** (and no `0.1.3` `versionName`) in this GitHub repo. The last release-like point on `main` before 0.1.4 was still labelled **0.1.0** (`versionCode` 1) at `dfa47dc`. The numbered 0.1.4–0.1.7 line starts there.

| Version | Tag / commit | Host `versionCode` | What landed |
| --- | --- | ---: | --- |
| 0.1.0 | `dfa47dc` (older `main`, not a tag) | 1 | On-device toolchain (ECJ, D8, packager, Keystore signing, PackageInstaller), legal / profile / permission screens, early AI-provider scaffolding, UI screen tests. |
| 0.1.4 | [`v0.1.4`](https://github.com/Srihaas007/appforge/releases/tag/v0.1.4) (`c765651`; Origin sync is `c00f3b7`) | 5 | ChatGPT and OpenRouter device OAuth, Lovable-style Material 3 UI, A-monogram launcher icon. |
| 0.1.5 | [`v0.1.5`](https://github.com/Srihaas007/appforge/releases/tag/v0.1.5) (`fdcc313`) | 6 | Prompt-to-app loop, JSON contract and validation, Fix with AI, generation screen. |
| 0.1.6 | [`v0.1.6`](https://github.com/Srihaas007/appforge/releases/tag/v0.1.6) (`391cb8b`) | 7 | Background generation (foreground service + runner), step logging, timeouts, model cache, lambda stub. |
| 0.1.7 | [`v0.1.7`](https://github.com/Srihaas007/appforge/releases/tag/v0.1.7) (`ba68ffd`) | 8 | Change this app, version history and restore, UiKit, generated adaptive icons, minSdk attribute fix, list-row trailing fix. |
| 0.1.8 | [`v0.1.8`](https://github.com/Srihaas007/appforge/releases/tag/v0.1.8) (`e7950d3`) | 9 | Partial replies (edits merged into current files), changes start from the last good build, rollback of failed changes, 10-minute call cap. |
| 0.1.9 | [`v0.1.9`](https://github.com/Srihaas007/appforge/releases/tag/v0.1.9) (`2b21cd0`) | 10 | Permissions allowlist and extra activities, own name and icon, GameKit, model choice by complexity, screenshot references, step plans for big changes, STATUS.md. |
| 0.1.10 | [`v0.1.10`](https://github.com/Srihaas007/appforge/releases/tag/v0.1.10) (`d3ef01a`; later docs commits on `main` include BSL 1.1 at `944fcda` and the public README / release notes) | 11 | Share an app (share sheet, Save to Downloads), exportable signing keys, password-protected key backup and restore, cold-start deep-link crash fix, docs refresh. GitHub Release APK: `AppForge-0.1.10.apk` (debug-signed, published 7 December 2026). |

Tags and `main` live at **[https://github.com/Srihaas007/appforge](https://github.com/Srihaas007/appforge)**. Compare 0.1.7 -> 0.1.10: [ba68ffd...d3ef01a](https://github.com/Srihaas007/appforge/compare/ba68ffd...d3ef01a).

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
runs the real pipeline from canned assets. Add `?broken=1` to exercise Fix with AI. `appforge://debug/keys` opens the signing-keys backup screen.
