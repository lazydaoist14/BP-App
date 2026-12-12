package dev.bpsync.omron

/**
 * Packet framing for the Omron proprietary service (PROTOCOL.md §3).
 *
 * ```
 * L | type(2) | addr(2, big-endian) | n | data[n] | 0x00 | crc
 * ```
 * `crc` is chosen so that the XOR over the whole packet is zero.
 */
object OmronPacket {
    const val TYPE_START = 0x0000
    const val TYPE_READ = 0x0100
    const val TYPE_WRITE = 0x01C0
    const val TYPE_END = 0x0F00

    const val REPLY_START = 0x8000
    const val REPLY_READ = 0x8100
    const val REPLY_WRITE = 0x81C0
    const val REPLY_END = 0x8F00

    /** Largest logical packet: 4 channels × 16 bytes. */
    const val MAX_PACKET = 64
    const val CHUNK = 16

    val START: ByteArray = hex("0800000000100018")
    val END: ByteArray = hex("080f000000000007")

    /** XOR of every byte. A valid packet XORs to 0. */
    fun xor(bytes: ByteArray, from: Int = 0, to: Int = bytes.size): Int {
        var x = 0
        for (i in from until to) x = x xor (bytes[i].toInt() and 0xFF)
        return x
    }

    fun isValid(packet: ByteArray): Boolean =
        packet.size >= 8 && (packet[0].toInt() and 0xFF) == packet.size && xor(packet) == 0

    /** Builds `type addr n data 00 crc` with the length byte in front. */
    fun build(type: Int, address: Int, count: Int, data: ByteArray = ByteArray(0)): ByteArray {
        require(address in 0..0xFFFF) { "address out of range" }
        require(count in 0..0xFF) { "count out of range" }
        val len = data.size + 8
        require(len <= MAX_PACKET) { "packet too long: $len" }
        val out = ByteArray(len)
        out[0] = len.toByte()
        out[1] = (type shr 8).toByte()
        out[2] = type.toByte()
        out[3] = (address shr 8).toByte()
        out[4] = address.toByte()
        out[5] = count.toByte()
        data.copyInto(out, 6)
        out[len - 2] = 0
        out[len - 1] = xor(out, 0, len - 1).toByte()
        return out
    }

    fun read(address: Int, count: Int): ByteArray {
        require(count in 1..16) { "read block must be 1..16 bytes" }
        return build(TYPE_READ, address, count)
    }

    fun write(address: Int, data: ByteArray): ByteArray {
        require(data.size in 1..16) { "write block must be 1..16 bytes" }
        return build(TYPE_WRITE, address, data.size, data)
    }

    /** Splits a packet into the 16-byte chunks sent on TX ch0..ch3. */
    fun chunks(packet: ByteArray): List<ByteArray> =
        (packet.indices step CHUNK).map { packet.copyOfRange(it, minOf(it + CHUNK, packet.size)) }

    /**
     * Decodes a complete, CRC-checked packet.
     * Applies the "n larger than L-8" quirk (the monitor did not send data → treat as 0xFF).
     */
    fun parse(packet: ByteArray): Reply {
        if (!isValid(packet)) throw OmronException.BadReply("CRC or length mismatch: ${packet.toHex()}")
        val type = ((packet[1].toInt() and 0xFF) shl 8) or (packet[2].toInt() and 0xFF)
        val addr = ((packet[3].toInt() and 0xFF) shl 8) or (packet[4].toInt() and 0xFF)
        val n = packet[5].toInt() and 0xFF
        val payload = when {
            n > packet.size - 8 -> ByteArray(n) { 0xFF.toByte() }
            type == REPLY_END -> packet.copyOfRange(6, 7)
            else -> packet.copyOfRange(6, 6 + n)
        }
        return Reply(type, addr, payload)
    }

    class Reply(val type: Int, val address: Int, val payload: ByteArray) {
        override fun toString() = "Reply(type=%04x, addr=%04x, data=%s)".format(type, address, payload.toHex())
    }
}

/**
 * Reassembles RX notifications into packets (PROTOCOL.md §2).
 * Chunks may arrive out of order across channels, so buffer by channel index.
 */
class PacketAssembler {
    private val buffers = arrayOfNulls<ByteArray>(4)

    fun reset() = buffers.fill(null)

    /** Returns a complete packet (not yet CRC-checked) once all needed channels arrived, else null. */
    fun accept(channel: Int, chunk: ByteArray): ByteArray? {
        require(channel in 0..3) { "bad channel $channel" }
        buffers[channel] = chunk.copyOf()
        val first = buffers[0] ?: return null
        if (first.isEmpty()) { reset(); return null }
        val size = first[0].toInt() and 0xFF
        if (size == 0 || size > OmronPacket.MAX_PACKET) { reset(); return null }
        val need = (size + 15) / 16
        for (i in 0 until need) if (buffers[i] == null) return null
        val joined = ByteArray(need * 16)
        var at = 0
        for (i in 0 until need) {
            val b = buffers[i]!!
            b.copyInto(joined, at, 0, minOf(b.size, 16))
            at += 16
        }
        reset()
        return joined.copyOf(size)
    }
}

fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }

fun hex(s: String): ByteArray {
    val clean = s.filterNot { it.isWhitespace() }
    require(clean.length % 2 == 0) { "odd hex length" }
    return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
