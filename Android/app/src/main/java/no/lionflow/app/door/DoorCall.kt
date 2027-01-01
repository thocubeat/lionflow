package no.lionflow.app.door

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner

/** Rings the garage door. Only ever after the person has tapped the door's button and said yes. */
object DoorCall {
    fun allowed(ctx: Context) = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    /** The phone's dialler with the number filled in. */
    fun dialler(number: String): Intent = Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", CallApi.clean(number), null))

    /**
     * Calls at once when that is allowed, also from Android Auto and the watch. Without it, the dialler opens with the
     * number filled in, which only works while LionFlow is open on the phone.
     */
    fun place(ctx: Context, number: String) {
        try {
            if (allowed(ctx)) {
                val telecom = ctx.getSystemService(TelecomManager::class.java) ?: throw DoorException("This device can't make phone calls")
                telecom.placeCall(Uri.fromParts("tel", number, null), Bundle())
            } else if (ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
                ctx.startActivity(dialler(number).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            else throw DoorException("Allow phone calls for LionFlow on the phone first")
        } catch (e: DoorException) { throw e } catch (_: Exception) { throw DoorException("This device can't make phone calls") }
    }
}
