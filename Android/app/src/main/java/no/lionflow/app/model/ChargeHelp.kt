package no.lionflow.app.model

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Why the car isn't charging, as far as what it reports tells: something that holds it back on purpose (a scheduled
 * start, LionFlow's limit or charging times), a fault the car reports itself, or no power although it says it charges.
 */
object ChargeHelp {
    enum class Why { SCHEDULE, LIMIT, TIMES, FAULT, NO_POWER, LOW_12V, UNKNOWN }

    /** So long at the same level means no power comes in: even a 2 kW socket fills 1 % in about 20 minutes. */
    const val STUCK_MIN = 60

    /**
     * Null when nothing is wrong: it charges, it is full, or it isn't plugged in.
     * [stuckMin]: how long it says it has charged without the level going up (see [stuckMinutes]).
     */
    fun why(st: VehicleStatus, scheduled: Boolean, heldAtLimit: Boolean, outsideTimes: Boolean, low12v: Boolean, stuckMin: Int): Why? {
        if (st.energyType == "Fuel") return null
        val pct = st.batteryPct ?: 0.0
        if (st.isCharging) return if (stuckMin >= STUCK_MIN && pct < 97) Why.NO_POWER else null
        if (st.chargingStatus == "Failure") return Why.FAULT
        if (!st.plugged || st.chargingStatus == "Finished" || pct >= 99) return null
        return when {
            heldAtLimit -> Why.LIMIT
            outsideTimes -> Why.TIMES
            scheduled -> Why.SCHEDULE
            low12v -> Why.LOW_12V
            else -> Why.UNKNOWN
        }
    }

    private fun field(line: String, name: String) = line.substringAfter(" $name=", "").substringBefore(' ')

    /**
     * Minutes from the first report of the level the car charges at now, to its newest report at [reportedAt]; 0 when
     * the energy in the battery went up meanwhile. [history] is ChargePower's list, newest first; a report that says
     * the same as the one before isn't in it again.
     */
    fun stuckMinutes(history: List<String>, reportedAt: Long?): Int {
        val now = history.firstOrNull() ?: return 0
        val level = field(now, "level")
        val same = history.takeWhile { field(it, "status") == "InProgress" && field(it, "level") == level }
        if (reportedAt == null || same.isEmpty()) return 0
        val first = same.last()
        val before = field(first, "residual").toDoubleOrNull(); val after = field(now, "residual").toDoubleOrNull()
        if (before != null && after != null && after > before + 0.25) return 0
        val since = try {
            val year = Calendar.getInstance().apply { timeInMillis = reportedAt }.get(Calendar.YEAR)
            val f = SimpleDateFormat("dd.MM HH:mm yyyy", Locale.US)
            // The lines have no year: one that would lie ahead is from last year.
            val t = f.parse(first.take(11) + " $year")!!.time
            if (t > reportedAt + 60_000L) f.parse(first.take(11) + " ${year - 1}")!!.time else t
        } catch (_: Exception) { return 0 }
        return ((reportedAt - since) / 60_000L).coerceIn(0, 100_000).toInt()
    }
}
