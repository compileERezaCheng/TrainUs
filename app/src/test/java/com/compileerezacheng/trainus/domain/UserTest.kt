package com.compileerezacheng.trainus.domain

import org.junit.Assert.assertThrows
import org.junit.Test

class UserTest {
    @Test
    fun rejectsBlankId() {
        assertThrows(IllegalArgumentException::class.java) { User("", "Ana") }
    }

    @Test
    fun rejectsBlankDisplayName() {
        assertThrows(IllegalArgumentException::class.java) { User("ana", " ") }
    }
}
