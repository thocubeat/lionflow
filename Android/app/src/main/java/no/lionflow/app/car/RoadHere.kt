package no.lionflow.app.car

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import no.lionflow.app.nav.NavGeo
import no.lionflow.app.nav.Navigator
import no.lionflow.app.world.Merc
import no.lionflow.app.world.Mvt
import no.lionflow.app.world.RoadName
import no.lionflow.app.world.RoadNames
import no.lionflow.app.world.Source

/** The name and number of the road the car is on, and the next road across, for the driver's display. Uses the same map tiles as the 3D world. */
internal class RoadHere(ctx: Context, private val scope: CoroutineScope, private val log: (String, Throwable?) -> Unit) {
    private val source: Source by lazy { WorldSource(ctx) }

    class Now(val road: RoadName?, val next: RoadNames.Cross?)
    @Volatile var now = Now(null, null)
        private set

    private var busy = false; private var askedAt = 0L
    private var key = ""; private var names: RoadNames? = null; private var whole = false; private var builtAt = 0L
    private var heading: Double? = null
    private var tried: RoadName? = null
    private var missed = 0
    private var failed = false

    /** Called often while the display is on; looks it up about once a second. [route]: what the route calls the road, when there is one. */
    fun look(p: Navigator.Pos?, route: String, t: Long) {
        if (busy || p == null || t - askedAt < 900) return
        askedAt = t; busy = true
        if (p.bearing != null && (p.speed ?: 0.0) > 1.5) heading = p.bearing
        val head = heading
        scope.launch(Dispatchers.IO) {
            try { find(p, head, route, t) } catch (e: Throwable) { if (!failed) { failed = true; log("the road's name", e) } } finally { busy = false }
        }
    }

    private fun find(p: Navigator.Pos, head: Double?, route: String, t: Long) {
        val n = 1 shl Z
        fun tile(la: Double, lo: Double) = (Merc.x(lo) * n).toInt().coerceIn(0, n - 1) to (Merc.y(la) * n).toInt().coerceIn(0, n - 1)
        // The tile the car is in, and the ones it is about to come into.
        val want = LinkedHashSet<Pair<Int, Int>>().apply {
            add(tile(p.lat, p.lon))
            if (head != null) for (d in doubleArrayOf(500.0, 1_000.0)) { val (la, lo) = NavGeo.ahead(p.lat, p.lon, head, d); add(tile(la, lo)) }
        }
        val k = want.toString()
        if (k != key || (!whole && t - builtAt > 15_000)) {
            val got = want.mapNotNull { (x, y) -> (tiles ?: source::map)(Z, x, y)?.let { b -> Triple(if (b.isEmpty()) null else Mvt.read(b, setOf("transportation_name")), x, y) } }
            whole = got.size == want.size; key = k; builtAt = t
            names = RoadNames(got.mapNotNull { (m, x, y) -> m?.let { Triple(it, x, y) } }, Z, p.lat)
        }
        val known = names ?: return
        val was = now.road
        val parts = route.split(" / ").map { plain(it) }.filter { it.isNotEmpty() }
        val spot = known.at(p.lat, p.lon, head) { r -> plain(r.name) in parts || plain(r.ref) in parts || (parts.isEmpty() && was != null && r.same(was)) }
        val road = spot?.road
        // Between two roads for a moment (a wide junction, a poor position): the last one stays.
        if (road == null && was != null && missed++ < 3) return
        missed = 0
        // A road is believed the second time it is seen, so a crossing road doesn't flash by.
        if (road != null && was != null && road != was && road != tried) { tried = road; return }
        tried = road
        now = Now(road, spot?.let { known.next(it) })
    }

    private fun plain(s: String) = s.filter { !it.isWhitespace() && it != '.' }.lowercase()

    companion object {
        private const val Z = 14
        /** Map tiles for the tests, instead of the ones from the net. */
        internal var tiles: ((Int, Int, Int) -> ByteArray?)? = null
    }
}
