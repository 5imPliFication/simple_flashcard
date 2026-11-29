/* Import / export for flashcard decks.
 * Formats: JSON, CSV, TXT (tab or "term - definition" per line), XLS / XLSX (via SheetJS).
 * A parsed deck is { title, description?, cards: [{ term, definition }] }.
 */
window.IO = (() => {
  'use strict';

  const ACCEPT = '.json,.csv,.tsv,.txt,.xls,.xlsx,.ods';
  const TERM_HDR = /^(terms?|front|questions?|words?|q|prompts?)$/i;
  const DEF_HDR = /^(definitions?|back|answers?|meanings?|a|responses?)$/i;

  const clean = (s) => String(s ?? '').trim();
  const baseName = (n) => n.replace(/\.[^.]+$/, '') || 'Imported deck';

  /* ---------- parsing ---------- */

  function parseCSV(text, delim) {
    text = text.replace(/^﻿/, '');
    if (!delim) {
      const first = text.split(/\r?\n/, 1)[0] || '';
      delim = first.includes('\t') ? '\t' : !first.includes(',') && first.includes(';') ? ';' : ',';
    }
    const rows = [];
    let row = [], field = '', quoted = false;
    for (let i = 0; i < text.length; i++) {
      const c = text[i];
      if (quoted) {
        if (c === '"') {
          if (text[i + 1] === '"') { field += '"'; i++; } else quoted = false;
        } else field += c;
      } else if (c === '"' && field === '') quoted = true;
      else if (c === delim) { row.push(field); field = ''; }
      else if (c === '\n' || c === '\r') {
        if (c === '\r' && text[i + 1] === '\n') i++;
        row.push(field); rows.push(row); row = []; field = '';
      } else field += c;
    }
    if (field !== '' || row.length) { row.push(field); rows.push(row); }
    return rows;
  }

  function rowsToCards(rows) {
    const cards = [];
    rows.forEach((r, i) => {
      if (!Array.isArray(r)) return;
      const term = clean(r[0]), definition = clean(r[1]);
      if (!term && !definition) return;
      if (i === 0 && TERM_HDR.test(term) && (!definition || DEF_HDR.test(definition))) return; // header row
      cards.push({ term, definition });
    });
    return cards;
  }

  const SEPS = { tab: '\t', comma: ',', dash: ' - ', semicolon: ';', colon: ':' };
  const AUTO_SEPS = ['\t', ' - ', ' – ', ' — ', ';', ','];

  function parseText(text, delim = 'auto') {
    const rows = String(text || '').replace(/^﻿/, '').replace(/\r\n?/g, '\n').split('\n').map((line) => {
      if (!line.trim()) return null;
      const sep = delim === 'auto' ? AUTO_SEPS.find((s) => line.includes(s)) : SEPS[delim];
      const idx = sep ? line.indexOf(sep) : -1;
      return idx < 0 ? [line, ''] : [line.slice(0, idx), line.slice(idx + sep.length)];
    });
    return rowsToCards(rows);
  }

  function jsonCard(c) {
    if (Array.isArray(c)) return { term: clean(c[0]), definition: clean(c[1]) };
    if (!c || typeof c !== 'object') return null;
    return {
      term: clean(c.term ?? c.front ?? c.question ?? c.word ?? c.q ?? ''),
      definition: clean(c.definition ?? c.back ?? c.answer ?? c.meaning ?? c.a ?? ''),
    };
  }
  const jsonCards = (arr) => (Array.isArray(arr) ? arr.map(jsonCard).filter((c) => c && (c.term || c.definition)) : []);
  const jsonDeck = (d, fallback) => ({
    title: clean(d.title ?? d.name) || fallback,
    description: clean(d.description),
    tags: Array.isArray(d.tags) ? d.tags.map(clean).filter(Boolean).slice(0, 10) : [],
    // Only used when signed in; guests' decks are always private to the browser.
    visibility: ['PUBLIC', 'PRIVATE'].includes(String(d.visibility).toUpperCase()) ? String(d.visibility).toUpperCase() : undefined,
    cards: jsonCards(d.cards),
  });

  function fromJSON(text, name) {
    let data;
    try { data = JSON.parse(text.replace(/^﻿/, '')); } catch { throw new Error('Not valid JSON'); }
    let decks;
    if (Array.isArray(data)) {
      decks = data.length && data[0] && Array.isArray(data[0].cards)
        ? data.map((d, i) => jsonDeck(d, `${name} ${i + 1}`))
        : [{ title: name, cards: jsonCards(data) }];
    } else if (data && Array.isArray(data.decks)) {
      decks = data.decks.map((d, i) => jsonDeck(d, `${name} ${i + 1}`));
    } else if (data && Array.isArray(data.cards)) {
      decks = [jsonDeck(data, name)];
    } else if (data && typeof data === 'object') {
      // plain { "term": "definition" } map
      decks = [{ title: name, cards: Object.entries(data).map(([t, d]) => ({ term: clean(t), definition: clean(d) })) }];
    } else throw new Error('Unrecognised JSON layout');
    return decks.filter((d) => d.cards.length);
  }

  function needXLSX() {
    if (!window.XLSX) throw new Error('Excel support could not load (are you offline?)');
  }

  async function importFile(file) {
    const ext = (file.name.split('.').pop() || '').toLowerCase();
    const name = baseName(file.name);
    if (['xls', 'xlsx', 'ods'].includes(ext)) {
      needXLSX();
      const wb = XLSX.read(await file.arrayBuffer());
      return wb.SheetNames.map((sn) => ({
        title: wb.SheetNames.length > 1 ? sn : name,
        cards: rowsToCards(XLSX.utils.sheet_to_json(wb.Sheets[sn], { header: 1, defval: '', raw: false })),
      })).filter((d) => d.cards.length);
    }
    const text = await file.text();
    let decks;
    if (ext === 'json') decks = fromJSON(text, name);
    else if (ext === 'csv') decks = [{ title: name, cards: rowsToCards(parseCSV(text)) }];
    else if (ext === 'tsv') decks = [{ title: name, cards: rowsToCards(parseCSV(text, '\t')) }];
    else decks = [{ title: name, cards: parseText(text) }];
    return decks.filter((d) => d.cards.length);
  }

  /* ---------- export ---------- */

  const slug = (s) => clean(s).toLowerCase().replace(/[^\w\-]+/g, '-').replace(/^-+|-+$/g, '').slice(0, 60) || 'deck';
  const oneLine = (s) => String(s ?? '').replace(/[\t\r\n]+/g, ' ');
  const csvCell = (s) => { s = String(s ?? ''); return /[",\r\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s; };

  function download(content, filename, type) {
    const blob = content instanceof Blob ? content : new Blob([content], { type });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = filename;
    document.body.appendChild(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(a.href), 1500);
  }

  function workbook(decks) {
    needXLSX();
    const wb = XLSX.utils.book_new();
    const used = new Set();
    decks.forEach((d) => {
      let sn = clean(d.title).replace(/[\[\]:*?\/\\]/g, ' ').slice(0, 31) || 'Deck';
      for (let n = 2; used.has(sn.toLowerCase()); n++) sn = `${sn.slice(0, 27)} (${n})`;
      used.add(sn.toLowerCase());
      const ws = XLSX.utils.aoa_to_sheet([['term', 'definition'], ...d.cards.map((c) => [c.term, c.definition])]);
      ws['!cols'] = [{ wch: 30 }, { wch: 60 }];
      XLSX.utils.book_append_sheet(wb, ws, sn);
    });
    return wb;
  }

  function exportDecks(decks, fmt) {
    const base = decks.length === 1 ? slug(decks[0].title) : `simple-flashcard-${decks.length}-decks`;
    const single = decks[0];
    switch (fmt) {
      case 'json': {
        const data = {
          app: 'simple-flashcard', version: 1, exportedAt: new Date().toISOString(),
          decks: decks.map((d) => ({
            title: d.title, description: d.description || '', tags: d.tags || [],
            ...(d.visibility ? { visibility: d.visibility } : {}),
            cards: d.cards.map(({ term, definition }) => ({ term, definition })),
          })),
        };
        return download(JSON.stringify(data, null, 2), `${base}.json`, 'application/json');
      }
      case 'csv': {
        const rows = ['term,definition', ...single.cards.map((c) => `${csvCell(c.term)},${csvCell(c.definition)}`)];
        return download('﻿' + rows.join('\r\n'), `${base}.csv`, 'text/csv;charset=utf-8'); // BOM so Excel reads UTF-8
      }
      case 'txt':
        return download(single.cards.map((c) => `${oneLine(c.term)}\t${oneLine(c.definition)}`).join('\n'), `${base}.txt`, 'text/plain;charset=utf-8');
      case 'xlsx':
        return XLSX.writeFile(workbook(decks), `${base}.xlsx`, { bookType: 'xlsx' });
      case 'xls':
        return XLSX.writeFile(workbook(decks), `${base}.xls`, { bookType: 'biff8' });
      default:
        throw new Error(`Unknown format: ${fmt}`);
    }
  }

  return { ACCEPT, importFile, parseText, exportDecks };
})();
