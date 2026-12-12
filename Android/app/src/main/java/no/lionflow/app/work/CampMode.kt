package no.lionflow.app.work

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import no.lionflow.app.LionFlowApp
import no.lionflow.app.MainActivity
import no.lionflow.app.R
import no.lionflow.app.api.CommandResult
import no.lionflow.app.model.ChargePower
import java.util.concurrent.TimeUnit

/**
 * Camp mode: keeps the cabin heated or cooled for hours while the car is parked (like Tesla's camp mode).
 * The car stops remote pre-heating by itself after 10–45 minutes, so LionFlow checks the car every few minutes
 * and starts it again. It ends by itself when the battery reaches the user's limit or the car is driven.
 */
object CampMode {
    private const val K_ON = "campOn"
    private const val K_MIN = "campMinPct"
    private const val K_LAST = "campLastSend"
    private const val K_FAILS = "campFails"
    private const val WORK = "camp_mode"
    private const val CHECK_MIN = 5L
    private const val RESEND_MS = 6 * 60_000L
    const val NOTIFY_ID = 9

    fun isOn(app: LionFlowApp) = app.settings.raw(K_ON) == "1"
    fun minPct(app: LionFlowApp) = app.settings.raw(K_MIN).toIntOrNull() ?: 20
    fun setMinPct(app: LionFlowApp, pct: Int) = app.settings.setRaw(K_MIN, pct.coerceIn(10, 80).toString())

    /** Turns camp mode on and checks the car right away. */
    fun start(app: LionFlowApp) {
        app.settings.setRaw(K_ON, "1")
        app.settings.setRaw(K_LAST, "0")
        app.settings.setRaw(K_FAILS, "0")
        app.remote.addLog("camp mode: on (ends at ${minPct(app)} %)")
        schedule(app, 0)
    }

    /** Turns camp mode off. With [stopClimate], pre-heating is stopped too. */
    suspend fun stop(app: LionFlowApp, why: String, stopClimate: Boolean) {
        app.settings.setRaw(K_ON, "0")
        WorkManager.getInstance(app).cancelUniqueWork(WORK)
        app.remote.addLog("camp mode: off ($why)")
        if (stopClimate && app.remote.isSetUp) {
            val vehicle = app.api.cachedVehicle()
            val programs = try { vehicle?.let { app.api.readStatus(it).programsJson() } } catch (_: Exception) { null }
            if (programs != null) app.remote.preconditioning(false, programs)
        }
    }

    private fun schedule(app: LionFlowApp, delayMin: Long) {
        WorkManager.getInstance(app).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<CampWorker>().setInitialDelay(delayMin, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    /** One check. Returns a message for a notification when camp mode ended or something went wrong. */
    suspend fun tick(app: LionFlowApp): String? {
        if (!isOn(app)) return null
        if (!app.api.isSignedIn || !app.remote.isSetUp) { stop(app, "no remote control", false); return "Camp mode ended: remote control is not set up." }
        val vehicle = app.api.cachedVehicle() ?: run { stop(app, "no car", false); return null }
        val st = try { ChargePower.record(app.api.readStatus(vehicle)) } catch (e: Exception) {
            app.remote.addLog("camp mode: status failed (${e.message})"); schedule(app, CHECK_MIN); return null
        }
        if (st.moving || st.ignition == "Drive" || st.ignition == "StartUp") {
            stop(app, "car is driving", false); return "Camp mode ended: the car is being driven."
        }
        // Plug-in hybrids can only pre-heat with at least 50 % battery.
        val min = if (st.energyType == "Hybrid" && !st.isMildHybrid) maxOf(minPct(app), 50) else minPct(app)
        val pct = st.batteryPct
        if (pct != null && pct <= min) {
            stop(app, "battery ${pct.toInt()} %", true)
            return "Camp mode ended: the battery is at ${pct.toInt()} % (your limit is $min %)."
        }
        val now = System.currentTimeMillis()
        val last = app.settings.raw(K_LAST).toLongOrNull() ?: 0L
        if (!st.preconditioningOn && now - last > RESEND_MS) {
            app.settings.setRaw(K_LAST, now.toString())
            val r = app.remote.preconditioning(true, st.programsJson())
            val fails = if (r is CommandResult.Failed) (app.settings.raw(K_FAILS).toIntOrNull() ?: 0) + 1 else 0
            app.settings.setRaw(K_FAILS, fails.toString())
            app.remote.addLog("camp mode: pre-heating again at ${pct?.toInt()} % → ${if (r is CommandResult.Failed) r.reason else "sent"}")
            app.remote.disconnect()
            if (r is CommandResult.Failed && fails >= 3) {
                stop(app, "car didn't respond", false)
                return "Camp mode ended: the car didn't accept pre-heating (${r.reason})."
            }
        }
        schedule(app, CHECK_MIN)
        return null
    }
}

class CampWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as LionFlowApp
        CampMode.tick(app)?.let { notify(it) }
        return Result.success()
    }

    private fun notify(text: String) {
        val ctx = applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val pi = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(ctx, LionFlowApp.CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(no.lionflow.app.ui.l10n.tr("Camp mode"))
            .setContentText(no.lionflow.app.ui.l10n.tr(text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(no.lionflow.app.ui.l10n.tr(text)))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try { NotificationManagerCompat.from(ctx).notify(CampMode.NOTIFY_ID, n) } catch (_: SecurityException) {}
    }
}
