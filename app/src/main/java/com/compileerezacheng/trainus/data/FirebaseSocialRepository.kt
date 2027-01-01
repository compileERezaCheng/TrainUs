package com.compileerezacheng.trainus.data

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import com.compileerezacheng.trainus.domain.AccountProfile
import com.compileerezacheng.trainus.domain.Friendship
import com.compileerezacheng.trainus.domain.GroupInviteCode
import com.compileerezacheng.trainus.domain.mergeRanks
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.domain.GroupMember
import com.compileerezacheng.trainus.domain.GroupMessage
import com.compileerezacheng.trainus.domain.GroupSummary
import com.compileerezacheng.trainus.domain.MuscleGroup
import com.compileerezacheng.trainus.domain.MuscleRank
import com.compileerezacheng.trainus.domain.SharedBodyProfile
import com.compileerezacheng.trainus.domain.defaultChatRetentionDays
import com.compileerezacheng.trainus.domain.isValidNick
import com.compileerezacheng.trainus.domain.mergeRanks
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.Transaction
import java.security.SecureRandom
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest

@OptIn(ExperimentalCoroutinesApi::class)
private val bodyWrites = Mutex()

private const val MESSAGE_INTERVAL_MS = 2_000L
private const val FRIEND_REQUEST_INTERVAL_MS = 60 * 60_000L
private val messageWrites = Mutex()
private var lastMessageAt = -MESSAGE_INTERVAL_MS

internal class FirebaseSocialRepository(
    context: Context,
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
) {
    private val context = context.applicationContext
    private val profileCache = this.context.getSharedPreferences("profile-cache", Context.MODE_PRIVATE)

    fun observeProfile(uid: String): Flow<ProfileLoadState> = loadingSnapshots(profile(uid))
        .transformLatest<DocumentSnapshot?, ProfileLoadState> { snapshot ->
            when {
                snapshot?.exists() == true -> {
                    val profile = snapshot.toProfile()
                    if (!snapshot.metadata.hasPendingWrites()) cacheProfile(profile)
                    emit(ProfileLoadState.Ready(profile))
                }
                snapshot == null || snapshot.metadata.isFromCache -> {
                    delay(SERVER_WAIT_MS)
                    emit(ProfileLoadState.Unavailable(cachedProfile(uid)))
                }
                else -> {
                    clearCachedProfile(uid)
                    emit(ProfileLoadState.Missing)
                }
            }
        }.onStart {
            emit(cachedProfile(uid)?.let(ProfileLoadState::Ready) ?: ProfileLoadState.Loading)
        }.catch { failure ->
            val accessDenied = (failure as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
            emit(ProfileLoadState.Unavailable(cachedProfile(uid), accessDenied))
        }.distinctUntilChanged().flowOn(Dispatchers.Default)

    fun observeGroups(uid: String): Flow<SocialListState<GroupSummary>> = snapshots(membership(uid)).flatMapLatest { entry ->
        val ids = entry.ids("groupIds")
        val offline = entry.metadata.isFromCache
        if (ids.isEmpty()) {
            flowOf(SocialListState<GroupSummary>(unavailable = offline))
        } else {
            combine(ids.map { id ->
                snapshots(group(id)).map<DocumentSnapshot, Pair<DocumentSnapshot?, Boolean>> { it to it.metadata.isFromCache }
                    .catch { emit(null to true) }
            }) { snapshots ->
                SocialListState(
                    items = snapshots.mapNotNull { (snapshot, _) ->
                        snapshot?.takeIf { it.exists() }?.toGroup()
                    }.sortedBy { it.name.lowercase() },
                    unavailable = offline || snapshots.any { (_, fromCache) -> fromCache },
                )
            }
        }
    }.waitForServer()

    fun observeGroup(groupId: String): Flow<GroupLoadState> = loadingSnapshots(group(groupId))
        .transformLatest<DocumentSnapshot?, GroupLoadState> { snapshot ->
            when {
                snapshot?.exists() == true -> emit(GroupLoadState.Ready(snapshot.toGroup()))
                snapshot == null || snapshot.metadata.isFromCache -> {
                    emit(GroupLoadState.Loading)
                    delay(SERVER_WAIT_MS)
                    emit(GroupLoadState.Unavailable)
                }
                else -> emit(GroupLoadState.Unavailable)
            }
        }.catch { emit(GroupLoadState.Unavailable) }.distinctUntilChanged().flowOn(Dispatchers.Default)

    fun observeMembers(groupId: String): Flow<SocialListState<GroupMember>> = snapshots(group(groupId))
        .map { it.ids("memberIds") to it.metadata.isFromCache }.distinctUntilChanged().flatMapLatest { (memberIds, cached) ->
            if (memberIds.isEmpty()) return@flatMapLatest flowOf(SocialListState(unavailable = true))
            combine(memberIds.map { uid ->
                snapshots(profile(uid)).map { snapshot ->
                    val member = snapshot.takeIf(DocumentSnapshot::exists)?.toProfile()?.let {
                        GroupMember(uid, it.nick, it.photoPath, it.photoGeneration)
                    }
                    member to snapshot.metadata.isFromCache
                }.catch { emit(null to true) }
            }) { members ->
                SocialListState(
                    items = members.mapNotNull { it.first },
                    unavailable = cached || members.any { it.second },
                )
            }
        }.waitForServer()

    fun observeChatRetentionDays(): Flow<Int> = loadingSnapshots(db.document("appConfig/chat"))
        .map { snapshot ->
            (snapshot?.get("retentionDays") as? Long)
                ?.takeIf { it in 1L..365L }?.toInt() ?: defaultChatRetentionDays
        }.onStart { emit(defaultChatRetentionDays) }
        .catch { emit(defaultChatRetentionDays) }
        .distinctUntilChanged()

    fun observeMessages(groupId: String, cutoff: Long): Flow<SocialListState<GroupMessage>> = callbackFlow {
        val registration = recentMessages(groupId, cutoff).limit(50)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) close(error)
                else if (snapshot != null) {
                    trySend(SocialListState(
                        items = snapshot.documents.mapNotNull { it.toMessage() },
                        unavailable = snapshot.metadata.isFromCache,
                    ))
                }
            }
        awaitClose { registration.remove() }
    }.waitForServer()

    suspend fun createProfile(nick: String) {
        val uid = account().uid
        db.runTransaction { transaction ->
            ensureProfile(transaction, uid, nick)
        }.awaitResult()
    }

    suspend fun updateProfile(nick: String, photo: Uri?) {
        val ref = profile(account().uid)
        val listing = directory(ref.id)
        val avatar = photo?.let { avatar(it) }
        db.runTransaction { transaction ->
            val saved = transaction.get(ref)
            if (nick != saved.getString("nick") && !isValidNick(nick)) {
                throw SocialOperationException(R.string.nick_format)
            }
            val publicBody = transaction.get(listing).getBoolean("bodyPublic") == true
            val updates = mutableMapOf<String, Any>("nick" to nick)
            if (avatar != null) {
                updates["photoGeneration"] = checkNotNull(avatar["generation"])
                transaction.set(db.document("avatars/${ref.id}"), avatar)
            }
            transaction.set(ref, updates, SetOptions.merge())
            transaction.set(listing, directoryData(nick, publicBody))
        }.awaitResult()
    }

    suspend fun syncProfileDirectory(uid: String) {
        val listing = directory(uid)
        db.runTransaction { transaction ->
            val saved = transaction.get(profile(uid))
            val nick = saved.getString("nick") ?: return@runTransaction
            val current = transaction.get(listing)
            val data = directoryData(nick, current.getBoolean("bodyPublic") == true)
            if (current.data != data) transaction.set(listing, data)
        }.awaitResult()
    }

    suspend fun setBodyPublic(value: Boolean) {
        val uid = account().uid
        db.runTransaction { transaction ->
            val account = transaction.get(profile(uid))
            val nick = account.getString("nick") ?: throw SocialOperationException(R.string.complete_profile)
            transaction.set(directory(uid), directoryData(nick, value))
        }.awaitResult()
    }

    suspend fun searchProfiles(input: String): List<AccountProfile> {
        val term = input.trim().take(128)
        if (term.isEmpty()) return emptyList()
        val ownUid = account().uid
        val prefix = term.lowercase(Locale.ROOT)
        val matchingNick = directoryMatches(prefix).filter { it.id != ownUid }.ifEmpty {
            val compact = prefix.filterNot(Char::isWhitespace)
            if (compact != prefix && compact.isNotEmpty()) directoryMatches(compact) else emptyList()
        }
        val byUid = if (term.length >= 20 && term.all { it.isLetterOrDigit() || it == '-' || it == '_' }) {
            directory(term).get(Source.SERVER).awaitResult().takeIf { it.exists() }
        } else null
        return (listOfNotNull(byUid) + matchingNick).distinctBy { it.id }
            .filter { it.id != ownUid }.take(20).map { it.toProfile() }
    }

    private suspend fun directoryMatches(prefix: String): List<DocumentSnapshot> =
        db.collection("profileDirectory").orderBy("searchNick")
            .startAt(prefix).endAt("$prefix\uF8FF").limit(20)
            .get(Source.SERVER).awaitResult().documents

    suspend fun createGroup(name: String, timeZone: String) {
        val user = account()
        val ref = db.collection("groups").document()
        val entry = membership(user.uid)
        db.runTransaction { transaction ->
            val ids = transaction.get(entry).ids("groupIds")
            requireGroupSpace(ids)
            ensureProfile(transaction, user.uid, user.displayName)
            transaction.set(ref, mapOf(
                "name" to name, "timeZone" to timeZone, "ownerUid" to user.uid, "memberIds" to listOf(user.uid),
            ))
            transaction.set(entry, membershipData(ids + ref.id, ref.id))
        }.awaitResult()
    }

    suspend fun groupInviteCode(groupId: String): String? {
        val uid = account().uid
        val groupRef = group(groupId)
        repeat(10) {
            val candidate = buildString {
                repeat(GroupInviteCode.length) {
                    append(GroupInviteCode.alphabet[random.nextInt(GroupInviteCode.alphabet.length)])
                }
            }
            val code = try {
                db.runTransaction<String?> { transaction ->
                    val current = transaction.get(groupRef)
                    if (!current.toGroup().isAdmin(uid)) return@runTransaction null
                    val inviteRef = invite(candidate)
                    if (transaction.get(inviteRef).exists()) return@runTransaction ""
                    transaction.set(inviteRef, mapOf(
                        "groupId" to groupId,
                        "name" to checkNotNull(current.getString("name")),
                        "createdAt" to FieldValue.serverTimestamp(),
                    ))
                    transaction.set(activeInvitation(groupId), mapOf("code" to candidate))
                    candidate
                }.awaitResult()
            } catch (failure: FirebaseFirestoreException) {
                if (failure.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw failure
                ""
            }
            if (code != "") return code
        }
        throw SocialOperationException(R.string.invitation_failed)
    }

    suspend fun currentGroupInviteCode(groupId: String): String? {
        val code = activeInvitation(groupId).get(Source.SERVER).awaitResult().getString("code") ?: return null
        return code.takeIf { isActiveInvite(invite(it).get(Source.SERVER).awaitResult()) }
    }

    suspend fun revokeGroupInviteCode(groupId: String) {
        activeInvitation(groupId).delete().awaitResult()
    }

    suspend fun previewGroupInviteCode(token: String): String = try {
        invite(token).get(Source.SERVER).awaitResult().takeIf(::isActiveInvite)?.getString("name")
            ?: throw SocialOperationException(R.string.invalid_or_expired_invite)
    } catch (failure: FirebaseFirestoreException) {
        if (failure.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
            throw SocialOperationException(R.string.invalid_or_expired_invite)
        }
        throw failure
    }

    suspend fun joinGroupInviteCode(token: String): String {
        val user = account()
        val entry = membership(user.uid)
        return db.runTransaction { transaction ->
            val link = transaction.get(invite(token))
            val groupId = link.takeIf(::isActiveInvite)?.getString("groupId")
                ?: throw SocialOperationException(R.string.invalid_or_expired_invite)
            val ids = transaction.get(entry).ids("groupIds")
            if (groupId !in ids) {
                requireGroupSpace(ids)
                ensureProfile(transaction, user.uid, user.displayName)
                transaction.update(group(groupId), "memberIds", FieldValue.arrayUnion(user.uid))
                transaction.set(entry, membershipData(ids + groupId, groupId, token))
            }
            groupId
        }.awaitResult()
    }

    private fun isActiveInvite(snapshot: DocumentSnapshot): Boolean =
        snapshot.getTimestamp("createdAt")?.toDate()?.time?.let {
            System.currentTimeMillis() - it < 7L * 24 * 60 * 60 * 1000
        } == true

    fun observeDirectoryProfile(uid: String): Flow<ProfileLoadState> = observeProfileRef(directory(uid))

    fun observeMemberProfile(uid: String): Flow<ProfileLoadState> = combine(
        observeProfileRef(profile(uid)), observeDirectoryProfile(uid),
    ) { account, listing ->
        when {
            account is ProfileLoadState.Ready -> {
                val publicBody = (listing as? ProfileLoadState.Ready)?.profile?.bodyPublic == true
                ProfileLoadState.Ready(account.profile.copy(bodyPublic = publicBody))
            }
            listing is ProfileLoadState.Ready -> listing
            account == ProfileLoadState.Loading || listing == ProfileLoadState.Loading -> ProfileLoadState.Loading
            else -> listing
        }
    }.distinctUntilChanged()

    private fun observeProfileRef(ref: DocumentReference): Flow<ProfileLoadState> = loadingSnapshots(ref)
        .transformLatest<DocumentSnapshot?, ProfileLoadState> { snapshot ->
            when {
                snapshot?.exists() == true -> emit(ProfileLoadState.Ready(snapshot.toProfile()))
                snapshot != null && !snapshot.metadata.isFromCache -> emit(ProfileLoadState.Missing)
                else -> {
                    emit(ProfileLoadState.Loading)
                    delay(SERVER_WAIT_MS)
                    emit(ProfileLoadState.Unavailable(null))
                }
            }
        }.catch { emit(ProfileLoadState.Unavailable(null)) }.distinctUntilChanged()

    fun observeBodyProfile(uid: String, requireServer: Boolean = false): Flow<SharedBodyProfile?> = loadingSnapshots(bodyProfile(uid))
        .map { snapshot ->
            snapshot?.takeIf { it.exists() && (!requireServer || !it.metadata.isFromCache) }?.toBodyProfile()
        }
        .catch { emit(null) }.distinctUntilChanged()

    suspend fun publishBodyProfile(
        uid: String, figure: String?, ranks: Map<MuscleGroup, MuscleRank>?, localFigure: String? = null,
    ) = bodyWrites.withLock {
        // A cancelled caller cannot stop the transaction, so keep the lock until it ends.
        withContext(NonCancellable) {
            val ref = bodyProfile(uid)
            db.runTransaction { transaction ->
                val saved = transaction.get(ref)
                val previous = saved.toBodyProfile()
                // Accounts that only used the website have their figure here until a shared profile exists.
                val webFigure = if (saved.exists()) null
                    else transaction.get(db.collection("webAccounts").document(uid)).getString("bodyFigure")
                val updated = SharedBodyProfile(
                    figure ?: saved.getString("figure") ?: webFigure ?: localFigure ?: "MALE",
                    mergeRanks(previous.ranks, ranks.orEmpty()),
                )
                val nothingToShare = figure == null && webFigure == null && localFigure == null && ranks == null
                if (if (saved.exists()) previous != updated else !nothingToShare) {
                    transaction.set(ref, mapOf(
                        "figure" to updated.figure,
                        "ranks" to updated.ranks.mapKeys { it.key.name }.mapValues { it.value.name },
                    ))
                }
            }.awaitResult()
        }
    }

    fun observeFriendships(uid: String): Flow<SocialListState<Friendship>> = callbackFlow {
        val listener = db.collection("friendships").whereArrayContains("uids", uid)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                if (error != null) close(error)
                else if (snapshot != null) {
                    val items = snapshot.documents.mapNotNull { item ->
                        val from = item.getString("fromUid") ?: return@mapNotNull null
                        val to = item.getString("toUid") ?: return@mapNotNull null
                        Friendship(item.id, from, to, item.getBoolean("accepted") == true)
                    }
                    trySend(SocialListState(items, unavailable = snapshot.metadata.isFromCache))
                }
            }
        awaitClose { listener.remove() }
    }.waitForServer()

    suspend fun requestFriend(toUid: String) {
        val fromUid = account().uid
        val limit = db.collection("friendRequestLimits").document("$fromUid:$toUid")
        try {
            db.batch().set(db.collection("friendships").document("$fromUid:$toUid"), mapOf(
                "fromUid" to fromUid, "toUid" to toUid, "uids" to listOf(fromUid, toUid), "accepted" to false,
                "createdAt" to FieldValue.serverTimestamp(),
            )).set(limit, mapOf("sentAt" to FieldValue.serverTimestamp())).commit().awaitResult()
        } catch (failure: FirebaseFirestoreException) {
            if (failure.code != FirebaseFirestoreException.Code.PERMISSION_DENIED) throw failure
            val sentAt = limit.get(Source.SERVER).awaitResult().getTimestamp("sentAt")?.toDate()?.time ?: throw failure
            val wait = sentAt + FRIEND_REQUEST_INTERVAL_MS - System.currentTimeMillis()
            if (wait <= 0) throw failure
            val minutes = ((wait + 59_999) / 60_000).coerceAtMost(60)
            throw SocialOperationException(R.string.friend_request_wait, minutes)
        }
    }

    suspend fun acceptFriend(id: String) {
        db.collection("friendships").document(id).update("accepted", true).awaitResult()
    }

    suspend fun removeFriend(id: String) {
        db.collection("friendships").document(id).delete().awaitResult()
    }

    suspend fun updateGroup(groupId: String, name: String, photo: Uri?) {
        val uid = account().uid
        val ref = group(groupId)
        val avatar = photo?.let { avatar(it) }
        db.runTransaction { transaction ->
            val current = transaction.get(ref)
            if (!current.toGroup().isAdmin(uid)) throw SocialOperationException(R.string.group_admin_required)
            val inviteRef = if (name != current.getString("name")) {
                transaction.get(activeInvitation(groupId)).getString("code")?.let(::invite)
            } else null
            val updateInvite = inviteRef != null && name != current.getString("name") &&
                isActiveInvite(transaction.get(inviteRef))
            val updates = mutableMapOf<String, Any>("name" to name)
            if (avatar != null) {
                updates["photoGeneration"] = checkNotNull(avatar["generation"])
                transaction.set(ref.collection("assets").document("avatar"), avatar)
            }
            if (updateInvite) transaction.update(inviteRef, "name", name)
            transaction.update(ref, updates)
        }.awaitResult()
    }

    suspend fun promoteGroupMember(groupId: String, memberUid: String) {
        val uid = account().uid
        val ref = group(groupId)
        db.runTransaction { transaction ->
            val current = transaction.get(ref)
            val summary = current.toGroup()
            if (summary.ownerUid != uid) throw SocialOperationException(R.string.group_owner_required)
            if (memberUid !in current.ids("memberIds")) throw SocialOperationException(R.string.group_member_unavailable)
            if (!summary.isAdmin(memberUid)) {
                transaction.update(ref, "adminIds", FieldValue.arrayUnion(memberUid))
            }
        }.awaitResult()
    }

    suspend fun demoteGroupAdmin(groupId: String, memberUid: String) {
        val uid = account().uid
        val ref = group(groupId)
        db.runTransaction { transaction ->
            val summary = transaction.get(ref).toGroup()
            if (summary.ownerUid != uid) throw SocialOperationException(R.string.group_owner_required)
            if (memberUid in summary.adminIds) {
                transaction.update(ref, "adminIds", FieldValue.arrayRemove(memberUid))
            }
        }.awaitResult()
    }

    suspend fun removeGroupMember(groupId: String, memberUid: String) {
        val uid = account().uid
        val ref = group(groupId)
        db.runTransaction { transaction ->
            val current = transaction.get(ref)
            val summary = current.toGroup()
            if (!summary.isAdmin(uid)) throw SocialOperationException(R.string.group_admin_required)
            if (memberUid == summary.ownerUid || memberUid == uid || memberUid !in current.ids("memberIds")) {
                throw SocialOperationException(R.string.group_member_unavailable)
            }
            if (!summary.canRemove(uid, memberUid)) throw SocialOperationException(R.string.group_owner_required)
            val updates = mutableMapOf<String, Any>("memberIds" to FieldValue.arrayRemove(memberUid))
            if (memberUid in summary.adminIds) updates["adminIds"] = FieldValue.arrayRemove(memberUid)
            transaction.update(ref, updates)
            transaction.update(membership(memberUid), mapOf(
                "groupIds" to FieldValue.arrayRemove(groupId), "changedGroupId" to groupId, "inviteToken" to null,
            ))
            transaction.delete(activeInvitation(groupId))
        }.awaitResult()
    }

    suspend fun leaveGroup(groupId: String) {
        val uid = account().uid
        val entry = membership(uid)
        val ref = group(groupId)
        db.runTransaction { transaction ->
            val ids = transaction.get(entry).ids("groupIds")
            if (groupId in ids) {
                val current = transaction.get(ref)
                val remaining = current.ids("memberIds") - uid
                val owner = if (current.getString("ownerUid") == uid) remaining.firstOrNull() else current.getString("ownerUid")
                val updates = mutableMapOf<String, Any?>("memberIds" to remaining, "ownerUid" to owner)
                val admins = current.ids("adminIds")
                val remainingAdmins = admins.filterNot { it == uid || it == owner }
                if (admins != remainingAdmins) updates["adminIds"] = remainingAdmins
                transaction.update(ref, updates)
                transaction.set(entry, membershipData(ids - groupId, groupId))
            }
        }.awaitResult()
    }

    suspend fun sendMessage(groupId: String, messageId: String, text: String) {
        val uid = account().uid
        val ref = messages(groupId).document(messageId)
        messageWrites.withLock {
            delay(lastMessageAt + MESSAGE_INTERVAL_MS - SystemClock.elapsedRealtime())
            try {
                db.runTransaction { transaction ->
                    if (!transaction.get(ref).exists()) {
                        val nick = checkNotNull(transaction.get(profile(uid)).getString("nick"))
                        transaction.set(ref, mapOf(
                            "authorUid" to uid, "authorNick" to nick, "text" to text,
                            "createdAt" to FieldValue.serverTimestamp(),
                        ))
                        transaction.set(db.collection("messageLimits").document(uid), mapOf(
                            "groupId" to groupId, "messageId" to messageId, "sentAt" to FieldValue.serverTimestamp(),
                        ))
                    }
                }.awaitResult()
            } finally {
                lastMessageAt = SystemClock.elapsedRealtime()
            }
        }
    }

    suspend fun readProfilePhoto(path: String, generation: String? = null): ByteArray {
        val ref = db.document(path)
        val cached = try {
            ref.get(Source.CACHE).awaitResult()
        } catch (_: FirebaseFirestoreException) {
            null
        }
        val snapshot = cached?.takeIf { it.exists() && it.getString("generation") == generation } ?: ref.get().awaitResult()
        return checkNotNull(snapshot.getBlob("image")).toBytes()
    }

    suspend fun loadOlderMessages(groupId: String, oldestMessageId: String, cutoff: Long): List<GroupMessage> {
        val cursor = messages(groupId).document(oldestMessageId).get().awaitResult()
        if (!cursor.exists()) return emptyList()
        return recentMessages(groupId, cutoff)
            .limit(50)
            .startAfter(cursor)
            .get().awaitResult().documents.mapNotNull { it.toMessage() }
    }

    private fun recentMessages(groupId: String, cutoff: Long) = messages(groupId)
        .whereGreaterThanOrEqualTo("createdAt", Timestamp(Date(cutoff)))
        .orderBy("createdAt", Query.Direction.DESCENDING)

    private fun loadingSnapshots(ref: DocumentReference): Flow<DocumentSnapshot?> = flow {
        emit(null)
        emitAll(snapshots(ref))
    }

    private fun snapshots(ref: DocumentReference): Flow<DocumentSnapshot> = callbackFlow {
        val registration = ref.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null) close(error)
            else if (snapshot != null) trySend(snapshot)
        }
        awaitClose { registration.remove() }
    }

    private fun account() = auth.currentUser ?: throw SocialOperationException(R.string.auth_required)
    private fun profile(uid: String) = db.collection("profiles").document(uid)
    private fun directory(uid: String) = db.collection("profileDirectory").document(uid)
    private fun membership(uid: String) = db.collection("memberships").document(uid)
    private fun group(id: String) = db.collection("groups").document(id)
    private fun messages(id: String) = group(id).collection("messages")
    private fun invite(token: String) = db.collection("groupInviteLinks").document(token)
    private fun activeInvitation(id: String) = group(id).collection("assets").document("invitation")
    private fun bodyProfile(uid: String) = db.collection("bodyProfiles").document(uid)

    private fun ensureProfile(transaction: Transaction, uid: String, fallbackNick: String?) {
        val ref = profile(uid)
        if (!transaction.get(ref).exists()) {
            val nick = fallbackNick?.takeIf(String::isNotBlank) ?: throw SocialOperationException(R.string.complete_profile)
            if (!isValidNick(nick)) throw SocialOperationException(R.string.nick_format)
            transaction.set(ref, mapOf("nick" to nick))
            transaction.set(directory(uid), directoryData(nick, false))
        }
    }

    private fun requireGroupSpace(ids: List<String>) {
        if (ids.size >= 3) throw SocialOperationException(R.string.group_limit_reached)
    }

    private fun directoryData(nick: String, bodyPublic: Boolean) = mapOf(
        "nick" to nick,
        "searchNick" to nick.lowercase(Locale.ROOT),
        "bodyPublic" to bodyPublic,
    )

    private fun membershipData(ids: List<String>, changed: String, token: String? = null) =
        mapOf("groupIds" to ids, "changedGroupId" to changed, "inviteToken" to token)

    private suspend fun avatar(uri: Uri) =
        mapOf("generation" to UUID.randomUUID().toString(), "image" to encodeAvatar(context.contentResolver, uri))

    private fun cachedProfile(uid: String) = profileCache.getString("$uid.nick", null)?.let { nick ->
        val generation = profileCache.getString("$uid.photoGeneration", null)
        AccountProfile(uid, nick, "avatars/$uid".takeIf { generation != null }, generation)
    }

    private fun cacheProfile(profile: AccountProfile) {
        profileCache.edit()
            .putString("${profile.uid}.nick", profile.nick)
            .putString("${profile.uid}.photoGeneration", profile.photoGeneration)
            .apply()
    }

    private fun clearCachedProfile(uid: String) {
        profileCache.edit().remove("$uid.nick").remove("$uid.photoGeneration").apply()
    }

    private fun DocumentSnapshot.toProfile(): AccountProfile {
        val generation = getString("photoGeneration")
        return AccountProfile(id, getString("nick").orEmpty(), "avatars/$id".takeIf { generation != null },
            generation, bodyPublic = getBoolean("bodyPublic") == true)
    }

    private fun DocumentSnapshot.toGroup(): GroupSummary {
        val generation = getString("photoGeneration")
        return GroupSummary(
            id, getString("name").orEmpty(), getString("ownerUid").orEmpty(),
            getString("timeZone") ?: "Europe/Lisbon", "groups/$id/assets/avatar".takeIf { generation != null }, generation,
            adminIds = ids("adminIds"),
            memberCount = ids("memberIds").size,
        )
    }

    private fun DocumentSnapshot.ids(field: String) = (get(field) as? List<*>).orEmpty().filterIsInstance<String>()

    private val random = SecureRandom()

    private fun DocumentSnapshot.toBodyProfile(): SharedBodyProfile {
        val values = get("ranks") as? Map<*, *>
        val ranks = MuscleGroup.entries.mapNotNull { group ->
            val stored = values?.get(group.name)
            MuscleRank.entries.firstOrNull { it.name == stored }?.let { group to it }
        }.toMap()
        return SharedBodyProfile(getString("figure") ?: "MALE", ranks)
    }

    private fun DocumentSnapshot.toMessage(): GroupMessage? {
        val timestamp = getTimestamp("createdAt") ?: return null
        return GroupMessage(
            id = id,
            authorUid = getString("authorUid").orEmpty(),
            authorNick = getString("authorNick").orEmpty(),
            text = getString("text").orEmpty(),
            createdAtMillis = timestamp.toDate().time,
        )
    }
}

internal sealed interface ProfileLoadState {
    data object Loading : ProfileLoadState
    data class Ready(val profile: AccountProfile) : ProfileLoadState
    data object Missing : ProfileLoadState
    data class Unavailable(val cachedProfile: AccountProfile?, val accessDenied: Boolean = false) : ProfileLoadState
}

internal data class SocialListState<T>(
    val items: List<T> = emptyList(),
    val loading: Boolean = false,
    val unavailable: Boolean = false,
)

private const val SERVER_WAIT_MS = 5_000L

@OptIn(ExperimentalCoroutinesApi::class)
private fun <T> Flow<SocialListState<T>>.waitForServer(): Flow<SocialListState<T>> = onStart {
    emit(SocialListState(unavailable = true))
}.distinctUntilChanged()
    .transformLatest { state ->
        if (state.unavailable) delay(SERVER_WAIT_MS)
        emit(state)
    }.onStart { emit(SocialListState(loading = true)) }
    .catch { emit(SocialListState(unavailable = true)) }
    .distinctUntilChanged()
    .flowOn(Dispatchers.Default)

internal sealed interface GroupLoadState {
    data object Loading : GroupLoadState
    data class Ready(val group: GroupSummary) : GroupLoadState
    data object Unavailable : GroupLoadState
}

internal class SocialOperationException(val messageRes: Int, vararg val arguments: Any) : Exception()
