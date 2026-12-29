package no.lionflow.app.nav

import android.annotation.SuppressLint
import android.content.Context
import android.location.GnssStatus
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * How many satellites the phone works its position out from. In a tunnel phones go on telling positions that look good but
 * are only guessed; the satellites are what gives them away. Started and stopped by each one that uses it.
 */
object Sky {
    private var users = 0; private var on: LocationManager? = null
    @Volatile private var used = 0; @Volatile private var at = 0L
    /** This phone does tell which satellites it uses. */
    @Volatile private var tells = false

    private val listener = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(s: GnssStatus) {
            var n = 0; for (i in 0 until s.satelliteCount) if (s.usedInFix(i)) n++
            used = n; at = SystemClock.elapsedRealtime(); if (n >= ENOUGH) tells = true
        }
    }

    /** The number of satellites in use, or null when the phone doesn't say. */
    fun now(): Int? = if (tells && SystemClock.elapsedRealtime() - at < 4_000) used else null

    @SuppressLint("MissingPermission")
    @Synchronized fun start(ctx: Context) {
        users++
        if (on != null) return
        try { ctx.getSystemService(LocationManager::class.java)?.let { if (it.registerGnssStatusCallback(listener, Handler(Looper.getMainLooper()))) on = it } } catch (_: Exception) { }
    }

    @Synchronized fun stop() {
        users = (users - 1).coerceAtLeast(0)
        if (users > 0) return
        try { on?.unregisterGnssStatusCallback(listener) } catch (_: Exception) { }
        on = null
    }

    /** So many it takes for a real position. */
    const val ENOUGH = 4
}
