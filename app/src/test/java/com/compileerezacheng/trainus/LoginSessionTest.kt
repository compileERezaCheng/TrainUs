package com.compileerezacheng.trainus

import com.compileerezacheng.trainus.data.loginSessionId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LoginSessionTest {
    @Test
    fun onlyCustomSessionsHaveAVerifiedDocumentPath() {
        val id = "0123456789abcdef0123456789abcdef"
        assertNull(loginSessionId("password", id))
        assertNull(loginSessionId("google.com", id))
        assertNull(loginSessionId("custom", null))
        assertNull(loginSessionId("custom", "1234567890_password"))
        assertNull(loginSessionId("custom", "$id/other"))
        assertEquals(id, loginSessionId("custom", id))
    }
}
