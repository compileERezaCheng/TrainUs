const projectId = "train-us-beta";
const documents = `projects/${projectId}/databases/(default)/documents`;
const firestore = `https://firestore.googleapis.com/v1/${documents}`;
const fcm = `https://fcm.googleapis.com/v1/projects/${projectId}/messages:send`;
const deliveryWindow = 60 * 60 * 1000;
const overlap = 2 * 60 * 1000;
const checkpointKey = "trainus.lastSuccessfulPoll";
const cleanupKey = "trainus.lastCleanup";
const usageKey = "trainus.pushUsage";
// Apps Script stops a run after 6 minutes.
const pollTimeLimit = 4 * 60 * 1000;
const cleanupTimeLimit = 5 * 60 * 1000;
// Limits per UTC day, in UrlFetch calls. The Google account gets about 20,000 for all its scripts together,
// so the total leaves room for the sign-in script.
const totalDailyFetches = 12000;
const authorDailyFetches = 3000;
// The most fetches a single delivery makes.
const deliveryFetches = 5;
const cleanupBatches = 4;

function installTrainUsPush() {
  const request = googleRequest(ScriptApp.getOAuthToken());
  query(request, "friendships", "createdAt", "GREATER_THAN_OR_EQUAL", timestamp(Date.now()), { limit: 1 });
  query(request, "messages", "createdAt", "GREATER_THAN_OR_EQUAL", timestamp(Date.now()), {
    allDescendants: true, limit: 1,
  });
  // Validate FCM authorization before creating the recurring trigger.
  request(fcm, { validate_only: true, message: { topic: "trainus-health-check", data: { check: "1" } } });
  if (!ScriptApp.getProjectTriggers().some(trigger => trigger.getHandlerFunction() === "runTrainUsPush")) {
    ScriptApp.newTrigger("runTrainUsPush").timeBased().everyMinutes(1).create();
  }
  console.log("TrainUs cloud push scheduled.");
}

function runTrainUsPush() {
  const lock = LockService.getScriptLock();
  if (!lock.tryLock(0)) return;
  try {
    const request = googleRequest(ScriptApp.getOAuthToken());
    const properties = PropertiesService.getScriptProperties();
    const now = Date.now();
    const prior = Number(properties.getProperty(checkpointKey)) || now - deliveryWindow;
    const usage = readUsage(properties, now);
    let failed = false;
    // At the daily total, the checkpoint stays put. The next UTC day starts with the events of the past hour.
    if (!atDailyTotal(usage)) {
      let complete = false;
      try {
        complete = pollTrainUsPush(request, now, prior, usage);
      } catch (error) {
        logFailure("poll", error);
      }
      saveUsage(properties, now, usage);
      if (complete) properties.setProperty(checkpointKey, String(now));
      if (atDailyTotal(usage)) console.warn("TrainUs push reached its daily total and stops until the next UTC day.");
      else failed = !complete;
    }

    // Cleanup has its own schedule, so failing pushes cannot hold it back.
    const lastCleanup = Number(properties.getProperty(cleanupKey));
    if (Math.floor(lastCleanup / deliveryWindow) !== Math.floor(now / deliveryWindow)) {
      properties.setProperty(cleanupKey, String(now));
      for (const clear of [clearExpiredClaims, clearExpiredMessages]) {
        try {
          clear(request, now, now + cleanupTimeLimit);
        } catch (error) {
          failed = true;
          logFailure("cleanup", error);
        }
      }
    }
    if (failed) throw new Error("TrainUs push needs another pass.");
  } finally {
    lock.releaseLock();
  }
}

// Returns whether the checkpoint can advance. Adds all fetches, and those each author caused, to usage.
function pollTrainUsPush(googleApi, now, prior, usage = { total: 0, authors: new Map() }) {
  const request = (...args) => {
    if (usage.total >= totalDailyFetches) throw new Error("The daily push total was reached.");
    usage.total++;
    return googleApi(...args);
  };
  const deadline = Date.now() + pollTimeLimit;
  const charge = (author, count) => usage.authors.set(author, (usage.authors.get(author) ?? 0) + count);
  const withinLimit = event => (usage.authors.get(event.author) ?? 0) < authorDailyFetches;
  const since = Math.max(now - deliveryWindow, prior - overlap);
  const events = [
    query(request, "friendships", "createdAt", "GREATER_THAN_OR_EQUAL", timestamp(since)),
    query(request, "messages", "createdAt", "GREATER_THAN_OR_EQUAL", timestamp(since), { allDescendants: true }),
  ].flat().map(socialEvent)
    .filter(event => event && event.created >= since && event.created <= now && withinLimit(event))
    .sort((first, second) => second.created - first.created);

  const authorizations = batchGet(request, events.map(event => event.authorizationPath));
  const lookups = new Set();
  const pushes = new Map();
  for (const event of events) {
    if (!withinLimit(event)) continue;
    const authorization = authorizations.get(event.authorizationPath);
    const recipients = event.isGroup ? groupRecipients(authorization, event.source) : authorization ? [event.to] : [];
    for (const uid of recipients) {
      if (!withinLimit(event)) break;
      // The Android notification for a group message is generic, so the newest message stands for the older ones.
      // Its claim also covers them in the next run: any message that appears later has a later createTime.
      const key = `${uid}:${event.isGroup ? event.authorizationPath : event.source.name}`;
      if (pushes.has(key)) continue;
      pushes.set(key, { event, uid });
      if (lookups.has(uid)) continue;
      if (lookups.size % 30 === 0) charge(event.author, 1);
      lookups.add(uid);
    }
  }

  const devices = devicesByUser(request, [...lookups]);
  const deliveries = [...pushes.values()].flatMap(({ event, uid }) => (devices.get(uid) ?? [])
    .filter(device => value(device, event.preference) === true)
    .map(device => ({ event, uid, device,
      claimPath: `${documents}/pushDeliveries/${deliveryKey(event.source, event.path, device.name.split("/").at(-1))}` })));
  const claimed = batchGet(request, deliveries.map(delivery => delivery.claimPath));

  let complete = true;
  const unreachable = new Set();
  for (const delivery of deliveries) {
    if (claimed.has(delivery.claimPath)) continue;
    // Temporary failures for three people in a row point to an outage. One person's devices cannot cause this.
    if (atDailyTotal(usage) || unreachable.size === 3) return false;
    const { author } = delivery.event;
    if (!withinLimit(delivery.event) || Date.now() > deadline) {
      // The next run leaves out an author at the limit and picks up older messages from others.
      complete = false;
      continue;
    }
    const before = usage.total;
    try {
      deliver(request, delivery, now);
      unreachable.clear();
    } catch (error) {
      logFailure("delivery", error);
      if (isTransient(error)) {
        // The next run tries again, until the event is an hour old. An outage does not count against the author.
        complete = false;
        unreachable.add(delivery.uid);
        continue;
      }
      // Another transaction got in the way. The next run tries again, or finds the claim of another worker.
      if (error.claimAborted) complete = false;
    }
    charge(author, usage.total - before);
    if (!withinLimit(delivery.event)) console.warn("An author reached the daily TrainUs push limit.");
  }
  return complete;
}

function socialEvent(source) {
  const path = source.name.slice(documents.length + 1).split("/");
  const created = Date.parse(source.createTime);
  if (path.length === 4 && path[0] === "groups" && path[2] === "messages") {
    return { source, path, created, isGroup: true, author: value(source, "authorUid"),
      authorizationPath: `${documents}/groups/${path[1]}`, preference: "groupMessages" };
  }
  const from = value(source, "fromUid");
  const to = value(source, "toUid");
  if (path.length !== 2 || path[0] !== "friendships" || value(source, "accepted") !== false ||
      !from || !to || from === to || path[1] !== `${from}:${to}`) return null;
  return { source, path, created, isGroup: false, author: from, to,
    authorizationPath: `${documents}/profiles/${to}`, preference: "friendRequests" };
}

function deliver(request, { event, uid, device, claimPath }, now) {
  const { source, path, isGroup, authorizationPath, preference } = event;
  let fid;
  try {
    fid = claimDelivery(request, source, device, authorizationPath, claimPath, uid, preference, isGroup);
  } catch (error) {
    if (error.status === "ALREADY_EXISTS") return;
    error.claimAborted = error.code === 409;
    throw error;
  }
  if (!fid) return;

  const data = { uid, eventId: path.at(-1), destination: isGroup ? "group" : "friend_requests" };
  if (isGroup) data.groupId = path[1];
  const ttl = Math.max(0, Math.floor((event.created + deliveryWindow - now) / 1000));
  try {
    request(fcm, { message: { fid, data, android: { priority: "HIGH", ttl: `${ttl}s` } } });
  } catch (error) {
    if (error.fcmCode !== "UNREGISTERED" && error.fcmCode !== "INSTALLATION_ID_NOT_REGISTERED") {
      // Other rejections are final for this device. They keep the claim and do not hold the checkpoint.
      // A repeated send replaces the same Android notification.
      if (isTransient(error)) request(`${firestore}:commit`, { writes: [{ delete: claimPath }] });
      throw error;
    }
    const latest = request(documentUrl(device.name), null, [404]);
    if (latest && value(latest, "uid") === uid && value(latest, "fid") === fid) {
      request(`${documentUrl(device.name)}?currentDocument.updateTime=${encodeURIComponent(latest.updateTime)}`,
        null, [404, 409, 412], "delete");
    }
  }
}

function claimDelivery(request, event, device, authorizationPath, claimPath, uid, preference, isGroup) {
  const reads = request(`${firestore}:batchGet`, {
    documents: [event.name, device.name, authorizationPath, claimPath],
    newTransaction: { readWrite: {} },
  });
  const transaction = reads.find(entry => entry.transaction)?.transaction;
  const found = new Map(reads.filter(entry => entry.found).map(entry => [entry.found.name, entry.found]));
  const current = found.get(event.name);
  const binding = found.get(device.name);
  const authorization = found.get(authorizationPath);
  const fid = value(binding, "fid");
  if (!transaction) throw new Error("Firestore did not return a delivery transaction.");
  if (found.has(claimPath) || !authorization || current?.createTime !== event.createTime ||
      value(binding, "uid") !== uid || value(binding, preference) !== true ||
      !/^[A-Za-z0-9_-]{22}$/.test(fid ?? "") ||
      (isGroup ? !groupRecipients(authorization, current).includes(uid) : value(current, "accepted") !== false)) {
    request(`${firestore}:rollback`, { transaction }, [409]);
    return null;
  }

  const expiry = Date.parse(event.createTime) + 2 * deliveryWindow;
  request(`${firestore}:commit`, { transaction, writes: [{
    update: { name: claimPath, fields: { expireAt: timestamp(expiry) } },
    currentDocument: { exists: false },
  }] });
  return fid;
}

function groupRecipients(group, event) {
  const members = group?.fields?.memberIds?.arrayValue?.values?.map(member => member.stringValue) ?? [];
  const author = value(event, "authorUid");
  if (value(group, "archived") || !author || !members.includes(author)) return [];
  return [...new Set(members)].filter(uid => uid && uid !== author);
}

function deliveryKey(event, path, deviceId) {
  const seconds = Math.floor(Date.parse(event.createTime) / 1000);
  const fraction = event.createTime.match(/\.(\d+)Z$/)?.[1] ?? "";
  const nanos = Number(fraction.padEnd(9, "0"));
  const key = `${path.join("/")}:${seconds}:${nanos}:${deviceId}`;
  return Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, key, Utilities.Charset.UTF_8)
    .map(byte => (byte & 255).toString(16).padStart(2, "0")).join("");
}

function clearExpiredClaims(request, now, deadline) {
  deleteInBatches(request, deadline, () =>
    query(request, "pushDeliveries", "expireAt", "LESS_THAN_OR_EQUAL", timestamp(now), { limit: 500 }));
}

function clearExpiredMessages(request, now, deadline) {
  const config = request(`${firestore}/appConfig/chat`, null, [404]);
  const configured = Number(config?.fields?.retentionDays?.integerValue);
  const days = Number.isInteger(configured) && configured >= 1 && configured <= 365 ? configured : 7;
  const day = 24 * 60 * 60 * 1000;
  const cutoff = Math.floor(now / day) * day - (days - 1) * day;
  deleteInBatches(request, deadline, () =>
    query(request, "messages", "createdAt", "LESS_THAN", timestamp(cutoff), { allDescendants: true, limit: 500 }),
  message => /^groups\/[^/]+\/messages\/[^/]+$/.test(message.name.slice(documents.length + 1)));
}

function deleteInBatches(request, deadline, nextPage, canDelete = () => true) {
  for (let batch = 0; batch < cleanupBatches && Date.now() < deadline; batch++) {
    const page = nextPage();
    const expired = page.filter(canDelete);
    if (expired.length) request(`${firestore}:commit`, { writes: expired.map(document => ({ delete: document.name })) });
    if (page.length < 500 || !expired.length) return;
  }
}

function readUsage(properties, now) {
  const saved = JSON.parse(properties.getProperty(usageKey) || "{}");
  const authors = new Map(saved.day === utcDay(now) ? saved.authors : []);
  // Values stored by the previous version have no total.
  const total = saved.day === utcDay(now) && saved.total || [...authors.values()].reduce((sum, count) => sum + count, 0);
  return { total, authors };
}

function atDailyTotal(usage) {
  return usage.total + deliveryFetches > totalDailyFetches;
}

function saveUsage(properties, now, usage) {
  // A script property holds 9 KB. The authors with the least use are dropped first.
  const authors = [...usage.authors].sort((first, second) => second[1] - first[1]).slice(0, 250);
  const serialize = () => JSON.stringify({ day: utcDay(now), total: usage.total, authors });
  while (serialize().length > 8000) authors.pop();
  properties.setProperty(usageKey, serialize());
}

function utcDay(ms) {
  return new Date(ms).toISOString().slice(0, 10);
}

function batchGet(request, names) {
  const unique = [...new Set(names)];
  const found = new Map();
  for (let start = 0; start < unique.length; start += 300) {
    for (const entry of request(`${firestore}:batchGet`, { documents: unique.slice(start, start + 300) })) {
      if (entry.found) found.set(entry.found.name, entry.found);
    }
  }
  return found;
}

function devicesByUser(request, uids) {
  const devices = new Map(uids.map(uid => [uid, []]));
  // Firestore accepts up to 30 values in an IN filter.
  for (let start = 0; start < uids.length; start += 30) {
    const values = uids.slice(start, start + 30).map(stringValue => ({ stringValue }));
    for (const device of query(request, "pushDevices", "uid", "IN", { arrayValue: { values } })) {
      const own = devices.get(value(device, "uid"));
      if (own.length < 10) own.push(device);
    }
  }
  return devices;
}

function query(request, collectionId, fieldPath, op, filterValue, { allDescendants = false, limit } = {}) {
  const structuredQuery = { from: [{ collectionId, allDescendants }], where: {
    fieldFilter: { field: { fieldPath }, op, value: filterValue },
  } };
  if (limit) structuredQuery.limit = limit;
  return request(`${firestore}:runQuery`, { structuredQuery }).flatMap(entry => entry.document ? [entry.document] : []);
}

function timestamp(ms) {
  return { timestampValue: new Date(ms).toISOString() };
}

function value(document, key) {
  const field = document?.fields?.[key];
  return field?.stringValue ?? field?.booleanValue;
}

function documentUrl(name) {
  return `${firestore}/${name.slice(documents.length + 1).split("/").map(encodeURIComponent).join("/")}`;
}

function isTransient(error) {
  // An error without an HTTP code comes from UrlFetchApp itself, such as a timeout.
  return !error.code || error.code === 429 || error.code >= 500;
}

function logFailure(step, error) {
  console.error(`TrainUs push ${step} failed (${error.fcmCode || error.status || error.name}).`);
}

function googleRequest(token) {
  return (url, body, ignored = [], method = body ? "post" : "get") => {
    const options = { method, headers: { Authorization: `Bearer ${token}` }, muteHttpExceptions: true };
    if (body) {
      options.contentType = "application/json";
      options.payload = JSON.stringify(body);
    }
    const response = UrlFetchApp.fetch(url, options);
    const code = response.getResponseCode();
    const result = JSON.parse(response.getContentText() || "{}");
    if (code >= 200 && code < 300) return result;
    if (ignored.includes(code)) return null;
    const error = new Error(`Google API request failed (${code} ${result.error?.status ?? ""}).`);
    error.code = code;
    error.status = result.error?.status ?? code;
    error.fcmCode = result.error?.details?.find(detail => detail["@type"]?.endsWith(".FcmError"))?.errorCode;
    throw error;
  };
}
