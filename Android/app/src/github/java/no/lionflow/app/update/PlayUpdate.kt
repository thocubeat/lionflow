package no.lionflow.app.update

import android.app.Activity
import android.content.Context

/** The build for GitHub is without Google's update library: it updates itself (see Updater). */
object PlayUpdate {
    @Suppress("RedundantSuspendModifier", "UNUSED_PARAMETER") suspend fun available(ctx: Context): Int? = null
    @Suppress("RedundantSuspendModifier", "UNUSED_PARAMETER") suspend fun start(activity: Activity): Boolean = false
    @Suppress("RedundantSuspendModifier", "UNUSED_PARAMETER") suspend fun resume(activity: Activity) {}
}
