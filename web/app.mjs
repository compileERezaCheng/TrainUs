import {
  CATALOG, EXERCISE_FILTERS, MUSCLES, PULLEY_RATIOS, RANKS, calculateRankings, editedPulley, findExercises, formatWeight, lastPulley, lastSets,
  needsPulley, parseRepetitions, parseWeight, setsWithOtherPulley, stackWeight, tryPersist, workoutStorageKey,
} from "./model.mjs";
import {
  BODY_FIGURES, MAX_WORKOUT_SETS, accountStore, deleteWorkspace, editSteps, guestWorkoutsForAccount, localOnlyData, localOnlyWorkouts, mergeHistory, parseWorkspace, validNickname, withPendingEdit, workoutCanSync,
  workoutsForRanks,
} from "./account-store.mjs";
import { loadBodyRegions, muscleName, renderBodyFigure } from "./body-map.mjs";
import { socialRoute, socialUi } from "./social-ui.mjs";
import { ICONS } from "./icons.mjs";
import { countdown, exchangeSession, mfaMessage, mfaRequest, MIN_PASSWORD, revokeSession, sessionActive, sessionOf, signInFailed, signInSucceeded, signInWait } from "./login.mjs";
import { authEmulatorUrl, firebaseConfig, mfaUrl } from "./firebase-config.mjs";

const view = document.getElementById("view");
const status = document.getElementById("status");
const shell = document.getElementById("app-shell");
const syncLabel = document.getElementById("sync-label");
const authView = document.getElementById("auth-view");
const authTitle = document.getElementById("auth-title");
const authForm = document.getElementById("auth-form");
const authEmail = document.getElementById("auth-email");
const authPassword = document.getElementById("auth-password");
const authNickname = document.getElementById("auth-nick");
const authBodyFigure = authForm.elements.bodyFigure;
const authRegisterFields = document.getElementById("auth-register-fields");
const authCredentials = document.getElementById("auth-credentials");
const authPasswordToggle = document.getElementById("auth-password-toggle");
const authPasswordField = document.getElementById("auth-password-field");
const authCodeFields = document.getElementById("auth-code-fields");
const authCode = document.getElementById("auth-code");
const authRememberField = document.getElementById("auth-remember-field");
const authRemember = document.getElementById("auth-remember");
const authGoogle = document.getElementById("auth-google");
const authForgot = document.getElementById("auth-forgot");
const authSignOut = document.getElementById("auth-sign-out");
const authOther = document.getElementById("auth-mode");
const authRetry = document.getElementById("auth-retry");
const authSubmit = document.getElementById("auth-submit");
const authError = document.getElementById("auth-error");
const authConfigNote = document.getElementById("auth-config-note");
const signOutDialog = document.getElementById("sign-out-dialog");
const signOutMessage = document.getElementById("sign-out-message");
const firebaseConfigured = Boolean(firebaseConfig?.apiKey && firebaseConfig?.authDomain && firebaseConfig?.projectId && firebaseConfig?.appId);
// The last session confirmed in this browser. It lets the app open offline.
const VERIFIED_KEY = "trainus.session.v1";
// The last code request, so reloading the page to read the email does not send another code.
const CODE_KEY = "trainus.code.v1";
const AUTH_TITLES = {
  "sign-in": "Iniciar sessão", register: "Criar conta", reset: "Recuperar palavra-passe",
  check: "Iniciar sessão", code: "Código de acesso", profile: "Completar perfil",
};
const CREDENTIAL_ERRORS = ["auth/invalid-credential", "auth/wrong-password", "auth/user-not-found", "auth/user-disabled"];
const emptyState = () => ({
  version: 1, active: null, history: [], bodySide: "FRONT",
  bodyFigure: "MALE", bodyFigurePending: false, selectedMuscle: "CHEST", selectedWorkoutId: null,
});
let storage = null;
let storageIssue = false;
let state = emptyState();
let currentUid = null;
let currentUser = null;
let auth = null;
let authSdk = null;
let unsubscribeAuth = null;
let firestore = null;
let firestoreSdk = null;
let cloudSync = null;
let social = null;
let guestWorkspace = null;
let savedAccountWorkspace = false;
let authReady = !firebaseConfigured;
let authUnavailable = false;
let authBusyAction = null;
let authMode = "sign-in";
let authNote = "";
let authCheckFailed = false;
let authTimer;
// Signed in, but the session is not confirmed or the profile is missing. currentUser is only set after that.
let pendingUser = null;
let pendingSignup = null;
let codeStep = null;
let sessionCheck = 0;
let observedSession = null;
let signOutReason = "";
let signOutConfirmed = false;
// The local-only data that the sign-out message was about.
let signOutData;
let bodyRegions = null;
let bodyRegionsIssue = false;
let noticeTimer;
// askPulley is true while asking for the ratio, then the chosen ratio while asking about the sets already logged.
const ui = { pickerOpen: false, pickerFilter: "ALL", pickerSearch: "", rankGuideOpen: false, draft: null, editSetId: null, pulleys: {}, askPulley: false };
let historyEdit = null;

try {
  storage = window.localStorage;
} catch {
  storage = null;
  storageIssue = true;
}

function readItem(key) {
  try { return storage?.getItem(key) ?? null; } catch { return null; }
}

function writeItem(key, value) {
  try {
    if (value === null) storage?.removeItem(key);
    else storage?.setItem(key, value);
  } catch {
    // Without storage the session is checked again on the next start.
  }
}

// An edit that takes several writes waits here until the account has all of it. It has its own key so that
// another tab saving its workspace cannot remove it.
const editKey = (uid) => workoutStorageKey(uid) + ".edit";

function pendingEdit(uid = currentUid) {
  try {
    const { workout, sets } = JSON.parse(readItem(editKey(uid)));
    return workoutCanSync(workout) && workoutCanSync({ ...workout, sets }) ? { workout, sets } : null;
  } catch {
    return null;
  }
}

function loadWorkspace(uid) {
  state = emptyState();
  storageIssue = !storage;
  savedAccountWorkspace = false;
  if (!storage || !uid) return;
  try {
    const raw = storage.getItem(workoutStorageKey(uid));
    if (raw === null) return;
    state = parseWorkspace(raw);
    savedAccountWorkspace = true;
  } catch {
    storageIssue = true;
  }
}

try {
  const raw = storage?.getItem(workoutStorageKey(null));
  if (raw) guestWorkspace = parseWorkspace(raw);
} catch {
  // Keep the legacy key intact if the browser data cannot be read.
}

function escapeHtml(value) {
  return String(value ?? "").replace(/[&<>"']/g, (char) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;",
  })[char]);
}

function svgIcon(name, className = "icon") {
  const item = ICONS[name];
  if (!item) return "";
  return '<svg class="' + escapeHtml(className) + '" viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path fill-rule="' +
    escapeHtml(item.fillRule) + '" d="' + escapeHtml(item.path) + '"></path></svg>';
}

function route() {
  const value = location.hash.slice(1).toLowerCase();
  const socialPage = socialRoute(location.hash)?.page;
  return socialPage === "grupo" ? "grupos" : socialPage ||
    (["treino", "historico", "corpo", "definicoes"].includes(value) ? value : "grupos");
}

function showNotice(message, kind = "error") {
  clearTimeout(noticeTimer);
  status.textContent = message;
  status.dataset.kind = kind;
  status.hidden = false;
  if (kind === "success") noticeTimer = setTimeout(() => { status.hidden = true; }, 3200);
}

function persistWorkspace(nextState) {
  if (!storage || storageIssue || !currentUid) return null;
  const key = workoutStorageKey(currentUid);
  try {
    const raw = storage.getItem(key);
    if (raw) {
      const saved = parseWorkspace(raw);
      nextState = {
        ...nextState,
        active: nextState.active === state.active ? saved.active : nextState.active,
        history: mergeHistory(saved.history, nextState.history),
      };
    }
    return tryPersist(storage, key, nextState) ? nextState : null;
  } catch {
    return null;
  }
}

// A draft or open picker belongs to one workout and exercise; drop them when those change elsewhere.
function activeAdopted(previous) {
  if (previous?.id === state.active?.id && previous?.exerciseId === state.active?.exerciseId) return false;
  if (previous?.id !== state.active?.id) ui.pulleys = {};
  ui.draft = null;
  ui.editSetId = null;
  ui.askPulley = false;
  ui.pickerOpen = false;
  return true;
}

// Returns true when another tab changed the active workout since this one last read it.
function adoptOtherTab() {
  let saved;
  try {
    const raw = storage.getItem(workoutStorageKey(currentUid));
    if (!raw) return false;
    saved = parseWorkspace(raw);
  } catch {
    return false;
  }
  if (JSON.stringify(saved.active) === JSON.stringify(state.active)) return false;
  const previous = state.active;
  state = { ...state, active: saved.active, history: mergeHistory(state.history, saved.history) };
  activeAdopted(previous);
  return true;
}

function save(nextState) {
  if (!currentUid || auth?.currentUser?.uid !== currentUid) return false;
  if (storageIssue || !storage) {
    showNotice("Não foi possível ler os dados guardados. A gravação está bloqueada para proteger os dados existentes.");
    return false;
  }
  if (nextState.active !== state.active && adoptOtherTab()) {
    render();
    showNotice("Este treino mudou noutro separador. Revê as séries e repete a ação.");
    return false;
  }
  const saved = persistWorkspace(nextState);
  if (!saved) {
    showNotice("Não foi possível guardar. Os dados anteriores foram preservados.");
    return false;
  }
  const previous = state.active;
  const unrelated = nextState.active === previous;
  state = saved;
  status.hidden = true;
  // This save did not touch the workout, so a different one came from another tab.
  if (unrelated && activeAdopted(previous)) render();
  void uploadPending();
  return true;
}

function focusById(id) {
  if (!id) return;
  const target = Array.from(document.querySelectorAll("[data-focus-id]"))
    .find((element) => element.dataset.focusId === id);
  target?.focus({ preventScroll: true });
}

function update(nextState, message, focusId) {
  if (!save(nextState)) return false;
  render();
  focusById(focusId);
  if (message) showNotice(message, "success");
  return true;
}

function exerciseById(id) {
  return CATALOG.find((exercise) => exercise.id === id) || CATALOG[0];
}

function dateLabel(value) {
  if (!value) return "Data indisponível";
  const date = new Date(value);
  if (!Number.isFinite(date.getTime())) return "Data indisponível";
  return new Intl.DateTimeFormat("pt-PT", { dateStyle: "medium" }).format(date);
}

function timeLabel(value) {
  const date = new Date(value);
  return Number.isFinite(date.getTime())
    ? new Intl.DateTimeFormat("pt-PT", { hour: "2-digit", minute: "2-digit" }).format(date)
    : "";
}

function pageHeading(title, description, actions = "") {
  return '<header class="page-heading"><div class="page-heading-copy">' +
    '<h1 id="page-title">' + escapeHtml(title) + '</h1>' +
    (description ? '<p>' + escapeHtml(description) + '</p>' : '') + '</div>' + actions + '</header>';
}

function updateNavigation() {
  const current = route();
  document.body.dataset.view = current;
  document.querySelectorAll("[data-route]").forEach((link) => {
    const selected = link.dataset.route === current;
    if (selected) link.setAttribute("aria-current", "page");
    else link.removeAttribute("aria-current");
  });
  document.querySelectorAll("[data-icon]").forEach((element) => {
    element.innerHTML = svgIcon(element.dataset.icon, "");
  });
}

function updateAuthControls() {
  const busy = authBusyAction !== null;
  const available = firebaseConfigured && authReady && !authUnavailable;
  const show = (element, visible) => { element.hidden = !visible; };
  const showFields = (fields, visible) => {
    show(fields, visible);
    fields.disabled = !visible || busy;
  };
  const signingIn = authMode === "sign-in";
  const registering = authMode === "register";
  const entering = signingIn || registering;
  const wait = currentUser ? 0 : authMode === "code" ? codeStep.resendAt - Date.now()
    : signingIn ? signInWait(storage, authEmail.value) : 0;
  clearTimeout(authTimer);
  if (wait > 0) authTimer = setTimeout(updateAuthControls, wait % 1000 || 1000);
  show(authView, !currentUser);
  show(shell, currentUser);
  shell.inert = !currentUser;
  authTitle.textContent = AUTH_TITLES[authMode];
  const note = !firebaseConfigured ? "O início de sessão ainda não está configurado."
    : authUnavailable ? "Não foi possível ligar ao TrainUs. Verifica a ligação e tenta novamente."
    : !authReady ? "A carregar sessão…" : authNote;
  show(authConfigNote, note);
  if (authConfigNote.textContent !== note) authConfigNote.textContent = note;
  show(authRetry, authUnavailable || authCheckFailed);
  show(authForm, available && authMode !== "check");
  showFields(authCredentials, entering || authMode === "reset");
  show(authPasswordField, entering);
  authPassword.disabled = !entering;
  authPassword.autocomplete = registering ? "new-password" : "current-password";
  authPassword.minLength = registering ? MIN_PASSWORD : 0;
  authPassword.placeholder = registering ? "Pelo menos " + MIN_PASSWORD + " caracteres" : "";
  showFields(authRegisterFields, registering || authMode === "profile");
  showFields(authCodeFields, authMode === "code");
  show(authRememberField, entering);
  authRemember.disabled = busy;
  show(authGoogle, entering);
  authGoogle.disabled = busy;
  authGoogle.querySelector("span").textContent = authBusyAction === "google" ? "A abrir o Google…" : "Continuar com o Google";
  show(authForgot, signingIn);
  authForgot.disabled = busy;
  show(authSignOut, pendingUser);
  authSignOut.disabled = busy;
  show(authOther, authMode !== "profile");
  authOther.disabled = busy || (authMode === "code" && wait > 0);
  authOther.textContent = signingIn ? "Criar conta" : registering ? "Já tenho conta" : authMode === "reset" ? "Voltar"
    : authBusyAction === "send" ? "A enviar…" : wait > 0 ? "Novo código em " + countdown(wait) : "Pedir novo código";
  authSubmit.disabled = busy || (signingIn && wait > 0) || (authMode === "code" && !codeStep.usable);
  authSubmit.textContent = authBusyAction === "sign-in" ? "A iniciar sessão…" : authBusyAction === "register" ? "A criar conta…"
    : authBusyAction === "reset" ? "A enviar…" : authBusyAction === "code" ? "A confirmar…"
    : signingIn ? (wait > 0 ? "Espera " + countdown(wait) : "Iniciar sessão") : registering ? "Criar conta"
    : authMode === "reset" ? "Enviar e-mail" : authMode === "code" ? "Confirmar" : "Concluir";
  updateSyncLabel();
}

function showPassword(visible) {
  authPassword.type = visible ? "text" : "password";
  authPasswordToggle.innerHTML = svgIcon(visible ? "visibility_off" : "visibility");
  const label = visible ? "Ocultar palavra-passe" : "Mostrar palavra-passe";
  authPasswordToggle.setAttribute("aria-label", label);
  authPasswordToggle.title = label;
}

function setAuthMode(mode, note = "") {
  authMode = mode;
  authNote = note;
  authCheckFailed = false;
  authPassword.value = "";
  showPassword(false);
  authCode.value = "";
  showAuthError("");
  render();
}

function updateSyncLabel() {
  const sync = cloudSync;
  const label = storageIssue ? "Armazenamento local indisponível"
    : !sync || sync.readError || sync.writeError || !sync.historyReady || !sync.figureReady
    ? "Dados guardados neste navegador"
    : sync.saving || state.history.some((workout) => !sync.workoutIds.has(workout.id) &&
      !sync.invalidWorkoutIds.has(workout.id) && workoutCanSync(workout)) || state.bodyFigurePending
      ? "A sincronizar…"
      : sync.invalidWorkoutIds.size || state.history.some((workout) => !sync.workoutIds.has(workout.id))
        ? "Parte do histórico não foi sincronizada."
        : "Histórico sincronizado";
  const settingsLabel = document.getElementById("settings-sync-label");
  for (const element of [syncLabel, settingsLabel]) {
    if (element && element.textContent !== label) element.textContent = label;
  }
  const retry = document.getElementById("settings-sync-retry");
  if (retry) retry.hidden = !(sync?.readError || sync?.writeError);
  // Workouts can be saved or added while the dialog is open.
  if (signOutDialog.open) updateSignOutMessage();
}

function receiveCloudState(nextState, visibleRoutes = []) {
  const focus = document.activeElement?.dataset.focusId;
  const previous = state.active;
  state = persistWorkspace(nextState) ?? nextState;
  const current = route();
  const busy = current === "historico" ? historyEdit : current === "treino" && (state.active || ui.pickerOpen);
  if (activeAdopted(previous) || (visibleRoutes.includes(current) && !busy)) {
    render();
    focusById(focus);
  } else if (current === "treino") {
    // Leaves the open form alone, except for a ratio that came from the history.
    const summary = view.querySelector("#pulley-summary");
    const pulley = summary && !editedSet() && currentPulley();
    if (pulley) {
      summary.dataset.pulley = pulley;
      summary.textContent = pulleySummary(pulley, view.querySelector("#set-weight").value);
    }
  }
  updateSyncLabel();
}

function stopSync() {
  if (!cloudSync) return;
  const previous = cloudSync;
  cloudSync = null;
  for (const stop of previous.stops) stop();
}

function connectSync() {
  stopSync();
  if (!currentUid || !firestore) return;
  const sync = {
    uid: currentUid, store: accountStore(firestore, firestoreSdk, currentUid), stops: [],
    workoutIds: new Set(), invalidWorkoutIds: new Set(), historyReady: false, figureReady: false, receivedFigure: false,
    initializeFigure: savedAccountWorkspace, readError: false, writeError: false, saving: false,
  };
  cloudSync = sync;
  function failed(error) {
    if (sync !== cloudSync) return;
    sync.readError = true;
    updateSyncLabel();
    recheckSession(error);
  }
  sync.stops.push(sync.store.watchHistory((history, online, invalidIds) => {
    if (sync !== cloudSync) return;
    sync.historyReady = online;
    if (history) {
      sync.workoutIds = new Set(history.map((workout) => workout.id));
      sync.invalidWorkoutIds = new Set(invalidIds);
      const merged = mergeHistory(state.history, withPendingEdit(history, pendingEdit()));
      if (JSON.stringify(merged) !== JSON.stringify(state.history)) {
        receiveCloudState({ ...state, history: merged }, ["treino", "historico", "corpo", "definicoes"]);
      }
    }
    void uploadPending();
  }, failed));
  sync.stops.push(sync.store.watchBodyFigure((figure, online) => {
    if (sync !== cloudSync) return;
    sync.figureReady = online;
    if (online && BODY_FIGURES.includes(figure)) {
      sync.receivedFigure = true;
      if (!state.bodyFigurePending && state.bodyFigure !== figure) {
        receiveCloudState({ ...state, bodyFigure: figure }, ["corpo", "definicoes"]);
      }
    }
    void uploadPending();
  }, failed));
}

async function publishRanks(sync) {
  const history = workoutsForRanks(state.history, pendingEdit());
  if (!sync.historyReady || !sync.figureReady || !history.length) return;
  const ranks = Object.fromEntries(Object.entries(calculateRankings(history))
    .filter(([, total]) => total.rank.id !== "NONE").map(([muscle, total]) => [muscle, total.rank.id]));
  const published = JSON.stringify([state.bodyFigure, ranks]);
  if (sync.published === published) return;
  sync.published = published;
  try {
    if (!await sync.store.publishBody(state.bodyFigure, ranks)) sync.published = null;
  } catch (error) {
    sync.published = null;
    if (sync !== cloudSync) return;
    sync.writeError = true;
    updateSyncLabel();
    recheckSession(error);
  }
}

async function uploadPending() {
  const sync = cloudSync;
  if (!sync || sync.saving || sync.readError || sync.writeError || auth?.currentUser?.uid !== sync.uid) {
    updateSyncLabel();
    return;
  }
  const history = sync.historyReady
    ? state.history.filter((workout) => !sync.workoutIds.has(workout.id) &&
      !sync.invalidWorkoutIds.has(workout.id) && workoutCanSync(workout)).slice(0, 100) : [];
  const figure = state.bodyFigure;
  const nickname = sync.historyReady ? state.pendingProfileNick : null;
  const saveFigure = sync.figureReady && !state.pendingProfileNick &&
    (state.bodyFigurePending || (sync.initializeFigure && !sync.receivedFigure));
  const initializeFigure = !state.bodyFigurePending;
  const edit = sync.historyReady ? pendingEdit() : null;
  if (!history.length && !saveFigure && !nickname && !edit) {
    void publishRanks(sync);
    updateSyncLabel();
    return;
  }

  sync.saving = true;
  updateSyncLabel();
  const [workoutsResult, figureResult, profileResult, editResult] = await Promise.allSettled([
    history.length ? sync.store.saveMissingWorkouts(history) : null,
    saveFigure ? sync.store.saveBodyFigure(figure, initializeFigure) : null,
    nickname ? Promise.all([
      sync.store.ensureProfile(nickname),
      authSdk.updateProfile(currentUser, { displayName: nickname }),
    ]) : null,
    edit ? sync.store.updateWorkoutSets(edit.workout, edit.sets) : null,
  ]);
  if (sync !== cloudSync) return;
  if (edit && editResult.status === "fulfilled") {
    writeItem(editKey(sync.uid), null);
    if (!editResult.value) {
      showNotice("Um treino que editaste mudou noutro dispositivo. Ficou a versão desse dispositivo.");
      connectSync();
      return;
    }
  }

  let nextState = state;
  if (workoutsResult.value) {
    const saved = workoutsResult.value.filter(Boolean);
    for (const workout of saved) sync.workoutIds.add(workout.id);
    for (const { id } of history) if (!sync.workoutIds.has(id)) sync.invalidWorkoutIds.add(id);
    const merged = mergeHistory(nextState.history, saved);
    if (JSON.stringify(merged) !== JSON.stringify(nextState.history)) nextState = { ...nextState, history: merged };
  }
  if (saveFigure && figureResult.status === "fulfilled") {
    sync.receivedFigure = true;
    if (!initializeFigure && nextState.bodyFigure === figure) nextState = { ...nextState, bodyFigurePending: false };
  }
  if (nickname && profileResult.status === "fulfilled") {
    nextState = { ...nextState, pendingProfileNick: null };
  }
  sync.saving = false;
  const rejected = [workoutsResult, figureResult, profileResult, editResult].filter((result) => result.status === "rejected");
  sync.writeError = rejected.length > 0;
  if (nextState !== state) receiveCloudState(nextState, ["treino", "historico", "corpo", "definicoes"]);
  if (sync.writeError) {
    updateSyncLabel();
    for (const { reason } of rejected) recheckSession(reason);
  } else void uploadPending();
}

function showAuthError(message) {
  authError.textContent = message;
  authError.hidden = !message;
}

function authFailureMessage(error, action) {
  switch (error?.code) {
    case "auth/invalid-email": return "Introduz um endereço de e-mail válido.";
    case "auth/network-request-failed": return "Não foi possível ligar. Verifica a tua ligação e tenta novamente.";
    case "auth/too-many-requests": return "Demasiadas tentativas. Espera alguns minutos e tenta novamente.";
    case "auth/weak-password":
    case "auth/password-does-not-meet-requirements": return "Escolhe uma palavra-passe com pelo menos " + MIN_PASSWORD + " caracteres.";
    case "auth/popup-blocked": return "O navegador bloqueou a janela do Google. Permite janelas pop-up neste site e tenta novamente.";
    case "auth/popup-closed-by-user":
    case "auth/cancelled-popup-request":
    case "auth/user-cancelled": return "A janela do Google foi fechada antes de terminares.";
    case "auth/account-exists-with-different-credential": return "Esta conta usa palavra-passe. Entra com o e-mail e a palavra-passe.";
  }
  // The same text for an email that already has an account and for any other failure.
  if (action === "register") return "Não foi possível criar a conta. Se já tens uma, inicia sessão ou recupera a palavra-passe.";
  if (CREDENTIAL_ERRORS.includes(error?.code)) return "Verifica o e-mail e a palavra-passe e tenta novamente.";
  return "Não foi possível autenticar a conta.";
}

function resetWorkoutUi() {
  historyEdit = null;
  ui.pickerOpen = false;
  ui.rankGuideOpen = false;
  ui.draft = null;
  ui.editSetId = null;
  ui.pulleys = {};
  ui.askPulley = false;
  status.hidden = true;
}

function unsyncedWorkouts(uid) {
  return localOnlyWorkouts(state, cloudSync?.workoutIds, pendingEdit(uid)?.workout.id);
}

function loadAccountState(uid) {
  loadWorkspace(uid);
  if (!pendingSignup) return;
  state = { ...state, bodyFigure: pendingSignup.figure, bodyFigurePending: true, pendingProfileNick: pendingSignup.nick };
  if (!storageIssue && storage) tryPersist(storage, workoutStorageKey(uid), state);
}

function openAccount(user) {
  writeItem(VERIFIED_KEY, sessionOf(user).key);
  writeItem(CODE_KEY, null);
  loadAccountState(user.uid);
  pendingSignup = null;
  pendingUser = null;
  currentUser = user;
  currentUid = user.uid;
  resetWorkoutUi();
  connectSync();
  render();
  if (storageIssue) showNotice("Os dados locais não puderam ser lidos. O histórico da conta será carregado quando a ligação estiver disponível.");
}

function closeAccount(keepData = false) {
  sessionCheck += 1;
  const uid = currentUid ?? pendingUser?.uid;
  if (uid && !currentUid) loadWorkspace(uid);
  // A session can also end without the user asking. Data that only exists here is kept in that case.
  if (uid && !keepData && storage && !deleteWorkspace(storage, workoutStorageKey(uid), editKey(uid), cloudSync?.workoutIds,
    signOutConfirmed ? signOutData : undefined) && signOutConfirmed) {
    signOutReason = "Os dados mudaram noutro separador, por isso não foram apagados. Volta a vê-los quando iniciares sessão.";
  }
  writeItem(VERIFIED_KEY, null);
  writeItem(CODE_KEY, null);
  signOutConfirmed = false;
  signOutDialog.close();
  stopSync();
  social?.dispose();
  social = null;
  currentUser = null;
  currentUid = null;
  pendingUser = null;
  loadWorkspace(null);
  resetWorkoutUi();
  location.hash = "#grupos";
}

function handleAuthStateChange(user) {
  const previous = currentUser || pendingUser;
  const session = user && sessionOf(user);
  // Token refreshes keep the same session, while a custom sign-in changes it without changing UID.
  if (user && previous && observedSession === session.key) return;
  observedSession = session?.key;
  authReady = true;
  authUnavailable = false;
  authBusyAction = null;
  if (previous) closeAccount(previous.uid === user?.uid);
  authForm.reset();
  if (!user) {
    pendingSignup = null;
    setAuthMode("sign-in");
    showAuthError(signOutReason);
    signOutReason = "";
    if (previous) authEmail.focus();
    return;
  }
  pendingUser = user;
  // Stored now, so the nick and figure survive a reload before the code is confirmed.
  if (pendingSignup) loadAccountState(user.uid);
  if (session.id && readItem(VERIFIED_KEY) === session.key) openAccount(user);
  void checkSession(user);
}

async function checkSession(user) {
  const check = ++sessionCheck;
  const opened = currentUser === user;
  if (!opened) setAuthMode("check", "A confirmar a sessão…");
  try {
    const { id, provider } = sessionOf(user);
    if (provider === "password" || provider === "google.com") return await sendCode(user, check);
    if (!id) return await endSession(mfaMessage({ error: "invalid-token" }));
    const active = await sessionActive(firestoreSdk, firestore, user);
    if (check !== sessionCheck) return;
    if (!active) await endSession("A tua sessão terminou. Inicia sessão novamente. Os treinos por sincronizar continuam guardados neste navegador.");
    else if (!opened) await completeSignIn(user, check);
  } catch {
    if (check !== sessionCheck || opened) return;
    authNote = mfaMessage({});
    authCheckFailed = true;
    updateAuthControls();
  }
}

// A session can expire or be deleted while the app is open. Other refused requests leave it open.
function recheckSession(error) {
  if (error?.code === "permission-denied" && currentUser) void checkSession(currentUser);
}

async function completeSignIn(user, check) {
  loadAccountState(user.uid);
  const ready = state.pendingProfileNick ||
    (await firestoreSdk.getDocFromServer(firestoreSdk.doc(firestore, "profiles", user.uid))).exists();
  if (check !== sessionCheck) return;
  if (ready) {
    openAccount(user);
    return;
  }
  setAuthMode("profile", "Escolhe o teu nick e a figura do corpo para começares.");
  authNickname.focus();
}

async function requestMfa(user, action, code) {
  const idToken = await user.getIdToken().catch(() => null);
  return idToken ? mfaRequest(mfaUrl, { action, idToken, code }) : { ok: false, error: "internal" };
}

async function endSession(reason) {
  // The user is already signing out, which also deletes the session.
  if (signOutConfirmed) return;
  signOutReason = reason;
  await authSdk.signOut(auth);
}

async function acceptSession(user, result, check) {
  authBusyAction = "check";
  setAuthMode("check", "A confirmar a sessão…");
  writeItem(CODE_KEY, null);
  try {
    // onIdTokenChanged checks the new session document before opening the account.
    await exchangeSession(authSdk, auth, user, result.customToken);
  } catch {
    if (check !== sessionCheck) return;
    authBusyAction = null;
    await endSession(mfaMessage({ error: "invalid-token" }));
  }
}

function savedCodeStep(key) {
  try {
    const saved = JSON.parse(readItem(CODE_KEY));
    return saved?.key === key && saved.expiresAt > Date.now() ? saved : null;
  } catch {
    return null;
  }
}

async function sendCode(user, check, resend = false) {
  const { id, key, provider } = sessionOf(user);
  // Another tab can replace the token without changing the Firebase user.
  if (id) return checkSession(user);
  const saved = resend ? null : savedCodeStep(key);
  const result = saved ? { ok: true } : await requestMfa(user, "send");
  if (check !== sessionCheck) return;
  authBusyAction = null;
  if (result.ok && result.verified === true) {
    await acceptSession(user, result, check);
    return;
  }
  if (["invalid-token", "google-mismatch"].includes(result.error)) {
    await endSession(mfaMessage(result));
    return;
  }
  if (provider === "google.com") throw new Error("The Google session was not confirmed.");
  const after = (seconds = 0) => Date.now() + seconds * 1000;
  if (saved) codeStep = saved;
  else if (result.ok) {
    codeStep = { key, sentTo: result.sentTo, expiresAt: after(result.expiresIn), resendAt: after(result.retryAfter), usable: true };
    writeItem(CODE_KEY, JSON.stringify(codeStep));
  } else codeStep = { usable: true, ...(resend && codeStep), resendAt: after(result.retryAfter) };
  setAuthMode("code", codeStep.sentTo && codeStep.usable ? "Enviámos um código para " + codeStep.sentTo + ". É válido durante 10 minutos." : "");
  if (!result.ok) showAuthError(mfaMessage(result));
  authCode.focus();
}

async function submitCode() {
  const check = sessionCheck;
  const user = pendingUser;
  if (sessionOf(user).id) return checkSession(user);
  const code = authCode.value.replace(/\D/g, "");
  if (code.length !== 6) {
    showAuthError(mfaMessage({ error: "invalid-request" }));
    authCode.focus();
    return;
  }
  authBusyAction = "code";
  showAuthError("");
  updateAuthControls();
  const result = await requestMfa(user, "verify", code);
  if (check !== sessionCheck) return;
  authBusyAction = null;
  if (result.ok && result.verified === true) {
    await acceptSession(user, result, check);
    return;
  }
  if (result.error === "invalid-token") {
    await endSession(mfaMessage(result));
    return;
  }
  if (["locked", "expired"].includes(result.error)) {
    codeStep.usable = false;
    authNote = "";
    writeItem(CODE_KEY, null);
  }
  if (result.error !== "internal") authCode.value = "";
  showAuthError(mfaMessage(result));
  updateAuthControls();
  (codeStep.usable ? authCode : authOther).focus();
}

async function signIn(action, operation) {
  const email = authEmail.value;
  authBusyAction = action;
  authNote = "";
  showAuthError("");
  updateAuthControls();
  try {
    // By default the session ends with the browser, so a shared computer does not stay signed in.
    // Both calls start at once: waiting for the first could make the browser block the Google window.
    await Promise.all([
      authSdk.setPersistence(auth, authRemember.checked ? authSdk.browserLocalPersistence : authSdk.browserSessionPersistence),
      operation(),
    ]);
    if (action === "sign-in") signInSucceeded(storage, email);
  } catch (error) {
    pendingSignup = null;
    authBusyAction = null;
    authPassword.value = "";
    if (action === "sign-in" && CREDENTIAL_ERRORS.includes(error?.code)) signInFailed(storage, email);
    showAuthError(action === "sign-in" && signInWait(storage, email)
      ? "Demasiadas tentativas falhadas. Espera antes de tentares novamente ou recupera a palavra-passe."
      : authFailureMessage(error, action));
    updateAuthControls();
    (action === "google" ? authGoogle : authPassword).focus();
  }
}

async function resetPassword(email) {
  authBusyAction = "reset";
  authNote = "";
  showAuthError("");
  updateAuthControls();
  let failure = null;
  try {
    await authSdk.sendPasswordResetEmail(auth, email);
  } catch (error) {
    // Any other error could show that the email has an account, for example a limit on emails per account.
    if (["auth/invalid-email", "auth/network-request-failed"].includes(error?.code)) failure = error;
  }
  authBusyAction = null;
  if (failure) showAuthError(authFailureMessage(failure));
  else authNote = "Se existir uma conta com este e-mail, vais receber uma mensagem para escolheres uma nova palavra-passe.";
  updateAuthControls();
}

function updateSignOutMessage() {
  const uid = currentUid ?? pendingUser?.uid;
  const pending = unsyncedWorkouts(uid).length;
  const unreadable = storage && storageIssue;
  signOutData = {
    data: localOnlyData(state, readItem(editKey(uid)), cloudSync?.workoutIds),
    unreadable: unreadable ? readItem(workoutStorageKey(uid)) : undefined,
  };
  const erased = " Ao terminares sessão, os dados deste navegador são apagados e ";
  const message = !pending && !unreadable
    ? "Os treinos guardados na tua conta não são apagados. Voltas a vê-los quando iniciares sessão."
    : !cloudSync?.historyReady || unreadable
      ? "Neste momento não é possível confirmar que todos os treinos estão guardados na conta." + erased + "os treinos que não estiverem guardados perdem-se."
      : pending === 1 ? "Tens 1 treino que ainda não está guardado na conta." + erased + "esse treino perde-se."
        : "Tens " + pending + " treinos que ainda não estão guardados na conta." + erased + "esses treinos perdem-se.";
  if (signOutMessage.textContent !== message) signOutMessage.textContent = message;
}

function askSignOut() {
  if (!currentUid && pendingUser) loadWorkspace(pendingUser.uid);
  updateSignOutMessage();
  signOutDialog.showModal();
}

async function signOut() {
  authBusyAction = "sign-out";
  signOutConfirmed = true;
  render();
  await revokeSession(firestoreSdk, firestore, currentUser ?? pendingUser);
  try {
    await authSdk.signOut(auth);
  } catch {
    authBusyAction = null;
    signOutConfirmed = false;
    render();
    if (currentUser) showNotice("Não foi possível terminar sessão.");
    else showAuthError("Não foi possível terminar sessão.");
  }
}

function authenticationUnavailable() {
  if (currentUser || pendingUser) closeAccount(true);
  authReady = true;
  authUnavailable = true;
  render();
}

async function initializeAuthentication() {
  if (!firebaseConfigured) return;
  unsubscribeAuth?.();
  authReady = false;
  authUnavailable = false;
  updateAuthControls();
  try {
    const [appSdk, authModules, storeModules] = await Promise.all([
      import("https://www.gstatic.com/firebasejs/13.4.0/firebase-app.js"),
      import("https://www.gstatic.com/firebasejs/13.4.0/firebase-auth.js"),
      import("https://www.gstatic.com/firebasejs/13.4.0/firebase-firestore.js"),
    ]);
    const app = appSdk.getApps().length ? appSdk.getApp() : appSdk.initializeApp(firebaseConfig);
    authSdk = authModules;
    firestoreSdk = storeModules;
    if (!auth) {
      // getAuth would move a stored session to IndexedDB, which signs out the other open tabs.
      auth = authSdk.initializeAuth(app, {
        persistence: [authSdk.browserLocalPersistence, authSdk.browserSessionPersistence],
        popupRedirectResolver: authSdk.browserPopupRedirectResolver,
      });
      auth.languageCode = "pt-PT";
      if (authEmulatorUrl) authSdk.connectAuthEmulator(auth, authEmulatorUrl, { disableWarnings: true });
    }
    if (!firestore) {
      firestore = firestoreSdk.getFirestore(app);
      if (authEmulatorUrl) firestoreSdk.connectFirestoreEmulator(firestore, new URL(authEmulatorUrl).hostname, 8080);
    }
    unsubscribeAuth = authSdk.onIdTokenChanged(auth, handleAuthStateChange, authenticationUnavailable);
  } catch {
    authenticationUnavailable();
  }
}

function renderExerciseOption(exercise) {
  const last = lastSets(state.history, exercise.id)[0];
  return '<button class="exercise-option" type="button" data-action="select-exercise" data-exercise-id="' + escapeHtml(exercise.id) +
    '" data-focus-id="exercise-' + escapeHtml(exercise.id) + '">' +
    '<img src="./assets/' + escapeHtml(exercise.image) + '" alt="" loading="lazy"><span><strong>' + escapeHtml(exercise.name) + '</strong><small>' +
    escapeHtml(muscleName(exercise.primary)) + (last ? ' · Última vez: ' + escapeHtml(setLabel(last)) : '') + '</small></span></button>';
}

function recentExercises(limit) {
  const ids = new Set(state.history.flatMap((workout) => workout.sets.map((set) => set.exerciseId)));
  return [...ids].slice(0, limit).map(exerciseById);
}

function renderEmptyWorkout() {
  const last = state.history[0];
  const names = last && Array.from(groupWorkoutSets(last).keys(), (id) => exerciseById(id).name);
  return '<section class="page workout-page" aria-labelledby="page-title">' +
    pageHeading("Pronto para treinar?", last ? "" : "Escolhe um exercício e regista a primeira série.") +
    '<div class="workout-list">' +
    (last ? '<section class="panel last-workout" aria-labelledby="last-workout"><h2 id="last-workout">Último treino</h2><p>' +
      escapeHtml(dateLabel(last.completedAt)) + ' · ' + setCount(last.sets.length) + '</p><p>' + escapeHtml(names.join(", ")) + '</p></section>'
      : '<img class="empty-workout-image" src="./assets/exercise_bench_press.svg" alt="">') +
    '<button class="primary button-content start-workout" type="button" data-action="open-picker" data-focus-id="open-picker" aria-haspopup="dialog">' +
    svgIcon("workout") + '<span>Iniciar treino</span></button>' +
    (last ? '<h2 class="start-recent">Começar por um recente</h2><div class="exercise-grid">' +
      recentExercises(4).map(renderExerciseOption).join("") + '</div>' : '') + '</div></section>';
}

function setLabel(set) {
  return formatWeight(stackWeight(set)) + " kg × " + set.repetitions;
}

function realLoad(weightKg) {
  return formatWeight(weightKg) + " kg reais";
}

// null means the user still has to say how the pulleys of this exercise are set up.
// An answer waits in ui.pulleys until a set is logged with it.
function currentPulley() {
  const { exerciseId } = state.active;
  if (!exerciseById(exerciseId).cable) return undefined;
  return ui.pulleys[exerciseId] ?? lastPulley([state.active], exerciseId) ?? lastPulley(state.history, exerciseId) ?? null;
}

function setCount(count) {
  return count + (count === 1 ? " série" : " séries");
}

function editedSet() {
  return state.active?.sets.find((set) => set.id === ui.editSetId && set.exerciseId === state.active.exerciseId);
}

// Until the fields are touched they suggest the previous set, or the first one of the last workout.
function setDraft() {
  if (ui.draft) return ui.draft;
  const { sets, exerciseId } = state.active;
  const set = editedSet() ?? sets.findLast((entry) => entry.exerciseId === exerciseId) ?? lastSets(state.history, exerciseId)[0];
  return set ? { weight: String(stackWeight(set)).replace(".", ","), repetitions: String(set.repetitions) } : { weight: "", repetitions: "" };
}

function draftValid({ weight, repetitions }) {
  return parseWeight(weight) !== null && parseRepetitions(repetitions) !== null;
}

function renderStepper(name, label, value, step, inputMode) {
  const button = (sign, amount, text) => '<button type="button" data-action="step-set" data-field="' + name + '" data-step="' + amount +
    '" aria-label="' + text + '">' + sign + '</button>';
  return '<div class="stepper-field"><label for="set-' + name + '">' + label + '</label><div class="stepper">' +
    button("−", -step, "Diminuir " + label.toLowerCase()) +
    '<input id="set-' + name + '" name="' + name + '" type="text" inputmode="' + inputMode + '" autocomplete="off" value="' + escapeHtml(value) + '">' +
    button("+", step, "Aumentar " + label.toLowerCase()) + '</div></div>';
}

const pulleyOptions = {
  1: ["Cabo preso ao peso", "Conta o peso todo"],
  2: ["Uma roldana no peso", "Divide o peso por 2"],
  4: ["Duas roldanas no peso", "Divide o peso por 4"],
};

// index is the row of the history editor, if the question is there.
function renderPulleyQuestion(current, cancellable = Boolean(current), index) {
  const row = index === undefined ? "" : "-" + index;
  const rowData = index === undefined ? "" : ' data-edit-index="' + index + '"';
  return '<div class="pulley-question" role="group" aria-labelledby="pulley-title' + row + '"><h3 id="pulley-title' + row + '" tabindex="-1">Como estão as roldanas desta máquina?</h3>' +
    '<p>Olha para o topo da pilha de pesos. Assim registamos a carga real que puxas. Se as placas já mostram o peso no puxador, escolhe a primeira opção.' +
    (row ? ' A resposta aplica-se a todas as séries deste exercício neste treino.' : '') + '</p><div class="pulley-options">' +
    PULLEY_RATIOS.map((ratio) => '<button type="button" data-action="choose-pulley" data-ratio="' + ratio + '"' + rowData + ' data-focus-id="pulley-' + ratio + row + '" aria-pressed="' + (ratio === current) +
      '"><img src="./assets/pulley_' + ratio + '.svg" alt=""><span><strong>' + pulleyOptions[ratio][0] + '</strong><small>' +
      pulleyOptions[ratio][1] + '</small></span></button>').join("") + '</div>' +
    (current ? '' : '<button class="secondary" type="button" data-action="choose-pulley" data-ratio="1"' + rowData +
      ' data-focus-id="pulley-unknown' + row + '">Não sei, contar o peso todo</button>') +
    (cancellable ? '<button class="secondary" type="button" data-action="cancel-pulley"' + rowData +
      ' data-focus-id="pulley-dismiss' + row + '">Cancelar</button>' : '') + '</div>';
}

function renderPulleyCorrection(pulley) {
  const count = setCount(setsWithOtherPulley(state.active.sets, state.active.exerciseId, pulley).length);
  return '<div class="pulley-question" role="group" aria-labelledby="pulley-title"><h3 id="pulley-title" tabindex="-1">Corrigir as séries já registadas?</h3>' +
    '<p>Tens ' + count + ' com outra divisão. O peso das placas não muda, só a carga real.</p>' +
    '<button class="secondary" type="button" data-action="apply-pulley" data-scope="all" data-focus-id="pulley-all">Enganei-me: corrigir também ' + count + '</button>' +
    '<button class="secondary" type="button" data-action="apply-pulley" data-scope="next" data-focus-id="pulley-next">Mudei de máquina: só as próximas</button>' +
    '<button class="secondary" type="button" data-action="cancel-pulley" data-focus-id="pulley-dismiss">Cancelar</button></div>';
}

function pulleySummary(pulley, weight) {
  if (!pulley) return "Roldanas: por indicar, conta o peso todo";
  const weightKg = parseWeight(weight);
  return pulley === 1 ? "Roldanas: conta o peso todo"
    : "Roldanas: peso ÷ " + pulley + (weightKg === null ? "" : " = " + realLoad(weightKg / pulley));
}

function renderSetForm(sets) {
  // Another tab may already have corrected or removed the sets being asked about.
  if (typeof ui.askPulley === "number" && !setsWithOtherPulley(state.active.sets, state.active.exerciseId, ui.askPulley).length) {
    ui.pulleys[state.active.exerciseId] = ui.askPulley;
    ui.askPulley = false;
  }
  const edited = editedSet();
  const editing = sets.indexOf(edited);
  const pulley = edited ? edited.pulley : currentPulley();
  if (!edited && (pulley === null || ui.askPulley)) {
    return typeof ui.askPulley === "number" ? renderPulleyCorrection(ui.askPulley) : renderPulleyQuestion(pulley);
  }
  const draft = setDraft();
  return '<form id="set-form" class="set-form" novalidate><div class="field-pair">' +
    renderStepper("weight", "Carga (kg)", draft.weight, 2.5, "decimal") +
    renderStepper("repetitions", "Repetições", draft.repetitions, 1, "numeric") + '</div>' +
    (pulley ? '<div class="pulley-summary"><span id="pulley-summary" data-pulley="' + pulley + '">' + escapeHtml(pulleySummary(pulley, draft.weight)) + '</span>' +
      (edited ? '' : '<button type="button" data-action="ask-pulley" data-focus-id="ask-pulley">Alterar</button>') + '</div>' : '') +
    '<div class="set-form-actions">' +
    (editing < 0 ? '' :
      '<button class="danger" type="button" data-action="remove-set">Apagar</button>' +
      '<button class="secondary" type="button" data-action="cancel-set-edit">Cancelar</button>') +
    '<button class="primary" type="submit" data-focus-id="add-set" ' + (draftValid(draft) ? "" : "disabled") + '>' +
    (editing < 0 ? "Registar série " + (sets.length + 1) : "Guardar série " + (editing + 1)) + '</button></div></form>';
}

function renderWorkoutExercise(exerciseId, sets) {
  const exercise = exerciseById(exerciseId);
  const image = '<img src="./assets/' + escapeHtml(exercise.image) + '" alt="">';
  if (exerciseId !== state.active.exerciseId) {
    return '<button class="panel workout-exercise workout-exercise-heading" type="button" data-action="select-exercise" data-exercise-id="' +
      escapeHtml(exerciseId) + '">' + image + '<span><strong>' + escapeHtml(exercise.name) + '</strong><small>' + setCount(sets.length) + '</small></span></button>';
  }
  const previous = lastSets(state.history, exerciseId);
  return '<section class="panel workout-exercise" aria-labelledby="open-exercise"><div class="workout-exercise-heading">' + image +
    '<div><h2 id="open-exercise">' + escapeHtml(exercise.name) + '</h2><small>' +
    (previous.length ? 'Última vez: ' + escapeHtml(previous.map(setLabel).join(" · ")) : 'Ainda sem registos') + '</small></div></div>' +
    (sets.length ? '<ol class="workout-sets">' + sets.map((set, index) =>
      '<li><button class="workout-set" type="button" data-action="edit-set" data-set-id="' + escapeHtml(set.id) + '" data-focus-id="set-' + escapeHtml(set.id) +
      '" aria-pressed="' + (set.id === ui.editSetId) + '" aria-label="Editar série ' + (index + 1) + ': ' + escapeHtml(setLabel(set)) + ' repetições' +
      (set.pulley > 1 ? ', ' + escapeHtml(realLoad(set.weightKg)) : '') + '">' +
      '<span>' + (index + 1) + '</span><strong>' + escapeHtml(setLabel(set)) + '</strong><small>' + (set.pulley > 1 ? escapeHtml(realLoad(set.weightKg)) + ' · ' : '') +
      'Editar</small></button></li>').join("") + '</ol>' : '') +
    renderSetForm(sets) + '</section>';
}

function renderTraining() {
  if (!state.active) return renderEmptyWorkout();
  const active = state.active;
  const groups = groupWorkoutSets(active);
  if (!groups.has(active.exerciseId)) groups.set(active.exerciseId, []);
  return '<section class="page workout-page" aria-labelledby="page-title">' +
    '<header class="active-topline"><div class="active-topline-copy">' +
    '<h1 id="page-title">Treino</h1><p>Iniciado às ' + escapeHtml(timeLabel(active.startedAt)) + ' · ' + setCount(active.sets.length) + '</p></div>' +
    '<button class="secondary" type="button" data-action="finish-workout" ' + (active.sets.length ? "" : "disabled") +
    '>Concluir treino</button></header><div class="workout-list">' +
    Array.from(groups, ([exerciseId, sets]) => renderWorkoutExercise(exerciseId, sets)).join("") +
    '<button class="secondary add-exercise" type="button" data-action="open-picker" data-focus-id="open-picker" aria-haspopup="dialog">+ Adicionar exercício</button>' +
    '</div></section>';
}

function renderExerciseOptions() {
  const found = findExercises(ui.pickerFilter, ui.pickerSearch);
  const recent = recentExercises(6).filter((exercise) => found.includes(exercise));
  const list = (exercises) => '<div class="exercise-grid">' + exercises.map(renderExerciseOption).join("") + '</div>';
  if (!found.length) return '<p class="muted">Nenhum exercício encontrado.</p>';
  if (!recent.length) return list(found);
  return '<h3>Recentes</h3>' + list(recent) + (recent.length === found.length ? '' :
    '<h3>Outros exercícios</h3>' + list(found.filter((exercise) => !recent.includes(exercise))));
}

function renderPickerDialog() {
  if (!ui.pickerOpen) return "";
  return '<dialog id="exercise-picker" class="exercise-dialog" aria-labelledby="picker-title"><div class="dialog-shell">' +
    '<header class="dialog-header"><button class="icon-button dialog-close" type="button" data-action="close-picker" aria-label="Voltar ao treino">←</button>' +
    '<h2 id="picker-title">Escolher exercício</h2></header>' +
    '<div class="dialog-filters"><input id="picker-search" class="picker-search" type="search" placeholder="Pesquisar" aria-label="Pesquisar exercício" autocomplete="off" value="' +
    escapeHtml(ui.pickerSearch) + '"><div class="picker-chips" role="group" aria-label="Filtrar exercícios">' + EXERCISE_FILTERS.map((filter) =>
      '<button class="chip" type="button" data-action="picker-filter" data-filter="' + filter.id + '" aria-pressed="' + (filter.id === ui.pickerFilter) + '">' +
      filter.name + '</button>').join("") + '</div></div>' +
    '<div class="exercise-options">' + renderExerciseOptions() + '</div></div></dialog>';
}

function groupWorkoutSets(workout) {
  const groups = new Map();
  workout.sets.forEach((set) => {
    if (!groups.has(set.exerciseId)) groups.set(set.exerciseId, []);
    groups.get(set.exerciseId).push(set);
  });
  return groups;
}

function renderHistoryDetail(workout, number) {
  const groups = groupWorkoutSets(workout);
  const edit = historyEdit?.workout.id === workout.id ? historyEdit : null;
  return '<section class="panel history-detail" aria-labelledby="history-detail-heading">' +
    '<header class="history-detail-header"><button class="icon-button" type="button" data-action="history-back" data-focus-id="history-back" aria-label="Voltar ao histórico">←</button>' +
    '<h2 class="history-detail-title" id="history-detail-heading" tabindex="-1">Treino ' + number + '</h2>' +
    (edit ? '' : '<button class="secondary" type="button" data-action="edit-history" data-focus-id="edit-history">Editar</button>') + '</header>' +
    '<p class="history-detail-date">' + escapeHtml(dateLabel(workout.completedAt)) + '</p>' +
    (edit ? renderHistoryEditor(edit) :
    '<div class="history-series" tabindex="0" aria-label="Séries do treino">' +
    Array.from(groups.entries()).map(([exerciseId, sets]) => {
      const exercise = exerciseById(exerciseId);
      return '<section class="history-exercise"><div class="history-exercise-heading"><strong>' + escapeHtml(exercise.name) +
        '</strong><small>' + sets.length + (sets.length === 1 ? ' série' : ' séries') + '</small></div>' +
        sets.map((set, index) => '<p class="history-set">Série ' + (index + 1) + ' · ' + escapeHtml(setLabel(set)) + ' repetições' +
          (set.pulley > 1 ? ' · ' + escapeHtml(realLoad(set.weightKg)) : '') + '</p>').join("") + '</section>';
    }).join("") + '</div>') + '</section>';
}

// An answer given in the editor covers every set of that exercise in the workout.
function historyPulley(edit, set) {
  return exerciseById(set.exerciseId).cable ? edit.pulleys[set.exerciseId] ?? set.pulley : undefined;
}

function renderHistoryPulley(edit, index) {
  const set = edit.sets[index];
  if (!exerciseById(set.exerciseId).cable) return "";
  const pulley = historyPulley(edit, set);
  const required = needsPulley(edit.workout, { ...set, pulley });
  if (required || edit.askPulley === index) return renderPulleyQuestion(pulley, !required, index);
  return '<div class="pulley-summary"><span>' + escapeHtml(pulleySummary(pulley, set.weight)) + '</span><button type="button" data-action="ask-pulley" data-edit-index="' +
    index + '" data-focus-id="ask-pulley-' + index + '" aria-label="Alterar roldanas da série ' + (index + 1) + '">Alterar</button></div>';
}

function updateHistoryPulleys() {
  view.querySelectorAll(".history-pulley").forEach((slot, index) => { slot.innerHTML = renderHistoryPulley(historyEdit, index); });
}

function focusPulleyQuestion(index) {
  const title = document.getElementById("pulley-title" + (index === undefined ? "" : "-" + index));
  title?.closest(".pulley-question").scrollIntoView({ block: "nearest" });
  title?.focus({ preventScroll: true });
}

function renderHistoryEditor(edit) {
  const disabled = edit.saving ? " disabled" : "";
  const rows = edit.sets.map((set, index) =>
    '<fieldset class="history-edit-set"' + disabled + '><legend>Série ' + (index + 1) + '</legend>' +
    '<label>Exercício<select data-edit-index="' + index + '" name="exerciseId">' + CATALOG.map((exercise) =>
      '<option value="' + escapeHtml(exercise.id) + '"' + (exercise.id === set.exerciseId ? ' selected' : '') + '>' +
      escapeHtml(exercise.name) + '</option>').join("") + '</select></label>' +
    '<div class="field-pair"><label>Carga (kg)<input data-edit-index="' + index + '" name="weight" inputmode="decimal" value="' +
    escapeHtml(set.weight) + '"></label><label>Repetições<input data-edit-index="' + index + '" name="repetitions" inputmode="numeric" value="' +
    escapeHtml(set.repetitions) + '"></label></div><div class="history-pulley">' + renderHistoryPulley(edit, index) + '</div>' +
    '<button class="secondary" type="button" data-action="remove-history-set" data-edit-index="' + index + '"' +
    (edit.sets.length === 1 ? ' disabled' : '') + '>Remover série</button></fieldset>').join("");
  return '<form id="history-edit-form" class="history-editor" novalidate><div class="history-series history-edit-sets">' +
    rows + '<button class="secondary" type="button" data-action="add-history-set"' + disabled + '>Adicionar série</button></div>' +
    '<div class="history-edit-actions"><button class="secondary" type="button" data-action="cancel-history-edit"' + disabled + '>Cancelar</button>' +
    '<button class="primary" type="submit"' + disabled + '>' + (edit.saving ? 'A guardar…' : 'Guardar') + '</button></div></form>';
}

async function submitHistoryEdit() {
  const edit = historyEdit;
  const sync = cloudSync;
  if (!edit || edit.saving) return;
  const sets = edit.sets.map((set) => {
    const { id, exerciseId, weight, repetitions } = set;
    const ratio = historyPulley(edit, set);
    const weightKg = parseWeight(weight);
    return { id, exerciseId, weightKg: weightKg === null ? null : weightKg / (ratio ?? 1), repetitions: parseRepetitions(repetitions), ...(ratio && { pulley: ratio }) };
  });
  const invalid = sets.findIndex((set) => set.weightKg === null || set.repetitions === null);
  if (invalid !== -1) {
    showNotice("Confirma a carga e as repetições da série " + (invalid + 1) + ".");
    const field = sets[invalid].weightKg === null ? "weight" : "repetitions";
    view.querySelector('input[data-edit-index="' + invalid + '"][name="' + field + '"]')?.focus();
    return;
  }
  const unanswered = sets.findIndex((set) => needsPulley(edit.workout, set));
  if (unanswered !== -1) {
    showNotice("Indica as roldanas da série " + (unanswered + 1) + " antes de guardar.");
    focusPulleyQuestion(unanswered);
    return;
  }
  if (!sync?.historyReady || !sync.workoutIds.has(edit.workout.id)) {
    showNotice("Liga-te à internet e aguarda pela sincronização do treino antes de guardar.");
    return;
  }
  if (pendingEdit()) {
    showNotice("A edição anterior ainda está a ser enviada. Aguarda e tenta novamente.");
    return;
  }
  const large = editSteps(edit.workout.sets, sets).length > 2;
  if (large) {
    // Nothing is sent unless this browser can finish the edit after an interruption.
    writeItem(editKey(sync.uid), JSON.stringify({ workout: edit.workout, sets }));
    if (!pendingEdit()) {
      showNotice("Não foi possível guardar a edição neste navegador, por isso não foi enviada.");
      return;
    }
    sync.saving = true;
  }
  edit.saving = true;
  render();
  try {
    const saved = await sync.store.updateWorkoutSets(edit.workout, sets);
    if (large) writeItem(editKey(sync.uid), null);
    if (currentUid !== sync.uid) return;
    if (large && !saved) connectSync();
    if (historyEdit === edit) historyEdit = null;
    if (saved) {
      if (state.history.includes(edit.workout)) {
        const workout = { ...edit.workout, sets, editing: undefined };
        receiveCloudState({ ...state, history: mergeHistory(state.history, [workout]) }, ["treino", "corpo"]);
      }
      if (route() === "historico") {
        render();
        focusById("edit-history");
      }
      showNotice("Treino atualizado.", "success");
    } else {
      render();
      showNotice("Este treino mudou noutro dispositivo. Abre a edição novamente para veres os dados atuais.");
    }
  } catch {
    if (large && currentUid === sync.uid) {
      if (historyEdit === edit) historyEdit = null;
      sync.writeError = true;
      receiveCloudState({ ...state, history: mergeHistory(state.history, [{ ...edit.workout, sets, editing: undefined }]) }, ["treino", "historico", "corpo"]);
      showNotice("A edição ficou guardada neste navegador e será enviada quando houver ligação.");
      return;
    }
    if (historyEdit !== edit) return;
    edit.saving = false;
    render();
    showNotice("Não foi possível guardar a edição. Tenta novamente.");
  } finally {
    if (large) {
      sync.saving = false;
      if (sync === cloudSync) void uploadPending();
    }
  }
}

function renderHistory() {
  const workouts = state.history;
  const selectedIndex = workouts.findIndex((workout) => workout.id === state.selectedWorkoutId);
  const selected = selectedIndex < 0 ? null : workouts[selectedIndex];
  const list = workouts.length
    ? workouts.map((workout, index) => '<button class="history-item" type="button" data-action="open-history" data-workout-id="' +
      escapeHtml(workout.id) + '" aria-current="' + (selected && selected.id === workout.id) + '" aria-expanded="' +
      (selected && selected.id === workout.id) + '"><span class="history-item-copy"><strong>Treino ' +
      (workouts.length - index) + '</strong><small>' + escapeHtml(dateLabel(workout.completedAt)) +
      '</small></span><span class="history-item-count">' + workout.sets.length +
      (workout.sets.length === 1 ? ' série' : ' séries') + '</span></button>').join("")
    : '<p class="history-empty">Os treinos concluídos aparecem aqui.</p>';
  const detail = selected
    ? renderHistoryDetail(selected, workouts.length - selectedIndex)
    : '<section class="panel history-detail"><div class="history-detail-placeholder">Seleciona um treino para ver as séries registadas.</div></section>';
  return '<section class="page" aria-labelledby="page-title">' +
    pageHeading("Histórico", "Reve os treinos concluídos e as séries de cada exercício.") +
    '<div class="history-layout ' + (selected ? "has-selection" : "") + '"><section class="panel history-list" aria-label="Treinos concluídos">' +
    '<div class="panel-heading history-list-heading" data-focus-id="history-list-heading"><div><h2>Treinos</h2><p>' + workouts.length + (workouts.length === 1 ? ' treino' : ' treinos') + '</p></div></div>' +
    '<div class="history-entries">' + list + '</div></section>' + detail + '</div></section>';
}

function rankBadge(rank) {
  return '<span class="rank-badge" data-rank="' + escapeHtml(rank.id) + '">' + svgIcon(rank.icon) +
    '<span>' + escapeHtml(rank.name) + '</span></span>';
}

function renderRankGuide() {
  if (!ui.rankGuideOpen) return "";
  return '<dialog id="rank-guide" class="guide-dialog" aria-labelledby="rank-guide-title"><h2 id="rank-guide-title">Guia de ranks</h2>' +
    '<p class="muted">Os pontos usam a carga máxima e as repetições das séries concluídas.</p><ul class="guide-ranks">' +
    RANKS.map((rank) => {
      const range = rank.id === "NONE" ? "Sem treino concluído"
        : rank.next === null ? rank.minimum + "+ pontos"
        : rank.minimum + "–" + (rank.next - 1) + " pontos";
      return '<li class="guide-rank"><span class="guide-rank-label">' + rankBadge(rank) +
        '</span><span class="guide-rank-range">' + range + '</span></li>';
    }).join("") + '</ul><button class="primary" type="button" data-action="close-rank-guide">Fechar</button></dialog>';
}

function renderBody() {
  const rankings = calculateRankings(state.history);
  const selected = MUSCLES.find((muscle) => muscle.id === state.selectedMuscle) || MUSCLES[0];
  const progress = rankings[selected.id];
  const nextRank = progress.rank.next === null ? null : RANKS.find((rank) => rank.minimum === progress.rank.next);
  const bodyProgress = progress.series === 0
    ? "Conclui um treino para começar a ganhar pontos."
    : nextRank ? "Faltam " + (nextRank.minimum - progress.points) + " pontos para " + nextRank.name + "."
    : "Rank máximo atingido.";
  const stats = progress.series
    ? '<div class="body-stats"><div class="body-stat"><small>Pontos</small><strong>' + progress.points +
      '</strong></div><div class="body-stat"><small>Peso máximo</small><strong>' +
      escapeHtml(progress.maxWeightKg === null ? "—" : formatWeight(progress.maxWeightKg) + " kg") +
      '</strong></div><div class="body-stat"><small>Séries</small><strong>' + progress.series +
      '</strong></div><div class="body-stat"><small>Repetições</small><strong>' + progress.repetitions + '</strong></div></div>'
    : '';
  const figure = renderBodyFigure({
    figure: state.bodyFigure, side: state.bodySide, regions: bodyRegions, selectedMuscle: state.selectedMuscle,
    rankId: (group) => rankings[group]?.rank.id, escape: escapeHtml,
    label: state.bodyFigure === "MALE" ? "Figura anatómica masculina" : "Figura anatómica feminina",
  });
  return '<section class="page" aria-labelledby="page-title">' +
    pageHeading("Corpo", "") +
    '<div class="body-layout"><section class="body-map-panel" aria-label="Mapa muscular">' +
    figure +
    (bodyRegionsIssue ? '<p class="field-error">Não foi possível carregar as regiões musculares.</p>' : '') +
    '</section>' +
    '<section class="body-detail"><div class="panel"><div><span class="eyebrow">Músculo selecionado</span><h2>' +
    escapeHtml(selected.name) + '</h2></div><div class="body-rank-line">' + rankBadge(progress.rank) + '</div>' +
    stats + '<p class="body-progress">' + escapeHtml(bodyProgress) + '</p></div></section>' +
    '<div class="body-controls"><div class="segmented" role="group" aria-label="Vista do corpo">' +
    '<button type="button" data-action="body-side" data-value="FRONT" data-focus-id="side-FRONT" aria-pressed="' +
    (state.bodySide === "FRONT") + '">Frente</button><button type="button" data-action="body-side" data-value="BACK" data-focus-id="side-BACK" aria-pressed="' +
    (state.bodySide === "BACK") + '">Costas</button></div>' +
    '<button class="rank-guide-button" type="button" data-action="open-rank-guide">' + svgIcon("ranks") + '<span>Guia de ranks</span></button></div></div>' +
    renderRankGuide() + '</section>';
}

function renderSettings() {
  const guest = guestWorkoutsForAccount(guestWorkspace, state);
  const importSummary = [
    guest.history.length === 1 ? "1 treino concluído" : guest.history.length + " treinos concluídos",
    guest.active ? "1 treino em curso" : "",
  ].filter(Boolean).join(" · ");
  return '<section class="page" aria-labelledby="page-title">' + pageHeading("Definições", "") +
    '<div class="settings-layout"><section class="panel settings-panel" aria-label="Definições da conta">' +
    '<div class="setting-row"><div><h2>Conta</h2><p class="account-email">' + escapeHtml(currentUser.email) + '</p></div>' +
    '<button class="secondary" type="button" data-auth-action="sign-out" ' +
    (authBusyAction === "sign-out" ? 'disabled>A terminar…' : '>Terminar sessão') + '</button></div>' +
    '<div class="setting-row"><h2 id="figure-label">Figura do corpo</h2>' +
    '<div class="segmented" role="group" aria-labelledby="figure-label">' +
    '<button type="button" data-action="body-figure" data-value="MALE" data-focus-id="figure-MALE" aria-pressed="' +
    (state.bodyFigure === "MALE") + '">Masculina</button>' +
    '<button type="button" data-action="body-figure" data-value="FEMALE" data-focus-id="figure-FEMALE" aria-pressed="' +
    (state.bodyFigure === "FEMALE") + '">Feminina</button></div></div>' +
    '<div class="setting-row"><div><h2>Histórico</h2><p id="settings-sync-label" role="status"></p></div>' +
    '<button id="settings-sync-retry" class="secondary" type="button" data-action="retry-sync" hidden>Tentar novamente</button></div>' +
    (guest.history.length || guest.active
      ? '<div class="setting-row"><div><h2>Dados de convidado</h2><p>' + escapeHtml(importSummary) + '</p></div>' +
        '<button class="secondary" type="button" data-action="import-guest">Importar para esta conta</button></div>'
      : '') + '</section></div></section>';
}

function closePicker() {
  ui.pickerOpen = false;
  render();
  focusById("open-picker");
}

function updatePickerOptions() {
  const options = view.querySelector(".exercise-options");
  options.innerHTML = renderExerciseOptions();
  options.scrollTop = 0;
}

function attachPickerDialog() {
  const dialog = document.getElementById("exercise-picker");
  if (!dialog || dialog.open) return;
  dialog.addEventListener("cancel", (event) => {
    event.preventDefault();
    closePicker();
  });
  dialog.addEventListener("click", (event) => {
    if (event.target === dialog) closePicker();
  });
  dialog.showModal();
}

function attachRankDialog() {
  const dialog = document.getElementById("rank-guide");
  if (!dialog || dialog.open) return;
  dialog.addEventListener("cancel", (event) => {
    event.preventDefault();
    ui.rankGuideOpen = false;
    render();
  });
  dialog.showModal();
  dialog.querySelector("[data-action=close-rank-guide]")?.focus();
}

function render() {
  updateAuthControls();
  if (!currentUser) {
    view.replaceChildren();
    return;
  }
  updateNavigation();
  const current = route();
  const socialPage = socialRoute(location.hash) ||
    (current === "grupos" ? { page: "grupos" } : null);
  if (socialPage) {
    social ??= socialUi(view, { db: firestore, sdk: firestoreSdk, user: currentUser, escape: escapeHtml, notice: showNotice, denied: recheckSession });
    social.show(location.hash, socialPage);
    return;
  }
  social?.pause();
  const scrollTop = view.querySelector(".workout-list")?.scrollTop;
  view.innerHTML = current === "treino" ? renderTraining()
    : current === "historico" ? renderHistory()
    : current === "corpo" ? renderBody()
    : renderSettings();
  if (current === "treino") view.insertAdjacentHTML("beforeend", renderPickerDialog());
  if (scrollTop) view.querySelector(".workout-list")?.scrollTo(0, scrollTop);
  attachPickerDialog();
  attachRankDialog();
  updateSyncLabel();
}

function makeId() {
  return crypto.randomUUID ? crypto.randomUUID() :
    Date.now().toString(36) + "-" + Math.random().toString(36).slice(2);
}

function selectMuscle(id) {
  if (!MUSCLES.some((muscle) => muscle.id === id)) return;
  update({ ...state, selectedMuscle: id }, null, "muscle-" + id);
}

view.addEventListener("input", (event) => {
  const input = event.target;
  if (historyEdit && input.closest("#history-edit-form") && input.dataset.editIndex !== undefined) {
    const set = historyEdit.sets[Number(input.dataset.editIndex)];
    set[input.name] = input.value;
    if (input.name === "exerciseId") set.pulley = editedPulley(historyEdit.workout, state.history, set.id, set.exerciseId);
    updateHistoryPulleys();
    return;
  }
  if (input.id === "picker-search") {
    ui.pickerSearch = input.value;
    updatePickerOptions();
    return;
  }
  const form = input.closest("#set-form");
  if (form) readSetForm(form);
});

function readSetForm(form) {
  ui.draft = { weight: form.elements.weight.value, repetitions: form.elements.repetitions.value };
  form.querySelector('[type="submit"]').disabled = !draftValid(ui.draft);
  const summary = form.querySelector("#pulley-summary");
  if (summary) summary.textContent = pulleySummary(Number(summary.dataset.pulley), ui.draft.weight);
}

// Leaves any edit and shows the fields for the next set of the open exercise.
function showSetForm(draft = null) {
  ui.draft = draft;
  ui.editSetId = null;
  ui.askPulley = false;
  render();
  focusPulleyQuestion();
  const form = view.querySelector("#set-form");
  form?.scrollIntoView({ block: "nearest" });
  const submit = form?.querySelector('[type="submit"]');
  (submit?.disabled ? form.elements.weight : submit)?.focus({ preventScroll: true });
}

view.addEventListener("submit", (event) => {
  if (event.target.id === "history-edit-form") {
    event.preventDefault();
    void submitHistoryEdit();
    return;
  }
  if (event.target.id !== "set-form") return;
  event.preventDefault();
  if (!state.active) return;
  readSetForm(event.target);
  if (!draftValid(ui.draft)) {
    showNotice("Confirma a carga e introduz repetições inteiras positivas.");
    return;
  }
  const edited = editedSet();
  // Save what the form shows, even if a sync changed the last answer meanwhile.
  const pulley = Number(event.target.querySelector("#pulley-summary")?.dataset.pulley ?? 0);
  const values = { weightKg: parseWeight(ui.draft.weight) / (pulley || 1), repetitions: parseRepetitions(ui.draft.repetitions), ...(pulley && { pulley }) };
  if (!edited && state.active.sets.length >= MAX_WORKOUT_SETS) {
    showNotice("Este treino atingiu o limite de " + MAX_WORKOUT_SETS + " séries.");
    return;
  }
  const sets = edited ? state.active.sets.map((set) => set === edited ? { ...set, ...values } : set)
    : [...state.active.sets, { id: makeId(), exerciseId: state.active.exerciseId, ...values }];
  if (!save({ ...state, active: { ...state.active, sets } })) return;
  if (!edited) delete ui.pulleys[state.active.exerciseId];
  showSetForm();
});

view.addEventListener("click", (event) => {
  const target = event.target.closest("[data-action]");
  if (!target || !view.contains(target)) return;
  const action = target.dataset.action;
  if (action === "open-picker") {
    ui.pickerOpen = true;
    ui.pickerFilter = "ALL";
    ui.pickerSearch = "";
    render();
  } else if (action === "close-picker") {
    closePicker();
  } else if (action === "picker-filter") {
    ui.pickerFilter = target.dataset.filter;
    for (const chip of view.querySelectorAll("[data-filter]")) chip.setAttribute("aria-pressed", chip === target);
    updatePickerOptions();
  } else if (action === "select-exercise") {
    const exerciseId = target.dataset.exerciseId;
    if (!CATALOG.some((exercise) => exercise.id === exerciseId)) return;
    const active = state.active ? { ...state.active, exerciseId }
      : { id: makeId(), startedAt: new Date().toISOString(), sets: [], exerciseId };
    if (save({ ...state, active })) {
      ui.pickerOpen = false;
      showSetForm();
    }
  } else if (action === "step-set") {
    const form = target.closest("form");
    const input = form.elements[target.dataset.field];
    const weight = input.name === "weight";
    const value = (weight ? parseWeight(input.value) : parseRepetitions(input.value)) ?? 0;
    const next = Math.max(weight ? 0 : 1, Math.round((value + Number(target.dataset.step)) * 100) / 100);
    input.value = String(next).replace(".", ",");
    readSetForm(form);
  } else if (action === "edit-set" && state.active) {
    ui.editSetId = ui.editSetId === target.dataset.setId ? null : target.dataset.setId;
    ui.draft = null;
    ui.askPulley = false;
    render();
    view.querySelector("#set-form")?.scrollIntoView({ block: "nearest" });
    focusById(target.dataset.focusId);
  } else if (historyEdit && target.dataset.editIndex !== undefined && ["ask-pulley", "choose-pulley", "cancel-pulley"].includes(action)) {
    const index = Number(target.dataset.editIndex);
    if (action === "choose-pulley") historyEdit.pulleys[historyEdit.sets[index].exerciseId] = Number(target.dataset.ratio);
    historyEdit.askPulley = action === "ask-pulley" ? index : null;
    updateHistoryPulleys();
    if (action === "ask-pulley") focusPulleyQuestion(index);
    else focusById("ask-pulley-" + index);
  } else if (action === "ask-pulley") {
    ui.askPulley = true;
    render();
    view.querySelector(".pulley-question")?.scrollIntoView({ block: "nearest" });
    view.querySelector('.pulley-options [aria-pressed="true"]')?.focus({ preventScroll: true });
  } else if (action === "choose-pulley" && state.active) {
    const pulley = Number(target.dataset.ratio);
    const { exerciseId, sets } = state.active;
    if (setsWithOtherPulley(sets, exerciseId, pulley).length) {
      ui.askPulley = pulley;
      render();
      focusPulleyQuestion();
      return;
    }
    ui.pulleys[exerciseId] = pulley;
    showSetForm(ui.draft);
  } else if (action === "apply-pulley" && state.active) {
    const pulley = ui.askPulley;
    const { exerciseId, sets } = state.active;
    const active = { ...state.active, sets: sets.map((set) => set.exerciseId === exerciseId
      ? { ...set, weightKg: stackWeight(set) / pulley, pulley } : set) };
    if (target.dataset.scope === "all" && !save({ ...state, active })) return;
    ui.pulleys[exerciseId] = pulley;
    showSetForm(ui.draft);
  } else if (action === "cancel-pulley") {
    showSetForm(ui.draft);
  } else if (action === "cancel-set-edit") {
    showSetForm();
  } else if (action === "remove-set" && editedSet()) {
    const active = { ...state.active, sets: state.active.sets.filter((set) => set.id !== ui.editSetId) };
    const pulley = currentPulley();
    if (save({ ...state, active })) {
      if (pulley) ui.pulleys[active.exerciseId] = pulley;
      showSetForm();
    }
  } else if (action === "finish-workout" && state.active?.sets.length) {
    const completed = { ...state.active, completedAt: new Date().toISOString() };
    const history = [completed, ...state.history.filter((workout) => workout.id !== completed.id)];
    if (update({ ...state, active: null, history, selectedWorkoutId: completed.id }, "Treino concluído e guardado.")) {
      ui.pulleys = {};
      location.hash = "#historico";
    }
  } else if (action === "open-history") {
    historyEdit = null;
    update({ ...state, selectedWorkoutId: target.dataset.workoutId }, null, "history-back");
  } else if (action === "history-back") {
    historyEdit = null;
    update({ ...state, selectedWorkoutId: null }, null, "history-list-heading");
  } else if (action === "edit-history") {
    const workout = state.history.find((entry) => entry.id === state.selectedWorkoutId);
    if (!workout) return;
    historyEdit = { workout, saving: false, pulleys: {}, askPulley: null, sets: workout.sets.map((set) =>
      ({ ...set, weight: String(stackWeight(set)), repetitions: String(set.repetitions) })) };
    render();
    view.querySelector("#history-edit-form select")?.focus();
  } else if (action === "cancel-history-edit" && !historyEdit?.saving) {
    historyEdit = null;
    render();
    focusById("edit-history");
  } else if (action === "add-history-set" && historyEdit && !historyEdit.saving) {
    const sets = historyEdit.sets;
    if (sets.length >= MAX_WORKOUT_SETS) {
      showNotice("Este treino atingiu o limite de " + MAX_WORKOUT_SETS + " séries.");
      return;
    }
    const added = { id: makeId(), exerciseId: sets.at(-1).exerciseId, weight: "", repetitions: "" };
    sets.push({ ...added, pulley: editedPulley(historyEdit.workout, state.history, added.id, added.exerciseId) });
    render();
    view.querySelector('input[name="weight"][data-edit-index="' + (sets.length - 1) + '"]')?.focus();
  } else if (action === "remove-history-set" && historyEdit && !historyEdit.saving && historyEdit.sets.length > 1) {
    const index = Number(target.dataset.editIndex);
    historyEdit.sets.splice(index, 1);
    historyEdit.askPulley = null;
    render();
    view.querySelector('select[data-edit-index="' + Math.min(index, historyEdit.sets.length - 1) + '"]')?.focus();
  } else if (action === "body-side") {
    const bodySide = target.dataset.value;
    update({ ...state, bodySide, selectedMuscle: bodySide === "FRONT" ? "CHEST" : "LATS" }, null, "side-" + bodySide);
  } else if (action === "body-figure") {
    const bodyFigure = target.dataset.value;
    if (BODY_FIGURES.includes(bodyFigure) && state.bodyFigure !== bodyFigure) {
      update({ ...state, bodyFigure, bodyFigurePending: true }, null, "figure-" + bodyFigure);
    }
  } else if (action === "retry-sync") {
    connectSync();
    render();
  } else if (action === "import-guest") {
    const guest = guestWorkoutsForAccount(guestWorkspace, state);
    if ((guest.history.length || guest.active) && currentUid) {
      const history = mergeHistory(guest.history, state.history);
      update({ ...state, history, active: state.active ?? guest.active }, "Treinos importados para esta conta.");
    }
  } else if (action === "select-muscle") {
    selectMuscle(target.dataset.muscle);
  } else if (action === "open-rank-guide") {
    ui.rankGuideOpen = true;
    render();
  } else if (action === "close-rank-guide") {
    ui.rankGuideOpen = false;
    render();
  }
});

view.addEventListener("keydown", (event) => {
  const target = event.target.closest('.muscle-region[role="button"]');
  if (target && (event.key === "Enter" || event.key === " ")) {
    event.preventDefault();
    selectMuscle(target.dataset.muscle);
  }
});

document.body.addEventListener("click", (event) => {
  const action = event.target.closest("[data-auth-action]")?.dataset.authAction;
  if (!action || authBusyAction) return;
  if (action === "toggle" && authMode === "code") {
    authBusyAction = "send";
    showAuthError("");
    updateAuthControls();
    void sendCode(pendingUser, sessionCheck, true).catch(() => showAuthError(mfaMessage({})));
  } else if (action === "toggle" || action === "forgot") {
    setAuthMode(action === "forgot" ? "reset" : authMode === "sign-in" ? "register" : "sign-in");
    authEmail.focus();
  } else if (action === "google" && auth) {
    const provider = new authSdk.GoogleAuthProvider();
    provider.setCustomParameters({ prompt: "select_account" });
    void signIn("google", () => authSdk.signInWithPopup(auth, provider));
  } else if (action === "retry") {
    if (pendingUser) void checkSession(pendingUser);
    else void initializeAuthentication();
  } else if (action === "sign-out" && auth) {
    askSignOut();
  }
});

signOutDialog.addEventListener("click", (event) => {
  const choice = event.target.closest("button")?.value;
  if (!choice) return;
  signOutDialog.close();
  if (choice === "confirm") void signOut();
});
// The page can be rendered again while the dialog is open, which replaces the button that opened it.
signOutDialog.addEventListener("close", () => {
  (currentUser ? view.querySelector('[data-auth-action="sign-out"]') : authSignOut)?.focus();
});

authForm.addEventListener("input", () => {
  showAuthError("");
  if (authMode === "sign-in") updateAuthControls();
});

authPasswordToggle.addEventListener("click", () => showPassword(authPassword.type === "password"));
authForm.addEventListener("submit", (event) => {
  event.preventDefault();
  showPassword(false);
  if (!auth || authBusyAction || authSubmit.disabled) return;
  if (authMode === "code") {
    void submitCode();
    return;
  }
  const email = authEmail.value.trim();
  const password = authPassword.value;
  const nick = authNickname.value;
  const figure = authBodyFigure.value;
  if (authMode !== "profile" && (!email || !authEmail.validity.valid)) {
    showAuthError("Introduz um endereço de e-mail válido.");
    authEmail.focus();
    return;
  }
  if (authMode === "register" && password.length < MIN_PASSWORD) {
    showAuthError("Escolhe uma palavra-passe com pelo menos " + MIN_PASSWORD + " caracteres.");
    authPassword.focus();
    return;
  }
  if (["register", "profile"].includes(authMode)) {
    if (!validNickname(nick) || !BODY_FIGURES.includes(figure)) {
      showAuthError(!validNickname(nick) ? "Escolhe um nick de até 40 caracteres, sem espaços." : "Escolhe a figura do corpo.");
      (validNickname(nick) ? authBodyFigure[0] : authNickname).focus();
      return;
    }
    pendingSignup = { nick, figure };
  }
  if (authMode === "profile") openAccount(pendingUser);
  else if (authMode === "reset") void resetPassword(email);
  else if (authMode === "register") void signIn("register", () => authSdk.createUserWithEmailAndPassword(auth, email, password));
  else void signIn("sign-in", () => authSdk.signInWithEmailAndPassword(auth, email, password));
});

window.addEventListener("hashchange", render);
window.addEventListener("storage", (event) => {
  if (!currentUid || storageIssue || event.key !== workoutStorageKey(currentUid)) return;
  try {
    // Read the current value: a queued event can be older than what is stored.
    const saved = parseWorkspace(storage.getItem(event.key));
    const previous = state.active;
    state = { ...state, active: saved.active, history: mergeHistory(state.history, saved.history), bodyFigure: saved.bodyFigure,
      bodyFigurePending: saved.bodyFigurePending };
    activeAdopted(previous);
  } catch {
    return;
  }
  if (route() === "historico" && historyEdit) return;
  const { id, dataset } = document.activeElement ?? {};
  render();
  if (id) document.getElementById(id)?.focus({ preventScroll: true });
  else focusById(dataset?.focusId);
});
window.addEventListener("online", () => {
  if (cloudSync?.readError || cloudSync?.writeError) connectSync();
});
render();

loadBodyRegions()
  .then((data) => { bodyRegions = data; if (route() === "corpo") render(); })
  .catch(() => { bodyRegionsIssue = true; if (route() === "corpo") render(); });

if ("serviceWorker" in navigator) {
  window.addEventListener("load", () => {
    navigator.serviceWorker.register("./service-worker.js", { scope: "./", updateViaCache: "none" }).catch(() => {});
  });
}

void initializeAuthentication();
