# Licensing Compatibility Analysis

**Date**: 2026-12-06  
**AppForge License**: Business Source License 1.1 (Change Date: 2030-12-06; Change License: Apache License, Version 2.0)

This document analyzes the license compatibility of all bundled third-party libraries with AppForge's Business Source License 1.1 (Change License: Apache License, Version 2.0).

## Summary

| Component | License | Compatible? | Notes |
|-----------|---------|-------------|-------|
| ECJ (Eclipse Compiler for Java) | EPL-2.0 | ✅ Yes | Via EPL-2.0 section 3 |
| D8/R8 (DEX Compiler) | Apache-2.0 | ✅ Yes | Compatible (dependency's own license unchanged) |
| apksig (APK Signing) | Apache-2.0 | ✅ Yes | Compatible (dependency's own license unchanged) |
| android.jar | Apache-2.0 | ✅ Yes | User downloads, not bundled |
| AndroidX / Jetpack | Apache-2.0 | ✅ Yes | Compatible (dependency's own license unchanged) |
| Kotlin | Apache-2.0 | ✅ Yes | Compatible (dependency's own license unchanged) |
| AppAuth-Android | Apache-2.0 | ✅ Yes | Compatible (dependency's own license unchanged) |

**Conclusion**: All bundled libraries are compatible with distribution under AppForge's Business Source License 1.1. Their own licenses are unchanged. After the Change Date (2030-12-06), this version of AppForge is also available under the Apache License, Version 2.0.

---

## Detailed Analysis

### ECJ (Eclipse Compiler for Java)

**License**: Eclipse Public License 2.0 (EPL-2.0)  
**Source**: https://www.eclipse.org/jdt/core/  
**Maven**: `org.eclipse.jdt:ecj:3.14.0`

**Compatibility Analysis**:

EPL-2.0 Section 3 (Secondary Licenses) states:
> "If the Program is Covered Software under the terms of the Eclipse Public License and also under the terms of a Secondary License, then the Program may be used, modified, and distributed under either the terms of this Agreement or the terms of the applicable Secondary License."

EPL-2.0's designated Secondary Licenses include Apache-2.0 (via the "or later" clause and explicit compatibility in the license text).

**How AppForge Uses ECJ**:
- ECJ is included as a dependency JAR
- ECJ source code is not modified
- ECJ is used as a compiler library at runtime
- AppForge does not create derivative works of ECJ

**Compliance**:
- ✅ NOTICE file attributes ECJ and its license
- ✅ EPL-2.0 license text available at referenced URL
- ✅ No modifications to ECJ source
- ✅ ECJ distributed as-is in its original form

### D8/R8 (Android DEX Compiler)

**License**: Apache-2.0  
**Source**: https://android.googlesource.com/platform/tools/base/  
**Maven**: `com.android.tools:r8:8.2.42`

**Compatibility Analysis**:

D8 and R8 are licensed under Apache-2.0. That is compatible with distributing them as part of AppForge under the Business Source License 1.1. No compatibility issues.

**How AppForge Uses D8**:
- D8 is included as a dependency
- Used via the public API for DEX compilation
- No modifications

**Compliance**:
- ✅ Dependency licensed under Apache-2.0 (compatible; its own license is unchanged)
- ✅ Attribution in NOTICE file

### apksig (Android APK Signing Library)

**License**: Apache-2.0  
**Source**: https://android.googlesource.com/platform/tools/apksig/  
**Maven**: `com.android.tools.build:apksig:8.2.2`

**Compatibility Analysis**:

apksig is licensed under Apache-2.0. No compatibility issues.

**Compliance**:
- ✅ Dependency licensed under Apache-2.0 (compatible; its own license is unchanged)
- ✅ Attribution in NOTICE file

### android.jar (Android SDK Stubs)

**License**: Apache-2.0  
**Source**: Android SDK (`$ANDROID_SDK/platforms/android-34/android.jar`)

**Distribution Model**:

android.jar is **not bundled** in the AppForge source repository or APK distribution. Instead:
1. Users download it via `scripts/setup-android-jar.sh`
2. The script copies from the user's locally installed Android SDK
3. This is functionally equivalent to the user installing the Android SDK themselves

**Compliance**:
- ✅ Apache-2.0 license (compatible)
- ✅ Not redistributed; user obtains from Google directly
- ✅ Complies with Android SDK Terms of Service

### AndroidX / Jetpack Libraries

**License**: Apache-2.0  
**Source**: https://android.googlesource.com/platform/frameworks/support/

All AndroidX libraries used by AppForge are Apache-2.0 licensed:
- androidx.core
- androidx.activity
- androidx.compose.*
- androidx.lifecycle
- androidx.security (EncryptedSharedPreferences)

**Compliance**:
- ✅ Dependency licensed under Apache-2.0 (compatible; its own license is unchanged)
- ✅ Attribution in NOTICE file

### Kotlin Standard Library

**License**: Apache-2.0  
**Source**: https://github.com/JetBrains/kotlin

**Compliance**:
- ✅ Dependency licensed under Apache-2.0 (compatible; its own license is unchanged)

### AppAuth for Android (OAuth Library)

**License**: Apache-2.0  
**Source**: https://github.com/openid/AppAuth-Android

If/when added for Sign in with ChatGPT OAuth flow:

**Compliance**:
- ✅ Dependency licensed under Apache-2.0 (compatible; its own license is unchanged)
- ✅ Attribution in NOTICE file

---

## License Text Requirements

### Business Source License 1.1 requirements (AppForge's license)

Per the Business Source License 1.1, when distributing:
- ✅ Include a copy of the License (LICENSE file), conspicuously displayed
- ✅ Include the NOTICE file with third-party attributions
- ✅ State changes to modified files (none; all deps used as-is)

After the Change Date (2030-12-06), this version is also available under the Apache License, Version 2.0, whose Section 4 redistribution conditions then apply.

### EPL-2.0 Requirements (ECJ)

Per EPL-2.0:
- ✅ Make source available (ECJ source at Eclipse.org)
- ✅ Include license notice (in NOTICE file)
- ✅ No modifications made

---

## Third-Party Service Terms

The following are **not** licenses for bundled code, but terms for services AppForge may integrate with:

| Service | Terms | Notes |
|---------|-------|-------|
| OpenAI API / ChatGPT | OpenAI Terms of Use | Sign in with ChatGPT for open-source apps |
| OpenRouter | OpenRouter Terms | OAuth for user's own account |
| Google AI Studio | Gemini API Terms | Restricted in UK/EEA/CH; hidden there |

These are user-facing service terms, not library licenses. Users agree to them when signing in to those services.

---

## Recommendations

1. **Keep ECJ unmodified** - Modifying ECJ would require distributing source changes under EPL-2.0
2. **Keep android.jar user-downloaded** - Avoids redistribution questions
3. **Update NOTICE when adding deps** - Any new Apache-2.0 dep needs attribution
4. **Review before adding non-Apache deps** - Check compatibility first

---

## References

- [Business Source License 1.1](https://mariadb.com/bsl11/)
- [Apache-2.0 License](https://www.apache.org/licenses/LICENSE-2.0) (Change License)
- [EPL-2.0 License](https://www.eclipse.org/legal/epl-2.0/)
- [Apache Legal: License Compatibility](https://www.apache.org/legal/resolved.html)
- [Eclipse Legal: EPL-2.0 FAQ](https://www.eclipse.org/legal/epl-2.0/faq.php)
