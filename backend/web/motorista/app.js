"use strict";

const LS = "saintdeni.motorista.v1";
const $ = (id) => document.getElementById(id);
let state = load();
let installPrompt = null;
let nativePrinter = null;
const PDF_PRINT_CSS = `
@page{size:A4;margin:42.52pt 42.52pt 60pt}
html,body{margin:0;padding:0;background:#fff}
body{color:#000;font-family:"DejaVu Sans",Arial,sans-serif;font-size:9.5pt;-webkit-print-color-adjust:exact;print-color-adjust:exact}
.pdf-page{width:100%}
.pdf-header{margin:0 0 10pt 6pt}
.pdf-brand{font-size:16pt;font-weight:700;letter-spacing:.2pt}
.pdf-sub{font-size:9pt;color:#7f7f7f;margin-top:3pt}
.pdf-routes{display:flex;flex-direction:column;gap:14pt}
.pdf-route-head{display:flex;align-items:baseline;justify-content:space-between;gap:10pt;margin:0 0 5pt 6pt;padding-bottom:3pt;border-bottom:.8pt solid #999;break-after:avoid;page-break-after:avoid}
.pdf-route-head strong{font-size:11pt;font-weight:700}
.pdf-route-head span{font-size:8.5pt;color:#666;text-align:right}
.pdf-cards{display:flex;flex-direction:column;gap:8pt}
.pdf-card{border:.6pt solid #bbb;break-inside:avoid;page-break-inside:avoid;background:#fff}
.pdf-band{height:18pt;background:#f1f1f1;display:flex;align-items:center;justify-content:space-between;gap:8pt;padding:0 6pt;font-size:9.5pt}
.pdf-band strong{font-size:11pt;font-weight:700}
.pdf-band span{white-space:nowrap;font-size:9.5pt}
.pdf-body{padding:6pt 6pt 7pt}
.pdf-line{font-size:9.5pt;line-height:12pt;margin:0;white-space:pre-wrap}
.pdf-line + .pdf-line{margin-top:3pt}
.pdf-line b{font-weight:700}
.pdf-empty{font-size:9.5pt;margin:4pt 6pt}
.pdf-disclaimer{font-size:8pt;color:#7f7f7f;margin:8pt 6pt 0}
.pdf-footer{display:flex;position:fixed;left:42.52pt;right:42.52pt;bottom:28.35pt;justify-content:space-between;font-size:8pt;color:#7f7f7f}
`;

function printReport(markup, name) {
  $("print-area").innerHTML = markup;
  const cap = window.Capacitor;
  if (cap && typeof cap.isNativePlatform === "function" && cap.isNativePlatform()) {
    try {
      if (!nativePrinter) {
        nativePrinter = (cap.Plugins && cap.Plugins.Printer) || (typeof cap.registerPlugin === "function" ? cap.registerPlugin("Printer") : null);
      }
      const printer = nativePrinter;
      if (printer && typeof printer.printHtml === "function") {
        const html = `<!doctype html><html lang="pt-BR"><head><meta charset="utf-8"><title>${esc(name)}</title><style>${PDF_PRINT_CSS}</style></head><body>${markup}</body></html>`;
        printer.printHtml({ name, html }).catch(() => toast("Não foi possível abrir a impressão."));
        return;
      }
    } catch (_) {}
    toast("Impressão nativa indisponível neste aplicativo.");
    return;
  }
  window.print();
}

function load() {
  try {
    const value = JSON.parse(localStorage.getItem(LS) || "{}");
    return Object.assign({
      token: "", device: "", route: null, clients: [], products: [], templates: [],
      pending: false, lastSync: 0, view: "", stopIndex: -1
    }, value);
  } catch (_) {
    return { token: "", device: "", route: null, clients: [], products: [], templates: [], pending: false, lastSync: 0, view: "", stopIndex: -1 };
  }
}
function save() {
  try { localStorage.setItem(LS, JSON.stringify(state)); } catch (_) { toast("Armazenamento cheio. Sincronize para liberar espaço."); }
}
function esc(value) {
  return String(value == null ? "" : value).replace(/[&<>"']/g, c => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
}
function money(cents) {
  const n = Number(cents || 0) / 100;
  return n.toLocaleString("pt-BR", { style: "currency", currency: "BRL" });
}
function number(value) { const n = parseInt(value, 10); return Number.isFinite(n) && n > 0 ? n : 0; }
function cents(value) {
  const text = String(value || "").trim().replace(/\./g, "").replace(",", ".");
  const n = Number(text);
  return Number.isFinite(n) && n > 0 ? Math.round(n * 100) : 0;
}
function dateTime(ms) {
  if (!ms) return "";
  return new Date(Number(ms)).toLocaleString("pt-BR", { day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit" });
}
function clock(ms) { return ms ? new Date(Number(ms)).toLocaleTimeString("pt-BR", { hour: "2-digit", minute: "2-digit" }) : ""; }
function statusLabel(status) {
  return ({pending:"Pendente", done:"Entregue", partial:"Parcial", later:"Voltar depois", closed:"Fechado", failed:"Não entregue"})[status] || "Pendente";
}
function routeName() {
  return "Entregas • " + new Date().toLocaleDateString("pt-BR", { day: "2-digit", month: "2-digit" });
}
function toast(text) {
  const node = $("toast");
  node.textContent = text;
  node.hidden = false;
  clearTimeout(toast.timer);
  toast.timer = setTimeout(() => { node.hidden = true; }, 3200);
}
class AuthError extends Error {}

async function api(path, options = {}) {
  const headers = Object.assign({}, options.headers || {});
  if (state.token) headers.Authorization = "Bearer " + state.token;
  if (options.body && !headers["Content-Type"]) headers["Content-Type"] = "application/json";
  const response = await fetch(path, Object.assign({}, options, { headers }));
  if (response.status === 401) throw new AuthError("Não autorizado");
  return response;
}

function showLogin(message) {
  $("app").hidden = true;
  if ($("new-route")) $("new-route").hidden = true;
  $("login").hidden = false;
  $("login-error").textContent = message || "";
  setTimeout(() => $("code").focus(), 50);
}
function showApp() {
  $("login").hidden = true;
  $("app").hidden = false;
  $("device-label").textContent = state.device || "Motorista";
  updateConnection();
  render();
}
function updateConnection() {
  $("offline").hidden = navigator.onLine;
  const label = state.draft && !state.pending ? "Carga local" : state.pending ? "Pendente" : (state.lastSync ? "Sincronizado" : "Sincronizar");
  $("sync").textContent = label;
  $("sync").classList.toggle("pending", state.pending);
}
function render() {
  guardWebBack();
  updateConnection();
  $("new-route").hidden = !state.token || state.view === "start" || state.view === "visit" || state.view === "pick" || state.view === "loading";
  if (!state.token) { showLogin(); return; }
  if (state.view === "visit" && state.route && state.route.stops[state.stopIndex]) return renderVisit();
  if (state.view === "loading" && state.draft) return renderLoad();
  if (state.view === "load" && state.route) return renderLoad();
  if (state.view === "pick") return renderPick();
  if (state.view === "history") return renderHistory();
  if (state.view === "history-detail") return renderHistoryDetail();
  if (state.view === "start") return renderStart();
  if (state.route && state.route.state !== "done") { state.view = "route"; return renderRoute(); }
  renderStart();
}
function renderStart() {
  const active = state.route && state.route.state !== "done" ? state.route : null;
  const clients = state.clients || [];
  const cards = clients.map((c, i) => `
    <div class="check-row">
      <label class="check-main"><input type="checkbox" name="client" value="${i}"><span>${esc(c.name)}<small>${esc(c.address)}</small></span></label>
      <button class="ghost client-edit" type="button" data-edit-client="${i}">Editar</button>
    </div>`).join("");
  const templates = (state.templates || []).map(t => `
    <div class="template-row">
      <div><strong>${esc(t.name)}</strong><small>${t.items.length} cliente(s)</small></div>
      <div class="row"><button class="primary small" type="button" data-template="${t.id}">Escolher clientes</button><button class="ghost small" type="button" data-delete-template="${t.id}">Excluir</button></div>
    </div>`).join("");
  $("main").innerHTML = `
    ${active ? `<div class="card"><p class="eyebrow">Saída em andamento</p><h2>${esc(active.name)}</h2><p>Você já tem uma saída aberta. Retome ou finalize antes de iniciar outra.</p><button class="ghost big-action" type="button" data-resume-route>Retomar saída</button></div>` : ""}
    ${state.draft ? `<div class="card"><p class="eyebrow">Carregamento em andamento</p><h2>${esc(state.draft.name)}</h2><p>${state.draft.stops.length} cliente(s) · ${routeLoadTotals(state.draft.stops).caixa} caixas · Roteiro ainda não iniciado</p><button class="primary big-action" type="button" data-resume-load>Retomar carregamento</button><button type="button" class="ghost small" data-discard-load>Descartar carregamento</button></div>` : ""}
    ${templates ? `<div class="card"><p class="eyebrow">Rotas habituais</p><h2>Começar rapidamente</h2>${templates}</div>` : ""}
    <div class="card">
      <p class="eyebrow">Nova saída</p>
      <h2>Escolher clientes</h2>
      <p>Marque os clientes que serão atendidos hoje.</p>
      <div class="field"><label>Nome da saída</label><input id="route-name" value="${esc(routeName())}" maxlength="80"></div>
      <input id="client-search" type="search" placeholder="Buscar cliente" autocomplete="off">
      <div class="row" style="margin:8px 0"><button id="select-all" class="ghost small" type="button">Selecionar todos</button><button id="clear-all" class="ghost small" type="button">Limpar</button><button id="new-client" class="primary small" type="button">Novo cliente</button></div>
      <div id="client-list" class="check-list">${cards || '<div class="empty">Nenhum cliente no cadastro. Peça ao gestor para cadastrar no painel.</div>'}</div>
      <button id="start-route" class="primary big-action" type="button">Iniciar carregamento</button>
    </div>
    <div class="card"><p class="eyebrow">Instalação</p><h3>Use como aplicativo</h3><p>No iPhone: Safari → Compartilhar → Adicionar à Tela de Início. No Android: menu do Chrome → Instalar aplicativo.</p></div>`;
  $("client-search").oninput = filterClients;
  $("select-all").onclick = () => document.querySelectorAll('input[name="client"]').forEach(item => { item.checked = true; });
  $("clear-all").onclick = () => document.querySelectorAll('input[name="client"]').forEach(item => { item.checked = false; });
  $("start-route").onclick = selectLoadClients;
  document.querySelector("[data-resume-load]")?.addEventListener("click", showDraft);
  document.querySelector("[data-discard-load]")?.addEventListener("click", async () => {
    if (!(await askConfirm("Descartar carregamento?", "As quantidades digitadas serão perdidas."))) return;
    state.draft = null; save(); render();
  });
  document.querySelectorAll("[data-template]").forEach(button => button.onclick = () => openTemplatePicker(Number(button.dataset.template)));
  document.querySelectorAll("[data-delete-template]").forEach(button => button.onclick = () => deleteTemplate(Number(button.dataset.deleteTemplate)));
  document.querySelectorAll("[data-edit-client]").forEach(button => button.onclick = event => { event.preventDefault(); openClient(Number(button.dataset.editClient)); });
  $("new-client").onclick = () => openClient(-1);
  document.querySelector("[data-resume-route]")?.addEventListener("click", () => { state.view = "route"; save(); render(); });
}
function filterClients() {
  const needle = $("client-search").value.trim().toLowerCase();
  document.querySelectorAll("#client-list .check-row").forEach(row => {
    row.hidden = needle && !row.textContent.toLowerCase().includes(needle);
  });
}
function selectLoadClients() {
  const selected = Array.from(document.querySelectorAll('input[name="client"]:checked')).map(item => state.clients[Number(item.value)]).filter(Boolean);
  if (!selected.length) { toast("Marque pelo menos um cliente."); return; }
  prepareLoad($("route-name").value.trim() || routeName(), selected);
}
function showDraft() {
  state.pick = null; state.view = "loading"; state.stopIndex = -1;
  save(); render(); window.scrollTo(0, 0);
}
async function prepareLoad(name, items) {
  if (state.draft && !(await askConfirm("Substituir carregamento?", "As quantidades do carregamento anterior serão descartadas."))) return;
  if (!(await finishActiveForNew())) return;
  // O rascunho fica separado da última saída até o motorista confirmar a partida.
  state.draft = { name, stops: items.map(makeStopFromPick) };
  showDraft();
}
async function finishActiveForNew() {
  if (!state.route) return true;
  if (state.route.state === "done") {
    if (state.pending) await sync();
    if (state.pending) toast("Sincronize a última saída antes de iniciar outra.");
    return !state.pending;
  }
  if (!(await askConfirm("Substituir a saída atual?", "A saída em andamento será finalizada e o histórico dela será preservado."))) return false;
  state.route.state = "done"; state.route.ended = Date.now(); state.pending = true; save();
  await sync();
  if (state.pending) {
    state.route.state = "active"; state.route.ended = 0; save();
    toast("Não foi possível finalizar a saída atual. Confira a conexão.");
    return false;
  }
  return true;
}
async function openNewRoute() {
  if (state.view === "visit" || state.view === "load") {
    if (!(await askConfirm("Sair desta tela?", "As alterações não salvas serão perdidas."))) return;
  }
  state.view = "start"; state.stopIndex = -1; save(); render();
}
function paymentSummary(method) {
  return method === "PIX" ? "PIX · A conferir" : method;
}
function needsNightPickup(stop) {
  const key = value => String(value || "").trim().toLowerCase();
  return state.clients.some(c => c.nightPickup && key(c.name) === key(stop.name) && key(c.address) === key(stop.address));
}
function clientKey(item) {
  return normalizeProductText(item.name).trim() + "|" + normalizeProductText(item.address).trim();
}
function openPick(mode, selectedItems, name) {
  const keys = new Set(selectedItems.map(item => item.key || clientKey(item)));
  const extras = (state.clients || []).filter(c => !keys.has(clientKey(c))).map(c => ({
    key: clientKey(c), name: c.name, address: c.address || "", lat: Number(c.lat) || 0, lon: Number(c.lon) || 0,
    plannedCaixa: 0, plannedTela25: 0, plannedTela30: 0, stop: null, selected: false
  }));
  state.pick = { mode, name, items: selectedItems.concat(extras) };
  state.view = "pick"; save(); render();
}
function openTemplatePicker(id) {
  const template = (state.templates || []).find(item => item.id === id);
  if (!template) { toast("Rota habitual não encontrada."); return; }
  const items = template.items.map(item => {
    const client = (state.clients || []).find(c => (item.directoryId && c.id === item.directoryId) || (c.name === item.name && (!item.address || c.address === item.address))) || (state.clients || []).find(c => c.name === item.name);
    return {
      key: clientKey(item),
      name: item.name, address: item.address || "",
      lat: Number(client && client.lat) || 0, lon: Number(client && client.lon) || 0,
      plannedCaixa: Number(item.caixa) || 0, plannedTela25: Number(item.tela25) || 0, plannedTela30: Number(item.tela30) || 0,
      stop: null, selected: true
    };
  });
  openPick("new", items, template.name);
}
function openRouteEditor() {
  const loading = state.view === "loading";
  const route = loading ? state.draft : state.route;
  if (!route) return;
  const items = route.stops.map(stop => ({
    key: clientKey(stop), name: stop.name, address: stop.address || "",
    lat: Number(stop.lat) || 0, lon: Number(stop.lon) || 0,
    plannedCaixa: Number(stop.plannedCaixa) || 0, plannedTela25: Number(stop.plannedTela25) || 0, plannedTela30: Number(stop.plannedTela30) || 0,
    stop, selected: true
  }));
  openPick(loading ? "draft" : "edit", items, route.name);
}
function makeStopFromPick(item) {
  return {
    client: 0, name: item.name, address: item.address || "", lat: Number(item.lat) || 0, lon: Number(item.lon) || 0, clientNote: "",
    payment: "", status: "pending", missing: "", returned: "", note: "", cash: 0,
    boxesLeft: 0, boxesBack: 0, tray25: 0, tray30: 0, night: -1, delivered: 0, stopped: 0,
    plannedCaixa: Number(item.plannedCaixa) || 0, plannedTela25: Number(item.plannedTela25) || 0, plannedTela30: Number(item.plannedTela30) || 0,
    loadedCaixa: Number(item.plannedCaixa) || 0, loadedTela25: Number(item.plannedTela25) || 0, loadedTela30: Number(item.plannedTela30) || 0
  };
}
function renderPick() {
  const pick = state.pick;
  if (!pick) { state.view = "start"; return renderStart(); }
  const rows = pick.items.map((item, i) => {
    const locked = !!(item.stop && (Number(item.stop.delivered) > 0 || Number(item.stop.stopped) > 0 || (item.stop.status && item.stop.status !== "pending")));
    const subtitle = [item.address, locked ? "já visitado" : ""].filter(Boolean).join(" · ");
    return `<label class="check-row pick-row"><input type="checkbox" data-pick="${i}" ${item.selected ? "checked" : ""} ${locked ? "disabled" : ""}><span>${esc(item.name)}<small>${esc(subtitle)}</small></span></label>`;
  }).join("");
  $("main").innerHTML = `<button class="ghost small" type="button" data-back>← Voltar</button>
    <div class="card"><p class="eyebrow">${pick.mode === "new" ? "Nova saída" : "Editar rota"}</p><h2>${pick.mode === "new" ? "Quais clientes atender?" : "Clientes da rota"}</h2><p>Marque os clientes que farão parte desta saída.</p>
      <div class="field"><label>Nome da saída</label><input id="pick-name" maxlength="80" value="${esc(pick.name)}"></div>
      <input id="pick-search" type="search" placeholder="Buscar cliente" autocomplete="off">
      <div class="row" style="margin:8px 0"><button id="pick-all" class="ghost small" type="button">Selecionar todos</button><button id="pick-clear" class="ghost small" type="button">Limpar</button></div>
      <div id="pick-list" class="check-list">${rows || '<div class="empty">Nenhum cliente cadastrado.</div>'}</div>
      <button id="pick-save" class="primary big-action" type="button">${pick.mode === "new" ? "Iniciar carregamento" : "Salvar rota"}</button>
    </div>`;
  $("pick-search").oninput = () => {
    const q = $("pick-search").value.trim().toLowerCase();
    document.querySelectorAll("#pick-list .pick-row").forEach(row => { row.hidden = q && !row.textContent.toLowerCase().includes(q); });
  };
  $("pick-all").onclick = () => document.querySelectorAll("[data-pick]:not(:disabled)").forEach(item => { item.checked = true; });
  $("pick-clear").onclick = () => document.querySelectorAll("[data-pick]:not(:disabled)").forEach(item => { item.checked = false; });
  $("pick-save").onclick = savePick;
  document.querySelector("[data-back]").onclick = () => { state.view = pick.mode === "new" ? "start" : pick.mode === "draft" ? "loading" : "route"; state.pick = null; save(); render(); };
}
async function savePick() {
  const pick = state.pick;
  if (!pick) return;
  const selected = Array.from(document.querySelectorAll("[data-pick]:checked")).map(item => pick.items[Number(item.dataset.pick)]).filter(Boolean);
  if (!selected.length) { toast("Selecione pelo menos um cliente."); return; }
  const name = $("pick-name").value.trim() || pick.name;
  if (pick.mode === "new") return prepareLoad(name, selected);
  const route = pick.mode === "draft" ? state.draft : state.route;
  const current = new Map(route.stops.map(stop => [clientKey(stop), stop]));
  route.name = name;
  route.stops = selected.map(item => current.get(item.key) || makeStopFromPick(item));
  if (pick.mode === "draft") return showDraft();
  state.pick = null; state.view = "route"; state.stopIndex = -1; state.pending = true;
  save(); sync(); render(); toast("Rota atualizada.");
}
async function deleteTemplate(id) {
  if (!(await askConfirm("Excluir rota habitual?", "A rota será removida do seu cadastro."))) return;
  try {
    const response = await api("/api/motorista/rotas?id=" + id, { method: "DELETE" });
    if (response.status !== 204) throw new Error("HTTP " + response.status);
    state.templates = state.templates.filter(item => item.id !== id); save(); renderStart(); toast("Rota excluída.");
  } catch (error) { toast(error instanceof AuthError ? "Sessão expirada." : "Não foi possível excluir."); }
}
function navigationURLs(stop) {
  const lat = Number(stop.lat || 0), lon = Number(stop.lon || 0);
  const hasCoords = Math.abs(lat) <= 90 && Math.abs(lon) <= 180 && (lat !== 0 || lon !== 0);
  const destination = hasCoords ? `${lat},${lon}` : String(stop.address || "").trim();
  if (!destination) return null;
  const google = "https://www.google.com/maps/dir/?api=1&travelmode=driving&destination=" + encodeURIComponent(destination);
  const waze = hasCoords
    ? "https://waze.com/ul?ll=" + encodeURIComponent(`${lat},${lon}`) + "&navigate=yes"
    : "https://waze.com/ul?q=" + encodeURIComponent(destination) + "&navigate=yes";
  return { google, waze };
}
function openNavigation(stop) {
  const urls = navigationURLs(stop);
  if (!urls) { toast("Este cliente não tem endereço nem localização."); return; }
  $("nav-name").textContent = stop.name || "Cliente";
  $("nav-waze").href = urls.waze;
  $("nav-google").href = urls.google;
  $("nav-dialog").showModal();
}
function routeLoadTotals(stops = state.route.stops) {
  const totals = {caixa: 0, tela25: 0, tela30: 0};
  for (const s of stops) {
    totals.caixa += Number(s.loadedCaixa || 0);
    totals.tela25 += Number(s.loadedTela25 || 0);
    totals.tela30 += Number(s.loadedTela30 || 0);
  }
  return totals;
}
function renderRoute() {
  const route = state.route;
  if (!route) { state.view = "start"; return renderStart(); }
  const done = route.stops.filter(s => s.status === "done" || s.status === "partial").length;
  const percent = route.stops.length ? Math.round(done * 100 / route.stops.length) : 0;
  const load = routeLoadTotals();
  const cards = route.stops.map((s, i) => {
    const status = s.status || "pending";
    const finished = status === "done" || status === "partial";
    const meta = [];
    if (s.loadedCaixa || s.loadConfirmed) meta.push(`<span><b>Caixas da fábrica:</b> ${Number(s.loadedCaixa || 0)}</span>`);
    if (s.returned) meta.push("<span>Com devolução</span>");
    if (s.payment) meta.push(`<span>${esc(paymentSummary(s.payment))}</span>`);
    if (s.cash) meta.push(`<span><b>${money(s.cash)}</b></span>`);
    if (s.boxesLeft) meta.push(`<span>${s.boxesLeft} cx deixadas</span>`);
    if (s.boxesBack) meta.push(`<span>${s.boxesBack} cx recolhidas</span>`);
    if (s.tray25) meta.push(`<span>${s.tray25} t25</span>`);
    if (s.tray30) meta.push(`<span>${s.tray30} t30</span>`);
    return `<article class="card stop ${status}">
      <div class="stop-top"><div><h3><button class="client-link" type="button" data-nav="${i}">${i + 1}. ${esc(s.name)}</button></h3><p>${esc(s.address || "")}</p></div><span class="chip ${status}">${statusLabel(status)}</span></div>
      ${meta.length ? `<div class="stop-meta">${meta.join("")}</div>` : ""}
      <div class="row" style="margin-top:8px"><button class="ghost" type="button" data-nav="${i}">Navegar</button><button class="${finished ? "correct" : "primary"} grow" type="button" data-attend="${i}">${finished ? "Corrigir" : (s.stopped ? "Retomar visita" : "Atender")}</button></div>
    </article>`;
  }).join("");
  $("main").innerHTML = `
    <div class="card">
      <p class="eyebrow">Saída em andamento</p>
      <h2>${esc(route.name)}</h2>
      <p>${done} de ${route.stops.length} atendidos${route.started ? " · início " + clock(route.started) : ""}</p>
      <div class="progress"><span style="width:${percent}%"></span></div>
      <div class="stop-meta"><span><b>Carga:</b> ${load.caixa} cx · ${load.tela25} t25 · ${load.tela30} t30</span></div>
      <div class="row" style="margin-top:8px"><button class="ghost" type="button" data-edit-route>Editar rota</button><button class="ghost" type="button" data-load>Carga do dia</button><button class="ghost" type="button" data-print-route>Imprimir / PDF</button><button class="ghost" type="button" data-save-template>Salvar rota habitual</button><button class="ghost" type="button" data-refresh>Atualizar clientes</button><button class="danger" type="button" data-finish-route>Finalizar saída</button></div>
    </div>
    ${cards}
    ${route.stops.length ? "" : '<div class="card"><div class="empty">Esta saída não tem paradas.</div></div>'}`;
  document.querySelectorAll("[data-attend]").forEach(button => button.onclick = () => {
    const index = Number(button.dataset.attend);
    const stop = route.stops[index];
    if (stop && !stop.stopped && stop.status !== "done" && stop.status !== "partial") recordArrival(stop);
    state.stopIndex = index; state.view = "visit"; save(); render();
  });
  document.querySelectorAll("[data-nav]").forEach(button => button.onclick = () => openNavigation(route.stops[Number(button.dataset.nav)]));
  document.querySelector("[data-finish-route]").onclick = finishRoute;
  document.querySelector("[data-refresh]").onclick = () => refresh(true);
  document.querySelector("[data-edit-route]").onclick = openRouteEditor;
  document.querySelector("[data-load]").onclick = () => { state.view = "load"; save(); renderLoad(); };
  document.querySelector("[data-print-route]").onclick = () => printHistory(route);
  document.querySelector("[data-save-template]").onclick = openTemplate;
}
function stepper(id, value, label) {
  return `<div class="field"><label>${label}</label><div class="stepper"><button type="button" data-step="-1" data-target="${id}">−</button><input id="${id}" inputmode="numeric" value="${Number(value || 0)}"><button type="button" data-step="1" data-target="${id}">+</button></div></div>`;
}
function openClient(index) {
  const client = index >= 0 ? state.clients[index] : null;
  $("client-title").textContent = client ? "Editar cliente" : "Novo cliente";
  $("client-id").value = client ? client.id : "";
  $("client-revision").value = client ? client.revision : "";
  $("client-name").value = client ? client.name : "";
  $("client-address").value = client ? client.address : "";
  $("client-lat").value = client && client.lat ? String(client.lat) : "";
  $("client-lon").value = client && client.lon ? String(client.lon) : "";
  $("client-delete").hidden = !client;
  $("client-dialog").showModal();
  setTimeout(() => $("client-name").focus(), 40);
}
async function saveClient() {
  const id = $("client-id").value;
  const name = $("client-name").value.trim();
  const address = $("client-address").value.trim();
  const lat = Number(String($("client-lat").value).replace(",", ".")) || 0;
  const lon = Number(String($("client-lon").value).replace(",", ".")) || 0;
  if (!name || !address) { toast("Informe o nome e o endereço."); return; }
  if (Math.abs(lat) > 90 || Math.abs(lon) > 180) { toast("Confira as coordenadas."); return; }
  const payload = { action: id ? "edit" : "create", id, revision: Number($("client-revision").value || 0), name, address, lat, lon };
  try {
    const response = await api("/api/motorista/clientes", { method: "POST", body: JSON.stringify(payload) });
    if (response.status === 409) { $("client-dialog").close(); await refresh(true); toast("O cadastro mudou. Atualizei a lista."); return; }
    if (!response.ok) throw new Error("HTTP " + response.status);
    const client = await response.json();
    if (id) state.clients = state.clients.map(item => item.id === client.id ? client : item);
    else state.clients = state.clients.concat(client);
    state.clients.sort((a, b) => a.name.localeCompare(b.name, "pt-BR"));
    save(); $("client-dialog").close(); renderStart(); toast("Cliente salvo.");
  } catch (error) { toast(error instanceof AuthError ? "Sessão expirada." : "Não foi possível salvar o cliente."); }
}
async function deleteClient() {
  const id = $("client-id").value;
  if (!id || !(await askConfirm("Excluir cliente?", "O cliente sairá do cadastro. As saídas já feitas serão preservadas."))) return;
  const payload = { action: "delete", id, revision: Number($("client-revision").value || 0) };
  try {
    const response = await api("/api/motorista/clientes", { method: "POST", body: JSON.stringify(payload) });
    if (response.status === 409) { $("client-dialog").close(); await refresh(true); toast("O cadastro mudou. Atualizei a lista."); return; }
    if (response.status !== 204) throw new Error("HTTP " + response.status);
    state.clients = state.clients.filter(item => item.id !== id);
    save(); $("client-dialog").close(); renderStart(); toast("Cliente excluído.");
  } catch (error) { toast(error instanceof AuthError ? "Sessão expirada." : "Não foi possível excluir o cliente."); }
}
function useClientLocation() {
  if (!navigator.geolocation) { toast("Este navegador não informa a localização."); return; }
  $("client-location").textContent = "Buscando...";
  navigator.geolocation.getCurrentPosition(position => {
    $("client-lat").value = position.coords.latitude.toFixed(6);
    $("client-lon").value = position.coords.longitude.toFixed(6);
    $("client-location").textContent = "Usar minha localização";
  }, () => { $("client-location").textContent = "Usar minha localização"; toast("Não foi possível obter a localização."); }, { enableHighAccuracy: true, timeout: 10000, maximumAge: 30000 });
}
function installedApp() {
  return window.matchMedia?.("(display-mode: standalone)").matches || navigator.standalone ||
    window.Capacitor?.isNativePlatform?.();
}
function nativeApp() {
  return window.Capacitor?.Plugins?.App;
}
function guardWebBack() {
  if (nativeApp() || history.state?.saintDeniBack) return;
  // Uma única entrada de retorno. Em uma aba comum, o início permite sair do site.
  if (installedApp() || (state.token && state.view !== "start")) {
    history.pushState({ saintDeniBack: true }, "");
  }
}
async function goHome() {
  const dialogs = document.querySelectorAll("dialog[open]");
  if (dialogs.length) {
    const confirm = $("confirm-dialog");
    (confirm.open ? confirm : dialogs[dialogs.length - 1]).close("cancel");
    return;
  }
  if (!state.token || !$("login").hidden) return;
  if (state.view === "start") {
    window.scrollTo(0, 0);
    toast("Você já está no início. Para sair, toque em Sair.");
    return;
  }
  if (["visit", "load", "pick"].includes(state.view)) {
    if (!(await askConfirm("Voltar ao início?", "As alterações não salvas desta tela serão perdidas."))) return;
  }
  state.view = "start";
  state.pick = null;
  state.stopIndex = -1;
  save(); render(); window.scrollTo(0, 0);
}
function bindBack() {
  const app = nativeApp();
  if (app) {
    app.addListener("backButton", goHome);
  } else {
    guardWebBack();
    window.addEventListener("popstate", async () => {
      if (installedApp()) guardWebBack();
      await goHome();
      guardWebBack();
    });
  }
  $("login-exit").hidden = !installedApp();
  $("login-exit").onclick = closeApp;
}
function closeApp() {
  const app = nativeApp();
  if (app) return app.exitApp();
  if (installedApp()) window.close();
}
async function openHistory() {
  state.view = "history"; state.history = []; save(); showApp();
  try {
    const response = await api("/api/motorista/historico");
    if (!response.ok) throw new Error("HTTP " + response.status);
    const list = await response.json();
    if (state.view !== "history") return;
    state.history = list; save(); renderHistory();
  } catch (error) {
    if (state.view !== "history") return;
    $("main").innerHTML = `<button class="ghost small" type="button" data-back>← Voltar</button><div class="card"><h2>Histórico</h2><p>${error instanceof AuthError ? "Sessão expirada." : "Não foi possível carregar o histórico."}</p></div>`;
    document.querySelector("[data-back]").onclick = () => { state.view = state.draft ? "loading" : state.route && state.route.state !== "done" ? "route" : "start"; save(); render(); };
  }
}
function renderHistory() {
  if (!state.history) state.history = [];
  const groups = [];
  const byDay = new Map();
  state.history.forEach(item => {
    const key = dayKey(item.started || item.updated);
    let group = byDay.get(key);
    if (!group) { group = { key, items: [] }; byDay.set(key, group); groups.push(group); }
    group.items.push(item);
  });
  const sections = groups.map(group => {
    const date = shortDate(group.items[0].started || group.items[0].updated);
    const done = group.items.reduce((sum, item) => sum + Number(item.done || 0), 0);
    const stops = group.items.reduce((sum, item) => sum + Number(item.stops || 0), 0);
    const rows = group.items.map(item => `<button type="button" class="card history-row" data-history="${item.id}">
      <div><strong>${esc(item.name || "Saída")}</strong><small>${dateTime(item.started || item.updated)} · ${item.done}/${item.stops} atendidos</small></div>
      <span class="chip ${item.state === "done" ? "done" : "pending"}">${item.state === "done" ? "Finalizada" : "Em andamento"}</span>
    </button>`).join("");
    return `<section class="history-day">
      <div class="card history-day-head">
        <div><p class="eyebrow">Dia de trabalho</p><h2>${date}</h2><p>${group.items.length} saída(s) · ${done}/${stops} atendidos</p></div>
        <button class="primary" type="button" data-day-pdf="${group.key}">PDF do dia</button>
      </div>
      ${rows}
    </section>`;
  }).join("");
  $("main").innerHTML = `<button class="ghost small" type="button" data-back>← Voltar</button>
    <div class="card"><p class="eyebrow">Histórico</p><h2>Saídas anteriores</h2><p>Últimas 50 saídas deste aparelho.</p></div>
    ${sections || '<div class="card"><div class="empty">Nenhuma saída registrada.</div></div>'}`;
  document.querySelector("[data-back]").onclick = () => { state.view = state.draft ? "loading" : state.route && state.route.state !== "done" ? "route" : "start"; save(); render(); };
  document.querySelectorAll("[data-history]").forEach(button => button.onclick = () => openHistoryDetail(Number(button.dataset.history)));
  document.querySelectorAll("[data-day-pdf]").forEach(button => button.onclick = () => printDayHistory(button.dataset.dayPdf, button));
}
async function openHistoryDetail(id) {
  try {
    const response = await api("/api/motorista/historico?id=" + id);
    if (!response.ok) throw new Error("HTTP " + response.status);
    const route = await response.json();
    if (state.view !== "history") return;
    state.historyRoute = route; state.view = "history-detail"; save(); render();
  } catch (_) { toast("Não foi possível abrir a saída."); }
}
function renderHistoryDetail() {
  const route = state.historyRoute;
  if (!route) { state.view = "history"; return renderHistory(); }
  const cards = (route.stops || []).map((s, i) => {
    const details = [];
    if (s.payment) details.push(esc(paymentSummary(s.payment)));
    if (s.cash) details.push(money(s.cash));
    if (s.boxesLeft) details.push(`${s.boxesLeft} cx deixadas`);
    if (s.boxesBack) details.push(`${s.boxesBack} cx recolhidas`);
    if (s.tray25) details.push(`${s.tray25} t25`);
    if (s.tray30) details.push(`${s.tray30} t30`);
    if (s.missing) details.push("Faltou: " + esc(s.missing));
    if (s.returned) details.push("Devolução: " + esc(s.returned));
    return `<div class="card stop ${s.status || "pending"}"><div class="stop-top"><div><h3>${i + 1}. ${esc(s.name)}</h3><p>${esc(s.address || "")}</p></div><span class="chip ${s.status || "pending"}">${statusLabel(s.status)}</span></div><div class="stop-meta">${details.map(d => `<span>${d}</span>`).join("")}</div></div>`;
  }).join("");
  $("main").innerHTML = `<button class="ghost small" type="button" data-back>← Histórico</button>
    <div class="card"><p class="eyebrow">Saída ${route.state === "done" ? "finalizada" : "em andamento"}</p><h2>${esc(route.name)}</h2><p>${dateTime(route.started)}${route.ended ? " → " + dateTime(route.ended) : ""}</p><button class="primary" type="button" data-print>Imprimir / PDF</button></div>
    ${cards}`;
  document.querySelector("[data-back]").onclick = () => { state.view = "history"; save(); renderHistory(); };
  document.querySelector("[data-print]").onclick = () => printHistory(route);
}
function shortDate(ms) {
  return new Date(Number(ms || Date.now())).toLocaleDateString("pt-BR", { day: "2-digit", month: "2-digit", year: "numeric" });
}
function dayKey(ms) {
  const date = new Date(Number(ms || Date.now()));
  const pad = value => String(value).padStart(2, "0");
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}
function quantity(n, singular, plural) {
  const value = Number(n || 0);
  return value + " " + (value === 1 ? singular : plural);
}
function deliveryText(s) {
  const status = s.status || "pending";
  if (status === "done") return s.delivered ? "concluída às " + clock(s.delivered) : "concluída";
  if (status === "partial") return "parcial" + (s.delivered ? " às " + clock(s.delivered) : "");
  return statusLabel(status);
}
function pdfStopCard(s, i) {
  const arrival = s.stopped ? "   Chegada: " + clock(s.stopped) : "";
  const clientNote = String(s.clientNote || "").trim() || "Sem observações.";
  const observations = [];
  if (String(s.note || "").trim()) observations.push(String(s.note).trim());
  if (String(s.missing || "").trim()) observations.push("Itens faltantes: " + String(s.missing).trim());
  if (String(s.returned || "").trim()) observations.push("Itens devolvidos: " + String(s.returned).trim());
  if (s.cash) observations.push("Dinheiro recebido: " + money(s.cash));
  if (s.boxesLeft) observations.push("Deixei " + quantity(s.boxesLeft, "caixa", "caixas"));
  if (s.tray25) observations.push("Deixei " + quantity(s.tray25, "tela de 25", "telas de 25"));
  if (s.tray30) observations.push("Deixei " + quantity(s.tray30, "tela de 30", "telas de 30"));
  if (s.boxesBack) observations.push("Recolhi " + quantity(s.boxesBack, "caixa", "caixas"));
  if (needsNightPickup(s) && s.night === 1) observations.push("Recolheu telas da noite? Sim");
  if (needsNightPickup(s) && s.night === 0) observations.push("Recolheu telas da noite? Não");
  if (!observations.length) observations.push("Sem observações.");
  const pay = s.payment ? esc(s.payment) : "Não informada";
  const paymentStatus = s.payment === "PIX" ? "A conferir" : (Number(s.cash || 0) > 0 || s.payment === "Dinheiro") ? "Pago" : "Pendente";
  return `<article class="pdf-card">
    <div class="pdf-band"><strong>${i + 1}. ${esc(s.name)}</strong><span>${paymentStatus} &nbsp;•&nbsp; ${pay}</span></div>
    <div class="pdf-body">
      <div class="pdf-line"><b>Entrega:</b> ${esc(deliveryText(s))}${esc(arrival)}</div>
      <div class="pdf-line"><b>Obs. do cliente:</b> ${esc(clientNote)}</div>
      <div class="pdf-line"><b>Obs. da entrega:</b> ${esc(observations.join("\n"))}</div>
    </div>
  </article>`;
}
function attendanceTime(stop) {
  return Number((stop && (stop.stopped || stop.delivered)) || 0);
}
function attendanceOrderedStops(stops) {
  return (stops || []).map((stop, index) => ({ stop, index, time: attendanceTime(stop) }))
    .sort((a, b) => {
      if (a.time && b.time) return a.time - b.time || a.index - b.index;
      if (a.time) return -1;
      if (b.time) return 1;
      return a.index - b.index;
    })
    .map(item => item.stop);
}
function printHistory(route) {
  const date = shortDate(route.started || Date.now());
  const cards = attendanceOrderedStops(route.stops).map((s, i) => pdfStopCard(s, i)).join("");
  printReport(`<main class="pdf-page">
    <header class="pdf-header"><div class="pdf-brand">SAINTDENI ROTAS</div><div class="pdf-sub">Relatório consolidado de entregas &nbsp;•&nbsp; ${esc(route.name || "Saída")} &nbsp;•&nbsp; ${date}</div></header>
    <section class="pdf-cards">${cards || '<p class="pdf-empty">Nenhum cliente neste relatório.</p>'}</section>
    <p class="pdf-disclaimer">Informações registradas manualmente. Este relatório não é comprovante bancário.</p>
    <footer class="pdf-footer"><span>SaintDeni Rotas &nbsp;•&nbsp; Relatório consolidado de entregas &nbsp;•&nbsp; ${date}</span><span>Obrigado pela preferência</span></footer>
  </main>`, "SaintDeni - " + (route.name || "Saída") + " - " + date);
}
async function printDayHistory(key, button) {
  const items = (state.history || []).filter(item => dayKey(item.started || item.updated) === key);
  if (!items.length) { toast("Nenhuma saída neste dia."); return; }
  if (button) button.disabled = true;
  try {
    const routes = await Promise.all(items.map(async item => {
      const response = await api("/api/motorista/historico?id=" + item.id);
      if (!response.ok) throw new Error("HTTP " + response.status);
      return response.json();
    }));
    routes.sort((a, b) => Number(a.started || 0) - Number(b.started || 0));
    printDayRoutes(shortDate(items[0].started || items[0].updated), routes);
  } catch (error) {
    if (error instanceof AuthError) { clearSession("Sessão expirada. Entre novamente.", true); return; }
    toast("Não foi possível montar o PDF do dia.");
  } finally {
    if (button) button.disabled = false;
  }
}
function printDayRoutes(date, routes) {
  const sections = routes.map(route => {
    const stops = attendanceOrderedStops(route.stops).map((s, i) => pdfStopCard(s, i)).join("");
    const period = `${dateTime(route.started)}${route.ended ? " → " + dateTime(route.ended) : ""}`;
    return `<section class="pdf-route">
      <header class="pdf-route-head"><strong>${esc(route.name || "Saída")}</strong><span>${esc(period)} · ${(route.stops || []).length} parada(s)</span></header>
      <section class="pdf-cards">${stops || '<p class="pdf-empty">Nenhum cliente nesta saída.</p>'}</section>
    </section>`;
  }).join("");
  printReport(`<main class="pdf-page">
    <header class="pdf-header"><div class="pdf-brand">SAINTDENI ROTAS</div><div class="pdf-sub">Relatório do dia de trabalho &nbsp;•&nbsp; ${date} &nbsp;•&nbsp; ${routes.length} saída(s)</div></header>
    <section class="pdf-routes">${sections || '<p class="pdf-empty">Nenhuma saída neste dia.</p>'}</section>
    <p class="pdf-disclaimer">Informações registradas manualmente. Este relatório não é comprovante bancário.</p>
    <footer class="pdf-footer"><span>SaintDeni Rotas &nbsp;•&nbsp; Relatório do dia de trabalho &nbsp;•&nbsp; ${date}</span><span>Obrigado pela preferência</span></footer>
  </main>`, "SaintDeni - Dia de trabalho - " + date);
}
function renderLoad() {
  const loading = state.view === "loading";
  const route = loading ? state.draft : state.route;
  const field = (key, i, label) => {
    const id = key + "_" + i;
    const value = Number(route.stops[i][key] || 0);
    return `<div class="field"><label for="${id}">${label}</label>
      <input id="${id}" data-qty="${key}" data-index="${i}" inputmode="numeric" pattern="[0-9]*" placeholder="0" value="${value || ""}"></div>`;
  };
  const cards = route.stops.map((s, i) => {
    const trays = needsNightPickup(s);
    if (loading && !trays) {
      s.loadedTela25 = s.loadedTela30 = s.plannedTela25 = s.plannedTela30 = 0;
    }
    return `<div class="card load-card">
      <h3>${i + 1}. ${esc(s.name)}</h3>
      ${s.address ? `<p>${esc(s.address)}</p>` : ""}
      <div class="${trays ? "grid3" : ""}">
        ${field("loadedCaixa", i, "Caixas da fábrica")}
        ${trays ? field("loadedTela25", i, "Telas 25") + field("loadedTela30", i, "Telas 30") : ""}
      </div>
      <details><summary>Previsto para o cliente · ${Number(s.plannedCaixa || 0)} cx</summary>
        <div class="${trays ? "grid3" : ""}">
          ${field("plannedCaixa", i, "Caixas")}
          ${trays ? field("plannedTela25", i, "Telas 25") + field("plannedTela30", i, "Telas 30") : ""}
        </div>
      </details>
    </div>`;
  }).join("");
  $("main").innerHTML = `<div class="row">
    <button class="ghost small" type="button" data-back>← Voltar</button>
    ${loading ? '<button class="ghost small" type="button" data-edit-load>Alterar clientes</button>' : ""}
    </div>
    <div class="card"><p class="eyebrow">${loading ? "Carregamento" : "Carga do dia"}</p><h2>${esc(route.name)}</h2>
      <p>Informe as caixas de cada cliente. Deixe em branco se não houver caixas.</p>
      ${loading ? "<p>O horário de saída será registrado ao iniciar o roteiro.</p>" : ""}
    </div>
    ${cards}
    <div class="card"><div class="stop-meta" aria-live="polite"><span><b>Total carregado:</b> <span id="loaded-box-total"></span> cx · <span id="loaded-tela25-total"></span> t25 · <span id="loaded-tela30-total"></span> t30</span></div>
      <button class="primary big-action" type="button" data-save-load>${loading ? "Iniciar roteiro" : "Salvar carga"}</button>
    </div>`;
  document.querySelector("[data-back]").onclick = () => {
    state.view = loading ? "start" : "route"; save(); render(); window.scrollTo(0, 0);
  };
  if (loading) document.querySelector("[data-edit-load]").onclick = openRouteEditor;

  // A edição de uma saída iniciada só altera a rota ao salvar.
  const stops = loading ? route.stops : route.stops.map(stop => ({ ...stop }));
  function updateTotals() {
    const totals = routeLoadTotals(stops);
    $("loaded-box-total").textContent = totals.caixa;
    $("loaded-tela25-total").textContent = totals.tela25;
    $("loaded-tela30-total").textContent = totals.tela30;
  }
  updateTotals();
  document.querySelectorAll("[data-qty]").forEach(input => {
    const stop = stops[Number(input.dataset.index)];
    const key = input.dataset.qty;
    input.onfocus = () => input.select();
    input.oninput = () => {
      if (!input.validity.valid || !Number.isSafeInteger(Number(input.value))) {
        input.value = stop[key] || "";
        toast("Use apenas números inteiros a partir de zero.");
        return;
      }
      stop[key] = Number(input.value);
      if (key === "plannedCaixa") input.closest("details").querySelector("summary").textContent = "Previsto para o cliente · " + stop[key] + " cx";
      if (loading) save();
      updateTotals();
    };
  });
  document.querySelector("[data-save-load]").onclick = () => {
    if (loading) {
      if (state.draft !== route) return;
      if (state.pending || (state.route && state.route.state !== "done")) {
        toast("Finalize e sincronize a saída anterior antes de iniciar o roteiro.");
        return;
      }
      const now = Date.now();
      state.route = { id: now, name: route.name, state: "active", started: now, ended: 0, stops };
      state.draft = null;
    } else {
      route.stops = stops;
    }
    for (const stop of stops) stop.loadConfirmed = true;
    state.pending = true; state.view = "route"; save(); sync(); render();
    window.scrollTo(0, 0);
    toast(loading ? "Roteiro iniciado." : "Carga salva.");
  };
}
function openTemplate() {
  $("template-name").value = state.route?.name || "";
  $("template-dialog").showModal();
  setTimeout(() => $("template-name").focus(), 40);
}
async function saveTemplate() {
  const name = $("template-name").value.trim();
  if (!name) { toast("Informe o nome da rota."); return; }
  const items = state.route.stops.map(s => ({
    name: s.name, address: s.address || "",
    caixa: Number(s.plannedCaixa || s.loadedCaixa || 0),
    tela25: Number(s.plannedTela25 || s.loadedTela25 || 0),
    tela30: Number(s.plannedTela30 || s.loadedTela30 || 0)
  }));
  try {
    const response = await api("/api/motorista/rotas", { method: "POST", body: JSON.stringify({ name, items }) });
    if (!response.ok) throw new Error("HTTP " + response.status);
    const template = await response.json();
    state.templates = (state.templates || []).filter(item => item.name !== template.name).concat(template);
    $("template-dialog").close(); save(); toast("Rota habitual salva.");
  } catch (error) {
    toast(error instanceof AuthError ? "Sessão expirada." : "Não foi possível salvar a rota.");
  }
}
function renderVisit() {
  const route = state.route;
  const stop = route.stops[state.stopIndex];
  if (!stop) { state.view = "route"; return renderRoute(); }
  if (!stop.stopped && stop.status !== "done" && stop.status !== "partial") recordArrival(stop);
  const showTrays = needsNightPickup(stop);
  const hasLoad = stop.loadConfirmed || Number(stop.loadedCaixa) > 0;
  const suggestedBoxes = hasLoad && stop.status === "pending" && !stop.delivered && !stop.boxesLeft
    ? stop.loadedCaixa : stop.boxesLeft;
  const planned = [Number(stop.plannedCaixa || 0) + " cx"];
  if (showTrays) planned.push(Number(stop.plannedTela25 || 0) + " t25", Number(stop.plannedTela30 || 0) + " t30");
  const payment = stop.payment || (stop.cash > 0 ? "Dinheiro" : "Não pagou");
  $("main").innerHTML = `
    <button class="ghost small" type="button" data-back>← Voltar</button>
    <div class="card">
      <p class="eyebrow">${stop.stopped ? "Visita em andamento" : "Parada"}</p>
      <h2>${esc(stop.name)}</h2>
      <p>${esc(stop.address || "")}</p>
      <button class="ghost" type="button" data-nav-visit>Navegar — Waze / Google Maps</button>
      ${(stop.plannedCaixa || (showTrays && (stop.plannedTela25 || stop.plannedTela30))) ? `<p><b>Previsto:</b> ${planned.join(" · ")}</p>` : ""}
      ${stop.stopped ? `<p><b>Chegada:</b> ${clock(stop.stopped)}${route.location && route.location.time >= stop.stopped ? " · localização salva" : ""}</p>` : ""}
    </div>
    <div class="tabbar"><button type="button" data-tab="left" class="active">Deixei</button><button type="button" data-tab="right">Recolhi</button></div>
    <div id="tab-left" class="form-section">
      <h2>O que você deixou</h2>
      ${hasLoad ? `<p><b>Caixas da fábrica:</b> ${Number(stop.loadedCaixa || 0)}</p>` : ""}
      ${stepper("boxesLeft", suggestedBoxes, "Caixas deixadas")}
      ${showTrays ? stepper("tray25", stop.tray25, "Telas de 25") : ""}
      ${showTrays ? stepper("tray30", stop.tray30, "Telas de 30") : ""}
    </div>
    <div id="tab-right" class="form-section" hidden>
      <h2>O que você recolheu</h2>
      ${stepper("boxesBack", stop.boxesBack, "Caixas recolhidas")}
      ${showTrays ? `<div class="field"><label>Recolheu telas da noite?</label><select id="night"><option value="-1"${stop.night === -1 ? " selected" : ""}>Não informado</option><option value="0"${stop.night === 0 ? " selected" : ""}>Não</option><option value="1"${stop.night === 1 ? " selected" : ""}>Sim</option></select></div>` : ""}
    </div>
    <div class="form-section">
      <h2>Pagamento</h2>
      <div class="field"><label>Forma de pagamento</label><select id="payment"><option value="Não pagou"${payment === "Não pagou" ? " selected" : ""}>Não pagou</option><option value="Dinheiro"${payment === "Dinheiro" ? " selected" : ""}>Dinheiro</option><option value="PIX"${payment === "PIX" ? " selected" : ""}>PIX · A conferir</option><option value="Boleto"${payment === "Boleto" ? " selected" : ""}>Boleto</option></select></div>
      <div class="field" id="cash-field"><label>Dinheiro recebido (R$)</label><input id="cash" inputmode="decimal" value="${stop.cash ? (stop.cash / 100).toFixed(2).replace(".", ",") : ""}" placeholder="0,00"></div>
    </div>
    <div class="form-section">
      <h2>Faltas, devoluções e observações</h2>
      <div class="manual-missing">
        <div class="field"><label for="item-kind">Tipo de registro</label>
          <select id="item-kind"><option value="missing">Falta</option><option value="returned">Devolução</option></select>
        </div>
        <div class="manual-grid">
          <div class="field"><label for="visit-code">Código</label><input id="visit-code" inputmode="numeric" placeholder="Ex.: 123"></div>
          <div class="field name-field"><label for="visit-name">Nome do produto</label><input id="visit-name" maxlength="160" placeholder="Ex.: Pão francês" autocomplete="off"><div id="visit-suggestions" class="suggestions" hidden></div></div>
          <div class="field"><label for="visit-qty">Quantidade</label><input id="visit-qty" inputmode="decimal" value="1"></div>
        </div>
        <button id="visit-add-missing" class="primary" type="button">Adicionar falta</button>
      </div>
      <div class="row" style="margin-bottom:8px"><button class="ghost small" type="button" data-catalog>Escolher no catálogo</button></div>
      <div class="field"><label>Itens faltantes</label><textarea id="missing" placeholder="Produto e quantidade">${esc(stop.missing || "")}</textarea></div>
      <div class="field"><label>Itens devolvidos</label><textarea id="returned" placeholder="Produto e quantidade">${esc(stop.returned || "")}</textarea></div>
      <div class="field"><label>Observação do cliente</label><input id="clientNote" value="${esc(stop.clientNote || "")}" placeholder="Portão, referência..."></div>
      <div class="field"><label>Observação da entrega</label><textarea id="note" placeholder="Ex.: deixei na portaria">${esc(stop.note || "")}</textarea></div>
      <button class="primary big-action" type="button" data-save>${stop.delivered ? "Salvar correção" : "Finalizar visita"}</button>
      <button class="ghost big-action" type="button" data-later>Voltar depois</button>
    </div>`;
  document.querySelectorAll("[data-step]").forEach(button => button.onclick = () => {
    const target = $(button.dataset.target);
    target.value = Math.max(0, number(target.value) + Number(button.dataset.step));
  });
  document.querySelectorAll("[data-tab]").forEach(button => button.onclick = () => {
    document.querySelectorAll("[data-tab]").forEach(item => item.classList.toggle("active", item === button));
    $("tab-left").hidden = button.dataset.tab !== "left";
    $("tab-right").hidden = button.dataset.tab !== "right";
  });
  $("payment").onchange = updateCash;
  updateCash();
  document.querySelector("[data-save]").onclick = () => saveVisit(false);
  document.querySelector("[data-later]").onclick = () => saveVisit(true);
  document.querySelector("[data-back]").onclick = () => { state.view = "route"; save(); render(); };
  document.querySelector("[data-catalog]").onclick = openCatalog;
  document.querySelector("[data-nav-visit]").onclick = () => openNavigation(stop);
  $("visit-code").oninput = syncVisitProduct;
  $("visit-name").oninput = drawVisitSuggestions;
  $("visit-qty").addEventListener("focus", hideVisitSuggestions);
  $("item-kind").onchange = () => {
    $("visit-add-missing").textContent = itemAction();
  };
  $("visit-add-missing").onclick = () => addVisitItem("visit");
}
function updateCash() {
  const field = $("cash-field");
  field.hidden = $("payment").value !== "Dinheiro";
}
function readVisit() {
  return {
    boxesLeft: number($("boxesLeft").value),
    boxesBack: number($("boxesBack").value),
    ...($("night") ? {
      tray25: number($("tray25").value),
      tray30: number($("tray30").value),
      night: Number($("night").value)
    } : {}),
    payment: $("payment").value,
    cash: $("payment").value === "Dinheiro" ? cents($("cash").value) : 0,
    missing: $("missing").value.trim(),
    returned: $("returned").value.trim(),
    clientNote: $("clientNote").value.trim(),
    note: $("note").value.trim()
  };
}
function saveVisit(later) {
  const stop = state.route.stops[state.stopIndex];
  if (!stop) return;
  Object.assign(stop, readVisit());
  stop.delivered = later ? 0 : Date.now();
  stop.status = later ? "later" : (stop.missing || stop.boxesLeft < Number(stop.loadedCaixa || 0) ? "partial" : "done");
  if (!later && !stop.stopped) stop.stopped = stop.delivered;
  state.pending = true; save();
  state.view = "route"; state.stopIndex = -1; sync(); render();
  toast(later ? "Visita deixada para depois." : "Visita salva.");
}
function recordArrival(stop) {
  if (!stop || stop.stopped) return;
  stop.stopped = Date.now();
  state.pending = true; save(); updateConnection();
  if (navigator.geolocation) {
    navigator.geolocation.getCurrentPosition(position => {
      state.route.location = {
        lat: position.coords.latitude, lon: position.coords.longitude, time: Date.now()
      };
      state.pending = true; save(); sync();
      toast("Chegada registrada com localização.");
    }, () => { sync(); toast("Chegada registrada."); }, { enableHighAccuracy: true, timeout: 8000, maximumAge: 30000 });
  } else {
    sync(); toast("Chegada registrada.");
  }
}
async function finishRoute() {
  if (!(await askConfirm("Finalizar saída?", "Depois de finalizar, esta saída não poderá mais ser alterada neste aparelho."))) return;
  state.route.state = "done";
  state.route.ended = Date.now();
  state.pending = true; save(); state.view = "start"; sync(); render();
  toast("Saída finalizada.");
}
async function sync(manual) {
  if (manual && state.draft && !state.pending) { toast("Carga salva no aparelho. Será enviada ao iniciar o roteiro."); return; }
  if (!state.token || !state.route) return;
  if (!navigator.onLine) { state.pending = true; save(); updateConnection(); if (manual) toast("Sem internet. Dados salvos neste aparelho."); return; }
  try {
    const response = await api("/api/rota", { method: "POST", body: JSON.stringify(state.route) });
    if (response.status !== 204) throw new Error("HTTP " + response.status);
    state.pending = false; state.lastSync = Date.now(); save(); updateConnection();
    if (manual) toast("Dados sincronizados.");
  } catch (error) {
    if (error instanceof AuthError) { clearSession("Sessão expirada. Entre novamente.", true); return; }
    state.pending = true; save(); updateConnection();
    if (manual) toast("Não foi possível sincronizar. Vou tentar de novo.");
  }
}
async function refresh(manual) {
  try {
    const response = await api("/api/motorista/context");
    if (!response.ok) throw new Error("HTTP " + response.status);
    const data = await response.json();
    state.device = data.device || state.device;
    state.clients = data.clients || [];
    state.products = data.products || [];
    state.templates = data.templates || [];
    if (!state.route || !state.pending) state.route = data.route || null;
    if (!state.view || state.view === "") state.view = state.route && state.route.state !== "done" ? "route" : "start";
    save(); showApp();
    if (state.pending) sync();
    if (manual) toast("Dados atualizados.");
  } catch (error) {
    if (error instanceof AuthError) { clearSession("Código inválido ou sessão expirada.", true); return; }
    if ((state.route || state.draft) && state.token) { showApp(); if (manual) toast("Offline. Mostrando os dados salvos."); }
    else showLogin("Não foi possível conectar. Confira a internet e o código.");
  }
}
function clearSession(message, keepData) {
  const route = keepData ? state.route : null;
  const pending = keepData ? state.pending : false;
  state = { token: "", device: "", route, draft: keepData ? state.draft : null, clients: [], products: [], templates: [], pending, lastSync: 0, view: "", stopIndex: -1 };
  save(); showLogin(message || "");
}
function downloadBackup() {
  const backup = {
    format: "saintdeni-pwa", version: 1, exportedAt: new Date().toISOString(),
    device: state.device, route: state.route, clients: state.clients, products: state.products, templates: state.templates
  };
  const blob = new Blob([JSON.stringify(backup, null, 2)], { type: "application/json" });
  const link = document.createElement("a");
  link.href = URL.createObjectURL(blob);
  link.download = "saintdeni-pwa-backup-" + new Date().toISOString().slice(0, 10) + ".json";
  document.body.appendChild(link); link.click(); link.remove();
  setTimeout(() => URL.revokeObjectURL(link.href), 1000);
  toast("Backup baixado.");
}
async function restoreBackup(event) {
  const file = event.target.files && event.target.files[0];
  event.target.value = "";
  if (!file) return;
  try {
    const data = JSON.parse(await file.text());
    if (data.format !== "saintdeni-pwa" || data.version !== 1) throw new Error("Formato de backup inválido.");
    if (data.route && (!data.route.name || !Array.isArray(data.route.stops))) throw new Error("Saída inválida no backup.");
    $("backup-dialog").close();
    if (!(await askConfirm("Restaurar backup?", "O backup substituirá a saída e o carregamento deste aparelho. Os clientes e produtos também serão atualizados."))) return;
    state.draft = null;
    state.route = data.route || null;
    state.clients = Array.isArray(data.clients) ? data.clients : state.clients;
    state.products = Array.isArray(data.products) ? data.products : state.products;
    state.templates = Array.isArray(data.templates) ? data.templates : state.templates;
    state.device = data.device || state.device;
    state.pending = !!state.route;
    state.view = state.route && state.route.state !== "done" ? "route" : "start";
    save(); showApp(); if (state.pending) sync(); render();
    toast("Backup restaurado.");
  } catch (error) {
    toast(error.message || "Não foi possível restaurar o backup.");
  }
}
async function askConfirm(title, message) {
  const dialog = $("confirm-dialog");
  $("confirm-title").textContent = title;
  $("confirm-message").textContent = message;
  dialog.returnValue = "";
  dialog.showModal();
  return new Promise(resolve => {
    dialog.addEventListener("close", () => resolve(dialog.returnValue === "confirm"), { once: true });
  });
}
async function ensureProducts() {
  if (state.products && state.products.length) return true;
  try {
    const response = await api("/api/produtos");
    if (!response.ok) throw new Error("HTTP " + response.status);
    state.products = await response.json();
    save(); return true;
  } catch (_) { return false; }
}
function itemAction() {
  return $("item-kind").value === "returned" ? "Adicionar devolução" : "Adicionar falta";
}
async function openCatalog() {
  $("catalog-title").textContent = $("item-kind").value === "returned" ? "Qual produto foi devolvido?" : "Qual produto faltou?";
  $("add-missing").textContent = itemAction();
  const dialog = $("catalog-dialog");
  await ensureProducts();
  drawCatalog("");
  $("catalog-search").value = "";
  $("catalog-qty").value = "1";
  $("missing-code").value = "";
  $("missing-name").value = "";
  $("missing-qty").value = "1";
  $("catalog-search").oninput = () => drawCatalog($("catalog-search").value);
  dialog.showModal();
  setTimeout(() => $("catalog-search").focus(), 40);
}
function visitProductCode() {
  return String($("visit-code").value || "").replace(/\D/g, "");
}
function normalizeProductText(value) {
  return String(value || "").normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLowerCase();
}
function hideVisitSuggestions() {
  const box = $("visit-suggestions");
  if (box) { box.hidden = true; box.innerHTML = ""; }
}
function drawVisitSuggestions() {
  const box = $("visit-suggestions");
  if (!box) return;
  const code = visitProductCode();
  const name = $("visit-name").value.trim();
  const query = code || name;
  if (!query) { box.hidden = true; box.innerHTML = ""; return; }
  const products = state.products || [];
  if (!products.length) {
    box.hidden = false;
    box.innerHTML = '<div class="suggestion-empty">Catálogo do servidor não carregado. Toque em “Escolher no catálogo” para tentar novamente.</div>';
    return;
  }
  const qCode = code.replace(/\D/g, "");
  const qName = normalizeProductText(name);
  const matches = products.filter(product => {
    if (qCode) return String(product.code).includes(qCode);
    return normalizeProductText(product.name).includes(qName);
  }).slice(0, 8);
  box.hidden = false;
  box.innerHTML = matches.length ? matches.map(product => `<button type="button" class="suggestion" data-suggest-code="${product.code}"><strong>${esc(product.name)}</strong><small>${esc(product.unit)} · código ${product.code}</small></button>`).join("") : '<div class="suggestion-empty">Nenhum produto encontrado.</div>';
  document.querySelectorAll("[data-suggest-code]").forEach(button => button.onclick = () => {
    const product = products.find(item => String(item.code) === button.dataset.suggestCode);
    if (!product) return;
    $("visit-code").value = product.code;
    $("visit-name").value = product.name;
    hideVisitSuggestions();
    const quantity = $("visit-qty");
    setTimeout(() => {
      quantity.focus();
      quantity.select();
      quantity.scrollIntoView({ block: "center", behavior: "smooth" });
    }, 80);
    toast("Produto selecionado. Informe a quantidade.");
  });
}
function syncVisitProduct() {
  const code = visitProductCode();
  const product = code ? (state.products || []).find(item => String(item.code) === code) : null;
  if (product && !$("visit-name").value.trim()) $("visit-name").value = product.name;
  drawVisitSuggestions();
}

function addVisitItem(prefix) {
  const code = prefix === "visit" ? visitProductCode() : missingProductCode();
  const product = code ? (state.products || []).find(item => String(item.code) === code) : null;
  const name = $(prefix + "-name").value.trim() || (product ? product.name : "");
  const quantity = $(prefix + "-qty").value;
  if (!recordProduct(code, name, product ? product.unit : "UN", quantity)) return;
  if (prefix === "missing") {
    $("catalog-dialog").close();
  } else {
    $("visit-code").value = ""; $("visit-name").value = ""; $("visit-qty").value = "1";
    hideVisitSuggestions();
  }
}
function recordProduct(code, name, unit, amount) {
  const quantity = Number(String(amount).replace(",", "."));
  if (!name) { toast("Informe o nome ou o código do produto."); return false; }
  if (!Number.isFinite(quantity) || quantity <= 0) { toast("Informe uma quantidade maior que zero."); return false; }
  const suffix = code ? " [#" + code + "]" : "";
  const line = String(quantity).replace(".", ",") + " " + unit + " × " + name + suffix;
  const field = $($("item-kind").value);
  const lines = field.value ? field.value.split("\n") : [];
  const at = suffix ? lines.findIndex(item => item.endsWith(suffix)) : -1;
  if (at >= 0) lines[at] = line; else lines.push(line);
  field.value = lines.join("\n");
  toast(field.id === "returned" ? "Devolução registrada." : "Falta registrada.");
  return true;
}
function missingProductCode() {
  return String($("missing-code").value || "").replace(/\D/g, "");
}
function syncManualProduct() {
  const code = missingProductCode();
  const product = code ? (state.products || []).find(item => String(item.code) === code) : null;
  $("catalog-unit").textContent = product ? product.unit : "unidade";
  if (product && !$("missing-name").value.trim()) $("missing-name").value = product.name;
}
function drawCatalog(query) {
  const needle = query.trim().toLowerCase();
  const items = (state.products || []).filter(p => !needle || (p.name + " " + p.code).toLowerCase().includes(needle)).slice(0, 80);
  $("catalog-list").innerHTML = items.map(p => `<button type="button" class="catalog-item" data-product="${p.code}">${esc(p.name)}<small>${esc(p.unit)} · código ${p.code}</small></button>`).join("") || '<div class="empty">Nenhum produto encontrado.</div>';
  document.querySelectorAll("[data-product]").forEach(button => button.onclick = () => {
    const product = state.products.find(p => String(p.code) === button.dataset.product);
    if (!product) return;
    if (recordProduct(product.code, product.name, product.unit, $("catalog-qty").value)) {
      $("catalog-dialog").close();
    }
  });
}
function bind() {
  $("login-form").onsubmit = async event => {
    event.preventDefault();
    const code = $("code").value.replace(/\D/g, "");
    if (code.length !== 6) { $("login-error").textContent = "Digite os 6 dígitos."; return; }
    state.token = code; $("login-error").textContent = "Conectando...";
    try {
      const response = await api("/api/motorista/context");
      if (!response.ok) throw new AuthError();
      const data = await response.json();
      const localRoute = state.route, localPending = state.pending;
      state.device = data.device; state.clients = data.clients || []; state.products = data.products || [];
      state.templates = data.templates || [];
      state.route = localPending && localRoute ? localRoute : (data.route || null);
      state.pending = localPending && localRoute;
      state.view = state.route && state.route.state !== "done" ? "route" : "start";
      save(); showApp(); if (state.pending) sync();
    } catch (error) {
      state.token = ""; save();
      $("login-error").textContent = error instanceof AuthError ? "Código inválido." : "Não foi possível conectar.";
    }
  };
  $("nav-close").onclick = () => $("nav-dialog").close();
  $("client-save").onclick = saveClient;
  $("client-cancel").onclick = () => $("client-dialog").close();
  $("client-delete").onclick = deleteClient;
  $("client-location").onclick = useClientLocation;
  bindBack();
  $("home").onclick = goHome;
  $("new-route").onclick = openNewRoute;
  $("history").onclick = openHistory;
  $("template-save").onclick = saveTemplate;
  $("template-cancel").onclick = () => $("template-dialog").close();
  $("backup").onclick = () => { $("backup-dialog").showModal(); };
  $("backup-close").onclick = () => $("backup-dialog").close();
  $("backup-download").onclick = downloadBackup;
  $("backup-file").onchange = restoreBackup;
  $("sync").onclick = () => sync(true);
  $("logout").onclick = async () => {
    if (state.pending) { toast("Sincronize os dados pendentes antes de sair."); return; }
    if (!(await askConfirm("Sair do app?", state.draft ? "O carregamento não iniciado será descartado. Você precisará do código para entrar novamente." : "Você precisará do código do aparelho para entrar novamente."))) return;
    if (state.pending) { toast("Sincronize os dados pendentes antes de sair."); return; }
    clearSession("");
    closeApp();
  };
  $("catalog-close").onclick = () => $("catalog-dialog").close();
  $("add-missing").onclick = () => addVisitItem("missing");
  $("missing-code").oninput = syncManualProduct;
  window.addEventListener("online", () => { updateConnection(); if (state.pending) sync(); });
  window.addEventListener("offline", updateConnection);
  window.addEventListener("beforeinstallprompt", event => { event.preventDefault(); installPrompt = event; $("install").hidden = false; });
  $("install").onclick = async () => { if (!installPrompt) return; installPrompt.prompt(); await installPrompt.userChoice; installPrompt = null; $("install").hidden = true; };
  setInterval(() => {
    if (!navigator.onLine) return;
    if (state.pending) sync();
    else if (state.token && state.route && state.route.state !== "done") sync();
  }, 60000);
  document.addEventListener("visibilitychange", () => {
    if (document.visibilityState === "visible" && navigator.onLine && state.token && state.route && state.route.state !== "done") sync();
  });
}

if ("serviceWorker" in navigator) {
  let refreshing = false;
  navigator.serviceWorker.addEventListener("controllerchange", () => {
    if (!refreshing) { refreshing = true; location.reload(); }
  });
  navigator.serviceWorker.register("sw.js?v=__PWA_VERSION__", { scope: "./", updateViaCache: "none" })
    .then(registration => registration.update()).catch(() => {});
}
bind();
if (state.token) { refresh(false); } else { showLogin(""); }
