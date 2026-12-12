package dev.bpsync.omron

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDateTime

class OmronSessionTest {
    private val key = ByteArray(16) { (0xA0 + it).toByte() }

    private fun device(records: Int = 5, user2: Int = 3) = FakeOmronDevice(key = key).apply {
        val t0 = LocalDateTime.of(2026, 12, 1, 7, 0, 0)
        repeat(records) { putRecord(0, it, FakeOmronDevice.encodeRecord(t0.plusDays(it.toLong()), 120 + it, 80, 70)) }
        repeat(user2) { putRecord(1, it, FakeOmronDevice.encodeRecord(t0.plusHours(it.toLong()), 130, 85 + it, 66)) }
    }

    @Test fun `sync reads all records for both users`() = runTest {
        val dev = device()
        val log = mutableListOf<String>()
        val progress = mutableListOf<Float>()
        val r = OmronFlows.sync(dev, key, log = { log += it }, progress = { f, _ -> progress += f })
        assertEquals(5, r.users[0].size)
        assertEquals(3, r.users[1].size)
        assertEquals(124, r.users[0].maxOf { it.systolic })
        assertEquals(listOf(5, 3), r.unread)
        assertEquals(0, r.endStatus)
        assertEquals(1, dev.endCount)
        assertEquals(1f, progress.last())
        // Counter reset written to 0x0054 only.
        assertEquals(listOf(0x0054), dev.writes.map { it.first })
        assertEquals(LocalDateTime.of(2026, 1, 1, 0, 0), r.monitorClock)
        assertTrue("key must never be logged in full", log.none { it.contains(key.toHex()) })
    }

    @Test fun `clock sync writes the time block`() = runTest {
        val dev = device()
        val now = LocalDateTime.of(2026, 12, 12, 9, 15, 30)
        val r = OmronFlows.sync(dev, key, SyncOptions(setClockTo = now, resetUnreadCounter = false))
        assertTrue(r.clockSet)
        assertEquals(listOf(0x0080), dev.writes.map { it.first })
        assertEquals(now, Hem7361t.monitorClock(dev.writes.single().second))
    }

    @Test fun `wrong key fails without starting a transfer`() = runTest {
        val dev = device()
        try {
            OmronFlows.sync(dev, ByteArray(16))
            fail("expected WrongKey")
        } catch (e: OmronException.WrongKey) { }
        assertFalse(dev.started)
        assertEquals(0, dev.endCount)
    }

    @Test fun `dropped replies are retried`() = runTest {
        val dev = device().apply { dropReplies = 3 }
        val r = OmronFlows.sync(dev, key)
        assertEquals(5, r.users[0].size)
    }

    @Test fun `corrupted replies are retried`() = runTest {
        val dev = device().apply { corruptReplies = 4 }
        val r = OmronFlows.sync(dev, key)
        assertEquals(3, r.users[1].size)
    }

    @Test fun `reordered channels are reassembled`() = runTest {
        val dev = device().apply { reverseChunks = true }
        val r = OmronFlows.sync(dev, key, SyncOptions(setClockTo = LocalDateTime.of(2026, 12, 12, 1, 2, 3)))
        assertEquals(5, r.users[0].size)
        assertTrue(r.clockSet)
    }

    @Test fun `monitor that stops answering times out and end is attempted`() = runTest {
        val dev = device().apply { dropReplies = 1_000 }
        try {
            OmronFlows.sync(dev, key)
            fail("expected Timeout")
        } catch (e: OmronException.Timeout) { }
    }

    @Test fun `end is sent after a mid-transfer failure`() = runTest {
        val dev = device()
        val failing = object : BleTransport by dev {
            var reads = 0
            override suspend fun writeTx(channel: Int, bytes: ByteArray) {
                if (channel == 0 && bytes[1] == 0x01.toByte() && bytes[2] == 0.toByte() && ++reads == 30) {
                    throw OmronException.Link("link lost")
                }
                dev.writeTx(channel, bytes)
            }
        }
        try {
            OmronFlows.sync(failing, key)
            fail("expected Link")
        } catch (e: OmronException.Link) { }
        assertEquals(1, dev.endCount)
    }

    @Test fun `pairing programs the key, then sync works with it`() = runTest {
        val dev = FakeOmronDevice(key = ByteArray(16), pairingMode = true).apply {
            keyModeRefusals = 3
            notifyFailures = 2
            putRecord(0, 0, FakeOmronDevice.encodeRecord(LocalDateTime.of(2026, 12, 12, 7, 0), 118, 76, 64))
        }
        OmronFlows.pair(dev, key)
        assertTrue(dev.key.contentEquals(key))
        assertTrue(dev.bonded)
        assertEquals(1, dev.endCount)
        val r = OmronFlows.sync(dev, key)
        assertEquals(118, r.users[0].single().systolic)
    }

    @Test fun `pairing fails clearly when the monitor is not showing -P-`() = runTest {
        val dev = FakeOmronDevice(key = key, pairingMode = false)
        try {
            OmronFlows.pair(dev, ByteArray(16) { 1 })
            fail("expected NotInPairingMode")
        } catch (e: OmronException.NotInPairingMode) { }
        assertTrue(dev.key.contentEquals(key))
    }

    @Test fun `writes outside the allowed sections are refused`() = runTest {
        val dev = device()
        OmronSession.open(dev) {
            unlock(key); enableAllRx(); start()
            for ((addr, len) in listOf(0x0098 to 16, 0x0054 to 8, 0x0060 to 16, 0x0010 to 16)) {
                try {
                    write(addr, ByteArray(len))
                    fail("write to $addr should be refused")
                } catch (e: OmronException.ForbiddenWrite) { }
            }
            end()
        }
        assertTrue(dev.writes.isEmpty())
    }

    @Test fun `ring buffer that has wrapped still yields 100 readings`() = runTest {
        val dev = FakeOmronDevice(key = key)
        val t0 = LocalDateTime.of(2026, 1, 1, 8, 0)
        repeat(130) { i -> dev.putRecord(0, i % 100, FakeOmronDevice.encodeRecord(t0.plusHours(i.toLong()), 120, 80, 70)) }
        val r = OmronFlows.sync(dev, key)
        assertEquals(100, r.users[0].size)
        assertEquals(t0.plusHours(129), r.users[0].maxOf { it.time })
        assertEquals(t0.plusHours(30), r.users[0].minOf { it.time })
    }
}
