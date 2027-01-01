const { signInWithCustomToken } = require("firebase/auth");
const { randomUUID } = require("node:crypto");
const documents = "http://127.0.0.1:8080/v1/projects/demo-trainus/databases/(default)/documents";

/** Creates the session document that apps-script-auth writes after a correct emailed code or an accepted Google sign-in. */
async function verifySession(user) {
  const trainusSession = randomUUID().replaceAll("-", "");
  const token = JSON.stringify({ uid: user.uid, claims: { trainusSession } });
  const response = await fetch(`${documents}/mfaSessions/${user.uid}/sessions/${trainusSession}`, {
    method: "PATCH", headers: { Authorization: "Bearer owner", "Content-Type": "application/json" },
    body: JSON.stringify({ fields: {
      verifiedAt: { timestampValue: new Date().toISOString() },
    } }),
  });
  if (!response.ok) throw new Error(`Could not verify the test session (${response.status}).`);
  return (await signInWithCustomToken(user.auth, token)).user;
}

module.exports = { verifySession };
