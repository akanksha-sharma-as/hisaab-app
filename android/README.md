# ContriBox for Android

A Trusted Web Activity (TWA): a small Android app that opens the live site
https://contribox.onrender.com full screen in the phone's own Chrome. Every web
feature carries over, and Google sign-in runs in real Chrome (Google blocks
sign-in inside plain in-app web views). Built with Google's
android-browser-helper library; no app code. Site updates show in the app
without a new app version.

- Package name: `com.contribox.app` (permanent once uploaded to Play).
- Build: GitHub Actions (`.github/workflows/android.yml`) builds on every push to
  the `android-app` branch, tries the app on an emulator, and puts
  `ContriBox-test.apk`, `ContriBox-test.aab`, `build-info.txt` and emulator
  screenshots on the `android-builds` branch (also as a run artifact).
- Signing: `test-signing/contribox-test.jks` is a **test key only** (password in
  `app/build.gradle`). Before Play, make a private upload key, store it as
  GitHub secrets and point `CONTRIBOX_KEYSTORE_PATH` etc. at it in the workflow.
- Full screen (no address bar) needs `/.well-known/assetlinks.json` live on the
  site (in `backend/src/main/resources/static/.well-known/`) with the signing
  key's SHA-256. When Play signs the app, add Play's "App signing key" SHA-256 too.
