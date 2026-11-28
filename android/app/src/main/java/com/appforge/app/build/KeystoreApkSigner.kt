package com.appforge.app.build

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import com.android.apksig.ApkSigner
import com.android.apksig.apk.ApkFormatException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.Date
import javax.security.auth.x500.X500Principal

/**
 * APK signer using Android Keystore and apksig library.
 * 
 * Security:
 * - Keys are stored in Android Keystore (hardware-backed when available)
 * - Key material never leaves the secure element
 * - Supports APK Signature Scheme v2 and v3
 */
class KeystoreApkSigner(private val context: Context) {
    
    data class SignResult(
        val success: Boolean,
        val signedApk: File?,
        val error: String?
    )
    
    suspend fun sign(
        inputApk: File,
        outputApk: File,
        keyAlias: String
    ): SignResult = withContext(Dispatchers.IO) {
        
        try {
            Log.d(TAG, "Signing APK with key: $keyAlias")
            
            val keyStore = KeyStore.getInstance("AndroidKeyStore")
            keyStore.load(null)
            
            if (!keyStore.containsAlias(keyAlias)) {
                return@withContext SignResult(
                    success = false,
                    signedApk = null,
                    error = "Signing key not found: $keyAlias"
                )
            }
            
            val privateKey = keyStore.getKey(keyAlias, null) as PrivateKey
            val certificate = keyStore.getCertificate(keyAlias) as X509Certificate
            signWith(inputApk, outputApk, privateKey, certificate)
        } catch (e: Exception) {
            Log.e(TAG, "Signing failed", e)
            SignResult(false, null, e.message ?: "Signing failed")
        }
    }

    /** Signs with an explicit key (0.1.10+: exportable keys from SigningKeyVault). */
    suspend fun sign(
        inputApk: File,
        outputApk: File,
        privateKey: PrivateKey,
        certificate: X509Certificate
    ): SignResult = withContext(Dispatchers.IO) { signWith(inputApk, outputApk, privateKey, certificate) }

    private fun signWith(
        inputApk: File,
        outputApk: File,
        privateKey: PrivateKey,
        certificate: X509Certificate
    ): SignResult {
        return try {
            val signerConfig = ApkSigner.SignerConfig.Builder(
                "CERT",
                privateKey,
                listOf(certificate)
            ).build()
            
            outputApk.parentFile?.mkdirs()
            
            val signer = ApkSigner.Builder(listOf(signerConfig))
                .setInputApk(inputApk)
                .setOutputApk(outputApk)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(true)
                .setMinSdkVersion(26)
                .build()
            
            signer.sign()
            
            Log.d(TAG, "APK signed successfully: ${outputApk.length()} bytes")
            
            SignResult(
                success = true,
                signedApk = outputApk,
                error = null
            )
        } catch (e: ApkFormatException) {
            Log.e(TAG, "APK format error", e)
            SignResult(
                success = false,
                signedApk = null,
                error = "Invalid APK format: ${e.message}"
            )
        } catch (e: Exception) {
            Log.e(TAG, "Signing failed", e)
            SignResult(
                success = false,
                signedApk = null,
                error = e.message ?: "Signing failed"
            )
        }
    }
    
    fun createSigningKey(alias: String) {
        Log.d(TAG, "Creating signing key: $alias")
        
        val keyPairGenerator = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_RSA,
            "AndroidKeyStore"
        )
        
        val validityStart = Date()
        val validityEnd = Date(validityStart.time + 25L * 365 * 24 * 60 * 60 * 1000) // 25 years
        
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_SIGN
        )
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA512)
            .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1)
            .setKeySize(2048)
            .setCertificateSubject(X500Principal("CN=AppForge, O=AppForge"))
            .setCertificateSerialNumber(BigInteger.valueOf(System.currentTimeMillis()))
            .setCertificateNotBefore(validityStart)
            .setCertificateNotAfter(validityEnd)
            .build()
        
        keyPairGenerator.initialize(spec)
        keyPairGenerator.generateKeyPair()
        
        Log.d(TAG, "Signing key created: $alias")
    }
    
    fun hasKey(alias: String): Boolean {
        val keyStore = KeyStore.getInstance("AndroidKeyStore")
        keyStore.load(null)
        return keyStore.containsAlias(alias)
    }
    
    companion object {
        private const val TAG = "KeystoreApkSigner"
    }
}
