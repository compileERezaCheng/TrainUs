export const MUSCLES = [
  { id: "BICEPS", name: "Bíceps" }, { id: "TRICEPS", name: "Tríceps" },
  { id: "CHEST", name: "Peito" }, { id: "BACK", name: "Costas" },
  { id: "SHOULDERS", name: "Ombros" }, { id: "LEGS", name: "Pernas" },
  { id: "ABS", name: "Abdominais" }, { id: "UPPER_BACK", name: "Costas superiores" },
  { id: "LATS", name: "Dorsais" }, { id: "LOWER_BACK", name: "Lombar" },
  { id: "QUADRICEPS", name: "Quadríceps" }, { id: "HAMSTRINGS", name: "Isquiotibiais" },
  { id: "CALVES", name: "Gémeos" }, { id: "FOREARMS", name: "Antebraços" },
  { id: "GLUTES", name: "Glúteos" }, { id: "TRAPS", name: "Trapézio" },
];

const CABLE_EXERCISES = new Set([
  "lat-pulldown", "cable-pushdown", "face-pull", "cable-curl", "rope-pushdown", "single-arm-rope-pushdown",
  "overhead-rope-extension", "forward-cable-extension", "cable-crossover", "seated-cable-row", "cable-crunch",
]);

// How many times lighter the handle feels than the plates selected on the machine.
export const PULLEY_RATIOS = [1, 2, 4];

export const CATALOG = [
  { id: "bench-press", name: "Supino", primary: "CHEST", secondary: ["TRICEPS", "SHOULDERS"], machine: false },
  { id: "squat", name: "Agachamento", primary: "QUADRICEPS", secondary: ["GLUTES"], machine: false },
  { id: "row", name: "Remada", primary: "UPPER_BACK", secondary: ["LATS", "BICEPS"], machine: false },
  { id: "curl", name: "Curl de bíceps", primary: "BICEPS", secondary: [], machine: false },
  { id: "triceps-extension", name: "Extensão de tríceps", primary: "TRICEPS", secondary: [], machine: false },
  { id: "shoulder-press", name: "Press de ombros", primary: "SHOULDERS", secondary: ["TRICEPS"], machine: false },
  { id: "crunch", name: "Abdominal", primary: "ABS", secondary: [], machine: false },
  { id: "shrug", name: "Encolhimento com halteres", primary: "TRAPS", secondary: [], machine: false },
  { id: "wrist-curl", name: "Flexão de punhos com halteres", primary: "FOREARMS", secondary: [], machine: false },
  { id: "hip-thrust", name: "Elevação pélvica com barra", primary: "GLUTES", secondary: ["HAMSTRINGS"], machine: false },
  { id: "romanian-deadlift", name: "Peso morto romeno", primary: "HAMSTRINGS", secondary: ["GLUTES", "LOWER_BACK"], machine: false },
  { id: "calf-raise", name: "Elevação de gémeos em pé", primary: "CALVES", secondary: [], machine: false },
  { id: "leg-press", name: "Leg press", primary: "QUADRICEPS", secondary: ["GLUTES"], machine: true },
  { id: "chest-press", name: "Press de peito na máquina", primary: "CHEST", secondary: ["TRICEPS", "SHOULDERS"], machine: true },
  { id: "lat-pulldown", name: "Puxada na polia alta", primary: "LATS", secondary: ["BICEPS", "UPPER_BACK"], machine: true },
  { id: "leg-curl", name: "Flexão de pernas na máquina", primary: "HAMSTRINGS", secondary: ["CALVES"], machine: true },
  { id: "cable-pushdown", name: "Tríceps na polia com barra", primary: "TRICEPS", secondary: [], machine: true },
  { id: "face-pull", name: "Face pull com corda", primary: "SHOULDERS", secondary: ["UPPER_BACK", "TRAPS"], machine: true },
  { id: "lumbar-extension", name: "Extensão lombar na máquina", primary: "LOWER_BACK", secondary: [], machine: true },
  { id: "leg-extension", name: "Extensão de pernas na máquina", primary: "QUADRICEPS", secondary: [], machine: true },
  { id: "barbell-curl", name: "Curl com barra", primary: "BICEPS", secondary: ["FOREARMS"], machine: false },
  { id: "hammer-curl", name: "Curl martelo", primary: "BICEPS", secondary: ["FOREARMS"], machine: false },
  { id: "concentration-curl", name: "Curl concentrado", primary: "BICEPS", secondary: [], machine: false },
  { id: "preacher-curl", name: "Curl Scott", primary: "BICEPS", secondary: [], machine: false },
  { id: "incline-curl", name: "Curl inclinado", primary: "BICEPS", secondary: [], machine: false },
  { id: "cable-curl", name: "Curl na polia", primary: "BICEPS", secondary: ["FOREARMS"], machine: true },
  { id: "rope-pushdown", name: "Tríceps na corda", primary: "TRICEPS", secondary: [], machine: true },
  { id: "single-arm-rope-pushdown", name: "Tríceps na corda a um braço", primary: "TRICEPS", secondary: [], machine: true },
  { id: "overhead-rope-extension", name: "Tríceps na corda acima da cabeça (de costas)", primary: "TRICEPS", secondary: [], machine: true },
  { id: "forward-cable-extension", name: "Extensão de tríceps na polia para a frente", primary: "TRICEPS", secondary: [], machine: true },
  { id: "skull-crusher", name: "Tríceps francês", primary: "TRICEPS", secondary: [], machine: false },
  { id: "dips", name: "Fundos", primary: "TRICEPS", secondary: ["CHEST", "SHOULDERS"], machine: false },
  { id: "incline-bench-press", name: "Supino inclinado", primary: "CHEST", secondary: ["SHOULDERS", "TRICEPS"], machine: false },
  { id: "dumbbell-bench-press", name: "Supino com halteres", primary: "CHEST", secondary: ["TRICEPS", "SHOULDERS"], machine: false },
  { id: "dumbbell-fly", name: "Aberturas com halteres", primary: "CHEST", secondary: ["SHOULDERS"], machine: false },
  { id: "push-up", name: "Flexões", primary: "CHEST", secondary: ["TRICEPS", "SHOULDERS"], machine: false },
  { id: "cable-crossover", name: "Crossover na polia", primary: "CHEST", secondary: ["SHOULDERS"], machine: true },
  { id: "pec-deck", name: "Peck deck", primary: "CHEST", secondary: ["SHOULDERS"], machine: true },
  { id: "deadlift", name: "Peso morto", primary: "LOWER_BACK", secondary: ["GLUTES", "HAMSTRINGS", "TRAPS"], machine: false },
  { id: "pull-up", name: "Elevações na barra", primary: "LATS", secondary: ["BICEPS", "UPPER_BACK"], machine: false },
  { id: "dumbbell-row", name: "Remada com haltere", primary: "UPPER_BACK", secondary: ["LATS", "BICEPS"], machine: false },
  { id: "seated-cable-row", name: "Remada na polia", primary: "UPPER_BACK", secondary: ["LATS", "BICEPS"], machine: true },
  { id: "t-bar-row", name: "Remada T", primary: "UPPER_BACK", secondary: ["LATS", "BICEPS"], machine: false },
  { id: "lateral-raise", name: "Elevações laterais", primary: "SHOULDERS", secondary: [], machine: false },
  { id: "front-raise", name: "Elevação frontal", primary: "SHOULDERS", secondary: [], machine: false },
  { id: "rear-delt-fly", name: "Pássaros", primary: "SHOULDERS", secondary: ["UPPER_BACK"], machine: false },
  { id: "arnold-press", name: "Press Arnold", primary: "SHOULDERS", secondary: ["TRICEPS"], machine: false },
  { id: "lunge", name: "Lunges", primary: "QUADRICEPS", secondary: ["GLUTES", "HAMSTRINGS"], machine: false },
  { id: "bulgarian-split-squat", name: "Agachamento búlgaro", primary: "QUADRICEPS", secondary: ["GLUTES"], machine: false },
  { id: "hack-squat", name: "Hack squat", primary: "QUADRICEPS", secondary: ["GLUTES"], machine: true },
  { id: "hip-adduction", name: "Adutora", primary: "LEGS", secondary: [], machine: true },
  { id: "hip-abduction", name: "Abdutora", primary: "GLUTES", secondary: [], machine: true },
  { id: "seated-calf-raise", name: "Gémeos sentado", primary: "CALVES", secondary: [], machine: true },
  { id: "hanging-leg-raise", name: "Elevação de pernas", primary: "ABS", secondary: [], machine: false },
  { id: "cable-crunch", name: "Crunch na polia", primary: "ABS", secondary: [], machine: true },
].map((exercise) => ({
  ...exercise, cable: CABLE_EXERCISES.has(exercise.id), image: "exercise_" + exercise.id.replaceAll("-", "_") + ".svg",
}));

export const EXERCISE_FILTERS = [
  { id: "ALL", name: "Todos" },
  { id: "CHEST", name: "Peito", muscles: ["CHEST"] },
  { id: "BACK", name: "Costas", muscles: ["BACK", "UPPER_BACK", "LATS", "LOWER_BACK", "TRAPS"] },
  { id: "SHOULDERS", name: "Ombros", muscles: ["SHOULDERS"] },
  { id: "BICEPS", name: "Bíceps", muscles: ["BICEPS"] },
  { id: "TRICEPS", name: "Tríceps", muscles: ["TRICEPS"] },
  { id: "LEGS", name: "Pernas", muscles: ["LEGS", "QUADRICEPS", "HAMSTRINGS", "GLUTES", "CALVES"] },
  { id: "ABS", name: "Abdominais", muscles: ["ABS"] },
  { id: "FOREARMS", name: "Antebraços", muscles: ["FOREARMS"] },
  { id: "MACHINES", name: "Máquinas" },
];

export const RANKS = [
  { id: "NONE", name: "Sem registo", minimum: 0, next: 1, color: "#8d8995", icon: "rank_empty" },
  { id: "BRONZE", name: "Bronze", minimum: 1, next: 40, color: "#f07829", icon: "medal" },
  { id: "SILVER", name: "Prata", minimum: 40, next: 80, color: "#bfd3e9", icon: "medal" },
  { id: "GOLD", name: "Ouro", minimum: 80, next: 130, color: "#ffce18", icon: "medal" },
  { id: "PLATINUM", name: "Platina", minimum: 130, next: 200, color: "#14e4bd", icon: "platinum" },
  { id: "DIAMOND", name: "Diamante", minimum: 200, next: null, color: "#2dabff", icon: "diamond" },
];

const catalogById = new Map(CATALOG.map((exercise) => [exercise.id, exercise]));

export function workoutStorageKey(uid) {
  return uid ? "trainus.phase1.uid." + encodeURIComponent(uid) : "trainus.phase1.v1";
}

export function parseWeight(value) {
  const normalized = String(value).trim().replace(",", ".");
  if (!/^(?:\d+(?:\.\d*)?|\.\d+)$/.test(normalized)) return null;
  const weight = Number(normalized);
  return Number.isFinite(weight) && weight >= 0 && weight <= 1000000 ? weight : null;
}

export function parseRepetitions(value) {
  const normalized = String(value).trim();
  if (!/^\d+$/.test(normalized)) return null;
  const repetitions = Number(normalized);
  return Number.isSafeInteger(repetitions) && repetitions > 0 && repetitions <= 2147483647 ? repetitions : null;
}

export function rankFor(points, series) {
  if (series === 0) return RANKS[0];
  return RANKS.slice(1).filter((rank) => points >= rank.minimum).at(-1) || RANKS[0];
}

export function calculateRankings(history) {
  const totals = new Map(MUSCLES.map((muscle) => [muscle.id, { series: 0, repetitions: 0, maxWeightKg: null }]));
  const seen = new Set();
  for (const workout of history || []) {
    if (!workout || !workout.completedAt || seen.has(workout.id)) continue;
    seen.add(workout.id);
    for (const set of workout.sets || []) {
      const exercise = catalogById.get(set.exerciseId);
      const total = exercise && totals.get(exercise.primary);
      if (!total) continue;
      total.series += 1;
      total.repetitions += set.repetitions;
      total.maxWeightKg = total.maxWeightKg === null ? set.weightKg : Math.max(total.maxWeightKg, set.weightKg);
    }
  }
  return Object.fromEntries(MUSCLES.map((muscle) => {
    const total = totals.get(muscle.id);
    const raw = total.series === 0 ? 0 : Math.floor(2 * total.maxWeightKg + 10 * Math.log2(1 + total.repetitions / 10));
    const points = Math.max(-2147483648, Math.min(2147483647, raw));
    return [muscle.id, { ...total, points, rank: rankFor(points, total.series) }];
  }));
}

const plainText = (value) => value.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase();

export function findExercises(filterId, search = "") {
  const filter = EXERCISE_FILTERS.find((entry) => entry.id === filterId);
  const words = plainText(search).split(/\s+/).filter(Boolean);
  return CATALOG.filter((exercise) => {
    if (filterId === "MACHINES" ? !exercise.machine : filter?.muscles && !filter.muscles.includes(exercise.primary)) return false;
    const text = plainText(exercise.name + " " + MUSCLES.find((muscle) => muscle.id === exercise.primary).name);
    return words.every((word) => text.includes(word));
  }).sort((a, b) => a.name.localeCompare(b.name, "pt"));
}

// A set keeps the real load in weightKg. This is the weight selected on the machine.
export function stackWeight({ weightKg, pulley = 1 }) {
  return weightKg * pulley;
}

// The latest answer for this exercise, or undefined if the user was never asked.
export function lastPulley(workouts, exerciseId) {
  for (const { sets } of workouts) {
    const set = sets.findLast((entry) => entry.exerciseId === exerciseId && entry.pulley);
    if (set) return set.pulley;
  }
}

// The ratio of an edited set belongs to its exercise, so another exercise brings its own.
export function editedPulley(workout, history, setId, exerciseId) {
  const original = workout.sets.find((set) => set.id === setId);
  return original?.exerciseId === exerciseId ? original.pulley : lastPulley([workout, ...history], exerciseId);
}

// Sets of this exercise whose real load would change with this ratio.
export function setsWithOtherPulley(sets, exerciseId, ratio) {
  return sets.filter((set) => set.exerciseId === exerciseId && (set.pulley ?? 1) !== ratio);
}

// Only a cable set left as it was stored may lack a ratio. New and changed ones need an answer.
export function needsPulley(workout, { id, exerciseId, pulley }) {
  return CABLE_EXERCISES.has(exerciseId) && !pulley && workout.sets.find((set) => set.id === id)?.exerciseId !== exerciseId;
}

// History is ordered from newest to oldest.
export function lastSets(history, exerciseId) {
  for (const workout of history) {
    const sets = workout.sets.filter((set) => set.exerciseId === exerciseId);
    if (sets.length) return sets;
  }
  return [];
}

export function formatWeight(weight) {
  return new Intl.NumberFormat("pt-PT", { maximumFractionDigits: 2 }).format(weight);
}

export function tryPersist(storage, key, nextState) {
  try { storage.setItem(key, JSON.stringify(nextState)); return true; }
  catch { return false; }
}
