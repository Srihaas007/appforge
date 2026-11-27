package com.appforge.compiler.api

import com.appforge.core.common.AppForgeError
import com.appforge.core.common.Result
import kotlinx.coroutines.flow.Flow
import java.io.File

/**
 * Interface for installing APKs on the device.
 * 
 * Uses Android PackageInstaller API which:
 * - ALWAYS requires user confirmation (no silent installs)
 * - Shows system install dialog with package details
 * - Returns result via callback/intent
 * 
 * Security requirements:
 * - User MUST approve every installation
 * - Generated apps are independent of AppForge
 * - Apps are installed with normal user permissions
 */
interface ApkInstaller {
    /**
     * Request APK installation with user confirmation.
     * 
     * This will trigger the system PackageInstaller UI which the user
     * must explicitly approve. The flow emits progress and final result.
     * 
     * @param apk Signed APK file to install
     * @param options Installation options
     * @return Flow of installation events
     */
    fun install(apk: File, options: InstallOptions = InstallOptions()): Flow<InstallEvent>

    /**
     * Check if an app is installed.
     * 
     * @param packageName Package name to check
     * @return true if installed
     */
    suspend fun isInstalled(packageName: String): Boolean

    /**
     * Get installed app version info.
     * 
     * @param packageName Package name to query
     * @return Version info if installed
     */
    suspend fun getInstalledVersion(packageName: String): Result<InstalledAppInfo?, AppForgeError>

    /**
     * Launch an installed app.
     * 
     * @param packageName Package name to launch
     * @return true if launched successfully
     */
    suspend fun launchApp(packageName: String): Result<Boolean, AppForgeError>
}

data class InstallOptions(
    val replaceExisting: Boolean = true,
    val grantRuntimePermissions: Boolean = false
)

sealed class InstallEvent {
    data class Pending(val sessionId: Int) : InstallEvent()
    data class Progress(val progress: Float) : InstallEvent()
    object AwaitingUserApproval : InstallEvent()
    data class Success(val packageName: String) : InstallEvent()
    data class Failure(val error: AppForgeError, val errorCode: Int) : InstallEvent()
    object Cancelled : InstallEvent()
}

data class InstalledAppInfo(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val firstInstallTime: Long,
    val lastUpdateTime: Long
)
