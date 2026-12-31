import { CATALOG, MUSCLES, PULLEY_RATIOS, RANKS } from "./model.mjs";

export const BODY_FIGURES = ["MALE", "FEMALE"];
export const MAX_WORKOUT_SETS = 100;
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

  return {
    watchHistory: (receive, failed) => watch(workouts, (snapshot) => {
      const history = [];
      const invalidIds = [];
      for (const entry of snapshot.docs) {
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
    saveMissingWorkouts(history) {
      return sdk.runTransaction(db, async (transaction) => {
        const refs = history.map((workout) => sdk.doc(workouts, workout.id));
        const saved = await Promise.all(refs.map((ref) => transaction.get(ref)));
        return history.map((workout, index) => {
          if (saved[index].exists()) return decodeWorkout(saved[index]);
          transaction.set(refs[index], encodeWorkout(workout));
          return workout;
        });
      });
    },
    updateWorkoutSets(workout, sets) {
      if (!workoutCanSync({ ...workout, sets })) throw new Error("Invalid workout.");
      const ref = sdk.doc(workouts, workout.id);
      return sdk.runTransaction(db, async (transaction) => {
        const snapshot = await transaction.get(ref);
        const expected = encodeWorkout(workout);
        if (!snapshot.exists() || JSON.stringify(encodeWorkout(decodeWorkout(snapshot))) !== JSON.stringify(expected)) {
          return false;
        }
        transaction.update(ref, { sets: encodeWorkout({ ...workout, sets }).sets });
        return true;
      });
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
