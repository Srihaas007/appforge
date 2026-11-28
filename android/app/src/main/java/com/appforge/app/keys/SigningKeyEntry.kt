package com.appforge.app.keys

import kotlinx.serialization.Serializable
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * One generated app's signing key: an RSA private key (PKCS#8) and its self-signed certificate,
 * plus the project/package it belongs to so a backup can be mapped back to the right app.
 *
 * Since 0.1.10 new keys are created in software (so they CAN be backed up) and stored encrypted
 * at rest by [SigningKeyVault]. toString() never prints key material.
 */
@Serializable
data class SigningKeyEntry(
    val alias: String,
    val projectId: String,
    val packageName: String,
    val appName: String,
    val createdAt: Long,
    /** Base64 PKCS#8 DER. */
    val privateKey: String,
    /** Base64 X.509 DER. */
    val certificate: String
) {
    fun privateKey(): PrivateKey =
        KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKey)))

    fun certificate(): X509Certificate =
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(Base64.getDecoder().decode(certificate))) as X509Certificate

    /** SHA-256 of the certificate, "AB:CD:…" — the same value `apksigner verify --print-certs` shows. */
    fun sha256Fingerprint(): String = fingerprint(Base64.getDecoder().decode(certificate))

    override fun toString(): String =
        "SigningKeyEntry(alias=$alias, package=$packageName, app=$appName, cert=${sha256Fingerprint().take(23)}…)"

    companion object {
        fun fingerprint(certDer: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(certDer).joinToString(":") { "%02X".format(it) }

        /** Creates a new exportable RSA-2048 key with a 30-year self-signed certificate. */
        fun generate(alias: String, projectId: String, packageName: String, appName: String, now: Long = System.currentTimeMillis()): SigningKeyEntry {
            val kpg = KeyPairGenerator.getInstance("RSA")
            kpg.initialize(2048, SecureRandom())
            val kp = kpg.generateKeyPair()
            val cert = SelfSignedCertificate.create(kp, "AppForge", Date(now), Date(now + 30L * 365 * 24 * 3600 * 1000))
            return SigningKeyEntry(
                alias = alias,
                projectId = projectId,
                packageName = packageName,
                appName = appName,
                createdAt = now,
                privateKey = Base64.getEncoder().encodeToString(kp.private.encoded),
                certificate = Base64.getEncoder().encodeToString(cert)
            )
        }
    }
}

/**
 * Minimal DER writer for a v3 self-signed X.509 certificate (sha256WithRSAEncryption, no
 * extensions) — what Android needs for APK signing. Avoids pulling in BouncyCastle.
 */
object SelfSignedCertificate {
    private val SHA256_WITH_RSA = oid(1, 2, 840, 113549, 1, 1, 11)
    private val CN = oid(2, 5, 4, 3)
    private val O = oid(2, 5, 4, 10)

    fun create(keyPair: KeyPair, commonName: String, notBefore: Date, notAfter: Date): ByteArray {
        val algId = seq(SHA256_WITH_RSA, byteArrayOf(0x05, 0x00))
        val name = seq(
            set(seq(O, utf8(commonName))),
            set(seq(CN, utf8(commonName)))
        )
        val serial = BigInteger(64, SecureRandom()).add(BigInteger.ONE)
        val tbs = seq(
            tlv(0xA0, tlv(0x02, byteArrayOf(2))),          // [0] EXPLICIT version v3
            tlv(0x02, serial.toByteArray()),
            algId,
            name,
            seq(time(notBefore), time(notAfter)),
            name,
            keyPair.public.encoded                          // SubjectPublicKeyInfo (DER)
        )
        val sig = Signature.getInstance("SHA256withRSA").run {
            initSign(keyPair.private); update(tbs); sign()
        }
        return seq(tbs, algId, tlv(0x03, byteArrayOf(0) + sig))
    }

    private fun time(d: Date): ByteArray {
        val utc = TimeZone.getTimeZone("UTC")
        val cal = java.util.Calendar.getInstance(utc).apply { time = d }
        return if (cal.get(java.util.Calendar.YEAR) < 2050) {
            tlv(0x17, SimpleDateFormat("yyMMddHHmmss'Z'", Locale.US).apply { timeZone = utc }.format(d).toByteArray())
        } else {
            tlv(0x18, SimpleDateFormat("yyyyMMddHHmmss'Z'", Locale.US).apply { timeZone = utc }.format(d).toByteArray())
        }
    }

    private fun utf8(s: String) = tlv(0x0C, s.toByteArray(Charsets.UTF_8))
    private fun seq(vararg parts: ByteArray) = tlv(0x30, parts.fold(ByteArray(0)) { a, b -> a + b })
    private fun set(vararg parts: ByteArray) = tlv(0x31, parts.fold(ByteArray(0)) { a, b -> a + b })

    private fun oid(vararg arcs: Long): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write((arcs[0] * 40 + arcs[1]).toInt())
        for (i in 2 until arcs.size) {
            var v = arcs[i]
            val stack = ArrayList<Int>()
            stack.add((v and 0x7F).toInt()); v = v shr 7
            while (v > 0) { stack.add(((v and 0x7F) or 0x80).toInt()); v = v shr 7 }
            for (j in stack.indices.reversed()) out.write(stack[j])
        }
        return tlv(0x06, out.toByteArray())
    }

    internal fun tlv(tag: Int, value: ByteArray): ByteArray {
        val len = value.size
        val lenBytes = when {
            len < 0x80 -> byteArrayOf(len.toByte())
            len < 0x100 -> byteArrayOf(0x81.toByte(), len.toByte())
            len < 0x10000 -> byteArrayOf(0x82.toByte(), (len shr 8).toByte(), len.toByte())
            else -> byteArrayOf(0x83.toByte(), (len shr 16).toByte(), (len shr 8).toByte(), len.toByte())
        }
        return byteArrayOf(tag.toByte()) + lenBytes + value
    }
}
