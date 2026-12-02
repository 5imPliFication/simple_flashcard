(() => {
  'use strict';

  /* =============== utils =============== */
  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => [...r.querySelectorAll(s)];
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const shuffle = (arr) => { const a = [...arr]; for (let i = a.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [a[i], a[j]] = [a[j], a[i]]; } return a; };
  const plural = (n, w) => `${n} ${w}${n === 1 ? '' : 's'}`;
  const pad = (n) => String(n).padStart(2, '0');
  const fmtTime = (ms) => { const s = Math.max(0, Math.ceil(ms / 1000)); return `${pad(Math.floor(s / 60))}:${pad(s % 60)}`; };
  const pick = (a) => a[Math.floor(Math.random() * a.length)];
  const cap = (s) => s.charAt(0).toUpperCase() + s.slice(1);
  const debounce = (fn, ms) => { let t; return (...a) => { clearTimeout(t); t = setTimeout(() => fn(...a), ms); }; };
  const monthYear = (iso) => new Date(iso).toLocaleDateString(undefined, { month: 'long', year: 'numeric' });
  const localDay = (d) => d.toLocaleDateString('en-CA'); // YYYY-MM-DD in the browser's time zone
  const app = $('#app');
  const PAGE_SIZE = 20;

  let store = Store.LocalStore;

  const SAMPLE_CARDS = [['hola', 'hello'], ['adiós', 'goodbye'], ['gracias', 'thank you'], ['por favor', 'please'],
    ['agua', 'water'], ['libro', 'book'], ['casa', 'house'], ['perro', 'dog'], ['gato', 'cat'], ['amigo', 'friend']]
    .map(([term, definition], i) => ({ id: `s${i}`, term, definition }));

  /* =============== toast =============== */
  let toastTimer;
  function toast(msg, kind = 'ok') {
    const t = $('#toast');
    t.textContent = msg;
    t.className = `show ${kind}`;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { t.className = ''; }, 3500);
  }
  const errorText = (e) => (e && e.message) || 'Something went wrong.';

  /* =============== router =============== */
  let cleanups = [];
  let routeSeq = 0;
  class Stale extends Error {}
  const onCleanup = (fn) => cleanups.push(fn);
  const later = (fn, ms) => { const t = setTimeout(fn, ms); onCleanup(() => clearTimeout(t)); return t; };
  function onKey(fn) {
    const h = (e) => {
      if (e.target.closest('input, textarea, select, [contenteditable]')) return;
      if (e.ctrlKey || e.metaKey || e.altKey) return;
      fn(e);
    };
    document.addEventListener('keydown', h);
    onCleanup(() => document.removeEventListener('keydown', h));
  }

  const routes = [
    [/^#?\/?$/, viewHome],
    [/^#\/decks$/, viewHome],
    [/^#\/how$/, viewHome],
    [/^#\/welcome$/, viewWelcome],
    [/^#\/signin-failed$/, viewSigninFailed],
    [/^#\/new$/, (ctx) => viewEdit(ctx, null)],
    [/^#\/deck\/([\w-]+)$/, viewDeck],
    [/^#\/edit\/([\w-]+)$/, viewEdit],
    [/^#\/flash\/([\w-]+)$/, (ctx, id) => viewFlash(ctx, id, false)],
    [/^#\/flash\/([\w-]+)\/starred$/, (ctx, id) => viewFlash(ctx, id, true)],
    [/^#\/learn\/([\w-]+)$/, (ctx, id) => viewLearn(ctx, id, null)],
    [/^#\/learn\/([\w-]+)\/(weak|starred)$/, viewLearn],
    [/^#\/u\/([\w-]+)$/, viewProfile],
    [/^#\/settings$/, viewSettings],
    [/^#\/saved$/, viewSaved],
    [/^#\/explore(?:\?(.*))?$/, viewExplore],
    [/^#\/admin$/, viewAdmin],
    [/^#\/d\/([A-Za-z0-9]+)$/, viewShareLink],
    [/^#\/test\/([\w-]+)$/, viewTest],
  ];

  async function route() {
    cleanups.forEach((f) => { try { f(); } catch { /* ignore */ } });
    cleanups = [];
    const seq = ++routeSeq;
    const h = location.hash || '#/';
    const me = Store.session.me;
    if (me && !me.handle && h !== '#/welcome') { location.replace('#/welcome'); return; }

    app.dataset.mode = (h.match(/^#\/(flash|learn|test)\//) || [])[1] || '';
    // Only show "Loading…" if loading is actually slow, to avoid flicker.
    const loading = setTimeout(() => { if (seq === routeSeq) app.innerHTML = '<p class="loading">Loading…</p>'; }, 200);
    const ctx = {
      /** Await data for this view; throws Stale if the user navigated away meanwhile. */
      load: async (promise) => { const v = await promise; if (seq !== routeSeq) throw new Stale(); return v; },
      stale: () => seq !== routeSeq,
    };
    try {
      const match = routes.map(([re, fn]) => [h.match(re), fn]).find(([m]) => m);
      if (match) await match[1](ctx, ...match[0].slice(1));
      else viewNotFound();
      if (seq !== routeSeq) return;
      if (h === '#/decks' || h === '#/how') $(h === '#/decks' ? '#decks' : '#how')?.scrollIntoView();
      else window.scrollTo(0, 0);
    } catch (e) {
      if (e instanceof Stale || seq !== routeSeq) return;
      if (e.status === 404) viewNotFound();
      else if (e.status === 401) { toast('Your session ended. Sign in again.', 'bad'); setTimeout(() => location.reload(), 1200); }
      else viewError(e);
    } finally {
      clearTimeout(loading);
    }
  }
  window.addEventListener('hashchange', route);

  /* =============== account (nav) =============== */
  // Close the account menu on outside clicks and on navigation.
  document.addEventListener('click', (e) => { const d = $('#account .account'); if (d && !d.contains(e.target)) d.open = false; });
  window.addEventListener('hashchange', () => { const d = $('#account .account'); if (d) d.open = false; });

  function renderAccount() {
    const el = $('#account');
    const { online, googleEnabled, me } = Store.session;
    $('#footer-note').textContent = me && me.handle
      ? 'Your decks and progress are saved to your account.'
      : 'Decks are stored in this browser. Export them to keep a copy.';
    if (!me) {
      el.innerHTML = online && googleEnabled ? `<a class="nav-signin" href="${Store.signInUrl}">Sign in</a>` : '';
      return;
    }
    const initial = esc((me.name || me.handle || '?').trim().charAt(0).toUpperCase());
    el.innerHTML = `
      <details class="account">
        <summary aria-label="Account menu">
          ${me.avatarUrl ? `<img class="avatar" src="${esc(me.avatarUrl)}" alt="" referrerpolicy="no-referrer">` : `<span class="avatar">${initial}</span>`}
        </summary>
        <div class="account-menu">
          <div class="account-who"><b>${esc(me.name || '')}</b><span class="meta">${me.handle ? `@${esc(me.handle)}` : esc(me.email || '')}</span></div>
          ${me.handle ? `<a class="account-item" href="#/u/${esc(me.handle)}">Your profile</a>
            <a class="account-item" href="#/saved">Saved decks</a>
            <a class="account-item" href="#/explore">Explore</a>
            ${me.role === 'ADMIN' ? '<a class="account-item" href="#/admin">Moderation</a>' : ''}
            <a class="account-item" href="#/settings">Settings</a>` : ''}
          <button type="button" class="account-item" id="signout">Sign out</button>
        </div>
      </details>`;
    $('#signout').onclick = async () => {
      try { await Store.signOut(); } catch (e) { toast(errorText(e), 'bad'); }
    };
  }
  const avatarHTML = (u, cls = 'avatar') => u.avatarUrl
    ? `<img class="${cls}" src="${esc(u.avatarUrl)}" alt="" referrerpolicy="no-referrer">`
    : `<span class="${cls}">${esc((u.name || u.handle || '?').trim().charAt(0).toUpperCase())}</span>`;

  /* =============== shared bits =============== */
  async function importFiles(files) {
    const out = [];
    for (const f of files) {
      try {
        const decks = await IO.importFile(f);
        if (!decks.length) toast(`No cards found in ${f.name}`, 'bad');
        out.push(...decks);
      } catch (e) {
        toast(`${f.name}: ${e.message}`, 'bad');
      }
    }
    return out;
  }
  async function doExport(decksOrLoader, fmt) {
    try {
      const decks = typeof decksOrLoader === 'function' ? await decksOrLoader() : decksOrLoader;
      if (!decks.length) return toast('No decks to export', 'bad');
      IO.exportDecks(decks, fmt);
      toast(`Exported .${fmt}`);
    } catch (e) { toast(errorText(e), 'bad'); }
  }
  function seg(el, onChange) {
    el.addEventListener('click', (e) => {
      const b = e.target.closest('button');
      if (!b || !el.contains(b)) return;
      $$('button', el).forEach((x) => { x.classList.toggle('on', x === b); x.setAttribute('aria-pressed', x === b); });
      onChange && onChange(b.dataset.v);
    });
    return () => $('button.on', el).dataset.v;
  }
  const segHTML = (id, opts, val) =>
    `<div class="seg" id="${id}" role="group">${opts.map(([v, label]) =>
      `<button type="button" data-v="${v}" class="${v === val ? 'on' : ''}" aria-pressed="${v === val}">${label}</button>`).join('')}</div>`;

  const studyTop = (deck, mode) => `
    <div class="study-top">
      <a class="back" href="#/deck/${esc(deck.id)}">${esc(deck.title)}</a>
      <div class="study-meta"><span class="accent">${mode}</span><span class="meta" id="prog-text"></span></div>
    </div>
    <div class="progress"><div class="progress-bar" id="prog"></div></div>`;
  function setProgress(done, total, label) {
    $('#prog').style.width = `${total ? (done / total) * 100 : 0}%`;
    $('#prog-text').textContent = label;
  }
  const isLong = (s) => String(s || '').length > 90;
  /** The CSP blocks style="" in generated HTML, so bar sizes are data attributes applied from script. */
  function sizeBars(root) {
    $$('[data-w]', root).forEach((el) => { el.style.width = `${el.dataset.w}%`; });
    $$('[data-grow]', root).forEach((el) => { el.style.flexGrow = el.dataset.grow; });
  }

  /**
   * Saves study progress a moment after the last change, and straight away when you leave the page,
   * so a session can be resumed later (on any device, when signed in).
   * With mode = null there's no session to save: answers are still recorded for the per-card stats.
   */
  let savesInFlight = Promise.resolve();
  /** Pages that show progress wait for the last save from the page you just left. */
  const settled = () => savesInFlight;
  function studySaver(deckId, mode) {
    let snapshot = null, timer = null, answers = [], seen = 0, chain = Promise.resolve();
    const flush = (keepalive = false) => {
      clearTimeout(timer); timer = null;
      if (!snapshot && !(mode === null && answers.length)) return chain;
      const body = { ...(snapshot ? snapshot() : {}), answers, seen };
      snapshot = null; answers = []; seen = 0;
      chain = chain.then(() => (mode ? store.saveStudy(deckId, mode, body, { keepalive }) : store.recordAnswers(deckId, body.answers)))
        .catch(() => { /* best effort: losing one save only loses a few cards of progress */ });
      savesInFlight = chain;
      return chain;
    };
    const onHide = () => { if (document.visibilityState === 'hidden') flush(true); };
    document.addEventListener('visibilitychange', onHide);
    onCleanup(() => { document.removeEventListener('visibilitychange', onHide); flush(true); });
    return {
      answer(cardId, correct) { answers.push({ cardId, correct }); if (answers.length >= 400) flush(); },
      saw(n) { seen += n; },
      /** `snap` returns { state, done, total, finished }. */
      save(snap, now = false) {
        snapshot = snap || snapshot;
        clearTimeout(timer);
        if (now) return flush();
        timer = setTimeout(flush, 1200);
        return chain;
      },
    };
  }
  /** Saved card order → cards, dropping deleted cards and appending new ones. */
  function restoreOrder(deck, ids, { appendMissing = true, exclude = new Set() } = {}) {
    const byId = new Map(deck.cards.map((c) => [c.id, c]));
    const used = new Set(), out = [];
    for (const id of ids || []) {
      const c = byId.get(id);
      if (c && !used.has(id)) { used.add(id); out.push(c); }
    }
    if (appendMissing) deck.cards.forEach((c) => { if (!used.has(c.id) && !exclude.has(c.id)) out.push(c); });
    return out;
  }
  const resumeNote = (text) => `<p class="resume-note" id="resume-note"><span>${text}</span><button type="button" class="link-btn" id="restart-session">Start over</button></p>`;

  function makeQuestion(card, pool, dir) {
    const other = dir === 'term' ? 'definition' : 'term';
    const answer = card[other] || '—';
    const seen = new Set([answer]);
    const distractors = [];
    for (const c of shuffle(pool)) {
      const v = c[other];
      if (c.id === card.id || !v || seen.has(v)) continue;
      seen.add(v);
      distractors.push(v);
      if (distractors.length === 3) break;
    }
    return { card, dir, prompt: card[dir] || '—', answer, options: shuffle([answer, ...distractors]) };
  }
  const optionsHTML = (q, qi = '') => `
    <div class="options" ${qi !== '' ? `data-q="${qi}"` : ''}>
      ${q.options.map((o, k) => `<button type="button" class="opt" data-k="${k}"><span class="opt-key">${k + 1}</span><span class="opt-text">${esc(o)}</span></button>`).join('')}
    </div>`;

  /* ----- starred cards: mark a card to come back to it later ----- */
  const canStar = (deck) => !deck.remote;
  const isStarred = (deck, cardId) => (deck.starred || []).includes(cardId);
  const starBtnHTML = (deck, cardId, cls = '') => {
    const on = isStarred(deck, cardId);
    return `<button type="button" class="star-btn ${cls}${on ? ' on' : ''}" data-star="${esc(cardId)}" aria-pressed="${on}"
      aria-label="${on ? 'Unstar this card' : 'Star this card to come back to it'}" title="${on ? 'Starred' : 'Star to come back later'}">${on ? '★' : '☆'}</button>`;
  };
  const paintStar = (b, on) => {
    b.classList.toggle('on', on);
    b.setAttribute('aria-pressed', String(on));
    b.setAttribute('aria-label', on ? 'Unstar this card' : 'Star this card to come back to it');
    b.title = on ? 'Starred' : 'Star to come back later';
    b.textContent = on ? '★' : '☆';
  };
  /** Flips the star on one card, updating every button for it right away and undoing that if the save fails. */
  async function toggleStar(deck, cardId, onChange) {
    const want = !isStarred(deck, cardId);
    const apply = (on) => {
      deck.starred = on ? [...new Set([...(deck.starred || []), cardId])] : (deck.starred || []).filter((x) => x !== cardId);
      $$(`[data-star="${CSS.escape(cardId)}"]`).forEach((b) => paintStar(b, on));
      if (onChange) onChange();
    };
    apply(want);
    try { deck.starred = await store.star(deck.id, cardId, want); if (onChange) onChange(); }
    catch (e) { apply(!want); toast(errorText(e), 'bad'); }
  }

  function needMore(deck, mode) {
    app.innerHTML = `
      <a class="back" href="#/deck/${esc(deck.id)}">${esc(deck.title)}</a>
      <div class="empty">
        <h2 class="h2">${mode} needs at least 2 cards</h2>
        <p class="lede">Multiple choice pulls its wrong answers from the other cards in the deck.</p>
        <a class="btn btn-primary" href="#/edit/${esc(deck.id)}">Add cards</a>
      </div>`;
  }

  /* =============== views: home =============== */
  function heroDemo(cards) {
    const win = $('#demo');
    const pane = $('.window-pane', win);
    let mode = 'flash', i = 0, flipped = false, demoTimer;

    const render = () => {
      clearInterval(demoTimer);
      clearTimeout(demoTimer);
      $$('.side-item', win).forEach((b) => b.classList.toggle('on', b.dataset.v === mode));
      if (mode === 'flash') {
        const c = cards[i % cards.length];
        pane.innerHTML = `
          <div class="demo-head"><span class="meta">Card ${i % cards.length + 1} of ${cards.length}</span><span class="meta">Click the card to flip</span></div>
          <button type="button" class="demo-card" id="demo-card">
            <span class="face-tag">${flipped ? 'Definition' : 'Term'}</span>
            <span class="demo-text ${flipped ? 'accent-text' : ''}">${esc(flipped ? c.definition : c.term)}</span>
          </button>
          <div class="demo-foot"><button type="button" class="btn btn-sm" id="demo-prev">Previous</button><button type="button" class="btn btn-sm btn-primary" id="demo-next">Next</button></div>`;
        $('#demo-card').onclick = () => { flipped = !flipped; render(); };
        $('#demo-prev').onclick = () => { i = (i - 1 + cards.length) % cards.length; flipped = false; render(); };
        $('#demo-next').onclick = () => { i++; flipped = false; render(); };
      } else if (mode === 'learn') {
        const q = makeQuestion(cards[i % cards.length], cards, 'term');
        pane.innerHTML = `
          <div class="demo-head"><span class="meta">Learn · pick the definition</span><span class="meta">${i % cards.length} of ${cards.length} mastered</span></div>
          <div class="demo-prompt">${esc(q.prompt)}</div>
          ${optionsHTML(q)}
          <div class="demo-foot"><span class="meta" id="demo-fb"></span></div>`;
        $('.options', pane).onclick = (e) => {
          const b = e.target.closest('.opt');
          if (!b || pane.dataset.locked) return;
          pane.dataset.locked = '1';
          const ok = q.options[+b.dataset.k] === q.answer;
          $$('.opt', pane).forEach((x, j) => {
            if (q.options[j] === q.answer) x.classList.add('correct');
            else if (x === b) x.classList.add('wrong');
            else x.classList.add('dim');
          });
          $('#demo-fb').textContent = ok ? 'Correct.' : 'Not quite. It will come back later.';
          demoTimer = setTimeout(() => { delete pane.dataset.locked; i++; render(); }, 1200);
        };
      } else {
        const q = makeQuestion(cards[(i + 2) % cards.length], cards, 'term');
        const end = Date.now() + 4 * 60000 + 59000;
        pane.innerHTML = `
          <div class="demo-head"><span class="meta">Question 3 of 10</span><span class="clock" id="demo-clock">04:59</span></div>
          <div class="demo-prompt">${esc(q.prompt)}</div>
          ${optionsHTML(q)}
          <div class="demo-foot"><span class="meta">2 answered</span><button type="button" class="btn btn-sm btn-primary" tabindex="-1">Submit</button></div>`;
        $('.options', pane).onclick = (e) => {
          const b = e.target.closest('.opt');
          if (b) $$('.opt', pane).forEach((x) => x.classList.toggle('selected', x === b));
        };
        demoTimer = setInterval(() => { const el = $('#demo-clock'); if (el) el.textContent = fmtTime(end - Date.now()); }, 500);
      }
    };
    $('.window-side', win).addEventListener('click', (e) => {
      const b = e.target.closest('.side-item');
      if (!b) return;
      mode = b.dataset.v; i = 0; flipped = false; delete pane.dataset.locked;
      render();
    });
    onCleanup(() => { clearInterval(demoTimer); clearTimeout(demoTimer); });
    render();
  }

  /** `href` is where the row leads; public rows (someone's profile) show no personal progress. */
  const deckRowHTML = (d, i, { href = `#/deck/${esc(d.id)}`, publicRow = false, owner = false } = {}) => {
    const fav = Store.isFavorite(d.id);
    return `
    <div class="deck-item">
      <a class="deck-row" href="${href}">
        <span class="deck-badge t${i % 5}" aria-hidden="true">${esc((d.title.trim()[0] || '?').toUpperCase())}</span>
        <div class="deck-main">
          <span class="deck-title">${esc(d.title)}${!publicRow && d.visibility === 'PUBLIC' ? ' <span class="vis">Public</span>' : ''}</span>
          <span class="deck-desc">${owner && d.ownerHandle ? `<span class="owner">@${esc(d.ownerHandle)}</span> · ` : ''}${esc(d.description || (d.preview || []).join(', '))}</span>
        </div>
        <span class="meta">${plural(d.cardCount, 'card')}${!publicRow && d.known ? ` · <span class="known-n">${d.known} known</span>` : ''}</span>
        <span class="meta deck-best">${publicRow ? (d.likes ? plural(d.likes, 'like') : '') : d.best != null ? `Best <span class="accent">${d.best}%</span>` : 'Not tested'}</span>
      </a>
      <button type="button" class="fav-btn${fav ? ' on' : ''}" data-fav="${esc(d.id)}" aria-pressed="${fav}"
        aria-label="${fav ? 'Remove from favorites' : 'Mark as favorite'}" title="${fav ? 'Remove from favorites' : 'Mark as favorite'}">${fav ? '★' : '☆'}</button>
    </div>`;
  };

  // Favorite buttons live inside deck rows, so one delegated handler covers every deck list.
  document.addEventListener('click', (e) => {
    const b = e.target.closest('[data-fav]');
    if (!b) return;
    e.preventDefault();
    e.stopPropagation();
    const on = Store.toggleFavorite(b.dataset.fav);
    b.classList.toggle('on', on);
    b.setAttribute('aria-pressed', String(on));
    b.setAttribute('aria-label', on ? 'Remove from favorites' : 'Mark as favorite');
    b.setAttribute('title', on ? 'Remove from favorites' : 'Mark as favorite');
    b.textContent = on ? '★' : '☆';
    document.dispatchEvent(new CustomEvent('favoriteschange'));
  });

  /* ----- "continue" rows, streak and activity grid (home page) ----- */
  const MODE_NAMES = { flash: 'Flashcards', learn: 'Learn' };
  const sessionLine = (s) => (s.mode === 'learn' ? `${s.done} of ${s.total} mastered` : `Card ${Math.min(s.done + 1, s.total)} of ${s.total}`);
  function heatHTML(stats) {
    const byDay = new Map(stats.recent.map((d) => [d.day, d.cards]));
    const cells = [];
    for (let k = 83; k >= 0; k--) {
      const d = new Date(); d.setDate(d.getDate() - k);
      const n = byDay.get(localDay(d)) || 0;
      const lvl = n === 0 ? 0 : n < 10 ? 1 : n < 30 ? 2 : n < 60 ? 3 : 4;
      cells.push(`<i class="l${lvl}" title="${esc(d.toLocaleDateString(undefined, { weekday: 'short', month: 'short', day: 'numeric' }))}: ${plural(n, 'card')}"></i>`);
    }
    return `<div class="heat" role="img" aria-label="Study activity over the last 12 weeks">${cells.join('')}</div>`;
  }
  async function renderStudyNow(ctx) {
    const box = $('#study-now');
    if (!box) return;
    let recent = [], stats = null;
    await settled();
    try { [recent, stats] = await Promise.all([store.recentStudy(3), store.stats()]); } catch { return; }
    if (ctx.stale()) return;
    recent = recent.filter((s) => s.done > 0);
    if (!recent.length && !(stats && stats.totalCards)) { box.innerHTML = ''; return; }
    box.innerHTML = `
      <div class="study-now">
        ${stats && stats.totalCards ? `
          <div class="today">
            <div class="today-stats">
              <div class="today-stat"><b class="${stats.today ? 'accent' : ''}">${stats.streak}</b><span class="meta">day streak</span></div>
              <div class="today-stat"><b>${stats.today}</b><span class="meta">cards today</span></div>
              <div class="today-stat"><b>${stats.longestStreak}</b><span class="meta">longest streak</span></div>
            </div>
            ${heatHTML(stats)}
            <p class="meta today-hint">${stats.today ? 'Studied today. Nice.' : stats.streak ? 'Study a few cards today to keep your streak.' : 'Study a few cards to start a streak.'}</p>
          </div>` : ''}
        ${recent.length ? `
          <div class="continue">
            <h3 class="h3">Continue</h3>
            ${recent.map((r) => `
              <a class="cont-row c-${r.mode}" href="#/${r.mode}/${esc(r.deckId)}">
                <span class="cont-mode">${MODE_NAMES[r.mode]}</span>
                <span class="cont-title">${esc(r.title)}</span>
                <span class="meta">${sessionLine(r)}</span>
                <span class="mini" aria-hidden="true"><i data-w="${r.total ? Math.round((r.done / r.total) * 100) : 0}"></i></span>
              </a>`).join('')}
          </div>` : ''}
      </div>`;
    sizeBars(box);
  }

  async function viewHome(ctx) {
    const first = await ctx.load(store.list({ page: 0, size: PAGE_SIZE }));
    const signedIn = store.kind === 'api';
    const { googleEnabled, online } = Store.session;

    app.innerHTML = `
      <section class="hero">
        <div class="hero-grid" aria-hidden="true"></div>
        <div class="glow" aria-hidden="true"></div>
        <div class="hero-copy">
          <h1 class="h1 rise">Flashcards, without the clutter.</h1>
          <p class="lede rise rise-2">Make a deck, read through it, drill it with shuffled multiple choice, then sit a timed test. Decks move in and out as JSON, CSV, TXT or Excel.</p>
          <div class="hero-actions rise rise-3">
            <a class="btn btn-primary btn-lg" href="#/new">Create a deck</a>
            <label class="btn btn-lg">Import a file<input type="file" id="imp" accept="${IO.ACCEPT}" multiple hidden></label>
          </div>
        </div>
        <div class="window rise rise-4" id="demo">
          <div class="window-bar"><span class="dots"><i></i><i></i><i></i></span><span class="window-title">Spanish starter</span></div>
          <div class="window-body">
            <nav class="window-side" aria-label="Demo modes">
              <button type="button" class="side-item c-flash" data-v="flash">Flashcards</button>
              <button type="button" class="side-item c-learn" data-v="learn">Learn</button>
              <button type="button" class="side-item c-test" data-v="test">Test</button>
            </nav>
            <div class="window-pane"></div>
          </div>
        </div>
      </section>

      <section class="section" id="decks">
        <div id="study-now"></div>
        ${Store.migrationPending() ? `
          <div class="banner" id="migrate">
            <div><b>Bring your decks with you?</b><span class="meta">${plural(Store.localDeckCount(), 'deck')} saved in this browser before you signed in.</span></div>
            <div class="row-gap"><button class="btn btn-sm" id="migrate-skip">Not now</button><button class="btn btn-sm btn-primary" id="migrate-go">Upload to my account</button></div>
          </div>` : ''}
        <div class="section-head">
          <div>
            <h2 class="h2">Your decks</h2>
            <p class="lede" id="deck-count"></p>
          </div>
          <div class="row-gap">
            <a class="btn btn-sm" href="#/explore">Explore public decks</a>
            <button class="btn btn-sm" data-exp-all="json">Back up as JSON</button>
            <button class="btn btn-sm" data-exp-all="xlsx">Export as XLSX</button>
            <a class="btn btn-sm btn-primary" href="#/new">New deck</a>
          </div>
        </div>
        <div class="deck-tools">
          <input type="search" class="input search" id="deck-q" placeholder="Search by title, description or tag" aria-label="Search your decks" autocomplete="off">
          ${segHTML('deck-filter', [['all', 'All'], ['favorites', 'Favorites'], ['public', 'Public'], ['private', 'Private']], 'all')}
        </div>
        <div class="deck-list" id="deck-list"></div>
        <nav class="pager" id="deck-pager" aria-label="Deck pages"></nav>
        <label class="dropzone" id="drop">
          <input type="file" accept="${IO.ACCEPT}" multiple hidden>
          <span class="deck-title">Drop files to import, or click to browse</span>
          <span class="meta">.json, .csv, .txt, .xls, .xlsx. Each Excel sheet becomes a deck.</span>
        </label>
        ${!signedIn && online && googleEnabled ? `<p class="meta guest-note">You're using guest mode, so decks stay in this browser. <a class="link" href="${Store.signInUrl}">Sign in with Google</a> to keep them in your account.</p>` : ''}
      </section>

      <section class="section" id="how">
        <h2 class="h2">Three ways to study</h2>
        <div class="steps">
          <div class="step c-flash"><span class="step-label">Step 1</span><h3 class="h3">Flashcards</h3><p>Read and flip. Shuffle the deck or start from the definition side.</p></div>
          <div class="step c-learn"><span class="step-label">Step 2</span><h3 class="h3">Learn</h3><p>Shuffled multiple choice. Cards you miss come back until you get them right.</p></div>
          <div class="step c-test"><span class="step-label">Step 3</span><h3 class="h3">Test</h3><p>Pick the questions and a time limit. Get a score and a full review.</p></div>
        </div>
      </section>`;

    heroDemo(SAMPLE_CARDS);
    // The rise-in plays once per visit, not every time you come back to the home page.
    later(() => document.body.classList.add('hero-seen'), 1200);

    // ----- deck list: search, filter and pagination -----
    const list = $('#deck-list'), pager = $('#deck-pager');
    let q = '', filter = 'all', page = 0, listSeq = 0;

    const pagerHTML = (current, total) => {
      if (total <= 1) return '';
      const start = Math.max(0, Math.min(current - 2, total - 5));
      const end = Math.min(total, start + 5);
      const out = [`<button type="button" class="page-btn" data-page="${current - 1}" ${current === 0 ? 'disabled' : ''} aria-label="Previous page">‹</button>`];
      if (start > 0) {
        out.push(`<button type="button" class="page-btn" data-page="0">1</button>`);
        if (start > 1) out.push('<span class="page-gap">…</span>');
      }
      for (let p = start; p < end; p++) {
        out.push(`<button type="button" class="page-btn${p === current ? ' on' : ''}" data-page="${p}"${p === current ? ' aria-current="page"' : ''}>${p + 1}</button>`);
      }
      if (end < total) {
        if (end < total - 1) out.push('<span class="page-gap">…</span>');
        out.push(`<button type="button" class="page-btn" data-page="${total - 1}">${total}</button>`);
      }
      out.push(`<button type="button" class="page-btn" data-page="${current + 1}" ${current === total - 1 ? 'disabled' : ''} aria-label="Next page">›</button>`);
      return out.join('');
    };

    const renderPage = (r) => {
      const offset = r.page * PAGE_SIZE;
      list.innerHTML = r.items.length ? r.items.map((d, k) => deckRowHTML(d, offset + k)).join('')
        : `<p class="empty-row">${q ? `No decks match “${esc(q)}”.`
          : filter === 'favorites' ? 'No favorite decks yet. Press the star on a deck to add it here.'
          : filter === 'public' ? 'No public decks yet. Make one public in its editor.'
          : filter === 'private' ? 'No private decks.'
          : 'No decks yet. Create one or import a file.'}</p>`;
      page = r.page;
      pager.innerHTML = pagerHTML(r.page, r.totalPages);
      const where = signedIn ? 'Saved to your account.' : 'Stored in this browser.';
      const label = filter === 'favorites' ? plural(r.totalItems, 'favorite deck')
        : filter === 'public' ? plural(r.totalItems, 'public deck')
        : filter === 'private' ? plural(r.totalItems, 'private deck')
        : plural(r.totalItems, 'deck');
      $('#deck-count').textContent = q ? `${plural(r.totalItems, 'deck')} matching “${q}”.` : `${label}. ${where}`;
    };

    const fetchPage = async (wanted = 0) => {
      const mySeq = ++listSeq;
      try {
        let r;
        if (filter === 'favorites') {
          // Favorites can point at your own decks or public ones, so load them by id and filter in the browser.
          const needle = q.trim().toLowerCase();
          const loaded = await Promise.all(Store.favorites().map((id) => store.get(id).catch(() => null)));
          const items = loaded.filter((d) => d && (!needle
              || d.title.toLowerCase().includes(needle)
              || (d.description || '').toLowerCase().includes(needle)
              || (d.tags || []).some((t) => t.includes(needle))))
            .map((d) => ({ ...d, cardCount: d.cards.length, preview: d.cards.slice(0, 4).map((c) => c.term),
              best: d.best ?? null, known: Store.countStates(d).known }));
          const totalPages = Math.ceil(items.length / PAGE_SIZE);
          const at = totalPages ? Math.min(wanted, totalPages - 1) : 0;
          r = { items: items.slice(at * PAGE_SIZE, (at + 1) * PAGE_SIZE), page: at, size: PAGE_SIZE,
            totalItems: items.length, totalPages };
        } else {
          r = await store.list({ q, page: wanted, size: PAGE_SIZE,
            visibility: filter === 'all' ? '' : filter.toUpperCase() });
        }
        if (mySeq === listSeq && !ctx.stale()) renderPage(r);
      } catch (e) { toast(errorText(e), 'bad'); }
    };

    renderPage(first);
    renderStudyNow(ctx);
    seg($('#deck-filter'), (v) => { filter = v; fetchPage(0); });
    $('#deck-q').addEventListener('input', debounce((e) => { q = e.target.value.trim(); fetchPage(0); }, 250));
    pager.addEventListener('click', (e) => {
      const b = e.target.closest('[data-page]');
      if (b && !b.disabled) fetchPage(+b.dataset.page);
    });
    const onFavorites = () => { if (filter === 'favorites') fetchPage(page); };
    document.addEventListener('favoriteschange', onFavorites);
    onCleanup(() => document.removeEventListener('favoriteschange', onFavorites));

    // ----- import / export -----
    const handle = async (files) => {
      const parsed = await importFiles(files);
      if (!parsed.length) return;
      try {
        await store.bulk(parsed);
        toast(`Imported ${plural(parsed.length, 'deck')}, ${plural(parsed.reduce((n, d) => n + d.cards.length, 0), 'card')}`);
        await route();
        $('#decks')?.scrollIntoView();
      } catch (e) { toast(errorText(e), 'bad'); }
    };
    $('#imp').onchange = (e) => { handle([...e.target.files]); e.target.value = ''; };
    const drop = $('#drop');
    $('input', drop).onchange = (e) => { handle([...e.target.files]); e.target.value = ''; };
    drop.addEventListener('dragover', (e) => { e.preventDefault(); drop.classList.add('over'); });
    drop.addEventListener('dragleave', () => drop.classList.remove('over'));
    drop.addEventListener('drop', (e) => { e.preventDefault(); drop.classList.remove('over'); handle([...e.dataTransfer.files]); });
    $$('[data-exp-all]').forEach((b) => { b.onclick = () => doExport(() => store.exportAll(), b.dataset.expAll); });

    // ----- first sign-in: offer to upload browser decks -----
    if ($('#migrate')) {
      $('#migrate-skip').onclick = () => { Store.dismissMigration(); $('#migrate').remove(); };
      $('#migrate-go').onclick = async (e) => {
        e.target.disabled = true;
        try {
          const r = await Store.uploadLocal();
          toast(`Uploaded ${plural(r.created, 'deck')} to your account`);
          await route();
        } catch (err) { e.target.disabled = false; toast(errorText(err), 'bad'); }
      };
    }
  }

  const HANDLE_RULES = '3–24 characters: letters, numbers, - or _.';
  /** Live "is this handle free?" message under a handle input. */
  function attachHandleCheck(input, msg) {
    let checkSeq = 0;
    const check = debounce(async () => {
      const mySeq = ++checkSeq, value = input.value.trim();
      const mine = Store.session.me && Store.session.me.handle;
      if (!value || value.replace(/^@/, '').toLowerCase() === mine) {
        msg.textContent = HANDLE_RULES; msg.className = 'meta handle-msg'; return;
      }
      try {
        const r = await Store.checkHandle(value);
        if (mySeq !== checkSeq) return;
        msg.textContent = r.available ? `@${r.handle} is available.` : r.message;
        msg.className = `meta handle-msg ${r.available ? 'ok' : 'bad'}`;
      } catch { /* ignore; the submit will report problems */ }
    }, 250);
    input.addEventListener('input', check);
    check();
  }

  /* =============== views: welcome (choose a handle) =============== */
  async function viewWelcome() {
    const me = Store.session.me;
    if (!me || me.handle) { location.replace('#/'); return; }
    const suggestion = (me.name || me.email || '').split('@')[0].toLowerCase().normalize('NFKD')
      .replace(/[̀-ͯ]/g, '').replace(/[^a-z0-9_-]+/g, '').slice(0, 24);

    app.innerHTML = `
      <div class="welcome">
        <h1 class="h2">Welcome${me.name ? `, ${esc(me.name.split(' ')[0])}` : ''}.</h1>
        <p class="lede">Pick a handle. It's how others will see you if you make a deck public. You can change it later.</p>
        <form id="handle-form" class="handle-form" novalidate>
          <label class="field" for="handle"><span>Handle</span>
            <span class="handle-input"><span class="at">@</span><input id="handle" class="input" maxlength="24" autocomplete="off" spellcheck="false" value="${esc(suggestion)}"></span>
          </label>
          <p class="meta handle-msg" id="handle-msg" aria-live="polite">3–24 characters: letters, numbers, - or _.</p>
          <button class="btn btn-primary btn-lg" type="submit" id="handle-go">Continue</button>
        </form>
      </div>`;

    const input = $('#handle'), msg = $('#handle-msg');
    attachHandleCheck(input, msg);
    input.focus();
    input.select();

    $('#handle-form').onsubmit = async (e) => {
      e.preventDefault();
      $('#handle-go').disabled = true;
      try {
        await Store.setHandle(input.value.trim());
        store = Store.current();
        renderAccount();
        toast(`You're @${Store.session.me.handle}`);
        location.hash = '#/';
      } catch (err) {
        msg.textContent = errorText(err);
        msg.className = 'meta handle-msg bad';
        $('#handle-go').disabled = false;
      }
    };
  }

  function viewSigninFailed() {
    toast('Sign-in didn\'t work. Please try again.', 'bad');
    location.replace('#/');
  }

  /* =============== views: deck =============== */
  const STATE_LABEL = { known: 'Known', learning: 'Learning', weak: 'Needs work', new: 'Not studied yet' };

  async function viewDeck(ctx, id) {
    const none = () => null;
    await ctx.load(settled());
    const [deck, flashS, learnS] = await ctx.load(Promise.all([
      store.get(id), store.getStudy(id, 'flash').catch(none), store.getStudy(id, 'learn').catch(none)]));
    const few = deck.cards.length < 2;
    const n = Store.countStates(deck);
    const stateOf = (c) => Store.cardState(deck.cardStats[c.id]);
    const signedIn = store.kind === 'api';
    const hint = (st, mode) => (st && st.done > 0 ? `<span class="resume-hint">Resume · ${sessionLine({ ...st, mode })}</span>` : '');
    const masteryNote = n.new === deck.cards.length ? 'Answer cards in learn or test mode to track them.'
      : n.known === deck.cards.length ? 'Every card known.' : '';

    app.innerHTML = `
      <a class="back" href="#/">All decks</a>
      <header class="page-head">
        <div>
          <h1 class="h2">${esc(deck.title)}</h1>
          <p class="lede">${deck.description ? `${esc(deck.description)} ` : ''}<span class="meta">${plural(deck.cards.length, 'card')}${deck.best != null ? ` · best test ${deck.best}%` : ''}${!deck.mine && deck.owner ? ` · by <a class="link" href="#/u/${esc(deck.owner.handle)}">@${esc(deck.owner.handle)}</a>` : ''}${deck.mine && deck.copiedFrom ? ` · copied from <a class="link" href="#/deck/${esc(deck.copiedFrom.deckId)}">@${esc(deck.copiedFrom.ownerHandle)}</a>` : ''}</span>
            ${deck.mine && signedIn ? `<span class="vis" title="${deck.visibility === 'PUBLIC' ? 'Anyone can find this deck on your profile' : 'Only you can see this deck'}">${deck.visibility === 'PUBLIC' ? 'Public' : 'Private'}</span>` : ''}</p>
          ${deck.tags && deck.tags.length ? `<div class="tags">${deck.tags.map((t) => `<a class="tag" href="#/explore?tag=${encodeURIComponent(t)}" title="Public decks tagged ${esc(t)}">${esc(t)}</a>`).join('')}</div>` : ''}
        </div>
        ${deck.mine ? `<div class="row-gap">
          <a class="btn btn-sm" href="#/edit/${esc(deck.id)}">Edit</a>
          <button class="btn btn-sm btn-danger" id="del">Delete</button>
        </div>` : ''}
      </header>
      ${socialHTML(deck)}

      <div class="modes">
        <a class="mode c-flash" href="#/flash/${esc(deck.id)}"><span class="step-label">Read</span><h3 class="h3">Flashcards</h3><p>Flip through the deck. Shuffle when you're ready.</p>${hint(flashS, 'flash')}</a>
        <a class="mode c-learn ${few ? 'disabled' : ''}" href="#/learn/${esc(deck.id)}"><span class="step-label">Practise</span><h3 class="h3">Learn</h3><p>Shuffled multiple choice until every card sticks.</p>${hint(learnS, 'learn')}</a>
        <a class="mode c-test ${few ? 'disabled' : ''}" href="#/test/${esc(deck.id)}"><span class="step-label">Check</span><h3 class="h3">Test</h3><p>Pick the questions, set a timer, get a score.</p></a>
      </div>

      ${deck.remote ? `<p class="mastery meta">You're studying as a guest, so progress on this deck isn't kept.
          ${Store.session.googleEnabled ? `<a class="link" href="${Store.signInUrl}">Sign in</a> or make a copy to track it.` : 'Make a copy to track it.'}</p>` : `
      <section class="mastery" aria-label="Your progress on this deck">
        <div class="mastery-bar" aria-hidden="true">
          ${['known', 'learning', 'weak', 'new'].map((k) => (n[k] ? `<span class="m-${k}" data-grow="${n[k]}"></span>` : '')).join('')}
        </div>
        <div class="mastery-legend">
          <span><i class="dot known"></i>Known <b>${n.known}</b></span>
          <span><i class="dot learning"></i>Learning <b>${n.learning}</b></span>
          <span><i class="dot weak"></i>Needs work <b>${n.weak}</b></span>
          <span><i class="dot new"></i>New <b>${n.new}</b></span>
          <span class="spacer"></span>
          ${n.weak && !few ? `<a class="btn btn-sm" id="practise-weak" href="#/learn/${esc(deck.id)}/weak">Practise ${n.weak === 1 ? 'the weak card' : `the ${n.weak} weak cards`}</a>`
            : `<span class="meta">${masteryNote}</span>`}
        </div>
      </section>`}

      <div class="tools">
        <span class="meta">Export</span>
        ${['json', 'csv', 'txt', 'xlsx', 'xls'].map((f) => `<button class="btn btn-sm" data-exp="${f}">.${f}</button>`).join('')}
        <span class="spacer"></span>
        ${deck.mine ? `<label class="btn btn-sm">Import cards into this deck<input type="file" id="imp" accept="${IO.ACCEPT}" multiple hidden></label>` : ''}
      </div>

      <section class="section tight">
        <div class="cards-head">
          <h2 class="h3">Cards</h2>
          ${canStar(deck) ? '<div class="starred-bar" id="starred-bar"></div>' : ''}
        </div>
        <ol class="card-list${canStar(deck) ? ' with-star' : ''}">
          ${deck.cards.map((c, i) => `<li><span class="meta cl-num"><i class="dot ${stateOf(c)}" title="${STATE_LABEL[stateOf(c)]}"></i>${i + 1}</span><div class="cl-term">${esc(c.term)}</div><div class="cl-def">${esc(c.definition)}</div>${canStar(deck) ? starBtnHTML(deck, c.id) : ''}</li>`).join('')}
        </ol>
      </section>`;

    const renderStarredBar = () => {
      const bar = $('#starred-bar');
      if (!bar) return;
      const ids = new Set(deck.cards.map((c) => c.id));
      const count = (deck.starred || []).filter((x) => ids.has(x)).length;
      bar.innerHTML = count
        ? `<span class="meta"><span class="accent">★</span> ${count} starred</span>
           <a class="btn btn-sm" href="#/flash/${esc(deck.id)}/starred">Flip starred</a>
           ${few ? '' : `<a class="btn btn-sm" href="#/learn/${esc(deck.id)}/starred">Learn starred</a>`}`
        : '<span class="meta">Star a card (☆) to come back to it later.</span>';
    };
    renderStarredBar();
    $('.card-list').addEventListener('click', (e) => {
      const b = e.target.closest('[data-star]');
      if (b) toggleStar(deck, b.dataset.star, renderStarredBar);
    });

    sizeBars(app);
    $$('[data-exp]').forEach((b) => { b.onclick = () => doExport([deck], b.dataset.exp); });
    bindSocial(deck);
    if (!deck.mine) return;
    $('#del').onclick = async () => {
      if (!confirm(`Delete "${deck.title}"? This can't be undone.`)) return;
      try {
        await store.remove(deck.id);
        toast('Deck deleted');
        location.hash = '#/';
      } catch (e) { toast(errorText(e), 'bad'); }
    };
    $('#imp').onchange = async (e) => {
      const parsed = await importFiles([...e.target.files]);
      e.target.value = '';
      const cards = parsed.flatMap((d) => d.cards);
      if (!cards.length) return;
      try {
        await store.update(deck.id, { ...deck, cards: [...deck.cards, ...cards] });
        toast(`Added ${plural(cards.length, 'card')}`);
        route();
      } catch (err) { toast(errorText(err), 'bad'); }
    };
  }

  /* ----- deck page: likes, saves, copies, share links, reports ----- */
  const REASONS = [['SPAM', 'Spam or advertising'], ['OFFENSIVE', 'Offensive or inappropriate'],
    ['COPYRIGHT', 'Copied without permission'], ['OTHER', 'Something else']];
  const countText = (n, one, many) => `${n} ${n === 1 ? one : many}`;

  function socialHTML(deck) {
    const s = deck.stats || {};
    const isPublic = deck.visibility === 'PUBLIC';
    const signedIn = store.kind === 'api';
    if (deck.mine) {
      if (!signedIn) return '';
      return `<div class="social">
        ${deck.hidden ? '<p class="hidden-note">A moderator hid this deck after a report, so only you can see it. Edit it, or get in touch if you think that\'s a mistake.</p>' : ''}
        ${isPublic && !deck.hidden ? `<button class="btn btn-sm" id="share">Copy share link</button>
          <span class="meta deck-stats">${[countText(s.views || 0, 'view', 'views'), countText(s.likes || 0, 'like', 'likes'),
            countText(s.bookmarks || 0, 'save', 'saves'), countText(s.copies || 0, 'copy', 'copies')].join(' · ')}</span>`
          : !isPublic ? '<span class="meta">Private. Make it public in the editor to share it.</span>' : ''}
      </div>`;
    }
    const canAct = signedIn || Store.session.googleEnabled;
    const act = (id, label, pressed, count) => (signedIn
      ? `<button class="btn btn-sm toggle" id="${id}" aria-pressed="${Boolean(pressed)}"><span class="lbl">${label}</span>${count != null ? ` <span class="count">${count}</span>` : ''}</button>`
      : `<a class="btn btn-sm" href="${Store.signInUrl}" title="Sign in to ${label.toLowerCase()} decks">${label}${count != null ? ` <span class="count">${count}</span>` : ''}</a>`);
    return `<div class="social">
      ${canAct ? act('like', deck.liked ? 'Liked' : 'Like', deck.liked, s.likes || 0) : ''}
      ${canAct ? act('bookmark', deck.bookmarked ? 'Saved' : 'Save', deck.bookmarked, null) : ''}
      <button class="btn btn-sm" id="copy" title="${signedIn ? 'Add a private copy to your decks' : 'Copy into this browser'}">Make a copy</button>
      <button class="btn btn-sm" id="share">Copy share link</button>
      <span class="spacer"></span>
      ${signedIn ? '<button type="button" class="link-btn muted" id="report">Report</button>' : ''}
    </div>
    ${signedIn ? `<dialog class="dialog" id="report-dlg" aria-labelledby="report-title">
      <form id="report-form">
        <h2 class="h3" id="report-title">Report this deck</h2>
        <p class="meta">A moderator will take a look. The owner isn't told who reported it.</p>
        <div class="reasons" role="radiogroup">
          ${REASONS.map(([v, l], i) => `<label class="reason"><input type="radio" name="reason" value="${v}" ${i === 0 ? 'checked' : ''}><span>${l}</span></label>`).join('')}
        </div>
        <textarea id="report-details" class="input" rows="3" maxlength="500" placeholder="Anything that helps (optional)"></textarea>
        <div class="row-gap dialog-actions">
          <button type="button" class="btn btn-sm" id="report-cancel">Cancel</button>
          <button type="submit" class="btn btn-sm btn-primary" id="report-send">Send report</button>
        </div>
      </form>
    </dialog>` : ''}`;
  }

  async function copyLink(url) {
    try { await navigator.clipboard.writeText(url); toast('Link copied'); }
    catch { prompt('Copy this link:', url); }
  }

  function bindSocial(deck) {
    const share = $('#share');
    if (share) share.onclick = () => copyLink(Store.shareUrl(deck.shareId));
    const copy = $('#copy');
    if (copy) {
      copy.onclick = async () => {
        copy.disabled = true;
        try {
          const made = await store.copy(deck.id);
          toast(store.kind === 'api' ? 'Copied to your decks' : 'Copied into this browser');
          location.hash = `#/deck/${made.id}`;
        } catch (e) { copy.disabled = false; toast(errorText(e), 'bad'); }
      };
    }
    const toggle = (btn, fn, on, off) => {
      if (!btn || btn.tagName !== 'BUTTON') return;
      btn.onclick = async () => {
        const want = btn.getAttribute('aria-pressed') !== 'true';
        btn.disabled = true;
        try {
          const r = await fn(deck.id, want);
          btn.setAttribute('aria-pressed', r.active);
          $('.lbl', btn).textContent = r.active ? on : off;
          const c = $('.count', btn);
          if (c) c.textContent = r.count;
          if (btn.id === 'bookmark') toast(r.active ? 'Saved. Find it under Saved decks.' : 'Removed from saved decks');
        } catch (e) { toast(errorText(e), 'bad'); }
        btn.disabled = false;
      };
    };
    toggle($('#like'), store.like, 'Liked', 'Like');
    toggle($('#bookmark'), store.bookmark, 'Saved', 'Save');

    const dlg = $('#report-dlg');
    if (!dlg) return;
    $('#report').onclick = () => dlg.showModal();
    $('#report-cancel').onclick = () => dlg.close();
    $('#report-form').onsubmit = async (e) => {
      e.preventDefault();
      $('#report-send').disabled = true;
      try {
        await store.report(deck.id, { reason: $('input[name=reason]:checked', dlg).value, details: $('#report-details').value });
        dlg.close();
        toast('Thanks. A moderator will take a look.');
      } catch (err) { toast(errorText(err), 'bad'); }
      $('#report-send').disabled = false;
    };
    onCleanup(() => { if (dlg.open) dlg.close(); });
  }

  /* =============== views: edit / new =============== */
  async function viewEdit(ctx, id) {
    const existing = id ? await ctx.load(store.get(id)) : null;
    if (existing && !existing.mine) { location.replace(`#/deck/${existing.id}`); return; }
    const signedIn = store.kind === 'api';
    const visibility = existing ? existing.visibility : (Store.session.me && Store.session.me.defaultVisibility) || 'PRIVATE';
    const blank = () => ({ term: '', definition: '' });
    const initial = existing ? existing.cards : [blank(), blank(), blank()];
    const backHref = existing ? `#/deck/${esc(existing.id)}` : '#/';

    app.innerHTML = `
      <a class="back" href="${backHref}">${existing ? esc(existing.title) : 'All decks'}</a>
      <header class="page-head"><h1 class="h2">${existing ? 'Edit deck' : 'New deck'}</h1></header>
      <form id="form" class="editor" autocomplete="off" novalidate>
        <div class="field-grid">
          <div class="field"><label for="title">Title</label>
            <input id="title" class="input" maxlength="120" value="${esc(existing?.title || '')}" placeholder="e.g. Biology: cell structure"></div>
          <div class="field"><label for="desc">Description <span class="meta">optional</span></label>
            <input id="desc" class="input" maxlength="300" value="${esc(existing?.description || '')}" placeholder="What's this deck about?"></div>
          <div class="field field-wide"><label for="tags">Tags <span class="meta">optional, comma separated</span></label>
            <input id="tags" class="input" maxlength="320" value="${esc((existing?.tags || []).join(', '))}" placeholder="e.g. biology, exam-prep"></div>
          ${signedIn ? `<div class="field field-wide"><label>Who can see it</label>
            <div class="vis-row">${segHTML('vis', [['PRIVATE', 'Only me'], ['PUBLIC', 'Public']], visibility)}
              <span class="meta" id="vis-help"></span></div></div>` : ''}
        </div>

        <details class="bulk">
          <summary>Bulk add from a list or file <span class="plus" aria-hidden="true">+</span></summary>
          <div class="bulk-body">
            <textarea id="bulk" class="input" rows="6" placeholder="One card per line, term then definition:&#10;hola&#9;hello&#10;adiós - goodbye&#10;gracias; thank you"></textarea>
            <div class="row-gap">
              <select id="delim" class="input input-sm" aria-label="Separator">
                <option value="auto">Auto-detect separator</option>
                <option value="tab">Tab</option>
                <option value="dash">Dash ( - )</option>
                <option value="comma">Comma</option>
                <option value="semicolon">Semicolon</option>
                <option value="colon">Colon</option>
              </select>
              <button type="button" class="btn btn-sm" id="bulk-add">Add cards</button>
              <label class="btn btn-sm">Import a file<input type="file" id="ed-imp" accept="${IO.ACCEPT}" multiple hidden></label>
            </div>
          </div>
        </details>

        <div class="rows-head"><h2 class="h3">Cards</h2><span class="meta" id="count"></span></div>
        <div id="rows" class="rows"></div>
        <button type="button" class="add-row" id="add">Add card</button>

        <div class="savebar">
          <span class="meta">Tab out of the last definition to add another card.</span>
          <div class="row-gap">
            <a class="btn" href="${backHref}">Cancel</a>
            <button class="btn btn-primary" type="submit" id="save">Save deck</button>
          </div>
        </div>
      </form>`;

    const VIS_HELP = { PRIVATE: 'Only you can see and study this deck.', PUBLIC: 'Listed on your profile. Anyone signed in can study it.' };
    const getVis = signedIn ? seg($('#vis'), (v) => { $('#vis-help').textContent = VIS_HELP[v]; }) : () => undefined;
    if (signedIn) $('#vis-help').textContent = VIS_HELP[visibility];

    const rows = $('#rows');
    const rowHTML = (c) => `
      <div class="edit-row" data-id="${esc(c.id || '')}">
        <span class="meta row-num"></span>
        <textarea class="input in-term" rows="1" placeholder="Term" aria-label="Term" maxlength="1000">${esc(c.term)}</textarea>
        <textarea class="input in-def" rows="1" placeholder="Definition" aria-label="Definition" maxlength="4000">${esc(c.definition)}</textarea>
        <button type="button" class="icon-btn del" aria-label="Delete card" title="Delete card">✕</button>
      </div>`;
    const renumber = () => {
      $$('.edit-row', rows).forEach((r, i) => { $('.row-num', r).textContent = i + 1; });
      $('#count').textContent = plural(rows.children.length, 'card');
    };
    const addCards = (list, focus) => {
      rows.insertAdjacentHTML('beforeend', list.map(rowHTML).join(''));
      renumber();
      if (focus) $('.in-term', rows.lastElementChild).focus();
    };
    const appendImported = (list) => {
      if (!list.length) return toast('No cards found', 'bad');
      $$('.edit-row', rows).forEach((r) => {
        if (!$('.in-term', r).value.trim() && !$('.in-def', r).value.trim()) r.remove();
      });
      addCards(list);
      toast(`Added ${plural(list.length, 'card')}`);
    };

    addCards(initial);
    $('#add').onclick = () => addCards([blank()], true);
    rows.addEventListener('click', (e) => {
      const b = e.target.closest('.del');
      if (!b) return;
      b.closest('.edit-row').remove();
      renumber();
    });
    rows.addEventListener('keydown', (e) => {
      if (e.key === 'Tab' && !e.shiftKey && e.target.classList.contains('in-def') && e.target.closest('.edit-row') === rows.lastElementChild) {
        e.preventDefault();
        addCards([blank()], true);
      }
    });
    $('#bulk-add').onclick = () => {
      const list = IO.parseText($('#bulk').value, $('#delim').value);
      appendImported(list);
      if (list.length) $('#bulk').value = '';
    };
    $('#ed-imp').onchange = async (e) => {
      const parsed = await importFiles([...e.target.files]);
      e.target.value = '';
      if (!parsed.length) return;
      if (!$('#title').value.trim()) $('#title').value = parsed[0].title;
      appendImported(parsed.flatMap((d) => d.cards));
    };

    $('#form').onsubmit = async (e) => {
      e.preventDefault();
      const title = $('#title').value.trim();
      if (!title) { toast('Give your deck a title', 'bad'); $('#title').focus(); return; }
      const cards = $$('.edit-row', rows).map((r) => ({
        id: r.dataset.id || undefined,
        term: $('.in-term', r).value.trim(),
        definition: $('.in-def', r).value.trim(),
      })).filter((c) => c.term || c.definition);
      if (!cards.length) { toast('Add at least one card', 'bad'); return; }
      const input = {
        title, description: $('#desc').value.trim(), cards,
        tags: $('#tags').value.split(',').map((t) => t.trim()).filter(Boolean),
        visibility: getVis(),
        version: existing ? existing.version : undefined,
      };
      $('#save').disabled = true;
      try {
        const saved = existing ? await store.update(existing.id, input) : await store.create(input);
        toast('Deck saved');
        location.hash = `#/deck/${saved.id}`;
      } catch (err) {
        $('#save').disabled = false;
        toast(err.code === 'version-conflict'
          ? 'This deck was changed somewhere else. Copy your edits, then reload the page.'
          : errorText(err), 'bad');
      }
    };
    if (!existing) $('#title').focus();
  }

  /* =============== views: flashcards =============== */
  /** starredOnly: flip through just the starred cards. That run isn't saved as a session. */
  async function viewFlash(ctx, id, starredOnly) {
    await ctx.load(settled());
    const [deck, saved] = await ctx.load(Promise.all([
      store.get(id), starredOnly ? null : store.getStudy(id, 'flash').catch(() => null)]));
    const cards = starredOnly ? deck.cards.filter((c) => isStarred(deck, c.id)) : deck.cards;
    if (!cards.length) {
      app.innerHTML = `
        <a class="back" href="#/deck/${esc(deck.id)}">${esc(deck.title)}</a>
        <div class="empty">
          <h2 class="h2">No starred cards yet</h2>
          <p class="lede">Star a card (☆) on the deck page or while flipping, and it shows up here.</p>
          <a class="btn btn-primary" href="#/flash/${esc(deck.id)}">Flip the whole deck</a>
        </div>`;
      return;
    }
    let order = [...cards], i = 0, front = 'term', shuffled = false;
    const st = saved && saved.state;
    const resumed = Boolean(st && st.index > 0 && st.index < cards.length);
    if (resumed) {
      order = restoreOrder(deck, st.order);
      i = Math.min(st.index, order.length - 1);
      front = st.side === 'definition' ? 'definition' : 'term';
      shuffled = Boolean(st.shuffled);
    }
    let furthest = i;
    const saver = starredOnly ? { saw() {}, save() {} } : studySaver(deck.id, 'flash');
    const persist = (now = false) => saver.save(() => ({
      state: { order: order.map((c) => c.id), index: Math.min(i, order.length), side: front, shuffled },
      done: Math.min(i, order.length), total: order.length, finished: i >= order.length,
    }), now);

    app.innerHTML = `
      ${studyTop(deck, starredOnly ? 'Starred cards' : 'Flashcards')}
      ${resumed ? resumeNote(`Picked up where you left off, at card ${i + 1}.`) : ''}
      <div class="flip-wrap">
      ${canStar(deck) ? '<button type="button" class="star-btn flip-star" id="flip-star"></button>' : ''}
      <div class="flip" id="flip" role="button" tabindex="0" aria-label="Flip card">
        <div class="flip-inner">
          <div class="face face-front"><span class="face-tag" id="tag-f"></span><div class="face-text" id="txt-f"></div><span class="face-hint">Click or press Space to flip</span></div>
          <div class="face face-back"><span class="face-tag" id="tag-b"></span><div class="face-text" id="txt-b"></div></div>
        </div>
      </div>
      </div>
      <div class="empty" id="done" hidden>
        <h2 class="h2">That's all ${cards.length}.</h2>
        <p class="lede">Go around again, or check yourself with multiple choice.</p>
        <div class="row-gap center">
          <button class="btn" id="restart">Go again</button>
          ${deck.cards.length > 1 ? `<a class="btn btn-primary" href="#/learn/${esc(deck.id)}">Start learn mode</a>` : ''}
        </div>
      </div>
      <div class="flash-controls">
        <button class="btn" id="prev">Previous</button>
        <div class="row-gap">
          <button class="btn btn-sm toggle" id="shuf" aria-pressed="${shuffled}">Shuffle</button>
          <button class="btn btn-sm toggle" id="swap" aria-pressed="${front === 'definition'}">Definition first</button>
        </div>
        <button class="btn btn-primary" id="next">Next</button>
      </div>
      <p class="kbd-hint"><kbd>←</kbd> <kbd>→</kbd> navigate · <kbd>Space</kbd> flip · <kbd>S</kbd> shuffle${canStar(deck) ? ' · <kbd>M</kbd> star' : ''}</p>`;

    const flip = $('#flip');
    const setFlipped = (v, anim = true) => {
      if (!anim) flip.classList.add('no-anim');
      flip.classList.toggle('flipped', v);
      if (!anim) { void flip.offsetWidth; flip.classList.remove('no-anim'); }
    };
    const setText = (el, s) => { el.textContent = s || '—'; el.classList.toggle('long', isLong(s)); };
    const hideNote = () => $('#resume-note')?.remove();

    function render() {
      const n = order.length, done = i >= n;
      flip.hidden = done;
      $('#done').hidden = !done;
      $('#prev').disabled = i === 0;
      $('#next').disabled = done;
      $('#next').textContent = i === n - 1 ? 'Finish' : 'Next';
      setProgress(done ? n : i + 1, n, done ? `${n} of ${n}` : `${i + 1} of ${n}`);
      if (done) return;
      const c = order[i], back = front === 'term' ? 'definition' : 'term';
      $('#tag-f').textContent = cap(front);
      $('#tag-b').textContent = cap(back);
      setText($('#txt-f'), c[front]);
      setText($('#txt-b'), c[back]);
      const sb = $('#flip-star');
      if (sb) { sb.dataset.star = c.id; paintStar(sb, isStarred(deck, c.id)); }
    }
    const starCurrent = () => { if (canStar(deck) && i < order.length) toggleStar(deck, order[i].id); };
    $('#flip-star')?.addEventListener('click', starCurrent);
    function go(d) {
      const ni = Math.max(0, Math.min(order.length, i + d));
      if (ni === i) return;
      i = ni;
      if (i > furthest) { saver.saw(i - furthest); furthest = i; }
      setFlipped(false, false);
      render();
      persist(i >= order.length);
    }
    const reset = () => { i = 0; furthest = 0; setFlipped(false, false); render(); };
    const toggleFlip = () => { if (!flip.hidden) setFlipped(!flip.classList.contains('flipped')); };
    const toggleShuffle = () => {
      shuffled = !shuffled;
      order = shuffled ? shuffle(cards) : [...cards];
      $('#shuf').setAttribute('aria-pressed', shuffled);
      hideNote(); reset(); persist();
      toast(shuffled ? 'Shuffled' : 'Original order');
    };

    flip.onclick = toggleFlip;
    $('#prev').onclick = () => go(-1);
    $('#next').onclick = () => go(1);
    $('#shuf').onclick = toggleShuffle;
    $('#swap').onclick = () => {
      front = front === 'term' ? 'definition' : 'term';
      $('#swap').setAttribute('aria-pressed', front === 'definition');
      setFlipped(false, false); render(); persist();
    };
    $('#restart').onclick = () => { if (shuffled) order = shuffle(cards); reset(); };
    if (resumed) {
      $('#restart-session').onclick = () => {
        order = shuffled ? shuffle(cards) : [...cards];
        hideNote(); reset(); persist();
      };
    }
    onKey((e) => {
      if (e.key === 'ArrowRight') go(1);
      else if (e.key === 'ArrowLeft') go(-1);
      else if (e.key === ' ' || e.key === 'Enter' || e.key === 'ArrowUp' || e.key === 'ArrowDown') {
        if (e.target.closest('button, a') && e.target !== flip) return;
        e.preventDefault(); toggleFlip();
      } else if (e.key.toLowerCase() === 's') toggleShuffle();
      else if (e.key.toLowerCase() === 'm') starCurrent();
    });
    render();
  }

  /* =============== views: learn =============== */
  /**
   * subset 'weak' or 'starred': practise just the cards marked "needs work", or the ones you starred.
   * Those runs aren't saved as a session, but answers still count.
   */
  async function viewLearn(ctx, id, subset) {
    await ctx.load(settled());
    const [deck, saved] = await ctx.load(Promise.all([
      store.get(id), subset ? null : store.getStudy(id, 'learn').catch(() => null)]));
    if (deck.cards.length < 2) return needMore(deck, 'Learn');
    const pool = subset === 'weak' ? deck.cards.filter((c) => Store.cardState(deck.cardStats[c.id]) === 'weak')
      : subset === 'starred' ? deck.cards.filter((c) => isStarred(deck, c.id)) : deck.cards;
    if (!pool.length) {
      app.innerHTML = `
        <a class="back" href="#/deck/${esc(deck.id)}">${esc(deck.title)}</a>
        <div class="empty">
          <h2 class="h2">${subset === 'starred' ? 'No starred cards yet' : 'No weak cards right now'}</h2>
          <p class="lede">${subset === 'starred' ? 'Star a card (☆) on the deck page or while flipping, and it shows up here.'
            : 'Cards you miss in learn or test mode show up here.'}</p>
          <a class="btn btn-primary" href="#/learn/${esc(deck.id)}">Learn the whole deck</a>
        </div>`;
      return;
    }
    const total = pool.length;
    let dir = 'term', queue, mastered, attempts, correctN, misses, cur, locked, waiting, pending;
    const saver = studySaver(deck.id, subset ? null : 'learn');
    const snapshot = (finished) => () => ({
      state: { order: queue.map((c) => c.id), index: 0, side: dir, shuffled: true, mastered: [...mastered],
        attempts, correct: correctN, misses: Object.fromEntries(misses) },
      done: mastered.size, total, finished,
    });

    // Resume the saved session, if there is one with cards left.
    const st = saved && saved.state;
    let resumed = false;
    if (st) {
      const ids = new Set(pool.map((c) => c.id));
      const m = new Set((st.mastered || []).filter((x) => ids.has(x)));
      const q = restoreOrder(deck, st.order, { exclude: m });
      if (q.length) {
        resumed = true;
        dir = st.side === 'definition' ? 'definition' : 'term';
        queue = q; mastered = m; attempts = st.attempts || 0; correctN = st.correct || 0;
        misses = new Map(Object.entries(st.misses || {}).filter(([k]) => ids.has(k)));
      }
    }

    app.innerHTML = `
      ${studyTop(deck, subset === 'starred' ? 'Starred cards' : subset === 'weak' ? 'Weak cards' : 'Learn')}
      ${resumed ? resumeNote(`Picked up where you left off: ${mastered.size} of ${total} mastered.`) : ''}
      <div class="learn-opts">
        <span class="meta">Prompt with</span>
        ${segHTML('dir', [['term', 'Term'], ['definition', 'Definition']], dir)}
      </div>
      <div id="stage"></div>
      <p class="kbd-hint"><kbd>1</kbd>–<kbd>4</kbd> answer · <kbd>Enter</kbd> continue</p>`;
    const stage = $('#stage');
    seg($('#dir'), (v) => { dir = v; $('#resume-note')?.remove(); start(); });
    if (resumed) {
      $('#restart-session').onclick = () => {
        $('#resume-note').remove();
        store.discardStudy(deck.id, 'learn').catch(() => {});
        start();
      };
    }

    function start() {
      clearTimeout(pending);
      queue = shuffle(pool); mastered = new Set(); attempts = 0; correctN = 0; misses = new Map();
      next();
    }
    function next() {
      clearTimeout(pending);
      locked = false; waiting = false;
      if (!queue.length) return finish();
      cur = makeQuestion(queue.shift(), deck.cards, dir);
      setProgress(mastered.size, total, `${mastered.size} of ${total} mastered`);
      stage.innerHTML = `
        <div class="q-panel">
          <span class="face-tag">${cap(cur.dir)}</span>
          <div class="q-text ${isLong(cur.prompt) ? 'long' : ''}">${esc(cur.prompt)}</div>
        </div>
        ${optionsHTML(cur)}
        <div class="feedback" id="fb" aria-live="polite"></div>`;
    }
    function choose(k) {
      if (locked || !cur.options[k]) return;
      locked = true; attempts++;
      const ok = cur.options[k] === cur.answer;
      $$('.opt', stage).forEach((b, j) => {
        if (cur.options[j] === cur.answer) b.classList.add('correct');
        else if (j === k) b.classList.add('wrong');
        else b.classList.add('dim');
      });
      saver.answer(cur.card.id, ok);
      if (ok) {
        correctN++; mastered.add(cur.card.id);
        setProgress(mastered.size, total, `${mastered.size} of ${total} mastered`);
        $('#fb').innerHTML = '<span class="fb-ok">Correct.</span>';
        pending = later(next, 800);
      } else {
        misses.set(cur.card.id, (misses.get(cur.card.id) || 0) + 1);
        queue.splice(Math.min(2, queue.length), 0, cur.card);
        waiting = true;
        $('#fb').innerHTML = '<span class="fb-bad">Not quite. This card will come back.</span><button class="btn btn-sm" id="cont">Continue</button>';
        $('#cont').onclick = cont;
      }
      // The queue now says what comes next, so resuming starts at the next question.
      if (queue.length) saver.save(snapshot(false));
    }
    function cont() { if (waiting) next(); }
    function finish() {
      saver.save(snapshot(true), true);
      const acc = attempts ? Math.round((correctN / attempts) * 100) : 0;
      const tough = [...misses.entries()].sort((a, b) => b[1] - a[1]).slice(0, 5)
        .map(([cid, n]) => ({ c: deck.cards.find((x) => x.id === cid), n })).filter((x) => x.c);
      setProgress(total, total, `${total} of ${total} mastered`);
      stage.innerHTML = `
        <div class="result">
          <div>
            <span class="step-label">Session complete</span>
            <div class="score">${acc}%</div>
            <p class="lede">First-try accuracy. All ${plural(total, 'card')} mastered in ${plural(attempts, 'answer')}.</p>
            <div class="row-gap">
              <button class="btn btn-primary" id="again">Learn again</button>
              <a class="btn" href="#/test/${esc(deck.id)}">Take a test</a>
              <a class="btn" href="#/deck/${esc(deck.id)}">Back to the deck</a>
            </div>
          </div>
          <div class="tough">
            <h3 class="h3">${tough.length ? 'Toughest cards' : 'No misses'}</h3>
            ${tough.length ? `<ul>${tough.map(({ c, n }) => `<li><span class="cl-term">${esc(c.term)}</span><span class="cl-def">${esc(c.definition)}</span><span class="meta">${n}× missed</span></li>`).join('')}</ul>`
              : '<p class="lede">Clean run. Try a timed test next.</p>'}
          </div>
        </div>`;
      $('#again').onclick = start;
    }

    stage.addEventListener('click', (e) => {
      const b = e.target.closest('.opt');
      if (b) choose(+b.dataset.k);
    });
    onKey((e) => {
      if (/^[1-4]$/.test(e.key)) { if (!locked) choose(+e.key - 1); }
      else if ((e.key === 'Enter' || e.key === ' ') && waiting) { e.preventDefault(); cont(); }
    });
    if (resumed) next(); else start();
  }

  /* =============== views: test =============== */
  const RANKS = [[90, 'S'], [75, 'A'], [60, 'B'], [40, 'C'], [0, 'D']];

  async function viewTest(ctx, id) {
    const deck = await ctx.load(store.get(id));
    if (deck.cards.length < 2) return needMore(deck, 'Test');
    const n = deck.cards.length;
    let last = { count: Math.min(10, n), minutes: 5, dir: 'term', mode: 'random', picked: new Set() };
    setup();

    function setup() {
      app.innerHTML = `
        <a class="back" href="#/deck/${esc(deck.id)}">${esc(deck.title)}</a>
        <header class="page-head"><div><h1 class="h2">Set up a test</h1><p class="lede">${plural(n, 'card')} available.</p></div></header>
        <form class="test-setup" id="setup">
          <div class="setup-grid">
            <div class="field" id="count-field"><label for="count">Number of questions</label>
              <div class="range-row"><input type="range" id="count" min="1" max="${n}" value="${last.count}"><output id="count-out">${last.count}</output></div></div>
            <div class="field"><label>Time limit</label>
              ${segHTML('time', [[0, 'None'], [1, '1 min'], [2, '2 min'], [5, '5 min'], [10, '10 min'], [20, '20 min']].map(([v, l]) => [String(v), l]), String(last.minutes))}</div>
            <div class="field"><label>Prompt with</label>
              ${segHTML('tdir', [['term', 'Term'], ['definition', 'Definition'], ['mixed', 'Mixed']], last.dir)}</div>
            <div class="field"><label>Questions from</label>
              ${segHTML('pickmode', [['random', 'Random'], ['pick', 'Hand-pick']], last.mode)}</div>
          </div>
          <div class="picker" id="picker" ${last.mode === 'pick' ? '' : 'hidden'}>
            <div class="picker-head">
              <span class="meta"><span class="accent" id="pick-n">0</span> selected</span>
              <div class="row-gap"><button type="button" class="btn btn-sm" id="pick-all">Select all</button><button type="button" class="btn btn-sm" id="pick-none">Clear</button></div>
            </div>
            <div class="picker-list">
              ${deck.cards.map((c) => `<label class="pick"><input type="checkbox" value="${esc(c.id)}" ${last.picked.has(c.id) ? 'checked' : ''}><span class="cl-term">${esc(c.term)}</span><span class="cl-def">${esc(c.definition)}</span></label>`).join('')}
            </div>
          </div>
          <div class="setup-foot"><button class="btn btn-primary btn-lg" type="submit">Start test</button></div>
        </form>`;

      const getTime = seg($('#time'));
      const getDir = seg($('#tdir'));
      const syncPick = () => { $('#pick-n').textContent = $$('#picker input:checked').length; };
      const getMode = seg($('#pickmode'), (v) => {
        $('#picker').hidden = v !== 'pick';
        $('#count-field').classList.toggle('disabled', v === 'pick');
      });
      $('#count-field').classList.toggle('disabled', last.mode === 'pick');
      $('#count').oninput = (e) => { $('#count-out').textContent = e.target.value; };
      $('#picker').addEventListener('change', syncPick);
      $('#pick-all').onclick = () => { $$('#picker input').forEach((x) => { x.checked = true; }); syncPick(); };
      $('#pick-none').onclick = () => { $$('#picker input').forEach((x) => { x.checked = false; }); syncPick(); };
      syncPick();

      $('#setup').onsubmit = (e) => {
        e.preventDefault();
        const mode = getMode();
        const picked = new Set($$('#picker input:checked').map((x) => x.value));
        let cards;
        if (mode === 'pick') {
          if (!picked.size) return toast('Pick at least one card', 'bad');
          cards = shuffle(deck.cards.filter((c) => picked.has(c.id)));
        } else cards = shuffle(deck.cards).slice(0, +$('#count').value);
        last = { count: +$('#count').value, minutes: +getTime(), dir: getDir(), mode, picked };
        run(cards);
      };
    }

    function run(cards) {
      const { minutes, dir } = last;
      const qs = cards.map((c) => makeQuestion(c, deck.cards, dir === 'mixed' ? pick(['term', 'definition']) : dir));
      const answers = new Array(qs.length).fill(null);
      const started = Date.now();
      const endAt = minutes ? started + minutes * 60000 : 0;
      let finished = false;
      window.scrollTo(0, 0);

      app.innerHTML = `
        <div class="testbar">
          <div class="testbar-inner">
            <span class="tb-title">${esc(deck.title)}</span>
            <span class="meta"><span id="ans-n">0</span> of ${qs.length} answered</span>
            <span class="clock" id="clock" title="${minutes ? 'Time remaining' : 'Elapsed'}">${minutes ? fmtTime(minutes * 60000) : '00:00'}</span>
            <button class="btn btn-sm btn-primary" id="submit">Submit</button>
          </div>
          <div class="progress"><div class="progress-bar" id="tprog"></div></div>
        </div>
        <ol class="test-list">
          ${qs.map((q, i) => `
            <li class="test-q" id="q${i}">
              <div class="tq-head"><span class="meta">${i + 1}.</span><span class="face-tag">${cap(q.dir)}</span></div>
              <div class="q-text sm">${esc(q.prompt)}</div>
              ${optionsHTML(q, i)}
            </li>`).join('')}
        </ol>
        <div class="row-gap center"><button class="btn btn-primary btn-lg" id="submit2">Submit test</button></div>`;

      $('.test-list').addEventListener('click', (e) => {
        const b = e.target.closest('.opt');
        if (!b || finished) return;
        const box = b.closest('.options'), qi = +box.dataset.q;
        answers[qi] = +b.dataset.k;
        $$('.opt', box).forEach((x) => x.classList.toggle('selected', x === b));
        const done = answers.filter((a) => a !== null).length;
        $('#ans-n').textContent = done;
        $('#tprog').style.width = `${(done / qs.length) * 100}%`;
      });

      const clock = $('#clock');
      const tick = () => {
        if (!minutes) { clock.textContent = fmtTime(Date.now() - started); return; }
        const rem = endAt - Date.now();
        clock.textContent = fmtTime(rem);
        clock.classList.toggle('warn', rem <= 60000 && rem > 15000);
        clock.classList.toggle('crit', rem <= 15000);
        if (rem <= 0) submit(true);
      };
      const timer = setInterval(tick, 250);
      onCleanup(() => clearInterval(timer));

      function submit(auto) {
        if (finished) return;
        if (!auto) {
          const un = answers.filter((a) => a === null).length;
          if (un && !confirm(`${plural(un, 'question')} unanswered. Submit anyway?`)) return;
        }
        finished = true;
        clearInterval(timer);
        results(qs, answers, Math.min(Date.now(), endAt || Infinity) - started, auto);
      }
      $('#submit').onclick = () => submit(false);
      $('#submit2').onclick = () => submit(false);
    }

    async function results(qs, answers, elapsed, auto) {
      const right = (i) => answers[i] !== null && qs[i].options[answers[i]] === qs[i].answer;
      const correct = qs.filter((_, i) => right(i)).length;
      const pct = Math.round((correct / qs.length) * 100);
      const rank = RANKS.find(([min]) => pct >= min)[1];
      const prevBest = deck.best;
      try {
        // Unanswered counts as missed for the per-card stats.
        const answers = qs.map((q, i) => ({ cardId: q.card.id, correct: right(i) }));
        const progress = await store.recordTest(deck.id, correct, qs.length, answers);
        deck.best = progress.bestTestPct;
      } catch (e) {
        deck.best = Math.max(deck.best ?? 0, pct);
        toast(`Your score couldn't be saved: ${errorText(e)}`, 'bad');
      }
      if (ctx.stale()) return;
      const wrongCards = qs.filter((_, i) => !right(i)).map((q) => q.card);
      window.scrollTo(0, 0);

      app.innerHTML = `
        <a class="back" href="#/deck/${esc(deck.id)}">${esc(deck.title)}</a>
        <div class="result">
          <div>
            <span class="step-label">${auto ? "Time's up" : 'Test complete'}${prevBest == null || pct > prevBest ? ' · new best' : ''}</span>
            <div class="score">${correct}<span>/${qs.length}</span></div>
            <p class="lede">${pct}% correct in ${fmtTime(elapsed)}. Your best on this deck is ${deck.best}%.</p>
            <div class="row-gap">
              <button class="btn btn-primary" id="retake">Retake these questions</button>
              ${wrongCards.length && wrongCards.length < qs.length ? `<button class="btn" id="retry-wrong">Retry the ${wrongCards.length} missed</button>` : ''}
              <button class="btn" id="new">New test</button>
            </div>
          </div>
          <div class="rank" aria-label="Rank ${rank}"><span class="meta">Rank</span><b>${rank}</b></div>
        </div>
        <section class="section tight">
          <div class="section-head">
            <h2 class="h3">Review</h2>
            ${segHTML('filter', [['all', 'All'], ['wrong', `Mistakes (${qs.length - correct})`]], 'all')}
          </div>
          <ol class="review" id="review">
            ${qs.map((q, i) => {
              const ok = right(i), ans = answers[i];
              return `<li class="${ok ? 'ok' : 'bad'}">
                <span class="meta">${i + 1}.</span>
                <div>
                  <div class="rv-prompt">${esc(q.prompt)}</div>
                  <div class="rv-line"><span class="rv-tag">${ok ? 'Correct' : 'You said'}</span><span class="rv-ans">${ans === null ? '<i>no answer</i>' : esc(q.options[ans])}</span></div>
                  ${ok ? '' : `<div class="rv-line rv-correct"><span class="rv-tag">Answer</span>${esc(q.answer)}</div>`}
                </div>
              </li>`;
            }).join('')}
          </ol>
        </section>`;

      seg($('#filter'), (v) => $('#review').classList.toggle('only-wrong', v === 'wrong'));
      $('#retake').onclick = () => run(shuffle(qs.map((q) => q.card)));
      $('#new').onclick = setup;
      const rw = $('#retry-wrong');
      if (rw) rw.onclick = () => run(shuffle(wrongCards));
    }
  }

  /* =============== views: public profile =============== */
  async function viewProfile(ctx, handle) {
    if (!Store.session.online) return viewNotFound('Profiles need the server.');
    const [p, first] = await ctx.load(Promise.all([Store.profile(handle), Store.profileDecks(handle, 0, PAGE_SIZE)]));
    const me = Store.session.me;
    const own = Boolean(me && me.handle === p.handle);
    // Guests can open public decks too (read-only; progress isn't kept).
    const rowHref = (d) => `#/deck/${esc(d.id)}`;

    app.innerHTML = `
      <header class="profile-head">
        ${avatarHTML(p, 'avatar avatar-lg')}
        <div class="profile-who">
          <h1 class="h2">${esc(p.name || p.handle)}</h1>
          <p class="meta">@${esc(p.handle)} · Joined ${esc(monthYear(p.joinedAt))}</p>
          ${p.bio ? `<p class="profile-bio">${esc(p.bio)}</p>` : ''}
        </div>
        ${own ? '<a class="btn btn-sm" href="#/settings">Edit profile</a>' : ''}
      </header>
      <section class="section tight">
        <div class="section-head">
          <h2 class="h3">Public decks</h2>
          <span class="meta">${plural(p.publicDecks, 'deck')}</span>
        </div>
        <div class="deck-list" id="pd-list"></div>
        <div class="row-gap center more-row"><button class="btn btn-sm" id="more" hidden>Load more</button></div>
      </section>`;

    const list = $('#pd-list'), more = $('#more');
    let nextPage = 0, shown = 0;
    const renderPage = (r) => {
      if (!r.items.length && !shown) {
        list.innerHTML = `<p class="empty-row">${own ? 'Nothing public yet. Open a deck\'s editor and set it to Public to list it here.' : `@${esc(p.handle)} hasn't shared any decks yet.`}</p>`;
      }
      list.insertAdjacentHTML('beforeend', r.items.map((d, k) => deckRowHTML(d, shown + k, { href: rowHref(d), publicRow: true })).join(''));
      shown += r.items.length;
      nextPage = r.page + 1;
      more.hidden = nextPage >= r.totalPages;
    };
    renderPage(first);
    more.onclick = async () => {
      try { const r = await Store.profileDecks(p.handle, nextPage, PAGE_SIZE); if (!ctx.stale()) renderPage(r); }
      catch (e) { toast(errorText(e), 'bad'); }
    };
  }

  /* =============== views: settings =============== */
  async function viewSettings() {
    const me = Store.session.me;
    if (!me || !me.handle) { location.replace('#/'); return; }
    const tz = me.timeZone || 'UTC';

    app.innerHTML = `
      <header class="page-head"><div><h1 class="h2">Settings</h1><p class="lede">Signed in with Google as ${esc(me.email || me.name || '')}.</p></div>
        <a class="btn btn-sm" href="#/u/${esc(me.handle)}">View your profile</a></header>

      <div class="settings">
        <section class="set-row">
          <div class="set-label"><h2 class="h3">Profile</h2><p class="meta">Shown on your public profile, next to any deck you make public.</p></div>
          <form class="set-body" id="profile-form" novalidate>
            <label class="field" for="handle"><span class="label">Handle</span>
              <span class="handle-input"><span class="at">@</span><input id="handle" class="input" maxlength="24" autocomplete="off" spellcheck="false" value="${esc(me.handle)}"></span>
            </label>
            <p class="meta handle-msg" id="handle-msg" aria-live="polite">${HANDLE_RULES}</p>
            <label class="field" for="bio"><span class="label">Bio <span class="meta" id="bio-n"></span></span>
              <textarea id="bio" class="input" rows="3" maxlength="160" placeholder="What are you studying?">${esc(me.bio || '')}</textarea>
            </label>
            <div><button class="btn btn-primary" type="submit" id="profile-save">Save profile</button></div>
          </form>
        </section>

        <section class="set-row">
          <div class="set-label"><h2 class="h3">New decks</h2><p class="meta">Who can see a deck when you first create it. You can change each deck in its editor.</p></div>
          <div class="set-body">
            ${segHTML('defvis', [['PRIVATE', 'Only me'], ['PUBLIC', 'Public']], me.defaultVisibility || 'PRIVATE')}
            <p class="meta">Your study days and streak use your time zone, <b class="tz">${esc(tz)}</b>, taken from this browser.</p>
          </div>
        </section>

        <section class="set-row">
          <div class="set-label"><h2 class="h3">Your data</h2><p class="meta">Every deck you own, in a file you can import again here or elsewhere.</p></div>
          <div class="set-body row-gap">
            <button class="btn btn-sm" data-exp-all="json">Download as JSON</button>
            <button class="btn btn-sm" data-exp-all="xlsx">Download as XLSX</button>
          </div>
        </section>

        <section class="set-row">
          <div class="set-label"><h2 class="h3">AI assistants</h2><p class="meta">Let Claude or another MCP client read and edit your decks, quiz you and save your progress. Each access token works like your sign-in, so keep it secret and revoke any you stop using.</p></div>
          <div class="set-body">
            <form class="row-gap token-new" id="token-form" novalidate>
              <input id="token-name" class="input" maxlength="60" placeholder="Name, e.g. Claude on my laptop" aria-label="Token name" autocomplete="off">
              <button class="btn btn-sm" type="submit">Create token</button>
            </form>
            <div id="token-created" class="token-created" hidden></div>
            <ul class="token-list" id="token-list"></ul>
          </div>
        </section>

        <section class="set-row">
          <div class="set-label"><h2 class="h3">Devices</h2><p class="meta">Signs you out on every browser and device, including this one.</p></div>
          <div class="set-body"><button class="btn btn-sm" id="signout-all">Sign out everywhere</button></div>
        </section>

        <section class="set-row set-danger">
          <div class="set-label"><h2 class="h3">Delete account</h2><p class="meta">Deletes your account, decks, progress and streak. Your public decks disappear for everyone who studied them. This can't be undone.</p></div>
          <form class="set-body" id="delete-form" novalidate>
            <label class="field" for="del-confirm"><span class="label">Type <b>@${esc(me.handle)}</b> to confirm</span>
              <input id="del-confirm" class="input" autocomplete="off" spellcheck="false"></label>
            <div><button class="btn btn-sm btn-danger-solid" type="submit" id="del-acct" disabled>Delete my account</button></div>
          </form>
        </section>
      </div>`;

    // profile
    const handle = $('#handle'), bio = $('#bio');
    attachHandleCheck(handle, $('#handle-msg'));
    const bioCount = () => { $('#bio-n').textContent = `${bio.value.length}/160`; };
    bio.addEventListener('input', bioCount); bioCount();
    $('#profile-form').onsubmit = async (e) => {
      e.preventDefault();
      $('#profile-save').disabled = true;
      try {
        const wanted = handle.value.trim().replace(/^@/, '').toLowerCase();
        if (wanted !== Store.session.me.handle) await Store.setHandle(wanted);
        await Store.updateSettings({ bio: bio.value });
        renderAccount();
        toast('Profile saved');
        viewSettings();
      } catch (err) {
        toast(errorText(err), 'bad');
        $('#profile-save').disabled = false;
      }
    };

    // defaults
    seg($('#defvis'), async (v) => {
      try {
        await Store.updateSettings({ defaultVisibility: v });
        toast(v === 'PUBLIC' ? 'New decks will be public' : 'New decks will be private');
      } catch (err) { toast(errorText(err), 'bad'); }
    });

    // data, devices
    $$('[data-exp-all]').forEach((b) => { b.onclick = () => doExport(() => store.exportAll(), b.dataset.expAll); });
    $('#signout-all').onclick = async () => {
      if (!confirm('Sign out on every device, including this one?')) return;
      try { await Store.signOutEverywhere(); } catch (err) { toast(errorText(err), 'bad'); }
    };

    // AI assistants (MCP)
    const mcpUrl = `${location.origin}/mcp`;
    const when = (t) => (t ? new Date(t).toLocaleDateString() : 'never');
    const renderTokens = async () => {
      try {
        const list = await Store.tokens.list();
        $('#token-list').innerHTML = list.length ? list.map((t) => `
          <li><span><b>${esc(t.name)}</b> <code>${esc(t.prefix)}…</code><br><span class="meta">Created ${esc(when(t.createdAt))} · last used ${esc(when(t.lastUsedAt))}</span></span>
            <button class="btn btn-sm" data-revoke="${esc(t.id)}">Revoke</button></li>`).join('')
          : '<li class="meta">No tokens yet.</li>';
        $$('[data-revoke]').forEach((b) => {
          b.onclick = async () => {
            if (!confirm('Revoke this token? Assistants using it stop working.')) return;
            try { await Store.tokens.revoke(b.dataset.revoke); renderTokens(); } catch (err) { toast(errorText(err), 'bad'); }
          };
        });
      } catch (err) { $('#token-list').innerHTML = `<li class="meta">${esc(errorText(err))}</li>`; }
    };
    renderTokens();
    $('#token-form').onsubmit = async (e) => {
      e.preventDefault();
      try {
        const { token } = await Store.tokens.create($('#token-name').value.trim());
        const cmd = `claude mcp add --transport http flashcards ${mcpUrl} --header "Authorization: Bearer ${token}"`;
        const box = $('#token-created');
        box.hidden = false;
        box.innerHTML = `<p class="meta">Copy it now: it won't be shown again.</p>
          <code class="token-value">${esc(token)}</code>
          <p class="meta">Server URL <code>${esc(mcpUrl)}</code>, header <code>Authorization: Bearer &lt;token&gt;</code>. For Claude Code:</p>
          <code class="token-value">${esc(cmd)}</code>
          <button class="btn btn-sm" type="button" id="token-copy">Copy command</button>`;
        $('#token-copy').onclick = () => navigator.clipboard.writeText(cmd).then(() => toast('Copied'));
        $('#token-name').value = '';
        renderTokens();
      } catch (err) { toast(errorText(err), 'bad'); }
    };

    // delete
    const confirmInput = $('#del-confirm');
    const matches = () => confirmInput.value.trim().replace(/^@/, '').toLowerCase() === me.handle;
    confirmInput.addEventListener('input', () => { $('#del-acct').disabled = !matches(); });
    $('#delete-form').onsubmit = async (e) => {
      e.preventDefault();
      if (!matches() || !confirm('Delete your account and everything in it? This can\'t be undone.')) return;
      $('#del-acct').disabled = true;
      try { await Store.deleteAccount(confirmInput.value.trim()); }
      catch (err) { toast(errorText(err), 'bad'); $('#del-acct').disabled = false; }
    };
  }

  /* =============== views: explore =============== */
  const SORTS = { relevant: 'Best match', popular: 'Popular', new: 'Newest' };

  async function viewExplore(ctx, query) {
    if (!Store.session.online) return viewNotFound('Explore needs the server.');
    const params = new URLSearchParams(query || '');
    let q = (params.get('q') || '').trim(), tag = params.get('tag') || '', sort = params.get('sort') || '';
    let length = params.get('length') || 'any';
    const effectiveSort = () => (sort === 'relevant' && !q ? 'popular' : sort || (q ? 'relevant' : 'popular'));
    const request = (page) => ({ q, tag, sort: effectiveSort(), length, page, size: PAGE_SIZE });
    const [first, tags] = await ctx.load(Promise.all([Store.explore(request(0)), Store.exploreTags(16).catch(() => [])]));

    app.innerHTML = `
      <header class="page-head"><div><h1 class="h2">Explore</h1>
        <p class="lede">Public decks from everyone. Open one to study it, save it for later, or make your own copy.</p></div></header>
      <div class="explore-tools">
        <input type="search" class="input search" id="ex-q" placeholder="Search decks, cards, tags or @people" aria-label="Search public decks" autocomplete="off" value="${esc(q)}">
        <div class="tag-row" id="ex-tags"></div>
        <div class="filter-row"><span id="ex-sort"></span>
          ${segHTML('ex-length', [['any', 'Any length'], ['short', 'Under 20'], ['medium', '20–50'], ['long', 'Over 50']], length)}</div>
      </div>
      <p class="meta ex-count" id="ex-count" aria-live="polite"></p>
      <div class="deck-list" id="ex-list"></div>
      <div class="row-gap center more-row"><button class="btn btn-sm" id="more" hidden>Load more</button></div>`;

    const list = $('#ex-list'), more = $('#more');
    let shown = 0, nextPage = 0, seq = 0;

    const renderTags = () => {
      const names = tags.map((t) => t.tag);
      const chips = tag && !names.includes(tag) ? [{ tag, decks: null }, ...tags] : tags;
      $('#ex-tags').innerHTML = chips.map((t) => `<button type="button" class="tag tag-btn ${t.tag === tag ? 'on' : ''}" data-tag="${esc(t.tag)}" aria-pressed="${t.tag === tag}">${esc(t.tag)}${t.decks != null ? ` <span class="n">${t.decks}</span>` : ''}</button>`).join('');
    };
    const renderSort = () => {
      const opts = (q ? ['relevant', 'popular', 'new'] : ['popular', 'new']).map((v) => [v, SORTS[v]]);
      $('#ex-sort').innerHTML = segHTML('ex-sort-seg', opts, effectiveSort());
      seg($('#ex-sort-seg'), (v) => { sort = v; refresh(); });
    };
    const syncUrl = () => {
      const p = new URLSearchParams(Object.entries({ q, tag, sort, length: length === 'any' ? '' : length }).filter(([, v]) => v));
      history.replaceState(null, '', `#/explore${p.toString() ? `?${p}` : ''}`);
    };
    const render = (r, reset) => {
      if (reset) { list.innerHTML = ''; shown = 0; }
      if (!r.items.length && !shown) {
        list.innerHTML = `<p class="empty-row">${q || tag || length !== 'any'
          ? 'No public decks match. Try fewer words, another tag or any length.'
          : 'No public decks yet. Make one of yours public to be the first.'}</p>`;
      }
      list.insertAdjacentHTML('beforeend', r.items.map((d, k) => deckRowHTML(d, shown + k, { publicRow: true, owner: true })).join(''));
      shown += r.items.length;
      nextPage = r.page + 1;
      more.hidden = nextPage >= r.totalPages;
      const what = [q && `matching “${q}”`, tag && `tagged ${tag}`].filter(Boolean).join(', ');
      $('#ex-count').textContent = `${plural(r.totalItems, 'public deck')}${what ? ` ${what}` : ''}${q && effectiveSort() === 'relevant' ? ', best matches first' : ''}.`;
    };
    async function refresh() {
      const mine = ++seq;
      syncUrl();
      try {
        const r = await Store.explore(request(0));
        if (mine === seq && !ctx.stale()) render(r, true);
      } catch (e) { toast(errorText(e), 'bad'); }
    }

    renderTags(); renderSort(); render(first, true);
    $('#ex-q').addEventListener('input', debounce((e) => {
      const had = Boolean(q);
      q = e.target.value.trim();
      if (had !== Boolean(q)) renderSort(); // "Best match" only makes sense with a search
      refresh();
    }, 300));
    $('#ex-tags').addEventListener('click', (e) => {
      const b = e.target.closest('[data-tag]');
      if (!b) return;
      tag = tag === b.dataset.tag ? '' : b.dataset.tag;
      renderTags(); refresh();
    });
    seg($('#ex-length'), (v) => { length = v; refresh(); });
    more.onclick = async () => {
      try { const r = await Store.explore(request(nextPage)); if (!ctx.stale()) render(r, false); }
      catch (e) { toast(errorText(e), 'bad'); }
    };
    if (!q && !tag && matchMedia('(min-width: 861px)').matches) $('#ex-q').focus();
  }

  /* =============== views: share link, saved decks, moderation =============== */
  async function viewShareLink(ctx, shareId) {
    if (!Store.session.online) return viewNotFound('Share links need the server.');
    const r = await ctx.load(Store.resolveShare(shareId));
    location.replace(`#/deck/${r.id}`);
  }

  async function viewSaved(ctx) {
    if (store.kind !== 'api') { location.replace('#/'); return; }
    const first = await ctx.load(store.bookmarks(0, PAGE_SIZE));
    app.innerHTML = `
      <header class="page-head"><div><h1 class="h2">Saved decks</h1>
        <p class="lede">Public decks you saved. Study them as they are, or make a copy to change them.</p></div></header>
      <div class="deck-list" id="saved-list"></div>
      <div class="row-gap center more-row"><button class="btn btn-sm" id="more" hidden>Load more</button></div>`;
    const list = $('#saved-list'), more = $('#more');
    let shown = 0, nextPage = 0;
    const render = (r) => {
      if (!r.items.length && !shown) list.innerHTML = '<p class="empty-row">Nothing saved yet. Open someone\'s public deck and press Save.</p>';
      list.insertAdjacentHTML('beforeend', r.items.map((d, k) => deckRowHTML({ ...d, description: d.ownerHandle ? `by @${d.ownerHandle}` : d.description }, shown + k, { publicRow: true })).join(''));
      shown += r.items.length;
      nextPage = r.page + 1;
      more.hidden = nextPage >= r.totalPages;
    };
    render(first);
    more.onclick = async () => {
      try { const r = await store.bookmarks(nextPage, PAGE_SIZE); if (!ctx.stale()) render(r); }
      catch (e) { toast(errorText(e), 'bad'); }
    };
  }

  const REASON_LABEL = Object.fromEntries(REASONS);
  async function viewAdmin(ctx) {
    const me = Store.session.me;
    if (!me || me.role !== 'ADMIN') return viewNotFound();
    let status = 'open';
    app.innerHTML = `
      <header class="page-head"><div><h1 class="h2">Moderation</h1>
        <p class="lede">Reported public decks. Hiding a deck takes it off profiles and share links for everyone but its owner.</p></div>
        ${segHTML('status', [['open', 'Open'], ['resolved', 'Hidden'], ['dismissed', 'Dismissed']], status)}</header>
      <div class="reports" id="reports"></div>`;
    const box = $('#reports');
    const load = async () => {
      const r = await ctx.load(Store.admin.reports(status));
      box.innerHTML = r.items.length ? r.items.map((x) => `
        <article class="report" data-id="${esc(x.id)}" data-deck="${esc(x.deckId)}">
          <div class="report-main">
            <a class="deck-title" href="#/deck/${esc(x.deckId)}">${esc(x.deckTitle)}</a>
            <span class="meta">by @${esc(x.ownerHandle || '?')}${x.deckHidden ? ' · <span class="vis">Hidden</span>' : ''}${x.deckPublic ? '' : ' · now private'}</span>
            <p class="report-reason"><b>${esc(REASON_LABEL[x.reason] || x.reason)}</b>${x.details ? ` · ${esc(x.details)}` : ''}</p>
            <span class="meta">Reported by @${esc(x.reporterHandle || 'deleted user')} · ${esc(new Date(x.createdAt).toLocaleString())}</span>
          </div>
          <div class="row-gap">
            ${x.status === 'OPEN' ? '<button class="btn btn-sm" data-act="dismiss">Dismiss</button><button class="btn btn-sm btn-danger-solid" data-act="hide">Hide deck</button>' : ''}
            ${x.status === 'RESOLVED' && x.deckHidden ? '<button class="btn btn-sm" data-act="unhide">Unhide deck</button>' : ''}
          </div>
        </article>`).join('') : `<p class="empty-row">${status === 'open' ? 'No open reports.' : 'Nothing here.'}</p>`;
    };
    seg($('#status'), (v) => { status = v; load().catch((e) => { if (!(e instanceof Stale)) toast(errorText(e), 'bad'); }); });
    box.addEventListener('click', async (e) => {
      const b = e.target.closest('[data-act]');
      if (!b) return;
      const item = b.closest('.report');
      b.disabled = true;
      try {
        if (b.dataset.act === 'dismiss') await Store.admin.dismiss(item.dataset.id);
        else await Store.admin.setHidden(item.dataset.deck, b.dataset.act === 'hide');
        toast({ dismiss: 'Report dismissed', hide: 'Deck hidden', unhide: 'Deck visible again' }[b.dataset.act]);
        await load();
      } catch (err) { b.disabled = false; toast(errorText(err), 'bad'); }
    });
    await load();
  }

  /* =============== fallbacks =============== */
  function viewNotFound(why = 'That page doesn\'t exist, or the deck was deleted or made private.') {
    app.innerHTML = `
      <div class="empty">
        <h2 class="h2">Nothing here.</h2>
        <p class="lede">${esc(why)}</p>
        <a class="btn btn-primary" href="#/">Back to decks</a>
      </div>`;
  }
  function viewError(e) {
    app.innerHTML = `
      <div class="empty">
        <h2 class="h2">Something went wrong.</h2>
        <p class="lede">${esc(errorText(e))}</p>
        <button class="btn btn-primary" id="retry">Try again</button>
      </div>`;
    $('#retry').onclick = route;
  }

  /* =============== start =============== */
  (async () => {
    await Store.init();
    store = Store.current();
    renderAccount();
    route();
  })();
})();
