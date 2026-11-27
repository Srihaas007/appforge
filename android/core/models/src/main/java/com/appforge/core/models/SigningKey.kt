package com.appforge.core.models

import kotlinx.serialization.Serializable

/**
 * Metadata about a signing key stored in the Android Keystore.
 * The actual key material is never exposed - only the alias for keystore access.
 */
@Serializable
data class SigningKeyInfo(
    val alias: String,
    val createdAt: Long,
    val algorithm: String = "RSA",
    val keySize: Int = 2048,
    val validity: KeyValidity,
    val certificateInfo: CertificateInfo
)

@Serializable
data class KeyValidity(
    val notBefore: Long,
    val notAfter: Long
)

@Serializable
data class CertificateInfo(
    val commonName: String,
    val organization: String? = null,
    val organizationUnit: String? = null,
    val country: String? = null,
    val sha256Fingerprint: String
)

/**
 * Request to create a new signing key.
 */
@Serializable
data class CreateKeyRequest(
    val alias: String,
    val commonName: String,
    val organization: String? = null,
    val validityYears: Int = 25,
    val keySize: Int = 2048
)

/**
 * APK signature verification result.
 */
@Serializable
data class SignatureVerification(
    val isValid: Boolean,
    val signerCertificates: List<CertificateInfo>,
    val schemeVersions: List<Int>,
    val errors: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
)
