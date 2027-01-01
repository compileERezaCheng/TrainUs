// Runs apps-script-auth/Code.js against the Firebase emulators. Codes are printed instead of emailed.
// From functions/, with the auth and firestore emulators running: npm run start:mfa
const { createHmac, randomBytes, randomUUID } = require("node:crypto");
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

/** Runs doPost, or the named function, with Node versions of the Apps Script services that Code.js uses. */
function runMfaScript(contents, {
  fetch, sendEmail, mailQuota = 100, codeKey = "local-test-key", newAccountCap = true, run,
}) {
  const signed = buffer => Array.from(new Int8Array(buffer));
  const output = { setMimeType: () => output };
  const code = newAccountCap ? source : source.replace("maxNewAccountEmails = 40", "maxNewAccountEmails = Infinity");
  const main = runInNewContext(`${code}\n${run ?? "doPost"}`, {
    console,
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
      const { status, text } = fetch(url, options);
      return { getResponseCode: () => status, getContentText: () => text };
    } },
    Utilities: {
      Charset: { UTF_8: "utf8" },
      base64DecodeWebSafe: text => signed(Buffer.from(text, "base64url")),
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

// UrlFetchApp is synchronous, so each request runs in a worker that blocks while the main thread fetches.
function fetchFromMain(url, options) {
  const done = new Int32Array(new SharedArrayBuffer(4));
  const { port1, port2 } = new MessageChannel();
  parentPort.postMessage({ type: "fetch", url, options, done, port: port2 }, [port2]);
  Atomics.wait(done, 0, 0);
  const { message } = receiveMessageOnPort(port1);
  port1.close();
  if (message.error) throw new Error(message.error);
  return message;
}

async function answerFetch({ url, options, done, port }) {
  const firestore = process.env.FIRESTORE_EMULATOR_HOST ?? "127.0.0.1:8080";
  const auth = process.env.FIREBASE_AUTH_EMULATOR_HOST ?? "127.0.0.1:9099";
  const local = url.replace("https://firestore.googleapis.com", `http://${firestore}`)
    .replace("https://identitytoolkit.googleapis.com", `http://${auth}/identitytoolkit.googleapis.com`);
  try {
    const response = await fetch(local, {
      method: options.method ?? "get", body: options.payload,
      headers: { ...options.headers, ...(options.contentType && { "Content-Type": options.contentType }) },
    });
    port.postMessage({ status: response.status, text: await response.text() });
  } catch {
    port.postMessage({ error: "The Firebase emulators are not reachable." });
  }
  Atomics.store(done, 0, 1);
  Atomics.notify(done, 0);
}

function runInWorker(contents, settings, onEmail) {
  return new Promise((resolve, reject) => {
    const worker = new Worker(__filename, { workerData: { contents, settings } });
    worker.on("message", message => {
      if (message.type === "fetch") answerFetch(message);
      else if (message.type === "email") onEmail(message.email);
      else resolve(message.text);
    });
    worker.on("error", reject);
  });
}

/** Resolves to { url, run, close }. onEmail receives what Code.js passes to MailApp.sendEmail. */
function startMfaServer({ port = 9199, onEmail, mailQuota, newAccountCap }) {
  const settings = { mailQuota, newAccountCap, codeKey: randomBytes(32).toString("hex") };
  const server = createServer(async (request, response) => {
    response.setHeader("Access-Control-Allow-Origin", "*");
    response.setHeader("Access-Control-Allow-Headers", "Content-Type");
    if (request.method !== "POST") return response.writeHead(request.method === "OPTIONS" ? 204 : 405).end();
    try {
      const chunks = [];
      for await (const chunk of request) chunks.push(chunk);
      const text = await runInWorker(Buffer.concat(chunks).toString("utf8"), settings, onEmail);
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
      run: name => runInWorker(null, { ...settings, run: name }, onEmail),
      close: () => new Promise(closed => {
        server.close(closed);
        server.closeAllConnections();
      }),
    }));
  });
}

if (!isMainThread && workerData?.contents !== undefined) {
  const text = runMfaScript(workerData.contents, {
    ...workerData.settings, fetch: fetchFromMain,
    sendEmail: email => parentPort.postMessage({ type: "email", email: { ...email } }),
  });
  parentPort.postMessage({ type: "result", text });
} else if (require.main === module) {
  // Test runs create many new accounts, so the daily limit for them is off here.
  startMfaServer({ newAccountCap: false, onEmail: ({ to, body }) => console.log(`${to}: ${body.match(/[0-9]{6}/)[0]}`) })
    .then(({ url }) => console.log(`TrainUs MFA on ${url} (Android emulator: http://10.0.2.2:9199)`));
}

module.exports = { runMfaScript, startMfaServer };
