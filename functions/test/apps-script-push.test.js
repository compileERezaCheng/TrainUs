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
  return runInNewContext(`${source}\n({ clearExpiredMessages, deliverEvent, deliveryKey, installTrainUsPush, pollTrainUsPush })`, {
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

test("polling sends only to current opted-in group members and skips a claim from another worker", () => {
  const { pollTrainUsPush } = script();
  const event = doc("groups/group/messages/msg", { authorUid: str("sender") });
  const group = doc("groups/group", { memberIds: { arrayValue: { values: ["sender", "receiver"].map(str) } } });
  const device = doc("pushDevices/active", { uid: str("receiver"), groupMessages: bool(true), fid: str("c".repeat(22)) });
  const off = doc("pushDevices/off", { uid: str("receiver"), groupMessages: bool(false) });
  const claims = new Map();
  const messages = [];
  const request = (url, body) => {
    if (url.endsWith(":runQuery")) {
      const { from, where } = body.structuredQuery;
      const collection = from[0].collectionId;
      if (collection === "friendships") {
        assert.equal(where.fieldFilter.field.fieldPath, "createdAt");
        assert.equal(where.fieldFilter.op, "GREATER_THAN_OR_EQUAL");
        return [];
      }
      if (collection === "messages") return [{ document: event }];
      assert.equal(collection, "pushDevices");
      assert.equal(where.fieldFilter.value.stringValue, "receiver");
      return [{ document: device }, { document: off }];
    }
    if (url.endsWith("/groups/group")) return group;
    if (url.endsWith(":batchGet")) {
      const [sourceName, deviceName, groupName, claimName] = body.documents;
      assert.deepEqual(Array.from([sourceName, deviceName, groupName]), [event.name, device.name, group.name]);
      return [{ transaction: "tx" }, ...[event, group, device, claims.get(claimName)].filter(Boolean).map(found => ({ found }))];
    }
    if (url.endsWith(":commit")) {
      assert.equal(body.transaction, "tx");
      const [write] = body.writes;
      assert.equal(write.currentDocument.exists, false);
      claims.set(write.update.name, write.update);
      return {};
    }
    if (url.endsWith(":rollback")) return {};
    assert.ok(url.endsWith("/messages:send"));
    messages.push(JSON.parse(JSON.stringify(body.message)));
  };

  pollTrainUsPush(request, now, now - 60_000);
  pollTrainUsPush(request, now, now - 60_000);
  assert.equal(claims.size, 1);
  assert.deepEqual(messages, [{
    fid: "c".repeat(22), data: { uid: "receiver", eventId: "msg", destination: "group", groupId: "group" },
    android: { priority: "HIGH", ttl: "3540s" },
  }]);
});

test("chat cleanup respects the configured UTC retention and bounds the write batch", () => {
  const { clearExpiredMessages } = script();
  const old = doc("groups/group/messages/old", {});
  const unrelated = doc("unrelated/doc/messages/old", {});
  const request = (url, body) => {
    if (url.endsWith("/appConfig/chat")) return { fields: { retentionDays: { integerValue: "3" } } };
    if (url.endsWith(":runQuery")) {
      const { from, where, limit } = body.structuredQuery;
      assert.equal(from[0].collectionId, "messages");
      assert.equal(from[0].allDescendants, true);
      assert.equal(where.fieldFilter.op, "LESS_THAN");
      assert.equal(where.fieldFilter.value.timestampValue, "2026-12-04T00:00:00.000Z");
      assert.equal(limit, 100);
      return [{ document: old }, { document: unrelated }];
    }
    assert.ok(url.endsWith(":commit"));
    assert.deepEqual(JSON.parse(JSON.stringify(body.writes)), [{ delete: old.name }]);
  };
  clearExpiredMessages(request, now);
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
