# AppForge known limitations

Updated for **0.1.10** (28 November 2026). What works and what was tested is in [STATUS.md](STATUS.md); this file lists what does not work yet, or only partly.

## Generated apps

### L1: No XML resources (no AAPT2)
**Status**: Unsupported - **Severity**: Medium

Generated apps build their UI in Java code (AppForge supplies `UiKit` and `GameKit` helpers). XML layouts, drawables, strings and a general `R` class are not compiled; `android.R.*` is allowed. AppForge writes its own minimal `resources.arsc` only for the launcher icon (the AI-drawn one or your own image).

**Plan**: either bundle AAPT2 per ABI (`jniLibs/<abi>/libaapt2.so`, run from `nativeLibraryDir`) or extend the pure-Kotlin `ArscEncoder` / `BinaryXmlEncoder` to cover strings, colors and simple drawables.

### L2: Java 8 only (no Kotlin)
**Status**: Unsupported - **Severity**: Medium

Only Java 8 source is compiled (ECJ). Lambdas and method references work through a compile-only `LambdaMetafactory` stub that D8 desugars. No Kotlin compiler on the device.

### L3: Only the Android platform API
**Status**: By design for now - **Severity**: Medium

The classpath is `android.jar` only: `android.*`, `java.*`, `javax.*`, `org.json.*` (plus `org.w3c.dom.*` / `org.xml.sax.*`). No AndroidX, Jetpack Compose, Material Components or other libraries in generated apps.

### L4: Limited permissions and components
**Status**: Partial (since 0.1.9) - **Severity**: Medium

Permissions come from a fixed allowlist: `INTERNET`, `ACCESS_NETWORK_STATE`, `VIBRATE`, `CAMERA`, `RECORD_AUDIO`. No location, contacts, storage or notification permissions. `MainActivity` plus up to 6 extra activities; no services, receivers or content providers.

### L5: Size caps
**Status**: By design - **Severity**: Low

At most 12 `.java` files (plus `UiKit.java`), 64 KB per file, 256 KB in total, 60 find/replace edits per reply, app name up to 30 characters. Very large games are split into planned steps (0.1.9), but each step still has to fit.

### L6: No code shrinking
**Status**: Unsupported - **Severity**: Low

No R8 / ProGuard: generated APKs are slightly larger and not obfuscated.

### L7: Art and sound are drawn in code
**Status**: Partial - **Severity**: Medium

The ChatGPT plan we tested has no image generation, so sprites, pieces and backgrounds are drawn with Canvas code, and sounds are synthesized (`GameKit`). Users can attach screenshots as *references* and pick their own app icon, but cannot yet import sprite or sound files into an app.

## Host app (AppForge itself)

### L8: Signing keys and uninstalling AppForge
**Status**: Partial (backup since 0.1.10) - **Severity**: High

Each generated app is signed with its own key kept inside AppForge. Uninstalling AppForge deletes the keys; without a backup, the installed apps keep working but can never be updated in place again. Since 0.1.10:

- new keys can be exported in a password-protected backup (Settings -> Signing keys backup) and restored after a reinstall or on a new phone;
- keys created **before 0.1.10** live only in the Android Keystore and **cannot be exported**. Such an app can be switched to a new, backup-able key, but the installed copy must then be uninstalled once (losing its data).

Android Auto Backup may copy the encrypted key files to a new phone, but they can't be decrypted there (the wrapping key never leaves the old phone); use the backup file.

### L9: Sharing installs need "Install unknown apps" on the other phone
**Status**: Expected Android behaviour - **Severity**: Low

A shared APK is installed by the receiving phone's own installer. The person there must allow "Install unknown apps" for the app the file came through (Files, Messages, Drive...) and confirm the prompt. Some apps, such as Gmail, block APK attachments. Updates of a shared app on the other phone only work if they are signed with the same key, which means sending a newer APK from the same AppForge (or a restored backup).

### L10: Host APK size
**Status**: Partial - **Severity**: Low

The debug APK is about 51 MB, mostly the bundled `android.jar` (~26 MB) that ECJ compiles against. Possible fixes: download it on first use, or ship a trimmed jar.

### L11: AppForge itself needs "Install unknown apps"
**Status**: Expected Android behaviour - **Severity**: Low

Android asks once for permission to let AppForge install apps; every install is then confirmed in Android's dialog.

### L12: Not yet verified
**Status**: Untested - **Severity**: Medium

- 0.1.6 to 0.1.10 on a physical phone (the recent work was verified on the emulator; earlier versions ran on Srihaas's phone).
- OpenRouter live generation.
- Sending a shared APK to a second real phone and installing it there.
- A real uninstall / reinstall of AppForge followed by a key restore (simulated on the emulator by deleting the key file).
- Release (non-debuggable) builds of AppForge.

## Status legend

| Status | Meaning |
|--------|---------|
| Unsupported | Not implemented |
| Partial | Works with constraints described above |
| By design | Deliberate limit, may be raised later |
| Untested | May work but has not been verified |
| Expected Android behaviour | Part of how Android works, not an AppForge bug |
