package com.agri.app.core

import java.security.MessageDigest
import java.util.Locale
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password portal derivation.
 *
 * The same password always derives the same portal id, so friends who type the
 * same password reach the same inbox. A different password derives a different
 * portal id. Only the portal id and a password proof go to the server. The raw
 * password is never sent or stored.
 *
 * The portal id is a deterministic public lookup value. A weak password can be
 * guessed offline by someone who knows the portal id, so users should pick a
 * long, uncommon password.
 */
object PortalCrypto {
    const val MIN_PASSWORD_LENGTH = 4
    private const val ITERATIONS = 210_000
    private val SALT = "AGRI-Portal-Key-v1".toByteArray(Charsets.UTF_8)

    data class Derived(val portalId: String, val portalAuth: String, val localVerifier: String)

    fun derive(password: String): Derived {
        require(password.length >= MIN_PASSWORD_LENGTH) { "Password must be at least $MIN_PASSWORD_LENGTH characters" }
        val spec = PBEKeySpec(password.toCharArray(), SALT, ITERATIONS, 256)
        val key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        val portalId = hex(MessageDigest.getInstance("SHA-256").digest("AGRI-PORTAL-ID-v1".toByteArray(Charsets.UTF_8) + key))
        val portalAuth = hex(hmacSha256(key, "AGRI-PORTAL-AUTH-v1".toByteArray(Charsets.UTF_8)))
        val localVerifier = hex(hmacSha256(key, "AGRI-PORTAL-VERIFY-v1".toByteArray(Charsets.UTF_8)))
        return Derived(portalId, portalAuth, localVerifier)
    }

    fun verifyLocal(password: String, portalId: String, verifier: String): Boolean {
        if (password.length < MIN_PASSWORD_LENGTH) return false
        return runCatching {
            val d = derive(password)
            constantTimeEquals(d.portalId, portalId) && constantTimeEquals(d.localVerifier, verifier)
        }.getOrDefault(false)
    }

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(Locale.US, it) }

    fun sha256Hex(value: String): String =
        hex(MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)))

    fun constantTimeEquals(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())
}
