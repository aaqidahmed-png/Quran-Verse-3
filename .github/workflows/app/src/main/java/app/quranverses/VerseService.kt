package app.quranverses

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicInteger

/**
 * Keeps the verse fresh:
 *  - a new verse every time the phone is unlocked (ACTION_USER_PRESENT)
 *  - a new verse every 5 minutes
 * The verse is shown in an ongoing notification (visible on the lock screen),
 * on the home-screen widget, and, if the person turned it on, as a full-screen card
 * right after unlocking (and optionally every 5 minutes while the phone is in use).
 */
class VerseService : Service() {

    private lateinit var repo: VerseRepository
    private lateinit var overlay: VerseOverlay
    private val handler = Handler(Looper.getMainLooper())

    // Separate threads: a slow prefetch must never delay a verse change.
    private val refreshExecutor = Executors.newSingleThreadExecutor()
    private val prefetchExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var destroyed = false

    // Refreshes waiting or running; extra taps on "Next" during a slow download are dropped.
    private val pendingRefreshes = AtomicInteger(0)
    private var lastUnlockRefresh = 0L
    private var lastScreenOffRefresh = 0L
    private val wallpaperPending = AtomicInteger(0)
    private val wallpaperExecutor = Executors.newSingleThreadExecutor()

    private val ticker = object : Runnable {
        override fun run() {
            refreshVerse(popup = repo.popupEveryInterval && phoneInUse())
            val minutes = repo.intervalMinutes
            if (minutes > 0) handler.postDelayed(this, minutes * 60_000L)
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    // A full-screen verse left open must not wait there for the next unlock.
                    overlay.dismiss()
                    // Lock-screen mode: get the next verse ready now, so it is already there when the screen wakes.
                    if (repo.lockScreenFull || repo.lockWallpaper) {
                        if (repo.lockScreenFull) addAnchor()
                        // Switching the screen on and off quickly must not use up verses.
                        val now = SystemClock.elapsedRealtime()
                        if (repo.changeOnUnlock && now - lastScreenOffRefresh > MIN_SCREEN_OFF_GAP_MS) {
                            lastScreenOffRefresh = now
                            refreshVerse()
                        }
                    }
                    return
                }
                Intent.ACTION_SCREEN_ON -> {
                    if (repo.lockScreenFull) showLockScreenVerse()
                    return
                }
            }
            if (intent.action != Intent.ACTION_USER_PRESENT) return
            // In lock-screen modes the verse already changed when the screen went off.
            if (repo.lockScreenFull || repo.lockWallpaper) {
                restartTimer()
                return
            }
            // Ignore a burst of unlocks (e.g. fingerprint retries) within two seconds.
            val now = SystemClock.elapsedRealtime()
            if (now - lastUnlockRefresh < MIN_UNLOCK_GAP_MS) return
            lastUnlockRefresh = now
            if (repo.changeOnUnlock) {
                refreshVerse(popup = repo.popupOnUnlock)
            } else if (repo.popupOnUnlock) {
                overlay.show(repo.popupSeconds)      // same verse, shown big
            }
            restartTimer()
        }
    }

    override fun onCreate() {
        super.onCreate()
        running = true
        repo = VerseRepository(this)
        overlay = VerseOverlay(this) {
            refreshVerse()
            restartTimer()
            overlay.restartAutoClose(repo.popupSeconds)
        }
        createChannel()

        val notification = buildNotification(repo.current())
        if (Build.VERSION.SDK_INT >= 34) {
            ServiceCompat.startForeground(
                this, NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        if (repo.lockScreenFull) addAnchor()
        if (repo.current() == null) refreshVerse()
        updateWallpaper()
        schedulePrefetch(10)
        restartTimer()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_REFRESH -> {
                refreshVerse()
                restartTimer()
            }
            ACTION_REPUBLISH -> publish(repo.current())
            ACTION_RESCHEDULE -> restartTimer()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        destroyed = true
        overlay.dismiss()
        removeAnchor()
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(screenReceiver) }
        refreshExecutor.shutdown()
        prefetchExecutor.shutdown()
        wallpaperExecutor.shutdown()
        // Remove the notification, even if a late update slipped in.
        stopForeground(STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun restartTimer() {
        handler.removeCallbacks(ticker)
        val minutes = repo.intervalMinutes
        if (minutes > 0) handler.postDelayed(ticker, minutes * 60_000L)
    }

    /**
     * Open the full-screen verse page over the lock screen. Starting a page from the background is only
     * allowed for apps with "Display over other apps" (Android 15 also wants a window on screen,
     * which is what the invisible one-pixel anchor is for).
     */
    private fun showLockScreenVerse() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) return          // no lock screen to show it on
        if (!Settings.canDrawOverlays(this)) {
            Diagnostics.note(this, Diagnostics.KEY_LOCK_REQUESTED, "not allowed: Display over other apps is off")
            return
        }
        addAnchor()
        try {
            startActivity(
                Intent(this, LockVerseActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            )
            Diagnostics.note(this, Diagnostics.KEY_LOCK_REQUESTED, "asked Android to open the page")
            // Android may silently ignore a page started from the background: check, and try the backup.
            handler.postDelayed({ checkLockPageOpened() }, LOCK_PAGE_WAIT_MS)
        } catch (e: Exception) {
            // Phone refused: the notification still shows the verse.
            Diagnostics.note(this, Diagnostics.KEY_LOCK_REQUESTED, "refused: ${e.javaClass.simpleName}")
        }
    }

    private fun checkLockPageOpened() {
        if (destroyed || LockVerseActivity.showing) return
        val power = getSystemService(PowerManager::class.java)
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!power.isInteractive || !keyguard.isKeyguardLocked) return

        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 34 && !nm.canUseFullScreenIntent()) {
            Diagnostics.note(
                this, Diagnostics.KEY_LOCK_REQUESTED,
                "page did not open and full-screen notifications are not allowed (Settings > Allow full-screen notifications)"
            )
            return
        }
        // Backup: a full-screen notification is the official way for an app to take over the lock screen.
        val channel = NotificationChannel(
            FS_CHANNEL_ID, getString(R.string.fs_channel_name), NotificationManager.IMPORTANCE_HIGH
        ).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(channel)
        val open = PendingIntent.getActivity(
            this, 2,
            Intent(this, LockVerseActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(this, FS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_quran)
            .setContentTitle(repo.current()?.reference ?: getString(R.string.app_name))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setFullScreenIntent(open, true)
            .setContentIntent(open)
            .setAutoCancel(true)
            .setSilent(true)
            .setTimeoutAfter(15_000)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
        nm.notify(FS_NOTIFICATION_ID, notification)
        Diagnostics.note(this, Diagnostics.KEY_LOCK_REQUESTED, "page did not open; tried a full-screen notification")
    }

    /** Redraw the lock-screen wallpaper (one queued redraw is enough: it uses the newest verse). */
    private fun updateWallpaper() {
        if (destroyed || !repo.lockWallpaper) return
        if (wallpaperPending.getAndSet(1) == 1) return
        try {
            wallpaperExecutor.execute {
                wallpaperPending.set(0)
                LockWallpaper.apply(applicationContext)
            }
        } catch (e: RejectedExecutionException) {
            wallpaperPending.set(0)
        }
    }

    private var anchor: View? = null

    private fun addAnchor() {
        if (anchor != null || !Settings.canDrawOverlays(this)) return
        val view = View(this)
        val params = WindowManager.LayoutParams(
            1, 1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.START or Gravity.TOP }
        try {
            getSystemService(WindowManager::class.java).addView(view, params)
            anchor = view
        } catch (e: Exception) {
            // Not allowed right now; the page may still open.
        }
    }

    private fun removeAnchor() {
        val view = anchor ?: return
        anchor = null
        try {
            getSystemService(WindowManager::class.java).removeView(view)
        } catch (e: Exception) {
            // Already gone.
        }
    }

    /** Screen on and not showing the lock screen. */
    private fun phoneInUse(): Boolean {
        val power = getSystemService(PowerManager::class.java)
        val keyguard = getSystemService(KeyguardManager::class.java)
        return power.isInteractive && !keyguard.isKeyguardLocked
    }

    /**
     * Move to the next verse. With [popup] the full-screen card is shown as soon as the new
     * verse is ready, or after a short wait if the network is slow (it then updates in place).
     */
    private fun refreshVerse(popup: Boolean = false) {
        if (destroyed) return
        val once = if (popup) PopupOnce() else null
        // Too many waiting already (slow network, many taps): show what we have instead of queueing more.
        if (pendingRefreshes.incrementAndGet() > MAX_PENDING_REFRESHES) {
            pendingRefreshes.decrementAndGet()
            once?.show()
            return
        }
        if (once != null) handler.postDelayed({ once.show() }, POPUP_MAX_WAIT_MS)
        try {
            refreshExecutor.execute {
                try {
                    val verse = repo.refresh()
                    if (!destroyed) {
                        handler.post {
                            if (!destroyed) {
                                publish(verse)
                                once?.show()
                            }
                        }
                        schedulePrefetch(3)
                    }
                } finally {
                    pendingRefreshes.decrementAndGet()
                }
            }
        } catch (e: RejectedExecutionException) {
            pendingRefreshes.decrementAndGet()   // Service is shutting down.
        }
    }

    /** Shows the popup at most once per request (whichever of "ready" or "timeout" comes first). */
    private inner class PopupOnce {
        private var done = false
        fun show() {
            if (done || destroyed) return
            done = true
            // The screen may have been switched off again while the verse was loading.
            if (!getSystemService(PowerManager::class.java).isInteractive) return
            overlay.show(repo.popupSeconds)
        }
    }

    private fun schedulePrefetch(count: Int) {
        if (destroyed) return
        try {
            prefetchExecutor.execute { runCatching { repo.prefetchUpcoming(count) } }
        } catch (e: RejectedExecutionException) {
            // Service is shutting down.
        }
    }

    private fun publish(verse: Verse?) {
        if (destroyed) return
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(verse))
        QuranWidgetProvider.updateAll(this)
        if (overlay.isShowing()) overlay.update()
        updateWallpaper()
    }

    private fun buildNotification(verse: Verse?): Notification {
        val title = verse?.reference ?: getString(R.string.app_name)
        val arabic = verse?.arabic ?: getString(R.string.no_verse_yet)
        val translation = verse?.translation(repo.language)
        val full = if (translation != null) "$arabic\n\n$translation" else arabic

        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), flags)
        val next = PendingIntent.getService(
            this, 1,
            Intent(this, VerseService::class.java).setAction(ACTION_REFRESH),
            flags
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_quran)
            .setContentTitle(title)
            .setContentText(arabic)
            .setStyle(NotificationCompat.BigTextStyle().bigText(full))
            .setContentIntent(open)
            .addAction(0, getString(R.string.next_verse), next)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        const val ACTION_REFRESH = "app.quranverses.action.REFRESH"
        const val ACTION_REPUBLISH = "app.quranverses.action.REPUBLISH"
        const val ACTION_RESCHEDULE = "app.quranverses.action.RESCHEDULE"

        /** True while the service is alive (shown in the diagnostics report). */
        @Volatile
        var running = false

        private const val CHANNEL_ID = "verse"
        private const val NOTIFICATION_ID = 1
        const val FS_NOTIFICATION_ID = 2
        private const val FS_CHANNEL_ID = "lockpage"
        private const val MIN_SCREEN_OFF_GAP_MS = 5000L
        private const val LOCK_PAGE_WAIT_MS = 1500L
        private const val MIN_UNLOCK_GAP_MS = 2000L
        private const val POPUP_MAX_WAIT_MS = 2500L
        private const val MAX_PENDING_REFRESHES = 2

        /**
         * Start the service. Android 12+ can refuse to start a foreground service from the
         * background; that must never crash the app, so failures are swallowed and reported.
         */
        fun start(context: Context, action: String? = null): Boolean = try {
            ContextCompat.startForegroundService(
                context, Intent(context, VerseService::class.java).setAction(action)
            )
            true
        } catch (e: Exception) {
            false
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, VerseService::class.java))
        }
    }
}
