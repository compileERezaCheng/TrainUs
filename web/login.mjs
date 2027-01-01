export const MIN_PASSWORD = 8;
const FREE_FAILURES = 3;
const MINUTE = 60000;
const FAILURES_KEY = "trainus.signin.v1";

// Read from the stored token, so it also works offline when the token has expired.
export function sessionOf(user) {
  const payload = user.toJSON().stsTokenManager.accessToken.split(".")[1];
  const claims = JSON.parse(atob(payload.replaceAll("-", "+").replaceAll("_", "/")));
  const provider = claims.firebase?.sign_in_provider;
  const claim = claims.trainusSession;
  const id = provider === "custom" && typeof claim === "string" && /^[a-f0-9]{32}$/.test(claim) ? claim : null;
  // The timestamp only restores the code form. It can never grant access.
  return { id, provider, key: user.uid + ":" + (id ?? claims.auth_time + "_" + provider) };
}

const sessionRef = (sdk, db, user) => sdk.doc(db, "mfaSessions", user.uid, "sessions", sessionOf(user).id);

// False only when the server answers that the session was deleted or expired. Without an answer, this throws.
export async function sessionActive(sdk, db, user) {
  try {
    return (await sdk.getDocFromServer(sessionRef(sdk, db, user))).exists();
  } catch (error) {
    if (error?.code === "permission-denied") return false;
    throw error;
  }
}

// Signing out must also work offline, where the delete never finishes.
export async function revokeSession(sdk, db, user, timeout = 3000) {
  let timer;
  try {
    if (!sessionOf(user).id) return;
    await Promise.race([
      sdk.deleteDoc(sessionRef(sdk, db, user)),
      new Promise((resolve) => { timer = setTimeout(resolve, timeout); }),
    ]);
  } catch {
    // The session still ends after 90 days.
  } finally {
    clearTimeout(timer);
  }
}

export async function exchangeSession(sdk, auth, pending, token) {
  if (typeof token !== "string" || !token) throw new Error("Missing session token.");
  const removeGuard = sdk.beforeAuthStateChanged(auth, (user) => {
    if (user && (auth.currentUser !== pending || user.uid !== pending.uid || !sessionOf(user).id)) {
      throw new Error("Unexpected session.");
    }
  });
  try {
    await sdk.signInWithCustomToken(auth, token);
  } finally {
    removeGuard();
  }
}

export async function mfaRequest(url, body, send = fetch) {
  try {
    // text/plain avoids a CORS preflight, which Apps Script cannot answer.
    const response = await send(url, {
      method: "POST", headers: { "Content-Type": "text/plain" }, body: JSON.stringify(body), signal: AbortSignal.timeout(45000),
    });
    const result = await response.json();
    return typeof result?.ok === "boolean" ? result : { ok: false, error: "internal" };
  } catch {
    return { ok: false, error: "internal" };
  }
}

export function mfaMessage({ error, attemptsLeft, retryAfter }) {
  switch (error) {
    case "wrong-code": return "Código errado. " + (attemptsLeft === 1 ? "Resta 1 tentativa." : "Restam " + attemptsLeft + " tentativas.");
    case "locked": return "Erraste o código três vezes. Pede um novo código.";
    case "expired": return "Este código já não é válido. Pede um novo código.";
    case "too-soon": return "Já pediste um código há pouco. Se não o tens, espera e pede outro.";
    case "quota": return retryAfter ? "Pediste demasiados códigos. Podes pedir outro daqui a " + minutes(retryAfter) + "."
      : "Hoje já não é possível enviar mais códigos. Tenta novamente amanhã.";
    case "invalid-token": return "A sessão já não é válida. Inicia sessão novamente.";
    case "invalid-request": return "Introduz os 6 dígitos do código.";
    case "google-mismatch": return "Não é possível entrar nesta conta com o Google. Usa o e-mail e a palavra-passe.";
    default: return "Não foi possível contactar o serviço de acesso. Verifica a ligação e tenta novamente.";
  }
}

export function minutes(seconds) {
  const count = Math.max(1, Math.ceil(seconds / 60));
  if (count > 120) return Math.ceil(count / 60) + " horas";
  return count + (count === 1 ? " minuto" : " minutos");
}

export function countdown(ms) {
  const seconds = Math.ceil(ms / 1000);
  return Math.floor(seconds / 60) + ":" + String(seconds % 60).padStart(2, "0");
}

function readFailures(storage) {
  try {
    return JSON.parse(storage.getItem(FAILURES_KEY)) ?? {};
  } catch {
    return {};
  }
}

function writeFailures(storage, email, entry, now) {
  const saved = { ...readFailures(storage), [email.trim().toLowerCase()]: entry };
  const recent = Object.entries(saved).filter(([, value]) => value && value.until > now - 24 * 60 * MINUTE);
  try {
    if (recent.length) storage.setItem(FAILURES_KEY, JSON.stringify(Object.fromEntries(recent)));
    else storage.removeItem(FAILURES_KEY);
  } catch {
    // Without storage the server limits still apply.
  }
}

export function signInWait(storage, email, now = Date.now()) {
  const entry = readFailures(storage)[email.trim().toLowerCase()];
  // The upper limit covers a clock that was moved back.
  return entry?.failures >= FREE_FAILURES ? Math.min(15 * MINUTE, Math.max(0, entry.until - now)) : 0;
}

export function signInFailed(storage, email, now = Date.now()) {
  const failures = (readFailures(storage)[email.trim().toLowerCase()]?.failures ?? 0) + 1;
  const wait = failures < FREE_FAILURES ? 0 : Math.min(15, 2 ** (failures - FREE_FAILURES)) * MINUTE;
  writeFailures(storage, email, { failures, until: now + wait }, now);
}

export function signInSucceeded(storage, email, now = Date.now()) {
  writeFailures(storage, email, null, now);
}
