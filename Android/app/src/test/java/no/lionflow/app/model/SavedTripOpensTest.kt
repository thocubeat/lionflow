package no.lionflow.app.model

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import no.lionflow.app.car.CarRealScreensTest
import no.lionflow.app.plan.Planner
import no.lionflow.app.plan.SavedRoutes
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode

/** A saved trip that is tapped in the search opens on the map, however it was saved. */
@RunWith(RobolectricTestRunner::class)
@ConscryptMode(ConscryptMode.Mode.OFF)
@Config(sdk = [34], application = CarRealScreensTest.CarApp::class)
class SavedTripOpensTest {
    /** The planner with its search open; nothing it starts is run, so no server is asked. */
    private fun searching(): Planner {
        val app = RuntimeEnvironment.getApplication() as CarRealScreensTest.CarApp
        return Planner(CoroutineScope(Job().apply { cancel() }), app, { null }, { emptyList() }, { null }).apply { begin() }
    }

    private fun saved(setup: JSONObject) =
        SavedRoutes.Saved(1, "Car's position → Home", doubleArrayOf(59.2, 59.3), doubleArrayOf(10.4, 10.4), doubleArrayOf(0.0, 8.0), doubleArrayOf(0.0, 1.6), 73.0, emptyList(), setup = setup)

    private val home = JSONObject().put("n", "Home").put("d", "").put("la", 59.3).put("lo", 10.4)

    @Test fun aTripToPlanAgainLeavesTheSearch() {
        val p = searching(); assertEquals(1, p.field)
        p.openTrip(saved(JSONObject().put("to", home)))
        assertEquals(-1, p.field); assertEquals("Home", p.to?.name)
    }

    @Test fun aTripThatCannotBeReadShowsWhyInsteadOfTheSearch() {
        val p = searching()
        p.openTrip(saved(JSONObject().put("to", home).put("full", JSONObject())))
        assertEquals(-1, p.field); assertEquals("Home", p.to?.name); assertEquals("Couldn't open the saved trip", p.error)
    }
}
