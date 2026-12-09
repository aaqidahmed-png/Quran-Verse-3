package app.quranverses

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews

/** Home-screen widget showing the current verse; the service refreshes it. */
class QuranWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val views = buildViews(context)
        ids.forEach { manager.updateAppWidget(it, views) }
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, QuranWidgetProvider::class.java))
            if (ids.isNotEmpty()) manager.updateAppWidget(ids, buildViews(context))
        }

        private fun buildViews(context: Context): RemoteViews {
            val repo = VerseRepository(context)
            val look = Look(context)
            val theme = look.theme
            val verse = repo.current()
            val views = RemoteViews(context.packageName, R.layout.widget_verse)

            views.setImageViewBitmap(R.id.widget_bg, ThemeUi.widgetBackground(look))

            views.setTextViewText(
                R.id.widget_arabic,
                verse?.arabic ?: context.getString(R.string.no_verse_yet)
            )
            val translation = verse?.translation(repo.language)
            views.setTextViewText(R.id.widget_translation, translation ?: "")
            views.setViewVisibility(
                R.id.widget_translation,
                if (translation == null) View.GONE else View.VISIBLE
            )
            views.setTextViewText(R.id.widget_reference, verse?.reference ?: "")

            views.setTextColor(R.id.widget_arabic, ThemeUi.withAlpha(theme.text, look.textAlpha))
            views.setTextColor(R.id.widget_translation, ThemeUi.withAlpha(theme.text, look.textAlpha))
            views.setTextColor(R.id.widget_reference, ThemeUi.withAlpha(theme.secondary, look.textAlpha))

            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            views.setOnClickPendingIntent(R.id.widget_root, open)
            return views
        }
    }
}
