import { chatCutoff, encodeSocialAvatar, INVITE_LENGTH, INVITE_PATTERN, isGroupAdmin, socialStore } from "./social-store.mjs";
import { validNickname } from "./account-store.mjs";
import { loadBodyRegions, renderBodyFigure } from "./body-map.mjs";

export function socialRoute(hash) {
  const parts = hash.replace(/^#/, "").split("/");
  const [page, id, subpage] = parts;
  const validId = /^[A-Za-z0-9_-]+$/;
  if (page === "amigos" && (!id || id === "pedidos") && parts.length <= 2) return { page, id };
  if (page === "grupos" && (!id || ["criar", "entrar"].includes(id)) && parts.length <= 2) return { page, id };
  if (page === "perfil" && (!id || validId.test(id)) &&
      (!subpage || (id && id !== "editar" && subpage === "comparar")) && parts.length <= 3) return { page, id, subpage };
  if (page === "grupo" && /^[A-Za-z0-9]{20}$/.test(id ?? "") &&
      (!subpage || ["detalhes", "editar"].includes(subpage)) && parts.length <= 3) return { page, id, subpage };
  return null;
}

const localZone = Intl.DateTimeFormat().resolvedOptions().timeZone || "Europe/Lisbon";
const quiet = (promise, fallback) => promise.catch(() => fallback);

function messageStamp(timestamp, timeZone, date) {
  const options = date ? { dateStyle: "medium" } : { hour: "2-digit", minute: "2-digit" };
  const millis = timestamp.toMillis();
  try { return new Intl.DateTimeFormat("pt-PT", { ...options, timeZone }).format(millis); }
  catch { return new Intl.DateTimeFormat("pt-PT", options).format(millis); }
}

export function socialUi(root, { db, sdk, user, escape: e, notice, denied }) {
  const store = socialStore(db, sdk, user.uid);
  const life = new AbortController();
  let stops = [];
  let current = null;
  let generation = 0;
  let pending = null;
  let model = {};

  function subscribe(stop) {
    stops.push(stop);
  }

  function pause() {
    generation += 1;
    for (const stop of stops) stop();
    stops = [];
    current = null;
    pending = null;
  }

  const groupUrl = (id, suffix = "") => "#grupo/" + e(id) + suffix;
  const profileUrl = (id) => id === user.uid ? "#perfil" : "#perfil/" + e(id);
  const button = (label, action, id = "", css = "secondary") => '<button type="button" class="' + css +
    '" data-social-action="' + e(action) + '" data-id="' + e(id) + '">' + e(label) + '</button>';
  const link = (label, url) => '<a class="secondary social-link" href="' + e(url) + '">' + e(label) + '</a>';
  const photo = (url, name) => url ? '<img class="social-avatar" src="' + e(url) + '" alt="">' :
    '<span class="social-avatar placeholder" aria-hidden="true">' + e((name || "?").slice(0, 1).toUpperCase()) + '</span>';
  const form = (action, fields, label) => '<form data-social-form="' + e(action) + '" class="social-form">' +
    fields + '<button class="primary" type="submit">' + e(label) + '</button></form>';
  const input = (label, name, value = "", extra = "") => '<label>' + e(label) + '<input name="' + e(name) +
    '" value="' + e(value) + '" required ' + extra + '></label>';
  const upload = (url, name) => '<label class="photo-field">' + photo(url, name) +
    '<span class="photo-field-text"><strong>Escolher foto</strong><small>' + (url ? "Substitui a foto atual" : "Ainda sem foto") + '</small></span>' +
    '<input name="photo" type="file" accept="image/*" aria-label="Escolher foto"></label>';
  const empty = (text) => '<p class="muted">' + e(text) + '</p>';
  const person = (id) => model.people[id] ?? { id, nick: id };

  function header(title, tools = "") {
    return '<header class="social-heading"><h1 id="page-title">' + e(title) + '</h1><div class="social-actions">' + tools + '</div></header>';
  }

  function backHeading(title, backUrl, backLabel, tools = "") {
    return '<header class="social-heading social-back-heading">' +
      '<a class="social-icon-link" href="' + e(backUrl) + '" aria-label="' + e(backLabel) + '" title="' + e(backLabel) + '">' +
      '<span class="social-back-chevron" aria-hidden="true">&#8592;</span></a>' +
      '<h1 id="page-title">' + e(title) + '</h1><div class="social-actions">' + tools + '</div></header>';
  }

  function groupInfoLink(url) {
    return '<a class="social-icon-link social-info-link" href="' + e(url) + '" aria-label="Informa\u00e7\u00f5es do grupo" title="Informa\u00e7\u00f5es do grupo">' +
      '<span aria-hidden="true">i</span></a>';
  }

  function groupList() {
    return header("Grupos", link("Entrar por código", "#grupos/entrar") + link("Criar grupo", "#grupos/criar")) +
      '<div class="social-stack">' + (model.groups.length ? model.groups.map((group) =>
        '<a class="panel social-tile" href="' + groupUrl(group.id) + '">' + photo(group.photo, group.name) +
        '<span><strong>' + e(group.name) + '</strong><small>' + group.memberIds.length + ' membros</small></span></a>').join("") :
        empty(model.loading ? "A carregar grupos…" : "Ainda não pertences a nenhum grupo.")) + '</div>';
  }

  function groupEntry() {
    const create = current.route.id === "criar";
    return backHeading(create ? "Criar grupo" : "Entrar por código", "#grupos", "Voltar aos grupos") + '<div class="panel social-card">' +
      (create ? form("create-group", input("Nome do grupo", "name", "", 'maxlength="60"') +
        input("Fuso horário", "zone", localZone, 'maxlength="80"'), "Criar grupo")
        : model.invite ? '<p>Entrar em <strong>' + e(model.invite.name) + '</strong>?</p><div class="social-actions">' +
          button("Entrar", "join-group", model.invite.code, "primary") + button("Mudar código", "reset-code") + '</div>'
    : form("preview-invite", input("Código do grupo", "code", "", 'maxlength="' + INVITE_LENGTH + '" autocapitalize="characters"'), "Ver grupo")) + '</div>';
  }

  function friendActions(id) {
    const pair = model.friends.find((entry) => entry.uids.includes(id));
    if (!pair) return button("Adicionar", "request-friend", id);
    if (pair.accepted) return button("Remover amigo", "remove-friend", pair.id);
    return pair.toUid === user.uid ? button("Aceitar", "accept-friend", pair.id) + button("Recusar", "decline-friend", pair.id)
      : button("Cancelar pedido", "decline-friend", pair.id);
  }

  function friendTile(profile, actions = true) {
    return '<article class="social-row"><a class="social-person" href="' + profileUrl(profile.id) + '">' +
      photo(profile.photo, profile.nick) + '<strong>' + e(profile.nick) + '</strong></a>' +
      (actions ? '<div class="social-actions">' + friendActions(profile.id) + '</div>' : '') + '</article>';
  }

  function friendsPage() {
    const requests = current.route.id === "pedidos";
    const pairs = model.friends.filter((pair) => requests ? !pair.accepted : pair.accepted);
    const incoming = model.friends.filter((pair) => !pair.accepted && pair.toUid === user.uid).length;
    const list = pairs.map((pair) => friendTile(person(pair.fromUid === user.uid ? pair.toUid : pair.fromUid))).join("");
    const results = !requests && model.searchResults !== null
      ? '<h2>Resultados</h2>' + (model.searchResults.map((item) => friendTile(person(item.id))).join("") || empty("Nenhum perfil encontrado."))
      : "";
    const heading = requests ? backHeading("Pedidos de amizade", "#amigos", "Voltar aos amigos")
      : header("Amigos", link("Pedidos" + (incoming ? " (" + incoming + ")" : ""), "#amigos/pedidos"));
    return heading +
      '<section class="panel social-panel">' + (requests ? "" : '<div class="social-search">' +
        form("search", input("Nick ou UID", "term", model.term, 'maxlength="128" type="search"'), "Pesquisar") + '</div>') +
      '<div class="social-list" tabindex="0" aria-label="Lista de amigos e pedidos">' +
      results + (list || empty(model.loading ? "A carregar…" : requests ? "Sem pedidos pendentes." : "Ainda não tens amigos.")) + '</div></section>';
  }

  function groupPage() {
    const group = model.group;
    const subpage = current.route.subpage;
    if (!group) return backHeading("Grupo", "#grupos", "Voltar aos grupos") +
      empty(model.loading ? "A carregar grupo…" : "O grupo já não está disponível.");
    const admin = isGroupAdmin(group, user.uid);
    const owner = group.ownerUid === user.uid;
    const chat = groupUrl(group.id);
    const details = groupUrl(group.id, "/detalhes");
    if (subpage === "editar") {
      return backHeading("Editar grupo", details, "Voltar \u00e0s informa\u00e7\u00f5es do grupo") + '<div class="panel social-card">' +
        (admin ? form("edit-group", input("Nome", "name", group.name, 'maxlength="60"') + upload(group.photo, group.name), "Guardar")
          : empty("A edição é reservada aos responsáveis.")) + '</div>';
    }
    if (subpage === "detalhes") {
      const members = group.memberIds.map((id) => {
        const profile = person(id);
        const privileged = isGroupAdmin(group, id);
        return '<article class="social-row"><a class="social-person" href="' + profileUrl(id) + '">' +
          photo(profile.photo, profile.nick) + '<span><strong>' + e(profile.nick) + '</strong>' +
          (privileged ? '<small>' + (id === group.ownerUid ? "Dono" : "Responsável") + '</small>' : '') + '</span></a>' +
          (id !== user.uid && (owner || (admin && !privileged)) ? '<div class="social-actions">' +
            (owner ? button(privileged ? "Despromover" : "Promover", privileged ? "demote" : "promote", id) : '') + button("Remover", "kick", id) + '</div>' : '') + '</article>';
      }).join("");
      return backHeading("Informa\u00e7\u00f5es do grupo", chat, "Voltar ao chat", admin ? link("Editar", groupUrl(group.id, "/editar")) : "") +
        '<section class="panel social-panel"><div class="social-group-info">' + photo(group.photo, group.name) +
        '<div><h2>' + e(group.name) + '</h2><p class="muted">' + e(group.timeZone || "Europe/Lisbon") + '</p></div></div>' +
        (admin ? '<div class="social-invite"><div><strong>Código de convite</strong><p>' + e(model.code || "Por gerar") +
          '</p></div><div class="social-actions">' + (model.code ?
            button("Copiar", "copy-code") + button("Partilhar", "share-code") + button("Revogar", "revoke-code") :
            button("Gerar código", "group-code")) + '</div></div>' : '') + '<h2>Membros · ' + group.memberIds.length + '</h2>' +
        '<div class="social-list" tabindex="0" aria-label="Membros do grupo">' + members + '</div>' +
        '<div class="social-actions">' + button("Sair do grupo", "leave", "", "danger") + '</div></section>';
    }
    return backHeading(group.name, "#grupos", "Voltar aos grupos", groupInfoLink(details)) +
      '<section class="panel social-panel chat-panel" aria-label="Chat do grupo"><div id="group-messages" class="social-list chat-list" tabindex="0"></div>' +
      '<form class="chat-compose" data-social-form="message"><label for="chat-message" class="sr-only">Mensagem</label>' +
      '<input id="chat-message" name="message" maxlength="1000" placeholder="Escreve uma mensagem" value="' + e(model.draft) +
      '" required><button class="primary" type="submit">Enviar</button></form></section>';
  }

  function sharedBodyMap(name, body) {
    return '<div class="shared-body-map">' + (body ? renderBodyFigure({
      figure: body.figure, side: model.bodySide, regions: model.bodyRegions, rankId: (group) => body.ranks?.[group],
      label: "Figura de " + name, escape: e,
    }) : empty("Ranks indisponíveis.")) + '</div>';
  }

  function sharedBodyControls(label) {
    return '<div class="segmented shared-body-side" role="group" aria-label="' + e(label) + '">' +
      [["FRONT", "Frente"], ["BACK", "Costas"]].map(([value, name]) =>
        '<button type="button" data-social-action="shared-body-side" data-id="' + value + '" aria-pressed="' +
        (model.bodySide === value) + '">' + name + '</button>').join("") + '</div>';
  }

  function comparisonPage() {
    const heading = backHeading("Comparar corpos", profileUrl(current.route.id), "Voltar ao perfil");
    if (model.loading) return heading + empty("A carregar a comparação.");
    if (!model.bodyRegions) return heading + empty("Não foi possível carregar o mapa muscular.");
    const person = (name, body) => '<div class="comparison-person"><h2>' + e(name) + '</h2>' +
      sharedBodyMap(name, body) + '</div>';
    return heading + '<section class="panel profile-comparison">' +
      person("Tu", model.ownBody) + person(model.profile?.nick || "Amigo", model.body) +
      sharedBodyControls("Vista dos corpos") + '</section>';
  }

  function profilePage() {
    const own = !current.route.id || current.route.id === "editar" || current.route.id === user.uid;
    const edit = current.route.id === "editar";
    const profile = model.profile;
    if (edit) return backHeading("Editar perfil", "#perfil", "Voltar ao perfil") + '<div class="panel social-card">' +
      (model.loading ? empty("A carregar perfil…") : form("edit-profile",
        input("Nick", "nick", profile?.nick ?? user.displayName ?? "", 'maxlength="40"') + upload(profile?.photo, profile?.nick) +
        '<label class="social-check"><input name="public" type="checkbox" ' +
        (profile?.bodyPublic ? 'checked' : '') + '> Tornar os meus ranks públicos</label>', "Guardar")) + '</div>';
    if (current.route.subpage === "comparar") return comparisonPage();
    const heading = own ? header(profile ? "O meu perfil" : "Perfil",
      link("Editar perfil", "#perfil/editar") + link("Definições", "#definicoes"))
      : backHeading("Perfil", "#amigos", "Voltar aos amigos");
    if (!profile) return heading +
      empty(model.loading ? "A carregar perfil…" : "Perfil indisponível.");
    const sharedBody = !model.body ? empty("Os ranks deste perfil ainda não estão disponíveis para ti.") :
      !model.bodyRegions ? empty("Não foi possível carregar o mapa muscular.") :
      sharedBodyMap(profile.nick, model.body) + sharedBodyControls("Vista do corpo");
    return heading +
      '<section class="panel profile-card"><div class="social-person">' + photo(profile.photo, profile.nick) +
      '<div><h2>' + e(profile.nick) + '</h2>' + (own ? '<small>UID · ' + e(user.uid) + '</small>' : '') + '</div></div>' +
      '<div class="social-actions">' + (own ? button("Copiar UID", "copy-uid") + link("Pedidos", "#amigos/pedidos")
        : friendActions(profile.id) + (model.body ? link("Comparar corpos", profileUrl(profile.id) + "/comparar") : "")) + '</div>' +
      '<div class="profile-body"><h2>Ranks partilhados</h2>' + sharedBody + '</div></section>';
  }

  function drawMessages(prepend = false) {
    const list = root.querySelector("#group-messages");
    if (!list || !model.group) return;
    const oldHeight = list.scrollHeight;
    const atBottom = oldHeight - list.scrollTop - list.clientHeight < 54;
    const oldTop = list.scrollTop;
    const messages = [...new Map([...model.older, ...model.messages].filter((message) =>
      message.createdAt.toMillis() >= model.cutoff).map((message) => [message.id, message])).values()]
      .sort((a, b) => a.createdAt.toMillis() - b.createdAt.toMillis() || a.id.localeCompare(b.id));
    let day = "";
    let html = model.hasMore ? button("Ver mensagens anteriores", "older") : "";
    for (const message of messages) {
      const stamp = messageStamp(message.createdAt, model.group.timeZone, true);
      if (stamp !== day) html += '<p class="chat-day">' + e(stamp) + '</p>';
      day = stamp;
      html += '<article class="chat-message' + (message.authorUid === user.uid ? ' own-message' : '') + '"><div><strong>' +
        e(message.authorNick) + '</strong><small>' + e(messageStamp(message.createdAt, model.group.timeZone, false)) + '</small></div><p>' +
        e(message.text) + '</p></article>';
    }
    list.innerHTML = html || empty("Ainda não há mensagens.");
    list.scrollTop = prepend ? oldTop + list.scrollHeight - oldHeight : atBottom ? list.scrollHeight : oldTop;
  }

  function draw() {
    if (!current) return;
    const { page, id } = current.route;
    const listOffset = root.querySelector(".social-list")?.scrollTop ?? 0;
    const focused = document.activeElement;
    const field = focused?.name;
    const selection = focused?.selectionStart;
    const focusForm = focused?.form?.dataset.socialForm;
    root.innerHTML = '<section class="social-page" aria-labelledby="page-title">' +
      (page === "grupos" ? id ? groupEntry() : groupList() :
        page === "grupo" ? groupPage() : page === "amigos" ? friendsPage() : profilePage()) + '</section>';
    drawMessages();
    const list = root.querySelector(".social-list");
    if (listOffset && list && !root.querySelector("#group-messages")) list.scrollTop = listOffset;
    if (field && focusForm) {
      const target = Array.from(root.querySelectorAll("input")).find((input) =>
        input.name === field && input.form?.dataset.socialForm === focusForm);
      target?.focus({ preventScroll: true });
      if (target && selection != null && ["text", "search"].includes(target.type)) target.setSelectionRange(selection, selection);
    }
  }

  function loadError(error) {
    denied?.(error);
    notice(error?.code ? "Não foi possível carregar estes dados. Verifica a ligação e as permissões." : error?.message || "Não foi possível concluir.");
  }

  async function loadPeople(ids, token) {
    const missing = [...new Set(ids)].filter((id) => !model.people[id]);
    const profiles = await Promise.all(missing.map(async (id) => {
      const profile = await quiet(store.readProfile(id), null) ?? { id, nick: id };
      return { ...profile, photo: await quiet(store.readAvatar(store.profileAvatar(id), profile.photoGeneration), "") };
    }));
    if (token !== generation) return;
    for (const profile of profiles) model.people[profile.id] = profile;
  }

  function show(hash, route) {
    if (current?.hash === hash) return;
    pause();
    const token = generation;
    const active = () => token === generation;
    const failed = (error) => { if (active()) { model.loading = false; draw(); loadError(error); } };
    current = { hash, route };
    model = { loading: true, people: Object.create(null), friends: [], groups: [], term: "", searchResults: null,
      messages: [], older: [], draft: "", hasMore: false, code: null, cutoff: chatCutoff(7), bodySide: "FRONT" };
    draw();
    const { page, id, subpage } = route;
    if (page === "grupos" && !id) {
      let groupStops = [];
      let membershipVersion = 0;
      subscribe(() => groupStops.forEach((stop) => stop()));
      subscribe(store.watchMembership((data) => {
        if (!active()) return;
        const version = ++membershipVersion;
        groupStops.forEach((stop) => stop());
        const ids = data?.groupIds ?? [];
        model.groups = model.groups.filter((group) => ids.includes(group.id));
        model.loading = false;
        draw();
        groupStops = ids.map((groupId) => store.watchGroup(groupId, async (group) => {
          if (!group || !active() || membershipVersion !== version) return;
          const photo = await quiet(store.readAvatar(store.groupAvatar(groupId), group.photoGeneration), "");
          if (!active() || membershipVersion !== version) return;
          model.groups = [...model.groups.filter((item) => item.id !== groupId), { ...group, photo }];
          model.groups.sort((a, b) => ids.indexOf(a.id) - ids.indexOf(b.id));
          draw();
        }, failed));
      }, failed));
    }
    if (page === "grupo") {
      let chatStarted = false;
      let stopChat;
      let midnight;
      subscribe(() => { stopChat?.(); clearTimeout(midnight); });
      function startChat(retention) {
        stopChat?.();
        model.cutoff = chatCutoff(retention);
        model.cursor = null;
        model.hasMore = false;
        model.older = [];
        drawMessages();
        stopChat = store.watchChat(id, model.cutoff, ({ messages, cursor, hasMore }) => {
          if (!active()) return;
          model.messages = messages;
          if (!model.older.length) {
            model.cursor = cursor;
            model.hasMore = hasMore;
          }
          drawMessages();
        }, failed);
        const day = 86400000;
        midnight = setTimeout(() => { if (active() && model.group) startChat(retention); }, day - Date.now() % day + 100);
      }
      subscribe(store.watchGroup(id, async (group) => {
        if (!active()) return;
        model.loading = false;
        if (!group || !group.memberIds.includes(user.uid)) {
          stopChat?.();
          clearTimeout(midnight);
          model.group = null;
          draw();
          return;
        }
        const previous = model.group;
        model.group = { ...group, photo: previous?.photoGeneration === group.photoGeneration ? previous?.photo : "" };
        if (!chatStarted && !subpage) {
          chatStarted = true;
          const retention = await quiet(store.watchableRetention(), 7);
          if (!active() || !model.group) return;
          startChat(retention);
        }
        if (subpage === "detalhes") {
          if (!previous || isGroupAdmin(previous, user.uid) !== isGroupAdmin(group, user.uid)) {
            model.code = isGroupAdmin(group, user.uid) ? await quiet(store.currentGroupCode(id), null) : null;
          }
          await loadPeople(group.memberIds, token);
          const photo = await quiet(store.readAvatar(store.groupAvatar(id), group.photoGeneration), "");
          if (!active()) return;
          if (model.group?.photoGeneration === group.photoGeneration) model.group.photo = photo;
        }
        if (active() && !(subpage === "editar" && previous)) draw();
      }, (error) => {
        if (active()) {
          stopChat?.();
          clearTimeout(midnight);
          model.group = null;
        }
        failed(error);
      }));
    }
    if (page === "amigos" || page === "perfil") {
      subscribe(store.watchFriends(async (friends) => {
        if (!active()) return;
        model.friends = friends;
        if (page === "amigos") {
          model.loading = false;
          await loadPeople(friends.map((friend) => friend.uids.find((member) => member !== user.uid)), token);
        }
        if (active() && id !== "editar") draw();
      }, failed));
    }
    if (page === "perfil") void (async () => {
      const uid = !id || id === "editar" ? user.uid : id;
      const comparing = subpage === "comparar";
      const [profile, body, ownBody, regions] = await Promise.all([
        store.readProfile(uid), store.readBody(uid), comparing ? store.readBody(user.uid) : null,
        id === "editar" ? null : quiet(loadBodyRegions(), null),
      ]);
      if (!active()) return;
      const photo = profile && await quiet(store.readAvatar(store.profileAvatar(uid), profile.photoGeneration), "");
      if (!active()) return;
      model.profile = profile && { ...profile, photo };
      model.body = body;
      model.ownBody = ownBody;
      model.bodyRegions = regions;
      model.loading = false;
      draw();
    })().catch(failed);
  }

  async function work(operation, message) {
    if (!current || pending) return;
    const token = generation;
    const context = model;
    pending = token;
    const buttons = Array.from(root.querySelectorAll("button:not(:disabled)"));
    buttons.forEach((control) => { control.disabled = true; });
    const active = () => token === generation;
    try {
      await operation(context, active);
      if (active() && message) notice(message, "success");
    } catch (error) {
      if (active()) loadError(error);
    } finally {
      if (active()) {
        pending = null;
        buttons.forEach((control) => { control.disabled = false; });
      }
    }
  }

  root.addEventListener("input", (event) => {
    if (event.target.name === "public") event.target.dataset.touched = "true";
    if (current && event.target.name === "message") model.draft = event.target.value;
    if (current && event.target.name === "term") model.term = event.target.value;
  }, { signal: life.signal });

  root.addEventListener("change", (event) => {
    const file = event.target.name === "photo" && event.target.files[0];
    if (!file) return;
    const field = event.target.closest(".photo-field");
    const preview = document.createElement("img");
    preview.className = "social-avatar";
    preview.alt = "";
    preview.onload = preview.onerror = () => URL.revokeObjectURL(preview.src);
    preview.src = URL.createObjectURL(file);
    field.querySelector(".social-avatar").replaceWith(preview);
    field.querySelector("small").textContent = file.name;
  });

  root.addEventListener("submit", (event) => {
    const action = event.target.dataset.socialForm;
    if (!current || !action) return;
    event.preventDefault();
    const fields = new FormData(event.target);
    const value = (name) => String(fields.get(name) ?? "").trim();
    const id = current.route.id;
    const box = event.target.querySelector('input[name="public"]');
    const publicChoice = box?.dataset.touched ? box.checked : null;
    void work(async (data, active) => {
      if (action === "create-group") {
        const name = value("name");
        const zone = value("zone");
        if (!name || !zone) throw new Error("Indica o nome e o fuso horário do grupo.");
        try { new Intl.DateTimeFormat("pt-PT", { timeZone: zone }); }
        catch { throw new Error("Usa um fuso horário válido, como Europe/Lisbon."); }
        const created = await store.createGroup(name, zone);
        if (active()) location.hash = groupUrl(created);
      } else if (action === "preview-invite") {
        const code = value("code").toUpperCase();
      if (!INVITE_PATTERN.test(code)) throw new Error("Introduz um código de " + INVITE_LENGTH + " caracteres.");
        const invite = await store.invitePreview(code);
        if (active()) { data.invite = { code, name: invite.name }; draw(); }
      } else if (action === "search") {
        const term = value("term");
        data.term = term;
        const found = await store.searchProfiles(term);
        if (!active()) return;
        data.searchResults = found;
        for (const profile of found) data.people[profile.id] ??= profile;
        draw();
      } else if (action === "edit-profile") {
        const nick = value("nick");
        if (!validNickname(nick) && nick !== data.profile?.nick) throw new Error("Escolhe um nick de até 40 caracteres, sem espaços.");
        const avatar = await encodeSocialAvatar(fields.get("photo"), sdk);
        if (!active()) return;
        await store.updateProfile(nick, publicChoice, avatar);
        if (active()) location.hash = "#perfil";
      } else if (action === "edit-group") {
        const name = value("name");
        if (!name) throw new Error("Indica o nome do grupo.");
        const avatar = await encodeSocialAvatar(fields.get("photo"), sdk);
        if (!active()) return;
        await store.updateGroup(id, name, avatar);
        if (active()) location.hash = groupUrl(id, "/detalhes");
      } else if (action === "message") {
        const message = value("message");
        if (!message) return;
        if (data.pendingMessage?.text !== message) {
          data.pendingMessage = { text: message, id: sdk.doc(sdk.collection(db, "groups", id, "messages")).id };
        }
        await store.sendMessage(id, data.pendingMessage.id, message);
        if (active()) {
          data.pendingMessage = null;
          if (data.draft.trim() === message) data.draft = "";
          const input = root.querySelector("#chat-message");
          if (input) { input.value = data.draft; input.focus(); }
        }
      }
    });
  }, { signal: life.signal });

  root.addEventListener("click", (event) => {
    const target = event.target.closest("[data-social-action]");
    if (!target || !current) return;
    const { socialAction: action, id } = target.dataset;
    if (action === "shared-body-side" && current.route.page === "perfil" && ["FRONT", "BACK"].includes(id)) {
      model.bodySide = id;
      draw();
      root.querySelector('[data-social-action="shared-body-side"][data-id="' + id + '"]')?.focus({ preventScroll: true });
      return;
    }
    const routeId = current.route.id;
    const confirmText = { kick: "Remover este membro do grupo?", leave: "Sair deste grupo?", "remove-friend": "Remover este amigo?" }[action];
    if (confirmText && !window.confirm(confirmText)) return;
    void work(async (data, active) => {
      switch (action) {
      case "request-friend": await store.requestFriend(id); break;
      case "accept-friend": await store.acceptFriend(id); break;
      case "remove-friend": case "decline-friend": await store.removeFriend(id); break;
      case "reset-code": data.invite = null; draw(); break;
      case "join-group": {
        const joined = await store.joinGroup(id);
        if (active()) location.hash = groupUrl(joined);
        break;
      }
      case "group-code": {
        const code = await store.groupCode(routeId);
        if (active()) { data.code = code; draw(); }
        break;
      }
      case "revoke-code":
        await store.revokeGroupCode(routeId);
        if (active()) { data.code = null; draw(); }
        break;
      case "copy-uid":
      case "copy-code":
        await navigator.clipboard.writeText(action === "copy-uid" ? user.uid : data.code);
        if (active()) notice("Copiado.", "success");
        break;
      case "share-code": {
        const text = "Código TrainUs para " + data.group.name + ": " + data.code;
        if (navigator.share) await navigator.share({ text });
        else await navigator.clipboard.writeText(text);
        break;
      }
      case "promote": await store.promote(routeId, id); break;
      case "demote": await store.demote(routeId, id); break;
      case "kick": await store.removeMember(routeId, id); break;
      case "leave": await store.leaveGroup(routeId); if (active()) location.hash = "#grupos"; break;
      case "older": {
        if (!data.cursor) break;
        const page = await store.olderMessages(routeId, data.cutoff, data.cursor);
        if (!active()) break;
        data.older.push(...page.messages);
        data.cursor = page.cursor;
        data.hasMore = page.hasMore;
        drawMessages(true);
        break;
      }
      }
    });
  }, { signal: life.signal });
  return { show, pause, dispose() { pause(); life.abort(); } };
}
