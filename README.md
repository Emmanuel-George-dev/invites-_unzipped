# Zealy Invite Manager

Android app that accepts **one Zealy invite link** with many saved accounts, strictly one
account after another, with a configurable pause between them.

- Capacitor 8 + React 18 + TypeScript + Vite UI, no server.
- The work happens in a native Kotlin plugin (`InviteManager`) that drives a hidden `WebView`.
- Sessions live in `EncryptedSharedPreferences`; runs live in a foreground service so they keep
  going with the screen off, and resume after a restart.

## What it does, plainly

1. You add accounts by logging into Zealy by hand in a native login screen. The app keeps the
   session cookies, never the password.
2. You paste an invite link and press **Accept with all accounts**.
3. For each account the app loads the saved session, opens the invite, presses Join / Accept if
   the button is there, reads the page, records the outcome, waits 3–8 seconds (editable), and
   moves to the next one. Results are classified as **joined**, **already member**,
   **need re-login**, or **failed**, plus **pending** for accounts not reached yet.
4. Every run is kept in History, with per-account results, and can be retried for the accounts
   that did not succeed.

The app deliberately does not randomise fingerprints or do anything else to make accounts look
like different people. It is a sequential runner with a delay.

## Requirements

| Tool | Version |
| --- | --- |
| Node.js | 22 or newer (Capacitor 8 CLI refuses older versions) |
| JDK | 21 |
| Android SDK | platform 36, build-tools 36, `ANDROID_HOME` set |
| Gradle | comes with the wrapper (8.14.3) |

## Build

```bash
npm install

# Debug APK (includes the debug view, debug web bundle, "Invite Manager Debug" label)
npm run apk:debug
# -> android/app/build/outputs/apk/debug/app-debug.apk

# Release APK (no debug tools at all)
npm run apk:release
# -> android/app/build/outputs/apk/release/app-release-unsigned.apk (or signed, see below)
```

Other scripts:

```bash
npm run dev            # browser preview of the UI; native calls are no-ops in a browser
npm run build          # type-check + production web build
npm run cap:sync       # build + copy the web app into android/app/src/main/assets/public
npm run apk:debug      # sync + debug-only bundle + gradle assembleDebug
npm run apk:release    # sync + gradle assembleRelease
```

`apk:debug` runs `cap:sync:debug`, which builds `dist/`, syncs it, then builds the debug-only web
bundle (`dist-devtools/`, built with `--mode devtools`) and copies it to
`android/app/src/debug/assets/public`. Android merges `src/debug/assets` over `src/main/assets`
for debug builds only, so what a debug APK shows is not in a release APK.

### Signing

Debug builds are signed with `android/debug.keystore` (password/alias `android` /
`androiddebugkey`), so re-installing over a previous debug build works on any machine.

For a signed release, create `android/keystore.properties` (never commit it):

```properties
storeFile=release.keystore
storePassword=…
keyAlias=…
keyPassword=…
```

and put `release.keystore` in `android/`. Without that file, `assembleRelease` produces an
unsigned APK. A release guard in `android/app/build.gradle` fails the build if the debug web
bundle or the debug `DevTools` stub is not what it should be.

## Project layout

```
src/                      React UI (Vite)
  pages/Run.tsx           paste link, one big button, live progress, live account list
  pages/Accounts.tsx      add / list / remove accounts, "N / 100"
  pages/History.tsx       every run, expandable, retry failed only, clear
  pages/Settings.tsx      delay, dark mode, remove all accounts, debug link (debug only)
  pages/Debug.tsx         last URL + page text the classifier saw (debug builds only)
  lib/native.ts           typed bridge to the Kotlin plugin
  lib/types.ts            shapes shared with Kotlin (keep in sync)
android/app/src/main/java/io/zealyinvites/app/
  InviteManagerPlugin.kt  Capacitor bridge, all methods and events
  RunEngine.kt            sequential loop over one hidden WebView
  InviteRules.kt          ALL result matching + the Join-button script (edit this first)
  RunService.kt           foreground service + progress notification + resume
  Notifications.kt        channels and the two notifications
  AccountStore.kt         EncryptedSharedPreferences account storage (max 100)
  CookieJar.kt            move one account's cookies in/out of the WebView jar
  SettingsStore.kt        delay between accounts
  RunStore.kt             run.json + history.json (resumable runs)
  AddAccountActivity.kt   native login screen (WebView on zealy.io/login)
  MainActivity.kt         Capacitor host activity
  InviteApp.kt            Application: channels, store warm-up
android/app/src/debug|release/java/…/DevTools.kt
                          debug records the last page; release is a no-op stub
```

## Adjusting result detection

Zealy's invite page wording changes. Everything the classifier knows is in one file:
`android/app/src/main/java/io/zealyinvites/app/InviteRules.kt`.

- `BUTTON_WORDS` — labels of the button that accepts the invite.
- `LOGGED_OUT`, `ALREADY`, `JOINED`, `FAILED` — lower-case phrases looked for in the page text.
- `classify(url, text)` — first match wins, in that order.

The debug build shows exactly what the matcher saw (Settings → Debug → last URL, clicked button
and the first 4,000 characters of page text), so a false result is easy to diagnose without
guessing.

## Notes and limits

- One WebView, one cookie jar: accounts are processed strictly one at a time and the jar is
  cleared between them, which is what keeps sessions from leaking into each other.
- The run notification has a Stop action; stopping keeps the unreached accounts as pending.
- A run marked `running` resumes automatically after the app is reopened or the service is
  restarted (state is written after every account).
- `getDebug` rejects in release builds, the debug route does not exist in release builds, and the
  release `DevTools` object writes nothing.
- Account sessions expire eventually: an account whose session Zealy no longer accepts is marked
  **Expired** and counted as "Need re-login". Remove it and add it again.
