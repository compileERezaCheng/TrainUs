const assert = require("node:assert/strict");
const { randomUUID } = require("node:crypto");
const { test } = require("node:test");
const { initializeApp, deleteApp } = require("firebase/app");
const { connectAuthEmulator, createUserWithEmailAndPassword, getAuth } = require("firebase/auth");
const { connectFirestoreEmulator, deleteDoc, doc, getDoc, getFirestore, setDoc } = require("firebase/firestore");
const { initializeApp: initializeAdminApp, deleteApp: deleteAdminApp } = require("firebase-admin/app");
const { getFirestore: getAdminFirestore } = require("firebase-admin/firestore");
const { sendSocialPush } = require("../social-push");
const { verifySession } = require("./mfa-session");

const projectId = "demo-trainus";
const deviceId = () => randomUUID().replaceAll("-", "");
const fid = label => ("c" + label).padEnd(22, "_");
const preferences = (uid, label) => ({ uid, fid: fid(label), friendRequests: true, groupMessages: true });
const denied = { code: "permission-denied" };

function admin(t) {
  assert.equal(process.env.FIRESTORE_EMULATOR_HOST, "127.0.0.1:8080");
  const app = initializeAdminApp({ projectId }, randomUUID());
  t.after(() => deleteAdminApp(app));
  return getAdminFirestore(app);
}

async function account(t) {
  const app = initializeApp({ projectId, apiKey: "emulator-api-key" }, randomUUID());
  t.after(() => deleteApp(app));
  const auth = getAuth(app);
  connectAuthEmulator(auth, "http://127.0.0.1:9099", { disableWarnings: true });
  const db = getFirestore(app);
  connectFirestoreEmulator(db, "127.0.0.1", 8080);
  const { user } = await createUserWithEmailAndPassword(auth, randomUUID() + "@trainus.test", "local-test-123");
  await verifySession(user);
  return { uid: user.uid, db };
}

test("devices rotate FIDs within the account's five slots", async t => {
  const db = admin(t);
  const first = await account(t);
  const next = await account(t);
  const installationId = deviceId();
  const id = first.uid + ":0";
  const firstRef = doc(first.db, "pushDevices", id);
  const nextRef = doc(next.db, "pushDevices", id);
  const binding = db.collection("pushDevices").doc(id);
  const data = (uid, label) => ({ ...preferences(uid, label), installationId });
  await assert.rejects(setDoc(firstRef, data(next.uid, "forged-token")), denied);
  await assert.rejects(setDoc(doc(first.db, "pushDevices", first.uid + ":5"), data(first.uid, "extra")), denied);
  await assert.rejects(setDoc(doc(first.db, "pushDevices", installationId), preferences(first.uid, "legacy")), denied);
  await setDoc(firstRef, data(first.uid, "old"));
  assert.equal((await getDoc(firstRef)).get("installationId"), installationId);
  await assert.rejects(getDoc(nextRef), denied);
  await assert.rejects(deleteDoc(nextRef), denied);
  await setDoc(firstRef, data(first.uid, "renewed"));
  assert.equal((await binding.get()).get("fid"), fid("renewed"));
  await assert.rejects(setDoc(nextRef, data(next.uid, "renewed")), denied);
  await setDoc(doc(next.db, "pushDevices", next.uid + ":0"), data(next.uid, "renewed"));
  await deleteDoc(firstRef);
  assert.equal((await binding.get()).exists, false);
});

test("friend requests target only opted-in recipient devices and claim each delivery once", async t => {
  const db = admin(t);
  const from = randomUUID();
  const to = randomUUID();
  await db.collection("profiles").doc(to).set({ nick: "Recipient" });
  const request = db.collection("friendships").doc(from + ":" + to);
  await request.create({ fromUid: from, toUid: to, accepted: false });
  const devices = db.collection("pushDevices");
  await Promise.all([
    devices.doc(deviceId()).create(preferences(from, "sender")),
    devices.doc(deviceId()).create(preferences(to, "first")),
    devices.doc(deviceId()).create(preferences(to, "second")),
    devices.doc(deviceId()).create({ ...preferences(to, "muted"), friendRequests: false }),
  ]);
  const snapshot = await request.get();
  const id = randomUUID();
  const sent = [];
  const send = async payload => { sent.push(payload); };
  await Promise.all([sendSocialPush(db, snapshot, id, send), sendSocialPush(db, snapshot, id, send)]);
  assert.deepEqual(sent.map(message => message.fid).sort(), ["first", "second"].map(fid));
  assert.deepEqual(sent[0].data, { uid: to, eventId: request.id, destination: "friend_requests" });
  await request.update({ accepted: true });
  await sendSocialPush(db, snapshot, randomUUID(), send);
  assert.equal(sent.length, 2);
});

test("group messages use current members, discard unregistered FIDs and preserve concurrent rotation", async t => {
  const db = admin(t);
  const [author, member, former, optedOut] = Array.from({ length: 4 }, () => randomUUID());
  const group = db.collection("groups").doc();
  await group.create({ memberIds: [author, member, optedOut] });
  const message = group.collection("messages").doc();
  await message.create({ authorUid: author, text: "private content" });
  const devices = db.collection("pushDevices");
  const invalid = devices.doc(deviceId());
  const rotating = devices.doc(deviceId());
  await Promise.all([
    invalid.create(preferences(member, "invalid")),
    rotating.create(preferences(member, "rotating")),
    devices.doc(deviceId()).create(preferences(author, "author")),
    devices.doc(deviceId()).create(preferences(former, "former")),
    devices.doc(deviceId()).create({ ...preferences(optedOut, "muted"), groupMessages: false }),
  ]);
  const snapshot = await message.get();
  const sent = [];
  await sendSocialPush(db, snapshot, randomUUID(), async payload => {
    sent.push(payload.fid);
    assert.deepEqual(payload.data, { uid: member, groupId: group.id, eventId: message.id, destination: "group" });
    assert.equal(payload.notification, undefined);
    if (payload.fid === fid("rotating")) await rotating.set(preferences(member, "replacement"));
    throw Object.assign(new Error("Unregistered"), { code: "messaging/installation-id-not-registered" });
  });
  assert.deepEqual(sent.sort(), ["invalid", "rotating"].map(fid));
  assert.equal((await invalid.get()).exists, false);
  assert.equal((await rotating.get()).get("fid"), fid("replacement"));
  await group.update({ memberIds: [member] });
  await sendSocialPush(db, snapshot, randomUUID(), () => assert.fail("Former author must not cause a push"));
});
