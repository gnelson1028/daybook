# Daybook

A personal task reminder app for Android. Native Kotlin, Jetpack Compose, Material 3.
Everything runs on the phone: no backend, no Firebase.

## Install
Download `Daybook.apk` from the [releases page](https://github.com/gnelson1028/daybook-releases/releases/latest)
and open it on your phone (Android 8.0 or newer). After that, Daybook checks for updates itself
and installs them with your OK.

**Official builds** come only from that releases page and are signed with the author's key, so
Android installs an update only if it really comes from the same author. Copies built by others
are welcome under the licence below, but they're separate apps and can't update this one.

## Features
- **Today**: large date, today's tasks and Google events by time, a 7-day strip with counts
  (tap a day to expand it inline), overdue tasks with their original date in red (bottom by
  default; *Settings → General → Overdue at top*), and a collapsed *Completed & won't do* section.
  Undone tasks roll forward automatically until you act on them.
- **Swipe** right = done, left = *Won't do* or *Tomorrow*. Tap the circle to complete or reopen.
- **Calendar**: Year / Month / Week / Day tabs (last view remembered). Swipe to move between
  periods, **Today** jumps back, long-press a day or a free time slot to add a task there.
- **Lists**: Personal, Work, Projects by default. Long-press a tab to rename, recolour or delete;
  **+** adds a list.
- **Tasks**: title, date, optional time, notes, checklist, list, repeat (daily, weekdays, weekly,
  monthly, custom). Quick add understands `dentist tomorrow 3pm`, `pay rent dec 15`,
  `standup every monday 9:30 #work`, `follow up in 3 days`.
- **Reminders**: several per task (at the time, minutes, hours, days or weeks before), an optional
  *constant* reminder that repeats until done, and default reminders per list. A reminder card
  over the lock screen with *Done / Snooze / Tomorrow* (early heads-ups show *Got it* instead),
  a choice of sounds, and rescheduling after reboot, app update or time-zone change.
- **Focus**: Pomo (adjustable focus/break, default 25/5, circular timer, optional linked task) and
  Stopwatch, each with an ongoing notification. Sessions are saved with totals per day and per task.
- **AI capture** (Claude or Gemini): mic → Android speech recogniser → AI; camera/photo → AI.
  The model returns structured tasks via tool/function calling, asks short follow-up questions in
  a chat sheet if something is missing, then shows a review screen where you edit, remove or save.
- **Google Calendar sync** (optional, off by default): pushes timed tasks to a *Tasks* calendar and
  shows events from calendars you pick, read-only.
- **Backup**: JSON export/import in *Settings → Backup*.
- **Widget**: today's and overdue tasks with checkboxes.
- Warm light theme and dark mode.

## Build
Requirements: JDK 17+ and the Android SDK (compileSdk 37.2).

```
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew bundleRelease        # app/build/outputs/bundle/release/app-release.aab
./gradlew testDebugUnitTest
```

To sign release builds locally, create `keystore.properties` in the project root (git-ignored):

```
storeFile=/absolute/path/to/upload.jks
storePassword=...
keyAlias=upload
keyPassword=...
```

Before the first Play upload, change `applicationId` in `app/build.gradle.kts` if `app.daybook`
is already taken. Package names are global on Google Play.

## AI keys
*Settings → AI*: choose **Claude** or **Gemini**, paste the API key once, and optionally change
the model (defaults: `claude-opus-5-5`, `gemini-4-hydrogen`). Keys are stored with
EncryptedSharedPreferences (AES-256, master key in the Android Keystore), never logged, and
excluded from backups. Nothing secret lives in this repository.

Claude is called with the official Anthropic Java SDK. On models that support it, the request
opts into server-side refusal fallbacks (`server-side-fallback-2026-07-01`). Gemini is called
through the `generateContent` REST endpoint with function calling.

## Google Calendar
See [docs/GOOGLE_CALENDAR_SETUP.md](docs/GOOGLE_CALENDAR_SETUP.md) for the Cloud console steps
(project, Calendar API, consent screen, Android OAuth client for the package + signing key SHA-1).

## Architecture
```
app/src/main/java/app/daybook/
  data/model      Room entities (Task, TaskList, FocusSession, CalendarEvent)
  data/repo       TaskRepository / FocusRepository / EventRepository interfaces + Room impls
  data/prefs      DataStore settings, encrypted API keys
  data/backup     JSON export/import
  domain          TaskService (all mutations + side effects), QuickAddParser, Recurrence
  reminders       AlarmScheduler, receivers, full-screen AlarmActivity, notification channels
  focus           Timestamp-based Pomo/Stopwatch engine
  ai              Provider-neutral capture session, Claude + Gemini implementations
  google          Identity Services auth, Calendar REST client, WorkManager sync
  widget          Glance home-screen widget
  ui              Compose screens
```
Screens only depend on the repository interfaces and `TaskService`. To add a sync server or an
MCP-backed store, implement `TaskRepository` and swap it in `AppContainer` (`DaybookApp.kt`).

## Permissions
Notifications, exact alarms (`USE_EXACT_ALARM`; reminders are the app's core function),
full-screen intents (opened once on first launch on Android 14+ if not granted), boot completed,
vibrate, internet.

## License
[MIT](LICENSE): free to use, copy, modify and share, including in your own apps, as long as the
copyright and licence notice stay with it.
