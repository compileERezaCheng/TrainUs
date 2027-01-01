package com.compileerezacheng.trainus.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class GroupRolesTest {
    @Test
    fun `only the owner can remove an admin and nobody removes the owner or themselves`() {
        val people = listOf("owner", "admin", "other-admin", "member")
        val group = GroupSummary("id", "Grupo", "owner", "Europe/Lisbon", adminIds = listOf("admin", "other-admin"))
        fun removable(uid: String) = people.filter { group.canRemove(uid, it) }

        assertEquals(listOf("admin", "other-admin", "member"), removable("owner"))
        assertEquals(listOf("member"), removable("admin"))
        assertEquals(emptyList<String>(), removable("member"))
    }
}
