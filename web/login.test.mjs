import assert from "node:assert/strict";
import { test } from "node:test";
import { countdown, exchangeSession, mfaMessage, mfaRequest, revokeSession, sessionActive, sessionOf, signInFailed, signInSucceeded, signInWait } from "./login.mjs";

function memoryStorage() {
  const items = new Map();
  return { getItem: (key) => items.get(key) ?? null, setItem: (key, value) => items.set(key, value), removeItem: (key) => items.delete(key), items };
}

test("the third failed sign-in starts a wait that doubles up to 15 minutes", () => {
  const storage = memoryStorage();
  const email = "Ana@Exemplo.pt";
  let now = Date.parse("2026-12-31T10:00:00Z");
  const waits = [];
  for (let attempt = 0; attempt < 8; attempt += 1) {
    signInFailed(storage, email, now);
    const wait = signInWait(storage, " ana@exemplo.pt ", now);
    waits.push(wait / 60000);
    now += wait;
    assert.equal(signInWait(storage, email, now), 0);
  }
  assert.deepEqual(waits, [0, 0, 1, 2, 4, 8, 15, 15]);
  assert.equal(signInWait(storage, "rui@exemplo.pt", now), 0);
  signInSucceeded(storage, email, now);
  assert.equal(storage.items.size, 0);
  signInFailed(storage, email, now);
  assert.equal(signInWait(storage, email, now), 0);
  assert.doesNotThrow(() => signInFailed(null, email, now));
  assert.equal(signInWait(null, email, now), 0);
});

test("requests to the code service avoid a preflight and never throw", async () => {
  let sent;
  const answer = (text) => async (url, options) => { sent = { url, ...options }; return new Response(text, { status: 500 }); };
  const verified = { ok: true, verified: true, customToken: "signed" };
  assert.deepEqual(await mfaRequest("https://mfa.test", { action: "send", idToken: "t" }, answer(JSON.stringify(verified))), verified);
  assert.deepEqual([sent.method, sent.headers, sent.body], ["POST", { "Content-Type": "text/plain" }, '{"action":"send","idToken":"t"}']);
  const internal = { ok: false, error: "internal" };
  assert.deepEqual(await mfaRequest("https://mfa.test", {}, answer("<html>")), internal);
  assert.deepEqual(await mfaRequest("https://mfa.test", {}, answer("null")), internal);
  assert.deepEqual(await mfaRequest("https://mfa.test", {}, async () => { throw new TypeError("offline"); }), internal);
});

test("messages show the attempts and time left", () => {
  assert.match(mfaMessage({ error: "wrong-code", attemptsLeft: 2 }), /Restam 2 tentativas/);
  assert.match(mfaMessage({ error: "wrong-code", attemptsLeft: 1 }), /Resta 1 tentativa/);
  assert.match(mfaMessage({ error: "quota", retryAfter: 601 }), /11 minutos/);
  assert.match(mfaMessage({ error: "quota", retryAfter: 20 * 3600 + 1 }), /21 horas/);
  assert.match(mfaMessage({ error: "quota" }), /amanhã/);
  assert.equal(countdown(59001), "1:00");
  assert.equal(countdown(9000), "0:09");
});

function user(provider, trainusSession, uid = "u1") {
  const claims = { name: "Zé ?>", auth_time: 123, firebase: { sign_in_provider: provider }, trainusSession };
  return { uid, toJSON: () => ({ stsTokenManager: { accessToken: "x." + Buffer.from(JSON.stringify(claims)).toString("base64url") + ".x" } }) };
}

test("only custom tokens with a valid session claim can reuse a verified session", () => {
  const id = "0123456789abcdef".repeat(2);
  const verified = sessionOf(user("custom", id));
  assert.equal(verified.id, id);
  assert.notEqual(verified.key, sessionOf(user("custom", "a".repeat(32))).key);
  assert.notEqual(verified.key, sessionOf(user("custom", id, "u2")).key);
  for (const raw of [user("password"), user("password", id), user("google.com", id),
    user("custom"), user("custom", [id]), user("custom", id.toUpperCase()), user("custom", id + "/")]) {
    assert.equal(sessionOf(raw).id, null);
    assert.notEqual(sessionOf(raw).key, verified.key);
  }
  assert.equal(sessionOf(user("google.com")).provider, "google.com");
});

test("only an answer from the server ends a session", async () => {
  const account = user("custom", "a".repeat(32));
  const read = (answer) => ({ doc: (_, ...path) => path.join("/"), getDocFromServer: answer });
  const path = "mfaSessions/u1/sessions/" + "a".repeat(32);
  assert.equal(await sessionActive(read(async (ref) => ({ exists: () => ref === path })), null, account), true);
  assert.equal(await sessionActive(read(async () => ({ exists: () => false })), null, account), false);
  assert.equal(await sessionActive(read(async () => { throw { code: "permission-denied" }; }), null, account), false);
  await assert.rejects(sessionActive(read(async () => { throw { code: "unavailable" }; }), null, account), { code: "unavailable" });
});

test("signing out deletes the current session and never waits for a missing connection", async () => {
  const id = "a".repeat(32);
  const deleted = [];
  const sdk = (answer) => ({ doc: (_, ...path) => path.join("/"), deleteDoc: (path) => { deleted.push(path); return answer(); } });
  await revokeSession(sdk(async () => {}), null, user("custom", id));
  await revokeSession(sdk(() => new Promise(() => {})), null, user("custom", id), 10);
  await revokeSession(sdk(async () => { throw { code: "permission-denied" }; }), null, user("custom", id));
  assert.deepEqual(deleted, Array(3).fill("mfaSessions/u1/sessions/" + id));
  await revokeSession(sdk(assert.fail), null, user("password"));
});

test("the exchange blocks mismatched identities before Firebase persists them", async () => {
  const pending = user("password");
  const auth = { currentUser: pending };
  const id = "a".repeat(32);
  const tokens = { wrong: user("custom", id, "u2"), raw: user("password", id), missing: user("custom"), valid: user("custom", id) };
  let guard;
  const sdk = {
    beforeAuthStateChanged(_, check) {
      guard = check;
      return () => { guard = null; };
    },
    async signInWithCustomToken(_, token) {
      guard(tokens[token]);
      auth.currentUser = tokens[token];
    },
  };
  for (const token of ["wrong", "raw", "missing", undefined]) {
    await assert.rejects(exchangeSession(sdk, auth, pending, token));
    assert.equal(auth.currentUser, pending);
    assert.equal(guard, null);
  }
  await exchangeSession(sdk, auth, pending, "valid");
  assert.equal(auth.currentUser, tokens.valid);
  assert.equal(guard, null);
});
