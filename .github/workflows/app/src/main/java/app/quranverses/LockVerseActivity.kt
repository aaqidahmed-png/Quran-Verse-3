package app.quranverses

import android.app.Activity
import android.app.KeyguardManager
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import kotlin.math.abs

/**
 * The verse as a full-screen page drawn over the lock screen whenever the screen wakes up.
 * "Next verse" changes it; "Unlock" asks Android to show the normal PIN / fingerprint prompt.
 * It closes itself when the phone is unlocked or the screen turns off.
 */
class LockVerseActivity : Activity() {

    private lateinit var repo: VerseRepository
    private lateinit var look: Look
    private lateinit var prefs: SharedPreferences

    private lateinit var background: ImageView
    private lateinit var card: View
    private lateinit var arabic: TextView
    private lateinit var translation: TextView
    private lateinit var reference: TextView
    private lateinit var lights: AmbientLightView
    private lateinit var glow: GlowPulse
    private var shownNumber = -1
    private lateinit var nextButton: Button
    private lateinit var unlockButton: Button

    // Keep a strong reference: SharedPreferences only holds listeners weakly.
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        runOnUiThread { render() }
    }

    private val closeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            finish()
        }
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Allowed to appear above the lock screen.
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
        } else {
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        }
        setContentView(R.layout.overlay_verse)

        repo = VerseRepository(this)
        look = Look(this)
        prefs = getSharedPreferences(VerseRepository.PREFS, MODE_PRIVATE)

        background = findViewById(R.id.overlay_bg)
        card = findViewById(R.id.overlay_card)
        arabic = findViewById(R.id.overlay_arabic)
        translation = findViewById(R.id.overlay_translation)
        reference = findViewById(R.id.overlay_reference)
        lights = findViewById(R.id.overlay_lights)
        glow = GlowPulse(card)
        nextButton = findViewById(R.id.overlay_next)
        unlockButton = findViewById(R.id.overlay_close)
        unlockButton.setText(R.string.unlock)

        // Draw behind the status bar so the background fills the screen.
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        val content = findViewById<LinearLayout>(R.id.overlay_content)
        content.setPadding(
            content.paddingLeft, content.paddingTop + statusBarHeight(),
            content.paddingRight, content.paddingBottom
        )

        showing = true
        getSystemService(NotificationManager::class.java).cancel(VerseService.FS_NOTIFICATION_ID)
        Diagnostics.note(this, Diagnostics.KEY_LOCK_SHOWN, "page opened")
        nextButton.setOnClickListener { nextVerse() }
        unlockButton.setOnClickListener { unlock() }

        // Leave when the screen turns off or the phone gets unlocked.
        ContextCompat.registerReceiver(
            this,
            closeReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        render()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        render()
    }

    override fun onStart() {
        super.onStart()
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        render()
    }

    private val swipe by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float
            ): Boolean {
                if (abs(velocityX) > 1400 && abs(velocityX) > 2 * abs(velocityY)) {
                    ThemeUi.nudge(card, if (velocityX < 0) -1 else 1)
                    nextVerse()
                    return true
                }
                return false
            }
        })
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) lights.burst(ev.x, ev.y)
        swipe.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onStop() {
        glow.stop()
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        super.onStop()
    }

    override fun onDestroy() {
        showing = false
        runCatching { unregisterReceiver(closeReceiver) }
        super.onDestroy()
    }

    private fun nextVerse() {
        // The service does the work (and keeps the notification and widget in step).
        if (!VerseService.start(this, VerseService.ACTION_REFRESH)) {
            val appContext = applicationContext
            Thread {
                repo.refresh()
                QuranWidgetProvider.updateAll(appContext)
            }.start()
        }
    }

    private fun unlock() {
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) {
            finish()
            return
        }
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() {
                finish()
            }
        })
    }

    companion object {
        /** True while the page is on screen; the service checks this to see if Android opened it. */
        @Volatile
        var showing = false
    }

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private fun render() {
        val theme = look.theme
        ThemeUi.applyVerseStyle(this, look, background, card, arabic, translation, reference)
        ThemeUi.applyLights(lights, look)
        glow.update(look)
        ThemeUi.stylePill(this, nextButton, theme)
        ThemeUi.stylePill(this, unlockButton, theme)

        var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        if (theme.light) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        window.decorView.systemUiVisibility = flags

        val verse = repo.current()
        if (verse == null) {
            arabic.text = getString(R.string.no_verse_yet)
            translation.visibility = View.GONE
            reference.text = ""
            return
        }
        arabic.text = verse.arabic
        reference.text = verse.reference
        val text = verse.translation(repo.language)
        translation.text = text ?: ""
        translation.visibility = if (text == null) View.GONE else View.VISIBLE

        if (shownNumber != -1 && verse.globalNumber != shownNumber) ThemeUi.enter(card)
        shownNumber = verse.globalNumber
    }
}
