const assert = require("node:assert/strict");
const { randomBytes, randomUUID } = require("node:crypto");
const { test } = require("node:test");
const { initializeApp, deleteApp } = require("firebase/app");
const { connectAuthEmulator, createUserWithEmailAndPassword, getAuth } = require("firebase/auth");
const {
  arrayUnion, Bytes, collection, connectFirestoreEmulator, doc, getDocFromServer, getDocsFromServer,
  getFirestore, runTransaction, serverTimestamp, setDoc, updateDoc, writeBatch,
} = require("firebase/firestore");

const projectId = "demo-trainus";
const denied = { code: "permission-denied" };
const image = Bytes.fromUint8Array(new Uint8Array([255, 216, 255, 217]));
const profile = (account, uid = account.uid) => doc(account.db, "profiles", uid);
const membership = (account, uid = account.uid) => doc(account.db, "memberships", uid);
const group = (account, id) => doc(account.db, "groups", id);
const invite = (account, token) => doc(account.db, "groupInviteLinks", token);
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
  const token = randomBytes(24).toString("hex");
  await runTransaction(account.db, async (transaction) => {
    const name = (await transaction.get(group(account, groupId))).get("name");
    transaction.set(invite(account, token), { groupId, name, createdAt: serverTimestamp() });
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
    const remaining = (await transaction.get(ref)).get("memberIds").filter(uid => uid !== account.uid);
    transaction.update(ref, { memberIds: remaining, ownerUid: remaining[0] ?? null });
    transaction.set(entry, membershipData(ids.filter(groupId => groupId !== id), id));
  });
}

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
  await updateDoc(profile(owner), { nick: "New name" });
  assert.equal((await getDocFromServer(profile(owner))).get("nick"), "New name");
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
  assert.equal((await getDocFromServer(profile(guest, owner.uid))).get("nick"), "New name");
  assert.deepEqual((await getDocFromServer(doc(guest.db, avatar.path))).get("image").toUint8Array(), image.toUint8Array());
  await assert.rejects(updateDoc(profile(guest, owner.uid), { nick: "Forged" }), denied);
  await assert.rejects(getDocFromServer(membership(guest, owner.uid)), denied);
});

test("secures group details, invitations, photos, chat and owner transfer", async (t) => {
  const owner = await account(t, "", false);
  const guest = await account(t, "Guest");
  const outsider = await account(t, "Outsider");
  const id = await createGroup(owner, "Original", "Signup name");
  assert.equal((await getDocFromServer(profile(owner))).get("nick"), "Signup name");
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

  const messagePath = ["groups", id, "messages", randomUUID()];
  const content = { authorUid: guest.uid, authorNick: "Guest", text: "Hello", createdAt: serverTimestamp() };
  await assert.rejects(setDoc(doc(outsider.db, ...messagePath), content), denied);
  await assert.rejects(setDoc(doc(guest.db, ...messagePath), { ...content, authorNick: "Forged" }), denied);
  await setDoc(doc(guest.db, ...messagePath), content);
  assert.equal((await getDocFromServer(doc(owner.db, ...messagePath))).get("authorUid"), guest.uid);

  await leave(owner, id);
  assert.equal((await getDocFromServer(guestGroup)).get("ownerUid"), guest.uid);
  await assert.rejects(getDocFromServer(group(owner, id)), denied);
  await leave(guest, id);
  await assert.rejects(getDocFromServer(invite(guest, token)), denied);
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
