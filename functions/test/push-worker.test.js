const assert = require("node:assert/strict");
const { test } = require("node:test");
const { Timestamp } = require("firebase-admin/firestore");
const { isSocialPushCandidate, watchSocialPush } = require("../push-worker");
const { deliveryWindow, socialPushEventId } = require("../social-push");

const now = Date.parse("2026-12-05T12:00:00Z");
function change(path, createdAt = now, type = "added") {
  return { type, doc: { ref: { path }, createTime: Timestamp.fromMillis(createdAt) } };
}

test("the worker ignores expired, removed and unrelated documents", () => {
  assert.equal(isSocialPushCandidate(change("friendships/sender:recipient"), now), true);
  assert.equal(isSocialPushCandidate(change("groups/group/messages/msg", now, "modified"), now), true);
  assert.equal(isSocialPushCandidate(change("groups/group/messages/msg", now - deliveryWindow), now), false);
  assert.equal(isSocialPushCandidate(change("groups/group/messages/msg", now, "removed"), now), false);
  assert.equal(isSocialPushCandidate(change("other/group/messages/msg"), now), false);
});

test("event identity survives redelivery and distinguishes recreated requests and message paths", () => {
  const path = "friendships/sender:recipient";
  assert.equal(socialPushEventId(change(path).doc), socialPushEventId(change(path).doc));
  assert.notEqual(socialPushEventId(change(path).doc), socialPushEventId(change(path, now + 1).doc));
  assert.notEqual(socialPushEventId(change("groups/a/messages/msg").doc), socialPushEventId(change("groups/b/messages/msg").doc));
});

test("the worker watches pending requests and recent group messages and stops both listeners", async () => {
  const watched = [];
  const closed = [];
  const query = (name) => ({
    where(field, operator, value) {
      return {
        onSnapshot() {
          watched.push({ name, field, operator, value });
          return () => closed.push(name);
        },
      };
    },
  });
  const db = { collection: query, collectionGroup: query };
  const stop = watchSocialPush(db, () => assert.fail("Unexpected push"), assert.fail);
  try {
    assert.deepEqual(watched[0], { name: "friendships", field: "accepted", operator: "==", value: false });
    const messages = watched[1];
    assert.equal(messages.name, "messages");
    assert.equal(messages.field, "createdAt");
    assert.equal(messages.operator, ">=");
    assert.ok(Date.now() - messages.value.toMillis() >= deliveryWindow);
  } finally {
    await stop();
  }
  assert.deepEqual(closed, ["friendships", "messages"]);
});

test("a watched friend request is sent once using the existing delivery claim", async () => {
  const { doc } = change("friendships/sender:recipient", Date.now());
  const data = { fromUid: "sender", toUid: "recipient", accepted: false };
  Object.assign(doc, { id: "sender:recipient", exists: true, get: (field) => data[field] });
  Object.assign(doc.ref, { parent: { id: "friendships" }, get: async () => doc });

  const device = {
    id: "installation", ref: "device",
    get: (field) => ({ uid: "recipient", fid: "c".repeat(22), friendRequests: true })[field],
  };
  let receive;
  const query = { onSnapshot: () => () => {} };
  const claims = new Set();
  const db = {
    collectionGroup: () => ({ where: () => query }),
    collection(name) {
      if (name === "friendships") return { where: () => ({ onSnapshot: (listener) => {
        receive = listener;
        return () => {};
      } }) };
      if (name === "pushDevices") return { where: () => ({ limit: () => ({ get: async () => ({ docs: [device] }) }) }) };
      return { doc: (id) => name + "/" + id };
    },
    runTransaction: (operation) => operation({
      get: async (ref) => {
        if (ref === device.ref) return device;
        if (ref === doc.ref) return doc;
        return { exists: ref === "profiles/recipient" || claims.has(ref) };
      },
      create: (ref) => claims.add(ref),
    }),
  };
  const sent = [];
  const stop = watchSocialPush(db, async (payload) => sent.push(payload), assert.fail);
  try {
    const snapshot = { docChanges: () => [{ type: "added", doc }] };
    receive(snapshot);
    receive(snapshot);
    await new Promise(setImmediate);
    assert.equal(sent.length, 1);
    assert.equal(sent[0].fid, device.get("fid"));
    assert.deepEqual(sent[0].data, { uid: "recipient", eventId: doc.id, destination: "friend_requests" });
    assert.equal(claims.size, 1);
  } finally {
    await stop();
  }
});
