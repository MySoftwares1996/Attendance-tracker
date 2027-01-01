package com.attendance.tracker.core

import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Optional password protection for the backup file that leaves the phone: AES-256-GCM with a key
 * derived from the password (PBKDF2-HMAC-SHA256, random salt). A wrong password or any change to the
 * file fails the authentication check, so nothing is ever restored from a damaged or tampered file.
 */
object BackupCrypto {
    const val NEEDS_PASSWORD = "This backup is password-protected. Enter its password."
    const val WRONG_PASSWORD = "Wrong password (or the file was changed). Nothing was changed."
    /** New files use this; each file records its own count, so older backups (120,000) still open. */
    private const val ITERATIONS = 600_000
    private const val KDF = "PBKDF2WithHmacSHA256"

    fun isEncrypted(text: String): Boolean =
        text.trimStart().startsWith("{") && runCatching { JSONObject(text).has("encrypted") }.getOrDefault(false)

    fun needsPassword(message: String?): Boolean = message == NEEDS_PASSWORD || message == WRONG_PASSWORD

    private fun key(password: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val raw = SecretKeyFactory.getInstance(KDF).generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256)).encoded
        return SecretKeySpec(raw, "AES")
    }

    fun encrypt(plain: String, password: String): String {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password, salt, ITERATIONS), GCMParameterSpec(128, iv))
        val data = c.doFinal(plain.toByteArray(Charsets.UTF_8))
        val b64 = Base64.getEncoder()
        return JSONObject().put("app", "attendance-tracker").put("encrypted", 1).put("kdf", KDF).put("iter", ITERATIONS)
            .put("salt", b64.encodeToString(salt)).put("iv", b64.encodeToString(iv)).put("data", b64.encodeToString(data)).toString()
    }

    /** The original text, or an [IllegalStateException] with a message for the user. */
    fun decrypt(text: String, password: String): String {
        val j = runCatching { JSONObject(text) }.getOrElse { error("This file is damaged or incomplete (not valid JSON).") }
        return try {
            val b64 = Base64.getDecoder()
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(password, b64.decode(j.getString("salt")), j.optInt("iter", ITERATIONS)),
                GCMParameterSpec(128, b64.decode(j.getString("iv"))))
            String(c.doFinal(b64.decode(j.getString("data"))), Charsets.UTF_8)
        } catch (e: AEADBadTagException) {
            error(WRONG_PASSWORD)
        }
    }
}
