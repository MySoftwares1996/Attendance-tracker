package com.attendance.tracker.core

import com.attendance.tracker.update.SignerCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SignerCheckTest {
    @Test fun sameKeyMatches() = assertEquals(true, SignerCheck.matches(setOf("aa"), setOf("aa")))
    @Test fun differentKeyDoesNot() = assertEquals(false, SignerCheck.matches(setOf("aa"), setOf("bb")))
    @Test fun rotatedKeyWithOneSharedSignerMatches() = assertEquals(true, SignerCheck.matches(setOf("aa", "cc"), setOf("cc")))
    @Test fun unknownSideIsNotJudged() {
        assertNull(SignerCheck.matches(emptySet(), setOf("aa")))
        assertNull(SignerCheck.matches(setOf("aa"), emptySet()))
    }
}
