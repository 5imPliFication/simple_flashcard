(() => {
  'use strict';

  /* =============== utils =============== */
  const $ = (s, r = document) => r.querySelector(s);
  const $$ = (s, r = document) => [...r.querySelectorAll(s)];
  const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
  const uid = () => Math.random().toString(36).slice(2, 9) + Date.now().toString(36).slice(-4);
  const shuffle = (arr) => { const a = [...arr]; for (let i = a.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [a[i], a[j]] = [a[j], a[i]]; } return a; };
  const plural = (n, w) => `${n} ${w}${n === 1 ? '' : 's'}`;
  const pad = (n) => String(n).padStart(2, '0');
  const fmtTime = (ms) => { const s = Math.max(0, Math.ceil(ms / 1000)); return `${pad(Math.floor(s / 60))}:${pad(s % 60)}`; };
  const pick = (a) => a[Math.floor(Math.random() * a.length)];
  const cap = (s) => s.charAt(0).toUpperCase() + s.slice(1);
  const app = $('#app');

  /* =============== store =============== */
  const KEY = 'simple-flashcard.v1';
  const LEGACY_KEYS = ['flipside.v1'];
  const state = load();

  function load() {
    for (const k of [KEY, ...LEGACY_KEYS]) {
      try {
        const s = JSON.parse(localStorage.getItem(k));
        if (s && Array.isArray(s.decks)) {
          if (k !== KEY) { localStorage.setItem(KEY, JSON.stringify(s)); localStorage.removeItem(k); }
          return s;
        }
      } catch { /* try next */ }
    }
    const s = { decks: seedDecks() };
    try { localStorage.setItem(KEY, JSON.stringify(s)); } catch { /* ignore */ }
    return s;
  }
  function save() {
    try { localStorage.setItem(KEY, JSON.stringify(state)); }
    catch { toast('Could not save: browser storage is full or blocked.', 'bad'); }
  }
  function makeDeck({ title, description = '', cards = [] }) {
    const now = Date.now();
    return {
      id: uid(),
      title: String(title || 'Untitled deck').trim(),
      description: String(description || '').trim(),
      cards: cards.map((c) => ({ id: uid(), term: String(c.term ?? '').trim(), definition: String(c.definition ?? '').trim() })),
      createdAt: now, updatedAt: now,
    };
  }
  const getDeck = (id) => state.decks.find((d) => d.id === id);

  function seedDecks() {
    return [
      makeDeck({
        title: 'Spanish starter', description: 'Everyday words to get you talking.',
        cards: [['hola', 'hello'], ['adiós', 'goodbye'], ['gracias', 'thank you'], ['por favor', 'please'], ['agua', 'water'],
          ['libro', 'book'], ['casa', 'house'], ['perro', 'dog'], ['gato', 'cat'], ['amigo', 'friend'], ['comer', 'to eat'], ['dormir', 'to sleep']]
          .map(([term, definition]) => ({ term, definition })),
      }),
      makeDeck({
        title: 'Solar system', description: 'Planets, moons and the stuff in between.',
        cards: [['Mercury', 'Smallest planet and closest to the Sun'], ['Venus', 'Hottest planet, thanks to a runaway greenhouse effect'],
          ['Mars', 'The red planet, home of Olympus Mons'], ['Jupiter', 'Largest planet, with the Great Red Spot storm'],
          ['Saturn', 'Gas giant famous for its bright ring system'], ['Neptune', 'Windiest planet, farthest from the Sun'],
          ['Europa', 'Icy moon of Jupiter with a subsurface ocean'], ['Kuiper Belt', 'Region of icy bodies beyond Neptune, home to Pluto']]
          .map(([term, definition]) => ({ term, definition })),
      }),
    ];
  }

  /* =============== toast =============== */
  let toastTimer;
  function toast(msg, kind = 'ok') {
    const t = $('#toast');
    t.textContent = msg;
    t.className = `show ${kind}`;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { t.className = ''; }, 3000);
  }

  /* =============== router =============== */
  let cleanups = [];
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
    [/^#\/new$/, () => viewEdit(null)],
    [/^#\/deck\/([\w-]+)$/, viewDeck],
    [/^#\/edit\/([\w-]+)$/, viewEdit],
    [/^#\/flash\/([\w-]+)$/, viewFlash],
    [/^#\/learn\/([\w-]+)$/, viewLearn],
    [/^#\/test\/([\w-]+)$/, viewTest],
  ];
  function route() {
    cleanups.forEach((f) => { try { f(); } catch { /* ignore */ } });
    cleanups = [];
    const h = location.hash || '#/';
    app.dataset.mode = (h.match(/^#\/(flash|learn|test)\//) || [])[1] || '';
    for (const [re, fn] of routes) {
      const m = h.match(re);
      if (m) { fn(...m.slice(1)); window.scrollTo(0, 0); return; }
    }
    if (h === '#/decks' || h === '#/how') { viewHome(); $(h === '#/decks' ? '#decks' : '#how')?.scrollIntoView(); return; }
    viewNotFound();
  }
  window.addEventListener('hashchange', route);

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
  function doExport(decks, fmt) {
    try { IO.exportDecks(decks, fmt); toast(`Exported .${fmt}`); }
    catch (e) { toast(e.message, 'bad'); }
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
      <a class="back" href="#/deck/${deck.id}">${esc(deck.title)}</a>
      <div class="study-meta"><span class="accent">${mode}</span><span class="meta" id="prog-text"></span></div>
    </div>
    <div class="progress"><div class="progress-bar" id="prog"></div></div>`;
  function setProgress(done, total, label) {
    $('#prog').style.width = `${total ? (done / total) * 100 : 0}%`;
    $('#prog-text').textContent = label;
  }
  const isLong = (s) => String(s || '').length > 90;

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

  function needMore(deck, mode) {
    app.innerHTML = `
      <a class="back" href="#/deck/${deck.id}">${esc(deck.title)}</a>
      <div class="empty">
        <h2 class="h2">${mode} needs at least 2 cards</h2>
        <p class="lede">Multiple choice pulls its wrong answers from the other cards in the deck.</p>
        <a class="btn btn-primary" href="#/edit/${deck.id}">Add cards</a>
      </div>`;
  }

  /* =============== views: home =============== */
  function heroDemo(cards) {
    const win = $('#demo');
    const pane = $('.window-pane', win);
    let mode = 'flash', i = 0, flipped = false, demoTimer;

    const render = () => {
      clearInterval(demoTimer);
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
    onCleanup(() => clearInterval(demoTimer));
    onCleanup(() => clearTimeout(demoTimer));
    render();
  }

  function viewHome() {
    const decks = [...state.decks].sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0));
    const demoDeck = decks.find((d) => d.cards.length >= 4);
    const demoCards = demoDeck ? demoDeck.cards : seedDecks()[0].cards;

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
          <div class="window-bar"><span class="dots"><i></i><i></i><i></i></span><span class="window-title">${esc(demoDeck ? demoDeck.title : 'Spanish starter')}</span></div>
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
        <div class="section-head">
          <div>
            <h2 class="h2">Your decks</h2>
            <p class="lede">${decks.length ? `${plural(decks.length, 'deck')}, ${plural(decks.reduce((n, d) => n + d.cards.length, 0), 'card')}. Stored in this browser.` : 'Nothing here yet.'}</p>
          </div>
          <div class="row-gap">
            ${decks.length ? `<button class="btn btn-sm" data-exp-all="json">Back up as JSON</button><button class="btn btn-sm" data-exp-all="xlsx">Export as XLSX</button>` : ''}
            <a class="btn btn-sm btn-primary" href="#/new">New deck</a>
          </div>
        </div>
        <div class="deck-list">
          ${decks.map((d, i) => `
            <a class="deck-row" href="#/deck/${d.id}">
              <span class="deck-badge t${i % 5}" aria-hidden="true">${esc((d.title.trim()[0] || '?').toUpperCase())}</span>
              <div class="deck-main">
                <span class="deck-title">${esc(d.title)}</span>
                <span class="deck-desc">${esc(d.description || d.cards.slice(0, 4).map((c) => c.term).join(', '))}</span>
              </div>
              <span class="meta">${plural(d.cards.length, 'card')}</span>
              <span class="meta deck-best">${d.best != null ? `Best <span class="accent">${d.best}%</span>` : 'Not tested'}</span>
            </a>`).join('')}
          <label class="dropzone" id="drop">
            <input type="file" accept="${IO.ACCEPT}" multiple hidden>
            <span class="deck-title">Drop files to import, or click to browse</span>
            <span class="meta">.json, .csv, .txt, .xls, .xlsx. Each Excel sheet becomes a deck.</span>
          </label>
        </div>
      </section>

      <section class="section" id="how">
        <h2 class="h2">Three ways to study</h2>
        <div class="steps">
          <div class="step c-flash"><span class="step-label">Step 1</span><h3 class="h3">Flashcards</h3><p>Read and flip. Shuffle the deck or start from the definition side.</p></div>
          <div class="step c-learn"><span class="step-label">Step 2</span><h3 class="h3">Learn</h3><p>Shuffled multiple choice. Cards you miss come back until you get them right.</p></div>
          <div class="step c-test"><span class="step-label">Step 3</span><h3 class="h3">Test</h3><p>Pick the questions and a time limit. Get a score and a full review.</p></div>
        </div>
      </section>`;

    heroDemo(demoCards);

    const handle = async (files) => {
      const parsed = await importFiles(files);
      if (!parsed.length) return;
      parsed.forEach((d) => state.decks.push(makeDeck(d)));
      save();
      toast(`Imported ${plural(parsed.length, 'deck')}, ${plural(parsed.reduce((n, d) => n + d.cards.length, 0), 'card')}`);
      route();
      $('#decks').scrollIntoView();
    };
    $('#imp').onchange = (e) => { handle([...e.target.files]); e.target.value = ''; };
    const drop = $('#drop');
    $('input', drop).onchange = (e) => { handle([...e.target.files]); e.target.value = ''; };
    drop.addEventListener('dragover', (e) => { e.preventDefault(); drop.classList.add('over'); });
    drop.addEventListener('dragleave', () => drop.classList.remove('over'));
    drop.addEventListener('drop', (e) => { e.preventDefault(); drop.classList.remove('over'); handle([...e.dataTransfer.files]); });
    $$('[data-exp-all]').forEach((b) => { b.onclick = () => doExport(state.decks, b.dataset.expAll); });
  }

  /* =============== views: deck =============== */
  function viewDeck(id) {
    const deck = getDeck(id);
    if (!deck) return viewNotFound();
    const few = deck.cards.length < 2;
    app.innerHTML = `
      <a class="back" href="#/">All decks</a>
      <header class="page-head">
        <div>
          <h1 class="h2">${esc(deck.title)}</h1>
          <p class="lede">${deck.description ? `${esc(deck.description)} ` : ''}<span class="meta">${plural(deck.cards.length, 'card')}${deck.best != null ? ` · best test ${deck.best}%` : ''}</span></p>
        </div>
        <div class="row-gap">
          <a class="btn btn-sm" href="#/edit/${deck.id}">Edit</a>
          <button class="btn btn-sm btn-danger" id="del">Delete</button>
        </div>
      </header>

      <div class="modes">
        <a class="mode c-flash" href="#/flash/${deck.id}"><span class="step-label">Read</span><h3 class="h3">Flashcards</h3><p>Flip through the deck. Shuffle when you're ready.</p></a>
        <a class="mode c-learn ${few ? 'disabled' : ''}" href="#/learn/${deck.id}"><span class="step-label">Practise</span><h3 class="h3">Learn</h3><p>Shuffled multiple choice until every card sticks.</p></a>
        <a class="mode c-test ${few ? 'disabled' : ''}" href="#/test/${deck.id}"><span class="step-label">Check</span><h3 class="h3">Test</h3><p>Pick the questions, set a timer, get a score.</p></a>
      </div>

      <div class="tools">
        <span class="meta">Export</span>
        ${['json', 'csv', 'txt', 'xlsx', 'xls'].map((f) => `<button class="btn btn-sm" data-exp="${f}">.${f}</button>`).join('')}
        <span class="spacer"></span>
        <label class="btn btn-sm">Import cards into this deck<input type="file" id="imp" accept="${IO.ACCEPT}" multiple hidden></label>
      </div>

      <section class="section tight">
        <h2 class="h3">Cards</h2>
        <ol class="card-list">
          ${deck.cards.map((c, i) => `<li><span class="meta">${i + 1}</span><div class="cl-term">${esc(c.term)}</div><div class="cl-def">${esc(c.definition)}</div></li>`).join('')}
        </ol>
      </section>`;

    $('#del').onclick = () => {
      if (!confirm(`Delete "${deck.title}"? This can't be undone.`)) return;
      state.decks = state.decks.filter((d) => d !== deck);
      save();
      toast('Deck deleted');
      location.hash = '#/';
    };
    $$('[data-exp]').forEach((b) => { b.onclick = () => doExport([deck], b.dataset.exp); });
    $('#imp').onchange = async (e) => {
      const parsed = await importFiles([...e.target.files]);
      e.target.value = '';
      const cards = parsed.flatMap((d) => d.cards);
      if (!cards.length) return;
      deck.cards.push(...cards.map((c) => ({ id: uid(), term: c.term, definition: c.definition })));
      deck.updatedAt = Date.now();
      save();
      toast(`Added ${plural(cards.length, 'card')}`);
      route();
    };
  }

  /* =============== views: edit / new =============== */
  function viewEdit(id) {
    const existing = id ? getDeck(id) : null;
    if (id && !existing) return viewNotFound();
    const blank = () => ({ term: '', definition: '' });
    const initial = existing ? existing.cards : [blank(), blank(), blank()];
    const backHref = existing ? `#/deck/${existing.id}` : '#/';

    app.innerHTML = `
      <a class="back" href="${backHref}">${existing ? esc(existing.title) : 'All decks'}</a>
      <header class="page-head"><h1 class="h2">${existing ? 'Edit deck' : 'New deck'}</h1></header>
      <form id="form" class="editor" autocomplete="off" novalidate>
        <div class="field-grid">
          <div class="field"><label for="title">Title</label>
            <input id="title" class="input" maxlength="120" value="${esc(existing?.title || '')}" placeholder="e.g. Biology: cell structure"></div>
          <div class="field"><label for="desc">Description <span class="meta">optional</span></label>
            <input id="desc" class="input" maxlength="300" value="${esc(existing?.description || '')}" placeholder="What's this deck about?"></div>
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
            <button class="btn btn-primary" type="submit">Save deck</button>
          </div>
        </div>
      </form>`;

    const rows = $('#rows');
    const rowHTML = (c) => `
      <div class="edit-row" data-id="${esc(c.id || '')}">
        <span class="meta row-num"></span>
        <textarea class="input in-term" rows="1" placeholder="Term" aria-label="Term">${esc(c.term)}</textarea>
        <textarea class="input in-def" rows="1" placeholder="Definition" aria-label="Definition">${esc(c.definition)}</textarea>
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

    $('#form').onsubmit = (e) => {
      e.preventDefault();
      const title = $('#title').value.trim();
      if (!title) { toast('Give your deck a title', 'bad'); $('#title').focus(); return; }
      const cards = $$('.edit-row', rows).map((r) => ({
        id: r.dataset.id || uid(),
        term: $('.in-term', r).value.trim(),
        definition: $('.in-def', r).value.trim(),
      })).filter((c) => c.term || c.definition);
      if (!cards.length) { toast('Add at least one card', 'bad'); return; }
      const description = $('#desc').value.trim();
      let deck = existing;
      if (deck) Object.assign(deck, { title, description, cards, updatedAt: Date.now() });
      else { deck = makeDeck({ title, description }); deck.cards = cards; state.decks.push(deck); }
      save();
      toast('Deck saved');
      location.hash = `#/deck/${deck.id}`;
    };
    if (!existing) $('#title').focus();
  }

  /* =============== views: flashcards =============== */
  function viewFlash(id) {
    const deck = getDeck(id);
    if (!deck) return viewNotFound();
    let order = [...deck.cards], i = 0, front = 'term', shuffled = false;

    app.innerHTML = `
      ${studyTop(deck, 'Flashcards')}
      <div class="flip" id="flip" role="button" tabindex="0" aria-label="Flip card">
        <div class="flip-inner">
          <div class="face face-front"><span class="face-tag" id="tag-f"></span><div class="face-text" id="txt-f"></div><span class="face-hint">Click or press Space to flip</span></div>
          <div class="face face-back"><span class="face-tag" id="tag-b"></span><div class="face-text" id="txt-b"></div></div>
        </div>
      </div>
      <div class="empty" id="done" hidden>
        <h2 class="h2">That's all ${deck.cards.length}.</h2>
        <p class="lede">Go around again, or check yourself with multiple choice.</p>
        <div class="row-gap center">
          <button class="btn" id="restart">Go again</button>
          ${deck.cards.length > 1 ? `<a class="btn btn-primary" href="#/learn/${deck.id}">Start learn mode</a>` : ''}
        </div>
      </div>
      <div class="flash-controls">
        <button class="btn" id="prev">Previous</button>
        <div class="row-gap">
          <button class="btn btn-sm toggle" id="shuf" aria-pressed="false">Shuffle</button>
          <button class="btn btn-sm toggle" id="swap" aria-pressed="false">Definition first</button>
        </div>
        <button class="btn btn-primary" id="next">Next</button>
      </div>
      <p class="kbd-hint"><kbd>←</kbd> <kbd>→</kbd> navigate · <kbd>Space</kbd> flip · <kbd>S</kbd> shuffle</p>`;

    const flip = $('#flip');
    const setFlipped = (v, anim = true) => {
      if (!anim) flip.classList.add('no-anim');
      flip.classList.toggle('flipped', v);
      if (!anim) { void flip.offsetWidth; flip.classList.remove('no-anim'); }
    };
    const setText = (el, s) => { el.textContent = s || '—'; el.classList.toggle('long', isLong(s)); };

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
    }
    function go(d) {
      const ni = Math.max(0, Math.min(order.length, i + d));
      if (ni === i) return;
      i = ni;
      setFlipped(false, false);
      render();
    }
    const toggleFlip = () => { if (!flip.hidden) setFlipped(!flip.classList.contains('flipped')); };
    const toggleShuffle = () => {
      shuffled = !shuffled;
      order = shuffled ? shuffle(deck.cards) : [...deck.cards];
      $('#shuf').setAttribute('aria-pressed', shuffled);
      i = 0; setFlipped(false, false); render();
      toast(shuffled ? 'Shuffled' : 'Original order');
    };

    flip.onclick = toggleFlip;
    $('#prev').onclick = () => go(-1);
    $('#next').onclick = () => go(1);
    $('#shuf').onclick = toggleShuffle;
    $('#swap').onclick = () => {
      front = front === 'term' ? 'definition' : 'term';
      $('#swap').setAttribute('aria-pressed', front === 'definition');
      setFlipped(false, false); render();
    };
    $('#restart').onclick = () => { if (shuffled) order = shuffle(deck.cards); i = 0; render(); };
    onKey((e) => {
      if (e.key === 'ArrowRight') go(1);
      else if (e.key === 'ArrowLeft') go(-1);
      else if (e.key === ' ' || e.key === 'Enter' || e.key === 'ArrowUp' || e.key === 'ArrowDown') {
        if (e.target.closest('button, a') && e.target !== flip) return;
        e.preventDefault(); toggleFlip();
      } else if (e.key.toLowerCase() === 's') toggleShuffle();
    });
    render();
  }

  /* =============== views: learn =============== */
  function viewLearn(id) {
    const deck = getDeck(id);
    if (!deck) return viewNotFound();
    if (deck.cards.length < 2) return needMore(deck, 'Learn');
    const total = deck.cards.length;
    let dir = 'term', queue, mastered, attempts, correctN, misses, cur, locked, waiting, pending;

    app.innerHTML = `
      ${studyTop(deck, 'Learn')}
      <div class="learn-opts">
        <span class="meta">Prompt with</span>
        ${segHTML('dir', [['term', 'Term'], ['definition', 'Definition']], dir)}
      </div>
      <div id="stage"></div>
      <p class="kbd-hint"><kbd>1</kbd>–<kbd>4</kbd> answer · <kbd>Enter</kbd> continue</p>`;
    const stage = $('#stage');
    seg($('#dir'), (v) => { dir = v; start(); });

    function start() {
      clearTimeout(pending);
      queue = shuffle(deck.cards); mastered = 0; attempts = 0; correctN = 0; misses = new Map();
      next();
    }
    function next() {
      clearTimeout(pending);
      locked = false; waiting = false;
      if (!queue.length) return finish();
      cur = makeQuestion(queue.shift(), deck.cards, dir);
      setProgress(mastered, total, `${mastered} of ${total} mastered`);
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
      if (ok) {
        correctN++; mastered++;
        setProgress(mastered, total, `${mastered} of ${total} mastered`);
        $('#fb').innerHTML = '<span class="fb-ok">Correct.</span>';
        pending = later(next, 800);
      } else {
        misses.set(cur.card.id, (misses.get(cur.card.id) || 0) + 1);
        queue.splice(Math.min(2, queue.length), 0, cur.card);
        waiting = true;
        $('#fb').innerHTML = '<span class="fb-bad">Not quite. This card will come back.</span><button class="btn btn-sm" id="cont">Continue</button>';
        $('#cont').onclick = cont;
      }
    }
    function cont() { if (waiting) next(); }
    function finish() {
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
              <a class="btn" href="#/test/${deck.id}">Take a test</a>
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
    start();
  }

  /* =============== views: test =============== */
  const RANKS = [[90, 'S'], [75, 'A'], [60, 'B'], [40, 'C'], [0, 'D']];

  function viewTest(id) {
    const deck = getDeck(id);
    if (!deck) return viewNotFound();
    if (deck.cards.length < 2) return needMore(deck, 'Test');
    const n = deck.cards.length;
    let last = { count: Math.min(10, n), minutes: 5, dir: 'term', mode: 'random', picked: new Set() };
    setup();

    function setup() {
      app.innerHTML = `
        <a class="back" href="#/deck/${deck.id}">${esc(deck.title)}</a>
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

    function results(qs, answers, elapsed, auto) {
      const right = (i) => answers[i] !== null && qs[i].options[answers[i]] === qs[i].answer;
      const correct = qs.filter((_, i) => right(i)).length;
      const pct = Math.round((correct / qs.length) * 100);
      const rank = RANKS.find(([min]) => pct >= min)[1];
      const prevBest = deck.best;
      deck.best = Math.max(deck.best ?? 0, pct);
      deck.lastScore = pct;
      save();
      const wrongCards = qs.filter((_, i) => !right(i)).map((q) => q.card);
      window.scrollTo(0, 0);

      app.innerHTML = `
        <a class="back" href="#/deck/${deck.id}">${esc(deck.title)}</a>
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

  /* =============== not found =============== */
  function viewNotFound() {
    app.innerHTML = `
      <div class="empty">
        <h2 class="h2">Nothing here.</h2>
        <p class="lede">That deck may have been deleted.</p>
        <a class="btn btn-primary" href="#/">Back to decks</a>
      </div>`;
  }

  route();
})();
