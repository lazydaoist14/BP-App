# Omron HEM-7361T BLE protocol

This is the full Bluetooth Low Energy protocol the working web app (`web/index.html`) uses to talk to the **Omron HEM-7361T** (sold as M7 Intelli IT / M500 Intelli IT). It was confirmed on a Samsung Galaxy S24 using Chrome's Web Bluetooth.

**Source:** this is a port of [omblepy](https://github.com/userx14/omblepy) by userx14 and contributors (reference commit `68c4fa0`). omblepy reverse-engineered the protocol and lists the HEM-7361T as tested for pairing, readout, the unread counter and time sync. I couldn't find a LICENSE file in the cloned repository, so check the licensing with the authors before you distribute anything based on it.

> The protocol is not documented by Omron and could change with firmware updates. Treat it as reverse-engineered: be defensive about errors and never write to EEPROM addresses other than the ones listed here.

---

## 1. GATT layout

The monitor does **not** use the standard Bluetooth Blood Pressure Service (0x1810) for downloading stored records. Everything goes through one proprietary service.

| Role | UUID |
|---|---|
| Parent service | `ecbe3980-c9a2-11e1-b1bd-0002a5d5c51b` |
| Unlock / key characteristic (write with response + notify) | `b305b680-aee7-11e1-a730-0002a5d5c51b` |
| TX ch0 (phone → monitor) | `db5b55e0-aee7-11e1-965e-0002a5d5c51b` |
| TX ch1 | `e0b8a060-aee7-11e1-92f4-0002a5d5c51b` |
| TX ch2 | `0ae12b00-aee8-11e1-a192-0002a5d5c51b` |
| TX ch3 | `10e1ba60-aee8-11e1-89e5-0002a5d5c51b` |
| RX ch0 (monitor → phone, notify) | `49123040-aee8-11e1-a74d-0002a5d5c51b` |
| RX ch1 | `4d0bf320-aee8-11e1-a0d9-0002a5d5c51b` |
| RX ch2 | `5128ce60-aee8-11e1-b84b-0002a5d5c51b` |
| RX ch3 | `560f1420-aee8-11e1-8184-0002a5d5c51b` |

**Advertised name:** usually starts with `BLESmart_` followed by an ID. Some units advertise differently, so the app should also offer a "show all devices" scan.

**When it is visible:**

| Monitor state | How to get there | Use for |
|---|---|---|
| Pairing mode | Hold the Bluetooth button until **-P-** blinks | First-time key programming and OS bonding |
| Transfer mode | Short-press the Bluetooth button (the BT icon blinks) | Normal sync |
| After a measurement | Nothing: the monitor advertises while it's still on (observed Dec 2026 on the owner's HEM-7361T: background sync started with no button press) | Normal sync, auto-sync |

The monitor advertises for only about 30–60 seconds, then switches off. It also cannot be connected if another app (for example Omron Connect) is holding the connection.

---

## 2. Multi-channel transport

A logical packet is at most 64 bytes, split into 16-byte chunks across the 4 channels:

- **TX:** bytes `0..15` go to TX ch0, `16..31` to ch1, and so on. Write each chunk **with response**, in order. Most commands are 8 bytes and use only ch0. EEPROM writes of 16 data bytes are 24 bytes and use ch0 and ch1.
- **RX:** each RX channel notifies its own chunk. Buffer them per channel. Byte 0 of the ch0 chunk is the total packet length `L`. The packet is complete once channels `0 .. ceil(L/16)-1` have all arrived. Join the chunks in channel order and cut to `L` bytes. Then clear the buffers.

Notifications can arrive out of order across channels, so always buffer by channel index, never by arrival order.

---

## 3. Packet format

```
offset  size  field
0       1     L       total packet length including header and checksum
1       2     type    command/response type (see table)
3       2     addr    EEPROM address, BIG-endian
5       1     n       number of data bytes
6       n     data
6+n     1     0x00    padding
7+n     1     crc     XOR of all previous bytes, so that XOR over the whole packet == 0
```

**Check:** XOR every byte of a received packet, including the checksum. The result must be `0`, otherwise drop the packet and retry.

| Direction | Type | Meaning |
|---|---|---|
| → | `00 00` | start transmission |
| ← | `80 00` | start OK |
| → | `01 00` | read EEPROM block |
| ← | `81 00` | read reply (data = the requested bytes) |
| → | `01 c0` | write EEPROM block |
| ← | `81 c0` | write OK |
| → | `0f 00` | end transmission |
| ← | `8f 00` | end reply. `data[0]` is a status code, 0 = OK. Read it as the single byte at offset 6. |

**Quirk:** if a reply's `n` is larger than `L - 8`, the monitor did not actually send the data. Treat the block as `n` bytes of `0xFF` (empty).

### Fixed commands

| Command | Bytes |
|---|---|
| Start transmission | `08 00 00 00 00 10 00 18` |
| End transmission | `08 0f 00 00 00 00 00 07` |

### Read block (`01 00`)

```
08 01 00 AH AL NN 00 CRC        AH AL = address (big-endian), NN = byte count (≤ 0x10 used)
```
Example: read 16 bytes at `0x0098` → `08 01 00 00 98 10 00 81`.

The reply must have type `81 00` **and** the same address. If not, retry.

### Write block (`01 c0`)

```
LL 01 c0 AH AL NN <NN data bytes> 00 CRC     LL = NN + 8
```
The reply must have type `81 c0` and the same address.

### Timing and retries

- Send one command, then wait for its reply. **Never pipeline.**
- 1.5 s per attempt and up to 5 attempts, resending the same command each time. This matches omblepy (1.0 s) with extra margin for Android.
- Reading both users (200 blocks of 16 bytes) takes about 20–40 seconds.

---

## 4. Key (unlock) characteristic

Before any data transfer, the monitor must be unlocked with a 16-byte key that was programmed into it during pairing. You choose the key yourself.

- **Default key** used by omblepy and the web app: `deadbeaf12341234deadbeaf12341234`
- For the Android app, generate a **random 16-byte key per install** and keep it in EncryptedSharedPreferences or Keystore-backed storage. Let the user export it, so they can reinstall without pairing again.

Writes go to the unlock characteristic **with response**, and the answer arrives as a **notification on the same characteristic**. Subscribe first.

| Action | Write | Expected notification (first 2 bytes) |
|---|---|---|
| Enter key-programming mode (pairing mode only) | `02` + 16 × `00` | `82 00` |
| Program new key | `00` + key[16] | `80 00` |
| Unlock with key (every sync) | `01` + key[16] | `81 00` (anything else means wrong key) |

---

## 5. Flows

### 5.1 First-time pairing (monitor shows -P-)

1. Connect GATT and discover the parent service.
2. **Enable notifications on RX ch0.** This makes the monitor send an SMP Security Request, which starts **OS-level BLE bonding**. Android shows a pairing prompt. Calls may fail while bonding runs, so retry about 6 times with 1 s gaps.
3. Enable notifications on the unlock characteristic.
4. Write `02 00…00` until the reply is `82 00`. Allow up to 10 attempts 1 s apart, because bonding may still be finishing.
5. Write `00 + key`. Expect `80 00`.
6. Disable notifications on unlock and RX ch0.
7. Enable notifications on all 4 RX channels, then send **start** followed by **end**. omblepy found this necessary on a factory-fresh device.
8. Disconnect. From now on the monitor accepts this key, from any phone or PC.

**Side effect:** this replaces Omron Connect's key. The official app will need to pair again before it can sync.

### 5.2 Normal sync (monitor in transfer mode)

1. Connect and discover services. The bond already exists from pairing.
2. Enable notifications on unlock, write `01 + key`, expect `81 00`, then disable notifications on unlock.
3. Enable notifications on all 4 RX channels.
4. **Start transmission.**
5. Read the records (§6), and optionally the settings (§7).
6. Optional: write the time sync and/or the unread-counter reset (§7).
7. **End transmission** and check that the status byte is 0.
8. Disable notifications and disconnect.

**Always try to send End**, even after an error, so the monitor leaves transfer mode cleanly.

---

## 6. EEPROM map (HEM-7361T)

| Item | Value |
|---|---|
| Users | 2 |
| Records per user | 100 (ring buffer) |
| Record size | 16 bytes (`0x10`) |
| Transfer block size | 16 bytes |
| User 1 records start | `0x0098` (to `0x06D7`) |
| User 2 records start | `0x06D8` (to `0x0D17`) |
| Settings **read** base | `0x0010` |
| Settings **write** base | `0x0054` |
| Unread-counter section | settings offset `0x00`–`0x10` (16 bytes) |
| Time-sync section | settings offset `0x2C`–`0x3C` (16 bytes) |

The read and write bases are different. To read settings offset `X`, read at `0x0010 + X`. To write it, write at `0x0054 + X`.

An empty record slot is 16 × `0xFF`. Skip it.

---

## 7. Settings sections

### 7.1 Unread-records counter (incremental sync)

Read 16 bytes at `0x0010`. For user `u` (0 or 1):

- `lastWrittenSlot[u] = bytes[2u]`: the ring-buffer slot of the newest record, which is also the number of slots used before wrap.
- `unread[u] = bytes[2u + 4]`

Where to read the new records:

```
if lastWrittenSlot >= unread:
    read  start + REC*(lastWrittenSlot - unread),  REC*unread bytes
else:  # wrapped
    read  start,                                   REC*lastWrittenSlot bytes
    read  start + REC*(100 + lastWrittenSlot - unread), REC*(unread - lastWrittenSlot) bytes
```

**Reset after a successful sync:** keep bytes 0–3, set bytes 4–7 to `00 80 00 80` (0x8000 little-endian for each user, meaning "no new records"), keep bytes 8–15, and write all 16 bytes to `0x0054`.

> Recommendation: still read **all** 200 slots and de-duplicate by timestamp. It is fast enough and avoids losing data if a reset fails partway. Use the counter only for a fast "is there anything new?" check, and reset it only so the monitor's own indicator clears.

### 7.2 Time sync

Read 16 bytes at `0x0010 + 0x2C = 0x003C`.

```
byte 0..7    keep unchanged
byte 8       year - 2000
byte 9       month (1-12)
byte 10      day
byte 11      hour (0-23)
byte 12      minute
byte 13      second
byte 14      (sum of bytes 0..13) & 0xFF
byte 15      0x00
```

Write all 16 bytes to `0x0054 + 0x2C = 0x0080` as **one** block (a 24-byte packet over TX ch0 and ch1). Bytes 8–13 as read back show the monitor's current clock, which you can use to warn about drift.

---

## 8. Record format (16 bytes)

**omblepy's definition:** treat the 16 bytes as one **little-endian** 128-bit integer. Bit index 0 is that integer's most significant bit. `field(first,last) = (big >> (128 - (last+1))) & ((1 << (last-first+1)) - 1)`.

**The same fields as plain byte operations**, verified to match omblepy on more than 10,000 random records:

| Field | Formula | Notes |
|---|---|---|
| Systolic (mmHg) | `b[0] + 25` | stored with an offset of 25 |
| Diastolic (mmHg) | `b[1]` | |
| Pulse (bpm) | `b[2]` | |
| Year | `(b[3] & 0x3F) + 2000` | `b[3]` bits 7–6 unknown |
| Hour | `b[4] & 0x1F` | |
| Day | `((b[5] & 0x03) << 3) \| (b[4] >> 5)` | |
| Month | `(b[5] >> 2) & 0x0F` | |
| Irregular heartbeat (IHB) | `(b[5] >> 6) & 1` | |
| Body movement | `b[5] >> 7` | |
| Second | `min(b[6] & 0x3F, 59)` | the raw value can reach 63, so clamp it |
| Minute | `((b[7] & 0x0F) << 2) \| (b[6] >> 6)` | |
| `b[7]` bits 7–4, `b[8..15]` | unknown | AFib indicator, cuff-wrap OK and morning hypertension flags probably live here (see §9) |

Kotlin:

```kotlin
data class Reading(val time: LocalDateTime, val sys: Int, val dia: Int, val pulse: Int,
                   val irregular: Boolean, val movement: Boolean, val raw: ByteArray)

fun parseRecord(r: ByteArray): Reading? {
    if (r.all { it == 0xFF.toByte() }) return null
    val b = IntArray(16) { r[it].toInt() and 0xFF }
    val month = (b[5] shr 2) and 0x0F
    val day = ((b[5] and 0x03) shl 3) or (b[4] shr 5)
    val hour = b[4] and 0x1F
    val minute = ((b[7] and 0x0F) shl 2) or (b[6] shr 6)
    val second = minOf(b[6] and 0x3F, 59)
    if (month !in 1..12 || day !in 1..31 || hour > 23 || minute > 59) return null
    return runCatching {
        Reading(LocalDateTime.of((b[3] and 0x3F) + 2000, month, day, hour, minute, second),
                b[0] + 25, b[1], b[2], (b[5] shr 6) and 1 == 1, b[5] shr 7 == 1, r.copyOf())
    }.getOrNull()
}
```

**Store the raw 16 bytes** with every reading, so unknown flags can be decoded later without asking the user to sync again.

Timestamps are the monitor's **local wall-clock time** with no timezone. Store them as `LocalDateTime` plus the phone's zone at sync time.

---

## 9. Unknowns worth investigating

- **AFib indicator flag:** the box advertises an AFib indicator, and the bit is probably in `b[7..15]`. To find it, take readings that show and don't show the AFib symbol and compare the raw bytes.
- **Cuff wrap guide (Intelli Wrap) OK/NG** and the **morning-hypertension** marker: same method.
- **Measurement-in-progress live data:** the monitor might also expose the standard Blood Pressure Service (0x1810, characteristic 0x2A35) for live readings. That hasn't been verified. Scan its GATT table with nRF Connect.
- **Battery level:** check for the standard Battery Service (0x180F).
- **Device info:** check the Device Information Service (0x180A) for the serial number and firmware version.

---

## 10. Gotchas from the web build

- Android does **not** list the monitor in the system Bluetooth settings. Discovery has to happen in-app with a BLE scan.
- Omron Connect running in the background will hold the connection, so ask the user to force-stop it.
- On Android 11 and lower, Location must be on to scan. Android 12+ needs the Nearby devices permission instead.
- Bonding happens in the middle of the flow (§5.1 step 2), so GATT calls right after it can fail. Retry with backoff instead of giving up.
- Some phones need a short delay (about 300–600 ms) after connecting before service discovery succeeds.
