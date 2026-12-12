package dev.bpsync.app.sync

import dev.bpsync.omron.FakeOmronDevice
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Builds a simulated monitor full of believable readings, so the whole app (including the real
 * protocol code in core/omron) can be tried without hardware. Each reading is seeded from its
 * calendar date, so syncing again only adds readings for new days, like the real monitor.
 */
object DemoMonitor {
    val KEY = ByteArray(16) { (0x5A xor it).toByte() }
    private val EPOCH = LocalDate.of(2026, 1, 1)

    fun create(now: LocalDateTime = LocalDateTime.now()): FakeOmronDevice {
        val dev = FakeOmronDevice(key = KEY, replyDelayMs = 12)
        for (user in 0..1) {
            var slot = 0
            val days = 45
            for (d in days downTo 0) {
                val date = now.toLocalDate().minusDays(d.toLong())
                val dayIndex = date.toEpochDay() - EPOCH.toEpochDay()
                for (session in 0..1) {
                    val rnd = Random(date.toEpochDay() * 4 + session * 2 + user)
                    if (rnd.nextFloat() < 0.18f) continue
                    if (slot >= 100) break
                    val baseHour = if (session == 0) 7 else 21
                    val t = date.atTime(baseHour + rnd.nextInt(-1, 2), rnd.nextInt(0, 60), rnd.nextInt(0, 60))
                    if (t.isAfter(now)) continue
                    // Slow improvement over the months, a weekly wave and higher mornings.
                    val trend = ((300 - dayIndex).coerceIn(0, 300) / 300.0) * (if (user == 0) 10 else 4)
                    val wave = 3 * sin(dayIndex / 7.0 * 2 * PI)
                    val morningBump = if (session == 0) 6 else 0
                    val baseSys = if (user == 0) 126 else 116
                    val baseDia = if (user == 0) 81 else 73
                    val sys = (baseSys + trend + wave + morningBump + rnd.nextDouble(-7.0, 7.0)).roundToInt()
                    val dia = (baseDia + trend * 0.5 + wave * 0.5 + morningBump * 0.6 + rnd.nextDouble(-5.0, 5.0)).roundToInt()
                    val pulse = ((if (user == 0) 72 else 66) + rnd.nextDouble(-8.0, 8.0)).roundToInt()
                    val rec = FakeOmronDevice.encodeRecord(
                        t, sys, dia, pulse,
                        ihb = rnd.nextFloat() < 0.04f, mov = rnd.nextFloat() < 0.05f,
                    )
                    dev.putRecord(user, slot++, rec)
                }
            }
        }
        return dev
    }
}
