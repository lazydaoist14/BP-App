# Project context for AI coding assistants

## What this is
BP Sync: a replacement app for the Omron HEM-7361T blood pressure monitor. A working Web Bluetooth version exists in `web/index.html`. The next step is a native Android app (Kotlin, Compose) following `docs/ANDROID_APP_PLAN.md`.

## Source of truth
- **Protocol:** `docs/PROTOCOL.md`. Do not invent UUIDs, commands or EEPROM addresses. If something isn't in that file, it's unknown and must be tested on hardware.
- **Reference implementation:** the JavaScript `Omron` class and `parse()` in `web/index.html`. It is known to work on a Galaxy S24.
- **Upstream:** omblepy (`deviceSpecific/hem-7361t.py`, `omblepy.py`, `sharedDriver.py`).

## Hard rules
1. **Never write to EEPROM** except the time-sync section (`0x0080`, 16 bytes) and the unread-counter section (`0x0054`, 16 bytes). A wrong write can corrupt the monitor's settings or memory.
2. One BLE operation in flight at a time. Every GATT call waits for its callback.
3. Always attempt *End transmission* (`080f000000000007`) and `gatt.close()` in cleanup paths.
4. Read all 200 record slots and de-duplicate by (device, user slot, timestamp). Never delete local readings because the monitor no longer has them, since its memory is a 100-slot ring buffer per user.
5. Keep the 16 raw bytes of every record.
6. The pairing key is a secret: encrypted storage, never logged in full (log the first 4 hex characters only).
7. No diagnostic or treatment claims in the UI. Show values, averages, user-chosen reference ranges and a "not medical advice" note.

## Test vectors
- Start: `08 00 00 00 00 10 00 18` → reply type `80 00`
- End: `08 0f 00 00 00 00 00 07` → reply type `8f 00`, data[0] = 0
- Read 16 bytes at 0x0098: `08 01 00 00 98 10 00 81`
- XOR of every byte of a valid packet = 0
- Empty record: 16 × `FF`
- Systolic = byte0 + 25; diastolic = byte1; pulse = byte2 (full table in PROTOCOL.md §8)

## Conventions
- Kotlin, coroutines/Flow, Hilt, Room, Compose Material 3, min SDK 29.
- `core/omron` is pure Kotlin with no `android.*` imports, so it can be tested on the JVM with a fake transport.
- Timestamps from the monitor are `LocalDateTime` (no zone). Store the phone's `ZoneId` alongside.

## Owner's setup
Samsung Galaxy S24, Chrome, India (Asia/Kolkata). Monitor: HEM-7361T with two users.
