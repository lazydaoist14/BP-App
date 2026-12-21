package dev.bpsync.app.export

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import dev.bpsync.app.data.MedicationChange
import dev.bpsync.app.data.MedicationHistory
import dev.bpsync.app.data.ProfileEntity
import dev.bpsync.app.data.ReadingEntity
import dev.bpsync.app.stats.BpStats
import dev.bpsync.app.stats.Guideline
import dev.bpsync.app.stats.Summary
import java.io.OutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** What the PDF contains, and in which order. */
enum class ReportLayout(val label: String, val summary: Boolean, val readings: Boolean, val readingsFirst: Boolean) {
    SUMMARY_THEN_READINGS("Summary, then readings", true, true, false),
    READINGS_THEN_SUMMARY("Readings, then summary", true, true, true),
    READINGS_ONLY("Readings only", false, true, true),
    SUMMARY_ONLY("Summary only", true, false, false),
}

data class ReportOptions(
    val from: LocalDate,
    val to: LocalDate,
    val layout: ReportLayout = ReportLayout.SUMMARY_THEN_READINGS,
    val includeWeekly: Boolean = true,
    val includeExcluded: Boolean = false,
    /** IHB and movement counts on the summary; the Flags column (IHB, MOV, monitor symbols, manual) in the table. */
    val includeFlags: Boolean = true,
    val morningStart: Int = 4, val morningEnd: Int = 12,
    val eveningStart: Int = 17, val eveningEnd: Int = 24,
    val guideline: Guideline = Guideline.ACC_AHA_2017,
)

/**
 * Doctor-ready statistics report drawn with [PdfDocument] on A4 pages (595 × 842 pt).
 * Page 1: summary, trend chart, distribution, time-of-day. Then weekly averages and every reading.
 */
/** Tags the reading sheet adds for symbols seen on the monitor's screen, e.g. "monitor showed AFib". */
private const val MONITOR_SYMBOL_PREFIX = "monitor showed "

class PdfReport(
    private val profile: ProfileEntity,
    all: List<ReadingEntity>,
    private val o: ReportOptions,
    private val medication: MedicationHistory = MedicationHistory(emptyList()),
) {
    private val readings = BpStats.between(all, o.from, o.to).let { if (o.includeExcluded) it else it.filter { r -> !r.excluded } }
    private val s: Summary = BpStats.summary(readings, o.guideline, o.morningStart, o.morningEnd, o.eveningStart, o.eveningEnd)

    private val W = 595f
    private val H = 842f
    private val M = 40f

    private val ink = 0xFF171717.toInt()
    private val mute = 0xFF6C6C6C.toInt()
    private val line = 0xFFE6E6E6.toInt()
    private val card = 0xFFF6F6F6.toInt()
    private val sysC = 0xFFEF4E5A.toInt()
    private val diaC = 0xFF13A3B3.toInt()
    private val pulseC = 0xFF8E7CF0.toInt()
    private val accent = profile.color

    private val dateFmt = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    private val shortDate = DateTimeFormatter.ofPattern("d MMM")
    private val rowDate = DateTimeFormatter.ofPattern("EEE d MMM yyyy")
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    private fun paint(color: Int = ink, size: Float = 10f, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; textSize = size; textAlign = align
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f }

    private sealed interface PageSpec {
        data object Overview : PageSpec
        data class Weekly(val rows: List<dev.bpsync.app.stats.WeekRow>, val first: Boolean) : PageSpec
        /** [withHeader]: the report's first page, so it carries the patient and period header. */
        data class Table(val rows: List<TableRow>, val first: Boolean, val withHeader: Boolean) : PageSpec
    }

    /** A line of the readings table: a reading, or a note that the medication changed there. */
    private sealed interface TableRow {
        data class Reading(val r: ReadingEntity) : TableRow
        data class MedChange(val change: MedicationChange, val was: MedicationChange?) : TableRow
    }

    /** Newest first, with a medication line where each change in the period starts. */
    private val tableRows: List<TableRow> by lazy {
        val pending = medication.changesIn(o.from, o.to).sortedByDescending { it.first.startedOn }.toMutableList()
        buildList {
            readings.sortedByDescending { it.measuredAt }.forEach { r ->
                // Readings before a change's first day go below its line.
                while (pending.isNotEmpty() && r.measuredAt.toLocalDate().isBefore(pending.first().first.startedOn)) {
                    val (ch, was) = pending.removeAt(0); add(TableRow.MedChange(ch, was))
                }
                add(TableRow.Reading(r))
            }
            pending.forEach { (ch, was) -> add(TableRow.MedChange(ch, was)) }
        }
    }

    /** What the person was taking at the end of the period; shown under their name. */
    private val currentMeds: MedicationChange? = medication.on(o.to)

    /** Header lines under the name: current medication, and the previous one if it changed in the period. */
    private val medLines: List<Pair<String, String>> by lazy {
        val cur = currentMeds ?: return@lazy emptyList()
        buildList {
            add("Medication" to "${cur.summary} · since ${cur.startedOn.format(MedicationHistory.DAY)}")
            val was = medication.before(cur)
            // Only when the period includes days the previous medication was taken.
            if (was != null && cur.startedOn.isAfter(o.from)) {
                add("Before" to "${was.summary} · ${was.startedOn.format(MedicationHistory.DAY)} – ${cur.startedOn.minusDays(1).format(MedicationHistory.DAY)}")
            }
        }
    }

    private val rowH = 15f
    private val tableCapacity = ((H - 2 * M - 60f) / rowH).toInt()

    /** Height the patient/period header takes on a readings page. */
    private val headerHeight by lazy { 6 * rowH + medLines.size * 13f }

    private val usualArm = profile.usualArm

    /** The Arm column only appears when some reading in the report has an arm. */
    private val showArm by lazy { readings.any { it.arm(usualArm) != null } }

    /** Readings-table columns: name to width (the last one takes the rest of the line). */
    private val columns by lazy {
        buildList {
            add("Date" to 100f); add("Time" to 40f); add("SYS/DIA" to 62f); add("Pulse" to 38f)
            if (showArm) add("Arm" to 46f)
            if (o.includeFlags) add("Flags" to 66f)
            add("Notes" to 0f)
        }
    }

    /** Labels of the summary tiles, set when the overview page is drawn. */
    internal var summaryTiles: List<String> = emptyList()
        private set

    /** Start dates of the medication lines in the readings table, top to bottom. */
    internal val medicationLines: List<LocalDate> get() = tableRows.filterIsInstance<TableRow.MedChange>().map { it.change.startedOn }

    /** The medication text under the patient's name. */
    internal val medicationHeader: List<String> get() = medLines.map { it.second }

    /** The readings-table headers, in order. */
    internal val columnNames: List<String> get() = columns.map { it.first }

    private val plan: List<PageSpec> by lazy {
        val weekly = BpStats.weekly(readings, o.morningStart, o.morningEnd, o.eveningStart, o.eveningEnd)
        val summary = buildList {
            add(PageSpec.Overview)
            if (o.includeWeekly && weekly.isNotEmpty()) weekly.chunked(34).forEachIndexed { i, c -> add(PageSpec.Weekly(c, i == 0)) }
        }
        val tableFirst = o.layout.readingsFirst || !o.layout.summary
        val table = buildList<PageSpec> {
            if (!o.layout.readings || readings.isEmpty()) return@buildList
            var rest = tableRows
            var first = true
            while (rest.isNotEmpty()) {
                val header = first && tableFirst
                var room = tableCapacity * rowH - if (header) headerHeight else 0f
                var n = 0
                while (n < rest.size && (n == 0 || rowH <= room)) { room -= rowH; n++ }
                add(PageSpec.Table(rest.take(n), first, header))
                rest = rest.drop(n)
                first = false
            }
        }
        when {
            !o.layout.summary -> table.ifEmpty { listOf(PageSpec.Overview) }
            !o.layout.readings -> summary
            o.layout.readingsFirst -> table + summary
            else -> summary + table
        }
    }

    val pageCount: Int get() = plan.size
    val pageWidth: Int get() = W.toInt()
    val pageHeight: Int get() = H.toInt()

    fun write(out: OutputStream) {
        val doc = PdfDocument()
        for (i in plan.indices) {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(W.toInt(), H.toInt(), i + 1).create())
            drawPage(page.canvas, i)
            doc.finishPage(page)
        }
        doc.writeTo(out)
        doc.close()
    }

    /** Draws page [index] (0-based) onto any canvas of [pageWidth] × [pageHeight] points. */
    fun drawPage(c: Canvas, index: Int) {
        when (val spec = plan[index]) {
            PageSpec.Overview -> {
                var y = header(c)
                y = summaryGrid(c, y + 14f)
                y = trendChart(c, y + 18f, 200f)
                y = distribution(c, y + 18f)
                timeOfDay(c, y + 18f)
            }
            is PageSpec.Weekly -> weeklyPage(c, spec.rows, spec.first)
            is PageSpec.Table -> tablePage(c, spec.rows, spec.first, spec.withHeader)
        }
        footer(c, index + 1, plan.size)
    }

    private fun weeklyPage(c: Canvas, chunk: List<dev.bpsync.app.stats.WeekRow>, first: Boolean) {
        var y = M + 10f
        c.drawText(if (first) "Weekly averages" else "Weekly averages (continued)", M, y, paint(size = 15f, bold = true))
        y += 22f
        val cols = floatArrayOf(M, M + 120f, M + 175f, M + 255f, M + 315f, M + 405f)
        listOf("Week starting", "Readings", "Average", "Pulse", "Morning", "Evening").forEachIndexed { k, h ->
            c.drawText(h, cols[k], y, paint(mute, 9f, bold = true))
        }
        y += 6f
        c.drawLine(M, y, W - M, y, stroke.apply { color = line; strokeWidth = 0.6f; pathEffect = null })
        y += 14f
        chunk.forEach { w ->
            c.drawText(w.weekStart.format(dateFmt), cols[0], y, paint(size = 9.5f))
            c.drawText("${w.avg.count}", cols[1], y, paint(size = 9.5f))
            c.drawText("${w.avg.sys}/${w.avg.dia}", cols[2], y, paint(size = 9.5f, bold = true))
            c.drawText("${w.avg.pulse}", cols[3], y, paint(size = 9.5f))
            c.drawText(w.morning?.let { "${it.sys}/${it.dia} (${it.count})" } ?: "–", cols[4], y, paint(size = 9.5f))
            c.drawText(w.evening?.let { "${it.sys}/${it.dia} (${it.count})" } ?: "–", cols[5], y, paint(size = 9.5f))
            y += 18f
        }
    }

    /** A tinted line: "Medication from 21 Dec 2026: B 10 mg, C 25 mg · was A 5 mg". */
    private fun medChangeRow(c: Canvas, row: TableRow.MedChange, y: Float) {
        fill.color = (accent and 0x00FFFFFF) or 0x1A000000
        c.drawRoundRect(RectF(M - 4f, y - 10.5f, W - M + 4f, y + 3.5f), 4f, 4f, fill)
        val head = "Medication from ${row.change.startedOn.format(MedicationHistory.DAY)}: "
        val hp = paint(ink, 8.5f, bold = true)
        c.drawText(head, M, y, hp)
        val rest = row.change.summary + (row.was?.let { " · was ${it.summary}" } ?: "")
        val rx = M + hp.measureText(head)
        c.drawText(ellipsize(rest, W - M - rx, paint(ink, 8.5f)), rx, y, paint(ink, 8.5f))
    }

    private fun tablePage(c: Canvas, chunk: List<TableRow>, first: Boolean, withHeader: Boolean) {
        var y = if (withHeader) header(c) + 28f else M + 10f
        val title = when {
            !first -> "All readings (continued)"
            withHeader -> "All readings · ${readings.size}"
            else -> "All readings"
        }
        c.drawText(title, M, y, paint(size = 15f, bold = true))
        y += 22f
        val x = HashMap<String, Float>()
        columns.fold(M) { at, (name, w) -> x[name] = at; at + w }
        columns.forEach { (h, _) ->
            c.drawText(h, x.getValue(h), y, paint(mute, 9f, bold = true))
        }
        y += 6f
        c.drawLine(M, y, W - M, y, stroke.apply { color = line; strokeWidth = 0.6f; pathEffect = null })
        y += 12f
        var lastDate: LocalDate? = null
        chunk.forEach { row ->
            if (row is TableRow.MedChange) {
                medChangeRow(c, row, y)
                lastDate = null  // the next reading shows its date again
                y += rowH
                return@forEach
            }
            val r = (row as TableRow.Reading).r
            val d = r.measuredAt.toLocalDate()
            if (d != lastDate) {
                if (lastDate != null) c.drawLine(M, y - 10.5f, W - M, y - 10.5f, stroke.apply { color = line; strokeWidth = 0.4f })
                c.drawText(d.format(rowDate), x.getValue("Date"), y, paint(size = 9f))
                lastDate = d
            }
            c.drawText(r.measuredAt.format(timeFmt), x.getValue("Time"), y, paint(mute, 9f))
            val bp = x.getValue("SYS/DIA")
            val band = o.guideline.classify(r.systolic, r.diastolic)
            if (band >= 0) {
                fill.color = o.guideline.bands[band].color
                c.drawCircle(bp - 6f, y - 3f, 2.6f, fill)
            }
            c.drawText("${r.systolic}/${r.diastolic}", bp, y, paint(size = 9.5f, bold = true))
            c.drawText("${r.pulse}", x.getValue("Pulse"), y, paint(size = 9.5f))
            x["Arm"]?.let { ax -> r.arm(usualArm)?.let { armPill(c, it, ax, y - 7.5f) } }
            val symbols = r.tagList.filter { it.startsWith(MONITOR_SYMBOL_PREFIX) }
            x["Flags"]?.let { fx ->
                val flags = buildList {
                    if (r.irregularHeartbeat) add("IHB")
                    if (r.bodyMovement) add("MOV")
                    symbols.forEach { add(it.removePrefix(MONITOR_SYMBOL_PREFIX)) }
                    if (r.excluded) add("excl.")
                    if (r.source == "manual") add("manual")
                }.joinToString(" ")
                c.drawText(ellipsize(flags, columns.first { it.first == "Flags" }.second - 4f, paint(mute, 8.5f)), fx, y, paint(mute, 8.5f))
            }
            // Arm and monitor symbols have their own columns (or are hidden with the flags), so notes skip them.
            val tags = r.tagList.filter { it != ReadingEntity.ARM_LEFT && it != ReadingEntity.ARM_RIGHT && it !in symbols }
            val note = (listOfNotNull(r.note) + tags).joinToString(" · ")
            val nx = x.getValue("Notes")
            c.drawText(ellipsize(note, W - M - nx, paint(mute, 8.5f)), nx, y, paint(mute, 8.5f))
            y += rowH  // one line per reading, so the table reads at a glance
        }
    }

    /** "Left arm"/"Right arm" pill whose top is at [top], left edge at [x]; colours match the app. */
    private fun armPill(c: Canvas, arm: String, x: Float, top: Float) {
        val color = dev.bpsync.app.ui.components.ArmColors.of(arm)
        val label = if (arm == "left") "Left" else "Right"
        val p = paint(color, 6.8f, bold = true)
        val w = p.measureText(label) + 9f
        fill.color = (color and 0x00FFFFFF) or 0x22000000
        c.drawRoundRect(RectF(x - 1f, top, x - 1f + w, top + 9.5f), 4.75f, 4.75f, fill)
        c.drawText(label, x + 3.5f, top + 7f, p)
    }

    private fun ellipsize(text: String, width: Float, p: Paint): String {
        if (p.measureText(text) <= width) return text
        var t = text
        while (t.isNotEmpty() && p.measureText("$t…") > width) t = t.dropLast(1)
        return "$t…"
    }

    private fun header(c: Canvas): Float {
        fill.color = accent
        c.drawRoundRect(RectF(M, M, M + 6f, M + 62f), 3f, 3f, fill)
        c.drawText(if (o.layout.summary) "Blood pressure report" else "Blood pressure readings", M + 16f, M + 16f, paint(size = 20f, bold = true))
        // Patient block (left) and period block (right).
        c.drawText("PATIENT", M + 16f, M + 36f, paint(mute, 7.5f, bold = true).apply { letterSpacing = 0.08f })
        val name = paint(size = 14f, bold = true)
        c.drawText(profile.name, M + 16f, M + 54f, name)
        profile.birthYear?.let { y ->
            val age = LocalDate.now().year - y
            c.drawText("born $y · $age years", M + 16f + name.measureText(profile.name) + 8f, M + 54f, paint(mute, 10f))
        }
        val right = W - M
        val days = java.time.temporal.ChronoUnit.DAYS.between(o.from, o.to) + 1
        c.drawText("PERIOD", right, M + 36f, paint(mute, 7.5f, bold = true, align = Paint.Align.RIGHT).apply { letterSpacing = 0.08f })
        c.drawText("${o.from.format(dateFmt)} – ${o.to.format(dateFmt)}", right, M + 54f, paint(size = 11f, bold = true, align = Paint.Align.RIGHT))
        c.drawText("$days days · generated ${LocalDate.now().format(dateFmt)}", right, M + 66f, paint(mute, 8.5f, align = Paint.Align.RIGHT))
        // Medication, logged in the app, under the name.
        var y = M + 72f
        medLines.forEach { (label, text) ->
            y += 13f
            val lp = paint(mute, 7.5f, bold = true).apply { letterSpacing = 0.08f }
            c.drawText(label.uppercase(), M + 16f, y, lp)
            val tx = M + 16f + 62f
            c.drawText(ellipsize(text, W - M - tx, paint(size = 9f)), tx, y, paint(size = 9f, bold = label == "Medication"))
        }
        return y
    }

    private fun tile(c: Canvas, x: Float, y: Float, w: Float, h: Float, label: String, value: String, sub: String, color: Int = ink) {
        fill.color = card
        c.drawRoundRect(RectF(x, y, x + w, y + h), 10f, 10f, fill)
        c.drawText(label.uppercase(), x + 10f, y + 16f, paint(mute, 7.5f, bold = true).apply { letterSpacing = 0.08f })
        c.drawText(value, x + 10f, y + 38f, paint(color, 18f, bold = true))
        c.drawText(sub, x + 10f, y + h - 9f, paint(mute, 8f))
    }

    private fun summaryGrid(c: Canvas, top: Float): Float {
        val gap = 8f
        val cols = 4
        val w = (W - 2 * M - gap * (cols - 1)) / cols
        val h = 58f
        val avg = s.avg
        val trend = s.sysSlopePerWeek?.let { v ->
            val arrow = if (abs(v) < 0.5) "→" else if (v < 0) "↓" else "↑"
            "%s %.1f mmHg / week".format(arrow, abs(v))
        } ?: "not enough data"
        val items = listOf(
            Triple("Average", avg?.label ?: "–", "${s.count} readings · ${s.days} days"),
            Triple("Pulse", avg?.pulse?.let { "$it bpm" } ?: "–", "average"),
            Triple("Morning", s.morning?.label ?: "–", s.morning?.let { "${it.count} readings · %02d–%02d h".format(o.morningStart, o.morningEnd) } ?: "no readings"),
            Triple("Evening", s.evening?.label ?: "–", s.evening?.let { "${it.count} readings · %02d–%02d h".format(o.eveningStart, o.eveningEnd) } ?: "no readings"),
            Triple("Highest", s.highest?.let { "${it.systolic}/${it.diastolic}" } ?: "–", s.highest?.measuredAt?.format(shortDate) ?: ""),
            Triple("Lowest", s.lowest?.let { "${it.systolic}/${it.diastolic}" } ?: "–", s.lowest?.measuredAt?.format(shortDate) ?: ""),
            Triple("Variability (SD)", if (s.count > 1) "%.1f/%.1f".format(s.sdSys, s.sdDia) else "–", "systolic / diastolic"),
            Triple("Systolic trend", s.sysSlopePerWeek?.let { "%+.1f".format(it) } ?: "–", trend),
            Triple("Pulse pressure", s.pulsePressure?.let { "$it" } ?: "–", "mmHg, SYS − DIA"),
            Triple("Mean arterial", s.meanArterial?.let { "$it" } ?: "–", "mmHg, (SYS + 2·DIA) / 3"),
        ) + if (o.includeFlags) listOf(
            Triple("Irregular heartbeat", "${s.irregular}", "flagged by the monitor"),
            Triple("Body movement", "${s.movement}", "flagged by the monitor"),
        ) else emptyList()
        summaryTiles = items.map { it.first }
        // A short last row (flags off) stretches its tiles across the full width.
        items.forEachIndexed { i, (l, v, sub) ->
            val row = i / cols
            val inRow = min(cols, items.size - row * cols)
            val tw = (W - 2 * M - gap * (inRow - 1)) / inRow
            val x = M + (i % cols) * (tw + gap)
            val y = top + row * (h + gap)
            tile(c, x, y, tw, h, l, v, sub, if (i == 0) accent else ink)
        }
        val rows = (items.size + cols - 1) / cols
        return top + rows * h + (rows - 1) * gap
    }

    private fun trendChart(c: Canvas, top: Float, height: Float): Float {
        c.drawText("Daily averages", M, top, paint(size = 12f, bold = true))
        legend(c, W - M, top, listOf("Systolic" to sysC, "Diastolic" to diaC, "Pulse" to pulseC))
        val days = BpStats.daily(readings)
        val box = RectF(M + 26f, top + 12f, W - M, top + 12f + height)
        if (days.size < 2) {
            c.drawText("The chart needs readings on at least two days.", box.centerX(), box.centerY(), paint(mute, 10f, align = Paint.Align.CENTER))
            return box.bottom + 14f
        }
        val vals = days.flatMap { listOf(it.maxSys.toDouble(), it.minDia.toDouble(), it.pulse) } +
            listOfNotNull(o.guideline.chartLines?.first?.toDouble(), o.guideline.chartLines?.second?.toDouble())
        val lo = floor((vals.min() - 5) / 20) * 20
        val hi = ceil((vals.max() + 5) / 20) * 20
        val x0 = days.first().date.toEpochDay().toFloat()
        val span = max(1f, days.last().date.toEpochDay() - x0)
        fun x(d: LocalDate) = box.left + (d.toEpochDay() - x0) / span * box.width()
        fun y(v: Double) = (box.bottom - (v - lo) / (hi - lo) * box.height()).toFloat()

        var v = lo
        while (v <= hi) {
            c.drawLine(box.left, y(v), box.right, y(v), stroke.apply { color = line; strokeWidth = 0.6f; pathEffect = null })
            c.drawText("${v.roundToInt()}", box.left - 5f, y(v) + 3f, paint(mute, 7.5f, align = Paint.Align.RIGHT))
            v += 20
        }
        o.guideline.chartLines?.let { (ls, ld) ->
            val dash = DashPathEffect(floatArrayOf(4f, 3f), 0f)
            c.drawLine(box.left, y(ls.toDouble()), box.right, y(ls.toDouble()), stroke.apply { color = sysC; alpha = 110; strokeWidth = 0.8f; pathEffect = dash })
            c.drawLine(box.left, y(ld.toDouble()), box.right, y(ld.toDouble()), stroke.apply { color = diaC; alpha = 110; strokeWidth = 0.8f; pathEffect = dash })
            stroke.pathEffect = null; stroke.alpha = 255
        }
        // Min–max whiskers
        days.forEach { d ->
            val px = x(d.date)
            c.drawLine(px, y(d.minSys.toDouble()), px, y(d.maxSys.toDouble()), stroke.apply { color = sysC; alpha = 70; strokeWidth = 2.4f })
            c.drawLine(px, y(d.minDia.toDouble()), px, y(d.maxDia.toDouble()), stroke.apply { color = diaC; alpha = 70; strokeWidth = 2.4f })
        }
        stroke.alpha = 255
        fun series(color: Int, width: Float, value: (dev.bpsync.app.stats.DayPoint) -> Double) {
            val path = Path()
            days.forEachIndexed { i, d -> if (i == 0) path.moveTo(x(d.date), y(value(d))) else path.lineTo(x(d.date), y(value(d))) }
            c.drawPath(path, stroke.apply { this.color = color; strokeWidth = width; strokeJoin = Paint.Join.ROUND })
            if (days.size <= 60) days.forEach { d -> fill.color = color; c.drawCircle(x(d.date), y(value(d)), width + 0.6f, fill) }
        }
        series(pulseC, 0.9f) { it.pulse }
        series(diaC, 1.6f) { it.dia }
        series(sysC, 1.6f) { it.sys }
        c.drawText(days.first().date.format(shortDate), box.left, box.bottom + 11f, paint(mute, 7.5f))
        c.drawText(days.last().date.format(shortDate), box.right, box.bottom + 11f, paint(mute, 7.5f, align = Paint.Align.RIGHT))
        o.guideline.chartLines?.let { (ls, ld) ->
            c.drawText("dashed: $ls/$ld (${o.guideline.label} reference)", box.centerX(), box.bottom + 11f, paint(mute, 7.5f, align = Paint.Align.CENTER))
        }
        return box.bottom + 16f
    }

    private fun legend(c: Canvas, right: Float, y: Float, items: List<Pair<String, Int>>) {
        var x = right
        items.reversed().forEach { (label, color) ->
            val p = paint(mute, 8.5f)
            x -= p.measureText(label)
            c.drawText(label, x, y, p)
            fill.color = color
            c.drawCircle(x - 7f, y - 3f, 3f, fill)
            x -= 18f
        }
    }

    private fun distribution(c: Canvas, top: Float): Float {
        val bands = o.guideline.bands
        if (bands.isEmpty() || s.count == 0) return top - 18f
        c.drawText("Readings by ${o.guideline.label} reference band", M, top, paint(size = 12f, bold = true))
        val bar = RectF(M, top + 10f, W - M, top + 26f)
        var x = bar.left
        val total = s.bandCounts.sum().coerceAtLeast(1)
        c.save()
        val clip = Path().apply { addRoundRect(bar, 8f, 8f, Path.Direction.CW) }
        c.clipPath(clip)
        bands.forEachIndexed { i, b ->
            val w = bar.width() * s.bandCounts[i] / total
            fill.color = b.color
            c.drawRect(x, bar.top, x + w, bar.bottom, fill)
            x += w
        }
        c.restore()
        var lx = M
        var ly = bar.bottom + 16f
        bands.forEachIndexed { i, b ->
            val pct = (100.0 * s.bandCounts[i] / total).roundToInt()
            val label = "${b.name} $pct% (${s.bandCounts[i]})"
            val p = paint(ink, 8.5f)
            val w = p.measureText(label) + 22f
            if (lx + w > W - M) { lx = M; ly += 14f }
            fill.color = b.color
            c.drawCircle(lx + 4f, ly - 3f, 3.5f, fill)
            c.drawText(label, lx + 11f, ly, p)
            lx += w
        }
        return ly + 4f
    }

    private fun timeOfDay(c: Canvas, top: Float) {
        if (s.count == 0 || top > H - M - 120f) return
        c.drawText("Average systolic by hour of day", M, top, paint(size = 12f, bold = true))
        val box = RectF(M, top + 12f, W - M, top + 72f)
        val present = s.hourly.filterNotNull()
        val lo = (present.minOrNull() ?: 100.0) - 10
        val hi = (present.maxOrNull() ?: 140.0) + 5
        val bw = box.width() / 24f
        s.hourly.forEachIndexed { h, v ->
            val bx = box.left + h * bw
            if (v != null) {
                val bh = ((v - lo) / (hi - lo) * box.height()).toFloat().coerceIn(2f, box.height())
                fill.color = sysC
                fill.alpha = 60 + (195 * (v - lo) / (hi - lo)).toInt().coerceIn(0, 195)
                c.drawRoundRect(RectF(bx + 2f, box.bottom - bh, bx + bw - 2f, box.bottom), 3f, 3f, fill)
                fill.alpha = 255
                if (h % 3 == 0 || present.size < 8) c.drawText("${v.roundToInt()}", bx + bw / 2, box.bottom - bh - 3f, paint(mute, 6.5f, align = Paint.Align.CENTER))
            }
            if (h % 3 == 0) c.drawText("%02d".format(h), bx + bw / 2, box.bottom + 10f, paint(mute, 7f, align = Paint.Align.CENTER))
        }
    }

    private fun footer(c: Canvas, page: Int, total: Int) {
        val y = H - 24f
        c.drawLine(M, y - 12f, W - M, y - 12f, stroke.apply { color = line; strokeWidth = 0.6f; pathEffect = null })
        c.drawText(
            "Values recorded by the user's home monitor. Reference bands are shown for comparison only and are not a diagnosis. Not medical advice.",
            M, y, paint(mute, 7f),
        )
        c.drawText("${profile.name}  ·  page $page of $total", W - M, y + 10f, paint(mute, 7f, align = Paint.Align.RIGHT))
        if (o.guideline != Guideline.NONE) {
            c.drawText(ellipsize("Reference: ${o.guideline.citation}", W - 2 * M - 120f, paint(mute, 6.5f)), M, y + 10f, paint(mute, 6.5f))
        }
    }

    companion object {
        fun suggestedName(profile: ProfileEntity, o: ReportOptions) =
            "bp-report-${profile.name.lowercase().replace(Regex("[^a-z0-9]+"), "-")}-${o.from}-to-${o.to}.pdf"

        @Suppress("unused") private fun clamp(v: Float, a: Float, b: Float) = min(max(v, a), b)
    }
}
