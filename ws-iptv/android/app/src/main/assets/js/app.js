// WS IPTV v1 — player IPTV (padrão Xtream Codes) para Android TV
'use strict';

const $ = (id) => document.getElementById(id);
const state = {
  server: '', user: '', pass: '',
  categories: [], channels: [], visible: [],
  activeCategory: 'all', favorites: new Set(),
  currentIndex: -1, hls: null, hudTimer: null,
};

function normalizeServer(raw) {
  let s = (raw || '').trim().replace(/\/+$/, '');
  if (s && !/^https?:\/\//i.test(s)) s = 'http://' + s;
  return s;
}
function apiUrl(action) {
  const base = `${state.server}/player_api.php?username=${encodeURIComponent(state.user)}&password=${encodeURIComponent(state.pass)}`;
  return action ? `${base}&action=${action}` : base;
}
async function api(action) {
  const res = await fetch(apiUrl(action));
  if (!res.ok) throw new Error('HTTP ' + res.status);
  return res.json();
}
function streamUrl(channel) {
  return `${state.server}/live/${encodeURIComponent(state.user)}/${encodeURIComponent(state.pass)}/${channel.stream_id}.m3u8`;
}
function favKey() { return `lunatv-favs-${state.server}-${state.user}`; }
function loadFavs() {
  try { state.favorites = new Set(JSON.parse(localStorage.getItem(favKey()) || '[]')); }
  catch { state.favorites = new Set(); }
}
function saveFavs() { localStorage.setItem(favKey(), JSON.stringify([...state.favorites])); }
function loading(on) { $('globalLoading').classList.toggle('hidden', !on); }

// ---------- Login ----------
async function login(server, user, pass) {
  state.server = normalizeServer(server); state.user = user.trim(); state.pass = pass;
  const data = await api();
  if (!data || !data.user_info || Number(data.user_info.auth) !== 1) {
    throw new Error('Usuário ou senha inválidos.');
  }
  localStorage.setItem('lunatv-login', JSON.stringify({ server: state.server, user: state.user, pass: state.pass }));
  const exp = data.user_info.exp_date
    ? ' • vence em ' + new Date(Number(data.user_info.exp_date) * 1000).toLocaleDateString('pt-BR') : '';
  $('accountInfo').textContent = state.user + exp;
  loadFavs();
  await loadCatalog();
  $('loginScreen').classList.add('hidden');
  $('appScreen').classList.remove('hidden');
  const first = document.querySelector('.cat-item');
  if (first) first.focus();
}

$('loginForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  $('loginError').classList.add('hidden');
  loading(true);
  try {
    await login($('serverInput').value, $('userInput').value, $('passInput').value);
  } catch (err) {
    const el = $('loginError');
    el.textContent = 'Não consegui entrar: ' + err.message + ' Confira servidor, usuário e senha.';
    el.classList.remove('hidden');
  } finally { loading(false); }
});

function openExitModal() {
  $('exitModal').classList.remove('hidden');
  $('exitCancelBtn').focus();
}
function closeExitModal() {
  $('exitModal').classList.add('hidden');
  $('logoutBtn').focus();
}
$('logoutBtn').addEventListener('click', openExitModal);
$('exitCancelBtn').addEventListener('click', closeExitModal);
$('exitConfirmBtn').addEventListener('click', () => {
  $('exitModal').classList.add('hidden');
  localStorage.removeItem('lunatv-login');
  stopPlayer();
  $('appScreen').classList.add('hidden');
  $('loginScreen').classList.remove('hidden');
  $('serverInput').focus();
});

// ---------- Catálogo ----------
async function loadCatalog() {
  const [cats, streams] = await Promise.all([api('get_live_categories'), api('get_live_streams')]);
  state.categories = Array.isArray(cats) ? cats : [];
  state.channels = (Array.isArray(streams) ? streams : []).map((c) => ({
    stream_id: c.stream_id, name: c.name || 'Sem nome',
    category_id: String(c.category_id), icon: c.stream_icon || '',
  }));
  renderCategories();
  selectCategory('all');
}

function countFor(catId) {
  if (catId === 'all') return state.channels.length;
  if (catId === 'favs') return state.channels.filter((c) => state.favorites.has(String(c.stream_id))).length;
  return state.channels.filter((c) => c.category_id === String(catId)).length;
}

function renderCategories() {
  const nav = $('categoryList');
  const items = [
    { id: 'all', name: '📺 Todos os canais' },
    { id: 'favs', name: '⭐ Favoritos' },
    ...state.categories.map((c) => ({ id: String(c.category_id), name: c.category_name })),
  ];
  nav.innerHTML = items.map((c) =>
    `<button class="cat-item" data-cat="${c.id}">${escapeHtml(c.name)}<span class="count">${countFor(c.id)}</span></button>`
  ).join('');
  nav.querySelectorAll('.cat-item').forEach((btn) => {
    btn.addEventListener('click', () => selectCategory(btn.dataset.cat));
    btn.addEventListener('focus', () => selectCategory(btn.dataset.cat, true));
  });
}

function selectCategory(catId, keepFocus) {
  state.activeCategory = catId;
  document.querySelectorAll('.cat-item').forEach((b) =>
    b.classList.toggle('active', b.dataset.cat === String(catId)));
  const cat = state.categories.find((c) => String(c.category_id) === String(catId));
  $('categoryTitle').textContent =
    catId === 'all' ? 'Todos os canais' : catId === 'favs' ? '⭐ Favoritos' : (cat ? cat.category_name : 'Canais');
  applyFilter();
  if (!keepFocus) { /* clique já foca */ }
}

function applyFilter() {
  const q = $('searchInput').value.trim().toLowerCase();
  state.visible = state.channels.filter((c) => {
    const inCat = state.activeCategory === 'all' ? true
      : state.activeCategory === 'favs' ? state.favorites.has(String(c.stream_id))
      : c.category_id === String(state.activeCategory);
    return inCat && (!q || c.name.toLowerCase().includes(q));
  });
  renderChannels();
}

function renderChannels() {
  const grid = $('channelGrid');
  $('channelCount').textContent = state.visible.length + ' canais';
  $('emptyMsg').classList.toggle('hidden', state.visible.length > 0);
  grid.innerHTML = state.visible.map((c, i) => `
    <button class="channel-card" data-index="${i}">
      ${state.favorites.has(String(c.stream_id)) ? '<span class="fav">★</span>' : ''}
      ${c.icon ? `<img src="${escapeHtml(c.icon)}" alt="" loading="lazy" onerror="this.outerHTML='<span class=no-logo>📺</span>'">` : '<span class="no-logo">📺</span>'}
      <span class="name">${escapeHtml(c.name)}</span>
    </button>`).join('');
  grid.querySelectorAll('.channel-card').forEach((card) => {
    card.addEventListener('click', () => playChannel(Number(card.dataset.index)));
  });
}

$('searchInput').addEventListener('input', applyFilter);

function escapeHtml(s) {
  return String(s).replace(/[&<>"']/g, (m) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[m]));
}

// ---------- Player ----------
function playChannel(index) {
  if (index < 0 || index >= state.visible.length) return;
  state.currentIndex = index;
  const channel = state.visible[index];
  $('appScreen').classList.add('hidden');
  $('playerScreen').classList.remove('hidden');
  $('playerError').classList.add('hidden');
  $('playerLoading').classList.remove('hidden');
  $('nowPlayingName').textContent = channel.name;
  const cat = state.categories.find((c) => String(c.category_id) === channel.category_id);
  $('nowPlayingCategory').textContent = cat ? cat.category_name : '';
  showHud();

  const video = $('video');
  const url = streamUrl(channel);
  stopHls();
  if (window.Hls && Hls.isSupported()) {
    state.hls = new Hls({ maxBufferLength: 30 });
    state.hls.loadSource(url);
    state.hls.attachMedia(video);
    state.hls.on(Hls.Events.MANIFEST_PARSED, () => video.play().catch(() => {}));
    state.hls.on(Hls.Events.ERROR, (ev, data) => {
      if (data && data.fatal) playerError('Não consegui abrir este canal. Ele pode estar fora do ar ou o servidor bloqueou o acesso.');
    });
  } else {
    video.src = url;
    video.play().catch(() => {});
  }
  video.onplaying = () => $('playerLoading').classList.add('hidden');
  video.onerror = () => playerError('Erro ao reproduzir este canal.');
}

function playerError(msg) {
  $('playerLoading').classList.add('hidden');
  const el = $('playerError');
  el.textContent = msg + ' Aperte Voltar e tente outro canal.';
  el.classList.remove('hidden');
  showHud(true);
}
function stopHls() { if (state.hls) { state.hls.destroy(); state.hls = null; } }
function stopPlayer() {
  stopHls();
  const video = $('video');
  video.pause(); video.removeAttribute('src'); video.load();
}
function exitPlayer() {
  stopPlayer();
  $('playerScreen').classList.add('hidden');
  $('appScreen').classList.remove('hidden');
  const card = document.querySelector(`.channel-card[data-index="${state.currentIndex}"]`)
    || document.querySelector('.channel-card');
  if (card) card.focus();
}
function showHud(keep) {
  const hud = $('playerHud');
  hud.classList.remove('faded');
  clearTimeout(state.hudTimer);
  if (!keep) state.hudTimer = setTimeout(() => hud.classList.add('faded'), 3500);
}

// ---------- Controle remoto / teclado ----------
document.addEventListener('focusin', (e) => {
  if (e.target && e.target.scrollIntoView) {
    e.target.scrollIntoView({ block: 'nearest', inline: 'nearest' });
  }
});
document.addEventListener('keydown', (e) => {
  const inPlayer = !$('playerScreen').classList.contains('hidden');
  if (inPlayer) {
    if (['Escape', 'Backspace', 'BrowserBack'].includes(e.key)) { e.preventDefault(); exitPlayer(); }
    else if (e.key === 'ArrowUp' || e.key === 'PageUp') { e.preventDefault(); playChannel(state.currentIndex - 1); }
    else if (e.key === 'ArrowDown' || e.key === 'PageDown') { e.preventDefault(); playChannel(state.currentIndex + 1); }
    else if (e.key === 'MediaPlayPause' || e.key === ' ') {
      e.preventDefault();
      const v = $('video'); v.paused ? v.play().catch(() => {}) : v.pause(); showHud();
    }
    else if (e.key === 'MediaStop') { e.preventDefault(); exitPlayer(); }
    else showHud();
    return;
  }
  const active = document.activeElement;
  if (['Escape', 'Backspace', 'BrowserBack'].includes(e.key)) {
    if (!$('exitModal').classList.contains('hidden')) { closeExitModal(); }
    else if (active && active.id === 'searchInput') { active.value = ''; applyFilter(); document.querySelector('.cat-item.active')?.focus(); }
    else if (active && active.classList.contains('channel-card')) { document.querySelector('.cat-item.active')?.focus(); }
    else if (active && active.classList.contains('cat-item')) { openExitModal(); }
    else return;
    e.preventDefault(); return;
  }
  if (e.key === 'Enter' && active && active.classList.contains('cat-item')) {
    e.preventDefault();
    const c = document.querySelector('.channel-card'); if (c) c.focus();
    return;
  }
  const isCard = active && active.classList.contains('channel-card');
  const isCat = active && active.classList.contains('cat-item');

  // Botões coloridos do controle
  if (['ColorF0Red', 'F1'].includes(e.key) && isCard) { e.key = 'f'; }
  else if (['ColorF1Green', 'F2'].includes(e.key)) { e.preventDefault(); $('searchInput').focus(); return; }
  else if (['ColorF2Yellow', 'F3'].includes(e.key)) { e.preventDefault(); selectCategory('favs'); document.querySelector('.channel-card')?.focus(); return; }
  else if (['ColorF3Blue', 'F4'].includes(e.key)) { e.preventDefault(); selectCategory('all'); document.querySelector('.channel-card')?.focus(); return; }
  if ((e.key === 'f' || e.key === 'F') && isCard) {
    const c = state.visible[Number(active.dataset.index)];
    const id = String(c.stream_id);
    state.favorites.has(id) ? state.favorites.delete(id) : state.favorites.add(id);
    saveFavs(); renderCategories(); applyFilter();
    const card = document.querySelector(`.channel-card[data-index="${active.dataset.index}"]`);
    if (card) card.focus();
    return;
  }
  if (!$('exitModal').classList.contains('hidden')) {
    if (e.key === 'ArrowLeft') $('exitCancelBtn').focus();
    else if (e.key === 'ArrowRight') $('exitConfirmBtn').focus();
    if (['ArrowUp','ArrowDown','ArrowLeft','ArrowRight'].includes(e.key)) e.preventDefault();
    return;
  }
  if (!['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight'].includes(e.key)) return;
  if (active && (active.tagName === 'INPUT') && ['ArrowLeft', 'ArrowRight'].includes(e.key)) return;
  e.preventDefault();

  if (isCat) {
    const items = [...document.querySelectorAll('.cat-item')];
    const i = items.indexOf(active);
    if (e.key === 'ArrowDown' && items[i + 1]) items[i + 1].focus();
    else if (e.key === 'ArrowUp' && items[i - 1]) items[i - 1].focus();
    else if (e.key === 'ArrowRight') { const c = document.querySelector('.channel-card'); if (c) c.focus(); }
    return;
  }
  if (isCard) {
    const cards = [...document.querySelectorAll('.channel-card')];
    const i = cards.indexOf(active);
    const cols = Math.max(1, Math.round($('channelGrid').offsetWidth / (cards[0].offsetWidth + 14)));
    if (e.key === 'ArrowRight' && cards[i + 1]) cards[i + 1].focus();
    else if (e.key === 'ArrowLeft') {
      if (i % cols === 0) { const c = document.querySelector('.cat-item.active'); if (c) c.focus(); }
      else if (cards[i - 1]) cards[i - 1].focus();
    }
    else if (e.key === 'ArrowDown' && cards[i + cols]) cards[i + cols].focus();
    else if (e.key === 'ArrowUp') {
      if (cards[i - cols]) cards[i - cols].focus();
      else $('searchInput').focus();
    }
  }
});

// ---------- Início ----------
(function init() {
  try {
    const saved = JSON.parse(localStorage.getItem('lunatv-login') || 'null');
    if (saved) {
      $('serverInput').value = saved.server;
      $('userInput').value = saved.user;
      $('passInput').value = saved.pass;
      loading(true);
      login(saved.server, saved.user, saved.pass)
        .catch(() => { $('loginError').textContent = 'Sessão expirada, entre de novo.'; $('loginError').classList.remove('hidden'); })
        .finally(() => loading(false));
      return;
    }
  } catch { /* sem login salvo */ }
  ($('serverInput').value ? $('userInput') : $('serverInput')).focus();
})();
