# GymBuddy

A personal gym tracker for one phone. Track workouts across multiple gyms,
manage exercises, and log sets with weight and reps, all stored on the device.

This is a rewrite of the React Native / Expo app as a plain Android app in Java:
no React Native, no Hermes, no Kotlin runtime. The one library is Google's Wear
OS Data Layer, for talking to a Galaxy Watch4 or later; a Galaxy Watch3 is
reached over plain Bluetooth. The Expo APK was over 100 MB; this one is around
400 KB. The screens, the colours, the buttons and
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
- Galaxy Watch apps (the Watch3 and older, and the Watch4 and later) that
  exchange messages with the phone app over Bluetooth while both are open (a
  first proof of concept, see below)
- Dark theme, fully offline, no account. The one permission, Nearby devices,
  is asked for on the Watch screen, to reach a Galaxy Watch3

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
run and download the `gymbuddy-apk` artifact. The watch apps are
`gymbuddy-watch3-tizen` (Galaxy Watch3 and older) and `gymbuddy-watch-apk`
(Galaxy Watch4 and later). Pushing a tag like `v2.0` also publishes a GitHub
release with all three attached.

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

Two small watch apps talk to the phone app while both are open. For now this is
a proof of concept: the phone and the watch send each other messages.

- On the phone, Home → the ⌚ button opens **Watch**: whether the watch is
  connected and has GymBuddy, **Ping watch**, a line of text to send, and every
  message both ways.
- On the watch: **Ping phone**, **Set done** (counts up and tells the phone),
  and the messages from the phone. The watch buzzes when one arrives and keeps
  its screen on while GymBuddy is open.
- A ping from either side is answered with a pong, so one tap proves the round
  trip. Messages only arrive while the other app is open; nothing is queued.

Which watch app depends on the watch:

| Watch | Runs | Watch app | How the phone reaches it |
| --- | --- | --- | --- |
| Galaxy Watch3, Watch Active2 and older | Tizen | `tizen/`, a web app | a plain Bluetooth socket |
| Galaxy Watch4 and later | Wear OS | `wear/`, Java | the Wear OS Data Layer |

The phone tries both at once and shows whichever gets through. Either way a
message is UTF-8 JSON,
`{"type": "ping" | "pong" | "text" | "set_done", "text": "...", "ts": 1764095112000}`:
one per line on the Bluetooth socket, on the path `/gymbuddy/msg` on the Data
Layer. `WatchMessage.java` (one copy in each Android app) and
`tizen/js/message.js` are the three readers of it, and tests keep them in step.

### Galaxy Watch3 and older (Tizen)

While it is on screen, the watch app offers a Bluetooth (RFCOMM) service,
`c5316f1f-ea84-4394-86ff-25a958d83912`; the phone finds the watch among its
paired Bluetooth devices and connects to that service. On the phone that is
Android's own Bluetooth API and nothing else, plus the **Nearby devices**
permission, which the Watch screen asks for. (Samsung's own way of doing this,
its Accessory SDK, cannot be used here: it is downloaded with a Samsung account
and its license does not allow it in a public repository.)

A Galaxy Watch3 only installs apps signed with a Samsung certificate made for
that very watch, and Galaxy Store no longer takes Tizen watch apps, so it goes
on from Tizen Studio on a computer. The `gymbuddy-watch3-tizen` artifact (or
the `tizen/` folder of this repository) is the Tizen Studio project.

1. **Tizen Studio.** Install Tizen Studio 6.1 with IDE for your computer, from
   https://download.tizen.org/sdk/Installer/tizen-studio_6.1/ (the
   `web-ide_…` installer). In its Package Manager install **Main SDK →
   Wearable 6.0 → Web app. development** and **Extension SDK → Samsung
   Certificate Extension**. (The project is built with the 6.0 tools but
   targets Tizen 5.5, which the Watch3 runs.)
2. **The watch.** Settings → About watch → Software → tap **Software version**
   five times to turn on developer mode. Settings → Connections → Wi-Fi → set
   it to **Always on**, join the same network as the computer, and note the
   watch's IP address (tap the network). Then Settings → About watch → turn on
   **Debugging** (it is in About watch, not in Developer options, which only
   holds a couple of display settings) and restart the watch. A Watch3 can
   only be reached over Wi-Fi this way, not over Bluetooth.
3. **Connect.** In Tizen Studio: Tools → Device Manager → Remote Device Manager
   → **+** → the watch's IP address, port 26101 → switch the connection on, and
   allow it on the watch.
4. **Certificate.** Tools → Certificate Manager → **+** → **Samsung** →
   **Mobile/Wearable** → a profile name → **Create a new author certificate**
   (a name and a password, then sign in with your Samsung account) → **Create a
   new distributor certificate** with privilege level **Public**; the watch's
   DUID is filled in from the connected watch → Finish.
5. **Install.** File → Import → Tizen → Tizen Project → root directory: the
   `tizen` folder → Finish. Right-click the project → Run As → **Tizen Web
   Application**. GymBuddy then opens on the watch and is in its app list.
   (Without the IDE: `tizen build-web -- tizen`, then
   `tizen package -t wgt -s <profile> -- tizen/.buildResult`, then
   `tizen install -n GymBuddy.wgt -s <ip>:26101 -- tizen/.buildResult`.)

**Trying it.** Open GymBuddy on the watch; it says **Waiting for the phone…**.
On the phone, open GymBuddy → ⌚ and allow Nearby devices. Within a few seconds
the card says **Connected to Galaxy Watch3 …** and the watch shows **Phone:**
and the phone's name. **Ping watch** on the phone makes the watch buzz and list
↓ Ping, and the phone lists the pong coming back; **Ping phone**, **Set done**
and **Send** show up on the other side.

If the phone keeps saying **Open GymBuddy on Galaxy Watch3 …** while the watch
app is open, the socket is not getting through. Check that Bluetooth is on and
the watch is connected to this phone in Galaxy Wearable.

### Galaxy Watch4 and later (Wear OS)

`wear/` is a small Wear OS app that talks to the phone app through the Wear OS
Data Layer. The Data Layer only connects apps with the same package name and
the same signing key, so the watch app is `com.gymbuddy.app` too and every
build signs both APKs with the same key. Install the phone and watch APKs from
the same CI run.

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

Then open GymBuddy on both: the phone's card says **Connected to** your watch
and the watch says **Phone:** and the phone's name. If the phone says GymBuddy
is not installed on the watch, or the watch says GymBuddy is not on the phone,
the two APKs come from different builds or keys: install both from the same
run.

## Why it is small

| what | how |
| --- | --- |
| One dependency | Framework classes otherwise: SQLite, JSON, Bluetooth, dialogs and the share sheet all come with Android. The Wear OS Data Layer is the only way to reach a Wear OS watch; R8 keeps just what the Watch screen uses, about 250 KB. |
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
   screen opened on top of an imported backup, the watch messages, the Galaxy
   Watch3 link with the test as the watch on the other end of the Bluetooth
   socket, and the Wear OS app's screen on a round display. Screenshots of each
   screen are uploaded with the test report. Node runs the Galaxy Watch3 app
   against a pretend phone (`tools/watch3_test.js`).
2. **Build release APK** — assembles and signs the phone and Wear OS APKs,
   packs the Galaxy Watch3 project, prints a size breakdown in the job summary
   and fails past the size budget.
3. **Use it on an emulator** — installs the APK on Android 14, checks the fresh
   install, imports `app/src/test/resources/sample-backup.json` through the
   Import Data dialogs, exports it again and compares, runs a saved workout and
   a new one with a picked exercise to the summary, opens an exercise's chart,
   reorders, types with the keyboard up and presses back in the middle of a
   workout, opens the exercise screens, the delete prompt and the Watch screen
   (with Nearby devices refused and then allowed, on an emulator with no
   Google Play services and no watch), checks the screen really is in the
   app's colours, and fails on any crash.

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
  WatchActivity            the Watch screen: runs both watch links, shows the one that got through
  WatchLink                what the two links have in common
  TizenLink                Galaxy Watch3 and older: the Bluetooth socket
  WearOsLink               Galaxy Watch4 and later: the Wear OS Data Layer
  WatchMessage             the messages the phone and the watch send each other
tizen/                     the Galaxy Watch3 app, a Tizen Studio web project
  config.xml               its manifest: package, privileges, Tizen 5.5
  js/main.js               the Bluetooth service and the buttons
  js/message.js            the watch's copy of the message format
wear/src/main/java/com/gymbuddy/wear/
  MainActivity             the Wear OS app's one screen
  WatchMessage             its copy of the message class
tools/
  build_icons.py           cuts the icons out of the Ionicons font, scales the launcher icon
  make_sample_backup.py    writes the sample backup the tests import
  smoke_test.sh            drives the APK on an emulator
  screen_colors.py         tells the smoke test which theme colours are on screen
  watch3_test.js           runs the Galaxy Watch3 app on Node against a pretend phone
```

## Building locally

Needs JDK 17 (21 for the unit tests) and an Android SDK with platform 35:

```bash
./gradlew assembleRelease     # add -PgbStoreFile=... to sign with your own key
```

That builds `app/build/outputs/apk/release/app-release.apk` and the Wear OS
app, `wear/build/outputs/apk/release/wear-release.apk`, both signed with the
same key. The Galaxy Watch3 app is built and signed in Tizen Studio (see
above); `node tools/watch3_test.js` tests it.

## App info

| Field | Value |
| --- | --- |
| App name | GymBuddy |
| Version | 2.0 |
| Android package | `com.gymbuddy.app` |
| Minimum Android | 14 (API 34) |
| Orientation | Portrait |
| Galaxy Watch3 app | `tizen/`, Tizen 5.5 web app, package `GymBuddyW3` |
| Wear OS app | `wear/`, same package, Wear OS 3+ (Galaxy Watch4 and later) |
