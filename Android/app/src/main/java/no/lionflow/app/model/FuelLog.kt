package no.lionflow.app.model

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * One fill-up: the fuel gauge went up from [fromPct] to [toPct]. Seen live from the car's reports ([FuelFill.LIVE]),
 * or between two trips ([FuelFill.TRIPS]: the gauge at a trip's start is clearly higher than at the end of the one
 * before), in which case it sits just before the trip it showed up on.
 */
data class FuelFill(
    /** When it was first seen (live) or the start of the trip it showed up on: it stays the same. */
    val id: Long,
    /** Where it sits among the trips: the trips after it are priced with it. */
    val at: Long,
    val fromPct: Double,
    val toPct: Double,
    /** What a litre cost, or null when no price was given. */
    val price: Double? = null,
    val source: String = LIVE,
    /** Made from the saved trips the first time this version ran; its price (if any) is the old fuel price setting. */
    val legacy: Boolean = false,
    /** The price was given, or the question was put away: LionFlow doesn't ask again. */
    val asked: Boolean = false,
    val lat: Double? = null,
    val lon: Double? = null,
) {
    /** The litres it took, from the gauge and the tank size (null without a tank size). */
    fun liters(tankLiters: Double?): Double? = tankLiters?.takeIf { it > 0 }?.let { (toPct - fromPct) / 100 * it }

    fun toJson(): JSONObject = JSONObject().put("id", id).put("at", at).put("from", fromPct).put("to", toPct)
        .put("source", source).put("legacy", legacy).put("asked", asked)
        .apply { price?.let { put("price", it) }; lat?.let { put("lat", it) }; lon?.let { put("lon", it) } }

    companion object {
        const val LIVE = "live"
        const val TRIPS = "trips"
        /** Not a fill-up: the starting price, the oldest record, for the trips before the first fill-up found. */
        const val START = "start"
        const val START_ID = 1L

        private fun JSONObject.num(k: String): Double? = if (has(k) && !isNull(k)) optDouble(k).takeIf { !it.isNaN() } else null

        fun fromJson(j: JSONObject) = FuelFill(
            id = j.getLong("id"), at = j.optLong("at", j.getLong("id")), fromPct = j.getDouble("from"), toPct = j.getDouble("to"),
            price = j.num("price"), source = j.optString("source", LIVE), legacy = j.optBoolean("legacy", false),
            asked = j.optBoolean("asked", false), lat = j.num("lat"), lon = j.num("lon"),
        )
    }
}

/** The price per litre a trip is counted at. [borrowed]: its own fill-up has no price, so another fill-up's is used. */
data class FuelPrice(val perLiter: Double, val borrowed: Boolean)

/** The fuel cost of some trips. [borrowed]: some of it is counted at a price borrowed from another fill-up. */
data class FuelCost(val total: Double, val borrowed: Boolean)

/** The fuel gauge as last seen, and the fill-up still going on (the gauge may rise over a few reports). */
data class FuelGauge(val t: Long, val pct: Double, val openId: Long? = null, val openT: Long = 0L)

/** What one report of the fuel gauge changed: a new fill-up, or a higher level for the one going on. */
sealed class GaugeChange {
    data class New(val id: Long, val fromPct: Double, val toPct: Double) : GaugeChange()
    data class Grow(val id: Long, val toPct: Double) : GaugeChange()
}

/** The rules, without storage: which price a trip gets, spotting fill-ups live and in the trips. */
object FuelPrices {
    /** The gauge has to rise this much (points) to count as a fill-up, so it doesn't jump at noise. */
    const val MIN_JUMP = 5.0
    /** Reports this close after a fill-up was seen, with the gauge still rising, belong to the same fill-up. */
    const val OPEN_MS = 30 * 60_000L
    /** Fill-ups and charges are asked about for this long after they happen. */
    const val ASK_MS = 3 * 24 * 3_600_000L
    private const val SLACK_MS = 15 * 60_000L

    /**
     * The price for fuel burned at [t]: the price of the fill-up before it (the line just below it in the history).
     * Without one (no price given, or not a real fill-up), the price is taken as unchanged: the nearest older priced
     * fill-up is borrowed, or, when there is none, the nearest newer one.
     * A fill-up from the first run without a price borrows the newest price instead. Null when no fill-up has a price.
     */
    fun at(t: Long, fills: List<FuelFill>): FuelPrice? {
        val asc = fills.sortedBy { it.at }
        val i = asc.indexOfLast { it.at <= t }
        val base = asc.getOrNull(i)
        base?.price?.let { return FuelPrice(it, false) }
        val priced = asc.filter { it.price != null }
        if (priced.isEmpty()) return null
        if (base != null && base.legacy) return FuelPrice(priced.last().price!!, true)
        val older = if (i > 0) asc.take(i).lastOrNull { it.price != null } else null
        val newer = asc.drop(i + 1).firstOrNull { it.price != null }
        return FuelPrice((older ?: newer)!!.price!!, true)
    }

    private fun Trip.time(): Long? = startMillis ?: endMillis

    /** A trip's fuel cost, or null without litres or without any price. */
    fun trip(t: Trip, fills: List<FuelFill>): FuelCost? {
        val l = t.liters?.takeIf { it > 0 } ?: return null
        val p = at(t.time() ?: return null, fills) ?: return null
        return FuelCost(l * p.perLiter, p.borrowed)
    }

    /** These trips' fuel cost, or null when none of them can be priced. */
    fun trips(trips: List<Trip>, fills: List<FuelFill>): FuelCost? {
        val each = trips.mapNotNull { trip(it, fills) }
        if (each.isEmpty()) return null
        return FuelCost(each.sumOf { it.total }, each.any { it.borrowed })
    }

    /** The average of the prices given, for figures that can't be split by trip (the fuel since new). */
    fun average(fills: List<FuelFill>): Double? = fills.mapNotNull { it.price }.takeIf { it.isNotEmpty() }?.average()

    /** One report of the gauge. Returns how the gauge stands now, and the fill-up it showed, if any. */
    fun watch(g: FuelGauge?, t: Long, pct: Double): Pair<FuelGauge, GaugeChange?> {
        if (g == null) return FuelGauge(t, pct) to null
        if (t <= g.t) return g to null
        val open = g.openId?.takeIf { t - g.openT <= OPEN_MS }
        if (open != null && pct > g.pct) return FuelGauge(t, pct, open, t) to GaugeChange.Grow(open, pct)
        if (pct - g.pct >= MIN_JUMP) return FuelGauge(t, pct, t, t) to GaugeChange.New(t, g.pct, pct)
        return FuelGauge(t, pct, open, if (open != null) g.openT else 0L) to null
    }

    /**
     * The fill-ups the trips show, merged into [fills]. One already seen live around then takes its place and gauge
     * from the trips; a new one goes in just before the trip it showed up on. One from before [legacyBefore] (when
     * this version first ran) is a first-run fill-up: it gets [legacyPrice], the old fuel price setting, and isn't
     * asked about.
     *
     * There is always a starting price ([FuelFill.START]) as the oldest record, once there are trips with fuel
     * figures, so the oldest trips have a price that can be set too. It moves back when older trips load, keeping its
     * price, and is never asked about.
     */
    fun mergeTrips(fills: List<FuelFill>, trips: List<Trip>, legacyBefore: Long, legacyPrice: Double?): List<FuelFill> {
        val sorted = trips.filter { it.startMillis != null }.sortedBy { it.startMillis }
        val out = fills.toMutableList()
        for (i in 1 until sorted.size) {
            val prev = sorted[i - 1]
            val cur = sorted[i]
            val a = prev.fuelEndPct ?: continue
            val b = cur.fuelStartPct ?: continue
            if (b - a < MIN_JUMP) continue
            val start = cur.startMillis!!
            val from = (prev.endMillis ?: prev.startMillis!!) - SLACK_MS
            val to = cur.endMillis ?: start
            if (out.any { it.source == FuelFill.TRIPS && it.id == start }) continue
            val live = out.indexOfFirst { it.source == FuelFill.LIVE && it.at in from..to }
            if (live >= 0) {
                val f = out[live]
                out[live] = f.copy(at = start - 1, fromPct = minOf(f.fromPct, a), toPct = maxOf(f.toPct, b))
                continue
            }
            val legacy = start < legacyBefore
            val price = if (legacy) legacyPrice?.takeIf { it > 0 } else null
            out += FuelFill(start, start - 1, a, b, price, FuelFill.TRIPS, legacy = legacy, asked = legacy)
        }
        val fuelTrips = sorted.filter { it.liters != null || it.fuelStartPct != null }
        val first = fuelTrips.firstOrNull()?.startMillis
        if (first != null) {
            val oldest = minOf(first, out.filter { it.source != FuelFill.START }.minOfOrNull { it.at } ?: first) - 1
            val i = out.indexOfFirst { it.source == FuelFill.START }
            if (i >= 0) {
                if (oldest < out[i].at) out[i] = out[i].copy(at = oldest)
            } else {
                val legacy = first < legacyBefore
                val gauge = fuelTrips.first().fuelStartPct ?: 0.0
                out += FuelFill(FuelFill.START_ID, oldest, gauge, gauge, if (legacy) legacyPrice?.takeIf { it > 0 } else null,
                    FuelFill.START, legacy = legacy, asked = true)
            }
        }
        return out.sortedByDescending { it.at }
    }

    /**
     * Whether LionFlow asks for prices at all: only for cars with a tank (petrol, diesel, mild and plug-in hybrids).
     * A fully electric car (or one not read yet) sees no price questions, on Home or as a notification, as before.
     */
    fun asks(energyType: String?): Boolean = energyType == "Fuel" || energyType == "Hybrid"

    /** The newest fill-up still to ask about: no price yet, not put away, from the last few days. */
    fun toAsk(fills: List<FuelFill>, now: Long): FuelFill? =
        fills.filter { !it.asked && it.price == null && now - it.at in 0..ASK_MS }.maxByOrNull { it.at }
}

/** The fill-ups of each car, kept on the phone with the charging log (so they go into backups with it). */
object FuelLog {
    private var prefs: SharedPreferences? = null
    private var realPrefs: SharedPreferences? = null
    private var vin = ""
    private var realVin = ""
    private fun k(name: String) = if (vin.isEmpty()) name else "${name}_$vin"

    private val _fills = MutableStateFlow<List<FuelFill>>(emptyList())
    /** Newest first. */
    val fills: StateFlow<List<FuelFill>> = _fills

    fun init(ctx: Context, currentVin: String?) {
        prefs = ctx.getSharedPreferences("charge_log", Context.MODE_PRIVATE)
        vin = currentVin.orEmpty()
        _fills.value = load()
    }

    /** Demo mode: the sample fill-ups in the demo's own store; the real log is untouched. */
    fun enterDemo(ctx: Context, demoVin: String, list: List<FuelFill>) {
        if (realPrefs == null) { realPrefs = prefs; realVin = vin }
        prefs = ctx.getSharedPreferences("charge_log_demo", Context.MODE_PRIVATE)
        vin = demoVin
        prefs?.edit()?.remove(k("gauge"))?.putLong(k("fillsSince"), 1L)?.commit()
        save(list)
    }

    fun exitDemo() {
        val p = realPrefs ?: return
        prefs = p; vin = realVin; realPrefs = null
        _fills.value = load()
    }

    fun setVin(v: String) {
        vin = v
        _fills.value = load()
    }

    /** A report from the car: a clear rise of the fuel gauge is a fill-up. Cars that don't send the level are left to the trips. */
    @Synchronized
    fun observe(st: VehicleStatus) {
        val p = prefs ?: return
        val pct = (st.fuelPct ?: st.batteryPct?.takeIf { st.energyType == "Fuel" })?.takeIf { it in 0.0..100.0 } ?: return
        val t = st.updatedAtMillis ?: return
        val (g, change) = FuelPrices.watch(loadGauge(), t, pct)
        p.edit().putString(k("gauge"), JSONObject().put("t", g.t).put("pct", g.pct)
            .apply { g.openId?.let { put("openId", it).put("openT", g.openT) } }.toString()).apply()
        when (change) {
            is GaugeChange.New -> {
                val f = FuelFill(change.id, change.id, change.fromPct, change.toPct, lat = st.lat, lon = st.lon)
                save(listOf(f) + load())
            }
            is GaugeChange.Grow -> save(load().map { if (it.id == change.id && it.source == FuelFill.LIVE) it.copy(toPct = change.toPct) else it })
            null -> {}
        }
    }

    /**
     * The trips loaded: add the fill-ups they show. Those from before this version first ran (also ones found later,
     * when older trips load) get the old fuel price setting.
     */
    @Synchronized
    fun syncTrips(trips: List<Trip>, oldPrice: Double) {
        val p = prefs ?: return
        if (trips.size < 2) return
        val since = p.getLong(k("fillsSince"), 0L).takeIf { it > 0 } ?: System.currentTimeMillis().also { p.edit().putLong(k("fillsSince"), it).apply() }
        val before = load()
        // The old setting was kept as a float (1.84 came back as 1.8400000334): rounded to what was typed.
        val merged = FuelPrices.mergeTrips(before, trips, since, Math.round(oldPrice * 1000) / 1000.0)
        if (merged != before) save(merged)
    }

    /** Sets a fill-up's price by hand (null: no price). It is no longer a first-run fill-up then. */
    fun setPrice(id: Long, price: Double?) =
        save(load().map { if (it.id == id) it.copy(price = price, asked = true, legacy = false) else it })

    /** Not now: the question isn't put again for this fill-up. */
    fun dismiss(id: Long) = save(load().map { if (it.id == id) it.copy(asked = true) else it })

    private fun load(): List<FuelFill> = try {
        val a = JSONArray(prefs?.getString(k("fills"), "[]") ?: "[]")
        (0 until a.length()).map { FuelFill.fromJson(a.getJSONObject(it)) }
    } catch (_: Exception) { emptyList() }

    private fun loadGauge(): FuelGauge? = try {
        prefs?.getString(k("gauge"), null)?.let { JSONObject(it) }?.let {
            FuelGauge(it.getLong("t"), it.getDouble("pct"), if (it.has("openId")) it.getLong("openId") else null, it.optLong("openT", 0L))
        }
    } catch (_: Exception) { null }

    @Synchronized
    private fun save(list: List<FuelFill>) {
        val sorted = list.sortedByDescending { it.at }.take(500)
        _fills.value = sorted
        prefs?.edit()?.putString(k("fills"), JSONArray(sorted.map { it.toJson() }).toString())?.apply()
    }
}
