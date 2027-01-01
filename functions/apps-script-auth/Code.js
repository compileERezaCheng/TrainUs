const projectId = "train-us-beta";
const documents = `projects/${projectId}/databases/(default)/documents`;
const firestore = `https://firestore.googleapis.com/v1/${documents}`;
const authAccounts = `https://identitytoolkit.googleapis.com/v1/projects/${projectId}/accounts`;
const usageName = `${documents}/mfaUsage/newAccounts`;
const codeKeyName = "trainus.codeKey";
const second = 1000;
const codeLifetime = 10 * 60 * second;
const resendCooldown = 60 * second;
const hour = 60 * 60 * second;
const sendHistory = 24 * hour;
const sendLimits = [{ count: 5, period: hour }, { count: 10, period: sendHistory }];
const maxAttempts = 3;
// Google publishes the keys that sign Firebase ID tokens here. CacheService keeps a value for 6 hours at most.
const signingKeysUrl = "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";
const signingKeysName = "trainus.signingKeys";
const signingKeysCooldownName = "trainus.signingKeysCooldown";
const maxKeyLifetime = 6 * 60 * 60;
const keyCooldown = 5 * 60;
const keyRetry = 60;
// Five sends an hour with three attempts each stay well below this.
const maxRequests = 30;
const requestWindow = hour;
// Google allows about 100 emails a day. Accounts that were never verified or pinned cannot use the reserved part.
const reservedEmails = 50;
const maxNewAccountEmails = 40;

// Run once from the editor. It authorizes the scopes and creates the hashing secret.
function installTrainUsMfa() {
  const properties = PropertiesService.getScriptProperties();
  if (!properties.getProperty(codeKeyName)) {
    properties.setProperty(codeKeyName, [1, 2, 3].map(() => Utilities.getUuid()).join(""));
  }
  clearExpiredCodes(Date.now());
  // Checks access to Firebase Authentication. No account has this ID.
  lookupAccount("trainus-health-check");
  signSession("trainus-health-check", newSessionId(), Date.now());
  console.log(`TrainUs MFA ready. Emails left today: ${MailApp.getRemainingDailyQuota()}.`);
}

/**
 * Run from the editor before publishing the full rules. Records the current email of every account, so
 * someone with only the password cannot redirect the first code by changing it. Pinned accounts can use
 * the reserved emails, so do not run it again after the rollout.
 */
function pinExistingAccounts() {
  let pinned = 0;
  let pageToken = "";
  do {
    const page = authRequest(`batchGet?maxResults=200&nextPageToken=${encodeURIComponent(pageToken)}`);
    pinned += pinEmails((page.users ?? []).filter(({ email }) => email));
    pageToken = page.nextPageToken;
  } while (pageToken);
  console.log(`TrainUs MFA pinned ${pinned} accounts.`);
}

function pinEmails(users) {
  if (!users.length) return 0;
  for (let attempt = 1; attempt <= 8; attempt++) {
    const missing = request(`${firestore}:batchGet`, {
      documents: users.map(({ localId }) => accountName({ uid: localId })),
    }).flatMap(entry => entry.missing ? [entry.missing] : []);
    const writes = users.filter(({ localId }) => missing.includes(accountName({ uid: localId })))
      .map(({ localId, email }) => pinnedEmail({ uid: localId }, email));
    if (!writes.length || commit(writes)) return writes.length;
  }
  throw apiError("CONTENTION");
}

function doPost(event) {
  let result;
  try {
    result = handleRequest(event?.postData?.contents);
  } catch (error) {
    console.error(`TrainUs MFA request failed (${error.status || error.name}).`);
    result = failure("internal");
  }
  return ContentService.createTextOutput(JSON.stringify(result)).setMimeType(ContentService.MimeType.JSON);
}

function handleRequest(contents) {
  let body;
  try {
    body = JSON.parse(contents);
  } catch {
    return failure("invalid-request");
  }
  const { action, idToken, code } = body ?? {};
  if (action !== "send" && action !== "verify") return failure("invalid-request");
  if (action === "verify" && !(typeof code === "string" && /^[0-9]{6}$/.test(code))) return failure("invalid-request");
  const now = Date.now();
  const user = signedUser(idToken, now);
  if (!user) return failure("invalid-token");
  const retryAfter = throttle(user, now);
  if (retryAfter) return failure("quota", { retryAfter });
  if (!hasFirestoreAccess(user, idToken)) return failure("invalid-token");
  if (action === "verify") return verifyCode(user, code, now);
  return user.provider === "google.com" ? verifyGoogle(user, now) : sendCode(user, now);
}

/** Returns the user of a Firebase ID token signed by Google. Forged tokens are rejected without a request. */
function signedUser(idToken, now) {
  const { header, claims, signed, signature } = decodeToken(idToken);
  if (header?.alg !== "RS256" || typeof header.kid !== "string" ||
      !claims || claims.aud !== projectId || claims.iss !== `https://securetoken.google.com/${projectId}` ||
      !(claims.exp * second > now) || !["password", "google.com"].includes(claims.firebase?.sign_in_provider) ||
      typeof claims.sub !== "string" || !/^[A-Za-z0-9_-]{1,128}$/.test(claims.sub) ||
      !Number.isSafeInteger(claims.auth_time) || typeof claims.email !== "string" || !claims.email) return null;
  const modulus = signingKey(header.kid);
  if (!modulus || !validSignature(signed, signature, modulus)) return null;
  return {
    uid: claims.sub, authTime: claims.auth_time, email: claims.email, provider: claims.firebase.sign_in_provider,
    googleId: claims.firebase.identities?.["google.com"]?.[0],
  };
}

function decodeToken(idToken) {
  if (typeof idToken !== "string" || idToken.length > 8192 || !/^[\w-]+\.[\w-]+\.[\w-]+$/.test(idToken)) return {};
  try {
    const parts = idToken.split(".");
    const [header, claims] = parts.slice(0, 2).map(part =>
      JSON.parse(Utilities.newBlob(webSafeBytes(part)).getDataAsString()));
    return { header, claims, signed: `${parts[0]}.${parts[1]}`, signature: webSafeBytes(parts[2]) };
  } catch {
    return {};
  }
}

function webSafeBytes(text) {
  return Utilities.base64DecodeWebSafe(text.padEnd(Math.ceil(text.length / 4) * 4, "="));
}

/**
 * Returns the modulus of a Google signing key, or null if there is no such key. Anyone can send random key
 * IDs, so an unknown one only causes a request when the cooldown is over, even if the last request failed.
 */
function signingKey(kid) {
  const cache = CacheService.getScriptCache();
  const cooldown = cache.get(signingKeysCooldownName);
  let cached = cache.get(signingKeysName);
  if (!cached && cooldown === "pending") {
    // Another request may be fetching the keys, or the last one failed.
    Utilities.sleep(second);
    cached = cache.get(signingKeysName);
    if (!cached) throw apiError("SIGNING_KEYS_UNAVAILABLE");
  }
  const known = new Map(JSON.parse(cached ?? "[]")).get(kid);
  if (known || (cached && cooldown)) return known ?? null;

  cache.put(signingKeysCooldownName, "pending", keyRetry);
  const response = UrlFetchApp.fetch(signingKeysUrl, { muteHttpExceptions: true });
  if (response.getResponseCode() !== 200) throw apiError(response.getResponseCode());
  const keys = JSON.parse(response.getContentText()).keys
    .filter(({ kty, alg, e }) => kty === "RSA" && alg === "RS256" && e === "AQAB").map(({ kid, n }) => [kid, n]);
  const cacheControl = Object.entries(response.getHeaders()).find(([name]) => name.toLowerCase() === "cache-control")?.[1];
  const maxAge = Number(/max-age=(\d+)/.exec(cacheControl)?.[1] ?? 0);
  // At least a minute, because the remaining max-age can be almost zero.
  const lifetime = Math.min(maxKeyLifetime, Math.max(keyRetry, maxAge));
  cache.put(signingKeysName, JSON.stringify(keys), lifetime);
  // CacheService can drop the keys early. After replacing dropped keys, the short cooldown stays, so losing them
  // again cannot cause a request each time.
  if (!cooldown) cache.put(signingKeysCooldownName, "fetched", Math.min(keyCooldown, lifetime));
  return new Map(keys).get(kid) ?? null;
}

/** RS256 with the public exponent 65537. Apps Script can create these signatures but not verify them. */
function validSignature(signed, signature, modulus) {
  const key = hex(webSafeBytes(modulus));
  // 512 hexadecimal digits are 2048 bits.
  if (key.length < 512 || signature.length * 2 !== key.length) return false;
  const n = BigInt(`0x${key}`);
  const s = BigInt(`0x${hex(signature)}`);
  if (s >= n) return false;
  let message = s;
  for (let bit = 0; bit < 16; bit++) message = message * message % n;
  message = message * s % n;
  // The whole PKCS #1 v1.5 message is compared: 00 01, the ff padding, 00, the SHA-256 identifier and the digest.
  const digest = hex(Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, signed, Utilities.Charset.UTF_8));
  const expected = "0001" + `003031300d060960864801650304020105000420${digest}`.padStart(key.length - 4, "f");
  return message.toString(16).padStart(key.length, "0") === expected;
}

/**
 * Limits how much of the daily UrlFetch quota one sign-in can use. Returns the seconds to wait, or 0. Each linked
 * Google account has its own count, so someone who linked theirs with the password cannot use up the owner's.
 * CacheService is not atomic, so parallel requests can go over. The code limits are kept in Firestore.
 */
function throttle(user, now) {
  const cache = CacheService.getScriptCache();
  const key = `trainus.requests:${user.uid}:${user.provider}${user.provider === "google.com" ? `:${user.googleId}` : ""}`;
  const saved = JSON.parse(cache.get(key) ?? "null");
  const { count, endsAt } = saved?.endsAt > now ? saved : { count: 0, endsAt: now + requestWindow };
  if (count >= maxRequests) return secondsUntil(endsAt, now);
  cache.put(key, JSON.stringify({ count: count + 1, endsAt }), secondsUntil(endsAt, now));
  return 0;
}

/**
 * A second check, after the signature. The rules only allow this read when the path matches the token's uid,
 * auth_time and provider, so 200 and 404 mean that Firestore accepts the token.
 */
function hasFirestoreAccess(user, idToken) {
  const response = UrlFetchApp.fetch(documentUrl(`${accountName(user)}/sessions/${user.authTime}_${user.provider}`), {
    headers: { Authorization: `Bearer ${idToken}` }, muteHttpExceptions: true,
  });
  const status = response.getResponseCode();
  if (status === 200 || status === 404) return true;
  if (status === 401 || status === 403) return false;
  throw apiError(status);
}

/**
 * Anyone with the password can link their own Google account, so a Google sign-in only counts when its
 * email is the one the account already belongs to. The token has no Google email, so it is looked up.
 */
function verifyGoogle(user, now) {
  const profile = lookupAccount(user.uid);
  const google = profile?.providerUserInfo?.find(({ providerId, rawId }) =>
    providerId === "google.com" && rawId === user.googleId);
  return updateState(user, ({ account }) => {
    const expected = account ? account.email : profile?.emailVerified && profile.email;
    if (!google?.email || !expected || !sameEmail(google.email, expected)) {
      return { result: failure("google-mismatch") };
    }
    return verifiedSession(user, account, expected, now);
  });
}

function lookupAccount(uid) {
  return authRequest("lookup", { localId: [uid] }).users?.[0];
}

function authRequest(method, body) {
  return request(`${authAccounts}:${method}`, body, { "x-goog-user-project": projectId });
}

function sendCode(user, now) {
  const key = codeKey();
  const code = newCode(key);
  let email;
  const result = updateState(user, ({ login, account, usage }) => {
    const sends = (login?.sends ?? []).filter(sentAt => sentAt > now - sendHistory);
    const nextSend = Math.max(0, ...sends) + resendCooldown;
    if (nextSend > now) return { result: failure("too-soon", { retryAfter: secondsUntil(nextSend, now) }) };
    const quotaEnd = Math.max(...sendLimits.map(({ count, period }) => (sends.at(-count) ?? -period) + period));
    if (quotaEnd > now) return { result: failure("quota", { retryAfter: secondsUntil(quotaEnd, now) }) };
    const day = new Date(now).toISOString().slice(0, 10);
    const newAccountEmails = usage?.fields.day.stringValue === day ? Number(usage.fields.count.integerValue) : 0;
    const emailsLeft = MailApp.getRemainingDailyQuota() - (account ? 0 : reservedEmails);
    if (emailsLeft < 1 || (!account && newAccountEmails >= maxNewAccountEmails)) return { result: failure("quota") };

    // Someone with the password could change the account's email, so the first verified address is kept.
    email = account?.email ?? user.email;
    return {
      result: {
        ok: true, verified: false, sentTo: maskEmail(email), attemptsLeft: maxAttempts,
        expiresIn: codeLifetime / second, retryAfter: resendCooldown / second,
      },
      login: {
        authTime: user.authTime, email, codeHash: hashCode(key, user, code), codeExpireAt: now + codeLifetime,
        attempts: 0, sends: [...sends, now],
      },
      writes: account ? [] : [{
        update: { name: usageName, fields: {
          day: { stringValue: day }, count: { integerValue: String(newAccountEmails + 1) },
        } },
        currentDocument: usage ? { updateTime: usage.updateTime } : { exists: false },
      }],
    };
  });
  // The send is recorded before the email goes out, so parallel requests cannot exceed the limits.
  if (result.ok) {
    sendEmail(email, code);
    try {
      clearExpiredCodes(now);
    } catch (error) {
      console.error(`TrainUs MFA cleanup failed (${error.status || error.name}).`);
    }
  }
  return result;
}

function verifyCode(user, code, now) {
  const codeHash = hashCode(codeKey(), user, code);
  let email;
  const result = updateState(user, ({ login, account }) => {
    if (user.provider !== "password" || !login || login.authTime !== user.authTime || login.codeExpireAt <= now ||
        (account?.email && !sameEmail(login.email, account.email))) return { result: failure("expired") };
    if (login.attempts >= maxAttempts) return { result: failure("locked", { attemptsLeft: 0 }) };
    if (!login.codeHash) return { result: failure("expired") };

    if (login.codeHash !== codeHash) {
      const attempts = login.attempts + 1;
      const locked = attempts >= maxAttempts;
      return {
        result: failure(locked ? "locked" : "wrong-code", { attemptsLeft: maxAttempts - attempts }),
        login: { ...login, attempts, codeHash: locked ? "" : login.codeHash },
      };
    }
    email = login.email;
    return {
      ...verifiedSession(user, account, login.email, now),
      login: { ...login, codeHash: "" },
    };
  });
  if (result.ok) confirmEmail(user.uid, email);
  return result;
}

/**
 * Firebase removes the password of an account with an unverified email when its owner signs in with Google.
 * A failure does not undo the sign-in. Later codes try again.
 */
function confirmEmail(uid, email) {
  if (!email) return;
  try {
    const profile = lookupAccount(uid);
    if (profile?.email && !profile.emailVerified && sameEmail(profile.email, email)) {
      authRequest("update", { localId: uid, emailVerified: true });
    }
  } catch (error) {
    console.error(`TrainUs MFA could not confirm an email (${error.status || error.name}).`);
  }
}

function sameEmail(first, second) {
  return first.toLowerCase() === second.toLowerCase();
}

function newSessionId() {
  return Utilities.getUuid().replace(/-/g, "");
}

function signSession(uid, trainusSession, now) {
  const signer = `trainus-mfa@${projectId}.iam.gserviceaccount.com`;
  const iat = Math.floor(now / second);
  const payload = JSON.stringify({
    iss: signer, sub: signer, aud: "https://identitytoolkit.googleapis.com/google.identity.identitytoolkit.v1.IdentityToolkit",
    iat, exp: iat + 120, uid, claims: { trainusSession },
  });
  const { signedJwt } = request(`https://iamcredentials.googleapis.com/v1/projects/-/serviceAccounts/${signer}:signJwt`,
    { payload }, { "x-goog-user-project": projectId });
  if (!signedJwt) throw apiError("SIGNING_FAILED");
  return signedJwt;
}

function verifiedSession(user, account, email, now) {
  const id = newSessionId();
  // Only release the signed token after the session and code consumption commit together.
  return {
    result: { ok: true, verified: true, customToken: signSession(user.uid, id, now) },
    writes: [{
      update: { name: `${accountName(user)}/sessions/${id}`, fields: { verifiedAt: timestamp(now) } },
      currentDocument: { exists: false },
    }, ...(account ? [] : [pinnedEmail(user, email)])],
  };
}

function pinnedEmail(user, email) {
  return {
    update: { name: accountName(user), fields: { email: { stringValue: email } } }, currentDocument: { exists: false },
  };
}

/**
 * Every change is conditional on the state being the one that was read. Of several parallel requests
 * only one commits, and the others read the new state again before they can answer.
 */
function updateState(user, change) {
  const name = loginName(user);
  for (let attempt = 1; attempt <= 8; attempt++) {
    const found = new Map(request(`${firestore}:batchGet`, {
      documents: [name, accountName(user), usageName],
    }).flatMap(entry => entry.found ? [[entry.found.name, entry.found]] : []));
    const current = found.get(name);
    const pin = found.get(accountName(user))?.fields;
    const { result, login, writes = [] } = change({
      login: current && readLogin(current.fields),
      account: pin ? { email: pin.email?.stringValue } : null,
      usage: found.get(usageName),
    });
    if (login) {
      writes.push({
        update: { name, fields: loginFields(login) },
        currentDocument: current ? { updateTime: current.updateTime } : { exists: false },
      });
    }
    if (!writes.length || commit(writes)) return result;
    Utilities.sleep(attempt * 50);
  }
  throw apiError("CONTENTION");
}

function commit(writes) {
  try {
    request(`${firestore}:commit`, { writes });
    return true;
  } catch (error) {
    if (["ABORTED", "ALREADY_EXISTS", "FAILED_PRECONDITION", "NOT_FOUND"].includes(error.status)) return false;
    throw error;
  }
}

function readLogin(fields) {
  return {
    authTime: Number(fields.authTime.integerValue),
    email: fields.email.stringValue,
    codeHash: fields.codeHash.stringValue,
    codeExpireAt: Date.parse(fields.codeExpireAt.timestampValue),
    attempts: Number(fields.attempts.integerValue),
    sends: (fields.sends.arrayValue.values ?? []).map(sentAt => Number(sentAt.integerValue)),
  };
}

function loginFields({ authTime, email, codeHash, codeExpireAt, attempts, sends }) {
  return {
    authTime: { integerValue: String(authTime) },
    email: { stringValue: email },
    codeHash: { stringValue: codeHash },
    codeExpireAt: timestamp(codeExpireAt),
    attempts: { integerValue: String(attempts) },
    sends: { arrayValue: { values: sends.map(sentAt => ({ integerValue: String(sentAt) })) } },
    // After this the document no longer affects the send limits and can be deleted.
    expireAt: timestamp(sends.at(-1) + sendHistory),
  };
}

function clearExpiredCodes(now) {
  const expired = request(`${firestore}:runQuery`, { structuredQuery: {
    from: [{ collectionId: "loginCodes" }], limit: 20,
    where: { fieldFilter: { field: { fieldPath: "expireAt" }, op: "LESS_THAN_OR_EQUAL", value: timestamp(now) } },
  } }).flatMap(entry => entry.document ? [entry.document] : []);
  if (expired.length) {
    commit(expired.map(({ name, updateTime }) => ({ delete: name, currentDocument: { updateTime } })));
  }
}

function sendEmail(to, code) {
  MailApp.sendEmail({
    to, name: "TrainUs", subject: "Your TrainUs sign-in code",
    body: "Your sign-in code\n\nEnter this code to finish signing in to TrainUs.\n\n" +
      `${code}\n\nIt expires in 10 minutes.\n\n` +
      "Wasn't you? Someone may know your password. Don't share this code, and change your password.\n",
    htmlBody: codeEmailHtml(code),
  });
}

// Email apps need tables and inline styles. Outlook ignores max-width, so it gets a table with a fixed width.
function codeEmailHtml(code) {
  const text = "font-family:Arial,sans-serif;font-size:15px;line-height:22px;color:#49454f;";
  return `<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="format-detection" content="telephone=no">
<title>Your TrainUs sign-in code</title>
</head>
<body style="margin:0;padding:0;background-color:#f4f2f8;">
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" bgcolor="#f4f2f8" style="background-color:#f4f2f8;">
<tr><td align="center" style="padding:24px 16px;">
<!--[if mso]><table role="presentation" width="480" cellpadding="0" cellspacing="0" border="0"><tr><td><![endif]-->
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0" bgcolor="#ffffff" style="max-width:480px;background-color:#ffffff;border-radius:16px;">
<tr><td align="center" style="padding:28px 24px;${text}">
<img src="https://train-us-beta.web.app/assets/icon-192.png" width="56" height="56" alt="TrainUs" style="display:block;border:0;border-radius:14px;font-family:Arial,sans-serif;font-size:13px;line-height:56px;font-weight:bold;color:#4f2fb5;">
<h1 style="margin:12px 0 8px;font-family:Arial,sans-serif;font-size:22px;line-height:28px;font-weight:bold;color:#1d1b20;">Your sign-in code</h1>
<p style="margin:0 0 16px;${text}">Enter this code to finish signing in to TrainUs.</p>
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0">
<tr><td align="center" bgcolor="#f0ebfb" style="padding:20px 0 20px 8px;background-color:#f0ebfb;border-radius:12px;font-family:Consolas,Menlo,monospace;font-size:36px;line-height:40px;font-weight:bold;letter-spacing:8px;color:#4f2fb5;">${code}</td></tr>
</table>
<p style="margin:16px 0;${text}">It expires in 10 minutes.</p>
<table role="presentation" width="100%" cellpadding="0" cellspacing="0" border="0">
<tr><td align="center" style="padding-top:16px;border-top:1px solid #e7e0ec;font-family:Arial,sans-serif;font-size:13px;line-height:19px;color:#49454f;"><strong>Wasn't you?</strong> Someone may know your password. Don't share this code, and change your password.</td></tr>
</table>
</td></tr>
</table>
<!--[if mso]></td></tr></table><![endif]-->
</td></tr>
</table>
</body>
</html>`;
}

function codeKey() {
  const key = PropertiesService.getScriptProperties().getProperty(codeKeyName);
  if (!key) throw apiError("MISSING_CODE_KEY");
  return key;
}

// Utilities.getUuid gives random version 4 UUIDs. The secret key also keeps the result unpredictable.
function newCode(key) {
  const number = hmac(`code:${Utilities.getUuid()}:${Utilities.getUuid()}`, key)
    .slice(0, 6).reduce((total, byte) => total * 256 + (byte & 255), 0);
  return String(number % 1000000).padStart(6, "0");
}

function hashCode(key, user, code) {
  return hex(hmac(`hash:${user.uid}:${user.authTime}:${code}`, key));
}

function hex(bytes) {
  return bytes.map(byte => (byte & 255).toString(16).padStart(2, "0")).join("");
}

function hmac(message, key) {
  return Utilities.computeHmacSha256Signature(message, key, Utilities.Charset.UTF_8);
}

function maskEmail(email) {
  return `${email[0]}***${email.slice(email.lastIndexOf("@"))}`;
}

function failure(error, details = {}) {
  return { ok: false, error, ...details };
}

function secondsUntil(time, now) {
  return Math.ceil((time - now) / second);
}

function loginName({ uid }) {
  return `${documents}/loginCodes/${uid}`;
}

function accountName({ uid }) {
  return `${documents}/mfaSessions/${uid}`;
}

function documentUrl(name) {
  return `${firestore}${name.slice(documents.length)}`;
}

function timestamp(ms) {
  return { timestampValue: new Date(ms).toISOString() };
}

function request(url, body, headers = {}) {
  const response = UrlFetchApp.fetch(url, {
    ...(body && { method: "post", contentType: "application/json", payload: JSON.stringify(body) }),
    muteHttpExceptions: true,
    headers: { ...headers, Authorization: `Bearer ${ScriptApp.getOAuthToken()}` },
  });
  const status = response.getResponseCode();
  const result = JSON.parse(response.getContentText() || "{}");
  if (status >= 200 && status < 300) return result;
  throw apiError(result.error?.status ?? result[0]?.error?.status ?? status);
}

function apiError(status) {
  const error = new Error(`TrainUs MFA request failed (${status}).`);
  error.status = status;
  return error;
}
