const assert = require("node:assert/strict");
const { randomUUID } = require("node:crypto");
const { test } = require("node:test");
const { deleteApp, initializeApp } = require("firebase/app");
const { connectAuthEmulator, createUserWithEmailAndPassword, getAuth, signInWithEmailAndPassword } = require("firebase/auth");
const firestore = require("firebase/firestore");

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
