# Accountant – Android

Native Android app for the Accountant API. It is built with Kotlin and Jetpack Compose. The phone keeps a full copy of your data in a local database (Room). Every change is saved there first and then sent to the server (and MongoDB) in the background, so the app works the same with or without a connection.

## Versions

Each APK handed out gets the next number. Never reuse a number: Android only installs an update over an existing install if its `APP_VERSION_CODE` is higher.

| Version | Code | APK | Date | Notes |
|---|---|---|---|---|
| 0.1 | 1 | `releases/account_0.1.apk` | 2026-12-15 | First release. Offline-first sync against `https://api.accountant.hayderameen.com/api`. |
| 0.2 | 2 | `releases/account_0.2.apk` | 2026-12-15 | Stats, automations and Money Manager import. Sessions with auto-renewing tokens (see "Signing in"). Needs the server from the same commit. Updating from 0.1 asks you to sign in once; local data is kept. |
| 0.3 | 3 | `releases/account_0.3.apk` | 2026-12-16 | Add wizard starts with a colored type step and has "Continue" buttons above the tab bar for currency and loan. Text fields start with a capital. Screens slide like the my-pr app. Swipe left and right between tabs. Settled people/entities can be deleted from Loans. Needs the server from the same commit. Updating keeps local data and queued changes. |
| 0.4 | 4 | `releases/account_0.4.apk` | 2026-12-16 | Add wizard choices sit at the bottom, within thumb reach; long lists scroll inside at most half the screen. Ledger summary shows income and expenses on separate lines, and each loan figure in its own box. Same server as 0.3. |
| 0.5 | 5 | `releases/account_0.5.apk` | 2026-12-16 | "Quick add" home screen widget: Expense, Income, Transfer and Repay buttons that open Add with that type chosen. Same server as 0.3. |
| 0.6 | 6 | `releases/account_0.6.apk` | 2026-12-16 | Second widget, "Expense & income" (2x1), with just those two buttons. Same server as 0.3. |
| 0.7 | 7 | `releases/account_0.7.apk` | 2026-12-16 | App lock: fingerprint, face or screen lock, turned on under More → App lock. Option for widget buttons to open Add without unlocking. Same server as 0.3. |
| 0.8 | 8 | `releases/account_0.8.apk` | 2026-12-17 | "Forgot password?" on sign-in, with a 6-digit code by email. Change password under More. **Needs the server from the same commit, with email set up (Gmail app password is enough).** |

To make the next one (for example 0.2):

1. In `gradle.properties`, set `APP_VERSION_NAME=0.2` and increase `APP_VERSION_CODE` by one (`2`).
2. Run `./gradlew releaseApk`. It builds a signed, shrunk release and writes `releases/account_0.2.apk`.
3. Add a row to the table above.

## Signing

Release APKs are signed with `keystore/release.jks`. Its passwords are in `keystore.properties`. Both files are git-ignored. **Back both up somewhere safe.** If you lose them, your phone will refuse to install later versions as updates: you would have to uninstall the app, which deletes any changes it hasn't synced yet.

## Build and run

Requirements: Android Studio (its bundled JDK is enough) and Android SDK 37.

The server address defaults to `https://api.accountant.hayderameen.com/api` (`ACCOUNTANT_API_URL` in `gradle.properties`). The web app at `accountant.hayderameen.com` uses this same API.

```sh
cd android_app
./gradlew releaseApk          # signed release APK in releases/
./gradlew :app:installDebug   # debug build onto a connected phone or emulator
# Against a server on your Mac, from the emulator:
./gradlew :app:installDebug -PACCOUNTANT_API_URL=http://10.0.2.2:4000/api
```

You can also open the `android_app` folder in Android Studio and press Run. The server address is shown on the sign-in screen, and you can change it there.

On Android 17 and later, connecting to a server on your local network or the emulator host (`10.0.2.2`) requires the "Nearby devices" (local network) permission. The app asks for it when it's needed. A public HTTPS server needs no permission.

## Signing in

- Signing in gives the phone two tokens:
  - an **access token**, valid for 15 minutes and sent with every request;
  - a **refresh token**, valid for 7 days.
- The app renews tokens by itself. Before the access token expires, or when the server rejects it, the app trades the refresh token for a new pair. Each new refresh token is again valid for 7 days, so while the app syncs, including the background sync every 15 minutes, you stay signed in.
- **After 7 days without reaching the server** (or if the session is revoked), the app asks you to sign in again:
  - Nothing on the phone is lost. Changes made meanwhile stay queued and are sent once you're back in.
  - You can tap **Continue offline** and keep working; a red banner reminds you to sign in.
- Tokens are encrypted on the phone with a key kept in the Android Keystore. The server stores only a hash of each refresh token, one record per signed-in phone. MongoDB deletes the record when it expires.
- Each refresh hands out a new refresh token. The one it replaced keeps working until the phone uses the new one. So if a refresh response is lost (a slow server cold start, bad signal, Android killing the app mid-request), the next try still succeeds, however much later it comes.
- **Sign out** ends the session on the server as well.
- The web app uses a 7-day cookie. It's renewed each day you use the site, so only a week without opening it signs you out.

To make the session a fixed 7 days from sign-in, even while in use, change `expiry()` in `server/src/lib/refreshSessions.ts` to keep the session's original expiry.

## How sync works

- **Local first:** each change updates Room in one database transaction. That transaction also adds an entry to an **outbox** with the matching API request. The screens only read Room, so they never wait for the network.
- **Push:** WorkManager sends the outbox in order as soon as there's a connection. It also runs a check every 15 minutes and whenever the app is opened.
  - If a request fails because of the network or a server error, it stays queued and is retried later.
  - If the server rejects a change outright (a 4xx error), that change is dropped, the server's version is kept, and the reason is shown under **More → Settings & sync**.
- **Pull:** `GET /api/sync?since=…` returns the records that changed since the last pull, plus the ID of every record that still exists. The app updates or adds the changed records and removes local records the server no longer has. The pull only runs when the outbox is empty, so server data never overwrites changes that haven't been sent yet.
- **IDs:** new records get a MongoDB ObjectId generated on the phone. A later queued change can refer to a record that hasn't reached the server yet. Sending the same create request twice is harmless: the server returns the existing record.
- **Same rules as the server:** balances, paying back loans oldest-first, income automations, and the delete restrictions are applied on the phone the same way the server applies them. Numbers therefore look right while offline, and the next pull corrects any difference.

## Server changes this app relies on

- `Authorization: Bearer <token>` is accepted alongside the web app's cookie. With `X-Auth-Mode: token`, login and signup return `accessToken` and `refreshToken` (with `…ExpiresIn` seconds) instead of setting the cookie.
- `POST /api/auth/refresh` with `{refreshToken}` rotates the pair. `POST /api/auth/logout` with `{refreshToken}` revokes it. Sessions are in the `refreshsessions` collection (`server/src/lib/refreshSessions.ts`).
- Create endpoints accept an optional client `_id`. Creating an entity also accepts `initialRecordId`. Creating an automation also accepts `newEntityId`.
- `POST /api/auth/forgot-password`, `/reset-password`, `/change-password`. Codes are stored hashed, one per user. A code allows 5 tries, and at most one email goes out per minute.
- Email: easiest is a Gmail account. Set `GMAIL_USER` and `GMAIL_APP_PASSWORD` (an app password from https://myaccount.google.com/apppasswords) on the server. Any other SMTP provider works too, using `SMTP_HOST`, `SMTP_PORT`, `SMTP_USER` and `SMTP_PASS` (see `server/.env.example`). With neither, a development server prints the code to its console, and production answers that reset by email isn't available.
- `GET /api/sync` (`server/src/routes/sync.ts`).

## What's included

Everything the web app has:
- Dashboard, and the ledger with period selection and search.
- The step-by-step Add wizard.
- Loans: list, detail and recording activity.
- Accounts and categories, each with its own ledger.
- Editing: memos everywhere, plus amount and date on plain expenses.
- **Stats:** income vs expenses and loans per currency, as bar, donut and line charts, plus month-to-month comparison. Computed on the phone, so it works offline.
- **Automations:** create, edit, turn on or off, and delete. Works offline like other changes.
- **Money Manager import:** pick a `.sqlite` or `.mmbak` backup. This needs a connection, because the server reads the file; the imported data then arrives through sync.
- **Deleting people/entities:** possible from Loans once nothing is owed either way, in any currency, and no automation sends money to them. They disappear from lists and pickers, but their past loans stay in the ledger and stats, and the name can be used again. The server keeps the entity with a `deletedAt` time.
- **Passwords:**
  - **Forgot password** (on sign-in): the server emails a 6-digit code that expires in 10 minutes. Enter it with a new password and you're signed in.
  - **Change password** (More): needs your current password; this phone stays signed in.
  - Both end every other app session, so other phones must sign in again. Both need a connection.
- **App lock (More → App lock):** asks for your fingerprint, face or phone screen lock once per session. Pressing Home keeps the app unlocked; closing it (Back out, or swiping it away from recent apps) locks it again. Turning it on checks your fingerprint or screen lock first, so it can't lock you out. If the phone later has no screen lock at all, the app opens without asking.
  - **Widget buttons skip the lock** (on by default): a widget button opens Add without unlocking. Account balances are hidden there and you can't swipe to other tabs. Tapping a tab asks you to unlock once, then goes there. Saving keeps you on Add, so a quick entry never asks; Back closes the app. Turned off, widget buttons ask to unlock first.
- **Expense & income widget (2×1):** the same, with only the Expense and Income buttons.
- **Quick add widget (home screen, 4×1):** the four buttons from the first Add step. Each opens Add with that type chosen, straight at picking the account. Add it from the home screen: long-press, Widgets, Accountant. If you force-stop the app, Android disables the widget's buttons until the app is opened once.
- **Settings:** default currency, running automations on imported income, sync status, and sign-out.

Stats offers Month, 3 months, 6 months, Year and All. It has no custom date range yet.
