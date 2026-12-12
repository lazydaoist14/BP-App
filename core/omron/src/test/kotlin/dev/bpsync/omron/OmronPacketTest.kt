package dev.bpsync.omron

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OmronPacketTest {

    @Test fun `start and end match the fixed vectors`() {
        assertEquals("0800000000100018", OmronPacket.START.toHex())
        assertEquals("080f000000000007", OmronPacket.END.toHex())
        assertEquals(0, OmronPacket.xor(OmronPacket.START))
        assertEquals(0, OmronPacket.xor(OmronPacket.END))
    }

    @Test fun `read 16 bytes at 0x0098`() {
        assertEquals("0801000098100081", OmronPacket.read(0x0098, 0x10).toHex())
    }

    @Test fun `write packet is 24 bytes over two chunks and XORs to zero`() {
        val data = ByteArray(16) { it.toByte() }
        val p = OmronPacket.write(0x0080, data)
        assertEquals(24, p.size)
        assertEquals(24, p[0].toInt())
        assertEquals("01c00080", p.copyOfRange(1, 5).toHex())
        assertEquals(0, OmronPacket.xor(p))
        val chunks = OmronPacket.chunks(p)
        assertEquals(listOf(16, 8), chunks.map { it.size })
    }

    @Test fun `parse read reply`() {
        val payload = hex("0102030405060708090a0b0c0d0e0f10")
        val r = OmronPacket.parse(OmronPacket.build(OmronPacket.REPLY_READ, 0x06D8, 16, payload))
        assertEquals(OmronPacket.REPLY_READ, r.type)
        assertEquals(0x06D8, r.address)
        assertArrayEquals(payload, r.payload)
    }

    @Test fun `end reply status is the byte at offset 6`() {
        val r = OmronPacket.parse(OmronPacket.build(OmronPacket.REPLY_END, 0, 1, byteArrayOf(3)))
        assertArrayEquals(byteArrayOf(3), r.payload)
    }

    @Test fun `n larger than L-8 means empty block`() {
        // 8-byte read reply claiming 16 data bytes.
        val r = OmronPacket.parse(OmronPacket.build(OmronPacket.REPLY_READ, 0x0098, 16))
        assertEquals(16, r.payload.size)
        assertTrue(r.payload.all { it == 0xFF.toByte() })
    }

    @Test(expected = OmronException.BadReply::class)
    fun `bad crc is rejected`() {
        val p = OmronPacket.START.copyOf().also { it[7] = 0 }
        OmronPacket.parse(p)
    }

    @Test fun `assembler joins out-of-order chunks by channel`() {
        val p = OmronPacket.build(OmronPacket.REPLY_READ, 0x0098, 16, ByteArray(16) { (it * 7).toByte() })
        val chunks = OmronPacket.chunks(p)
        val a = PacketAssembler()
        assertNull(a.accept(1, chunks[1]))
        val joined = a.accept(0, chunks[0])
        assertArrayEquals(p, joined)
    }

    @Test fun `assembler waits for every needed channel`() {
        val p = OmronPacket.build(OmronPacket.REPLY_READ, 0x0098, 16, ByteArray(16))
        val chunks = OmronPacket.chunks(p)
        val a = PacketAssembler()
        assertNull(a.accept(0, chunks[0]))
        assertArrayEquals(p, a.accept(1, chunks[1]))
    }

    @Test fun `hex round trip`() {
        assertEquals("deadbeaf12341234deadbeaf12341234", hex("deadbeaf12341234deadbeaf12341234").toHex())
    }
}
