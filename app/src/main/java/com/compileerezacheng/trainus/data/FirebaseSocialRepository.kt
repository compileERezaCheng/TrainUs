package com.compileerezacheng.trainus.data

import android.content.Context
import android.net.Uri
import com.compileerezacheng.trainus.domain.AccountProfile
import com.compileerezacheng.trainus.R
import com.compileerezacheng.trainus.domain.GroupMember
import com.compileerezacheng.trainus.domain.GroupMessage
import com.compileerezacheng.trainus.domain.GroupSummary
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
import java.util.UUID
import kotlinx.coroutines.Dispatchers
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

    fun observeMessages(groupId: String): Flow<SocialListState<GroupMessage>> = callbackFlow {
        val registration = messages(groupId).orderBy("createdAt", Query.Direction.DESCENDING).limit(50)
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
        val ref = profile(account().uid)
        db.runTransaction { transaction ->
            if (!transaction.get(ref).exists()) transaction.set(ref, mapOf("nick" to nick))
        }.awaitResult()
    }

    suspend fun updateProfile(nick: String, photo: Uri?) {
        val ref = profile(account().uid)
        val avatar = photo?.let { avatar(it) }
        db.runTransaction { transaction ->
            transaction.get(ref)
            val updates = mutableMapOf<String, Any>("nick" to nick)
            if (avatar != null) {
                updates["photoGeneration"] = checkNotNull(avatar["generation"])
                transaction.set(db.document("avatars/${ref.id}"), avatar)
            }
            transaction.set(ref, updates, SetOptions.merge())
        }.awaitResult()
    }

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

    suspend fun createGroupInviteLink(groupId: String): String {
        val token = ByteArray(24).also(random::nextBytes).joinToString("") { "%02x".format(it) }
        db.runTransaction { transaction ->
            val current = transaction.get(group(groupId))
            transaction.set(invite(token), mapOf(
                "groupId" to groupId,
                "name" to checkNotNull(current.getString("name")),
                "createdAt" to FieldValue.serverTimestamp(),
            ))
        }.awaitResult()
        return token
    }

    suspend fun previewGroupInviteLink(token: String): String = try {
        invite(token).get(Source.SERVER).awaitResult().getString("name")
            ?: throw SocialOperationException(R.string.invalid_or_expired_invite)
    } catch (failure: FirebaseFirestoreException) {
        if (failure.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
            throw SocialOperationException(R.string.invalid_or_expired_invite)
        }
        throw failure
    }

    suspend fun joinGroupInviteLink(token: String): String {
        val user = account()
        val entry = membership(user.uid)
        return db.runTransaction { transaction ->
            val link = transaction.get(invite(token))
            val groupId = link.getString("groupId") ?: throw SocialOperationException(R.string.invalid_or_expired_invite)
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

    suspend fun updateGroup(groupId: String, name: String, photo: Uri?) {
        val ref = group(groupId)
        val avatar = photo?.let { avatar(it) }
        db.runTransaction { transaction ->
            transaction.get(ref)
            val updates = mutableMapOf<String, Any>("name" to name)
            if (avatar != null) {
                updates["photoGeneration"] = checkNotNull(avatar["generation"])
                transaction.set(ref.collection("assets").document("avatar"), avatar)
            }
            transaction.update(ref, updates)
        }.awaitResult()
    }

    suspend fun leaveGroup(groupId: String) {
        val uid = account().uid
        val entry = membership(uid)
        val ref = group(groupId)
        db.runTransaction { transaction ->
            val ids = transaction.get(entry).ids("groupIds")
            if (groupId in ids) {
                val remaining = transaction.get(ref).ids("memberIds") - uid
                transaction.update(ref, mapOf("memberIds" to remaining, "ownerUid" to remaining.firstOrNull()))
                transaction.set(entry, membershipData(ids - groupId, groupId))
            }
        }.awaitResult()
    }

    suspend fun sendMessage(groupId: String, messageId: String, text: String) {
        val uid = account().uid
        val ref = messages(groupId).document(messageId)
        db.runTransaction { transaction ->
            if (!transaction.get(ref).exists()) {
                val nick = checkNotNull(transaction.get(profile(uid)).getString("nick"))
                transaction.set(ref, mapOf(
                    "authorUid" to uid, "authorNick" to nick, "text" to text,
                    "createdAt" to FieldValue.serverTimestamp(),
                ))
            }
        }.awaitResult()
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

    suspend fun loadOlderMessages(groupId: String, oldestMessageId: String): List<GroupMessage> {
        val cursor = messages(groupId).document(oldestMessageId).get().awaitResult()
        if (!cursor.exists()) return emptyList()
        return messages(groupId)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(50)
            .startAfter(cursor)
            .get().awaitResult().documents.mapNotNull { it.toMessage() }
    }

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
    private fun membership(uid: String) = db.collection("memberships").document(uid)
    private fun group(id: String) = db.collection("groups").document(id)
    private fun messages(id: String) = group(id).collection("messages")
    private fun invite(token: String) = db.collection("groupInviteLinks").document(token)

    private fun ensureProfile(transaction: Transaction, uid: String, fallbackNick: String?) {
        val ref = profile(uid)
        if (!transaction.get(ref).exists()) {
            val nick = fallbackNick?.takeIf(String::isNotBlank) ?: throw SocialOperationException(R.string.complete_profile)
            transaction.set(ref, mapOf("nick" to nick))
        }
    }

    private fun requireGroupSpace(ids: List<String>) {
        if (ids.size >= 3) throw SocialOperationException(R.string.group_limit_reached)
    }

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
        return AccountProfile(id, getString("nick").orEmpty(), "avatars/$id".takeIf { generation != null }, generation)
    }

    private fun DocumentSnapshot.toGroup(): GroupSummary {
        val generation = getString("photoGeneration")
        return GroupSummary(
            id, getString("name").orEmpty(), getString("ownerUid").orEmpty(),
            getString("timeZone") ?: "Europe/Lisbon", "groups/$id/assets/avatar".takeIf { generation != null }, generation,
        )
    }

    private fun DocumentSnapshot.ids(field: String) = (get(field) as? List<*>).orEmpty().filterIsInstance<String>()

    private val random = SecureRandom()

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

internal class SocialOperationException(val messageRes: Int) : Exception()
