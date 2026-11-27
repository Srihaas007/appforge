package com.appforge.app.permissions

import java.io.File

/**
 * Parses a generated app's AndroidManifest.xml and classifies every
 * permission by risk level. Dangerous and special permissions require
 * explicit user approval before build/install.
 *
 * See docs/security/permission-matrix.md Part 2.
 */
class GeneratedAppPermissionReviewer {

    enum class RiskLevel {
        NORMAL,
        DANGEROUS,
        SPECIAL,
        BLOCKED
    }

    data class ManifestPermission(
        val name: String,
        val shortName: String,
        val riskLevel: RiskLevel,
        val description: String,
        val approved: Boolean = false
    )

    data class ReviewResult(
        val permissions: List<ManifestPermission>,
        val hasBlocked: Boolean,
        val needsApproval: Boolean
    ) {
        val dangerousCount: Int get() = permissions.count { it.riskLevel == RiskLevel.DANGEROUS }
        val specialCount: Int get() = permissions.count { it.riskLevel == RiskLevel.SPECIAL }
        val blockedCount: Int get() = permissions.count { it.riskLevel == RiskLevel.BLOCKED }

        fun canProceed(approved: Set<String>): Boolean {
            if (hasBlocked) return false
            return permissions
                .filter { it.riskLevel == RiskLevel.DANGEROUS || it.riskLevel == RiskLevel.SPECIAL }
                .all { it.name in approved }
        }
    }

    fun reviewManifest(manifestFile: File): ReviewResult {
        if (!manifestFile.exists()) {
            return ReviewResult(emptyList(), hasBlocked = false, needsApproval = false)
        }
        return reviewManifestText(manifestFile.readText())
    }

    fun reviewManifestText(xml: String): ReviewResult {
        val names = PERMISSION_REGEX.findAll(xml)
            .map { it.groupValues[1].trim() }
            .distinct()
            .toList()

        val permissions = names.map { fullName ->
            val short = fullName.substringAfterLast('.')
            val (level, description) = classify(fullName)
            ManifestPermission(
                name = fullName,
                shortName = short,
                riskLevel = level,
                description = description
            )
        }.sortedBy { riskOrder(it.riskLevel) }

        return ReviewResult(
            permissions = permissions,
            hasBlocked = permissions.any { it.riskLevel == RiskLevel.BLOCKED },
            needsApproval = permissions.any {
                it.riskLevel == RiskLevel.DANGEROUS || it.riskLevel == RiskLevel.SPECIAL
            }
        )
    }

    private fun classify(permission: String): Pair<RiskLevel, String> {
        val short = permission.substringAfterLast('.')
        BLOCKED[short]?.let { return RiskLevel.BLOCKED to it }
        BLOCKED[permission]?.let { return RiskLevel.BLOCKED to it }
        SPECIAL[short]?.let { return RiskLevel.SPECIAL to it }
        SPECIAL[permission]?.let { return RiskLevel.SPECIAL to it }
        DANGEROUS[short]?.let { return RiskLevel.DANGEROUS to it }
        DANGEROUS[permission]?.let { return RiskLevel.DANGEROUS to it }
        NORMAL[short]?.let { return RiskLevel.NORMAL to it }
        NORMAL[permission]?.let { return RiskLevel.NORMAL to it }
        // Unknown custom permissions treated as dangerous for safety
        return RiskLevel.DANGEROUS to "Unknown permission — review carefully before approving"
    }

    private fun riskOrder(level: RiskLevel): Int = when (level) {
        RiskLevel.BLOCKED -> 0
        RiskLevel.SPECIAL -> 1
        RiskLevel.DANGEROUS -> 2
        RiskLevel.NORMAL -> 3
    }

    companion object {
        private val PERMISSION_REGEX =
            Regex("""<uses-permission[^>]*android:name\s*=\s*["']([^"']+)["']""")

        private val NORMAL = mapOf(
            "INTERNET" to "Access the internet",
            "ACCESS_NETWORK_STATE" to "Check network connectivity",
            "ACCESS_WIFI_STATE" to "Check Wi‑Fi status",
            "BLUETOOTH" to "Basic Bluetooth access",
            "BLUETOOTH_ADMIN" to "Manage Bluetooth",
            "NFC" to "Near-field communication",
            "VIBRATE" to "Vibration feedback",
            "WAKE_LOCK" to "Keep the device awake briefly",
            "RECEIVE_BOOT_COMPLETED" to "Start after device reboot",
            "FOREGROUND_SERVICE" to "Run a visible background task",
            "FOREGROUND_SERVICE_DATA_SYNC" to "Sync data in the background",
            "SET_ALARM" to "Schedule alarms",
            "USE_BIOMETRIC" to "Use fingerprint or face unlock",
            "USE_FINGERPRINT" to "Use fingerprint unlock"
        )

        private val DANGEROUS = mapOf(
            "ACCESS_FINE_LOCATION" to "Precise GPS location",
            "ACCESS_COARSE_LOCATION" to "Approximate location",
            "ACCESS_BACKGROUND_LOCATION" to "Location while the app is not visible",
            "CAMERA" to "Take photos and videos",
            "RECORD_AUDIO" to "Record audio from the microphone",
            "READ_CONTACTS" to "Read your contacts",
            "WRITE_CONTACTS" to "Modify your contacts",
            "GET_ACCOUNTS" to "List accounts on the device",
            "READ_CALENDAR" to "Read calendar events",
            "WRITE_CALENDAR" to "Modify calendar events",
            "READ_PHONE_STATE" to "Read phone status and identifiers",
            "READ_PHONE_NUMBERS" to "Read phone numbers",
            "CALL_PHONE" to "Place phone calls",
            "READ_CALL_LOG" to "Read call history",
            "WRITE_CALL_LOG" to "Modify call history",
            "ADD_VOICEMAIL" to "Add voicemail",
            "USE_SIP" to "SIP calling",
            "READ_SMS" to "Read text messages",
            "SEND_SMS" to "Send text messages",
            "RECEIVE_SMS" to "Receive text messages",
            "RECEIVE_MMS" to "Receive MMS messages",
            "RECEIVE_WAP_PUSH" to "Receive WAP push messages",
            "READ_EXTERNAL_STORAGE" to "Read shared storage",
            "WRITE_EXTERNAL_STORAGE" to "Write shared storage",
            "READ_MEDIA_IMAGES" to "Read photos",
            "READ_MEDIA_VIDEO" to "Read videos",
            "READ_MEDIA_AUDIO" to "Read audio files",
            "BODY_SENSORS" to "Read body sensor data",
            "ACTIVITY_RECOGNITION" to "Detect physical activity",
            "BLUETOOTH_CONNECT" to "Connect to Bluetooth devices",
            "BLUETOOTH_SCAN" to "Discover Bluetooth devices",
            "BLUETOOTH_ADVERTISE" to "Advertise over Bluetooth",
            "POST_NOTIFICATIONS" to "Show notifications"
        )

        private val SPECIAL = mapOf(
            "SYSTEM_ALERT_WINDOW" to "Draw over other apps — can be used to trick users",
            "WRITE_SETTINGS" to "Modify system settings",
            "REQUEST_INSTALL_PACKAGES" to "Install other apps",
            "REQUEST_DELETE_PACKAGES" to "Uninstall apps",
            "BIND_ACCESSIBILITY_SERVICE" to "Full screen content access",
            "BIND_DEVICE_ADMIN" to "Device administration (can wipe device)",
            "PACKAGE_USAGE_STATS" to "Read app usage statistics",
            "MANAGE_EXTERNAL_STORAGE" to "Access all files on the device",
            "SCHEDULE_EXACT_ALARM" to "Schedule exact alarms",
            "QUERY_ALL_PACKAGES" to "See all installed apps"
        )

        private val BLOCKED = mapOf(
            "BIND_INPUT_METHOD" to "Requires system signature — not allowed in generated apps",
            "BIND_NOTIFICATION_LISTENER_SERVICE" to "Blocked for security — can read all notifications",
            "BIND_VPN_SERVICE" to "Blocked — VPN services need careful review outside AppForge",
            "READ_LOGS" to "System permission — not grantable to third-party apps",
            "DUMP" to "Debugging permission — not allowed",
            "SET_DEBUG_APP" to "Development-only permission — not allowed"
        )
    }
}
