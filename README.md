# Simple Flashcard

Free, no-account flashcards in the browser. Plain HTML/CSS/JS with no build step.

## Run

Open `index.html` in a browser, or serve the folder:

```sh
python3 -m http.server 8000   # then visit http://localhost:8000
```

Decks are saved in the browser's `localStorage`. Use **Back up as JSON** to keep a copy.

## Features

- **Decks**: create, edit, delete. Bulk-add by pasting `term<TAB>definition` or `term - definition` lines.
- **Flashcards**: flip (click or Space), ← → to navigate, shuffle, definition-first.
- **Learn**: shuffled multiple choice. Missed cards come back until every card is mastered. Keys 1–4 answer.
- **Test**: pick a question count or hand-pick cards, set a time limit (or none), prompt by term, definition or mixed. Shows a score, a rank (S to D) and a full review, and you can retry only the cards you missed.
- **Import**: `.json`, `.csv`, `.tsv`, `.txt`, `.xls`, `.xlsx` (each Excel sheet becomes a deck). Header rows like `term,definition` / `front,back` are detected automatically.
- **Export**: per deck `.json`, `.csv`, `.txt`, `.xlsx`, `.xls`; all decks as JSON or one XLSX with one sheet per deck.

## Files

- `index.html`: shell (nav, footer)
- `styles.css`: all styling
- `js/io.js`: import/export parsers (Excel via [SheetJS](https://sheetjs.com) CDN)
- `js/app.js`: store, hash router, views
