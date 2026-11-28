package com.appforge.app.keys

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/** Encrypts key files at rest (production: an AndroidKeyStore AES-GCM key; tests: anything). */
interface KeyWrapper {
    fun wrap(plain: ByteArray): ByteArray
    fun unwrap(wrapped: ByteArray): ByteArray
}

/**
 * The exportable per-app signing keys, one encrypted file per key in [dir]
 * (`files/signing-keys/<alias>.key`). Keys created before 0.1.10 live only in the
 * AndroidKeyStore (non-exportable) and are not listed here — see [SigningKeys].
 */
class SigningKeyVault(private val dir: File, private val wrapper: KeyWrapper) {

    data class ImportReport(
        val added: List<SigningKeyEntry>,
        /** Same alias and same certificate already here. */
        val alreadyPresent: List<SigningKeyEntry>,
        /** Not imported because this phone already has a DIFFERENT key for that app. */
        val conflicts: List<SigningKeyEntry>
    ) {
        fun summary(): String = buildString {
            append("Restored ${added.size} key${if (added.size == 1) "" else "s"}")
            if (alreadyPresent.isNotEmpty()) append(", ${alreadyPresent.size} already here")
            if (conflicts.isNotEmpty()) append(", ${conflicts.size} skipped (this phone has a different key for: " +
                conflicts.joinToString { it.appName.ifBlank { it.packageName } } + ")")
        }
    }

    private val json = Json { ignoreUnknownKeys = true }

    private fun fileFor(alias: String): File {
        require(alias.matches(Regex("[A-Za-z0-9_.-]{1,120}"))) { "Bad key alias" }
        return File(dir, "$alias.key")
    }

    fun get(alias: String): SigningKeyEntry? {
        val f = fileFor(alias)
        if (!f.isFile) return null
        return try {
            json.decodeFromString<SigningKeyEntry>(String(wrapper.unwrap(f.readBytes()), Charsets.UTF_8))
        } catch (e: Exception) {
            // e.g. restored by Android Auto Backup onto another phone: the wrapping key is gone.
            null
        }
    }

    fun list(): List<SigningKeyEntry> =
        (dir.listFiles { f -> f.isFile && f.name.endsWith(".key") } ?: emptyArray())
            .mapNotNull { get(it.name.removeSuffix(".key")) }
            .sortedBy { it.createdAt }

    fun findByPackage(packageName: String): SigningKeyEntry? =
        list().filter { it.packageName == packageName }.maxByOrNull { it.createdAt }

    fun put(entry: SigningKeyEntry) {
        dir.mkdirs()
        val f = fileFor(entry.alias)
        val tmp = File(dir, f.name + ".tmp")
        tmp.writeBytes(wrapper.wrap(json.encodeToString(entry).toByteArray(Charsets.UTF_8)))
        if (!tmp.renameTo(f)) { f.delete(); check(tmp.renameTo(f)) { "Could not save signing key" } }
    }

    fun delete(alias: String) { fileFor(alias).delete() }

    /**
     * Adds keys from a backup. Never overwrites a different key that is already on this phone
     * (that would break updates of the app installed with it); [lockedAliases] are aliases that
     * already have a non-exportable AndroidKeyStore key.
     */
    fun import(entries: List<SigningKeyEntry>, lockedAliases: Set<String> = emptySet()): ImportReport {
        val added = mutableListOf<SigningKeyEntry>()
        val present = mutableListOf<SigningKeyEntry>()
        val conflicts = mutableListOf<SigningKeyEntry>()
        for (e in entries) {
            // Validate before storing: the private key and certificate must parse and belong together.
            val ok = runCatching {
                val pub = e.certificate().publicKey as java.security.interfaces.RSAPublicKey
                val priv = e.privateKey() as java.security.interfaces.RSAPrivateKey
                pub.modulus == priv.modulus
            }.getOrDefault(false)
            if (!ok) { conflicts += e; continue }
            val existing = get(e.alias)
            when {
                existing != null && existing.certificate == e.certificate -> present += e
                existing != null -> conflicts += e
                e.alias in lockedAliases -> conflicts += e
                else -> { put(e); added += e }
            }
        }
        return ImportReport(added, present, conflicts)
    }
}
