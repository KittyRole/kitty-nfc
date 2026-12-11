/*
 * SPDX-License-Identifier: MIT
 * Part of Kitty NFC-UID. See LICENSE.
 */
package io.github.kittyrole.nfc.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password protection for card backups: PBKDF2-HMAC-SHA256 key derivation and
 * AES-256-GCM. The envelope is itself JSON so encrypted and plain files can be
 * told apart on import.
 */
object BackupCrypto {

    @Serializable
    private data class Envelope(
        val format: String = FORMAT,
        val kdf: String = "PBKDF2WithHmacSHA256",
        val iterations: Int,
        val salt: String,
        val iv: String,
        val data: String,
    )

    class WrongPasswordException : Exception("wrong password or corrupted file")

    private const val FORMAT = "kitty-nfc-encrypted-v1"
    private const val ITERATIONS = 210_000
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }
    private val b64e = Base64.getEncoder()
    private val b64d = Base64.getDecoder()

    /** True if [text] is an encrypted backup envelope. */
    fun isEncrypted(text: String): Boolean =
        runCatching { json.decodeFromString<Envelope>(text).format == FORMAT }.getOrDefault(false)

    fun encrypt(plain: String, password: CharArray): String {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, ITERATIONS), GCMParameterSpec(128, iv))
        val data = cipher.doFinal(plain.toByteArray())
        return json.encodeToString(
            Envelope(iterations = ITERATIONS, salt = b64e.encodeToString(salt), iv = b64e.encodeToString(iv), data = b64e.encodeToString(data)),
        )
    }

    /** Decrypt an envelope; throws [WrongPasswordException] on a bad password. */
    fun decrypt(text: String, password: CharArray): String {
        val env = json.decodeFromString<Envelope>(text)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(password, b64d.decode(env.salt), env.iterations), GCMParameterSpec(128, b64d.decode(env.iv)))
        return try {
            cipher.doFinal(b64d.decode(env.data)).decodeToString()
        } catch (e: javax.crypto.AEADBadTagException) {
            throw WrongPasswordException()
        }
    }

    private fun key(password: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(bytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }
}
