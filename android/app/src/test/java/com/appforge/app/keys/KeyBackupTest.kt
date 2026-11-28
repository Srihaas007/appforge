package com.appforge.app.keys

import com.android.apksig.ApkSigner
import com.android.apksig.ApkVerifier
import com.appforge.app.share.ApkSharer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.Signature
import java.util.Base64

/** v0.1.10: exportable signing keys, the password-protected backup file, and the import rules. */
class KeyBackupTest {

    @get:Rule
    val tmp = TemporaryFolder()

    companion object {
        lateinit var chess: SigningKeyEntry
        lateinit var notes: SigningKeyEntry

        @BeforeClass @JvmStatic
        fun keys() {
            chess = SigningKeyEntry.generate("appforge_p1", "p1", "com.appforge.generated.chess", "Chess")
            notes = SigningKeyEntry.generate("appforge_p2", "p2", "com.appforge.generated.notes", "Notes")
        }
        private val PW = "correct horse battery".toCharArray()
    }

    /** Test stand-in for the AndroidKeyStore wrapper: reversible but not identity. */
    private class XorWrapper : KeyWrapper {
        override fun wrap(plain: ByteArray) = ByteArray(plain.size) { (plain[it].toInt() xor 0x5A).toByte() }
        override fun unwrap(wrapped: ByteArray) = wrap(wrapped)
    }

    @Test
    fun generatedCertificateIsValidSelfSignedAndMatchesKey() {
        val cert = chess.certificate()
        cert.checkValidity()
        cert.verify(cert.publicKey)                       // self-signed, signature valid
        assertEquals(3, cert.version)
        assertEquals("SHA256withRSA", cert.sigAlgName)
        assertTrue(cert.subjectX500Principal.name.contains("CN=AppForge"))
        assertTrue("valid ~30 years", cert.notAfter.time - System.currentTimeMillis() > 29L * 365 * 24 * 3600 * 1000)
        val sig = Signature.getInstance("SHA256withRSA")
        sig.initSign(chess.privateKey()); sig.update(byteArrayOf(1, 2, 3))
        val s = sig.sign()
        sig.initVerify(cert); sig.update(byteArrayOf(1, 2, 3))
        assertTrue(sig.verify(s))
        assertTrue(chess.sha256Fingerprint().matches(Regex("([0-9A-F]{2}:){31}[0-9A-F]{2}")))
        assertNotEquals(chess.sha256Fingerprint(), notes.sha256Fingerprint())
    }

    @Test
    fun toStringNeverContainsKeyMaterial() {
        val t = chess.toString()
        assertFalse(t.contains(chess.privateKey))
        assertFalse(t.contains(chess.privateKey.take(16)))
    }

    @Test
    fun backupRoundTripRestoresIdenticalKeys() {
        val file = KeyBackupCodec.encrypt(listOf(chess, notes), PW.copyOf(), appForgeVersion = "0.1.10")
        val text = String(file)
        assertFalse("private key must not appear in the file", text.contains(chess.privateKey.take(40)))
        assertFalse(text.contains("com.appforge.generated.chess"))   // even metadata is encrypted
        val back = KeyBackupCodec.decrypt(file, PW.copyOf())
        assertEquals(listOf(chess, notes), back.keys)
        assertEquals("0.1.10", back.appForgeVersion)
        assertEquals(chess.sha256Fingerprint(), back.keys[0].sha256Fingerprint())
        assertEquals(chess.privateKey(), back.keys[0].privateKey())
    }

    @Test
    fun sameInputEncryptsDifferentlyEachTime() {
        val a = KeyBackupCodec.encrypt(listOf(chess), PW.copyOf())
        val b = KeyBackupCodec.encrypt(listOf(chess), PW.copyOf())
        assertFalse(a.contentEquals(b))   // fresh salt + IV
    }

    @Test
    fun wrongPasswordIsRejected() {
        val file = KeyBackupCodec.encrypt(listOf(chess), PW.copyOf())
        expectBackupError("Wrong password") { KeyBackupCodec.decrypt(file, "correct horse battery!".toCharArray()) }
        expectBackupError("Wrong password") { KeyBackupCodec.decrypt(file, "x".toCharArray()) }
    }

    @Test
    fun tamperedCiphertextIsRejected() {
        val file = KeyBackupCodec.encrypt(listOf(chess), PW.copyOf())
        val obj = Json.parseToJsonElement(String(file)).jsonObject
        val ct = Base64.getDecoder().decode(obj["data"]!!.jsonPrimitive.content)
        ct[ct.size / 2] = (ct[ct.size / 2].toInt() xor 1).toByte()          // flip one bit
        val tampered = JsonObject(obj + ("data" to JsonPrimitive(Base64.getEncoder().encodeToString(ct))))
        expectBackupError("changed or damaged") { KeyBackupCodec.decrypt(tampered.toString().toByteArray(), PW.copyOf()) }
    }

    @Test
    fun tamperedHeaderIsRejected() {
        val file = KeyBackupCodec.encrypt(listOf(chess), PW.copyOf())
        val obj = Json.parseToJsonElement(String(file)).jsonObject
        val salt = Base64.getDecoder().decode(obj["salt"]!!.jsonPrimitive.content)
        salt[0] = (salt[0].toInt() xor 1).toByte()
        val badSalt = JsonObject(obj + ("salt" to JsonPrimitive(Base64.getEncoder().encodeToString(salt))))
        expectBackupError("changed or damaged") { KeyBackupCodec.decrypt(badSalt.toString().toByteArray(), PW.copyOf()) }
        val weak = JsonObject(obj + ("iterations" to JsonPrimitive(1000)))
        expectBackupError("unsafe") { KeyBackupCodec.decrypt(weak.toString().toByteArray(), PW.copyOf()) }
        val truncated = file.copyOf(file.size - 20)
        expectBackupError("") { KeyBackupCodec.decrypt(truncated, PW.copyOf()) }
    }

    @Test
    fun notABackupAndShortPasswordAreRejected() {
        expectBackupError("isn't an AppForge key backup") { KeyBackupCodec.decrypt("hello".toByteArray(), PW.copyOf()) }
        expectBackupError("isn't an AppForge key backup") {
            KeyBackupCodec.decrypt("""{"format":"zip","version":1,"kdf":"x","iterations":1,"salt":"","iv":"","data":""}""".toByteArray(), PW.copyOf())
        }
        expectBackupError("at least 8") { KeyBackupCodec.encrypt(listOf(chess), "short".toCharArray()) }
    }

    @Test
    fun vaultStoresEncryptedAndImportFollowsTheRules() {
        val dir = tmp.newFolder("signing-keys")
        val vault = SigningKeyVault(dir, XorWrapper())
        vault.put(chess)
        assertFalse("stored wrapped, not as plain JSON",
            File(dir, "appforge_p1.key").readText(Charsets.ISO_8859_1).contains("generated.chess"))
        assertEquals(chess, vault.get("appforge_p1"))

        // Simulate "uninstall AppForge": a fresh, empty vault restores from the backup file.
        val backup = KeyBackupCodec.encrypt(vault.list() + notes, PW.copyOf())
        val fresh = SigningKeyVault(tmp.newFolder("after-reinstall"), XorWrapper())
        val r1 = fresh.import(KeyBackupCodec.decrypt(backup, PW.copyOf()).keys)
        assertEquals(2, r1.added.size)
        assertEquals(chess.sha256Fingerprint(), fresh.get("appforge_p1")!!.sha256Fingerprint())
        assertEquals(notes, fresh.findByPackage("com.appforge.generated.notes"))

        // Importing again: already present, nothing overwritten.
        val r2 = fresh.import(listOf(chess, notes))
        assertEquals(0, r2.added.size); assertEquals(2, r2.alreadyPresent.size)

        // A DIFFERENT key for an alias that exists is a conflict and is not written.
        val other = SigningKeyEntry.generate("appforge_p1", "p1", "com.appforge.generated.chess", "Chess")
        val r3 = fresh.import(listOf(other))
        assertEquals(1, r3.conflicts.size)
        assertEquals(chess.sha256Fingerprint(), fresh.get("appforge_p1")!!.sha256Fingerprint())

        // Alias held by a pre-0.1.10 (locked) Keystore key: conflict.
        val r4 = SigningKeyVault(tmp.newFolder("locked"), XorWrapper()).import(listOf(chess), lockedAliases = setOf("appforge_p1"))
        assertEquals(1, r4.conflicts.size)

        // A private key that doesn't match its certificate is refused.
        val franken = chess.copy(alias = "appforge_p9", privateKey = notes.privateKey)
        val r5 = fresh.import(listOf(franken))
        assertEquals(1, r5.conflicts.size); assertNull(fresh.get("appforge_p9"))
        assertTrue(r3.summary().contains("skipped"))
    }

    @Test
    fun unreadableKeyFileIsTreatedAsMissing() {
        val dir = tmp.newFolder("k")
        File(dir, "appforge_p1.key").writeBytes(byteArrayOf(1, 2, 3))
        val vault = SigningKeyVault(dir, XorWrapper())
        assertNull(vault.get("appforge_p1"))
        assertEquals(1, vault.import(listOf(chess)).added.size)   // replaced by the backup copy
    }

    /** Proves an APK signed with the restored key carries the very same certificate (= installs as an update). */
    @Test
    fun apkSignedWithRestoredKeyHasSameSignerCertificate() {
        val input = listOf(File("../../docs/testing/evidence/generated-app.apk"), File("docs/testing/evidence/generated-app.apk"))
            .firstOrNull { it.isFile }
        assumeTrue("evidence APK not found", input != null)
        fun signWith(e: SigningKeyEntry, out: File): ByteArray {
            ApkSigner.Builder(listOf(ApkSigner.SignerConfig.Builder("CERT", e.privateKey(), listOf(e.certificate())).build()))
                .setInputApk(input!!).setOutputApk(out).setMinSdkVersion(26)
                .setV1SigningEnabled(true).setV2SigningEnabled(true).setV3SigningEnabled(true)
                .build().sign()
            val v = ApkVerifier.Builder(out).setMinCheckedPlatformVersion(26).build().verify()
            assertTrue("verifies: ${v.errors}", v.isVerified)
            return v.signerCertificates.single().encoded
        }
        val before = signWith(chess, tmp.newFile("before.apk"))
        val restored = KeyBackupCodec.decrypt(KeyBackupCodec.encrypt(listOf(chess), PW.copyOf()), PW.copyOf()).keys.single()
        val after = signWith(restored, tmp.newFile("after.apk"))
        assertArrayEquals(before, after)
        assertFalse(before.contentEquals(signWith(notes, tmp.newFile("other.apk"))))
    }

    @Test
    fun shareFileNames() {
        assertEquals("Chess-Master-v5.apk", ApkSharer.shareFileName("Chess Master", 5))
        assertEquals("Tip-Calc-v1.apk", ApkSharer.shareFileName("  Tip / Calc!! ", 1))
        assertEquals("app-v2.apk", ApkSharer.shareFileName("♟♟♟", 2))
        assertEquals("Caf-v3.apk", ApkSharer.shareFileName("Café", 3))
        assertTrue(ApkSharer.shareFileName("x".repeat(200), 12).length <= 48 + 8)
    }

    private fun expectBackupError(fragment: String, block: () -> Unit) {
        try {
            block(); fail("expected BackupException")
        } catch (e: KeyBackupCodec.BackupException) {
            assertTrue("'${e.message}' should contain '$fragment'", e.message!!.contains(fragment))
        }
    }
}
