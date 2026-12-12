package dev.bpsync.app.stats

import dev.bpsync.app.data.ReadingEntity
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class Average(val sys: Int, val dia: Int, val pulse: Int, val count: Int) {
    val label: String get() = "$sys/$dia"
}

data class DayPoint(val date: LocalDate, val sys: Double, val dia: Double, val pulse: Double,
                    val minSys: Int, val maxSys: Int, val minDia: Int, val maxDia: Int, val count: Int)

data class WeekRow(val weekStart: LocalDate, val avg: Average, val morning: Average?, val evening: Average?)

data class Summary(
    val count: Int,
    val days: Int,
    val avg: Average?,
    val morning: Average?,
    val evening: Average?,
    val highest: ReadingEntity?,
    val lowest: ReadingEntity?,
    val sdSys: Double,
    val sdDia: Double,
    val pulsePressure: Int?,
    val meanArterial: Int?,
    val irregular: Int,
    val movement: Int,
    /** Count per guideline band, same order as [Guideline.bands]. */
    val bandCounts: List<Int>,
    /** Systolic change per week from a least-squares fit, or null with too little data. */
    val sysSlopePerWeek: Double?,
    val diaSlopePerWeek: Double?,
    /** Mean systolic per hour of day (0..23), null where no readings. */
    val hourly: List<Double?>,
)

object BpStats {

    fun included(rs: List<ReadingEntity>) = rs.filter { !it.excluded }

    fun average(rs: List<ReadingEntity>): Average? {
        val r = included(rs)
        if (r.isEmpty()) return null
        return Average(
            r.map { it.systolic }.average().roundToInt(),
            r.map { it.diastolic }.average().roundToInt(),
            r.map { it.pulse }.average().roundToInt(),
            r.size,
        )
    }

    fun since(rs: List<ReadingEntity>, days: Long, now: LocalDateTime = LocalDateTime.now()): List<ReadingEntity> {
        val cut = now.minusDays(days)
        return rs.filter { it.measuredAt >= cut }
    }

    fun between(rs: List<ReadingEntity>, from: LocalDate, to: LocalDate) =
        rs.filter { val d = it.measuredAt.toLocalDate(); d >= from && d <= to }

    fun isMorning(r: ReadingEntity, start: Int, end: Int) = r.measuredAt.hour in start until end
    fun isEvening(r: ReadingEntity, start: Int, end: Int) = r.measuredAt.hour in start until end

    fun daily(rs: List<ReadingEntity>): List<DayPoint> =
        included(rs).groupBy { it.measuredAt.toLocalDate() }.toSortedMap().map { (d, list) ->
            DayPoint(
                d, list.map { it.systolic }.average(), list.map { it.diastolic }.average(),
                list.map { it.pulse }.average(),
                list.minOf { it.systolic }, list.maxOf { it.systolic },
                list.minOf { it.diastolic }, list.maxOf { it.diastolic }, list.size,
            )
        }

    fun weekly(rs: List<ReadingEntity>, mStart: Int, mEnd: Int, eStart: Int, eEnd: Int): List<WeekRow> =
        included(rs).groupBy { it.measuredAt.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
            .toSortedMap(compareByDescending { it })
            .map { (week, list) ->
                WeekRow(
                    week, average(list)!!,
                    average(list.filter { isMorning(it, mStart, mEnd) }),
                    average(list.filter { isEvening(it, eStart, eEnd) }),
                )
            }

    private fun sd(xs: List<Int>): Double {
        if (xs.size < 2) return 0.0
        val m = xs.average()
        return sqrt(xs.sumOf { (it - m) * (it - m) } / (xs.size - 1))
    }

    /** Least-squares slope in units per week. */
    fun slopePerWeek(rs: List<ReadingEntity>, value: (ReadingEntity) -> Int): Double? {
        val r = included(rs)
        if (r.size < 4) return null
        val t0 = r.minOf { it.measuredAt }
        val xs = r.map { ChronoUnit.MINUTES.between(t0, it.measuredAt) / (60.0 * 24 * 7) }
        if (xs.max() - xs.min() < 3.0 / 7) return null // under three days of data
        val ys = r.map { value(it).toDouble() }
        val mx = xs.average(); val my = ys.average()
        var num = 0.0; var den = 0.0
        for (i in xs.indices) { num += (xs[i] - mx) * (ys[i] - my); den += (xs[i] - mx) * (xs[i] - mx) }
        return if (den == 0.0) null else num / den
    }

    fun summary(
        rs: List<ReadingEntity>,
        guideline: Guideline,
        mStart: Int = 4, mEnd: Int = 12, eStart: Int = 17, eEnd: Int = 24,
    ): Summary {
        val r = included(rs)
        val avg = average(r)
        val bands = IntArray(guideline.bands.size)
        r.forEach { val i = guideline.classify(it.systolic, it.diastolic); if (i >= 0) bands[i]++ }
        val hourly = (0..23).map { h -> r.filter { it.measuredAt.hour == h }.takeIf { it.isNotEmpty() }?.map { it.systolic }?.average() }
        return Summary(
            count = r.size,
            days = r.map { it.measuredAt.toLocalDate() }.distinct().size,
            avg = avg,
            morning = average(r.filter { isMorning(it, mStart, mEnd) }),
            evening = average(r.filter { isEvening(it, eStart, eEnd) }),
            highest = r.maxWithOrNull(compareBy<ReadingEntity> { it.systolic }.thenBy { it.diastolic }),
            lowest = r.minWithOrNull(compareBy<ReadingEntity> { it.systolic }.thenBy { it.diastolic }),
            sdSys = sd(r.map { it.systolic }),
            sdDia = sd(r.map { it.diastolic }),
            pulsePressure = avg?.let { it.sys - it.dia },
            meanArterial = avg?.let { ((it.sys + 2.0 * it.dia) / 3).roundToInt() },
            irregular = r.count { it.irregularHeartbeat },
            movement = r.count { it.bodyMovement },
            bandCounts = bands.toList(),
            sysSlopePerWeek = slopePerWeek(r) { it.systolic },
            diaSlopePerWeek = slopePerWeek(r) { it.diastolic },
            hourly = hourly,
        )
    }
}
