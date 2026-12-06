import assert from "node:assert/strict";
import { test } from "node:test";
import { accountStore, guestWorkoutsForAccount, mergeHistory, parseWorkspace, validNickname } from "./account-store.mjs";
import { CATALOG } from "./model.mjs";

const exerciseId = CATALOG[0].id;
const workout = (id, day, weightKg = 20) => ({
  id, exerciseId, startedAt: "2026-12-0" + day + "T10:00:00.000Z",
  completedAt: "2026-12-0" + day + "T11:00:00.000Z",
  sets: [{ id: id + "-set", exerciseId, weightKg, repetitions: 8 }],
});

test("reads the previous account storage format and keeps both draft and history", () => {
  const saved = {
    version: 1, active: workout("draft", 2), history: [workout("done", 1)], bodySide: "BACK",
    bodyFigure: "FEMALE", selectedMuscle: "LATS", selectedWorkoutId: null,
  };
  assert.deepEqual(parseWorkspace(JSON.stringify(saved)), { ...saved, bodyFigurePending: false });
  assert.equal(parseWorkspace(JSON.stringify({ ...saved, bodyFigurePending: true })).bodyFigurePending, true);
  assert.throws(() => parseWorkspace(JSON.stringify({ ...saved, history: [{ ...saved.history[0], id: "../invalid" }] })));
});

test("merges workouts from two devices by ID without dropping a local workout", () => {
  const local = [workout("only-local", 2), workout("same", 1)];
  const cloud = [workout("only-cloud", 3), workout("same", 1, 25)];
  const merged = mergeHistory(local, cloud);
  assert.deepEqual(merged.map(({ id }) => id), ["only-cloud", "only-local", "same"]);
  assert.equal(merged[2].sets[0].weightKg, 25);
  assert.deepEqual(mergeHistory(merged, cloud), merged);
});

test("guest import skips account history and protects the account's active draft", () => {
  const guest = { history: [workout("same", 1), workout("guest", 2)], active: workout("guest-active", 3) };
  const account = { history: [workout("same", 1)], active: workout("account-active", 3) };
  assert.deepEqual(guestWorkoutsForAccount(guest, account), { history: [guest.history[1]], active: null });
  assert.equal(guestWorkoutsForAccount(guest, { ...account, active: null }).active, guest.active);
  assert.deepEqual(guestWorkoutsForAccount(guest, { history: [...guest.history, guest.active], active: null }),
    { history: [], active: null });
  assert.equal(validNickname("TrainUs"), true);
  assert.equal(validNickname("Train\u200bUs"), false);
});

test("editing updates only the sets and rejects a concurrent change", async () => {
  const original = workout("edit", 1);
  let saved = { ...original };
  const sdk = {
    doc: (_parent, ...segments) => segments.join("/"),
    collection: (_parent, name) => name,
    runTransaction: (_db, operation) => operation({
      get: async () => ({ id: saved.id, exists: () => true, data: () => saved }),
      update: (_ref, patch) => { saved = { ...saved, ...patch }; },
    }),
  };
  const store = accountStore({}, sdk, "owner");
  const editedSets = [{ ...original.sets[0], weightKg: 32.5 }];
  assert.equal(await store.updateWorkoutSets(original, editedSets), true);
  assert.deepEqual(saved, { ...original, sets: editedSets });
  assert.equal(await store.updateWorkoutSets(original, original.sets), false);
  assert.deepEqual(saved.sets, editedSets);
  assert.throws(() => store.updateWorkoutSets(original, []));
});
