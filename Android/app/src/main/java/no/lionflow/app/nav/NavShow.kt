package no.lionflow.app.nav

import kotlin.math.roundToInt

/** Distances as they are shown while driving: rounder the further away, so the figure doesn't flicker. */
object NavShow {
    fun round(m: Double): Int = when {
        m < 100 -> ((m / 10).roundToInt() * 10)
        m < 1_000 -> ((m / 50).roundToInt() * 50)
        else -> ((m / 100).roundToInt() * 100)
    }
}
