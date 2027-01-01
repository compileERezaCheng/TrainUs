package com.compileerezacheng.trainus

import com.compileerezacheng.trainus.ui.auth.nextLoginCode
import org.junit.Assert.assertEquals
import org.junit.Test

class LoginCodeInputTest {
    @Test
    fun `typing adds or removes digits and never passes six`() {
        assertEquals("48", nextLoginCode("4", "48"))
        assertEquals("4", nextLoginCode("48", "4"))
        assertEquals("48", nextLoginCode("48", "48-"))
        assertEquals("482913", nextLoginCode("482913", "4829137"))
    }

    @Test
    fun `a pasted code replaces what was typed`() {
        assertEquals("482913", nextLoginCode("", "482 913"))
        assertEquals("482913", nextLoginCode("11", "11482913"))
        assertEquals("482913", nextLoginCode("111111", "111111482913"))
    }
}
