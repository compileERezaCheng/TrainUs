const projectId = "train-us-beta";
const documents = `projects/${projectId}/databases/(default)/documents`;
const firestore = `https://firestore.googleapis.com/v1/${documents}`;
const fcm = `https://fcm.googleapis.com/v1/projects/${projectId}/messages:send`;
const deliveryWindow = 60 * 60 * 1000;
const overlap = 2 * 60 * 1000;
const checkpointKey = "trainus.lastSuccessfulPoll";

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
    pollTrainUsPush(request, now, prior);
    properties.setProperty(checkpointKey, String(now));
    if (Math.floor(prior / deliveryWindow) !== Math.floor(now / deliveryWindow)) {
      clearExpiredClaims(request, now);
      clearExpiredMessages(request, now);
    }
  } finally {
    lock.releaseLock();
  }
}

function pollTrainUsPush(request, now, prior) {
  const since = Math.max(now - deliveryWindow, prior - overlap);
  const streams = [
    query(request, "friendships", "createdAt", "GREATER_THAN_OR_EQUAL", timestamp(since)),
    query(request, "messages", "createdAt", "GREATER_THAN_OR_EQUAL", timestamp(since), { allDescendants: true }),
  ];
  let failures = 0;
  for (const event of streams.flat()) {
    const created = Date.parse(event.createTime);
    if (!Number.isFinite(created) || created < since || created > now) continue;
    try {
      deliverEvent(request, event, now);
    } catch (error) {
      failures++;
      console.error(`TrainUs push attempt failed (${error.status || error.name}).`);
    }
  }
  if (failures) throw new Error(`${failures} TrainUs push events need another pass.`);
}

function deliverEvent(request, event, now) {
  const path = event.name.slice(documents.length + 1).split("/");
  const eventId = path.at(-1);
  const isGroup = path.length === 4 && path[0] === "groups" && path[2] === "messages";
  const isFriend = path.length === 2 && path[0] === "friendships";
  if (!isGroup && !isFriend) return;

  const groupId = isGroup ? path[1] : null;
  const to = value(event, "toUid");
  const from = value(event, "fromUid");
  if (isFriend && (value(event, "accepted") !== false || !from || !to || from === to || eventId !== `${from}:${to}`)) return;
  const authorizationPath = isGroup ? `${documents}/groups/${groupId}` : `${documents}/profiles/${to}`;
  const authorization = request(documentUrl(authorizationPath), null, [404]);
  const recipients = isGroup ? groupRecipients(authorization, event) : authorization ? [to] : [];
  const preference = isGroup ? "groupMessages" : "friendRequests";

  for (const uid of recipients) {
    const devices = query(request, "pushDevices", "uid", "EQUAL", { stringValue: uid }, { limit: 10 });
    for (const device of devices) {
      if (value(device, preference) !== true) continue;
      const claimPath = `${documents}/pushDeliveries/${deliveryKey(event, path, device.name.split("/").at(-1))}`;
      const fid = claimDelivery(request, event, device, authorizationPath, claimPath, uid, preference, isGroup);
      if (!fid) continue;

      const data = { uid, eventId, destination: isGroup ? "group" : "friend_requests" };
      if (isGroup) data.groupId = groupId;
      const ttl = Math.max(0, Math.floor((Date.parse(event.createTime) + deliveryWindow - now) / 1000));
      try {
        request(fcm, { message: { fid, data, android: { priority: "HIGH", ttl: `${ttl}s` } } });
      } catch (error) {
        if (error.fcmCode !== "UNREGISTERED" && error.fcmCode !== "INSTALLATION_ID_NOT_REGISTERED") throw error;
        const latest = request(documentUrl(device.name), null, [404]);
        if (latest && value(latest, "uid") === uid && value(latest, "fid") === fid) {
          request(`${documentUrl(device.name)}?currentDocument.updateTime=${encodeURIComponent(latest.updateTime)}`,
            null, [404, 409, 412], "delete");
        }
      }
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
  const commit = request(`${firestore}:commit`, { transaction, writes: [{
    update: { name: claimPath, fields: { expireAt: timestamp(expiry) } },
    currentDocument: { exists: false },
  }] }, [409]);
  return commit ? fid : null;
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

function clearExpiredClaims(request, now) {
  const expired = query(request, "pushDeliveries", "expireAt", "LESS_THAN_OR_EQUAL", timestamp(now), { limit: 200 });
  if (expired.length) request(`${firestore}:commit`, { writes: expired.map(claim => ({ delete: claim.name })) });
}

function clearExpiredMessages(request, now) {
  const config = request(`${firestore}/appConfig/chat`, null, [404]);
  const configured = Number(config?.fields?.retentionDays?.integerValue);
  const days = Number.isInteger(configured) && configured >= 1 && configured <= 365 ? configured : 7;
  const day = 24 * 60 * 60 * 1000;
  const cutoff = Math.floor(now / day) * day - (days - 1) * day;
  const expired = query(request, "messages", "createdAt", "LESS_THAN", timestamp(cutoff), {
    allDescendants: true, limit: 100,
  }).filter(message => /^groups\/[^/]+\/messages\/[^/]+$/.test(message.name.slice(documents.length + 1)));
  if (expired.length) {
    request(`${firestore}:commit`, { writes: expired.map(message => ({ delete: message.name })) });
  }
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
    error.status = result.error?.status ?? code;
    error.fcmCode = result.error?.details?.find(detail => detail["@type"]?.endsWith(".FcmError"))?.errorCode;
    throw error;
  };
}
