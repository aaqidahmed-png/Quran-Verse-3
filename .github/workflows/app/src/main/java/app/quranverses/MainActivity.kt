package app.quranverses

import android.Manifest
import android.app.Activity
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

class MainActivity : Activity() {

    private companion object {
        const val KEY_ASKED_NOTIFICATIONS = "asked_notifications"
    }

    private lateinit var repo: VerseRepository
    private lateinit var look: Look
    private lateinit var prefs: SharedPreferences

    private lateinit var backgroundView: ImageView
    private lateinit var cardView: View
    private lateinit var arabicView: TextView
    private lateinit var translationView: TextView
    private lateinit var referenceView: TextView
    private lateinit var progressView: TextView
    private lateinit var lightsView: AmbientLightView
    private lateinit var glow: GlowPulse
    private var shownNumber = -1
    private lateinit var nextButton: Button
    private lateinit var favButton: Button
    private lateinit var shareButton: Button
    private lateinit var learnButton: Button

    // Keep a strong reference: SharedPreferences only holds listeners weakly.
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        runOnUiThread { render() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        repo = VerseRepository(this)
        look = Look(this)
        prefs = getSharedPreferences(VerseRepository.PREFS, MODE_PRIVATE)

        backgroundView = findViewById(R.id.main_bg)
        cardView = findViewById(R.id.verse_card)
        arabicView = findViewById(R.id.verse_arabic)
        translationView = findViewById(R.id.verse_translation)
        referenceView = findViewById(R.id.verse_reference)
        progressView = findViewById(R.id.verse_progress)
        nextButton = findViewById(R.id.next_button)
        lightsView = findViewById(R.id.main_lights)
        glow = GlowPulse(cardView)
        favButton = findViewById(R.id.fav_button)
        shareButton = findViewById(R.id.share_button)
        learnButton = findViewById(R.id.learn_button)

        // Draw behind the status bar, so the background fills the whole screen.
        window.statusBarColor = Color.TRANSPARENT
        val content = findViewById<LinearLayout>(R.id.main_content)
        content.setPadding(
            content.paddingLeft, content.paddingTop + statusBarHeight(),
            content.paddingRight, content.paddingBottom
        )
        // Offline and nothing saved yet: say so instead of showing an endless "loading".
        if (repo.current() == null) arabicView.text = getString(R.string.no_verse_yet)

        nextButton.setOnClickListener { nextVerse() }
        favButton.setOnClickListener { repo.current()?.let { VerseActions.toggleFavorite(this, it); render() } }
        shareButton.setOnClickListener { repo.current()?.let { VerseActions.share(this, it, repo.language) } }
        learnButton.setOnClickListener { repo.current()?.let { VerseActions.memorise(this, it) } }
        NavBar.setup(this, NavBar.Tab.TODAY)

        if (repo.autoUpdate) VerseService.start(this)
        requestNotificationPermission()
        render()
    }

    override fun onStart() {
        super.onStart()
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        render()
    }

    // Swipe the verse sideways to get the next one; every touch sends a ring of light out.
    private val swipe by lazy {
        GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(
                e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float
            ): Boolean {
                if (abs(velocityX) > 1400 && abs(velocityX) > 2 * abs(velocityY)) {
                    ThemeUi.nudge(cardView, if (velocityX < 0) -1 else 1)
                    nextVerse()
                    return true
                }
                return false
            }
        })
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) lightsView.burst(ev.x, ev.y)
        swipe.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onStop() {
        glow.stop()
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        super.onStop()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Re-post the notification now that it is allowed to appear.
        if (repo.autoUpdate) VerseService.start(this, VerseService.ACTION_REPUBLISH)
    }

    private fun nextVerse() {
        if (repo.autoUpdate) {
            VerseService.start(this, VerseService.ACTION_REFRESH)
        } else {
            val appContext = applicationContext
            Thread {
                repo.refresh()
                QuranWidgetProvider.updateAll(appContext)
            }.start()
        }
    }

    /** Ask once only; asking on every launch would nag someone who said no. */
    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) return
        if (prefs.getBoolean(KEY_ASKED_NOTIFICATIONS, false)) return
        prefs.edit().putBoolean(KEY_ASKED_NOTIFICATIONS, true).apply()
        requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    private fun statusBarHeight(): Int {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private fun render() {
        val theme = look.theme

        ThemeUi.applyVerseStyle(
            this, look, backgroundView, cardView, arabicView, translationView, referenceView
        )
        progressView.setTextColor(ThemeUi.withAlpha(theme.secondary, look.textAlpha))
        ThemeUi.applyLights(lightsView, look)
        glow.update(look)
        findViewById<TextView>(R.id.credit_text).setTextColor(ThemeUi.withAlpha(theme.secondary, look.textAlpha))
        ThemeUi.stylePill(this, nextButton, theme)
        ThemeUi.stylePill(this, favButton, theme)
        ThemeUi.stylePill(this, shareButton, theme)
        ThemeUi.stylePill(this, learnButton, theme)

        var flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
        if (theme.light) flags = flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        window.decorView.systemUiVisibility = flags

        progressView.text = getString(
            R.string.progress_fmt, repo.progress(), VerseRepository.TOTAL_AYAHS
        )

        val verse = repo.current()
        if (verse == null) {
            arabicView.text = getString(R.string.no_verse_yet)
            translationView.visibility = View.GONE
            referenceView.text = ""
            return
        }
        arabicView.text = verse.arabic
        referenceView.text = verse.reference
        val translation = verse.translation(repo.language)
        translationView.text = translation ?: ""
        translationView.visibility = if (translation == null) View.GONE else View.VISIBLE

        favButton.setText(
            if (Favorites.contains(this, verse.globalNumber)) R.string.saved else R.string.save
        )
        if (shownNumber != -1 && verse.globalNumber != shownNumber) ThemeUi.enter(cardView)
        shownNumber = verse.globalNumber
    }
}
