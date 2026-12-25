package no.lionflow.app.nav

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import no.lionflow.app.api.ApiException
import no.lionflow.app.api.Http
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * Routes with instructions, from the same free route services the trip planner uses (both run by FOSSGIS for
 * OpenStreetMap): Valhalla, which writes the instructions in the app's language, else OSRM.
 */
object NavApi {
    /** What to keep away from where there is another way. */
    class Avoid(val tolls: Boolean = false, val motorways: Boolean = false, val ferries: Boolean = false)

    class From(val lat: Double, val lon: Double, /** The way the car drives, when it moves. */ val heading: Double?)

    private const val VALHALLA = "https://valhalla1.openstreetmap.de/route"
    private val OSRM = listOf("https://routing.openstreetmap.de/routed-car/route/v1/driving/", "https://router.project-osrm.org/route/v1/driving/")

    private fun num(v: Double) = String.format(Locale.US, "%.5f", v)

    /**
     * The route from where the car is through the stops to the destination ([points], in order). With [plan], the
     * road chosen in the trip planner is followed.
     */
    suspend fun route(from: From, points: List<NavPoint>, lang: String, miles: Boolean, avoid: Avoid, plan: NavGuide.Line? = null): NavRoute {
        var problem: Exception? = null
        val direct = try { valhalla(from, points, emptyList(), lang, miles, avoid) }
            catch (e: CancellationException) { if (e is kotlinx.coroutines.TimeoutCancellationException) { problem = java.net.SocketTimeoutException(); null } else throw e }
            catch (e: Exception) { problem = e; null }
        if (direct != null) {
            if (plan == null) return direct
            return try {
                val via = withContext(Dispatchers.Default) { NavGuide.through(plan, direct) }
                if (via.isEmpty()) return direct
                val kept = valhalla(from, points, via, lang, miles, avoid) ?: return direct
                // Better only if it really is closer to the plan, without a detour to reach one of its points.
                val left = withContext(Dispatchers.Default) { NavGuide.through(plan, kept) }
                if (left.size < via.size && kept.totalM < maxOf(direct.totalM, length(plan)) * 1.15 + 2_000) kept else direct
            } catch (e: CancellationException) { if (e is kotlinx.coroutines.TimeoutCancellationException) direct else throw e } catch (_: Exception) { direct }
        }
        // The other service, whose answer has no texts of its own.
        for (base in OSRM) try {
            val way = (listOf(from.lon to from.lat) + points.map { it.lon to it.lat }).joinToString(";") { "${num(it.first)},${num(it.second)}" }
            val url = "$base$way?overview=false&geometries=polyline6&steps=true"
            val j = withTimeout(20_000L) { Http.json(Request.Builder().url(url).header("User-Agent", Http.CONTACT_AGENT).get().build()) } as? JSONObject ?: continue
            withContext(Dispatchers.Default) { NavParse.osrm(j, points, NavWords.of(lang)) }?.let { return it }
        } catch (e: CancellationException) { if (e !is kotlinx.coroutines.TimeoutCancellationException) throw e } catch (e: Exception) { if (problem == null) problem = e }
        throw problem ?: ApiException(0, "No road route found between these places")
    }

    private fun length(l: NavGuide.Line): Double { var m = 0.0; for (i in 1 until l.lat.size) m += NavGeo.metres(l.lat[i - 1], l.lon[i - 1], l.lat[i], l.lon[i]); return m }

    private suspend fun valhalla(from: From, points: List<NavPoint>, via: List<NavGuide.Through>, lang: String, miles: Boolean, avoid: Avoid): NavRoute? {
        fun loc(lat: Double, lon: Double, type: String, heading: Double?) = JSONObject().put("lat", lat).put("lon", lon).put("type", type).apply {
            if (heading != null) put("heading", heading.toInt().coerceIn(0, 359)).put("heading_tolerance", 60)
        }
        suspend fun ask(withHeading: Boolean): JSONObject? {
            val locs = JSONArray()
            locs.put(loc(from.lat, from.lon, "break", from.heading.takeIf { withHeading }))
            points.forEachIndexed { i, p ->
                via.filter { it.stopsBefore == i }.forEach { locs.put(loc(it.lat, it.lon, "through", it.heading)) }
                locs.put(loc(p.lat, p.lon, "break", null))
            }
            val auto = JSONObject().put("use_ferry", if (avoid.ferries) 0.0 else 0.6)
            if (avoid.tolls) auto.put("use_tolls", 0.0)
            if (avoid.motorways) auto.put("use_highways", 0.0)
            val body = JSONObject().put("locations", locs).put("costing", "auto").put("costing_options", JSONObject().put("auto", auto))
                .put("units", if (miles) "miles" else "kilometers").put("language", NavWords.TAGS[lang] ?: "en-GB").put("turn_lanes", true)
            val req = Request.Builder().url(VALHALLA).header("User-Agent", Http.CONTACT_AGENT)
                .post(body.toString().toRequestBody("application/json".toMediaType())).build()
            return withTimeout(25_000L) { Http.json(req) } as? JSONObject
        }
        val j = try { ask(true) } catch (e: ApiException) {
            // No road here goes the way the car points (a car park, a wrong GPS heading): any way will do.
            if (e.code == 400 && from.heading != null) ask(false) else throw e
        } ?: return null
        return withContext(Dispatchers.Default) { NavParse.valhalla(j, points) }
    }
}
