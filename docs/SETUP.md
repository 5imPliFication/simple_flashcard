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
- To make yourself an admin (needed for moderation in phase 3), in Atlas → Browse Collections → `users`, set `role` to `"ADMIN"` on your document, then sign out and back in.

## 4. Atlas Search (phase 4, later)

Not needed yet. The Explore page will use an Atlas Search index on `decks`; the steps will be added here when we build it.
