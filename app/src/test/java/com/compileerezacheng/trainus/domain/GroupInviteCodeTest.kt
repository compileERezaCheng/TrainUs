package com.compileerezacheng.trainus.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupInviteCodeTest {
    @Test
    fun normalizesCopiedCodesAndRejectsOtherInput() {
        assertEquals("K7V9P", GroupInviteCode.parse("  k7v9p "))
        assertNull(GroupInviteCode.parse("K7V9"))
        assertNull(GroupInviteCode.parse("K7V9PA"))
        assertNull(GroupInviteCode.parse("00O1I"))
        assertNull(GroupInviteCode.parse("trainus://invite/K7V9P"))
    }
}
