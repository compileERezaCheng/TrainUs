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

export const CATALOG = [
  { id: "bench-press", name: "Supino", image: "exercise_bench_press.jpg", primary: "CHEST", secondary: ["TRICEPS", "SHOULDERS"], machine: false },
  { id: "squat", name: "Agachamento", image: "exercise_squat.jpg", primary: "QUADRICEPS", secondary: ["GLUTES"], machine: false },
  { id: "row", name: "Remada", image: "exercise_row.jpg", primary: "UPPER_BACK", secondary: ["LATS", "BICEPS"], machine: false },
  { id: "curl", name: "Curl de bíceps", image: "exercise_curl.jpg", primary: "BICEPS", secondary: [], machine: false },
  { id: "triceps-extension", name: "Extensão de tríceps", image: "exercise_triceps_extension.jpg", primary: "TRICEPS", secondary: [], machine: false },
  { id: "shoulder-press", name: "Press de ombros", image: "exercise_shoulder_press.jpg", primary: "SHOULDERS", secondary: ["TRICEPS"], machine: false },
  { id: "crunch", name: "Abdominal", image: "exercise_crunch.jpg", primary: "ABS", secondary: [], machine: false },
  { id: "shrug", name: "Encolhimento com halteres", image: "exercise_shrug.jpg", primary: "TRAPS", secondary: [], machine: false },
  { id: "wrist-curl", name: "Flexão de punhos com halteres", image: "exercise_wrist_curl.jpg", primary: "FOREARMS", secondary: [], machine: false },
  { id: "hip-thrust", name: "Elevação pélvica com barra", image: "exercise_hip_thrust.jpg", primary: "GLUTES", secondary: ["HAMSTRINGS"], machine: false },
  { id: "romanian-deadlift", name: "Peso morto romeno", image: "exercise_romanian_deadlift.jpg", primary: "HAMSTRINGS", secondary: ["GLUTES", "LOWER_BACK"], machine: false },
  { id: "calf-raise", name: "Elevação de gémeos em pé", image: "exercise_calf_raise.jpg", primary: "CALVES", secondary: [], machine: false },
  { id: "leg-press", name: "Leg press", image: "exercise_leg_press.jpg", primary: "QUADRICEPS", secondary: ["GLUTES"], machine: true },
  { id: "chest-press", name: "Press de peito na máquina", image: "exercise_chest_press.jpg", primary: "CHEST", secondary: ["TRICEPS", "SHOULDERS"], machine: true },
  { id: "lat-pulldown", name: "Puxada na polia alta", image: "exercise_lat_pulldown.jpg", primary: "LATS", secondary: ["BICEPS", "UPPER_BACK"], machine: true },
  { id: "leg-curl", name: "Flexão de pernas na máquina", image: "exercise_leg_curl.jpg", primary: "HAMSTRINGS", secondary: ["CALVES"], machine: true },
  { id: "cable-pushdown", name: "Extensão de tríceps na polia", image: "exercise_cable_pushdown.jpg", primary: "TRICEPS", secondary: [], machine: true },
  { id: "face-pull", name: "Face pull com corda", image: "exercise_face_pull.jpg", primary: "SHOULDERS", secondary: ["UPPER_BACK", "TRAPS"], machine: true },
  { id: "lumbar-extension", name: "Extensão lombar na máquina", image: "exercise_lumbar_extension.jpg", primary: "LOWER_BACK", secondary: [], machine: true },
  { id: "leg-extension", name: "Extensão de pernas na máquina", image: "exercise_leg_extension.jpg", primary: "QUADRICEPS", secondary: [], machine: true },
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

export function formatWeight(weight) {
  return new Intl.NumberFormat("pt-PT", { maximumFractionDigits: 2 }).format(weight);
}

export function tryPersist(storage, key, nextState) {
  try { storage.setItem(key, JSON.stringify(nextState)); return true; }
  catch { return false; }
}
