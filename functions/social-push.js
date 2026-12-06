const { createHash } = require("node:crypto");
const { Timestamp } = require("firebase-admin/firestore");

const deliveryWindow = 60 * 60 * 1000;
const unregisteredInstallation = "messaging/installation-id-not-registered";

function socialPushEventId(snapshot) {
  const { seconds, nanoseconds } = snapshot.createTime;
  return snapshot.ref.path + ":" + seconds + ":" + nanoseconds;
}

async function sendSocialPush(db, snapshot, eventId, send) {
  const age = Date.now() - snapshot.createTime.toMillis();
  if (age >= deliveryWindow) return;
  const source = await snapshot.ref.get();
  if (!source.exists || !source.createTime.isEqual(snapshot.createTime)) return;

  const group = source.ref.parent.id === "messages" ? source.ref.parent.parent : null;
  let recipients;
  if (group) {
    const currentGroup = await group.get();
    const members = currentGroup.get("memberIds");
    const author = source.get("authorUid");
    if (currentGroup.get("archived") || !Array.isArray(members) || !members.includes(author)) return;
    recipients = [...new Set(members)].filter(uid => uid !== author);
  } else {
    const from = source.get("fromUid");
    const to = source.get("toUid");
    if (typeof from !== "string" || typeof to !== "string" || !from || !to || from === to ||
        source.id !== from + ":" + to || source.get("accepted") !== false) return;
    recipients = [to];
  }

  const preference = group ? "groupMessages" : "friendRequests";
  const devices = db.collection("pushDevices");
  for (const uid of recipients) {
    const active = await devices.where("uid", "==", uid).limit(10).get();
    for (const device of active.docs) {
      if (device.get(preference) !== true) continue;
      const key = createHash("sha256").update(eventId + ":" + device.id).digest("hex");
      const delivery = db.collection("pushDeliveries").doc(key);
      const fid = await db.runTransaction(async tx => {
        const [binding, claimed, current, authorization] = await Promise.all([
          tx.get(device.ref), tx.get(delivery), tx.get(source.ref),
          tx.get(group ?? db.collection("profiles").doc(uid)),
        ]);
        if (claimed.exists || binding.get("uid") !== uid || binding.get(preference) !== true ||
            !current.exists || !current.createTime.isEqual(snapshot.createTime) || !authorization.exists) return null;
        if (group) {
          const members = authorization.get("memberIds");
          if (authorization.get("archived") || !Array.isArray(members) ||
              !members.includes(uid) || !members.includes(current.get("authorUid"))) return null;
        } else if (current.get("accepted") !== false) return null;
        const fid = binding.get("fid");
        if (typeof fid !== "string" || !/^[A-Za-z0-9_-]{22}$/.test(fid)) return null;
        // shortcut: the claim survives an uncertain FCM outcome, add delivery receipts if guaranteed retries become necessary.
        tx.create(delivery, { expireAt: Timestamp.fromMillis(snapshot.createTime.toMillis() + 2 * deliveryWindow) });
        return fid;
      });
      if (!fid) continue;

      const data = { uid, eventId: source.id, destination: group ? "group" : "friend_requests" };
      if (group) data.groupId = group.id;
      try {
        await send({ fid, data, android: { priority: "high", ttl: Math.max(0, deliveryWindow - age) } });
      } catch (error) {
        if (error.code !== unregisteredInstallation) {
          // A repeat invocation skips this claim and can continue to the remaining devices.
          throw error;
        }
        await db.runTransaction(async tx => {
          const current = await tx.get(device.ref);
          if (current.get("uid") === uid && current.get("fid") === fid) tx.delete(device.ref);
        });
      }
    }
  }
}

module.exports = { deliveryWindow, sendSocialPush, socialPushEventId };
