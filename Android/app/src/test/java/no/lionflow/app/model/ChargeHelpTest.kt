package no.lionflow.app.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

/** Why the car isn't charging: what holds it back on purpose comes first, then what is wrong. */
class ChargeHelpTest {
    private fun car(status: String, plugged: Boolean = true, level: Int = 38) = VehicleStatus.parse(JSONObject(
        """{"energies":[{"type":"Electric","level":$level,"autonomy":117,"extension":{"electric":{"charging":{"plugged":$plugged,"status":"$status"}}}}]}"""), null)

    private fun why(st: VehicleStatus, scheduled: Boolean = false, held: Boolean = false, outside: Boolean = false, low: Boolean = false, stuck: Int = 0) =
        ChargeHelp.why(st, scheduled, held, outside, low, stuck)

    @Test fun nothingToSayWhenAllIsWell() {
        assertNull(why(car("InProgress")))
        assertNull(why(car("Disconnected", plugged = false)))
        assertNull(why(car("Finished", level = 100)))
        assertNull(why(car("InProgress", level = 98), stuck = 300))   // the last per cents take their time
    }

    @Test fun whatHoldsItBack() {
        assertEquals(ChargeHelp.Why.SCHEDULE, why(car("Stopped"), scheduled = true))
        assertEquals(ChargeHelp.Why.LIMIT, why(car("Stopped"), scheduled = true, held = true))
        assertEquals(ChargeHelp.Why.TIMES, why(car("Stopped"), scheduled = true, outside = true))
        assertEquals(ChargeHelp.Why.LOW_12V, why(car("Stopped"), low = true))
        assertEquals(ChargeHelp.Why.UNKNOWN, why(car("Disconnected")))
    }

    @Test fun faults() {
        assertEquals(ChargeHelp.Why.FAULT, why(car("Failure"), scheduled = true))
        assertEquals(ChargeHelp.Why.FAULT, why(car("Failure", plugged = false)))
        assertEquals(ChargeHelp.Why.NO_POWER, why(car("InProgress"), stuck = 60))
        assertNull(why(car("InProgress"), stuck = 59))
    }

    private val f = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US)
    private fun line(t: String, level: Int, status: String = "InProgress", residual: String = "null") = "$t level=$level residual=$residual status=$status type=null plugged=true preheat=false"

    @Test fun howLongTheLevelHasStoodStill() {
        val at = f.parse("30.12.2026 19:28")!!.time
        assertEquals(88, ChargeHelp.stuckMinutes(listOf(line("30.12 18:00", 38), line("30.12 17:50", 38, "Stopped")), at))
        // Another detail changed in between, the level didn't: from the first of them.
        assertEquals(118, ChargeHelp.stuckMinutes(listOf(line("30.12 19:00", 38, residual = "17.1"), line("30.12 17:30", 38, residual = "17.0"), line("30.12 17:00", 37)), at))
        // The energy went up: it does charge.
        assertEquals(0, ChargeHelp.stuckMinutes(listOf(line("30.12 19:00", 38, residual = "17.6"), line("30.12 17:30", 38, residual = "17.0")), at))
        assertEquals(0, ChargeHelp.stuckMinutes(listOf(line("30.12 18:00", 38, "Stopped")), at))
        assertEquals(0, ChargeHelp.stuckMinutes(emptyList(), at))
        // Over New Year: the line has no year.
        assertEquals(90, ChargeHelp.stuckMinutes(listOf(line("31.12 23:30", 40)), f.parse("01.01.2027 01:00")!!.time))
    }
}
