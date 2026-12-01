# MCP server

Simple Flashcard is also an [MCP](https://modelcontextprotocol.io) (Model Context Protocol) server. Claude and other MCP clients can use it to read and edit your decks, search public decks, quiz you and save your progress.

The server is part of the main app. There is nothing extra to install or run.

| | |
|---|---|
| Endpoint | `<your site>/mcp`, for example `http://localhost:8080/mcp` |
| Transport | Streamable HTTP, stateless, JSON responses only (no SSE) |
| Auth | `Authorization: Bearer <token>`, a personal access token |
| Protocol versions | `2025-06-18` (default), `2025-03-26`, `2024-11-05` |

## Connecting

### 1. Create a token

1. Sign in to the app with Google and choose a handle, if you haven't already.
2. Open **Settings → AI assistants**.
3. Give the token a name (for example "Claude on my laptop") and click **Create token**.
4. Copy the token. It starts with `sfc_` and is shown **only once**.

A token acts as you, with the same access as your browser session. Keep it secret. Each account can have up to 10 tokens.

### 2. Add the server to your client

**Claude Code**

```sh
claude mcp add --transport http flashcards http://localhost:8080/mcp \
  --header "Authorization: Bearer sfc_..."
```

The Settings page shows this command with your token and site address already filled in.

**Other clients** (Claude Desktop, Cursor, etc.) that support remote HTTP servers with custom headers:

```json
{
  "mcpServers": {
    "flashcards": {
      "type": "http",
      "url": "http://localhost:8080/mcp",
      "headers": { "Authorization": "Bearer sfc_..." }
    }
  }
}
```

The exact config format depends on the client.

### 3. Try it

Ask your assistant things like:

- "Make me a deck of the 20 most common Spanish verbs."
- "Which cards in my Capitals deck am I weakest on? Quiz me on them."
- "Find a public deck about the periodic table and copy it to my decks."
- "What's my study streak?"

## Tools

All tools act as the token's owner. They use the same services, ownership checks and validation as the web app. A deck you can't see returns "Deck not found."

### Decks

| Tool | What it does | Arguments |
|---|---|---|
| `list_my_decks` | Lists your decks, newest first, with a preview of the first terms and your best test score. | `query`, `sort` (`updated`\|`created`\|`title`), `visibility` (`PUBLIC`\|`PRIVATE`), `page`, `size` (1–50) |
| `get_deck` | One deck with all its cards and card ids. Works for your decks and for public decks. | **`deckId`** |
| `create_deck` | Creates a deck. Visibility defaults to your Settings choice. | **`title`**, **`cards`** (`[{term, definition}]`), `description`, `tags`, `visibility` |
| `update_deck` | Changes only the fields you pass. Passing `cards` **replaces all cards**. Keep each existing card's `id` to keep its progress; cards without an id are new. | **`deckId`**, `title`, `description`, `tags`, `visibility`, `cards` (`[{id?, term, definition}]`) |
| `add_cards` | Appends cards to the end of a deck. Existing cards and progress stay. | **`deckId`**, **`cards`** (`[{term, definition}]`) |
| `delete_deck` | Permanently deletes your deck, with everyone's progress on it. | **`deckId`** |
| `copy_deck` | Makes a private copy of your deck or a public deck. | **`deckId`** |
| `search_public_decks` | Searches public decks (the Explore page). | `query`, `tag`, `sort` (`relevant`\|`popular`\|`new`), `length` (`any`\|`short`\|`medium`\|`long`), `page`, `size` |

Bold arguments are required.

### Study

| Tool | What it does | Arguments |
|---|---|---|
| `get_card_progress` | Every card in a deck with its state (`known`, `learning`, `weak` or `new`) and right/wrong counts, plus your best test score. | **`deckId`** |
| `record_answers` | Saves quiz results, the same as answering in Learn mode. Updates per-card progress and today's streak. | **`deckId`**, **`answers`** (`[{cardId, correct}]`, up to 500) |
| `get_study_stats` | Current and longest streak, cards studied today and in total, recent active days. | none |
| `list_unfinished_sessions` | Flashcard and Learn sessions you started in the app and haven't finished. | `limit` (1–20, default 5) |

Card states use the same rules as the app:

- **new**: never answered
- **known**: right last time, and right more often than wrong
- **weak**: wrong last time, or wrong more often than right
- **learning**: everything else

### Limits

These are the same as the web app:

- Title up to 120 characters, description up to 300.
- Up to 10 tags. A tag can use letters, numbers and dashes, up to 30 characters.
- Up to 5,000 cards per deck.

### Tool annotations

Each tool tells the client whether it's safe to run without asking:

| Tools | `readOnlyHint` | `destructiveHint` |
|---|---|---|
| `list_my_decks`, `get_deck`, `search_public_decks`, `get_card_progress`, `get_study_stats`, `list_unfinished_sessions` | true | – |
| `create_deck`, `copy_deck`, `record_answers` | false | false |
| `update_deck`, `add_cards`, `delete_deck` | false | true |

Clients that respect these hints, like Claude, ask before running destructive tools.

## Errors

| Situation | Response |
|---|---|
| No token, or an unknown or revoked token | HTTP 401 with `WWW-Authenticate: Bearer` |
| Account has no handle yet | HTTP 403 |
| `Origin` header from another site | HTTP 403 |
| Too many requests (over 120 a minute per IP) | HTTP 429 with `Retry-After: 60` |
| Unknown JSON-RPC method | JSON-RPC error `-32601` |
| Unknown tool name | JSON-RPC error `-32602` |
| A tool fails: not found, validation error, wrong argument types, edit conflict | Normal result with `"isError": true` and a readable message, so the assistant can correct itself |

JSON-RPC batches (a JSON array) are rejected. Send one message per request.

## Managing tokens

From **Settings → AI assistants** you can see each token's name, first characters, creation date and last-used date (updated at most every 5 minutes), and revoke it.

Revoking a token stops it working right away. "Sign out everywhere" does **not** revoke tokens. Deleting your account deletes all of them.

The same actions are available over the REST API for a signed-in browser session (these need the usual CSRF header):

| Method | Path | |
|---|---|---|
| `GET` | `/api/me/tokens` | List tokens (no token values) |
| `POST` | `/api/me/tokens` | `{"name": "..."}` → `201 {info, token}`; the token is only in this response |
| `DELETE` | `/api/me/tokens/{id}` | Revoke |

## Security notes

- Tokens are 32 random bytes (`sfc_` + base64url). Only a SHA-256 hash is stored, in the `apiTokens` collection, under a unique index.
- `/mcp` doesn't use cookies, so it's exempt from CSRF checks. It refuses requests whose `Origin` isn't the app's own `BASE_URL`, which protects against DNS rebinding. Non-browser clients don't send `Origin`.
- `/mcp` shares the API's per-IP write limit and the 8 MB request size cap (`ApiGuardFilter`).
- In production, serve the app over HTTPS (see [SETUP.md](SETUP.md)). The token is sent on every request.

## Implementation

| File | Role |
|---|---|
| `mcp/McpController.java` | `POST /mcp`: token check, Origin check, JSON-RPC handling (`initialize`, `ping`, `tools/list`, `tools/call`; notifications get `202`). `GET /mcp` returns `405`. |
| `mcp/McpTools.java` | Tool definitions (JSON Schemas and annotations) and handlers that call `DeckService`, `StudyService` and `ExploreService` |
| `service/ApiTokenService.java` | Create, list, revoke and authenticate tokens |
| `controller/ApiTokenController.java` | `/api/me/tokens` endpoints for the Settings page |
| `model/ApiToken.java` | The `apiTokens` document |
| `src/test/.../McpIntegrationTest.java` | End-to-end tests: handshake, tools, ownership, errors, revocation, Origin |

The protocol is written by hand rather than with an MCP SDK. Stateless tools only need four JSON-RPC methods, and this avoids dependency clashes with Spring Boot 4 and Jackson 3.

### Adding a tool

In `McpTools.register()`, call `add(name, title, description, inputSchema, annotations, handler)`:

- Build the input schema with the `obj`, `str`, `integer`, `enumOf` and `array` helpers.
- In the handler, turn the arguments into a record with `args(a, MyArgs.class)`, and check request DTOs with `valid(...)`.
- Throw `ApiException` for errors the user should see; it becomes an `isError` result.

Then add a test case to `McpIntegrationTest`.

### Testing by hand

```sh
TOKEN=sfc_...
curl -s localhost:8080/mcp -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":1,"method":"tools/list"}'

curl -s localhost:8080/mcp -H "Authorization: Bearer $TOKEN" -H 'Content-Type: application/json' \
  -d '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"list_my_decks","arguments":{}}}'
```

Or use the [MCP Inspector](https://github.com/modelcontextprotocol/inspector): `npx @modelcontextprotocol/inspector`, then choose "Streamable HTTP" and add the `Authorization` header.
