package no.lionflow.app.work

import no.lionflow.app.LionFlowApp
import no.lionflow.app.model.ChargeLog
import no.lionflow.app.model.FuelLog
import no.lionflow.app.model.FuelPrices

/** The notification that asks for the price after a fill-up or a charge (the home screen asks too). */
object PriceAsk {
    const val NOTIFY_ID = 12
    private const val K_SENT = "priceAskSent"

    /** The notification's title when a fill-up or a charge waits for its price and wasn't notified yet, else null. */
    fun check(app: LionFlowApp, energyType: String?, now: Long = System.currentTimeMillis()): String? {
        if (!app.settings.value.notifyPriceAsk || !FuelPrices.asks(energyType)) return null
        val fill = FuelPrices.toAsk(FuelLog.fills.value, now)
        val charge = ChargeLog.toAsk(ChargeLog.sessions.value, now)
        val (key, title) = when {
            fill != null -> "f${fill.id}" to "Fill-up spotted"
            charge != null -> "c${charge.id}" to "Charge finished"
            else -> return null
        }
        val sent = app.settings.raw(K_SENT).split(',').filter { it.isNotBlank() }
        if (key in sent) return null
        app.settings.setRaw(K_SENT, (sent + key).takeLast(10).joinToString(","))
        return title
    }
}
