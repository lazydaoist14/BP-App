package dev.bpsync.app.export

import dev.bpsync.app.data.ProfileEntity
import dev.bpsync.app.data.ReadingEntity
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * CSV compatible with the web app: `user,datetime,dia,sys,bpm,mov,ihb`, followed by optional
 * columns the web app ignores: `profile,note,tags,excluded,source,arm,raw,medication`. `arm` is the reading's
 * arm tag or the person's usual arm; `raw` is the monitor's 16-byte record in hex; `medication` is
 * what the person was logged as taking that day.
 */
object CsvCodec {
    private val FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    const val HEADER = "user,datetime,dia,sys,bpm,mov,ihb,profile,note,tags,excluded,source,arm,raw,medication"

    fun export(readings: List<ReadingEntity>, profiles: List<ProfileEntity>, medication: List<dev.bpsync.app.data.MedicationChange> = emptyList()): String {
        val byId = profiles.associateBy { it.id }
        val meds = medication.groupBy { it.profileId }.mapValues { dev.bpsync.app.data.MedicationHistory(it.value) }
        val sb = StringBuilder(HEADER).append('\n')
        readings.sortedBy { it.measuredAt }.forEach { r ->
            sb.append(listOf(
                r.userSlot.toString(), r.measuredAt.format(FMT), r.diastolic.toString(), r.systolic.toString(),
                r.pulse.toString(), if (r.bodyMovement) "1" else "0", if (r.irregularHeartbeat) "1" else "0",
                byId[r.profileId]?.name ?: "", r.note ?: "", r.tags ?: "", if (r.excluded) "1" else "0", r.source,
                r.arm(byId[r.profileId]?.usualArm) ?: "", r.raw?.toHex() ?: "",
                meds[r.profileId]?.on(r.measuredAt.toLocalDate())?.summary ?: "",
            ).joinToString(",") { escape(it) }).append('\n')
        }
        return sb.toString()
    }

    private fun ByteArray.toHex() = joinToString("") { "%02x".format(it) }

    private fun hexOrNull(s: String): ByteArray? =
        if (Regex("^[0-9a-fA-F]{32}$").matches(s)) s.chunked(2).map { it.toInt(16).toByte() }.toByteArray() else null

    private fun escape(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** RFC 4180-ish line splitter (quoted fields may contain commas and doubled quotes). */
    fun splitLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quoted && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> { cur.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { out += cur.toString(); cur.clear() }
                else -> cur.append(c)
            }
            i++
        }
        out += cur.toString()
        return out
    }

    data class ImportResult(val rows: List<ReadingEntity>, val skipped: Int)

    /**
     * Parses the CSV. Rows map to a profile by `profile` name if present, else by the `user` slot,
     * else to [fallbackProfileId].
     */
    fun import(text: String, profiles: List<ProfileEntity>, fallbackProfileId: Long): ImportResult {
        val lines = text.lineSequence().map { it.trimEnd('\r') }.filter { it.isNotBlank() }.toList()
        if (lines.isEmpty()) return ImportResult(emptyList(), 0)
        val head = splitLine(lines.first()).map { it.trim().lowercase() }
        fun idx(k: String) = head.indexOf(k)
        val iUser = idx("user"); val iTime = idx("datetime"); val iDia = idx("dia"); val iSys = idx("sys")
        val iBpm = idx("bpm"); val iMov = idx("mov"); val iIhb = idx("ihb"); val iProfile = idx("profile")
        val iNote = idx("note"); val iTags = idx("tags"); val iExcl = idx("excluded"); val iSource = idx("source"); val iRaw = idx("raw")
        require(iTime >= 0 && iSys >= 0 && iDia >= 0) { "Not a BP Sync CSV: needs datetime, sys and dia columns" }
        val now = Instant.now()
        val zone = ZoneId.systemDefault().id
        var skipped = 0
        val rows = lines.drop(1).mapNotNull { line ->
            val c = splitLine(line)
            fun col(i: Int) = if (i >= 0 && i < c.size) c[i].trim() else ""
            val time = runCatching { LocalDateTime.parse(col(iTime), FMT) }.getOrNull()
            val sys = col(iSys).toIntOrNull(); val dia = col(iDia).toIntOrNull()
            if (time == null || sys == null || dia == null || sys !in 40..300 || dia !in 20..250) { skipped++; return@mapNotNull null }
            val slot = col(iUser).toIntOrNull() ?: 0
            val profileId = profiles.firstOrNull { it.name.equals(col(iProfile), ignoreCase = true) && col(iProfile).isNotEmpty() }?.id
                ?: profiles.firstOrNull { slot > 0 && it.userSlot == slot }?.id
                ?: fallbackProfileId
            val source = col(iSource).ifEmpty { "import" }
            ReadingEntity(
                deviceId = if (source == "ble") "import-ble" else "import", userSlot = slot, profileId = profileId,
                measuredAt = time, zoneId = zone, systolic = sys, diastolic = dia, pulse = col(iBpm).toIntOrNull() ?: 0,
                irregularHeartbeat = col(iIhb) == "1", bodyMovement = col(iMov) == "1", raw = hexOrNull(col(iRaw)),
                source = "import", note = col(iNote).ifEmpty { null }, tags = col(iTags).ifEmpty { null },
                excluded = col(iExcl) == "1", syncedAt = now,
            )
        }
        return ImportResult(rows, skipped)
    }
}
