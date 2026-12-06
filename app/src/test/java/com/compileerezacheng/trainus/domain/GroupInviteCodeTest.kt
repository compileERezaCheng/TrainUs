package com.compileerezacheng.trainus.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GroupInviteCodeTest {
    @Test
    fun normalizesCopiedCodesAndRejectsOtherInput() {
        val code = "K7V9P4AbCDefGhJKmNpQrSTu"
        assertEquals(code.uppercase(), GroupInviteCode.parse("  $code "))
        assertNull(GroupInviteCode.parse("K7V9"))
        assertNull(GroupInviteCode.parse("K7V9PA"))
        assertNull(GroupInviteCode.parse("00O1I"))
        assertNull(GroupInviteCode.parse("trainus://invite/K7V9P"))
    }
}
