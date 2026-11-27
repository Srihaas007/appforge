# AppForge Permission Matrix

This document describes:
1. Permissions required by the AppForge app itself
2. How AppForge reviews permissions in generated apps

---

## Part 1: AppForge App Permissions

### Required Permissions

| Permission | Android Name | Risk Level | Purpose | When Requested |
|------------|--------------|------------|---------|----------------|
| **Internet Access** | `INTERNET` | Normal | Connect to AI providers (ChatGPT, OpenRouter) for code generation | Automatic (no prompt) |
| **Install Apps** | `REQUEST_INSTALL_PACKAGES` | Special | Install APKs you build from your projects | Before first app installation |
| **Notifications** | `POST_NOTIFICATIONS` | Dangerous | Show build progress, completion, and error notifications | Before first build |
| **Foreground Service** | `FOREGROUND_SERVICE` | Normal | Keep builds running when app is in background | Automatic (no prompt) |
| **Foreground Service (Data Sync)** | `FOREGROUND_SERVICE_DATA_SYNC` | Normal | Download AI responses during long generations | Automatic (no prompt) |

### Optional Permissions

| Permission | Android Name | Risk Level | Purpose | When Requested |
|------------|--------------|------------|---------|----------------|
| **Biometric** | `USE_BIOMETRIC` | Normal | Optional app-lock with fingerprint/face | When enabling app lock |

### Permissions We Do NOT Request

| Permission | Why Not Needed |
|------------|----------------|
| `READ_CONTACTS` | AppForge doesn't access your contacts |
| `ACCESS_FINE_LOCATION` | AppForge doesn't need your location |
| `CAMERA` | AppForge doesn't take photos |
| `RECORD_AUDIO` | AppForge doesn't record audio |
| `READ_CALL_LOG` | AppForge doesn't access call history |
| `READ_SMS` | AppForge doesn't read messages |
| `READ_EXTERNAL_STORAGE` | Projects stored in app-private storage |
| `WRITE_EXTERNAL_STORAGE` | Projects stored in app-private storage |

---

## Part 2: Generated App Permission Review

AppForge analyses the AndroidManifest.xml of every app you generate and requires you to review permissions before building.

### Risk Levels

| Level | Colour | Description | Approval |
|-------|--------|-------------|----------|
| **Normal** | Green | Standard permissions, minimal risk | Auto-approved |
| **Dangerous** | Orange | Access sensitive user data | Requires explicit approval |
| **Special** | Red | System-level access, highest risk | Requires explicit approval + warning |
| **Signature** | Purple | Reserved for system apps | Blocked (cannot be granted) |

### Normal Permissions (Auto-approved)

These permissions are granted automatically without user prompt:

| Permission | Purpose |
|------------|---------|
| `INTERNET` | Network access |
| `ACCESS_NETWORK_STATE` | Check network connectivity |
| `ACCESS_WIFI_STATE` | Check WiFi status |
| `BLUETOOTH` | Basic Bluetooth |
| `BLUETOOTH_ADMIN` | Bluetooth management |
| `NFC` | NFC access |
| `VIBRATE` | Vibration feedback |
| `WAKE_LOCK` | Prevent sleep |
| `RECEIVE_BOOT_COMPLETED` | Start on boot |
| `FOREGROUND_SERVICE` | Background work |
| `SET_ALARM` | Schedule alarms |

### Dangerous Permissions (Require Approval)

**These permissions access sensitive data and require your explicit approval:**

#### Location
| Permission | Risk | Description |
|------------|------|-------------|
| `ACCESS_FINE_LOCATION` | High | Precise GPS location |
| `ACCESS_COARSE_LOCATION` | Medium | Approximate location |
| `ACCESS_BACKGROUND_LOCATION` | Very High | Location when app not visible |

#### Camera & Microphone
| Permission | Risk | Description |
|------------|------|-------------|
| `CAMERA` | High | Take photos/videos |
| `RECORD_AUDIO` | High | Record audio |

#### Contacts & Calendar
| Permission | Risk | Description |
|------------|------|-------------|
| `READ_CONTACTS` | High | Read contact list |
| `WRITE_CONTACTS` | High | Modify contacts |
| `GET_ACCOUNTS` | Medium | List device accounts |
| `READ_CALENDAR` | Medium | Read calendar events |
| `WRITE_CALENDAR` | Medium | Modify calendar |

#### Phone & SMS
| Permission | Risk | Description |
|------------|------|-------------|
| `READ_PHONE_STATE` | Medium | Phone number, IMEI |
| `READ_PHONE_NUMBERS` | Medium | Phone numbers |
| `CALL_PHONE` | High | Make phone calls |
| `READ_CALL_LOG` | Very High | Read call history |
| `WRITE_CALL_LOG` | Very High | Modify call history |
| `ADD_VOICEMAIL` | Medium | Add voicemail |
| `USE_SIP` | Medium | SIP calling |
| `READ_SMS` | Very High | Read text messages |
| `SEND_SMS` | Very High | Send text messages |
| `RECEIVE_SMS` | Very High | Intercept incoming SMS |
| `RECEIVE_MMS` | Very High | Intercept incoming MMS |
| `RECEIVE_WAP_PUSH` | High | Receive WAP push |

#### Storage
| Permission | Risk | Description |
|------------|------|-------------|
| `READ_EXTERNAL_STORAGE` | Medium | Read shared storage |
| `WRITE_EXTERNAL_STORAGE` | Medium | Write shared storage |
| `READ_MEDIA_IMAGES` | Medium | Read photos |
| `READ_MEDIA_VIDEO` | Medium | Read videos |
| `READ_MEDIA_AUDIO` | Medium | Read audio files |

#### Body Sensors
| Permission | Risk | Description |
|------------|------|-------------|
| `BODY_SENSORS` | High | Heart rate, etc. |
| `ACTIVITY_RECOGNITION` | Medium | Physical activity |

#### Bluetooth (Android 12+)
| Permission | Risk | Description |
|------------|------|-------------|
| `BLUETOOTH_CONNECT` | Medium | Connect to devices |
| `BLUETOOTH_SCAN` | Medium | Discover devices |
| `BLUETOOTH_ADVERTISE` | Low | Advertise presence |

### Special Permissions (High Risk - Extra Warning)

**These require approval AND display a security warning:**

| Permission | Risk | Description | Warning |
|------------|------|-------------|---------|
| `SYSTEM_ALERT_WINDOW` | Very High | Draw over other apps | Can be used to trick users |
| `WRITE_SETTINGS` | Very High | Modify system settings | Can change device behaviour |
| `REQUEST_INSTALL_PACKAGES` | Very High | Install other apps | Can install malware |
| `REQUEST_DELETE_PACKAGES` | High | Uninstall apps | Can remove other apps |
| `BIND_ACCESSIBILITY_SERVICE` | Critical | Full screen access | Can read all screen content |
| `BIND_DEVICE_ADMIN` | Critical | Device administration | Can wipe device |
| `PACKAGE_USAGE_STATS` | High | App usage statistics | Privacy concern |
| `MANAGE_EXTERNAL_STORAGE` | Very High | All files access | Access any file |

### Blocked Permissions

These permissions cannot be used in generated apps:

| Permission | Reason |
|------------|--------|
| `BIND_INPUT_METHOD` | Requires system signature |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | High security risk |
| `BIND_VPN_SERVICE` | Requires careful review |
| `READ_LOGS` | System permission |
| `DUMP` | Debugging permission |
| `SET_DEBUG_APP` | Development only |

---

## Part 3: Permission Review UI Flow

### Before Build

1. AppForge parses the generated AndroidManifest.xml
2. Extracts all `<uses-permission>` declarations
3. Categorises each permission by risk level
4. Displays permission review screen:
   - Green checkmarks for Normal permissions
   - Orange warnings for Dangerous permissions (must acknowledge)
   - Red warnings for Special permissions (must acknowledge + reason)
   - Blocked permissions shown with error (cannot proceed)

### User Approval Process

For Dangerous permissions:
```
┌─────────────────────────────────────────┐
│ ⚠️ Permission Review Required           │
├─────────────────────────────────────────┤
│ This app requests these permissions:    │
│                                         │
│ 🟢 INTERNET - Normal                    │
│ 🟠 CAMERA - Dangerous                   │
│    Take photos and videos               │
│    [ ] I understand this permission     │
│                                         │
│ 🟠 RECORD_AUDIO - Dangerous             │
│    Record audio                         │
│    [ ] I understand this permission     │
│                                         │
│ [Cancel]              [Build with ✓]    │
└─────────────────────────────────────────┘
```

For Special permissions:
```
┌─────────────────────────────────────────┐
│ 🔴 HIGH-RISK PERMISSION                 │
├─────────────────────────────────────────┤
│ SYSTEM_ALERT_WINDOW                     │
│                                         │
│ This permission allows the app to draw  │
│ over other apps. This can be misused to │
│ trick you into tapping on hidden        │
│ elements.                               │
│                                         │
│ Why does your app need this?            │
│ [Enter justification________________]   │
│                                         │
│ [ ] I understand the risk and have      │
│     verified this is necessary          │
│                                         │
│ [Cancel]              [Accept Risk]     │
└─────────────────────────────────────────┘
```

---

## Part 4: Implementation Status

| Feature | Status |
|---------|--------|
| AppForge permission declarations | ✅ Implemented |
| Permission rationale UI | ✅ Implemented |
| Generated app manifest parsing | ✅ Implemented |
| Permission categorisation | ✅ Implemented |
| Review screen before build | ✅ Implemented |
| Dangerous permission approval | ✅ Implemented |
| Special permission warnings | ✅ Implemented |
| Blocked permission detection | ✅ Implemented |

---

## References

- [Android Permissions Overview](https://developer.android.com/guide/topics/permissions/overview)
- [Dangerous Permissions](https://developer.android.com/guide/topics/permissions/overview#dangerous_permissions)
- [Special Permissions](https://developer.android.com/guide/topics/permissions/overview#special_permissions)
