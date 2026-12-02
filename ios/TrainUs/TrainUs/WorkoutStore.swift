import CryptoKit
import Foundation
import Combine

@MainActor
final class WorkoutStore: ObservableObject {
    @Published private(set) var activeWorkout: Workout?
    @Published private(set) var history: [Workout] = []
    @Published private(set) var errorMessage: String?
    @Published private(set) var isReadOnly = false

    private let fileURL: URL

    init(userID: String? = nil) {
        let documents = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        if let userID, !userID.isEmpty {
            let digest = SHA256.hash(data: Data(userID.utf8))
                .map { String(format: "%02x", Int($0)) }
                .joined()
            fileURL = documents.appendingPathComponent("trainus-workouts-\(digest).json")
        } else {
            fileURL = documents.appendingPathComponent("trainus-workouts.json")
        }
        guard FileManager.default.fileExists(atPath: fileURL.path) else { return }
        do {
            let data = try Data(contentsOf: fileURL)
            let saved = try JSONDecoder().decode(SavedWorkouts.self, from: data)
            activeWorkout = saved.activeWorkout
            history = saved.history
        } catch {
            isReadOnly = true
            errorMessage = "Não foi possível ler os treinos guardados. Os dados existentes foram preservados em modo de leitura."
        }
    }

    func startWorkout() {
        guard !isReadOnly, activeWorkout == nil else { return }
        _ = save(active: Workout(), history: history)
    }

    @discardableResult
    func recordSet(exercise: Exercise, repetitions: Int, weightKg: Double) -> Bool {
        guard !isReadOnly,
              Exercise.catalog.contains(where: { $0.id == exercise.id }),
              repetitions > 0,
              weightKg.isFinite,
              weightKg >= 0,
              var workout = activeWorkout else { return false }
        workout.sets.append(WorkoutSet(exercise: exercise, repetitions: repetitions, weightKg: weightKg))
        return save(active: workout, history: history)
    }

    @discardableResult
    func completeWorkout() -> Bool {
        guard !isReadOnly, var workout = activeWorkout, !workout.sets.isEmpty else { return false }
        workout.completedAt = Date()
        return save(active: nil, history: [workout] + history)
    }

    func clearError() {
        errorMessage = nil
    }

    private func save(active: Workout?, history: [Workout]) -> Bool {
        do {
            let data = try JSONEncoder().encode(SavedWorkouts(activeWorkout: active, history: history))
            try data.write(to: fileURL, options: .atomic)
            activeWorkout = active
            self.history = history
            errorMessage = nil
            return true
        } catch {
            errorMessage = "Não foi possível guardar os treinos."
            return false
        }
    }
}

private struct SavedWorkouts: Codable {
    let activeWorkout: Workout?
    let history: [Workout]
}
