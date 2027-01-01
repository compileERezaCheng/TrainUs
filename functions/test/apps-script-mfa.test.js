const assert = require("node:assert/strict");
const { randomUUID } = require("node:crypto");
const { test } = require("node:test");
const { deleteApp, initializeApp } = require("firebase-admin/app");
const { getFirestore, Timestamp } = require("firebase-admin/firestore");
const { localSigner, memoryCache, runMfaScript, startMfaServer } = require("./mfa-server");

const projectId = "demo-trainus";
const minute = 60_000;

async function authRequest(method, body) {
  const response = await fetch(`http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/accounts:${method}?key=test`, {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ returnSecureToken: true, ...body }),
  });
  assert.equal(response.status, 200);
  return response.json();
}

const googleSignIn = ({ sub = randomUUID(), email, idToken }) => authRequest("signInWithIdp", {
  requestUri: "http://localhost", ...(idToken && { idToken }),
  postBody: `providerId=google.com&id_token=${encodeURIComponent(JSON.stringify({ sub, email, email_verified: true }))}`,
});

async function adminRequest(method, body) {
  const response = await fetch(
    `http://127.0.0.1:9099/identitytoolkit.googleapis.com/v1/projects/${projectId}/accounts:${method}`, {
      method: "POST", headers: { Authorization: "Bearer owner", "Content-Type": "application/json" },
      body: JSON.stringify(body),
    });
  assert.equal(response.status, 200);
  return response.json();
}

const updateAccount = (localId, changes) => adminRequest("update", { localId, ...changes });

// Changing the email revokes the account's tokens, so they cannot be used for this.
const accountOf = async idToken => (await adminRequest("lookup", { localId: [claimsOf(idToken).sub] })).users[0];

const claimsOf = idToken => JSON.parse(Buffer.from(idToken.split(".")[1], "base64url"));
const sessionId = idToken => {
  const { auth_time, firebase } = claimsOf(idToken);
  return `${auth_time}_${firebase.sign_in_provider}`;
};
const unsignedToken = claims =>
  [{ alg: "none", typ: "JWT" }, claims].map(part => Buffer.from(JSON.stringify(part)).toString("base64url")).join(".") + ".";
const wrong = code => String((Number(code) + 1) % 1000000).padStart(6, "0");

async function service(t, options = {}) {
  assert.equal(process.env.FIRESTORE_EMULATOR_HOST, "127.0.0.1:8080");
  const app = initializeApp({ projectId }, randomUUID());
  t.after(() => deleteApp(app));
  const emails = [];
  const server = await startMfaServer({ port: 0, onEmail: email => emails.push(email), ...options });
  t.after(() => server.close());
  const post = async body => {
    const response = await fetch(server.url, {
      method: "POST", headers: { "Content-Type": "text/plain" },
      body: typeof body === "string" ? body : JSON.stringify(body),
    });
    assert.equal(response.status, 200);
    assert.equal(response.headers.get("access-control-allow-origin"), "*");
    return response.json();
  };
  const email = `${randomUUID()}@trainus.test`;
  const { idToken, localId: uid } = await authRequest("signUp", { email, password: "local-test-123" });
  const db = getFirestore(app);
  const login = db.doc(`loginCodes/${uid}`);
  const usage = db.doc("mfaUsage/newAccounts");
  await usage.delete();
  return {
    run: server.run, usage,
    db, email, emails, idToken, login, post, uid,
    authTime: claimsOf(idToken).auth_time,
    session: db.doc(`mfaSessions/${uid}/sessions/${sessionId(idToken)}`),
    lastCode: () => emails.at(-1).body.match(/[0-9]{6}/)[0],
    send: (token = idToken) => post({ action: "send", idToken: token }),
    verify: (code, token = idToken) => post({ action: "verify", idToken: token, code }),
    // Moves earlier sends into the past, which is how the tests let time go by.
    age: async ms => login.update({ sends: (await login.get()).get("sends").map(sentAt => sentAt - ms) }),
  };
}

test("only one of two same-second password sessions can redeem the same code", async t => {
  const { idToken, send, verify, lastCode } = await service(t);
  // The emulator accepts a distinct token with the same uid, provider and auth_time.
  const peer = unsignedToken({ ...claimsOf(idToken), jti: randomUUID() });
  await send();
  const code = lastCode();
  const results = await Promise.all([verify(code), verify(code, peer)]);
  assert.equal(results.filter(result => result.verified && result.customToken).length, 1);
  assert.deepEqual(results.find(result => !result.ok), { ok: false, error: "expired" });
  assert.equal((await send(peer)).ok, false);
});

test("a correct code verifies only the session that asked for it and works once", async t => {
  const { db, email, emails, idToken, lastCode, login, post, send, session, uid, verify } = await service(t);
  assert.deepEqual(await verify("123456"), { ok: false, error: "expired" });
  assert.deepEqual(await send(), {
    ok: true, verified: false, sentTo: `${email[0]}***@trainus.test`, attemptsLeft: 3, expiresIn: 600, retryAfter: 60,
  });
  assert.equal(emails[0].to, email);
  const code = lastCode();
  assert.equal(emails[0].subject, "Your TrainUs sign-in code");
  assert.ok(emails[0].htmlBody.includes(`>${code}<`));
  assert.ok(!emails[0].htmlBody.includes(email));
  assert.ok(!JSON.stringify((await login.get()).data()).includes(code));

  const otherSession = unsignedToken({ ...claimsOf(idToken), auth_time: claimsOf(idToken).auth_time + 5 });
  assert.deepEqual(await verify(code, otherSession), { ok: false, error: "expired" });
  for (const bad of ["12345", "1234567", 123456, undefined]) {
    assert.deepEqual(await verify(bad), { ok: false, error: "invalid-request" });
  }
  assert.equal((await login.get()).get("attempts"), 0);

  const { customToken } = await verify(code);
  const exchanged = await authRequest("signInWithCustomToken", { token: customToken });
  const claims = claimsOf(exchanged.idToken);
  assert.equal(claims.sub, uid);
  assert.equal(claims.firebase.sign_in_provider, "custom");
  assert.match(claims.trainusSession, /^[a-f0-9]{32}$/);
  assert.ok((await db.doc(`mfaSessions/${uid}/sessions/${claims.trainusSession}`).get()).exists);
  assert.equal((await session.get()).exists, false);
  assert.equal((await login.get()).get("codeHash"), "");
  assert.equal((await db.doc(`mfaSessions/${uid}`).get()).get("email"), email);
  assert.deepEqual(await verify(code), { ok: false, error: "expired" });
  assert.equal(emails.length, 1);
  assert.deepEqual(await post("not json"), { ok: false, error: "invalid-request" });
  assert.deepEqual(await post({ action: "other", idToken }), { ok: false, error: "invalid-request" });
});

test("three wrong attempts invalidate the code", async t => {
  const { age, lastCode, send, verify } = await service(t);
  await send();
  const code = lastCode();
  assert.deepEqual(await verify(wrong(code)), { ok: false, error: "wrong-code", attemptsLeft: 2 });
  assert.deepEqual(await verify(wrong(code)), { ok: false, error: "wrong-code", attemptsLeft: 1 });
  assert.deepEqual(await verify(wrong(code)), { ok: false, error: "locked", attemptsLeft: 0 });
  assert.deepEqual(await verify(code), { ok: false, error: "locked", attemptsLeft: 0 });
  await age(2 * minute);
  await send();
  assert.equal((await verify(lastCode())).verified, true);
});

test("parallel guesses never exceed three attempts and parallel sends email one code", async t => {
  const { emails, lastCode, login, send, verify } = await service(t);
  const sends = await Promise.all(Array.from({ length: 6 }, () => send()));
  assert.equal(sends.filter(result => result.ok).length, 1);
  assert.equal(sends.filter(result => result.error === "too-soon").length, 5);
  assert.equal(emails.length, 1);

  const code = lastCode();
  const guesses = await Promise.all(Array.from({ length: 12 }, () => verify(wrong(code))));
  assert.deepEqual(guesses.filter(result => result.error === "wrong-code").map(result => result.attemptsLeft).sort(), [1, 2]);
  assert.equal(guesses.filter(result => result.error === "locked").length, 10);
  assert.equal((await login.get()).get("attempts"), 3);
  assert.deepEqual(await verify(code), { ok: false, error: "locked", attemptsLeft: 0 });
});

test("codes expire and old login documents are deleted", async t => {
  const { db, lastCode, login, send, verify } = await service(t);
  const stale = db.doc(`loginCodes/${randomUUID()}`);
  await stale.set({ expireAt: Timestamp.fromMillis(Date.now() - 1) });
  await send();
  assert.equal((await stale.get()).exists, false);
  const saved = await login.get();
  const lifetime = saved.get("codeExpireAt").toMillis() - saved.get("sends")[0];
  assert.equal(lifetime, 10 * minute);
  await login.update({ codeExpireAt: Timestamp.fromMillis(Date.now()) });
  assert.deepEqual(await verify(lastCode()), { ok: false, error: "expired" });
});

test("sends wait a minute and stop at five per hour", async t => {
  const { age, emails, send, verify, lastCode } = await service(t);
  await send();
  const first = lastCode();
  const early = await send();
  assert.equal(early.error, "too-soon");
  assert.ok(early.retryAfter > 50 && early.retryAfter <= 60);
  for (let sent = 2; sent <= 5; sent++) {
    await age(minute);
    assert.equal((await send()).ok, true);
  }
  if (first !== lastCode()) assert.equal((await verify(first)).error, "wrong-code");
  await age(minute);
  const capped = await send();
  assert.equal(capped.error, "quota");
  assert.ok(capped.retryAfter > 54 * 60 && capped.retryAfter <= 55 * 60);
  assert.equal(emails.length, 5);
  await age(55 * minute);
  assert.equal((await send()).ok, true);
});

test("an account cannot send more than ten codes in 24 hours", async t => {
  const { age, emails, login, send } = await service(t);
  for (let sent = 1; sent <= 10; sent++) {
    assert.equal((await send()).ok, true);
    await age(20 * minute);
  }
  const saved = await login.get();
  assert.ok(saved.get("expireAt").toMillis() > Date.now() + 23 * 60 * minute);
  // The first send was 200 minutes ago.
  const capped = await send();
  assert.equal(capped.error, "quota");
  assert.ok(capped.retryAfter > 1239 * 60 && capped.retryAfter <= 1240 * 60);
  assert.equal(emails.length, 10);
  await age(1240 * minute);
  assert.equal((await send()).ok, true);
});

test("later codes go to the first verified address after an email change", async t => {
  const { age, email, emails, idToken, lastCode, send, verify } = await service(t);
  await send();
  await verify(lastCode());
  await age(2 * minute);
  const claims = claimsOf(idToken);
  const changed = unsignedToken({ ...claims, email: "attacker@trainus.test", auth_time: claims.auth_time + 5 });
  assert.equal((await send(changed)).sentTo, `${email[0]}***@trainus.test`);
  assert.equal(emails.at(-1).to, email);
});

test("a new Google account is verified without an email", async t => {
  const { db, emails, login, send, verify } = await service(t);
  const email = `${randomUUID()}@trainus.test`;
  const { idToken, localId } = await googleSignIn({ email });
  assert.equal(claimsOf(idToken).firebase.sign_in_provider, "google.com");
  assert.deepEqual(await verify("123456", idToken), { ok: false, error: "expired" });

  const results = await Promise.all([send(idToken), send(idToken), send(idToken)]);
  const ids = results.map(result => claimsOf(result.customToken).claims.trainusSession);
  assert.equal(new Set(ids).size, results.length);
  for (const id of ids) assert.ok((await db.doc(`mfaSessions/${localId}/sessions/${id}`).get()).exists);
  assert.equal((await db.doc(`mfaSessions/${localId}`).get()).get("email"), email);
  assert.equal((await verify("123456", idToken)).ok, false);
  assert.equal((await login.get()).exists, false);
  assert.equal(emails.length, 0);
});

test("someone with only the password cannot get in by linking their own Google account", async t => {
  const mismatch = { ok: false, error: "google-mismatch" };
  for (const alreadyVerified of [false, true]) {
    const { db, emails, email, idToken, lastCode, send, uid, verify } = await service(t);
    if (alreadyVerified) {
      await send();
      await verify(lastCode());
    }
    const sent = emails.length;
    const attacker = { sub: randomUUID(), email: `attacker-${randomUUID()}@trainus.test` };
    await googleSignIn({ ...attacker, idToken });
    const google = await googleSignIn(attacker);
    assert.equal(google.localId, uid);
    const claims = claimsOf(google.idToken);
    assert.equal(claims.firebase.sign_in_provider, "google.com");
    assert.deepEqual(await send(google.idToken), mismatch);
    assert.equal((await verify("123456", google.idToken)).ok, false);
    if (alreadyVerified) {
      // Moving the account to the attacker's email does not help, because the verified one is kept.
      await updateAccount(uid, { email: attacker.email, emailVerified: true });
      assert.deepEqual(await send(google.idToken), mismatch);
    }
    const read = await fetch(
      `http://127.0.0.1:8080/v1/projects/${projectId}/databases/(default)/documents/profileDirectory/${uid}`,
      { headers: { Authorization: `Bearer ${google.idToken}` } });
    assert.equal(read.status, 403);
    assert.equal(emails.length, sent);
    if (alreadyVerified) assert.equal((await db.doc(`mfaSessions/${uid}`).get()).get("email"), email);
  }
});

test("a linked Google account with the account's own email is accepted", async t => {
  const { email, emails, idToken, lastCode, send, uid, verify } = await service(t);
  await send();
  await verify(lastCode());
  await new Promise(resolve => setTimeout(resolve, 1100));
  const own = { sub: randomUUID(), email };
  await googleSignIn({ ...own, idToken });
  const google = await googleSignIn(own);
  assert.equal(google.localId, uid);
  const claims = claimsOf(google.idToken);

  const identities = { ...claims.firebase.identities, "google.com": ["another-google-account"] };
  const unlinked = unsignedToken({ ...claims, firebase: { ...claims.firebase, identities } });
  assert.deepEqual(await send(unlinked), { ok: false, error: "google-mismatch" });
  await updateAccount(uid, { email: `${randomUUID()}@trainus.test` });
  assert.equal((await send(google.idToken)).verified, true);
  assert.equal(emails.length, 1);
});

test("a Google account with an unverified email is refused", async t => {
  const { send } = await service(t);
  const { idToken, localId } = await googleSignIn({ email: `${randomUUID()}@trainus.test` });
  await updateAccount(localId, { emailVerified: false });
  assert.deepEqual(await send(idToken), { ok: false, error: "google-mismatch" });
});

test("the code does not confirm an email the account changed to", async t => {
  const { idToken, lastCode, send, uid, verify } = await service(t);
  await send();
  await updateAccount(uid, { email: `${randomUUID()}@trainus.test` });
  assert.equal((await verify(lastCode())).verified, true);
  assert.equal((await accountOf(idToken)).emailVerified, false);
});

test("a code sent to another address does not verify after the account is pinned", async t => {
  const { age, db, email, emails, idToken, lastCode, run, send, uid, verify } = await service(t);
  await send(unsignedToken({ ...claimsOf(idToken), email: "attacker@trainus.test" }));
  assert.equal(emails[0].to, "attacker@trainus.test");
  await run("pinExistingAccounts");
  assert.deepEqual(await verify(lastCode()), { ok: false, error: "expired" });
  assert.equal((await db.doc(`mfaSessions/${uid}`).get()).get("email"), email);
  await age(minute);
  await send();
  assert.equal(emails[1].to, email);
  assert.equal((await verify(lastCode())).verified, true);
});

test("only a fresh code can confirm the email again", async t => {
  const { age, idToken, lastCode, send, uid, verify } = await service(t);
  await send();
  const code = lastCode();
  await verify(code);
  await updateAccount(uid, { emailVerified: false });
  assert.equal((await verify(code)).ok, false);
  assert.equal((await accountOf(idToken)).emailVerified, false);
  await age(minute);
  await send();
  await verify(lastCode());
  assert.equal((await accountOf(idToken)).emailVerified, true);
});

test("a session only counts for the provider that verified it", async t => {
  const { emails, idToken, lastCode, send, verify } = await service(t);
  const claims = claimsOf(idToken);
  const google = unsignedToken({ ...claims, firebase: {
    sign_in_provider: "google.com", identities: { "google.com": ["attacker"] },
  } });
  await send();
  assert.deepEqual(await verify(lastCode(), google), { ok: false, error: "expired" });
  await verify(lastCode());
  assert.deepEqual(await send(google), { ok: false, error: "google-mismatch" });
  assert.equal(emails.length, 1);
});

test("pinning keeps the first email of existing accounts and never replaces a pin", async t => {
  const { db, email, emails, idToken, run, send, uid } = await service(t);
  const verified = await authRequest("signUp", { email: `${randomUUID()}@trainus.test`, password: "local-test-123" });
  await db.doc(`mfaSessions/${verified.localId}`).set({ email: "first@trainus.test" });
  await run("pinExistingAccounts");
  const changed = `attacker-${randomUUID()}@trainus.test`;
  await updateAccount(uid, { email: changed });
  await run("pinExistingAccounts");
  assert.deepEqual((await db.doc(`mfaSessions/${uid}`).get()).data(), { email });
  assert.deepEqual((await db.doc(`mfaSessions/${verified.localId}`).get()).data(), { email: "first@trainus.test" });
  await send(unsignedToken({ ...claimsOf(idToken), email: changed }));
  assert.equal(emails[0].to, email);
});

test("pinning reads every page and skips accounts without an email", () => {
  const pages = { "": { users: [{ localId: "a", email: "a@x" }, { localId: "b" }], nextPageToken: "n/2" },
    "n/2": { users: [{ localId: "c", email: "c@x" }, { localId: "d", email: "d@x" }] } };
  const pinned = [];
  runMfaScript(null, { run: "pinExistingAccounts", fetch(url, { payload }) {
    const body = payload && JSON.parse(payload);
    let result = {};
    if (url.includes("accounts:batchGet")) result = pages[new URL(url).searchParams.get("nextPageToken")];
    else if (url.endsWith("documents:batchGet")) {
      result = body.documents.map(name => name.endsWith("/d") ? { found: { name } } : { missing: name });
    } else {
      for (const { update, currentDocument } of body.writes) {
        assert.equal(currentDocument.exists, false);
        pinned.push([update.name.split("/").at(-1), update.fields.email.stringValue]);
      }
    }
    return { status: 200, text: JSON.stringify(result) };
  } });
  assert.deepEqual(pinned, [["a", "a@x"], ["c", "c@x"]]);
});

test("only accounts without a pinned email use the limited emails for new accounts", async t => {
  const quota = { ok: false, error: "quota" };
  const empty = await service(t, { mailQuota: 0 });
  await empty.run("pinExistingAccounts");
  assert.deepEqual(await empty.send(), quota);
  assert.equal((await empty.login.get()).exists, false);

  const low = await service(t, { mailQuota: 50 });
  assert.deepEqual(await low.send(), quota);
  assert.equal((await low.usage.get()).exists, false);
  await low.run("pinExistingAccounts");
  assert.equal((await low.send()).ok, true);
  assert.equal((await low.usage.get()).exists, false);

  // A first verification also takes the account out of the limited part.
  const verified = await service(t, { mailQuota: 51 });
  await verified.send();
  await verified.verify(verified.lastCode());
  await verified.usage.update({ count: 40 });
  await verified.age(minute);
  assert.equal((await verified.send()).ok, true);
  assert.equal((await verified.usage.get()).get("count"), 40);
  // Older versions of pinExistingAccounts also wrote this field.
  await verified.db.doc(`mfaSessions/${verified.uid}`).update({ existing: true });
  await verified.age(minute);
  assert.equal((await verified.send()).ok, true);

  const [first, second] = [await service(t), await service(t)];
  const day = new Date().toISOString().slice(0, 10);
  await first.usage.set({ day, count: 39 });
  const results = await Promise.all([first.send(), second.send()]);
  assert.deepEqual(results.map(result => result.ok).sort(), [false, true]);
  assert.deepEqual(results.find(result => !result.ok), quota);
  assert.equal((await first.usage.get()).get("count"), 40);
  const blocked = results[0].ok ? second : first;
  await blocked.usage.set({ day: "2000-01-01", count: 40 });
  assert.equal((await blocked.send()).ok, true);
  assert.equal((await blocked.usage.get()).get("count"), 1);
});

test("rejects tokens that are not current password or Google sign-ins for this project", async t => {
  const { emails, idToken, send } = await service(t);
  const claims = claimsOf(idToken);
  const tokens = {
    missing: null, garbage: "garbage",
    provider: unsignedToken({ ...claims, firebase: { ...claims.firebase, sign_in_provider: "anonymous" } }),
    "bad payload": "a.b.c",
    expired: unsignedToken({ ...claims, exp: Math.floor(Date.now() / 1000) - 1 }),
    project: unsignedToken({ ...claims, aud: "other-project" }),
    issuer: unsignedToken({ ...claims, iss: "https://securetoken.google.com/other-project" }),
    path: unsignedToken({ ...claims, sub: "../loginCodes/x" }),
    "no auth_time": unsignedToken({ ...claims, auth_time: undefined }),
    "no email": unsignedToken({ ...claims, email: undefined }),
  };
  for (const [name, token] of Object.entries(tokens)) {
    assert.deepEqual(await send(token), { ok: false, error: "invalid-token" }, name);
  }
  assert.equal(emails.length, 0);

  const signer = localSigner();
  const signedToken = signer.sign(idToken);
  const answer = (status, action = "send") => {
    const requests = [];
    const result = JSON.parse(runMfaScript(JSON.stringify({ action, idToken: signedToken, code: "123456" }), {
      fetch: (url, options) => {
        if (url.includes("/jwk/")) return { status: 200, text: JSON.stringify({ keys: [signer.jwk] }) };
        requests.push(options.headers.Authorization);
        return { status, text: "{}" };
      },
      sendEmail: () => assert.fail("No email expected."),
    }));
    assert.deepEqual(requests, [`Bearer ${signedToken}`]);
    return result;
  };
  for (const status of [401, 403]) {
    assert.deepEqual(answer(status), { ok: false, error: "invalid-token" });
    assert.deepEqual(answer(status, "verify"), { ok: false, error: "invalid-token" });
  }
  assert.deepEqual(answer(503), { ok: false, error: "internal" });
});

function offlineService({ keys, uid = randomUUID(), provider = "password", googleId }) {
  const requests = { keys: 0, other: 0 };
  const cache = memoryCache();
  const now = Math.floor(Date.now() / 1000);
  const claims = {
    aud: projectId, iss: `https://securetoken.google.com/${projectId}`, sub: uid, exp: now + 3600, auth_time: now,
    email: "a@trainus.test", firebase: { sign_in_provider: provider, identities: { "google.com": [googleId] } },
  };
  // A 403 from Firestore ends the request, so "other" counts the tokens that got past the local checks.
  const send = idToken => JSON.parse(runMfaScript(JSON.stringify({ action: "send", idToken }), {
    cache, sendEmail: () => assert.fail("No email expected."),
    fetch(url) {
      if (!url.includes("/jwk/")) {
        requests.other++;
        return { status: 403, text: "{}" };
      }
      requests.keys++;
      const found = keys();
      return found ? { status: 200, text: JSON.stringify({ keys: found }), headers: { "cache-control": "max-age=20000" } }
        : { status: 503, text: "" };
    },
  }));
  return { cache, claims, requests, send };
}

test("forged tokens are refused without a request for each one", t => {
  const signer = localSigner();
  const { claims, requests, send } = offlineService({ keys: () => [signer.jwk] });
  const valid = signer.sign(claims);
  const [header, payload, signature] = valid.split(".");
  const changed = Buffer.from(JSON.stringify({ ...claims, sub: "victim" })).toString("base64url");
  const flipped = Buffer.from(signature, "base64url");
  flipped[100] ^= 1;
  const number = BigInt(`0x${Buffer.from(signature, "base64url").toString("hex")}`);
  const modulus = BigInt(`0x${Buffer.from(signer.jwk.n, "base64url").toString("hex")}`);
  const sized = value => Buffer.from(value.toString(16).padStart(512, "0"), "hex").toString("base64url");
  const forged = {
    "alg none": unsignedToken(claims),
    "alg none with a signature": [Buffer.from('{"alg":"none","kid":"local"}').toString("base64url"), payload, signature].join("."),
    "another algorithm": signer.sign(claims, { alg: "HS256" }),
    "another key": localSigner().sign(claims),
    "changed claims": [header, changed, signature].join("."),
    "changed signature": [header, payload, flipped.toString("base64url")].join("."),
    "short signature": [header, payload, signature.slice(0, 340)].join("."),
    "long signature": [header, payload, Buffer.concat([Buffer.alloc(1), Buffer.from(signature, "base64url")]).toString("base64url")].join("."),
    zero: [header, payload, sized(0n)].join("."), one: [header, payload, sized(1n)].join("."),
    "signature not below the modulus": [header, payload, sized(modulus)].join("."),
    "no key ID": signer.sign(claims, { kid: undefined }),
    "inherited key ID": signer.sign(claims, { kid: "constructor" }),
  };
  if (number + modulus < 2n ** 2048n) forged["equivalent signature"] = [header, payload, sized(number + modulus)].join(".");
  for (const [name, token] of Object.entries(forged)) {
    assert.deepEqual(send(token), { ok: false, error: "invalid-token" }, name);
  }
  for (let i = 0; i < 20; i++) send(signer.sign(claims, { kid: randomUUID() }));
  assert.deepEqual(requests, { keys: 1, other: 0 });
  send(valid);
  assert.deepEqual(requests, { keys: 1, other: 1 });
});

test("a rotated key is found after the cooldown and a failed key request is not repeated", t => {
  t.mock.timers.enable({ apis: ["Date"], now: Date.now() });
  const [old, rotated] = [localSigner("old"), localSigner("rotated")];
  let keys = null;
  const { claims, requests, send } = offlineService({ keys: () => keys });
  for (let i = 0; i < 3; i++) assert.equal(send(old.sign(claims)).error, "internal");
  assert.deepEqual(requests, { keys: 1, other: 0 });

  keys = [old.jwk];
  t.mock.timers.tick(minute);
  send(old.sign(claims));
  assert.deepEqual(requests, { keys: 2, other: 1 });
  keys = [old.jwk, rotated.jwk];
  send(rotated.sign(claims));
  assert.deepEqual(requests, { keys: 2, other: 1 });
  t.mock.timers.tick(5 * minute);
  send(rotated.sign(claims));
  send(old.sign(claims));
  assert.deepEqual(requests, { keys: 3, other: 3 });
});

test("keys dropped from the cache are fetched again, but not for each request", () => {
  const signer = localSigner();
  const { cache, claims, requests, send } = offlineService({ keys: () => [signer.jwk] });
  const drop = () => cache.put("trainus.signingKeys", null, 1);
  const valid = signer.sign(claims);
  send(valid);
  drop();
  send(valid);
  assert.deepEqual(requests, { keys: 2, other: 2 });
  for (let i = 0; i < 2; i++) {
    drop();
    assert.equal(send(signer.sign(claims, { kid: randomUUID() })).error, "internal");
  }
  assert.deepEqual(requests, { keys: 2, other: 2 });
});

test("signed requests are limited per account, provider and linked Google account", t => {
  t.mock.timers.enable({ apis: ["Date"], now: Date.now() });
  const signer = localSigner();
  const { claims, requests, send } = offlineService({ keys: () => [signer.jwk], provider: "google.com", googleId: "intruder" });
  const intruder = signer.sign(claims);
  for (let i = 0; i < 30; i++) assert.equal(send(intruder).error, "invalid-token");
  assert.equal(requests.other, 30);
  assert.deepEqual(send(intruder), { ok: false, error: "quota", retryAfter: 3600 });
  assert.equal(requests.other, 30);

  const others = [
    { ...claims, sub: randomUUID() },
    { ...claims, firebase: { ...claims.firebase, identities: { "google.com": ["owner"] } } },
    { ...claims, firebase: { ...claims.firebase, sign_in_provider: "password" } },
  ];
  for (const other of others) assert.equal(send(signer.sign(other)).error, "invalid-token");
  assert.equal(requests.other, 33);
  t.mock.timers.tick(60 * minute);
  assert.equal(send(intruder).error, "invalid-token");
});
