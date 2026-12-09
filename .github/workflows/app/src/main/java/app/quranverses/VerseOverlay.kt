package app.quranverses

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A full-screen verse card drawn over whatever is on screen (needs the
 * "Display over other apps" permission). Tap anywhere, or the Close button, to dismiss;
 * it can also close itself after a few seconds.
 *
 * All methods must be called on the main thread.
 */
class VerseOverlay(private val context: Context, private val onNext: () -> Unit) {

    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var root: View? = null
    private val autoClose = Runnable { dismiss() }

    fun isShowing(): Boolean = root != null

    /** Show the card (or refresh it if already showing). Returns false if it can't be shown. */
    fun show(autoCloseSeconds: Int): Boolean {
        if (!Settings.canDrawOverlays(context)) return false

        if (root == null) {
            val themed = ContextThemeWrapper(context, R.style.Theme_QuranVerses)
            val view = LayoutInflater.from(themed).inflate(R.layout.overlay_verse, null)

            view.setOnClickListener { dismiss() }
            view.findViewById<Button>(R.id.overlay_close).setOnClickListener { dismiss() }
            view.findViewById<Button>(R.id.overlay_next).setOnClickListener { onNext() }

            val content = view.findViewById<LinearLayout>(R.id.overlay_content)
            content.setPadding(
                content.paddingLeft, content.paddingTop + systemBarHeight("status_bar_height"),
                content.paddingRight, content.paddingBottom + systemBarHeight("navigation_bar_height")
            )

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            if (Build.VERSION.SDK_INT >= 28) {
                params.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            try {
                windowManager.addView(view, params)
            } catch (e: Exception) {
                return false
            }
            root = view
        }

        update()
        restartAutoClose(autoCloseSeconds)
        return true
    }

    /** Re-draw with the current verse and appearance settings. */
    fun update() {
        val view = root ?: return
        val repo = VerseRepository(context)
        val look = Look(context)
        val theme = look.theme
        val verse = repo.current()

        val arabic = view.findViewById<TextView>(R.id.overlay_arabic)
        val translation = view.findViewById<TextView>(R.id.overlay_translation)
        val reference = view.findViewById<TextView>(R.id.overlay_reference)

        ThemeUi.applyVerseStyle(
            context, look,
            view.findViewById<ImageView>(R.id.overlay_bg),
            view.findViewById<View>(R.id.overlay_card),
            arabic, translation, reference
        )
        ThemeUi.applyLights(view.findViewById(R.id.overlay_lights), look)
        ThemeUi.stylePill(context, view.findViewById(R.id.overlay_next), theme)
        ThemeUi.stylePill(context, view.findViewById(R.id.overlay_close), theme)

        if (verse == null) {
            arabic.text = context.getString(R.string.no_verse_yet)
            translation.visibility = View.GONE
            reference.text = ""
            return
        }
        arabic.text = verse.arabic
        reference.text = verse.reference
        val text = verse.translation(repo.language)
        translation.text = text ?: ""
        translation.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    fun restartAutoClose(seconds: Int) {
        handler.removeCallbacks(autoClose)
        if (root != null && seconds > 0) handler.postDelayed(autoClose, seconds * 1000L)
    }

    fun dismiss() {
        handler.removeCallbacks(autoClose)
        val view = root ?: return
        root = null
        try {
            windowManager.removeView(view)
        } catch (e: Exception) {
            // Already gone.
        }
    }

    private fun systemBarHeight(name: String): Int {
        val id = context.resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) context.resources.getDimensionPixelSize(id) else 0
    }
}
