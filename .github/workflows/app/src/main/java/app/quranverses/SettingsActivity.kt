package app.quranverses

import android.app.Activity
import android.app.AlertDialog
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class SettingsActivity : Activity() {

    private lateinit var repo: VerseRepository
    private lateinit var look: Look

    private lateinit var previewBg: ImageView
    private lateinit var previewLights: AmbientLightView
    private lateinit var previewCard: View
    private lateinit var previewArabic: TextView
    private lateinit var previewTranslation: TextView
    private lateinit var previewReference: TextView
    private lateinit var themeRow: LinearLayout

    // Used while the person is away granting "Display over other apps".
    private var ignoreSwitchEvents = false
    private var pendingSwitch: Switch? = null
    private var pendingSetter: ((Boolean) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        NavBar.setup(this, NavBar.Tab.SETTINGS)

        repo = VerseRepository(this)
        look = Look(this)

        previewBg = findViewById(R.id.preview_bg)
        previewLights = findViewById(R.id.preview_lights)
        previewCard = findViewById(R.id.preview_card)
        previewArabic = findViewById(R.id.preview_arabic)
        previewTranslation = findViewById(R.id.preview_translation)
        previewReference = findViewById(R.id.preview_reference)
        themeRow = findViewById(R.id.theme_row)

        findViewById<Button>(R.id.choose_photo).setOnClickListener { pickPhoto() }

        buildThemeRow()
        setupFontSpinner(R.id.arabic_font_spinner, { look.arabicFont }) { look.arabicFont = it }
        setupFontSpinner(R.id.translation_font_spinner, { look.translationFont }) { look.translationFont = it }
        setupSlider(R.id.card_seek, R.id.card_value, look.cardAlpha) { look.cardAlpha = it }
        setupSlider(R.id.text_seek, R.id.text_value, look.textAlpha) { look.textAlpha = it }
        setupSlider(R.id.widget_seek, R.id.widget_value, look.widgetAlpha) { look.widgetAlpha = it }
        setupSlider(R.id.lights_seek, R.id.lights_value, look.lightLevel) { look.lightLevel = it }
        setupLanguage()
        setupAutoSwitch()
        setupUpdateOptions()
        findViewById<Button>(R.id.add_widget_button).setOnClickListener { addWidget() }
        findViewById<Button>(R.id.diagnostics_button).setOnClickListener { Diagnostics.show(this) }
        setupWallpaper()
        setupBackgroundHelpers()
        setupOverlaySwitch(R.id.lock_full_switch, { repo.lockScreenFull }) { repo.lockScreenFull = it }
        setupOverlaySwitch(R.id.popup_unlock_switch, { repo.popupOnUnlock }) { repo.popupOnUnlock = it }
        setupOverlaySwitch(R.id.popup_every_switch, { repo.popupEveryInterval }) { repo.popupEveryInterval = it }
        setupPopupSeconds()
        refreshPreview()
    }

    override fun onResume() {
        super.onResume()
        // Back from the system "Display over other apps" screen: finish turning the switch on.
        val toggle = pendingSwitch
        val setter = pendingSetter
        if (toggle != null && setter != null) {
            pendingSwitch = null
            pendingSetter = null
            if (Settings.canDrawOverlays(this)) {
                setter(true)
                ignoreSwitchEvents = true
                toggle.isChecked = true
                ignoreSwitchEvents = false
                ensureServiceOn()
            }
        }
    }

    // ---- full-screen verse ---------------------------------------------------------

    private fun setupOverlaySwitch(switchId: Int, isOn: () -> Boolean, setOn: (Boolean) -> Unit) {
        val toggle = findViewById<Switch>(switchId)
        // Show "on" only if the permission is still granted.
        toggle.isChecked = isOn() && Settings.canDrawOverlays(this)
        toggle.setOnCheckedChangeListener { button, checked ->
            if (ignoreSwitchEvents) return@setOnCheckedChangeListener
            if (!checked) {
                setOn(false)
                return@setOnCheckedChangeListener
            }
            if (Settings.canDrawOverlays(this)) {
                setOn(true)
                ensureServiceOn()
                return@setOnCheckedChangeListener
            }
            // Needs the permission first: send the person to the system screen, then finish in onResume.
            ignoreSwitchEvents = true
            button.isChecked = false
            ignoreSwitchEvents = false
            pendingSwitch = toggle
            pendingSetter = setOn
            Toast.makeText(this, R.string.overlay_permission_hint, Toast.LENGTH_LONG).show()
            try {
                startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                )
            } catch (e: Exception) {
                pendingSwitch = null
                pendingSetter = null
            }
        }
    }

    // ---- lock-screen wallpaper -------------------------------------------------------

    private fun setupWallpaper() {
        val toggle = findViewById<Switch>(R.id.wallpaper_switch)
        toggle.isChecked = repo.lockWallpaper
        toggle.setOnCheckedChangeListener { button, checked ->
            if (ignoreSwitchEvents) return@setOnCheckedChangeListener
            if (!checked) {
                repo.lockWallpaper = false
                Toast.makeText(this, R.string.wallpaper_off_hint, Toast.LENGTH_LONG).show()
                return@setOnCheckedChangeListener
            }
            // Never replace the person's picture without asking: put the switch back and show the question.
            ignoreSwitchEvents = true
            button.isChecked = false
            ignoreSwitchEvents = false
            if (!LockWallpaper.isAvailable(this)) {
                Toast.makeText(this, R.string.wallpaper_unavailable, Toast.LENGTH_LONG).show()
                return@setOnCheckedChangeListener
            }
            AlertDialog.Builder(this)
                .setTitle(R.string.wallpaper_confirm_title)
                .setMessage(R.string.wallpaper_confirm_message)
                .setPositiveButton(R.string.yes_replace) { _, _ ->
                    repo.lockWallpaper = true
                    ignoreSwitchEvents = true
                    toggle.isChecked = true
                    ignoreSwitchEvents = false
                    ensureServiceOn()
                    LockWallpaper.applyAsync(this)
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        val options = listOf(
            0 to getString(R.string.position_upper),
            1 to getString(R.string.position_middle),
            2 to getString(R.string.position_lower)
        )
        val spinner = findViewById<Spinner>(R.id.wallpaper_pos_spinner)
        spinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, options.map { it.second }
        )
        spinner.setSelection(repo.wallpaperPosition)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position != repo.wallpaperPosition) {
                    repo.wallpaperPosition = position
                    redrawLockWallpaper()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun setupBackgroundHelpers() {
        findViewById<Button>(R.id.battery_button).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (e: Exception) {
                Toast.makeText(this, R.string.widget_unsupported, Toast.LENGTH_SHORT).show()
            }
        }
        val fullScreen = findViewById<Button>(R.id.fs_perm_button)
        if (Build.VERSION.SDK_INT >= 34) {
            fullScreen.setOnClickListener {
                try {
                    startActivity(
                        Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName"))
                    )
                } catch (e: Exception) {
                    Toast.makeText(this, R.string.widget_unsupported, Toast.LENGTH_SHORT).show()
                }
            }
        } else {
            fullScreen.visibility = View.GONE
        }
    }

    /** The full-screen verse is drawn by the background service, so "auto-change" must be on. */
    private fun ensureServiceOn() {
        val auto = findViewById<Switch>(R.id.auto_switch)
        if (!auto.isChecked) auto.isChecked = true   // its listener saves the setting and starts the service
    }

    private fun setupPopupSeconds() {
        val options = listOf(
            0 to getString(R.string.popup_stay),
            5 to getString(R.string.seconds_fmt, 5),
            10 to getString(R.string.seconds_fmt, 10),
            20 to getString(R.string.seconds_fmt, 20),
            30 to getString(R.string.seconds_fmt, 30)
        )
        val spinner = findViewById<Spinner>(R.id.popup_seconds_spinner)
        spinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, options.map { it.second }
        )
        val index = options.indexOfFirst { it.first == repo.popupSeconds }
        spinner.setSelection(if (index >= 0) index else 2)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                repo.popupSeconds = options[position].first
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    // ---- preview ---------------------------------------------------------------

    private fun refreshPreview() {
        ThemeUi.applyVerseStyle(
            this, look, previewBg, previewCard, previewArabic, previewTranslation, previewReference
        )
        ThemeUi.applyLights(previewLights, look)
        val verse = repo.current() ?: SAMPLE
        previewArabic.text = verse.arabic
        previewReference.text = verse.reference
        val translation = verse.translation(repo.language)
        previewTranslation.text = translation ?: ""
        previewTranslation.visibility = if (translation == null) View.GONE else View.VISIBLE
    }

    /** Keep the lock-screen wallpaper in step with theme, font and opacity changes. */
    private fun redrawLockWallpaper() {
        if (repo.lockWallpaper) LockWallpaper.applyAsync(this)
    }

    private fun appearanceChanged() {
        redrawLockWallpaper()
        refreshPreview()
        QuranWidgetProvider.updateAll(applicationContext)
    }

    // ---- themes ----------------------------------------------------------------

    private fun buildThemeRow() {
        themeRow.removeAllViews()
        for (theme in Themes.all) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(6), dp(4), dp(6), dp(4))
            }
            val swatch = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(60), dp(60))
                gravity = Gravity.CENTER
                textSize = 11f
                setTextColor(Color.WHITE)
                text = if (theme.id == Themes.PHOTO) "Photo" else ""
                contentDescription = theme.name
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, theme.colors).apply {
                    shape = GradientDrawable.OVAL
                    if (theme.id == look.themeId) setStroke(dp(3), 0xFF0B5D4B.toInt())
                    else setStroke(dp(1), 0x33000000)
                }
                setOnClickListener { selectTheme(theme) }
            }
            val label = TextView(this).apply {
                text = theme.name
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.text_secondary))
            }
            item.addView(swatch)
            item.addView(label)
            themeRow.addView(item)
        }
    }

    private fun selectTheme(theme: AppTheme) {
        if (theme.id == Themes.PHOTO && !look.hasPhoto()) {
            pickPhoto()
            return
        }
        look.themeId = theme.id
        buildThemeRow()
        appearanceChanged()
    }

    private fun pickPhoto() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
        }
        startActivityForResult(intent, REQ_PHOTO)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != REQ_PHOTO || resultCode != RESULT_OK || uri == null) return
        val appContext = applicationContext
        Thread {
            val ok = PhotoStore.save(appContext, uri)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (ok) {
                    look.themeId = Themes.PHOTO
                    buildThemeRow()
                    appearanceChanged()
                } else {
                    Toast.makeText(this, R.string.photo_failed, Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
    }

    // ---- fonts, sliders --------------------------------------------------------

    private fun setupFontSpinner(
        spinnerId: Int, current: () -> String, onChosen: (String) -> Unit
    ) {
        val options = Fonts.options(this)
        val spinner = findViewById<Spinner>(spinnerId)
        spinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, options.map { it.second }
        )
        val index = options.indexOfFirst { it.first == current() }
        spinner.setSelection(if (index >= 0) index else 0)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val code = options[position].first
                if (code != current()) {
                    onChosen(code)
                    refreshPreview()
                    redrawLockWallpaper()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun setupSlider(seekId: Int, valueId: Int, initial: Int, onChanged: (Int) -> Unit) {
        val seek = findViewById<SeekBar>(seekId)
        val value = findViewById<TextView>(valueId)
        seek.progress = initial
        value.text = "$initial%"
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                onChanged(progress)
                value.text = "${progress.coerceAtLeast(bar.min)}%"
                refreshPreview()
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit

            override fun onStopTrackingTouch(bar: SeekBar) {
                QuranWidgetProvider.updateAll(applicationContext)
                redrawLockWallpaper()
            }
        })
    }

    // ---- translation + auto-change ---------------------------------------------

    private fun setupLanguage() {
        val spinner = findViewById<Spinner>(R.id.language_spinner)
        spinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, Languages.options.map { it.second }
        )
        val index = Languages.options.indexOfFirst { it.first == repo.language }
        spinner.setSelection(if (index >= 0) index else 0)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val code = Languages.options[position].first
                if (code != repo.language) {
                    repo.language = code
                    if (repo.autoUpdate) {
                        VerseService.start(this@SettingsActivity, VerseService.ACTION_REPUBLISH)
                    }
                    appearanceChanged()
                    // The verse on screen may not have this translation yet: download it.
                    val appContext = applicationContext
                    Thread {
                        VerseRepository(appContext).completeCurrent()
                        QuranWidgetProvider.updateAll(appContext)
                        if (VerseRepository(appContext).lockWallpaper) LockWallpaper.apply(appContext)
                        if (VerseRepository(appContext).autoUpdate) {
                            VerseService.start(appContext, VerseService.ACTION_REPUBLISH)
                        }
                    }.start()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun setupAutoSwitch() {
        val toggle = findViewById<Switch>(R.id.auto_switch)
        toggle.isChecked = repo.autoUpdate
        toggle.setOnCheckedChangeListener { _, checked ->
            repo.autoUpdate = checked
            if (checked) VerseService.start(this) else VerseService.stop(this)
        }
    }

    // ---- update frequency, widget ---------------------------------------------------

    private fun setupUpdateOptions() {
        val unlock = findViewById<Switch>(R.id.change_unlock_switch)
        unlock.isChecked = repo.changeOnUnlock
        unlock.setOnCheckedChangeListener { _, checked -> repo.changeOnUnlock = checked }

        val options = listOf(
            0 to getString(R.string.timer_off),
            5 to getString(R.string.minutes_fmt, 5),
            15 to getString(R.string.minutes_fmt, 15),
            30 to getString(R.string.minutes_fmt, 30),
            60 to getString(R.string.every_hour)
        )
        val spinner = findViewById<Spinner>(R.id.interval_spinner)
        spinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, options.map { it.second }
        )
        val index = options.indexOfFirst { it.first == repo.intervalMinutes }
        spinner.setSelection(if (index >= 0) index else 1)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val minutes = options[position].first
                if (minutes != repo.intervalMinutes) {
                    repo.intervalMinutes = minutes
                    if (repo.autoUpdate) {
                        VerseService.start(this@SettingsActivity, VerseService.ACTION_RESCHEDULE)
                    }
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }

    private fun addWidget() {
        val manager = getSystemService(AppWidgetManager::class.java)
        val supported = try {
            manager.isRequestPinAppWidgetSupported
        } catch (e: Exception) {
            false
        }
        if (supported) {
            manager.requestPinAppWidget(ComponentName(this, QuranWidgetProvider::class.java), null, null)
        } else {
            Toast.makeText(this, R.string.widget_unsupported, Toast.LENGTH_LONG).show()
        }
    }

    private fun dp(value: Int): Int = ThemeUi.dp(this, value).toInt()

    companion object {
        private const val REQ_PHOTO = 42

        private val SAMPLE = Verse(
            globalNumber = 0,
            surahNumber = 94,
            surahEnglish = "Ash-Sharh",
            ayahNumber = 6,
            arabic = "إِنَّ مَعَ ٱلْعُسْرِ يُسْرًا",
            translations = mapOf("en.sahih" to "Indeed, with hardship [will be] ease.")
        )
    }
}
