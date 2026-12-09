package app.quranverses

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast

/** A short status report for when the lock-screen verse does not appear. */
object Diagnostics {

    const val KEY_LOCK_REQUESTED = "diag_lock_requested"
    const val KEY_LOCK_SHOWN = "diag_lock_shown"

    /** Remember what happened, with the time, for the report. */
    fun note(context: Context, key: String, message: String) {
        val time = java.text.DateFormat.getTimeInstance().format(java.util.Date())
        context.getSharedPreferences(VerseRepository.PREFS, Context.MODE_PRIVATE)
            .edit().putString(key, "$time  $message").apply()
    }

    fun report(context: Context): String {
        val repo = VerseRepository(context)
        val prefs = context.getSharedPreferences(VerseRepository.PREFS, Context.MODE_PRIVATE)
        val power = context.getSystemService(PowerManager::class.java)
        val notifications = context.getSystemService(NotificationManager::class.java)
        val version = try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        } catch (e: Exception) {
            "?"
        }
        fun yesNo(value: Boolean) = if (value) "yes" else "NO"

        return listOf(
            "Quran Verse $version",
            "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}",
            "Background service running: ${yesNo(VerseService.running)}",
            "Display over other apps allowed: ${yesNo(Settings.canDrawOverlays(context))}",
            "Notifications allowed: ${yesNo(notifications.areNotificationsEnabled())}",
            "Battery use unrestricted: ${yesNo(power.isIgnoringBatteryOptimizations(context.packageName))}",
            "Full-screen notifications allowed: " +
                (if (Build.VERSION.SDK_INT >= 34) yesNo(notifications.canUseFullScreenIntent()) else "not needed"),
            "Lock-screen wallpaper switched on: ${yesNo(repo.lockWallpaper)}",
            "Last wallpaper change: ${prefs.getString(LockWallpaper.KEY_RESULT, "none yet")}",
            "Lock-screen page switched on: ${yesNo(repo.lockScreenFull)}",
            "Popup after unlock switched on: ${yesNo(repo.popupOnUnlock)}",
            "Auto-change on: ${yesNo(repo.autoUpdate)}",
            "Change on unlock: ${yesNo(repo.changeOnUnlock)}, timer: ${repo.intervalMinutes} min",
            "Language: ${repo.language}",
            "Verse position this round: ${repo.progress()} of ${VerseRepository.TOTAL_AYAHS}",
            "Last request to open the lock-screen page: ${prefs.getString(KEY_LOCK_REQUESTED, "none yet")}",
            "Last time the lock-screen page showed: ${prefs.getString(KEY_LOCK_SHOWN, "never")}"
        ).joinToString("\n")
    }

    fun show(activity: Activity) {
        val text = report(activity)
        AlertDialog.Builder(activity)
            .setTitle(R.string.diagnostics_title)
            .setMessage(text)
            .setPositiveButton(R.string.copy) { _, _ ->
                activity.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Quran Verse report", text))
                Toast.makeText(activity, R.string.copied, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.close, null)
            .show()
    }
}
