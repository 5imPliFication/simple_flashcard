# Setup: Google sign-in and MongoDB Atlas

You need both before real users can sign in. Without them the app still runs locally in guest mode.
Put the values in a `.env` file in the project root (copy `.env.example`), or set them as environment variables on your host.

## 1. Google sign-in (OAuth client)

1. Open <https://console.cloud.google.com/> and create a project (top bar → project picker → **New project**), e.g. "Simple Flashcard".
2. Go to **APIs & Services → OAuth consent screen** (shown as **Google Auth Platform** in newer consoles) and click **Get started**:
   - **App name:** Simple Flashcard. **User support email:** your email.
   - **Audience:** *External*.
   - **Contact information:** your email. Accept the policy and create.
3. **Data access / Scopes:** you don't need to add anything. The app only asks for `openid`, `email` and `profile`, which don't need Google's verification review.
4. **Audience → Test users:** while the app is in *Testing*, only listed accounts can sign in. Add your own Google account. When you're ready for anyone to sign in, click **Publish app**.
5. **Clients → Create client:**
   - **Application type:** Web application.
   - **Authorized JavaScript origins:** `http://localhost:8080` (plus your production URL later, e.g. `https://flashcards.example.com`).
   - **Authorized redirect URIs:** `http://localhost:8080/login/oauth2/code/google` (plus `https://<your-domain>/login/oauth2/code/google` for production).
   - Create, then copy the **Client ID** and **Client secret**.
6. In `.env`:
   ```
   GOOGLE_CLIENT_ID=1234-abc.apps.googleusercontent.com
   GOOGLE_CLIENT_SECRET=GOCSPX-...
   BASE_URL=http://localhost:8080
   ```
   `BASE_URL` must match the redirect URI you registered, or Google will reject the sign-in with `redirect_uri_mismatch`.

## 2. MongoDB Atlas (database)

1. Sign up at <https://www.mongodb.com/cloud/atlas/register> and create a **free (M0)** cluster. Pick the region closest to where you'll host the app.
2. **Security → Database Access → Add new database user:**
   - Authentication: password. Use a long generated password.
   - Privileges: **Specific privileges → readWrite** on database `simple_flashcard`. This user can't touch anything else.
3. **Security → Network Access → Add IP address:**
   - For local development: **Add current IP address**.
   - For your host: add its outbound IPs. If the host has no fixed IPs, `0.0.0.0/0` works, but then the strong password is your only protection.
4. **Database → Connect → Drivers:** copy the connection string and put your password in it:
   ```
   MONGODB_URI=mongodb+srv://flashcards:<password>@cluster0.abcde.mongodb.net/?retryWrites=true&w=majority&appName=Cluster0
   MONGODB_DATABASE=simple_flashcard
   ```
   If the password has special characters (`@ : / ? #`), URL-encode them.
5. Start the app. It creates its collections and indexes on first run.

## 3. Production checklist

- Serve over **HTTPS** and set `SECURE_COOKIE=true` (the Dockerfile sets it by default).
- Behind a proxy or load balancer (Render, Fly.io, Cloud Run …) set `FORWARD_HEADERS_STRATEGY=framework` (also set by the Dockerfile).
- Set `BASE_URL` to the public `https://` address and register its redirect URI in Google (step 1.5).
- To make yourself an admin (to review reports), in Atlas → Browse Collections → `users`, set `role` to `"ADMIN"` on your document and reload the app. A **Moderation** item appears in your account menu (`#/admin`).

## 4. Atlas Search (for Explore)

Explore works without this, but only matches text exactly. With Atlas Search it ranks results, forgives typos
(`mitocondria` finds *mitochondria*), ignores accents and case (`mot nua` finds *Một nửa*), and searches inside cards.
The free M0 cluster allows up to 3 search indexes; this app needs 1.

**Option A: let the app create it.** Add `ATLAS_SEARCH=true` to `.env` and start the app. Look for this line in the log:

```
Created Atlas Search index 'decks_search'. Atlas builds it in the background (usually under a minute).
```

If you see `Couldn't check or create the Atlas Search index` instead (some clusters or database users aren't allowed to),
use option B. The app keeps running either way.

**Option B: create it in Atlas.**

1. In Atlas, open your cluster and go to the **Search & Vector Search** tab (older consoles: **Atlas Search**).
2. Click **Create Search Index**, choose **Atlas Search**, then **JSON Editor**, and **Next**.
3. Pick database **simple_flashcard**, collection **decks**, and name the index **decks_search**.
4. Replace the editor contents with the whole of
   [`src/main/resources/atlas/decks_search.json`](../src/main/resources/atlas/decks_search.json), then **Next → Create Search Index**.
5. Wait until the status says **Active** (a minute or two; the `decks` collection must exist, which it does after the app's first start).
6. Add `ATLAS_SEARCH=true` to `.env` (or your host's environment) and restart the app.

**Check it:** open `/api/explore?q=<a word with a typo>` in the browser. You should get results.

**What the index does:** `title`, `description`, `tags`, the owner's handle and every card's term and definition are
searchable with a folded analyzer (ICU folding: lowercase, accents removed; Chinese/Japanese characters are matched one by one).
`visibility`, `moderation.hidden`, `tags` (exact) and `cardCount` are indexed for filtering, so private and hidden
decks never appear. If you change the JSON later, edit the index in Atlas the same way (the app only creates it when missing).

**Locally:** `docker compose up -d` runs MongoDB's *Atlas local* image, which includes Search; set `ATLAS_SEARCH=true` and the
app creates the index there too. `DEV_ATLAS=true mvn spring-boot:test-run` does the same with a throwaway database.
