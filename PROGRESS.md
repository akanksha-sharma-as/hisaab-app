# ContriBox — progress (code name: hisaab)

## Done (1 Dec 2026)

- Spring Boot backend: auth, groups, invite links, expenses, payments, balances, settle-up suggestions
- Web app served by the backend; installable on phones (manifest + service worker)
- Tests: BalanceCalculator unit tests, full API flow test (register → group → invite → expenses → payment → delete)
- GitHub Actions CI builds and runs the tests on every push
- Web app checked in a real browser against a stand-in API (all flows worked, no errors)

## Done (1 Dec 2026, later)

- Add a friend by email: linked at once if they already have an account, or when they sign up with that email.
  A spot reserved for an email can't be taken by anyone else through the invite link.
- Optional phone number per friend: a "WhatsApp" button opens a chat with them with the invite link typed.
  (Phone is never used for login, so no SMS costs.)

## Done (13 Dec 2026)

- **Sign in with Google.** Friends tap "Continue with Google" instead of making a password.
  - The server checks Google's signature, that the token is for our client id, and that the email is verified.
  - Same person = same account: matched by Google's id, then by email. Spots reserved for that email get linked.
  - If someone had made an email+password account with that email, the Google user takes it over and the old
    password stops working (email sign-up never proved who owns the email; Google does).
  - The button only shows when `GOOGLE_CLIENT_ID` is set on the server. Email + password still works.
- Phone-number login is **not** added: it needs an SMS service that charges per message.

## Done (13 Dec 2026, later)

- **Renamed to Chill Bill** everywhere people see it: login screen, page title, phone app name, WhatsApp invite text,
  help hints and /api/status. Code, packages, database names and the repo still say `hisaab`.
  The service worker cache was bumped so phones pick up the new name.

## Done (13 Dec 2026, final name)

- **Renamed to ContriBox** ("contri" = everyone chips in). Evenwise turned out to be taken (evenwise.app and an
  App Store app). ContriBox was checked on Google Play, the App Store, contribox.com and contribox.app, and no app or
  live site uses it. Same screens changed as before; the service worker cache is now `hisaab-v6`.
  Code, packages and database still say `hisaab`. Note: an existing split app called "Contri" shows up near it in store searches.

## Done (13 Dec 2026, friends need an email)

- **Every friend is added with their email** (phone stays optional, only for the WhatsApp invite).
  The "friends, one per line" names box on New group is gone; friends are added from the Members tab.
- A spot saved for an email is linked **only to someone who signs in with Google using that email**.
  A password sign-up never proved the email, so it no longer takes saved spots (it gets them once that
  person uses Continue with Google).
- The invite link lets people join **as themselves** only. Picking someone else's name from a list is gone.
- Older name-only spots show "no email yet" and an **Add email** button, so their expenses stay and the right
  person gets them later. New API: `PATCH /api/groups/{id}/members/{memberId}` with `{email, phone}`.
- Service worker cache is now `hisaab-v10`.

## Done (13 Dec 2026, phone or email + private links)

- **Add friend takes a phone number or an email**, in one box. Either one is enough.
- **Every friend not yet joined has a private invite link** (`/#claim-<code>`, 24 random characters).
  "Send on WhatsApp" opens a chat with their number (or WhatsApp's contact picker if there's no number)
  with the link typed. Whoever opens it, signed in any way, becomes that friend. **It works once.**
  API: `GET /api/claims/{code}` (preview) and `POST /api/claims/{code}` (join). DB: `group_members.claim_token` (V4).
- With an email, the spot still links by itself when that person signs in with Google using it.
- The Members tab shows the email of whoever joined as each friend, so a mix-up is easy to see.
- Older friends without a link get one the next time the group is opened. Service worker cache is `hisaab-v12`.

## Not checked yet

- The Java code was written in a workspace that could not download libraries, so **the first compile is in GitHub Actions**. Check the Actions tab after each push.
- Not yet deployed. Not yet tried on a real phone.

## Deploy steps

1. **Database (Neon):** create a database for ContriBox (a new project, or a new database inside an existing project).
   Copy the connection details. Use the JDBC form:
   `DB_URL = jdbc:postgresql://<host>/<database>?sslmode=require`, plus `DB_USERNAME` and `DB_PASSWORD`.
2. **Server (Render):** New → Web Service → connect this repo.
   - Language: **Docker**, Root directory: **backend**, Plan: **Free**
   - Environment variables: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, and `JWT_SECRET`
     (a random string of 40+ characters; never reuse BookDhara's).
   - Optional: `GOOGLE_CLIENT_ID` for Sign in with Google (see below).
3. Open `https://<your-service>.onrender.com/api/status` → should show `"status":"UP"`. Then open the main URL.
4. On phones: Android Chrome → menu → **Install app** / **Add to Home screen**. iPhone Safari → Share → **Add to Home Screen**.

### Sign in with Google setup (free)

Do this after Render gives you the app's address (`https://<your-service>.onrender.com`).

1. Go to console.cloud.google.com, signed in with the ContriBox email. Create a project called ContriBox.
2. **Google Auth Platform → Branding** (older screens call it "OAuth consent screen"): app name ContriBox,
   your support email, audience **External**. Only the basic scopes are used (email, profile), so no review should be needed.
3. **Audience:** press **Publish app** so any Gmail can sign in. While it says "Testing", only the test users you list can.
4. **Clients → Create client → Web application.** Under **Authorized JavaScript origins** add
   `https://<your-service>.onrender.com` (and `http://localhost:8080` plus `http://localhost` for local runs).
   No redirect URI is needed.
5. Copy the **Client ID** (ends in `.apps.googleusercontent.com`) into Render as `GOOGLE_CLIENT_ID`. It isn't a secret.
6. Reload the app. The login screen now shows "Continue with Google".

Google's menu names change from time to time; if a step looks different, look for "OAuth client ID".
If a friend opens the invite inside an app's built-in browser and Google refuses, they can open the link in Chrome or Safari.

### Free-plan notes

- Render's free server sleeps after ~15 idle minutes; the first open after that takes about a minute.
  BookDhara already uses a keep-awake ping. Keeping two free services awake all month may go over
  Render's free hours on one account, so ContriBox is left to sleep for now (or use a separate Render account).

## Next ideas

- Android APK (wrap the web app as a Trusted Web Activity) if friends want a real app icon from a file
- Forgot password (needs an email service)
- Group activity log (who added/edited what)
- Categories and monthly totals
