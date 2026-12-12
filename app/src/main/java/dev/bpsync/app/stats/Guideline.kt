package dev.bpsync.app.stats

import kotlinx.serialization.Serializable

/**
 * Reference bands the user chooses to compare readings against. These are the published
 * category thresholds of each guideline, shown as reference only; the app never diagnoses.
 */
@Serializable
enum class Guideline(val label: String, val citation: String) {
    ACC_AHA_2017(
        "ACC/AHA 2017",
        "Whelton PK et al. 2017 ACC/AHA Guideline for the Prevention, Detection, Evaluation, and Management of High Blood Pressure in Adults. Hypertension 2018;71:e13–e115.",
    ),
    ESC_ESH_2018(
        "ESC/ESH 2018",
        "Williams B et al. 2018 ESC/ESH Guidelines for the management of arterial hypertension. Eur Heart J 2018;39:3021–3104.",
    ),
    NONE("No reference bands", ""),
    ;

    /** Bands from lowest to highest. A reading falls in the highest band either value reaches. */
    val bands: List<Band>
        get() = when (this) {
            ACC_AHA_2017 -> listOf(
                Band("Normal", 0, 0, 0xFF2FBF71.toInt()),
                Band("Elevated", 120, 0, 0xFF9BCB3C.toInt(), diaApplies = false),
                Band("Stage 1", 130, 80, 0xFFF0A20B.toInt()),
                Band("Stage 2", 140, 90, 0xFFEF4E5A.toInt()),
            )
            ESC_ESH_2018 -> listOf(
                Band("Optimal", 0, 0, 0xFF2FBF71.toInt()),
                Band("Normal", 120, 80, 0xFF7CC44E.toInt()),
                Band("High normal", 130, 85, 0xFFC9C23A.toInt()),
                Band("Grade 1", 140, 90, 0xFFF0A20B.toInt()),
                Band("Grade 2", 160, 100, 0xFFF0712C.toInt()),
                Band("Grade 3", 180, 110, 0xFFEF4E5A.toInt()),
            )
            NONE -> emptyList()
        }

    /** Index into [bands], or -1 when there are no bands. */
    fun classify(sys: Int, dia: Int): Int {
        val b = bands
        if (b.isEmpty()) return -1
        for (i in b.indices.reversed()) {
            val band = b[i]
            if (i == 0) return 0
            val sysHit = sys >= band.minSys
            val diaHit = band.diaApplies && dia >= band.minDia
            // ACC/AHA "Elevated" is 120–129 systolic AND diastolic < 80.
            if (sysHit || diaHit) return i
        }
        return 0
    }

    /** The two lines drawn on charts: lowest systolic and diastolic thresholds above "normal". */
    val chartLines: Pair<Int, Int>?
        get() = when (this) {
            ACC_AHA_2017 -> 130 to 80
            ESC_ESH_2018 -> 140 to 90
            NONE -> null
        }
}

data class Band(
    val name: String,
    val minSys: Int,
    val minDia: Int,
    val color: Int,
    val diaApplies: Boolean = true,
)
