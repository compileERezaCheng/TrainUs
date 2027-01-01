import assert from "node:assert/strict";
import { test } from "node:test";
import { chatCutoff, groupAfterLeaving, INVITE_PATTERN, isGroupAdmin, socialStore, validAvatar } from "./social-store.mjs";
import { socialRoute, socialUi } from "./social-ui.mjs";

const groupId = "abcdefghijklmnopqrst";

test("social routes recognize the group details and friend comparison screens", () => {
  assert.deepEqual(socialRoute("#grupo/" + groupId + "/detalhes"), { page: "grupo", id: groupId, subpage: "detalhes" });
  assert.deepEqual(socialRoute("#perfil/amigo/comparar"), { page: "perfil", id: "amigo", subpage: "comparar" });
  assert.equal(socialRoute("#grupo/grupo_invalido/detalhes"), null);
  assert.equal(socialRoute("#perfil/amigo%2Foutro"), null);
  assert.deepEqual(socialRoute("#amigos/pedidos"), { page: "amigos", id: "pedidos" });
});

test("profiles and comparisons colour each person's shared muscle ranks", async (t) => {
  const region = (group) => ({ group, d: "M0 0 H10 V10 Z", paired: true });
  t.mock.method(globalThis, "fetch", async () => ({ ok: true, json: async () => ({
    maleFront: [region("BICEPS"), region("QUADRICEPS")], femaleFront: [region("QUADRICEPS"), region("BICEPS")],
    maleBack: [region("TRICEPS")], femaleBack: [region("CALVES")],
  }) }));
  const previousDocument = globalThis.document;
  globalThis.document = { activeElement: null };
  t.after(() => { globalThis.document = previousDocument; });
  const listeners = new Map();
  const root = { innerHTML: "", querySelector: () => null, addEventListener: (type, cb) => listeners.set(type, cb) };
  const docs = {
    "profiles/eu": { nick: "Ana" },
    "profiles/amigo": { nick: "Rui" },
    "profiles/privado": { nick: "Sara" },
    "bodyProfiles/eu": { figure: "MALE", ranks: { BICEPS: "SILVER", TRICEPS: "BRONZE" } },
    "bodyProfiles/amigo": { figure: "FEMALE", ranks: { QUADRICEPS: "GOLD", CALVES: "DIAMOND", BICEPS: "NONE" } },
  };
  const sdk = {
    doc: (_, collection, id) => ({ path: `${collection}/${id}`, id }),
    collection: (_, name) => name,
    query: (ref) => ref,
    where() {},
    onSnapshot: () => () => {},
    getDocFromServer: async ({ path, id }) => ({ id, exists: () => Boolean(docs[path]), data: () => docs[path] }),
  };
  const ui = socialUi(root, { db: {}, sdk, user: { uid: "eu" }, escape: String, notice: assert.fail });
  t.after(() => ui.dispose());
  const show = async (hash) => {
    ui.show(hash, socialRoute(hash));
    await new Promise(setImmediate);
  };
  const turnBack = () => listeners.get("click")({
    target: { closest: () => ({ dataset: { socialAction: "shared-body-side", id: "BACK" } }) },
  });
  await show("#perfil/amigo/comparar");
  const [own, friend] = root.innerHTML.split('<div class="comparison-person">').slice(1);
  assert.match(own, /anatomy_male_front\.png/);
  assert.match(own, /fill="#bfd3e9"/);
  assert.doesNotMatch(own, /fill="#ffce18"/);
  assert.match(friend, /anatomy_female_front\.png/);
  assert.match(friend, /fill="#ffce18"/);
  assert.doesNotMatch(friend, /fill="#bfd3e9"|Sem registo|profile-rank-grid/);
  turnBack();
  assert.match(root.innerHTML, /anatomy_male_back\.png[\s\S]*fill="#f07829"[\s\S]*anatomy_female_back\.png[\s\S]*fill="#2dabff"/);
  assert.match(root.innerHTML, /data-id="BACK" aria-pressed="true"/);

  await show("#perfil");
  assert.match(root.innerHTML, /anatomy_male_front\.png[\s\S]*fill="#bfd3e9"/);
  assert.doesNotMatch(root.innerHTML, /fill="#ffce18"|profile-rank-grid/);
  turnBack();
  assert.match(root.innerHTML, /anatomy_male_back\.png[\s\S]*fill="#f07829"/);

  await show("#perfil/amigo");
  assert.match(root.innerHTML, /anatomy_female_front\.png[\s\S]*fill="#ffce18"/);
  assert.doesNotMatch(root.innerHTML, /fill="#bfd3e9"|profile-rank-grid/);
  turnBack();
  assert.match(root.innerHTML, /anatomy_female_back\.png[\s\S]*fill="#2dabff"/);

  await show("#perfil/privado");
  assert.match(root.innerHTML, /ainda não estão disponíveis/);
  assert.doesNotMatch(root.innerHTML, /class="shared-body-map"|data-social-action="shared-body-side"/);
});

test("rotation of a departing owner and chat retention match the Android model", () => {
  const group = { ownerUid: "owner", memberIds: ["owner", "next", "other"], adminIds: ["next", "other"] };
  assert.equal(isGroupAdmin(group, "owner"), true);
  assert.equal(isGroupAdmin(group, "visitor"), false);
  assert.equal(isGroupAdmin(null, undefined), false);
  assert.deepEqual(groupAfterLeaving(group, "owner"), { ownerUid: "next", memberIds: ["next", "other"], adminIds: ["other"] });
  assert.deepEqual(groupAfterLeaving({ ownerUid: "last", memberIds: ["last"] }, "last"), { ownerUid: null, memberIds: [], adminIds: [] });
  assert.equal(chatCutoff(7, Date.parse("2026-12-04T20:00:00Z")), Date.parse("2026-11-28T00:00:00Z"));
});

test("avatars are checked before the browser decodes them", () => {
  const jpeg = (width, height) => new Uint8Array([0xff, 0xd8, 0xff, 0xe0, 0, 4, 0, 0,
    0xff, 0xc0, 0, 11, 8, height >> 8, height & 255, width >> 8, width & 255, 1, 1, 0x11, 0, 0xff, 0xd9]);
  assert.equal(validAvatar(jpeg(256, 144)), true);
  assert.equal(validAvatar(jpeg(257, 10)), false);
  assert.equal(validAvatar(jpeg(20000, 20000)), false);
  assert.equal(validAvatar(jpeg(0, 10)), false);
  assert.equal(validAvatar(jpeg(256, 144).slice(0, 12)), false);
  assert.equal(validAvatar(new TextEncoder().encode("<svg onload=alert(1)>")), false);
  assert.equal(validAvatar(new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a])), false);
  assert.equal(validAvatar(undefined), false);
});

test("only the owner sees role changes and can remove an admin", async (t) => {
  const previousDocument = globalThis.document;
  globalThis.document = { activeElement: null };
  t.after(() => { globalThis.document = previousDocument; });
  const saved = { name: "Treino", timeZone: "Europe/Lisbon", ownerUid: "dono", memberIds: ["dono", "admin", "outro", "membro"], adminIds: ["admin", "outro"] };
  const sdk = {
    doc: (_, ...path) => ({ path: path.join("/"), id: path.at(-1) }), collection: () => ({}), query: () => ({}), where() {},
    onSnapshot(ref, _options, next) {
      if (ref.path === "groups/" + groupId) next({ id: groupId, exists: () => true, data: () => saved, metadata: {} });
      return () => {};
    },
    getDocFromServer: async ({ id }) => ({ id, exists: () => false }),
    runTransaction: (_db, run) => run({ get: async () => ({ data: () => saved }) }),
  };
  const actions = async (uid) => {
    const root = { innerHTML: "", querySelector: () => null, addEventListener() {} };
    const ui = socialUi(root, { db: {}, sdk, user: { uid }, escape: String, notice: assert.fail });
    const hash = "#grupo/" + groupId + "/detalhes";
    ui.show(hash, socialRoute(hash));
    for (let turn = 0; turn < 5; turn += 1) await new Promise(setImmediate);
    ui.dispose();
    return [...root.innerHTML.matchAll(/data-social-action="(promote|demote|kick)" data-id="(\w+)"/g)].map(([, action, id]) => action + " " + id);
  };
  assert.deepEqual(await actions("dono"), ["demote admin", "kick admin", "demote outro", "kick outro", "promote membro", "kick membro"]);
  assert.deepEqual(await actions("admin"), ["kick membro"]);
  assert.deepEqual(await actions("membro"), []);
  const admin = socialStore({}, sdk, "admin");
  await assert.rejects(admin.promote(groupId, "membro"), /reservada ao dono/);
  await assert.rejects(admin.demote(groupId, "outro"), /reservada ao dono/);
  await assert.rejects(admin.removeMember(groupId, "outro"), /reservada ao dono/);
});

test("a repeated friend request shows how long to wait", async () => {
  const limit = { sentAt: { toMillis: () => Date.now() - 50 * 60000 } };
  const denied = Object.assign(new Error("denied"), { code: "permission-denied" });
  const sdk = { doc: (_, ...path) => ({ path }), collection() {}, serverTimestamp() {},
    getDocFromServer: async () => ({ exists: () => true, data: () => limit }), runTransaction: async () => { throw denied; } };
  await assert.rejects(socialStore({}, sdk, "ana").requestFriend("rui"), /daqui a 10 minutos/);
});

test("web operations use the existing membership, invite and message documents", async () => {
  const docs = new Map([
    ["profiles/ana", { nick: "Ana" }],
    ["profiles/rui", { nick: "Rui" }],
  ]);
  const ref = (base, ...parts) => ({ path: [base.path, ...parts].filter(Boolean).join("/") });
  const sdk = {
    doc(base, ...parts) { return { ...ref(base, ...(parts.length ? parts : [groupId])), id: parts.at(-1) ?? groupId }; },
    collection: ref,
    serverTimestamp: () => ({ toMillis: () => Date.now() }),
    arrayUnion: (value) => ({ union: value }),
    arrayRemove: (value) => ({ remove: value }),
    async runTransaction(_db, callback) {
      const writes = [];
      const result = await callback({
        async get(ref) {
          assert.equal(writes.length, 0, "Firestore transactions read before writing");
          return { exists: () => docs.has(ref.path), data: () => docs.get(ref.path) };
        },
        set(ref, data, options) { writes.push([ref.path, data, options?.merge]); },
        update(ref, data) { writes.push([ref.path, data, true]); },
      });
      for (const [path, data, merge] of writes) {
        const row = merge ? { ...docs.get(path) } : {};
        for (const [key, value] of Object.entries(data)) {
          row[key] = value?.union ? [...new Set([...(row[key] ?? []), value.union])]
            : value?.remove ? (row[key] ?? []).filter((id) => id !== value.remove) : value;
        }
        docs.set(path, row);
      }
      return result;
    },
  };
  const ana = socialStore({}, sdk, "ana");
  const rui = socialStore({}, sdk, "rui");
  assert.equal(await ana.createGroup("Treino", "Europe/Lisbon"), groupId);
  const code = await ana.groupCode(groupId);
  assert.match(code, INVITE_PATTERN);
  assert.equal(await rui.joinGroup(code), groupId);
  assert.deepEqual(docs.get("memberships/rui"), { groupIds: [groupId], changedGroupId: groupId, inviteToken: code });
  await ana.promote(groupId, "rui");
  await rui.sendMessage(groupId, "message-1", "Olá");
  await rui.sendMessage(groupId, "message-1", "Duplicada");
  assert.equal(docs.get("groups/" + groupId + "/messages/message-1").text, "Olá");
  assert.deepEqual(Object.keys(docs.get("messageLimits/rui")), ["groupId", "messageId", "sentAt"]);
  await rui.requestFriend("ana");
  assert.deepEqual(Object.keys(docs.get("friendRequestLimits/rui:ana")), ["sentAt"]);
  assert.equal(docs.get("friendships/rui:ana").accepted, false);
  await ana.demote(groupId, "rui");
  assert.deepEqual(docs.get("groups/" + groupId).adminIds, []);
  await ana.leaveGroup(groupId);
  assert.deepEqual(docs.get("groups/" + groupId).adminIds, []);
  assert.equal(docs.get("groups/" + groupId).ownerUid, "rui");
});
