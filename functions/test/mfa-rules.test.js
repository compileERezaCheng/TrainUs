const assert = require("node:assert/strict");
const { randomUUID } = require("node:crypto");
const { test } = require("node:test");
const { deleteApp, initializeApp } = require("firebase/app");
const {
  connectAuthEmulator, createUserWithEmailAndPassword, getAuth, GoogleAuthProvider, signInWithCredential,
  signInWithEmailAndPassword,
} = require("firebase/auth");
const {
  collection, connectFirestoreEmulator, deleteDoc, doc, getDocFromServer, getDocsFromServer, getFirestore, limit,
  query, serverTimestamp, setDoc, updateDoc, where, writeBatch,
} = require("firebase/firestore");
const { deleteApp: deleteAdminApp, initializeApp: initializeAdminApp } = require("firebase-admin/app");
const { getFirestore: getAdminFirestore } = require("firebase-admin/firestore");
const { verifySession } = require("./mfa-session");

const projectId = "demo-trainus";
const password = "local-test-123";
const denied = { code: "permission-denied" };

function client(t) {
  assert.equal(process.env.FIRESTORE_EMULATOR_HOST, "127.0.0.1:8080");
  const app = initializeApp({ projectId, apiKey: "emulator-api-key" }, randomUUID());
  t.after(() => deleteApp(app));
  const auth = getAuth(app);
  connectAuthEmulator(auth, "http://127.0.0.1:9099", { disableWarnings: true });
  const db = getFirestore(app);
  connectFirestoreEmulator(db, "127.0.0.1", 8080);
  return { auth, db };
}

function admin(t) {
  const app = initializeAdminApp({ projectId }, randomUUID());
  t.after(() => deleteAdminApp(app));
  return getAdminFirestore(app);
}

const authTime = async user => (await user.getIdTokenResult()).claims.auth_time;
const sessionId = async user => `${await authTime(user)}_${(await user.getIdTokenResult()).signInProvider}`;

// Every kind of access the rules grant to this member of a group, over data written by the owner.
async function seed(db, uid) {
  const groupId = randomUUID().replaceAll("-", "").slice(0, 20);
  const token = "ABCDEFGHJKLMNPQRSTUVWXYZ";
  const other = randomUUID();
  const now = new Date();
  const data = {
    [`profiles/${uid}`]: { nick: "Owner" },
    [`profiles/${other}`]: { nick: "Other" },
    [`avatars/${uid}`]: { generation: randomUUID(), image: Buffer.from([1]) },
    [`profileDirectory/${uid}`]: { nick: "Owner", searchNick: "owner", bodyPublic: false, photoGeneration: null },
    [`bodyProfiles/${uid}`]: { figure: "MALE", ranks: {} },
    [`webAccounts/${uid}`]: { bodyFigure: "MALE" },
    [`webAccounts/${uid}/workouts/first`]: { startedAt: "", completedAt: "", exerciseId: "squat", sets: [] },
    [`memberships/${uid}`]: { groupIds: [groupId], changedGroupId: groupId, inviteToken: null },
    [`groups/${groupId}`]: { name: "Group", timeZone: "Europe/Lisbon", ownerUid: uid, memberIds: [uid] },
    [`groups/${groupId}/assets/invitation`]: { code: token },
    [`groups/${groupId}/assets/avatar`]: { generation: randomUUID(), image: Buffer.from([1]) },
    [`groups/${groupId}/messages/first`]: { authorUid: uid, authorNick: "Owner", text: "Hello", createdAt: now },
    [`groupInviteLinks/${token}`]: { groupId, name: "Group", createdAt: now },
    [`friendRequestLimits/${uid}:${other}`]: { sentAt: new Date(0) },
    [`friendships/${other}:${uid}`]: {
      fromUid: other, toUid: uid, uids: [other, uid], accepted: false, createdAt: now,
    },
    [`pushDevices/${uid}:0`]: {
      uid, fid: "c".repeat(22), friendRequests: true, groupMessages: true, installationId: "a".repeat(32),
    },
  };
  await Promise.all(Object.entries(data).map(([path, value]) => db.doc(path).set(value)));
  return { groupId, other, paths: [...Object.keys(data).filter(path => path !== `profiles/${other}`), "appConfig/chat"] };
}

function access(db, uid, { groupId, other, paths }) {
  const exercise = { startedAt: "2026-12-04T10:00:00.000Z", completedAt: "2026-12-04T11:00:00.000Z", exerciseId: "squat" };
  const device = {
    uid, fid: "d".repeat(22), friendRequests: true, groupMessages: true, installationId: "a".repeat(32),
  };
  return {
    ...Object.fromEntries(paths.map(path => [`get ${path}`, () => getDocFromServer(doc(db, path))])),
    "list directory": () => getDocsFromServer(query(collection(db, "profileDirectory"), limit(20))),
    "list workouts": () => getDocsFromServer(collection(db, "webAccounts", uid, "workouts")),
    "list friendships": () => getDocsFromServer(
      query(collection(db, "friendships"), where("uids", "array-contains", uid))),
    "list messages": () => getDocsFromServer(query(collection(db, "groups", groupId, "messages"),
      where("createdAt", ">=", new Date(new Date().setUTCHours(0, 0, 0, 0))), limit(50))),
    "write settings": () => setDoc(doc(db, "webAccounts", uid), { bodyFigure: "FEMALE" }),
    "write workout": () => setDoc(doc(db, "webAccounts", uid, "workouts", randomUUID()), {
      ...exercise, sets: [{ id: "a", exerciseId: "squat", weightKg: 20, repetitions: 8 }],
    }),
    "write profile": () => updateDoc(doc(db, "profiles", uid), { nick: "Renamed" }),
    "write directory": () => setDoc(doc(db, "profileDirectory", uid), {
      nick: "Renamed", searchNick: "renamed", bodyPublic: false, photoGeneration: null,
    }),
    "write ranks": () => setDoc(doc(db, "bodyProfiles", uid), { figure: "FEMALE", ranks: {} }),
    "write device": () => setDoc(doc(db, "pushDevices", `${uid}:1`), device),
    "write group": () => updateDoc(doc(db, "groups", groupId), { name: "Renamed" }),
    "send message": () => {
      const messageId = randomUUID();
      const batch = writeBatch(db);
      batch.set(doc(db, "groups", groupId, "messages", messageId), {
        authorUid: uid, authorNick: "Renamed", text: "Hello", createdAt: serverTimestamp(),
      });
      batch.set(doc(db, "messageLimits", uid), { groupId, messageId, sentAt: serverTimestamp() });
      return batch.commit();
    },
    "accept friend": () => updateDoc(doc(db, "friendships", `${other}:${uid}`), { accepted: true }),
    "delete friend": () => deleteDoc(doc(db, "friendships", `${other}:${uid}`)),
    "delete device": () => deleteDoc(doc(db, "pushDevices", `${uid}:0`)),
  };
}

async function checkAccess(db, user, adminDb) {
  const provider = (await user.getIdTokenResult()).signInProvider;
  const seeded = await seed(adminDb, user.uid);
  const actions = Object.entries(access(db, user.uid, seeded));
  const session = `mfaSessions/${user.uid}/sessions`;

  for (const [name, action] of actions) await assert.rejects(action(), denied, name);
  await adminDb.doc(`${session}/${await authTime(user) - 1}_${provider}`).set({ verifiedAt: new Date() });
  for (const [name, action] of actions) await assert.rejects(action(), denied, `${name} with another auth_time`);

  assert.equal((await getDocFromServer(doc(db, `${session}/${await sessionId(user)}`))).exists(), false);
  const time = await authTime(user);
  for (const id of [`${time}`, `${time}_${provider === "password" ? "google.com" : "password"}`]) {
    await adminDb.doc(`${session}/${id}`).set({ verifiedAt: new Date() });
    await assert.rejects(getDocFromServer(doc(db, `${session}/${id}`)), denied, id);
  }
  for (const [name, action] of actions) await assert.rejects(action(), denied, `${name} with another provider`);
  await adminDb.doc(`${session}/${await sessionId(user)}`).set({ verifiedAt: new Date() });
  await assert.rejects(getDocFromServer(doc(db, "profiles", user.uid)), denied);
  user = await verifySession(user);
  const { claims } = await user.getIdTokenResult(true);
  assert.equal((await getDocFromServer(doc(db, `${session}/${claims.trainusSession}`))).exists(), true);
  for (const [name, action] of actions) await assert.doesNotReject(action(), name);
}

test("a password sign-in has no access until its own session is verified", async t => {
  const { auth, db } = client(t);
  const email = `${randomUUID()}@trainus.test`;
  const { user } = await createUserWithEmailAndPassword(auth, email, password);
  await checkAccess(db, user, admin(t));

  const later = client(t);
  await new Promise(resolve => setTimeout(resolve, 1100));
  const signedInAgain = await signInWithEmailAndPassword(later.auth, email, password);
  assert.notEqual(await authTime(signedInAgain.user), await authTime(user));
  await assert.rejects(getDocFromServer(doc(later.db, "profiles", user.uid)), denied);
});

test("a Google sign-in has no access until its own session is verified", async t => {
  const { auth, db } = client(t);
  const credential = GoogleAuthProvider.credential(JSON.stringify({
    sub: randomUUID(), email: `${randomUUID()}@trainus.test`, email_verified: true,
  }));
  const { user } = await signInWithCredential(auth, credential);
  assert.equal((await user.getIdTokenResult()).signInProvider, "google.com");
  await checkAccess(db, user, admin(t));
});

test("clients cannot write server state or read anything but their own session", async t => {
  const first = client(t);
  const second = client(t);
  const { user } = await createUserWithEmailAndPassword(first.auth, `${randomUUID()}@trainus.test`, password);
  const { user: other } = await createUserWithEmailAndPassword(second.auth, `${randomUUID()}@trainus.test`, password);
  const sessions = `mfaSessions/${user.uid}/sessions`;
  let own = `${sessions}/${await sessionId(user)}`;
  const adminDb = admin(t);

  for (const verified of [false, true]) {
    if (verified) {
      const [current] = await Promise.all([user, other].map(verifySession));
      own = `${sessions}/${(await current.getIdTokenResult()).claims.trainusSession}`;
    }
    for (const path of [own, `${sessions}/1`, `mfaSessions/${user.uid}`, `loginCodes/${user.uid}`,
      "mfaUsage/newAccounts"]) {
      await assert.rejects(setDoc(doc(first.db, path), { verifiedAt: new Date() }), denied, path);
      if (!verified || path !== own) await assert.rejects(deleteDoc(doc(first.db, path)), denied, path);
      await assert.rejects(deleteDoc(doc(second.db, path)), denied, path);
      if (path !== own) await assert.rejects(getDocFromServer(doc(first.db, path)), denied, path);
      await assert.rejects(getDocFromServer(doc(second.db, path)), denied, path);
    }
    await assert.rejects(getDocsFromServer(collection(first.db, sessions)), denied);
    await assert.rejects(getDocsFromServer(collection(first.db, "loginCodes")), denied);
    assert.equal((await adminDb.doc(own).get()).exists, verified);
  }
});

test("a session expires 90 days after it was verified", async t => {
  const { auth, db } = client(t);
  const { user: raw } = await createUserWithEmailAndPassword(auth, `${randomUUID()}@trainus.test`, password);
  const user = await verifySession(raw);
  const { claims } = await user.getIdTokenResult();
  const path = `mfaSessions/${user.uid}/sessions/${claims.trainusSession}`;
  const verifiedAt = age => admin(t).doc(path).set({ verifiedAt: new Date(Date.now() - age) });
  const day = 24 * 60 * 60_000;
  const settings = doc(db, "webAccounts", user.uid);

  await verifiedAt(90 * day - 60_000);
  await setDoc(settings, { bodyFigure: "MALE" });
  assert.equal((await getDocFromServer(doc(db, path))).exists(), true);
  await verifiedAt(90 * day + 60_000);
  await assert.rejects(setDoc(settings, { bodyFigure: "FEMALE" }), denied);
  await assert.rejects(getDocFromServer(settings), denied);
  await assert.rejects(getDocFromServer(doc(db, path)), denied);
  await deleteDoc(doc(db, path));
  assert.equal((await getDocFromServer(doc(db, path))).exists(), false);
});

test("deleting a session ends only that one", async t => {
  const email = `${randomUUID()}@trainus.test`;
  const devices = [client(t), client(t)];
  const users = [
    await verifySession((await createUserWithEmailAndPassword(devices[0].auth, email, password)).user),
    await verifySession((await signInWithEmailAndPassword(devices[1].auth, email, password)).user),
  ];
  const [first, second] = await Promise.all(users.map(async user =>
    `mfaSessions/${user.uid}/sessions/${(await user.getIdTokenResult()).claims.trainusSession}`));
  await assert.rejects(deleteDoc(doc(devices[0].db, second)), denied);
  await deleteDoc(doc(devices[0].db, first));

  const settings = ({ db }) => getDocFromServer(doc(db, "webAccounts", users[0].uid));
  await assert.rejects(settings(devices[0]), denied);
  await assert.doesNotReject(settings(devices[1]));
  await assert.rejects(setDoc(doc(devices[0].db, first), { verifiedAt: new Date() }), denied);
});
