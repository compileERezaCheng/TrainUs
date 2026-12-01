package com.compileerezacheng.trainus.domain

data class AccountProfile(val uid: String, val nick: String, val photoPath: String?, val photoGeneration: String? = null)

data class GroupSummary(
    val id: String,
    val name: String,
    val ownerUid: String,
    val timeZone: String,
    val photoPath: String? = null,
    val photoGeneration: String? = null,
)

internal object GroupInviteLink {
    private val pattern = Regex("trainus://invite/([a-f0-9]{48})")

    fun parse(link: String): String? = pattern.matchEntire(link.trim())?.groupValues?.get(1)

    fun url(token: String): String = "trainus://invite/$token"
}

data class GroupMember(val uid: String, val nick: String, val photoPath: String?, val photoGeneration: String? = null)

data class GroupMessage(
    val id: String,
    val authorUid: String,
    val authorNick: String,
    val text: String,
    val createdAtMillis: Long,
)
