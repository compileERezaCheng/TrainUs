const assert = require("node:assert/strict");
const { randomUUID } = require("node:crypto");
const { test } = require("node:test");
const { deleteApp, initializeApp } = require("firebase/app");
const { connectAuthEmulator, createUserWithEmailAndPassword, getAuth, signInWithEmailAndPassword } = require("firebase/auth");
const firestore = require("firebase/firestore");
const { deleteApp: deleteAdminApp, initializeApp: initializeAdminApp } = require("firebase-admin/app");
const { getFirestore: getAdminFirestore } = require("firebase-admin/firestore");
const { verifySession } = require("./mfa-session");

const password = "local-test-123";
const denied = { code: "permission-denied" };

function client(t) {
  assert.equal(process.env.FIRESTORE_EMULATOR_HOST, "127.0.0.1:8080");
  const app = initializeApp({ projectId: "demo-trainus", apiKey: "emulator-api-key" }, randomUUID());
  t.after(() => deleteApp(app));
  const auth = getAuth(app);
  connectAuthEmulator(auth, "http://127.0.0.1:9099", { disableWarnings: true });
  const db = firestore.getFirestore(app);
  firestore.connectFirestoreEmulator(db, "127.0.0.1", 8080);
  return { auth, db };
}

test("a second device reads the same account's workouts and other accounts cannot access them", async (t) => {
  const { accountStore } = await import("../../web/account-store.mjs");
  const { CATALOG } = await import("../../web/model.mjs");
  const first = client(t);
  const second = client(t);
  const other = client(t);
  const email = randomUUID() + "@trainus.test";
  const { user } = await createUserWithEmailAndPassword(first.auth, email, password);
  await signInWithEmailAndPassword(second.auth, email, password);
  await createUserWithEmailAndPassword(other.auth, randomUUID() + "@trainus.test", password);
  await Promise.all([first, second, other].map(({ auth }) => verifySession(auth.currentUser)));

  const settings = (db) => firestore.doc(db, "webAccounts", user.uid);
  const workoutDoc = (db, id) => firestore.doc(db, "webAccounts", user.uid, "workouts", id);
  const startedAt = "2026-12-04T10:00:00.000Z";
  const completedAt = "2026-12-04T11:00:00.000Z";
  const exerciseId = CATALOG[0].id;
  const workout = {
    id: randomUUID(), exerciseId, startedAt, completedAt,
    sets: [{ id: randomUUID(), exerciseId, weightKg: 20, repetitions: 8 }],
  };
  const firstStore = accountStore(first.db, firestore, user.uid);
  const secondStore = accountStore(second.db, firestore, user.uid);

  await firstStore.ensureProfile("TrainUsTest");
  assert.equal((await firestore.getDoc(firestore.doc(second.db, "profiles", user.uid))).data().nick, "TrainUsTest");
  await firstStore.saveBodyFigure("FEMALE");
  await secondStore.saveBodyFigure("MALE", true);
  assert.equal((await firestore.getDocFromServer(settings(second.db))).data().bodyFigure, "FEMALE");

  const differentWorkout = { ...workout, id: randomUUID() };
  await Promise.all([firstStore.saveMissingWorkouts([workout]), secondStore.saveMissingWorkouts([differentWorkout])]);
  const [unchanged] = await secondStore.saveMissingWorkouts([{ ...workout, completedAt: "2026-12-06T11:00:00.000Z" }]);
  assert.equal(unchanged.completedAt, completedAt);
  const history = firestore.collection(second.db, "webAccounts", user.uid, "workouts");
  assert.deepEqual(new Set((await firestore.getDocsFromServer(history)).docs.map((doc) => doc.id)),
    new Set([workout.id, differentWorkout.id]));

  const newest = CATALOG.at(-1).id;
  const cableWorkout = { ...workout, id: randomUUID(), exerciseId: newest,
    sets: [{ ...workout.sets[0], exerciseId: newest, weightKg: 10, pulley: 2 }] };
  await firstStore.saveMissingWorkouts([cableWorkout]);
  assert.deepEqual((await firestore.getDocFromServer(workoutDoc(second.db, cableWorkout.id))).data().sets, cableWorkout.sets);

  const editedSets = [{ ...workout.sets[0], weightKg: 32.5, repetitions: 10 }];
  assert.equal(await firstStore.updateWorkoutSets(workout, editedSets), true);
  assert.deepEqual((await firestore.getDocFromServer(workoutDoc(second.db, workout.id))).data().sets, editedSets);
  assert.equal(await secondStore.updateWorkoutSets(workout, workout.sets), false);
  await assert.rejects(firestore.updateDoc(workoutDoc(other.db, workout.id), { sets: workout.sets }), denied);
  await assert.rejects(firestore.updateDoc(workoutDoc(first.db, workout.id), { completedAt: startedAt }), denied);

  await assert.rejects(firestore.getDocFromServer(settings(other.db)), denied);
  await assert.rejects(firestore.getDocFromServer(workoutDoc(other.db, workout.id)), denied);
  await assert.rejects(firestore.getDocsFromServer(firestore.collection(other.db, "webAccounts", user.uid, "workouts")), denied);
  await assert.rejects(firestore.setDoc(settings(other.db), { bodyFigure: "MALE" }), denied);
  await assert.rejects(firestore.setDoc(workoutDoc(other.db, randomUUID()), { startedAt, completedAt, exerciseId, sets: workout.sets }), denied);
  await assert.rejects(firestore.setDoc(settings(first.db), { bodyFigure: "invalid" }), denied);
  await assert.rejects(firestore.setDoc(workoutDoc(first.db, workout.id), { startedAt, completedAt, exerciseId, sets: [] }), denied);
});

test("checks every new or changed set and leaves stored sets alone", async (t) => {
  const { auth, db } = client(t);
  const { user } = await createUserWithEmailAndPassword(auth, randomUUID() + "@trainus.test", password);
  await verifySession(user);
  const newWorkout = () => firestore.doc(db, "webAccounts", user.uid, "workouts", randomUUID());
  const set = (index, changes = {}) => ({ id: `set-${index}`, exerciseId: "squat", weightKg: 20.5, repetitions: 8, ...changes });
  const sets = (count, changes) => Array.from({ length: count }, (_, index) => set(index, changes));
  const data = (list, extra = {}) => ({
    startedAt: "2026-12-04T10:00:00.000Z", completedAt: "2026-12-04T11:00:00.000Z", exerciseId: "squat", sets: list, ...extra,
  });

  const valid = [{}, { pulley: 1 }, { pulley: 2 }, { pulley: 4 }, { weightKg: 0 }, { weightKg: 1000000 }, { repetitions: 2147483647 }];
  await Promise.all(valid.map(changes => firestore.setDoc(newWorkout(), data([set(0, changes)]))));
  const invalid = [
    { pulley: 3 }, { pulley: "2" }, { pulley: null }, { weightKg: -1 }, { weightKg: 1000001 }, { weightKg: "20" }, { weightKg: NaN },
    { weightKg: true }, { repetitions: 0 }, { repetitions: 1.5 }, { repetitions: "8" }, { repetitions: 2147483648 },
    { id: "" }, { id: "a b" }, { id: 1 }, { id: "a".repeat(129) }, { exerciseId: "Squat!" }, { note: "extra" },
  ];
  await Promise.all(invalid.flatMap(changes => [0, 9].map(position =>
    assert.rejects(firestore.setDoc(newWorkout(), data(sets(10).with(position, set(position, changes)))), denied,
      JSON.stringify(changes)))));
  const { weightKg, ...withoutWeight } = set(0);
  for (const list of [[withoutWeight], ["text"], {}, "text", []]) {
    await assert.rejects(firestore.setDoc(newWorkout(), data(list)), denied);
  }

  const long = newWorkout();
  await assert.rejects(firestore.setDoc(long, data(sets(11, { pulley: 4 }))), denied);
  await firestore.setDoc(long, data(sets(10, { pulley: 4 }), { incomplete: true }));
  await assert.rejects(firestore.updateDoc(long, { sets: sets(21, { pulley: 4 }) }), denied);
  await assert.rejects(firestore.updateDoc(long, { incomplete: false }), denied);
  for (let count = 20; count <= 100; count += 10) await firestore.updateDoc(long, { sets: sets(count, { pulley: 4 }) });
  await firestore.updateDoc(long, { incomplete: firestore.deleteField() });
  await assert.rejects(firestore.updateDoc(long, { sets: sets(101, { pulley: 4 }) }), denied);
  const stored = (await firestore.getDocFromServer(long)).data();
  assert.deepEqual(stored, data(sets(100, { pulley: 4 })));
  const tenEdited = stored.sets.map((entry, index) => index % 10 ? entry : { ...entry, repetitions: 5 });
  await firestore.updateDoc(long, { sets: tenEdited, editing: true });
  await assert.rejects(firestore.updateDoc(long, { editing: false }), denied);
  await firestore.updateDoc(long, { sets: tenEdited.with(1, set(1, { repetitions: 4 })), editing: firestore.deleteField() });
  assert.equal("editing" in (await firestore.getDocFromServer(long)).data(), false);
  await assert.rejects(firestore.updateDoc(long, { sets: tenEdited.with(50, set(50, { weightKg: -1 })) }), denied);
  await firestore.updateDoc(long, { sets: tenEdited.slice(2) });

  // Data saved before this rule stays editable, but a changed set must be valid.
  const legacy = newWorkout();
  const admin = initializeAdminApp({ projectId: "demo-trainus" }, randomUUID());
  t.after(() => deleteAdminApp(admin));
  const old = sets(30, { note: "legacy" });
  await getAdminFirestore(admin).doc(legacy.path).set(data(old));
  await firestore.updateDoc(legacy, { sets: old.with(3, set(3)) });
  await assert.rejects(firestore.updateDoc(legacy, { sets: old.with(4, set(4, { note: "new" })) }), denied);
});
