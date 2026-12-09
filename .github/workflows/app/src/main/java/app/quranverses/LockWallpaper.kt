package app.quranverses

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import android.text.TextUtils
import kotlin.random.Random

/**
 * Draws the current verse as a full-screen picture and sets it as the lock-screen wallpaper.
 * This is the one way to put a big verse on the lock screen that every phone accepts: the picture is
 * simply the wallpaper, so no permission to draw over the lock screen is needed. The lock screen's own
 * clock and notifications are drawn on top of it by Android. "Next verse" is the notification button.
 *
 * Call [apply] off the main thread.
 */
object LockWallpaper {

    const val KEY_RESULT = "diag_wallpaper"

    fun isAvailable(context: Context): Boolean = try {
        val manager = WallpaperManager.getInstance(context)
        manager.isWallpaperSupported && manager.isSetWallpaperAllowed
    } catch (e: Exception) {
        false
    }

    /** Draw the verse that is on screen now and make it the lock-screen wallpaper. */
    fun apply(context: Context) {
        val appContext = context.applicationContext
        val repo = VerseRepository(appContext)
        val verse = repo.current() ?: return
        var bitmap: Bitmap? = null
        try {
            val look = Look(appContext)
            val metrics = appContext.resources.displayMetrics
            // Portrait picture whatever the phone's rotation is right now.
            val width = minOf(metrics.widthPixels, metrics.heightPixels)
            val height = maxOf(metrics.widthPixels, metrics.heightPixels)
            bitmap = render(appContext, look, verse, repo.language, repo.wallpaperPosition, width, height)
            WallpaperManager.getInstance(appContext)
                .setBitmap(bitmap, null, true, WallpaperManager.FLAG_LOCK)
            Diagnostics.note(appContext, KEY_RESULT, "lock-screen picture set for ${verse.reference.trim()}")
        } catch (e: Throwable) {
            // OutOfMemoryError and security errors included: never crash the service for a wallpaper.
            Diagnostics.note(appContext, KEY_RESULT, "failed: ${e.javaClass.simpleName}")
        } finally {
            bitmap?.recycle()
        }
    }

    private class Built(
        val arabic: StaticLayout, val translation: StaticLayout?, val reference: StaticLayout, val cardHeight: Float
    )

    fun applyAsync(context: Context) {
        val appContext = context.applicationContext
        Thread { apply(appContext) }.start()
    }

    // ---- drawing -------------------------------------------------------------------

    private fun render(
        context: Context, look: Look, verse: Verse, language: String, position: Int, w: Int, h: Int
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val theme = look.theme
        val density = context.resources.displayMetrics.density

        // Background: the person's photo, or the theme's gradient.
        val picture = if (theme.id == Themes.PHOTO) ThemeUi.photo(look) else null
        if (picture != null) {
            val scale = maxOf(w.toFloat() / picture.width, h.toFloat() / picture.height)
            val matrix = Matrix().apply {
                setScale(scale, scale)
                postTranslate((w - picture.width * scale) / 2f, (h - picture.height * scale) / 2f)
            }
            canvas.drawBitmap(picture, matrix, Paint(Paint.FILTER_BITMAP_FLAG))
            canvas.drawColor(0x59000000)
        } else {
            val gradient = ThemeUi.gradient(theme)
            gradient.setBounds(0, 0, w, h)
            gradient.draw(canvas)
        }

        if (look.lightLevel > 0) drawLights(canvas, theme.accent, look.lightLevel, w, h, density, verse.globalNumber)

        // Text, shrinking the Arabic until the whole card fits.
        val padding = w * 0.06f
        val textWidth = (w * 0.88f - 2 * padding).toInt()
        val maxCardHeight = h * 0.58f
        val textColor = ThemeUi.withAlpha(theme.text, look.textAlpha)
        val referenceColor = ThemeUi.withAlpha(theme.secondary, look.textAlpha)
        val arabicFont = ThemeUi.typeface(context, look.arabicFont)
        val translationFont = ThemeUi.typeface(context, look.translationFont)
        val translationText = verse.translation(language)

        fun build(scale: Float): Built {
            val arabic = layout(verse.arabic, paint(arabicFont, textColor, w * 0.075f * scale), textWidth, true, 1.4f, 12)
            val translation = translationText?.let {
                layout(it, paint(translationFont, textColor, w * 0.040f * scale), textWidth, false, 1.2f, 10)
            }
            val reference = layout(
                verse.reference.replace("  ", " "),
                paint(translationFont, referenceColor, w * 0.034f * scale), textWidth, false, 1.0f, 1
            )
            val height = 2 * padding + arabic.height + reference.height + padding * 0.5f +
                (if (translation != null) translation.height + padding * 0.6f else 0f)
            return Built(arabic, translation, reference, height)
        }

        var scale = 1f
        var built = build(scale)
        while (built.cardHeight > maxCardHeight && scale > 0.5f) {
            scale -= 0.1f
            built = build(scale)
        }
        val arabicLayout = built.arabic
        val translationLayout = built.translation
        val referenceLayout = built.reference
        val cardHeight = built.cardHeight

        val left = w * 0.06f
        val top = when (position) {
            0 -> h * 0.28f
            2 -> h * 0.86f - cardHeight
            else -> h * 0.52f - cardHeight / 2f
        }.coerceIn(h * 0.05f, maxOf(h * 0.05f, h * 0.96f - cardHeight))

        val card = RectF(left, top, left + w * 0.88f, top + cardHeight)
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ThemeUi.withAlpha(theme.card, look.cardAlpha)
        }
        canvas.drawRoundRect(card, w * 0.05f, w * 0.05f, cardPaint)
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f * density
            color = ThemeUi.withAlpha(theme.accent, if (look.lightLevel > 0) 45 else 0)
        }
        canvas.drawRoundRect(card, w * 0.05f, w * 0.05f, edge)

        var y = top + padding
        canvas.save()
        canvas.translate(left + padding, y)
        arabicLayout.draw(canvas)
        canvas.restore()
        y += arabicLayout.height

        translationLayout?.let {
            y += padding * 0.6f
            canvas.save()
            canvas.translate(left + padding, y)
            it.draw(canvas)
            canvas.restore()
            y += it.height
        }

        y += padding * 0.5f
        canvas.save()
        canvas.translate(left + padding, y)
        referenceLayout.draw(canvas)
        canvas.restore()
        return bitmap
    }

    private fun paint(typeface: android.graphics.Typeface, color: Int, size: Float) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        this.typeface = typeface
        this.color = color
        textSize = size
    }

    private fun layout(
        text: CharSequence, paint: TextPaint, width: Int, rtl: Boolean, spacing: Float, maxLines: Int
    ): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setTextDirection(if (rtl) TextDirectionHeuristics.RTL else TextDirectionHeuristics.FIRSTSTRONG_LTR)
            .setLineSpacing(0f, spacing)
            .setIncludePad(false)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .build()

    private fun drawLights(
        canvas: Canvas, accent: Int, level: Int, w: Int, h: Int, density: Float, seed: Int
    ) {
        val random = Random(seed + 7)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        repeat(4) {
            val radius = w * (0.4f + random.nextFloat() * 0.4f)
            val cx = w * random.nextFloat()
            val cy = h * random.nextFloat()
            paint.shader = RadialGradient(
                cx, cy, radius,
                ThemeUi.withAlpha(accent, (level * 0.45f).toInt()), ThemeUi.withAlpha(accent, 0),
                Shader.TileMode.CLAMP
            )
            canvas.drawCircle(cx, cy, radius, paint)
        }
        paint.shader = null
        repeat(45) {
            paint.color = ThemeUi.withAlpha(accent, (30 + random.nextInt(60)) * level / 100)
            canvas.drawCircle(
                w * random.nextFloat(), h * random.nextFloat(),
                (1f + random.nextFloat() * 2.5f) * density, paint
            )
        }
    }
}
