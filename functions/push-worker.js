const { initializeApp } = require("firebase-admin/app");
const { getFirestore, Timestamp } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { setTimeout: delay } = require("node:timers/promises");
const { deliveryWindow, sendSocialPush, socialPushEventId } = require("./social-push");

function isSocialPushCandidate(change, now) {
  if (change.type === "removed" || !change.doc.createTime ||
      now - change.doc.createTime.toMillis() >= deliveryWindow) return false;
  const path = change.doc.ref.path.split("/");
  return (path.length === 2 && path[0] === "friendships") ||
    (path.length === 4 && path[0] === "groups" && path[2] === "messages");
}

function watchSocialPush(db, send, onWatchError, logger = console) {
  let closed = false;
  let pending = Promise.resolve();
  const readyStreams = new Set();

  function enqueue(task) {
    pending = pending.then(() => {
      if (!closed) return task();
    }).catch((error) => logger.error("Push worker operation failed:", error.code ?? error.name));
  }

  function receive(snapshot) {
    const now = Date.now();
    for (const change of snapshot.docChanges()) {
      if (!isSocialPushCandidate(change, now)) continue;
      const event = change.doc;
      enqueue(async () => {
        // The delivery claim prevents duplicates across retries, restarts and concurrent workers.
        for (const wait of [0, 1000, 4000]) {
          if (wait) await delay(wait);
          if (closed) return;
          try {
            await sendSocialPush(db, event, socialPushEventId(event), send);
            return;
          } catch (error) {
            logger.error("Push delivery attempt failed:", error.code ?? error.name);
          }
        }
      });
    }
  }

  const receiveFrom = (stream) => (snapshot) => {
    if (!readyStreams.has(stream)) {
      readyStreams.add(stream);
      if (readyStreams.size === 2) logger.log("Push worker connected to Firestore.");
    }
    receive(snapshot);
  };
  const stopFriends = db.collection("friendships").where("accepted", "==", false)
    .onSnapshot(receiveFrom("friendships"), onWatchError);
  const recentMessages = () => db.collectionGroup("messages")
    .where("createdAt", ">=", Timestamp.fromMillis(Date.now() - deliveryWindow))
    .onSnapshot(receiveFrom("messages"), onWatchError);
  let stopMessages = recentMessages();

  const refresh = setInterval(() => {
    stopMessages();
    stopMessages = recentMessages();
    enqueue(async () => {
      const expired = await db.collection("pushDeliveries").where("expireAt", "<=", Timestamp.now()).limit(200).get();
      if (expired.empty) return;
      const batch = db.batch();
      expired.docs.forEach((doc) => batch.delete(doc.ref));
      await batch.commit();
    });
  }, deliveryWindow);

  return async () => {
    closed = true;
    clearInterval(refresh);
    stopFriends();
    stopMessages();
    await pending;
  };
}

if (require.main === module) {
  const projectId = process.argv[2];
  const emulator = Boolean(process.env.FIRESTORE_EMULATOR_HOST);
  if (!projectId || projectId.startsWith("demo-") !== emulator) {
    console.error("Supply the Firebase project ID. Only use demo-* projects with FIRESTORE_EMULATOR_HOST.");
    process.exitCode = 1;
  } else {
    const app = initializeApp({ projectId });
    const db = getFirestore(app);
    const send = emulator
      ? async ({ data }) => console.log("Simulated push:", data.destination)
      : (message) => getMessaging(app).send(message);
    let stopping = false;
    async function shutdown() {
      if (stopping) return;
      stopping = true;
      await stop();
      await db.terminate();
    }
    const stop = watchSocialPush(db, send, (error) => {
      console.error("Firestore listener stopped:", error.message);
      process.exitCode = 1;
      void shutdown().catch(console.error);
    });
    process.once("SIGINT", () => void shutdown().catch(console.error));
    process.once("SIGTERM", () => void shutdown().catch(console.error));
    console.log("TrainUs push worker started for " + projectId + (emulator ? " (emulator)." : "."));
  }
}

module.exports = { isSocialPushCandidate, watchSocialPush };
