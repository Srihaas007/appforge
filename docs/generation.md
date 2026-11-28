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
- Max 8 files, 64 KB each, 192 KB total. `MainActivity extends android.app.Activity` is required.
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
