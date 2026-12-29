package no.lionflow.app.car

import android.annotation.SuppressLint
import android.content.Context
import android.location.LocationManager
import no.lionflow.app.route.RouteService

/**
 * Where the phone, and so the car, is: for when the car itself hasn't told, or its report hasn't come. From the GPS while
 * Android Auto runs, else the last place the phone knew of within the last half hour (a garage has no GPS signal).
 */
internal object PhoneSpot {
    @SuppressLint("MissingPermission")
    fun of(ctx: Context, guard: ParkGuard): Pair<Double, Double>? {
        guard.fix.value?.let { return it.latitude to it.longitude }
        if (!RouteService.hasLocation(ctx)) return null
        val now = System.currentTimeMillis()
        return try {
            val lm = ctx.getSystemService(LocationManager::class.java)
            lm.getProviders(true).mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (_: Exception) { null } }
                .filter { now - it.time < 30 * 60_000L && it.accuracy < 2_000f }.maxByOrNull { it.time }?.let { it.latitude to it.longitude }
        } catch (_: Exception) { null }
    }

    /** What to say when nobody knows where the car is. */
    fun problem(ctx: Context): String = if (RouteService.hasLocation(ctx)) "LionFlow can't tell where you are yet. The phone may need a moment to find a GPS signal."
        else "Allow location for LionFlow on the phone, so it knows where the trip starts."
}
