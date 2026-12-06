const { randomBytes } = require("node:crypto");
const { getFirestore, FieldValue, Timestamp } = require("firebase-admin/firestore");
const { initializeApp } = require("firebase-admin/app");
const { getStorage } = require("firebase-admin/storage");
const { onCall, HttpsError } = require("firebase-functions/v2/https");

const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { info } = require("firebase-functions/logger");
const { sendSocialPush, socialPushEventId } = require("./social-push");

initializeApp();
const db = getFirestore();
const now = () => FieldValue.serverTimestamp();
const profileRef = (uid) => db.collection("profiles").doc(uid);
const memberRef = (groupId, uid) => db.collection("groups").doc(groupId).collection("members").doc(uid);
const userGroupRef = (uid, groupId) => db.collection("users").doc(uid).collection("groups").doc(groupId);
const invitationRef = (groupId, uid) => db.collection("invitations").doc(`${groupId}_${uid}`);
const inviteLinks = db.collection("groupInviteLinks");
const inviteLifetimeMs = 7 * 24 * 60 * 60 * 1000;

async function invalidatePendingInvitations(groupId) {
  const pending = await db.collection("invitations").where("groupId", "==", groupId).where("status", "==", "pending").get();
  for (let offset = 0; offset < pending.docs.length; offset += 500) {
    const batch = db.batch();
    pending.docs.slice(offset, offset + 500).forEach((invite) => batch.update(invite.ref, { status: "unavailable" }));
    await batch.commit();
  }
}

function uidOf(request) {
  if (!request.auth?.uid) throw new HttpsError("unauthenticated", "Inicia sessão para continuar.");
  return request.auth.uid;
}

function text(value, field, max) {
  if (typeof value !== "string" || !value.trim() || value.trim().length > max) {
    throw new HttpsError("invalid-argument", `${field} inválido.`);
  }
  return value.trim();
}

function validTimeZone(value) {
  try {
    const zone = text(value, "Fuso horário", 80);
    new Intl.DateTimeFormat("pt-PT", { timeZone: zone });
    return zone;
  } catch {
    throw new HttpsError("invalid-argument", "Fuso horário inválido.");
  }
}

function groupRef(value) {
  const id = text(value, "Grupo", 120);
  if (!/^[A-Za-z0-9_-]+$/.test(id)) throw new HttpsError("invalid-argument", "Grupo inválido.");
  return db.collection("groups").doc(id);
}

function requireActiveGroup(group) {
  if (!group.exists || group.get("archived")) {
    throw new HttpsError("failed-precondition", "O grupo já não está disponível.");
  }
}

function addGroupMember(tx, groupDoc, uid, account) {
  if (!account.exists) throw new HttpsError("failed-precondition", "O perfil ainda não foi criado.");
  const count = account.get("groupCount") || 0;
  if (count >= 3) throw new HttpsError("resource-exhausted", "Já pertences a três grupos.");
  const groupId = groupDoc.id;
  tx.create(memberRef(groupId, uid), {
    uid,
    nick: account.get("nick"),
    photoPath: account.get("photoPath") || null,
    photoGeneration: account.get("photoGeneration") || null,
    joinedAt: now(),
  });
  tx.create(userGroupRef(uid, groupId), {
    groupId,
    name: groupDoc.get("name"),
    ownerUid: groupDoc.get("ownerUid"),
    timeZone: groupDoc.get("timeZone"),
  });
  tx.update(account.ref, { groupCount: count + 1 });
  tx.update(groupDoc.ref, { memberCount: (groupDoc.get("memberCount") || 0) + 1 });
}

async function readGroupForInviteLink(tx, token) {
  if (typeof token !== "string" || !/^[a-f0-9]{48}$/.test(token)) {
    throw new HttpsError("invalid-argument", "Link de convite inválido.");
  }
  const invite = await tx.get(inviteLinks.doc(token));
  if (!invite.exists || invite.get("expiresAt").toMillis() <= Date.now()) {
    throw new HttpsError("not-found", "Este link é inválido ou expirou.");
  }
  const group = await tx.get(groupRef(invite.get("groupId")));
  requireActiveGroup(group);
  return group;
}

exports.createProfile = onCall(async (request) => {
  const uid = uidOf(request);
  const nick = text(request.data?.nick, "Nick", 40);
  const ref = profileRef(uid);
  await db.runTransaction(async (tx) => {
    const current = await tx.get(ref);
    if (current.exists) throw new HttpsError("already-exists", "A conta já tem perfil.");
    tx.create(ref, { uid, nick, photoPath: null, photoGeneration: null, groupCount: 0, createdAt: now() });
  });
  return { uid, nick, photoPath: null, photoGeneration: null };
});

exports.updateProfile = onCall(async (request) => {
  const uid = uidOf(request);
  const nick = text(request.data?.nick, "Nick", 40);
  const photoPath = request.data?.photoPath ?? null;
  let photoGeneration = request.data?.photoGeneration ?? null;
  if (photoPath !== null && photoPath !== `avatars/${uid}/profile`) {
    throw new HttpsError("invalid-argument", "Foto de perfil inválida.");
  }
  if (photoPath) {
    const [metadata] = await getStorage().bucket().file(photoPath).getMetadata().catch(() => [null]);
    if (!metadata || Number(metadata.size) > 5 * 1024 * 1024 || !metadata.contentType?.startsWith("image/") || metadata.metadata?.ownerUid !== uid) {
      throw new HttpsError("permission-denied", "A imagem não pertence a esta conta ou não é válida.");
    }
    const currentGeneration = String(metadata.generation);
    if (photoGeneration != null && String(photoGeneration) !== currentGeneration) {
      throw new HttpsError("failed-precondition", "A fotografia foi substituída. Volta a escolhê-la.");
    }
    photoGeneration = currentGeneration;
  } else {
    photoGeneration = null;
  }

  const ref = profileRef(uid);
  await db.runTransaction(async (tx) => {
    const profile = await tx.get(ref);
    if (!profile.exists) throw new HttpsError("failed-precondition", "O perfil ainda não foi criado.");
    const groups = await tx.get(db.collection("users").doc(uid).collection("groups"));
    const memberships = await Promise.all(groups.docs.map((entry) => tx.get(memberRef(entry.id, uid))));
    tx.update(ref, { nick, photoPath, photoGeneration });
    memberships.filter((member) => member.exists).forEach((member) => {
      tx.update(member.ref, { nick, photoPath, photoGeneration });
    });
  });
  return { uid, nick, photoPath, photoGeneration };
});

exports.createGroup = onCall(async (request) => {
  const uid = uidOf(request);
  const name = text(request.data?.name, "Nome do grupo", 60);
  const timeZone = validTimeZone(request.data?.timeZone);
  const group = db.collection("groups").doc();
  const profile = profileRef(uid);
  await db.runTransaction(async (tx) => {
    const owner = await tx.get(profile);
    if (!owner.exists) throw new HttpsError("failed-precondition", "Cria o perfil antes de criar um grupo.");
    if ((owner.get("groupCount") || 0) >= 3) throw new HttpsError("resource-exhausted", "Já pertences a três grupos.");
    tx.create(group, { name, ownerUid: uid, timeZone, memberCount: 1, archived: false, createdAt: now() });
    tx.create(memberRef(group.id, uid), {
      uid,
      nick: owner.get("nick"),
      photoPath: owner.get("photoPath") || null,
      photoGeneration: owner.get("photoGeneration") || null,
      joinedAt: now(),
    });
    tx.create(userGroupRef(uid, group.id), { groupId: group.id, name, ownerUid: uid, timeZone });
    tx.update(profile, { groupCount: (owner.get("groupCount") || 0) + 1 });
  });
  return { groupId: group.id, name, ownerUid: uid, timeZone, memberCount: 1 };
});

exports.createGroupInviteLink = onCall(async (request) => {
  const uid = uidOf(request);
  const group = groupRef(request.data?.groupId);
  const token = randomBytes(24).toString("hex");
  await db.runTransaction(async (tx) => {
    const [groupDoc, member] = await Promise.all([tx.get(group), tx.get(memberRef(group.id, uid))]);
    requireActiveGroup(groupDoc);
    if (!member.exists) throw new HttpsError("permission-denied", "Só os membros podem convidar pessoas.");
    tx.create(inviteLinks.doc(token), {
      groupId: group.id,
      createdAt: now(),
      expiresAt: Timestamp.fromMillis(Date.now() + inviteLifetimeMs),
    });
  });
  return { token };
});

exports.previewGroupInviteLink = onCall(async (request) => {
  uidOf(request);
  return db.runTransaction(async (tx) => {
    const group = await readGroupForInviteLink(tx, request.data?.token);
    return { groupId: group.id, name: group.get("name") };
  });
});

exports.joinGroupInviteLink = onCall(async (request) => {
  const uid = uidOf(request);
  return db.runTransaction(async (tx) => {
    const group = await readGroupForInviteLink(tx, request.data?.token);
    const [member, account] = await Promise.all([tx.get(memberRef(group.id, uid)), tx.get(profileRef(uid))]);
    if (!member.exists) addGroupMember(tx, group, uid, account);
    return { groupId: group.id };
  });
});

exports.updateGroup = onCall(async (request) => {
  const uid = uidOf(request);
  const group = groupRef(request.data?.groupId);
  const name = text(request.data?.name, "Nome do grupo", 60);
  const photoId = request.data?.photoId;
  const requireOwner = (snapshot) => {
    requireActiveGroup(snapshot);
    if (snapshot.get("ownerUid") !== uid) {
      throw new HttpsError("permission-denied", "Só o responsável pode editar o grupo.");
    }
  };
  const patch = { name };
  if (photoId != null) {
    if (typeof photoId !== "string" || !/^[a-f0-9-]{36}$/.test(photoId)) {
      throw new HttpsError("invalid-argument", "Foto de grupo inválida.");
    }
    requireOwner(await group.get());
    const photoPath = `group-avatars/${group.id}/${photoId}`;
    const [metadata] = await getStorage().bucket().file(photoPath).getMetadata().catch(() => [null]);
    if (!metadata || Number(metadata.size) > 5 * 1024 * 1024 ||
        !metadata.contentType?.startsWith("image/") || metadata.metadata?.ownerUid !== uid) {
      throw new HttpsError("failed-precondition", "Não foi possível confirmar a foto de grupo.");
    }
    patch.photoPath = photoPath;
    patch.photoGeneration = String(metadata.generation);
  }
  await db.runTransaction(async (tx) => {
    requireOwner(await tx.get(group));
    tx.update(group, patch);
  });
  return { groupId: group.id };
});

exports.sendInvitation = onCall(async (request) => {
  const uid = uidOf(request);
  const groupId = text(request.data?.groupId, "Grupo", 120);
  const inviteeUid = text(request.data?.inviteeUid, "UID", 128);
  if (inviteeUid === uid) throw new HttpsError("invalid-argument", "Não podes convidar a tua própria conta.");
  const group = db.collection("groups").doc(groupId);
  const inviter = memberRef(groupId, uid);
  const invitee = memberRef(groupId, inviteeUid);
  const recipient = profileRef(inviteeUid);
  const invite = invitationRef(groupId, inviteeUid);
  return db.runTransaction(async (tx) => {
    const [groupDoc, inviterDoc, memberDoc, recipientDoc, inviteDoc] = await Promise.all([
      tx.get(group), tx.get(inviter), tx.get(invitee), tx.get(recipient), tx.get(invite),
    ]);
    if (!groupDoc.exists || groupDoc.get("archived")) throw new HttpsError("not-found", "Grupo indisponível.");
    if (!inviterDoc.exists) throw new HttpsError("permission-denied", "Só os membros podem convidar pessoas.");
    if (!recipientDoc.exists) throw new HttpsError("not-found", "Não foi encontrada uma conta com esse UID.");
    if (memberDoc.exists) return { status: "member", groupId };
    if (inviteDoc.exists && inviteDoc.get("status") === "pending") return { status: "pending", groupId };
    tx.set(invite, {
      groupId,
      groupName: groupDoc.get("name"),
      inviterUid: uid,
      inviterNick: inviterDoc.get("nick"),
      inviteeUid,
      status: "pending",
      createdAt: now(),
    });
    return { status: "pending", groupId };
  });
});

exports.acceptInvitation = onCall(async (request) => {
  const uid = uidOf(request);
  const id = text(request.data?.invitationId, "Convite", 220);
  const invite = db.collection("invitations").doc(id);
  return db.runTransaction(async (tx) => {
    const invitation = await tx.get(invite);
    if (!invitation.exists || invitation.get("inviteeUid") !== uid) {
      throw new HttpsError("permission-denied", "Este convite não pertence à tua conta.");
    }
    const groupId = invitation.get("groupId");
    const group = db.collection("groups").doc(groupId);
    const member = memberRef(groupId, uid);
    const profile = profileRef(uid);
    const [groupDoc, memberDoc, account] = await Promise.all([tx.get(group), tx.get(member), tx.get(profile)]);
    requireActiveGroup(groupDoc);
    if (memberDoc.exists) {
      if (invitation.get("status") === "pending") tx.update(invite, { status: "accepted" });
      return { status: "member", groupId };
    }
    if (invitation.get("status") !== "pending") throw new HttpsError("failed-precondition", "O convite já não está pendente.");
    addGroupMember(tx, groupDoc, uid, account);
    tx.update(invite, { status: "accepted" });
    return { status: "accepted", groupId };
  });
});

exports.declineInvitation = onCall(async (request) => {
  const uid = uidOf(request);
  const invite = db.collection("invitations").doc(text(request.data?.invitationId, "Convite", 220));
  await db.runTransaction(async (tx) => {
    const current = await tx.get(invite);
    if (!current.exists || current.get("inviteeUid") !== uid) throw new HttpsError("permission-denied", "Este convite não pertence à tua conta.");
    if (current.get("status") === "declined") return;
    if (current.get("status") !== "pending") throw new HttpsError("failed-precondition", "O convite já foi respondido.");
    tx.update(invite, { status: "declined" });
  });
  return { status: "declined" };
});

exports.leaveGroup = onCall(async (request) => {
  const uid = uidOf(request);
  const groupId = text(request.data?.groupId, "Grupo", 120);
  const group = db.collection("groups").doc(groupId);
  const member = memberRef(groupId, uid);
  const profile = profileRef(uid);
  const result = await db.runTransaction(async (tx) => {
    const [groupDoc, memberDoc, account, members] = await Promise.all([
      tx.get(group), tx.get(member), tx.get(profile), tx.get(group.collection("members").orderBy("joinedAt")),
    ]);
    if (!groupDoc.exists) throw new HttpsError("permission-denied", "Não pertences a este grupo.");
    if (groupDoc.get("archived")) return { ownerUid: null, archived: true };
    if (!memberDoc.exists) throw new HttpsError("permission-denied", "Não pertences a este grupo.");
    const remaining = members.docs.filter((entry) => entry.id !== uid);
    const ownerLeaves = groupDoc.get("ownerUid") === uid;
    tx.delete(member);
    tx.delete(userGroupRef(uid, groupId));
    if (account.exists) tx.update(profile, { groupCount: Math.max(0, (account.get("groupCount") || 1) - 1) });
    if (ownerLeaves) {
      tx.update(group, {
        ownerUid: remaining[0]?.id || null,
        memberCount: remaining.length,
        archived: remaining.length === 0,
      });
    } else {
      tx.update(group, { memberCount: Math.max(0, (groupDoc.get("memberCount") || 1) - 1) });
    }
    return { ownerUid: ownerLeaves ? (remaining[0]?.id || null) : groupDoc.get("ownerUid"), archived: ownerLeaves && remaining.length === 0 };
  });
  if (result.archived) await invalidatePendingInvitations(groupId);
  return result;
});

exports.sendGroupMessage = onCall(async (request) => {
  const uid = uidOf(request);
  const groupId = text(request.data?.groupId, "Grupo", 120);
  const id = text(request.data?.messageId, "Mensagem", 100);
  const content = text(request.data?.text, "Mensagem", 2000);
  const group = db.collection("groups").doc(groupId);
  const ref = group.collection("messages").doc(id);
  const member = memberRef(groupId, uid);
  const profile = profileRef(uid);
  return db.runTransaction(async (tx) => {
    const [groupDoc, memberDoc, account, current] = await Promise.all([
      tx.get(group), tx.get(member), tx.get(profile), tx.get(ref),
    ]);
    if (!groupDoc.exists || groupDoc.get("archived") || !memberDoc.exists) {
      throw new HttpsError("permission-denied", "Só os membros podem aceder ao chat.");
    }
    if (current.exists) {
      if (current.get("authorUid") === uid && current.get("text") === content) return { messageId: id, duplicate: true };
      throw new HttpsError("already-exists", "O identificador da mensagem já foi usado.");
    }
    if (!account.exists) throw new HttpsError("failed-precondition", "O perfil ainda não foi criado.");
    tx.create(ref, {
      authorUid: uid,
      authorNick: account.get("nick"),
      text: content,
      createdAt: now(),
    });
    return { messageId: id, duplicate: false };
  });
});

async function dispatchSocialPush(event) {
  if (!event.data) return;
  const local = process.env.FUNCTIONS_EMULATOR === "true" || process.env.FIRESTORE_EMULATOR_HOST ||
    process.env.GCLOUD_PROJECT?.startsWith("demo-");
  await sendSocialPush(db, event.data, socialPushEventId(event.data), local
    ? async message => { info("Simulated social push", { destination: message.data.destination }); }
    : message => getMessaging().send(message));
}

exports.pushFriendRequest = onDocumentCreated({ document: "friendships/{id}", retry: true }, dispatchSocialPush);
exports.pushGroupMessage = onDocumentCreated({ document: "groups/{groupId}/messages/{id}", retry: true }, dispatchSocialPush);
