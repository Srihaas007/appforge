package com.appforge.compiler.api

import com.appforge.core.common.AppForgeError
import com.appforge.core.common.Result
import com.appforge.core.models.SignatureVerification
import com.appforge.core.models.SigningKeyInfo
import java.io.File

/**
 * Interface for signing APKs with v2/v3 signature schemes.
 * 
 * Uses Android's apksig library which:
 * - Runs entirely in Java/Kotlin (no native binaries)
 * - Supports APK Signature Scheme v2, v3, and v4
 * - Integrates with Android Keystore for key protection
 * 
 * Security requirements:
 * - Keys are stored in Android Keystore (hardware-backed when available)
 * - Key material never leaves the secure element
 * - User authentication may be required for key access
 */
interface ApkSigner {
    /**
     * Sign an APK with the specified key.
     * 
     * @param inputApk Aligned, unsigned APK
     * @param outputApk Signed APK output path
     * @param keyAlias Alias of key in Android Keystore
     * @param options Signing options
     * @return Signed APK file
     */
    suspend fun sign(
        inputApk: File,
        outputApk: File,
        keyAlias: String,
        options: SigningOptions = SigningOptions()
    ): Result<File, AppForgeError>

    /**
     * Verify an APK's signature.
     * 
     * @param apk APK file to verify
     * @return Verification result with signer info
     */
    suspend fun verify(apk: File): Result<SignatureVerification, AppForgeError>

    /**
     * List available signing keys.
     */
    suspend fun listKeys(): Result<List<SigningKeyInfo>, AppForgeError>

    /**
     * Get info about a specific key.
     */
    suspend fun getKeyInfo(alias: String): Result<SigningKeyInfo?, AppForgeError>
}

data class SigningOptions(
    val v1SigningEnabled: Boolean = true,
    val v2SigningEnabled: Boolean = true,
    val v3SigningEnabled: Boolean = true,
    val v4SigningEnabled: Boolean = false,
    val minSdkVersion: Int = 26
)
