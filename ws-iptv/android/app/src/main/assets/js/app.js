// WS IPTV v2 — Ao vivo, Filmes e Séries (padrão Xtream Codes) para Android TV
'use strict';

const $ = (id) => document.getElementById(id);
const SERVIDOR = 'http://astralmais.com'; // fica no backend, fora da tela
const state = {
  server: SERVIDOR, user: '', pass: '',
  tab: 'live',
  data: {
    live:   { cats: [], items: [], loaded: false },
    movies: { cats: [], items: [], loaded: false },
    series: { cats: [], items: [], loaded: false },
  },
  activeCategory: 'all', visible: [], favorites: new Set(),
  currentIndex: -1, playingKind: 'live', hls: null, hudTimer: null, detailItem: null,
};
const TAB_LABEL = { live: '📺 Ao vivo', movies: '🎬 Filmes', series: '🍿 Séries' };
const CAT_ACTION = { live: 'get_live_categories', movies: 'get_vod_categories', series: 'get_series_categories' };
const LIST_ACTION = { live: 'get_live_streams', movies: 'get_vod_streams', series: 'get_series' };

function apiUrl(action, extra) {
  let u = `${state.server}/player_api.php?username=${encodeURIComponent(state.user)}&password=${encodeURIComponent(state.pass)}`;
  if (action) u += `&action=${action}`;
  if (extra) u += extra;
  return u;
}
async function api(action, extra) {
  const res = await fetch(apiUrl(action, extra));
  if (!res.ok) throw new Error('HTTP ' + res.status);
  return res.json();
}
function favKey() { return `lunatv-favs-${state.user}`; }
function loadFavs() {
  try { state.favorites = new Set(JSON.parse(localStorage.getItem(favKey()) || '[]')); }
  catch { state.favorites = new Set(); }
}
function saveFavs() { localStorage.setItem(favKey(), JSON.stringify([...state.favorites])); }
function loading(on) { $('globalLoading').classList.toggle('hidden', !on); }
function escapeHtml(s) {
  return String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

// ---------- Login ----------
async function login(user, pass) {
  state.user = user.trim(); state.pass = pass;
  const data = await api();
  if (!data || !data.user_info || Number(data.user_info.auth) !== 1) {
    throw new Error('Usuário ou senha inválidos.');
  }
  localStorage.setItem('lunatv-login', JSON.stringify({ user: state.user, pass: state.pass }));
  const exp = data.user_info.exp_date
    ? ' • vence em ' + new Date(Number(data.user_info.exp_date) * 1000).toLocaleDateString('pt-BR') : '';
  $('accountInfo').textContent = state.user + exp;
  loadFavs();
  await loadTab('live');
  $('loginScreen').classList.add('hidden');
  $('appScreen').classList.remove('hidden');
  document.querySelector('.cat-item')?.focus();
}
$('loginForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  $('loginError').classList.add('hidden');
  loading(true);
  try { await login($('userInput').value, $('passInput').value); }
  catch (err) {
    const el = $('loginError');
    el.textContent = 'Não consegui entrar: ' + err.message + ' Confira usuário e senha.';
    el.classList.remove('hidden');
  } finally { loading(false); }
});

// ---------- Sair ----------
function openExitModal() { $('exitModal').classList.remove('hidden'); $('exitCancelBtn').focus(); }
function closeExitModal() { $('exitModal').classList.add('hidden'); $('logoutBtn').focus(); }
$('logoutBtn').addEventListener('click', openExitModal);
$('exitCancelBtn').addEventListener('click', closeExitModal);
$('exitConfirmBtn').addEventListener('click', () => {
  $('exitModal').classList.add('hidden');
  localStorage.removeItem('lunatv-login');
  stopPlayer();
  $('appScreen').classList.add('hidden');
  $('loginScreen').classList.remove('hidden');
  $('userInput').focus();
});

// ---------- Abas e catálogo ----------
async function loadTab(tab) {
  const d = state.data[tab];
  if (d.loaded) return;
  const [cats, list] = await Promise.all([api(CAT_ACTION[tab]), api(LIST_ACTION[tab])]);
  d.cats = Array.isArray(cats) ? cats : [];
  d.items = (Array.isArray(list) ? list : []).map((it) => normalizeItem(tab, it));
  d.loaded = true;
}
function normalizeItem(tab, it) {
  if (tab === 'series') {
    return { id: String(it.series_id), name: it.name || 'Sem nome', category_id: String(it.category_id),
      icon: it.cover || '', rating: it.rating || '', plot: it.plot || '', year: it.releaseDate || '' };
  }
  return { id: String(it.stream_id), name: it.name || 'Sem nome', category_id: String(it.category_id),
    icon: it.stream_icon || '', rating: it.rating || '', ext: it.container_extension || 'mp4', year: '' };
}
async function switchTab(tab) {
  state.tab = tab;
  document.querySelectorAll('.tab').forEach((t) => t.classList.toggle('active', t.dataset.tab === tab));
  $('sectionTitle').textContent = TAB_LABEL[tab];
  if (!state.data[tab].loaded) {
    loading(true);
    try { await loadTab(tab); }
    catch { $('emptyMsg').textContent = 'Não consegui carregar esta aba. Tenta de novo.'; $('emptyMsg').classList.remove('hidden'); }
    finally { loading(false); }
  }
  renderCategories();
  selectCategory('all');
}
document.querySelectorAll('.tab').forEach((t) =>
  t.addEventListener('click', () => switchTab(t.dataset.tab)));

function countFor(catId) {
  const items = state.data[state.tab].items;
  if (catId === 'all') return items.length;
  if (catId === 'favs') return items.filter((i) => state.favorites.has(state.tab + ':' + i.id)).length;
  return items.filter((i) => i.category_id === String(catId)).length;
}
function renderCategories() {
  const nav = $('categoryList');
  const allLabel = state.tab === 'live' ? '📺 Todos os canais' : state.tab === 'movies' ? '🎬 Todos os filmes' : '🍿 Todas as séries';
  const items = [
    { id: 'all', name: allLabel },
    { id: 'favs', name: '⭐ Favoritos' },
    ...state.data[state.tab].cats.map((c) => ({ id: String(c.category_id), name: c.category_name })),
  ];
  nav.innerHTML = items.map((c) =>
    `<button class="cat-item" data-cat="${c.id}"><span>${escapeHtml(c.name)}</span><span class="count">${countFor(c.id)}</span></button>`
  ).join('');
  nav.querySelectorAll('.cat-item').forEach((btn) => {
    btn.addEventListener('click', () => selectCategory(btn.dataset.cat));
    btn.addEventListener('focus', () => selectCategory(btn.dataset.cat, true));
  });
}
function selectCategory(catId, keepFocus) {
  state.activeCategory = catId;
  document.querySelectorAll('.cat-item').forEach((b) => b.classList.toggle('active', b.dataset.cat === catId));
  const cat = state.data[state.tab].cats.find((c) => String(c.category_id) === catId);
  $('sectionTitle').textContent = catId === 'all' ? TAB_LABEL[state.tab]
    : catId === 'favs' ? '⭐ Favoritos' : (cat ? cat.category_name : TAB_LABEL[state.tab]);
  applyFilter();
  if (!keepFocus) document.querySelector('.card')?.focus();
}
function applyFilter() {
  const q = $('searchInput').value.trim().toLowerCase();
  let items = state.data[state.tab].items;
  if (state.activeCategory === 'favs') items = items.filter((i) => state.favorites.has(state.tab + ':' + i.id));
  else if (state.activeCategory !== 'all') items = items.filter((i) => i.category_id === state.activeCategory);
  if (q) items = items.filter((i) => i.name.toLowerCase().includes(q));
  state.visible = items.slice(0, 400);
  renderGrid();
}
$('searchInput').addEventListener('input', applyFilter);

function renderGrid() {
  const grid = $('grid');
  grid.classList.toggle('posters', state.tab !== 'live');
  $('emptyMsg').classList.toggle('hidden', state.visible.length > 0);
  if (state.visible.length) $('emptyMsg').textContent = 'Nada por aqui ainda.';
  const fallbackIcon = state.tab === 'live' ? '📺' : state.tab === 'movies' ? '🎬' : '🍿';
  grid.innerHTML = state.visible.map((item, idx) => {
    const fav = state.favorites.has(state.tab + ':' + item.id) ? '<span class="fav">⭐</span>' : '';
    const img = item.icon
      ? `<img src="${escapeHtml(item.icon)}" alt="" loading="lazy" onerror="this.outerHTML='<div class=fallback>${fallbackIcon}</div>'">`
      : `<div class="fallback">${fallbackIcon}</div>`;
    const meta = state.tab !== 'live' && item.rating ? `<span class="meta">⭐ ${escapeHtml(item.rating)}</span>` : '';
    return `<button class="card" data-index="${idx}">${fav}${img}<span class="name">${escapeHtml(item.name)}</span>${meta}</button>`;
  }).join('');
  grid.querySelectorAll('.card').forEach((card) =>
    card.addEventListener('click', () => openItem(Number(card.dataset.index))));
}
function openItem(index) {
  const item = state.visible[index];
  if (!item) return;
  if (state.tab === 'live') playLive(index);
  else openDetail(item);
}

// ---------- Detalhe filme/série ----------
async function openDetail(item) {
  state.detailItem = item;
  $('detailTitle').textContent = item.name;
  $('detailPoster').src = item.icon || '';
  $('detailMeta').textContent = item.rating ? `⭐ ${item.rating}` : '';
  $('detailPlot').textContent = item.plot || '';
  $('episodeList').innerHTML = '';
  $('detailPlayBtn').classList.toggle('hidden', state.tab === 'series');
  $('detailModal').classList.remove('hidden');
  if (state.tab === 'movies') {
    $('detailPlayBtn').focus();
    try {
      const info = await api('get_vod_info', `&vod_id=${item.id}`);
      const m = info && info.info;
      if (m) {
        if (m.plot) $('detailPlot').textContent = m.plot;
        const bits = [m.releasedate, m.duration, m.genre, m.rating ? '⭐ ' + m.rating : ''].filter(Boolean);
        if (bits.length) $('detailMeta').textContent = bits.join(' • ');
        if (m.movie_image) $('detailPoster').src = m.movie_image;
      }
    } catch { /* detalhe básico já está na tela */ }
  } else {
    loading(true);
    try {
      const info = await api('get_series_info', `&series_id=${item.id}`);
      const eps = (info && info.episodes) || {};
      const seasons = Object.keys(eps).sort((a, b) => Number(a) - Number(b));
      $('episodeList').innerHTML = seasons.map((s) =>
        `<p style="font-weight:900;margin-top:8px">Temporada ${escapeHtml(s)}</p>` +
        (eps[s] || []).map((ep) =>
          `<button class="episode focusable" data-ep="${ep.id}" data-ext="${escapeHtml(ep.container_extension || 'mp4')}" data-title="${escapeHtml(item.name + ' • T' + s + 'E' + ep.episode_num)}"><span>E${ep.episode_num} — ${escapeHtml(ep.title || 'Episódio ' + ep.episode_num)}</span><span>▶</span></button>`
        ).join('')
      ).join('') || '<p>Nenhum episódio encontrado.</p>';
      $('episodeList').querySelectorAll('.episode').forEach((b) =>
        b.addEventListener('click', () => {
          $('detailModal').classList.add('hidden');
          playUrl(`${state.server}/series/${encodeURIComponent(state.user)}/${encodeURIComponent(state.pass)}/${b.dataset.ep}.${b.dataset.ext}`,
            b.dataset.title, 'Série');
        }));
      document.querySelector('.episode')?.focus();
    } catch {
      $('episodeList').innerHTML = '<p>Não consegui carregar os episódios.</p>';
      $('detailCloseBtn').focus();
    } finally { loading(false); }
  }
}
function closeDetail() {
  $('detailModal').classList.add('hidden');
  document.querySelector('.card')?.focus();
}
$('detailCloseBtn').addEventListener('click', closeDetail);
$('detailPlayBtn').addEventListener('click', () => {
  const item = state.detailItem;
  if (!item) return;
  $('detailModal').classList.add('hidden');
  playUrl(`${state.server}/movie/${encodeURIComponent(state.user)}/${encodeURIComponent(state.pass)}/${item.id}.${item.ext || 'mp4'}`,
    item.name, 'Filme');
});

// ---------- Player ----------
function liveUrl(item) {
  return `${state.server}/live/${encodeURIComponent(state.user)}/${encodeURIComponent(state.pass)}/${item.id}.m3u8`;
}
function playLive(index) {
  const items = state.visible;
  if (!items.length) return;
  state.currentIndex = ((index % items.length) + items.length) % items.length;
  state.playingKind = 'live';
  const item = items[state.currentIndex];
  const cat = state.data.live.cats.find((c) => String(c.category_id) === item.category_id);
  playUrl(liveUrl(item), item.name, cat ? cat.category_name : 'Ao vivo');
}
function playUrl(url, title, sub) {
  state.playingKind = state.tab;
  $('playerScreen').classList.remove('hidden');
  $('playerError').classList.add('hidden');
  $('hudTitle').textContent = title;
  $('hudSub').textContent = sub || '';
  $('loadingText').textContent = 'Preparando ' + (state.playingKind === 'live' ? 'seu canal...' : 'sua sessão...');
  $('playerLoading').classList.remove('hidden');
  showHud();
  const video = $('video');
  stopHls();
  video.removeAttribute('src');
  const isHls = url.includes('.m3u8');
  if (isHls && window.Hls && Hls.isSupported()) {
    state.hls = new Hls({ maxBufferLength: 30 });
    state.hls.loadSource(url);
    state.hls.attachMedia(video);
    state.hls.on(Hls.Events.MANIFEST_PARSED, () => video.play().catch(() => {}));
    state.hls.on(Hls.Events.ERROR, (_e, data) => { if (data.fatal) playerError('Esse canal não respondeu agora. Tenta outro ou volta daqui a pouco.'); });
  } else {
    video.src = url;
    video.play().catch(() => {});
  }
  video.onplaying = () => { $('playerLoading').classList.add('hidden'); showHud(); };
  video.onwaiting = () => $('playerLoading').classList.remove('hidden');
  video.onerror = () => { if (!$('playerScreen').classList.contains('hidden')) playerError('Não consegui tocar isso agora. Tenta de novo ou escolhe outro.'); };
}
function playerError(msg) {
  $('playerLoading').classList.add('hidden');
  const el = $('playerError');
  el.textContent = '⚠️ ' + msg;
  el.classList.remove('hidden');
}
function stopHls() { if (state.hls) { state.hls.destroy(); state.hls = null; } }
function stopPlayer() {
  const video = $('video');
  stopHls();
  video.pause();
  video.removeAttribute('src');
  video.load();
  $('playerScreen').classList.add('hidden');
}
function exitPlayer() {
  stopPlayer();
  const cards = document.querySelectorAll('.card');
  (cards[state.currentIndex] || cards[0])?.focus();
}
function showHud() {
  const hud = $('playerHud');
  hud.classList.remove('faded');
  clearTimeout(state.hudTimer);
  state.hudTimer = setTimeout(() => hud.classList.add('faded'), 3500);
}

// ---------- Controle remoto ----------
document.addEventListener('focusin', (e) => {
  if (e.target && e.target.scrollIntoView) e.target.scrollIntoView({ block: 'nearest', inline: 'nearest' });
});
function gridColumns() {
  const cards = document.querySelectorAll('.card');
  if (cards.length < 2) return 1;
  const top = cards[0].offsetTop;
  let n = 0;
  for (const c of cards) { if (c.offsetTop === top) n++; else break; }
  return Math.max(n, 1);
}
document.addEventListener('keydown', (e) => {
  const playerOpen = !$('playerScreen').classList.contains('hidden');
  const active = document.activeElement;
  const back = ['Escape', 'Backspace', 'BrowserBack'].includes(e.key);

  if (playerOpen) {
    if (back) { e.preventDefault(); exitPlayer(); }
    else if (state.playingKind === 'live' && (e.key === 'ArrowUp' || e.key === 'PageUp')) { e.preventDefault(); playLive(state.currentIndex - 1); }
    else if (state.playingKind === 'live' && (e.key === 'ArrowDown' || e.key === 'PageDown')) { e.preventDefault(); playLive(state.currentIndex + 1); }
    else if (e.key === 'MediaPlayPause' || e.key === ' ' || e.key === 'Enter') {
      e.preventDefault();
      const v = $('video');
      if (v.paused) v.play().catch(() => {}); else v.pause();
      showHud();
    }
    else if (e.key === 'MediaStop') { e.preventDefault(); exitPlayer(); }
    else if (e.key.startsWith('Arrow')) { e.preventDefault(); showHud(); }
    return;
  }

  if (!$('exitModal').classList.contains('hidden')) {
    if (back) { e.preventDefault(); closeExitModal(); }
    else if (e.key === 'ArrowLeft') $('exitCancelBtn').focus();
    else if (e.key === 'ArrowRight') $('exitConfirmBtn').focus();
    if (e.key.startsWith('Arrow')) e.preventDefault();
    return;
  }
  if (!$('detailModal').classList.contains('hidden')) {
    if (back) { e.preventDefault(); closeDetail(); return; }
    if (e.key === 'ArrowDown' || e.key === 'ArrowUp') {
      const eps = [...document.querySelectorAll('.episode')];
      const i = eps.indexOf(active);
      if (i >= 0) {
        e.preventDefault();
        eps[e.key === 'ArrowDown' ? Math.min(i + 1, eps.length - 1) : Math.max(i - 1, 0)]?.focus();
      } else if (e.key === 'ArrowDown' && eps.length) { e.preventDefault(); eps[0].focus(); }
    }
    if (e.key === 'ArrowLeft' && active === $('detailCloseBtn')) $('detailPlayBtn').focus();
    if (e.key === 'ArrowRight' && active === $('detailPlayBtn')) $('detailCloseBtn').focus();
    return;
  }
  if ($('appScreen').classList.contains('hidden')) return;

  const isCard = active && active.classList.contains('card');
  const isCat = active && active.classList.contains('cat-item');
  const isTab = active && active.classList.contains('tab');

  // Botões coloridos
  if (['ColorF0Red', 'F1'].includes(e.key) && isCard) { e.preventDefault(); toggleFav(Number(active.dataset.index)); return; }
  if (['ColorF1Green', 'F2'].includes(e.key)) { e.preventDefault(); $('searchInput').focus(); return; }
  if (['ColorF2Yellow', 'F3'].includes(e.key)) { e.preventDefault(); selectCategory('favs'); return; }
  if (['ColorF3Blue', 'F4'].includes(e.key)) { e.preventDefault(); selectCategory('all'); return; }
  if ((e.key === 'f' || e.key === 'F') && isCard) { e.preventDefault(); toggleFav(Number(active.dataset.index)); return; }

  if (back) {
    e.preventDefault();
    if (active && active.id === 'searchInput') { active.value = ''; applyFilter(); document.querySelector('.cat-item.active')?.focus(); }
    else if (isCard) document.querySelector('.cat-item.active')?.focus();
    else if (isCat) document.querySelector('.tab.active')?.focus();
    else if (isTab) openExitModal();
    return;
  }
  if (e.key === 'Enter' && isCat) { e.preventDefault(); document.querySelector('.card')?.focus(); return; }
  if (!e.key.startsWith('Arrow')) return;
  e.preventDefault();

  if (isTab) {
    const tabs = [...document.querySelectorAll('.tab')];
    const i = tabs.indexOf(active);
    if (e.key === 'ArrowRight') tabs[Math.min(i + 1, tabs.length - 1)].focus();
    else if (e.key === 'ArrowLeft') tabs[Math.max(i - 1, 0)].focus();
    else if (e.key === 'ArrowDown') document.querySelector('.cat-item.active')?.focus();
    return;
  }
  if (active && (active.id === 'searchInput' || active.id === 'logoutBtn')) {
    if (e.key === 'ArrowDown') document.querySelector('.card')?.focus();
    else if (e.key === 'ArrowLeft') $('searchInput').focus();
    else if (e.key === 'ArrowRight') $('logoutBtn').focus();
    return;
  }
  if (isCat) {
    const cats = [...document.querySelectorAll('.cat-item')];
    const i = cats.indexOf(active);
    if (e.key === 'ArrowDown') cats[Math.min(i + 1, cats.length - 1)].focus();
    else if (e.key === 'ArrowUp') {
      if (i === 0) document.querySelector('.tab.active')?.focus();
      else cats[i - 1].focus();
    }
    else if (e.key === 'ArrowRight') document.querySelector('.card')?.focus();
    return;
  }
  if (isCard) {
    const cards = [...document.querySelectorAll('.card')];
    const i = cards.indexOf(active);
    const cols = gridColumns();
    if (e.key === 'ArrowRight') cards[Math.min(i + 1, cards.length - 1)].focus();
    else if (e.key === 'ArrowLeft') {
      if (i % cols === 0) document.querySelector('.cat-item.active')?.focus();
      else cards[i - 1].focus();
    }
    else if (e.key === 'ArrowDown') cards[Math.min(i + cols, cards.length - 1)].focus();
    else if (e.key === 'ArrowUp') {
      if (i < cols) document.querySelector('.tab.active')?.focus();
      else cards[i - cols].focus();
    }
  }
});
function toggleFav(index) {
  const item = state.visible[index];
  if (!item) return;
  const key = state.tab + ':' + item.id;
  if (state.favorites.has(key)) state.favorites.delete(key); else state.favorites.add(key);
  saveFavs();
  renderCategories();
  document.querySelectorAll('.cat-item').forEach((b) => b.classList.toggle('active', b.dataset.cat === state.activeCategory));
  applyFilter();
  document.querySelectorAll('.card')[index]?.focus();
}

// ---------- Início ----------
(function init() {
  const saved = JSON.parse(localStorage.getItem('lunatv-login') || 'null');
  if (saved && saved.user) {
    $('userInput').value = saved.user;
    $('passInput').value = saved.pass || '';
    loading(true);
    login(saved.user, saved.pass)
      .catch(() => { $('userInput').focus(); })
      .finally(() => loading(false));
  } else {
    $('userInput').focus();
  }
})();
