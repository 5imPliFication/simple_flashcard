# Simple Flashcard

Free flashcards in the browser: create, learn, test, import and export.
Use it as a guest (decks stay in your browser), or sign in with Google to keep decks in your account.

**Stack:** Spring Boot 4.2 (Java 21, Maven) · Spring Security (Google sign-in) · MongoDB / Atlas · plain HTML/CSS/JS frontend served by Spring.

## Run it locally

You need Java 21, Maven and Docker.

**Easiest: no database setup.** Starts a throwaway MongoDB in Docker:

```sh
mvn spring-boot:test-run
# open http://localhost:8080
```

This mode also has a dev-only sign-in, so you can try accounts without Google:
<http://localhost:8080/dev/login?sub=me&name=Your%20Name>. It lives in `src/test` and is never part of the real build.

**With a persistent local database:**

```sh
docker compose up -d        # MongoDB (Atlas local image, with Search) on localhost:27017
mvn spring-boot:run
```

**With real Google sign-in and Atlas:** follow [docs/SETUP.md](docs/SETUP.md), put the values in `.env` (copy `.env.example`), then `mvn spring-boot:run`.

**Tests:** `mvn test` runs the API, security and session tests against a real MongoDB in Docker. Tests ignore your `.env`.

`mvn spring-boot:test-run` does read `.env`, but always uses the throwaway database. To also skip your Google settings, run `ENV_FILE=none mvn spring-boot:test-run`.
`DEV_ATLAS=true mvn spring-boot:test-run` uses a throwaway local Atlas instead, so Explore runs with real Atlas Search.

The test suite includes `AtlasSearchIntegrationTest`, which runs against the `mongodb/mongodb-atlas-local` image (about 1 GB, pulled once).

## Deploy

```sh
docker build -t simple-flashcard .
docker run -p 8080:8080 --env-file .env simple-flashcard
```

Production needs HTTPS. See the checklist in [docs/SETUP.md](docs/SETUP.md#3-production-checklist).

## Connect an AI assistant (MCP)

The app is also an [MCP](https://modelcontextprotocol.io) server at `/mcp` (Streamable HTTP), so Claude and other MCP clients can manage your decks, quiz you and save your progress.

1. Sign in, open **Settings → AI assistants** and create a token. It's shown once.
2. Add the server. For Claude Code:

   ```sh
   claude mcp add --transport http flashcards http://localhost:8080/mcp --header "Authorization: Bearer sfc_..."
   ```

   Other clients: server URL `<your site>/mcp`, header `Authorization: Bearer <token>`.

Tools: `list_my_decks`, `get_deck`, `create_deck`, `update_deck`, `add_cards`, `delete_deck`, `copy_deck`, `search_public_decks`, `get_card_progress`, `record_answers`, `get_study_stats`, `list_unfinished_sessions`. They use the same permission checks as the web app. Revoke a token in Settings at any time. Full reference: [docs/MCP.md](docs/MCP.md).

## Features

- **Decks:** create, edit, delete, tags. Bulk-add by pasting `term<TAB>definition` or `term - definition` lines.
- **Flashcards:** flip (click or Space), ← → to navigate, shuffle, definition-first.
- **Learn:** shuffled multiple choice. Missed cards come back until every card is mastered. Keys 1–4 answer.
- **Test:** pick a question count or hand-pick cards, set a time limit, prompt by term, definition or mixed. Score, rank (S–D), full review, retry the missed ones. Best score is saved.
- **Import:** `.json`, `.csv`, `.tsv`, `.txt`, `.xls`, `.xlsx` (each Excel sheet becomes a deck).
- **Export:** per deck `.json`, `.csv`, `.txt`, `.xlsx`, `.xls`; all decks as JSON or one XLSX.
- **Accounts:** Google sign-in, a handle chosen on first sign-in, decks saved to MongoDB, search and pagination, and one-click upload of decks you made as a guest.
- **Pick up where you left off:** flashcards and learn sessions save as you go and resume on any device. The home page lists unfinished sessions.
- **Progress per card:** every learn and test answer counts. Cards are *known*, *learning*, *needs work* or *new*; the deck page shows the split and lets you practise just the weak cards.
- **Starred cards:** star a card (☆ on the deck page, or <kbd>M</kbd> while flipping) to come back to it later, then flip or learn just the starred ones. Stars sync with your account; guests keep them in the browser.
- **Streaks:** a daily streak, cards studied today and a 12-week activity grid, counted in your own time zone.
- **Profiles and settings:** a public profile at `#/u/{handle}` with your bio and public decks; decks are private or public; settings for handle, bio, default visibility, export, sign out everywhere and delete account.

- **Sharing:** public decks have a share link (`/d/{id}`) that works without an account. Others can like, save (bookmark), copy and report them; owners see views, likes, saves and copies. Admins review reports at `#/admin` and can hide a deck.
- **Explore:** search everyone's public decks by title, description, tag, card text or `@owner`; filter by tag (popular tags shown as chips) and length; sort by best match, popular or newest. With Atlas Search on (see [docs/SETUP.md](docs/SETUP.md#4-atlas-search-for-explore)) search is ranked, typo-tolerant and accent-insensitive; without it, it matches exact text. Searches are kept in the URL (`#/explore?q=…&tag=…`), and tags on a deck page link here.

Guests get resume and per-card progress too (stored in the browser); streaks and profiles need an account.
Guests can open public decks and share links read-only, and copy them into the browser.

## Sample decks

`samples/jlpt-n4-kanji.json` has 6 public JLPT N4 kanji decks (units 13–18, 107 cards, Vietnamese meanings).
Sign in, then use **Import a file** on the home page: they arrive as public decks on your profile.
They were built from the unit spreadsheets with `python3 samples/build_kanji_decks.py <folder-with-the-csvs>`.

## API

All JSON. Writes need the `X-XSRF-TOKEN` header (copied from the `XSRF-TOKEN` cookie). Errors are `application/problem+json` with a `code`.

| Method | Path | |
|---|---|---|
| GET | `/api/me` | `{ authenticated, googleEnabled, user }` |
| PUT | `/api/me/handle` | Choose or change your handle |
| GET | `/api/handles/{handle}/availability` | Live check for the sign-up form |
| GET | `/api/me/decks?q=&sort=updated\|created\|title&page=&size=` | My decks, paginated |
| GET | `/api/me/export` | All my decks as JSON |
| POST | `/api/decks` · `/api/decks/bulk` | Create one deck or up to 50 |
| GET · PUT · DELETE | `/api/decks/{id}` | Read, replace (send `version`), delete |
| POST | `/api/decks/{id}/test-results` | `{ correct, total, answers }` → best/last score and per-card stats |
| GET · PUT · DELETE | `/api/decks/{id}/study/{flash\|learn}` | Resume, save or discard a study session (GET is 204 when there's none) |
| POST | `/api/decks/{id}/answers` | `{ answers: [{ cardId, correct }] }` outside a session |
| PUT · DELETE | `/api/decks/{id}/cards/{cardId}/star` | Star / unstar a card → progress with `starred` card ids |
| GET | `/api/me/study` · `/api/me/stats` | Unfinished sessions · streak and activity |
| PUT | `/api/me/settings` | `{ bio, defaultVisibility, timeZone }`, all optional |
| POST | `/api/me/sign-out-everywhere` | Ends every sign-in session |
| DELETE | `/api/me` | `{ confirm: "<handle>" }` deletes the account and everything in it |
| GET | `/api/users/{handle}` · `/api/users/{handle}/decks` | Public profile and public decks (no sign-in needed) |
| GET | `/d/{shareId}` · `/api/d/{shareId}` | Share link (redirects into the app) · resolve it to a deck id |
| PUT · DELETE | `/api/decks/{id}/like` · `/api/decks/{id}/bookmark` | `{ active, count }` |
| GET | `/api/me/bookmarks` | Saved decks |
| POST | `/api/decks/{id}/copy` | Private copy in your decks |
| POST | `/api/decks/{id}/reports` | `{ reason: SPAM\|OFFENSIVE\|COPYRIGHT\|OTHER, details }` |
| GET | `/api/admin/reports?status=open\|resolved\|dismissed` | Admins only |
| PUT · POST | `/api/admin/decks/{id}/hidden` · `/api/admin/reports/{id}/dismiss` | Hide/unhide a deck · dismiss a report |
| GET | `/api/explore?q=&tag=&sort=relevant\|popular\|new&length=any\|short\|medium\|long&page=&size=` | Public decks (no sign-in needed) |
| GET | `/api/explore/tags?limit=` | Most used tags on public decks |

`GET /api/decks/{id}` works without signing in for public decks.
| GET | `/oauth2/authorization/google` · POST `/logout` | Sign in / out |

## Layout

```
src/main/java/com/simpleflashcard/
  controller/  REST endpoints (/api/...): decks, study, social, explore, profiles, admin
  service/     business logic: decks, study & streaks, social, moderation, explore search, users
  repository/  data access: users, MongoDB-backed HTTP sessions
  model/       MongoDB documents and enums: Deck, User, StudySession, Report, ...
  dto/         request/response records and PageResponse
  security/    Google sign-in → user record, current user lookup, API guard (rate limits)
  config/      Spring config: security (CSP, CSRF, OAuth2), sessions, indexes, Atlas Search, settings
  exception/   ApiException and the problem+json handler
  util/        small helpers (handle rules)
src/main/resources/static/   the frontend (view: index.html, styles.css; js/app.js routes + views, js/store.js data, js/io.js import/export)
src/main/resources/atlas/    the Atlas Search index definition
src/test/java/               integration tests, dev launcher, dev sign-in
docs/SETUP.md                Google + Atlas setup
```

## Roadmap

1. ~~Foundation: sign-in, accounts, decks in MongoDB~~ ✓
2. ~~Study sessions (resume anywhere), per-card progress, streaks, profile and settings~~ ✓
3. ~~Public decks and share links, likes, bookmarks, views, copy deck, reports and moderation~~ ✓
4. ~~Explore: Atlas Search, filters, sorting, popular tags~~ ✓
