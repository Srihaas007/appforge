# Decision: No Cloud Accounts

**Status:** Final  
**Date:** 2026-11-27

---

## Context

The original AppForge directive explicitly forbids:
- A mandatory AppForge account
- A hosted backend server for app functionality

This document records the decision and considerations for future reference.

---

## Decision

AppForge will NOT implement cloud accounts or a backend service.

Instead, AppForge implements:
1. **Optional local profile** - Name and optional app-lock, stored only on device
2. **Third-party AI accounts** - User authenticates with their own AI provider (ChatGPT, OpenRouter)

---

## Rationale

### Why No Cloud Accounts

1. **Privacy**: Users' project data and prompts never leave their device (except to their chosen AI provider)
2. **Simplicity**: No account creation friction, no password management
3. **Independence**: App works fully offline (except AI features)
4. **Trust**: Open-source app with no backend means users can verify no data collection
5. **Cost**: No server infrastructure to maintain
6. **Security**: No central database to breach

### Why Local Profile

Users still benefit from:
- Personalised experience (name displayed)
- Optional security (app lock with biometrics)
- No network dependency

---

## What This Means

### Available Features (Local)
- ✅ Local profile with name
- ✅ Biometric/PIN app lock
- ✅ Project storage on device
- ✅ Build history on device
- ✅ Preferences and settings

### NOT Available (Would Require Backend)
- ❌ Cross-device project sync
- ❌ Cloud backup of projects
- ❌ Shared/collaborative projects
- ❌ AppForge community features
- ❌ Usage analytics (by design)
- ❌ Remote project URLs

---

## If Cloud Accounts Were Ever Desired

If a future version wanted to add optional cloud sync, it would require:

### Technical Requirements
1. Backend server infrastructure (hosting, database, auth)
2. Secure API for project sync
3. End-to-end encryption for project data
4. Account management (creation, deletion, recovery)
5. GDPR/DPA compliance infrastructure

### Policy Requirements
1. Update Privacy Policy with server data processing
2. Explicit user consent for data upload
3. Data export/deletion capabilities
4. Identify data controller and processor roles
5. DPIA (Data Protection Impact Assessment)

### User Decision Required
- Cloud accounts would be OPTIONAL
- Must never be required for core functionality
- User must explicitly opt-in
- Clear disclosure of what data syncs

### Recommendation
If cloud features are desired, consider:
- **Git-based sync**: User brings their own GitHub/GitLab
- **Local network sync**: Device-to-device without cloud
- **Export/import**: Manual backup/restore

---

## References

- Original directive: "no mandatory AppForge account"
- Original directive: "no hosted backend"
- Privacy Policy: States no AppForge servers
- Terms of Use: States no AppForge account required
