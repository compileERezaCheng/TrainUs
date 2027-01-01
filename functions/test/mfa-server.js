// Runs apps-script-auth/Code.js against the Firebase emulators. Codes are printed instead of emailed.
// From functions/, with the auth and firestore emulators running: npm run start:mfa
const { createHash, createHmac, createSign, generateKeyPairSync, randomBytes, randomUUID } = require("node:crypto");
const { readFileSync } = require("node:fs");
const { createServer } = require("node:http");
const { join } = require("node:path");
const { runInNewContext } = require("node:vm");
const {
  isMainThread, MessageChannel, parentPort, receiveMessageOnPort, Worker, workerData,
} = require("node:worker_threads");

const projectId = "demo-trainus";
const source = readFileSync(join(__dirname, "../apps-script-auth/Code.js"), "utf8")
  .replace('"train-us-beta"', JSON.stringify(projectId));

/** A local replacement for Google's signing keys. Signs the payload of an unsigned emulator token, or the given claims. */
function localSigner(kid = "local") {
  const { publicKey, privateKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
  const encode = value => Buffer.from(JSON.stringify(value)).toString("base64url");
  return {
    jwk: { ...publicKey.export({ format: "jwk" }), kid, alg: "RS256", use: "sig" },
    sign(token, header = {}) {
      const payload = typeof token === "string" ? token.split(".")[1] : encode(token);
      const signed = `${encode({ alg: "RS256", kid, typ: "JWT", ...header })}.${payload}`;
      return `${signed}.${createSign("RSA-SHA256").update(signed).sign(privateKey, "base64url")}`;
    },
  };
}

/** A CacheService that the workers of one server share. */
function memoryCache() {
  const entries = new Map();
  return {
    get: key => entries.get(key)?.expiresAt > Date.now() ? entries.get(key).value : null,
    put(key, value, seconds) {
      if (key.length > 250 || !(seconds >= 1 && seconds <= 21600)) throw new Error("Invalid CacheService entry.");
      entries.set(key, { value, expiresAt: Date.now() + seconds * 1000 });
    },
  };
}

/** Runs doPost, or the named function, with Node versions of the Apps Script services that Code.js uses. */
function runMfaScript(contents, {
  fetch, sendEmail, mailQuota = 100, codeKey = "local-test-key", newAccountCap = true, run,
  cache = memoryCache(),
}) {
  const signed = buffer => Array.from(new Int8Array(buffer));
  const output = { setMimeType: () => output };
  const code = newAccountCap ? source : source.replace("maxNewAccountEmails = 40", "maxNewAccountEmails = Infinity");
  const main = runInNewContext(`${code}\n${run ?? "doPost"}`, {
    console,
    CacheService: { getScriptCache: () => cache },
    ContentService: { MimeType: { JSON: "json" }, createTextOutput: text => Object.assign(output, { text }) },
    MailApp: { getRemainingDailyQuota: () => mailQuota, sendEmail },
    PropertiesService: { getScriptProperties: () => ({ getProperty: () => codeKey }) },
    ScriptApp: { getOAuthToken: () => "owner" },
    UrlFetchApp: { fetch(url, options) {
      if (url.startsWith("https://iamcredentials.googleapis.com/")) {
        const { payload } = JSON.parse(options.payload);
        const signedJwt = "eyJhbGciOiJub25lIiwidHlwIjoiSldUIn0." + Buffer.from(payload).toString("base64url") + ".";
        return { getResponseCode: () => 200, getContentText: () => JSON.stringify({ signedJwt }) };
      }
      const { status, text, headers = {} } = fetch(url, options);
      return { getResponseCode: () => status, getContentText: () => text, getHeaders: () => headers };
    } },
    Utilities: {
      Charset: { UTF_8: "utf8" },
      DigestAlgorithm: { SHA_256: "sha256" },
      base64DecodeWebSafe: text => signed(Buffer.from(text, "base64url")),
      computeDigest: (algorithm, value, charset) => signed(createHash(algorithm).update(value, charset).digest()),
      computeHmacSha256Signature: (message, key, charset) =>
        signed(createHmac("sha256", key).update(message, charset).digest()),
      getUuid: randomUUID,
      newBlob: bytes => ({ getDataAsString: () => Buffer.from(bytes).toString("utf8") }),
      sleep: ms => Atomics.wait(new Int32Array(new SharedArrayBuffer(4)), 0, 0, ms),
    },
  });
  main({ postData: { contents } });
  return output.text;
}

// Apps Script services are synchronous, so each request runs in a worker that blocks while the main thread answers.
function callMain(request) {
  const done = new Int32Array(new SharedArrayBuffer(4));
  const { port1, port2 } = new MessageChannel();
  parentPort.postMessage({ ...request, done, port: port2 }, [port2]);
  Atomics.wait(done, 0, 0);
  const { message } = receiveMessageOnPort(port1);
  port1.close();
  if (message.error) throw new Error(message.error);
  return message;
}

function answer({ done, port }, message) {
  port.postMessage(message);
  Atomics.store(done, 0, 1);
  Atomics.notify(done, 0);
}

async function answerFetch(request, signer) {
  const { url, options } = request;
  if (url.startsWith("https://www.googleapis.com/service_accounts/v1/jwk/")) {
    return answer(request, {
      status: 200, text: JSON.stringify({ keys: [signer.jwk] }), headers: { "Cache-Control": "public, max-age=3600" },
    });
  }
  const firestore = process.env.FIRESTORE_EMULATOR_HOST ?? "127.0.0.1:8080";
  const auth = process.env.FIREBASE_AUTH_EMULATOR_HOST ?? "127.0.0.1:9099";
  const local = url.replace("https://firestore.googleapis.com", `http://${firestore}`)
    .replace("https://identitytoolkit.googleapis.com", `http://${auth}/identitytoolkit.googleapis.com`);
  try {
    const response = await fetch(local, {
      method: options.method ?? "get", body: options.payload,
      headers: { ...options.headers, ...(options.contentType && { "Content-Type": options.contentType }) },
    });
    answer(request, { status: response.status, text: await response.text() });
  } catch {
    answer(request, { error: "The Firebase emulators are not reachable." });
  }
}

// The Auth emulator does not sign its tokens, and Code.js only accepts signed ones.
function withSignedToken(contents, signer) {
  try {
    const body = JSON.parse(contents);
    const { alg } = JSON.parse(Buffer.from(body.idToken.split(".")[0], "base64url"));
    return alg === "none" ? JSON.stringify({ ...body, idToken: signer.sign(body.idToken) }) : contents;
  } catch {
    return contents;
  }
}

function runInWorker(contents, settings, { onEmail, signer, cache }) {
  return new Promise((resolve, reject) => {
    const worker = new Worker(__filename, { workerData: { contents, settings } });
    worker.on("message", message => {
      if (message.type === "fetch") answerFetch(message, signer);
      else if (message.type === "cache") answer(message, { value: cache[message.method](...message.args) });
      else if (message.type === "email") onEmail(message.email);
      else resolve(message.text);
    });
    worker.on("error", reject);
  });
}

/** Resolves to { url, run, close }. onEmail receives what Code.js passes to MailApp.sendEmail. */
function startMfaServer({ port = 9199, onEmail, mailQuota, newAccountCap }) {
  const settings = { mailQuota, newAccountCap, codeKey: randomBytes(32).toString("hex") };
  const services = { onEmail, signer: localSigner(), cache: memoryCache() };
  const server = createServer(async (request, response) => {
    response.setHeader("Access-Control-Allow-Origin", "*");
    response.setHeader("Access-Control-Allow-Headers", "Content-Type");
    if (request.method !== "POST") return response.writeHead(request.method === "OPTIONS" ? 204 : 405).end();
    try {
      const chunks = [];
      for await (const chunk of request) chunks.push(chunk);
      const text = await runInWorker(withSignedToken(Buffer.concat(chunks).toString("utf8"), services.signer), settings, services);
      response.writeHead(200, { "Content-Type": "application/json" }).end(text);
    } catch (error) {
      console.error(error);
      response.writeHead(500).end();
    }
  });
  return new Promise((resolve, reject) => {
    server.once("error", reject);
    server.listen(port, "127.0.0.1", () => resolve({
      url: `http://127.0.0.1:${server.address().port}`,
      run: name => runInWorker(null, { ...settings, run: name }, services),
      close: () => new Promise(closed => {
        server.close(closed);
        server.closeAllConnections();
      }),
    }));
  });
}

if (!isMainThread && workerData?.contents !== undefined) {
  const callCache = method => (...args) => callMain({ type: "cache", method, args }).value;
  const text = runMfaScript(workerData.contents, {
    ...workerData.settings, fetch: (url, options) => callMain({ type: "fetch", url, options }),
    cache: { get: callCache("get"), put: callCache("put") },
    sendEmail: email => parentPort.postMessage({ type: "email", email: { ...email } }),
  });
  parentPort.postMessage({ type: "result", text });
} else if (require.main === module) {
  // Test runs create many new accounts, so the daily limit for them is off here.
  startMfaServer({ newAccountCap: false, onEmail: ({ to, body }) => console.log(`${to}: ${body.match(/[0-9]{6}/)[0]}`) })
    .then(({ url }) => console.log(`TrainUs MFA on ${url} (Android emulator: http://10.0.2.2:9199)`));
}

module.exports = { localSigner, memoryCache, runMfaScript, startMfaServer };
