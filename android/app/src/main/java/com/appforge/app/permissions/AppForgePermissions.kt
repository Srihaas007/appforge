package com.appforge.app.permissions

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/**
 * AppForge host-app permissions with plain-English rationales
 * shown before each request.
 *
 * See docs/security/permission-matrix.md Part 1.
 */
object AppForgePermissions {

    data class PermissionInfo(
        val permission: String,
        val title: String,
        val rationale: String,
        val riskLevel: RiskLevel,
        /** True if this permission needs a runtime request on current API. */
        val requiresRuntimeRequest: Boolean
    )

    enum class RiskLevel { NORMAL, DANGEROUS, SPECIAL }

    fun hostPermissions(): List<PermissionInfo> = buildList {
        add(
            PermissionInfo(
                permission = Manifest.permission.INTERNET,
                title = "Internet access",
                rationale = "Needed to talk to the AI provider you choose (ChatGPT or OpenRouter). " +
                    "AppForge does not send your data to any AppForge server — we don't have one.",
                riskLevel = RiskLevel.NORMAL,
                requiresRuntimeRequest = false
            )
        )
        add(
            PermissionInfo(
                permission = "android.permission.REQUEST_INSTALL_PACKAGES",
                title = "Install apps",
                rationale = "Needed so AppForge can install the APKs you build. " +
                    "Android will still show a system confirmation before any install.",
                riskLevel = RiskLevel.SPECIAL,
                requiresRuntimeRequest = false // special permission via settings intent
            )
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(
                PermissionInfo(
                    permission = Manifest.permission.POST_NOTIFICATIONS,
                    title = "Notifications",
                    rationale = "Used to show build progress, completion, and error alerts " +
                        "while a project is compiling on your device.",
                    riskLevel = RiskLevel.DANGEROUS,
                    requiresRuntimeRequest = true
                )
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            add(
                PermissionInfo(
                    permission = Manifest.permission.FOREGROUND_SERVICE,
                    title = "Background builds",
                    rationale = "Lets AppForge keep a build running if you switch away briefly. " +
                        "A visible notification is shown while a build is active.",
                    riskLevel = RiskLevel.NORMAL,
                    requiresRuntimeRequest = false
                )
            )
        }
        add(
            PermissionInfo(
                permission = Manifest.permission.USE_BIOMETRIC,
                title = "Biometric unlock",
                rationale = "Optional. Used only if you enable app lock on your local profile " +
                    "so fingerprint or face unlock can protect AppForge.",
                riskLevel = RiskLevel.NORMAL,
                requiresRuntimeRequest = false
            )
        )
    }

    fun runtimePermissionsNeedingGrant(context: Context): List<PermissionInfo> {
        return hostPermissions().filter { info ->
            info.requiresRuntimeRequest &&
                ContextCompat.checkSelfPermission(context, info.permission) !=
                PackageManager.PERMISSION_GRANTED
        }
    }

    fun isGranted(context: Context, permission: String): Boolean {
        return ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
    }
}
