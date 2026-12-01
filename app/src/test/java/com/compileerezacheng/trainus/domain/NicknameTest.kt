package com.compileerezacheng.trainus.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NicknameTest {
    @Test
    fun acceptsNicknamesWithoutSpaces() {
        assertTrue(isValidNick("teste1"))
        assertTrue(isValidNick("João_1"))
        assertTrue(isValidNick("n".repeat(40)))
    }

    @Test
    fun rejectsWhitespaceAndInvalidLengths() {
        listOf("", " teste1", "teste 1", "teste1 ", "teste\t1", "teste\u00A01", "teste\u200B1", "n".repeat(41))
            .forEach { assertFalse(isValidNick(it)) }
    }
}
