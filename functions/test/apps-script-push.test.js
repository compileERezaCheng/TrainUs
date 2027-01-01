const assert = require("node:assert/strict");
const { createHash } = require("node:crypto");
const { readFileSync } = require("node:fs");
const { join } = require("node:path");
const { test } = require("node:test");
const { runInNewContext } = require("node:vm");
const { Timestamp } = require("firebase-admin/firestore");
const { socialPushEventId } = require("../social-push");

const source = readFileSync(join(__dirname, "../apps-script/Code.js"), "utf8");
const documents = "projects/train-us-beta/databases/(default)/documents";
const createTime = "2026-12-06T09:30:01.123456Z";
const now = Date.parse(createTime) + 60_000;
const str = stringValue => ({ stringValue });
const bool = booleanValue => ({ booleanValue });
const doc = (path, fields) => ({ name: `${documents}/${path}`, fields, createTime });

function script(globals = {}) {
  return runInNewContext(`${source}\n({ deliveryKey, googleRequest, installTrainUsPush, pollTrainUsPush, runTrainUsPush })`, {
    console,
    Utilities: {
      DigestAlgorithm: { SHA_256: "sha256" },
      Charset: { UTF_8: "utf8" },
      computeDigest: (algorithm, key, encoding) => Array.from(createHash(algorithm).update(key, encoding).digest()),
    },
    ...globals,
  });
}

test("the Apps Script shares the Node worker's deduplication key at Firestore timestamp precision", () => {
  const { deliveryKey } = script();
  const path = "groups/group/messages/msg";
  const timestamp = new Timestamp(Math.floor(Date.parse(createTime) / 1000), 123456000);
  const eventKey = socialPushEventId({ ref: { path }, createTime: timestamp });
  const expected = createHash("sha256").update(`${eventKey}:device`).digest("hex");
  assert.equal(deliveryKey(doc(path, {}), path.split("/"), "device"), expected);
});

const minute = 60_000;
const fidOf = uid => uid.padEnd(22, "_");
const at = (path, fields, time) => ({ ...doc(path, fields), createTime: new Date(time).toISOString() });
const message = (group, id, author, time) => at(`groups/${group}/messages/${id}`, { authorUid: str(author) }, time);
const groupDoc = (id, members) => doc(`groups/${id}`, { memberIds: { arrayValue: { values: members.map(str) } } });
const deviceDoc = (uid, groupMessages = true) => doc(`pushDevices/${uid}:0`, {
  uid: str(uid), groupMessages: bool(groupMessages), friendRequests: bool(true), fid: str(fidOf(uid)),
});
const request = (from, to, time) => at(`friendships/${from}:${to}`,
  { fromUid: str(from), toUid: str(to), accepted: bool(false) }, time);

// Serves the Google APIs from memory. fcmError(fid) can return [HTTP code, FCM error code], and
// claimError(step, uid) the response to the "batchGet" or "commit" of a claim.
function backend(initial, { fcmError = () => null, claimError = () => null, onFetch = () => {} } = {}) {
  const store = new Map();
  const state = { clock: now, fetches: 0, sent: [], properties: new Map(), store,
    add: (...added) => added.forEach(entry => store.set(entry.name, entry)) };
  state.add(...initial);
  const relative = name => name.slice(documents.length + 1).split("/");

  function runQuery({ from: [{ collectionId, allDescendants }], where: { fieldFilter }, limit = Infinity }) {
    const filter = fieldFilter.value;
    const time = Date.parse(filter.timestampValue);
    const matches = entry => {
      if (fieldFilter.op === "EQUAL") return entry.fields.uid.stringValue === filter.stringValue;
      if (fieldFilter.op === "IN") {
        assert.ok(filter.arrayValue.values.length <= 30);
        return filter.arrayValue.values.some(({ stringValue }) => stringValue === entry.fields.uid.stringValue);
      }
      const field = Date.parse(entry.fields[fieldFilter.field.fieldPath]?.timestampValue ?? entry.createTime);
      return { GREATER_THAN_OR_EQUAL: field >= time, LESS_THAN: field < time, LESS_THAN_OR_EQUAL: field <= time }[fieldFilter.op];
    };
    return [...store.values()].filter(({ name }) => {
      const path = relative(name);
      return path.at(-2) === collectionId && (allDescendants || path.length === 2);
    }).filter(matches).slice(0, limit).map(document => ({ document }));
  }

  let claiming;
  function respond(url, body, method) {
    if (body?.newTransaction) claiming = relative(body.documents[1])[1].split(":")[0];
    const step = body?.newTransaction ? "batchGet" : body?.transaction && url.endsWith(":commit") && "commit";
    const failure = step && claimError(step, claiming);
    if (failure) return failure;
    if (url.endsWith(":runQuery")) return [200, runQuery(body.structuredQuery)];
    if (url.endsWith(":batchGet")) {
      const reads = body.documents.map(name => store.has(name) ? { found: store.get(name) } : { missing: name });
      return [200, body.newTransaction ? [{ transaction: "tx" }, ...reads] : reads];
    }
    if (url.endsWith(":commit")) {
      assert.ok(body.writes.length <= 500);
      for (const write of body.writes) {
        if (write.delete) store.delete(write.delete);
        else {
          assert.equal(write.currentDocument.exists, false);
          assert.ok(!store.has(write.update.name));
          store.set(write.update.name, write.update);
        }
      }
      return [200, {}];
    }
    if (url.endsWith(":rollback")) return [200, {}];
    if (url.endsWith("/messages:send")) {
      const failure = fcmError(body.message.fid);
      if (!failure) state.sent.push(body.message);
      return failure ? [failure[0], { error: { details: [{ "@type": "x.FcmError", errorCode: failure[1] }] } }] : [200, {}];
    }
    const name = `${documents}/${decodeURIComponent(url.split("/documents/")[1].split("?")[0])}`;
    if (!store.has(name)) return [404, {}];
    if (method === "delete") store.delete(name);
    return [200, store.get(name) ?? {}];
  }

  const api = script({
    console: { error() {}, warn() {} },
    Date: class extends Date { static now() { return state.clock; } },
    LockService: { getScriptLock: () => ({ tryLock: () => true, releaseLock() {} }) },
    PropertiesService: { getScriptProperties: () => ({
      getProperty: key => state.properties.get(key) ?? null,
      setProperty: (key, saved) => {
        assert.ok(saved.length <= 9 * 1024);
        state.properties.set(key, saved);
      },
    }) },
    ScriptApp: { getOAuthToken: () => "test-token" },
    UrlFetchApp: { fetch(url, { payload, method }) {
      state.fetches++;
      onFetch(state);
      const [code, result] = respond(url, payload && JSON.parse(payload), method);
      return { getResponseCode: () => code, getContentText: () => JSON.stringify(result) };
    } },
  });
  // Returns the fetches and the recipients of one poll.
  state.poll = (time, usage) => {
    const [fetches, sent, total] = [state.fetches, state.sent.length, usage?.total];
    state.clock = time;
    const complete = api.pollTrainUsPush(api.googleRequest("test-token"), time, time - minute, usage);
    if (usage) assert.equal(usage.total - total, state.fetches - fetches);
    return { complete, fetches: state.fetches - fetches, to: state.sent.slice(sent).map(({ data }) => data.uid) };
  };
  state.run = time => {
    state.clock = time;
    return api.runTrainUsPush();
  };
  state.count = collection => [...store.keys()].filter(name => relative(name).at(-2) === collection).length;
  return state;
}

const newUsage = () => ({ total: 0, authors: new Map() });

test("polling sends only to current opted-in group members and skips a claim from another worker", () => {
  const event = doc("groups/group/messages/msg", { authorUid: str("sender") });
  const state = backend([event, groupDoc("group", ["sender", "receiver", "off", "claimed"]),
    ...["sender", "receiver", "claimed", "outsider"].map(uid => deviceDoc(uid)), deviceDoc("off", false)]);
  const claim = createHash("sha256").update(`${socialPushEventId({
    ref: { path: "groups/group/messages/msg" },
    createTime: new Timestamp(Math.floor(Date.parse(createTime) / 1000), 123456000),
  })}:claimed:0`).digest("hex");
  state.add(doc(`pushDeliveries/${claim}`, {}));

  state.poll(now);
  state.poll(now + minute);
  assert.deepEqual(state.sent, [{
    fid: fidOf("receiver"), data: { uid: "receiver", eventId: "msg", destination: "group", groupId: "group" },
    android: { priority: "HIGH", ttl: "3540s" },
  }]);
});

test("one author writing every 2 seconds to 20 members stays within a small fetch count", () => {
  const members = Array.from({ length: 20 }, (_, index) => `user${index}`);
  const state = backend([groupDoc("group", members), groupDoc("alone", ["user0"]), ...members.map(uid => deviceDoc(uid))]);
  const spam = (group, run) => {
    for (let index = 0; index < 30; index++) {
      const time = now + run * minute - index * 2000;
      state.add(message(group, `${group}-${time}`, "user0", time));
    }
  };
  const usage = newUsage();
  const perRun = [0, 1, 2, 3].map(run => {
    spam("group", run);
    return state.poll(now + run * minute, usage).fetches;
  });
  // Two event queries, one read each for groups, devices and claims, then a claim of two and a send per device.
  assert.deepEqual(perRun, Array(4).fill(5 + 19 * 3));
  assert.equal(state.sent.length, 4 * 19);
  assert.equal(usage.authors.get("user0"), 4 * (1 + 19 * 3));
  // Nothing new: the earlier claims cost one read, and older messages are not sent again.
  assert.deepEqual(state.poll(now + 4 * minute, usage), { complete: true, fetches: 5, to: [] });

  spam("alone", 60);
  assert.equal(state.poll(now + 60 * minute, usage).fetches, 3);
});

test("a single push covers a group's pending messages without hiding them from another author", () => {
  const state = backend([groupDoc("group", ["a", "b", "c"]), ...["a", "b", "c"].map(uid => deviceDoc(uid)),
    message("group", "1", "a", now - 4000), message("group", "2", "b", now - 3000), message("group", "3", "a", now - 2000)]);
  state.poll(now);
  assert.deepEqual(state.sent.map(({ data }) => [data.uid, data.eventId]).sort(), [["a", "2"], ["b", "3"], ["c", "3"]]);
  assert.deepEqual(state.poll(now + minute).to, []);
});

test("an author at the daily limit loses only their own pushes, also for friend requests", () => {
  const targets = Array.from({ length: 1100 }, (_, index) => `target${index}`);
  const state = backend([...targets.flatMap(uid => [doc(`profiles/${uid}`, {}), deviceDoc(uid), request("spammer", uid, now - 1000)]),
    groupDoc("group", ["spammer", "friend", "reader"]), deviceDoc("reader"),
    message("group", "theirs", "friend", now - 3000), message("group", "spam", "spammer", now - 2000)]);
  const usage = newUsage();
  const first = state.poll(now, usage);
  assert.ok(first.to.length > 900 && first.to.length < 1000);
  assert.ok(usage.authors.get("spammer") >= 3000 && usage.authors.get("spammer") < 3010);
  // The spammer's newer message stood for the friend's message but was not sent, so the next run has to look again.
  assert.equal(first.complete, false);
  assert.ok(!first.to.includes("reader"));

  const second = state.poll(now + minute, usage);
  assert.deepEqual([second.complete, second.to, state.sent.at(-1).data.eventId], [true, ["reader"], "theirs"]);
  state.add(message("group", "reply", "friend", now + 2 * minute));
  assert.deepEqual(state.poll(now + 2 * minute, usage).to, ["reader"]);
});

test("usage survives between runs, fits its property and restarts the next UTC day", () => {
  const state = backend([groupDoc("group", ["a", "b"]), deviceDoc("b"), message("group", "1", "a", now - 1000)]);
  const authors = Array.from({ length: 400 }, (_, index) => [`${index}`.padStart(28, "u"), 1]);
  state.properties.set("trainus.pushUsage", JSON.stringify({ day: "2026-12-06", authors: [...authors, ["a", 3000]] }));
  state.run(now);
  assert.equal(state.sent.length, 0);
  const saved = JSON.parse(state.properties.get("trainus.pushUsage"));
  assert.deepEqual(saved.authors[0], ["a", 3000]);

  const tomorrow = now + 24 * 60 * minute;
  state.add(message("group", "2", "a", tomorrow - 1000));
  state.run(tomorrow);
  assert.equal(state.sent.length, 1);
  assert.deepEqual(JSON.parse(state.properties.get("trainus.pushUsage")), { day: "2026-12-07", total: 8, authors: [["a", 4]] });
});

test("a caught-up push survives an FCM outage without using up fetches or the author's limit", () => {
  let outage = true;
  const members = Array.from({ length: 20 }, (_, index) => `user${index}`);
  const state = backend([groupDoc("group", members), ...members.map(uid => deviceDoc(uid)),
    message("group", "msg", "user0", now - 10 * minute)], { fcmError: () => outage ? [503, "UNAVAILABLE"] : null });
  const checkpoint = String(now - 15 * minute);
  state.properties.set("trainus.lastSuccessfulPoll", checkpoint);
  state.properties.set("trainus.lastCleanup", String(now));
  for (let run = 0; run < 20; run++) assert.throws(() => state.run(now + run * minute), /another pass/);
  // Each run gives up after three people, with a claim of two, a send and the release of the claim.
  assert.equal(state.fetches, 20 * (5 + 3 * 4));
  assert.equal(state.count("pushDeliveries"), 0);
  assert.equal(state.properties.get("trainus.lastSuccessfulPoll"), checkpoint);
  assert.deepEqual(JSON.parse(state.properties.get("trainus.pushUsage")).authors, [["user0", 20]]);

  outage = false;
  state.run(now + 20 * minute);
  state.run(now + 21 * minute);
  assert.equal(state.sent.length, 19);
  assert.equal(state.properties.get("trainus.lastSuccessfulPoll"), String(now + 21 * minute));
});

test("aborted claims are tried again without stopping other deliveries, and finished ones are not", () => {
  const aborted = [409, { error: { status: "ABORTED" } }];
  const errors = { a: { batchGet: aborted }, b: { commit: aborted }, c: { batchGet: [409, [{ error: { status: "ABORTED" } }]] },
    d: { commit: aborted }, done: { commit: [409, { error: { status: "ALREADY_EXISTS" } }] } };
  const members = ["sender", "a", "b", "c", "d", "done", "ok"];
  const state = backend([groupDoc("group", members), ...members.map(uid => deviceDoc(uid)),
    message("group", "msg", "sender", now - 1000)], { claimError: (step, uid) => errors[uid]?.[step] });
  const first = state.poll(now);
  assert.deepEqual([first.complete, first.to], [false, ["ok"]]);
  for (const uid of ["a", "b", "c", "d"]) delete errors[uid];
  const second = state.poll(now + minute);
  assert.deepEqual([second.complete, second.to], [true, ["a", "b", "c", "d"]]);
});

test("one person's failing devices do not stop the others, and retries end after an hour", () => {
  const slots = Array.from({ length: 5 }, (_, index) => ({ ...deviceDoc("busy"), name: `${documents}/pushDevices/busy:${index}` }));
  const state = backend([groupDoc("group", ["a", "busy", "ok"]), ...slots, deviceDoc("ok"),
    message("group", "msg", "a", now - 1000)], { fcmError: fid => fid === fidOf("busy") ? [503, "UNAVAILABLE"] : null });
  assert.throws(() => state.run(now), /another pass/);
  assert.deepEqual(state.sent.map(({ data }) => data.uid), ["ok"]);
  state.run(now + 60 * minute);
  assert.equal(state.properties.get("trainus.lastSuccessfulPoll"), String(now + 60 * minute));
});

test("the daily total stops push work quietly, keeps the cleanup and restarts the next UTC day", () => {
  const members = Array.from({ length: 20 }, (_, index) => `user${index}`);
  const midnight = Date.parse("2026-12-07T00:00:00Z");
  const time = midnight - 10 * minute;
  const state = backend([groupDoc("group", members), ...members.map(uid => deviceDoc(uid)),
    message("group", "msg", "user0", time - 1000), message("group", "old", "user0", now - 30 * 24 * 60 * minute)]);
  const stored = () => JSON.parse(state.properties.get("trainus.pushUsage"));
  state.properties.set("trainus.lastCleanup", String(time));
  state.properties.set("trainus.pushUsage", JSON.stringify({ day: "2026-12-06", total: 11_970, authors: [] }));
  state.run(time);
  const partial = state.sent.length;
  assert.ok(partial > 0 && partial < 19);
  assert.ok(stored().total > 11_990 && stored().total <= 12_000);
  assert.equal(state.fetches, stored().total - 11_970);

  const before = state.fetches;
  state.run(time + minute);
  assert.equal(state.fetches, before);
  state.properties.delete("trainus.lastCleanup");
  state.run(time + 2 * minute);
  assert.equal(state.count("messages"), 1);

  state.run(midnight);
  assert.equal(state.sent.length, 19);
  assert.equal(stored().day, "2026-12-07");
});

test("large lookups stop at the daily total and at the author's limit", () => {
  const members = Array.from({ length: 1200 }, (_, index) => `user${index}`);
  const state = backend([groupDoc("group", members), message("group", "msg", "user0", now - 1000)]);
  assert.ok(state.poll(now, { total: 0, authors: new Map([["user0", 2999]]) }).fetches <= 5);

  state.properties.set("trainus.lastCleanup", String(now));
  state.properties.set("trainus.pushUsage", JSON.stringify({ day: "2026-12-06", total: 11_980, authors: [] }));
  state.fetches = 0;
  state.run(now);
  assert.equal(state.fetches, 20);

  // The version before the total stored only the authors.
  const authors = ["a", "b", "c", "d"].map(author => [author, 3000]);
  state.properties.set("trainus.pushUsage", JSON.stringify({ day: "2026-12-06", authors }));
  state.run(now);
  assert.equal(state.fetches, 20);
});

test("failing devices do not block other recipients, the checkpoint or the cleanup", () => {
  const failures = { [fidOf("fake")]: [400, "INVALID_ARGUMENT"], [fidOf("busy")]: [503, "UNAVAILABLE"],
    [fidOf("gone")]: [404, "UNREGISTERED"] };
  const members = ["sender", "fake", "busy", "gone", "ok"];
  const state = backend([groupDoc("group", members), ...members.map(uid => deviceDoc(uid)),
    message("group", "msg", "sender", now - 1000), message("group", "old", "sender", now - 30 * 24 * 60 * minute)],
  { fcmError: fid => failures[fid] });
  assert.throws(() => state.run(now), /another pass/);
  assert.deepEqual(state.sent.map(({ data }) => data.uid), ["ok"]);
  assert.equal(state.properties.has("trainus.lastSuccessfulPoll"), false);
  assert.equal(state.count("messages"), 1);
  assert.ok(state.store.has(`${documents}/pushDevices/fake:0`));
  assert.ok(!state.store.has(`${documents}/pushDevices/gone:0`));

  // Only the transient failure is tried again. The permanent one does not hold the checkpoint.
  delete failures[fidOf("busy")];
  state.run(now + minute);
  assert.equal(state.properties.get("trainus.lastSuccessfulPoll"), String(now + minute));
  delete failures[fidOf("fake")];
  state.run(now + 2 * minute);
  assert.deepEqual(state.sent.map(({ data }) => data.uid), ["ok", "busy"]);
});

test("a slow run stops before the script limit, records its usage and continues in the next run", () => {
  let delay = 20_000;
  const members = Array.from({ length: 20 }, (_, index) => `user${index}`);
  const state = backend([groupDoc("group", members), ...members.map(uid => deviceDoc(uid)),
    message("group", "msg", "user0", now - 1000)], { onFetch: current => { current.clock += delay; } });
  assert.throws(() => state.run(now), /another pass/);
  assert.ok(state.clock - now < 6 * minute);
  assert.equal(state.properties.has("trainus.lastSuccessfulPoll"), false);
  assert.ok(JSON.parse(state.properties.get("trainus.pushUsage")).authors[0][1] > 0);
  delay = 0;
  state.run(now + 10 * minute);
  assert.equal(state.sent.length, 19);
  assert.equal(new Set(state.sent.map(({ fid }) => fid)).size, 19);
});

test("the hourly cleanup drains a backlog in bounded batches and respects the configured UTC retention", () => {
  const expired = Date.parse("2026-12-03T23:59:59Z");
  const claim = index => doc(`pushDeliveries/${index}`, { expireAt: { timestampValue: new Date(now - 1).toISOString() } });
  const state = backend([doc("appConfig/chat", { retentionDays: { integerValue: "3" } }),
    message("group", "kept", "a", Date.parse("2026-12-04T00:00:00Z")),
    ...Array.from({ length: 2300 }, (_, index) => message("group", `old${index}`, "a", expired)),
    ...Array.from({ length: 700 }, (_, index) => claim(index))]);
  state.run(now);
  assert.deepEqual([state.count("messages"), state.count("pushDeliveries"), state.fetches], [301, 0, 2 + 4 + 1 + 8]);
  state.run(now + minute);
  assert.equal(state.count("messages"), 301);
  state.run(now + 60 * minute);
  assert.equal(state.count("messages"), 1);
  assert.ok(state.store.has(`${documents}/groups/group/messages/kept`));
});

test("installation validates FCM without sending before scheduling a single minute trigger", () => {
  let installs = 0;
  let validations = 0;
  const { installTrainUsPush } = script({
    console: { log() {} },
    UrlFetchApp: { fetch(url, options) {
      if (url.endsWith("/messages:send")) {
        assert.equal(JSON.parse(options.payload).validate_only, true);
        validations++;
      }
      return { getResponseCode: () => 200, getContentText: () => url.endsWith(":runQuery") ? "[]" : "{}" };
    } },
    ScriptApp: {
      getOAuthToken: () => "test-token",
      getProjectTriggers: () => installs ? [{ getHandlerFunction: () => "runTrainUsPush" }] : [],
      newTrigger(handler) {
        assert.equal(handler, "runTrainUsPush");
        return { timeBased: () => ({ everyMinutes(minutes) {
          assert.equal(minutes, 1);
          return { create: () => { installs++; } };
        } }) };
      },
    },
  });
  installTrainUsPush();
  installTrainUsPush();
  assert.equal(installs, 1);
  assert.equal(validations, 2);
});
