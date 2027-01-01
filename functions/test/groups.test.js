const assert = require("node:assert/strict");
const { randomBytes, randomUUID } = require("node:crypto");
const { test } = require("node:test");
const { initializeApp, deleteApp } = require("firebase/app");
const { connectAuthEmulator, createUserWithEmailAndPassword, getAuth } = require("firebase/auth");
const { initializeApp: initializeAdminApp, deleteApp: deleteAdminApp } = require("firebase-admin/app");
const { getFirestore: getAdminFirestore, Timestamp } = require("firebase-admin/firestore");
const {
  arrayRemove, arrayUnion, Bytes, collection, connectFirestoreEmulator, deleteDoc, doc, endAt, getDocFromServer, getDocsFromServer,
  getFirestore, limit, orderBy, query, runTransaction, serverTimestamp, setDoc, startAt, updateDoc, where, writeBatch,
} = require("firebase/firestore");
const { verifySession } = require("./mfa-session");

const projectId = "demo-trainus";
const denied = { code: "permission-denied" };
const image = Bytes.fromUint8Array(new Uint8Array([255, 216, 255, 217]));
const profile = (account, uid = account.uid) => doc(account.db, "profiles", uid);
const membership = (account, uid = account.uid) => doc(account.db, "memberships", uid);
const group = (account, id) => doc(account.db, "groups", id);
const invite = (account, token) => doc(account.db, "groupInviteLinks", token);
const activeInvitation = (account, id) => doc(account.db, "groups", id, "assets", "invitation");
const newCode = () => [...randomBytes(24)].map(byte => "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"[byte % 32]).join("");
const idsOf = (snapshot) => snapshot.get("groupIds") ?? [];
const membershipData = (groupIds, changedGroupId, inviteToken = null) => ({ groupIds, changedGroupId, inviteToken });

async function account(testContext, nick, createProfile = true) {
  const app = initializeApp({ projectId, apiKey: "emulator-api-key" }, randomUUID());
  testContext.after(() => deleteApp(app));
  const auth = getAuth(app);
  connectAuthEmulator(auth, "http://127.0.0.1:9099", { disableWarnings: true });
  const db = getFirestore(app);
  connectFirestoreEmulator(db, "127.0.0.1", 8080);
  const { user } = await createUserWithEmailAndPassword(auth, randomUUID() + "@trainus.test", "local-test-123");
  await verifySession(user);
  const result = { db, uid: user.uid };
  if (createProfile) await setDoc(profile(result), { nick });
  return result;
}

async function createGroup(owner, name, missingProfileNick = null) {
  const ref = doc(collection(owner.db, "groups"));
  await runTransaction(owner.db, async (transaction) => {
    const ids = idsOf(await transaction.get(membership(owner)));
    if (missingProfileNick) transaction.set(profile(owner), { nick: missingProfileNick });
    transaction.set(ref, { name, timeZone: "Europe/Lisbon", ownerUid: owner.uid, memberIds: [owner.uid] });
    transaction.set(membership(owner), membershipData([...ids, ref.id], ref.id));
  });
  return ref.id;
}

async function share(account, groupId) {
  const token = newCode();
  await runTransaction(account.db, async (transaction) => {
    const name = (await transaction.get(group(account, groupId))).get("name");
    transaction.set(invite(account, token), { groupId, name, createdAt: serverTimestamp() });
    transaction.set(activeInvitation(account, groupId), { code: token });
  });
  return token;
}

async function join(account, token, overrideGroupId = null) {
  return runTransaction(account.db, async (transaction) => {
    const link = await transaction.get(invite(account, token));
    const id = overrideGroupId ?? link.get("groupId");
    const ref = membership(account);
    const ids = idsOf(await transaction.get(ref));
    if (!ids.includes(id)) {
      transaction.update(group(account, id), "memberIds", arrayUnion(account.uid));
      transaction.set(ref, membershipData([...ids, id], id, token));
    }
    return id;
  });
}

async function leave(account, id) {
  await runTransaction(account.db, async (transaction) => {
    const entry = membership(account);
    const ids = idsOf(await transaction.get(entry));
    const ref = group(account, id);
    const current = await transaction.get(ref);
    const remaining = current.get("memberIds").filter(uid => uid !== account.uid);
    const ownerUid = current.get("ownerUid") === account.uid ? remaining[0] ?? null : current.get("ownerUid");
    const admins = current.get("adminIds");
    const changes = { memberIds: remaining, ownerUid };
    if (admins) changes.adminIds = admins.filter(uid => uid !== account.uid && uid !== ownerUid);
    transaction.update(ref, changes);
    transaction.set(entry, membershipData(ids.filter(groupId => groupId !== id), id));
  });
}

// A message or a friend request commits together with the document that starts its interval.
function sendMessage(account, groupId, messageId, data, limitData = {}) {
  const batch = writeBatch(account.db);
  batch.set(doc(account.db, "groups", groupId, "messages", messageId), data);
  batch.set(doc(account.db, "messageLimits", account.uid), {
    groupId, messageId, sentAt: serverTimestamp(), ...limitData,
  });
  return batch.commit();
}

function requestFriend(account, toUid) {
  const id = account.uid + ":" + toUid;
  const batch = writeBatch(account.db);
  batch.set(doc(account.db, "friendships", id), {
    fromUid: account.uid, toUid, uids: [account.uid, toUid], accepted: false, createdAt: serverTimestamp(),
  });
  batch.set(doc(account.db, "friendRequestLimits", id), { sentAt: serverTimestamp() });
  return batch.commit();
}

function adminDb(testContext) {
  const admin = initializeAdminApp({ projectId }, randomUUID());
  testContext.after(() => deleteAdminApp(admin));
  return getAdminFirestore(admin);
}

const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

test("creates and edits a profile and checks who can read its image", async (t) => {
  const owner = await account(t, "", false);
  const guest = await account(t, "Guest");
  const avatar = doc(owner.db, "avatars", owner.uid);
  const generation = randomUUID();
  await assert.rejects(setDoc(avatar, { generation, image }), denied);
  const save = writeBatch(owner.db);
  save.set(profile(owner), { nick: "Original", photoGeneration: generation }, { merge: true });
  save.set(avatar, { generation, image });
  await save.commit();
  await assert.rejects(updateDoc(profile(owner), { nick: "New name" }), denied);
  await assert.rejects(updateDoc(profile(owner), { nick: "New\u00A0name" }), denied);
  await updateDoc(profile(owner), { nick: "NewName" });
  assert.equal((await getDocFromServer(profile(owner))).get("nick"), "NewName");
  await assert.rejects(getDocFromServer(profile(guest, owner.uid)), denied);
  await assert.rejects(getDocFromServer(doc(guest.db, avatar.path)), denied);
  const oversized = writeBatch(owner.db);
  const next = randomUUID();
  oversized.update(profile(owner), { photoGeneration: next });
  oversized.set(avatar, { generation: next, image: Bytes.fromUint8Array(new Uint8Array(65537)) });
  await assert.rejects(oversized.commit(), denied);
  assert.equal((await getDocFromServer(avatar)).get("generation"), generation);

  const id = await createGroup(owner, "TrainUs");
  await join(guest, await share(owner, id));
  assert.equal((await getDocFromServer(profile(guest, owner.uid))).get("nick"), "NewName");
  assert.deepEqual((await getDocFromServer(doc(guest.db, avatar.path))).get("image").toUint8Array(), image.toUint8Array());
  await assert.rejects(updateDoc(profile(guest, owner.uid), { nick: "Forged" }), denied);
  await assert.rejects(getDocFromServer(membership(guest, owner.uid)), denied);
});

test("secures group details, invitations, photos, chat and owner transfer", async (t) => {
  const owner = await account(t, "", false);
  const guest = await account(t, "Guest");
  const outsider = await account(t, "Outsider");
  await assert.rejects(setDoc(profile(owner), { nick: "Signup name" }), denied);
  const id = await createGroup(owner, "Original", "SignupName");
  assert.equal((await getDocFromServer(profile(owner))).get("nick"), "SignupName");
  const otherId = await createGroup(owner, "Other");
  const token = await share(owner, id);
  const guestGroup = group(guest, id);
  const groupAvatar = doc(owner.db, "groups", id, "assets", "avatar");
  assert.equal((await getDocFromServer(invite(guest, token))).get("name"), "Original");
  await assert.rejects(getDocFromServer(guestGroup), denied);
  await assert.rejects(getDocsFromServer(collection(guest.db, "groupInviteLinks")), denied);
  await assert.rejects(join(guest, token, otherId), denied);
  await assert.rejects(setDoc(membership(guest), membershipData([id], id, token)), denied);
  assert.equal(await join(guest, token), id);
  assert.equal(await join(guest, token), id);
  assert.deepEqual((await getDocFromServer(guestGroup)).get("memberIds"), [owner.uid, guest.uid]);
  await assert.rejects(updateDoc(guestGroup, { name: "Forged" }), denied);

  const generation = randomUUID();
  const save = writeBatch(owner.db);
  save.update(group(owner, id), { name: "Renamed", photoGeneration: generation });
  save.set(groupAvatar, { generation, image });
  await save.commit();
  assert.equal((await getDocFromServer(guestGroup)).get("name"), "Renamed");
  assert.deepEqual((await getDocFromServer(doc(guest.db, groupAvatar.path))).get("image").toUint8Array(), image.toUint8Array());
  await assert.rejects(getDocFromServer(doc(outsider.db, groupAvatar.path)), denied);
  await assert.rejects(updateDoc(doc(guest.db, groupAvatar.path), { image }), denied);

  const messageId = randomUUID();
  const messagePath = ["groups", id, "messages", messageId];
  const content = { authorUid: guest.uid, authorNick: "Guest", text: "Hello", createdAt: serverTimestamp() };
  await assert.rejects(sendMessage(outsider, id, messageId, { ...content, authorUid: outsider.uid }), denied);
  await assert.rejects(sendMessage(guest, id, messageId, { ...content, authorNick: "Forged" }), denied);
  await sendMessage(guest, id, messageId, content);
  assert.equal((await getDocFromServer(doc(owner.db, ...messagePath))).get("authorUid"), guest.uid);

  await leave(owner, id);
  assert.equal((await getDocFromServer(guestGroup)).get("ownerUid"), guest.uid);
  await assert.rejects(getDocFromServer(group(owner, id)), denied);
  await leave(guest, id);
  await assert.rejects(getDocFromServer(invite(guest, token)), denied);
});

test("delegates group administration and protects the owner during removals", async (t) => {
  const owner = await account(t, "Owner");
  const admin = await account(t, "Admin");
  const member = await account(t, "Member");
  const outsider = await account(t, "Outsider");
  const id = await createGroup(owner, "Group");
  const otherId = await createGroup(member, "Other");
  const token = await share(owner, id);
  await join(admin, token);
  await join(member, token);

  function kick(actor, target, changes = {}) {
    const batch = writeBatch(actor.db);
    batch.update(group(actor, id), { memberIds: arrayRemove(target.uid), ...changes });
    batch.update(membership(actor, target.uid), {
      groupIds: arrayRemove(id), changedGroupId: id, inviteToken: null,
    });
    batch.delete(activeInvitation(actor, id));
    return batch.commit();
  }

  const code = newCode();
  function setCode(actor) {
    const batch = writeBatch(actor.db);
    batch.set(invite(actor, code), { groupId: id, name: "Group", createdAt: serverTimestamp() });
    batch.set(activeInvitation(actor, id), { code });
    return batch.commit();
  }

  await assert.rejects(updateDoc(group(member, id), { adminIds: arrayUnion(member.uid) }), denied);
  await assert.rejects(updateDoc(group(owner, id), { adminIds: arrayUnion(outsider.uid) }), denied);
  await assert.rejects(kick(member, admin), denied);
  await assert.rejects(setCode(member), denied);
  await updateDoc(group(owner, id), { adminIds: arrayUnion(admin.uid) });
  await setCode(admin);
  await assert.rejects(getDocFromServer(invite(outsider, token)), denied);
  await assert.rejects(getDocFromServer(activeInvitation(member, id)), denied);

  const generation = randomUUID();
  const save = writeBatch(admin.db);
  save.update(group(admin, id), { name: "Updated", photoGeneration: generation });
  save.update(invite(admin, code), { name: "Updated" });
  save.set(doc(admin.db, "groups", id, "assets", "avatar"), { generation, image });
  await save.commit();
  assert.equal((await getDocFromServer(invite(member, code))).get("name"), "Updated");

  await assert.rejects(kick(admin, owner), denied);
  await assert.rejects(kick(admin, owner, { ownerUid: admin.uid }), denied);
  await assert.rejects(updateDoc(group(admin, id), { memberIds: arrayRemove(member.uid) }), denied);
  await assert.rejects(updateDoc(membership(admin, member.uid), {
    groupIds: arrayRemove(id), changedGroupId: id, inviteToken: null,
  }), denied);
  await assert.rejects(getDocFromServer(membership(admin, member.uid)), denied);

  await assert.rejects(updateDoc(group(admin, id), { adminIds: arrayUnion(member.uid) }), denied);
  await updateDoc(group(owner, id), { adminIds: arrayUnion(member.uid) });
  await assert.rejects(kick(owner, member), denied);
  await assert.rejects(kick(admin, member), denied);
  await assert.rejects(kick(admin, member, { adminIds: arrayRemove(member.uid) }), denied);
  for (const uid of [member.uid, admin.uid]) {
    await assert.rejects(updateDoc(group(admin, id), { adminIds: arrayRemove(uid) }), denied);
  }
  await updateDoc(group(owner, id), { adminIds: arrayRemove(member.uid) });
  assert.deepEqual((await getDocFromServer(group(owner, id))).get("adminIds"), [admin.uid]);
  await assert.rejects(updateDoc(group(member, id), { name: "Demoted" }), denied);
  await updateDoc(group(owner, id), { adminIds: arrayUnion(member.uid) });
  await assert.rejects(updateDoc(group(owner, id), { adminIds: [] }), denied);
  await assert.rejects(updateDoc(group(owner, id), { adminIds: [member.uid, admin.uid] }), denied);
  await kick(owner, member, { adminIds: arrayRemove(member.uid) });
  assert.deepEqual(idsOf(await getDocFromServer(membership(member))), [otherId]);
  await assert.rejects(getDocFromServer(group(member, id)), denied);
  assert.deepEqual((await getDocFromServer(group(owner, id))).get("adminIds"), [admin.uid]);

  await assert.rejects(join(member, code), denied);
  await join(member, await share(admin, id));
  await assert.rejects(updateDoc(group(member, id), { name: "Rejoined" }), denied);
  await leave(owner, id);
  const transferred = await getDocFromServer(group(admin, id));
  assert.equal(transferred.get("ownerUid"), admin.uid);
  assert.deepEqual(transferred.get("adminIds"), []);
  await kick(admin, member);
  assert.deepEqual(idsOf(await getDocFromServer(membership(member))), [otherId]);
});

test("enforces three groups in the rules with concurrent joins and direct creation", async (t) => {
  const owner = await account(t, "Owner");
  const guest = await account(t, "Guest");
  const groups = await Promise.all(["A", "B"].map(async name => share(owner, await createGroup(owner, name))));
  await createGroup(guest, "Existing A");
  await createGroup(guest, "Existing B");
  const attempts = await Promise.allSettled(groups.map(token => join(guest, token)));
  assert.equal(attempts.filter(result => result.status === "fulfilled").length, 1);
  assert.equal(attempts.find(result => result.status === "rejected").reason.code, "permission-denied");
  assert.equal(idsOf(await getDocFromServer(membership(guest))).length, 3);
  await assert.rejects(createGroup(guest, "Fourth group"), denied);
});

test("keeps ranks private by default and supports discovery, friendship and public profiles", async (t) => {
  const owner = await account(t, "Owner");
  const friend = await account(t, "Friend");
  const outsider = await account(t, "Outsider");
  const id = await createGroup(owner, "Training friends");
  const code = newCode();
  const codeData = { groupId: id, name: "Training friends", createdAt: serverTimestamp() };
  await assert.rejects(setDoc(invite(owner, code), codeData), denied);
  const shareCode = writeBatch(owner.db);
  shareCode.set(invite(owner, code), codeData);
  shareCode.set(activeInvitation(owner, id), { code });
  await shareCode.commit();
  assert.equal(await join(friend, code), id);

  const ranks = (account) => doc(account.db, "bodyProfiles", owner.uid);
  const summary = { figure: "FEMALE", ranks: { CHEST: "GOLD" } };
  await setDoc(ranks(owner), summary);
  await assert.rejects(setDoc(ranks(owner), { ...summary, ranks: { CHEST: "FAKE" } }), denied);
  assert.deepEqual((await getDocFromServer(ranks(owner))).data(), summary);
  await assert.rejects(getDocFromServer(ranks(friend)), denied);
  await assert.rejects(getDocFromServer(ranks(outsider)), denied);
  await assert.rejects(setDoc(ranks(friend), summary), denied);

  const friendship = (account) => doc(account.db, "friendships", owner.uid + ":" + friend.uid);
  await requestFriend(owner, friend.uid);
  const request = (await getDocFromServer(friendship(owner))).data();
  assert.equal(request.accepted, false);
  const inbox = (account) => query(collection(account.db, "friendships"), where("uids", "array-contains", friend.uid));
  const received = await getDocsFromServer(inbox(friend));
  assert.deepEqual(received.docs.find((entry) => entry.id === friendship(friend).id)?.data(), request);
  await assert.rejects(getDocsFromServer(inbox(outsider)), denied);
  await assert.rejects(getDocFromServer(ranks(friend)), denied);
  await assert.rejects(updateDoc(friendship(owner), { accepted: true }), denied);
  await assert.rejects(updateDoc(friendship(outsider), { accepted: true }), denied);
  await updateDoc(friendship(friend), { accepted: true });
  await leave(friend, id);
  assert.deepEqual((await getDocFromServer(ranks(friend))).data(), summary);
  await deleteDoc(friendship(friend));
  await assert.rejects(getDocFromServer(ranks(friend)), denied);

  const listing = (account) => doc(account.db, "profileDirectory", owner.uid);
  const directoryData = { nick: "Owner", searchNick: "owner", bodyPublic: false, photoGeneration: null };
  await assert.rejects(setDoc(listing(outsider), { ...directoryData, bodyPublic: true }), denied);
  await setDoc(listing(owner), directoryData);
  assert.deepEqual((await getDocFromServer(listing(outsider))).data(), directoryData);
  await assert.rejects(getDocFromServer(profile(outsider, owner.uid)), denied);
  const directory = collection(outsider.db, "profileDirectory");
  await assert.rejects(getDocsFromServer(directory), denied);
  const results = await getDocsFromServer(query(directory, orderBy("searchNick"), startAt("ow"), endAt("ow\uf8ff"), limit(20)));
  assert.ok(results.docs.some((result) => result.id === owner.uid));

  await requestFriend(outsider, owner.uid);
  await assert.rejects(getDocFromServer(ranks(outsider)), denied);
  await updateDoc(listing(owner), { bodyPublic: true });
  assert.deepEqual((await getDocFromServer(ranks(outsider))).data(), summary);
  const avatar = doc(owner.db, "avatars", owner.uid);
  const generation = randomUUID();
  const save = writeBatch(owner.db);
  save.update(profile(owner), { photoGeneration: generation });
  save.set(avatar, { generation, image });
  await save.commit();
  await assert.rejects(getDocFromServer(doc(outsider.db, avatar.path)), denied);
  await updateDoc(listing(owner), { bodyPublic: false });
  await assert.rejects(getDocFromServer(ranks(outsider)), denied);
});

test("cleans expired chat days while protecting recent messages and other groups", async (t) => {
  assert.ok(process.env.FIRESTORE_EMULATOR_HOST);
  const admin = initializeAdminApp({ projectId }, randomUUID());
  const db = getAdminFirestore(admin);
  const config = db.doc("appConfig/chat");
  t.after(async () => {
    await config.delete();
    await deleteAdminApp(admin);
  });
  const owner = await account(t, "Owner");
  const guest = await account(t, "Guest");
  const outsider = await account(t, "Outsider");
  const id = await createGroup(owner, "Chat retention");
  await join(guest, await share(owner, id));

  const day = 24 * 60 * 60 * 1000;
  const midnight = new Date().setUTCHours(0, 0, 0, 0);
  const messages = ["groups", id, "messages"];
  const expiredId = randomUUID();
  const recentId = randomUUID();
  const todayId = randomUUID();
  const setup = db.batch();
  for (const [messageId, instant] of [[expiredId, midnight - 6 * day - 1], [recentId, midnight - 6 * day], [todayId, midnight]]) {
    setup.set(db.collection(messages.join("/")).doc(messageId), {
      authorUid: owner.uid, authorNick: "Owner", text: "Chat message", createdAt: Timestamp.fromMillis(instant),
    });
  }
  await setup.commit();

  const expired = doc(guest.db, ...messages, expiredId);
  const recent = doc(guest.db, ...messages, recentId);
  const today = doc(guest.db, ...messages, todayId);
  const list = collection(guest.db, ...messages);
  await assert.rejects(getDocFromServer(expired), denied);
  await assert.rejects(getDocsFromServer(query(list, limit(50))), denied);
  assert.equal((await getDocsFromServer(query(list,
    where("createdAt", ">=", new Date(midnight - 6 * day)), orderBy("createdAt", "desc"), limit(50),
  ))).size, 2);
  await assert.rejects(deleteDoc(doc(outsider.db, ...messages, expiredId)), denied);
  await assert.rejects(deleteDoc(recent), denied);
  await deleteDoc(expired);
  await deleteDoc(expired);
  assert.equal((await getDocFromServer(expired)).exists(), false);
  assert.equal((await getDocFromServer(recent)).exists(), true);

  await assert.rejects(setDoc(doc(guest.db, "appConfig/chat"), { retentionDays: 2 }), denied);
  await config.set({ retentionDays: 2 });
  assert.equal((await getDocFromServer(doc(guest.db, "appConfig/chat"))).get("retentionDays"), 2);
  await deleteDoc(recent);
  await assert.rejects(deleteDoc(today), denied);
  assert.equal((await getDocFromServer(today)).exists(), true);
});

test("limits each author to one message every two seconds across groups", async (t) => {
  const author = await account(t, "Author");
  const other = await account(t, "Other");
  const [first, second] = [await createGroup(author, "First"), await createGroup(author, "Second")];
  await join(other, await share(author, first));
  const message = (from, nick) => ({ authorUid: from.uid, authorNick: nick, text: "Hello", createdAt: serverTimestamp() });
  const send = (groupId = first, limitData) => sendMessage(author, groupId, randomUUID(), message(author, "Author"), limitData);
  const limitRef = doc(author.db, "messageLimits", author.uid);

  await assert.rejects(setDoc(doc(author.db, "groups", first, "messages", randomUUID()), message(author, "Author")), denied);
  await assert.rejects(send(first, { messageId: "another" }), denied);
  await assert.rejects(send(first, { groupId: second }), denied);
  await assert.rejects(send(first, { sentAt: new Date(0) }), denied);
  await assert.rejects(send(first, { extra: true }), denied);
  const two = writeBatch(author.db);
  const ids = [randomUUID(), randomUUID()];
  for (const id of ids) two.set(doc(author.db, "groups", first, "messages", id), message(author, "Author"));
  two.set(limitRef, { groupId: first, messageId: ids[0], sentAt: serverTimestamp() });
  await assert.rejects(two.commit(), denied);

  const parallel = await Promise.allSettled([send(), send(), send(second)]);
  assert.equal(parallel.filter(result => result.status === "fulfilled").length, 1);
  await sendMessage(other, first, randomUUID(), message(other, "Other"));
  await assert.rejects(send(second), denied);
  await assert.rejects(deleteDoc(limitRef), denied);
  await assert.rejects(setDoc(doc(other.db, "messageLimits", author.uid), {
    groupId: first, messageId: "x", sentAt: serverTimestamp(),
  }), denied);
  await wait(2100);
  await send(second);
});

test("limits friend requests to the same person to one per hour, even after cancelling", async (t) => {
  const db = adminDb(t);
  const sender = await account(t, "Sender");
  const receiver = await account(t, "Receiver");
  const third = await account(t, "Third");
  const id = sender.uid + ":" + receiver.uid;
  const request = (from) => doc(from.db, "friendships", id);
  const limitRef = (from) => doc(from.db, "friendRequestLimits", id);
  const data = {
    fromUid: sender.uid, toUid: receiver.uid, uids: [sender.uid, receiver.uid], accepted: false, createdAt: serverTimestamp(),
  };

  await assert.rejects(setDoc(request(sender), data), denied);
  await assert.rejects(setDoc(limitRef(sender), { sentAt: serverTimestamp() }), denied);
  await requestFriend(sender, receiver.uid);
  assert.ok((await getDocFromServer(limitRef(sender))).exists());
  await assert.rejects(getDocFromServer(limitRef(receiver)), denied);
  await assert.rejects(deleteDoc(limitRef(sender)), denied);

  await deleteDoc(request(sender));
  await assert.rejects(requestFriend(sender, receiver.uid), denied);
  await assert.rejects(setDoc(request(sender), data), denied);
  await requestFriend(sender, third.uid);
  await requestFriend(receiver, sender.uid);
  await deleteDoc(doc(sender.db, "friendships", receiver.uid + ":" + sender.uid));

  const age = (minutes) => db.doc(limitRef(sender).path).set({ sentAt: Timestamp.fromMillis(Date.now() - minutes * 60_000) });
  await age(59);
  await assert.rejects(requestFriend(sender, receiver.uid), denied);
  await age(61);
  await requestFriend(sender, receiver.uid);
});
