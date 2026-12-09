package app.quranverses

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.ExifInterface
import android.net.Uri
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import java.io.File
import java.io.FileOutputStream

/** A colour theme. [colors] is a top-to-bottom gradient for the background. */
class AppTheme(
    val id: String,
    val name: String,
    val colors: IntArray,
    val light: Boolean,       // light background: use dark status-bar icons
    val text: Int,
    val secondary: Int,
    val accent: Int,
    val onAccent: Int,
    val card: Int             // colour of the panel behind the verse
)

object Themes {
    const val PHOTO = "photo"
    const val DEFAULT = "emerald"

    val all: List<AppTheme> = listOf(
        AppTheme(
            "emerald", "Emerald",
            intArrayOf(0xFFFBF7EE.toInt(), 0xFFEDE5D0.toInt()),
            true, 0xFF1F2933.toInt(), 0xFF52606D.toInt(),
            0xFF0B5D4B.toInt(), Color.WHITE, Color.WHITE
        ),
        AppTheme(
            "aurora", "Night aurora",
            intArrayOf(0xFF1B1646.toInt(), 0xFF24408E.toInt(), 0xFF0F9D8A.toInt()),
            false, Color.WHITE, 0xFFD6E4F5.toInt(),
            0xFF2DD4BF.toInt(), 0xFF04201C.toInt(), Color.BLACK
        ),
        AppTheme(
            "dusk", "Mountain dusk",
            intArrayOf(0xFF9A7B6B.toInt(), 0xFF4A3534.toInt(), 0xFF1C1A24.toInt()),
            false, Color.WHITE, 0xFFEBDCD3.toInt(),
            0xFFF2A65A.toInt(), 0xFF2A1A0E.toInt(), Color.BLACK
        ),
        AppTheme(
            "sunset", "Sea sunset",
            intArrayOf(0xFFF7E4DB.toInt(), 0xFFEBA99D.toInt(), 0xFFB48BA9.toInt()),
            true, 0xFF2B1F33.toInt(), 0xFF4A3A55.toInt(),
            0xFF5B3A6E.toInt(), Color.WHITE, Color.WHITE
        ),
        AppTheme(
            "midnight", "Midnight",
            intArrayOf(0xFF0F1419.toInt(), 0xFF1B2735.toInt()),
            false, 0xFFF3F4F6.toInt(), 0xFF9AA5B1.toInt(),
            0xFFF2C94C.toInt(), 0xFF1F1A05.toInt(), Color.BLACK
        ),
        AppTheme(
            PHOTO, "My photo",
            intArrayOf(0xFF2B2B2B.toInt(), 0xFF111111.toInt()),
            false, Color.WHITE, 0xFFE5E7EB.toInt(),
            Color.WHITE, 0xFF111111.toInt(), Color.BLACK
        )
    )

    fun byId(id: String): AppTheme = all.firstOrNull { it.id == id } ?: all.first()
}

/** The person's appearance choices, kept in the same preferences file as the verse. */
class Look(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(VerseRepository.PREFS, Context.MODE_PRIVATE)

    var themeId: String
        get() = prefs.getString("theme", Themes.DEFAULT) ?: Themes.DEFAULT
        set(v) { prefs.edit().putString("theme", v).apply() }

    var arabicFont: String
        get() = prefs.getString("font_arabic", "default") ?: "default"
        set(v) { prefs.edit().putString("font_arabic", v).apply() }

    var translationFont: String
        get() = prefs.getString("font_translation", "default") ?: "default"
        set(v) { prefs.edit().putString("font_translation", v).apply() }

    /** Opacity (percent) of the panel behind the verse. */
    var cardAlpha: Int
        get() = prefs.getInt("card_alpha", 60).coerceIn(0, 100)
        set(v) { prefs.edit().putInt("card_alpha", v.coerceIn(0, 100)).apply() }

    /** Opacity (percent) of the verse text. Never below 20% so the text can't vanish. */
    var textAlpha: Int
        get() = prefs.getInt("text_alpha", 100).coerceIn(20, 100)
        set(v) { prefs.edit().putInt("text_alpha", v.coerceIn(20, 100)).apply() }

    /** Opacity (percent) of the home-screen widget background. */
    var widgetAlpha: Int
        get() = prefs.getInt("widget_alpha", 100).coerceIn(0, 100)
        set(v) { prefs.edit().putInt("widget_alpha", v.coerceIn(0, 100)).apply() }

    /** Brightness (percent) of the animated lights and glow. 0 = off. */
    var lightLevel: Int
        get() = prefs.getInt("light_level", 60).coerceIn(0, 100)
        set(v) { prefs.edit().putInt("light_level", v.coerceIn(0, 100)).apply() }

    val theme: AppTheme get() = Themes.byId(themeId)

    val photoFile: File get() = File(appContext.filesDir, "background.jpg")
    fun hasPhoto(): Boolean = photoFile.exists()
}

/** Font choices: a few built-in families plus any .ttf/.otf placed in assets/fonts. */
object Fonts {
    fun options(context: Context): List<Pair<String, String>> {
        val list = mutableListOf(
            "default" to "System default",
            "serif" to "Serif",
            "sans" to "Sans-serif",
            "sans-medium" to "Sans-serif medium",
            "casual" to "Casual",
            "cursive" to "Cursive"
        )
        val files: Array<String> = (try {
            context.assets.list("fonts")
        } catch (e: Exception) {
            null
        }) ?: emptyArray()
        files.filter { it.endsWith(".ttf", true) || it.endsWith(".otf", true) }
            .sorted()
            .forEach {
                list.add("asset:$it" to it.substringBeforeLast('.').replace('_', ' ').replace('-', ' '))
            }
        return list
    }
}

/** Photo chosen from the gallery, saved inside the app. */
object PhotoStore {
    fun save(context: Context, uri: Uri): Boolean {
        // Throwable, not Exception: a huge picture can throw OutOfMemoryError, which must not crash the app.
        return try {
            val resolver = context.contentResolver

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val raw = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                ?: return false

            val degrees = resolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
                )) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f

            val bitmap = if (degrees != 0f) {
                val m = Matrix().apply { postRotate(degrees) }
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            } else raw

            // Write to a temp file first, so a failure can't leave a half-written background.
            val target = Look(context).photoFile
            val temp = File(target.parentFile, "background.tmp")
            val written = FileOutputStream(temp).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            if (!written || !temp.renameTo(target)) {
                temp.delete()
                return false
            }
            true
        } catch (e: Throwable) {
            false
        }
    }
}

/** Applies a theme, fonts and opacity to views, and draws the widget background. */
object ThemeUi {

    private val fontCache = HashMap<String, Typeface>()
    private var photoKey = -1L
    private var photoBitmap: Bitmap? = null

    fun dp(context: Context, value: Int): Float = value * context.resources.displayMetrics.density

    fun withAlpha(color: Int, percent: Int): Int =
        (color and 0x00FFFFFF) or ((percent.coerceIn(0, 100) * 255 / 100) shl 24)

    fun typeface(context: Context, id: String): Typeface = synchronized(fontCache) {
        fontCache.getOrPut(id) { createTypeface(context, id) }
    }

    private fun createTypeface(context: Context, id: String): Typeface = when {
        id == "serif" -> Typeface.SERIF
        id == "sans" -> Typeface.SANS_SERIF
        id == "sans-medium" -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        id == "casual" -> Typeface.create("casual", Typeface.NORMAL)
        id == "cursive" -> Typeface.create("cursive", Typeface.NORMAL)
        id.startsWith("asset:") -> try {
            Typeface.createFromAsset(context.assets, "fonts/" + id.removePrefix("asset:"))
        } catch (e: Exception) {
            Typeface.DEFAULT
        }
        else -> Typeface.DEFAULT
    }

    @Synchronized
    fun photo(look: Look): Bitmap? {
        val file = look.photoFile
        if (!file.exists()) return null
        if (photoBitmap == null || file.lastModified() != photoKey) {
            photoBitmap = try {
                BitmapFactory.decodeFile(file.path)
            } catch (e: Throwable) {
                null   // unreadable or too big: fall back to the theme's gradient
            }
            photoKey = file.lastModified()
        }
        return photoBitmap
    }

    fun gradient(theme: AppTheme): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, theme.colors)

    fun applyBackground(view: ImageView, look: Look) {
        val theme = look.theme
        view.scaleType = ImageView.ScaleType.CENTER_CROP
        val picture = if (theme.id == Themes.PHOTO) photo(look) else null
        if (picture != null) {
            view.setImageBitmap(picture)
            view.setColorFilter(0x59000000, PorterDuff.Mode.SRC_ATOP)   // soften the photo a little
        } else {
            view.clearColorFilter()
            view.setImageDrawable(gradient(theme))
        }
    }

    /** Background, verse panel, text colours/opacity and fonts, in one go. */
    fun applyVerseStyle(
        context: Context, look: Look,
        background: ImageView, card: View,
        arabic: TextView, translation: TextView, reference: TextView
    ) {
        val theme = look.theme
        applyBackground(background, look)

        card.background = GradientDrawable().apply {
            cornerRadius = dp(context, 20)
            setColor(withAlpha(theme.card, look.cardAlpha))
            // Thin accent edge; the glow animation brightens and dims it.
            setStroke(dp(context, 2).toInt(), withAlpha(theme.accent, if (look.lightLevel > 0) 25 else 0))
        }

        arabic.setTextColor(withAlpha(theme.text, look.textAlpha))
        translation.setTextColor(withAlpha(theme.text, look.textAlpha))
        reference.setTextColor(withAlpha(theme.secondary, look.textAlpha))

        arabic.typeface = typeface(context, look.arabicFont)
        translation.typeface = typeface(context, look.translationFont)
        reference.typeface = typeface(context, look.translationFont)
    }

    fun applyLights(view: AmbientLightView, look: Look) =
        view.configure(look.theme.accent, look.lightLevel)

    /** A new verse arrives: it fades and rises into place. */
    fun enter(card: View) {
        card.animate().cancel()
        card.translationX = 0f
        card.alpha = 0f
        card.translationY = dp(card.context, 24)
        card.animate().alpha(1f).translationY(0f).setDuration(380).start()
    }

    /** A small sideways kick when the verse is swiped. */
    fun nudge(card: View, direction: Int) {
        card.animate().cancel()
        card.animate().translationX(dp(card.context, 36) * direction).setDuration(110)
            .withEndAction { card.animate().translationX(0f).setDuration(180).start() }
            .start()
    }

    fun stylePill(context: Context, button: Button, theme: AppTheme) {
        button.background = GradientDrawable().apply {
            cornerRadius = dp(context, 100)
            setColor(theme.accent)
        }
        button.setTextColor(theme.onAccent)
    }

    private var widgetKey = ""
    private var widgetBitmap: Bitmap? = null

    /** Rounded background picture for the widget, drawn at the widget opacity (cached between updates). */
    @Synchronized
    fun widgetBackground(look: Look): Bitmap {
        val key = "${look.themeId}|${look.widgetAlpha}|${look.photoFile.lastModified()}"
        widgetBitmap?.let { if (key == widgetKey) return it }
        val bitmap = drawWidgetBackground(look)
        widgetKey = key
        widgetBitmap = bitmap
        return bitmap
    }

    private fun drawWidgetBackground(look: Look): Bitmap {
        val w = 512
        val h = 256
        val radius = 40f
        val alpha = look.widgetAlpha * 255 / 100
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val theme = look.theme

        val picture = if (theme.id == Themes.PHOTO) photo(look) else null
        if (picture != null) {
            val scale = maxOf(w.toFloat() / picture.width, h.toFloat() / picture.height)
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate((w - picture.width * scale) / 2f, (h - picture.height * scale) / 2f)
            }
            val cropped = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(cropped).drawBitmap(picture, matrix, Paint(Paint.FILTER_BITMAP_FLAG))

            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.shader = BitmapShader(cropped, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            paint.alpha = alpha
            canvas.drawRoundRect(rect, radius, radius, paint)

            val dim = Paint(Paint.ANTI_ALIAS_FLAG)
            dim.color = Color.BLACK
            dim.alpha = 0x59 * alpha / 255
            canvas.drawRoundRect(rect, radius, radius, dim)
        } else {
            val drawable = gradient(theme)
            drawable.cornerRadius = radius
            drawable.alpha = alpha
            drawable.setBounds(0, 0, w, h)
            drawable.draw(canvas)
        }
        return bitmap
    }

    @Suppress("unused")
    fun show(view: View, visible: Boolean) {
        view.visibility = if (visible) View.VISIBLE else View.GONE
    }
}
