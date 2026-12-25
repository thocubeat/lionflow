package no.lionflow.app.nav

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.car.app.notification.CarAppExtender
import androidx.car.app.notification.CarPendingIntent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import no.lionflow.app.LionFlowApp
import no.lionflow.app.MainActivity
import no.lionflow.app.R
import no.lionflow.app.car.LionFlowCarService
import no.lionflow.app.car.TurnArt
import no.lionflow.app.car.carShortDistance
import no.lionflow.app.route.RouteService
import no.lionflow.app.ui.l10n.L10n
import no.lionflow.app.ui.l10n.TimeFmt
import no.lionflow.app.ui.l10n.tr
import java.util.Date

/**
 * Keeps the navigation going while another app shows on the car's screen, and holds its notification: the next turn,
 * which Android Auto also shows on top of other apps.
 */
class NavService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        coming = false
        val s = Navigator.state.value?.takeIf { it.active }
        try {
            // Android wants the notification up at once, also when the drive ended in the meantime.
            val n = notification(this, s, false)
            if (Build.VERSION.SDK_INT >= 29) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION) else startForeground(ID, n)
        } catch (e: Exception) {
            (application as? LionFlowApp)?.remote?.addLog("Navigation: no service (${e.javaClass.simpleName})")
            stopSelf(); return START_NOT_STICKY
        }
        if (s == null) { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
        return START_NOT_STICKY
    }

    companion object {
        private const val CHANNEL = "navigation"
        private const val ID = 47
        /** The intent data that opens the navigation on the car's screen. */
        val OPEN: Uri = Uri.parse("lionflow://navigation")
        private var shown = ""
        /** Asked for, but not up yet. Android stops an app whose service is taken away in that moment, so then it ends itself. */
        private var coming = false

        fun start(ctx: Context) {
            shown = ""
            if (!RouteService.hasLocation(ctx)) return
            try { coming = true; ContextCompat.startForegroundService(ctx, Intent(ctx, NavService::class.java)) }
            catch (e: Exception) { coming = false; (ctx.applicationContext as? LionFlowApp)?.remote?.addLog("Navigation: no service (${e.javaClass.simpleName})") }
        }

        fun stop(ctx: Context) {
            shown = ""
            if (coming) return
            try { ctx.stopService(Intent(ctx, NavService::class.java)) } catch (_: Exception) { }
            try { NotificationManagerCompat.from(ctx).cancel(ID) } catch (_: Exception) { }
        }

        /** Brings the notification up to date. With [pop], Android Auto shows it on top of what is on the screen. */
        fun show(ctx: Context, s: Navigator.State, pop: Boolean) {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
            val (title, text) = words(ctx, s)
            val now = "$title|$text"
            if (now == shown && !pop) return
            shown = now
            try { NotificationManagerCompat.from(ctx).notify(ID, notification(ctx, s, pop)) } catch (_: Exception) { }
        }

        private fun words(ctx: Context, s: Navigator.State?): Pair<String, String> {
            val step = s?.step; val p = s?.progress
            if (s == null) return tr("Navigation") to ""
            if (step == null || p == null) return tr("Finding the route…") to s.dest.name
            val set = (ctx.applicationContext as LionFlowApp).settings.value
            val at = java.text.SimpleDateFormat(TimeFmt.pattern("HH:mm"), L10n.locale).format(Date(System.currentTimeMillis() + (s.secLeft * 1000).toLong()))
            return (carShortDistance(NavShow.round(p.toStep), set) + " · " + step.text) to (s.dest.name + " · " + at)
        }

        private fun notification(ctx: Context, s: Navigator.State?, pop: Boolean): Notification {
            ctx.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, tr("Navigation"), NotificationManager.IMPORTANCE_LOW))
            val (title, text) = words(ctx, s)
            val phone = PendingIntent.getActivity(ctx, 9, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val turn: Bitmap? = s?.step?.let { TurnArt.picture(it, 0xFFFFFFFF.toInt()) }
            val car = CarAppExtender.Builder().setContentTitle(title).setContentText(text).setSmallIcon(R.drawable.ic_notification)
                .setImportance(if (pop) NotificationManagerCompat.IMPORTANCE_HIGH else NotificationManagerCompat.IMPORTANCE_LOW)
            turn?.let { car.setLargeIcon(it) }
            try {
                car.setContentIntent(CarPendingIntent.getCarApp(ctx, 10,
                    Intent(Intent.ACTION_VIEW, OPEN).setComponent(ComponentName(ctx, LionFlowCarService::class.java)), PendingIntent.FLAG_UPDATE_CURRENT))
            } catch (_: Exception) { }
            return NotificationCompat.Builder(ctx, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(text)
                .setOngoing(true).setOnlyAlertOnce(!pop).setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setContentIntent(phone)
                .extend(car.build())
                .build()
        }
    }
}
