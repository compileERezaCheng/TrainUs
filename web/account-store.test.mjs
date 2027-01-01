import assert from "node:assert/strict";
import { test } from "node:test";
import { accountStore, deleteWorkspace, editSteps, guestWorkoutsForAccount, localOnlyData, localOnlyWorkouts, mergeHistory, parseWorkspace, validNickname, withPendingEdit, workoutsForRanks } from "./account-store.mjs";
import { CATALOG } from "./model.mjs";

const exerciseId = CATALOG[0].id;
const workout = (id, day, weightKg = 20) => ({
  id, exerciseId, startedAt: "2026-12-0" + day + "T10:00:00.000Z",
  completedAt: "2026-12-0" + day + "T11:00:00.000Z",
  sets: [{ id: id + "-set", exerciseId, weightKg, repetitions: 8 }],
});

test("the sign-out warning counts the workouts that are not in the account", () => {
  const [active, synced, unsynced, edited] = [workout("draft", 4), workout("synced", 3), workout("unsynced", 2), workout("edited", 1)];
  const history = [synced, unsynced, edited];
  assert.deepEqual(localOnlyWorkouts({ active, history }, new Set(["synced", "edited"]), "edited"), [active, unsynced, edited]);
  assert.deepEqual(localOnlyWorkouts({ active: null, history }, undefined, undefined), history);
  assert.deepEqual(localOnlyWorkouts({ active: null, history: [synced] }, new Set(["synced"]), undefined), []);
});

test("signing out never deletes what another tab stored after the user confirmed", () => {
  const items = new Map();
  const storage = { getItem: (key) => items.get(key) ?? null, removeItem: (key) => items.delete(key) };
  const synced = new Set(["synced"]);
  const workspace = (changes) => ({ version: 1, active: null, history: [workout("synced", 1)], bodySide: "FRONT",
    bodyFigure: "MALE", bodyFigurePending: false, selectedMuscle: "CHEST", selectedWorkoutId: null, ...changes });
  const end = (stored, confirmed, edit) => {
    items.clear();
    items.set("w", typeof stored === "string" ? stored : JSON.stringify(stored));
    if (edit) items.set("w.edit", edit);
    const deleted = deleteWorkspace(storage, "w", "w.edit", synced, confirmed);
    assert.equal(items.size, deleted ? 0 : edit ? 2 : 1);
    return deleted;
  };
  const shown = (state, edit = null) => ({ data: localOnlyData(state, edit, synced) });
  const draft = workspace({ active: workout("draft", 2) });
  const moreSets = workspace({ active: { ...draft.active, sets: [...draft.active.sets, { ...draft.active.sets[0], id: "b" }] } });
  const unsynced = workspace({ history: [workout("new", 3), workout("synced", 1)] });

  // Confirmed by the user.
  assert.equal(end(workspace(), shown(workspace())), true);
  assert.equal(end(draft, shown(draft)), true);
  assert.equal(end(unsynced, shown(unsynced, "edit"), "edit"), true);
  assert.equal(end("broken", { data: [], unreadable: "broken" }), true);
  assert.equal(end("broken", { ...shown({ history: [] }, "edit"), unreadable: "broken" }, "edit"), true);
  // Changed in another tab since then.
  assert.equal(end(draft, shown(workspace())), false);
  assert.equal(end(moreSets, shown(draft)), false);
  assert.equal(end(unsynced, shown(workspace())), false);
  assert.equal(end(workspace(), shown(workspace()), "edit"), false);
  assert.equal(end(draft, { data: [], unreadable: "broken" }), false);
  assert.equal(end("broken", { data: [], unreadable: "broken" }, "edit"), false);
  // The session ended without the user asking.
  assert.equal(end(workspace()), true);
  for (const stored of [draft, unsynced, workspace({ bodyFigurePending: true }), "broken"]) assert.equal(end(stored), false);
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

// One stored workout. It rejects writes that the Firestore rules would reject, and `left` interrupts them.
function cloud(saved, id = saved?.id) {
  const state = { saved, writes: 0, left: Infinity };
  const remove = {};
  const write = (next) => {
    if (state.writes >= state.left) throw new Error("offline");
    const known = (state.saved?.sets ?? []).map((set) => JSON.stringify(set));
    assert.ok(next.sets.filter((set) => !known.includes(JSON.stringify(set))).length <= 10, "at most 10 sets per write");
    for (const field of ["incomplete", "editing"]) if (next[field] === remove) delete next[field];
    state.saved = next;
    state.writes += 1;
  };
  const sdk = {
    doc: (_parent, ...segments) => segments.join("/"),
    collection: (_parent, name) => name,
    deleteField: () => remove,
    runTransaction: (_db, operation) => operation({
      get: async () => ({ id, exists: () => Boolean(state.saved), data: () => state.saved }),
      set: (_ref, data) => write({ ...data }),
      update: (_ref, patch) => write({ ...state.saved, ...patch }),
    }),
  };
  return { state, store: accountStore({}, sdk, "owner") };
}
const manySets = (count, weightKg = 20) => Array.from({ length: count }, (_, index) =>
  ({ id: "s" + index, exerciseId, weightKg, repetitions: 8 }));

test("a long workout is uploaded 10 sets at a time and resumed after an interruption", async () => {
  const long = { ...workout("long", 1), sets: manySets(25) };
  const { state, store } = cloud(null, "long");
  assert.deepEqual(await store.saveMissingWorkouts([long]), [long]);
  assert.equal(state.writes, 3);
  assert.deepEqual(state.saved.sets, long.sets);
  assert.equal("incomplete" in state.saved, false);

  state.saved = { ...state.saved, sets: long.sets.slice(0, 10), incomplete: true };
  assert.deepEqual(await store.saveMissingWorkouts([long]), [long]);
  assert.deepEqual(state.saved.sets, long.sets);
  assert.equal("incomplete" in state.saved, false);

  // Another device is uploading an edited version: this one must not overwrite it with the old sets.
  state.saved = { ...state.saved, sets: manySets(10, 30), incomplete: true };
  assert.deepEqual(await store.saveMissingWorkouts([long]), [null]);
  assert.deepEqual(state.saved.sets, manySets(10, 30));
});

test("an unfinished upload stays out of the history", () => {
  const done = workout("done", 1);
  let received;
  const sdk = { doc() {}, collection() {}, onSnapshot: (_ref, _options, next) => next({ metadata: {}, docs: [
    { id: "done", data: () => done }, { id: "half", data: () => ({ ...workout("half", 2), incomplete: true }) },
  ] }) };
  accountStore({}, sdk, "owner").watchHistory((...args) => { received = args; }, assert.fail);
  assert.deepEqual(received, [[done], true, []]);
});

test("every step of a large edit is a whole workout", () => {
  const original = manySets(30);
  const edited = [...manySets(30, 40).slice(3), { ...manySets(1)[0], id: "added" }];
  const steps = editSteps(original, edited);
  assert.equal(steps.length, 4);
  assert.deepEqual(steps.at(-1), edited);
  for (const step of steps.slice(1, -1)) {
    const ids = step.map(({ id }) => id);
    assert.equal(new Set(ids).size, ids.length);
    assert.ok(original.slice(3).every(({ id }) => ids.includes(id)), "no set disappears");
  }
  const replaced = manySets(100).map((set) => ({ ...set, id: "n" + set.id }));
  assert.ok(editSteps(manySets(100), replaced).every((step) => step.length > 0 && step.length <= 100));
});

test("a large edit is split, and repeating it finishes an interrupted one", async () => {
  const original = { ...workout("edit", 1), sets: manySets(25) };
  const edited = { ...original, sets: manySets(25, 40) };
  const { state, store } = cloud({ ...original });
  assert.equal(await store.updateWorkoutSets(original, edited.sets), true);
  assert.equal(state.writes, 3);
  assert.deepEqual(state.saved, edited);
  assert.equal(await store.updateWorkoutSets(edited, original.sets.slice(0, 5)), true);
  assert.equal(state.writes, 4);

  // Interrupted after each write: the account has all 25 sets, not marked incomplete, and repeating it finishes it.
  for (let writes = 0; writes < 3; writes += 1) {
    const next = cloud({ ...original });
    next.state.left = writes;
    await assert.rejects(next.store.updateWorkoutSets(original, edited.sets), /offline/);
    assert.equal(next.state.saved.sets.length, 25);
    assert.equal(next.state.saved.sets.filter((set) => set.weightKg === 40).length, writes * 10);
    assert.equal("incomplete" in next.state.saved, false);
    assert.equal(next.state.saved.editing, writes ? true : undefined);
    next.state.left = Infinity;
    assert.equal(await next.store.updateWorkoutSets(original, edited.sets), true);
    assert.deepEqual(next.state.saved, edited);
  }
  // Changed elsewhere meanwhile: the interrupted edit does not overwrite it.
  state.saved = { ...original, sets: manySets(25, 50) };
  assert.equal(await store.updateWorkoutSets(original, edited.sets), false);
  assert.deepEqual(state.saved.sets, manySets(25, 50));
});

test("a finished edit counts for the ranks even if its last snapshot came before the answer", () => {
  const original = { ...workout("edit", 1), sets: manySets(25) };
  const edit = { workout: { ...original, editing: true }, sets: manySets(25, 40) };
  const ids = (history, pending) => workoutsForRanks(history, pending).map(({ id }) => id);
  let local = [original];
  const receive = (cloudWorkout, pending) => { local = mergeHistory(local, withPendingEdit([cloudWorkout], pending)); };

  receive({ ...original, sets: editSteps(original.sets, edit.sets)[1], editing: true }, edit);
  assert.deepEqual(local[0].sets, edit.sets);
  assert.deepEqual(ids(local, edit), []);
  receive({ ...original, sets: edit.sets }, edit);
  assert.deepEqual(ids(local, edit), []);
  assert.deepEqual(ids(local, null), ["edit"]);
  // Also when the last snapshot does not arrive before the pending edit is removed.
  receive({ ...original, sets: editSteps(original.sets, edit.sets)[2], editing: true }, edit);
  assert.deepEqual(ids(local, null), ["edit"]);
  // An edit by another device keeps its mark, and its version is shown.
  receive({ ...original, sets: manySets(25, 50), editing: true }, null);
  assert.deepEqual(ids(local, null), []);
  receive({ ...original, sets: manySets(25, 55) }, edit);
  assert.equal(local[0].sets[0].weightKg, 55);
});

test("editing updates only the sets and rejects a concurrent change", async () => {
  const original = workout("edit", 1);
  const { state, store } = cloud({ ...original });
  const editedSets = [{ ...original.sets[0], weightKg: 32.5 }];
  assert.equal(await store.updateWorkoutSets(original, editedSets), true);
  assert.deepEqual(state.saved, { ...original, sets: editedSets });
  assert.equal(await store.updateWorkoutSets(original, original.sets), false);
  assert.deepEqual(state.saved.sets, editedSets);
  await assert.rejects(store.updateWorkoutSets(original, []));
});
