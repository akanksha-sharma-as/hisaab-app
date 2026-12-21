# ContriBox

Split bills with friends. No ads, no fees. A small Splitwise-style app for our friend group.

The app was first called Hisaab, so the code, packages and repo still use `hisaab`. Only the name people see changed.

- **Web app** that installs on Android and iPhone (Add to Home Screen). No app store needed.
- **Backend:** Spring Boot 3.5 (Java 21), PostgreSQL (Neon), Flyway, JWT login.
- One server serves both the API (`/api/...`) and the web app (`backend/src/main/resources/static`).

## Features

- Sign in with Google (when `GOOGLE_CLIENT_ID` is set), or email + password accounts (passwords stored as BCrypt hashes; 5 wrong tries lock that email for 15 min)
- Groups with an invite link (share on WhatsApp); friends claim their name when they join
- Expenses split equally or by exact amounts; edit and delete
- Voice entry: tap 🎤 on Add expense and say it ("Rahul paid 1200 for dinner with Priya and me"); it fills the form as a draft, you check and tap Save. Uses the browser's own speech service (free, no key); parsing runs on the phone (`voice-entry.js`, shared with Gullak, and `voice-split.js` for names)
- Live balances and the simplest way to settle up; record UPI/cash payments
- All money stored in paise, so totals never have rounding errors

## Project layout

```
backend/
  src/main/java/com/hisaab/
    auth/      register, login, login lockout
    group/     groups, members, invite links, group detail with balances
    expense/   expenses, payments, BalanceCalculator (pure maths)
    security/  JWT filter and config
    common/    errors, status endpoint
  src/main/resources/
    db/migration/   Flyway SQL
    static/         the web app (index.html, app.js, styles.css, service worker, icons)
  src/test/         BalanceCalculator unit tests + full API flow test (H2)
```

## Run locally

Needs Java 21 and a PostgreSQL database.

```bash
cd backend
export DB_URL=jdbc:postgresql://localhost:5432/hisaab DB_USERNAME=hisaab DB_PASSWORD=hisaab
./gradlew bootRun          # open http://localhost:8080
./gradlew test             # tests use an in-memory H2 database
```

## Deploy (free)

See `PROGRESS.md` → "Deploy steps".

## API (all under /api, JSON, `Authorization: Bearer <token>` except auth)

| Method | Path | What |
|---|---|---|
| POST | /auth/register, /auth/login, /auth/google | get a token |
| GET | /auth/config | is Google sign-in on (its client id) |
| GET | /me | who am I |
| GET, POST | /groups | my groups / make a group |
| GET, PATCH, DELETE | /groups/{id} | group detail (members, expenses, balances, settlements) |
| POST, DELETE | /groups/{id}/members[/{memberId}] | add / remove a not-yet-joined member |
| POST | /groups/{id}/invite/reset | new invite link |
| GET, POST | /invites/{code}[/join] | preview / join a group |
| POST, PUT, DELETE | /groups/{id}/expenses[/{expenseId}] | expenses and payments |
