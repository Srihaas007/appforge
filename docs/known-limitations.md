# AppForge Known Limitations

This document tracks limitations in the current implementation with their status and planned resolution.

## Current Limitations

### L1: No XML Resource Compilation ⚠️
**Status**: Unsupported  
**Severity**: Medium  
**Affects**: Apps requiring XML layouts, drawables, or compiled resources

Currently generated apps can only use programmatic UI (views created in code or Jetpack Compose). XML layout inflation, drawable resources, and `resources.arsc` are not supported.

**Root Cause**: Resource compilation requires AAPT2, which is a native binary. Bundling AAPT2 for ARM64/x86_64 devices requires:
- Pre-built AAPT2 binaries for each architecture
- Placing binaries in `jniLibs/` directories  
- Executing from `nativeLibraryDir` (W^X policy)

**Workaround**: Use Jetpack Compose or programmatic View creation.

**Resolution Plan**:
1. Obtain/build AAPT2 for `arm64-v8a` and `x86_64`
2. Bundle in `jniLibs/{abi}/libaapt2.so`
3. Execute from `context.applicationInfo.nativeLibraryDir`
4. Implement resource compilation wrapper

---

### L2: Java Only (No Kotlin)
**Status**: Unsupported  
**Severity**: Medium  
**Affects**: Users wanting Kotlin-based generated apps

Only Java source compilation is supported. Kotlin compilation requires either:
- `kotlin-compiler-embeddable` (likely has javax.tools dependencies)
- Custom Kotlin compiler build for Android

**Workaround**: Generated apps use Java. AppForge host app uses Kotlin.

**Resolution**: Investigate Kotlin compiler in Phase 3+.

---

### L3: ARM64 Physical Device Untested
**Status**: Untested  
**Severity**: Low  
**Affects**: Actual end-user experience

Testing has been performed on x86_64 emulator with KVM. ARM64 physical device behavior is theoretically identical but unverified.

**Validation**: Run `scripts/device-validate.sh` on ARM64 device.

**Expected Result**: Should work identically to emulator - all code is pure Java/Kotlin, no native dependencies in the core pipeline.

---

### L4: No Code Optimization
**Status**: Unsupported  
**Severity**: Low  
**Affects**: APK size, runtime performance

Generated APKs include unoptimized DEX code. R8/ProGuard shrinking and optimization are not applied.

**Impact**: Slightly larger APK sizes (~1-2KB DEX), no obfuscation.

**Resolution**: Consider R8 optimization in future phases.

---

### L5: Single Activity Only
**Status**: Partial  
**Severity**: Low  
**Affects**: Complex apps with multiple screens

The current manifest template supports a single MainActivity. Multi-activity apps would require manifest modifications.

**Workaround**: Use single-activity architecture with fragments or Compose navigation.

**Resolution**: Extend BinaryXmlEncoder for multiple activities.

---

### L6: No Permissions Support
**Status**: Unsupported  
**Severity**: Medium  
**Affects**: Apps requiring runtime permissions

The manifest doesn't include permission declarations. Apps requiring camera, location, storage, etc. would fail.

**Resolution**: Add permission support to BinaryXmlEncoder in Phase 2.

---

### L7: APK Size (Host App)
**Status**: Partial  
**Severity**: Low  
**Affects**: Initial download size

The AppForge host app bundles `android.jar` (26MB) for ECJ compilation. This increases APK size significantly.

**Current Size**: ~40MB debug APK

**Potential Mitigations**:
- Split APK delivery (download android.jar on first use)
- Compression (android.jar compresses well)
- Minimal android.jar with only common classes

---

### L8: Install from Unknown Sources
**Status**: Expected Behavior  
**Severity**: Low  
**Affects**: First-time users

Users must enable "Install from unknown sources" for AppForge before installing generated apps. This is a one-time setting per app.

**Note**: This is standard Android behavior for sideloaded apps, not a limitation of AppForge.

---

## Status Legend

| Status | Meaning |
|--------|---------|
| Unsupported | Feature not implemented, no current workaround |
| Partial | Feature partially works with constraints |
| Untested | Feature may work but hasn't been verified |
| Experimental | Feature implemented but not production-ready |

---

## Implementation Priority

| Priority | Limitations | Phase |
|----------|-------------|-------|
| P1 | L3 (ARM64 testing) | Phase 1 |
| P2 | L1 (Resources), L6 (Permissions) | Phase 2 |
| P3 | L2 (Kotlin), L4 (Optimization), L5 (Multi-activity) | Phase 3+ |
| P4 | L7 (Host size), L8 (Known behavior) | Future |

---

## What Works

Despite limitations, the following are fully functional:

| Feature | Status |
|---------|--------|
| Java source compilation | ✅ Tested |
| Arbitrary package names | ✅ Tested |
| APK signing with Keystore | ✅ Tested |
| App updates (same signature) | ✅ Tested |
| In-app installation | ✅ Tested |
| Programmatic UI | ✅ Supported |
| Jetpack Compose apps | ✅ Supported |
