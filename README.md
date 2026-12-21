# BP Sync

A reliable, local-first replacement for the Omron Connect app for the **Omron HEM-7361T** (M7 Intelli IT / M500 Intelli IT) upper-arm blood pressure monitor.

**Status:**

| Part | State |
|---|---|
| Web app (`web/index.html`) | ✅ Working. Pairs and syncs on a Samsung Galaxy S24 in Chrome. |
| Protocol spec (`docs/PROTOCOL.md`) | ✅ Complete for readout, pairing, time sync and the unread counter |
| Protocol library (`core/omron`) | ✅ Pure Kotlin, tested against a fake monitor |
| Native Android app (`app/`) | 🧪 Builds and passes tests; BLE not yet tried on hardware |

## Repository layout

```
README.md                  this file
CLAUDE.md                  context for AI coding assistants working on the project
docs/PROTOCOL.md           BLE protocol: UUIDs, packets, EEPROM map, record format, flows
docs/ANDROID_APP_PLAN.md   architecture, features, data model, milestones for the native app
web/index.html             the working Web Bluetooth app (single file, no build step)
core/omron/                pure-Kotlin protocol: packets, pairing, sync, fake monitor, tests
app/                       Android app (Kotlin, Compose, Hilt, Room)
```

## The Android app

Build with `./gradlew :app:assembleDebug` (JDK 17+, Android SDK 35). `./gradlew test` runs the
protocol tests, export/statistics tests, screen snapshots (`app/src/test/snapshots/images/`) and
Robolectric end-to-end tests (`app/src/test/java/dev/bpsync/app/e2e/`): the demo sync through the
real protocol code into Room, undo, encrypted backup and CSV round trips, reminders, and swipe/tap
interactions. Robolectric downloads a ~160 MB Android jar on first run; Maven Central rate-limits it
from busy shared IPs, so cache `~/.m2` in CI.

- **Sync:** guided pairing; one tap reads both users' 200 slots, sets the monitor's clock and
  de-duplicates. Demo mode simulates a monitor.
- **Home:** latest reading, today's morning/evening status, 7- and 30-day averages, 14-day chart.
- **History:** list or month calendar (marks per morning/evening, coloured by reference band),
  filters, notes and tags, swipe to delete or leave out of averages, with undo. Deleted readings
  stay deleted: the app keeps them hidden so syncs skip them, and Settings → Deleted readings
  puts them back.
  Hand entry uses number wheels pre-set to your last reading.
- **Medication:** the card under the person's name in History holds what they take (name, dose,
  and a 1-0-1 morning-afternoon-night pattern). To record a change, edit the list and pick the day it changed; the old list stays in the
  history. The Log and the PDF show a "Medication from …" line where it changed ("was …" only when
  the dates shown include the old medication), the PDF lists it under the patient's name, and the
  CSV has a `medication` column.
- **Insights:** averages, morning vs evening, band distribution, time of day, variability.
- **Reports:** A4 PDF for a doctor, one line per reading (SYS/DIA together, Arm column when known, Flags switch for the IHB/movement counts and the Flags column): summary then readings, readings then summary, readings only
  or summary only. A coloured "Left arm"/"Right arm" pill sits under each reading (the
  reading's arm tag, else the person's usual arm), in History and in the PDF. CSV export adds `arm` and the raw 16-byte record in hex.
- **Monitor symbols:** the AFib and cuff-wrap symbols aren't decoded yet (PROTOCOL.md §9). On a
  synced reading, tick what the monitor showed; a CSV export with those ticks and the raw bytes
  is what's needed to find the bits.
- **Reminders:** morning and evening notifications, skipped once everyone has measured.
- **Auto-sync (Android 12+):** Settings → *Sync automatically* links the monitor through Android's
  companion-device service. Whenever the monitor advertises, Android wakes the app, which syncs in
  a short foreground service and posts "3 new readings · latest 128/82". No button press is
  needed: the monitor advertises after a measurement while it's on (confirmed on a HEM-7361T with
  an Android 16 phone). A short press of its Bluetooth button also works.
- **Backup:** JSON backup, optionally encrypted with a password; restore by merge or replace.

Motion follows published timings from transitions.dev, beUI and affectUI, re-implemented in
Compose (see `app/src/main/java/dev/bpsync/app/ui/motion/Motion.kt`).

## The web app

A single HTML file using **Web Bluetooth**. No build step, no server code, no account.

**Features**
- Pair (programs a key into the monitor) and sync both User 1 and User 2 (100 readings each)
- Latest reading, 7-day / 30-day / all-time averages, trend chart (last 40 readings)
- Irregular heartbeat and body movement flags
- Optional: set the monitor's clock to the phone's time
- CSV export and import; readings saved in the browser (localStorage)
- Editable pairing key and a packet log for debugging

**Requirements**
- Chrome on Android (or desktop Chrome/Edge). iPhone Safari has no Web Bluetooth.
- Served over **https**. Opening the file from local storage or inside an in-app viewer won't work. Free hosting options: Netlify Drop (drag and drop the file), GitHub Pages or Cloudflare Pages.
- Android 12+: Chrome needs the *Nearby devices* permission. Android 11 and lower: Location on.

**Usage**
1. Force-stop Omron Connect, so it doesn't hold the connection.
2. **First time:** hold the monitor's Bluetooth button until **-P-** blinks → tap **Pair** → pick `BLESmart_…` (or tick *Show all nearby Bluetooth devices*) → accept Android's pairing prompt.
3. **Every sync:** short-press the Bluetooth button → tap **Sync readings** (about 30 seconds).
4. Export a CSV backup now and then. Clearing Chrome's site data deletes stored readings.

**Known side effect:** pairing replaces the key Omron Connect programmed, so the official app must pair again if you go back to it.

**CSV format** (also what the Android app should import):

```
user,datetime,dia,sys,bpm,mov,ihb
1,2026-12-12 07:31:05,81,128,72,0,0
```
`datetime` is the monitor's local time, `YYYY-MM-DD HH:MM:SS`. `mov` and `ihb` are 0 or 1.

## Credits and licensing

The BLE protocol comes from **[omblepy](https://github.com/userx14/omblepy)** by userx14 and contributors (LazyT, zivanfi, RobertWojtowicz and others), which in turn builds on the reverse-engineering in [UBPM](https://codeberg.org/LazyT/ubpm). This project ports their findings from Python to JavaScript, and later to Kotlin.

The cloned omblepy repository had no LICENSE file. **Confirm the licensing with the authors before you publish or sell** anything based on it, and credit them either way.

Not affiliated with or endorsed by OMRON Healthcare. "OMRON" is a trademark of its owner. This software displays readings recorded by the monitor and does not provide medical advice.
