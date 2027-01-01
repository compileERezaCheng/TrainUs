import { parseEnv } from "node:util";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { copyFile, mkdir, readFile, readdir, rm, writeFile } from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { CATALOG, PULLEY_RATIOS } from "./model.mjs";

const webDir = path.dirname(fileURLToPath(import.meta.url));
const projectDir = path.resolve(webDir, "..");
const outputDir = path.join(webDir, "dist");
assert.equal(outputDir, path.resolve(webDir, "dist"));

const sourceFiles = ["index.html", "styles.css", "app.mjs", "account-store.mjs", "body-map.mjs", "login.mjs", "social-store.mjs", "social-ui.mjs", "model.mjs", "manifest.webmanifest", "service-worker.js"];
const androidAssets = path.join(projectDir, "app/src/main/res/drawable-nodpi");
const androidVectors = path.join(projectDir, "app/src/main/res/drawable");
const regionSource = path.join(projectDir, "app/src/main/java/com/compileerezacheng/trainus/ui/body/BodyMuscleRegions.kt");
const envFile = path.join(projectDir, ".env");

function parenthesized(source, start) {
  let depth = 0;
  let quoted = false;
  let escaped = false;
  for (let index = start; index < source.length; index += 1) {
    const char = source[index];
    if (quoted) {
      if (escaped) escaped = false;
      else if (char === "\\") escaped = true;
      else if (char === '"') quoted = false;
      continue;
    }
    if (char === '"') quoted = true;
    else if (char === "(") depth += 1;
    else if (char === ")" && --depth === 0) return source.slice(start, index + 1);
  }
  throw new Error("Unclosed Kotlin list or region call.");
}

function parseRegions(source, functionName) {
  const marker = "private fun " + functionName + "() = listOf(";
  const markerIndex = source.indexOf(marker);
  assert.notEqual(markerIndex, -1, "Missing Android body region " + functionName);
  const list = parenthesized(source, markerIndex + marker.length - 1);
  const regions = [];
  let offset = 0;
  while (true) {
    const index = list.indexOf("region(", offset);
    if (index < 0) break;
    const call = parenthesized(list, index + "region".length);
    const group = call.match(/MuscleGroup\.([A-Z_]+)/)?.[1];
    const strings = Array.from(call.matchAll(/"([^"\\]*(?:\\.[^"\\]*)*)"/g), (match) => match[1]);
    const d = strings.join("").replace(/\s+/g, " ").trim();
    assert.ok(group && /^[Mm]/.test(d), "Could not read " + functionName + " muscle path.");
    regions.push({ group, d, paired: !/\bpaired\s*=\s*false\b/.test(call) });
    offset = index + call.length;
  }
  return regions;
}

const bodySource = await readFile(regionSource, "utf8");
const bodyRegions = {
  maleFront: parseRegions(bodySource, "maleFrontRegions"),
  maleBack: parseRegions(bodySource, "maleBackRegions"),
  femaleFront: parseRegions(bodySource, "femaleFrontRegions"),
  femaleBack: parseRegions(bodySource, "femaleBackRegions"),
};
assert.ok(Object.values(bodyRegions).every((regions) => regions.length >= 7));

await rm(outputDir, { recursive: true, force: true });
await mkdir(path.join(outputDir, "assets"), { recursive: true });
for (const file of sourceFiles) await copyFile(path.join(webDir, file), path.join(outputDir, file));
const appIcons = ["icon-32.png", "icon-180.png", "icon-192.png", "icon-512.png"];
for (const file of appIcons) await copyFile(path.join(webDir, "assets", file), path.join(outputDir, "assets", file));
const env = parseEnv(await readFile(envFile, "utf8").catch((error) => {
  if (error.code === "ENOENT") return "";
  throw error;
}));
const firebaseConfig = env.TRAINUS_FIREBASE_WEB_API_KEY ? {
  apiKey: env.TRAINUS_FIREBASE_WEB_API_KEY,
  authDomain: env.TRAINUS_FIREBASE_AUTH_DOMAIN,
  projectId: env.TRAINUS_FIREBASE_PROJECT_ID,
  appId: env.TRAINUS_FIREBASE_WEB_APP_ID,
} : null;
await writeFile(path.join(outputDir, "firebase-config.mjs"),
  "export const firebaseConfig = " + JSON.stringify(firebaseConfig) + ";\n" +
  "export const mfaUrl = " + JSON.stringify(env.TRAINUS_MFA_URL || null) + ";\n" +
  "export const authEmulatorUrl = " + JSON.stringify(env.TRAINUS_AUTH_EMULATOR_URL || null) + ";\n");
await writeFile(path.join(outputDir, "body-regions.json"), JSON.stringify(bodyRegions));

const anatomy = (await readdir(androidAssets)).filter((name) => /^anatomy_.+\.png$/i.test(name));
assert.ok(anatomy.length >= 4, "Both body figures must be present.");
for (const name of anatomy) await copyFile(path.join(androidAssets, name), path.join(outputDir, "assets", name));
const exerciseImages = [...CATALOG.map((exercise) => exercise.image), ...PULLEY_RATIOS.map((ratio) => "pulley_" + ratio + ".svg")];
for (const name of exerciseImages) await copyFile(path.join(webDir, "assets", name), path.join(outputDir, "assets", name));
const artwork = [...anatomy, ...exerciseImages];

const iconNames = ["workout", "history", "body", "settings", "groups", "friends", "profile", "ranks", "visibility", "visibility_off", "medal", "diamond", "platinum", "rank_empty"];
const icons = {};
for (const name of iconNames) {
  const xml = await readFile(path.join(androidVectors, "ic_" + name + ".xml"), "utf8");
  const d = xml.match(/android:pathData="([^"]+)"/)?.[1];
  assert.ok(d, "Missing Android vector path: ic_" + name);
  icons[name] = { path: d, fillRule: /android:fillType="evenOdd"/.test(xml) ? "evenodd" : "nonzero" };
}
await writeFile(path.join(outputDir, "icons.mjs"), "export const ICONS = " + JSON.stringify(icons) + ";\n");

const precache = [
  "index.html", "styles.css", "app.mjs", "account-store.mjs", "body-map.mjs", "login.mjs", "social-store.mjs", "social-ui.mjs", "model.mjs", "icons.mjs", "firebase-config.mjs",
  "body-regions.json", "manifest.webmanifest",
  ...appIcons.map((file) => "assets/" + file),
  ...artwork.map((name) => "assets/" + name),
];
const hash = createHash("sha256");
for (const file of [...precache, "service-worker.js"]) {
  hash.update(file);
  hash.update(await readFile(path.join(outputDir, file)));
}
const buildId = hash.digest("hex").slice(0, 12);
const versioned = new Set(precache.filter((file) => /\.(?:mjs|css)$/.test(file) || file === "body-regions.json"));
const versionedUrl = (file) => "./" + file + (versioned.has(file) ? "?v=" + buildId : "");
for (const file of precache.filter((name) => /\.(?:mjs|html)$/.test(name))) {
  const source = await readFile(path.join(outputDir, file), "utf8");
  const versionedSource = source.replace(/(["'])\.\/([\w.-]+)\1/g, (match, quote, target) =>
    versioned.has(target) ? quote + versionedUrl(target) + quote : match);
  if (source !== versionedSource) await writeFile(path.join(outputDir, file), versionedSource);
}
let serviceWorker = await readFile(path.join(outputDir, "service-worker.js"), "utf8");
assert.ok(serviceWorker.includes("__BUILD_ID__") && serviceWorker.includes("__PRECACHE_FILES__"));
serviceWorker = serviceWorker
  .replace("__BUILD_ID__", buildId)
  .replace("__PRECACHE_FILES__", JSON.stringify(precache.map(versionedUrl)));
assert.ok(!serviceWorker.includes("__BUILD_ID__") && !serviceWorker.includes("__PRECACHE_FILES__"));
await writeFile(path.join(outputDir, "service-worker.js"), serviceWorker);

console.log("Built " + precache.length + " static files in " + outputDir + " (build " + buildId + ").");
