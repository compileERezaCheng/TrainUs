package com.compileerezacheng.trainus

import com.compileerezacheng.trainus.data.signInCooldownMillis
import org.junit.Assert.assertEquals
import org.junit.Test

class SignInCooldownTest {
    @Test
    fun `the third failure waits one minute and the wait doubles up to fifteen`() {
        val minutes = listOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 100).map { signInCooldownMillis(it) / 60_000 }
        assertEquals(listOf<Long>(0, 0, 0, 1, 2, 4, 8, 15, 15, 15), minutes)
    }
}
