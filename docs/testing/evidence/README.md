# UI evidence

## Status (2026-11-27)

**Emulator screenshots: NOT captured in this agent run.**

The local AVD (`test_device`) started but stayed `adb` **offline** with near-idle CPU (~0.3%) after multiple cold boots (with and without KVM group access). That is an environment/emulator hang, not an app failure.

## What was verified instead

- Unit tests for legal docs, host/generated permissions, and local profile (JVM)
- Debug APK builds successfully
- Compose UI instrumentation tests added in `NewScreensUiTest.kt` (require a working device)

## How to capture screenshots locally

```bash
# With a booted emulator/device:
./gradlew :android:app:assembleDebug
./scripts/capture-ui-screenshots.sh docs/testing/evidence
```

Expected captures once the script can run:
- `01-onboarding-welcome.png`
- `02-onboarding-profile.png`
- `03-onboarding-legal.png`
- `04-home-projects.png`
- `05-settings.png`

Then manually open Settings → Legal / AI accounts / Local profile / AppForge permissions and screencap those too.
