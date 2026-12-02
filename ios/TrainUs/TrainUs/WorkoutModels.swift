import Foundation

struct Exercise: Identifiable, Codable, Hashable {
    let id: String
    let name: String
    let imageName: String
    let primaryMuscle: MuscleGroup
    let secondaryMuscles: [MuscleGroup]
    let isMachine: Bool

    static let catalog: [Exercise] = [
        .init(id: "bench-press", name: "Supino", imageName: "exercise_bench_press", primaryMuscle: .chest, secondaryMuscles: [.triceps, .shoulders], isMachine: false),
        .init(id: "squat", name: "Agachamento", imageName: "exercise_squat", primaryMuscle: .quadriceps, secondaryMuscles: [.glutes], isMachine: false),
        .init(id: "row", name: "Remada", imageName: "exercise_row", primaryMuscle: .upperBack, secondaryMuscles: [.lats, .biceps], isMachine: false),
        .init(id: "curl", name: "Curl de bíceps", imageName: "exercise_curl", primaryMuscle: .biceps, secondaryMuscles: [], isMachine: false),
        .init(id: "triceps-extension", name: "Extensão de tríceps", imageName: "exercise_triceps_extension", primaryMuscle: .triceps, secondaryMuscles: [], isMachine: false),
        .init(id: "shoulder-press", name: "Press de ombros", imageName: "exercise_shoulder_press", primaryMuscle: .shoulders, secondaryMuscles: [.triceps], isMachine: false),
        .init(id: "crunch", name: "Abdominal", imageName: "exercise_crunch", primaryMuscle: .abs, secondaryMuscles: [], isMachine: false),
        .init(id: "shrug", name: "Encolhimento de ombros", imageName: "exercise_shrug", primaryMuscle: .traps, secondaryMuscles: [], isMachine: false),
        .init(id: "wrist-curl", name: "Flexão de punho", imageName: "exercise_wrist_curl", primaryMuscle: .forearms, secondaryMuscles: [], isMachine: false),
        .init(id: "hip-thrust", name: "Elevação pélvica", imageName: "exercise_hip_thrust", primaryMuscle: .glutes, secondaryMuscles: [.hamstrings], isMachine: false),
        .init(id: "romanian-deadlift", name: "Peso morto romeno", imageName: "exercise_romanian_deadlift", primaryMuscle: .hamstrings, secondaryMuscles: [.glutes, .lowerBack], isMachine: false),
        .init(id: "calf-raise", name: "Elevação de gémeos", imageName: "exercise_calf_raise", primaryMuscle: .calves, secondaryMuscles: [], isMachine: false),
        .init(id: "leg-press", name: "Leg press", imageName: "exercise_leg_press", primaryMuscle: .quadriceps, secondaryMuscles: [.glutes], isMachine: true),
        .init(id: "chest-press", name: "Press de peito na máquina", imageName: "exercise_chest_press", primaryMuscle: .chest, secondaryMuscles: [.triceps, .shoulders], isMachine: true),
        .init(id: "lat-pulldown", name: "Puxada na polia alta", imageName: "exercise_lat_pulldown", primaryMuscle: .lats, secondaryMuscles: [.biceps, .upperBack], isMachine: true),
        .init(id: "leg-curl", name: "Flexão de pernas", imageName: "exercise_leg_curl", primaryMuscle: .hamstrings, secondaryMuscles: [.calves], isMachine: true),
        .init(id: "cable-pushdown", name: "Tríceps na polia", imageName: "exercise_cable_pushdown", primaryMuscle: .triceps, secondaryMuscles: [], isMachine: true),
        .init(id: "face-pull", name: "Face pull", imageName: "exercise_face_pull", primaryMuscle: .shoulders, secondaryMuscles: [.upperBack, .traps], isMachine: true),
        .init(id: "lumbar-extension", name: "Extensão lombar", imageName: "exercise_lumbar_extension", primaryMuscle: .lowerBack, secondaryMuscles: [], isMachine: true),
        .init(id: "leg-extension", name: "Extensão de pernas", imageName: "exercise_leg_extension", primaryMuscle: .quadriceps, secondaryMuscles: [], isMachine: true)
    ]
}

enum MuscleGroup: String, CaseIterable, Codable, Hashable, Identifiable {
    case biceps, triceps, chest, back, shoulders, legs, abs
    case upperBack, lats, lowerBack, quadriceps, hamstrings, calves, forearms, glutes, traps

    var id: String { rawValue }

    var title: String {
        switch self {
        case .biceps: return "Bíceps"
        case .triceps: return "Tríceps"
        case .chest: return "Peito"
        case .back: return "Costas"
        case .shoulders: return "Ombros"
        case .legs: return "Pernas"
        case .abs: return "Abdominais"
        case .upperBack: return "Costas superiores"
        case .lats: return "Dorsais"
        case .lowerBack: return "Lombar"
        case .quadriceps: return "Quadríceps"
        case .hamstrings: return "Isquiotibiais"
        case .calves: return "Gémeos"
        case .forearms: return "Antebraços"
        case .glutes: return "Glúteos"
        case .traps: return "Trapézio"
        }
    }
}

struct WorkoutSet: Identifiable, Codable {
    var id = UUID()
    let exercise: Exercise
    let repetitions: Int
    let weightKg: Double
}

struct Workout: Identifiable, Codable {
    var id = UUID()
    let startedAt: Date
    var completedAt: Date?
    var sets: [WorkoutSet]

    init(startedAt: Date = Date()) {
        self.startedAt = startedAt
        self.completedAt = nil
        self.sets = []
    }
}

struct MuscleProgress: Identifiable {
    let muscle: MuscleGroup
    let points: Int
    let maxWeightKg: Double?
    let repetitions: Int
    let setCount: Int

    var id: MuscleGroup { muscle }

    var rank: String {
        guard setCount > 0 else { return "Sem registo" }
        switch points {
        case 200...: return "Diamante"
        case 130..<200: return "Platina"
        case 80..<130: return "Ouro"
        case 40..<80: return "Prata"
        default: return "Bronze"
        }
    }
}

func calculateMuscleProgress(from history: [Workout]) -> [MuscleProgress] {
    MuscleGroup.allCases.map { muscle in
        let sets = history.flatMap(\.sets).filter { $0.exercise.primaryMuscle == muscle }
        let repetitions = sets.reduce(0) { $0 + $1.repetitions }
        let maxWeight = sets.map(\.weightKg).max()
        let points: Int
        if let maxWeight {
            points = Int(floor(2 * maxWeight + 10 * log2(1 + Double(repetitions) / 10)))
        } else {
            points = 0
        }
        return MuscleProgress(
            muscle: muscle,
            points: points,
            maxWeightKg: maxWeight,
            repetitions: repetitions,
            setCount: sets.count
        )
    }
    .sorted {
        if $0.points == $1.points { return $0.muscle.rawValue < $1.muscle.rawValue }
        return $0.points > $1.points
    }
}
