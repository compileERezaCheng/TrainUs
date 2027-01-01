import { minutes } from "./login.mjs";

export const INVITE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
export const INVITE_LENGTH = 24;
export const INVITE_PATTERN = /^[A-HJ-NP-Z2-9]{24}$/;
const HOUR = 3600000;
const DAY = 24 * HOUR;
const CHAT_PAGE = 50;
const MESSAGE_INTERVAL = 2000;
const AVATAR_SIDE = 256;

export function chatCutoff(days, now = Date.now()) {
  const retention = Number.isInteger(days) && days >= 1 && days <= 365 ? days : 7;
  return Math.floor(now / DAY) * DAY - (retention - 1) * DAY;
}

export function isGroupAdmin(group, uid) {
  return Boolean(group && uid && (group.ownerUid === uid || (group.adminIds ?? []).includes(uid)));
}

export function groupAfterLeaving(group, uid) {
  const memberIds = group.memberIds.filter((id) => id !== uid);
  const ownerUid = group.ownerUid === uid ? memberIds[0] ?? null : group.ownerUid;
  return { memberIds, ownerUid, adminIds: (group.adminIds ?? []).filter((id) => id !== uid && id !== ownerUid) };
}

function inviteActive(invite, now = Date.now()) {
  return invite?.createdAt && now - invite.createdAt.toMillis() < 7 * DAY;
}

function membershipData(groupIds, changedGroupId, inviteToken = null) {
  return { groupIds, changedGroupId, inviteToken };
}

function directoryData(nick, bodyPublic) {
  return { nick, searchNick: nick.toLowerCase(), bodyPublic };
}

// Both apps store JPEG avatars of up to 256 px. The size comes from the header, before the browser decodes anything.
export function validAvatar(bytes) {
  if (!(bytes?.length > 4 && bytes.length <= 65536) || bytes[0] !== 0xff || bytes[1] !== 0xd8) return false;
  for (let at = 2; at + 9 <= bytes.length && bytes[at] === 0xff;) {
    const marker = bytes[at + 1];
    if (marker === 0xff) { at += 1; continue; }
    if (marker >= 0xc0 && marker <= 0xcf && ![0xc4, 0xc8, 0xcc].includes(marker)) {
      const height = bytes[at + 5] * 256 + bytes[at + 6];
      const width = bytes[at + 7] * 256 + bytes[at + 8];
      return width > 0 && height > 0 && Math.max(width, height) <= AVATAR_SIDE;
    }
    if (marker === 0xda || marker === 0xd9) return false;
    at += 2 + bytes[at + 2] * 256 + bytes[at + 3];
  }
  return false;
}

export async function encodeSocialAvatar(file, sdk) {
  if (!file?.size) return null;
  const url = URL.createObjectURL(file);
  try {
    const image = new Image();
    image.src = url;
    await image.decode();
    const scale = Math.min(1, AVATAR_SIDE / Math.max(image.naturalWidth, image.naturalHeight));
    const canvas = document.createElement("canvas");
    canvas.width = Math.max(1, Math.round(image.naturalWidth * scale));
    canvas.height = Math.max(1, Math.round(image.naturalHeight * scale));
    const context = canvas.getContext("2d", { alpha: false });
    context.drawImage(image, 0, 0, canvas.width, canvas.height);
    for (const quality of [0.85, 0.7, 0.55, 0.4]) {
      const jpeg = await new Promise((resolve) => canvas.toBlob(resolve, "image/jpeg", quality));
      if (jpeg?.size && jpeg.size <= 65536) {
        return { generation: crypto.randomUUID(), image: sdk.Bytes.fromUint8Array(new Uint8Array(await jpeg.arrayBuffer())) };
      }
    }
    throw new Error("Escolhe uma imagem mais pequena.");
  } finally {
    URL.revokeObjectURL(url);
  }
}

export function socialStore(db, sdk, uid) {
  const doc = (...path) => sdk.doc(db, ...path);
  const collection = (...path) => sdk.collection(db, ...path);
  const profile = (id = uid) => doc("profiles", id);
  const directory = (id = uid) => doc("profileDirectory", id);
  const membership = (id = uid) => doc("memberships", id);
  const group = (id) => doc("groups", id);
  const invite = (code) => doc("groupInviteLinks", code);
  const activeInvitation = (id) => doc("groups", id, "assets", "invitation");
  const friendship = (id) => doc("friendships", id);
  const messageCollection = (id) => collection("groups", id, "messages");
  const tx = (work) => sdk.runTransaction(db, work);
  const decode = (snapshot) => snapshot.exists() ? { ...snapshot.data(), id: snapshot.id } : null;
  const records = (snapshot) => snapshot.docs.map(decode);
  const online = async (ref) => decode(await sdk.getDocFromServer(ref));
  const watch = (ref, convert, receive, failed) =>
    sdk.onSnapshot(ref, { includeMetadataChanges: true }, (snapshot) => {
      if (!snapshot.metadata.fromCache) receive(convert(snapshot));
    }, failed);
  const requireGroupSpace = (ids) => {
    if (ids.length >= 3) throw new Error("Já pertences a três grupos.");
  };
  const requireAdmin = (data) => {
    if (!isGroupAdmin(data, uid)) throw new Error("Esta ação é reservada aos responsáveis do grupo.");
  };
  const requireOwner = (data) => {
    if (data?.ownerUid !== uid) throw new Error("Esta ação é reservada ao dono do grupo.");
  };
  const requireProfile = (data) => {
    if (!data?.nick) throw new Error("Completa o teu perfil primeiro.");
  };
  const chatQuery = (id, cutoff, after) => sdk.query(messageCollection(id),
    sdk.where("createdAt", ">=", sdk.Timestamp.fromMillis(cutoff)), sdk.orderBy("createdAt", "desc"),
    ...(after ? [sdk.startAfter(after)] : []), sdk.limit(CHAT_PAGE));
  const chatRead = (snapshot) => ({ messages: records(snapshot).filter((message) => message.createdAt),
    cursor: snapshot.docs.at(-1), hasMore: snapshot.size === CHAT_PAGE });

  let nextMessageAt = 0;

  return {
    watchMembership: (receive, failed) => watch(membership(), decode, receive, failed),
    watchGroup: (id, receive, failed) => watch(group(id), decode, receive, failed),
    watchFriends: (receive, failed) => watch(sdk.query(collection("friendships"), sdk.where("uids", "array-contains", uid)), records, receive, failed),
    watchChat: (id, cutoff, receive, failed) => watch(chatQuery(id, cutoff), chatRead, receive, failed),
    async olderMessages(id, cutoff, cursor) {
      return chatRead(await sdk.getDocsFromServer(chatQuery(id, cutoff, cursor)));
    },
    async watchableRetention() {
      return (await online(doc("appConfig", "chat")))?.retentionDays;
    },
    async readProfile(id) {
      const listing = await online(directory(id));
      const saved = await online(profile(id)).catch((error) => {
        if (error.code === "permission-denied") return null;
        throw error;
      });
      if (!listing && !saved) return null;
      return { ...(listing ?? {}), ...(saved ?? {}), bodyPublic: listing?.bodyPublic === true };
    },
    readBody: (id) => online(doc("bodyProfiles", id)).catch((error) => {
      if (error.code === "permission-denied") return null;
      throw error;
    }),
    async readAvatar(ref, generation) {
      if (!generation) return "";
      try {
        const snapshot = await online(ref);
        return snapshot?.generation === generation && validAvatar(snapshot.image?.toUint8Array())
          ? "data:image/jpeg;base64," + snapshot.image.toBase64() : "";
      } catch (error) {
        if (error.code === "permission-denied") return "";
        throw error;
      }
    },
    profileAvatar: (id) => doc("avatars", id),
    groupAvatar: (id) => doc("groups", id, "assets", "avatar"),
    async searchProfiles(input) {
      const term = input.trim().slice(0, 128);
      if (!term) return [];
      const matches = (prefix) => sdk.getDocsFromServer(sdk.query(collection("profileDirectory"),
        sdk.orderBy("searchNick"), sdk.startAt(prefix), sdk.endAt(prefix + "\uf8ff"), sdk.limit(20))).then(records);
      const prefix = term.toLowerCase();
      const compact = prefix.replace(/\s+/g, "");
      let found = (await matches(prefix)).filter((item) => item.id !== uid);
      if (!found.length && compact && compact !== prefix) found = await matches(compact);
      if (/^[A-Za-z0-9_-]{20,}$/.test(term)) {
        const exact = await online(directory(term));
        if (exact) found.unshift(exact);
      }
      return [...new Map(found.filter((item) => item.id !== uid).map((item) => [item.id, item])).values()].slice(0, 20);
    },
    async requestFriend(id) {
      const pair = uid + ":" + id;
      const limit = doc("friendRequestLimits", pair);
      try {
        await tx(async (t) => {
          t.set(friendship(pair), {
            fromUid: uid, toUid: id, uids: [uid, id], accepted: false, createdAt: sdk.serverTimestamp(),
          });
          t.set(limit, { sentAt: sdk.serverTimestamp() });
        });
      } catch (error) {
        const sentAt = error.code === "permission-denied" && (await online(limit))?.sentAt;
        const wait = sentAt ? sentAt.toMillis() + HOUR - Date.now() : 0;
        if (wait > 0) throw new Error("Já enviaste um pedido a esta pessoa há pouco. Tenta novamente daqui a " + minutes(wait / 1000) + ".");
        throw error;
      }
    },
    acceptFriend: (id) => sdk.updateDoc(friendship(id), { accepted: true }),
    removeFriend: (id) => sdk.deleteDoc(friendship(id)),
    updateProfile(nick, bodyPublic, avatar) {
      return tx(async (t) => {
        // null: the control was not touched, so keep whatever another device saved.
        const visible = bodyPublic ?? (await t.get(directory())).data()?.bodyPublic === true;
        t.set(profile(), { nick, ...(avatar ? { photoGeneration: avatar.generation } : {}) }, { merge: true });
        if (avatar) t.set(doc("avatars", uid), avatar);
        t.set(directory(), directoryData(nick, visible));
      });
    },
    createGroup(name, timeZone) {
      const ref = sdk.doc(collection("groups"));
      return tx(async (t) => {
        const ids = (await t.get(membership())).data()?.groupIds ?? [];
        requireGroupSpace(ids);
        requireProfile((await t.get(profile())).data());
        t.set(ref, { name, timeZone, ownerUid: uid, memberIds: [uid] });
        t.set(membership(), membershipData([...ids, ref.id], ref.id));
        return ref.id;
      });
    },
    async invitePreview(code) {
      const data = await online(invite(code)).catch((error) => {
        if (error.code === "permission-denied") throw new Error("Código inválido ou expirado.");
        throw error;
      });
      if (!inviteActive(data)) throw new Error("Código inválido ou expirado.");
      return data;
    },
    joinGroup(code) {
      return tx(async (t) => {
        const data = (await t.get(invite(code))).data();
        if (!inviteActive(data)) throw new Error("Código inválido ou expirado.");
        const ids = (await t.get(membership())).data()?.groupIds ?? [];
        if (!ids.includes(data.groupId)) {
          requireGroupSpace(ids);
          requireProfile((await t.get(profile())).data());
          t.update(group(data.groupId), { memberIds: sdk.arrayUnion(uid) });
          t.set(membership(), membershipData([...ids, data.groupId], data.groupId, code));
        }
        return data.groupId;
      });
    },
    async currentGroupCode(id) {
      const code = (await online(activeInvitation(id)))?.code;
      if (!code) return null;
      const link = await online(invite(code)).catch((error) => {
        if (error.code === "permission-denied") return null;
        throw error;
      });
      return inviteActive(link) ? code : null;
    },
    async groupCode(id) {
      for (let attempt = 0; attempt < 10; attempt += 1) {
        const random = crypto.getRandomValues(new Uint8Array(INVITE_LENGTH));
        const candidate = Array.from(random, (value) => INVITE_ALPHABET[value % INVITE_ALPHABET.length]).join("");
        const code = await tx(async (t) => {
          const current = (await t.get(group(id))).data();
          if (!current) throw new Error("O grupo já não está disponível.");
          if (!isGroupAdmin(current, uid)) return null;
          const ref = invite(candidate);
          if ((await t.get(ref)).exists()) return "";
          t.set(ref, { groupId: id, name: current.name, createdAt: sdk.serverTimestamp() });
          t.set(activeInvitation(id), { code: candidate });
          return candidate;
        }).catch((error) => {
          if (error.code === "permission-denied") return "";
          throw error;
        });
        if (code !== "") return code;
      }
      throw new Error("Não foi possível gerar um código.");
    },
    revokeGroupCode: (id) => sdk.deleteDoc(activeInvitation(id)),
    updateGroup(id, name, avatar) {
      return tx(async (t) => {
        const ref = group(id);
        const current = (await t.get(ref)).data();
        requireAdmin(current);
        const code = name !== current.name ? (await t.get(activeInvitation(id))).data()?.code : null;
        const link = code ? invite(code) : null;
        const active = link && inviteActive((await t.get(link)).data());
        if (active) t.update(link, { name });
        if (avatar) t.set(doc("groups", id, "assets", "avatar"), avatar);
        t.update(ref, { name, ...(avatar ? { photoGeneration: avatar.generation } : {}) });
      });
    },
    promote(id, member) {
      return tx(async (t) => {
        const ref = group(id);
        const current = (await t.get(ref)).data();
        requireOwner(current);
        if (current.memberIds.includes(member) && !isGroupAdmin(current, member)) t.update(ref, { adminIds: sdk.arrayUnion(member) });
      });
    },
    demote(id, member) {
      return tx(async (t) => {
        const ref = group(id);
        const current = (await t.get(ref)).data();
        requireOwner(current);
        if (current.adminIds?.includes(member)) t.update(ref, { adminIds: sdk.arrayRemove(member) });
      });
    },
    removeMember(id, member) {
      return tx(async (t) => {
        const ref = group(id);
        const current = (await t.get(ref)).data();
        requireAdmin(current);
        if (member === current.ownerUid || member === uid || !current.memberIds.includes(member)) {
          throw new Error("O membro já não pode ser removido.");
        }
        if (isGroupAdmin(current, member)) requireOwner(current);
        const updates = { memberIds: sdk.arrayRemove(member) };
        if (current.adminIds?.includes(member)) updates.adminIds = sdk.arrayRemove(member);
        t.update(ref, updates);
        t.update(membership(member), { groupIds: sdk.arrayRemove(id), changedGroupId: id, inviteToken: null });
        t.delete(activeInvitation(id));
      });
    },
    leaveGroup(id) {
      return tx(async (t) => {
        const ids = (await t.get(membership())).data()?.groupIds ?? [];
        if (!ids.includes(id)) return;
        const ref = group(id);
        const current = (await t.get(ref)).data();
        const update = groupAfterLeaving(current, uid);
        if (update.adminIds.length === (current.adminIds?.length ?? 0)) delete update.adminIds;
        t.update(ref, update);
        t.set(membership(), membershipData(ids.filter((item) => item !== id), id));
      });
    },
    async sendMessage(id, messageId, text) {
      const interval = (ms) => new Promise((resolve) => setTimeout(resolve, ms));
      const send = () => tx(async (t) => {
        const ref = doc("groups", id, "messages", messageId);
        if ((await t.get(ref)).exists()) return;
        const author = (await t.get(profile())).data();
        requireProfile(author);
        t.set(ref, { authorUid: uid, authorNick: author.nick, text, createdAt: sdk.serverTimestamp() });
        t.set(doc("messageLimits", uid), { groupId: id, messageId, sentAt: sdk.serverTimestamp() });
      });
      await interval(Math.max(0, nextMessageAt - performance.now()));
      try {
        await send();
      } catch (error) {
        if (error.code !== "permission-denied") throw error;
        // Another tab or device may have sent a message less than 2 seconds ago.
        await interval(MESSAGE_INTERVAL);
        await send();
      }
      nextMessageAt = performance.now() + MESSAGE_INTERVAL;
    },
  };
}
