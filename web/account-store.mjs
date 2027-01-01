import { CATALOG, MUSCLES, PULLEY_RATIOS, RANKS } from "./model.mjs";

export const BODY_FIGURES = ["MALE", "FEMALE"];
export const MAX_WORKOUT_SETS = 100;
const SETS_PER_WRITE = 10;
const exerciseIds = new Set(CATALOG.map((exercise) => exercise.id));
const workoutIdPattern = /^[a-zA-Z0-9_-]+$/;

export function validNickname(value) {
  return value.length > 0 && value.length <= 40 && !/[\s\p{Z}\u001c-\u001f\u0085\u200b\ufeff]/u.test(value);
}

function validId(id) {
  return typeof id === "string" && workoutIdPattern.test(id);
}

function validSet(set) {
  return set && validId(set.id) && exerciseIds.has(set.exerciseId) &&
    Number.isFinite(set.weightKg) && set.weightKg >= 0 && (set.pulley === undefined || PULLEY_RATIOS.includes(set.pulley)) &&
    Number.isSafeInteger(set.repetitions) && set.repetitions > 0 && set.repetitions <= 2147483647;
}

function validDate(value) {
  return typeof value === "string" && Number.isFinite(Date.parse(value));
}

function validWorkout(workout) {
  return Boolean(workout && validId(workout.id) && validDate(workout.startedAt) &&
    exerciseIds.has(workout.exerciseId) && Array.isArray(workout.sets) && workout.sets.every(validSet));
}

function validCompletedWorkout(workout) {
  return validWorkout(workout) && validDate(workout.completedAt) && workout.sets.length > 0;
}

export function workoutCanSync(workout) {
  const isoUtc = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\.\d{3}Z$/;
  return validCompletedWorkout(workout) && workout.id.length <= 128 &&
    isoUtc.test(workout.startedAt) && isoUtc.test(workout.completedAt) &&
    workout.sets.length <= MAX_WORKOUT_SETS &&
    workout.sets.every((set) => set.id.length <= 128 && set.weightKg <= 1000000);
}

// Each device only knows its own history, so a shared rank never goes down.
export function mergeRanks(shared, local) {
  const level = (id) => RANKS.findIndex((rank) => rank.id === id);
  const merged = { ...shared };
  for (const [muscle, rank] of Object.entries(local)) {
    if (level(rank) > level(merged[muscle])) merged[muscle] = rank;
  }
  return merged;
}

export function parseWorkspace(raw) {
  const saved = JSON.parse(raw);
  if (!saved || saved.version !== 1 || !Array.isArray(saved.history) ||
      !saved.history.every(validCompletedWorkout) ||
      !(saved.active === null || validWorkout(saved.active)) ||
      !["FRONT", "BACK"].includes(saved.bodySide) || !BODY_FIGURES.includes(saved.bodyFigure) ||
      !MUSCLES.some((muscle) => muscle.id === saved.selectedMuscle)) {
    throw new Error("Stored workout data has an unexpected shape.");
  }
  return { ...saved, bodyFigurePending: saved.bodyFigurePending === true };
}

export function mergeHistory(local, synced) {
  const byId = new Map(local.map((workout) => [workout.id, workout]));
  for (const workout of synced) byId.set(workout.id, workout);
  return Array.from(byId.values()).sort((a, b) =>
    Date.parse(b.completedAt) - Date.parse(a.completedAt) || a.id.localeCompare(b.id));
}

// The workouts to mention before signing out, including the one in progress.
export function localOnlyWorkouts({ active, history }, syncedIds, editedId) {
  return [...(active?.sets.length ? [active] : []), ...history.filter(({ id }) => !syncedIds?.has(id) || id === editedId)];
}

// Everything in a workspace that the account does not have. `edit` is the stored text of an unfinished edit.
export function localOnlyData({ active, history, bodyFigure, bodyFigurePending, pendingProfileNick }, edit, syncedIds) {
  return [active, ...history.filter(({ id }) => !syncedIds?.has(id)), bodyFigurePending && bodyFigure, pendingProfileNick, edit]
    .filter(Boolean).map((item) => JSON.stringify(item));
}

// Deletes an account's data from this browser, unless what is stored now has local-only data that is not in
// `confirmed`. Another tab may have saved it a moment ago. Returns false if the data was kept.
export function deleteWorkspace(storage, key, editKey, syncedIds, confirmed = { data: [] }) {
  try {
    const raw = storage.getItem(key);
    const edit = storage.getItem(editKey);
    // Unreadable data is only deleted if the user was told about it and it has not changed.
    const workspace = raw === null || raw === confirmed.unreadable ? { history: [] } : parseWorkspace(raw);
    if (localOnlyData(workspace, edit, syncedIds).some((item) => !confirmed.data.includes(item))) return false;
    storage.removeItem(key);
    storage.removeItem(editKey);
    return true;
  } catch {
    return false;
  }
}

export function guestWorkoutsForAccount(guest, account) {
  const existing = new Set(account.history.map((workout) => workout.id));
  const history = (guest?.history ?? []).filter((workout) => !existing.has(workout.id));
  const active = !account.active && guest?.active && !existing.has(guest.active.id) ? guest.active : null;
  return { history, active };
}

function decodeWorkout(snapshot) {
  const workout = { ...snapshot.data(), id: snapshot.id };
  if (!workoutCanSync(workout)) {
    throw new Error("Synced workout data has an unexpected shape.");
  }
  return workout;
}

function encodeWorkout(workout) {
  return {
    startedAt: workout.startedAt,
    completedAt: workout.completedAt,
    exerciseId: workout.exerciseId,
    sets: workout.sets.map(({ id, exerciseId, weightKg, repetitions, pulley }) =>
      ({ id, exerciseId, weightKg, repetitions, ...(pulley && { pulley }) })),
  };
}

// Returns the longest start of `target` that adds at most 10 sets to the stored ones, which is what the rules
// allow per write. Only a new workout is stored as a start, marked `incomplete` until its last write.
export function nextUploadStep(stored, target) {
  const saved = new Set(stored.map((set) => JSON.stringify(set)));
  let added = 0;
  const end = target.findIndex((set) => !saved.has(JSON.stringify(set)) && ++added > SETS_PER_WRITE);
  return end < 0 ? target : target.slice(0, end);
}

// The versions an edited workout goes through, one write apart. Each is a whole workout, so stopping halfway loses
// nothing: a set keeps its old values until the new ones are stored. Only sets removed by the user go at once.
export function editSteps(sets, edited) {
  const steps = [sets];
  const kept = new Set(edited.map(({ id }) => id));
  while (steps.at(-1) !== edited) {
    const stored = steps.at(-1);
    const start = nextUploadStep(stored, edited);
    const written = new Set(start.map(({ id }) => id));
    steps.push(start === edited ? edited : [...start, ...stored.filter(({ id }) => kept.has(id) && !written.has(id))]);
  }
  return steps;
}

// While this browser is sending an edit, its own version replaces the half-stored one. The result is never marked
// `editing`, because no other snapshot may arrive after the last write to remove the mark.
export function withPendingEdit(history, edit) {
  return history.map((workout) => workout.editing && workout.id === edit?.workout.id
    ? { ...edit.workout, sets: edit.sets, editing: undefined } : workout);
}

// Published ranks never go down, and a half-stored edit can be higher than both versions.
export function workoutsForRanks(history, edit) {
  return history.filter((workout) => !workout.editing && workout.id !== edit?.workout.id);
}

export function accountStore(db, sdk, uid) {
  const settings = sdk.doc(db, "webAccounts", uid);
  const workouts = sdk.collection(settings, "workouts");
  const profile = sdk.doc(db, "profiles", uid);
  const directory = sdk.doc(db, "profileDirectory", uid);

  function watch(ref, decode, receive, failed) {
    return sdk.onSnapshot(ref, { includeMetadataChanges: true }, (snapshot) => {
      if (snapshot.metadata.hasPendingWrites) return;
      if (snapshot.metadata.fromCache) {
        receive(null, false);
        return;
      }
      try {
        receive(decode(snapshot), true);
      } catch (error) {
        failed(error);
      }
    }, failed);
  }

  // Returns the stored workout, or null if the unfinished one in the account is not the start of this one.
  async function saveMissingWorkout(workout) {
    const ref = sdk.doc(workouts, workout.id);
    const encoded = encodeWorkout(workout);
    for (;;) {
      const saved = await sdk.runTransaction(db, async (transaction) => {
        const snapshot = await transaction.get(ref);
        if (!snapshot.exists()) {
          const sets = nextUploadStep([], encoded.sets);
          const done = sets === encoded.sets;
          transaction.set(ref, { ...encoded, sets, ...(!done && { incomplete: true }) });
          return done && workout;
        }
        const found = decodeWorkout(snapshot);
        if (!found.incomplete) return found;
        const stored = encodeWorkout(found).sets;
        if (JSON.stringify(stored) !== JSON.stringify(encoded.sets.slice(0, stored.length))) return null;
        const sets = nextUploadStep(stored, encoded.sets);
        const done = sets === encoded.sets;
        transaction.update(ref, { sets, ...(done && { incomplete: sdk.deleteField() }) });
        return done && workout;
      });
      if (saved !== false) return saved;
    }
  }

  return {
    watchHistory: (receive, failed) => watch(workouts, (snapshot) => {
      const history = [];
      const invalidIds = [];
      for (const entry of snapshot.docs) {
        // Only the device that is uploading it has all the sets.
        if (entry.data().incomplete) continue;
        try {
          history.push(decodeWorkout(entry));
        } catch {
          invalidIds.push(entry.id);
        }
      }
      return { history, invalidIds };
    }, (decoded, online) => receive(decoded?.history ?? null, online, decoded?.invalidIds ?? []), failed),
    watchBodyFigure(receive, failed) {
      const seen = {};
      const listen = (name, ref, field) => watch(ref, (snapshot) => snapshot.data()?.[field] ?? null, (value, online) => {
        seen[name] = { value, online };
        if (seen.shared && seen.own) {
          receive(seen.shared.value ?? seen.own.value, seen.shared.online && seen.own.online);
        }
      }, failed);
      const stops = [listen("shared", sdk.doc(db, "bodyProfiles", uid), "figure"), listen("own", settings, "bodyFigure")];
      return () => stops.forEach((stop) => stop());
    },
    async saveMissingWorkouts(history) {
      const saved = [];
      for (const workout of history) saved.push(await saveMissingWorkout(workout));
      return saved;
    },
    // Also finishes an interrupted edit. The workout is marked `editing` until the last write. Returns false if the workout was changed or removed elsewhere.
    async updateWorkoutSets(workout, sets) {
      const edited = { ...workout, sets };
      if (!workoutCanSync(edited)) throw new Error("Invalid workout.");
      const ref = sdk.doc(workouts, workout.id);
      const original = encodeWorkout(workout);
      const steps = editSteps(original.sets, encodeWorkout(edited).sets);
      const versions = steps.map((step) => JSON.stringify({ ...original, sets: step }));
      for (;;) {
        const left = await sdk.runTransaction(db, async (transaction) => {
          const snapshot = await transaction.get(ref);
          if (!snapshot.exists() || snapshot.data().incomplete) return null;
          const at = versions.lastIndexOf(JSON.stringify(encodeWorkout(decodeWorkout(snapshot))));
          if (at < 0) return null;
          const left = Math.max(0, steps.length - at - 2);
          if (at + 1 < steps.length || snapshot.data().editing) {
            transaction.update(ref, { sets: steps[at + 1] ?? steps[at], editing: left ? true : sdk.deleteField() });
          }
          return left;
        });
        if (!left) return left === 0;
      }
    },
    saveBodyFigure(bodyFigure, initialize = false) {
      if (!initialize) {
        const body = sdk.doc(db, "bodyProfiles", uid);
        return sdk.runTransaction(db, async (transaction) => {
          const shared = (await transaction.get(profile)).exists();
          const ranks = shared ? (await transaction.get(body)).data()?.ranks ?? {} : null;
          transaction.set(settings, { bodyFigure });
          if (shared) transaction.set(body, { figure: bodyFigure, ranks });
        });
      }
      return sdk.runTransaction(db, async (transaction) => {
        const saved = await transaction.get(settings);
        if (!saved.exists()) transaction.set(settings, { bodyFigure });
      });
    },
    publishBody(figure, ranks) {
      const body = sdk.doc(db, "bodyProfiles", uid);
      return sdk.runTransaction(db, async (transaction) => {
        if (!(await transaction.get(profile)).exists()) return false;
        const saved = (await transaction.get(body)).data();
        const previous = saved?.ranks ?? {};
        const next = { figure: saved?.figure ?? figure, ranks: mergeRanks(previous, ranks) };
        if (!saved || Object.entries(next.ranks).some(([muscle, rank]) => previous[muscle] !== rank)) {
          transaction.set(body, next);
        }
        return true;
      });
    },
    ensureProfile(nick) {
      return sdk.runTransaction(db, async (transaction) => {
        if ((await transaction.get(profile)).exists()) return;
        transaction.set(profile, { nick });
        transaction.set(directory, { nick, searchNick: nick.toLowerCase(), bodyPublic: false });
      });
    },
  };
}
