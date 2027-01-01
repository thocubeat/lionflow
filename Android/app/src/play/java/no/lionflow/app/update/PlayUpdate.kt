package no.lionflow.app.update

import android.app.Activity
import android.content.Context
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.model.ActivityResult
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.tasks.await

/** Newer versions on Google Play, asked of the Play Store app on the phone. Only in the Google Play build. */
object PlayUpdate {
    /** The newer version's code, or null when this is the newest (or the Play Store doesn't answer). */
    suspend fun available(ctx: Context): Int? = try {
        val info = AppUpdateManagerFactory.create(ctx.applicationContext).appUpdateInfo.await()
        if (info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE) info.availableVersionCode() else null
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Throwable) { null }

    /** Google Play's own update page over the app: it downloads, installs and starts LionFlow again. False when it can't. */
    suspend fun start(activity: Activity): Boolean = try {
        val m = AppUpdateManagerFactory.create(activity)
        val info = m.appUpdateInfo.await()
        if (!info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)) false
        else m.startUpdateFlow(info, activity, AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build()).await() != ActivityResult.RESULT_IN_APP_UPDATE_FAILED
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Throwable) { false }

    /** Back in the app while an update is still going on: Google Play's page comes up again. */
    suspend fun resume(activity: Activity) {
        try {
            val m = AppUpdateManagerFactory.create(activity)
            val info = m.appUpdateInfo.await()
            if (info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS)
                m.startUpdateFlow(info, activity, AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build()).await()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Throwable) { }
    }
}
