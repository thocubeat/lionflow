package no.lionflow.app.model

import no.lionflow.app.plan.Consumption
import no.lionflow.app.plan.Networks
import no.lionflow.app.plan.Options
import no.lionflow.app.plan.Plan
import no.lionflow.app.plan.PlanCharger
import no.lionflow.app.plan.RouteData
import no.lionflow.app.plan.TripPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Charging only at the networks the user picked, and what happens where none of them is within reach. */
class NetworksTest {
    @Test fun oneNameForEachNetwork() {
        assertEquals("Ionity", Networks.of("IONITY Lier", "IONITY GmbH", 59.7))
        // The operator says it, not the place it stands at.
        assertEquals("Recharge", Networks.of("Circle K Sira", "Recharge AS", 58.4))
        assertEquals("Circle K", Networks.of("Circle K Sira", "", 58.4))
        assertEquals("Mer", Networks.of("Lillehammer", "Mer Norway AS", 61.1))
        assertEquals("Shell Recharge", Networks.of("Shell Recharge Lengerich", "", 52.2))
        assertEquals("Fastned", Networks.of("A1", "Fastned Deutschland GmbH & Co. KG", 53.0))
        assertEquals("E.ON", Networks.of("Holdorf", "E.ON Drive Infrastructure GmbH", 52.6))
        // Everyday words are not networks.
        assertEquals("", Networks.of("Station de recharge Mairie", "", 48.1))
        assertEquals("Izivia", Networks.of("Boulogne-sur-Mer", "Izivia", 50.7))
        // One LionFlow doesn't know keeps its own name, without the kind of company.
        assertEquals("Stadtwerke Kiel", Networks.of("Parkhaus", "Stadtwerke Kiel AG", 54.3))
    }

    // 500 km at 90 km/h, a point each kilometre. From 80 to 20 % the car gets 228 km.
    private val road = RouteData(DoubleArray(501) { 60.0 }, DoubleArray(501) { 5.0 + it / 55.6 }, DoubleArray(501) { it.toDouble() }, DoubleArray(501) { it / 1.5 }, DoubleArray(501) { 90.0 })
    private val model = Consumption.Model(1.0, 0)

    private fun at(km: Int, network: String, price: Double? = null) =
        PlanCharger("$network-$km", "$network $km", network, 60.0, 5.0, 300.0, 6, km, km.toDouble(), 0.0, price, if (price == null) "" else "kr", null, network)

    private fun plan(chargers: List<PlanCharger>, vararg picked: String, target: Int = 80): Plan {
        val only = if (picked.isEmpty()) null else chargers.filter { it.network in picked }.map { it.id }.toSet()
        return TripPlanner.plan(road, road.energy(1.0), chargers, Options(80.0, 20, target, 73.0, 150.0), emptyList(), emptySet(), model, emptySet(), only)
    }
    private fun Plan.kms() = stops.map { it.charger.km.toInt() }

    @Test fun onlyThePickedOnes() {
        val all = listOf(at(150, "Ionity", 5.32), at(200, "Mer", 4.0), at(220, "Tesla", 5.42), at(350, "Ionity", 5.32), at(420, "Tesla", 5.42))
        val p = plan(all, "Ionity")
        assertTrue(p.ok)
        assertEquals(listOf(150, 350), p.kms())
        assertFalse(p.stops.any { it.other })
        assertTrue(p.stops.all { s -> s.alternatives.none { it.network == "Ionity" } || s.alternatives.all { it.network == "Ionity" } })
        // Two networks: either will do.
        assertFalse(plan(all, "Ionity", "Tesla").stops.any { it.other })
    }

    @Test fun theCheapestOtherWhereNoneIsWithinReach() {
        // Between the two of Ionity it is 300 km: too far. The one at 160 km is the cheapest, but leads nowhere.
        val all = listOf(at(150, "Ionity", 5.32), at(160, "Lidl", 3.0), at(300, "Kople", 6.12), at(340, "Mer", 6.49), at(345, "Recharge", 6.79), at(360, "Unknown"), at(450, "Ionity", 5.32))
        val p = plan(all, "Ionity")
        assertTrue(p.ok)
        assertEquals(listOf(150, 300), p.kms())
        assertEquals(listOf(false, true), p.stops.map { it.other })
        // Charged fuller at the first one, the car gets to the next without another network.
        assertFalse(plan(all, "Ionity", target = 100).stops.any { it.other })
    }

    @Test fun withNothingPickedNothingChanges() {
        val all = listOf(at(150, "Ionity"), at(200, "Mer"), at(220, "Tesla"), at(350, "Ionity"), at(420, "Tesla"))
        val p = plan(all)
        assertTrue(p.ok)
        assertFalse(p.stops.any { it.other })
        assertEquals(p.kms(), plan(all, "Ionity", "Mer", "Tesla").kms())
    }

    @Test fun noChargerAtAllIsStillNoTrip() {
        assertFalse(plan(listOf(at(150, "Ionity")), "Ionity").ok)
        assertFalse(plan(emptyList(), "Ionity").ok)
    }
}
