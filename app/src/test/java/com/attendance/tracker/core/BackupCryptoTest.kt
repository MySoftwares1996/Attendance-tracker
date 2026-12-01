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
}
