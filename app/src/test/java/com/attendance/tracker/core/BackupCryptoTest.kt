package com.attendance.tracker.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCryptoTest {
    @Test fun roundTrip() {
        val enc = BackupCrypto.encrypt("""{"events":[1,2,3]}""", "s3cret!")
        assertTrue(BackupCrypto.isEncrypted(enc))
        assertFalse(enc.contains("events"))
        assertEquals("""{"events":[1,2,3]}""", BackupCrypto.decrypt(enc, "s3cret!"))
    }

    @Test fun wrongPasswordIsRejected() {
        val enc = BackupCrypto.encrypt("hello", "right")
        val e = runCatching { BackupCrypto.decrypt(enc, "wrong") }.exceptionOrNull()
        assertEquals(BackupCrypto.WRONG_PASSWORD, e?.message)
        assertTrue(BackupCrypto.needsPassword(e?.message))
    }

    @Test fun tamperedFileIsRejected() {
        val enc = BackupCrypto.encrypt("hello world", "pw")
        val data = org.json.JSONObject(enc).getString("data")
        val flipped = (if (data[4] == 'A') 'B' else 'A').let { data.substring(0, 4) + it + data.substring(5) }
        val bad = org.json.JSONObject(enc).put("data", flipped).toString()
        assertEquals(BackupCrypto.WRONG_PASSWORD, runCatching { BackupCrypto.decrypt(bad, "pw") }.exceptionOrNull()?.message)
    }

    @Test fun plainBackupsAreNotEncrypted() {
        assertFalse(BackupCrypto.isEncrypted("""{"app":"attendance-tracker","format":2}"""))
        assertFalse(BackupCrypto.isEncrypted("not json"))
    }

    @Test fun twoEncryptionsDiffer() {
        assertFalse(BackupCrypto.encrypt("same", "pw") == BackupCrypto.encrypt("same", "pw"))
    }

    @Test fun newFilesUseStrongerKeyDerivation() {
        val j = org.json.JSONObject(BackupCrypto.encrypt("x", "pw"))
        assertEquals(600_000, j.getInt("iter"))
    }

    @Test fun olderBackupWith120kIterationsStillOpens() {
        val salt = ByteArray(16) { it.toByte() }; val iv = ByteArray(12) { (it + 1).toByte() }
        val raw = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(javax.crypto.spec.PBEKeySpec("old-pw".toCharArray(), salt, 120_000, 256)).encoded
        val c = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        c.init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec(raw, "AES"), javax.crypto.spec.GCMParameterSpec(128, iv))
        val b64 = java.util.Base64.getEncoder()
        val file = org.json.JSONObject().put("app", "attendance-tracker").put("encrypted", 1).put("iter", 120_000)
            .put("salt", b64.encodeToString(salt)).put("iv", b64.encodeToString(iv))
            .put("data", b64.encodeToString(c.doFinal("legacy".toByteArray()))).toString()
        assertEquals("legacy", BackupCrypto.decrypt(file, "old-pw"))
    }
}
