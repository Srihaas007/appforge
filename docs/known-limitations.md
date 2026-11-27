# AppForge Known Limitations

This document tracks limitations in the current implementation with their status and planned resolution.

## Current Limitations

### L1: Package Name Length Constraint
**Status**: Partial  
**Severity**: Low  
**Affects**: Apps with package names longer than 20 characters

The binary manifest template uses a fixed-length package name (`com.example.genappzz` - 20 chars). Package names with different lengths require either:
- Same-length substitution (current approach)
- Full string pool reconstruction (not implemented)

**Workaround**: Use package names with ~20 characters (e.g., `com.example.myappname`)

**Resolution**: Implement proper AXML encoder with dynamic string pool in Phase 2.

---

### L2: No Resource Compilation
**Status**: Unsupported  
**Severity**: Medium  
**Affects**: Apps requiring XML layouts, drawables, or other resources

Currently generated apps can only use programmatic UI (views created in code). XML layout inflation, drawable resources, and compiled resources are not supported.

**Workaround**: Use Jetpack Compose or programmatic View creation.

**Resolution**: Implement resource compilation in Phase 2+. Options:
1. Bundled AAPT2 binary (architecture-specific, W^X restrictions)
2. Pure-Java resource compiler (high effort)
3. Compose-only apps (no XML resources needed)

---

### L3: Java Only
**Status**: Unsupported  
**Severity**: Medium  
**Affects**: Users wanting Kotlin-based generated apps

Only Java source compilation is supported. Kotlin compilation requires either:
- kotlin-compiler-embeddable (likely has similar javax.tools issues)
- Custom Kotlin compiler build

**Workaround**: Generated apps use Java. AppForge host app uses Kotlin.

**Resolution**: Investigate Kotlin compiler in Phase 3+.

---

### L4: ARM64 Physical Device Untested
**Status**: Untested  
**Severity**: Medium  
**Affects**: Actual end-user experience

Testing has been performed on x86_64 emulator with KVM acceleration. ARM64 physical device behavior is theoretically identical but unverified.

**Validation**: Run `scripts/device-validate.sh` on ARM64 device.

**Resolution**: Physical device testing in Phase 1 completion.

---

### L5: No Code Optimization
**Status**: Unsupported  
**Severity**: Low  
**Affects**: APK size, runtime performance

Generated APKs include unoptimized DEX code. R8/ProGuard shrinking and optimization are not applied.

**Impact**: Slightly larger APK sizes, no obfuscation.

**Resolution**: Consider R8 integration in future phases.

---

### L6: Single Activity Only
**Status**: Partial  
**Severity**: Low  
**Affects**: Complex apps with multiple screens

The current template supports a single MainActivity. Multi-activity apps would require manifest modifications.

**Workaround**: Use single-activity architecture with fragments or Compose navigation.

**Resolution**: Extend manifest template for multiple activities.

---

### L7: No Permissions Support
**Status**: Unsupported  
**Severity**: Medium  
**Affects**: Apps requiring runtime permissions

The manifest template doesn't include permission declarations. Apps requiring camera, location, storage, etc. would fail.

**Resolution**: Add permission support to manifest generation in Phase 2.

---

### L8: APK Size (Host App)
**Status**: Partial  
**Severity**: Low  
**Affects**: Initial download size

The AppForge host app bundles android.jar (26MB) for ECJ compilation. This increases APK size significantly.

**Potential Mitigations**:
- Split APK delivery (download android.jar on first use)
- Compression
- Minimal android.jar with only common classes

---

## Status Legend

| Status | Meaning |
|--------|---------|
| Unsupported | Feature not implemented, no current workaround |
| Partial | Feature partially works with constraints |
| Untested | Feature may work but hasn't been verified |
| Experimental | Feature implemented but not production-ready |

## Implementation Priority

| Priority | Limitations |
|----------|-------------|
| P1 (Phase 1) | L4 (ARM64 testing) |
| P2 (Phase 2) | L1, L2, L7 |
| P3 (Phase 3+) | L3, L5, L6, L8 |
