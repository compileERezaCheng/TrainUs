package com.compileerezacheng.trainus.domain

import java.time.Instant
import java.time.ZoneOffset

data class AccountProfile(
    val uid: String,
    val nick: String,
    val photoPath: String?,
    val photoGeneration: String? = null,
    val bodyPublic: Boolean = false,
)

data class GroupSummary(
    val id: String,
    val name: String,
    val ownerUid: String,
    val timeZone: String,
    val photoPath: String? = null,
    val photoGeneration: String? = null,
    val adminIds: List<String> = emptyList(),
    val memberCount: Int = 0,
) {
    fun isAdmin(uid: String): Boolean = uid == ownerUid || uid in adminIds

    /** Admins can remove other members, but only the owner can remove an admin. */
    fun canRemove(uid: String, memberUid: String): Boolean =
        memberUid != uid && memberUid != ownerUid && (uid == ownerUid || (isAdmin(uid) && !isAdmin(memberUid)))
}

data class GroupMember(val uid: String, val nick: String, val photoPath: String?, val photoGeneration: String? = null)

data class GroupMessage(
    val id: String,
    val authorUid: String,
    val authorNick: String,
    val text: String,
    val createdAtMillis: Long,
)

internal object GroupInviteCode {
    const val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    const val length = 24

    fun parse(input: String): String? = input.trim().uppercase(java.util.Locale.ROOT)
        .takeIf { it.length == length && it.all(alphabet::contains) }
}

internal data class SharedBodyProfile(
    val figure: String = "MALE",
    val ranks: Map<MuscleGroup, MuscleRank> = emptyMap(),
)

internal data class Friendship(val id: String, val fromUid: String, val toUid: String, val accepted: Boolean) {
    fun otherUid(uid: String): String = if (fromUid == uid) toUid else fromUid
}

internal const val defaultChatRetentionDays = 7

// Use the same UTC day boundary as the Firestore security rules.
internal fun chatRetentionCutoff(days: Int, now: Instant = Instant.now()): Long =
    now.atZone(ZoneOffset.UTC).toLocalDate().minusDays(days.toLong() - 1)
        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
