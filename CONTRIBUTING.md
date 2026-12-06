# Contributing to AppForge

Thanks for your interest in contributing.

This document is not legal advice. A lawyer should review the project license
and these contribution terms before you rely on them.

## License

AppForge is licensed under the Business Source License 1.1. See [LICENSE](LICENSE)
and the License section of the [README](README.md). Third-party components keep
their own licenses; see [NOTICE](NOTICE).

## Build setup

You need **JDK 17** and the Android SDK with **platform 34**. The JDK bundled
with Android Studio (the JBR, for example
`C:\Program Files\Android\Android Studio\jbr` on Windows) is the one we use.

### Copy `android.jar` into assets

`android.jar` is gitignored (~26 MB) and must be copied once from the Android 34
platform into the app assets folder:

```bash
# from the repo root; needs ANDROID_HOME (or a usual SDK path)
./scripts/setup-android-jar.sh
```

That copies `$ANDROID_HOME/platforms/android-34/android.jar` to
`android/app/src/main/assets/android.jar`. On Windows, if you are not using
Git Bash, copy the same file yourself:

```text
%ANDROID_HOME%\platforms\android-34\android.jar
  →  android\app\src\main\assets\android.jar
```

### Gradle commands and install

From the repo root:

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

Use `adb install -r` (never uninstall) so an existing install, your sign-in and
**signing keys** are kept.

Windows commands, on-device instrumentation tests, and debug deep links are in
[docs/STATUS.md](docs/STATUS.md#how-to-build).

## Making a change

1. Fork the repository and create a branch.
2. Run `./gradlew :android:app:testDebugUnitTest` (and the on-device tests if you
   touch the build pipeline).
3. Update `docs/STATUS.md` with what changed and how you tested it. Docs should
   be updated with every code change.
4. Open a pull request.

## Contribution licensing

By submitting a contribution (including a pull request, patch, or other
submission), you grant Srihaas Gorantla a perpetual, worldwide, irrevocable,
royalty-free license to use, relicense and sublicense that contribution,
including under commercial licenses. You confirm that you have the right to
submit it and that you can make this grant.

Please include a Developer Certificate of Origin sign-off on each commit:

```
Signed-off-by: Your Name <you@example.com>
```

You can add this with `git commit -s`. The sign-off certifies that you wrote
the contribution or otherwise have the right to submit it under the project
license and the grant above, in the sense of the
[Developer Certificate of Origin](https://developercertificate.org/).
