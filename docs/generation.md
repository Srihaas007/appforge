# Prompt-to-app generation (v0.1.5)

Flow: Home composer -> `MainViewModel.startGeneration` -> connected provider (`CodeGenModel`)
-> `GenerationContract.parse/validate` -> `SafeSourceWriter` -> `OnDeviceBuildEngine`
(ECJ -> D8 -> package -> sign) -> system installer (user confirms). On failure the
Generation screen shows the errors and **Fix with AI** sends errors + current files back
(max 3 model calls per app).

## Providers
- **ChatGPT** (Sign in with ChatGPT plan usage): `GET https://api.openai.com/v1/models`
  (first `visibility: "list"` model) then `POST https://api.openai.com/v1/responses` with
  `instructions`, `input`, `store:false`, `stream:true`; success only on `response.completed`.
  Per https://developers.openai.com/siwc/token-sharing-open-source/models-and-inference.
- **OpenRouter**: `POST https://openrouter.ai/api/v1/chat/completions` with the user's own key.
- 401 -> "sign in again"; IOExceptions -> network error with Try again. Tokens/keys are never logged.

## Contract (what the on-device toolchain supports)
Reply = one JSON object `{"appName": "...", "files": [{"path": "MainActivity.java", "content": "..."}]}`.
- Only flat `.java` files (`^[A-Z][A-Za-z0-9_]*\.java$`), optionally prefixed `src/main/java/<pkg dirs>/`.
  Absolute paths, drive letters, `..`, Kotlin, and other extensions are rejected.
  `AndroidManifest.xml`, `res/**`, Gradle files are ignored with a warning (manifest is synthesized,
  XML resources are not compiled — see known-limitations L1/L5/L6).
- Max 12 files, 64 KB each, 256 KB total. Changes and fixes may reply with only the files they change (full `content`, find/replace `edits`, or `delete`); AppForge merges them with the unchanged files (`GenerationContract.merge`) and validates the merged app. `MainActivity extends android.app.Activity` is required.
- Imports limited to `android.*`, `java.*`, `javax.*`, `org.json.*`, `org.w3c.dom.*`, `org.xml.sax.*`;
  app `R.*` references are rejected (no R class).
- The `package` line is rewritten to `com.appforge.generated.<slug>` derived from the app name.

## Debug-only sample hook
Debug builds ship `src/debug/assets/debug/sample_app*.json` (canned replies, no AI). 
`adb shell am start -a android.intent.action.VIEW -d "appforge://debug/sample-generate"` runs the real
pipeline with them; add `?broken=1` to start from a reply with a compile error and exercise Fix with AI.
The hook checks `FLAG_DEBUGGABLE`, and release builds contain no sample assets.

## Background, logging and timeouts (v0.1.6)
- The pipeline lives in `GenerationRunner` (process-wide), not in a ViewModel, and while it runs
  `GenerationService` (foreground service, type `dataSync`) keeps the process and its network
  alive with an ongoing "stage · attempt n/3" notification and a partial wake lock that is
  released as soon as the run fails or the APK is ready. Returning to the app shows the live state.
- Built in the background → "<App> is ready to install" notification; tapping it opens Android's
  installer, which asks the user to confirm. Failures post a notification too.
- Logcat tag `AppForge-Gen` (and Settings → Generation log, with Copy) records every step with
  timings: token check/refresh, `GET /v1/models` (HTTP code, ms, catalog size), chosen model,
  `POST /v1/responses` (HTTP code, first SSE event, event counts every 100 events, completion,
  chars), parse/validation/write, each build stage, install handoff. Tokens, keys, auth headers
  and prompt/reply bodies are never logged (lengths only) and every line passes `GenLog.redact`.
- Timeouts: 30 s connect everywhere; 30 s read for the model list and token refresh (the refresh
  previously had none and could hang forever); 120 s max silence while streaming; 6 min cap per
  model call. The chosen model slug is cached for 6 h so most runs skip the ~850 KB catalog.
- Lambdas/method references: `android.jar` lacks `java.lang.invoke.LambdaMetafactory`, so ECJ
  rejected lambdas. `assets/lambda-stubs.jar` (source in `android/app/stubs/lambda`) is added to the
  ECJ classpath only; D8 desugars lambdas, so the stub never reaches a generated app.

## Changing an app, modern UI kit and launcher icons (v0.1.7)

**Change this app.** Apps tab → an app → *Change this app*. `GenerationRunner.startChange` sends the
change request together with the original prompt, the earlier change requests (newest 10), the
current icon spec and every model-written source file (`GenerationPrompts.editInput`); the model
returns the complete updated file set in the normal JSON format. It is validated, written, built and
handed to the system installer like a new app, with the same background service, notifications,
`AppForge-Gen` logging and *Fix with AI* (which then includes both the original request and the change).

- Same package: the project's `packageName` is reused.
- Same key: each project signs with `appforge_<projectId>` in the AndroidKeyStore, created on the first
  build and reused afterwards (logged as `Signing key: reusing …`). Keys survive AppForge updates
  (`adb install -r`) but are deleted if AppForge is uninstalled, after which old apps can't be updated in place.
- versionCode: `ProjectHistory.nextVersionCode` = newest recorded version + 1, written into the
  generated manifest (versionName `1.<n-1>`), so Android installs it as an update and keeps the app's data.
- History: `projects/<id>/history/versions.json` + a source snapshot per version (`v<n>/`, newest 20 kept).
  *Restore* on an older version rebuilds its code as a new, higher version. Apps made before v0.1.7 get
  their current code recorded as version 1 on their first change.

**UI kit.** AppForge adds `UiKit.java` (`assets/uikit/UiKit.java.txt`) to every generated app; the
model is told its API and must not write its own. It provides edge-to-edge setup (transparent bars,
`setDecorFitsSystemWindows(false)` on API 30+, `SYSTEM_UI_FLAG_LAYOUT_*` below, insets → padding,
IME-aware), a light/dark palette (system setting or a saved toggle), a scaffold (big header, scrolling
content, bottom bar), rounded cards, typography, 56dp ripple buttons, inputs, chips, switches, list
rows, stats and empty states. The system prompt adds design rules (fill the screen, cards, palette
only, ≥48dp targets). The generated manifest now uses `Theme.Material.Light.NoActionBar`.

**Launcher icon.** The model returns `"icon": {background, background2, foreground, glyph}`
(`IconSpec`, validated per field, falling back to the app's initial). `IconRenderer` draws it on the
phone into adaptive-icon layers (108dp) and a legacy rounded icon (48dp) for mdpi…xxxhdpi.
`ArscEncoder` writes a minimal `resources.arsc` (package 0x7f, type `mipmap`: `ic_launcher`,
`ic_launcher_foreground`, `ic_launcher_background`; density configs plus `anydpi-v26` →
`res/mipmap-anydpi-v26/ic_launcher.xml`, an `<adaptive-icon>` written by `BinaryXmlEncoder`), and the
manifest's `android:icon` references `0x7f010000`. `aapt2 dump badging/resources` reads it cleanly.
Updates keep the icon unless the model sends a new one.
