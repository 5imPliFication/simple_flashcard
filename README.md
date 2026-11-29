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
docker compose up -d        # MongoDB on localhost:27017
mvn spring-boot:run
```

**With real Google sign-in and Atlas:** follow [docs/SETUP.md](docs/SETUP.md), put the values in `.env` (copy `.env.example`), then `mvn spring-boot:run`.

**Tests:** `mvn test` runs the API, security and session tests against a real MongoDB in Docker. Tests ignore your `.env`.

`mvn spring-boot:test-run` does read `.env`, but always uses the throwaway database. To also skip your Google settings, run `ENV_FILE=none mvn spring-boot:test-run`.

## Deploy

```sh
docker build -t simple-flashcard .
docker run -p 8080:8080 --env-file .env simple-flashcard
```

Production needs HTTPS. See the checklist in [docs/SETUP.md](docs/SETUP.md#3-production-checklist).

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
- **Streaks:** a daily streak, cards studied today and a 12-week activity grid, counted in your own time zone.
- **Profiles and settings:** a public profile at `#/u/{handle}` with your bio and public decks; decks are private or public; settings for handle, bio, default visibility, export, sign out everywhere and delete account.

Guests get resume and per-card progress too (stored in the browser); streaks and profiles need an account.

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
| GET | `/api/me/study` · `/api/me/stats` | Unfinished sessions · streak and activity |
| PUT | `/api/me/settings` | `{ bio, defaultVisibility, timeZone }`, all optional |
| POST | `/api/me/sign-out-everywhere` | Ends every sign-in session |
| DELETE | `/api/me` | `{ confirm: "<handle>" }` deletes the account and everything in it |
| GET | `/api/users/{handle}` · `/api/users/{handle}/decks` | Public profile and public decks (no sign-in needed) |
| GET | `/oauth2/authorization/google` · POST `/logout` | Sign in / out |

## Layout

```
src/main/java/com/simpleflashcard/
  config/   security (CSP, CSRF, OAuth2), indexes, settings
  auth/     Google sign-in → user record
  session/  sessions stored in MongoDB
  user/     users, handles, settings, profiles, account deletion
  deck/     decks, per-card progress, /api/decks
  study/    resumable sessions, answers, streaks
  common/   errors, pagination, rate limiting
src/main/resources/static/   the frontend (index.html, styles.css, js/)
src/test/java/               integration tests, dev launcher, dev sign-in
docs/SETUP.md                Google + Atlas setup
```

## Roadmap

1. ~~Foundation: sign-in, accounts, decks in MongoDB~~ ✓
2. ~~Study sessions (resume anywhere), per-card progress, streaks, profile and settings~~ ✓
3. Public decks and share links, likes, bookmarks, views, copy deck, reports and moderation
4. Explore: Atlas Search, filters, sorting, popular tags
