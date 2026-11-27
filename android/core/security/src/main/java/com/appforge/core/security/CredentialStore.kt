package com.appforge.core.security

import com.appforge.core.common.AppForgeError
import com.appforge.core.common.Result
import com.appforge.core.models.CreateKeyRequest
import com.appforge.core.models.SigningKeyInfo

/**
 * Secure storage for signing keys and credentials.
 * 
 * Implementation uses Android Keystore which provides:
 * - Hardware-backed key storage (when available)
 * - Keys that never leave the secure element
 * - Optional biometric authentication for key access
 * 
 * Security requirements:
 * - No hardcoded keys
 * - Keys protected by user authentication when possible
 * - Keys bound to device (non-exportable by default)
 */
interface CredentialStore {
    /**
     * Generate a new signing key pair in the Android Keystore.
     * 
     * @param request Key creation parameters
     * @return Info about the created key
     */
    suspend fun createSigningKey(request: CreateKeyRequest): Result<SigningKeyInfo, AppForgeError>

    /**
     * List all signing keys in the keystore.
     */
    suspend fun listSigningKeys(): Result<List<SigningKeyInfo>, AppForgeError>

    /**
     * Get info about a specific key.
     */
    suspend fun getSigningKey(alias: String): Result<SigningKeyInfo?, AppForgeError>

    /**
     * Delete a signing key.
     * WARNING: This will prevent future updates to any apps signed with this key!
     */
    suspend fun deleteSigningKey(alias: String): Result<Unit, AppForgeError>

    /**
     * Check if a key exists.
     */
    suspend fun hasSigningKey(alias: String): Boolean

    /**
     * Check if the keystore has hardware-backed storage.
     */
    suspend fun isHardwareBacked(): Boolean
}

/**
 * Secure storage for API credentials (future AI provider keys).
 * Uses EncryptedSharedPreferences or similar secure storage.
 */
interface SecurePreferences {
    /**
     * Store a credential securely.
     */
    suspend fun putCredential(key: String, value: String): Result<Unit, AppForgeError>

    /**
     * Retrieve a credential.
     */
    suspend fun getCredential(key: String): Result<String?, AppForgeError>

    /**
     * Delete a credential.
     */
    suspend fun deleteCredential(key: String): Result<Unit, AppForgeError>

    /**
     * Check if a credential exists.
     */
    suspend fun hasCredential(key: String): Boolean

    /**
     * List all stored credential keys (not values).
     */
    suspend fun listCredentialKeys(): Result<List<String>, AppForgeError>
}
