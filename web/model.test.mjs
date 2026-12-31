import assert from "node:assert/strict";
import { CATALOG, EXERCISE_FILTERS, MUSCLES, calculateRankings, editedPulley, findExercises, lastPulley, lastSets, needsPulley, setsWithOtherPulley, stackWeight, parseRepetitions, parseWeight, rankFor, tryPersist, workoutStorageKey } from "./model.mjs";

assert.equal(CATALOG.length, 55);
assert.equal(new Set(CATALOG.map(({ id }) => id)).size, 55);
const muscleIds = new Set(MUSCLES.map(({ id }) => id));
for (const { id, primary, secondary } of CATALOG) {
  assert.ok([primary, ...secondary].every((muscle) => muscleIds.has(muscle)), id);
  assert.equal(EXERCISE_FILTERS.filter(({ muscles }) => muscles?.includes(primary)).length, 1, id);
}
assert.equal(findExercises("ALL").length, 55);
assert.deepEqual(findExercises("ALL", "triceps CORDA").map(({ id }) => id),
  ["rope-pushdown", "single-arm-rope-pushdown", "overhead-rope-extension"]);
assert.equal(findExercises("BICEPS").length, 7);
assert.ok(findExercises("MACHINES").every(({ machine }) => machine));
const done = (...sets) => ({ sets: sets.map(([exerciseId, weightKg]) => ({ exerciseId, weightKg })) });
assert.deepEqual(lastSets([done(["curl", 12]), done(["squat", 80], ["squat", 85]), done(["squat", 70])], "squat").map(({ weightKg }) => weightKg), [80, 85]);
assert.deepEqual(lastSets([], "squat"), []);
assert.equal(stackWeight({ weightKg: 10, pulley: 2 }), 20);
assert.equal(stackWeight({ weightKg: 10 }), 10);
const cable = (pulley) => ({ sets: [{ exerciseId: "cable-curl", pulley }] });
assert.equal(lastPulley([cable(undefined), cable(2), cable(4)], "cable-curl"), 2);
assert.equal(lastPulley([cable(undefined)], "cable-curl"), undefined);
const pushdown = { sets: [{ id: "a", exerciseId: "cable-pushdown", pulley: 4 }] };
assert.equal(editedPulley(pushdown, [cable(2)], "a", "cable-curl"), 2);
assert.equal(editedPulley({ sets: [...pushdown.sets, ...cable(1).sets] }, [cable(2)], "a", "cable-curl"), 1);
assert.equal(editedPulley(pushdown, [], "a", "cable-curl"), undefined);
assert.equal(editedPulley(pushdown, [cable(2)], "a", "cable-pushdown"), 4);
const logged = [{ exerciseId: "cable-curl", pulley: 2 }, { exerciseId: "cable-curl" }, { exerciseId: "face-pull", pulley: 4 }];
assert.deepEqual(setsWithOtherPulley(logged, "cable-curl", 1), [logged[0]]);
assert.deepEqual(setsWithOtherPulley(logged, "cable-curl", 2), [logged[1]]);
const old = { sets: [{ id: "a", exerciseId: "cable-curl" }] };
assert.equal(needsPulley(old, old.sets[0]), false);
assert.equal(needsPulley(old, { id: "a", exerciseId: "face-pull" }), true);
assert.equal(needsPulley(old, { id: "a", exerciseId: "face-pull", pulley: 1 }), false);
assert.equal(needsPulley(old, { id: "a", exerciseId: "squat" }), false);
assert.equal(needsPulley(old, { id: "new", exerciseId: "cable-curl" }), true);
assert.equal(parseWeight("0"), 0);
assert.equal(parseWeight("12,5"), 12.5);
assert.equal(parseWeight("12.5"), 12.5);
assert.equal(parseWeight("-1"), null);
assert.equal(parseWeight("Infinity"), null);
assert.equal(parseRepetitions("1"), 1);
assert.equal(parseRepetitions("10"), 10);
assert.equal(parseRepetitions("0"), null);
assert.equal(parseRepetitions("1,5"), null);
assert.equal(parseRepetitions("1.5"), null);
assert.equal(rankFor(0, 0).id, "NONE");
assert.equal(rankFor(39, 1).id, "BRONZE");
assert.equal(rankFor(40, 1).id, "SILVER");
assert.equal(rankFor(80, 1).id, "GOLD");
assert.equal(rankFor(130, 1).id, "PLATINUM");
assert.equal(rankFor(200, 1).id, "DIAMOND");
assert.equal(workoutStorageKey(null), "trainus.phase1.v1");
assert.notEqual(workoutStorageKey("account-a"), workoutStorageKey("account-b"));
assert.equal(workoutStorageKey("account/a"), "trainus.phase1.uid.account%2Fa");
const savedWorkspaces = new Map([
  [workoutStorageKey(null), JSON.stringify({ owner: "guest" })],
  [workoutStorageKey("account-a"), JSON.stringify({ owner: "account-a" })],
  [workoutStorageKey("account-b"), JSON.stringify({ owner: "account-b" })],
]);
assert.equal(JSON.parse(savedWorkspaces.get(workoutStorageKey(null))).owner, "guest");
assert.equal(JSON.parse(savedWorkspaces.get(workoutStorageKey("account-a"))).owner, "account-a");
assert.equal(JSON.parse(savedWorkspaces.get(workoutStorageKey("account-b"))).owner, "account-b");
const ranks = calculateRankings([{ id: "finished", completedAt: "2026-12-02T10:00:00Z", sets: [{ exerciseId: "bench-press", weightKg: 20, repetitions: 3 }] }]);
assert.equal(ranks.CHEST.points, 43);
assert.equal(ranks.CHEST.rank.name, "Prata");
assert.equal(ranks.TRICEPS.series, 0);
const original = JSON.stringify({ version: 1, history: [] });
const storage = { value: original, setItem() { throw new Error("quota exceeded"); } };
assert.equal(tryPersist(storage, "trainus", { version: 1, history: ["new"] }), false);
assert.equal(storage.value, original);
console.log("TrainUs model checks passed.");
