package com.appforge.app.keys

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.appforge.app.ai.generation.GenLog
import java.io.File
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** At-rest encryption for key files: AES-256-GCM with a non-exportable AndroidKeyStore key. */
class AndroidKeystoreWrapper(private val alias: String = WRAP_ALIAS) : KeyWrapper {
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    override fun wrap(plain: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val iv = c.iv
        return byteArrayOf(iv.size.toByte()) + iv + c.doFinal(plain)
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        val n = wrapped[0].toInt()
        val iv = wrapped.copyOfRange(1, 1 + n)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return c.doFinal(wrapped, 1 + n, wrapped.size - 1 - n)
    }

    companion object { const val WRAP_ALIAS = "appforge_keyvault_wrap" }
}

/**
 * Which key signs a project, and the backup/restore entry points used by the UI.
 *
 * Order for a project's alias `appforge_<projectId>`:
 *  1. an exportable key in the vault with that alias;
 *  2. a pre-0.1.10 AndroidKeyStore key with that alias ("locked": works, can't be backed up);
 *  3. an exportable key restored from a backup for the same package (after reinstalling AppForge,
 *     the project id is new but the package is the same) — adopted under the new alias;
 *  4. otherwise a new exportable key.
 */
class SigningKeys(context: Context) {
    val vault = SigningKeyVault(File(context.filesDir, "signing-keys"), AndroidKeystoreWrapper())

    class Resolved(val alias: String, val privateKey: PrivateKey, val certificate: X509Certificate, val exportable: Boolean)

    fun aliasFor(projectId: String) = "appforge_$projectId"

    fun lockedAliases(): Set<String> {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return ks.aliases().toList().filter { it.startsWith("appforge_") && it != AndroidKeystoreWrapper.WRAP_ALIAS }.toSet()
    }

    fun hasLockedKey(alias: String): Boolean {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return ks.containsAlias(alias) && alias != AndroidKeystoreWrapper.WRAP_ALIAS
    }

    fun resolveForBuild(projectId: String, packageName: String, appName: String): Resolved {
        val alias = aliasFor(projectId)
        vault.get(alias)?.let {
            GenLog.i("Signing key: reusing $alias (backup-able) sha256=${it.sha256Fingerprint().take(23)}…")
            return Resolved(alias, it.privateKey(), it.certificate(), true)
        }
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (ks.containsAlias(alias)) {
            GenLog.i("Signing key: reusing $alias (pre-0.1.10 Android Keystore key, can't be backed up)")
            return Resolved(alias, ks.getKey(alias, null) as PrivateKey, ks.getCertificate(alias) as X509Certificate, false)
        }
        vault.findByPackage(packageName)?.let { restored ->
            val adopted = restored.copy(alias = alias, projectId = projectId, appName = appName)
            vault.put(adopted)
            GenLog.i("Signing key: using the restored key for $packageName (from ${restored.alias}) as $alias " +
                "sha256=${adopted.sha256Fingerprint().take(23)}…")
            return Resolved(alias, adopted.privateKey(), adopted.certificate(), true)
        }
        val created = SigningKeyEntry.generate(alias, projectId, packageName, appName)
        vault.put(created)
        GenLog.i("Signing key: created $alias (first build of this project, backup-able) sha256=${created.sha256Fingerprint().take(23)}…")
        return Resolved(alias, created.privateKey(), created.certificate(), true)
    }

    /**
     * Gives a project with a locked (pre-0.1.10) key a new backup-able key. The NEXT build is
     * signed with it, so Android will refuse it as an update of the copy that's installed now:
     * that copy has to be uninstalled first (its data is lost). The old Keystore key is kept.
     */
    fun switchToExportable(projectId: String, packageName: String, appName: String): SigningKeyEntry {
        val alias = aliasFor(projectId)
        vault.get(alias)?.let { return it }
        val created = SigningKeyEntry.generate(alias, projectId, packageName, appName)
        vault.put(created)
        GenLog.i("Signing key: $alias switched to a new backup-able key sha256=${created.sha256Fingerprint().take(23)}…")
        return created
    }

    fun lockedFingerprint(alias: String): String? = runCatching {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getCertificate(alias) as? X509Certificate)?.let { SigningKeyEntry.fingerprint(it.encoded) }
    }.getOrNull()
}
