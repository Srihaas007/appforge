package com.appforge.app.keys

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * On a real Android runtime: software key generation + DER certificate, AndroidKeyStore at-rest
 * wrapping, PBKDF2/AES-GCM backup, and restore into an empty vault. Uses its own directory and
 * wrapping alias, so the real vault (files/signing-keys) is never touched.
 */
@RunWith(AndroidJUnit4::class)
class KeyVaultOnDeviceTest {
    @Test
    fun exportWipeImportRestoresSameKey() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(ctx.cacheDir, "keyvault-test").apply { deleteRecursively() }
        val wrapper = AndroidKeystoreWrapper("appforge_keyvault_wrap_test")
        val vault = SigningKeyVault(dir, wrapper)
        val e = SigningKeyEntry.generate("appforge_t1", "t1", "com.appforge.generated.test", "Test")
        vault.put(e)
        assertFalse(File(dir, "appforge_t1.key").readText(Charsets.ISO_8859_1).contains("generated.test"))
        assertEquals(e, vault.get("appforge_t1"))

        val pw = "on-device-pass".toCharArray()
        val backup = KeyBackupCodec.encrypt(vault.list(), pw.copyOf())
        dir.deleteRecursively()                                   // "uninstall"
        assertNull(vault.get("appforge_t1"))

        val report = vault.import(KeyBackupCodec.decrypt(backup, pw.copyOf()).keys)
        assertEquals(1, report.added.size)
        assertEquals(e.sha256Fingerprint(), vault.get("appforge_t1")!!.sha256Fingerprint())
        dir.deleteRecursively()
    }
}
