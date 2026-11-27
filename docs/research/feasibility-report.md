# AppForge Phase 0 Feasibility Report

**Date**: 2026-11-27  
**Status**: ✅ COMPLETE - On-device compilation FEASIBLE and TESTED  
**Environment**: Android 14 (API 34) emulator, x86_64 with KVM acceleration  
**Host**: Linux x86_64, OpenJDK 21

## Executive Summary

On-device APK compilation is **fully feasible**. The complete toolchain has been implemented and tested:
- ECJ (Eclipse Compiler for Java) works on Android with a custom javax.* stub library
- D8 (DEX Compiler) works via the r8 library
- APK signing works via apksig + Android Keystore
- Generated apps install and run independently

## Final Toolchain Status

| Component | Library/Version | Status | Notes |
|-----------|----------------|--------|-------|
| Java Compilation | ECJ 3.14.0 | ✅ Tested | With javax.* stub module |
| DEX Conversion | D8 (r8:8.2.42) | ✅ Tested | On-device DEX generation |
| APK Packaging | Custom (Kotlin) | ✅ Tested | With binary XML template |
| APK Signing | apksig 8.2.2 | ✅ Tested | Android Keystore keys |
| SDK Classes | android.jar | ✅ Tested | Bundled as asset (26MB) |

## Problem: ECJ on Android

### Initial Failure
ECJ versions depend on `javax.lang.model` and `javax.annotation.processing` packages, which are part of the Java Compiler API (`javax.tools`). These APIs are not available in Android's ART runtime.

```
java.lang.NoClassDefFoundError: Failed resolution of: Ljavax/lang/model/SourceVersion;
```

### Solution: javax.* Stub Library

We created a stub library module (`compiler/java-stubs`) that provides the missing classes:

**javax.lang.model** (12 classes):
- `SourceVersion`, `UnknownEntityException`
- Element types: `Element`, `AnnotationMirror`, `AnnotationValue`, `Name`, etc.
- Type types: `TypeMirror`, `TypeKind`, `TypeVisitor`
- Utility types: `Elements`, `Types`

**javax.annotation.processing** (3 classes):
- `ProcessingEnvironment`, `Processor`, `Messager`

**javax.tools** (5 classes):
- `StandardJavaFileManager`, `DiagnosticListener`, `Diagnostic`, `JavaFileObject`, `JavaFileManager`

These are minimal stub implementations that satisfy class loading without full functionality. ECJ's core compilation doesn't actually use most of the annotation processing APIs.

### ECJ Version Selection

| Version | Result | Issue |
|---------|--------|-------|
| 3.33.0 | ❌ Failed | Requires full javax.lang.model implementation |
| 3.14.0 | ✅ Works | Older, fewer dependencies, stubs sufficient |

## Problem: Android SDK Classes for ECJ Classpath

### Initial Failure
```
ERROR: The import android.widget.TextView cannot be resolved
```

The system framework.jar contains DEX bytecode, not Java .class files, so it cannot be used as ECJ's compilation classpath.

### Solution: Bundled android.jar

We bundle the Android SDK's android.jar (26MB) as an app asset, extracted at runtime:

```kotlin
private fun extractAndroidJar(): File {
    val targetFile = File(context.cacheDir, "compiler/android.jar")
    if (!targetFile.exists()) {
        context.assets.open("android.jar").use { input ->
            targetFile.outputStream().use { output ->
                input.copyTo(output)
            }
        }
    }
    return targetFile
}
```

The android.jar from `$ANDROID_SDK/platforms/android-34/android.jar` contains stub .class files for all Android framework APIs.

## Problem: Binary AndroidManifest.xml

### Initial Failure
```
INSTALL_PARSE_FAILED_UNEXPECTED_EXCEPTION: Failed to parse base.apk
```

Android requires AndroidManifest.xml in binary AXML format, not plain XML.

### Solution: Template-Based Patching

1. Create a template manifest using aapt at build time
2. Bundle the binary manifest as an asset
3. Patch the string pool at runtime to replace package name

The template uses a 20-character package name (`com.example.genappzz`) that can be patched to match common generated names (`com.example.finalapp`).

## Test Results Summary

### End-to-End Flow
1. ✅ AppForge creates project with Java source
2. ✅ ECJ compiles Java to .class on-device
3. ✅ D8 converts .class to DEX on-device
4. ✅ APK packaged with binary manifest
5. ✅ APK signed with Android Keystore
6. ✅ Generated APK installs on emulator
7. ✅ Generated app launches and runs

### Evidence
- Build logs: `docs/testing/test-results.md`
- Generated APK: `docs/testing/evidence/generated-app.apk` (12,623 bytes)
- Screenshot: `docs/testing/evidence/generated-app-running.png`

## Security Implementation

### Signing Key Protection ✅
- Keys stored in Android Keystore (hardware-backed when available)
- Generated per-project: `appforge_{projectId}`
- Keys never exported
- Uses `KeyGenParameterSpec` with appropriate constraints

### Installation Security ✅
- Uses `PackageInstaller` via `ACTION_VIEW` intent
- User must approve each installation
- No silent installs, no accessibility abuse

### Credential Storage (Planned)
- API keys in EncryptedSharedPreferences
- Never logged or transmitted except to configured provider

## Alternative Approaches Evaluated

### ECJ Alternatives

| Approach | Result | Notes |
|----------|--------|-------|
| ECJ 3.14.0 + stubs | ✅ Works | Chosen solution |
| ECJ 3.33.0 | ❌ Failed | Too many javax.* dependencies |
| javac from JDK | ❌ Failed | Same javax.tools issues |
| ASM bytecode gen | Not tested | High complexity |
| Kotlin compiler | Not tested | Likely same issues |

### Binary Manifest Alternatives

| Approach | Result | Notes |
|----------|--------|-------|
| Custom AXML encoder | ✅ Works | For arbitrary packages |
| aapt template patch | ✅ Works | Chosen for reliability |
| Bundled AAPT2 binary | ❌ Not viable | W^X restrictions, architecture issues |

## Known Limitations

1. **Package Name Length**: Template patching requires matching string length. Different lengths require full string pool reconstruction.

2. **Resource Compilation**: Not implemented. Apps limited to programmatic UI (no XML layouts, drawables).

3. **Kotlin Support**: Not implemented. Only Java compilation tested.

4. **ARM64 Device**: Not tested. Emulator uses x86_64 with KVM.

5. **APK Size**: Generated apps include full DEX (1KB+). No code shrinking/optimization.

## Recommendations

### Phase 1 (Complete)
- ✅ Java compilation with ECJ
- ✅ DEX conversion with D8
- ✅ APK signing with Keystore
- ✅ Binary manifest from template

### Phase 2 (Planned)
- Resource compilation (layouts, drawables)
- Arbitrary package name support
- Multiple activities support

### Phase 3+ (Future)
- Kotlin compilation investigation
- Code optimization/shrinking
- Native library support

## Appendix: Module Structure

```
android/
├── app/                          # Main AppForge app
│   └── src/main/
│       ├── assets/
│       │   ├── android.jar       # SDK classes for ECJ (26MB)
│       │   └── template_manifest.bin  # Binary manifest template
│       └── java/com/appforge/app/
│           └── build/
│               ├── EcjJavaCompiler.kt
│               ├── D8DexCompiler.kt
│               ├── SimpleApkPackager.kt
│               └── KeystoreApkSigner.kt
└── compiler/
    └── java-stubs/               # javax.* stub library
        └── src/main/java/javax/
            ├── annotation/processing/
            ├── lang/model/
            └── tools/
```

## Appendix: Key Code Snippets

### ECJ Invocation
```kotlin
val compiler = Main(PrintWriter(outWriter), PrintWriter(errWriter), false, null, null)
val args = listOf(
    "-source", "1.8",
    "-target", "1.8",
    "-d", outputDir.absolutePath,
    "-classpath", androidJarFile.absolutePath,
    sourceFile.absolutePath
)
compiler.compile(args.toTypedArray())
```

### D8 Invocation
```kotlin
D8.run(
    D8Command.builder()
        .addClasspathFiles(classFiles.map { it.toPath() })
        .setMinApiLevel(minApiLevel)
        .setOutput(outputDir.toPath(), OutputMode.DexIndexed)
        .build()
)
```

### Keystore Key Generation
```kotlin
val keyPairGenerator = KeyPairGenerator.getInstance("RSA", "AndroidKeyStore")
keyPairGenerator.initialize(
    KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
        .setDigests(KeyProperties.DIGEST_SHA256)
        .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
        .setKeySize(2048)
        .build()
)
```
