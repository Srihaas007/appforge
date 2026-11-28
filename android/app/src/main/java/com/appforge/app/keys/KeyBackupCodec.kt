package com.appforge.app.keys

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-protected signing-key backup file (".afkeys").
 *
 * Format (UTF-8 JSON):
 *   { "format": "appforge-key-backup", "version": 1, "kdf": "PBKDF2WithHmacSHA256",
 *     "iterations": 310000, "salt": b64(16), "iv": b64(12), "data": b64(AES-256-GCM ciphertext+tag) }
 * The AES key is PBKDF2-HMAC-SHA256(password, salt, iterations). The header fields are bound to
 * the ciphertext as GCM associated data, so changing any of them (or any ciphertext byte) makes
 * decryption fail. The password is never stored or logged; callers should wipe their CharArray.
 */
object KeyBackupCodec {
    const val FORMAT = "appforge-key-backup"
    const val VERSION = 1
    const val KDF = "PBKDF2WithHmacSHA256"
    const val DEFAULT_ITERATIONS = 310_000
    const val MIN_PASSWORD_LENGTH = 8
    private const val MIN_ITERATIONS = 100_000
    private const val MAX_ITERATIONS = 5_000_000

    class BackupException(message: String, cause: Throwable? = null) : Exception(message, cause)

    @Serializable
    data class Envelope(
        val format: String,
        val version: Int,
        val kdf: String,
        val iterations: Int,
        val salt: String,
        val iv: String,
        val data: String
    )

    @Serializable
    data class Payload(
        val createdAt: Long,
        val appForgeVersion: String = "",
        val keys: List<SigningKeyEntry>
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encrypt(
        keys: List<SigningKeyEntry>,
        password: CharArray,
        appForgeVersion: String = "",
        now: Long = System.currentTimeMillis(),
        iterations: Int = DEFAULT_ITERATIONS
    ): ByteArray {
        if (password.size < MIN_PASSWORD_LENGTH) throw BackupException("Use a password of at least $MIN_PASSWORD_LENGTH characters")
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val b64 = Base64.getEncoder()
        val saltB64 = b64.encodeToString(salt)
        val key = derive(password, salt, iterations)
        val plain = json.encodeToString(Payload(now, appForgeVersion, keys)).toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(aad(VERSION, KDF, iterations, saltB64))
        val ct = cipher.doFinal(plain)
        plain.fill(0); key.fill(0)
        val env = Envelope(FORMAT, VERSION, KDF, iterations, saltB64, b64.encodeToString(iv), b64.encodeToString(ct))
        return json.encodeToString(env).toByteArray(Charsets.UTF_8)
    }

    /** @throws BackupException on a wrong password, a changed/damaged file, or a file that isn't a backup. */
    fun decrypt(file: ByteArray, password: CharArray): Payload {
        val env = try {
            json.decodeFromString<Envelope>(String(file, Charsets.UTF_8))
        } catch (e: Exception) {
            throw BackupException("This isn't an AppForge key backup file", e)
        }
        if (env.format != FORMAT) throw BackupException("This isn't an AppForge key backup file")
        if (env.version != VERSION) throw BackupException("Unsupported backup version ${env.version}; update AppForge")
        if (env.kdf != KDF || env.iterations !in MIN_ITERATIONS..MAX_ITERATIONS) throw BackupException("Unsupported or unsafe backup settings")
        val d = Base64.getDecoder()
        val (salt, iv, ct) = try {
            Triple(d.decode(env.salt), d.decode(env.iv), d.decode(env.data))
        } catch (e: IllegalArgumentException) {
            throw BackupException("The backup file is damaged", e)
        }
        if (salt.size < 16 || iv.size != 12) throw BackupException("The backup file is damaged")
        val key = derive(password, salt, env.iterations)
        val plain = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
            cipher.updateAAD(aad(env.version, env.kdf, env.iterations, env.salt))
            cipher.doFinal(ct)
        } catch (e: AEADBadTagException) {
            throw BackupException("Wrong password, or the backup file was changed or damaged", e)
        } catch (e: javax.crypto.BadPaddingException) {
            throw BackupException("Wrong password, or the backup file was changed or damaged", e)
        } finally {
            key.fill(0)
        }
        return try {
            json.decodeFromString<Payload>(String(plain, Charsets.UTF_8))
        } catch (e: Exception) {
            throw BackupException("The backup file is damaged", e)
        } finally {
            plain.fill(0)
        }
    }

    private fun aad(version: Int, kdf: String, iterations: Int, saltB64: String) =
        "$FORMAT|$version|$kdf|$iterations|$saltB64".toByteArray(Charsets.UTF_8)

    private fun derive(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            return SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
