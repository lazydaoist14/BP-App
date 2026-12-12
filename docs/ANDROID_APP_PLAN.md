# Android app plan: turning BP Sync into a native app

**Goal:** a native Android app for the Omron HEM-7361T that **syncs reliably every time**, works without an account, and does more with the data than Omron Connect does.

**Starting point:** `web/index.html` is a working proof of concept (tested on a Galaxy S24). The protocol is in [`PROTOCOL.md`](PROTOCOL.md).

---

## 1. Why the official app fails, and how this app avoids it

| Official app problem | Approach here |
|---|---|
| Sync silently fails "half the time" | A single-threaded BLE command queue with timeouts, retries, CRC checks and a visible log |
| Relies on the counter of new records | Always reads all 200 slots and de-duplicates by timestamp, so nothing is lost if a sync breaks partway |
| Cloud account required | Local-first. Cloud backup is opt-in. |
| Opaque errors | Clear states: "monitor not in transfer mode", "wrong key, pair again", "another app is connected" |
| Manual sync | Background auto-sync when the monitor appears (CompanionDeviceManager) |

---

## 2. Tech stack

| Layer | Choice | Why |
|---|---|---|
| Language | Kotlin 2.x | |
| UI | Jetpack Compose + Material 3 | Dynamic colour on Samsung One UI |
| Architecture | MVVM + unidirectional data flow, Hilt for DI | |
| BLE | **Nordic Android BLE Library** (`no.nordicsemi.android:ble-ktx`) or plain `BluetoothGatt` behind your own queue | Nordic's library already handles operation queueing, bonding callbacks and retries, which are the hard parts |
| Device association | `CompanionDeviceManager` | Pairs without location permission and allows background presence wake-ups |
| Storage | Room (SQLite) | |
| Prefs and secrets | DataStore + EncryptedSharedPreferences or Keystore | The 16-byte pairing key |
| Background | WorkManager + `CompanionDeviceService` | |
| Charts | Vico (Compose charts) | |
| Health export | **Health Connect** (`androidx.health.connect:connect-client`) | `BloodPressureRecord`, `HeartRateRecord` |
| PDF reports | `android.graphics.pdf.PdfDocument` | For doctor visits |
| Min SDK | 29 (Android 10). Target the latest. | |

---

## 3. Module layout

```
app/                    Compose UI, navigation, Hilt setup
core/model/             Reading, User, Device, SyncResult
core/database/          Room entities, DAOs, migrations
core/omron/             ← protocol, NO Android UI dependencies
    OmronPacket.kt          build/parse packets, XOR crc
    OmronTransport.kt       4-channel TX/RX chunking, one-command-at-a-time
    OmronSession.kt         unlock, start/end, read/write EEPROM
    Hem7361t.kt             EEPROM map + record parser (device profile)
    DeviceProfile.kt        interface for adding other Omron models later
core/ble/               Android GATT implementation of the transport
feature/sync/           pairing wizard, sync screen, background sync
feature/history/        list, filters, edit notes/tags
feature/insights/       averages, trends, reports
feature/export/         CSV, PDF, Health Connect
```

Keep `core/omron` pure Kotlin behind a `BleTransport` interface. That makes it unit-testable against recorded byte logs and reusable if you add other Omron models (omblepy has profiles for about 14 of them).

```kotlin
interface BleTransport {
    suspend fun writeTx(channel: Int, bytes: ByteArray)            // with response
    val rx: Flow<Pair<Int, ByteArray>>                              // (channel, chunk)
    suspend fun writeUnlock(bytes: ByteArray): ByteArray            // returns the notify reply
    suspend fun enableRx(channels: IntRange); suspend fun disableRx()
}

interface DeviceProfile {
    val modelName: String
    val userStarts: List<Int>; val recordsPerUser: Int; val recordSize: Int
    val settingsRead: Int; val settingsWrite: Int
    val unreadSection: IntRange; val timeSection: IntRange
    fun parse(record: ByteArray): Reading?
}
```

---

## 4. BLE implementation notes

### Permissions (manifest)

```xml
<uses-permission android:name="android.permission.BLUETOOTH_SCAN"
    android:usesPermissionFlags="neverForLocation" />
<uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />
<!-- Android 10–11 only -->
<uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.BLUETOOTH_ADMIN" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.REQUEST_COMPANION_RUN_IN_BACKGROUND" />
<uses-permission android:name="android.permission.REQUEST_OBSERVE_COMPANION_DEVICE_PRESENCE" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<uses-feature android:name="android.hardware.bluetooth_le" android:required="true" />
```

### Pairing wizard

1. Explain the steps and show an illustration of holding the BT button until **-P-** blinks.
2. `CompanionDeviceManager.associate()` with a `BluetoothLeDeviceFilter` whose name pattern is `BLESmart.*` **or** whose service UUID is the parent service. The system shows its own picker.
3. Connect, then run the pairing flow from PROTOCOL.md §5.1. Call `createBond()` explicitly if `BOND_NONE` after enabling notifications on RX ch0, and wait for `ACTION_BOND_STATE_CHANGED` → `BOND_BONDED`.
4. Generate a random key with `SecureRandom`, program it, and store it encrypted. Offer "Export key" (a QR code or hex string) so a reinstall or a second phone works without pairing again.
5. Run start → end once, as on a factory-fresh device, then disconnect.
6. Call `startObservingDevicePresence(address)`.

### GATT rules that prevent "half the time" failures

- **One operation at a time.** Queue every read, write, descriptor write and `setCharacteristicNotification`, and wait for its callback before the next.
- Use `TRANSPORT_LE` in `connectGatt(context, false, cb, BluetoothDevice.TRANSPORT_LE)`.
- On connect: wait about 300–600 ms, then `discoverServices()`. Request `CONNECTION_PRIORITY_HIGH` during the transfer, which makes it about 2× faster.
- Treat GATT status 133, 8, 19 and 22 as "retry the connection". Close the old `BluetoothGatt` before you retry, and allow up to 3 attempts with backoff.
- Always `gatt.close()` at the end. Leaked GATT clients are a classic cause of failures on the next try.
- Send **End transmission** in a `finally` block when possible.
- Write each sync's packet log to a rolling file (the last 10 syncs), with a "Share debug log" button.

### Background auto-sync

- `CompanionDeviceService.onDeviceAppeared()` fires when the monitor starts advertising, i.e. when the user presses the BT button after measuring. Start a short foreground service (type `connectedDevice`), sync, post a notification ("2 new readings · 128/82"), and stop.
- Fallback for OEMs that are strict about background work (Samsung): a WorkManager periodic job can't help, because the monitor only advertises on a button press. Instead, keep the in-app **Sync** button one tap away, and add a home-screen widget and a Quick Settings tile that trigger it.

---

## 5. Data model (Room)

```kotlin
@Entity(indices = [Index(value = ["deviceId", "userSlot", "measuredAt"], unique = true)])
data class ReadingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val deviceId: String,          // monitor MAC or serial
    val userSlot: Int,             // 1 or 2 on the monitor
    val profileId: Long,           // the person, see below
    val measuredAt: LocalDateTime, // monitor local time
    val zoneId: String,            // phone zone at sync
    val systolic: Int, val diastolic: Int, val pulse: Int,
    val irregularHeartbeat: Boolean, val bodyMovement: Boolean,
    val raw: ByteArray,            // 16 raw bytes for future decoding
    val source: String,            // "ble" | "manual" | "import"
    val note: String? = null, val tags: String? = null, // "after coffee", "stressed", "left arm"
    val excluded: Boolean = false, // user can hide outliers from averages
    val syncedAt: Instant
)

@Entity data class Profile(@PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String, val colour: Int, val birthYear: Int?, val targetSys: Int?, val targetDia: Int?)

@Entity data class Medication(@PrimaryKey(autoGenerate = true) val id: Long = 0,
    val profileId: Long, val name: String, val dose: String, val schedule: String, val active: Boolean)
```

Mapping profiles to monitor user slots (User 1 → "Dad", User 2 → "Mom") is a setting. The unique index makes re-syncing idempotent.

**Import:** support the web app's CSV (`user,datetime,dia,sys,bpm,mov,ihb`) so readings saved in Chrome carry over.

---

## 6. Features: making it better than the original

### MVP (v1.0)
- Pairing wizard and one-tap sync with a progress bar and clear error messages
- Two profiles mapped to User 1 and User 2
- History list with flags (irregular heartbeat, movement), notes and tags
- Dashboard: latest reading, 7- and 30-day averages, trend chart
- Clock sync on every sync (toggle)
- CSV import/export, plus a debug log export

### v1.1
- Auto-sync via CompanionDeviceService, with a notification summary
- Health Connect write (`BloodPressureRecord` + `HeartRateRecord`), de-duplicated by client record ID `"{deviceId}-{slot}-{timestamp}"`
- **Doctor report PDF:** date range, morning/evening averages, chart, a table of readings and a flag summary
- Reminders: morning and evening measurement reminders, adjustable

### v1.2
- **Home monitoring averages the way clinicians ask for them:** morning and evening sessions, averaging 2–3 readings taken a minute apart, and a "7-day home BP log" mode. Make the session rules (time windows, first-day exclusion) configurable, and cite the guideline the user chooses rather than hard-coding thresholds.
- Medication log with an overlay on the chart ("started amlodipine")
- Home-screen widget (Glance) and Quick Settings tile "Sync BP"
- Wear OS tile with the latest reading (optional)

### v2
- Encrypted backup to Google Drive (user's own account), or export/import of a local encrypted file
- Decode the AFib flag and the cuff-wrap flag (PROTOCOL.md §9)
- Other Omron models through `DeviceProfile` (port omblepy's other profiles)
- Shareable read-only link or PDF for a family member

### Ideas to stay away from
- Diagnosing or giving medication advice. Show readings, averages and user-chosen reference ranges, with a clear "not medical advice" line. Making claims about a diagnosis could bring the app under medical-device regulation (CDSCO in India, FDA/MDR elsewhere).

---

## 7. Screens

1. **Onboarding:** permissions → pairing wizard → map user slots to profiles
2. **Home:** profile switcher, big latest-reading card, a sync button with status, 7/30-day averages, a mini trend
3. **History:** grouped by day; tap a reading to edit its note or tags or exclude it; filters (morning/evening, flags, tags)
4. **Insights:** trend chart with range selector, morning vs evening, a distribution, the medication overlay
5. **Reports:** choose a date range → PDF → share sheet
6. **Settings:** device (re-pair, key export, clock sync, forget), profiles, Health Connect, reminders, backup, debug log

---

## 8. Testing strategy

- **Unit tests** (`core/omron`): packet build and CRC against the fixed vectors in PROTOCOL.md; the record parser against known records; the ring-buffer read math (wrapped and unwrapped cases).
- **Fake transport:** a `FakeOmronDevice` that holds an in-memory EEPROM and answers like the real monitor. Use it for session tests: timeouts, CRC errors, out-of-order channel chunks, a wrong key.
- **Recorded sessions:** capture real packet logs from your monitor (the debug log) and replay them in tests.
- **Device matrix:** Samsung S24 (One UI), a Pixel, and one cheaper phone (Xiaomi/Realme), because BLE stacks differ.
- **Sniffing:** turn on Android's "Enable Bluetooth HCI snoop log" in Developer options and open the log in Wireshark to debug GATT issues.

---

## 9. Milestones

| # | Deliverable | Done when |
|---|---|---|
| 1 | `core/omron` + unit tests + fake device | All protocol tests pass without hardware |
| 2 | Android GATT transport + debug screen | Sync 20 times in a row on the S24 with no failures |
| 3 | Room + history + dashboard | CSV from the web app imports correctly |
| 4 | Pairing wizard with CompanionDeviceManager | Factory-reset or Omron-paired monitor pairs on the first try |
| 5 | Auto-sync + notifications | A reading appears without opening the app |
| 6 | Health Connect + PDF report | Shows in Samsung Health / report opens on a PC |
| 7 | Polish, Play Store listing | Privacy policy, data-safety form, health-app declaration |

---

## 10. Play Store notes

- Google Play requires a **Health apps declaration** and a privacy policy for apps that handle health data. Health Connect access also needs its own permissions declaration.
- Don't use "Omron" in the app name or icon. Describing compatibility in the listing ("works with Omron HEM-7361T") is the usual approach, but check trademark guidance.
- Check omblepy's licensing before you publish code derived from it (see PROTOCOL.md header).
