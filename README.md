# GymBuddy

A personal gym tracker for one phone. Track workouts across multiple gyms,
manage exercises, and log sets with weight and reps, all stored on the device.

This is a rewrite of the React Native / Expo app as a plain Android app in Java:
no React Native, no Hermes, no Kotlin runtime. The one library is Google's Wear
OS Data Layer, for talking to the Galaxy Watch app. The Expo APK was over
100 MB; this one is around 390 KB. The screens, the colours, the buttons and
the backup file are the same as before. The APKs are produced by GitHub
Actions; there is nothing to install locally.

## Features

- Manage multiple gyms (long-press a gym to delete it)
- Create and organise exercises, filter by muscle group and equipment, search
- Saved workouts per gym: tap one to start it with last time's note and sets
  filled in; a workout started from scratch is saved when you finish it
- Each saved workout keeps its own sets and notes: the same exercise in two
  saved workouts (or twice in one) never shares them
- Changes carry forward, never back: exercises you add or remove, and the sets
  and notes you log, become the saved workout from the moment you finish that
  workout. Finished workouts keep exactly what was done, and a cancelled one
  changes nothing
- Log sets with kg and reps, notes per exercise, tick exercises off; the field
  you type in stays in view above the keyboard
- During a workout: each exercise's chart opens over it from the chart button
  next to its name, and Reorder moves exercises up and down (the saved workout
  takes the new order when you finish)
- A running clock, Finish / Cancel Workout, and a summary with duration,
  exercises, sets and volume. Back during a workout asks before leaving it
- History per gym, and per exercise: personal records, line charts of the
  weight and reps with a point for every session and their dates, a
  volume-per-session chart and every session
- Time at each weight: when the weight last went up (shaded on the chart), and
  for each weight how many sessions and how long it lasted before the next
  increase. A lighter day, or a lighter saved workout, does not count as a drop
- Export everything to a JSON backup and import it back (merge or replace)
- A Galaxy Watch app that exchanges messages with the phone app over Bluetooth
  while both are open (a first proof of concept, see below)
- Dark theme, fully offline, no account, no permissions

## Moving from the Expo app

1. In the old app: Home → the ⇅ button → **Export Data**, and keep the file
   somewhere off the phone's app storage (Drive, mail, Downloads).
2. Uninstall the old app.
3. Install the new APK.
4. In the new app: Home → ⇅ → **Import Data**, pick the file, choose
   **Replace**. You can also just open the `.json` file from a file manager and
   pick GymBuddy.

The backup format is the old one, version 1, unchanged: a file exported by
either app imports into the other, and importing a file with *Replace* and
exporting it again gives back the same bytes. The database is the same schema
in the same place (`files/SQLite/gymbuddy.db`), so if Android ever accepts the
new APK as an update of an old CI build (same signing key) the data simply
stays.

Two small behaviour changes, both about not losing data: sets and notes are
saved as you type them rather than when you add an exercise, tick one off or
finish, and a double tap on a saved workout no longer starts it twice.

## Getting the APK

Every push builds one. Open the **Actions** tab, pick the latest *Build APK*
run and download the `gymbuddy-apk` artifact (the watch app is
`gymbuddy-watch-apk`). Pushing a tag like `v2.0` also publishes a GitHub release
with both APKs attached.

**Signing.** Without secrets the APK is signed with `app/debug.keystore`, the
stock React Native debug key that the old Expo CI build used. It is public, but
it is the same on every run, so a new build installs over the previous one and
keeps your data. To use a private key instead, add four repository secrets:
`ANDROID_KEYSTORE_BASE64` (`base64 -w0 your.jks`), `ANDROID_KEY_ALIAS`,
`ANDROID_KEY_PASSWORD` and `ANDROID_KEYSTORE_PASSWORD`. Changing key later
means one more export, uninstall, install, import.

Target device is a Galaxy S24 Ultra, so `minSdk` is 34 and there is no
compatibility code for anything older.

## Galaxy Watch

`wear/` is a small Wear OS app that talks to the phone app over the Bluetooth
link the watch already has with the phone, through the Wear OS Data Layer. For
now it is a proof of concept: while both apps are open, they send each other
messages.

- On the phone, Home → the ⌚ button opens **Watch**: whether the watch is
  connected and has GymBuddy, **Ping watch**, a line of text to send, and every
  message both ways.
- On the watch: **Ping phone**, **Set done** (counts up and tells the phone),
  and the messages from the phone. The watch buzzes when one arrives.
- A ping from either side is answered with a pong, so one tap proves the round
  trip. Messages only arrive while the other app is open; nothing is queued.

Messages are UTF-8 JSON on the path `/gymbuddy/msg`:
`{"type": "ping" | "pong" | "text" | "set_done", "text": "...", "ts": 1764095112000}`
(`WatchMessage.java`, one copy in each app, and a test keeps the two the same).

It needs a Galaxy Watch4 or newer, paired with the phone in the Galaxy Wearable
app; older Galaxy Watches run Tizen, not Wear OS, and cannot install it. The
Data Layer only connects apps with the same package name and the same signing
key, so the watch app is `com.gymbuddy.app` too and every build signs both
APKs with the same key. Install the phone and watch APKs from the same CI run.

### Installing it on the watch

The watch has no file manager to open an APK with, so it goes on with `adb`
(Android SDK platform-tools) from a computer on the same Wi-Fi as the watch:

1. On the watch: Settings → About watch → Software information → tap
   **Software version** five times. Developer options appear in Settings.
2. Developer options → turn on **ADB debugging**, then **Wireless debugging**
   → **Pair new device**. The watch shows an address, a port and a code.
   (On Wear OS 3 it is **Debug over Wi-Fi** instead, with no pairing: skip
   `adb pair` and connect to the address it shows.)
3. On the computer, with the files from the `gymbuddy-watch-apk` artifact:
   ```bash
   adb pair 192.168.1.23:41234      # the pairing address and port, then the code
   adb connect 192.168.1.23:39555   # the address and port on the Wireless debugging screen
   adb -s 192.168.1.23:39555 install -r wear-release.apk
   ```
   Allow the debugging prompt on the watch if it asks. GymBuddy is then in the
   watch's app list.

### Trying it

1. On the phone, open GymBuddy → ⌚. The card says **Connected to** your watch.
2. On the watch, open GymBuddy. It says **Phone:** and the phone's name.
3. **Ping watch** on the phone: the watch buzzes and lists ↓ Ping; the phone
   lists the ping going out and the watch's pong coming back.
4. **Ping phone** and **Set done** on the watch, and **Send** on the phone, all
   show up on the other side.

If the phone says GymBuddy is not installed on the watch, or the watch says
GymBuddy is not on the phone, the two APKs come from different builds or keys:
install both from the same run.

## Why it is small

| what | how |
| --- | --- |
| One dependency | Framework classes otherwise: SQLite, JSON, dialogs and the share sheet all come with Android. The Wear OS Data Layer is the only way to reach the watch; R8 keeps just what the Watch screen uses, about 250 KB. |
| No icon font | The 29 Ionicons the screens use are vector drawables cut from the same font file the old app shipped, so they look identical without its 390 KB. |
| No XML layouts | Screens are built in code from the React Native styles: same sizes, colours and weights. |
| One launcher bitmap | The old icon, scaled once to 432 px WebP. |
| R8 + one locale | Minified and shrunk, English only, no dependency metadata block. |

CI fails the build if the APK ever passes 1 MB.

## What CI does

1. **Unit tests** — Robolectric runs the real SQLite code on the JVM: the
   schema and seed, replace and merge imports, export, the byte-for-byte
   round trip, the error messages, the queries behind the screens, the date
   formats, how saved workouts carry sets and notes forward, time at each
   weight, that the field being typed in stays above the keyboard, every
   screen opened on top of an imported backup, the watch messages, and the
   watch app's screen on a round display. Screenshots of each screen are
   uploaded with the test report.
2. **Build release APK** — assembles and signs the phone and watch APKs, prints
   a size breakdown in the job summary and fails past the size budget.
3. **Use it on an emulator** — installs the APK on Android 14, checks the fresh
   install, imports `app/src/test/resources/sample-backup.json` through the
   Import Data dialogs, exports it again and compares, runs a saved workout and
   a new one with a picked exercise to the summary, opens an exercise's chart,
   reorders, types with the keyboard up and presses back in the middle of a
   workout, opens the exercise screens, the delete prompt and the Watch screen
   (which has to cope with an emulator that has no Google Play services),
   checks the screen really is in the app's colours, and fails on any crash.

To run the unit tests against a real export locally:

```bash
GB_BACKUP=/path/to/gymbuddy-backup.json GB_SHOTS=/tmp/shots ./gradlew testDebugUnitTest
```

## Layout

```
app/src/main/java/com/gymbuddy/app/
  Db.java                  the schema, every query, the 68 seeded exercises
  Backup.java              export, import (replace / merge), validation
  Json.java                writes JSON the way JSON.stringify(x, null, 2) does
  BackupProvider.java      hands the exported file to the share sheet
  Ui.java  Flow.java       colours, view factories, wrapping rows
  Fmt.java                 dates, durations and numbers as the old screens showed them
  Screen.java              header, insets, overlays, alerts, list pieces
  MainActivity             Home: gyms
  GymActivity              a gym: new workout, history, saved workouts
  NewWorkoutActivity       name a workout
  WorkoutActivity          the workout in progress
  PickExerciseActivity     add an exercise to it
  SummaryActivity          Workout Complete
  HistoryActivity          finished workouts at a gym
  ExercisesActivity        all exercises
  ExerciseActivity         records and trends for one
  Progress                 the weight and reps sections and time at each weight
  LineChart                draws one line, with its dates and the last increase
  ExerciseFormActivity     new / edit exercise
  BackupActivity           Backup & Restore
  WatchActivity            the Watch screen: talks to the watch app
  WatchMessage             the messages the phone and the watch send each other
wear/src/main/java/com/gymbuddy/wear/
  MainActivity             the watch app's one screen
  WatchMessage             the watch's copy of the message class
tools/
  build_icons.py           cuts the icons out of the Ionicons font, scales the launcher icon
  make_sample_backup.py    writes the sample backup the tests import
  smoke_test.sh            drives the APK on an emulator
  screen_colors.py         tells the smoke test which theme colours are on screen
```

## Building locally

Needs JDK 17 (21 for the unit tests) and an Android SDK with platform 35:

```bash
./gradlew assembleRelease     # add -PgbStoreFile=... to sign with your own key
```

That builds `app/build/outputs/apk/release/app-release.apk` and the watch app,
`wear/build/outputs/apk/release/wear-release.apk`, both signed with the same key.

## App info

| Field | Value |
| --- | --- |
| App name | GymBuddy |
| Version | 2.0 |
| Android package | `com.gymbuddy.app` |
| Minimum Android | 14 (API 34) |
| Orientation | Portrait |
| Watch app | `wear/`, same package, Wear OS 3+ (Galaxy Watch4 and later) |
