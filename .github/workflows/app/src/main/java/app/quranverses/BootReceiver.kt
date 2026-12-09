package app.quranverses

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restarts the verse service after the phone reboots. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && VerseRepository(context).autoUpdate) {
            VerseService.start(context)
        }
    }
}
