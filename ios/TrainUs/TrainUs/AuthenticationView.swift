import FirebaseAuth
import FirebaseCore
import SwiftUI

@MainActor
final class FirebaseAuthenticationStore: ObservableObject {
    @Published private(set) var userID: String?
    @Published private(set) var isChecking = true
    @Published private(set) var isGuest = false
    @Published private(set) var isConfigured = false
    @Published private(set) var isWorking = false
    @Published var errorMessage: String?

    private var hasStarted = false
    private var authListener: AuthStateDidChangeListenerHandle?

    func start() {
        guard !hasStarted else { return }
        hasStarted = true

        guard FirebaseApp.app() != nil else {
            isChecking = false
            return
        }
        isConfigured = true
        authListener = Auth.auth().addStateDidChangeListener { [weak self] _, user in
            Task { @MainActor in
                self?.userID = user?.uid
                self?.isGuest = false
                self?.isChecking = false
            }
        }
    }

    func authenticate(email: String, password: String, createAccount: Bool) {
        guard isConfigured, !isWorking else { return }
        let email = email.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !email.isEmpty, !password.isEmpty else {
            errorMessage = "Introduz o email e a palavra-passe."
            return
        }
        guard !createAccount || password.count >= 6 else {
            errorMessage = "A palavra-passe deve ter pelo menos 6 caracteres."
            return
        }

        isWorking = true
        errorMessage = nil
        let completion: (AuthDataResult?, Error?) -> Void = { [weak self] _, error in
            Task { @MainActor in
                guard let self else { return }
                self.isWorking = false
                if error != nil {
                    self.errorMessage = createAccount
                        ? "Não foi possível criar a conta. Verifica os dados e a ligação."
                        : "Não foi possível iniciar sessão. Verifica os dados e a ligação."
                }
            }
        }

        if createAccount {
            Auth.auth().createUser(withEmail: email, password: password, completion: completion)
        } else {
            Auth.auth().signIn(withEmail: email, password: password, completion: completion)
        }
    }

    func continueAsGuest() {
        guard userID == nil else { return }
        errorMessage = nil
        isGuest = true
    }

    func showSignIn() {
        isGuest = false
    }

    func signOut() {
        do {
            try Auth.auth().signOut()
        } catch {
            errorMessage = "Não foi possível terminar sessão. Tenta novamente."
        }
    }

    func clearError() {
        errorMessage = nil
    }
}

struct AppRootView: View {
    @EnvironmentObject private var authentication: FirebaseAuthenticationStore

    var body: some View {
        Group {
            if authentication.isChecking {
                ProgressView("A carregar TrainUs…")
            } else if let userID = authentication.userID {
                AuthenticatedContentView(userID: userID)
                    .id(userID)
            } else if authentication.isGuest {
                AuthenticatedContentView(userID: nil)
                    .id("guest")
            } else {
                SignInView()
            }
        }
        .task { authentication.start() }
        .alert("Autenticação", isPresented: Binding(
            get: { authentication.errorMessage != nil },
            set: { if !$0 { authentication.clearError() } }
        )) {
            Button("OK", role: .cancel) { authentication.clearError() }
        } message: {
            Text(authentication.errorMessage ?? "")
        }
    }
}

private struct AuthenticatedContentView: View {
    @EnvironmentObject private var authentication: FirebaseAuthenticationStore
    @StateObject private var workouts: WorkoutStore

    init(userID: String?) {
        _workouts = StateObject(wrappedValue: WorkoutStore(userID: userID))
    }

    var body: some View {
        ContentView()
            .environmentObject(workouts)
            .environmentObject(authentication)
    }
}

private struct SignInView: View {
    @EnvironmentObject private var authentication: FirebaseAuthenticationStore
    @State private var email = ""
    @State private var password = ""
    @State private var createAccount = false

    private var canSubmit: Bool {
        authentication.isConfigured && !authentication.isWorking &&
            !email.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
            !password.isEmpty && (!createAccount || password.count >= 6)
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Text("TrainUs")
                        .font(.largeTitle.bold())
                    if !authentication.isConfigured {
                        Label(
                            "Para ativar o login, adiciona o GoogleService-Info.plist da app iOS.",
                            systemImage: "info.circle"
                        )
                        .font(.footnote)
                        .foregroundStyle(.secondary)
                    }
                }

                Section("Conta") {
                    TextField("Email", text: $email)
                        .textContentType(.emailAddress)
                        .keyboardType(.emailAddress)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    SecureField("Palavra-passe", text: $password)
                        .textContentType(createAccount ? .newPassword : .password)
                }

                Section {
                    Button {
                        authentication.authenticate(
                            email: email,
                            password: password,
                            createAccount: createAccount
                        )
                    } label: {
                        if authentication.isWorking {
                            ProgressView().frame(maxWidth: .infinity)
                        } else {
                            Text(createAccount ? "Criar conta" : "Iniciar sessão")
                                .frame(maxWidth: .infinity)
                        }
                    }
                    .buttonStyle(.borderedProminent)
                    .disabled(!canSubmit)

                    Button(createAccount ? "Já tenho conta" : "Criar conta") {
                        createAccount.toggle()
                        authentication.clearError()
                    }
                    .disabled(authentication.isWorking)

                    Button("Continuar sem conta") {
                        authentication.continueAsGuest()
                    }
                    .disabled(authentication.isWorking)
                }
            }
            .navigationTitle("Iniciar sessão")
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}
