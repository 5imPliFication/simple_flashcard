/* Data layer. Two interchangeable stores with the same async methods:
 *   LocalStore — decks in localStorage (guest mode, or when the page is opened as a file)
 *   ApiStore   — decks in your account, through the Spring backend
 * A deck is { id, title, description, tags, visibility, cards: [{ id, term, definition }], version, mine, owner,
 *             best, cardStats: { [cardId]: { correct, wrong, last } }, starred: [cardId] }.
 * A study session is { state, done, total } where state is the mode's own bookkeeping (see app.js).
 */
window.Store = (() => {
  'use strict';

  const uid = () => Math.random().toString(36).slice(2, 9) + Date.now().toString(36).slice(-4);
  const clone = (x) => JSON.parse(JSON.stringify(x));

  /* =============== HTTP =============== */
  class ApiError extends Error {
    constructor(status, data) {
      super((data && (data.detail || data.title)) || `Request failed (${status})`);
      this.status = status;
      this.code = data && data.code;
      this.data = data;
    }
  }

  const cookie = (name) => {
    const hit = document.cookie.split('; ').find((c) => c.startsWith(`${name}=`));
    return hit ? decodeURIComponent(hit.slice(name.length + 1)) : null;
  };

  async function api(path, { method = 'GET', body, keepalive = false } = {}) {
    const headers = { Accept: 'application/json' };
    if (body !== undefined) headers['Content-Type'] = 'application/json';
    if (method !== 'GET') {
      const token = cookie('XSRF-TOKEN');
      if (token) headers['X-XSRF-TOKEN'] = token;
    }
    let res;
    try {
      res = await fetch(path, { method, headers, keepalive, credentials: 'same-origin', body: body === undefined ? undefined : JSON.stringify(body) });
    } catch {
      throw new ApiError(0, { detail: 'Could not reach the server. Check your connection.' });
    }
    const isJson = (res.headers.get('content-type') || '').includes('json');
    const data = res.status === 204 ? null : isJson ? await res.json() : null;
    if (!res.ok) throw new ApiError(res.status, data);
    return data;
  }

  /* =============== card strength (same rules as DeckProgress.CardStat on the server) =============== */
  function cardState(st) {
    if (!st || (!st.correct && !st.wrong)) return 'new';
    if (st.last && st.correct > st.wrong) return 'known';
    if (st.wrong > 0 && (!st.last || st.wrong > st.correct)) return 'weak';
    return 'learning';
  }
  const countStates = (deck) => {
    const n = { known: 0, learning: 0, weak: 0, new: 0 };
    deck.cards.forEach((c) => { n[cardState((deck.cardStats || {})[c.id])]++; });
    return n;
  };

  /* =============== LocalStore =============== */
  const KEY = 'simple-flashcard.v1';
  const LEGACY_KEYS = ['flipside.v1'];

  function seedDecks() {
    const deck = (title, description, pairs) => ({
      id: uid(), title, description, tags: [], version: 0, createdAt: Date.now(), updatedAt: Date.now(),
      cards: pairs.map(([term, definition]) => ({ id: uid(), term, definition })),
    });
    return [
      deck('Spanish starter', 'Everyday words to get you talking.', [['hola', 'hello'], ['adiós', 'goodbye'], ['gracias', 'thank you'],
        ['por favor', 'please'], ['agua', 'water'], ['libro', 'book'], ['casa', 'house'], ['perro', 'dog'], ['gato', 'cat'],
        ['amigo', 'friend'], ['comer', 'to eat'], ['dormir', 'to sleep']]),
      deck('Solar system', 'Planets, moons and the stuff in between.', [['Mercury', 'Smallest planet and closest to the Sun'],
        ['Venus', 'Hottest planet, thanks to a runaway greenhouse effect'], ['Mars', 'The red planet, home of Olympus Mons'],
        ['Jupiter', 'Largest planet, with the Great Red Spot storm'], ['Saturn', 'Gas giant famous for its bright ring system'],
        ['Neptune', 'Windiest planet, farthest from the Sun'], ['Europa', 'Icy moon of Jupiter with a subsurface ocean'],
        ['Kuiper Belt', 'Region of icy bodies beyond Neptune, home to Pluto']]),
    ];
  }

  function loadLocal() {
    for (const k of [KEY, ...LEGACY_KEYS]) {
      try {
        const s = JSON.parse(localStorage.getItem(k));
        if (s && Array.isArray(s.decks)) {
          s.study = s.study || {};
          if (k !== KEY) { localStorage.setItem(KEY, JSON.stringify(s)); localStorage.removeItem(k); }
          return s;
        }
      } catch { /* try the next key */ }
    }
    const s = { decks: seedDecks(), study: {} };
    try { localStorage.setItem(KEY, JSON.stringify(s)); } catch { /* storage blocked */ }
    return s;
  }
  const local = loadLocal();
  function persist() {
    try { localStorage.setItem(KEY, JSON.stringify(local)); }
    catch { throw new ApiError(507, { detail: 'Could not save: browser storage is full or blocked.' }); }
  }

  const normCards = (cards) => cards
    .map((c) => ({ id: c.id || uid(), term: String(c.term ?? '').trim(), definition: String(c.definition ?? '').trim() }))
    .filter((c) => c.term || c.definition);
  const normTags = (tags) => [...new Set((tags || []).map((t) => String(t).trim().toLowerCase().replace(/\s+/g, '-')).filter(Boolean))];
  const summary = (d) => ({
    id: d.id, title: d.title, description: d.description || '', tags: d.tags || [], visibility: d.visibility || 'PRIVATE',
    cardCount: d.cards.length, preview: d.cards.slice(0, 4).map((c) => c.term), best: d.best ?? null,
    known: countStates(d).known, updatedAt: d.updatedAt,
  });
  const localDeck = (d) => clone({ version: 0, tags: [], visibility: 'PRIVATE', cardStats: {}, starred: [], ...d, mine: true });
  function addLocalAnswers(d, answers) {
    d.cardStats = d.cardStats || {};
    const ids = new Set(d.cards.map((c) => c.id));
    for (const a of answers || []) {
      if (!ids.has(a.cardId)) continue;
      const st = d.cardStats[a.cardId] || { correct: 0, wrong: 0, last: null };
      if (a.correct) st.correct++; else st.wrong++;
      st.last = a.correct;
      d.cardStats[a.cardId] = st;
    }
  }
  const studyKey = (id, mode) => `${id}:${mode}`;
  const isLocal = (id) => local.decks.some((d) => d.id === id);
  const findLocal = (id) => {
    const d = local.decks.find((x) => x.id === id);
    if (!d) throw new ApiError(404, { code: 'not-found', detail: 'Deck not found.' });
    return d;
  };
  function makeLocal(input) {
    const now = Date.now();
    return {
      id: uid(), title: String(input.title || 'Untitled deck').trim(), description: String(input.description || '').trim(),
      tags: normTags(input.tags), cards: normCards(input.cards || []), version: 0, createdAt: now, updatedAt: now,
    };
  }

  const LocalStore = {
    kind: 'local',
    async list({ q = '', page = 0, size = 20, visibility = '' } = {}) {
      const needle = q.trim().toLowerCase();
      let decks = [...local.decks].sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0));
      if (needle) {
        decks = decks.filter((d) => d.title.toLowerCase().includes(needle)
          || (d.description || '').toLowerCase().includes(needle) || (d.tags || []).includes(needle));
      }
      if (visibility) decks = decks.filter((d) => (d.visibility || 'PRIVATE') === visibility);
      return {
        items: decks.slice(page * size, (page + 1) * size).map(summary),
        page, size, totalItems: decks.length, totalPages: Math.ceil(decks.length / size),
      };
    },
    async get(id) {
      if (isLocal(id) || !session.online) return localDeck(findLocal(id));
      // Someone's public deck, opened by a guest (from a profile or share link): read-only, progress isn't kept.
      return { ...fromApi(await api(deckPath(id))), remote: true };
    },
    /** Guests copy a public deck into this browser. */
    async copy(id) {
      const d = await this.get(id);
      return this.create({ title: d.title, description: d.description, tags: d.tags,
        cards: d.cards.map(({ term, definition }) => ({ term, definition })) });
    },
    async create(input) {
      const d = makeLocal(input);
      local.decks.push(d);
      persist();
      return localDeck(d);
    },
    async update(id, input) {
      const d = findLocal(id);
      if ((input.version ?? 0) !== (d.version ?? 0)) {
        throw new ApiError(409, { code: 'version-conflict', detail: 'This deck was changed in another tab. Reload to get the latest version.' });
      }
      Object.assign(d, {
        title: String(input.title).trim(), description: String(input.description || '').trim(), tags: normTags(input.tags),
        cards: normCards(input.cards), version: (d.version ?? 0) + 1, updatedAt: Date.now(),
      });
      const ids = new Set(d.cards.map((c) => c.id));
      Object.keys(d.cardStats || {}).forEach((cid) => { if (!ids.has(cid)) delete d.cardStats[cid]; });
      d.starred = (d.starred || []).filter((cid) => ids.has(cid));
      persist();
      return localDeck(d);
    },
    async remove(id) {
      findLocal(id);
      local.decks = local.decks.filter((d) => d.id !== id);
      Object.keys(local.study).forEach((k) => { if (k.startsWith(`${id}:`)) delete local.study[k]; });
      forgetFavorite(id);
      persist();
    },
    async bulk(decks) {
      decks.forEach((d) => local.decks.push(makeLocal(d)));
      persist();
      return { created: decks.length };
    },
    async exportAll() { return clone(local.decks); },
    async recordTest(id, correct, total, answers) {
      const pct = Math.round((correct / total) * 100);
      if (!isLocal(id)) return { bestTestPct: pct, lastTestPct: pct, cards: {} };
      const d = findLocal(id);
      d.best = Math.max(d.best ?? 0, pct);
      d.lastScore = pct;
      addLocalAnswers(d, answers);
      persist();
      return { bestTestPct: d.best, lastTestPct: pct, cards: clone(d.cardStats) };
    },
    async recordAnswers(id, answers) {
      if (!isLocal(id)) return { cards: {} };
      const d = findLocal(id);
      addLocalAnswers(d, answers);
      persist();
      return { cards: clone(d.cardStats) };
    },
    /** Stars a card to come back to later. Returns the deck's starred card ids. */
    async star(id, cardId, on) {
      const d = findLocal(id);
      if (!d.cards.some((c) => c.id === cardId)) throw new ApiError(404, { code: 'not-found', detail: 'Card not found.' });
      const set = new Set(d.starred || []);
      if (on) set.add(cardId); else set.delete(cardId);
      d.starred = [...set];
      persist();
      return [...d.starred];
    },
    async getStudy(id, mode) {
      const s = local.study[studyKey(id, mode)];
      return s && !s.finished ? clone(s) : null;
    },
    async saveStudy(id, mode, body) {
      if (!isLocal(id)) return;
      const d = findLocal(id);
      addLocalAnswers(d, body.answers);
      local.study[studyKey(id, mode)] = { deckId: id, mode, state: body.state, done: body.done, total: body.total,
        finished: Boolean(body.finished), updatedAt: Date.now() };
      persist();
    },
    async discardStudy(id, mode) {
      delete local.study[studyKey(id, mode)];
      persist();
    },
    async recentStudy(limit = 3) {
      return Object.values(local.study).filter((s) => !s.finished)
        .sort((a, b) => b.updatedAt - a.updatedAt)
        .map((s) => { const d = local.decks.find((x) => x.id === s.deckId); return d && { ...s, title: d.title }; })
        .filter(Boolean).slice(0, limit);
    },
    /** Streaks need an account. */
    async stats() { return null; },
  };

  /* =============== ApiStore =============== */
  const qs = (o) => new URLSearchParams(Object.entries(o).filter(([, v]) => v !== '' && v != null)).toString();
  const fromApi = (d) => ({
    ...d, best: d.progress ? d.progress.bestTestPct ?? null : null, cardStats: (d.progress && d.progress.cards) || {},
    starred: (d.progress && d.progress.starred) || [],
  });
  const toInput = (d) => ({
    title: d.title, description: d.description || '', tags: d.tags || [], version: d.version, visibility: d.visibility,
    cards: d.cards.map(({ id, term, definition }) => ({ id, term, definition })),
  });
  const deckPath = (id) => `/api/decks/${encodeURIComponent(id)}`;

  const ApiStore = {
    kind: 'api',
    async list({ q = '', page = 0, size = 20, visibility = '' } = {}) {
      const r = await api(`/api/me/decks?${qs({ q, page, size, visibility })}`);
      r.items = r.items.map((s) => ({ ...s, best: s.bestTestPct ?? null }));
      return r;
    },
    async get(id) { return fromApi(await api(`/api/decks/${encodeURIComponent(id)}`)); },
    async create(input) { return fromApi(await api('/api/decks', { method: 'POST', body: toInput(input) })); },
    async update(id, input) {
      return fromApi(await api(`/api/decks/${encodeURIComponent(id)}`, { method: 'PUT', body: toInput(input) }));
    },
    async remove(id) { await api(`/api/decks/${encodeURIComponent(id)}`, { method: 'DELETE' }); forgetFavorite(id); },
    async bulk(decks) {
      let created = 0;
      for (let i = 0; i < decks.length; i += 50) {
        const chunk = decks.slice(i, i + 50).map((d) => ({
          title: String(d.title || 'Untitled deck').slice(0, 120), description: String(d.description || '').slice(0, 300),
          tags: (d.tags || []).slice(0, 10), visibility: d.visibility,
          cards: d.cards.map(({ term, definition }) => ({ term, definition })),
        }));
        created += (await api('/api/decks/bulk', { method: 'POST', body: { decks: chunk } })).created;
      }
      return { created };
    },
    async exportAll() { return (await api('/api/me/export')).decks; },
    async recordTest(id, correct, total, answers) {
      return api(`${deckPath(id)}/test-results`, { method: 'POST', body: { correct, total, answers } });
    },
    async recordAnswers(id, answers) {
      return api(`${deckPath(id)}/answers`, { method: 'POST', body: { answers } });
    },
    async star(id, cardId, on) {
      const p = await api(`${deckPath(id)}/cards/${encodeURIComponent(cardId)}/star`, { method: on ? 'PUT' : 'DELETE' });
      return (p && p.starred) || [];
    },
    getStudy: (id, mode) => api(`${deckPath(id)}/study/${mode}`),
    async saveStudy(id, mode, body, { keepalive = false } = {}) {
      await api(`${deckPath(id)}/study/${mode}`, { method: 'PUT', body, keepalive });
    },
    async discardStudy(id, mode) { await api(`${deckPath(id)}/study/${mode}`, { method: 'DELETE' }); },
    recentStudy: (limit = 3) => api(`/api/me/study?limit=${limit}`),
    stats: () => api('/api/me/stats'),
    like: (id, on) => api(`${deckPath(id)}/like`, { method: on ? 'PUT' : 'DELETE' }),
    bookmark: (id, on) => api(`${deckPath(id)}/bookmark`, { method: on ? 'PUT' : 'DELETE' }),
    async copy(id) { return fromApi(await api(`${deckPath(id)}/copy`, { method: 'POST' })); },
    report: (id, body) => api(`${deckPath(id)}/reports`, { method: 'POST', body }),
    bookmarks: (page = 0, size = 20) => api(`/api/me/bookmarks?page=${page}&size=${size}`),
  };

  /* =============== favorites =============== */
  const FAVORITES_KEY = 'simple-flashcard.favorites.v1';
  const readFavorites = () => {
    try {
      const v = JSON.parse(localStorage.getItem(FAVORITES_KEY));
      return Array.isArray(v) ? v.filter((x) => typeof x === 'string') : [];
    } catch { return []; }
  };
  const favorites = new Set(readFavorites());
  const persistFavorites = () => {
    try { localStorage.setItem(FAVORITES_KEY, JSON.stringify([...favorites])); } catch { /* storage blocked */ }
  };
  function forgetFavorite(id) { if (favorites.delete(id)) persistFavorites(); }

  /* =============== session =============== */
  const session = { online: false, googleEnabled: false, me: null };

  const browserTimeZone = () => { try { return Intl.DateTimeFormat().resolvedOptions().timeZone; } catch { return null; } };

  async function init() {
    if (location.protocol === 'file:') return session;
    try {
      const r = await api('/api/me');
      session.online = true;
      session.googleEnabled = r.googleEnabled;
      session.me = r.authenticated ? r.user : null;
    } catch { /* static hosting or server down: stay in guest mode */ }
    // Streak days end at midnight where you are, so keep the account's time zone in step with the browser.
    const tz = browserTimeZone();
    if (session.me && session.me.handle && tz && session.me.timeZone !== tz) {
      updateSettings({ timeZone: tz }).catch(() => { /* not important enough to bother the user */ });
    }
    return session;
  }
  async function updateSettings(body) {
    session.me = await api('/api/me/settings', { method: 'PUT', body });
    return session.me;
  }

  const current = () => (session.me && session.me.handle ? ApiStore : LocalStore);
  const migrationKey = () => `simple-flashcard.uploaded.${session.me && session.me.id}`;

  return {
    ApiError,
    LocalStore,
    ApiStore,
    session,
    init,
    current,
    signInUrl: '/oauth2/authorization/google',
    async signOut() {
      await api('/logout', { method: 'POST' });
      location.href = '/';
    },
    cardState,
    countStates,
    favorites: () => [...favorites],
    isFavorite: (id) => favorites.has(id),
    toggleFavorite(id) {
      if (favorites.has(id)) favorites.delete(id); else favorites.add(id);
      persistFavorites();
      return favorites.has(id);
    },
    updateSettings,
    profile: (handle) => api(`/api/users/${encodeURIComponent(handle)}`),
    profileDecks: (handle, page = 0, size = 20) => api(`/api/users/${encodeURIComponent(handle)}/decks?page=${page}&size=${size}`),
    async signOutEverywhere() {
      await api('/api/me/sign-out-everywhere', { method: 'POST' });
      location.href = '/';
    },
    async deleteAccount(confirm) {
      await api('/api/me', { method: 'DELETE', body: { confirm } });
      Object.keys(localStorage).filter((k) => k.startsWith('simple-flashcard.uploaded.')).forEach((k) => localStorage.removeItem(k));
      location.href = '/';
    },
    /** Personal access tokens for AI assistants (MCP). The token itself is only in create()'s answer. */
    tokens: {
      list: () => api('/api/me/tokens'),
      create: (name) => api('/api/me/tokens', { method: 'POST', body: { name } }),
      revoke: (id) => api(`/api/me/tokens/${encodeURIComponent(id)}`, { method: 'DELETE' }),
    },
    checkHandle: (h) => api(`/api/handles/${encodeURIComponent(h)}/availability`),
    /** Public decks: { q, tag, sort: relevant|popular|new, length: any|short|medium|long, page, size }. */
    explore: (params) => api(`/api/explore?${qs(params)}`),
    exploreTags: (limit = 16) => api(`/api/explore/tags?limit=${limit}`),
    resolveShare: (shareId) => api(`/api/d/${encodeURIComponent(shareId)}`),
    shareUrl: (shareId) => `${location.origin}/d/${shareId}`,
    admin: {
      reports: (status = 'open', page = 0) => api(`/api/admin/reports?status=${status}&page=${page}&size=20`),
      setHidden: (deckId, hidden) => api(`/api/admin/decks/${encodeURIComponent(deckId)}/hidden`, { method: 'PUT', body: { hidden } }),
      dismiss: (reportId) => api(`/api/admin/reports/${encodeURIComponent(reportId)}/dismiss`, { method: 'POST' }),
    },
    async setHandle(handle) {
      session.me = await api('/api/me/handle', { method: 'PUT', body: { handle } });
      return session.me;
    },
    /** Signed in, with decks still in this browser that haven't been offered for upload yet. */
    migrationPending() {
      return Boolean(session.me && session.me.handle && local.decks.length && !localStorage.getItem(migrationKey()));
    },
    localDeckCount: () => local.decks.length,
    async uploadLocal() {
      const result = await ApiStore.bulk(clone(local.decks));
      localStorage.setItem(migrationKey(), String(Date.now()));
      return result;
    },
    dismissMigration() { localStorage.setItem(migrationKey(), String(Date.now())); },
  };
})();
