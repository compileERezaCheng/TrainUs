import SwiftUI
import UIKit

struct ContentView: View {
    @EnvironmentObject private var store: WorkoutStore

    var body: some View {
        VStack(spacing: 0) {
            if store.isReadOnly {
                Label("Os dados guardados estão em modo de leitura.", systemImage: "exclamationmark.triangle.fill")
                    .font(.footnote)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(12)
                    .background(Color.yellow.opacity(0.18))
            }
            TabView {
                WorkoutHomeView()
                    .tabItem { Label("Treino", systemImage: "dumbbell.fill") }
                WorkoutHistoryView()
                    .tabItem { Label("Histórico", systemImage: "clock.arrow.circlepath") }
                MuscleRankingView()
                    .tabItem { Label("Ranks", systemImage: "chart.bar.fill") }
            }
        }
        .alert("Armazenamento", isPresented: Binding(
            get: { store.errorMessage != nil },
            set: { if !$0 { store.clearError() } }
        )) {
            Button("OK", role: .cancel) { store.clearError() }
        } message: {
            Text(store.errorMessage ?? "")
        }
    }
}

private struct WorkoutHomeView: View {
    @EnvironmentObject private var store: WorkoutStore
    @EnvironmentObject private var authentication: FirebaseAuthenticationStore
    @State private var showingSetEntry = false
    @State private var showingFinishConfirmation = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    if let workout = store.activeWorkout {
                        Label("Treino em curso", systemImage: "figure.strengthtraining.traditional")
                            .font(.title2.bold())
                        Text("Iniciado \(workout.startedAt.formatted(date: .abbreviated, time: .shortened))")
                            .foregroundStyle(.secondary)
                        if workout.sets.isEmpty {
                            Text("Escolhe um exercício e regista a primeira série.")
                                .foregroundStyle(.secondary)
                                .padding(.vertical, 8)
                        } else {
                            VStack(alignment: .leading, spacing: 12) {
                                Text("Séries registadas")
                                    .font(.headline)
                                ForEach(workout.sets.indices, id: \.self) { index in
                                    let set = workout.sets[index]
                                    HStack(spacing: 12) {
                                        ExerciseArtwork(exercise: set.exercise)
                                            .frame(width: 72, height: 56)
                                        VStack(alignment: .leading, spacing: 3) {
                                            Text("Série \(index + 1) · \(set.exercise.name)")
                                                .font(.subheadline.weight(.semibold))
                                            Text("\(set.repetitions) reps · \(set.weightKg.formatted(.number.precision(.fractionLength(0...2)))) kg")
                                                .font(.subheadline)
                                                .foregroundStyle(.secondary)
                                        }
                                    }
                                    .frame(maxWidth: .infinity, alignment: .leading)
                                }
                            }
                            .padding()
                            .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16))
                        }
                        Button { showingSetEntry = true } label: {
                            Label("Registar série", systemImage: "plus.circle.fill")
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.borderedProminent)
                        .disabled(store.isReadOnly)
                        Button("Terminar treino", role: .destructive) {
                            showingFinishConfirmation = true
                        }
                        .frame(maxWidth: .infinity)
                        .disabled(store.isReadOnly || workout.sets.isEmpty)
                    } else {
                        Image(systemName: "dumbbell.fill")
                            .font(.system(size: 48))
                            .foregroundStyle(.tint)
                            .frame(maxWidth: .infinity)
                            .padding(.top, 48)
                        Text("Pronto para treinar?")
                            .font(.title2.bold())
                            .frame(maxWidth: .infinity)
                        Text("Regista as séries e acompanha o teu progresso.")
                            .foregroundStyle(.secondary)
                            .multilineTextAlignment(.center)
                            .frame(maxWidth: .infinity)
                        Button { store.startWorkout() } label: {
                            Label("Começar treino", systemImage: "play.fill")
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.borderedProminent)
                        .disabled(store.isReadOnly)
                    }
                }
                .padding()
            }
            .navigationTitle("TrainUs")
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button {
                        if authentication.isGuest {
                            authentication.showSignIn()
                        } else {
                            authentication.signOut()
                        }
                    } label: {
                        Image(systemName: authentication.isGuest ? "person.crop.circle" : "rectangle.portrait.and.arrow.right")
                    }
                    .accessibilityLabel(authentication.isGuest ? "Iniciar sessão" : "Terminar sessão")
                }
            }
            .sheet(isPresented: $showingSetEntry) {
                SetEntryView { exercise, repetitions, weightKg in
                    store.recordSet(exercise: exercise, repetitions: repetitions, weightKg: weightKg)
                }
            }
            .confirmationDialog("Terminar este treino?", isPresented: $showingFinishConfirmation, titleVisibility: .visible) {
                Button("Terminar", role: .destructive) { _ = store.completeWorkout() }
                Button("Continuar", role: .cancel) { }
            }
        }
    }
}

private struct SetEntryView: View {
    @EnvironmentObject private var store: WorkoutStore
    @Environment(\.dismiss) private var dismiss
    @State private var machinesOnly = false
    @State private var selectedExerciseID = Exercise.catalog[0].id
    @State private var repetitions = "10"
    @State private var weight = "0"

    let onSave: (Exercise, Int, Double) -> Bool
    private let columns = [GridItem(.flexible()), GridItem(.flexible())]

    private var options: [Exercise] {
        Exercise.catalog.filter { !machinesOnly || $0.isMachine }
    }

    private var selectedExercise: Exercise {
        options.first(where: { $0.id == selectedExerciseID }) ?? options[0]
    }

    private var canSave: Bool {
        guard let reps = Int(repetitions), reps > 0,
              let weightKg = Double(weight.replacingOccurrences(of: ",", with: ".")),
              weightKg.isFinite, weightKg >= 0 else { return false }
        return !store.isReadOnly
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Picker("Exercícios", selection: $machinesOnly) {
                        Text("Todos").tag(false)
                        Text("Máquinas").tag(true)
                    }
                    .pickerStyle(.segmented)
                    LazyVGrid(columns: columns, spacing: 12) {
                        ForEach(options) { exercise in
                            let selected = exercise.id == selectedExerciseID
                            Button { selectedExerciseID = exercise.id } label: {
                                VStack(alignment: .leading, spacing: 8) {
                                    ExerciseArtwork(exercise: exercise)
                                        .frame(height: 104)
                                    Text(exercise.name)
                                        .font(.subheadline.weight(.semibold))
                                        .foregroundStyle(.primary)
                                        .frame(maxWidth: .infinity, alignment: .leading)
                                    Text(exercise.primaryMuscle.title)
                                        .font(.caption)
                                        .foregroundStyle(.secondary)
                                }
                                .padding(8)
                                .background(Color(uiColor: .secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 14))
                                .overlay(RoundedRectangle(cornerRadius: 14).stroke(selected ? Color.accentColor : Color.clear, lineWidth: 2))
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("\(exercise.name), \(exercise.primaryMuscle.title)\(selected ? ", selecionado" : "")")
                        }
                    }
                    VStack(alignment: .leading, spacing: 12) {
                        Text("\(selectedExercise.name) · registar série")
                            .font(.headline)
                        HStack(spacing: 12) {
                            TextField("Repetições", text: $repetitions)
                                .keyboardType(.numberPad)
                                .textFieldStyle(.roundedBorder)
                            TextField("Carga (kg)", text: $weight)
                                .keyboardType(.decimalPad)
                                .textFieldStyle(.roundedBorder)
                        }
                        Button(action: save) {
                            Label("Guardar série", systemImage: "plus.circle.fill")
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.borderedProminent)
                        .disabled(!canSave)
                    }
                    .padding(.top, 8)
                }
                .padding()
            }
            .navigationTitle("Escolher exercício")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button("Fechar") { dismiss() }
                }
            }
            .onChange(of: machinesOnly) { _ in
                if !options.contains(where: { $0.id == selectedExerciseID }), let first = options.first {
                    selectedExerciseID = first.id
                }
            }
        }
    }

    private func save() {
        guard let reps = Int(repetitions), reps > 0,
              let weightKg = Double(weight.replacingOccurrences(of: ",", with: ".")),
              weightKg.isFinite, weightKg >= 0 else { return }
        if onSave(selectedExercise, reps, weightKg) { dismiss() }
    }
}

private struct WorkoutHistoryView: View {
    @EnvironmentObject private var store: WorkoutStore

    var body: some View {
        NavigationStack {
            Group {
                if store.history.isEmpty {
                    ContentPlaceholder(title: "Ainda não há treinos", subtitle: "Os treinos concluídos aparecem aqui.", symbol: "clock.arrow.circlepath")
                } else {
                    List {
                        ForEach(store.history) { workout in
                            Section((workout.completedAt ?? workout.startedAt).formatted(date: .long, time: .shortened)) {
                                ForEach(workout.sets) { set in
                                    HStack {
                                        VStack(alignment: .leading, spacing: 3) {
                                            Text(set.exercise.name)
                                                .font(.body.weight(.medium))
                                            Text("\(set.repetitions) reps · \(set.weightKg.formatted(.number.precision(.fractionLength(0...2)))) kg")
                                                .font(.subheadline)
                                                .foregroundStyle(.secondary)
                                        }
                                        Spacer()
                                        Image(systemName: "dumbbell.fill")
                                            .foregroundStyle(.secondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            .navigationTitle("Histórico")
        }
    }
}

private struct MuscleRankingView: View {
    @EnvironmentObject private var store: WorkoutStore

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Text("Pontos = 2 × carga máxima (kg) + 10 × log₂(1 + repetições ÷ 10), arredondado para baixo.")
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                }
                ForEach(calculateMuscleProgress(from: store.history)) { progress in
                    HStack {
                        VStack(alignment: .leading, spacing: 3) {
                            Text(progress.muscle.title)
                                .font(.body.weight(.medium))
                            Text(progress.rank)
                                .font(.subheadline)
                                .foregroundStyle(.secondary)
                        }
                        Spacer()
                        Text("\(progress.points)")
                            .font(.title3.bold().monospacedDigit())
                    }
                    .accessibilityElement(children: .combine)
                }
            }
            .navigationTitle("Ranks")
        }
    }
}

private struct ContentPlaceholder: View {
    let title: String
    let subtitle: String
    let symbol: String

    var body: some View {
        VStack(spacing: 12) {
            Image(systemName: symbol)
                .font(.system(size: 42))
                .foregroundStyle(.secondary)
            Text(title).font(.headline)
            Text(subtitle)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
        }
        .padding(32)
    }
}

private struct ExerciseArtwork: View {
    let exercise: Exercise

    var body: some View {
        Group {
            if let path = Bundle.main.path(forResource: exercise.imageName, ofType: "jpg", inDirectory: "ExerciseArt"),
               let image = UIImage(contentsOfFile: path) {
                Image(uiImage: image)
                    .resizable()
                    .scaledToFit()
            } else {
                Image(systemName: "dumbbell.fill")
                    .resizable()
                    .scaledToFit()
                    .padding(24)
                    .foregroundStyle(.secondary)
            }
        }
        .frame(maxWidth: .infinity)
        .background(Color(uiColor: .secondarySystemBackground), in: RoundedRectangle(cornerRadius: 12))
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .accessibilityHidden(true)
    }
}
