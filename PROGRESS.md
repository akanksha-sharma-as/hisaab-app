# Hisaab — progress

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

## Not checked yet

- The Java code was written in a workspace that could not download libraries, so **the first compile is in GitHub Actions**. Check the Actions tab after each push.
- Not yet deployed. Not yet tried on a real phone.

## Deploy steps

1. **Database (Neon):** create a database for Hisaab (a new project, or a new database inside an existing project).
   Copy the connection details. Use the JDBC form:
   `DB_URL = jdbc:postgresql://<host>/<database>?sslmode=require`, plus `DB_USERNAME` and `DB_PASSWORD`.
2. **Server (Render):** New → Web Service → connect this repo.
   - Language: **Docker**, Root directory: **backend**, Plan: **Free**
   - Environment variables: `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`, and `JWT_SECRET`
     (a random string of 40+ characters; never reuse BookDhara's).
3. Open `https://<your-service>.onrender.com/api/status` → should show `"status":"UP"`. Then open the main URL.
4. On phones: Android Chrome → menu → **Install app** / **Add to Home screen**. iPhone Safari → Share → **Add to Home Screen**.

### Free-plan notes

- Render's free server sleeps after ~15 idle minutes; the first open after that takes about a minute.
  BookDhara already uses a keep-awake ping. Keeping two free services awake all month may go over
  Render's free hours on one account, so Hisaab is left to sleep for now (or use a separate Render account).

## Next ideas

- Android APK (wrap the web app as a Trusted Web Activity) if friends want a real app icon from a file
- Forgot password (needs an email service)
- Group activity log (who added/edited what)
- Categories and monthly totals
